#!/usr/bin/env bash
# Read-only receipt for the exact public four-ABI Rust JNI task output.
# The CargoNdkBuild TaskAction validates ELF headers when it executes; this
# independently validates the inventory even when Gradle restores its output.
set -euo pipefail

fail() {
  printf '%s\n' 'Invalid four-ABI Rust JNI output inventory.' >&2
  exit 1
}

[[ $# -eq 1 ]] || fail
root=$1
[[ "$root" == */cargo/jniLibs && "$root" != -* ]] || fail
cargo=${root%/*}
build=${cargo%/*}
for directory in "$build" "$cargo" "$root"; do
  [[ ! -L "$directory" && -d "$directory" ]] || fail
done
expected_root=$root
[[ "$root" == /* ]] || expected_root="$PWD/$root"
actual_root=$(realpath -e -- "$root" 2>/dev/null) || fail
[[ "$actual_root" == "$expected_root" ]] || fail

# Detect any unexpected entry (including hidden files) without collecting an
# unbounded directory listing or printing an untrusted filename.
extra=$(find -P "$root" -mindepth 1 -maxdepth 1 ! \( -name arm64-v8a -o -name armeabi-v7a -o -name x86 -o -name x86_64 \) -printf x -quit 2>/dev/null) || fail
[[ -z "$extra" ]] || fail
libraries=()
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
  directory="$root/$abi"
  [[ ! -L "$directory" && -d "$directory" ]] || fail
  extra=$(find -P "$directory" -mindepth 1 -maxdepth 1 ! -name libaiostreams_native.so -printf x -quit 2>/dev/null) || fail
  [[ -z "$extra" ]] || fail
  lib="$directory/libaiostreams_native.so"
  [[ ! -L "$lib" && -f "$lib" && -s "$lib" ]] || fail
  actual_lib=$(realpath -e -- "$lib" 2>/dev/null) || fail
  [[ "$actual_lib" == "$expected_root/$abi/libaiostreams_native.so" ]] || fail
  libraries+=("$lib")
done

# Publish nothing until every path and hash succeeds.
receipt=$(sha256sum -- "${libraries[@]}" 2>/dev/null) || fail
printf '%s\n%s\n' 'NUVIO_RAW_RUST_JNI_SHA256_V1' "$receipt"
