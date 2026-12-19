#!/usr/bin/env bash
set -euo pipefail
app=com.musicflow.preview.tv.dev
compact=app/build/outputs/apk/debug/app-debug.apk
mkdir -p tv-proof
adb shell settings put secure show_ime_with_hard_keyboard 1
abis=$(adb shell getprop ro.product.cpu.abilist)
echo "Device ABIs $abis"
adb shell pm list features | grep -F 'android.software.leanback'

check_tv_method() {
    local variant=$1 method=$2 report="tv-proof/$1-$2.txt"
    adb logcat -c
    adb shell am instrument -w -e class "com.musicflow.app.TelevisionAndroidTest#$method" \
        "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee "$report"
    if ! grep -Fq 'OK (1 test)' "$report"; then
        adb exec-out screencap -p > "tv-proof/$variant-$method-error.png"
        adb logcat -d -b crash > "tv-proof/$variant-$method-crash.txt"
        adb logcat -d -s GoLog Go System.err AndroidRuntime libc libndk_translation \
            | sed -E 's#https?://[^[:space:]]+#[url]#g' | tail -160 >> "tv-proof/$variant-$method-crash.txt"
        return 1
    fi
}

check_tv_apk() {
    local variant=$1 apk=$2
    adb install -r -t "$apk"
    adb install -r -t tv-tests.apk
    adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -p "$app" | grep -F 'MainActivity'
    adb shell dumpsys package "$app" | grep 'primaryCpuAbi='
    check_tv_method "$variant" remoteAndMediaSession || failed=1
    if [[ "$variant" == arm && "$abis" == x86* ]]; then
        check_tv_method "$variant" armPackageExplainsIncompatibleX86Bridge || failed=1
    else
        check_tv_method "$variant" compressedEngineReadsPrivateVideo || failed=1
    fi
    if [[ "$variant" == native ]]; then
        for method in missingAudioReachesClipOnceAndSkipsSafely measureMusicStartupOnThrottledConnection tvArtworkAndRetry cinemaKeepsResultsOnDeniedRefresh expiredLiveIsRenewedBeforePlaybackAndOnRetry musicAndThemes galleryRendersAllThemesAndFocusDoesNotApply musicMovieTorrentAndRadio remoteSectionsAndSearch movieRemoteScaleAndResume radioToLiveWithBackupAndFinalFailure; do
            check_tv_method "$variant" "$method" || failed=1
        done
    fi
    for shot in music themes artwork cached expired home chart player compatibility torrent navigation-error keyboard movie resume live failure; do
        if adb shell run-as "$app" test -s "cache/tv-$shot.png"; then
            adb exec-out run-as "$app" cat "cache/tv-$shot.png" > "tv-proof/$variant-$shot.png"
        fi
    done
}

failed=0
# A runner may advertise ARM only via a translation layer. Test both processes
# independently so that a crash in one ABI cannot suppress the other report.
if [[ "$abis" == *arm64-v8a* || "$abis" == *armeabi-v7a* ]]; then
    check_tv_apk arm "$compact"
fi
if [[ "$abis" == x86* ]]; then
    check_tv_apk native tv-universal.apk
    adb exec-out run-as "$app" cat cache/tv-timing.txt | tee tv-proof/startup.txt
    mkdir -p tv-gallery
    for theme in obsidian arctic pearl emerald solar winter; do
        adb exec-out run-as "$app" cat "cache/tv-gallery-$theme.png" > "tv-gallery/$theme.png" || failed=1
        test -s "tv-gallery/$theme.png" || failed=1
    done
    check_tv_method native renderUhdHome || failed=1
    adb exec-out run-as "$app" cat cache/tv-uhd.png > tv-proof/3840x2160-render.png || failed=1
    for pair in 1280x720:213; do
        size=${pair%:*}
        adb shell wm density "${pair#*:}"
        adb shell wm size "$size"
        adb shell wm size
        adb shell wm density
        sleep 3
        check_tv_method "$size" launcherAtTvResolution || failed=1
        adb exec-out run-as "$app" cat "cache/tv-resolution.png" > "tv-proof/$size.png" || failed=1
        adb shell wm size reset
        adb shell wm density reset
    done
fi
test -n "$(find tv-proof -name '*-remoteAndMediaSession.txt' -print -quit)"
exit "$failed"
