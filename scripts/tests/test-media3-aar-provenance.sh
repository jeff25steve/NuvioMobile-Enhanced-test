#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
VALIDATOR="$REPO_DIR/scripts/media3/validate-aar-provenance.py"
MANIFEST="$REPO_DIR/tools/media3/manifest/1.11.1.json"
FFMPEG_BUILDER="$REPO_DIR/tools/media3/build-ffmpeg-6.1.sh"
AAR_BUILDER="$REPO_DIR/tools/media3/build-aar-family.sh"
BUILD_TOOLCHAIN_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0021-gradle-wrapper-checksum.patch"
PATCH_APPLIER="$REPO_DIR/tools/media3/apply-patches.sh"
AV1_ALIGNMENT_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0013-av1-16k-page-alignment.patch"
BUFFER_SEGMENT_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0014-art-large-object-buffer-segment.patch"
TRUEHD_CODEC_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0015-truehd-mlpa-codec-string.patch"
ID3_SNIFF_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0016-id3-sniff-peek-buffer-hardening.patch"
AAC_GAPLESS_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0017-mp4-aac-gapless-padding.patch"
EMPTY_TRUN_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0018-fmp4-empty-trun-guard.patch"
ADTS_MIDFRAME_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0019-adts-midframe-synchronization.patch"
ADTS_SYNC_TEST="$REPO_DIR/tools/media3/patches/1.11.1/AdtsExtractorNonParameterizedTest.java"
MATROSKA_LEGACY_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0020-matroska-legacy-muxingapp-id.patch"
AAC_GAPLESS_TEST="$REPO_DIR/tools/media3/patches/1.11.1/Mp4AacGaplessPaddingTest.java"
BUFFER_SEGMENT_TEST="$REPO_DIR/tools/media3/patches/1.11.1/BufferSegmentSizeTest.java"
TRUEHD_CODEC_TEST="$REPO_DIR/tools/media3/patches/1.11.1/TrueHdCodecMimeTypeTest.java"
NATIVE_DEPENDENCY_PREP="$REPO_DIR/tools/media3/prepare-native-dependencies.sh"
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

command -v python3 >/dev/null 2>&1 || fail "python3 is required."
[ -f "$VALIDATOR" ] || fail "Provenance validator is missing."
[ -s "$MANIFEST" ] || fail "Media3 1.11.1 manifest is missing."
[ -s "$FFMPEG_BUILDER" ] || fail "Pinned FFmpeg native build script is missing."
[ -s "$AAR_BUILDER" ] || fail "Pinned seven-AAR build orchestrator is missing."
[ -s "$BUILD_TOOLCHAIN_PATCH" ] || fail "Isolated Media3 build-toolchain patch is missing."
[ -s "$PATCH_APPLIER" ] || fail "Pinned Media3 patch applier is missing."
[ -s "$AV1_ALIGNMENT_PATCH" ] || fail "AV1 16 KiB ELF alignment patch is missing."
[ -s "$BUFFER_SEGMENT_PATCH" ] || fail "ART page-efficient common buffer patch is missing."
[ -s "$TRUEHD_CODEC_PATCH" ] || fail "TrueHD mlpa codec-string patch is missing."
[ -s "$ID3_SNIFF_PATCH" ] || fail "ID3 sniff allocation-hardening patch is missing."
[ -s "$AAC_GAPLESS_PATCH" ] || fail "AAC MP4 gapless padding patch is missing."
[ -s "$EMPTY_TRUN_PATCH" ] || fail "Empty fragmented-MP4 trun patch is missing."
[ -s "$ADTS_MIDFRAME_PATCH" ] || fail "ADTS mid-frame synchronization patch is missing."
[ -s "$MATROSKA_LEGACY_PATCH" ] || fail "Legacy Matroska MuxingApp 0x80 patch is missing."
[ -s "$ADTS_SYNC_TEST" ] || fail "ADTS mid-frame/reconnect regression tests are missing."
[ -s "$AAC_GAPLESS_TEST" ] || fail "AAC MP4 gapless regression tests are missing."
[ -s "$BUFFER_SEGMENT_TEST" ] || fail "ART buffer-segment regression test is missing."
[ -s "$TRUEHD_CODEC_TEST" ] || fail "TrueHD codec-string regression test is missing."
[ -s "$NATIVE_DEPENDENCY_PREP" ] || fail "Pinned native dependency preparation script is missing."
sh -n "$AAR_BUILDER" || fail "Seven-AAR build orchestrator has invalid shell syntax."
sh -n "$PATCH_APPLIER" || fail "Media3 source patch applier has invalid shell syntax."
sh -n "$NATIVE_DEPENDENCY_PREP" || fail "Native dependency preparation script has invalid shell syntax."
grep -Fq 'target_link_options(dav1dJNI PRIVATE "-Wl,-z,max-page-size=16384")' "$AV1_ALIGNMENT_PATCH" \
    || fail "AV1 16 KiB ELF alignment patch does not add the required linker flag."
