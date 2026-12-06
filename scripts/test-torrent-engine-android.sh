#!/usr/bin/env bash
# Required tests gate the selected engine; legacy comparisons remain visible evidence.
set -euo pipefail
out=app/build/torrent-engine-comparison
mkdir -p "$out"
class=com.musicflow.app.TorrentPlaybackAndroidTest
required="$class#anacrolixAudioViaTracker,$class#anacrolixMkvViaTracker,$class#anacrolixMp4SustainedPlayback,$class#videoStartsBeforeCompleteAndSeeks,$class#audioStartsBeforeCompleteAndSeeks,com.musicflow.app.TorrentVpnWarningAndroidTest,com.musicflow.app.TorrentPlayerNavigationAndroidTest,$class#torrentAlbumPlaysInBackgroundAndMediaControllerChangesTracks,com.musicflow.app.PlaybackBackgroundSoakTest,com.musicflow.app.TorrentCatalogScrollAndroidTest"
reference="$class#legacyAudioViaTracker,$class#legacyMkvViaTracker"
run_suite() {
  local name="$1" selection="$2" rc=0
  mkdir -p "$out/$name"
  timeout 1500s gradle --no-daemon :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=$selection" || rc=$?
  printf '%s\n' "$rc" > "$out/$name/exit-code.txt"
  if [[ -d app/build/outputs/androidTest-results/connected ]]; then
    cp -a app/build/outputs/androidTest-results/connected "$out/$name/xml"
  fi
  if [[ -d app/build/reports/androidTests/connected ]]; then
    cp -a app/build/reports/androidTests/connected "$out/$name/report"
  fi
  return "$rc"
}
required_rc=0
legacy_rc=0
run_suite required "$required" || required_rc=$?
run_suite legacy-reference "$reference" || legacy_rc=$?
# A successful command with no tests is not a successful acceptance gate.
python3 - "$out/required/xml" <<'PY'
import pathlib, sys, xml.etree.ElementTree as ET
root = pathlib.Path(sys.argv[1])
tests = [case for p in root.rglob("TEST-*.xml") for case in ET.parse(p).getroot().iter("testcase")]
names = {case.attrib.get("name", "") for case in tests}
expected = {"headerScrollsAwayAndPositionSurvivesPlayerReturn", "torrentAlbumPlaysInBackgroundAndMediaControllerChangesTracks", "mediaSessionKeepsPlayingForTwoMinutesWithActivityInBackground", "anacrolixAudioViaTracker", "anacrolixMkvViaTracker", "anacrolixMp4SustainedPlayback", "rememberChoiceOnlyWhenContinuing", "preferencesPersistAndCanReset", "videoStartsBeforeCompleteAndSeeks", "audioStartsBeforeCompleteAndSeeks"}
assert expected <= names, f"Missing required methods: {expected - names}"
assert len(tests) == 13, f"Expected exactly 13 required tests; got {len(tests)}"
assert not any(c.find("failure") is not None or c.find("error") is not None or c.find("skipped") is not None for c in tests), "Required test did not pass"
print("All 13 required Android tests passed")
PY
{
  echo "### Torrent engine test outcomes"
  echo "- Required selected-engine and regression suite: exit $required_rc"
  echo "- Legacy reference comparison (informational, not a shipping engine): exit $legacy_rc"
  if (( legacy_rc != 0 )); then echo "- Legacy failure retained in separate report; not a passed comparison."; fi
} >> "$GITHUB_STEP_SUMMARY"
exit "$required_rc"
