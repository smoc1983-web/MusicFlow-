#!/usr/bin/env bash
set -euo pipefail
app=com.musicflow.preview.tv.dev
mkdir -p tv-proof
# CI runs on x86. Use the actual TV APK whenever the device supports ARM.
abis=$(adb shell getprop ro.product.cpu.abilist)
echo "Device ABIs $abis"
if [[ "$abis" == *arm64-v8a* || "$abis" == *armeabi-v7a* ]]; then
    adb install -r -t app/build/outputs/apk/debug/app-debug.apk
else
    adb install -r -t tv-universal.apk
fi
adb install -r -t tv-tests.apk
adb shell pm list features | grep -F 'android.software.leanback'
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -p "$app" | grep -F 'MainActivity'
adb shell am instrument -w -e class com.musicflow.app.TelevisionAndroidTest "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee tv-proof/report.txt
for shot in home chart player; do
    if adb shell run-as "$app" test -s "cache/tv-$shot.png"; then
        adb exec-out run-as "$app" cat "cache/tv-$shot.png" > "tv-proof/$shot.png"
    fi
done
grep -F 'OK (2 tests)' tv-proof/report.txt
