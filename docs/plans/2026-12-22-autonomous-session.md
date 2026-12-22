# sayEmber: a 20-hour autonomous session (features, review, polish)

This file is the whole brief. You are Claude Code on a machine that has never seen this
project. You work for about 20 hours without anyone answering questions, with several agents,
and everything you change reaches the owner as **local git branches, handed over in one bundle
file** (section 2). This machine has no GitHub login and needs none. Read this file to
the end before you start.

## 0. What sayEmber is (two minutes)

sayEmber is an Android dictation app: a small amber **bubble** appears at a text field in any
app; tap, speak, tap again, and the text is typed in. Speech recognition runs on the phone
(Android's own, Whisper, Parakeet) or on a server the user picks (Groq, OpenAI, Tinfoil's
enclave, an own server). An optional **cleanup** (a language model) tidies the text, with a
style per app. Holding the bubble opens a **quick menu** of four actions. The app is in a
closed Play Store test and heads for a public launch. Read `README.md` and `CLAUDE.md` first,
then `docs/GLOSSARY.md`.

The aim of this session, in this order:

1. a few features the app needs before and soon after launch (section 4),
2. a reworked quick menu editor (section 5),
3. a full review of code and product, and polish from it (sections 6 and 7),

judged throughout by one question: **does a normal user understand each screen at once, and
does anything frustrate them?**

## 1. Setup on this machine

```bash
git clone --recurse-submodules https://github.com/EinFabo/amber.git sayember
cd sayember
git checkout amber                      # the working branch; main is far behind, ignore it
git config core.hooksPath tools/hooks   # strips AI attribution lines from commits
git config submodule.recurse true
git submodule update --init --recursive
```

Toolchain (as in `.github/workflows/android.yml`; read it if a step fails): JDK 21, Android SDK
with `platforms;android-36`, `build-tools;35.0.0`, `ndk;27.1.12297006`, `cmake;3.22.1`
(`tools/setup-android-sdk.sh` may help), Go 1.27.3 for `tools/build-tinfoil-aar.sh`, Python 3,
nothing else: no GitHub login, no `gh`. Then prove the baseline is green **before you
change anything**, and write down anything that already fails:

```bash
./gradlew :core:test
python3 -I tools/check_refs.py
python3 -I tools/check_strings.py
python3 -I tools/check_listing.py
python3 -I tools/build_website.py --check
tools/build-tinfoil-aar.sh
./gradlew :app:lintDebug :app:assembleDebug
tools/typecheck-android.sh
./gradlew :app:testDebugUnitTest --tests 'app.amethyst.ui.Screenshots*'   # renders screens to PNG
```

If the toolchain cannot be set up (for example, no NDK), continue with what runs (`:core:test`,
the Python checks, `typecheck-android.sh`) and say in every branch note which checks did not run.
There is no CI for this session: nothing is pushed, so the checks you run locally are the only
ones. Run the full set on every branch before you call it done.

## 2. Hard rules

**No phone, no emulator, no adb.** Everything is proven by unit tests in `:core`, by the checks
above, and by **rendered screenshots** (`app/src/test/kotlin/app/amethyst/ui/Screenshots.kt`,
Robolectric with native graphics, English and German, dark and light; output in
`app/build/screenshots*`). Add a screenshot test for every screen you add or change and look at
the PNGs yourself (read them as images) before you call a UI done. What only a phone can prove
goes on the test list for the owner (section 8), never as "verified".

**Project rules** (`CLAUDE.md` is binding; the short form):
- App text in English (`values/`) **and** German (`values-de/`), plain words from
  `docs/GLOSSARY.md` ("speech recognition", never "engine" in the UI). German uses "du".
  No sentence in a screen's code: `:core` returns values, `Texts.kt` words them.
- Logic that can go wrong lives in `:core` (pure JVM, unit-tested, test first); `:app` only
  holds what needs Android.
- Code, comments, commit messages, branch notes, docs: English.
- Settings files of existing users must keep decoding: a new field gets a default; a schema step
  (`AmethystSettings.SCHEMA_VERSION`) only when data moves, with a test that decodes the old form.
- Store listing (`fastlane/metadata/android`): Play's limits, glossary words, "du", no " - ";
  `tools/check_listing.py` must pass. Privacy texts and `website/` stay in step
  (`tools/build_website.py`).

**Git (local only):**
- **Never push, never add a remote, never log in anywhere.** `git fetch origin` (read-only, the
  repository is public) is allowed.
- Each piece of work is its own branch off `amber`, named `session/<short-topic>` (for example
  `session/quick-menu-editor`, `session/review-texts`). Never commit to `amber` or `main`
  themselves and never merge branches into them: the owner merges.
