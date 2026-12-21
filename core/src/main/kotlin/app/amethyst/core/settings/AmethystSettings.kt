package app.amethyst.core.settings

import app.amethyst.core.engine.KeyBinding
import app.amethyst.core.engine.ServerNames
import app.amethyst.core.audio.VadConfig
import app.amethyst.core.bubble.BubbleSide
import app.amethyst.core.engine.AmberCatalog
import app.amethyst.core.engine.EngineKind
import app.amethyst.core.engine.EnginePreset
import app.amethyst.core.engine.EnginePresets
import app.amethyst.core.engine.OpenAiCompatibleEngine
import app.amethyst.core.engine.Servers
import app.amethyst.core.history.HistoryOffer
import app.amethyst.core.text.ChatCleanup
import app.amethyst.core.text.NormalizeOptions
import app.amethyst.core.text.OwnWords
import app.amethyst.core.text.SpliceOptions
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

@Serializable
data class EngineConfig(
    val id: String,
    val kind: EngineKind,
    val displayName: String,
    val baseUrl: String? = null,
    val modelId: String? = null,
    /**
     * The languages, most likely first: BCP-47 tags or bare codes, comma-separated, null for
     * automatic. Read and changed through [LanguageList] only.
     */
    val languageTag: String? = null,
    /** Alias under which the key lives in EncryptedSharedPreferences - never the key itself. */
    val apiKeyAlias: String? = null,
    val enabled: Boolean = true,
    /**
     * Until schema 7 the cleanup model lived here, tied to the engine. It is only read to move
     * it to [AmethystSettings.cleanup]; nothing else uses it any more.
     */
    val cleanupModel: String? = null,
    /**
     * Send only over a verified enclave connection, or not at all. Set by presets like
     * Tinfoil: whether a connection gets verified is decided by its host, so without this an
     * edited URL would quietly turn the engine into a plain cloud one - with the same key.
     */
    val requireEnclave: Boolean = false,
    /**
     * The host the API key was given for ([app.amethyst.core.engine.KeyBinding]): the key goes
     * nowhere else, so an address changed afterwards - by mistake or by someone else - needs the
     * key typed again. Null until a key is bound; settings from before schema 12 bind to the
     * address they had.
     */
    val keyHost: String? = null,
    /**
     * The scheme ("https", "http") the key was given over, bound with [keyHost]: a key given
     * for https://host does not go to http://host, unencrypted. Null for a key bound before
     * schemes were (it is completed from its address when the settings are read) and while
     * [keyHost] is.
     */
    val keyScheme: String? = null,
) {
    companion object {
        fun fromPreset(preset: EnginePreset, languageTag: String? = null) = EngineConfig(
            id = preset.id,
            kind = preset.kind,
            displayName = preset.displayName,
            baseUrl = preset.baseUrl,
            modelId = preset.modelId,
            languageTag = languageTag,
            apiKeyAlias = if (preset.needsApiKey) "key.${preset.id}" else null,
            requireEnclave = preset.requireEnclave,
            keyHost = if (preset.needsApiKey) EnginePresets.hostOf(preset.baseUrl) else null,
            keyScheme = if (preset.needsApiKey) KeyBinding.schemeOf(preset.baseUrl) else null,
        )

        /**
         * The language a new engine starts with, from the phone's languages ([phone], BCP-47,
         * most preferred first): the first one for engines that take one language, up to two
         * for Whisper to detect between - fixed to one, it translates everything else into it.
         * See [PhoneLanguages].
         */
        fun defaultLanguageTag(kind: EngineKind, phone: List<String>): String =
            PhoneLanguages.defaultLanguageTag(kind, phone)
    }
}

