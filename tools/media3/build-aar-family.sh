#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
SOURCE_ROOT="${1:-}"
EXPECTED_SOURCE_COMMIT="7286492527b8db7116f56abe836cba62002e3029"
EXPECTED_WRAPPER_JAR_GIT_BLOB_SHA1="41d9927a4d4fb3f96a785543079b8df6723c946b"
EXPECTED_GRADLE_DISTRIBUTION_SHA256="61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83"
EXPECTED_NDK_VERSION="29.0.14206865"
EXPECTED_CMAKE_VERSION="3.31.6"
EXPECTED_MESON_VERSION="1.6.1"
EXPECTED_NINJA_VERSION="1.11.1"
EXPECTED_NASM_VERSION="2.16.03"
EXPECTED_JAVA_MAJOR="17"
OUTPUT_ROOT="${MEDIA3_AAR_OUTPUT_DIR:-$REPO_ROOT/build/media3-1.11.1-aars}"
INVENTORY_SCRIPT="$REPO_ROOT/scripts/media3/inventory-custom-aars.sh"
BASELINE_INVENTORY="$REPO_ROOT/build/reports/media3-aar-inventory/manifest.tsv"
TEMP_DIR="$(mktemp -d)"
STAGING_ROOT=""
cleanup() {
    rm -rf "$TEMP_DIR"
    if [ -n "$STAGING_ROOT" ]; then
        rm -rf "$STAGING_ROOT"
    fi
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || fail "Required build command not found: $1"
}

version_equals() {
    actual="$1"
    expected="$2"
    label="$3"
    [ "$actual" = "$expected" ] || fail "$label must be $expected; found $actual."
}

[ -n "$SOURCE_ROOT" ] || fail "Usage: $0 PATH_TO_CLEAN_PINNED_MEDIA3_CHECKOUT"
[ -d "$SOURCE_ROOT/.git" ] || fail "Media3 source root is not a Git checkout: $SOURCE_ROOT"
SOURCE_ROOT="$(CDPATH= cd -- "$SOURCE_ROOT" && pwd)"
[ ! -e "$OUTPUT_ROOT" ] && [ ! -L "$OUTPUT_ROOT" ] || fail "Staging output already exists; preserve/review it or choose a new MEDIA3_AAR_OUTPUT_DIR: $OUTPUT_ROOT"
mkdir -p "$(dirname -- "$OUTPUT_ROOT")"
STAGING_ROOT="$(mktemp -d "$(dirname -- "$OUTPUT_ROOT")/.media3-aar-family.XXXXXX")"
python3 "$REPO_ROOT/scripts/media3/validate-aar-provenance.py" "$REPO_ROOT/tools/media3/manifest/1.11.1.json" >/dev/null
sh "$REPO_ROOT/scripts/tests/test-media3-aar-provenance.sh"
sh "$REPO_ROOT/scripts/tests/test-media3-build-pipeline-contract.sh"
sh "$INVENTORY_SCRIPT" "$REPO_ROOT" >/dev/null
[ -s "$BASELINE_INVENTORY" ] || fail "Baseline AAR ABI inventory could not be generated."

for command_name in git java javac cmake meson ninja nasm python3 bash unzip zipinfo jar javap sha256sum awk sed grep find sort; do
    require_command "$command_name"
done

sh "$REPO_ROOT/scripts/tests/test-media3-1.11.1-source-upgrade.sh"

sh "$REPO_ROOT/scripts/tests/test-media3-aar-inventory.sh"

ACTUAL_SOURCE_COMMIT="$(git -C "$SOURCE_ROOT" rev-parse HEAD)"
[ "$ACTUAL_SOURCE_COMMIT" = "$EXPECTED_SOURCE_COMMIT" ] \
    || fail "Expected custom Media3 source commit $EXPECTED_SOURCE_COMMIT; found $ACTUAL_SOURCE_COMMIT."
grep -Eq '^releaseVersion = "1\.11\.1"$' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 checkout does not declare releaseVersion 1.11.1."
grep -Eq '^distributionUrl=.*gradle-9\.6\.1-all\.zip

grep -Fqx 'androidGradlePlugin = "9.1.1"' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 checkout must use Android Gradle Plugin 9.1.1."
grep -Fqx 'kotlinGradlePlugin = "2.5.0"' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 checkout must use Kotlin Gradle Plugin 2.5.0."

JAVA_VERSION="$(java -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p')"
version_equals "$JAVA_VERSION" "$EXPECTED_JAVA_MAJOR" "Java major version"
version_equals "$(cmake --version | awk 'NR == 1 { print $3 }')" "$EXPECTED_CMAKE_VERSION" "CMake version"
version_equals "$(meson --version)" "$EXPECTED_MESON_VERSION" "Meson version"
version_equals "$(ninja --version)" "$EXPECTED_NINJA_VERSION" "Ninja version"
version_equals "$(nasm -v | awk '{ print $3 }')" "$EXPECTED_NASM_VERSION" "NASM version"
version_equals "$(python3 --version | awk '{ print $2 }')" "3.12.8" "Python version"

