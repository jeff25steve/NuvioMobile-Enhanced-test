#!/bin/sh
set -eu

if [ "$#" -lt 1 ]; then
    printf 'Usage: %s APK [APK ...]\n' "$0" >&2
    exit 2
fi

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

for command_name in unzip zipalign python3; do
    command -v "$command_name" >/dev/null 2>&1 || fail "Required command not found: $command_name"
done

NDK_PATH="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK_PATH" ] || fail "Set ANDROID_NDK_HOME or ANDROID_NDK_ROOT."
HOST_PLATFORM="${ANDROID_NDK_HOST:-}"
if [ -z "$HOST_PLATFORM" ]; then
    case "$(uname -s):$(uname -m)" in
        Linux:x86_64) HOST_PLATFORM="linux-x86_64" ;;
        Darwin:arm64) HOST_PLATFORM="darwin-arm64" ;;
        Darwin:x86_64) HOST_PLATFORM="darwin-x86_64" ;;
        *) fail "Unsupported NDK host platform; set ANDROID_NDK_HOST." ;;
    esac
fi
LLVM_READELF="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-readelf"
[ -x "$LLVM_READELF" ] || fail "NDK llvm-readelf not found: $LLVM_READELF"

TEMP_DIR="$(mktemp -d)"
cleanup() { rm -rf "$TEMP_DIR"; }
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

for apk in "$@"; do
    [ -s "$apk" ] || fail "APK is missing or empty: $apk"
    zipalign -c -P 16 -v 4 "$apk" || fail "APK does not satisfy 16 KiB ZIP alignment: $apk"
    unzip -Z1 "$apk" > "$TEMP_DIR/entries.txt" || fail "Cannot inspect APK archive: $apk"
    awk '/^lib\/(armeabi-v7a|arm64-v8a|x86|x86_64)\/[^/]+\.so$/ { print }' "$TEMP_DIR/entries.txt" > "$TEMP_DIR/native-libs.txt"
    [ -s "$TEMP_DIR/native-libs.txt" ] || fail "APK contains no packaged Android native libraries: $apk"

    index=0
    while IFS= read -r entry; do
        index=$((index + 1))
        native_file="$TEMP_DIR/native-$index.so"
        report="$TEMP_DIR/native-$index.elf.txt"
        unzip -p "$apk" "$entry" > "$native_file" || fail "Cannot extract $entry from $apk"
        "$LLVM_READELF" -h -lW "$native_file" > "$report" || fail "Cannot inspect ELF headers for $entry"
        python3 - "$report" "$entry" <<'PY'
import pathlib
import re
import sys

report = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
entry = sys.argv[2]
machine = re.search(r"^\s*Machine:\s*(.+?)\s*$", report, re.MULTILINE)
if machine is None:
    raise SystemExit(f"FAIL: missing ELF machine header: {entry}")
abi = entry.split("/")[1]
expected = {
    "armeabi-v7a": {"ARM"},
    "arm64-v8a": {"AArch64"},
    "x86": {"Intel 80386"},
    "x86_64": {"Advanced Micro Devices X86-64"},
}[abi]
if machine.group(1).strip() not in expected:
    raise SystemExit(f"FAIL: {entry} has machine {machine.group(1).strip()}, expected {expected}")
loads = [line.split() for line in report.splitlines() if re.match(r"^\s*LOAD\s", line)]
if not loads:
    raise SystemExit(f"FAIL: no PT_LOAD segments found: {entry}")
minimum_alignment = 16384 if abi in {"arm64-v8a", "x86_64"} else 4096
for fields in loads:
    try:
        alignment = int(fields[-1], 16)
    except (ValueError, IndexError):
        raise SystemExit(f"FAIL: cannot parse PT_LOAD alignment: {entry}")
    if alignment < minimum_alignment:
        minimum_kib = minimum_alignment // 1024
        raise SystemExit(
            f"FAIL: {entry} has PT_LOAD alignment {alignment}, below "
            f"{minimum_kib} KiB for ABI {abi}"
        )
PY
    done < "$TEMP_DIR/native-libs.txt"
    printf 'PASS: 16 KiB ZIP and ELF alignment: %s\n' "$apk"
done