@Serializable
data class CaptureSettings(
    /**
     * End the recording after a pause. Off by default since roadmap P3: a dictation runs until
     * the second tap, so a pause to think never cuts it off. Settings are saved with every
     * field, so an install from before keeps what it had.
     */
    val autoStopOnSilence: Boolean = false,
    /**
     * Hard ceiling for one whole dictation, recording plus transcription. A stuck recognizer
     * or a server that accepts the upload and never answers would otherwise leave the bubble
     * spinning with no way back except force-stopping the app.
     */
    val totalTimeoutMs: Int = 180_000,
    val preRollMs: Int = 300,
    val silenceTimeoutMs: Int = 900,
    val minSpeechMs: Int = 350,
    /**
     * The longest recording; reaching it ends the recording as a tap would, and what was said
     * is sent. Five minutes since schema 13 (two before), see [LONGEST_DEFAULT_MS].
     */
    val maxDurationMs: Int = LONGEST_DEFAULT_MS,
    val stripFillers: Boolean = true,
    /** Adds the commas German requires before subordinate clauses; rules only, no model. */
    val germanCommas: Boolean = true,
    /** Recognize finished parts while still speaking, for engines that support it. */
    val chunking: Boolean = true,
    /** Shortest part worth cutting off; null keeps each engine's own (see EngineCapabilities). */
    val chunkMinMs: Int? = null,
    /**
     * When a server cannot be reached, recognize the recording with a local model that is
     * ready on the phone. Only ever towards the phone, so privacy never gets weaker.
     */
    @Deprecated("Since schema 7: AmethystSettings.fallback. Read only to migrate.")
    val localFallback: Boolean = true,
) {
    /**
     * [preRollMs] doubles as the calibration window: inside it the policy only learns the
     * room's noise floor and takes no stop decision, so a slow first syllable is never
     * mistaken for silence.
     */
    fun toVadConfig(frameMs: Int = 20): VadConfig = VadConfig(
        frameMs = frameMs,
        preRollMs = preRollMs,
        calibrationFrames = (preRollMs / frameMs).coerceIn(3, 50),
        minSpeechMs = minSpeechMs,
        // Auto-stop off: push the silence timeout out of reach so only a tap or the hard
        // duration cap ends the recording.
        silenceTimeoutMs = if (autoStopOnSilence) silenceTimeoutMs else Int.MAX_VALUE,
        maxDurationMs = maxDurationMs,
        // Auto-stop on, the 4 s default; off, the user who thinks before speaking gets 12 s.
        noSpeechTimeoutMs = if (autoStopOnSilence) VadConfig().noSpeechTimeoutMs else NO_SPEECH_TIMEOUT_MANUAL_MS,
    )

    fun toNormalizeOptions(): NormalizeOptions = NormalizeOptions(stripFillers = stripFillers, germanCommas = germanCommas)

    /**
     * The watchdog always has to outlast the longest recording, the server's own time limit
     * for it, and then the phone recognizing it instead - or a dictation the local fallback
     * could still save is killed just before it gets the chance.
     */
    fun effectiveTotalTimeoutMs(): Long {
        val longest = maxDurationMs.toLong()
        return maxOf(totalTimeoutMs.toLong(), longest + afterRecordingMs(longest))
    }

    /**
     * What a run may still take once its recording of [recordedMs] has ended: the server's own
     * time limit for it, then the phone recognizing it instead, then the cleanup. The watchdog
     * is cut down to this as soon as the recording's length is known ([RunLimit]) - sized for
     * the longest recording it would leave a short dictation that hangs spinning for minutes.
     */
    fun afterRecordingMs(recordedMs: Long): Long {
        val recorded = recordedMs.coerceIn(0, maxDurationMs.toLong().coerceAtLeast(0))
        return OpenAiCompatibleEngine.requestTimeoutMs(recorded) + afterServerMs(recorded)
    }

    companion object {
        /** How long to wait for a first word with auto-stop off: time to think before speaking. */
        const val NO_SPEECH_TIMEOUT_MANUAL_MS = 12_000

        /** The longest recording a new install - and an install that kept the old default - has. */
        const val LONGEST_DEFAULT_MS = 300_000

        /** Until schema 13 the default; an install that still has it gets [LONGEST_DEFAULT_MS]. */
        const val OLD_LONGEST_DEFAULT_MS = 120_000

        /** A cold local model loading, with room to spare. */
        private const val LOCAL_LOAD_MS = 60_000L

        /** A model on the phone recognizing a recording, in ms per ms of audio: generous. */
        private const val LOCAL_RATE = 0.15

        /**
         * After the server gave up: a cold local model loading and recognizing the whole
         * recording, then the cleanup of the text it became - all of it longer for a longer
         * recording.
         */
        private fun afterServerMs(longestMs: Long): Long =
            LOCAL_LOAD_MS + (longestMs * LOCAL_RATE).toLong() +
                ChatCleanup.timeoutMs(ChatCleanup.mostCharsIn(longestMs))
    }
}