- Each branch has a **branch note**: the body of its first commit says what the user gets, the
  design note where section 4 asks for one, the checks run (and any that could not run), and
  "Decisions to check". The same note goes into the final report (section 8).
- Before a branch is done, rebase it onto the newest `amber` (or onto the branch it builds on)
  and run the checks again, so the owner can merge it as it is.
- **No AI attribution anywhere**: no `Co-Authored-By: Claude`, no `Claude-Session:`, no
  "Generated with Claude Code" in commits, branch notes or docs. The commit hook strips the first
  two; you avoid all three.
- No releases, no version bumps, no tags, no store uploads, no changes to signing, CI secrets
  or `website/` deployment. The owner releases.
- Commit messages: one line saying what the user gets, in the project's style (see `git log`),
  then a short body if needed.
- A branch that depends on another one is based on that branch, and its branch note says so in
  its first line.

**Agents:**
- Use subagents for independent work (one feature, one review area). Each implementing agent
  works in its **own git worktree** and must start it with `git fetch origin && git reset --hard
  origin/amber` (worktrees otherwise start on `main`, which is far behind) - or on the branch it
  builds on.
- Every implementing agent's prompt carries sections 2 and 3 of this file verbatim.
- After each feature, a **separate** agent that did not write it reviews the branch's diff
  (`git diff amber...session/<topic>`) against this file and the project rules, and the fixes
  go into the same branch before it counts as done.
- Do not run more than about four agents at once that build Gradle: they fight over the cache
  and memory. Reviews that only read can run wider.

**Privacy of this run:** no API keys exist on this machine and none are needed. Do not create
accounts, do not call paid APIs, do not send the app's code or texts to outside services. Web research is
fine.

## 3. What "polished" means here (the bar for every change)

**Understanding and frustration** - the reason for this session:
- Every screen says in its first line what it is for; the most common action is the most
  visible. Longer explanations wait behind "Learn more", as elsewhere in the app.
- Every action has visible feedback; every error says what happened and what to do next, in
  the user's words, never a code or an exception name.
- Nothing is lost without a way back (undo, confirmation only for what cannot be undone).
- Defaults work without setup; advanced options stay behind the "Advanced settings" switch
  (`SettingsLayout` in `:core`).
- No dead ends: every empty state says how to fill it.

**Android quality** (Material 3, Android core app quality guidelines):
- Touch targets at least 48 dp; text at 200 % font size still fits (check a German screenshot
  with large font); contrast at least 4.5:1 for text in both themes.
- Back always does what the user expects; no work lost on rotation or process death.
- Light and dark theme both look intended.
- No gesture is the only way to do something: whatever can be dragged can also be done by taps
  (WCAG 2.2, 2.5.7).

**No AI red flags** - neither the app nor the repository may look machine-made or careless:
- UI: no sparkle/magic-wand icons for the cleanup, no emoji in texts, no "AI-powered",
  "seamless", "effortless", "unlock", "elevate", "harness"; no gradients or glow for their own
  sake; no exclamation marks in normal messages; no filler sentences that say nothing.
- Texts: short, concrete, the same word for the same thing everywhere (glossary).
- Code and docs: no comments that restate the code, no "This function ...", no leftover TODOs,
  no dead code, no placeholder names; branch notes say what changed and why in plain sentences.
- Store and policy: nothing that a Play reviewer reads as deceptive (claims the app cannot
  prove, permissions without a visible reason, data use the privacy texts do not name).

## 4. Features (phase B)

Research each one briefly before building (how Android and comparable apps do it, current
Play rules), write a short design note into its branch note, then build test-first.
Sizes are guesses; if a feature grows past twice its size, ship the part that stands on its own
and put the rest on `docs/OPEN.md`. The order is the priority.

**B1. Quick menu editor rework** - section 5 (the largest UI item; start it first).

**B2. Tell the user when Android 17's Advanced Protection took the bubble** (1-2 days).
Advanced Protection turns off accessibility services that are not accessibility tools, so the
bubble vanishes without a word. Detect it (research the API; `AdvancedProtectionManager` on
Android 17, guarded by SDK level), and show a card on Home that says why the bubble is gone and
what still works. Wording in both languages, no blame, one clear next step. Unit-test the
decision in `:core`; screenshot the card.

**B3. Quick Settings tile and app shortcut** (3-5 days). A second way to start a dictation
without the bubble: a tile in Quick Settings and a long-press shortcut on the launcher icon.
Research what a tile may start from the background on Android 14+ (foreground service and
microphone rules) and what happens without a focused text field (the result goes to the
clipboard with a short message, or the history - choose, and say why in the branch note). Update the
privacy texts only if what is recorded or sent changes (it should not).

