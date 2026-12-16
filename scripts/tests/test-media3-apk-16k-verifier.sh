#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
APK_VERIFIER="$REPO_DIR/tools/media3/verify-apk-16k.sh"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ -s "$APK_VERIFIER" ] || fail "APK verifier is missing."
command -v python3 >/dev/null 2>&1 || fail "python3 is required."

TEMP_DIR="$(mktemp -d)"
cleanup() { rm -rf "$TEMP_DIR"; }
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

BIN_DIR="$TEMP_DIR/bin"
READELF="$TEMP_DIR/ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
mkdir -p "$BIN_DIR" "$(dirname "$READELF")"

cat > "$BIN_DIR/zipalign" <<'STUB'
#!/bin/sh
set -eu
[ "$1" = "-c" ] && [ "$2" = "-P" ] && [ "$3" = "16" ] || {
    echo "Unexpected zipalign arguments: $*" >&2
    exit 2
}
exit 0
STUB

cat > "$BIN_DIR/unzip" <<'STUB'
#!/bin/sh
set -eu
case "$1" in
    -Z1) cat "$FIXTURE_ENTRIES" ;;
    -p) printf '%s\n' "$3" ;;
    *) echo "Unexpected unzip arguments: $*" >&2; exit 2 ;;
esac
STUB

cat > "$READELF" <<'STUB'
#!/bin/sh
set -eu
entry="$(cat "$3")"
case "$entry" in
    lib/armeabi-v7a/*)
        machine="${FIXTURE_ARM32_MACHINE:-ARM}"
        alignment="${FIXTURE_ARM32_ALIGNMENT:-0x1000}"
        ;;
    lib/arm64-v8a/*)
        machine="${FIXTURE_ARM64_MACHINE:-AArch64}"
        alignment="${FIXTURE_ARM64_ALIGNMENT:-0x4000}"
        ;;
    lib/x86/*)
        machine="${FIXTURE_X86_MACHINE:-Intel 80386}"
        alignment="${FIXTURE_X86_ALIGNMENT:-0x1000}"
        ;;
    lib/x86_64/*)
        machine="${FIXTURE_X86_64_MACHINE:-Advanced Micro Devices X86-64}"
        alignment="${FIXTURE_X86_64_ALIGNMENT:-0x4000}"
        ;;
    *)
        echo "Unexpected ELF fixture: $entry" >&2
        exit 2
        ;;
esac
printf '  Machine: %s\n' "$machine"
printf '  LOAD 0x000000 0x000000 0x000000 0x001000 0x001000 R E %s\n' "$alignment"
STUB

chmod +x "$BIN_DIR/zipalign" "$BIN_DIR/unzip" "$READELF"
cat > "$TEMP_DIR/native-entries.txt" <<'ENTRIES'
lib/armeabi-v7a/libaiostreams_ass.so
lib/arm64-v8a/libaiostreams_ass.so
lib/x86/libfixture.so
lib/x86_64/libfixture.so
ENTRIES
printf 'apk-fixture\n' > "$TEMP_DIR/fixture.apk"

export PATH="$BIN_DIR:$PATH"
export ANDROID_NDK_HOME="$TEMP_DIR/ndk"
export ANDROID_NDK_HOST="linux-x86_64"
export FIXTURE_ENTRIES="$TEMP_DIR/native-entries.txt"

# Android's 16 KiB device compatibility check applies to 64-bit ABIs.
# A 4 KiB PT_LOAD in the 32-bit ARM/x86 libraries must not fail the APK gate.
if env \
    FIXTURE_ARM32_ALIGNMENT=0x1000 \
    FIXTURE_ARM64_ALIGNMENT=0x4000 \
    FIXTURE_X86_ALIGNMENT=0x1000 \
    FIXTURE_X86_64_ALIGNMENT=0x4000 \
    sh "$APK_VERIFIER" "$TEMP_DIR/fixture.apk" > "$TEMP_DIR/valid.log" 2>&1; then
    :
else
    cat "$TEMP_DIR/valid.log" >&2
    fail "Verifier rejected a valid APK fixture with 4 KiB 32-bit and 16 KiB 64-bit ELF alignment."
fi

grep -Fq "PASS: 16 KiB ZIP and ELF alignment:" "$TEMP_DIR/valid.log" \
    || fail "Verifier did not report the valid APK fixture as passing."

# Keep the gate strict for 64-bit libraries: a 4 KiB arm64 PT_LOAD must fail.
if env \
    FIXTURE_ARM32_ALIGNMENT=0x4000 \
    FIXTURE_ARM64_ALIGNMENT=0x1000 \
    FIXTURE_X86_ALIGNMENT=0x4000 \
    FIXTURE_X86_64_ALIGNMENT=0x4000 \
    sh "$APK_VERIFIER" "$TEMP_DIR/fixture.apk" > "$TEMP_DIR/invalid.log" 2>&1; then
    fail "Verifier accepted an APK fixture with a 4 KiB arm64 PT_LOAD."
fi

grep -Fq "lib/arm64-v8a/libaiostreams_ass.so" "$TEMP_DIR/invalid.log" \
    || {
        cat "$TEMP_DIR/invalid.log" >&2
        fail "Verifier failed without identifying the unaligned 64-bit library."
    }

printf 'PASS: APK verifier accepts valid 32-bit 4 KiB ELF layouts and rejects unaligned 64-bit ELF layouts.\n'
