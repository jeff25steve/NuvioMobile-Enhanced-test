#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"
RUNNER_SOURCE="$ROOT_DIR/scripts/run-android-startup-profile-benchmark.sh"
[[ -s "$RUNNER_SOURCE" ]] || { echo "FAIL: missing desktop startup benchmark runner." >&2; exit 1; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FIXTURE="$TMP/repo"
mkdir -p "$FIXTURE/scripts" "$TMP/bin"
cp "$RUNNER_SOURCE" "$FIXTURE/scripts/run-android-startup-profile-benchmark.sh"
chmod +x "$FIXTURE/scripts/run-android-startup-profile-benchmark.sh"
cat > "$FIXTURE/local.properties" <<'PROPERTIES'
NUVIO_SUPABASE_URL=https://fixture.invalid
NUVIO_SUPABASE_ANON_KEY=fixture-only-not-a-secret
PROPERTIES
cat > "$FIXTURE/gradlew" <<'GRADLE'
#!/bin/sh
echo "Gradle must not run before device preflight completes." >&2
exit 99
GRADLE
chmod +x "$FIXTURE/gradlew"
cat > "$TMP/bin/unzip" <<'UNZIP'
#!/bin/sh
exit 0
UNZIP
cat > "$TMP/bin/adb" <<'ADB'
#!/bin/sh
if [ "$1" = devices ]; then
  printf 'List of devices attached\n'
  case "$FAKE_ADB_MODE" in
    zero) ;;
    unauthorized) printf 'fixture-unauthorized\tunauthorized\n' ;;
    multiple)
      printf 'fixture-one\tdevice\nfixture-two\tdevice\n'
      ;;
    api33-unrooted|api34-unprepared) printf 'fixture-one\tdevice\n' ;;
  esac
  exit 0
fi
if [ "$1" = -s ]; then
  shift
  serial="$1"
  shift
  case "$*" in
    "shell getprop ro.build.version.sdk")
      if [ "$FAKE_ADB_MODE" = api34-unprepared ]; then echo 34; else echo 33; fi ;;
    "shell getprop ro.product.manufacturer") echo Fixture ;;
    "shell getprop ro.product.model") echo Phone ;;
    "shell getprop ro.product.cpu.abi") echo arm64-v8a ;;
    "shell getprop ro.kernel.qemu") echo 0 ;;
    "shell getprop ro.hardware") echo qcom ;;
    "shell id") echo 'uid=2000(shell) gid=2000(shell)' ;;
    "shell su root id") echo 'su: permission denied' >&2; exit 1 ;;
    *) echo "Unexpected adb invocation: $serial $*" >&2; exit 90 ;;
  esac
  exit 0
fi
echo "Unexpected adb invocation: $*" >&2
exit 91
ADB
chmod +x "$TMP/bin/adb" "$TMP/bin/unzip"

run_rejected() {
  local mode="$1"
  local expected="$2"
  local output="$TMP/$mode.log"
  if (cd "$FIXTURE" && PATH="$TMP/bin:$PATH" FAKE_ADB_MODE="$mode" bash scripts/run-android-startup-profile-benchmark.sh) >"$output" 2>&1; then
    echo "FAIL: $mode unexpectedly passed desktop benchmark preflight." >&2
    cat "$output" >&2
    exit 1
  fi
  grep -Fq "$expected" "$output" || {
    echo "FAIL: $mode did not report the expected preflight reason: $expected" >&2
    cat "$output" >&2
    exit 1
  }
  if grep -Fq 'Gradle must not run' "$output"; then
    echo "FAIL: $mode reached Gradle after a rejected device preflight." >&2
    exit 1
  fi
}

run_rejected zero 'Found 0 ready devices.'
run_rejected unauthorized 'Found 0 ready devices.'
run_rejected multiple 'Found 2 ready devices.'
run_rejected api33-unrooted 'Authenticated Home measurement requires API 34+ or a rooted API 28-33 device.'
run_rejected api34-unprepared 'Prepare the exact official ExoPlayer publication'

printf 'PASS: desktop benchmark rejects zero, unauthorized and ambiguous devices, and protects signed-in Home from unrooted API 33 compilation-reset reinstall.\n'