NDK_PATH="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK_PATH" ] || fail "Set ANDROID_NDK_HOME or ANDROID_NDK_ROOT to the pinned Android NDK."
[ -f "$NDK_PATH/source.properties" ] || fail "Android NDK source.properties is missing."
NDK_VERSION="$(sed -n 's/^Pkg.Revision = //p' "$NDK_PATH/source.properties" | tr -d '\r')"
version_equals "$NDK_VERSION" "$EXPECTED_NDK_VERSION" "Android NDK version"
export ANDROID_NDK_HOME="$NDK_PATH"
export ANDROID_NDK_ROOT="$NDK_PATH"

ANDROID_SDK_PATH="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
[ -n "$ANDROID_SDK_PATH" ] || fail "Set ANDROID_SDK_ROOT or ANDROID_HOME to the Android SDK."
[ -d "$ANDROID_SDK_PATH/platforms/android-36" ] \
    || fail "Android SDK platform android-36 is required by the pinned Media3 source."
export ANDROID_SDK_ROOT="$ANDROID_SDK_PATH"
export ANDROID_HOME="$ANDROID_SDK_PATH"

HOST_PLATFORM="${ANDROID_NDK_HOST:-}"
if [ -z "$HOST_PLATFORM" ]; then
    case "$(uname -s):$(uname -m)" in
        Linux:x86_64) HOST_PLATFORM="linux-x86_64" ;;
        Darwin:arm64) HOST_PLATFORM="darwin-arm64" ;;
        Darwin:x86_64) HOST_PLATFORM="darwin-x86_64" ;;
        *) fail "Unsupported NDK host platform; set ANDROID_NDK_HOST explicitly." ;;
    esac
fi
export ANDROID_NDK_HOST="$HOST_PLATFORM"
LLVM_READELF="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-readelf"
[ -x "$LLVM_READELF" ] || fail "Pinned NDK llvm-readelf is missing: $LLVM_READELF"

# Patch the clean source checkout before adding untracked native dependency trees.
sh "$REPO_ROOT/tools/media3/apply-patches.sh" "$SOURCE_ROOT"

# Record the exact patch-series inputs, tracked source diff, and copied overlay
# files so the eventual AAR set can be traced to the reviewed source state.
python3 - "$REPO_ROOT/tools/media3/manifest/1.11.1.json" "$REPO_ROOT" "$SOURCE_ROOT" "$STAGING_ROOT/source-patch-provenance.txt" <<'PY'
import hashlib
import json
import pathlib
import subprocess
import sys

manifest_path, repo_root, source_root, report_path = map(pathlib.Path, sys.argv[1:])
manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
patch_dir = repo_root / "tools/media3/patches/1.11.1"
lines = [
    f"media3_source_commit={manifest['source']['commit']}",
    f"source_patch_count={len(manifest['source_patch_files'])}",
]
for name in manifest["source_patch_files"]:
    path = patch_dir / name
    if not path.is_file():
        raise SystemExit(f"FAIL: missing source patch for provenance: {name}")
    lines.append(f"patch_sha256.{name}={hashlib.sha256(path.read_bytes()).hexdigest()}")

diff = subprocess.run(
    ["git", "-C", str(source_root), "diff", "--binary", "HEAD"],
    check=True,
    stdout=subprocess.PIPE,
).stdout
lines.append(f"patched_tracked_diff_sha256={hashlib.sha256(diff).hexdigest()}")

overlay_files = (
    "libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/FfmpegAudioDecoder.java",
    "libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/FfmpegAudioRenderer.java",
    "libraries/decoder_ffmpeg/src/main/jni/ffmpeg_jni.cc",
    "libraries/decoder_ffmpeg/src/main/jni/downmix_math.h",
    "libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_buffer.h",
    "libraries/decoder_ffmpeg/src/androidTest/java/androidx/media3/decoder/ffmpeg/FfmpegDownmixApiContractTest.java",
)
for name in overlay_files:
    path = source_root / name
    if not path.is_file():
        raise SystemExit(f"FAIL: missing copied source overlay for provenance: {name}")
    lines.append(f"overlay_sha256.{name}={hashlib.sha256(path.read_bytes()).hexdigest()}")

report_path.write_text("\n".join(lines) + "\n", encoding="utf-8")
PY

# Prepare pinned dav1d/cpu_features/MPEG-H inputs and build AV1 for all ABIs.
sh "$REPO_ROOT/tools/media3/prepare-native-dependencies.sh" "$SOURCE_ROOT"

sh "$REPO_ROOT/tools/media3/build-ffmpeg-6.1.sh" "$SOURCE_ROOT"

# Gradle's externalNativeBuild compiles the pinned MPEG-H source and JNI wrapper.
[ -f "$SOURCE_ROOT/libraries/decoder_mpegh/src/main/jni/libmpegh/CMakeLists.txt" ] \
    || fail "Pinned Fraunhofer MPEG-H source is missing its CMake project."

sh "$REPO_ROOT/tools/media3/tests/test-downmix-math.sh"

set -- \
    :lib-common:test \
    :lib-extractor:test \
    :lib-exoplayer:test \
    :lib-ui:test \
    :lib-decoder-av1:test \
    :lib-decoder-ffmpeg:test \
    :lib-decoder-ffmpeg:compileDebugAndroidTestJavaWithJavac \
    :lib-decoder-mpegh:test