grep -Fq 'target_link_options(dav1dJNI PRIVATE "-Wl,-z,max-page-size=16384")' "$PATCH_APPLIER" \
    || fail "Media3 patch applier does not verify AV1 16 KiB ELF alignment."

# The native build script must be valid POSIX shell and must expand its
# parameter/environment variables rather than treating them as escaped text.
sh -n "$FFMPEG_BUILDER" || fail "FFmpeg native build script has invalid shell syntax."
python3 - "$FFMPEG_BUILDER" <<'PY'
import pathlib
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
if r"\${" in source:
    raise SystemExit("FAIL: FFmpeg build script contains escaped shell parameter expansions.")
for required in (
    'MEDIA3_ROOT="${1:-',
    'NDK_PATH="${ANDROID_NDK_HOME:-',
    'HOST_PLATFORM="${ANDROID_NDK_HOST:-',
):
    if required not in source:
        raise SystemExit(f"FAIL: FFmpeg build script is missing an active expansion: {required}")
print("PASS: FFmpeg native build script has active POSIX shell parameter expansions.")
PY

python3 - "$AAR_BUILDER" "$BUILD_TOOLCHAIN_PATCH" <<'PY'
import pathlib
import sys

builder = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
patch = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
for expected in (
    'androidGradlePlugin = "9.1.1"',
    'kotlinComposeCompiler = "2.5.0"',
    'kotlinGradlePlugin = "2.5.0"',
):
    if expected not in builder:
        raise SystemExit(f"FAIL: AAR builder does not enforce the isolated toolchain pin: {expected}")
    if "+" + expected not in patch:
        raise SystemExit(f"FAIL: source-build patch does not apply the isolated toolchain pin: {expected}")
for previous in (
    '-androidGradlePlugin = "9.0.1"',
    '-kotlinComposeCompiler = "2.2.0"',
    '-kotlinGradlePlugin = "2.2.0"',
):
    if previous not in patch:
        raise SystemExit(f"FAIL: source-build patch does not explicitly replace the upstream pin: {previous}")
print("PASS: isolated Gradle/AGP/Kotlin toolchain pins are aligned across builder and source patch.")
PY

python3 - "$NATIVE_DEPENDENCY_PREP" <<'PY'
import pathlib
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
required = (
    "DAV1D_PATH/COPYING",
    "DAV1D_VERSION=\"1.5.5\"",
    "CPU_FEATURES_PATH/LICENSE",
    "MPEGH_PATH/LICENSE.txt",
    "6c7bee685677fd997a431302be4fea8ea4017606",
    "81d13c49649f0714dd41fb56bb246398b6584085",
    "335a2587fed4d769f8a21ae8816afd0aaa226b4f",
    "LICENSE-DAV1D.txt",
    "LICENSE-CPU_FEATURES.txt",
    "LICENSE-FRAUNHOFER-MPEGH.txt",
)
missing = [token for token in required if token not in source]
if missing:
    raise SystemExit("FAIL: native dependency preparation does not preserve licenses: " + ", ".join(missing))
print("PASS: AV1 and MPEG-H dependency license assets are sourced from pinned checkouts.")
PY