@Serializable
data class BubbleSettings(
    /**
     * Off hides the overlay without touching the accessibility service. Without this the only
     * way to get the bubble out of the way is the system accessibility screen, which also
     * kills insertion - so the in-app test path would die with it.
     */
    val enabled: Boolean = true,
    /** Until schema 11 the bubble could rest anywhere: 0f = left edge, 1f = right edge. */
    @Deprecated("Since schema 11: side. Read only to migrate.")
    val horizontalBias: Float? = null,
    /** Until schema 11: 0f = top of screen, 1f = bottom. */
    @Deprecated("Since schema 11: edgeY. Read only to migrate.")
    val verticalBias: Float? = null,
    /** The edge the bubble is docked on; a drag or a sideways fling changes it. */
    val side: BubbleSide = BubbleSide.RIGHT,
    /**
     * Its place along the edge, with or without a keyboard, as a share of the screen between
     * the status bar and the gesture bar (0 = top, 1 = bottom), so a rotation keeps it in
     * place. Until schema 14 a second height applied while a keyboard was up.
     */
    val edgeY: Float = DEFAULT_EDGE_Y,
    val sizeDp: Int = 56,
    val haptics: Boolean = true,
    /**
     * Show the bubble only while a text field has focus (and while a dictation is running),
     * so it never covers anything when there is nothing to dictate into.
     */
    val onlyWithTextField: Boolean = true,
    /**
     * With voice commands on ([AmethystSettings.commandsEnabled]), the bubble shows also where
     * no text field is, so "open WhatsApp" works from anywhere. Off by default: a bubble that
     * never leaves surprised its user.
     */
    val everywhereForCommands: Boolean = false,
    /** How visible the bubble is at rest, 0.2..1; while dictating it is always fully there. */
    val restingOpacity: Float = 1f,
    /**
     * The bubble may lie on the keyboard: it stays where it was dropped, keys or not. Off by
     * default, as it covers the keys below it.
     */
    val overKeyboard: Boolean = false,
    /** Apps the bubble stays out of (games, apps with their own voice input). */
    val hiddenIn: List<String> = emptyList(),
    /**
     * The idle quick menu's four places, top to bottom, as stable ids
     * ([app.amethyst.core.bubble.QuickMenuItem.id]; null for an empty place) - ids, so a menu
     * written by a newer Amber still reads. Null is today's menu
     * ([app.amethyst.core.bubble.QuickMenuLayout.idle]).
     */
    val quickMenuIdle: List<String?>? = null,
) {
    companion object {
        /**
         * About a third down: above a keyboard and above a chat's input grown to its seven
         * lines, so the bubble has nothing to give way to.
         */
        const val DEFAULT_EDGE_Y = 0.32f

        /** Until schema 14 the default - behind the keyboard; an install that still has it gets [DEFAULT_EDGE_Y]. */
        const val OLD_DEFAULT_EDGE_Y = 0.72f
    }
}

@Serializable
data class InsertionSettings(
    val autoSpace: Boolean = true,
    val autoCapitalize: Boolean = true,
    val gluePunctuation: Boolean = true,
    val rememberStrategyPerApp: Boolean = true,
    /**
     * On by default (since schema 17): where an app does not take the text directly, it is
     * pasted, or left on the clipboard as a last resort - at the price of such a dictation
     * landing in clipboard history. Off keeps the clipboard untouched; a dictation that cannot
     * be inserted is then only reported. The security mode keeps it off either way
     * ([app.amethyst.core.privacy.SecurityMode.mayUseClipboard]).
     */
    val allowClipboard: Boolean = true,
) {
    /** [language]: the dictation's, for the small words lower-case mid-sentence ([app.amethyst.core.text.CommonWords]). */
    fun toSpliceOptions(language: String? = null): SpliceOptions = SpliceOptions(
        autoSpace = autoSpace,
        autoCapitalize = autoCapitalize,
        gluePunctuation = gluePunctuation,
        language = language,
    )
}

