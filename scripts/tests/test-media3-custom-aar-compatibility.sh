#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
CATALOG="$ROOT_DIR/gradle/libs.versions.toml"
ANDROID_BUILD="$ROOT_DIR/composeApp/build.gradle.kts"
SETTINGS="$ROOT_DIR/settings.gradle.kts"
PATCHED_UI_AAR="$ROOT_DIR/tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar"
PATCHED_UI_POM="$ROOT_DIR/tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.pom"
SOURCE_ROOT="$ROOT_DIR/composeApp/src/androidMain/kotlin/com/nuvio/app/features/player"
HOST_TEST_ROOT="$ROOT_DIR/composeApp/src/androidHostTest"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ -f "$CATALOG" ] || fail "Media3 version catalog is missing."
[ -f "$ANDROID_BUILD" ] || fail "composeApp Gradle build file is missing."
[ -d "$SOURCE_ROOT" ] || fail "Android player source directory is missing."
[ -d "$HOST_TEST_ROOT" ] || fail "Android host-test source directory is missing."
[ -f "$SETTINGS" ] || fail "Gradle settings file is missing."
[ -s "$PATCHED_UI_POM" ] || fail "Patched Media3 UI 1.11.1 Maven metadata is missing."

grep -Eq '^androidx-media3 = "1\.11\.1"$' "$CATALOG" \
    || fail "Nuvio Android playback must use the stable Media3 1.11.1 baseline."
MIN_SDK="$(sed -nE 's/^android-minSdk = "([0-9]+)"$/\1/p' "$CATALOG" | head -n 1)"
[ "$MIN_SDK" = "24" ] || fail "Expected the existing minSdk 24 baseline; found ${MIN_SDK:-missing}."

# Only the separately qualified UI and official-source ExoPlayer backports
# may override Maven modules. All other Media3 GAVs remain official.
grep -Fq 'exclusiveContent {' "$SETTINGS" \
    || fail "Patched Media3 UI must be resolved through exclusiveContent."
grep -Fq 'name = "nuvioPatchedMedia3"' "$SETTINGS" \
    || fail "Patched Media3 Maven repository is not configured."
grep -Fq 'settingsDir.resolve("tools/media3/repository")' "$SETTINGS" \
    || fail "Patched Media3 Maven repository path is incorrect."
grep -Fq 'includeModule("androidx.media3", "media3-ui")' "$SETTINGS" \
    || fail "The qualified androidx.media3:media3-ui module must be overridden."
grep -Fq 'includeModule("androidx.media3", "media3-exoplayer")' "$SETTINGS" \
    || fail "The qualified official-source ExoPlayer module must be overridden."
[ "$(grep -c 'includeModule(' "$SETTINGS")" -eq 2 ] \
    || fail "Exactly the two reviewed Media3 modules may be overridden."
grep -Fq '<groupId>androidx.media3</groupId>' "$PATCHED_UI_POM" \
    || fail "Patched UI POM group is incorrect."
grep -Fq '<artifactId>media3-ui</artifactId>' "$PATCHED_UI_POM" \
    || fail "Patched UI POM artifact is incorrect."
grep -Fq '<version>1.11.1</version>' "$PATCHED_UI_POM" \
    || fail "Patched UI POM must remain on stable Media3 1.11.1."
grep -Fq '<packaging>aar</packaging>' "$PATCHED_UI_POM" \
    || fail "Patched UI POM must publish an AAR artifact."
grep -Fq '<artifactId>media3-common</artifactId>' "$PATCHED_UI_POM" \
    || fail "Patched UI POM must retain the Media3 common transitive dependency."
if [ -s "$PATCHED_UI_AAR" ]; then
    actual_ui_blob="$(git -C "$ROOT_DIR" hash-object "$PATCHED_UI_AAR")"
    [ "$actual_ui_blob" = "6ca522abe745785ef62b6a06793ff1af87399c35" ] \
        || fail "Patched Media3 UI AAR Git blob fingerprint mismatch: $actual_ui_blob"
    actual_ui_sha256="$(sha256sum "$PATCHED_UI_AAR" | awk '{ print $1 }')"
    [ "$actual_ui_sha256" = "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab" ] \
        || fail "Patched Media3 UI AAR SHA-256 mismatch: $actual_ui_sha256"
fi

MEDIA3_MODULE_COUNT="$(grep -c 'module = "androidx.media3:' "$CATALOG" || true)"
[ "$MEDIA3_MODULE_COUNT" -gt 0 ] || fail "No catalog-managed Media3 modules were found."
if awk '/module = "androidx.media3:/ && $0 !~ /version.ref = "androidx-media3"/ { print; bad = 1 } END { exit !bad }' "$CATALOG"; then
    fail "Every catalog-managed Media3 module must use the shared androidx-media3 version."
