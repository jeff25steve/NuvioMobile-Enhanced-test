#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"
INIT_SCRIPT="$ROOT_DIR/scripts/gradle/host-test-outcome.init.gradle"

[ -s "$WORKFLOW" ] || { echo "FAIL: reusable Android host regression workflow is missing." >&2; exit 1; }

WRAPPER_PROPERTIES="$ROOT_DIR/gradle/wrapper/gradle-wrapper.properties"
[ -s "$WRAPPER_PROPERTIES" ] || { echo "FAIL: Gradle wrapper properties are missing." >&2; exit 1; }

IOS_WORKFLOW="$ROOT_DIR/.github/workflows/ios-test-build.yml"
[ -s "$IOS_WORKFLOW" ] || { echo "FAIL: shared IPA workflow is missing." >&2; exit 1; }

wrapper_version="$(sed -nE 's#^distributionUrl=https\\://services[.]gradle[.]org/distributions/gradle-([0-9]+[.][0-9]+[.][0-9]+)-bin[.]zip$#\1#p' "$WRAPPER_PROPERTIES")"
wrapper_checksum="$(sed -n 's/^distributionSha256Sum=//p' "$WRAPPER_PROPERTIES")"
minimum_version="$(sed -nE "s/^[[:space:]]*MIN_GRADLE_VERSION:[[:space:]]*'([^']+)'.*/\\1/p" "$WORKFLOW")"
expected_checksum="b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"

[ -n "$wrapper_version" ] || { echo "FAIL: Gradle wrapper must use an exact official -bin distribution URL." >&2; exit 1; }
[ "$wrapper_version" = "$minimum_version" ] || {
  echo "FAIL: Android host CI minimum Gradle version ($minimum_version) must match wrapper version ($wrapper_version)." >&2
  exit 1
}
grep -Fq "grep -Fxq 'Gradle ${wrapper_version}' <<< \"\$gradle_output\"" "$IOS_WORKFLOW" || {
  echo "FAIL: IPA toolchain assertion must match shared Gradle wrapper version ($wrapper_version)." >&2
  exit 1
}
[ "$wrapper_checksum" = "$expected_checksum" ] || {
  echo "FAIL: Gradle $wrapper_version distribution checksum does not match the reviewed official release checksum." >&2
  exit 1
}
printf 'PASS: Gradle wrapper %s and Android host CI minimum are aligned with the verified distribution checksum.\n' "$wrapper_version"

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

[ -s "$INIT_SCRIPT" ] || { echo "FAIL: authoritative host-task outcome init script is missing." >&2; exit 1; }
for expected in \
  'BuildService<BuildServiceParameters.None>' \
  'OperationCompletionListener' \
  'BuildEventsListenerRegistry' \
  'onTaskCompletion(outcomeService)' \
  'NUVIO_HOST_TASK_OUTCOME=' \
  'outputs.upToDateWhen { false }' \
  'outputs.cacheIf' \
  'if (task instanceof Test)' \
  'task.maxParallelForks = 2' \
  'if (gradle.parent == null)'; do
  grep -Fq "$expected" "$INIT_SCRIPT" || {
    echo "FAIL: host-task lifecycle init script must contain '$expected'." >&2
    exit 1
  }
done

if grep -Eq 'gradle\.taskGraph\.(afterTask|whenReady)' "$INIT_SCRIPT"; then
  echo "FAIL: host outcome instrumentation must not register configuration-cache-incompatible task-graph listeners." >&2
  exit 1
fi

grep -Fq 'println("NUVIO_HOST_TASK_OUTCOME=${outcome}")' "$INIT_SCRIPT" || {
  echo "FAIL: host outcome marker must be emitted directly by the task-finish event." >&2
  exit 1
}
if grep -Fq 'AutoCloseable' "$INIT_SCRIPT" || grep -Fq 'void close(' "$INIT_SCRIPT"; then
  echo "FAIL: host outcome marker must not be emitted from BuildService close lifecycle callbacks." >&2
  exit 1
fi

[ -s "$ROOT_DIR/scripts/tests/test-host-task-outcome-init.sh" ] || {
  echo "FAIL: configuration-cache/composite-build regression fixture is missing." >&2
  exit 1
}

# JVM flags must match across the fixture, build logic and the full host suite.
# Different heap or metaspace settings leave a second Gradle daemon resident.
if ! grep -Fq "HOST_GRADLE_JVMARGS: '-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'" "$WORKFLOW" ||
   [ "$(grep -Fc -- '"-Dorg.gradle.jvmargs=$HOST_GRADLE_JVMARGS"' "$WORKFLOW")" -ne 2 ] ||
   ! grep -Fq -- '"-Dorg.gradle.jvmargs=$HOST_GRADLE_JVMARGS"' "$ROOT_DIR/scripts/tests/test-host-task-outcome-init.sh"; then
  echo "FAIL: host validation must share one runner-local Gradle JVM configuration." >&2
  exit 1
fi

if grep -Fq -- '--no-build-cache' "$WORKFLOW"; then
  echo "FAIL: host regression must preserve dependency build-cache reuse." >&2
  exit 1
fi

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

collect_line="$(grep -nF 'name: Collect Android host test reports' "$WORKFLOW" | cut -d: -f1)"
manifest_line="$(grep -nF 'xargs -0 -r sha256sum > benchmark-diagnostics/SHA256SUMS' "$WORKFLOW" | cut -d: -f1)"
upload_line="$(grep -nF 'name: Upload Android host regression diagnostics' "$WORKFLOW" | cut -d: -f1)"
[ -n "$collect_line" ] && [ -n "$manifest_line" ] && [ -n "$upload_line" ] &&
  [ "$collect_line" -lt "$manifest_line" ] && [ "$manifest_line" -lt "$upload_line" ] || {
  echo "FAIL: diagnostic checksums must be generated after collection and before upload." >&2
  exit 1
}

printf 'PASS: Android host CI preserves Gradle failure status, captures buildSrc logs and uploads checksummed diagnostics after failures.\n'