@Serializable
data class AmethystSettings(
    val activeEngineId: String = EnginePresets.ANDROID_ON_DEVICE.id,
    val engines: List<EngineConfig> = emptyList(),
    val capture: CaptureSettings = CaptureSettings(),
    val bubble: BubbleSettings = BubbleSettings(),
    val insertion: InsertionSettings = InsertionSettings(),
    /** Per-app writing style and cleanup, edited under Settings -> App styles. */
    val profiles: List<AppProfile> = AppProfiles.DEFAULTS,
    val stats: StatsSettings = StatsSettings(),
    /**
     * Who rewrites the recognized text - chosen apart from who recognizes it, so local
     * recognition can be cleaned up by a server model (or, later, a local one). Null: nobody.
     */
    val cleanup: CleanupChoice? = null,
    /**
     * The user's own addition to the cleanup for every app ("write numbers as digits"), under
     * the fixed rules and before an app's own instruction; see
     * [app.amethyst.core.text.ChatCleanup.userContext]. Absent in older settings: none.
     */
    val cleanupInstruction: String? = null,
    /** Who takes a recording the engine's server could not; see [app.amethyst.core.engine.Fallback]. */
    val fallback: FallbackSettings = FallbackSettings(),
    /** Whether the introduction ran; a fresh install starts without, see [SettingsCodec.migrate]. */
    val onboardingDone: Boolean = false,
    /** What the first run decided for the user and has not finished; see [app.amethyst.core.onboarding.FirstRun]. */
    val firstRun: FirstRunSettings = FirstRunSettings(),
    val commands: CommandSettings = CommandSettings(),
    /**
     * The model lists Amber PCs and Amber Servers sent, by engine id - kept so the pickers work
     * offline and on a cold start. See [app.amethyst.core.engine.AmberCatalogs].
     */
    val serverCatalogs: Map<String, StoredCatalog> = emptyMap(),
    /**
     * The update check of builds from GitHub releases, and what it found; see
     * [app.amethyst.core.update.UpdatePolicy]. Absent in older settings: see [UpdateSettings.choice].
     */
    val updates: UpdateSettings = UpdateSettings(),
    /** How the app itself looks. */
    val ui: UiSettings = UiSettings(),
    /** What a recording does around itself: a tone, music paused. Absent in older settings: all off. */
    val feedback: FeedbackSettings = FeedbackSettings(),
    val schemaVersion: Int = SCHEMA_VERSION,
    /** The user's own words. Absent in older settings: none - no new schema version needed. */
    val words: WordsSettings = WordsSettings(),
    /** The security mode. Absent in older settings: off - no new schema version needed. */
    val privacy: PrivacySettings = PrivacySettings(),
) {
    val activeEngine: EngineConfig?
        get() = engines.firstOrNull { it.id == activeEngineId }

    /** How a dictation's text is tidied: the capture's rules and the spoken punctuation. */
    fun normalizeOptions(): NormalizeOptions =
        capture.toNormalizeOptions().copy(spokenPunctuation = words.spokenPunctuation)

    /**
     * Whether voice commands work - the one place to ask, never [commands] directly: off while
     * the feature is out of the build ([Features.VOICE_COMMANDS]), whatever was stored.
     */
    val commandsEnabled: Boolean
        get() = commands.effective()

    /**
     * The list [engine]'s Amber server sent last - only while the engine still points at the
     * address it came from, however that is spelled.
     */
    fun catalogFor(engine: EngineConfig): AmberCatalog? =
        serverCatalogs[engine.id]?.takeIf { it.isFor(engine.baseUrl) }?.toCatalog()

    /**
     * [config] added or in place of its old self. A model list its server sent for another
     * address goes: it would only ever be stale.
     */
    fun withEngine(config: EngineConfig): AmethystSettings {
        val replaced = engines.map { if (it.id == config.id) config else it }
        val stale = serverCatalogs[config.id]?.takeUnless { it.isFor(config.baseUrl) } != null
        return copy(
            engines = if (replaced.any { it.id == config.id }) replaced else engines + config,
            serverCatalogs = if (stale) serverCatalogs - config.id else serverCatalogs,
        )
    }

    companion object {
        /**
         * 2: Whisper takes a list of languages. 3: Tinfoil moved behind one router.
         * 4: per-app profiles - nothing to migrate, an absent field decodes to the defaults.
         * 5: the Tinfoil engine requires its enclave.
         * 6: ElevenLabs Realtime engines (never implemented) are dropped.
         * 7: cleanup and fallback chosen on their own, no longer per engine.
         * 8: the introduction - settings from before it count as introduced.
         * 9: the cleanup per app is a choice (default, off, a model) instead of a switch.
         * 10: the model lists of Amber servers - nothing to migrate, an absent field decodes
         * to none, and the next fetch fills it.
         * 11: the bubble docks on a side edge, with its own height above the keyboard - the
         * free position becomes a side and a height along it.
         * 14: the bubble has one place, keyboard or not - the height above the keyboard goes,
         * and the old default place, where the keyboard opens, becomes the new one.
         * 13: the longest recording grows from two minutes to five - a stored two minutes was
         * the old default (settings are saved with every field), any other value the user's.
         * 15: the history of recent dictations - an install from before it agreed to a
         * disclosure that did not name it, so it starts off, and Home offers it once
         * ([app.amethyst.core.history.HistoryOffer]); a new install keeps 24 hours.
         * The update check ([updates]) needed no new version: an absent field decodes to its
         * defaults. Nor did the "Advanced settings" switch ([ui]): absent, it decodes to on
         * (settings from before it), and a new install starts with it off ([defaults]).
         * Nor did light and dark ([UiSettings.theme]): absent, it follows the phone.
         * 16: Parakeet is called "Parakeet (local)", without the architecture's "TDT", and the
         * shortest part of a dictation recognized in parts ([CaptureSettings.chunkMinMs]) is no
         * longer on screen: a value set there goes back to each engine's own.
         * 17: using the clipboard when an app does not take the text directly is on by default,
         * and switched on for every install from before (Fabi, 2026-11-19).
         * See [SettingsCodec.migrate].
         */
        const val SCHEMA_VERSION = 17

        /** Parakeet's name until schema 16, kept to recognize it in older settings. */
        const val PARAKEET_NAME_BEFORE_16 = "Parakeet TDT (local)"

        /**
         * What the version 1 migration gives Whisper engines that version 1 had forced to
         * German. New engines take their languages from the phone instead ([PhoneLanguages]).
         */
        const val V1_WHISPER_LANGUAGES = "de,en"

        /**
         * First launch: only the zero-setup engine is configured, so dictation works before
         * the user has typed a single URL or downloaded a model - in the phone's first
         * language ([phone], BCP-47, most preferred first).
         */
        fun defaults(phone: List<String>): AmethystSettings = AmethystSettings(
            activeEngineId = EnginePresets.ANDROID_ON_DEVICE.id,
            engines = listOf(
                EngineConfig.fromPreset(
                    EnginePresets.ANDROID_ON_DEVICE,
                    EngineConfig.defaultLanguageTag(EngineKind.ANDROID_ON_DEVICE, phone),
                ),
            ),
            // None until the first run has seen which apps are on the phone; see [AppProfiles.defaultsFor].
            profiles = emptyList(),
        )
    }
}

