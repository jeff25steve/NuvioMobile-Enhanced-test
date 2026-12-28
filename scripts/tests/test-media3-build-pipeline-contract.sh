#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
MANIFEST="$REPO_DIR/tools/media3/manifest/1.11.1.json"
VALIDATOR="$REPO_DIR/scripts/media3/validate-aar-provenance.py"
PREPARE="$REPO_DIR/tools/media3/prepare-native-dependencies.sh"
FFMPEG_BUILDER="$REPO_DIR/tools/media3/build-ffmpeg-9.1.sh"
FFMPEG_PATCH_APPLIER="$REPO_DIR/tools/media3/apply-ffmpeg-9.1-patches.sh"
FFMPEG_TRUEHD_PATCH="$REPO_DIR/tools/media3/ffmpeg-patches/9.1/0001-truehd-tail-padding.patch"
FFMPEG_CHANNEL_PATCH="$REPO_DIR/tools/media3/ffmpeg-patches/9.1/0002-delayed-frame-channel-count.patch"
FFMPEG_OPUS_PATCH="$REPO_DIR/tools/media3/ffmpeg-patches/9.1/0003-opus-silk-narrowband-resampler.patch"
FFMPEG_UPGRADE_TEST="$REPO_DIR/scripts/tests/test-media3-ffmpeg-9.1-source-upgrade.sh"
FFMPEG_HELPER_ADAPTER="$REPO_DIR/tools/media3/prepare-ffmpeg-9.1-media3-build-script.sh"
FFMPEG_HELPER_TEST="$REPO_DIR/scripts/tests/test-media3-ffmpeg-9.1-build-helper.sh"
APK_VERIFIER="$REPO_DIR/tools/media3/verify-apk-16k.sh"
APK_ALIGNMENT_TEST="$REPO_DIR/scripts/tests/test-media3-apk-16k-verifier.sh"
MP4_PREFETCH_PATCH_TEST="$REPO_DIR/scripts/tests/test-media3-mp4-prefetch-patch.sh"
MP4_PREFETCH_PATCH_README="$REPO_DIR/tools/media3/patches/1.11.1/README.md"
JUNIT_SUMMARIZER="$REPO_DIR/scripts/ci/summarize-media3-junit.py"
PRECACHE_COMPLETION_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0028-precache-helper-completion-wait.patch"
BUILDER="$REPO_DIR/tools/media3/build-aar-family.sh"
AAR_OUTPUT_DIR_RESOLVER="$REPO_DIR/tools/media3/resolve-aar-output-dir.sh"
AAR_OUTPUT_LAYOUT_TEST="$REPO_DIR/scripts/tests/test-media3-aar-output-layout.sh"
UI_BOOTSTRAP="$REPO_DIR/tools/media3/prepare-patched-ui-for-app-build.sh"
UI_COMPATIBILITY="$REPO_DIR/scripts/tests/test-media3-custom-aar-compatibility.sh"
SETTINGS="$REPO_DIR/settings.gradle.kts"
PATCHED_UI_POM="$REPO_DIR/tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.pom"
WORKFLOW="$REPO_DIR/.github/workflows/build-media3-custom-aars.yml"
HOST_WORKFLOW="$REPO_DIR/.github/workflows/android-host-regression.yml"
ANDROID_VERSIONS="$REPO_DIR/gradle/libs.versions.toml"
APP_GRADLE="$REPO_DIR/composeApp/build.gradle.kts"
APP_PROGUARD="$REPO_DIR/composeApp/proguard-rules.pro"
SOURCE_TEST_WORKFLOW="$REPO_DIR/.github/workflows/test-media3-source-patches.yml"
MAVEN_MIRROR_INIT="$REPO_DIR/.github/gradle/maven-central-mirror.init.gradle"
PATCH_APPLIER="$REPO_DIR/tools/media3/apply-patches.sh"
PROVENANCE_TEST="$REPO_DIR/scripts/tests/test-media3-aar-provenance.sh"
OUTPUT_BUFFER_HEADER="$REPO_DIR/tools/media3/patches/1.11.1/ffmpeg_output_buffer.h"
OUTPUT_FORMAT_HEADER="$REPO_DIR/tools/media3/patches/1.11.1/ffmpeg_output_format.h"
OUTPUT_BUFFER_TEST="$REPO_DIR/tools/media3/tests/ffmpeg_output_buffer_test.cc"
OUTPUT_BUFFER_RUNNER="$REPO_DIR/tools/media3/tests/test-downmix-math.sh"
PATCH_DIR="$REPO_DIR/tools/media3/patches/1.11.1"
FFMPEG_RENDERER_POLICY_TEST="$PATCH_DIR/FfmpegAudioRendererPolicyTest.java"
MP4_SCOPE_FIX_PATCH="$PATCH_DIR/0024-mp4-video-reference-track-scope-fix.patch"
MATROSKA_COLOR_FIX_PATCH="$PATCH_DIR/0025-matroska-container-color-transfer-scope-fix.patch"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ -s "$APP_PROGUARD" ] || fail "App ProGuard rules are missing."
grep -Fqx -- '-keep class androidx.media3.** { *; }' "$APP_PROGUARD" \
    || fail "R8 must preserve Media3 APIs used by reflection, including FFmpeg output telemetry."
for file in "$FFMPEG_RENDERER_POLICY_TEST" "$JUNIT_SUMMARIZER" "$MP4_PREFETCH_PATCH_TEST" "$MP4_PREFETCH_PATCH_README" "$PRECACHE_COMPLETION_PATCH" "$MANIFEST" "$VALIDATOR" "$PREPARE" "$FFMPEG_BUILDER" "$FFMPEG_HELPER_ADAPTER" "$UI_BOOTSTRAP" "$UI_COMPATIBILITY" "$SETTINGS" "$PATCHED_UI_POM" "$BUILDER" "$WORKFLOW" "$APP_GRADLE" "$SOURCE_TEST_WORKFLOW" "$MAVEN_MIRROR_INIT" "$PATCH_APPLIER" "$PROVENANCE_TEST" "$APK_VERIFIER" "$APK_ALIGNMENT_TEST" "$AAR_OUTPUT_DIR_RESOLVER" "$AAR_OUTPUT_LAYOUT_TEST" "$OUTPUT_BUFFER_HEADER" "$OUTPUT_FORMAT_HEADER" "$OUTPUT_BUFFER_TEST" "$OUTPUT_BUFFER_RUNNER" "$MP4_SCOPE_FIX_PATCH" "$MATROSKA_COLOR_FIX_PATCH" "$FFMPEG_PATCH_APPLIER" "$FFMPEG_TRUEHD_PATCH" "$FFMPEG_CHANNEL_PATCH" "$FFMPEG_OPUS_PATCH" "$FFMPEG_UPGRADE_TEST" "$FFMPEG_HELPER_TEST" "$HOST_WORKFLOW" "$ANDROID_VERSIONS"; do
    [ -s "$file" ] || fail "Required Media3 build-pipeline file is missing or empty: $file"
done

command -v python3 >/dev/null 2>&1 || fail "python3 is required."
python3 "$VALIDATOR" "$MANIFEST" >/dev/null
python3 "$JUNIT_SUMMARIZER" --self-test
sh -n "$PREPARE" || fail "Native dependency preparation script has invalid POSIX shell syntax."
sh -n "$FFMPEG_BUILDER" || fail "FFmpeg native build script has invalid POSIX shell syntax."
sh -n "$FFMPEG_PATCH_APPLIER" || fail "FFmpeg 9.1 patch applier has invalid POSIX shell syntax."
sh -n "$FFMPEG_UPGRADE_TEST" || fail "FFmpeg 9.1 source-upgrade test has invalid POSIX shell syntax."
sh -n "$FFMPEG_HELPER_ADAPTER" || fail "FFmpeg 9.1 Media3 helper adapter has invalid POSIX shell syntax."
sh -n "$FFMPEG_HELPER_TEST" || fail "FFmpeg 9.1 helper regression test has invalid POSIX shell syntax."
sh -n "$UI_BOOTSTRAP" || fail "Patched Media3 UI app bootstrap has invalid POSIX shell syntax."
python3 - "$UI_BOOTSTRAP" <<'PY'
import pathlib
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
required = (
    'while [ "$checkout_attempt" -le 3 ]; do',
    'rm -rf "$SOURCE_ROOT"',
    'git -C "$SOURCE_ROOT" fetch --depth 1 origin "$EXPECTED_SOURCE_COMMIT"',
    'git -C "$SOURCE_ROOT" checkout --detach "$EXPECTED_SOURCE_COMMIT"',
    'git -C "$SOURCE_ROOT" rev-parse HEAD',
    'Could not materialize pinned Media3 source',
)
positions = [source.find(marker) for marker in required]
if any(position < 0 for position in positions) or positions != sorted(positions):
    raise SystemExit("FAIL: patched Media3 UI bootstrap must retry a clean checkout of the exact pinned commit and verify HEAD.")
if 'git clone --filter=blob:none --no-checkout https://github.com/moneytoo/media.git "$SOURCE_ROOT"' not in source:
    raise SystemExit("FAIL: patched Media3 UI bootstrap must retain the reviewed filtered source checkout.")
print("PASS: patched Media3 UI bootstrap retries only the exact pinned source commit and verifies the resulting HEAD.")
PY
sh "$UI_COMPATIBILITY" || fail "Patched Media3 UI app dependency compatibility contract failed."
grep -Fq "unknownInputChannelsPreserveConfiguredOutputTarget" "$FFMPEG_RENDERER_POLICY_TEST" \
    || fail "Unknown-format FFmpeg downmix target regression test is missing."
grep -Fq '"$FFMPEG_RENDERER_POLICY_TEST_TARGET"' "$PATCH_APPLIER" \
    || fail "Patch applier does not map the FFmpeg renderer policy regression test."
sh "$FFMPEG_HELPER_TEST"
python3 - "$FFMPEG_PATCH_APPLIER" <<'PY'
import pathlib
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
checks = {
    "single patch verification function": source.count("verify_patched_tree() {") == 1,
    "single patch application block": source.count('git -C "$FFMPEG_DIR" apply "$TRUEHD_PATCH"') == 1,
    "single success report": source.count("PASS: FFmpeg 9.1 decoder patches are applied and provenance-checked.") == 1,
    "FFmpeg 9.1 libavcodec ABI major guard": "LIBAVCODEC_VERSION_MAJOR[[:space:]]+63$" in source,
    "FFmpeg 9.1 libavutil ABI major guard": "LIBAVUTIL_VERSION_MAJOR[[:space:]]+61$" in source,
    "FFmpeg 9.1 libswresample ABI major guard": "LIBSWRESAMPLE_VERSION_MAJOR[[:space:]]+7$" in source,
}
for label, passed in checks.items():
    if not passed:
        raise SystemExit(f"FAIL: FFmpeg patch applier contract missing or duplicated: {label}")
PY
sh -n "$FFMPEG_UPGRADE_TEST" || fail "FFmpeg 9.1 source-upgrade test has invalid POSIX shell syntax."
sh -n "$BUILDER" || fail "AAR family build script has invalid POSIX shell syntax."
sh -n "$AAR_OUTPUT_DIR_RESOLVER" || fail "AAR output directory resolver has invalid POSIX shell syntax."
sh -n "$AAR_OUTPUT_LAYOUT_TEST" || fail "AAR output layout test has invalid POSIX shell syntax."
sh "$AAR_OUTPUT_LAYOUT_TEST"
grep -Fq 'aar_dir="$(sh "$AAR_OUTPUT_DIR_RESOLVER" "$SOURCE_ROOT" "$module")"' "$BUILDER" || fail "AAR builder does not use the tested Media3 buildout path resolver."
sh -n "$APK_VERIFIER" || fail "Final APK 16 KiB verification script has invalid POSIX shell syntax."
sh -n "$APK_ALIGNMENT_TEST" || fail "APK 16 KiB verifier regression test has invalid POSIX shell syntax."
sh "$APK_ALIGNMENT_TEST"

python3 - "$MANIFEST" "$PREPARE" "$FFMPEG_BUILDER" "$FFMPEG_HELPER_ADAPTER" "$BUILDER" "$WORKFLOW" "$APP_GRADLE" "$HOST_WORKFLOW" "$ANDROID_VERSIONS" "$SOURCE_TEST_WORKFLOW" "$MAVEN_MIRROR_INIT" "$PATCH_APPLIER" "$PROVENANCE_TEST" "$APK_VERIFIER" "$OUTPUT_BUFFER_HEADER" "$OUTPUT_FORMAT_HEADER" "$OUTPUT_BUFFER_TEST" "$OUTPUT_BUFFER_RUNNER" <<'PY'
import json
import pathlib
import re
import sys

manifest_path, prepare_path, ffmpeg_builder_path, ffmpeg_helper_adapter_path, builder_path, workflow_path, app_gradle_path, host_workflow_path, android_versions_path, source_test_workflow_path, maven_mirror_init_path, patch_applier_path, provenance_test_path, apk_verifier_path, output_buffer_header_path, output_format_header_path, output_buffer_test_path, output_buffer_runner_path = map(pathlib.Path, sys.argv[1:])
manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
prepare = prepare_path.read_text(encoding="utf-8")
ffmpeg_builder = ffmpeg_builder_path.read_text(encoding="utf-8")
ffmpeg_helper_adapter = ffmpeg_helper_adapter_path.read_text(encoding="utf-8")
builder = builder_path.read_text(encoding="utf-8")
workflow = workflow_path.read_text(encoding="utf-8")
app_gradle = app_gradle_path.read_text(encoding="utf-8")
host_workflow = host_workflow_path.read_text(encoding="utf-8")
android_versions = android_versions_path.read_text(encoding="utf-8")
source_test_workflow = source_test_workflow_path.read_text(encoding="utf-8")
maven_mirror_init = maven_mirror_init_path.read_text(encoding="utf-8")
patch_applier = patch_applier_path.read_text(encoding="utf-8")
provenance_test = provenance_test_path.read_text(encoding="utf-8")
apk_verifier = apk_verifier_path.read_text(encoding="utf-8")
output_buffer_header = output_buffer_header_path.read_text(encoding="utf-8")
output_format_header = output_format_header_path.read_text(encoding="utf-8")
output_buffer_test = output_buffer_test_path.read_text(encoding="utf-8")
output_buffer_runner = output_buffer_runner_path.read_text(encoding="utf-8")