(
    cd "$SOURCE_ROOT"
    ./gradlew --no-daemon --stacktrace --max-workers=2 "$@"
)

set -- \
    :lib-common:bundleReleaseAar \
    :lib-extractor:bundleReleaseAar \
    :lib-exoplayer:bundleReleaseAar \
    :lib-ui:bundleReleaseAar \
    :lib-decoder-av1:bundleReleaseAar \
    :lib-decoder-ffmpeg:bundleReleaseAar \
    :lib-decoder-mpegh:bundleReleaseAar
(
    cd "$SOURCE_ROOT"
    ./gradlew --no-daemon --stacktrace --max-workers=2 "$@"
)

ARTIFACT_REPORT="$STAGING_ROOT/manifest.tsv"
printf 'artifact\tsha256\tgit_blob_sha1\tnative_abis\n' > "$ARTIFACT_REPORT"

verify_api() {
    aar="$1"
    class_name="$2"
    method="$3"
    classes_jar="$TEMP_DIR/$(basename "$aar").classes.jar"
    unzip -p "$aar" classes.jar > "$classes_jar"
    javap -classpath "$classes_jar" "$class_name" > "$TEMP_DIR/api.txt" 2> "$TEMP_DIR/javap.err" \
        || {
            cat "$TEMP_DIR/javap.err" >&2
            fail "Cannot inspect required API class $class_name in $(basename "$aar")."
        }
    grep -Fq "$method" "$TEMP_DIR/api.txt" \
        || fail "Required API $class_name.$method is missing from $(basename "$aar")."
}