/**
 * Serialises settings for DataStore. Tolerates unknown keys so older builds survive upgrades,
 * and a value it does not know (an option a newer build added, a null where it expects one)
 * where the field has a default: that one field takes its default, the rest stays. An engine
 * it cannot read at all - of a kind a newer build added, which has no default to fall back to -
 * is left out and the rest is read ([SettingsRead.Partial]).
 */
object SettingsCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun encode(settings: AmethystSettings): String = json.encodeToString(settings)

    /**
     * Falls back to defaults rather than throwing: corrupt settings must not brick the app.
     * Nothing saved yet (a first launch) decodes to the defaults too, in the [phone]'s
     * languages; anything saved keeps its own. Whoever stores settings asks [read] instead, to
     * tell a failure from a first launch ([SettingsRescue]).
     */
    fun decode(raw: String, phone: List<String>): AmethystSettings = read(raw, phone).settings

    /** What [raw] comes to: nothing saved yet, the saved settings, or settings this build cannot read. */
    fun read(raw: String, phone: List<String>): SettingsRead {
        if (raw.isBlank()) return SettingsRead.Fresh(AmethystSettings.defaults(phone))
        return try {
            SettingsRead.Saved(upToDate(json.decodeFromString<AmethystSettings>(raw)))
        } catch (failure: Exception) {
            // IllegalArgumentException covers SerializationException; anything the migration
            // throws counts the same - the saved settings are not usable as they are.
            val reason = SettingsRead.reason(failure)
            withoutUnreadableEngines(raw)?.let { SettingsRead.Partial(it, reason) }
                ?: SettingsRead.Unreadable(AmethystSettings.defaults(phone), reason)
        }
    }

    /**
     * [raw] read once more with the engines this build cannot read left out, or null when that
     * changes nothing or does not help. A newer build's engine kind is the change this file sees
     * most, and without it the whole file would fall to the defaults - the introduction again,
     * every setting looking lost. The active engine, if it was left out, hands over the way a
     * removed one does.
     */
    private fun withoutUnreadableEngines(raw: String): AmethystSettings? = try {
        val tree = json.parseToJsonElement(raw).jsonObject
        val engines = tree["engines"] as? JsonArray
        val kept = engines?.filter { readable(it) }
        if (engines == null || kept == null || kept.size == engines.size) {
            null
        } else {
            val settings = upToDate(json.decodeFromJsonElement<AmethystSettings>(JsonObject(tree + ("engines" to JsonArray(kept)))))
            val leftOut = (engines - kept.toSet()).mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull }
            if (settings.activeEngineId in leftOut) settings.copy(activeEngineId = Servers.nextActive(settings.engines)) else settings
        }
    } catch (_: Exception) {
        null
    }

    private fun readable(engine: JsonElement): Boolean = try {
        json.decodeFromJsonElement<EngineConfig>(engine)
        true
    } catch (_: Exception) {
        false
    }

    /**
     * Version 1 put "de-DE" on every engine it created, Whisper included. Forced to German,
     * Whisper translates English speech instead of writing it down, so that default - never
     * something the user chose - becomes the German/English pair Whisper detects between.
     */
    /**
     * [settings] as read: migrated, and every key bound to its address ([KeyBinding.bindIfUnbound]).
     * The binding on every read, not only once in a migration: a key bound before schemes were
     * gets its scheme, and a key that reached the file unbound is bound before its first use -
     * the next write keeps it so.
     */
    private fun upToDate(settings: AmethystSettings): AmethystSettings {
        val migrated = migrate(settings)
        val bound = migrated.engines.map(KeyBinding::bindIfUnbound)
        return if (bound == migrated.engines) migrated else migrated.copy(engines = bound)
    }

    internal fun migrate(settings: AmethystSettings): AmethystSettings {
        if (settings.schemaVersion >= AmethystSettings.SCHEMA_VERSION) return settings
        // Version 6: ElevenLabs Realtime was offered but never worked.
        val kept = settings.engines.filterNot { it.kind == EngineKind.ELEVENLABS_REALTIME }
        val active = settings.activeEngineId.takeIf { id -> kept.any { it.id == id } }
            ?: kept.firstOrNull()?.id ?: EnginePresets.ANDROID_ON_DEVICE.id
        // Version 7: the cleanup the active engine had becomes the cleanup; the fallback switch
        // becomes the fallback setting.
        val cleanup = settings.cleanup ?: if (settings.schemaVersion < 7) {
            kept.firstOrNull { it.id == active && it.kind == EngineKind.OPENAI_COMPATIBLE }
                ?.let { engine -> engine.cleanupModel?.trim()?.takeIf { it.isNotEmpty() }?.let { CleanupChoice(engine.id, it) } }
        } else {
            null
        }
        val fallback = if (settings.schemaVersion < 7 && !settings.capture.localFallback) {
            FallbackSettings(FallbackMode.OFF)
        } else {
            settings.fallback
        }
        val migrated = settings.copy(
            activeEngineId = active,
            capture = (if (settings.schemaVersion < 13) migrateCapture(settings.capture) else settings.capture)
                // Version 16: the shortest part has no slider any more, so nothing keeps it set.
                .let { if (settings.schemaVersion < 16) it.copy(chunkMinMs = null) else it },
            cleanup = cleanup,
            fallback = fallback,
            // Version 8: whoever had settings before the introduction existed has set Amber up.
            onboardingDone = settings.onboardingDone || settings.schemaVersion < 8,
            profiles = if (settings.schemaVersion < 9) settings.profiles.map(::migrateProfile) else settings.profiles,
            bubble = settings.bubble
                .let { if (settings.schemaVersion < 11) migrateBubble(it) else it }
                .let { if (settings.schemaVersion < 14) migrateBubblePlace(it) else it },
            // Version 15: the history starts off for an install from before it, offered on Home.
            privacy = if (settings.schemaVersion < 15) HistoryOffer.forEarlierInstall(settings.privacy) else settings.privacy,
            // Version 17: the clipboard as a fallback is on, for earlier installs too.
            insertion = if (settings.schemaVersion < 17) settings.insertion.copy(allowClipboard = true) else settings.insertion,
            engines = kept.map { engine ->
                when {
                    // Only version 1 forced it; a "de-DE" chosen since stays.
                    settings.schemaVersion < 2 && engine.kind == EngineKind.WHISPER_CPP && engine.languageTag == "de-DE" ->
                        engine.copy(languageTag = AmethystSettings.V1_WHISPER_LANGUAGES)
                    // Version 3: Tinfoil's per-model hosts (*.inf.tinfoil.sh) no longer resolve.
                    engine.baseUrl?.contains(".inf.tinfoil.sh") == true ->
                        engine.copy(baseUrl = EnginePresets.TINFOIL_BASE_URL)
                    else -> engine
                }.let { if (it.id == EnginePresets.TINFOIL.id) it.copy(requireEnclave = true) else it }
                    .copy(cleanupModel = null)
                    // Version 12: a stored key belongs to the address it was used with so far
                    // (and, since keys are bound to a scheme too, to that: [upToDate]).
                    .let { if (settings.schemaVersion < 12) KeyBinding.bindIfUnbound(it) else it }
                    // Version 16: Parakeet's new name, unless it was given another one.
                    .let {
                        if (it.id == EnginePresets.LOCAL_PARAKEET.id && it.displayName == AmethystSettings.PARAKEET_NAME_BEFORE_16) {
                            it.copy(displayName = EnginePresets.LOCAL_PARAKEET.displayName)
                        } else {
                            it
                        }
                    }
            },
            schemaVersion = AmethystSettings.SCHEMA_VERSION,
        )
        // Version 12: servers are named after what they are - "Amber PC", "Groq", a host.
        return if (settings.schemaVersion < 12) ServerNames.apply(migrated) else migrated
    }
}

