#!/usr/bin/env bash
# Required tests gate the sole engine; legacy comparison reports remain in historical CI.
set -euo pipefail
out=app/build/torrent-engine-comparison
mkdir -p "$out"
group="${1:-all}"
checker=scripts/verify-android-results.py
required="$(python3 "$checker" selection "$group")"
name=required
if [[ "$group" != all ]]; then name="required-$group"; fi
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
run_suite "$name" "$required" || required_rc=$?
{
  echo "### Torrent engine test outcomes ($group)"
  echo "- Required selected-engine and regression suite: exit $required_rc"
} >> "$GITHUB_STEP_SUMMARY"
python3 "$checker" verify "$group" "$out/$name/xml"
exit "$required_rc"
