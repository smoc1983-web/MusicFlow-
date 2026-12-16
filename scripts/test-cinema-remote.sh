#!/usr/bin/env bash
# Run only on a fresh CI emulator, after the app and instrumentation have been installed.
set -euo pipefail
mkdir -p cinema-proof
adb shell wm size 1080x2340
adb shell wm density 480
report=$(mktemp)
fixture=$(mktemp)
trap 'rm -f "$report" "$fixture"' EXIT

# This synthetic asset is immutable and was exercised successfully in CI 49456231391.
# Do not let a new app commit change the remote media endpoint or its cache key.
fixture_revision=9da23e2e3434d7fac4ec2d75971569ad6d4d7e5d
fixture_path=app/src/androidTest/assets/cinema-pass.mp4
fixture_url="https://raw.githubusercontent.com/smoc1983-web/MusicFlow-/$fixture_revision/$fixture_path"
curl --fail --silent --show-error --location --retry 3 --retry-all-errors \
    --connect-timeout 10 --max-time 30 --output "$fixture" "$fixture_url"
cmp "$fixture" "$fixture_path" || {
    echo 'Remote cinema fixture differs from the checked-out synthetic MP4' >&2
    exit 1
}
echo 'Remote cinema fixture: HTTPS download and byte comparison passed'
adb logcat -c
adb shell am instrument -w -e fixtureRevision "$fixture_revision" \
    -e class com.musicflow.app.CinemaPlayerCatalogNavigationAndroidTest,com.musicflow.app.CinemaRemoteAndroidTest \
    com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > "$report"
for shot in remote downloads local large episodes episodes-wide; do
    if adb shell run-as com.musicflow.preview.dev test -s "cache/cinema-$shot.png"; then
        adb exec-out run-as com.musicflow.preview.dev cat "cache/cinema-$shot.png" > "cinema-proof/$shot.png"
    fi
done
if ! grep -F 'OK (4 tests)' "$report"; then
    sed -E 's#https?://[^[:space:]]+#[url]#g' "$report" | head -100
    # Preserve the actual Media3 failure; do not silently retry or skip the test.
    adb logcat -d -s ExoPlayerImplInternal DefaultHttpDataSource DownloadManager AndroidRuntime | tail -160 | sed -E 's#https?://[^[:space:]]+#[url]#g' || true
    exit 1
fi
test -s cinema-proof/remote.png