/**
 * Version 11: the bubble docks on the side it was nearer to (the middle goes right, where it
 * starts), at the height it had. Settings without a position keep the defaults.
 */
@Suppress("DEPRECATION")
private fun migrateBubble(bubble: BubbleSettings): BubbleSettings = bubble.copy(
    side = bubble.horizontalBias?.let { if (it < 0.5f) BubbleSide.LEFT else BubbleSide.RIGHT } ?: bubble.side,
    edgeY = bubble.verticalBias?.coerceIn(0f, 1f) ?: bubble.edgeY,
    horizontalBias = null,
    verticalBias = null,
)

/**
 * Version 14: the bubble has one place and no longer moves above the keyboard. The old default
 * lay where the keyboard opens and would end up right on the keys' edge, on a chat's send
 * button; a place the user chose stays as it is.
 */
private fun migrateBubblePlace(bubble: BubbleSettings): BubbleSettings =
    if (bubble.edgeY == BubbleSettings.OLD_DEFAULT_EDGE_Y) bubble.copy(edgeY = BubbleSettings.DEFAULT_EDGE_Y) else bubble

/**
 * Version 13: two minutes cut a dictation off mid-sentence. The old default becomes five
 * minutes; a longest recording the user chose stays as it is.
 */
private fun migrateCapture(capture: CaptureSettings): CaptureSettings =
    if (capture.maxDurationMs == CaptureSettings.OLD_LONGEST_DEFAULT_MS) {
        capture.copy(maxDurationMs = CaptureSettings.LONGEST_DEFAULT_MS)
    } else {
        capture
    }

/** Version 9: the per-app switch "never" becomes Off, "follow" and "always" the default. */
@Suppress("DEPRECATION")
private fun migrateProfile(profile: AppProfile): AppProfile = profile.copy(
    appCleanup = if (profile.cleanup == false) AppCleanup(AppCleanupMode.OFF) else profile.appCleanup,
    cleanup = null,
)

/**
 * A cleanup model on one of the configured server engines, whose address, key and enclave
 * check it uses. Later also a model on the phone.
 */
@Serializable
data class CleanupChoice(val engineId: String, val model: String)

/**
 * An [AmberCatalog] as stored, with the [address] it was fetched from as a fingerprint
 * ([AmberCatalog.fingerprint]) - never the address itself, whose path holds the server's key.
 * An engine pointed elsewhere since has no list until its new address sends one; an entry
 * without a fingerprint fits no address.
 */
