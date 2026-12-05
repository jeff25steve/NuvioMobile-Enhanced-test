#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
CATALOG="$ROOT_DIR/gradle/libs.versions.toml"
ANDROID_BUILD="$ROOT_DIR/composeApp/build.gradle.kts"
SOURCE_ROOT="$ROOT_DIR/composeApp/src/androidMain/kotlin/com/nuvio/app/features/player"
HOST_TEST_ROOT="$ROOT_DIR/composeApp/src/androidHostTest"
AAR_RESULT="$ROOT_DIR/tools/media3/generated-aars/media3-1.11.1-build-result.json"
AAR_CHECKSUMS="$ROOT_DIR/tools/media3/generated-aars/SHA256SUMS"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ -f "$CATALOG" ] || fail "Media3 version catalog is missing."
[ -f "$ANDROID_BUILD" ] || fail "composeApp Gradle build file is missing."
[ -d "$SOURCE_ROOT" ] || fail "Android player source directory is missing."
[ -d "$HOST_TEST_ROOT" ] || fail "Android host-test source directory is missing."
[ -s "$AAR_RESULT" ] || fail "Verified Media3 1.11.1 AAR build-result provenance is missing."
[ -s "$AAR_CHECKSUMS" ] || fail "Verified Media3 1.11.1 AAR SHA256SUMS is missing."

grep -Eq '^androidx-media3 = "1\.11\.1"$' "$CATALOG" \
    || fail "Every Maven Media3 module must be aligned to 1.11.1."
MIN_SDK="$(sed -nE 's/^android-minSdk = "([0-9]+)"$/\1/p' "$CATALOG" | head -n 1)"
[ "$MIN_SDK" = "24" ] || fail "Expected the existing minSdk 24 baseline; found ${MIN_SDK:-missing}."

MEDIA3_MODULE_COUNT="$(grep -c 'module = "androidx.media3:' "$CATALOG" || true)"
[ "$MEDIA3_MODULE_COUNT" -gt 0 ] || fail "No catalog-managed Media3 modules were found."
if awk '/module = "androidx.media3:/ && $0 !~ /version.ref = "androidx-media3"/ { print; bad = 1 } END { exit !bad }' "$CATALOG"; then
    fail "Every catalog-managed Media3 module must use the shared androidx-media3 version."
fi

grep -Fq 'fileTree(mapOf("dir" to "libs", "include" to listOf("lib-*.aar")))' "$ANDROID_BUILD" \
    || fail "The local custom Media3 AARs are not wired into composeApp."
grep -Fq 'exclude(group = "androidx.media3", module = "media3-exoplayer")' "$ANDROID_BUILD" \
    || fail "The Maven Media3 ExoPlayer module must be excluded when the custom ExoPlayer AAR is present."
grep -Fq 'exclude(group = "androidx.media3", module = "media3-ui")' "$ANDROID_BUILD" \
    || fail "The Maven Media3 UI module must be excluded when the custom UI AAR is present."
grep -Fq 'exclude(group = "androidx.media3", module = "media3-common")' "$ANDROID_BUILD" \
    || fail "The Maven Media3 common module must be excluded when the custom common AAR is present."
grep -Fq 'exclude(group = "androidx.media3", module = "media3-extractor")' "$ANDROID_BUILD" \
    || fail "The Maven Media3 extractor module must be excluded when the custom extractor AAR is present."
grep -Fq 'implementation("com.google.guava:guava:33.3.1-android")' "$ANDROID_BUILD" \
    || fail "The custom Media3 common/extractor AARs require the pinned Guava runtime."
grep -Fq 'implementation("androidx.annotation:annotation-experimental:1.3.1")' "$ANDROID_BUILD" \
    || fail "The custom Media3 AARs require annotation-experimental."

python3 - "$ROOT_DIR" "$AAR_RESULT" "$AAR_CHECKSUMS" <<'PY'
import hashlib
import json
import pathlib
import subprocess
import sys

root = pathlib.Path(sys.argv[1])
result_path = pathlib.Path(sys.argv[2])
checksums_path = pathlib.Path(sys.argv[3])
result = json.loads(result_path.read_text(encoding="utf-8"))
expected_files = {
    "lib-common-release.aar",
    "lib-extractor-release.aar",
    "lib-exoplayer-release.aar",
    "lib-ui-release.aar",
    "lib-decoder-av1-release.aar",
    "lib-decoder-ffmpeg-release.aar",
    "lib-decoder-mpegh-release.aar",
}
if result.get("media3_version") != "1.11.1":
    raise SystemExit("FAIL: staged AAR provenance is not Media3 1.11.1.")
if result.get("source", {}).get("commit") != "7286492527b8db7116f56abe836cba62002e3029":
    raise SystemExit("FAIL: staged AARs were not built from the pinned custom Media3 source commit.")
if result.get("build_result", {}).get("status") != "built":
    raise SystemExit("FAIL: staged AAR provenance does not report a successful validated build.")
artifacts = result.get("artifacts")
if not isinstance(artifacts, list) or {item.get("file") for item in artifacts} != expected_files:
    raise SystemExit("FAIL: staged AAR provenance does not contain exactly the seven required artifacts.")
