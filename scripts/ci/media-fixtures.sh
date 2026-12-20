#!/usr/bin/env bash
# Prepare synthetic data for the instrumented runner on the isolated device lab.
set -euo pipefail
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p app/src/androidTest/assets/torrent-fixtures
command -v ffmpeg >/dev/null
ffmpeg -hide_banner -loglevel error -f lavfi -i testsrc2=size=480x270:rate=24 -t 60 -c:v libx264 -preset ultrafast -b:v 1000k -pix_fmt yuv420p -movflags +faststart -an app/src/androidTest/assets/torrent-fixtures/video.mp4
ffmpeg -hide_banner -loglevel error -f lavfi -i sine=frequency=440:sample_rate=44100 -t 90 -c:a pcm_s16le app/src/androidTest/assets/torrent-fixtures/audio.wav
ffmpeg -hide_banner -loglevel error -f lavfi -i color=c=purple:s=320x320 -frames:v 1 -threads 1 "$tmp/cover.jpg"
ffmpeg -hide_banner -loglevel error -i app/src/androidTest/assets/torrent-fixtures/audio.wav -i "$tmp/cover.jpg" -map 0:a -map 1:v -c:a libmp3lame -b:a 192k -c:v copy -id3v2_version 3 -metadata:s:v title="Album cover" -metadata:s:v comment="Cover (front)" app/src/androidTest/assets/torrent-fixtures/audio-cover.mp3
ffmpeg -hide_banner -loglevel error -f lavfi -i testsrc2=size=1280x720:rate=24 -t 120 -c:v libx264 -preset ultrafast -b:v 2200k -pix_fmt yuv420p -an app/src/androidTest/assets/torrent-fixtures/video.mkv
test "$(stat -c %s app/src/androidTest/assets/torrent-fixtures/video.mkv)" -gt 25165824