verify_aar() {
    module="$1"
    artifact="$2"
    aar_dir="$SOURCE_ROOT/libraries/$module/build/outputs/aar"
    [ -d "$aar_dir" ] || fail "AAR output directory is missing for $module."
    find "$aar_dir" -maxdepth 1 -type f -name '*-release.aar' -print > "$TEMP_DIR/aar-files.txt"
    count="$(awk 'END { print NR + 0 }' "$TEMP_DIR/aar-files.txt")"
    [ "$count" -eq 1 ] || fail "Expected exactly one release AAR for $module; found $count."
    source_aar="$(sed -n '1p' "$TEMP_DIR/aar-files.txt")"
    destination="$STAGING_ROOT/$artifact"
    cp "$source_aar" "$destination"

    unzip -Z1 "$destination" > "$TEMP_DIR/archive-entries.txt" \
        || fail "Cannot read generated AAR: $artifact"
    grep -Fxq 'classes.jar' "$TEMP_DIR/archive-entries.txt" \
        || fail "Generated AAR is missing classes.jar: $artifact"
    grep -Fxq 'AndroidManifest.xml' "$TEMP_DIR/archive-entries.txt" \
        || fail "Generated AAR is missing AndroidManifest.xml: $artifact"

    abis="$(awk -F/ '$1 == "jni" && NF >= 3 && $3 ~ /\.so$/ { print $2 }' "$TEMP_DIR/archive-entries.txt" | sort -u)"
    abi_count="$(printf '%s\n' "$abis" | awk 'NF { count++ } END { print count + 0 }')"
    if [ -n "$abis" ]; then
        abis_csv="$(printf '%s\n' "$abis" | awk 'NF { printf "%s%s", sep, $0; sep="," } END { print "" }')"
    else
        abis_csv="none"
    fi
    baseline_abis="$(awk -F '\t' -v artifact="$artifact" 'NR > 1 && $1 == artifact { print $5 }' "$BASELINE_INVENTORY")"
    [ -n "$baseline_abis" ] || fail "Baseline ABI inventory has no row for $artifact."
    if [ "$baseline_abis" != "none" ]; then
        for baseline_abi in $(printf '%s' "$baseline_abis" | tr ',' ' '); do
            printf '%s\n' "$abis" | grep -Fxq "$baseline_abi" \
                || fail "$artifact lost baseline native ABI $baseline_abi."
        done
    fi

    case "$module" in
        decoder_av1|decoder_ffmpeg|decoder_mpegh)
            [ "$abi_count" -eq 4 ] || fail "$artifact must contain four native ABIs; found: $abis"
            for ABI in armeabi-v7a arm64-v8a x86 x86_64; do
                printf '%s\n' "$abis" | grep -Fxq "$ABI" || fail "$artifact is missing native ABI $ABI."
                abi_library_count="$(awk -F/ -v abi="$ABI" '$1 == "jni" && $2 == abi && $3 ~ /\.so$/ { count++ } END { print count + 0 }' "$TEMP_DIR/archive-entries.txt")"
                [ "$abi_library_count" -gt 0 ] || fail "$artifact has no native library for ABI $ABI."
            done
            ;;
    esac

    entry_index=0
    while IFS= read -r entry; do
        case "$entry" in
            jni/*/*.so)
                entry_index=$((entry_index + 1))
                native_file="$TEMP_DIR/native-$entry_index.so"
                unzip -p "$destination" "$entry" > "$native_file"
                "$LLVM_READELF" -h -lW "$native_file" > "$TEMP_DIR/elf.txt" \
                    || fail "llvm-readelf could not inspect $entry in $artifact."
                python3 - "$TEMP_DIR/elf.txt" "$entry" <<'PY'
import pathlib
import re
import sys

text = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
entry = sys.argv[2]
machine_match = re.search(r"^\s*Machine:\s*(.+?)\s*$", text, re.MULTILINE)
if machine_match is None:
    raise SystemExit(f"FAIL: cannot read ELF machine type in {entry}")
machine = machine_match.group(1).strip()
abi = entry.split("/")[1]
expected_machines = {
    "armeabi-v7a": {"ARM"},
    "arm64-v8a": {"AArch64", "AArch64 (ILP32)"},
    "x86": {"Intel 80386"},
    "x86_64": {"Advanced Micro Devices X86-64"},
}.get(abi)
if expected_machines is None or machine not in expected_machines:
    raise SystemExit(f"FAIL: {entry} has ELF machine {machine}; expected one of {expected_machines}")

loads = [line.split() for line in text.splitlines() if line.lstrip().startswith("LOAD ")]
if not loads:
    raise SystemExit(f"FAIL: no ELF LOAD segments found in {entry}")
for fields in loads:
    try:
        alignment = int(fields[-1], 16)
    except (ValueError, IndexError):
        raise SystemExit(f"FAIL: cannot parse ELF LOAD alignment in {entry}")
    if alignment < 16384:
        raise SystemExit(f"FAIL: {entry} has {alignment}-byte LOAD alignment; 16 KiB is required")
PY
                ;;
        esac
    done < "$TEMP_DIR/archive-entries.txt"

    case "$artifact" in
        lib-decoder-av1-release.aar)
            for license_asset in assets/LICENSE-DAV1D.txt assets/LICENSE-CPU_FEATURES.txt; do
                grep -Fxq "$license_asset" "$TEMP_DIR/archive-entries.txt" \
                    || fail "AV1 AAR is missing required third-party license asset: $license_asset"
            done
            ;;
        lib-decoder-ffmpeg-release.aar)
            for license_asset in assets/NOTICE.md assets/LICENSE-GPL-3.0.txt assets/LICENSE-LGPL-2.1.txt; do
                grep -Fxq "$license_asset" "$TEMP_DIR/archive-entries.txt" \
                    || fail "FFmpeg AAR is missing required license asset: $license_asset"
            done
            for method in setAudioOutputChannels setDownmixNormalizationEnabled setCenterMixLevelDb isCenterMixActive isAudioPathActive; do
                verify_api "$destination" "androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer" "$method"
            done
            ;;
        lib-decoder-mpegh-release.aar)
            grep -Fxq 'assets/LICENSE-FRAUNHOFER-MPEGH.txt' "$TEMP_DIR/archive-entries.txt" \
                || fail "MPEG-H AAR is missing the complete Fraunhofer redistribution license."
            ;;
        lib-exoplayer-release.aar)
            verify_api "$destination" "androidx.media3.exoplayer.DefaultRenderersFactory" "setMapDV7ToHevc"
            ;;
        lib-ui-release.aar)
            verify_api "$destination" "androidx.media3.ui.PlayerView" "hideControllerImmediately"
            verify_api "$destination" "androidx.media3.ui.PlayerView" "showProgress"
            ;;
    esac

    sha256="$(sha256sum "$destination" | awk '{ print $1 }')"
    git_blob_sha="$(git -C "$REPO_ROOT" hash-object "$destination")"
    printf '%s\t%s\t%s\t%s\n' "$artifact" "$sha256" "$git_blob_sha" "$abis_csv" \
        >> "$ARTIFACT_REPORT"
}

while IFS='|' read -r module artifact; do
    [ -n "$module" ] || continue
    verify_aar "$module" "$artifact"
done <<'EOF_ARTIFACTS'
common|lib-common-release.aar
extractor|lib-extractor-release.aar
exoplayer|lib-exoplayer-release.aar
ui|lib-ui-release.aar
decoder_av1|lib-decoder-av1-release.aar
decoder_ffmpeg|lib-decoder-ffmpeg-release.aar
decoder_mpegh|lib-decoder-mpegh-release.aar
EOF_ARTIFACTS

cp "$REPO_ROOT/tools/media3/manifest/1.11.1.json" "$STAGING_ROOT/build-spec.json"
NATIVE_REPORT_DIR="$STAGING_ROOT/native-build"
mkdir -p "$NATIVE_REPORT_DIR"
for report in media3-native-dependencies.txt media3-ffmpeg-native-build.txt; do
    source_report="$SOURCE_ROOT/build/reports/$report"
    [ -s "$source_report" ] || fail "Native build provenance report is missing: $source_report"
    cp "$source_report" "$NATIVE_REPORT_DIR/$report"
done
cp "$STAGING_ROOT/source-patch-provenance.txt" "$NATIVE_REPORT_DIR/source-patch-provenance.txt"

python3 - "$STAGING_ROOT/build-spec.json" "$ARTIFACT_REPORT" "$STAGING_ROOT/build-result.json" <<'PY'
import csv
import json
import pathlib
import sys

spec_path = pathlib.Path(sys.argv[1])
report_path = pathlib.Path(sys.argv[2])
result_path = pathlib.Path(sys.argv[3])
spec = json.loads(spec_path.read_text(encoding="utf-8"))
with report_path.open(encoding="utf-8", newline="") as stream:
    artifacts = list(csv.DictReader(stream, delimiter="\t"))
if len(artifacts) != 7:
    raise SystemExit(f"FAIL: expected seven staged AARs in build report; found {len(artifacts)}")
by_name = {row["artifact"]: row for row in artifacts}
for artifact in spec["artifacts"]:
    row = by_name.get(artifact["file"])
    if row is None:
        raise SystemExit(f"FAIL: missing staged AAR report for {artifact['file']}")
    artifact["target_sha256"] = row["sha256"]
    artifact["target_git_blob_sha1"] = row["git_blob_sha1"]
    artifact["native_abis"] = [] if row["native_abis"] == "none" else row["native_abis"].split(",")
spec["ffmpeg"]["native_build"]["status"] = "built"
spec["build_result"] = {
    "status": "built",
    "source_commit": spec["source"]["commit"],
    "toolchain": spec["toolchain"],
    "source_patch_files": spec["source_patch_files"],
    "native_reports": [
        "native-build/media3-native-dependencies.txt",
        "native-build/media3-ffmpeg-native-build.txt",
        "native-build/source-patch-provenance.txt"
    ],
    "artifact_report": "manifest.tsv",
    "checks": [
        "seven release AAR outputs",
        "custom public API inspection with javap",
        "four-ABI decoder artifact coverage",
        "16 KiB ELF LOAD segment alignment",
        "Media3 host unit tests",
        "FFmpeg downmix native math tests"
    ]
}
result_path.write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")
PY
python3 "$REPO_ROOT/scripts/media3/validate-aar-provenance.py" "$STAGING_ROOT/build-result.json" >/dev/null
(
    cd "$STAGING_ROOT"
    sha256sum ./*.aar > SHA256SUMS
)

[ ! -e "$OUTPUT_ROOT" ] && [ ! -L "$OUTPUT_ROOT" ] \
    || fail "Output path appeared while the build was running; refusing to overwrite: $OUTPUT_ROOT"
mv "$STAGING_ROOT" "$OUTPUT_ROOT"
STAGING_ROOT=""
ARTIFACT_REPORT="$OUTPUT_ROOT/manifest.tsv"

printf 'PASS: seven Media3 1.11.1 custom AARs staged with API, baseline-ABI and 16 KiB ELF checks.\n'
printf 'Staging directory: %s\n' "$OUTPUT_ROOT"
printf 'Artifact report: %s/manifest.tsv\n' "$OUTPUT_ROOT"
printf 'App binaries were not modified.\n'
 "$SOURCE_ROOT/gradle/wrapper/gradle-wrapper.properties" \
    || fail "Pinned Media3 checkout does not use its isolated Gradle 9.6.1 wrapper."
grep -Fqx "distributionSha256Sum=$EXPECTED_GRADLE_DISTRIBUTION_SHA256" "$SOURCE_ROOT/gradle/wrapper/gradle-wrapper.properties" \
    || fail "Pinned Media3 checkout does not verify the official Gradle 9.6.1 all-distribution checksum."
WRAPPER_JAR="$SOURCE_ROOT/gradle/wrapper/gradle-wrapper.jar"
[ -s "$WRAPPER_JAR" ] || fail "Pinned Media3 Gradle wrapper JAR is missing."
ACTUAL_WRAPPER_JAR_GIT_BLOB_SHA1="$(git -C "$SOURCE_ROOT" hash-object "$WRAPPER_JAR")"
[ "$ACTUAL_WRAPPER_JAR_GIT_BLOB_SHA1" = "$EXPECTED_WRAPPER_JAR_GIT_BLOB_SHA1" ] \
    || fail "Pinned Media3 wrapper JAR differs from the exact reviewed source commit."

grep -Fqx 'androidGradlePlugin = "9.1.1"' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 checkout must use Android Gradle Plugin 9.1.1."
grep -Fqx 'kotlinGradlePlugin = "2.5.0"' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 checkout must use Kotlin Gradle Plugin 2.5.0."

JAVA_VERSION="$(java -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p')"
version_equals "$JAVA_VERSION" "$EXPECTED_JAVA_MAJOR" "Java major version"
version_equals "$(cmake --version | awk 'NR == 1 { print $3 }')" "$EXPECTED_CMAKE_VERSION" "CMake version"
version_equals "$(meson --version)" "$EXPECTED_MESON_VERSION" "Meson version"
version_equals "$(ninja --version)" "$EXPECTED_NINJA_VERSION" "Ninja version"
version_equals "$(nasm -v | awk '{ print $3 }')" "$EXPECTED_NASM_VERSION" "NASM version"
version_equals "$(python3 --version | awk '{ print $2 }')" "3.12.8" "Python version"

NDK_PATH="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK_PATH" ] || fail "Set ANDROID_NDK_HOME or ANDROID_NDK_ROOT to the pinned Android NDK."
[ -f "$NDK_PATH/source.properties" ] || fail "Android NDK source.properties is missing."
NDK_VERSION="$(sed -n 's/^Pkg.Revision = //p' "$NDK_PATH/source.properties" | tr -d '\r')"
version_equals "$NDK_VERSION" "$EXPECTED_NDK_VERSION" "Android NDK version"
export ANDROID_NDK_HOME="$NDK_PATH"
export ANDROID_NDK_ROOT="$NDK_PATH"

ANDROID_SDK_PATH="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
[ -n "$ANDROID_SDK_PATH" ] || fail "Set ANDROID_SDK_ROOT or ANDROID_HOME to the Android SDK."
[ -d "$ANDROID_SDK_PATH/platforms/android-36" ] \
    || fail "Android SDK platform android-36 is required by the pinned Media3 source."
export ANDROID_SDK_ROOT="$ANDROID_SDK_PATH"
export ANDROID_HOME="$ANDROID_SDK_PATH"

HOST_PLATFORM="${ANDROID_NDK_HOST:-}"
if [ -z "$HOST_PLATFORM" ]; then
    case "$(uname -s):$(uname -m)" in
        Linux:x86_64) HOST_PLATFORM="linux-x86_64" ;;
        Darwin:arm64) HOST_PLATFORM="darwin-arm64" ;;
        Darwin:x86_64) HOST_PLATFORM="darwin-x86_64" ;;
        *) fail "Unsupported NDK host platform; set ANDROID_NDK_HOST explicitly." ;;
    esac
fi
export ANDROID_NDK_HOST="$HOST_PLATFORM"
LLVM_READELF="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-readelf"
[ -x "$LLVM_READELF" ] || fail "Pinned NDK llvm-readelf is missing: $LLVM_READELF"

# Patch the clean source checkout before adding untracked native dependency trees.
sh "$REPO_ROOT/tools/media3/apply-patches.sh" "$SOURCE_ROOT"

# Prepare pinned dav1d/cpu_features/MPEG-H inputs and build AV1 for all ABIs.
sh "$REPO_ROOT/tools/media3/prepare-native-dependencies.sh" "$SOURCE_ROOT"

sh "$REPO_ROOT/tools/media3/build-ffmpeg-6.1.sh" "$SOURCE_ROOT"

# Gradle's externalNativeBuild compiles the pinned MPEG-H source and JNI wrapper.
[ -f "$SOURCE_ROOT/libraries/decoder_mpegh/src/main/jni/libmpegh/CMakeLists.txt" ] \
    || fail "Pinned Fraunhofer MPEG-H source is missing its CMake project."

sh "$REPO_ROOT/tools/media3/tests/test-downmix-math.sh"

set -- \
    :lib-common:test \
    :lib-extractor:test \
    :lib-exoplayer:test \
    :lib-ui:test \
    :lib-decoder-av1:test \
    :lib-decoder-ffmpeg:test \
    :lib-decoder-ffmpeg:compileDebugAndroidTestJavaWithJavac \
    :lib-decoder-mpegh:test
(
    cd "$SOURCE_ROOT"
    ./gradlew --no-daemon --stacktrace --max-workers=2 "$@"
)

set -- \
    :lib-common:bundleReleaseAar \
    :lib-extractor:bundleReleaseAar \
    :lib-exoplayer:bundleReleaseAar \
    :lib-ui:bundleReleaseAar \
    :lib-decoder-av1:bundleReleaseAar \
    :lib-decoder-ffmpeg:bundleReleaseAar \
    :lib-decoder-mpegh:bundleReleaseAar
(
    cd "$SOURCE_ROOT"
    ./gradlew --no-daemon --stacktrace --max-workers=2 "$@"
)

ARTIFACT_REPORT="$STAGING_ROOT/manifest.tsv"
printf 'artifact\tsha256\tgit_blob_sha1\tnative_abis\n' > "$ARTIFACT_REPORT"

verify_api() {
    aar="$1"
    class_name="$2"
    method="$3"
    classes_jar="$TEMP_DIR/$(basename "$aar").classes.jar"
    unzip -p "$aar" classes.jar > "$classes_jar"
    javap -classpath "$classes_jar" "$class_name" > "$TEMP_DIR/api.txt" 2> "$TEMP_DIR/javap.err" \
        || {
            cat "$TEMP_DIR/javap.err" >&2
            fail "Cannot inspect required API class $class_name in $(basename "$aar")."
        }
    grep -Fq "$method" "$TEMP_DIR/api.txt" \
        || fail "Required API $class_name.$method is missing from $(basename "$aar")."
}

verify_aar() {
    module="$1"
    artifact="$2"
    aar_dir="$SOURCE_ROOT/libraries/$module/build/outputs/aar"
    [ -d "$aar_dir" ] || fail "AAR output directory is missing for $module."
    find "$aar_dir" -maxdepth 1 -type f -name '*-release.aar' -print > "$TEMP_DIR/aar-files.txt"
    count="$(awk 'END { print NR + 0 }' "$TEMP_DIR/aar-files.txt")"
    [ "$count" -eq 1 ] || fail "Expected exactly one release AAR for $module; found $count."
    source_aar="$(sed -n '1p' "$TEMP_DIR/aar-files.txt")"
    destination="$STAGING_ROOT/$artifact"
    cp "$source_aar" "$destination"

    unzip -Z1 "$destination" > "$TEMP_DIR/archive-entries.txt" \
        || fail "Cannot read generated AAR: $artifact"
    grep -Fxq 'classes.jar' "$TEMP_DIR/archive-entries.txt" \
        || fail "Generated AAR is missing classes.jar: $artifact"
    grep -Fxq 'AndroidManifest.xml' "$TEMP_DIR/archive-entries.txt" \
        || fail "Generated AAR is missing AndroidManifest.xml: $artifact"

    abis="$(awk -F/ '$1 == "jni" && NF >= 3 && $3 ~ /\.so$/ { print $2 }' "$TEMP_DIR/archive-entries.txt" | sort -u)"
    abi_count="$(printf '%s\n' "$abis" | awk 'NF { count++ } END { print count + 0 }')"
    if [ -n "$abis" ]; then
        abis_csv="$(printf '%s\n' "$abis" | awk 'NF { printf "%s%s", sep, $0; sep="," } END { print "" }')"
    else
        abis_csv="none"
    fi
    baseline_abis="$(awk -F '\t' -v artifact="$artifact" 'NR > 1 && $1 == artifact { print $5 }' "$BASELINE_INVENTORY")"
    [ -n "$baseline_abis" ] || fail "Baseline ABI inventory has no row for $artifact."
    if [ "$baseline_abis" != "none" ]; then
        for baseline_abi in $(printf '%s' "$baseline_abis" | tr ',' ' '); do
            printf '%s\n' "$abis" | grep -Fxq "$baseline_abi" \
                || fail "$artifact lost baseline native ABI $baseline_abi."
        done
    fi

    case "$module" in
        decoder_av1|decoder_ffmpeg|decoder_mpegh)
            [ "$abi_count" -eq 4 ] || fail "$artifact must contain four native ABIs; found: $abis"
            for ABI in armeabi-v7a arm64-v8a x86 x86_64; do
                printf '%s\n' "$abis" | grep -Fxq "$ABI" || fail "$artifact is missing native ABI $ABI."
                abi_library_count="$(awk -F/ -v abi="$ABI" '$1 == "jni" && $2 == abi && $3 ~ /\.so$/ { count++ } END { print count + 0 }' "$TEMP_DIR/archive-entries.txt")"
                [ "$abi_library_count" -gt 0 ] || fail "$artifact has no native library for ABI $ABI."
            done
            ;;
    esac

    entry_index=0
    while IFS= read -r entry; do
        case "$entry" in
            jni/*/*.so)
                entry_index=$((entry_index + 1))
                native_file="$TEMP_DIR/native-$entry_index.so"
                unzip -p "$destination" "$entry" > "$native_file"
                "$LLVM_READELF" -h -lW "$native_file" > "$TEMP_DIR/elf.txt" \
                    || fail "llvm-readelf could not inspect $entry in $artifact."
                python3 - "$TEMP_DIR/elf.txt" "$entry" <<'PY'
