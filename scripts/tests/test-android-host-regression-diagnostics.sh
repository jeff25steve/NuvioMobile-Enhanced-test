#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"

[ -s "$WORKFLOW" ] || {
  echo "FAIL: reusable Android host regression workflow is missing." >&2
  exit 1
}

for expected in \
  'Collect Android host test reports' \
  'name: Summarize Android host test failures' \
  'continue-on-error: true' \
  'scripts/summarize-android-host-test-results.py' \
  'junit-summary.md' \
  'if [[ -d buildSrc/build/test-results ]]; then' \
  'cp -R buildSrc/build/test-results benchmark-diagnostics/host-tests/buildSrc-test-results' \
  'Not generated: buildSrc/build/test-results' \
  'if [[ -d buildSrc/build/reports/tests ]]; then' \
  'cp -R buildSrc/build/reports/tests benchmark-diagnostics/host-tests/buildSrc-reports' \
  'name: nuvio-android-host-regression-${{ github.sha }}-${{ github.run_attempt }}' \
  'uses: actions/upload-artifact@v7' \
  'path: benchmark-diagnostics/' \
  'if-no-files-found: warn' \
  'retention-days: 14'; do
  grep -Fq "$expected" "$WORKFLOW" || {
    echo "FAIL: Android host CI must retain buildSrc test diagnostics ('$expected')." >&2
    exit 1
  }
done

bash "$ROOT_DIR/scripts/tests/test-android-host-junit-summary.sh"
printf 'PASS: Android host CI retains buildSrc XML test results and HTML reports, and publishes a failure-tolerant JUnit summary.\n'