**B4. "Use as spoken" after the text is in** (1-2 days). Today the quick menu offers "send
without the cleanup" only while recording or working. Add an idle action that replaces the
last cleaned-up insertion with the recognized text as spoken (the undo path already knows the
last insertion; reuse it). Shown only when the last dictation was cleaned up and is still
replaceable. It becomes a choice in the quick menu editor.

**B5. Banking and payment apps left out from the start** (1 day). A built-in list of well-known
banking, payment and password-manager apps (package names, in `:core`, unit-tested) where the
bubble is hidden by default; the user can still turn it on per app. Existing users keep their
choices; only apps without a stored choice get the default.

**B6. Settings export and import as a file** (4-6 days). The user saves settings, app styles,
own words and the quick menu to a file (Android's file picker, no permission) and reads it back
on a new phone. Never in the file: API keys, history, recordings, diagnostics, statistics,
models. Import shows what it will change and asks once; a file from a newer version imports what
it knows and says what it skipped. Format and validation in `:core` with tests, including a
damaged and a hostile file (huge, wrong types, unknown fields). Leave `allowBackup` as it is.
The privacy texts say what the file holds.

**B7. Snippets** (3-4 days). The user saves short texts under a spoken keyword ("my address");
saying the keyword alone as a dictation inserts the text. Matching in `:core` (case, filler
words, both languages; never inside a longer sentence), tests first. A page under Advanced
settings with add, edit, delete and an empty state that explains it in one line.

**B8. Translate as a style** (2-3 days, only if B1-B7 are in review). A cleanup style "in
English" / "in German": the guard that rejects translations (`ChatCleanup` plausibility) gets
an exception for this style only, and the style is shown only when a cleanup is set up.

Not in this session (need a phone or measurements): live text while speaking, Parakeet hotwords,
mixed languages within a sentence, a Bluetooth headset button, a QR scanner, cleanup on the
phone, editing by voice, a subscription. Do not start them.

## 5. The quick menu editor (B1)

**Today:** Settings → Bubble → Quick menu (advanced only) is a list of four rows "Top / Place
2 / Place 3 / Bottom", each opening a dialog with radio rows of every action
(`app/src/main/kotlin/app/amethyst/ui/screen/QuickMenu.kt`; logic in
`core/src/main/kotlin/app/amethyst/core/bubble/QuickMenuLayout.kt`, `QuickActions.kt`; the
earlier design is `docs/plans/2026-11-10-quick-menu-editor.md`). It works, but the user cannot
see the menu they are building: "Place 2" means nothing until they hold the bubble. Goal: **you
see the menu as it will appear, and you change it by tapping on it.**

Research first (an hour at most), then design: how Android 16's Quick Settings editor lets you
tap a tile and then tap a place (no drag needed); how iOS Control Center and launchers edit a
fixed set of slots; Material 3 guidance for bottom sheets and selection; WCAG 2.2 2.5.7
(dragging must have a single-tap alternative; technique G219: move up/down buttons) and the
Android pattern of custom accessibility actions ("Move up", "Move down", "Move to position N")
so the editor is not drag-only. Write what you took from each into the branch note.

What it should become (the builder may improve on it with reasons):
- **A live preview at the top**: the bubble at a screen edge with its four buttons fanned out
  exactly as the real menu draws them (reuse `MenuGlyphs` and `QuickMenuGeometry`, do not draw a
  second version), labels next to the buttons, on a calm stand-in of a phone screen. A switch
  "Left edge / Right edge" mirrors it, since users dock on both sides.
- **Edit by tapping the preview**: tap a button in the preview (or its row below) to select it;
  a bottom sheet lists every action with its glyph, a one-line explanation of what it does, and
  where it already is ("now at place 3" - choosing it swaps the two, as today) plus "Empty".
- **Reorder without dragging**: in the list under the preview, each row has visible move
  up / move down buttons (48 dp), and the same as custom accessibility actions. Dragging may be
  added on top, never instead.
- **The fixed menus shown, not hidden**: small tabs or a segmented control "At rest / While
  listening / While writing" that show the other two menus read-only, with one line why they
  are fixed. This answers "why can't I change Cancel?" before it is asked.
- **Reset to default** stays, with an undo message instead of a confirmation dialog.
- New actions from B4 appear here.
- The entry row on the Bubble page shows a small version of the preview or the four glyphs.
- Both themes, both languages, 200 % font: screenshot tests for each state (default, custom,
  an empty place, the sheet open, left and right edge, German with large font).
- Logic that is new (reorder, swap, mirroring order if any) goes into `QuickMenuLayout` with
  tests; the stored format (`BubbleSettings.quickMenuIdle`) stays as it is.

## 6. Reviews (phase C)

Run these as parallel read-only agents after the features are on their branches (or alongside, on areas
no feature touches). Each writes its findings to a file under `docs/reviews/2026-12-<day>-<area>.md`
on one branch per area (`session/review-<area>`): finding, where (file:line or screen), why it matters to a user, the fix,
size. Findings that are wrong once checked are dropped, not reported. Severity: **must** (bug,
data loss, crash, privacy, policy), **should** (frustration, confusion), **nit**.

1. **Code: dictation path** - recording, recognition, splitting, fallback, insertion, undo,
   history (`app/.../dictation`, `capture`, `insert`, `core/.../dictation`, `audio`, `insert`).
   Races, cancellation, lost text, error handling, resource leaks.
2. **Code: bubble and accessibility service** - placement, gestures, quick menu, overlays,
   battery (work on every window event), what runs on the main thread.
3. **Code: engines and network** - servers, Tinfoil, keys, redaction in logs, timeouts, size
   caps, http rules, what happens offline and on a slow network.
4. **Code: settings, storage, migrations** - every schema step decodes old files; defaults;
   what the security mode keeps out.
5. **Tests** - what logic in `:core` has no test; tests that test nothing; flaky timing.
6. **UX walk-through by screenshots** - render every screen (add tests where screens are
   missing) in both languages and themes; for each, answer: what is it for, what do I tap
   first, what would confuse a first-time user, what is too long. Compare with Android's own
   Settings app and Material 3.
7. **Texts** - every string in both languages against the glossary and section 3 (plain,
   short, same word everywhere, no AI phrases, "du" in German); error messages say what to do.
8. **Play policy and AI red flags** - research Play's current rules (accessibility API use by
   a non-tool, prominent disclosure, microphone foreground service, data safety, AI-generated
   content policy and whether it applies) and check the app, listing and privacy texts against
   them; then the "no AI red flags" list of section 3 over the UI, the listing and the
   repository.