import pathlib
import re
import sys

text = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
entry = sys.argv[2]
machine_match = re.search(r"^\s*Machine:\s*(.+?)\s*$", text, re.MULTILINE)
if machine_match is None:
    raise SystemExit(f"FAIL: cannot read ELF machine type in {entry}")
machine = machine_match.group(1).strip()
abi = entry.split("/")[1]
expected_machines = {
    "armeabi-v7a": {"ARM"},
    "arm64-v8a": {"AArch64", "AArch64 (ILP32)"},
    "x86": {"Intel 80386"},
    "x86_64": {"Advanced Micro Devices X86-64"},
}.get(abi)
if expected_machines is None or machine not in expected_machines:
    raise SystemExit(f"FAIL: {entry} has ELF machine {machine}; expected one of {expected_machines}")

loads = [line.split() for line in text.splitlines() if line.lstrip().startswith("LOAD ")]
if not loads:
    raise SystemExit(f"FAIL: no ELF LOAD segments found in {entry}")
for fields in loads:
    try:
        alignment = int(fields[-1], 16)
    except (ValueError, IndexError):
        raise SystemExit(f"FAIL: cannot parse ELF LOAD alignment in {entry}")
    if alignment < 16384:
        raise SystemExit(f"FAIL: {entry} has {alignment}-byte LOAD alignment; 16 KiB is required")
