#!/usr/bin/env bash
set -euo pipefail
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
report=$(mktemp)
trap 'rm -f "$report"' EXIT
adb shell am instrument -w -e class \
    'com.musicflow.app.MusicSourcesEmulatorTest#searchAndPlaybackOfAllRegisteredSources' \
    com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > "$report"
adb logcat -d -s MUSICFLOW_SOURCE_PROBE:I | grep -E 'source=(mailru|zaycev) ' || true
grep -E '^OK \(1 test\)' "$report"
