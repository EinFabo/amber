package app.amethyst.core.engine.whisper

import app.amethyst.core.audio.LongAudio
import app.amethyst.core.audio.PcmAudio
import app.amethyst.core.engine.ChunkedTranscription
import app.amethyst.core.engine.EngineCapabilities
import app.amethyst.core.engine.SttEngine
import app.amethyst.core.engine.Problem
import app.amethyst.core.engine.SttFailure
import app.amethyst.core.engine.TranscribeOptions
import app.amethyst.core.privacy.TrustLevel
import app.amethyst.core.text.OwnWords
import app.amethyst.core.text.PromptEcho
import app.amethyst.core.text.Transcript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The native side, behind an interface so the engine's decisions - parameters, padding,
 * cleanup, error wording - are tested on the JVM without whisper.cpp.
 */
interface WhisperRuntime {

    /** Loads [modelPath] unless it is already loaded. Expensive the first time only. */
    fun ensureLoaded(modelPath: String)

    /**
     * Runs whisper_full and returns the concatenated segment text. Blocks. [prompt] is text
     * that came just before this audio (empty for none).
     */
    fun transcribe(samples: FloatArray, language: String, audioCtx: Int, threads: Int, prompt: String = ""): String

    /** The language the last [transcribe] used - the detected one when several were allowed. */
    fun lastLanguage(): String? = null

    /** Makes a running [transcribe] return early. Safe to call from any thread. */
    fun abort()
}

/** Thrown by a [WhisperRuntime] when native code reports a failure. */
class WhisperRuntimeException(message: String) : Exception(message)

/**
 * Whisper running in-process through whisper.cpp. The audio never leaves the device, which is
 * the whole reason this engine exists next to the system recognizer.
 */
