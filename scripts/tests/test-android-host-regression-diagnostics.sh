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
  'cp -R buildSrc/build/reports/tests benchmark-diagnostics/host-tests/buildSrc-reports' \
  'name: nuvio-android-host-regression-${{ github.sha }}-${{ github.run_attempt }}' \
  'uses: actions/upload-artifact@v7' \
  'path: benchmark-diagnostics/' \
  'if-no-files-found: warn' \
  'if: always()' \
  'tee benchmark-diagnostics/host-tests/gradle.log' \
  'status=${PIPESTATUS[0]}' \
  'exit "$status"' \
  'name: Upload Android host regression diagnostics' \
  'if: always()' \
  'retention-days: 14' \
  'name: Test Gradle build logic' \
  'mkdir -p benchmark-diagnostics/buildSrc' \
  'tee benchmark-diagnostics/buildSrc/gradle.log' \
  'status=${PIPESTATUS[0]}' \
  'exit "$status"' \
  'sha256sum > benchmark-diagnostics/SHA256SUMS' \
  'find benchmark-diagnostics -type f ! -name SHA256SUMS -print0'; do
  grep -Fq "$expected" "$WORKFLOW" || {
    echo "FAIL: Android host CI must retain buildSrc test diagnostics ('$expected')." >&2
    exit 1
  }
done

# Exercise the exact tee/PIPESTATUS pattern used by the reusable workflow.
tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT HUP INT TERM
set +e
bash -c 'set -euo pipefail; set +e; (printf "simulated Gradle failure\\n"; exit 23) 2>&1 | tee "$1"; status=${PIPESTATUS[0]}; set -e; exit "$status"' _ "$tmp_dir/gradle.log"
pipeline_status=$?
set -e
[ "$pipeline_status" -eq 23 ] && grep -Fq 'simulated Gradle failure' "$tmp_dir/gradle.log" || {
  echo "FAIL: tee pipeline must preserve the original Gradle failure status and captured output." >&2
  exit 1
}

printf 'PASS: Android host CI preserves Gradle failure status, captures buildSrc logs and uploads checksummed diagnostics after failures.\\n'