PY
                ;;
        esac
    done < "$TEMP_DIR/archive-entries.txt"

    case "$artifact" in
        lib-decoder-av1-release.aar)
            for license_asset in assets/LICENSE-DAV1D.txt assets/LICENSE-CPU_FEATURES.txt; do
                grep -Fxq "$license_asset" "$TEMP_DIR/archive-entries.txt" \
                    || fail "AV1 AAR is missing required third-party license asset: $license_asset"
            done
            ;;
        lib-decoder-ffmpeg-release.aar)
            for license_asset in assets/NOTICE.md assets/LICENSE-GPL-3.0.txt assets/LICENSE-LGPL-2.1.txt; do
                grep -Fxq "$license_asset" "$TEMP_DIR/archive-entries.txt" \
                    || fail "FFmpeg AAR is missing required license asset: $license_asset"
            done
            for method in setAudioOutputChannels setDownmixNormalizationEnabled setCenterMixLevelDb isCenterMixActive isAudioPathActive; do
                verify_api "$destination" "androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer" "$method"
            done
            ;;
        lib-decoder-mpegh-release.aar)
            grep -Fxq 'assets/LICENSE-FRAUNHOFER-MPEGH.txt' "$TEMP_DIR/archive-entries.txt" \
                || fail "MPEG-H AAR is missing the complete Fraunhofer redistribution license."
            ;;
        lib-exoplayer-release.aar)
            verify_api "$destination" "androidx.media3.exoplayer.DefaultRenderersFactory" "setMapDV7ToHevc"
            ;;
        lib-ui-release.aar)
            verify_api "$destination" "androidx.media3.ui.PlayerView" "hideControllerImmediately"
            verify_api "$destination" "androidx.media3.ui.PlayerView" "showProgress"
            ;;
    esac

    sha256="$(sha256sum "$destination" | awk '{ print $1 }')"
    git_blob_sha="$(git -C "$REPO_ROOT" hash-object "$destination")"
    printf '%s\t%s\t%s\t%s\n' "$artifact" "$sha256" "$git_blob_sha" "$abis_csv" \
        >> "$ARTIFACT_REPORT"
}

