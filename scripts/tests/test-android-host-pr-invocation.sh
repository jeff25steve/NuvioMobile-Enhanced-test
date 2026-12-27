#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"
CONTRACT_WORKFLOW="$ROOT_DIR/.github/workflows/android-startup-benchmark-contract.yml"
HOST_WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"
PUSH_BENCHMARK_WORKFLOW="$ROOT_DIR/.github/workflows/android-startup-profile-benchmark.yml"

for file in "$CONTRACT_WORKFLOW" "$HOST_WORKFLOW" "$PUSH_BENCHMARK_WORKFLOW"; do
  [[ -s "$file" ]] || { echo "FAIL: required workflow is missing: $file" >&2; exit 1; }
done

# Every PR targeting the integration branch must receive the stable
# contract check; the trusted planner selects the host lane by changed paths.
grep -Fq 'pull_request:' "$CONTRACT_WORKFLOW" || { echo "FAIL: host regression gate must run on pull requests." >&2; exit 1; }
grep -Eq '^[[:space:]]*branches:[[:space:]]*\[main-build-testing([[:space:]]*,|[[:space:]]*\])' "$CONTRACT_WORKFLOW" || { echo "FAIL: PR trigger must include main-build-testing." >&2; exit 1; }
grep -Fq 'ready_for_review' "$CONTRACT_WORKFLOW" || { echo "FAIL: ready-for-review must activate the validation lanes." >&2; exit 1; }
grep -Fq 'run_host_regression' "$CONTRACT_WORKFLOW" || { echo "FAIL: trusted planner must select the host regression lane." >&2; exit 1; }
grep -Fq 'python3 scripts/ci/pr-validation-plan.py' "$CONTRACT_WORKFLOW" || { echo "FAIL: PR workflow must use the trusted changed-file planner." >&2; exit 1; }
if grep -Fq '    paths:' "$CONTRACT_WORKFLOW"; then
  echo "FAIL: PR workflow-level paths filters can leave required checks pending." >&2
  exit 1
fi

# Require a visible reusable-workflow job. A mere text reference or a build
# task inside another job is not equivalent to executing the host test suite.
job_file="$(mktemp)"
build_job="$(mktemp)"
patched_job="$(mktemp)"
trap 'rm -f "$job_file" "$build_job" "$patched_job"' EXIT
awk '
  /^  host-regression:$/ { in_job=1; found=1; next }
  in_job && /^  [A-Za-z0-9_-]+:$/ { in_job=0 }
  in_job { print }
  END { if (!found) exit 1 }
' "$CONTRACT_WORKFLOW" > "$job_file"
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
' "$PUSH_BENCHMARK_WORKFLOW" > "$build_job"
awk '
  /^  patched-media3-ui:$/ { in_job=1; found=1; next }
  in_job && /^  [A-Za-z0-9_-]+:$/ { in_job=0 }
  in_job { print }
  END { if (!found) exit 1 }
' "$PUSH_BENCHMARK_WORKFLOW" > "$patched_job"
grep -Fq 'needs: [preflight]' "$patched_job" || {
  echo "FAIL: patched Media3 UI preparation must wait for benchmark preflight." >&2
  exit 1
}
grep -Fq 'sh tools/media3/prepare-patched-ui-for-app-build.sh' "$patched_job" || {
  echo "FAIL: benchmark pipeline must build and verify the patched Media3 UI artifact before APK compilation." >&2
  exit 1
}
grep -Fq 'needs: [preflight, host-tests, patched-media3-ui]' "$build_job" || {
  echo "FAIL: profile/benchmark APK matrix must depend on preflight, host regression and patched Media3 UI preparation." >&2
  exit 1
}
grep -Fq 'uses: ./.github/workflows/android-host-regression.yml' "$PUSH_BENCHMARK_WORKFLOW" || {
  echo "FAIL: push-time profile pipeline must reuse the Android host regression workflow." >&2
  exit 1
}

echo "PASS: PR and push benchmark APK pipelines are both gated by Android host regression tests."
