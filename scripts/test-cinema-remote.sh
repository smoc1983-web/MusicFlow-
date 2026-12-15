#!/usr/bin/env bash
# Run only on a fresh CI emulator, after the app and instrumentation have been installed.
set -euo pipefail
mkdir -p cinema-proof
adb shell wm size 1080x2340
adb shell wm density 480
report=$(mktemp)
trap 'rm -f "$report"' EXIT
# The HTTPS DownloadManager test uses an immutable known file, independent
# of propagation delays for a brand new Git revision. Check the bytes first.
revision=6ba6351a7f29b5e1c94a9575d1d4bea0c278c6c2
asset=app/src/androidTest/assets/cinema-pass.mp4
curl --fail --silent --show-error --location --retry 3 --max-time 25 \
    "https://raw.githubusercontent.com/smoc1983-web/MusicFlow-/$revision/$asset" | cmp - "$asset"
adb shell am instrument -w -e fixtureRevision "$revision" \
    -e class com.musicflow.app.CinemaPlayerCatalogNavigationAndroidTest,com.musicflow.app.CinemaRemoteAndroidTest \
    com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > "$report"
for shot in remote downloads local large episodes episodes-wide; do
    if adb shell run-as com.musicflow.preview.dev test -s "cache/cinema-$shot.png"; then
        adb exec-out run-as com.musicflow.preview.dev cat "cache/cinema-$shot.png" > "cinema-proof/$shot.png"
    fi
done
if ! grep -F 'OK (5 tests)' "$report"; then
    sed -E 's#https?://[^[:space:]]+#[url]#g' "$report" | head -100
    exit 1
fi
test -s cinema-proof/remote.png