fi

grep -Fq 'implementation(libs.androidx.media3.exoplayer)' "$ANDROID_BUILD" \
    || fail "Media3 1.11.1 ExoPlayer core must come from the aligned Maven module."
grep -Fq 'implementation(libs.androidx.media3.ui)' "$ANDROID_BUILD" \
    || fail "Media3 1.11.1 UI must come from the aligned Maven module."
grep -Fq 'include("lib-decoder-*.aar", "lib-nuvio-engine-android-*.aar")' "$ANDROID_BUILD" \
    || fail "Only the Nuvio engine and custom decoder AARs may be loaded from composeApp/libs."
if grep -Eq 'lib-\*\.aar|lib-(common|exoplayer|extractor|ui)-release\.aar' "$ANDROID_BUILD"; then
    fail "Obsolete local Media3 1.8.0 AARs must not bypass the aligned Maven dependency."
fi
if grep -Fq 'exclude(group = "androidx.media3"' "$ANDROID_BUILD"; then
    fail "Media3 core modules must not be globally excluded from the 1.11.1 dependency graph."
fi
grep -Fq 'implementation("com.google.guava:guava:33.3.1-android")' "$ANDROID_BUILD" \
    || fail "The retained custom decoder AARs require the pinned Guava runtime."
grep -Fq 'implementation("androidx.annotation:annotation-experimental:1.3.1")' "$ANDROID_BUILD" \
    || fail "The retained custom decoder AARs require annotation-experimental."

while IFS=' ' read -r file expected; do
    [ -n "$file" ] || continue
    path="$ROOT_DIR/composeApp/libs/$file"
    [ -s "$path" ] || fail "Required Nuvio engine/decoder AAR is missing or empty: $file"
    actual="$(git -C "$ROOT_DIR" hash-object "$path")"
    [ "$actual" = "$expected" ] || fail "Nuvio engine/decoder AAR fingerprint mismatch for $file: expected $expected, found $actual"
done <<'AARS'
lib-decoder-av1-release.aar 4caa18a79339cf5b0e7560b2c8068cffda478f01
lib-decoder-ffmpeg-release.aar 75ec0a868a99b87d3ee3e1ccd4d191c3a49560e4
lib-decoder-mpegh-release.aar e2b019207b80c838a4dbb73976d8120ff101d18f
lib-nuvio-engine-android-0.1.9.aar c74006f75631dca2777b6f2340bca34f432074cf
AARS

if grep -R -n -E 'StuckPlayerException|androidx\.media3\.common\.Flags|androidx\.media3\.common\.util\.ExperimentalApi|Decoder\.Callback' "$HOST_TEST_ROOT"; then
    fail "Android host tests contain optional or newer Media3 APIs outside the reviewed 1.11.1 baseline."
fi

grep -Fq 'override fun getAllocator(playerId: PlayerId)' "$SOURCE_ROOT/LivePlayback.android.kt" \
    || fail "Live LoadControl must forward the Media3 1.11.1 player-scoped allocator."
grep -Fq 'override fun shouldContinuePreloading(' "$SOURCE_ROOT/LivePlayback.android.kt" \
    || fail "Live LoadControl must forward the Media3 1.11.1 player-scoped preload decision."
grep -Fq 'definitions: Array<ExoTrackSelection.Definition?>' "$SOURCE_ROOT/DisplayAwareDefaultTrackSelector.kt" \
    || fail "Display-aware track selection must use Media3 1.10+ pre-populated output definitions."
grep -Fq 'if (updated != supportedHdrTypes)' "$SOURCE_ROOT/DisplayAwareDefaultTrackSelector.kt" \
    || fail "Display-aware track selector must only refresh when display HDR capabilities change."
grep -Fq 'invalidate(null)' "$SOURCE_ROOT/DisplayAwareDefaultTrackSelector.kt" \
    || fail "Display-aware track selector must re-evaluate selections without changing user parameters."
if grep -Fq 'setParameters(getParameters())' "$SOURCE_ROOT/DisplayAwareDefaultTrackSelector.kt"; then
    fail "Equal Media3 parameters do not invalidate track selections."
fi
grep -Fq '.setBufferDurationsMsForLocalPlayback(' "$SOURCE_ROOT/PlaybackBuffering.android.kt" \
    || fail "Local playback must use Media3's dedicated buffer-duration policy."
