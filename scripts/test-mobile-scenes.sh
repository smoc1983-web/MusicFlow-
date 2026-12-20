#!/usr/bin/env bash
set -euo pipefail
mkdir -p mobile-proof
adb shell am instrument -w -e class com.musicflow.app.MobileParityAndroidTest \
  com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > mobile-proof/parity.txt
for scene in picker cached shelf obsidian arctic pearl emerald solar winter; do
    if adb shell run-as com.musicflow.preview.dev test -s "cache/phone-$scene.png"; then
        adb exec-out run-as com.musicflow.preview.dev cat "cache/phone-$scene.png" > "mobile-proof/$scene.png"
    fi
done
if ! grep -F 'OK (6 tests)' mobile-proof/parity.txt; then
    head -80 mobile-proof/parity.txt
    exit 1
fi
test "$(find mobile-proof -name '*.png' -size +0c | wc -l)" = 9