for item in artifacts:
    name = item["file"]
    app_aar = root / "composeApp" / "libs" / name
    if not app_aar.is_file() or app_aar.stat().st_size == 0:
        raise SystemExit(f"FAIL: required integrated custom AAR is missing: {name}")
    sha256 = hashlib.sha256(app_aar.read_bytes()).hexdigest()
    if sha256 != item.get("target_sha256"):
        raise SystemExit(f"FAIL: integrated AAR SHA-256 differs from validated build output: {name}")
    git_blob = subprocess.run(
        ["git", "-C", str(root), "hash-object", str(app_aar)],
        check=True, capture_output=True, text=True,
    ).stdout.strip()
    if git_blob != item.get("target_git_blob_sha1"):
        raise SystemExit(f"FAIL: integrated AAR Git blob differs from validated build output: {name}")
sum_entries = {}
for line in checksums_path.read_text(encoding="utf-8").splitlines():
    digest, filename = line.split(maxsplit=1)
    sum_entries[pathlib.Path(filename.strip().lstrip("*")).name] = digest
if set(sum_entries) != expected_files:
    raise SystemExit("FAIL: SHA256SUMS does not enumerate exactly the seven custom AARs.")
for name in expected_files:
    digest = hashlib.sha256((root / "composeApp" / "libs" / name).read_bytes()).hexdigest()
    if digest != sum_entries[name]:
        raise SystemExit(f"FAIL: SHA256SUMS mismatch for integrated AAR: {name}")
print("PASS: seven Media3 1.11.1 AARs match the pinned build-result provenance and SHA256SUMS.")
PY

if grep -R -n -E 'StuckPlayerException|androidx\.media3\.common\.Flags|androidx\.media3\.common\.util\.ExperimentalApi' "$HOST_TEST_ROOT"; then
    fail "Android host tests reference Media3 APIs that are not part of the pinned 1.11.1 baseline."
fi

grep -Fq 'it.isFormatFunctionallySupported(context, format)' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "Dolby Vision support promotion must use Media3 1.11.1's context-aware functional support API."
grep -Fq 'sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && displaySupportsDolbyVision()' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "Display HDR capability queries must be lazy and limited to Dolby Vision formats."
grep -Fq 'MediaCodecUtil.getDecoderInfosSortedByFormatSupport(context, decoderInfos, format)' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "Dolby Vision renderer must use Media3 1.11.1's context-aware decoder ordering API."
grep -Fq 'displaySetBuffer.reset(displaySet, displaySetLength)' "$SOURCE_ROOT/bluray/BdavPgsReader.kt" \
    || fail "BDAV PGS reader must reuse its display-set buffer."
grep -Fq 'chunkBuffer.reset(chunk, chunkLength)' "$SOURCE_ROOT/bluray/BdavTrueHdReader.kt" \
    || fail "BDAV TrueHD reader must reuse its chunk buffer."

if grep -Fq 'StuckPlayerException' "$SOURCE_ROOT/PlaybackStallResume.android.kt"; then
    fail "PlaybackStallResume references an API absent from Media3 1.11.1."
fi
if grep -Eq 'ExperimentalApi|Flags\.' "$SOURCE_ROOT/PlaybackVideoScheduling.android.kt"; then
    fail "Playback scheduling references APIs not used by the pinned Media3 1.11.1 integration."
fi
if grep -Fq 'ExperimentalApi::class' "$SOURCE_ROOT/PlayerEngine.android.kt"; then
    fail "PlayerEngine must not opt into highly unstable ExperimentalApi symbols without explicit approval."
fi
if grep -R -n -E 'enableMedia3VideoRendererDurationToProgress|FLAG_VIDEO_RENDERER_DURATION_TO_PROGRESS|androidx\.media3\.common\.Flags' "$ROOT_DIR/composeApp/src/androidMain"; then
    fail "Android source still references the Media3 1.12-only renderer duration-to-progress flag."
fi
if grep -Eq 'Decoder\.Callback|setCallback\(|onInputBufferAvailable|onOutputBufferAvailable' "$SOURCE_ROOT/swdecoder/SoftwareVideoDecoder.kt"; then
    fail "SoftwareVideoDecoder must keep its existing polled Decoder path; no asynchronous callback path is wired."
fi
for reader in BdavPgsReader.kt BdavTrueHdReader.kt; do
    grep -Fq 'override fun packetFinished()' "$SOURCE_ROOT/bluray/$reader" \
        || fail "$reader does not implement Media3 1.11.1 packetFinished()."
    grep -Fq 'override fun endOfInputReached()' "$SOURCE_ROOT/bluray/$reader" \
        || fail "$reader does not implement Media3 1.11.1 endOfInputReached()."
    if grep -Fq 'packetFinished(isEndOfInput: Boolean)' "$SOURCE_ROOT/bluray/$reader"; then
        fail "$reader still implements the removed Media3 1.8.0 packetFinished(Boolean) signature."
    fi
done
grep -Fq 'sampleStreamIsResetToKeyFrame: Boolean' "$SOURCE_ROOT/seekpreview/SeekPreviewFrameSource.android.kt" \
    || fail "Seek preview does not implement Media3 1.11.1's three-argument renderer reset callback."
grep -Fq 'super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)' "$SOURCE_ROOT/seekpreview/SeekPreviewFrameSource.android.kt" \
    || fail "Seek preview does not forward the Media3 1.11.1 renderer reset state."

printf 'PASS: Media3 1.11.1 catalog, minSdk 24, seven provenance-pinned custom AARs, dependency exclusions, Dolby Vision APIs, BDAV EOF callbacks and host-test compatibility verified before Gradle.\n'
