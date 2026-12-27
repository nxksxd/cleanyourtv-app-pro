#!/usr/bin/env bash
# Verifies a Clean Your TV macOS DMG: bundle identity, arm64 slices, minimum macOS 14.0,
# ad-hoc signature, embedded JRE, and that the app launches and keeps a visible window.
set -euo pipefail

DMG="${1:-build/macos/cleanyourtv-0.4.8-macos.1-arm64.dmg}"
APP_NAME="Clean Your TV"
EXPECTED_BUNDLE="tv.cleanyour.app.macos"

if [[ ! -f "$DMG" ]]; then
  echo "FAIL: DMG not found: $DMG" >&2
  echo "Build it on macOS with: ./gradlew :macos:app:packageDmg" >&2
  exit 1
fi

echo "== hdiutil verify"
hdiutil verify "$DMG"

MNT="$(mktemp -d /tmp/cyt-dmg.XXXXXX)"
cleanup() {
  hdiutil detach "$MNT" >/dev/null 2>&1 || true
  rm -rf "$MNT"
}
trap cleanup EXIT
hdiutil attach -nobrowse -readonly -mountpoint "$MNT" "$DMG" >/dev/null

APP="$(find "$MNT" -maxdepth 2 -name '*.app' -print -quit)"
if [[ -z "$APP" || ! -d "$APP" ]]; then
  echo "FAIL: no .app bundle inside $DMG" >&2
  exit 1
fi
echo "App: $APP"
PLIST="$APP/Contents/Info.plist"

BUNDLE_ID="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$PLIST")"
echo "CFBundleIdentifier: $BUNDLE_ID"
[[ "$BUNDLE_ID" == "$EXPECTED_BUNDLE" ]] || { echo "FAIL: bundle id $BUNDLE_ID != $EXPECTED_BUNDLE" >&2; exit 1; }

MIN_OS="$(/usr/libexec/PlistBuddy -c 'Print :LSMinimumSystemVersion' "$PLIST" 2>/dev/null || echo "0")"
echo "LSMinimumSystemVersion: $MIN_OS"
if ! awk -v v="$MIN_OS" 'BEGIN { split(v,a,"."); exit !((a[1]+0) >= 14) }'; then
  echo "FAIL: LSMinimumSystemVersion $MIN_OS is below 14.0" >&2
  exit 1
fi

EXE_NAME="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "$PLIST")"
EXE="$APP/Contents/MacOS/$EXE_NAME"
[[ -x "$EXE" ]] || { echo "FAIL: executable missing: $EXE" >&2; exit 1; }
echo "Executable: $EXE"
file "$EXE"
file "$EXE" | grep -q 'arm64' || { echo "FAIL: executable is not arm64" >&2; exit 1; }

echo "== codesign --verify --deep --strict"
codesign --verify --deep --strict --verbose=2 "$APP"
SIG="$(codesign -dv --verbose=4 "$APP" 2>&1 | grep -E '^Signature=' || true)"
echo "$SIG"
echo "$SIG" | grep -qi 'Signature=adhoc' || { echo "FAIL: expected ad-hoc signature" >&2; exit 1; }

echo "== icon"
ICON_FILE="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIconFile' "$PLIST" 2>/dev/null || true)"
echo "CFBundleIconFile: ${ICON_FILE:-<unset>}"
ICNS_IN_APP="$(find "$APP/Contents/Resources" -maxdepth 1 -name '*.icns' -print -quit || true)"
[[ -n "$ICNS_IN_APP" ]] || { echo "FAIL: no .icns icon in Contents/Resources" >&2; exit 1; }
echo "Icon: $ICNS_IN_APP ($(stat -f%z "$ICNS_IN_APP") bytes)"
file "$ICNS_IN_APP" | grep -qi 'Mac OS X icon' || { echo "FAIL: not an ICNS container" >&2; exit 1; }

echo "== embedded runtime"
RUNTIME_HOME="$APP/Contents/runtime/Contents/Home"
[[ -d "$RUNTIME_HOME" ]] || { echo "FAIL: embedded runtime folder missing" >&2; exit 1; }
JVM_LIB="$(find "$RUNTIME_HOME" -name 'libjvm.dylib' -print -quit || true)"
[[ -n "$JVM_LIB" ]] || { echo "FAIL: embedded libjvm.dylib not found" >&2; exit 1; }
echo "Embedded JVM: $JVM_LIB"
file "$JVM_LIB" | grep -q 'arm64' || { echo "FAIL: embedded JVM is not arm64" >&2; exit 1; }
[[ -f "$RUNTIME_HOME/release" ]] && grep -E '^JAVA_VERSION=' "$RUNTIME_HOME/release" || true

echo "== launch smoke"
LOG="$HOME/Library/Application Support/Clean Your TV/logs/verify-launch.log"
mkdir -p "$(dirname "$LOG")"
open -na "$APP" --stdout "$LOG" --stderr "$LOG" || open -na "$APP"
sleep 7
PROC="$(pgrep -f "$APP_NAME.app/Contents/MacOS" | head -1 || true)"
if [[ -z "$PROC" ]]; then
  echo "FAIL: app process is not running after launch" >&2
  [[ -f "$LOG" ]] && tail -40 "$LOG" >&2 || true
  exit 1
fi
echo "Running PID: $PROC"
ps -p "$PROC" -o pid=,comm= || true

# A visible window: ask System Events when Accessibility is available; otherwise check that the
# process owns a window through its app name in the window server listing.
WINDOWS=0
if command -v osascript >/dev/null 2>&1; then
  WINDOWS="$(osascript -e "tell application \"System Events\" to count windows of process \"$APP_NAME\"" 2>/dev/null || echo 0)"
fi
if [[ "$WINDOWS" -lt 1 ]]; then
  # LaunchServices can report the front document window count without Accessibility rights.
  WINDOWS="$(osascript -e "tell application \"$APP_NAME\" to count windows" 2>/dev/null || echo 0)"
fi
echo "Windows: $WINDOWS"
if [[ "$WINDOWS" -lt 1 ]]; then
  echo "FAIL: app is running but reported no window" >&2
  exit 1
fi
if [[ -f "$LOG" ]]; then
  echo "App log tail:"; tail -10 "$LOG" || true
fi
osascript -e "tell application \"$APP_NAME\" to quit" >/dev/null 2>&1 || kill "$PROC" 2>/dev/null || true
sleep 2
if pgrep -f "$APP_NAME.app/Contents/MacOS" >/dev/null; then
  pkill -f "$APP_NAME.app/Contents/MacOS" || true
fi
echo "PASS: $DMG verified"