python3 - "$AAR_BUILDER" <<'PY'
import pathlib
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
required = (
    "7286492527b8db7116f56abe836cba62002e3029",
    'androidGradlePlugin = "9.1.1"',
    'kotlinGradlePlugin = "2.5.0"',
    "BASELINE_INVENTORY",
    "baseline_abi",
    "assets/LICENSE-LGPL-2.1.txt",
    "assets/LICENSE-DAV1D.txt",
    "assets/LICENSE-CPU_FEATURES.txt",
    "LICENSE-FRAUNHOFER-MPEGH.txt",
    ":lib-common:bundleReleaseAar",
    ":lib-extractor:bundleReleaseAar",
    ":lib-exoplayer:bundleReleaseAar",
    ":lib-ui:bundleReleaseAar",
    ":lib-decoder-av1:bundleReleaseAar",
    ":lib-decoder-ffmpeg:bundleReleaseAar",
    ":lib-decoder-mpegh:bundleReleaseAar",
    ":lib-common:test",
    ":lib-extractor:test",
    ":lib-exoplayer:test",
    ":lib-ui:test",
    ":lib-decoder-av1:test",
    ":lib-decoder-ffmpeg:test",
    ":lib-decoder-mpegh:test",
    "test-downmix-math.sh",
    "test-media3-1.11.1-source-upgrade.sh",
    "test-media3-aar-inventory.sh",
    "build/media3-1.11.1-aars",
    "build-result.json",
    "javap",
    "llvm-readelf",
)
missing = [token for token in required if token not in source]
if missing:
    raise SystemExit("FAIL: seven-AAR builder is missing required safeguards: " + ", ".join(missing))
if "composeApp/libs" in source:
    raise SystemExit("FAIL: seven-AAR builder must stage outputs and never replace app binaries.")
if source.count("lib-decoder-ffmpeg-release.aar)") != 1:
    raise SystemExit("FAIL: FFmpeg AAR validation must combine license and public API checks in one case arm.")
for overescaped in (r"awk -F '\\t'", r"printf '%s\\n'", r"/\\.so$/"):
    if overescaped in source:
        raise SystemExit(f"FAIL: seven-AAR builder contains an over-escaped shell/awk token: {overescaped}")
if 'mv "$STAGING_ROOT" "$OUTPUT_ROOT"' not in source or 'STAGING_ROOT=""' not in source:
    raise SystemExit("FAIL: successful build must promote the completed staging directory and preserve it from cleanup.")
if '[ ! -e "$OUTPUT_ROOT" ] && [ ! -L "$OUTPUT_ROOT" ]' not in source:
    raise SystemExit("FAIL: output path must be rechecked before promotion to avoid overwriting a concurrent output.")
print("PASS: seven-AAR builder pins sources, all modules, API checks, native ELF checks and safe staging promotion.")
PY

grep -Fq ":(exclude)android-libs" "$FFMPEG_BUILDER" \
    || fail "FFmpeg builder must reject source-tree contamination outside its owned output directory."

python3 "$VALIDATOR" "$MANIFEST" >/dev/null
python3 - "$MANIFEST" "$FFMPEG_BUILDER" <<'PY'
import json
import pathlib
import re
import sys

