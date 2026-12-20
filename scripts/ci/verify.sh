#!/usr/bin/env bash
set -euo pipefail
python3 -m unittest discover scripts/ci
python3 scripts/verify-current-musicflow.py
python3 scripts/verify-tv-scenes.py
python3 scripts/test-linked-license-notices.py
python3 scripts/verify-android-results.py self-test
# Can also be run locally in a prepared checkout with the native AAR.
if [[ ${1:-} == fixtures ]]; then
    gradle --build-cache -I scripts/ci/no-apks.gradle :app:testReleaseUnitTest --tests '*IptvM3uImportTest' \
        --tests '*SearchHistoryTest' --tests '*CatalogRelevanceTest' --tests '*ChartPlaylistQueueTest'
fi
