package app.amethyst.core

import app.amethyst.core.audio.PcmAudio
import app.amethyst.core.engine.TranscribeOptions
import app.amethyst.core.engine.sherpa.ParakeetEngine
import app.amethyst.core.engine.sherpa.TransducerRuntime
import app.amethyst.core.engine.whisper.WhisperCppEngine
import app.amethyst.core.engine.whisper.WhisperRuntime
import app.amethyst.core.engine.whisper.WhisperRuntimeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A dictation cancelled while a model on the phone was still loading - the user's cancel, or the
 * run's time limit - ends once the load is done, without recognizing the recording after all.
 */
class ModelLoadCancelTest {

    private val audio = PcmAudio(ShortArray(16_000 * 5) { ((it % 100) * 50).toShort() })

    /** As whisper_jni.cpp: a transcription clears the abort flag as it begins. */
    private class Whisper : WhisperRuntime {
        @Volatile var aborted = false
        @Volatile var loaded = false
        @Volatile var transcribed = false

        override fun ensureLoaded(modelPath: String) {
            if (!loaded) {
                Thread.sleep(600)
                loaded = true
            }
        }

        override fun transcribe(samples: FloatArray, language: String, audioCtx: Int, threads: Int, prompt: String): String {
            aborted = false
            val start = System.currentTimeMillis()
            while (System.currentTimeMillis() - start < 3_000) {
                if (aborted) throw WhisperRuntimeException("aborted")
                Thread.sleep(10)
            }
            transcribed = true
            return "hello"
        }

        override fun abort() {
            aborted = true
        }
    }

    private class Parakeet : TransducerRuntime {
        @Volatile var transcribed = false

        override fun ensureLoaded(modelDir: String) = Thread.sleep(600)

        override fun transcribe(samples: FloatArray): String {
            Thread.sleep(3_000)
            transcribed = true
            return "hello"
        }
    }

    /** Cancels [work] after [ms] and returns how long it took to end. */
    private fun cancelAfter(ms: Long, work: suspend () -> Unit): Long = runBlocking {
        val start = System.currentTimeMillis()
        val job = launch(Dispatchers.Default) { work() }
        delay(ms)
        job.cancel()
        job.join()
        System.currentTimeMillis() - start
    }

    @Test
    fun `whisper cancelled during its load does not recognize the recording after all`() {
        val native = Whisper()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { compute ->
            val engine = WhisperCppEngine("w", "Whisper", "/model", native, threads = 2, compute = compute)
            val took = cancelAfter(150) { engine.transcribe(audio, TranscribeOptions()) }
            assertFalse(native.transcribed, "the recording was recognized after the cancel")
            assertTrue(took < 2_000, "took $took ms to end after a cancel during the load")
        }
    }

    @Test
    fun `parakeet cancelled during its load does not recognize the recording after all`() {
        val native = Parakeet()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { compute ->
            val engine = ParakeetEngine("p", "Parakeet", "/model", native, compute = compute)
            val took = cancelAfter(150) { engine.transcribe(audio, TranscribeOptions()) }
            assertFalse(native.transcribed, "the recording was recognized after the cancel")
            assertTrue(took < 2_000, "took $took ms to end after a cancel during the load")
        }
    }
}