grep -Fq '.setPrioritizeTimeOverSizeThresholdsForLocalPlayback(false)' "$SOURCE_ROOT/PlaybackBuffering.android.kt" \
    || fail "Local playback must preserve the configured byte-target policy."
grep -Fq 'uri.scheme.isNullOrEmpty() || DefaultLoadControl.LOCAL_PLAYBACK_SCHEMES.contains(uri.scheme)' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "Local-source classification must include Media3's empty-scheme rule and its 1.11.1 local scheme list."

grep -Fq 'it.isFormatFunctionallySupported(context, format)' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "Dolby Vision support promotion must validate the decoder profile while ignoring under-reported performance level."
grep -Fq 'sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && displaySupportsDolbyVision()' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "Display HDR capability queries must be lazy and limited to Dolby Vision formats."
grep -Fq 'MediaCodecUtil.getDecoderInfosSortedByFormatSupport(context, decoderInfos, format)' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "Dolby Vision renderer must retain Media3 1.11.1 functional-support decoder ordering."
grep -Fq 'displaySetBuffer.reset(displaySet, displaySetLength)' "$SOURCE_ROOT/bluray/BdavPgsReader.kt" \
    || fail "BDAV PGS reader must reuse its display-set buffer."
grep -Fq 'chunkBuffer.reset(chunk, chunkLength)' "$SOURCE_ROOT/bluray/BdavTrueHdReader.kt" \
    || fail "BDAV TrueHD reader must reuse its chunk buffer."

if grep -Fq 'StuckPlayerException' "$SOURCE_ROOT/PlaybackStallResume.android.kt"; then
    fail "PlaybackStallResume keeps its reviewed custom stall policy rather than relying on an optional Media3 exception."
fi
if grep -Eq 'ExperimentalApi|Flags\.' "$SOURCE_ROOT/PlaybackVideoScheduling.android.kt"; then
    fail "Playback scheduling references experimental or Media3 1.12-only APIs."
fi
if grep -Fq 'ExperimentalApi::class' "$SOURCE_ROOT/PlayerEngine.android.kt"; then
    fail "PlayerEngine must not opt into an unrelated Media3 ExperimentalApi."
fi
if grep -R -n -E 'enableMedia3VideoRendererDurationToProgress|FLAG_VIDEO_RENDERER_DURATION_TO_PROGRESS|androidx\.media3\.common\.Flags' "$ROOT_DIR/composeApp/src/androidMain"; then
    fail "Android source still references the Media3 1.12-only renderer duration-to-progress flag."
fi
if grep -Eq 'Decoder\.Callback|setCallback\(|onInputBufferAvailable|onOutputBufferAvailable' "$SOURCE_ROOT/swdecoder/SoftwareVideoDecoder.kt"; then
    fail "SoftwareVideoDecoder must retain the reviewed polled Decoder contract."
fi
for reader in BdavPgsReader.kt BdavTrueHdReader.kt; do
    grep -Fq 'override fun packetFinished()' "$SOURCE_ROOT/bluray/$reader" \
        || fail "$reader does not implement the Media3 1.11.1 packetFinished signature."
    grep -Fq 'override fun endOfInputReached()' "$SOURCE_ROOT/bluray/$reader" \
        || fail "$reader does not flush/reset on the Media3 1.11.1 endOfInputReached callback."
    if grep -Fq 'packetFinished(isEndOfInput: Boolean)' "$SOURCE_ROOT/bluray/$reader"; then
        fail "$reader still implements the removed Media3 packetFinished Boolean parameter."
    fi
done
grep -Fq 'sampleStreamIsResetToKeyFrame: Boolean' "$SOURCE_ROOT/seekpreview/SeekPreviewFrameSource.android.kt" \
    || fail "Seek preview does not implement the Media3 1.11.1 renderer reset signature."
grep -Fq 'super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)' "$SOURCE_ROOT/seekpreview/SeekPreviewFrameSource.android.kt" \
    || fail "Seek preview must forward the Media3 1.11.1 keyframe-reset state."
grep -Fq 'exoDolbyVisionProfile(format.codecs) == "Profile 7"' "$SOURCE_ROOT/PlayerEngine.android.kt" \
    || fail "The existing Dolby Vision Profile 7 opt-in must be preserved after removing the deprecated factory setter."

printf 'PASS: Media3 1.11.1 alignment, patched UI AAR provenance, minSdk 24, retained engine/decoder AAR fingerprints, player-scoped LoadControl, local URI policy, Dolby Vision profile filtering, BDAV buffer reuse and 1.11.1 stream-reader API verified before Gradle.\n'
