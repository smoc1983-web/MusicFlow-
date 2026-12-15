#!/usr/bin/env bash
# The emulator can reach only the SSH port. Peer and tracker stay on the host.
set -euo pipefail
tmp=$(mktemp -d)
export MUSICFLOW_FIXTURE_READY="$tmp/ready"
(cd torrent-engine && exec go test -mod=mod -tags=purego -timeout 120s -run '^TestAndroidHost$' -count=1 .) > "$tmp/server" 2>&1 &
server=$!
trap 'adb reverse --remove tcp:23222 || true; kill "$server" 2>/dev/null || true' EXIT
for i in {1..120}; do
    if [[ -s "$tmp/ready" ]]; then break; fi
    if ! kill -0 "$server" 2>/dev/null; then cat "$tmp/server"; exit 1; fi
    sleep 1
done
read -r port pin < "$tmp/ready"
adb reverse tcp:23222 "tcp:$port"
adb shell am instrument -w -e fixturePin "$pin" -e class com.musicflow.app.TorrentRouteAndroidTest \
    com.musicflow.preview.dev.test/androidx.test.runner.AndroidJUnitRunner | tee "$tmp/report"
grep -F 'OK (1 test)' "$tmp/report"
wait "$server" || { cat "$tmp/server"; exit 1; }
cat "$tmp/server"
