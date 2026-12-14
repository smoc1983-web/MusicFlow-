#!/usr/bin/env bash
# Run on a fresh CI emulator after installing the dev and instrumentation APKs.
set -euo pipefail
report=$(mktemp)
trap 'rm -f "$report"' EXIT
adb shell am instrument -w -e class com.musicflow.app.SearchHistoryAndroidTest \
    com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > "$report"
if ! grep -F 'OK (3 tests)' "$report"; then
    sed -E 's#https?://[^[:space:]]+#[url]#g' "$report" | head -90
    exit 1
fi
adb exec-out run-as com.musicflow.preview.dev cat cache/search-history.png > search-history.png
test -s search-history.png
