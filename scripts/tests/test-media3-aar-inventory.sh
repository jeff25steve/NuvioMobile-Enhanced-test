#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
INVENTORY="$REPO_DIR/scripts/media3/inventory-custom-aars.sh"
TEMP_DIR="$(mktemp -d)"
ROOT_DIR="$TEMP_DIR/fixture-repo"
REPORT="$ROOT_DIR/build/reports/media3-aar-inventory"
cleanup() {
    rm -rf "$TEMP_DIR"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

grep -Fq 'trap cleanup EXIT' "$INVENTORY" \
    || { printf 'FAIL: inventory cleanup must run on normal exit.\n' >&2; exit 1; }
grep -Fq "trap 'exit 1' HUP INT TERM" "$INVENTORY" \
    || { printf 'FAIL: inventory termination signals must exit and invoke EXIT cleanup.\n' >&2; exit 1; }

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

command -v jar >/dev/null 2>&1 || fail "JDK jar command is required for fixture generation."
command -v git >/dev/null 2>&1 || fail "git is required for fixture generation."

mkdir -p "$ROOT_DIR/composeApp/libs"
git -C "$ROOT_DIR" init -q

AARS='
lib-decoder-av1-release.aar
lib-decoder-ffmpeg-release.aar
lib-decoder-mpegh-release.aar
lib-exoplayer-release.aar
lib-ui-release.aar
lib-common-release.aar
lib-extractor-release.aar
'

for name in $AARS; do
    fixture="$TEMP_DIR/fixture-$name"
    mkdir -p "$fixture/classes/com/example" "$fixture/jni/arm64-v8a" \
        "$fixture/META-INF/com/android/build/gradle" \
        "$fixture/META-INF/maven/com.example/$name"
    printf '\\xca\\xfe\\xba\\xbe' > "$fixture/classes/com/example/InventoryFixture.class"
    jar cf "$TEMP_DIR/classes.jar" -C "$fixture/classes" . >/dev/null
    cp "$TEMP_DIR/classes.jar" "$fixture/classes.jar"
    printf '<manifest package="com.example.fixture" />\n' > "$fixture/AndroidManifest.xml"
    printf 'minCompileSdk=24\n' > "$fixture/META-INF/com/android/build/gradle/aar-metadata.properties"
    printf 'version=1.11.1\n' > "$fixture/META-INF/maven/com.example/$name/pom.properties"
    printf '\\x7fELF' > "$fixture/jni/arm64-v8a/libfixture.so"
    jar cf "$ROOT_DIR/composeApp/libs/$name" -C "$fixture" . >/dev/null
    rm -rf "$fixture/classes" "$fixture/classes.jar"
done

[ -f "$INVENTORY" ] || fail "Inventory script does not exist: $INVENTORY"
sh "$INVENTORY" "$ROOT_DIR" >/dev/null

MANIFEST="$REPORT/manifest.tsv"
[ -s "$MANIFEST" ] || fail "Inventory manifest was not created."
COUNT="$(awk 'END { print NR - 1 }' "$MANIFEST")"
[ "$COUNT" -eq 7 ] || fail "Expected seven inventory rows, found $COUNT."
awk -F '\t' '
    NR > 1 {
        if (length($2) != 40 || $2 !~ /^[0-9a-f]+$/) exit 1
        if (length($3) != 64 || $3 !~ /^[0-9a-f]+$/) exit 1
        if ($4 !~ /^[0-9]+$/) exit 1
    }
    END { if (NR != 8) exit 1 }
' "$MANIFEST" || fail "Inventory manifest contains invalid hashes, counts or row totals."

for name in $AARS; do
    artifact_report="$REPORT/${name%.aar}"
    [ -s "$artifact_report/classes.txt" ] || fail "Missing class inventory for $name."
    grep -Fq 'com/example/InventoryFixture.class' "$artifact_report/classes.txt" \
        || fail "Known class missing from inventory for $name."
    grep -Fq 'arm64-v8a' "$artifact_report/native-abis.txt" \
        || fail "arm64-v8a missing from inventory for $name."
    grep -Fq 'version=1.11.1' "$artifact_report/pom-properties.txt" \
        || fail "Embedded Maven metadata missing for $name."
    grep -Fq 'minCompileSdk=24' "$artifact_report/aar-metadata.properties" \
        || fail "AAR metadata missing for $name."
done

rm -f "$ROOT_DIR/composeApp/libs/lib-ui-release.aar"
if sh "$INVENTORY" "$ROOT_DIR" >"$TEMP_DIR/missing.out" 2>&1; then
    fail "Inventory unexpectedly accepted a missing AAR."
fi
grep -Fq 'lib-ui-release.aar' "$TEMP_DIR/missing.out" \
    || fail "Missing-AAR error did not name the missing artifact."

printf 'not a zip archive\n' > "$ROOT_DIR/composeApp/libs/lib-ui-release.aar"
if sh "$INVENTORY" "$ROOT_DIR" >"$TEMP_DIR/corrupt.out" 2>&1; then
    fail "Inventory unexpectedly accepted a corrupt AAR."
fi
grep -Fq 'lib-ui-release.aar' "$TEMP_DIR/corrupt.out" \
    || fail "Corrupt-AAR error did not name the artifact."
grep -Fq 'Cannot read AAR archive' "$TEMP_DIR/corrupt.out" \
    || fail "Corrupt-AAR error did not identify archive corruption."

printf 'PASS: seven AAR inventories, hash/count validation, class/native/Maven/AAR metadata, and missing/corrupt artifact rejection.\n'
