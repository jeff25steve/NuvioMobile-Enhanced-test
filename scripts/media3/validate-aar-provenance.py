#!/usr/bin/env python3
"""Fail-closed validator for the Media3 1.11.1 custom-AAR build manifest."""

from __future__ import annotations

import hashlib
import json
import re
import sys
from pathlib import Path
from typing import Any

SHA1 = re.compile(r"^[0-9a-f]{40}$")
SHA256 = re.compile(r"^[0-9a-f]{64}$")
EXPECTED_ARTIFACTS = {
    "lib-common-release.aar": (":lib-common", ":lib-common:bundleReleaseAar"),
    "lib-extractor-release.aar": (":lib-extractor", ":lib-extractor:bundleReleaseAar"),
    "lib-exoplayer-release.aar": (":lib-exoplayer", ":lib-exoplayer:bundleReleaseAar"),
    "lib-ui-release.aar": (":lib-ui", ":lib-ui:bundleReleaseAar"),
    "lib-decoder-av1-release.aar": (":lib-decoder-av1", ":lib-decoder-av1:bundleReleaseAar"),
    "lib-decoder-ffmpeg-release.aar": (":lib-decoder-ffmpeg", ":lib-decoder-ffmpeg:bundleReleaseAar"),
    "lib-decoder-mpegh-release.aar": (":lib-decoder-mpegh", ":lib-decoder-mpegh:bundleReleaseAar"),
}
REQUIRED_FFMPEG_APIS = {
    "setAudioOutputChannels(layoutName, channelCount)",
    "setDownmixNormalizationEnabled(enabled)",
    "setCenterMixLevelDb(db)",
    "isCenterMixActive()",
    "isAudioPathActive()",
}
REQUIRED_DECODERS = {
    "vorbis", "opus", "flac", "alac", "pcm_mulaw", "pcm_alaw", "mp3",
    "amrnb", "amrwb", "aac", "ac3", "eac3", "dca", "mlp", "truehd",
}
EXPECTED_SOURCE_PATCH_FILES = {
    "0001-mp4-out-of-band-text-prefetch.patch",
    "0002-ebml-reader-unknown-element-reset.patch",
    "0003-matroska-zlib-content-compression.patch",
    "0004-matroska-truncated-tail-recovery.patch",
    "0005-matroska-nested-seekhead.patch",
    "0006-matroska-stale-dolby-vision-config.patch",
    "0007-matroska-hevc-hlg-sei-detection.patch",
    "0026-matroska-dts-empty-stream-finalization.patch",
    "0027-matroska-skip-duplicate-tracks-after-replay.patch",
    "0028-precache-helper-completion-wait.patch",
    "0029-image-playback-not-ending-timeout.patch",
    "0030-media3-bidi-utils-rtl-locale-span-preservation.patch",
    "0031-exoplayer-progressive-retry-position.patch",
    "0009-dts-uhd-detection-bounded-header-peek.patch",
    "0010-hdmv-pgs-truehd-streams.patch",
    "0011-bdav-m2ts-192-byte-packet-stride.patch",
    "0012-ffmpeg-16k-page-alignment.patch",
    "0013-av1-16k-page-alignment.patch",
    "0014-art-large-object-buffer-segment.patch",
    "0015-truehd-mlpa-codec-string.patch",
    "0016-id3-sniff-peek-buffer-hardening.patch",
    "0017-mp4-aac-gapless-padding.patch",
    "0018-fmp4-empty-trun-guard.patch",
    "0019-adts-midframe-synchronization.patch",
    "0020-matroska-legacy-muxingapp-id.patch",
    "0021-gradle-wrapper-checksum.patch",
    "0022-exoplayer-ended-loading-and-ad-seek-fixes.patch",
    "0023-exoplayer-ad-seek-ack-fix.patch",
    "0024-mp4-video-reference-track-scope-fix.patch",
    "0025-matroska-container-color-transfer-scope-fix.patch",
}


class ManifestError(ValueError):
    pass


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ManifestError(message)


def require_sha(value: Any, pattern: re.Pattern[str], label: str) -> None:
    require(isinstance(value, str) and pattern.fullmatch(value) is not None,
            f"{label} must be a full lowercase hexadecimal digest")