@Serializable
data class StoredCatalog(
    val address: String = "",
    val service: String,
    val version: String = "",
    val speech: List<StoredModel> = emptyList(),
    val cleanup: List<StoredModel> = emptyList(),
    /**
     * The upload formats the server takes; a list stored before they existed takes WAV. Opus
     * goes once the server refused it ([app.amethyst.core.engine.AmberCatalogs.compressionRefused]),
     * until the next fetch replaces the list.
     */
    val audio: List<String> = listOf(AmberCatalog.AUDIO_WAV),
) {
    fun toCatalog(): AmberCatalog = AmberCatalog(service, version, speech.map { it.toChoice() }, cleanup.map { it.toChoice() }, audio)

    /** Fetched from [baseUrl], however it is spelled now. */
    fun isFor(baseUrl: String?): Boolean =
        address.isNotEmpty() && !baseUrl.isNullOrBlank() && address == AmberCatalog.fingerprint(baseUrl)

    companion object {
        fun of(baseUrl: String, catalog: AmberCatalog) = StoredCatalog(
            address = AmberCatalog.fingerprint(baseUrl),
            service = catalog.service,
            version = catalog.version,
            speech = catalog.speech.map(StoredModel::of),
            cleanup = catalog.cleanup.map(StoredModel::of),
            audio = catalog.audio,
        )
    }
}

/** One model of a [StoredCatalog]: the id sent as `model`, and what the picker shows. */
@Serializable
data class StoredModel(val id: String, val label: String, val note: String = "", val recommended: Boolean = false) {
    fun toChoice() = EnginePresets.ModelChoice(id, label, note, recommended = recommended)

    companion object {
        fun of(choice: EnginePresets.ModelChoice) = StoredModel(choice.id, choice.label, choice.note, choice.recommended)
    }
}

/**
 * The update check: only builds signed with the GitHub release key ever run it
 * ([app.amethyst.core.update.ReleaseChannel]), at most once a day. Versions are kept as
 * "0.24.0", without the tag's "v".
 */
@Serializable
data class UpdateSettings(
    /**
     * Whether the user agreed to the check, once they were asked on Home or switched it under
     * Settings -> Updates. Null until then: [choice] reads the older settings that never had it.
     */
    val consent: UpdateConsent? = null,
    /**
     * The old on/off switch, before the check asked first. Never written to by the app any more;
     * only read, for settings that have no [consent] yet.
     */
    val enabled: Boolean = true,
    /** When the last check ran, successful or not (wall clock, ms); 0 for never. */
    val lastCheckedAt: Long = 0,
    /** The last check got no usable answer; retried at the next due time. */
    val lastCheckFailed: Boolean = false,
    /** ... and no answer at all (offline, no name lookup, a timeout): retried within the hour. */
    val lastCheckOffline: Boolean = false,
    /** The latest release the last successful check found, and its page. */
    val latestVersion: String? = null,
    val latestUrl: String? = null,
    /** The version a notification was posted for, so each version notifies once. */
    val notifiedVersion: String? = null,
    /** The version whose card on Home the user dismissed. */
    val dismissedVersion: String? = null,
) {
    /**
     * The user's answer. Settings from before the question existed count as an answer when
     * they show one: switched off was a choice (NO); a check that ran or a release seen means
     * the user had updates on and keeps them (YES); anything else, and a fresh install, never
     * checked and still has to be asked.
     */
    val choice: UpdateConsent
        get() = consent ?: when {
            !enabled -> UpdateConsent.NO
            lastCheckedAt > 0L || latestVersion != null -> UpdateConsent.YES
            else -> UpdateConsent.UNASKED
        }

    /** Whether Amber may ask GitHub: only after a yes. */
    val isOn: Boolean get() = choice == UpdateConsent.YES
}

/** Whether the user agreed to the GitHub update check. */
@Serializable
enum class UpdateConsent { UNASKED, YES, NO }

/**
 * Voice commands from the bubble ("open WhatsApp", "go back"). Off unless the user switches them
 * on and agrees to what they do: while off, Amber never acts for the user.
 */
@Serializable
data class CommandSettings(val enabled: Boolean = false) {
    /**
     * Switched on, and in the build ([featureOn]). Read through
     * [AmethystSettings.commandsEnabled]; [enabled] alone is only the stored switch.
     */
    fun effective(featureOn: Boolean = Features.VOICE_COMMANDS): Boolean = featureOn && enabled
}

