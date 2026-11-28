#!/usr/bin/env bash
set -euo pipefail
mkdir -p cache-audit
timeout 60 adb wait-for-device
timeout 90 adb install --no-streaming -r app/build/outputs/apk/debug/app-debug.apk
timeout 90 adb install --no-streaming -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
set +e
timeout --kill-after=10s 420s adb shell am instrument -w -r -e class com.musicflow.app.MusicCacheHeadersAndroidTest com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > cache-audit/instrumentation.txt 2>&1
result=$?
set -e
cat cache-audit/instrumentation.txt
timeout 30 adb exec-out run-as com.musicflow.preview.dev cat files/music-cache-headers-0763.txt > cache-audit/report.txt || true
cat cache-audit/report.txt
test "$result" = 0
grep -Eq 'OK \([1-9][0-9]* tests?\)' cache-audit/instrumentation.txt
grep -Fx 'AUDIT_COMPLETE no_audio_saved=true' cache-audit/report.txt
# A completed metadata audit is not a permission grant, nor does it mean providers passed.
