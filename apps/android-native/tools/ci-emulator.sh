#!/usr/bin/env bash
# Runs on the CI emulator: installs the debug app and its tests, runs them against the phone fixture, and pulls
# the screenshots they took.
set -uo pipefail
apk_dir="$1"; out="$2"; link_file="$3"
mkdir -p "$out"
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
adb install -r -g "$apk_dir/app-debug.apk"
adb install -r -g "$apk_dir/app-debug-androidTest.apk"
link=$(python3 -c "import base64,sys; print(base64.urlsafe_b64encode(open(sys.argv[1]).read().strip().encode()).decode().rstrip('='))" "$link_file")
adb shell am instrument -w -r -e pairLinkB64 "$link" bot.dusk.nativeapp.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$out/instrument.txt"
adb exec-out run-as bot.dusk.nativeapp.debug sh -c 'cd files/shots 2>/dev/null && tar cf - .' > "$out/shots.tar" || true
mkdir -p "$out/shots" && tar xf "$out/shots.tar" -C "$out/shots" 2>/dev/null; rm -f "$out/shots.tar"
adb logcat -d > "$out/logcat.txt" || true
{
  echo "== input method"
  adb shell ime list -s
  echo "default: $(adb shell settings get secure default_input_method)"
  echo "show with hard keyboard: $(adb shell settings get secure show_ime_with_hard_keyboard)"
  adb shell dumpsys input_method | grep -iE "inputshown|curMethodId|showRequested|curFocusedWindow" | head -20
  echo "== focus"
  adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" | head -5
  echo "== app and test log"
  grep -E "AndroidRuntime|TestRunner|bot\.dusk|InputMethod|ImeTracker" "$out/logcat.txt" | tail -120
} > "$out/diagnostics.txt" 2>&1
grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" "$out/instrument.txt" && exit 1
grep -q "^OK (" "$out/instrument.txt"
