#!/usr/bin/env bash
# Smoke for the macOS app: runs the desktop unit suites, launches the built app in the logged-in
# macOS session, takes a window screenshot into docs/macos-screens/ and quits it.
set -euo pipefail
cd "$(dirname "$0")/.."
APP="${1:-macos/app/build/compose/binaries/main/app/Clean Your TV.app}"
GRADLE_FLAGS="${GRADLE_FLAGS:---console=plain}"
if [[ -z "${JAVA_HOME:-}" && -x "$HOME/opt/jdk21/Contents/Home/bin/java" ]]; then
  export JAVA_HOME="$HOME/opt/jdk21/Contents/Home"
  export PATH="$JAVA_HOME/bin:$PATH"
fi

echo "== unit suites"
./gradlew :macos:platform:test :macos:app:test $GRADLE_FLAGS

if [[ ! -d "$APP" ]]; then
  echo "FAIL: app not built at $APP (run ./gradlew :macos:app:createDistributable)" >&2
  exit 1
fi

APP="$(cd "$(dirname "$APP")" && pwd)/$(basename "$APP")"
[[ -d "$APP" ]] || { echo "FAIL: app not found: $APP" >&2; exit 1; }
mkdir -p docs/macos-screens
SHOT="$PWD/docs/macos-screens/macos-start.png"
LOG="$HOME/Library/Application Support/Clean Your TV/logs/smoke.log"
mkdir -p "$(dirname "$LOG")"
open -na "$APP" --stdout "$LOG" --stderr "$LOG" || open -na "$APP"
sleep 7
PROC="$(pgrep -f 'Clean Your TV.app/Contents/MacOS' | head -1 || true)"
if [[ -z "$PROC" ]]; then
  echo "FAIL: app exited during smoke" >&2
  tail -40 "$LOG" >&2 || true
  exit 1
fi
if command -v screencapture >/dev/null 2>&1; then
  screencapture -x "$SHOT" || true
  [[ -f "$SHOT" ]] && echo "Screenshot: $SHOT"
fi
osascript -e 'tell application "Clean Your TV" to quit' >/dev/null 2>&1 || kill "$PROC" 2>/dev/null || true
sleep 2
pgrep -f 'Clean Your TV.app/Contents/MacOS' >/dev/null && pkill -f 'Clean Your TV.app/Contents/MacOS' || true
echo "PASS: macOS smoke"