while IFS='|' read -r module artifact; do
    [ -n "$module" ] || continue
    verify_aar "$module" "$artifact"
done <<'EOF_ARTIFACTS'
common|lib-common-release.aar
extractor|lib-extractor-release.aar
exoplayer|lib-exoplayer-release.aar
ui|lib-ui-release.aar
decoder_av1|lib-decoder-av1-release.aar
decoder_ffmpeg|lib-decoder-ffmpeg-release.aar
decoder_mpegh|lib-decoder-mpegh-release.aar
EOF_ARTIFACTS

cp "$REPO_ROOT/tools/media3/manifest/1.11.1.json" "$STAGING_ROOT/build-spec.json"
NATIVE_REPORT_DIR="$STAGING_ROOT/native-build"
mkdir -p "$NATIVE_REPORT_DIR"
for report in media3-native-dependencies.txt media3-ffmpeg-native-build.txt; do
    source_report="$SOURCE_ROOT/build/reports/$report"
    [ -s "$source_report" ] || fail "Native build provenance report is missing: $source_report"
    cp "$source_report" "$NATIVE_REPORT_DIR/$report"
done

python3 - "$STAGING_ROOT/build-spec.json" "$ARTIFACT_REPORT" "$STAGING_ROOT/build-result.json" <<'PY'
import csv
import json
import pathlib
import sys

