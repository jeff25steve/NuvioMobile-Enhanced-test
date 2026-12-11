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
  'if [[ -d buildSrc/build/test-results ]]; then' \
  'cp -R buildSrc/build/test-results benchmark-diagnostics/host-tests/buildSrc-test-results' \
  'Not generated: buildSrc/build/test-results' \
  'if [[ -d buildSrc/build/reports/tests ]]; then' \
  'cp -R buildSrc/build/reports/tests benchmark-diagnostics/host-tests/buildSrc-reports'; do
  grep -Fq "$expected" "$WORKFLOW" || {
    echo "FAIL: Android host CI must retain buildSrc test diagnostics ('$expected')." >&2
    exit 1
  }
done

printf 'PASS: Android host CI retains buildSrc XML test results and HTML reports, including an explicit missing-results diagnostic.\n'