/** What a new install's first run leaves behind. Absent in older settings: nothing. */
@Serializable
data class FirstRunSettings(
    /**
     * The known apps on the phone got their styles ([AppProfiles.defaultsFor]). Once only: a
     * style the user removed afterwards stays removed, whatever the introduction is asked next.
     */
    val appStylesGiven: Boolean = false,
    /**
     * The speech recognition chosen for this phone whose model is still on its way, by its
     * [app.amethyst.core.engine.EngineOption] name; the recognition in [standIn] hears the
     * dictations until then (Android's, in settings from 0.33, where [standIn] is absent).
     */
    val pendingEngine: String? = null,
    /**
     * The speech recognition made active before its model was on the phone, by its option
     * name. Kept until the model is there, so its download is taken up again whenever the
     * process starts. Beside [pendingEngine], it is the stand-in's own model, fetched first.
     */
    val wantedModel: String? = null,
    /**
     * The small model Amber fetched to hear the first dictations while [pendingEngine]'s model
     * downloads, by its option name. Deleted once nothing needs it any more, unless the user
     * chose it themselves (then this is cleared). Absent in older settings: none.
     */
    val standIn: String? = null,
    /**
     * A dictation went into another app once: the nudge toward one ([app.amethyst.core.onboarding.RealAppNudges])
     * is over for good - also after the statistics, which said so before, were cleared or lost
     * their app names. Absent in older settings: false, and the statistics still tell.
     */
    val realAppReached: Boolean = false,
    /**
     * The user chose "Wait for Wi-Fi" for the introduction's choice: every first-run download
     * waits for Wi-Fi, the stand-in's small model too ([app.amethyst.core.onboarding.FirstRun.anyNetwork]).
     * Absent in older settings: false.
     */
    val wifiOnly: Boolean = false,
)

/**
 * What the user tells Amber about their words, edited under Settings -> Text. On the phone
 * only, like every setting, and never logged.
 */
@Serializable
data class WordsSettings(
    /**
     * Names and terms to spell right ("Anna Lüdtke", "Kubernetes"), in the user's order:
     * Whisper's and a server's prompt and the cleanup get them; see [OwnWords].
     */
    val own: List<String> = emptyList(),
    /**
     * Punctuation said as a word becomes the mark ([app.amethyst.core.text.SpokenPunctuation]);
     * on by default, also for settings from before it.
     */
    val spokenPunctuation: Boolean = true,
) {
    /** The prompt for a speech recognition, or null without words. */
    fun hint(): String? = OwnWords.hint(own)
}

/** What a recording does around itself, under Settings -> Recording; everything off by default. */
@Serializable
data class FeedbackSettings(
    /** A short, quiet tone when the microphone is open and when the recording ends. */
    val sounds: Boolean = false,
    /** Music and videos pause while the microphone is open (transient audio focus for the recording only); on unless the user turned it off. */
    val pauseMedia: Boolean = true,
)

/**
 * What Amber keeps of what was dictated. With [securityMode] on, nothing anyone could read
 * later; see [app.amethyst.core.privacy.SecurityMode].
 */
@Serializable
data class PrivacySettings(
    val securityMode: Boolean = false,
    /**
     * How long the history of recent dictations keeps one ([app.amethyst.core.history.DictationHistory]);
     * never in the security mode. A new install: a day. Settings from before schema 15: off,
     * and offered once ([historyOffer]).
     */
    val history: app.amethyst.core.history.HistoryKeep = app.amethyst.core.history.HistoryKeep.DAY,
    /** Whether Home still offers the history to an install from before it ([app.amethyst.core.history.HistoryOffer]). */
    val historyOffer: Boolean = false,
)

/** How the app itself looks. */
@Serializable
data class UiSettings(
    /**
     * Light or dark. The default follows the phone, also for settings from before the choice:
     * until then Amber was dark on every phone.
     */
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Home's card asking to uninstall the old Amber was dismissed ([app.amethyst.core.onboarding.OtherAmbers.notice]). */
    val oldAmberDismissed: Boolean = false,
    /** Home's row for the maker's extra battery step was marked done ([app.amethyst.core.onboarding.SwitchOnPlan.batteryExtraShown]). */
    val batteryExtraDone: Boolean = false,
)

/** Whether Amber's own screens are light or dark. The bubble and its quick menu keep their colours. */
@Serializable
enum class ThemeMode {
    /** As the phone is set. */
    SYSTEM,
    LIGHT,
    DARK;

    /** Dark screens? [systemDark]: the phone is in its dark theme. */
    fun dark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

@Serializable
enum class FallbackMode {
    /** The best local model that is ready: Parakeet, then Whisper. */
    AUTOMATIC,

    /** A failed server is a failed dictation. */
    OFF,

    /** The engine in [FallbackSettings.engineId], if it is allowed and ready. */
    ENGINE,
}

@Serializable
data class FallbackSettings(
    val mode: FallbackMode = FallbackMode.AUTOMATIC,
    val engineId: String? = null,
    /**
     * A local fallback recognizes the recording while a server engine records, so its text is
     * ready the moment the server fails or hangs ([app.amethyst.core.engine.ReadyFallback]).
     * Off by default: it costs the phone's processor and battery on every dictation.
     */
    val prepare: Boolean = false,
)

/** The statistics: kept on this phone only, without text or audio. */
@Serializable
data class StatsSettings(
    val keep: Boolean = true,
    /** What "time saved" compares with; 40 words a minute is a typical phone typist. */
    val typingWpm: Int = 40,
)
