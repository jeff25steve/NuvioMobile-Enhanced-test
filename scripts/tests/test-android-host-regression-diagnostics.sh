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
  'continue-on-error: true' \
  'Self-test the known host regression baseline checker' \
  'Enforce no new Android host regression failures' \
  'check-host-test-baseline.py' \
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

INIT_SCRIPT="$ROOT_DIR/scripts/ci/host-task-outcome.init.gradle"
[ -s "$INIT_SCRIPT" ] || {
  echo "FAIL: authoritative Gradle host-task lifecycle init script is missing." >&2
  exit 1
}
grep -Fq 'gradle.taskGraph.afterTask' "$INIT_SCRIPT" || {
  echo "FAIL: host-task outcome must come from Gradle's afterTask lifecycle callback." >&2
  exit 1
}
grep -Fq 'NUVIO_GRADLE_TASK_OUTCOME task=' "$INIT_SCRIPT" || {
  echo "FAIL: Gradle lifecycle callback must emit the machine-readable outcome marker." >&2
  exit 1
}

grep -Fq 'hostTask.outputs.upToDateWhen { false }' "$INIT_SCRIPT" || {
  echo "FAIL: host regression task must execute rather than reuse up-to-date outputs." >&2
  exit 1
}
grep -Fq "hostTask.outputs.cacheIf('Host regression evidence requires a fresh test execution') { false }" "$INIT_SCRIPT" || {
  echo "FAIL: only the host regression task must opt out of cached test outputs." >&2
  exit 1
}
grep -Fq -- '--no-configuration-cache' "$WORKFLOW" || {
  echo "FAIL: host lifecycle listener requires configuration cache to be disabled for this invocation." >&2
  exit 1
}

! grep -Fq -- '--no-build-cache' "$WORKFLOW" || {
  echo "FAIL: host regression must not disable build caching for the entire Gradle invocation." >&2
  exit 1
}

[ -s "$ROOT_DIR/scripts/tests/check-host-test-baseline.py" ] || {
  echo "FAIL: host regression baseline checker is missing." >&2
  exit 1
}
[ -s "$ROOT_DIR/scripts/tests/known-host-test-failures.txt" ] || {
  echo "FAIL: verified host regression baseline list is missing." >&2
  exit 1
}

printf 'PASS: Android host CI retains diagnostics and fails only for regressions beyond the verified baseline.\n'