class WhisperCppEngine(
    override val id: String,
    override val displayName: String,
    private val modelPath: String,
    private val runtime: WhisperRuntime,
    private val threads: Int,
    /** True only for ACFT models; see [WhisperModelSpec.shortContext]. */
    private val shortContext: Boolean = false,
    /** See [WhisperModelSpec.typicalRate]. */
    typicalRate: Double = if (shortContext) 0.12 else 3.5,
    /** See [WhisperModelSpec.contextSlack]. */
    private val contextSlack: Int = WhisperInput.AUDIO_CTX_SLACK,
    private val clock: () -> Long = System::currentTimeMillis,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) : SttEngine {

    override val capabilities = EngineCapabilities(
        trustLevel = TrustLevel.ON_DEVICE,
        worksOffline = true,
        needsModelDownload = true,
        chunkable = true,
        // Stock Whisper encodes a full 30 s window for any input, so every extra chunk is a
        // whole extra encoder pass: cut those only near the window size. The ACFT models'
        // cost follows the audio length, so short chunks are nearly free for them.
        minChunkMs = if (shortContext) SHORT_CONTEXT_MIN_CHUNK_MS else FULL_CONTEXT_MIN_CHUNK_MS,
        typicalRate = typicalRate,
        overheadMs = 150,
        // A command is heard once per language of the list, never detected: on a second of
        // audio the detection guesses. A pass needs no detection, so the first is cheaper.
        commandLanguageAttempts = Int.MAX_VALUE,
        commandPrompt = true,
    )

    override suspend fun warmUp(): Result<Unit> = withContext(compute) {
        guarded("load") { runtime.ensureLoaded(modelPath) }
    }

    override suspend fun transcribe(
        audio: PcmAudio,
        options: TranscribeOptions,
    ): Result<Transcript> {
        val startedAt = clock()
        val samples = WhisperInput.prepare(audio)
        // A long recording in pieces cut at pauses ([LongAudio]), each a request of its own:
        // the text so far is the next one's prompt, and the language the first was heard in
        // holds for the rest - as for chunks recognized while speaking.
        val pieces = LongAudio.pieces(samples)
        var language = WhisperInput.languageFor(options.languageTag)
        var detected: String? = null
        val texts = mutableListOf<String>()
        val raws = mutableListOf<String>()
        for (piece in pieces) {
            val part = if (pieces.size == 1) samples else samples.copyOfRange(piece.first, piece.last + 1)
            val before = if (texts.isEmpty()) options.precedingText else ChunkedTranscription.join(texts).takeLast(ChunkedTranscription.PROMPT_CHARS)
            // The user's own words first, so the text before - which matters more - is what
            // whisper.cpp keeps of a prompt that is too long.
            val prompt = OwnWords.prompt(options.vocabularyHint, before).orEmpty()
            // Loaded on its own first: whisper_jni.cpp clears the abort flag as each transcription
            // begins, so a cancel during a cold load would be forgotten and the whole piece
            // recognized anyway. Between the two, a cancel ends it here.
            abortable { guarded("load") { runtime.ensureLoaded(modelPath) } }.getOrElse { return Result.failure(it) }
            currentCoroutineContext().ensureActive()
            val (raw, heard) = abortable {
                guarded("transcribe") {
                    runtime.transcribe(
                        samples = part,
                        language = language,
                        audioCtx = if (shortContext) WhisperInput.audioCtxFor(part.size, contextSlack) else 0,
                        threads = threads,
                        prompt = prompt,
                    ) to runtime.lastLanguage()
                }
            }.getOrElse { return Result.failure(it) }
            if (detected == null) {
                detected = heard
                heard?.lowercase()?.takeIf { pieces.size > 1 && LANGUAGE_CODE.matches(it) }?.let { language = it }
            }
            raws += raw
            // The own words written back on silence or a short piece: nothing heard ([OwnWords.echoed]);
            // in front of what was said, they go ([PromptEcho]).
            PromptEcho.withoutLeadingHint(WhisperOutput.clean(raw), options.vocabularyHint)
                .takeIf { it.isNotBlank() && !OwnWords.echoed(it, options.vocabularyHint) }?.let(texts::add)
        }
        val text = ChunkedTranscription.join(texts)
        if (text.isBlank()) {
            return Result.failure(
                SttFailure(SttFailure.NOTHING_RECOGNIZED, "whisper returned no speech: \"${raws.joinToString(" ").take(200)}\""),
            )
        }
        return Result.success(
            Transcript(
                text = text,
                engineId = id,
                trustLevel = TrustLevel.ON_DEVICE,
                latencyMs = clock() - startedAt,
                detectedLanguage = detected,
            ),
        )
    }

    /**
     * Native inference cannot be interrupted like a JVM thread. When the dictation is cancelled
     * - the user tapped stop, or the watchdog fired - a sibling coroutine tells whisper.cpp to
     * give up, so the CPU is not kept busy for an answer nobody will read.
     */
    private suspend fun <T> abortable(block: () -> T): T = coroutineScope {
        // Written on the compute thread, read by the watcher on the caller's.
        val finished = AtomicBoolean(false)
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                if (!finished.get()) runtime.abort()
            }
        }
        try {
            withContext(compute) { block() }
        } finally {
            finished.set(true)
            watcher.cancel()
        }
    }

    private inline fun <T> guarded(step: String, block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: WhisperRuntimeException) {
        Result.failure(
            SttFailure(
                problem = if (e.message.orEmpty().startsWith(CPU_UNSUPPORTED)) Problem.ProcessorTooOld else Problem.LocalModelFailed,
                technical = "whisper $step: ${e.message}",
                cause = e,
            ),
        )
    } catch (e: OutOfMemoryError) {
        Result.failure(
            SttFailure(
                problem = Problem.OutOfMemory,
                technical = "whisper $step: out of memory",
            ),
        )
    }

    companion object {
        /** How whisper_jni.cpp begins its message when the CPU lacks dot-product instructions. */
        const val CPU_UNSUPPORTED = "cpu unsupported"

        private val LANGUAGE_CODE = Regex("^[a-z]{2,3}$")

        private const val SHORT_CONTEXT_MIN_CHUNK_MS = 4_000
        private const val FULL_CONTEXT_MIN_CHUNK_MS = 20_000
    }
}
