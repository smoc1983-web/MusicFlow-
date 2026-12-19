#!/usr/bin/env bash
set -euo pipefail
if [[ "$1" == music ]]; then
    exec bash scripts/test-music-playback.sh
fi
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
case "$1" in
    mobile) exec bash scripts/test-mobile-scenes.sh ;;
    cinema|torrent) exec bash "scripts/test-$1-remote.sh" ;;
    *) exit 2 ;;
esac
