#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"
INIT_SCRIPT="$ROOT_DIR/scripts/gradle/host-test-outcome.init.gradle"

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
  '--configuration-cache' \
  '--init-script scripts/gradle/host-test-outcome.init.gradle' \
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
  'sha256sum --check --strict benchmark-diagnostics/SHA256SUMS' \
  'find benchmark-diagnostics -type f ! -name SHA256SUMS -print0'; do
  grep -Fq -- "$expected" "$WORKFLOW" || {
    echo "FAIL: Android host CI must retain buildSrc test diagnostics ('$expected')." >&2
    exit 1
  }
done

if grep -A4 -F 'name: Create Android host diagnostic checksums' "$WORKFLOW" | grep -Fq 'continue-on-error: true'; then
  echo "FAIL: checksum generation and verification must fail the workflow when diagnostic evidence is invalid." >&2
  exit 1
fi

[ -s "$INIT_SCRIPT" ] || {
  echo "FAIL: authoritative host-task outcome init script is missing." >&2
  exit 1
}
for expected in \
  'BuildService<BuildServiceParameters.None>' \
  'OperationCompletionListener' \
  'BuildEventsListenerRegistry' \
  'onTaskCompletion(outcomeService)' \
  'NUVIO_HOST_TASK_OUTCOME=' \
  'outputs.upToDateWhen { false }' \
  'outputs.cacheIf'; do
  grep -Fq "$expected" "$INIT_SCRIPT" || {
    echo "FAIL: host-task lifecycle init script must contain '$expected'." >&2
    exit 1
  }
done

if grep -Eq 'gradle\.taskGraph\.(afterTask|whenReady)' "$INIT_SCRIPT"; then
  echo "FAIL: host outcome instrumentation must not register configuration-cache-incompatible task-graph listeners." >&2
  exit 1
fi

# The terminal marker has exactly one source: the matching task-finish event.
grep -Fq 'println("NUVIO_HOST_TASK_OUTCOME=${outcome}")' "$INIT_SCRIPT" || {
  echo "FAIL: host outcome marker must be emitted directly by the task-finish event." >&2
  exit 1
}
if grep -Eq 'AutoCloseable|void close\\(' "$INIT_SCRIPT"; then
  echo "FAIL: host outcome marker must not be emitted from BuildService close lifecycle callbacks." >&2
  exit 1
fi

[ -s "$ROOT_DIR/scripts/tests/test-host-task-outcome-init.sh" ] || {
  echo "FAIL: configuration-cache hit/miss regression fixture is missing." >&2
  exit 1
}

if grep -Fq -- '--no-build-cache' "$WORKFLOW"; then
  echo "FAIL: host regression must preserve dependency build-cache reuse." >&2
  exit 1
fi

# Exercise the exact tee/PIPESTATUS pattern used by the reusable workflow.
tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT HUP INT TERM
set +e
bash -c 'set -euo pipefail; set +e; (printf "simulated Gradle failure\n"; exit 23) 2>&1 | tee "$1"; status=${PIPESTATUS[0]}; set -e; exit "$status"' _ "$tmp_dir/gradle.log"
pipeline_status=$?
set -e
[ "$pipeline_status" -eq 23 ] && grep -Fq 'simulated Gradle failure' "$tmp_dir/gradle.log" || {
  echo "FAIL: tee pipeline must preserve the original Gradle failure status and captured output." >&2
  exit 1
}

# Verify the exact checksum-manifest strategy against spaces, then prove tampering is detected.
mkdir -p "$tmp_dir/diagnostics/nested folder"
printf 'gradle output\\n' > "$tmp_dir/diagnostics/nested folder/gradle output.log"
printf 'junit report\\n' > "$tmp_dir/diagnostics/report.xml"
(
  cd "$tmp_dir/diagnostics"
  find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 -r sha256sum > SHA256SUMS
  sha256sum --check --strict SHA256SUMS
)
printf 'tampered\\n' >> "$tmp_dir/diagnostics/report.xml"
if (cd "$tmp_dir/diagnostics" && sha256sum --check --strict SHA256SUMS >/dev/null 2>&1); then
  echo "FAIL: checksum verification must reject modified diagnostic evidence." >&2
  exit 1
fi

# The manifest must be generated after report collection and before artifact upload.
collect_line="$(grep -nF 'name: Collect Android host test reports' "$WORKFLOW" | cut -d: -f1)"
manifest_line="$(grep -nF 'xargs -0 -r sha256sum > benchmark-diagnostics/SHA256SUMS' "$WORKFLOW" | cut -d: -f1)"
upload_line="$(grep -nF 'name: Upload Android host regression diagnostics' "$WORKFLOW" | cut -d: -f1)"
[ -n "$collect_line" ] && [ -n "$manifest_line" ] && [ -n "$upload_line" ] &&
  [ "$collect_line" -lt "$manifest_line" ] && [ "$manifest_line" -lt "$upload_line" ] || {
  echo "FAIL: diagnostic checksums must be generated after collection and before upload." >&2
  exit 1
}

printf 'PASS: Android host CI preserves Gradle failure status, captures buildSrc logs and uploads checksummed diagnostics after failures.\n'
