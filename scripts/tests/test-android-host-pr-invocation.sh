#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"
CONTRACT_WORKFLOW="$ROOT_DIR/.github/workflows/android-startup-benchmark-contract.yml"
HOST_WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"
PUSH_BENCHMARK_WORKFLOW="$ROOT_DIR/.github/workflows/android-startup-profile-benchmark.yml"

for file in "$CONTRACT_WORKFLOW" "$HOST_WORKFLOW" "$PUSH_BENCHMARK_WORKFLOW"; do
  [[ -s "$file" ]] || { echo "FAIL: required workflow is missing: $file" >&2; exit 1; }
done

# Android source/test PRs targeting the integration branch must activate the
# contract workflow, not just APK compilation. Keep common and Android test
# source trees in the path filter so host regressions cannot silently skip CI.
grep -Fq 'pull_request:' "$CONTRACT_WORKFLOW" || { echo "FAIL: host regression gate must run on pull requests." >&2; exit 1; }
grep -Fq '      - main-build-testing' "$CONTRACT_WORKFLOW" || { echo "FAIL: PR trigger must include main-build-testing." >&2; exit 1; }
for path in \
  "      - 'composeApp/src/**'" \
  "      - 'androidApp/src/**'" \
  "      - 'baselineProfile/src/**'" \
  "      - 'scripts/**'" \
  "      - '.github/workflows/android-host-regression.yml'" \
  "      - '.github/workflows/android-startup-benchmark-contract.yml'; do
  grep -Fq "$path" "$CONTRACT_WORKFLOW" || {
    echo "FAIL: PR path filter omits host/benchmark-relevant source: $path" >&2
    exit 1
  }
done

# Require a visible reusable-workflow job. A mere text reference or a build
# task inside another job is not equivalent to executing the host test suite.
awk '
  /^  host-regression:$/ { in_job=1; found=1; next }
  in_job && /^  [A-Za-z0-9_-]+:$/ { in_job=0 }
  in_job { print }
  END { if (!found) exit 1 }
' "$CONTRACT_WORKFLOW" > "${TMPDIR:-/tmp}/nuvio-host-regression-job.$$"
job_file="${TMPDIR:-/tmp}/nuvio-host-regression-job.$$"
trap 'rm -f "$job_file"' EXIT
grep -Fq 'uses: ./.github/workflows/android-host-regression.yml' "$job_file" || {
  echo "FAIL: PR contract workflow must invoke the reusable Android host regression workflow." >&2
  exit 1
}
grep -Fq 'secrets: inherit' "$job_file" || {
  echo "FAIL: reusable host workflow must inherit the runtime configuration secrets it requires." >&2
  exit 1
}

grep -Fq 'workflow_call:' "$HOST_WORKFLOW" || {
  echo "FAIL: Android host regression workflow must remain reusable." >&2
  exit 1
}
grep -Fq ':composeApp:testAndroidHostTest' "$HOST_WORKFLOW" || {
  echo "FAIL: reusable workflow must execute the Android host regression Gradle task." >&2
  exit 1
}

# The push-time four-way APK matrix must also wait for the same host gate.
# This prevents expensive profile/benchmark artifacts from being produced
# from a target revision whose Android host regression suite is red.
awk '
  /^  build:$/ { in_job=1; found=1; next }
  in_job && /^  [A-Za-z0-9_-]+:$/ { in_job=0 }
  in_job { print }
  END { if (!found) exit 1 }
' "$PUSH_BENCHMARK_WORKFLOW" > "${TMPDIR:-/tmp}/nuvio-benchmark-build-job.$"
build_job="${TMPDIR:-/tmp}/nuvio-benchmark-build-job.$"
trap 'rm -f "$build_job"' EXIT
grep -Fq 'needs: [preflight, host-tests]' "$build_job" || {
  echo "FAIL: profile/benchmark APK matrix must depend on both preflight and host regression jobs." >&2
  exit 1
}
grep -Fq 'uses: ./.github/workflows/android-host-regression.yml' "$PUSH_BENCHMARK_WORKFLOW" || {
  echo "FAIL: push-time profile pipeline must reuse the Android host regression workflow." >&2
  exit 1
}

echo "PASS: PR and push benchmark APK pipelines are both gated by Android host regression tests."