# Static and negative-fixture contracts must run before either workflow can start
# a native build or patch/host-test stage.
for test_name in (
    "test-media3-aar-provenance.sh",
    "test-media3-build-pipeline-contract.sh",
):
    for label, script in (
        ("AAR orchestrator", builder),
        ("AAR workflow preflight", workflow),
        ("source-test workflow preflight", source_test_workflow),
    ):
        if test_name not in script:
            raise SystemExit(f"FAIL: {label} does not run {test_name} before continuing.")

source_commit = manifest["source"]["commit"]
if source_commit not in builder:
    raise SystemExit("FAIL: AAR builder does not pin the reviewed Media3 source commit.")

# The merge gate must build the pinned AAR family on PRs and compile the real
# app variants against the freshly generated decoder AARs, not the checked-in
# legacy binaries. The app's fileTree consumes only the three decoder AARs.
for method in (
    "getActiveDecoderName",
    "getActiveOutputChannelCount",
    "getActiveOutputSampleRate",
    "getActiveOutputEncoding",
):
    if method not in builder:
        raise SystemExit(f"FAIL: FFmpeg AAR builder does not verify Playback Info API: {method}")

required_premerge_workflow_markers = (
    "pull_request:",
    "branches:",
    "Copy rebuilt decoder AARs into the app's local dependency directory",
    'app_libs="$GITHUB_WORKSPACE/composeApp/libs"',
    "lib-decoder-av1-release.aar",
    "lib-decoder-ffmpeg-release.aar",
    "lib-decoder-mpegh-release.aar",
    'cp "$source_aar" "$app_libs/$name"',
    'artifacts[name]["target_sha256"]',
    "hashlib.sha256((app_libs / name).read_bytes()).hexdigest()",
    ":androidApp:assembleFullDebug",
    ":androidApp:assemblePlaystoreDebug",
    "media3-1.11.1-upgrade-apk-validation",
    "android-host-regression:",
    "uses: ./.github/workflows/android-host-regression.yml",
    "permissions:",
    "contents: read",
)
for marker in required_premerge_workflow_markers:
    if marker not in workflow:
        raise SystemExit(f"FAIL: native/AAR pre-merge gate is missing workflow contract: {marker}")
# The native AAR lane must retain full JUnit reports even when Gradle fails.
native_report_step = workflow.find("Retain Media3 JUnit XML and HTML reports on success or failure")
native_summary_step = workflow.find("Summarize Media3 JUnit failures")
aar_build_step = workflow.find("Build and verify the seven-AAR family")
aar_upload_step = workflow.find("Upload the complete verified custom AAR family and provenance")
if min(native_report_step, native_summary_step, aar_build_step, aar_upload_step) < 0:
    raise SystemExit("FAIL: native AAR workflow must retain and summarize Media3 JUnit diagnostics.")
if not (aar_build_step < native_report_step < native_summary_step < aar_upload_step):
    raise SystemExit("FAIL: Media3 diagnostics must run after Gradle and before successful-AAR publication.")
diagnostic_block = workflow[native_report_step:aar_upload_step]
for marker in (
    "if: always()",
    "actions/upload-artifact@v7",
    "buildout/test-results/testDebugUnitTest/**/*.xml",
    "buildout/reports/tests/testDebugUnitTest/**",
    "if-no-files-found: warn",
    "summarize-media3-junit.py --allow-empty",
):
    if marker not in diagnostic_block:
        raise SystemExit(f"FAIL: native Media3 failure diagnostics omit required behavior: {marker}")

pull_request_section = workflow.split("\n  pull_request:\n", 1)[1].split("\n  push:\n", 1)[0] if "\n  pull_request:\n" in workflow and "\n  push:\n" in workflow else ""
if "    branches:\n      - main-build-testing" not in pull_request_section:
    raise SystemExit("FAIL: native/AAR build workflow does not gate PRs targeting main-build-testing.")
if "\n".join(("permissions:", "  contents: read")) not in workflow:
    raise SystemExit("FAIL: native/AAR build workflow must default to read-only repository permissions.")
if "publish-verified-aar-family:" in workflow or "contents: write" in workflow or "git push" in workflow:
    raise SystemExit("FAIL: native/AAR qualification must never publish or write generated binaries to the repository.")
pull_request_paths = pull_request_section.split("    paths:\n", 1)[1] if "    paths:\n" in pull_request_section else ""
push_section = workflow.split("\n  push:\n", 1)[1].split("\npermissions:", 1)[0]
push_paths = push_section.split("    paths:\n", 1)[1] if "    paths:\n" in push_section else ""
for validator_path in ("scripts/media3/**", "scripts/tests/test-media3-"):
    if validator_path in pull_request_paths or validator_path in push_paths:
        raise SystemExit(f"FAIL: validation-only input must not trigger the expensive native AAR rebuild: {validator_path}")


ninja_package_case = re.search(r'case "\$PIP_NINJA_VERSION" in(.*?)esac', builder, re.DOTALL)
if ninja_package_case is None:
    raise SystemExit("FAIL: pip Ninja package version must use an explicit pinned-version/suffix case.")
if '"$EXPECTED_NINJA_VERSION"|"${EXPECTED_NINJA_VERSION}".*' not in ninja_package_case.group(1):
    raise SystemExit("FAIL: pip Ninja package must allow only the pinned version and its Kitware dot suffix.")
ninja_version_pattern = re.compile(r"^1\.11\.1(?:\..*)?$")
for candidate in ("1.11.1", "1.11.1.git.kitware.jobserver-1"):
    if ninja_version_pattern.fullmatch(candidate) is None:
        raise SystemExit(f"FAIL: supported pip Ninja version fixture rejected: {candidate}")
for candidate in ("1.11.2", "1.12.0", "2.0.0", "1.11.10"):
    if ninja_version_pattern.fullmatch(candidate) is not None:
        raise SystemExit(f"FAIL: unsupported pip Ninja version fixture accepted: {candidate}")
# Local AAR membership remains dynamic, but classpath root order must not
# depend on filesystem enumeration (Gradle FileTree has no stable order).
ordered_local_aars = re.compile(
    r'val localDecoderAars\s*=\s*fileTree\("libs"\)\s*\{\s*'
    r'include\("lib-decoder-\*\.aar",\s*"lib-nuvio-engine-android-\*\.aar"\)\s*'
    r'\}\.files\.sortedBy\s*\{\s*it\.name\s*\}\s*'
    r'implementation\(files\(localDecoderAars\)\)'
)
if not ordered_local_aars.search(app_gradle):
    raise SystemExit("FAIL: app Gradle must consume the same local AAR family in stable filename order.")

app_ndk_match = re.search(r'(?m)^android-ndk\s*=\s*"([^"]+)"$', android_versions)
if app_ndk_match is None:
    raise SystemExit("FAIL: app NDK version is not pinned in gradle/libs.versions.toml.")
app_ndk_version = app_ndk_match.group(1)
ndk_declaration = re.compile(
    rf"(?m)^\s+ANDROID_APP_NDK_VERSION:\s*['\"]?{re.escape(app_ndk_version)}['\"]?\s*$"
)
if "android-actions/setup-android@v4" not in workflow or ndk_declaration.search(workflow) is None:
    raise SystemExit(f"FAIL: native/AAR workflow must provision the SDK and pin app NDK {app_ndk_version}.")
if 'sdkmanager --install "ndk;$ANDROID_APP_NDK_VERSION"' not in workflow:
    raise SystemExit("FAIL: native/AAR workflow relies on AGP's implicit app NDK download.")
if 'Pkg.Revision = $ANDROID_APP_NDK_VERSION' not in workflow:
    raise SystemExit("FAIL: native/AAR workflow does not verify installed app NDK provenance.")

# The host lane must configure only the KMP test graph. Configuring the
# application project would pull its externalNativeBuild toolchain back in.
if "android-actions/setup-android@v4" not in host_workflow:
    raise SystemExit("FAIL: the host suite still needs the Android SDK.")
if "ndk;" in host_workflow or ":androidApp:" in host_workflow:
    raise SystemExit("FAIL: native application work belongs in the APK and AAR jobs.")
host_command = host_workflow.partition("./gradlew :composeApp:testAndroidHostTest")[2].split("2>&1", 1)[0]
if "--configure-on-demand" not in host_command.split():
    raise SystemExit("FAIL: host validation must target the isolated KMP test graph.")
if "ANDROID_NDK_VERSION: 29.0.14206865" not in workflow:
    raise SystemExit("FAIL: FFmpeg/Media3 native build must retain its separate pinned NDK 29 toolchain.")

for unrelated_module in (
    "composeApp/libs/lib-common-release.aar",
    "composeApp/libs/lib-extractor-release.aar",
    "composeApp/libs/lib-exoplayer-release.aar",
    "composeApp/libs/lib-ui-release.aar",
):
    if unrelated_module in workflow:
        raise SystemExit(f"FAIL: app integration must not add duplicate Media3 module AAR: {unrelated_module}")

# The build wrapper and plugin pins must stay aligned with the manifest and
# the wrapper checksum patch; otherwise a clean build fails before
# any Media3 source is compiled.
toolchain = manifest["toolchain"]
gradle_distribution = f"gradle-{toolchain['gradle']}-all.zip"
escaped_gradle_version = toolchain["gradle"].replace(".", r"\.")
gradle_wrapper_pattern = f"gradle-{escaped_gradle_version}-all\\.zip"
if gradle_wrapper_pattern not in builder:
    raise SystemExit(f"FAIL: AAR builder Gradle wrapper pin differs from manifest: {gradle_distribution}")
for key in ("android_gradle_plugin", "kotlin"):
    version = toolchain[key]
    if f'"{version}"' not in builder:
        raise SystemExit(f"FAIL: AAR builder {key} pin differs from manifest: {toolchain[key]}")
if "EXPECTED_WRAPPER_JAR_GIT_BLOB_SHA1" not in builder or 'git -C "$SOURCE_ROOT" hash-object' not in builder:
    raise SystemExit("FAIL: pinned Media3 wrapper JAR provenance is not checked.")
toolchain_patch = manifest["source_wrapper_integrity"]
if toolchain_patch["gradle_wrapper_jar_git_blob_sha1"] not in builder:
    raise SystemExit("FAIL: wrapper JAR source blob pin differs from the manifest.")
if toolchain_patch["gradle_distribution_sha256"] not in patch_applier:
    raise SystemExit("FAIL: Gradle distribution checksum differs from the manifest.")
if "distributionSha256Sum=61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83" not in patch_applier:
    raise SystemExit("FAIL: isolated Gradle 9.6.1 all-distribution checksum is not enforced.")
patch_apply_pos = builder.index('sh "$REPO_ROOT/tools/media3/apply-patches.sh" "$SOURCE_ROOT"')
wrapper_check_pos = builder.index("distributionUrl=.*gradle-9")
agp_check_pos = builder.index('androidGradlePlugin = "9.1.1"')
if wrapper_check_pos < patch_apply_pos or agp_check_pos < patch_apply_pos:
    raise SystemExit("FAIL: the isolated Gradle/AGP/Kotlin pins must be validated after patch 0021 is applied.")
if "zipalign -c -P 16 -v 4" not in apk_verifier:
    raise SystemExit("FAIL: final APK verifier does not check 16 KiB ZIP alignment.")
if "llvm-readelf" not in apk_verifier or "PT_LOAD" not in apk_verifier:
    raise SystemExit("FAIL: final APK verifier does not inspect every packaged native ELF.")
for marker in ("checkedPcmBufferBytes", "checkedOutputCapacity", "outputWritePointer"):
    if marker not in output_buffer_header or marker not in output_buffer_test:
        raise SystemExit(f"FAIL: FFmpeg output-buffer regression coverage is missing: {marker}")
if "ffmpeg_output_buffer_test.cc" not in output_buffer_runner:
    raise SystemExit("FAIL: host regression runner does not compile the FFmpeg output-buffer test.")
for marker in ("PcmOutputFormat", "resolvePcmOutputFormat", "hasFixedOutputFormat"):
    if marker not in output_format_header:
        raise SystemExit(f"FAIL: fixed PCM output-format helper is missing: {marker}")
for marker in ("resolvePcmOutputFormat", "changed input format", "midstream layout change"):
    if marker not in output_buffer_test:
        raise SystemExit(f"FAIL: fixed PCM output-format regression case is missing: {marker}")
if "ffmpeg_output_format.h" not in manifest["ffmpeg"]["source_files"]:
    raise SystemExit("FAIL: manifest omits the fixed PCM output-format helper.")

if "trap cleanup EXIT" not in provenance_test or "trap 'exit 1' HUP INT TERM" not in provenance_test:
    raise SystemExit("FAIL: provenance test cleanup must run on EXIT and terminate on HUP/INT/TERM.")
if "trap 'rm -rf \"$TEMP_DIR\"' EXIT HUP INT TERM" in provenance_test:
    raise SystemExit("FAIL: provenance test must not continue after a handled termination signal.")

backports = manifest.get("source_backports", {})
if backports.get("target_media3_version") != "1.11.1" or backports.get("prerelease_artifacts_used") is not False:
    raise SystemExit("FAIL: source backports must remain source-only on Media3 1.11.1 stable.")
if len(backports.get("items", [])) != 10:
    raise SystemExit("FAIL: expected ten included source-only Media3 1.11.1 backports.")

# Every patch in the fail-closed manifest must be preflighted and applied.
if len(manifest["source_patch_files"]) != 30:
    raise SystemExit("FAIL: expected thirty reviewed source/build patch files.")
for patch_file in manifest["source_patch_files"]:
    if patch_file not in patch_applier:
        raise SystemExit(f"FAIL: patch applier omits manifest patch {patch_file}.")

