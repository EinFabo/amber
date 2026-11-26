#!/usr/bin/env bash
# Prints what the focused input field on a phone reports to an accessibility service: text,
# hint, "showing hint", cursor, input type, extra data and offered actions (hex ids, see
# AccessibilityNodeInfo.ACTION_*). It runs as shell through app_process with
# FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES, so sayEmber's service stays bound - unlike
# `uiautomator dump`, which suspends it and loses the bubble's field.
#
#   tools/field-probe.sh [-s SERIAL]
#
# Needs an Android SDK (ANDROID_HOME, or sdk.dir in local.properties) and javac. Set ADB to
# another adb (e.g. Windows' adb.exe from WSL); a path for it to push is converted with wslpath.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties" 2>/dev/null)}"
ADB="${ADB:-adb}"
PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)/android.jar"
D8="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)/d8"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
javac -source 8 -target 8 -nowarn -Xlint:-options -XDsuppressNotes -bootclasspath "$PLATFORM" -d "$WORK/classes" "$ROOT/tools/field-probe/FieldProbe.java"
"$D8" --min-api 28 --lib "$PLATFORM" --output "$WORK" "$WORK"/classes/*.class

DEX="$WORK/classes.dex"
if [[ "$ADB" == *.exe ]]; then
    # Windows' adb reads Windows paths only, and not from inside WSL's file system.
    WIN_TMP="$(wslpath "$(cmd.exe /c 'echo %TEMP%' 2>/dev/null | tr -d '\r')")"
    cp "$DEX" "$WIN_TMP/fieldprobe.dex"
    DEX="$(wslpath -w "$WIN_TMP/fieldprobe.dex")"
fi
"$ADB" "$@" push "$DEX" /data/local/tmp/fieldprobe.dex >/dev/null 2>&1 || { echo "adb push failed" >&2; exit 1; }
"$ADB" "$@" shell CLASSPATH=/data/local/tmp/fieldprobe.dex app_process / FieldProbe