spec_path = pathlib.Path(sys.argv[1])
report_path = pathlib.Path(sys.argv[2])
result_path = pathlib.Path(sys.argv[3])
spec = json.loads(spec_path.read_text(encoding="utf-8"))
with report_path.open(encoding="utf-8", newline="") as stream:
    artifacts = list(csv.DictReader(stream, delimiter="\t"))
if len(artifacts) != 7:
    raise SystemExit(f"FAIL: expected seven staged AARs in build report; found {len(artifacts)}")
by_name = {row["artifact"]: row for row in artifacts}
for artifact in spec["artifacts"]:
    row = by_name.get(artifact["file"])
    if row is None:
        raise SystemExit(f"FAIL: missing staged AAR report for {artifact['file']}")
    artifact["target_sha256"] = row["sha256"]
    artifact["target_git_blob_sha1"] = row["git_blob_sha1"]
    artifact["native_abis"] = [] if row["native_abis"] == "none" else row["native_abis"].split(",")
spec["ffmpeg"]["native_build"]["status"] = "built"
spec["build_result"] = {
    "status": "built",
    "source_commit": spec["source"]["commit"],
    "toolchain": spec["toolchain"],
    "source_patch_files": spec["source_patch_files"],
    "native_reports": [
        "native-build/media3-native-dependencies.txt",
        "native-build/media3-ffmpeg-native-build.txt"
    ],
    "artifact_report": "manifest.tsv",
    "checks": [
        "seven release AAR outputs",
        "custom public API inspection with javap",
        "four-ABI decoder artifact coverage",
        "16 KiB ELF LOAD segment alignment",
        "Media3 host unit tests",
        "FFmpeg downmix native math tests"
    ]
}
result_path.write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")
PY
python3 "$REPO_ROOT/scripts/media3/validate-aar-provenance.py" "$STAGING_ROOT/build-result.json" >/dev/null
(
    cd "$STAGING_ROOT"
    sha256sum ./*.aar > SHA256SUMS
)

[ ! -e "$OUTPUT_ROOT" ] && [ ! -L "$OUTPUT_ROOT" ] \
    || fail "Output path appeared while the build was running; refusing to overwrite: $OUTPUT_ROOT"
mv "$STAGING_ROOT" "$OUTPUT_ROOT"
STAGING_ROOT=""
ARTIFACT_REPORT="$OUTPUT_ROOT/manifest.tsv"

printf 'PASS: seven Media3 1.11.1 custom AARs staged with API, baseline-ABI and 16 KiB ELF checks.\n'
printf 'Staging directory: %s\n' "$OUTPUT_ROOT"
printf 'Artifact report: %s/manifest.tsv\n' "$OUTPUT_ROOT"
printf 'App binaries were not modified.\n'