expected_patch_refs = (
    '"$MP4_PATCH"', '"$EBML_PATCH"', '"$ZLIB_PATCH"', '"$TAIL_PATCH"',
    '"$NESTED_PATCH"', '"$DV_PATCH"', '"$HEVC_PATCH"', '"$DTS_PATCH"', '"$DTS_EOF_PATCH"', '"$DUPLICATE_TRACKS_PATCH"', '"$PRECACHE_COMPLETION_PATCH"', '"$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH"', '"$BIDI_UTILS_PATCH"', '"$HDMV_PATCH"', '"$BDAV_PATCH"', '"$FFMPEG_PATCH"',
    '"$AV1_PATCH"', '"$BUFFER_SEGMENT_PATCH"', '"$TRUEHD_CODEC_PATCH"',
    '"$ID3_SNIFF_PATCH"', '"$AAC_GAPLESS_PATCH"', '"$EMPTY_TRUN_PATCH"',
    '"$ADTS_MIDFRAME_PATCH"', '"$MATROSKA_LEGACY_PATCH"',
    '"$WRAPPER_CHECKSUM_PATCH"', '"$ENDED_LOADING_PATCH"', '"$AD_SEEK_ACK_PATCH"',
    '"$MP4_VIDEO_SCOPE_FIX_PATCH"', '"$MATROSKA_COLOR_SCOPE_FIX_PATCH"',
)
patch_loop_start = patch_applier.find("for patch_file in ")
patch_loop_end = patch_applier.find("; do", patch_loop_start)
if patch_loop_start < 0 or patch_loop_end < 0:
    raise SystemExit("FAIL: patch applier has no complete fail-closed patch loop.")
patch_loop = patch_applier[patch_loop_start:patch_loop_end]
for patch_ref in expected_patch_refs:
    if patch_ref not in patch_loop:
        raise SystemExit(f"FAIL: manifest patch is declared but not applied: {patch_ref}")

# Validate all patches against a temporary index in order before touching the
# source checkout. This protects the clean pinned checkout from a late patch
# failure and preserves dependencies between patches in the series.
preflight_index_init = patch_applier.find('GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" read-tree HEAD')
preflight_apply = patch_applier.find('GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" apply --cached "$patch_file"')
working_tree_apply = patch_applier.find('git -C "$SOURCE_ROOT" apply "$patch_file"')
if min(preflight_index_init, preflight_apply, working_tree_apply) < 0:
    raise SystemExit("FAIL: ordered alternate-index patch preflight is missing.")
if not (preflight_index_init < preflight_apply < working_tree_apply):
    raise SystemExit("FAIL: all ordered patches must preflight before source checkout mutation.")
second_patch_loop_start = patch_applier.find("for patch_file in ", patch_loop_end + 1)
second_patch_loop_end = patch_applier.find("; do", second_patch_loop_start)
if second_patch_loop_start < 0 or second_patch_loop_end < 0:
    raise SystemExit("FAIL: patch applier must have a separate application loop after preflight.")
apply_loop = patch_applier[second_patch_loop_start:second_patch_loop_end]
for patch_ref in expected_patch_refs:
    if patch_ref not in apply_loop:
        raise SystemExit(f"FAIL: preflighted manifest patch is missing from apply loop: {patch_ref}")
if 'HLS_FRAME_RATE_PATCH' in patch_applier:
    raise SystemExit("FAIL: HLS source patch must remain deferred until a custom HLS AAR is integrated.")
for legacy_marker in (
    'OLDER_V19_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v19-applied"',
    'OLDER_V18_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v18-applied"',
    'OLDER_V17_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v17-applied"',
):
    if legacy_marker not in patch_applier:
        raise SystemExit(f"FAIL: patch applier does not reject the prior marker: {legacy_marker}")
if 'rm -f "$PREFLIGHT_INDEX"' not in patch_applier:
    raise SystemExit("FAIL: temporary index must be removed before read-tree initialisation.")
if 'trap cleanup EXIT' not in patch_applier or "trap 'exit 1' HUP INT TERM" not in patch_applier:
    raise SystemExit("FAIL: patch preflight index cleanup must run on exit and signals.")

for marker in (
    'STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v24-applied"',
    'STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v33-applied"',
    'OLDER_V32_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v32-applied"',
    'OLDER_V31_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v31-applied"',
    'OLDER_V28_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v28-applied"',
    'LEGACY_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v26-applied"',
    'OLDER_V25_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v25-applied"',
    'OLDER_V24_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v24-applied"',
    'OLDER_V23_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v23-applied"',
    'OLDER_V22_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v22-applied"',
    'OLDER_V21_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v21-applied"',
    'OLDER_V19_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v19-applied"',
    'OLDER_V18_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v18-applied"',
    'OLDER_V17_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v17-applied"',
    'BUFFER_SEGMENT_PATCH="$PATCH_DIR/0014-art-large-object-buffer-segment.patch"',
    'TRUEHD_CODEC_PATCH="$PATCH_DIR/0015-truehd-mlpa-codec-string.patch"',
    'ID3_SNIFF_PATCH="$PATCH_DIR/0016-id3-sniff-peek-buffer-hardening.patch"',
    'AAC_GAPLESS_PATCH="$PATCH_DIR/0017-mp4-aac-gapless-padding.patch"',
    'EMPTY_TRUN_PATCH="$PATCH_DIR/0018-fmp4-empty-trun-guard.patch"',
    'ADTS_MIDFRAME_PATCH="$PATCH_DIR/0019-adts-midframe-synchronization.patch"',
    'MATROSKA_LEGACY_PATCH="$PATCH_DIR/0020-matroska-legacy-muxingapp-id.patch"',
    'WRAPPER_CHECKSUM_PATCH="$PATCH_DIR/0021-gradle-wrapper-checksum.patch"',
    'ENDED_LOADING_PATCH="$PATCH_DIR/0022-exoplayer-ended-loading-and-ad-seek-fixes.patch"',
    'AD_SEEK_ACK_PATCH="$PATCH_DIR/0023-exoplayer-ad-seek-ack-fix.patch"',
    'MP4_VIDEO_SCOPE_FIX_PATCH="$PATCH_DIR/0024-mp4-video-reference-track-scope-fix.patch"',
    'MATROSKA_COLOR_SCOPE_FIX_PATCH="$PATCH_DIR/0025-matroska-container-color-transfer-scope-fix.patch"',
    'DUPLICATE_TRACKS_PATCH="$PATCH_DIR/0027-matroska-skip-duplicate-tracks-after-replay.patch"',
    'PRECACHE_COMPLETION_PATCH="$PATCH_DIR/0028-precache-helper-completion-wait.patch"',
    'IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH="$PATCH_DIR/0029-image-playback-not-ending-timeout.patch"',
    'BIDI_UTILS_PATCH="$PATCH_DIR/0030-media3-bidi-utils-rtl-locale-span-preservation.patch"',
    'PROGRESSIVE_RETRY_PATCH="$PATCH_DIR/0031-exoplayer-progressive-retry-position.patch"',
    'PRECACHE_HELPER_TEST_TARGET="$SOURCE_ROOT/libraries/exoplayer/src/test/java/androidx/media3/exoplayer/source/preload/PreCacheHelperTest.java"',
    'currentChapter == null',
    'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 4 * 1024 * 1024',
    'containerColorTransfer != Format.NO_VALUE, containerColorTransfer',
    'skipDuplicateTracks = true;',
    'if (skipDuplicateTracks && !isLevel1Element(id))',
    'return EbmlProcessor.ELEMENT_TYPE_UNKNOWN;',
    'tracks[trackIndex].track.type == C.TRACK_TYPE_VIDEO',
    'read_withStray0x80InInfo_skipsElement',
    'replaceMuxingAppWithLegacyElementId',
    'FIXED_HEADER_MASK = 0xFFFEFDC0',
    'private int findSyncOffset(ExtractorInput input, int startPosition)',
    'currentFixedHeader != fixedHeader',
    'synchronize(input);',
    'id3Peeker.peekId3Data(input, Id3Decoder.NO_FRAMES_PREDICATE',
    'copy_or_compare "$PATCH_DIR/AdtsExtractorNonParameterizedTest.java" "$ADTS_SYNC_TEST_TARGET"',
    'copy_or_compare_pinned_source()',
    'expected_blob="$(git -C "$SOURCE_ROOT" rev-parse "$EXPECTED_COMMIT:$relative_path" 2>/dev/null)"',
    'actual_blob="$(git -C "$SOURCE_ROOT" hash-object --no-filters "$target_file")"',
    'copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioDecoder.java" "$FFMPEG_DECODER_TARGET"',
    'copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioRenderer.java" "$FFMPEG_RENDERER_TARGET"',
    'copy_or_compare_pinned_source "$PATCH_DIR/ffmpeg_jni.cc" "$FFMPEG_JNI_TARGET"',
    'FFMPEG_OUTPUT_FORMAT_HEADER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h"',
    'FFMPEG_RENDERER_POLICY_TEST_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/test/java/androidx/media3/decoder/ffmpeg/FfmpegAudioRendererPolicyTest.java"',
    'copy_or_compare "$PATCH_DIR/FfmpegAudioRendererPolicyTest.java" "$FFMPEG_RENDERER_POLICY_TEST_TARGET"',
    'copy_or_compare "$PATCH_DIR/ffmpeg_output_format.h" "$FFMPEG_OUTPUT_FORMAT_HEADER_TARGET"',
    'readTrunSampleCount(trun.data) > 0',
    'private static int readTrunSampleCount(ParsableByteArray trun)',
    'read_withFragmentContainingEmptyTrun_outputsSamplesOfOtherFragments',
    'read_withEmptyTrunBeforeNonEmptyTrunInSameFragment_outputsSamplesUnchanged',
    'boolean isLastAacSampleShortened =',
    'timestamps[timestamps.length - 1] + previousSampleDuration',
    'paddingTimeUnits = decodedDuration - duration;',
    'copy_or_compare "$PATCH_DIR/Mp4AacGaplessPaddingTest.java" "$AAC_GAPLESS_TEST_TARGET"',
    'ensureSpaceForPeek(min(length, SCRATCH_SPACE_SIZE))',
    'minorVersion < 0xFF',
    '(scratch.peekInt() & 0x80808080) == 0',
    'peekId3Data_withInvalidSynchSafeSize_returnsNull',
    'createExtractors_corruptId3PrefixInShortInput_rejectsAllExtractors',
    'copy_or_compare "$PATCH_DIR/BufferSegmentSizeTest.java" "$BUFFER_SEGMENT_TEST_TARGET"',
    'copy_or_compare "$PATCH_DIR/TrueHdCodecMimeTypeTest.java" "$TRUEHD_CODEC_TEST_TARGET"',
    'av_mallocz(paddedExtraDataSize)',
    'if (env->ExceptionCheck())',
    'char buffer[ERROR_STRING_BUFFER_LENGTH]',
    'if (!copyChannelLayout(&inputLayout, &cachedInputLayout))',
    'if (cacheOutputFormat && !copyChannelLayout(&outputLayout, &cachedOutputLayout))',
    'playbackInfo.playbackState != Player.STATE_IDLE',
    'playbackEndsWhileMediaPeriodIsLoading_isLoadingBecomesFalse',
):
    if marker not in patch_applier:
        raise SystemExit(f"FAIL: Media3 patch applier is missing common-layer backport safeguard: {marker}")


required_tasks = {artifact["build_task"] for artifact in manifest["artifacts"]}
for task in required_tasks:
    if task not in builder:
        raise SystemExit(f"FAIL: AAR builder omits required Gradle task {task}.")
if ":lib-decoder-ffmpeg:compileDebugAndroidTestJavaWithJavac" not in builder:
    raise SystemExit("FAIL: FFmpeg Android API contract test source must compile before AAR publication.")
if ":lib-decoder-ffmpeg:test" not in builder:
    raise SystemExit("FAIL: FFmpeg decoder JVM regression suite must pass before AAR publication.")

# FFmpeg license assets must not silently overwrite divergent files in the pinned source tree.
license_guard = [
    'LICENSE_ASSET="$MODULE_PATH/assets/LICENSE-LGPL-2.1.txt"',
    'if [ -L "$LICENSE_ASSET" ]; then',
    'Refusing to overwrite a symlink at the FFmpeg LGPL license asset path',
    'elif [ -e "$LICENSE_ASSET" ]; then',
    '[ -f "$LICENSE_ASSET" ] || fail',
    'cmp -s "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET"',
    'Existing FFmpeg LGPL license asset differs from its pinned source',
    'cp "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET"',
]
positions = [ffmpeg_builder.find(token) for token in license_guard]
if any(position < 0 for position in positions) or positions != sorted(positions):
    raise SystemExit("FAIL: FFmpeg LGPL asset must be copied only when absent or byte-identical to the pinned source.")

for name, dependency in manifest["native_dependencies"].items():
    source_text = ffmpeg_builder if name == "ffmpeg" else prepare
    assignment = "FFMPEG_COMMIT" if name == "ffmpeg" else {
        "dav1d": "DAV1D_COMMIT",
        "cpu_features": "CPU_FEATURES_COMMIT",
        "mpeghdec": "MPEGH_COMMIT",
    }.get(name)
    if assignment is None:
        raise SystemExit(f"FAIL: no builder pin mapping exists for native dependency {name}.")
    match = re.search(rf'^{assignment}="([^"]+)"$', source_text, re.MULTILINE)
    pinned_commit = match.group(1) if match else None
    if pinned_commit != dependency["commit"]:
        raise SystemExit(
            f"FAIL: native dependency {name} builder pin {pinned_commit!r} "
            f"does not match manifest {dependency['commit']!r}."
        )

for required in ("build_dav1d.sh", "build-ffmpeg-9.1.sh", "libmpegh", "checkout --detach"):
    if required not in prepare and required not in builder and required not in ffmpeg_builder:
        raise SystemExit(f"FAIL: native build pipeline is missing required step: {required}")


if "OUTPUT_IN_PROGRESS" not in ffmpeg_builder or 'rm -f "$OUTPUT_IN_PROGRESS"' not in ffmpeg_builder:
    raise SystemExit("FAIL: FFmpeg native builder must distinguish an interrupted build from a completed four-ABI build.")
for marker in (
    'BUILD_HELPER_ADAPTER="$SCRIPT_DIR/prepare-ffmpeg-9.1-media3-build-script.sh"',
    'sh "$BUILD_HELPER_ADAPTER" "$UPSTREAM_BUILD_SCRIPT" "$PATCHED_BUILD_SCRIPT"',
    'bash "$PATCHED_BUILD_SCRIPT" "$MODULE_PATH" "$NDK_PATH" "$HOST_PLATFORM" "$MIN_SDK" $DECODERS',
    'bash -n "$PATCHED_BUILD_SCRIPT"',
    'media3_effective_ffmpeg_build_script_sha256',
    'media3_ffmpeg_build_helper_adapter_sha256',
    'ffmpeg_obsolete_postproc_option_removed=true',
):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg 9.1 helper adaptation/provenance is missing: {marker}")
if 'bash "$UPSTREAM_BUILD_SCRIPT"' in ffmpeg_builder:
    raise SystemExit("FAIL: FFmpeg native builder must never run the unadapted Media3 helper.")
