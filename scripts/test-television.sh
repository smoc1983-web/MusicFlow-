#!/usr/bin/env bash
set -euo pipefail
app=com.musicflow.preview.tv.dev
mkdir -p tv-proof
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm list features | grep -F 'android.software.leanback'
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -p "$app" | grep -F 'MainActivity'
adb shell am instrument -w -e class com.musicflow.app.TelevisionAndroidTest "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee tv-proof/report.txt
for shot in home chart player; do
    if adb shell run-as "$app" test -s "cache/tv-$shot.png"; then
        adb exec-out run-as "$app" cat "cache/tv-$shot.png" > "tv-proof/$shot.png"
    fi
done
grep -F 'OK (1 test)' tv-proof/report.txt