manifest = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
script = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
ffmpeg = manifest["native_dependencies"]["ffmpeg"]
native_build = manifest["ffmpeg"]["native_build"]
for assignment, expected in (("FFMPEG_COMMIT", ffmpeg["commit"]), ("FFMPEG_VERSION", ffmpeg["version"])):
    match = re.search(rf'^{assignment}="([^"]+)"/RELEASE" not in script:
    raise SystemExit("FAIL: FFmpeg builder does not verify the pinned source RELEASE file.")
print("PASS: FFmpeg builder commit/version pins match the manifest and verify the source RELEASE file.")
PY

python3 - "$VALIDATOR" "$MANIFEST" "$TEMP_DIR" <<'PY'
import copy
import json
import pathlib
import subprocess
import sys

validator = pathlib.Path(sys.argv[1])
manifest_path = pathlib.Path(sys.argv[2])
temp_dir = pathlib.Path(sys.argv[3])
baseline = json.loads(manifest_path.read_text(encoding="utf-8"))

def expect_rejected(name, mutate):
    candidate = copy.deepcopy(baseline)
    mutate(candidate)
    path = temp_dir / f"{name}.json"
    path.write_text(json.dumps(candidate), encoding="utf-8")
    result = subprocess.run(
        [sys.executable, str(validator), str(path)],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode == 0:
        raise SystemExit(f"FAIL: validator accepted invalid fixture: {name}")

expect_rejected(
    "ambiguous-source-ref",
    lambda value: value["source"].update(commit="1.11.1"),
)
expect_rejected(
    "unpinned-dav1d",
    lambda value: value["native_dependencies"]["dav1d"].update(commit=None),
)
expect_rejected(
    "missing-mpegh-license",
    lambda value: value["native_dependencies"]["mpeghdec"].update(license_asset=None),
)
expect_rejected(
    "missing-dav1d-license",
    lambda value: value["native_dependencies"]["dav1d"].update(license_asset=None),
)
expect_rejected(
    "missing-cpu-features-license",
    lambda value: value["native_dependencies"]["cpu_features"].update(license_asset=None),
)
expect_rejected(
    "missing-artifact",
    lambda value: value["artifacts"].pop(),
)
expect_rejected(
    "missing-ffmpeg-contract",
    lambda value: value["ffmpeg"]["required_apis"].remove("isAudioPathActive()"),
)
expect_rejected(
    "missing-nuvio-patch",
    lambda value: value["nuvio_common_extractor"]["patches"].pop(),
)
expect_rejected(
    "missing-source-build-patch",
    lambda value: value["source_patch_files"].pop(),
)
expect_rejected(
    "missing-16k-elf-alignment-policy",
    lambda value: value["artifact_policy"].update(minimum_jni_elf_load_alignment_bytes=4096),
)
expect_rejected(
    "malformed-output-hash",
    lambda value: value["artifacts"][0].update(target_sha256="not-a-sha256"),
)
expect_rejected(
    "malformed-target-git-blob",
    lambda value: value["artifacts"][0].update(target_git_blob_sha1="not-a-git-blob"),
)
expect_rejected(
    "missing-decoder-abi",
    lambda value: next(item for item in value["artifacts"] if item["file"] == "lib-decoder-av1-release.aar").update(native_abis=["arm64-v8a"]),
)
expect_rejected(
    "ffmpeg-native-source-mismatch",
    lambda value: value["ffmpeg"]["native_build"].update(source_commit="0" * 40),
)
expect_rejected(
    "ffmpeg-native-abi-mismatch",
    lambda value: value["ffmpeg"]["native_build"].update(abis=["arm64-v8a"]),
)
print("PASS: provenance validator rejects ambiguous refs, unpinned native sources, incomplete AAR sets, missing FFmpeg APIs/patches, malformed hashes and inconsistent native build inputs.")
PY

python3 - "$MANIFEST" "$REPO_DIR/tools/media3/build-ffmpeg-6.1.sh" <<'PY'
import json
import pathlib
import sys

manifest = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
script = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
ffmpeg = manifest["native_dependencies"]["ffmpeg"]
if f'FFMPEG_COMMIT="{ffmpeg["commit"]}"' not in script:
    raise SystemExit("FAIL: FFmpeg build script commit differs from the provenance manifest.")
if f'FFMPEG_VERSION="{ffmpeg["version"]}"' not in script:
    raise SystemExit("FAIL: FFmpeg build script version differs from the provenance manifest.")
if chr(92) + chr(36) + "{" in script:
    raise SystemExit("FAIL: FFmpeg build script contains escaped shell parameter expansions.")
if "ACTUAL_VERSION=" not in script or "FFMPEG_DIR/RELEASE" not in script:
    raise SystemExit("FAIL: FFmpeg builder does not verify its pinned RELEASE file.")
print("PASS: FFmpeg build script pins match the manifest and shell variables remain expandable.")
PY

printf 'PASS: Media3 1.11.1 custom-AAR provenance and FFmpeg build-script contracts.\n'
, script, re.MULTILINE)
    actual = match.group(1) if match else None
    if actual != expected:
        raise SystemExit(
            f"FAIL: {assignment} in FFmpeg builder is {actual!r}; manifest expects {expected!r}."
        )
if native_build["source_commit"] != ffmpeg["commit"]:
    raise SystemExit("FAIL: FFmpeg native-build manifest pin differs from native_dependencies.ffmpeg.commit.")/RELEASE" not in script:
    raise SystemExit("FAIL: FFmpeg builder does not verify the pinned source RELEASE file.")
print("PASS: FFmpeg builder commit/version pins match the manifest and verify the source RELEASE file.")
PY

python3 - "$VALIDATOR" "$MANIFEST" "$TEMP_DIR" <<'PY'
import copy
import json
import pathlib
import subprocess
import sys

validator = pathlib.Path(sys.argv[1])
manifest_path = pathlib.Path(sys.argv[2])
temp_dir = pathlib.Path(sys.argv[3])
baseline = json.loads(manifest_path.read_text(encoding="utf-8"))

def expect_rejected(name, mutate):
    candidate = copy.deepcopy(baseline)
    mutate(candidate)
    path = temp_dir / f"{name}.json"
    path.write_text(json.dumps(candidate), encoding="utf-8")
    result = subprocess.run(
        [sys.executable, str(validator), str(path)],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode == 0:
        raise SystemExit(f"FAIL: validator accepted invalid fixture: {name}")

expect_rejected(
    "ambiguous-source-ref",
    lambda value: value["source"].update(commit="1.11.1"),
)
expect_rejected(
    "unpinned-dav1d",
    lambda value: value["native_dependencies"]["dav1d"].update(commit=None),
)
expect_rejected(
    "missing-mpegh-license",
    lambda value: value["native_dependencies"]["mpeghdec"].update(license_asset=None),
)
expect_rejected(
    "missing-dav1d-license",
    lambda value: value["native_dependencies"]["dav1d"].update(license_asset=None),
)
expect_rejected(
    "missing-cpu-features-license",
    lambda value: value["native_dependencies"]["cpu_features"].update(license_asset=None),
)
expect_rejected(
    "missing-artifact",
    lambda value: value["artifacts"].pop(),
)
expect_rejected(
    "missing-ffmpeg-contract",
    lambda value: value["ffmpeg"]["required_apis"].remove("isAudioPathActive()"),
)
expect_rejected(
    "missing-nuvio-patch",
    lambda value: value["nuvio_common_extractor"]["patches"].pop(),
)
expect_rejected(
    "missing-source-build-patch",
    lambda value: value["source_patch_files"].pop(),
)
expect_rejected(
    "missing-16k-elf-alignment-policy",
    lambda value: value["artifact_policy"].update(minimum_jni_elf_load_alignment_bytes=4096),
)
expect_rejected(
    "malformed-output-hash",
    lambda value: value["artifacts"][0].update(target_sha256="not-a-sha256"),
)
expect_rejected(
    "malformed-target-git-blob",
    lambda value: value["artifacts"][0].update(target_git_blob_sha1="not-a-git-blob"),
)
expect_rejected(
    "missing-decoder-abi",
    lambda value: next(item for item in value["artifacts"] if item["file"] == "lib-decoder-av1-release.aar").update(native_abis=["arm64-v8a"]),
)
expect_rejected(
    "ffmpeg-native-source-mismatch",
    lambda value: value["ffmpeg"]["native_build"].update(source_commit="0" * 40),
)
expect_rejected(
    "ffmpeg-native-abi-mismatch",
    lambda value: value["ffmpeg"]["native_build"].update(abis=["arm64-v8a"]),
)
print("PASS: provenance validator rejects ambiguous refs, unpinned native sources, incomplete AAR sets, missing FFmpeg APIs/patches, malformed hashes and inconsistent native build inputs.")
PY

python3 - "$MANIFEST" "$REPO_DIR/tools/media3/build-ffmpeg-6.1.sh" <<'PY'
import json
import pathlib
import sys

manifest = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
script = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
ffmpeg = manifest["native_dependencies"]["ffmpeg"]
if f'FFMPEG_COMMIT="{ffmpeg["commit"]}"' not in script:
    raise SystemExit("FAIL: FFmpeg build script commit differs from the provenance manifest.")
if f'FFMPEG_VERSION="{ffmpeg["version"]}"' not in script:
    raise SystemExit("FAIL: FFmpeg build script version differs from the provenance manifest.")
if chr(92) + chr(36) + "{" in script:
    raise SystemExit("FAIL: FFmpeg build script contains escaped shell parameter expansions.")
if "ACTUAL_VERSION=" not in script or "FFMPEG_DIR/RELEASE" not in script:
    raise SystemExit("FAIL: FFmpeg builder does not verify its pinned RELEASE file.")
print("PASS: FFmpeg build script pins match the manifest and shell variables remain expandable.")
PY

printf 'PASS: Media3 1.11.1 custom-AAR provenance and FFmpeg build-script contracts.\n'
