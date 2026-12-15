#!/usr/bin/env bash
set -euo pipefail
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
report=$(mktemp)
trap 'rm -f "$report"' EXIT

run_suite() {
    local selection="$1" expected="$2"
    adb shell am instrument -w -e vinylFrames "${VINYL_FRAMES:-false}" -e class "com.musicflow.app.$selection" \
        com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > "$report"
    if ! grep -F "OK ($expected)" "$report"; then
        grep -E '^([0-9]+\) |Tests run:|FAILURES|INSTRUMENTATION_FAILED|Process crashed|java.lang.AssertionError|.*at com.musicflow.app.*AndroidTest\.kt:)' "$report" || true
        return 1
    fi
}

result=0
bash scripts/test-search-history.sh || result=$?
run_suite GenrePagingAndroidTest "1 test" || result=$?
run_suite CatalogRelevanceAndroidTest "2 tests" || result=$?
adb logcat -d -s MF_CATALOG:I | grep -E 'genre=|cinema=|shelf=' || true
run_suite MusicRecoveryAndroidTest "5 tests" || result=$?
run_suite ChartClipPlaybackAndroidTest "4 tests" || result=$?
run_suite ChartClipServiceBackgroundAndroidTest "1 test" || result=$?
run_suite ChartClipUiAndroidTest "1 test" || result=$?
run_suite VinylArtworkAndroidTest "1 test" || result=$?
if [[ "${VINYL_FRAMES:-false}" == true ]]; then
    adb exec-out run-as com.musicflow.preview.dev cat cache/vinyl.zip > vinyl.zip
    unzip -tq vinyl.zip
fi
run_suite 'MusicSourcesEmulatorTest#chartSelectionAndDeferredTracksAdvanceOnMedia3' "1 test" || result=$?
run_suite 'MusicSourcesEmulatorTest#publicChartClipAvailability' "1 test" || result=$?
adb logcat -d -s MUSICFLOW_SOURCE_PROBE:I | grep -E 'chart=|clip=' || true
run_suite 'MusicSourcesEmulatorTest#searchAndPlaybackOfAllRegisteredSources' "1 test" || result=$?
adb logcat -d -s MUSICFLOW_SOURCE_PROBE:I | grep -E 'source=(mailru|zaycev) ' || true
exit "$result"