def validate(path: Path) -> None:
    try:
        manifest = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise ManifestError(f"cannot read valid JSON manifest: {error}") from error

    require(isinstance(manifest, dict), "manifest root must be an object")
    require(manifest.get("schema_version") == 1, "unsupported schema_version")
    require(manifest.get("media3_version") == "1.11.1", "target must be Media3 1.11.1 stable")

    source = manifest.get("source")
    require(isinstance(source, dict), "source section is missing")
    require(source.get("repository") == "https://github.com/moneytoo/media.git",
            "source repository must be the reviewed moneytoo/media fork")
    require(source.get("ref_type") == "branch" and source.get("ref_name") == "1.11.1",
            "source must identify the custom 1.11.1 branch, not the upstream tag")
    require_sha(source.get("commit"), SHA1, "source.commit")
    require_sha(source.get("official_tag_commit"), SHA1, "source.official_tag_commit")
    require(source["commit"] != source["official_tag_commit"],
            "custom branch commit must differ from the official upstream tag")
    require(source.get("branch_tag_name_collision") is True,
            "branch/tag name collision must be explicitly acknowledged")
    require(source["commit"] in str(source.get("checkout_command", "")),
            "checkout command must pin the exact source commit")

    custom_source_commits = source.get("custom_patch_commits")
    require(isinstance(custom_source_commits, list) and len(custom_source_commits) == 8,
            "expected the eight custom source commits on the 1.11.1 fork branch")
    require(len(set(custom_source_commits)) == len(custom_source_commits),
            "custom source patch commits must be unique")
    for index, commit in enumerate(custom_source_commits):
        require_sha(commit, SHA1, f"source.custom_patch_commits[{index}]")

    toolchain = manifest.get("toolchain")
    require(isinstance(toolchain, dict), "toolchain section is missing")
    expected_toolchain = {
        "java": "21",
        "gradle": "9.6.1",
        "android_gradle_plugin": "9.1.1",
        "kotlin": "2.5.0",
        "compile_sdk": "36",
        "media3_min_sdk": "23",
        "app_min_sdk": "24",
        "android_ndk": "29.0.14206865",
        "cmake": "3.31.6",
        "meson": "1.6.1",
        "ninja": "1.11.1",
        "nasm": "2.16.03",
        "python": "3.12.8",
    }
    for key, expected in expected_toolchain.items():
        require(str(toolchain.get(key)) == expected,
                f"toolchain.{key} must be pinned to {expected}")

    wrapper_integrity = manifest.get("source_wrapper_integrity")
    require(isinstance(wrapper_integrity, dict),
            "source_wrapper_integrity section is missing")
    require(wrapper_integrity.get("patch") == "0021-gradle-wrapper-checksum.patch"
            and wrapper_integrity.get("baseline_source_commit") == source["commit"]
            and wrapper_integrity.get("gradle") == toolchain["gradle"],
            "Gradle wrapper integrity patch does not match the pinned source baseline")
    require_sha(wrapper_integrity.get("gradle_distribution_sha256"), SHA256,
                "source_wrapper_integrity.gradle_distribution_sha256")
    require(wrapper_integrity.get("gradle_distribution_sha256")
            == "61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83",
            "Gradle 9.6.1 all-distribution checksum differs from the official release checksum")
    require_sha(wrapper_integrity.get("gradle_wrapper_jar_git_blob_sha1"), SHA1,
                "source_wrapper_integrity.gradle_wrapper_jar_git_blob_sha1")
    require(wrapper_integrity.get("gradle_wrapper_jar_git_blob_sha1")
            == "41d9927a4d4fb3f96a785543079b8df6723c946b",
            "Gradle wrapper JAR blob must match the pinned Media3 source commit")

    native = manifest.get("native_dependencies")
    require(isinstance(native, dict), "native_dependencies section is missing")
    expected_native = {
        "dav1d": ("6c7bee685677fd997a431302be4fea8ea4017606", "1.5.5"),
        "cpu_features": ("81d13c49649f0714dd41fb56bb246398b6584085", "v0.11.0"),
        "mpeghdec": ("335a2587fed4d769f8a21ae8816afd0aaa226b4f", "r3.0.2"),
    }
    for name, (expected_commit, expected_ref) in expected_native.items():
        dependency = native.get(name)
        require(isinstance(dependency, dict), f"native dependency {name} is missing")
        require_sha(dependency.get("commit"), SHA1, f"native_dependencies.{name}.commit")
        require(dependency["commit"] == expected_commit,
                f"native_dependencies.{name}.commit does not match the reviewed pin")
        require(dependency.get("ref") == expected_ref,
                f"native_dependencies.{name}.ref must be {expected_ref}")
    require(native["dav1d"].get("license_source") == "COPYING"
            and native["dav1d"].get("license_asset") == "assets/LICENSE-DAV1D.txt",
            "dav1d BSD license must be packaged in the AV1 AAR")
    require(native["cpu_features"].get("license_source") == "LICENSE"
            and native["cpu_features"].get("license_asset") == "assets/LICENSE-CPU_FEATURES.txt",
            "cpu_features Apache license must be packaged in the AV1 AAR")

    mpeghdec = native["mpeghdec"]
    require(mpeghdec.get("license_source") == "LICENSE.txt",
            "Fraunhofer MPEG-H source license file must be identified")
    require(mpeghdec.get("license_asset") == "assets/LICENSE-FRAUNHOFER-MPEGH.txt",
            "Fraunhofer MPEG-H binary redistribution license must be packaged in the AAR")
    require(mpeghdec.get("patent_notice_required") is True,
            "Fraunhofer MPEG-H patent-license limitation must be disclosed")

    ffmpeg = manifest.get("ffmpeg")
    require(isinstance(ffmpeg, dict), "ffmpeg section is missing")
    native_ffmpeg = native.get("ffmpeg")
    require(isinstance(native_ffmpeg, dict), "native dependency ffmpeg is missing")
    require_sha(native_ffmpeg.get("commit"), SHA1, "native_dependencies.ffmpeg.commit")
    require(native_ffmpeg.get("ref") == "release/9.1",
            "native_dependencies.ffmpeg.ref must be release/9.1")
    require(native_ffmpeg.get("commit") == "6a99270c64693cc15df80e2fc8ce6b1628a954b5",
            "FFmpeg must be pinned to the reviewed immutable release/9.1 snapshot")
    require(native_ffmpeg.get("status") == "pinned_release_branch_snapshot",
            "FFmpeg pin must identify the immutable 9.1 release-branch snapshot")

    ffmpeg_native_build = ffmpeg.get("native_build")
    require(isinstance(ffmpeg_native_build, dict), "ffmpeg.native_build section is missing")
    require_sha(ffmpeg_native_build.get("source_commit"), SHA1,
                "ffmpeg.native_build.source_commit")
    require(native_ffmpeg["commit"] == ffmpeg_native_build["source_commit"],
            "FFmpeg dependency pin and native build source commit must match")
    ffmpeg_version = native_ffmpeg.get("version")
    require(ffmpeg_version == "9.1",
            "FFmpeg candidate must be the pinned stable 9.1 release")
    require(ffmpeg_native_build.get("source_release_file") == ffmpeg_version,
            "FFmpeg release file and dependency version must match")
    require(ffmpeg_native_build.get("ndk_version") == toolchain["android_ndk"],
            "FFmpeg native build NDK must match the pinned toolchain")
    require(ffmpeg_native_build.get("cmake_version") == toolchain["cmake"],
            "FFmpeg native build CMake must match the pinned toolchain")
    require(ffmpeg_native_build.get("min_sdk") == 24,
            "FFmpeg native build must retain the app's API 24 minimum")
    expected_abis = {"armeabi-v7a", "arm64-v8a", "x86", "x86_64"}
    require(set(ffmpeg_native_build.get("abis", [])) == expected_abis,
            "FFmpeg native build must include all four supported Android ABIs")
    require(set(ffmpeg_native_build.get("static_libraries", []))
            == {"avcodec", "avutil", "swresample"},
            "FFmpeg native build must produce avcodec, avutil and swresample")
    require(set(ffmpeg_native_build.get("enabled_decoders", [])) == REQUIRED_DECODERS,
            "FFmpeg native build decoder set must match the reviewed decoder contract")
    require(ffmpeg_native_build.get("jni_elf_max_page_size") == 16384,
            "FFmpeg JNI must be linked with 16 KiB maximum page-size alignment")
    require(ffmpeg_native_build.get("build_script") == "tools/media3/build-ffmpeg-9.1.sh",
            "FFmpeg native build script path must identify the pinned 9.1 builder")
    require(ffmpeg_native_build.get("patch_applier") == "tools/media3/apply-ffmpeg-9.1-patches.sh",
            "FFmpeg 9.1 patch applier path changed without review")
    require(ffmpeg_native_build.get("library_majors") == {
                "avcodec": 63, "avutil": 61, "swresample": 7},
            "FFmpeg 9.1 library ABI majors must be pinned explicitly")
    expected_ffmpeg_patches = [
        {
            "path": "tools/media3/ffmpeg-patches/9.1/0001-truehd-tail-padding.patch",
            "commit": "1183e23bb98cf8e89a4bad8804e8179a3edf3221",
        },
        {
            "path": "tools/media3/ffmpeg-patches/9.1/0002-delayed-frame-channel-count.patch",
            "commit": "ee30cfa7f73c03cfa822107f678e65182948093f",
        },
        {
            "path": "tools/media3/ffmpeg-patches/9.1/0003-opus-silk-narrowband-resampler.patch",
            "upstream_commits": ["d5327166cf26da2dc46bf06cd3718cf7af654709"],
        },
    ]
    actual_ffmpeg_patches = [
        ({"path": item.get("path"), "commit": item.get("commit")}
         if "commit" in item else
         {"path": item.get("path"), "upstream_commits": item.get("upstream_commits")})
        for item in ffmpeg_native_build.get("source_patches", [])
    ]
    require(actual_ffmpeg_patches == expected_ffmpeg_patches,
            "FFmpeg 9.1 must carry the three reviewed decoder backports")
    patch_applier_path = Path(__file__).resolve().parents[2] / "tools/media3/apply-ffmpeg-9.1-patches.sh"
    patch_applier_sha256 = hashlib.sha256(patch_applier_path.read_bytes()).hexdigest()
    require(ffmpeg_native_build.get("patch_applier_sha256") == patch_applier_sha256,
            f"ffmpeg.native_build.patch_applier_sha256 does not match the exact patch-applier file; expected SHA-256: {patch_applier_sha256}")
    require(all(isinstance(item.get("sha256"), str) and re.fullmatch(SHA256, item["sha256"])
                for item in ffmpeg_native_build.get("source_patches", [])),
            "FFmpeg native source patches must be pinned by SHA-256")
    repository_root = Path(__file__).resolve().parents[2]
    for index, item in enumerate(ffmpeg_native_build.get("source_patches", [])):
        patch_path = repository_root / item["path"]
        require(patch_path.is_file(), f"FFmpeg source patch is missing: {item['path']}")
        actual_patch_sha256 = hashlib.sha256(patch_path.read_bytes()).hexdigest()
        require(actual_patch_sha256 == item["sha256"],
                f"FFmpeg source patch SHA-256 mismatch for {item['path']}: manifest={item['sha256']} actual={actual_patch_sha256}")
        if "upstream_commits" in item:
            upstream_commits = item["upstream_commits"]
            require(isinstance(upstream_commits, list) and len(upstream_commits) > 0,
                    f"FFmpeg source patch {index} must identify its upstream commit(s)")
            for commit_index, commit in enumerate(upstream_commits):
                require_sha(commit, SHA1, f"ffmpeg.native_build.source_patches[{index}].upstream_commits[{commit_index}]")
    require(ffmpeg_native_build.get("runtime_output_format_policy", {}).get("status")
            == "fixed_output_format_per_decoder_instance",
            "FFmpeg decoder must pin a stable PCM output format for each decoder instance")
    require_sha(ffmpeg.get("source_commit"), SHA1, "ffmpeg.source_commit")
    require(ffmpeg.get("source_commit") == "2da07543d93e8f2f27c72c5c980bd1613d41b6ca",
            "FFmpeg downmix source commit changed without review")
    require(set(ffmpeg.get("required_apis", [])) == REQUIRED_FFMPEG_APIS,
            "FFmpeg renderer API contract is incomplete or changed")
    require(REQUIRED_DECODERS.issubset(set(ffmpeg.get("enabled_decoders", []))),
            "FFmpeg enabled decoder set is missing required codecs")
    require(set(ffmpeg.get("required_static_libraries", [])) == {"avcodec", "avutil", "swresample"},
            "FFmpeg native link contract changed")

    patches = manifest.get("nuvio_common_extractor")
    require(isinstance(patches, dict), "nuvio_common_extractor section is missing")
    require_sha(patches.get("source_commit"), SHA1, "nuvio_common_extractor.source_commit")
    require(patches.get("source_commit") == "87a95a878a2105c66f536f4ee5b78a594d0d3e5b",
            "Nuvio common/extractor source commit changed without review")
    patch_list = patches.get("patches")
    require(isinstance(patch_list, list) and len(patch_list) == 13,
            "expected the MP4 plus twelve Nuvio common/extractor patch commits")
    require(len(set(patch_list)) == len(patch_list), "Nuvio patch commits must be unique")
    for index, commit in enumerate(patch_list):
        require_sha(commit, SHA1, f"nuvio_common_extractor.patches[{index}]")
    excluded = patches.get("excluded_optional_commits")
    require(isinstance(excluded, list) and len(excluded) == 3,
            "optional NuvioEngine exclusions must be explicitly recorded")
    for index, commit in enumerate(excluded):
        require_sha(commit, SHA1, f"nuvio_common_extractor.excluded_optional_commits[{index}]")

    policy = manifest.get("artifact_policy")
    require(isinstance(policy, dict), "artifact_policy section is missing")
    for key in ("preserve_all_baseline_abis", "baseline_abi_inventory_required",
                "same_source_commit_for_all", "replace_all_seven_atomically",
                "no_stock_ffmpeg_substitution"):
        require(policy.get(key) is True, f"artifact_policy.{key} must be true")
    require("arm64-v8a" in policy.get("minimum_abis", []),
            "arm64-v8a must be a minimum required ABI")
    require(policy.get("minimum_jni_elf_load_alignment_bytes") == 16384,
            "all packaged JNI libraries must use at least 16 KiB ELF LOAD alignment")

    source_patch_files = manifest.get("source_patch_files")
    require(isinstance(source_patch_files, list) and len(source_patch_files) == 30,
            "all thirty reviewed Media3 source/build patches must be listed")
    require(set(source_patch_files) == EXPECTED_SOURCE_PATCH_FILES,
            "Media3 source patch list is incomplete or contains an unreviewed patch")

    source_backports = manifest.get("source_backports")
    require(isinstance(source_backports, dict), "source_backports section is missing")
    require(source_backports.get("target_media3_version") == "1.11.1",
            "source backports must target the pinned Media3 1.11.1 source")
    require(source_backports.get("prerelease_artifacts_used") is False,
            "source-only backports must not introduce beta or RC dependencies")
    backport_items = source_backports.get("items")
    expected_backports = {
        "0014-art-large-object-buffer-segment.patch",
        "0015-truehd-mlpa-codec-string.patch",
        "0016-id3-sniff-peek-buffer-hardening.patch",
        "0017-mp4-aac-gapless-padding.patch",
        "0018-fmp4-empty-trun-guard.patch",
        "0019-adts-midframe-synchronization.patch",
        "0020-matroska-legacy-muxingapp-id.patch",
        "0022-exoplayer-ended-loading-and-ad-seek-fixes.patch",
        "0023-exoplayer-ad-seek-ack-fix.patch",
        "0030-media3-bidi-utils-rtl-locale-span-preservation.patch",
        "0031-exoplayer-progressive-retry-position.patch",
    }
    require(isinstance(backport_items, list) and len(backport_items) == 11,
            "all eleven included 1.11.1 source backports must be documented")
    backport_names = {item.get("patch") for item in backport_items if isinstance(item, dict)}
    require(backport_names == expected_backports,
            "source backport manifest is incomplete or contains an unreviewed patch")
    deferred_candidates = source_backports.get("deferred_candidates")
    require(isinstance(deferred_candidates, list), "deferred source candidates must be explicitly listed")
    hls_candidates = [item for item in deferred_candidates
                      if isinstance(item, dict) and item.get("issue") == "https://github.com/androidx/media/issues/3540"]
    require(len(hls_candidates) == 1
            and hls_candidates[0].get("status") == "deferred_not_applied"
            and "media3-exoplayer-hls" in hls_candidates[0].get("reason", ""),
            "HLS FRAME-RATE fix must remain explicitly deferred until the app's HLS dependency is integrated")

    artifacts = manifest.get("artifacts")
    require(isinstance(artifacts, list) and len(artifacts) == 7,
            "exactly seven custom AAR artifacts are required")
    files: set[str] = set()
    modules: set[str] = set()
    tasks: set[str] = set()
    for artifact in artifacts:
        require(isinstance(artifact, dict), "artifact entries must be objects")
        file_name = artifact.get("file")
        require(file_name in EXPECTED_ARTIFACTS, f"unexpected AAR artifact: {file_name}")
        require(file_name not in files, f"duplicate AAR artifact: {file_name}")
        files.add(file_name)
        expected_module, expected_task = EXPECTED_ARTIFACTS[file_name]
        require(artifact.get("module") == expected_module, f"wrong module for {file_name}")
        require(artifact.get("build_task") == expected_task, f"wrong build task for {file_name}")
        require(artifact.get("source_commit") == source["commit"],
                f"{file_name} must be built from the same pinned source commit")
        require_sha(artifact.get("baseline_git_blob_sha1"), SHA1,
                    f"{file_name}.baseline_git_blob_sha1")
        reference_hash = artifact.get("reference_1_11_1_git_blob_sha1")
        if reference_hash is not None:
            require_sha(reference_hash, SHA1, f"{file_name}.reference_1_11_1_git_blob_sha1")
        target_hash = artifact.get("target_sha256")
        target_blob = artifact.get("target_git_blob_sha1")
        if target_hash is not None:
            require_sha(target_hash, SHA256, f"{file_name}.target_sha256")
        if target_blob is not None:
            require_sha(target_blob, SHA1, f"{file_name}.target_git_blob_sha1")
        native_abis = artifact.get("native_abis")
        if native_abis is not None:
            require(isinstance(native_abis, list) and len(native_abis) == len(set(native_abis)),
                    f"{file_name}.native_abis must be a unique list")
            if file_name in {
                "lib-decoder-av1-release.aar",
                "lib-decoder-ffmpeg-release.aar",
                "lib-decoder-mpegh-release.aar",
            }:
                require(set(native_abis) == {"armeabi-v7a", "arm64-v8a", "x86", "x86_64"},
                        f"{file_name} must contain all four Android native ABIs")
        if file_name == "lib-decoder-ffmpeg-release.aar":
            require(artifact.get("reference_role") == "stock-comparison-only",
                    "stock FFmpeg reference AAR must not be mistaken for the Nuvio downmix artifact")
        modules.add(expected_module)
        tasks.add(expected_task)

    require(files == set(EXPECTED_ARTIFACTS), "the seven-AAR set is incomplete")
    require(len(modules) == 7 and len(tasks) == 7, "AAR modules and build tasks must be unique")

    build_result = manifest.get("build_result")
    if build_result is not None:
        require(isinstance(build_result, dict), "build_result must be an object")
        require(build_result.get("status") == "built",
                "build_result.status must be built when target artifact hashes are present")
        require(build_result.get("source_commit") == source["commit"],
                "build_result must identify the exact pinned Media3 source commit")
        require(build_result.get("toolchain") == toolchain,
                "build_result toolchain must match the validated pinned toolchain")
        require(build_result.get("source_patch_files") == source_patch_files,
                "build_result must preserve the exact validated source patch inventory")
        require(build_result.get("artifact_report") == "manifest.tsv",
                "build_result must point to the generated artifact report")
        require(all(artifact.get("target_sha256") and artifact.get("target_git_blob_sha1")
                    and artifact.get("native_abis") is not None for artifact in artifacts),
                "built manifests must contain target hashes and ABI inventories for all seven AARs")


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: validate-aar-provenance.py PATH_TO_MANIFEST", file=sys.stderr)
        return 2
    try:
        validate(Path(sys.argv[1]))
    except ManifestError as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    print("PASS: Media3 1.11.1 source, toolchain, native dependencies, Nuvio patches, FFmpeg API contract and seven AAR records are pinned.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
