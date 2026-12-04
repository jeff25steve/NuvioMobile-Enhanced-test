#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ROOT_DIR="${1:-$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)}"
LIB_DIR="$ROOT_DIR/composeApp/libs"
REPORT_DIR="$ROOT_DIR/build/reports/media3-aar-inventory"
TEMP_DIR="$(mktemp -d)"
cleanup() {
    rm -rf "$TEMP_DIR"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || fail "Required command not found: $1"
}

for command_name in git sha256sum unzip jar awk sort; do
    require_command "$command_name"
done

[ -d "$LIB_DIR" ] || fail "Media3 AAR directory not found: $LIB_DIR"
git -C "$ROOT_DIR" rev-parse --show-toplevel >/dev/null 2>&1 \
    || fail "Repository root is not inside a Git working tree: $ROOT_DIR"

mkdir -p "$REPORT_DIR"
rm -f "$REPORT_DIR/manifest.tsv"
printf 'artifact\tgit_blob_sha\tsha256\tclass_count\tnative_abis\tpom_properties_count\taar_metadata\n' \
    > "$REPORT_DIR/manifest.tsv"

AARS='
lib-decoder-av1-release.aar
lib-decoder-ffmpeg-release.aar
lib-decoder-mpegh-release.aar
lib-exoplayer-release.aar
lib-ui-release.aar
lib-common-release.aar
lib-extractor-release.aar
'

for artifact in $AARS; do
    aar="$LIB_DIR/$artifact"
    [ -s "$aar" ] || fail "Required custom AAR is missing or empty: $artifact"

    report="$REPORT_DIR/${artifact%.aar}"
    mkdir -p "$report"

    git_blob_sha="$(git -C "$ROOT_DIR" hash-object "$aar")"
    sha256="$(sha256sum "$aar" | awk '{ print $1 }')"

    if ! unzip -Z1 "$aar" > "$report/archive-entries.txt" 2> "$TEMP_DIR/unzip.err"; then
        cat "$TEMP_DIR/unzip.err" >&2
        fail "Cannot read AAR archive: $artifact"
    fi
    sort -o "$report/archive-entries.txt" "$report/archive-entries.txt"

    if ! unzip -p "$aar" classes.jar > "$TEMP_DIR/classes.jar" 2> "$TEMP_DIR/classes.err"; then
        cat "$TEMP_DIR/classes.err" >&2
        fail "Cannot extract classes.jar from $artifact"
    fi
    [ -s "$TEMP_DIR/classes.jar" ] || fail "AAR has an empty classes.jar: $artifact"
    if ! jar tf "$TEMP_DIR/classes.jar" > "$TEMP_DIR/class-entries.txt" 2> "$TEMP_DIR/jar.err"; then
        cat "$TEMP_DIR/jar.err" >&2
        fail "Cannot read classes.jar in $artifact"
    fi
    awk '/\.class$/ { print }' "$TEMP_DIR/class-entries.txt" | sort -u > "$report/classes.txt"
    class_count="$(awk 'END { print NR + 0 }' "$report/classes.txt")"

    awk -F/ '/^jni\/[^/]+\/.*\.so$/ { print }' "$report/archive-entries.txt" \
        > "$report/native-libraries.txt"
    awk -F/ '/^jni\/[^/]+\/.*\.so$/ && !seen[$2]++ { print $2 }' \
        "$report/archive-entries.txt" | sort > "$report/native-abis.txt"
    if [ ! -s "$report/native-abis.txt" ]; then
        printf 'none\n' > "$report/native-abis.txt"
        native_abis=none
    else
        native_abis="$(awk 'BEGIN { sep="" } { printf "%s%s", sep, $0; sep="," } END { print "" }' "$report/native-abis.txt")"
    fi

    : > "$report/pom-properties.txt"
    pom_count=0
    while IFS= read -r pom_path; do
        [ -n "$pom_path" ] || continue
        pom_count=$((pom_count + 1))
        {
            printf '[%s]\n' "$pom_path"
            if ! unzip -p "$aar" "$pom_path"; then
                fail "Cannot extract Maven metadata $pom_path from $artifact"
            fi
            printf '\n'
        } >> "$report/pom-properties.txt"
    done <<EOF_POMS
$(grep -E '^META-INF/maven/.+/pom\.properties$' "$report/archive-entries.txt" || true)
EOF_POMS
    if [ "$pom_count" -eq 0 ]; then
        printf 'NOT PRESENT\n' > "$report/pom-properties.txt"
    fi

    metadata_path='META-INF/com/android/build/gradle/aar-metadata.properties'
    if grep -Fxq "$metadata_path" "$report/archive-entries.txt"; then
        if ! unzip -p "$aar" "$metadata_path" > "$report/aar-metadata.properties"; then
            fail "Cannot extract AAR metadata from $artifact"
        fi
        metadata_status=present
    else
        printf 'NOT PRESENT\n' > "$report/aar-metadata.properties"
        metadata_status=absent
    fi

    printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
        "$artifact" "$git_blob_sha" "$sha256" "$class_count" "$native_abis" \
        "$pom_count" "$metadata_status" >> "$REPORT_DIR/manifest.tsv"
done

printf 'PASS: inventoried seven custom Media3 AARs. Report: %s\n' "$REPORT_DIR/manifest.tsv"
