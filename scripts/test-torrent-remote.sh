#!/usr/bin/env bash
# Fresh emulator only. Local, generated private video fixtures.
set -euo pipefail
mkdir -p torrent-proof
adb shell wm size 1080x2340
adb shell wm density 480
report=$(mktemp)
trap 'rm -f "$report"' EXIT
adb shell am instrument -w -e class com.musicflow.app.TorrentRemoteAndroidTest,com.musicflow.app.EpisodeScrollAndroidTest \
    com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner > "$report"
shots=(scroll-files scroll-cinema series actions buffer single files info waiting failure transfer downloads large)
for shot in "${shots[@]}"; do
    if adb shell run-as com.musicflow.preview.dev test -s "cache/torrent-$shot.png"; then
        adb exec-out run-as com.musicflow.preview.dev cat "cache/torrent-$shot.png" > "torrent-proof/$shot.png"
    fi
done
if ! grep -F 'OK (6 tests)' "$report"; then
    sed -E 's#https?://[^[:space:]]+#[url]#g' "$report" | head -100
    exit 1
fi
for shot in "${shots[@]}"; do test -s "torrent-proof/$shot.png"; done
