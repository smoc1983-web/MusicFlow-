#!/usr/bin/env bash
# Required tests gate the sole engine; legacy comparison reports remain in historical CI.
set -euo pipefail
out=app/build/torrent-engine-comparison
mkdir -p "$out"
class=com.musicflow.app.TorrentPlaybackAndroidTest
required="$class#anacrolixAudioViaTracker,$class#anacrolixMkvViaTracker,$class#anacrolixMp4SustainedPlayback,$class#videoStartsBeforeCompleteAndSeeks,$class#audioStartsBeforeCompleteAndSeeks,com.musicflow.app.TorrentVpnWarningAndroidTest,com.musicflow.app.TorrentPlayerNavigationAndroidTest,$class#torrentAlbumPlaysInBackgroundAndMediaControllerChangesTracks,com.musicflow.app.PlaybackBackgroundSoakTest,com.musicflow.app.TorrentCatalogScrollAndroidTest,com.musicflow.app.LocalMediaLibraryAndroidTest"
run_suite() {
  local name="$1" selection="$2" rc=0
  mkdir -p "$out/$name"
  # Reports from an older execution must never satisfy the current gate.
  rm -rf "$out/$name/xml" "$out/$name/report" app/build/outputs/androidTest-results/connected app/build/reports/androidTests/connected
  timeout 1500s gradle --no-daemon :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=$selection" || rc=$?
  printf '%s\n' "$rc" > "$out/$name/exit-code.txt"
  if [[ "$rc" != 0 ]]; then
    {
      echo '=== Device state after failed test run ==='
      adb devices -l || true
      echo '=== Host memory / disk ==='
      free -m || true
      df -h || true
    } | tee "$out/$name/host-diagnostics.txt"
    if adb get-state 2>/dev/null | grep -qx device; then
      timeout 30s adb logcat -d -b crash > "$out/$name/device-crash.log" 2>&1 || true
    fi
  fi
  if [[ -d app/build/outputs/androidTest-results/connected ]]; then
    cp -a app/build/outputs/androidTest-results/connected "$out/$name/xml"
  fi
  if [[ -d app/build/reports/androidTests/connected ]]; then
    cp -a app/build/reports/androidTests/connected "$out/$name/report"
  fi
  return "$rc"
}
required_rc=0
run_suite required "$required" || required_rc=$?
# A successful command with no tests is not a successful acceptance gate.
python3 - "$out/required/xml" <<'PY'
import pathlib, sys, xml.etree.ElementTree as ET
root = pathlib.Path(sys.argv[1])
tests = [case for p in root.rglob("TEST-*.xml") for case in ET.parse(p).getroot().iter("testcase")]
names = {case.attrib.get("name", "") for case in tests}
expected = {"headerScrollsAwayAndPositionSurvivesPlayerReturn", "torrentAlbumPlaysInBackgroundAndMediaControllerChangesTracks", "mediaSessionKeepsPlayingForTwoMinutesWithActivityInBackground", "anacrolixAudioViaTracker", "anacrolixMkvViaTracker", "anacrolixMp4SustainedPlayback", "rememberChoiceOnlyWhenContinuing", "preferencesPersistAndCanReset", "videoStartsBeforeCompleteAndSeeks", "audioStartsBeforeCompleteAndSeeks", "completedTorrentDownloadsAreSeparatedAndPlayableOffline"}
assert expected <= names, f"Missing required methods: {expected - names}"
assert len(tests) == 14, f"Expected exactly 14 required tests; got {len(tests)}"
assert not any(c.find("failure") is not None or c.find("error") is not None or c.find("skipped") is not None for c in tests), "Required test did not pass"
print("All 14 required Android tests passed")
PY
{
  echo "### Torrent engine test outcomes"
  echo "- Required selected-engine and regression suite: exit $required_rc"
} >> "$GITHUB_STEP_SUMMARY"
exit "$required_rc"