9. **Dependencies and build** - outdated or deprecated libraries, lint baseline entries that
   can be fixed now, warnings.

## 7. Polish (phase D)

Work the review findings: all **must**, then **should** sorted by how many users meet them,
then nits that are near code you touch anyway. Group fixes by area into branches of reviewable size
(`session/polish-<area>`, one theme per branch, under about 400 changed lines where possible). Each fix has a test where it is
logic and a screenshot where it is visible. Then a second, shorter review round over the polished
areas only (new agents) and fix what it finds. Whatever is left goes to `docs/OPEN.md` under a
new heading for this session's date, each item with where and why.

## 8. Schedule and stopping

| Hours | Phase |
|---|---|
| 0-1 | **A** Setup, green baseline, read README, CLAUDE.md, GLOSSARY, OPEN.md's newest sections |
| 1-9 | **B** Features: B1 and B2 first; B3-B7 in parallel agents; B8 only if time allows |
| 5-12 | **C** Reviews (start areas no feature touches early) |
| 12-18 | **D** Polish and the second review round |
| 18-20 | **E** Hand-over: the report, then the bundle (section 9) |

The hand-over (phase E) is one last branch, `session/report`, holding
`docs/plans/2026-12-22-session-report.md`:
- every branch in a table: name, what the user gets, checks run, depends on, **merge order**;
- each branch's note;
- what was **not** done and why;
- **a test list for the owner's phone**, grouped by branch: short steps, what should happen
  (tap X, expect Y), both languages where texts changed, light and dark where looks changed;
- open questions that only the owner can answer, most important first;
- decisions you made on your own, so they can be checked.

Rules for being stuck: if a feature needs a decision this file does not answer, choose the
option that changes least and is easiest to undo, write it into the branch note under "Decisions to
check", and move on. If a build or test breaks and you cannot fix it in about 30 minutes, leave
the branch marked `WIP` in its note with what you found and go on with the next item. Never weaken a test or a
check script to make something pass. Keep going until the time is used: when the list is done,
take the next "should" finding.

## 9. The bundle (the very last step)

When the time is used, or earlier if the session must stop, pack every session branch into one
file and check it:

```bash
git fetch origin
git bundle create ../sayember-session.bundle $(git for-each-ref --format='%(refname)' refs/heads/session/) ^origin/amber
git bundle verify ../sayember-session.bundle
git bundle list-heads ../sayember-session.bundle
```

Then tell the owner the file's full path, its size, the branch count and the merge order from
the report. The owner fetches it on his machine with

```bash
git fetch /path/to/sayember-session.bundle 'refs/heads/session/*:refs/remotes/session/*'
```

so make sure every branch is based on a commit that is on GitHub's `amber` (or on another
session branch): `git bundle verify` fails otherwise. Make a bundle after phase B too
(`../sayember-session-midway.bundle`), so a crash late in the run loses nothing.