for marker in (
    "POSTPROC_OPTION_COUNT=",
    "DISABLE_EVERYTHING_COUNT=",
    "sed '/^[[:space:]]*--disable-postproc[[:space:]]*$/d'",
    "Refusing to overwrite an existing FFmpeg helper output",
    "Adapted FFmpeg 9.1 helper lost the fail-closed --disable-everything option",
):
    if marker not in ffmpeg_helper_adapter:
        raise SystemExit(f"FAIL: FFmpeg 9.1 helper adapter is missing fail-closed safeguard: {marker}")
for marker in ("libavcodec_version_major=63", "libavutil_version_major=61", "libswresample_version_major=7"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg native build provenance omits ABI version: {marker}")

if "source-patch-provenance.txt" not in builder:
    raise SystemExit("FAIL: AAR builder does not archive source-patch provenance.")
for provenance_marker in (
    "ffmpeg_build_wrapper_sha256",
    "media3_upstream_ffmpeg_build_script_sha256",
    "media3_effective_ffmpeg_build_script_sha256",
    "media3_ffmpeg_build_helper_adapter_sha256",
    "ffmpeg_obsolete_postproc_option_removed=true",
):
    if provenance_marker not in builder:
        raise SystemExit(f"FAIL: AAR builder does not verify/report FFmpeg helper provenance: {provenance_marker}")
if "ffmpeg_source_patch_sha256." not in builder:
    raise SystemExit("FAIL: AAR provenance does not fingerprint the FFmpeg 9.1 patch applier and native source backports.")
if "libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h" not in builder:
    raise SystemExit("FAIL: AAR provenance omits the fixed PCM output-format helper overlay.")
if "libraries/decoder_ffmpeg/src/test/java/androidx/media3/decoder/ffmpeg/FfmpegAudioRendererPolicyTest.java" not in builder:
    raise SystemExit("FAIL: AAR provenance omits the unknown-format FFmpeg renderer policy regression test.")
for marker in ("ffmpeg_build_wrapper_sha256", "media3_upstream_ffmpeg_build_script_sha256", "media3_effective_ffmpeg_build_script_sha256", "media3_ffmpeg_build_helper_adapter_sha256", "ffmpeg_obsolete_postproc_option_removed=true", "ffmpeg_configure_script_sha256", "ndk_clang_version", "opus_silk_narrowband_patch_sha256"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg build provenance is missing: {marker}")
for marker in (
    'FFMPEG_BUILD_WRAPPER="$REPO_ROOT/tools/media3/build-ffmpeg-9.1.sh"',
    'FFMPEG_BUILD_HELPER_ADAPTER="$REPO_ROOT/tools/media3/prepare-ffmpeg-9.1-media3-build-script.sh"',
    "hashlib.sha256(media3_helper_path.read_bytes()).hexdigest()",
    "hashlib.sha256(wrapper_path.read_bytes()).hexdigest()",
    "hashlib.sha256(adapter_path.read_bytes()).hexdigest()",
    "media3_effective_ffmpeg_build_script_sha256=",
    "ffmpeg_obsolete_postproc_option_removed=true",
    "media3_helper_source = media3_helper_path.read_bytes()",
    "postproc_option_pattern",
    "hashlib.sha256(effective_helper).hexdigest()",
    "exactly one --disable-everything guard",
):
    if marker not in builder:
        raise SystemExit(f"FAIL: AAR builder does not independently verify FFmpeg helper provenance: {marker}")

if "composeApp/libs" in builder:
    raise SystemExit("FAIL: AAR builder must not replace the app's committed AARs.")
if "INVENTORY_SCRIPT" not in builder or "BASELINE_INVENTORY" not in builder:
    raise SystemExit("FAIL: AAR builder must compare generated ABIs with the committed AAR baseline.")
# FFmpeg's requested decoder list is not proof that the linked static archives
# actually contain the decoder implementations for every ABI.
for marker in (
    'LLVM_NM="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-nm"',
    '"$LLVM_NM" --defined-only "$AV_CODEC_ARCHIVE"',
    'ff_${decoder}_decoder',
    'FFmpeg decoder symbol is missing for',
):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg per-ABI decoder symbol audit is missing: {marker}")

if "llvm-readelf" not in builder or '"$LLVM_READELF" -h -lW "$native_file"' not in builder:
    raise SystemExit("FAIL: AAR builder must inspect the ELF machine type of every packaged native library.")
for marker in (
    '"$LLVM_READELF" -h -lW "$native_file"',
    '"armeabi-v7a": {"ARM"}',
    '"arm64-v8a": {"AArch64", "AArch64 (ILP32)"}',
    '"x86": {"Intel 80386"}',
    '"x86_64": {"Advanced Micro Devices X86-64"}',
    'has no native library for ABI',
):
    if marker not in builder:
        raise SystemExit(f"FAIL: AAR native ABI verification is missing: {marker}")
if "prepare-native-dependencies.sh" not in builder or "build-ffmpeg-9.1.sh" not in builder:
    raise SystemExit("FAIL: AAR builder must invoke the pinned AV1/MPEG-H and FFmpeg native preparation steps.")
if 'mv "$STAGING_ROOT" "$OUTPUT_ROOT"' not in builder:
    raise SystemExit("FAIL: AAR builder must publish its output directory atomically after verification.")
for report in ("media3-native-dependencies.txt", "media3-ffmpeg-native-build.txt", "native-build/"):
    if report not in builder:
        raise SystemExit(f"FAIL: final AAR artifact bundle omits native build provenance: {report}")
if 'validate-aar-provenance.py" "$STAGING_ROOT/build-result.json"' not in builder:
    raise SystemExit("FAIL: generated build-result manifest must be revalidated before publication.")

if "workflow_dispatch:" in workflow:
    raise SystemExit("FAIL: custom AAR qualification must not expose a manual dispatch trigger.")
if "android-actions/setup-android@v4" not in workflow:
    raise SystemExit("FAIL: workflow must use the current Android SDK setup action.")
if "SDK_ROOT=" not in workflow or "ANDROID_SDK_ROOT" not in workflow or "ANDROID_HOME" not in workflow:
    raise SystemExit("FAIL: workflow must resolve the Android SDK root from the runner or setup action.")
if "cmake;" not in workflow or "/cmake/" not in workflow or "/bin" not in workflow:
    raise SystemExit("FAIL: installed Android CMake package must be added to PATH.")
if "meson==1.6.1" not in workflow or "ninja==1.11.1" not in workflow:
    raise SystemExit("FAIL: workflow must install the pinned Meson and Ninja versions.")
if "python -m pip install" not in workflow or "--user" not in workflow:
    raise SystemExit("FAIL: workflow must install Meson and Ninja into the user Python environment.")

nasm_step = workflow.split("  build-custom-media3-aars:", 1)[1].split("Install pinned NASM 2.16.03", 1)[1].split("Set up Gradle with PR-safe cache policy", 1)[0]
if "sudo apt-get update" in nasm_step or "sudo apt-get install" in nasm_step:
    raise SystemExit("FAIL: NASM setup must not run a global APT update/install that can be blocked by unrelated third-party repositories.")
for marker in (
    "for tool in cc gcc g++ make perl curl xz tar sha256sum; do",
    'command -v "$tool"',
    "https://www.nasm.us/pub/nasm/releasebuilds/2.16.03/nasm-2.16.03.tar.xz",
    "1412a1c760bbd05db026b6c0d1657affd6631cd0a63cddb6f73cc6d4aa616148",
    "sha256sum --check --status",
):
    if marker not in nasm_step:
        raise SystemExit(f"FAIL: NASM setup is missing a pinned, runner-provided prerequisite or archive-integrity check: {marker}")
if not re.search(r"(?m)^  pull_request:$", workflow):
    raise SystemExit("FAIL: custom AAR workflow must qualify native builds on pull requests.")
if re.search(r"(?m)^  schedule:", workflow):
    raise SystemExit("FAIL: expensive native AAR workflow must not run on a schedule.")
if not re.search(r"(?m)^  push:\s*\n    branches:\s*\n      - main-build-testing\s*$", workflow):
    raise SystemExit("FAIL: custom AAR workflow push trigger must be restricted to main-build-testing.")
if not re.search(r"(?m)^permissions:\s*\n  contents: read\s*$", workflow):
    raise SystemExit("FAIL: custom AAR workflow must default to read-only repository permissions.")
build_job = workflow.split("  build-custom-media3-aars:", 1)[1]

# Fail the PR before downloading Android SDK/NDK packages, installing native
# toolchains or compiling NASM. These are source-only/static checks and need
# only the checked-out repository, the pinned Python and standard shell tools.
native_contract = build_job.find("Validate migration source and build contracts")
native_android_sdk = build_job.find("Set up Android SDK")
native_android_ndk = build_job.find("Install pinned Android SDK and NDK packages")
native_meson_ninja = build_job.find("Install pinned Meson and Ninja")
native_nasm = build_job.find("Install pinned NASM 2.16.03")
native_gradle = build_job.find("Set up Gradle with PR-safe cache policy")
native_toolchain_verify = build_job.find("Verify the isolated Media3 build toolchain")
native_aar_build = build_job.find("Build and verify the seven-AAR family")
native_expensive_steps = (
    native_android_sdk,
    native_android_ndk,
    native_meson_ninja,
    native_nasm,
    native_gradle,
    native_toolchain_verify,
    native_aar_build,
)
if native_contract < 0 or any(position < 0 for position in native_expensive_steps):
    raise SystemExit("FAIL: native AAR workflow is missing the early static migration gate or a required downstream step.")
if any(native_contract > position for position in native_expensive_steps):
    raise SystemExit("FAIL: native AAR migration contracts must pass before Android SDK/NDK setup, native toolchain installation or AAR compilation.")

source_contract = source_test_workflow.find("Validate migration source contracts")
source_android_sdk = source_test_workflow.find("Set up Android SDK")
source_gradle = source_test_workflow.find("Set up Gradle with read-only cache")
source_mirror = source_test_workflow.find("Install Maven Central mirror init script")
source_test_run = source_test_workflow.find("Run common, extractor, UI and ExoPlayer host tests")
source_expensive_steps = (source_android_sdk, source_gradle, source_mirror, source_test_run)
if source_contract < 0 or any(position < 0 for position in source_expensive_steps):
    raise SystemExit("FAIL: source-test workflow is missing its early migration gate or a required downstream step.")
if any(source_contract > position for position in source_expensive_steps):
    raise SystemExit("FAIL: source migration contracts must pass before Android SDK setup, Gradle cache setup, Maven routing or source-test execution.")

# The native AAR job also runs Media3 API-36 Robolectric tests and must use Java 21.
if "java-version: '21'" not in build_job or "Set up Java 21" not in build_job:
    raise SystemExit("FAIL: native Media3 AAR tests must run on Java 21 for Robolectric SDK 36.")
if "java-version: '17'" in build_job:
    raise SystemExit("FAIL: native Media3 AAR workflow must not run Robolectric SDK 36 tests on Java 17.")
if 'EXPECTED_JAVA_MAJOR="21"' not in builder or manifest.get("toolchain", {}).get("java") != "21":
    raise SystemExit("FAIL: Media3 native builder and provenance manifest must both pin Java 21.")
if re.search(r"(?m)^concurrency:$", workflow):
    raise SystemExit("FAIL: workflow-wide concurrency must not hold the native build slot while host tests run.")
if "group: media3-1.11.1-custom-aar-build-${{ github.event.pull_request.number || github.ref }}" not in build_job or "cancel-in-progress: true" not in build_job:
    raise SystemExit("FAIL: native AAR concurrency must be scoped to the build job and superseded by newer PR heads.")
if "publish-verified-aar-family:" in workflow or "contents: write" in workflow or "git push" in workflow:
    raise SystemExit("FAIL: native AAR qualification must remain read-only and must never publish generated binaries.")
if "actions/upload-artifact" not in workflow or "media3-1.11.1-custom-aar-family" not in workflow:
    raise SystemExit("FAIL: verified AAR family and provenance must be retained as a workflow artifact.")
if "media3-1.11.1-upgrade-apk-validation" not in workflow:
    raise SystemExit("FAIL: the rebuilt AAR family must be consumed by the Full and Play Store APK validation step.")
if "lib-ui-release.aar" not in workflow or "tools/media3/repository/androidx/media3/media3-ui/1.11.1" not in workflow:
    raise SystemExit("FAIL: the qualified Media3 UI AAR must be copied into the app's local Maven repository before APK builds.")
if "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab" not in workflow or "6ca522abe745785ef62b6a06793ff1af87399c35" not in workflow:
    raise SystemExit("FAIL: the patched Media3 UI app handoff must verify SHA-256 and Git blob fingerprints.")
for required_path in (
    ".github/workflows/android-host-regression.yml",
    "settings.gradle.kts",
    "tools/media3/prepare-patched-ui-for-app-build.sh",
    "tools/media3/repository/**",
    "tools/media3/apply-patches.sh",
    "tools/media3/build-aar-family.sh",
    "tools/media3/build-ffmpeg-9.1.sh",
    "tools/media3/prepare-ffmpeg-9.1-media3-build-script.sh",
    "tools/media3/apply-ffmpeg-9.1-patches.sh",
    "tools/media3/prepare-native-dependencies.sh",
    "tools/media3/verify-apk-16k.sh",
    "tools/media3/manifest/**",
    "tools/media3/patches/**",
    "!tools/media3/patches/**/*.md",
):
    if required_path not in workflow:
        raise SystemExit(f"FAIL: custom AAR workflow push trigger is missing its path filter: {required_path}")
for excluded_path in ("scripts/media3/**", "scripts/tests/test-media3-*", "tools/media3/tests/**"):
    if excluded_path in workflow:
        raise SystemExit(f"FAIL: validation-only input must not trigger the expensive native AAR rebuild: {excluded_path}")
trigger_paths = workflow.split("paths:", 1)[1].split("permissions:", 1)[0]
if "tools/media3/generated-aars/" in trigger_paths:
    raise SystemExit("FAIL: generated AAR staging commits must not retrigger the custom source build.")
if "tools/media3/generated-aars/" in workflow or 'app_libs="$GITHUB_WORKSPACE/composeApp/libs"' not in workflow:
    raise SystemExit("FAIL: verified decoder AARs must be copied only into the isolated app dependency directory after build verification.")
if "composeApp/libs/" in trigger_paths:
    raise SystemExit("FAIL: generated decoder AAR commits must not retrigger native AAR builds.")
if 'case "$NINJA_VERSION" in' not in builder or 'PIP_NINJA_VERSION=' not in builder:
    raise SystemExit("FAIL: AAR builder must validate the pinned Ninja package version while allowing Kitware binary suffixes.")
if 'case "$NINJA_VERSION" in' not in prepare or 'PIP_NINJA_VERSION=' not in prepare:
    raise SystemExit("FAIL: native dependency preparation must allow the pinned Kitware Ninja suffix and verify the exact pip package version.")
if "actions/upload-artifact" not in workflow:
    raise SystemExit("FAIL: native qualification must retain the staged AAR family as an artifact.")

if "pull_request:" not in source_test_workflow or "workflow_dispatch:" in source_test_workflow:
    raise SystemExit("FAIL: source-patch qualification must run from scoped PR validation, without manual dispatch.")
source_concurrency = source_test_workflow.split("\nconcurrency:\n", 1)[-1].split("\njobs:", 1)[0]
if ("group: media3-1.11.1-source-tests-${{ github.run_attempt > 1 && format('rerun-{0}', github.run_id) || github.event.pull_request.number || github.ref }}" not in source_concurrency
        or "cancel-in-progress: ${{ github.event_name == 'pull_request' }}" not in source_concurrency):
    raise SystemExit("FAIL: newer Media3 PR revisions must supersede stale tests without cancelling unrelated PRs or explicit reruns.")
ffmpeg_policy_test = source_test_workflow.find("Run FFmpeg renderer JVM policy regression")
common_host_test = source_test_workflow.find("Run common, extractor, UI and ExoPlayer host tests")
if ffmpeg_policy_test < 0 or common_host_test < 0 or ffmpeg_policy_test > common_host_test:
    raise SystemExit("FAIL: FFmpeg renderer JVM policy regression must run before the broad common/extractor/UI/ExoPlayer host suite.")

# Robolectric SDK 36 requires Java 21; keep the source-test workflow toolchain aligned.
if "java-version: '21'" not in source_test_workflow or "Set up Java 21" not in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests must run on Java 21.")
if "java-version: '17'" in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests cannot run on Java 17.")
if not re.search(r"^\s*branches:\s*\[main-build-testing(?:\s*,|\s*\])", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must target main-build-testing.")
if re.search(r"^\s*(push|schedule):", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch qualification must not run as a push/scheduled AAR publisher.")
if not re.search(r"^permissions:\s*\n\s*contents:\s*read\s*$", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must remain read-only.")

# Maven Central can rate-limit shared GitHub-hosted runner egress. Route
# central artifacts through the Google-hosted Central mirror first, preserve
# Maven Central as a last-resort freshness fallback, and keep Plugin Portal
# marker resolution intact. Never paper over repository failures with retries.
for marker in (
    "https://maven-central.storage-download.googleapis.com/maven2/",
    "https://repo.maven.apache.org/maven2/",
    "beforeSettings {",
    "settingsEvaluated {",
    "pluginManagement.repositories",
    "dependencyResolutionManagement.repositories",
    "gradlePluginPortal()",
    "project.tasks.withType(org.gradle.api.tasks.testing.Test).configureEach",
    "robolectric.dependency.repo.url",
    "robolectric.dependency.repo.id",
    "mavenCentralGoogleMirror",
):
    if marker not in maven_mirror_init:
        raise SystemExit(f"FAIL: Maven Central mirror init script is missing required behavior: {marker}")
if "clear()" in maven_mirror_init or "sleep(" in maven_mirror_init or "retry" in maven_mirror_init.lower():
    raise SystemExit("FAIL: Maven Central mirror must preserve repositories and must not retry rate-limited requests.")
mirror_install = source_test_workflow.find("Install Maven Central mirror init script")
gradle_setup = source_test_workflow.find("Set up Gradle with read-only cache")
host_tests = source_test_workflow.find("Run common, extractor, UI and ExoPlayer host tests")
if min(mirror_install, gradle_setup, host_tests) < 0 or not (gradle_setup < mirror_install < host_tests):
    raise SystemExit("FAIL: Maven Central mirror init script must be installed after Gradle setup and before host tests.")
if "GRADLE_USER_HOME" not in source_test_workflow or "init.d" not in source_test_workflow or ".github/gradle/maven-central-mirror.init.gradle" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must install the reviewed Maven mirror init script into Gradle user home.")
aar_mirror_install = workflow.find("Install Maven Central mirror init script")
aar_build = workflow.find("Build and verify the seven-AAR family")
if min(aar_mirror_install, aar_build) < 0 or aar_mirror_install > aar_build:
    raise SystemExit("FAIL: trusted AAR workflow must install the Maven mirror before running Gradle.")
if "GRADLE_USER_HOME" not in workflow or "init.d" not in workflow or ".github/gradle/maven-central-mirror.init.gradle" not in workflow:
    raise SystemExit("FAIL: trusted AAR workflow must install the same reviewed Maven mirror init script.")
if chr(92) + chr(36) + "{" in workflow or chr(92) + chr(36) + "{" in source_test_workflow:
    raise SystemExit("FAIL: workflow shell expressions must not be escaped literally.")
if ":lib-extractor:test" not in source_test_workflow or ":lib-ui:test" not in source_test_workflow or ":lib-decoder-ffmpeg:test" not in source_test_workflow or "apply-patches.sh" not in source_test_workflow:
    raise SystemExit("FAIL: source-patch test workflow must apply patches and run extractor plus FFmpeg renderer policy host tests.")

# Gradle's pinned Media3 checkout redirects module outputs to buildout/ and
# Android library unit tests use the DebugUnitTest report variant. Keep both
# machine-readable XML and human-readable HTML for every requested module.
for report_path in (
    "media3-source/libraries/*/buildout/reports/tests/testDebugUnitTest/",
    "media3-source/libraries/*/buildout/test-results/testDebugUnitTest/",
):
    if report_path not in source_test_workflow:
        raise SystemExit(f"FAIL: source-test workflow does not archive actual Gradle report output: {report_path}")
if "if: always() && needs.plan.result == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: source-test report collection must run after test failures.")
if "if-no-files-found: warn" not in source_test_workflow:
    raise SystemExit("FAIL: report upload must not mask an earlier source/Gradle failure when no reports exist.")
report_verify = source_test_workflow.find("Verify host test reports after successful Gradle run")
report_upload = source_test_workflow.find("Upload host test reports")
if report_verify < 0 or report_upload < 0 or report_verify > report_upload:
    raise SystemExit("FAIL: successful Gradle host tests must verify reports before artifact upload.")
if "id: host_tests" not in source_test_workflow or "steps.host_tests.outcome == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: report existence must be required only after the Gradle test command succeeds.")
if "find media3-source/libraries -path" not in source_test_workflow:
    raise SystemExit("FAIL: successful host tests must verify that XML JUnit reports were actually generated.")
if "summarize-media3-junit.py --self-test" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must self-test its JUnit diagnostics parser.")
if "summarize-media3-junit.py" not in source_test_workflow.split("Upload host test reports", 1)[1]:
    raise SystemExit("FAIL: source-test workflow must summarize retained JUnit reports after artifact upload.")
if "summarize-media3-junit.py --allow-empty" not in source_test_workflow:
    raise SystemExit("FAIL: JUnit summary must tolerate missing reports when earlier validation prevented Gradle tests from running.")
if "cmake;" in source_test_workflow or "ndk;" in source_test_workflow:
    raise SystemExit("FAIL: source-only workflow must not install native build toolchains.")
if re.search(
    r"^\s*(?:bash|sh)\s+(?!-n\b)tools/media3/(?:build-aar-family|build-ffmpeg-9\.1)\.sh(?:\s|$)",
    source_test_workflow,
    re.MULTILINE,
):
    raise SystemExit("FAIL: source-patch test workflow must not execute native AAR builder scripts.")


# The upstream Media3 dav1d helper deletes nativelib before compiling. Keep an
# external ownership marker so a failed/interrupted partial build is recoverable.
progress_markers = (
    'DAV1D_IN_PROGRESS_MARKER="$AV1_JNI/.nuvio-media3-dav1d-build-in-progress"',
    'if [ -L "$DAV1D_OUTPUT" ]; then',
    'Refusing to overwrite unowned AV1 nativelib outputs.',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_IN_PROGRESS_MARKER"',
    'bash "$AV1_JNI/build_dav1d.sh"',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_MARKER"',
    'rm -f "$DAV1D_IN_PROGRESS_MARKER"',
)
progress_positions = [prepare.find(token) for token in progress_markers[:-1]] + [prepare.rfind(progress_markers[-1])]
if any(position < 0 for position in progress_positions) or progress_positions != sorted(progress_positions):
    raise SystemExit("FAIL: AV1 native build must safely own partial outputs and clear its recovery marker only after all ABI checks.")
if 'if [ -L "$DAV1D_IN_PROGRESS_MARKER" ]; then' not in prepare or '[ -f "$DAV1D_IN_PROGRESS_MARKER" ]' not in prepare:
    raise SystemExit("FAIL: AV1 in-progress marker must be a regular, non-symlink file.")
if '[ "$(cat "$DAV1D_IN_PROGRESS_MARKER")" = "$DAV1D_COMMIT" ]' not in prepare:
    raise SystemExit("FAIL: AV1 recovery marker must match the exact pinned dav1d commit.")
if 'for abi in armeabi-v7a arm64-v8a x86 x86_64; do' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must cover every required ABI.")
if '[ -s "$DAV1D_OUTPUT/$abi/libdav1d.a" ]' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must verify a nonempty libdav1d.a for each ABI.")

for unrelated_module in (
    "composeApp/libs/lib-common-release.aar",
    "composeApp/libs/lib-extractor-release.aar",
    "composeApp/libs/lib-exoplayer-release.aar",
    "composeApp/libs/lib-ui-release.aar",
):
    if unrelated_module in workflow:
        raise SystemExit(f"FAIL: app integration must not add duplicate Media3 module AAR: {unrelated_module}")

# The build wrapper and plugin pins must stay aligned with the manifest and
# the wrapper checksum patch; otherwise a clean build fails before
# any Media3 source is compiled.
toolchain = manifest["toolchain"]
gradle_distribution = f"gradle-{toolchain['gradle']}-all.zip"
escaped_gradle_version = toolchain["gradle"].replace(".", r"\.")
gradle_wrapper_pattern = f"gradle-{escaped_gradle_version}-all\\.zip"
if gradle_wrapper_pattern not in builder:
    raise SystemExit(f"FAIL: AAR builder Gradle wrapper pin differs from manifest: {gradle_distribution}")
for key in ("android_gradle_plugin", "kotlin"):
    version = toolchain[key]
    if f'"{version}"' not in builder:
        raise SystemExit(f"FAIL: AAR builder {key} pin differs from manifest: {toolchain[key]}")
if "EXPECTED_WRAPPER_JAR_GIT_BLOB_SHA1" not in builder or 'git -C "$SOURCE_ROOT" hash-object' not in builder:
    raise SystemExit("FAIL: pinned Media3 wrapper JAR provenance is not checked.")
toolchain_patch = manifest["source_wrapper_integrity"]
if toolchain_patch["gradle_wrapper_jar_git_blob_sha1"] not in builder:
    raise SystemExit("FAIL: wrapper JAR source blob pin differs from the manifest.")
if toolchain_patch["gradle_distribution_sha256"] not in patch_applier:
    raise SystemExit("FAIL: Gradle distribution checksum differs from the manifest.")
if "distributionSha256Sum=61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83" not in patch_applier:
    raise SystemExit("FAIL: isolated Gradle 9.6.1 all-distribution checksum is not enforced.")
patch_apply_pos = builder.index('sh "$REPO_ROOT/tools/media3/apply-patches.sh" "$SOURCE_ROOT"')
wrapper_check_pos = builder.index("distributionUrl=.*gradle-9")
agp_check_pos = builder.index('androidGradlePlugin = "9.1.1"')
if wrapper_check_pos < patch_apply_pos or agp_check_pos < patch_apply_pos:
    raise SystemExit("FAIL: the isolated Gradle/AGP/Kotlin pins must be validated after patch 0021 is applied.")
if "zipalign -c -P 16 -v 4" not in apk_verifier:
    raise SystemExit("FAIL: final APK verifier does not check 16 KiB ZIP alignment.")
if "llvm-readelf" not in apk_verifier or "PT_LOAD" not in apk_verifier:
    raise SystemExit("FAIL: final APK verifier does not inspect every packaged native ELF.")
for marker in ("checkedPcmBufferBytes", "checkedOutputCapacity", "outputWritePointer"):
    if marker not in output_buffer_header or marker not in output_buffer_test:
        raise SystemExit(f"FAIL: FFmpeg output-buffer regression coverage is missing: {marker}")
if "ffmpeg_output_buffer_test.cc" not in output_buffer_runner:
    raise SystemExit("FAIL: host regression runner does not compile the FFmpeg output-buffer test.")
for marker in ("PcmOutputFormat", "resolvePcmOutputFormat", "hasFixedOutputFormat"):
    if marker not in output_format_header:
        raise SystemExit(f"FAIL: fixed PCM output-format helper is missing: {marker}")
for marker in ("resolvePcmOutputFormat", "changed input format", "midstream layout change"):
    if marker not in output_buffer_test:
        raise SystemExit(f"FAIL: fixed PCM output-format regression case is missing: {marker}")
if "ffmpeg_output_format.h" not in manifest["ffmpeg"]["source_files"]:
    raise SystemExit("FAIL: manifest omits the fixed PCM output-format helper.")

if "trap cleanup EXIT" not in provenance_test or "trap 'exit 1' HUP INT TERM" not in provenance_test:
    raise SystemExit("FAIL: provenance test cleanup must run on EXIT and terminate on HUP/INT/TERM.")
if "trap 'rm -rf \"$TEMP_DIR\"' EXIT HUP INT TERM" in provenance_test:
    raise SystemExit("FAIL: provenance test must not continue after a handled termination signal.")

backports = manifest.get("source_backports", {})
if backports.get("target_media3_version") != "1.11.1" or backports.get("prerelease_artifacts_used") is not False:
    raise SystemExit("FAIL: source backports must remain source-only on Media3 1.11.1 stable.")
if len(backports.get("items", [])) != 10:
    raise SystemExit("FAIL: expected ten included source-only Media3 1.11.1 backports.")

# Every patch in the fail-closed manifest must be preflighted and applied.
if len(manifest["source_patch_files"]) != 30:
    raise SystemExit("FAIL: expected thirty reviewed source/build patch files.")
for patch_file in manifest["source_patch_files"]:
    if patch_file not in patch_applier:
        raise SystemExit(f"FAIL: patch applier omits manifest patch {patch_file}.")

expected_patch_refs = (
    '"$MP4_PATCH"', '"$EBML_PATCH"', '"$ZLIB_PATCH"', '"$TAIL_PATCH"',
    '"$NESTED_PATCH"', '"$DV_PATCH"', '"$HEVC_PATCH"', '"$DTS_PATCH"', '"$DTS_EOF_PATCH"', '"$DUPLICATE_TRACKS_PATCH"', '"$PRECACHE_COMPLETION_PATCH"', '"$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH"', '"$BIDI_UTILS_PATCH"', '"$HDMV_PATCH"', '"$BDAV_PATCH"', '"$FFMPEG_PATCH"',
    '"$AV1_PATCH"', '"$BUFFER_SEGMENT_PATCH"', '"$TRUEHD_CODEC_PATCH"',
    '"$ID3_SNIFF_PATCH"', '"$AAC_GAPLESS_PATCH"', '"$EMPTY_TRUN_PATCH"',
    '"$ADTS_MIDFRAME_PATCH"', '"$MATROSKA_LEGACY_PATCH"',
    '"$WRAPPER_CHECKSUM_PATCH"', '"$ENDED_LOADING_PATCH"', '"$AD_SEEK_ACK_PATCH"',
    '"$MP4_VIDEO_SCOPE_FIX_PATCH"', '"$MATROSKA_COLOR_SCOPE_FIX_PATCH"',
)
patch_loop_start = patch_applier.find("for patch_file in ")
patch_loop_end = patch_applier.find("; do", patch_loop_start)
if patch_loop_start < 0 or patch_loop_end < 0:
    raise SystemExit("FAIL: patch applier has no complete fail-closed patch loop.")
patch_loop = patch_applier[patch_loop_start:patch_loop_end]
for patch_ref in expected_patch_refs:
    if patch_ref not in patch_loop:
        raise SystemExit(f"FAIL: manifest patch is declared but not applied: {patch_ref}")

# Validate all patches against a temporary index in order before touching the
# source checkout. This protects the clean pinned checkout from a late patch
# failure and preserves dependencies between patches in the series.
preflight_index_init = patch_applier.find('GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" read-tree HEAD')
preflight_apply = patch_applier.find('GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" apply --cached "$patch_file"')
working_tree_apply = patch_applier.find('git -C "$SOURCE_ROOT" apply "$patch_file"')
if min(preflight_index_init, preflight_apply, working_tree_apply) < 0:
    raise SystemExit("FAIL: ordered alternate-index patch preflight is missing.")
if not (preflight_index_init < preflight_apply < working_tree_apply):
    raise SystemExit("FAIL: all ordered patches must preflight before source checkout mutation.")
second_patch_loop_start = patch_applier.find("for patch_file in ", patch_loop_end + 1)
second_patch_loop_end = patch_applier.find("; do", second_patch_loop_start)
if second_patch_loop_start < 0 or second_patch_loop_end < 0:
    raise SystemExit("FAIL: patch applier must have a separate application loop after preflight.")
apply_loop = patch_applier[second_patch_loop_start:second_patch_loop_end]
for patch_ref in expected_patch_refs:
    if patch_ref not in apply_loop:
        raise SystemExit(f"FAIL: preflighted manifest patch is missing from apply loop: {patch_ref}")
if 'HLS_FRAME_RATE_PATCH' in patch_applier:
    raise SystemExit("FAIL: HLS source patch must remain deferred until a custom HLS AAR is integrated.")
for legacy_marker in (
    'OLDER_V19_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v19-applied"',
    'OLDER_V18_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v18-applied"',
    'OLDER_V17_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v17-applied"',
):
    if legacy_marker not in patch_applier:
        raise SystemExit(f"FAIL: patch applier does not reject the prior marker: {legacy_marker}")
if 'rm -f "$PREFLIGHT_INDEX"' not in patch_applier:
    raise SystemExit("FAIL: temporary index must be removed before read-tree initialisation.")
if 'trap cleanup EXIT' not in patch_applier or "trap 'exit 1' HUP INT TERM" not in patch_applier:
    raise SystemExit("FAIL: patch preflight index cleanup must run on exit and signals.")

for marker in (
    'STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v24-applied"',
    'STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v33-applied"',
    'OLDER_V32_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v32-applied"',
    'OLDER_V31_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v31-applied"',
    'OLDER_V28_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v28-applied"',
    'LEGACY_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v26-applied"',
    'OLDER_V25_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v25-applied"',
    'OLDER_V24_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v24-applied"',
    'OLDER_V23_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v23-applied"',
    'OLDER_V22_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v22-applied"',
    'OLDER_V21_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v21-applied"',
    'OLDER_V19_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v19-applied"',
    'OLDER_V18_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v18-applied"',
    'OLDER_V17_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v17-applied"',
    'BUFFER_SEGMENT_PATCH="$PATCH_DIR/0014-art-large-object-buffer-segment.patch"',
    'TRUEHD_CODEC_PATCH="$PATCH_DIR/0015-truehd-mlpa-codec-string.patch"',
    'ID3_SNIFF_PATCH="$PATCH_DIR/0016-id3-sniff-peek-buffer-hardening.patch"',
    'AAC_GAPLESS_PATCH="$PATCH_DIR/0017-mp4-aac-gapless-padding.patch"',
    'EMPTY_TRUN_PATCH="$PATCH_DIR/0018-fmp4-empty-trun-guard.patch"',
    'ADTS_MIDFRAME_PATCH="$PATCH_DIR/0019-adts-midframe-synchronization.patch"',
    'MATROSKA_LEGACY_PATCH="$PATCH_DIR/0020-matroska-legacy-muxingapp-id.patch"',
    'WRAPPER_CHECKSUM_PATCH="$PATCH_DIR/0021-gradle-wrapper-checksum.patch"',
    'ENDED_LOADING_PATCH="$PATCH_DIR/0022-exoplayer-ended-loading-and-ad-seek-fixes.patch"',
    'AD_SEEK_ACK_PATCH="$PATCH_DIR/0023-exoplayer-ad-seek-ack-fix.patch"',
    'MP4_VIDEO_SCOPE_FIX_PATCH="$PATCH_DIR/0024-mp4-video-reference-track-scope-fix.patch"',
    'MATROSKA_COLOR_SCOPE_FIX_PATCH="$PATCH_DIR/0025-matroska-container-color-transfer-scope-fix.patch"',
    'DUPLICATE_TRACKS_PATCH="$PATCH_DIR/0027-matroska-skip-duplicate-tracks-after-replay.patch"',
    'PRECACHE_COMPLETION_PATCH="$PATCH_DIR/0028-precache-helper-completion-wait.patch"',
    'PRECACHE_HELPER_TEST_TARGET="$SOURCE_ROOT/libraries/exoplayer/src/test/java/androidx/media3/exoplayer/source/preload/PreCacheHelperTest.java"',
    'currentChapter == null',
    'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 4 * 1024 * 1024',
    'containerColorTransfer != Format.NO_VALUE, containerColorTransfer',
    'skipDuplicateTracks = true;',
    'if (skipDuplicateTracks && !isLevel1Element(id))',
    'return EbmlProcessor.ELEMENT_TYPE_UNKNOWN;',
    'tracks[trackIndex].track.type == C.TRACK_TYPE_VIDEO',
    'read_withStray0x80InInfo_skipsElement',
    'replaceMuxingAppWithLegacyElementId',
    'FIXED_HEADER_MASK = 0xFFFEFDC0',
    'private int findSyncOffset(ExtractorInput input, int startPosition)',
    'currentFixedHeader != fixedHeader',
    'synchronize(input);',
    'id3Peeker.peekId3Data(input, Id3Decoder.NO_FRAMES_PREDICATE',
    'copy_or_compare "$PATCH_DIR/AdtsExtractorNonParameterizedTest.java" "$ADTS_SYNC_TEST_TARGET"',
    'copy_or_compare_pinned_source()',
    'expected_blob="$(git -C "$SOURCE_ROOT" rev-parse "$EXPECTED_COMMIT:$relative_path" 2>/dev/null)"',
    'actual_blob="$(git -C "$SOURCE_ROOT" hash-object --no-filters "$target_file")"',
    'copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioDecoder.java" "$FFMPEG_DECODER_TARGET"',
    'copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioRenderer.java" "$FFMPEG_RENDERER_TARGET"',
    'copy_or_compare_pinned_source "$PATCH_DIR/ffmpeg_jni.cc" "$FFMPEG_JNI_TARGET"',
    'FFMPEG_OUTPUT_FORMAT_HEADER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h"',
    'copy_or_compare "$PATCH_DIR/ffmpeg_output_format.h" "$FFMPEG_OUTPUT_FORMAT_HEADER_TARGET"',
    'readTrunSampleCount(trun.data) > 0',
    'private static int readTrunSampleCount(ParsableByteArray trun)',
    'read_withFragmentContainingEmptyTrun_outputsSamplesOfOtherFragments',
    'read_withEmptyTrunBeforeNonEmptyTrunInSameFragment_outputsSamplesUnchanged',
    'boolean isLastAacSampleShortened =',
    'timestamps[timestamps.length - 1] + previousSampleDuration',
    'paddingTimeUnits = decodedDuration - duration;',
    'copy_or_compare "$PATCH_DIR/Mp4AacGaplessPaddingTest.java" "$AAC_GAPLESS_TEST_TARGET"',
    'ensureSpaceForPeek(min(length, SCRATCH_SPACE_SIZE))',
    'minorVersion < 0xFF',
    '(scratch.peekInt() & 0x80808080) == 0',
    'peekId3Data_withInvalidSynchSafeSize_returnsNull',
    'createExtractors_corruptId3PrefixInShortInput_rejectsAllExtractors',
    'copy_or_compare "$PATCH_DIR/BufferSegmentSizeTest.java" "$BUFFER_SEGMENT_TEST_TARGET"',
    'copy_or_compare "$PATCH_DIR/TrueHdCodecMimeTypeTest.java" "$TRUEHD_CODEC_TEST_TARGET"',
    'av_mallocz(paddedExtraDataSize)',
    'if (env->ExceptionCheck())',
    'char buffer[ERROR_STRING_BUFFER_LENGTH]',
    'if (!copyChannelLayout(&inputLayout, &cachedInputLayout))',
    'if (cacheOutputFormat && !copyChannelLayout(&outputLayout, &cachedOutputLayout))',
    'playbackInfo.playbackState != Player.STATE_IDLE',
    'playbackEndsWhileMediaPeriodIsLoading_isLoadingBecomesFalse',
):
    if marker not in patch_applier:
        raise SystemExit(f"FAIL: Media3 patch applier is missing common-layer backport safeguard: {marker}")


required_tasks = {artifact["build_task"] for artifact in manifest["artifacts"]}
for task in required_tasks:
    if task not in builder:
        raise SystemExit(f"FAIL: AAR builder omits required Gradle task {task}.")
if ":lib-decoder-ffmpeg:compileDebugAndroidTestJavaWithJavac" not in builder:
    raise SystemExit("FAIL: FFmpeg Android API contract test source must compile before AAR publication.")

# FFmpeg license assets must not silently overwrite divergent files in the pinned source tree.
license_guard = [
    'LICENSE_ASSET="$MODULE_PATH/assets/LICENSE-LGPL-2.1.txt"',
    'if [ -L "$LICENSE_ASSET" ]; then',
    'Refusing to overwrite a symlink at the FFmpeg LGPL license asset path',
    'elif [ -e "$LICENSE_ASSET" ]; then',
    '[ -f "$LICENSE_ASSET" ] || fail',
    'cmp -s "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET"',
    'Existing FFmpeg LGPL license asset differs from its pinned source',
    'cp "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET"',
]
positions = [ffmpeg_builder.find(token) for token in license_guard]
if any(position < 0 for position in positions) or positions != sorted(positions):
    raise SystemExit("FAIL: FFmpeg LGPL asset must be copied only when absent or byte-identical to the pinned source.")

for name, dependency in manifest["native_dependencies"].items():
    source_text = ffmpeg_builder if name == "ffmpeg" else prepare
    assignment = "FFMPEG_COMMIT" if name == "ffmpeg" else {
        "dav1d": "DAV1D_COMMIT",
        "cpu_features": "CPU_FEATURES_COMMIT",
        "mpeghdec": "MPEGH_COMMIT",
    }.get(name)
    if assignment is None:
        raise SystemExit(f"FAIL: no builder pin mapping exists for native dependency {name}.")
    match = re.search(rf'^{assignment}="([^"]+)"$', source_text, re.MULTILINE)
    pinned_commit = match.group(1) if match else None
    if pinned_commit != dependency["commit"]:
        raise SystemExit(
            f"FAIL: native dependency {name} builder pin {pinned_commit!r} "
            f"does not match manifest {dependency['commit']!r}."
        )

for required in ("build_dav1d.sh", "build-ffmpeg-9.1.sh", "libmpegh", "checkout --detach"):
    if required not in prepare and required not in builder and required not in ffmpeg_builder:
        raise SystemExit(f"FAIL: native build pipeline is missing required step: {required}")


if "OUTPUT_IN_PROGRESS" not in ffmpeg_builder or 'rm -f "$OUTPUT_IN_PROGRESS"' not in ffmpeg_builder:
    raise SystemExit("FAIL: FFmpeg native builder must distinguish an interrupted build from a completed four-ABI build.")
for marker in (
    'BUILD_HELPER_ADAPTER="$SCRIPT_DIR/prepare-ffmpeg-9.1-media3-build-script.sh"',
    'sh "$BUILD_HELPER_ADAPTER" "$UPSTREAM_BUILD_SCRIPT" "$PATCHED_BUILD_SCRIPT"',
    'bash "$PATCHED_BUILD_SCRIPT" "$MODULE_PATH" "$NDK_PATH" "$HOST_PLATFORM" "$MIN_SDK" $DECODERS',
    'bash -n "$PATCHED_BUILD_SCRIPT"',
    'media3_effective_ffmpeg_build_script_sha256',
    'media3_ffmpeg_build_helper_adapter_sha256',
    'ffmpeg_obsolete_postproc_option_removed=true',
):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg 9.1 helper adaptation/provenance is missing: {marker}")
if 'bash "$UPSTREAM_BUILD_SCRIPT"' in ffmpeg_builder:
    raise SystemExit("FAIL: FFmpeg native builder must never run the unadapted Media3 helper.")
for marker in (
    "POSTPROC_OPTION_COUNT=",
    "DISABLE_EVERYTHING_COUNT=",
    "sed '/^[[:space:]]*--disable-postproc[[:space:]]*$/d'",
    "Refusing to overwrite an existing FFmpeg helper output",
    "Adapted FFmpeg 9.1 helper lost the fail-closed --disable-everything option",
):
    if marker not in ffmpeg_helper_adapter:
        raise SystemExit(f"FAIL: FFmpeg 9.1 helper adapter is missing fail-closed safeguard: {marker}")
for marker in ("libavcodec_version_major=63", "libavutil_version_major=61", "libswresample_version_major=7"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg native build provenance omits ABI version: {marker}")

if "source-patch-provenance.txt" not in builder:
    raise SystemExit("FAIL: AAR builder does not archive source-patch provenance.")
for provenance_marker in (
    "ffmpeg_build_wrapper_sha256",
    "media3_upstream_ffmpeg_build_script_sha256",
    "media3_effective_ffmpeg_build_script_sha256",
    "media3_ffmpeg_build_helper_adapter_sha256",
    "ffmpeg_obsolete_postproc_option_removed=true",
):
    if provenance_marker not in builder:
        raise SystemExit(f"FAIL: AAR builder does not verify/report FFmpeg helper provenance: {provenance_marker}")
if "ffmpeg_source_patch_sha256." not in builder:
    raise SystemExit("FAIL: AAR provenance does not fingerprint the FFmpeg 9.1 patch applier and native source backports.")
if "libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h" not in builder:
    raise SystemExit("FAIL: AAR provenance omits the fixed PCM output-format helper overlay.")
for marker in ("ffmpeg_build_wrapper_sha256", "media3_upstream_ffmpeg_build_script_sha256", "media3_effective_ffmpeg_build_script_sha256", "media3_ffmpeg_build_helper_adapter_sha256", "ffmpeg_obsolete_postproc_option_removed=true", "ffmpeg_configure_script_sha256", "ndk_clang_version", "opus_silk_narrowband_patch_sha256"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg build provenance is missing: {marker}")
for marker in (
    'FFMPEG_BUILD_WRAPPER="$REPO_ROOT/tools/media3/build-ffmpeg-9.1.sh"',
    'FFMPEG_BUILD_HELPER_ADAPTER="$REPO_ROOT/tools/media3/prepare-ffmpeg-9.1-media3-build-script.sh"',
    "hashlib.sha256(media3_helper_path.read_bytes()).hexdigest()",
    "hashlib.sha256(wrapper_path.read_bytes()).hexdigest()",
    "hashlib.sha256(adapter_path.read_bytes()).hexdigest()",
    "media3_effective_ffmpeg_build_script_sha256=",
    "ffmpeg_obsolete_postproc_option_removed=true",
    "media3_helper_source = media3_helper_path.read_bytes()",
    "postproc_option_pattern",
    "hashlib.sha256(effective_helper).hexdigest()",
    "exactly one --disable-everything guard",
):
    if marker not in builder:
        raise SystemExit(f"FAIL: AAR builder does not independently verify FFmpeg helper provenance: {marker}")

if "composeApp/libs" in builder:
    raise SystemExit("FAIL: AAR builder must not replace the app's committed AARs.")
if "INVENTORY_SCRIPT" not in builder or "BASELINE_INVENTORY" not in builder:
    raise SystemExit("FAIL: AAR builder must compare generated ABIs with the committed AAR baseline.")
# FFmpeg's requested decoder list is not proof that the linked static archives
# actually contain the decoder implementations for every ABI.
for marker in (
    'LLVM_NM="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-nm"',
    '"$LLVM_NM" --defined-only "$AV_CODEC_ARCHIVE"',
    'ff_${decoder}_decoder',
    'FFmpeg decoder symbol is missing for',
):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg per-ABI decoder symbol audit is missing: {marker}")

if "llvm-readelf" not in builder or '"$LLVM_READELF" -h -lW "$native_file"' not in builder:
    raise SystemExit("FAIL: AAR builder must inspect the ELF machine type of every packaged native library.")
for marker in (
    '"$LLVM_READELF" -h -lW "$native_file"',
    '"armeabi-v7a": {"ARM"}',
    '"arm64-v8a": {"AArch64", "AArch64 (ILP32)"}',
    '"x86": {"Intel 80386"}',
    '"x86_64": {"Advanced Micro Devices X86-64"}',
    'has no native library for ABI',
):
    if marker not in builder:
        raise SystemExit(f"FAIL: AAR native ABI verification is missing: {marker}")
if "prepare-native-dependencies.sh" not in builder or "build-ffmpeg-9.1.sh" not in builder:
    raise SystemExit("FAIL: AAR builder must invoke the pinned AV1/MPEG-H and FFmpeg native preparation steps.")
if 'mv "$STAGING_ROOT" "$OUTPUT_ROOT"' not in builder:
    raise SystemExit("FAIL: AAR builder must publish its output directory atomically after verification.")
for report in ("media3-native-dependencies.txt", "media3-ffmpeg-native-build.txt", "native-build/"):
    if report not in builder:
        raise SystemExit(f"FAIL: final AAR artifact bundle omits native build provenance: {report}")
if 'validate-aar-provenance.py" "$STAGING_ROOT/build-result.json"' not in builder:
    raise SystemExit("FAIL: generated build-result manifest must be revalidated before publication.")

if "workflow_dispatch:" in workflow:
    raise SystemExit("FAIL: custom AAR qualification must not expose a manual dispatch trigger.")
if "android-actions/setup-android@v4" not in workflow:
    raise SystemExit("FAIL: workflow must use the current Android SDK setup action.")
if "SDK_ROOT=" not in workflow or "ANDROID_SDK_ROOT" not in workflow or "ANDROID_HOME" not in workflow:
    raise SystemExit("FAIL: workflow must resolve the Android SDK root from the runner or setup action.")
if "cmake;" not in workflow or "/cmake/" not in workflow or "/bin" not in workflow:
    raise SystemExit("FAIL: installed Android CMake package must be added to PATH.")
if "meson==1.6.1" not in workflow or "ninja==1.11.1" not in workflow:
    raise SystemExit("FAIL: workflow must install the pinned Meson and Ninja versions.")
if "python -m pip install" not in workflow or "--user" not in workflow:
    raise SystemExit("FAIL: workflow must install Meson and Ninja into the user Python environment.")

nasm_step = workflow.split("  build-custom-media3-aars:", 1)[1].split("Install pinned NASM 2.16.03", 1)[1].split("Set up Gradle with PR-safe cache policy", 1)[0]
if "sudo apt-get update" in nasm_step or "sudo apt-get install" in nasm_step:
    raise SystemExit("FAIL: NASM setup must not run a global APT update/install that can be blocked by unrelated third-party repositories.")
for marker in (
    "for tool in cc gcc g++ make perl curl xz tar sha256sum; do",
    'command -v "$tool"',
    "https://www.nasm.us/pub/nasm/releasebuilds/2.16.03/nasm-2.16.03.tar.xz",
    "1412a1c760bbd05db026b6c0d1657affd6631cd0a63cddb6f73cc6d4aa616148",
    "sha256sum --check --status",
):
    if marker not in nasm_step:
        raise SystemExit(f"FAIL: NASM setup is missing a pinned, runner-provided prerequisite or archive-integrity check: {marker}")
if not re.search(r"(?m)^  pull_request:$", workflow):
    raise SystemExit("FAIL: custom AAR workflow must qualify native builds on pull requests.")
if re.search(r"(?m)^  schedule:", workflow):
    raise SystemExit("FAIL: expensive native AAR workflow must not run on a schedule.")
if not re.search(r"(?m)^  push:\s*\n    branches:\s*\n      - main-build-testing\s*$", workflow):
    raise SystemExit("FAIL: custom AAR workflow push trigger must be restricted to main-build-testing.")
if not re.search(r"(?m)^permissions:\s*\n  contents: read\s*$", workflow):
    raise SystemExit("FAIL: custom AAR workflow must default to read-only repository permissions.")
build_job = workflow.split("  build-custom-media3-aars:", 1)[1]

# Fail the PR before downloading Android SDK/NDK packages, installing native
# toolchains or compiling NASM. These are source-only/static checks and need
# only the checked-out repository, the pinned Python and standard shell tools.
native_contract = build_job.find("Validate migration source and build contracts")
native_android_sdk = build_job.find("Set up Android SDK")
native_android_ndk = build_job.find("Install pinned Android SDK and NDK packages")
native_meson_ninja = build_job.find("Install pinned Meson and Ninja")
native_nasm = build_job.find("Install pinned NASM 2.16.03")
native_gradle = build_job.find("Set up Gradle with PR-safe cache policy")
native_toolchain_verify = build_job.find("Verify the isolated Media3 build toolchain")
native_aar_build = build_job.find("Build and verify the seven-AAR family")
native_expensive_steps = (
    native_android_sdk,
    native_android_ndk,
    native_meson_ninja,
    native_nasm,
    native_gradle,
    native_toolchain_verify,
    native_aar_build,
)
if native_contract < 0 or any(position < 0 for position in native_expensive_steps):
    raise SystemExit("FAIL: native AAR workflow is missing the early static migration gate or a required downstream step.")
if any(native_contract > position for position in native_expensive_steps):
    raise SystemExit("FAIL: native AAR migration contracts must pass before Android SDK/NDK setup, native toolchain installation or AAR compilation.")

source_contract = source_test_workflow.find("Validate migration source contracts")
source_android_sdk = source_test_workflow.find("Set up Android SDK")
source_gradle = source_test_workflow.find("Set up Gradle with read-only cache")
source_mirror = source_test_workflow.find("Install Maven Central mirror init script")
source_test_run = source_test_workflow.find("Run common, extractor, UI and ExoPlayer host tests")
source_expensive_steps = (source_android_sdk, source_gradle, source_mirror, source_test_run)
if source_contract < 0 or any(position < 0 for position in source_expensive_steps):
    raise SystemExit("FAIL: source-test workflow is missing its early migration gate or a required downstream step.")
if any(source_contract > position for position in source_expensive_steps):
    raise SystemExit("FAIL: source migration contracts must pass before Android SDK setup, Gradle cache setup, Maven routing or source-test execution.")

# The native AAR job also runs Media3 API-36 Robolectric tests and must use Java 21.
if "java-version: '21'" not in build_job or "Set up Java 21" not in build_job:
    raise SystemExit("FAIL: native Media3 AAR tests must run on Java 21 for Robolectric SDK 36.")
if "java-version: '17'" in build_job:
    raise SystemExit("FAIL: native Media3 AAR workflow must not run Robolectric SDK 36 tests on Java 17.")
if 'EXPECTED_JAVA_MAJOR="21"' not in builder or manifest.get("toolchain", {}).get("java") != "21":
    raise SystemExit("FAIL: Media3 native builder and provenance manifest must both pin Java 21.")
if re.search(r"(?m)^concurrency:$", workflow):
    raise SystemExit("FAIL: workflow-wide concurrency must not hold the native build slot while host tests run.")
if "group: media3-1.11.1-custom-aar-build-${{ github.event.pull_request.number || github.ref }}" not in build_job or "cancel-in-progress: true" not in build_job:
    raise SystemExit("FAIL: native AAR concurrency must be scoped to the build job and superseded by newer PR heads.")
if "publish-verified-aar-family:" in workflow or "contents: write" in workflow or "git push" in workflow:
    raise SystemExit("FAIL: native AAR qualification must remain read-only and must never publish generated binaries.")
if "actions/upload-artifact" not in workflow or "media3-1.11.1-custom-aar-family" not in workflow:
    raise SystemExit("FAIL: verified AAR family and provenance must be retained as a workflow artifact.")
if "media3-1.11.1-upgrade-apk-validation" not in workflow:
    raise SystemExit("FAIL: the rebuilt AAR family must be consumed by the Full and Play Store APK validation step.")
for required_path in (
    ".github/workflows/android-host-regression.yml",
    "settings.gradle.kts",
    "tools/media3/prepare-patched-ui-for-app-build.sh",
    "tools/media3/repository/**",
    "tools/media3/apply-patches.sh",
    "tools/media3/build-aar-family.sh",
    "tools/media3/build-ffmpeg-9.1.sh",
    "tools/media3/prepare-ffmpeg-9.1-media3-build-script.sh",
    "tools/media3/apply-ffmpeg-9.1-patches.sh",
    "tools/media3/prepare-native-dependencies.sh",
    "tools/media3/verify-apk-16k.sh",
    "tools/media3/manifest/**",
    "tools/media3/patches/**",
    "!tools/media3/patches/**/*.md",
):
    if required_path not in workflow:
        raise SystemExit(f"FAIL: custom AAR workflow push trigger is missing its path filter: {required_path}")
for excluded_path in ("scripts/media3/**", "scripts/tests/test-media3-*", "tools/media3/tests/**"):
    if excluded_path in workflow:
        raise SystemExit(f"FAIL: validation-only input must not trigger the expensive native AAR rebuild: {excluded_path}")
trigger_paths = workflow.split("paths:", 1)[1].split("permissions:", 1)[0]
if "tools/media3/generated-aars/" in trigger_paths:
    raise SystemExit("FAIL: generated AAR staging commits must not retrigger the custom source build.")
if "tools/media3/generated-aars/" in workflow or 'app_libs="$GITHUB_WORKSPACE/composeApp/libs"' not in workflow:
    raise SystemExit("FAIL: verified decoder AARs must be copied only into the isolated app dependency directory after build verification.")
if "composeApp/libs/" in trigger_paths:
    raise SystemExit("FAIL: generated decoder AAR commits must not retrigger native AAR builds.")
if 'case "$NINJA_VERSION" in' not in builder or 'PIP_NINJA_VERSION=' not in builder:
    raise SystemExit("FAIL: AAR builder must validate the pinned Ninja package version while allowing Kitware binary suffixes.")
if 'case "$NINJA_VERSION" in' not in prepare or 'PIP_NINJA_VERSION=' not in prepare:
    raise SystemExit("FAIL: native dependency preparation must allow the pinned Kitware Ninja suffix and verify the exact pip package version.")
if "actions/upload-artifact" not in workflow:
    raise SystemExit("FAIL: native qualification must retain the staged AAR family as an artifact.")

if "pull_request:" not in source_test_workflow or "workflow_dispatch:" in source_test_workflow:
    raise SystemExit("FAIL: source-patch qualification must run from scoped PR validation, without manual dispatch.")

# Robolectric SDK 36 requires Java 21; keep the source-test workflow toolchain aligned.
if "java-version: '21'" not in source_test_workflow or "Set up Java 21" not in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests must run on Java 21.")
if "java-version: '17'" in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests cannot run on Java 17.")
if not re.search(r"^\s*branches:\s*\[main-build-testing(?:\s*,|\s*\])", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must target main-build-testing.")
if re.search(r"^\s*(push|schedule):", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch qualification must not run as a push/scheduled AAR publisher.")
if not re.search(r"^permissions:\s*\n\s*contents:\s*read\s*$", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must remain read-only.")

# Maven Central can rate-limit shared GitHub-hosted runner egress. Route
# central artifacts through the Google-hosted Central mirror first, preserve
# Maven Central as a last-resort freshness fallback, and keep Plugin Portal
# marker resolution intact. Never paper over repository failures with retries.
for marker in (
    "https://maven-central.storage-download.googleapis.com/maven2/",
    "https://repo.maven.apache.org/maven2/",
    "beforeSettings {",
    "settingsEvaluated {",
    "pluginManagement.repositories",
    "dependencyResolutionManagement.repositories",
    "gradlePluginPortal()",
    "project.tasks.withType(org.gradle.api.tasks.testing.Test).configureEach",
    "robolectric.dependency.repo.url",
    "robolectric.dependency.repo.id",
    "mavenCentralGoogleMirror",
):
    if marker not in maven_mirror_init:
        raise SystemExit(f"FAIL: Maven Central mirror init script is missing required behavior: {marker}")
if "clear()" in maven_mirror_init or "sleep(" in maven_mirror_init or "retry" in maven_mirror_init.lower():
    raise SystemExit("FAIL: Maven Central mirror must preserve repositories and must not retry rate-limited requests.")
mirror_install = source_test_workflow.find("Install Maven Central mirror init script")
gradle_setup = source_test_workflow.find("Set up Gradle with read-only cache")
host_tests = source_test_workflow.find("Run common, extractor, UI and ExoPlayer host tests")
if min(mirror_install, gradle_setup, host_tests) < 0 or not (gradle_setup < mirror_install < host_tests):
    raise SystemExit("FAIL: Maven Central mirror init script must be installed after Gradle setup and before host tests.")
if "GRADLE_USER_HOME" not in source_test_workflow or "init.d" not in source_test_workflow or ".github/gradle/maven-central-mirror.init.gradle" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must install the reviewed Maven mirror init script into Gradle user home.")
aar_mirror_install = workflow.find("Install Maven Central mirror init script")
aar_build = workflow.find("Build and verify the seven-AAR family")
if min(aar_mirror_install, aar_build) < 0 or aar_mirror_install > aar_build:
    raise SystemExit("FAIL: trusted AAR workflow must install the Maven mirror before running Gradle.")
if "GRADLE_USER_HOME" not in workflow or "init.d" not in workflow or ".github/gradle/maven-central-mirror.init.gradle" not in workflow:
    raise SystemExit("FAIL: trusted AAR workflow must install the same reviewed Maven mirror init script.")
if chr(92) + chr(36) + "{" in workflow or chr(92) + chr(36) + "{" in source_test_workflow:
    raise SystemExit("FAIL: workflow shell expressions must not be escaped literally.")
if ":lib-extractor:test" not in source_test_workflow or "apply-patches.sh" not in source_test_workflow:
    raise SystemExit("FAIL: source-patch test workflow must apply patches and run extractor host tests.")

# Gradle's pinned Media3 checkout redirects module outputs to buildout/ and
# Android library unit tests use the DebugUnitTest report variant. Keep both
# machine-readable XML and human-readable HTML for every requested module.
for report_path in (
    "media3-source/libraries/*/buildout/reports/tests/testDebugUnitTest/",
    "media3-source/libraries/*/buildout/test-results/testDebugUnitTest/",
):
    if report_path not in source_test_workflow:
        raise SystemExit(f"FAIL: source-test workflow does not archive actual Gradle report output: {report_path}")
if "if: always() && needs.plan.result == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: source-test report collection must run after test failures.")
if "if-no-files-found: warn" not in source_test_workflow:
    raise SystemExit("FAIL: report upload must not mask an earlier source/Gradle failure when no reports exist.")
report_verify = source_test_workflow.find("Verify host test reports after successful Gradle run")
report_upload = source_test_workflow.find("Upload host test reports")
if report_verify < 0 or report_upload < 0 or report_verify > report_upload:
    raise SystemExit("FAIL: successful Gradle host tests must verify reports before artifact upload.")
if "id: host_tests" not in source_test_workflow or "steps.host_tests.outcome == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: report existence must be required only after the Gradle test command succeeds.")
if "find media3-source/libraries -path" not in source_test_workflow:
    raise SystemExit("FAIL: successful host tests must verify that XML JUnit reports were actually generated.")
if "summarize-media3-junit.py --self-test" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must self-test its JUnit diagnostics parser.")
if "summarize-media3-junit.py" not in source_test_workflow.split("Upload host test reports", 1)[1]:
    raise SystemExit("FAIL: source-test workflow must summarize retained JUnit reports after artifact upload.")
if "summarize-media3-junit.py --allow-empty" not in source_test_workflow:
    raise SystemExit("FAIL: JUnit summary must tolerate missing reports when earlier validation prevented Gradle tests from running.")
if "cmake;" in source_test_workflow or "ndk;" in source_test_workflow:
    raise SystemExit("FAIL: source-only workflow must not install native build toolchains.")
if re.search(
    r"^\s*(?:bash|sh)\s+(?!-n\b)tools/media3/(?:build-aar-family|build-ffmpeg-9\.1)\.sh(?:\s|$)",
    source_test_workflow,
    re.MULTILINE,
):
    raise SystemExit("FAIL: source-patch test workflow must not execute native AAR builder scripts.")


# The upstream Media3 dav1d helper deletes nativelib before compiling. Keep an
# external ownership marker so a failed/interrupted partial build is recoverable.
progress_markers = (
    'DAV1D_IN_PROGRESS_MARKER="$AV1_JNI/.nuvio-media3-dav1d-build-in-progress"',
    'if [ -L "$DAV1D_OUTPUT" ]; then',
    'Refusing to overwrite unowned AV1 nativelib outputs.',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_IN_PROGRESS_MARKER"',
    'bash "$AV1_JNI/build_dav1d.sh"',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_MARKER"',
    'rm -f "$DAV1D_IN_PROGRESS_MARKER"',
)
progress_positions = [prepare.find(token) for token in progress_markers[:-1]] + [prepare.rfind(progress_markers[-1])]
if any(position < 0 for position in progress_positions) or progress_positions != sorted(progress_positions):
    raise SystemExit("FAIL: AV1 native build must safely own partial outputs and clear its recovery marker only after all ABI checks.")
if 'if [ -L "$DAV1D_IN_PROGRESS_MARKER" ]; then' not in prepare or '[ -f "$DAV1D_IN_PROGRESS_MARKER" ]' not in prepare:
    raise SystemExit("FAIL: AV1 in-progress marker must be a regular, non-symlink file.")
if '[ "$(cat "$DAV1D_IN_PROGRESS_MARKER")" = "$DAV1D_COMMIT" ]' not in prepare:
    raise SystemExit("FAIL: AV1 recovery marker must match the exact pinned dav1d commit.")
if 'for abi in armeabi-v7a arm64-v8a x86 x86_64; do' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must cover every required ABI.")
if '[ -s "$DAV1D_OUTPUT/$abi/libdav1d.a" ]' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must verify a nonempty libdav1d.a for each ABI.")

print("PASS: seven-module source pins, native dependency pins, baseline ABI preservation, atomic output and read-only artifact-only workflows.")
PY

python3 - "$MANIFEST" "$PATCH_APPLIER" "$MP4_PREFETCH_PATCH_TEST" "$MP4_PREFETCH_PATCH_README" <<'PY'
import json
import pathlib
import sys

manifest = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
applier = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
prefetch_test = pathlib.Path(sys.argv[3]).read_text(encoding="utf-8")
patch_readme = pathlib.Path(sys.argv[4]).read_text(encoding="utf-8")
patches = manifest.get("source_patch_files", [])
expected_patches = {
    "0029-image-playback-not-ending-timeout.patch",
    "0030-media3-bidi-utils-rtl-locale-span-preservation.patch",
    "0031-exoplayer-progressive-retry-position.patch",
}

if len(patches) != 30 or len(patches) != len(set(patches)) or not expected_patches.issubset(patches):
    raise SystemExit("FAIL: Media3 source patch manifest must contain the exact unique 30-patch inventory, including both new test and RTL fixes.")
if "len(patches) != len(set(patches))" not in prefetch_test or "len(patches) != 26" in prefetch_test:
    raise SystemExit("FAIL: MP4/Media3 source-patch test must validate uniqueness dynamically from the manifest, not carry a stale patch count.")
for marker in (
    'PRECACHE_COMPLETION_PATCH="$PATCH_DIR/0028-precache-helper-completion-wait.patch"',
    "preCacheAgainWithSameTimeRange_afterDownloadCompleted_startNewPreCacheRequest()",
    ".onPreCacheCompleted(any());",
    "runMainLooperUntil(() -> preCacheTerminated.get());",
    "assertThat(createMediaSourceLatch.await(TIMEOUT_MS, MILLISECONDS)).isTrue();",
    "PRECACHE_COMPLETION_PATCH",
    "IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH",
    "BIDI_UTILS_PATCH",
    "DUPLICATE_TRACKS_PATCH PRECACHE_COMPLETION_PATCH IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH BIDI_UTILS_PATCH PROGRESSIVE_RETRY_PATCH HDMV_PATCH",
    'BUILD_FFMPEG="$REPO_DIR/tools/media3/build-ffmpeg-9.1.sh"',
    "6a99270c64693cc15df80e2fc8ce6b1628a954b5",
):
    if marker not in prefetch_test:
        raise SystemExit(f"FAIL: MP4/Media3 source-patch test omits required PreCacheHelper/test/RTL contract: {marker}")
for marker in (
    "nuvio-media3-1.11.1-patches-v33-applied",
    'OLDER_V32_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v32-applied"',
    'OLDER_V31_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v31-applied"',
    '"$DTS_EOF_PATCH" "$DUPLICATE_TRACKS_PATCH" "$PRECACHE_COMPLETION_PATCH" "$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH" "$BIDI_UTILS_PATCH" "$PROGRESSIVE_RETRY_PATCH"; do',
):
    if marker not in applier:
        raise SystemExit(f"FAIL: source patch applier is missing its ordered v33/v32/v31 patch contract: {marker}")
for marker in (
    'STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v33-applied"',
    'OLDER_V32_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v32-applied"',
    'OLDER_V31_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v31-applied"',
    'PRECACHE_COMPLETION_PATCH="$PATCH_DIR/0028-precache-helper-completion-wait.patch"',
    'IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH="$PATCH_DIR/0029-image-playback-not-ending-timeout.patch"',
    'BIDI_UTILS_PATCH="$PATCH_DIR/0030-media3-bidi-utils-rtl-locale-span-preservation.patch"',
    'PROGRESSIVE_RETRY_PATCH="$PATCH_DIR/0031-exoplayer-progressive-retry-position.patch"',
):
    if marker not in applier:
        raise SystemExit(f"FAIL: source patch applier is missing its v33 inventory guard: {marker}")
if "build-ffmpeg-6.1.sh" in prefetch_test:
    raise SystemExit("FAIL: Media3 1.11.1 source-patch tests must not validate the superseded FFmpeg 6.1 builder.")
if "preflights all 30 ordered source/build patches" not in patch_readme:
    raise SystemExit("FAIL: Media3 patch README must describe the current 30-patch series.")
if "active seven-AAR qualification pipeline builds FFmpeg 9.1" not in patch_readme:
    raise SystemExit("FAIL: Media3 patch README still omits the active FFmpeg 9.1 native build.")
if "6a99270c64693cc15df80e2fc8ce6b1628a954b5" not in patch_readme:
    raise SystemExit("FAIL: Media3 patch README must pin the current FFmpeg 9.1 source commit.")
if "FFmpeg 6.1.7" in patch_readme or "64f08760e20e4b48b5278f1cc1f8829f3c198f5c" in patch_readme:
    raise SystemExit("FAIL: Media3 patch README contains superseded FFmpeg 6.1 release provenance.")
if "sh tools/media3/build-aar-family.sh /path/to/patched/moneytoo-media-checkout" not in patch_readme:
    raise SystemExit("FAIL: Media3 patch README must direct native qualification through the seven-AAR FFmpeg 9.1 orchestrator.")
print("PASS: MP4 source-patch contract follows the 30-patch manifest, explicit BidiUtils RTL/span backport, PreCacheHelper completion synchronization, test-only image watchdog override, v33/v32/v31 state transition and FFmpeg 9.1 documentation.")
PY

printf 'PASS: Media3 1.11.1 build-pipeline static contract. No Gradle task or native build was run.\n'