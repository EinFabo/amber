# sayEmber

Voice dictation for Android that writes into **any** app - local-first, with swappable speech
recognition engines and a visible trust level on every dictation.

In the spirit of Wispr Flow, but with a different stance: not a black box in the cloud - you
decide per dictation where your voice goes, and the app tells you.

## Install

1. Download `embersay-<version>.apk` from the newest entry under
   [Releases](../../releases/latest). Android 9 or newer.
2. Open it on the phone and allow installing from that source once.
3. Open sayEmber and follow the setup: allow the microphone, turn on the accessibility service.
4. Tap into any text field - the amber bubble appears. Tap it, speak, tap again.

Before installing, you can [check the APK's signature](#verifying-a-release-apk). sayEmber tells
you when a newer release is out; see [Updates](#updates).

Out of the box sayEmber recognizes speech **on the phone** (Android's speech recognition). Better
local models (Whisper, Parakeet) can be downloaded inside the app; server engines (Groq,
OpenAI, Tinfoil, your own server) need an API key you enter under *Engine*.

## Where to look

| You want to … | Look at |
|---|---|
| understand what the app does | the next sections of this README |
| know what is planned or broken | [`docs/OPEN.md`](docs/OPEN.md) |
| change logic (engines, text insertion, settings) | `core/` - plain Kotlin, unit-tested |
| change UI, bubble, accessibility, audio | `app/` - the Android side |
| build, test, sign | [Building](#building) and `tools/` |
| see what changed per version | [Releases](../../releases) and `git log` |

## How it works

A **bubble** appears as soon as you tap into a text field and disappears afterwards. Tap, speak,
done: the text is typed straight into the field at the cursor. No keyboard switch, no
clipboard.

The bubble is a `TYPE_ACCESSIBILITY_OVERLAY` of the accessibility service - which is why sayEmber
needs **no** "display over other apps" and **no** `SYSTEM_ALERT_WINDOW`.

Controls:

- **Tap** starts a dictation; tap again to stop and send it. A pause does not end it unless
  switched on under Settings → Recording (advanced).
- **Hold** opens the quick menu: four actions fanned out toward the middle of the screen. Slide
  toward one and let go to run it; let go in the middle to close it. At rest: insert the last
  dictation again, copy it, switch the cleanup off or on for this app, hide the bubble here.
  While listening: cancel, send as spoken (without the cleanup), start over. While the text is
  being written: cancel, keep it as heard.
- **Drag** moves the bubble at any time, even mid-dictation. Let go, it docks at the nearer
  left or right edge - a sideways fling throws it to the other one. Where you let it go is
  its place, with or without a keyboard: it does not move by itself, except off the keys
  when its place is where the keyboard opens - unless Bubble → "Allow over the keyboard" is on.
- **Voice commands** ("zurück", "öffne WhatsApp", "zehnmal runter") are built but hidden in
  this version: no settings row, no double tap, and no command is carried out - also not for
  someone who had them on before. The code stays as the base of a later phone remote-control mode; one switch in `:core`
  (`Features.VOICE_COMMANDS`) brings them back. Android 17's Advanced Protection takes the
  accessibility service - and so the bubble - away from every app that is not an
  accessibility tool, sayEmber included.

Look: fire, kept minimal. A flat amber disc with one dark glyph - a flame at rest, three level
bars while listening, with a few sparks rising off the disc as loud as you speak ("Ember").
While the text is being written a spark runs around the rim; when it is in, a tick and one
short burst of sparks ("Fuse"). Failure turns the disc red and puts the sparks out. Nothing
moves at rest. The sparks fly in a second overlay window that takes no touches.

The app itself ("Hearth"): the engine and where it sends your voice, the flame, a row with
today's numbers that opens the statistics, and a test field. Settings are a short grouped list, each row an icon and its
state in a few words. A new install sees only the simple ones - recognition, cleanup, bubble
and apps (each app's style, and where the bubble is hidden), then appearance and "About sayEmber",
the page for what is no setting: version and updates, statistics, diagnostics, licenses and the
introduction. One "Advanced settings" switch shows the rest: when the server fails, recording,
text (filler words, commas, how the text is inserted) and reliability, and on the Cleanup page
the own addition and the system prompt. Which row is which is one table in `:core`
(`SettingsLayout`). Each page starts with what matters; longer
explanations wait behind "Learn more".

**Statistics** are counted on the phone only - words, dictations per app, where the voice
went, the wait after stopping per engine, days in a row, an estimate of the server bill - from
counts and timings, never the text or audio (`noBackupFilesDir/stats/dictations.jsonl`). Time
saved compares typing at 40 words a minute (adjustable) with speaking plus waiting.

## Engines

| Engine | Trust | Status |
|---|---|---|
| Android (on device) | `ON_DEVICE` | ✅ stage 1 |
| Groq, OpenAI, or your own server (Speaches, LocalAI, whisper.cpp) - one shared server backend | `CLOUD` | ✅ stage 2 |
| Tinfoil via `inference.tinfoil.sh`, attestation verified, connection bound to the verified key | `ENCLAVE_VERIFIED` | ✅ 0.7 |
| Whisper locally through whisper.cpp with the FUTO models (Multilingual-74, 82 MB, and more) | `ON_DEVICE` | ✅ 0.2 |
| Whisper large-v3-turbo locally, ACFT fine-tune: the encoder stops at the end of the speech - as accurate as the stock model, about three times faster on short dictations | `ON_DEVICE` | ✅ 0.16 |
| Parakeet TDT 0.6B v3 locally through sherpa-onnx: near Whisper large-v3 accuracy at small-model speed, 25 European languages | `ON_DEVICE` | ✅ 0.10 |
| Claude (Haiku 5.5, Sonnet 5.5) through Anthropic's own Messages API - for the cleanup only, it has no speech recognition | `CLOUD` | ✅ 0.32 |

**Recognized while you speak.** Longer dictations are cut at natural pauses, and every
finished part is recognized in the background while you keep talking - each with the text so
far as context, in the language the first part was spoken in. When you stop, only the last
part is left, so the wait no longer grows with the length of the dictation.

**Whisper and languages.** Whisper gets a list of languages (default: German and English) and
detects per dictation which of them was spoken. A single fixed language forces Whisper to
*translate* everything else into it - English speech used to come out German. Several
languages inside one dictation are beyond Whisper; it picks the dominant one.

**One server backend.** Tinfoil, Groq, OpenAI and your own server all go through the same
code: the OpenAI audio endpoint for recognition, the chat endpoint for the cleanup and the
writing style per app. Claude is the one exception: it cleans up only, in Anthropic's own
Messages API, with the same prompt and checks. What differs lives in a provider catalog (`ServerProviders`): the
models each one offers, their prices for the cost estimate, and whether the address is fixed.
Known providers get pickers; an own server gets free fields, and `http://` works there for
addresses in your own network only. An own server that is an sayEmber PC or sayEmber Server lists
its models itself (`GET /v1/models` with an `amber` object), and gets pickers too; the list is
kept on the phone, so it also works offline. When the list says it takes Ogg Opus
(`amber.audio`), recordings go up compressed - about a seventh to a tenth of the WAV, encoded
on the phone with Android's own codec from Android 10 - and as WAV wherever that fails.

**sayEmber never claims more trust than it can prove.** An enclave engine only shows
`ENCLAVE_VERIFIED` once its attestation has actually been verified. Your voice is never
detoured to a less private place. The one fallback goes the other way: if a server cannot be
reached, a downloaded local model recognizes the recording instead of it being lost - shown
as it happens, and switchable under Engine.

### Tinfoil: what "Enclave verified" means

Tinfoil runs its models in confidential VMs (Intel TDX, AMD SEV-SNP) behind a router that is
itself an attested enclave. Before sending, sayEmber verifies the router with Tinfoil's own
verifier (`tinfoil-go/mobile`, bound with gomobile as `app/libs/tinfoil-mobile.aar`): the
hardware quote up to the chip vendor's root, the signed release of
`tinfoilsh/confidential-model-router` in the Sigstore transparency log, matching
measurements, a fresh attestation. The recording then only travels over a connection bound to
exactly the TLS key from the attestation (certificate pinning). If verification fails,
**nothing** is sent - no silent fallback to plain HTTPS. The engine screen shows under
"Enclave verification" exactly what was proven.

## Layout

```
core/   pure Kotlin/JVM - engine layer, text splicing, insertion chain, VAD, microphone
        routing, keyboard policy, settings schema, diagnostics log   → unit tests
app/    Android - bubble, accessibility adapter, capture, whisper.cpp JNI, Compose UI
docs/   open items (OPEN.md), the 512 px app icon, and the historical plan, audit and design notes
tools/  build helpers: native AARs, reference and type checks, release signing, git hooks
```

The split is not cosmetic but the project's ground rule: **everything that can go wrong
belongs in `core`.** There it runs without an Android SDK or a device, so it is testable.
`app` keeps only what strictly needs a platform API - finding the focused node, `AudioRecord`,
the overlay window.

Two real bugs surfaced that way before the first build: the cursor was set before checking
whether the write had landed at all, and an empty text field (`text == null`) counted as
unreadable - dictating into an empty field would never have worked.

### Inserting into other apps

`ACTION_SET_TEXT` gives the best result but is ignored by WebViews, games and some
cross-platform toolkits - sometimes while reporting success. Hence:

1. **COMMIT_TEXT** - from Android 13 the service types through its own input connection, like
   a keyboard. At the cursor, with undo, in WebViews too.
2. **SET_TEXT** - read the field, splice at the cursor, write back, **read again**.
3. **PASTE** - clipboard + `ACTION_PASTE`, also verified.
4. **CLIPBOARD_ONLY** - copy and tell you.

Steps 3 and 4 only run with the "Use the clipboard if needed" setting (default: on; always off
in the security mode). Switched off, the clipboard stays untouched, and a dictation no field
accepts is kept word for word in the diagnostics.

What worked in which app is remembered. You see one stumble per app, never a recurring one.

### Whisper through the bubble as fast as in the app

Android schedules a keyboard app like the foreground app while it computes
(`BIND_SCHEDULE_LIKE_TOP_APP`), but not an accessibility service. Through the bubble Whisper
therefore ran on small cores at low clock, and recognition took several times longer. Three
countermeasures:

1. **Persistent compute threads.** whisper.cpp otherwise creates new threads for every compute
   step, several hundred per dictation. A new thread has no load history and lands on a small
   core. `app/src/main/cpp/patch-whisper.cmake` gives whisper.cpp a persistent thread pool that
   sleeps between dictations.
2. **High thread priority** for the Whisper thread; the pool inherits it.
3. **Performance hint session (ADPF, Android 12+)** across all compute threads while a
   recognition runs: Android raises clocks and prefers big cores.

The diagnostics show per dictation the CPU group, priority, pool size and whether the boost
ran.

### Microphone in the background

From Android 11 an app in the background may only record with while-in-use access - yet the
bubble is tapped while another app is in front. sayEmber takes two routes (`MicrophoneRouter`):

1. **Directly** in the accessibility service's process, from Android 11. Android binds an
   accessibility service with `BIND_INCLUDE_CAPABILITIES` and
   `BIND_FOREGROUND_SERVICE_WHILE_AWAKE`, so the process holds while-in-use microphone access while the screen is on. `MicForegroundService`
   (type `microphone`) runs only while a recording does - its notification says "Recording…",
   with a Stop button. Android may refuse it from the background; the recording goes on without
   it.
2. If the direct start delivers only silence for its first 300 ms, or Android refuses the
   recorder, `MicProxyActivity` steps in - a 1×1-pixel transparent window that is in the
   foreground by definition. Nothing was recorded but silence, so nothing is lost.

Route 2 kicks in automatically when route 1 fails. On Android 9 and 10 the bubble always takes
route 2, as it did before: nothing shows that the accessibility binding gives the microphone
there. Logcat says per dictation which route it took and why
(`microphone route: direct+service - ...`), and so does the dictation's line in Diagnostics.

## Building

```bash
git clone --recursive <url>     # whisper.cpp, sherpa-onnx, tinfoil-go and their dependencies are submodules (third_party/)
git submodule update --init --recursive   # without --recursive, and after every pull that moves a pin
./gradlew :core:test            # runs anywhere, no Android SDK
python3 -I tools/check_refs.py  # imports, R.* ids, manifest classes
tools/build-tinfoil-aar.sh      # Tinfoil's verifier as an AAR (Go + NDK 27.1.12297006; same bytes every run;
                                #   ANDROID_NDK_HOME and OUT=<path> are honoured) - again whenever the script changes;
                                #   builds from third_party/tinfoil-go, downloads nothing; a Go that is already the
                                #   pinned version (go env GOVERSION) is used as is, GOTOOLCHAIN=local forces that
./gradlew :app:assembleDebug    # needs an Android SDK
./gradlew :app:testDebugUnitTest --tests app.amethyst.ui.Screenshots
                                # renders the main screens and the icon PNGs (Robolectric)
                                # into app/build/screenshots - screenshots, layout check

tools/setup-android-sdk.sh      # fetch an SDK and build, if there is none
tools/sign-release.sh           # release APK, signed on the signing host (see Releases)
```

`settings.gradle.kts` only includes `:app` when an SDK is found (`ANDROID_HOME`,
`ANDROID_SDK_ROOT` or `sdk.dir` in `local.properties`), or with `-Pamethyst.withApp=true`.
Without an SDK `:core` stays fully buildable instead of breaking the whole build.

The native code is built from source: whisper.cpp, and sherpa-onnx without its text-to-speech
part (no espeak-ng, no piper) together with every library it compiles in, all from the pinned
submodules in `third_party/`. ONNX Runtime comes from Maven Central
(`com.microsoft.onnxruntime:onnxruntime-android`); sherpa-onnx is compiled against the headers
and `libonnxruntime.so` from that same AAR. CMake downloads nothing.

Every push builds a debug APK in GitHub Actions and stores it as the `embersay-debug-apk`
artifact.

After cloning, enable the repository's git hooks once, and let checkouts and pulls move the
submodules to their pinned commits as well:

```bash
git config core.hooksPath tools/hooks
git config submodule.recurse true
```

## Releases

The version lives in `app/build.gradle.kts` (`versionName`, `versionCode`). A release is:

1. Bump both numbers, commit as `sayEmber <version>: <what changed, in a few words>`.
2. `tools/sign-release.sh` with the GitHub release key's settings - its `SIGN_PROPERTIES`,
   `SIGN_CERT_SHA256` set to the fingerprint below and `SIGN_OUTPUT=embersay-github.apk` (see the
   top of the script) - builds the release APK, has it signed on the signing host and checks
   the signature.
3. Tag `v<version>` and publish a GitHub release with the APK attached as
   `embersay-<version>.apk`; the notes say what changed in plain words, and give the APK's
   SHA-256 and the signer's fingerprint (see below), so a download can be checked.

## Verifying a release APK

GitHub releases are signed with the GitHub release key, whose certificate is `CN=Amber` (made
before the rename). Its SHA-256 is:

```
c3f69e720b6f195fc0b45dd538a0844e02c196e73b2909fc88d959be96d68e11
```

Check an APK before installing it, with `apksigner` from the Android build-tools:

```bash
apksigner verify --print-certs embersay.apk | grep "certificate SHA-256"
```

It must print exactly this one signer. Android also refuses an update signed with any other
key: a build from this source signed with another key works the same, but cannot update an
sayEmber signed with this one, nor the other way round.

## Reproducible builds

A release after 0.31.0 can be rebuilt from its tag and compared with the published APK: the
build is designed to give the same bytes on every machine, and the published APK is exactly
that build plus a signature (`tools/sign-release.sh` signs it as built, without aligning it
again, and prints the unsigned APK's SHA-256). Build with a JDK 21 (CI uses Temurin 21), the
NDK and CMake versions named in `app/build.gradle.kts`, and Go for the Tinfoil AAR:

```bash
git clone --recursive https://github.com/EinFabo/amber && cd amber
git checkout v<version> && git submodule update --init --recursive
tools/build-tinfoil-aar.sh
./gradlew :app:assembleRelease
pip install apksigcopier
export PATH="$ANDROID_HOME/build-tools/35.0.0:$PATH"   # apksigcopier runs apksigner from PATH
apksigcopier compare embersay-<version>.apk --unsigned app/build/outputs/apk/release/app-release-unsigned.apk
```

`apksigcopier compare` copies the signature of the downloaded `embersay-<version>.apk` onto the
rebuilt APK and checks that the result is the downloaded file: no output and exit code 0 mean
the published APK is this source and nothing else. It needs `apksigner` from the Android
build-tools on `PATH` (without it, it fails with an error rather than a verdict). This is also
how F-Droid can rebuild sayEmber and still ship it with this signature.

`tools/check-reproducible.sh [<git ref>]` checks the build itself: it clones a commit twice,
into directories at different paths, builds the unsigned release APK in each and prints
`reproducible: <sha256>`, or the entries that differ. That proves it on one machine. CI prints
the unsigned release APK's SHA-256 on every push; the same SHA-256 from a local build of that
commit is the check across machines.

## Updates

An sayEmber from a GitHub release asks GitHub at most once a day, when its screen opens or its
accessibility service starts, whether a newer release is out: one request for
`https://api.github.com/repos/EinFabo/amber/releases/latest`, without an account or any ID.
GitHub sees the IP address, that sayEmber asks, and its version - nothing else is sent. A check
that got no answer at all (offline, a timeout) is tried again after an hour. A newer
release shows as one notification and as a card on the home screen, both leading to its
release page; downloading and installing stay up to you. Switch the check off under
Settings → About sayEmber → Updates. A build signed with any other key never checks: its updates come from
where it was installed.

## Contributing

Commits and pull requests carry the human author only - no AI co-author or session
trailers. The `commit-msg` hook in `tools/hooks` enforces that. Project rules are in
[`CLAUDE.md`](CLAUDE.md): English everywhere (the app also in German), logic that can go wrong belongs in `core`.

## Checking on a device

```bash
adb install -r app-debug.apk
adb logcat -s sayEmber:V     # states, chosen insertion strategy, latencies, keyboard, Tinfoil
```

The order is deliberate - it isolates failures instead of mixing them:

1. Open the app, allow the microphone.
2. **Test dictation** in the app's test field. sayEmber is in the foreground here, where
   microphone access is never refused, and the target is an ordinary input field. If this
   works, microphone, engine, normalization and insertion are fine.
3. Turn on the accessibility service → the bubble appears and can be dragged.
4. Bubble in WhatsApp, Chrome and Gmail. The **diagnostics** show per dictation the engine,
   latency, insertion method and target app.
5. Add your own engine → **"Test connection"** shows the latency without you having to speak.
6. Reboot without opening the app, tap the bubble → it records directly
   (`microphone route: direct+service` in logcat); if the ROM blocks that, the proxy activity
   steps in (`microphone route: proxy+service`; always on Android 9 and 10). This is where
   vendor ROMs are most likely to get in the way.

If step 2 works and step 4 does not, the problem is insertion, not recognition. If step 2
already fails, it is the microphone or the engine - and the diagnostics say which.

## When something is in the way

The bubble can be switched off in the settings without touching the accessibility service -
the test field keeps working. A dictation also has a hard upper limit, so a hanging
recognizer or a silent server cannot keep the bubble spinning forever.

## Not in yet

Command mode on selected text · dictionary and snippets · encrypted history. Open items and their state: [`docs/OPEN.md`](docs/OPEN.md).

## License

sayEmber is free software under the [Apache License 2.0](LICENSE). What it is built from, and the
licenses of the speech models it can download, are listed in [`NOTICE`](NOTICE) and in the app
under Settings → About sayEmber → Licenses.
