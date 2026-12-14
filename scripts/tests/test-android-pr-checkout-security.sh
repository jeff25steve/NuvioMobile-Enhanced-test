#!/usr/bin/env bash
set -euo pipefail

workflow_root="${1:-.github/workflows}"

check_workflow() {
  local workflow="$1"
  awk '
    function finish_step() {
      if (in_checkout && !secure) {
        printf "FAIL: %s has an actions/checkout step without persist-credentials: false\n", FILENAME > "/dev/stderr"
        failed = 1
      }
      in_checkout = 0
      secure = 0
    }
    /^[[:space:]]*-[[:space:]]/ {
      indent = match($0, /[^ ]/) - 1
      if (in_step && indent <= step_indent) {
        finish_step()
        in_step = 0
      }
      if (!in_step) {
        in_step = 1
        step_indent = indent
      }
    }
    {
      if (in_step && index($0, "uses: actions/checkout@") > 0) {
        in_checkout = 1
        found++
      }
      if (in_checkout && $0 ~ /^[[:space:]]*persist-credentials:[[:space:]]*false[[:space:]]*$/) {
        secure = 1
      }
    }
    END {
      finish_step()
      if (found == 0) {
        printf "FAIL: %s has no actions/checkout step\n", FILENAME > "/dev/stderr"
        failed = 1
      }
      exit failed
    }
  ' "$workflow"
}

# Mutation-test the checker itself so removing or inverting the policy cannot
# silently make the contract pass.
fixture_dir="$(mktemp -d)"
trap 'rm -rf "$fixture_dir"' EXIT
cat > "$fixture_dir/secure.yml" <<'YAML'
jobs:
  build:
    steps:
      - name: Checkout
        uses: actions/checkout@v6
        with:
          persist-credentials: false
      - name: Build
        run: ./gradlew assemble
YAML
check_workflow "$fixture_dir/secure.yml"
sed 's/persist-credentials: false/persist-credentials: true/' "$fixture_dir/secure.yml" > "$fixture_dir/insecure.yml"
if check_workflow "$fixture_dir/insecure.yml" 2>/dev/null; then
  echo 'FAIL: credential-persisting checkout fixture was accepted.' >&2
  exit 1
fi
sed '/persist-credentials: false/d' "$fixture_dir/secure.yml" > "$fixture_dir/missing.yml"
if check_workflow "$fixture_dir/missing.yml" 2>/dev/null; then
  echo 'FAIL: checkout without an explicit credential policy was accepted.' >&2
  exit 1
fi
printf 'PASS: checkout contract rejects enabled and unspecified credential persistence.\n'

workflows=(
  pr-full-debug-build.yml
  pr-playstore-debug-build.yml
  android-host-regression.yml
  android-startup-benchmark-contract.yml
  pr-template-check.yml
)
for workflow in "${workflows[@]}"; do
  path="$workflow_root/$workflow"
  if [[ ! -s "$path" ]]; then
    echo "FAIL: required workflow is missing or empty: $path" >&2
    exit 1
  fi
  check_workflow "$path"
  printf 'PASS: %s checkout credentials are not persisted.\n' "$workflow"
done
