#!/usr/bin/env python3
"""Build a conservative, explainable validation plan for a Nuvio pull request.

The classifier is deliberately deterministic. Unknown changes and diff failures
run every validation lane; draft pull requests suppress expensive work until the
ready_for_review event arrives.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
from pathlib import PurePosixPath
from typing import Iterable

LANE_KEYS = (
    "run_full_debug",
    "run_playstore_debug",
    "run_host_regression",
    "run_benchmark_contracts",
    "run_profile_variants",
    "run_media3_source_tests",
)

FULL_ONLY_PREFIXES = (
    "androidApp/src/full/",
    "composeApp/src/fullCommonMain/",
    "composeApp/src/androidFull/",
)
PLAYSTORE_ONLY_PREFIXES = (
    "androidApp/src/playstore/",
    "composeApp/src/androidPlaystore/",
)
SHARED_ANDROID_PREFIXES = (
    "androidApp/src/main/",
    "androidApp/src/test/",
    "androidApp/src/androidTest/",
    "composeApp/src/commonMain/",
    "composeApp/resources/src/commonMain/composeResources/",
    "composeApp/src/commonTest/",
    "composeApp/src/androidMain/",
    "composeApp/src/androidUnitTest/",
)
HOST_TEST_PREFIXES = (
    "composeApp/src/commonMain/",
    "composeApp/resources/src/commonMain/composeResources/",
    "composeApp/src/commonTest/",
    "composeApp/src/androidMain/",
    "composeApp/src/androidHostTest/",
    "composeApp/src/androidUnitTest/",
)
IOS_OR_DESKTOP_PREFIXES = (
    "iosApp/",
    "fastlane/",
    "composeApp/src/iosMain/",
    "composeApp/resources/src/iosMain/composeResources/",
    "composeApp/src/iosFull/",
    "composeApp/src/iosAppStore/",
    "composeApp/src/iosSimulatorArm64Main/",
    "composeApp/src/desktopMain/",
    "composeApp/src/jsMain/",
    "composeApp/src/wasmJsMain/",
)
# The patch workflow checks out a separate pinned project with its own
# wrapper, settings and build logic. These inputs affect only the consumer.
APP_BUILD_INPUTS = {
    "androidApp/build.gradle.kts",
    "composeApp/build.gradle.kts",
    "composeApp/resources/build.gradle.kts",
    "baselineProfile/build.gradle.kts",
    "buildSrc/build.gradle.kts",
    "buildSrc/settings.gradle.kts",
    "buildSrc/src/main/kotlin/com/nuvio/build/KotlinStringLiteral.kt",
    "gradle/wrapper/gradle-wrapper.properties",
}
BUILD_CONFIG_FILES = {
    "build.gradle.kts",
    "settings.gradle.kts",
    "gradle.properties",
    "gradlew",
    "gradlew.bat",
    "androidApp/build.gradle.kts",
    "composeApp/build.gradle.kts",
    "composeApp/resources/build.gradle.kts",
    "baselineProfile/build.gradle.kts",
    "native/CMakeLists.txt",
    "native/Cargo.toml",
}
BUILD_CONFIG_PREFIXES = (
    "gradle/",
    "buildSrc/",
    "native/",
    "androidApp/src/main/cpp/",
)
MEDIA3_SOURCE_PREFIXES = (
    "tools/media3/patches/",
    "tools/media3/repository/",
    "tools/media3/ffmpeg-patches/",
    "tools/media3/manifest/",
    "tools/media3/tests/",
    "scripts/media3/",
)
MEDIA3_SOURCE_FILES = {
    "tools/media3/apply-patches.sh",
    "tools/media3/prepare-patched-ui-for-app-build.sh",
    "tools/media3/build-aar-family.sh",
    "tools/media3/build-ffmpeg-6.1.sh",
    "tools/media3/build-ffmpeg-9.1.sh",
    "tools/media3/apply-ffmpeg-9.1-patches.sh",
    "tools/media3/prepare-native-dependencies.sh",
    "tools/media3/verify-apk-16k.sh",
    "scripts/media3/validate-aar-provenance.py",
    "scripts/tests/test-media3-1.11.1-source-upgrade.sh",
    "scripts/tests/test-media3-build-pipeline-contract.sh",
    "scripts/tests/test-media3-ffmpeg-9.1-source-upgrade.sh",
    ".github/workflows/build-media3-custom-aars.yml",
    ".github/workflows/test-media3-source-patches.yml",
    ".github/gradle/maven-central-mirror.init.gradle",
}
# Official ExoPlayer is independently built from AndroidX source, not the
# custom seven-AAR Media3 family. These exact paths affect the actual Android
# consumer and have their own narrow source + both-minified workflow gate.
OFFICIAL_EXOPLAYER_INPUTS = {
    ".github/actions/prepare-official-exoplayer/action.yml",
    ".github/workflows/qualify-official-exoplayer-runtime.yml",
    "tools/media3/prepare-patched-exoplayer-for-app-build.sh",
    "tools/media3/official-exoplayer/0031-exoplayer-progressive-retry-position.patch",
    "tools/media3/official-exoplayer/0032-exoplayer-modification-notices.patch",
    "tools/media3/official-exoplayer/publication.sha256",
    "tools/media3/official-exoplayer/verify-publication.py",
    "tools/media3/official-exoplayer/verify-attribution.sh",
    "tools/media3/official-exoplayer/source-mirror.sh",
    "tools/media3/official-exoplayer/verify-source-tests.py",
    "tools/media3/official-exoplayer/verify-official-metadata.py",
    "tools/media3/official-exoplayer/verify-runtime.init.gradle",
    "tools/media3/official-exoplayer/verify-apk-notices.sh",
    "tools/media3/official-exoplayer/LICENSE",
    "tools/media3/official-exoplayer/NOTICE.md",
    "androidApp/src/main/assets/licenses/media3-exoplayer.txt",
    "androidApp/src/main/assets/licenses/media3-exoplayer_NOTICE.md",
}
OFFICIAL_EXOPLAYER_CONTRACTS = {
    "tools/media3/official-exoplayer/test-verify-publication.py",
    "tools/media3/official-exoplayer/test-verify-source-tests.py",
    "tools/media3/official-exoplayer/test-verify-attribution.sh",
    "tools/media3/official-exoplayer/test-prepare-contract.py",
    "tools/media3/official-exoplayer/test-integration-contract.py",
    "tools/media3/official-exoplayer/test-verify-apk-notices.sh",
    "tools/media3/official-exoplayer/test-official-metadata.py",
}
OFFICIAL_EXOPLAYER_SHARED_INPUTS = {
    ".github/gradle/maven-central-mirror.init.gradle",
    "tools/media3/patches/1.11.1/0021-gradle-wrapper-checksum.patch",
}
BENCHMARK_WORKFLOWS = {
    ".github/workflows/android-startup-profile-benchmark.yml",
    ".github/workflows/android-startup-profile-benchmark-ci.yml",
    ".github/workflows/android-startup-benchmark-contract.yml",
    "scripts/run-android-startup-profile-benchmark.sh",
    "scripts/nuvio-phone-benchmark.sh",
}
KNOWN_HOST_TEST_SCRIPTS = {
    "scripts/tests/test-home-library-details-lazy-content-types.sh",
    "scripts/tests/test-downloads-discover-lazy-content-types.sh",
    "scripts/tests/test-android-host-regression-diagnostics.sh",
    "scripts/tests/test-android-pr-checkout-security.sh",
}
# These exact files are invoked by the integration branch's reusable host
# regression workflow, never by an APK or Media3 compilation task. Keep the
# full host suite/fresh result gate and contract checks; unknown scripts,
# other target branches and mixed production changes still fail open.
INTEGRATION_HOST_VALIDATION_FILES = {
    "scripts/ci/prepare-host-runtime-properties.py",
    "scripts/gradle/host-test-outcome.init.gradle",
    "scripts/tests/test-host-task-outcome-init.sh",
    "scripts/tests/check-host-test-baseline.py",
    "scripts/tests/known-host-test-failures.txt",
    "scripts/tests/test-android-host-junit-summary.sh",
    "scripts/summarize-android-host-test-results.py",
}
NON_ANDROID_PREFIXES = IOS_OR_DESKTOP_PREFIXES + (
    "docs/",
    ".github/ISSUE_TEMPLATE/",
)
NON_ANDROID_FILES = {
    "README.md",
    "CONTRIBUTING.md",
    "CHANGELOG.md",
    ".github/PULL_REQUEST_TEMPLATE.md",
}


def _escape_control_chars(value: str) -> str:
    """Render control/surrogate characters visibly before writing GitHub outputs."""
    escaped: list[str] = []
    for character in value:
        if character.isprintable():
            escaped.append(character)
        elif ord(character) <= 0xFF:
            escaped.append(f"\\x{ord(character):02x}")
        else:
            escaped.append(f"\\u{ord(character):04x}")
    return "".join(escaped)


def _has_prefix(path: str, prefixes: Iterable[str]) -> bool:
    return any(path.startswith(prefix) for prefix in prefixes)


def _normalize_paths(paths: Iterable[str]) -> list[str]:
    normalized: set[str] = set()
    for raw_path in paths:
        # Filenames may legally contain whitespace and control characters. Keep
        # their identity visible but never allow raw newlines into step outputs
        # or GitHub job summaries.
        path = _escape_control_chars(str(raw_path).replace("\\", "/"))
        while path.startswith("./"):
            path = path[2:]
        path = str(PurePosixPath(path)) if path else ""
        if path and path != ".":
            normalized.add(path)
    return sorted(normalized)


def _make_plan(
    lanes: dict[str, bool],
    *,
    mode: str,
    reason: str,
    paths: list[str],
) -> dict:
    return {
        **{lane: bool(lanes.get(lane, False)) for lane in LANE_KEYS},
        "mode": mode,
        "reason": _escape_control_chars(reason),
        "changed_files": len(paths),
        "changed_paths": paths,
    }


def _all_lanes() -> dict[str, bool]:
    return {lane: True for lane in LANE_KEYS}


def classify_paths(
    paths: Iterable[str],
    *,
    base_ref: str = "",
    draft: bool = False,
    force_all: bool = False,
    diff_error: str | None = None,
) -> dict:
    """Return lane booleans and reasons for a set of changed repository paths."""
    normalized = _normalize_paths(paths)
    no_lanes = {lane: False for lane in LANE_KEYS}

    if draft:
        return _make_plan(
            no_lanes,
            mode="draft",
            reason="Draft PR: expensive validation is deferred until ready_for_review.",
            paths=normalized,
        )

    if force_all:
        return _make_plan(
            _all_lanes(),
            mode="broad",
            reason="Manual validation requested; run every validation lane.",
            paths=normalized,
        )

    if diff_error:
        return _make_plan(
            _all_lanes(),
            mode="fail-open",
            reason=f"Could not calculate the exact PR diff ({diff_error}); running every lane.",
            paths=normalized,
        )

    if not normalized:
        return _make_plan(
            _all_lanes(),
            mode="fail-open",
            reason="No changed paths were available; running every lane rather than assuming no impact.",
            paths=normalized,
        )

    # Require the entire diff to be covered. Even a single other input must
    # retain broad validation alongside an app build change. The static pipeline
    # contract itself always runs in the integration benchmark contract job.
    changed = set(normalized)
    if (
        base_ref == "main-build-testing"
        and changed & APP_BUILD_INPUTS
        and changed <= APP_BUILD_INPUTS | {"scripts/tests/test-media3-build-pipeline-contract.sh"}
    ):
        return _make_plan(
            {**_all_lanes(), "run_media3_source_tests": False},
            mode="app-build",
            reason="App build inputs only. Validate all app variants, host tests and local Media3 contracts.",
            paths=normalized,
        )

    lanes = dict(no_lanes)
    reasons: list[str] = []

    def mark(*keys: str, reason: str) -> None:
        for key in keys:
            lanes[key] = True
        reasons.append(reason)

    # These are buildSrc test sources, never production plugin inputs. The
    # integration host job executes their owning Gradle task. Keep the broad
    # buildSrc fallback for every mixed diff and any new source path.
    if base_ref == "main-build-testing" and set(normalized) <= {
        "buildSrc/src/test/kotlin/com/nuvio/build/BuildLogicBytecodeTest.kt",
        "buildSrc/src/test/kotlin/com/nuvio/build/KotlinStringLiteralTest.kt",
    }:
        return _make_plan(
            {"run_host_regression": True, "run_benchmark_contracts": True},
            mode="scoped",
            reason="Only buildSrc test inputs changed. Run buildSrc tests, host regression and contracts.",
            paths=normalized,
        )

    for path in normalized:
        if path in OFFICIAL_EXOPLAYER_INPUTS or path in OFFICIAL_EXOPLAYER_CONTRACTS:
            if base_ref != "main-build-testing":
                return _make_plan(
                    _all_lanes(), mode="broad",
                    reason=f"Official ExoPlayer input outside its integration target ({path}); validate all lanes.",
                    paths=normalized,
                )
            if path in OFFICIAL_EXOPLAYER_CONTRACTS:
                mark("run_benchmark_contracts", reason=f"Official ExoPlayer local contract ({path}).")
            else:
                mark(
                    "run_full_debug", "run_host_regression", "run_benchmark_contracts",
                    reason=f"Official ExoPlayer consumer input ({path}); fresh Full, host and contracts plus independent source/both-minified qualification.",
                )
            continue
        if base_ref == "main-build-testing" and path in OFFICIAL_EXOPLAYER_SHARED_INPUTS:
            return _make_plan(
                _all_lanes(), mode="broad",
                reason=f"Shared official and custom Media3 source/toolchain input ({path}); validate all lanes.",
                paths=normalized,
            )

        # Some workflow changes must execute the subsystem whose gate they define.
        # Keep these exceptions ahead of the generic CI-contract-only rule.
        if path in {
            ".github/workflows/build-media3-custom-aars.yml",
            ".github/workflows/test-media3-source-patches.yml",
        }:
            mark(
                "run_media3_source_tests",
                "run_benchmark_contracts",
                reason=f"Media3 qualification workflow changed ({path}); validate its workflow contract and patch suite.",
            )
            continue

        if path == ".github/workflows/android-host-regression.yml":
            mark(
                "run_host_regression",
                "run_benchmark_contracts",
                reason="Android host regression workflow changed; execute the host suite and workflow contracts.",
            )
            continue

        # The Android application JDK is a real compiler input even though the
        # pin is delivered through an action/script. Its qualification covers
        # all app lanes; the separate JDK 21 Media3 producer is unaffected.
        if path in {".github/actions/android-java27/action.yml", "scripts/ci/download-android-jdk27.sh"}:
            mark(
                "run_full_debug", "run_playstore_debug", "run_host_regression",
                "run_benchmark_contracts", "run_profile_variants",
                reason=f"Android application JDK changed ({path}); validate all app lanes.",
            )
            continue

        # Workflow/action changes can invalidate the validation contract.
        if path.startswith(".github/workflows/") or path.startswith(".github/actions/"):
            # CI definition changes need the YAML/contract suite, not APKs or host tests.
            # Build-system and app inputs still select their own wider validation lanes.
            mark(
                "run_benchmark_contracts",
                reason=f"CI workflow/action changed ({path}); run workflow and validation contracts.",
            )
            continue

        if path in BUILD_CONFIG_FILES or _has_prefix(path, BUILD_CONFIG_PREFIXES):
            return _make_plan(
                _all_lanes(),
                mode="broad",
                reason=f"Build-system or native toolchain input changed ({path}); validate all lanes.",
                paths=normalized,
            )

        # Exact host inputs precede generic scripts/ci contracts because they
        # can modify the runtime configuration used by fresh host validation.
        if path in INTEGRATION_HOST_VALIDATION_FILES:
            if base_ref != "main-build-testing":
                return _make_plan(
                    _all_lanes(), mode="broad",
                    reason=f"Host-specific input changed outside the integration target ({path}); validate all lanes.",
                    paths=normalized,
                )
            mark(
                "run_host_regression",
                "run_benchmark_contracts",
                reason=f"Known host-only instrumentation or evidence validation changed ({path}); run the full fresh host suite and contracts.",
            )
            continue

        # Only main-build-testing has a workflow running these exact contracts.
        # Missing branch metadata and unrecognized tests retain the broad fallback.
        integration_contract = base_ref == "main-build-testing" and path in {
            # Exact fixtures reached through the phone and startup contract scripts.
            "scripts/tests/test-android-app-icon-initialization.sh",
            "scripts/tests/test-android-artwork-memory-lifecycle.sh",
            "scripts/tests/test-android-baseline-profile.sh",
            "scripts/tests/test-android-ui-automator-stale-retry.sh",
            "scripts/tests/test-home-hero-metadata-dedup.sh",
            "scripts/tests/test-home-poster-style-propagation.sh",
            "scripts/tests/test-library-provider-order-key-memoization.sh",
            "scripts/tests/test-library-vertical-row-window.sh",
            "scripts/tests/test-live-tv-channel-grid-allocation.sh",
            "scripts/tests/test-stream-search-index-cache.sh",
            "scripts/tests/test-apk-provenance.py",
            "scripts/tests/test-cargo-ndk-setup.sh",
            "scripts/tests/test-kotlin-compile-metrics.py",
            "scripts/tests/test-pr-host-regression-wiring.py",
            "scripts/tests/test-pr-validation-ios.py",
            "scripts/tests/test-pr-validation-media-cache.py",
        }
        if integration_contract or path.startswith("scripts/ci/") or path in {
            "scripts/tests/test-pr-validation-plan.py",
            "scripts/tests/test-pr-validation-workflows.py",
        }:
            # Exercise the planner and workflow contracts without recompiling the app.
            mark(
                "run_benchmark_contracts",
                reason=f"PR validation planner/contract changed ({path}); run its unit and workflow contracts.",
            )
            continue

        # Match the native AAR workflow's documentation exclusions before
        # the broad Media3 source prefixes; otherwise README edits under
        # tools/media3/patches would unnecessarily start source-test jobs.
        if path.startswith(("tools/media3/", "scripts/media3/")) and path.lower().endswith(
            (".md", ".rst", ".txt")
        ):
            continue

        if path in MEDIA3_SOURCE_FILES or _has_prefix(path, MEDIA3_SOURCE_PREFIXES):
            lanes["run_media3_source_tests"] = True
            reasons.append(f"Media3 source-patch input changed ({path}).")
            continue

        if _has_prefix(path, ("tools/media3/generated-aars/",)):
            mark(
                "run_full_debug",
                "run_playstore_debug",
                "run_host_regression",
                reason="Verified Media3 AAR outputs changed; compile both app distributions and run host regressions.",
            )
            continue

        if path.startswith("scripts/tests/test-media3-"):
            lanes["run_media3_source_tests"] = True
            reasons.append(f"Media3 source test changed ({path}).")
            continue

        if path in BENCHMARK_WORKFLOWS:
            mark(
                "run_benchmark_contracts",
                "run_profile_variants",
                reason=f"Startup/profile benchmark implementation changed ({path}).",
            )
            continue

        if (
            path.startswith("scripts/tests/test-android-benchmark-")
            or path.startswith("scripts/tests/test-android-startup-")
            or path.startswith("scripts/tests/test-android-macrobenchmark-")
            or path.startswith("scripts/tests/test-nuvio-phone-benchmark")
            or path == "scripts/validate-android-macrobenchmark-json.py"
            or (base_ref == "main-build-testing" and path in {
                "benchmarks/android/runner.py",
                "benchmarks/android/evidence.py",
                "benchmarks/android/decision.py",
                "benchmarks/android/experiment.py",
                "benchmarks/android/fixtures/fft-4096.csv",
                "benchmarks/android/fixtures/fft-8192.csv",
                "benchmarks/android/fixtures/fft-16384.csv",
                "benchmarks/android/test_benchmark.py",
                "benchmarks/android/test_runner.py",
                "benchmarks/android/test_evidence_snapshot.py",
                "scripts/collect-android-macrobenchmark-results.sh",
            })
        ):
            mark(
                "run_benchmark_contracts",
                reason=f"Startup/profile benchmark contract test or validator changed ({path}).",
            )
            continue

        if path.startswith("baselineProfile/src/"):
            mark(
                "run_benchmark_contracts",
                "run_profile_variants",
                reason=f"Baseline profile implementation changed ({path}).",
            )
            continue

        if path in {
            "scripts/tests/test-android-host-pr-invocation.sh",
            "scripts/tests/test-android-home-scroll-benchmark.sh",
        }:
            mark(
                "run_benchmark_contracts",
                reason="Android host/benchmark workflow contract changed; run workflow contracts without device/app builds.",
            )
            continue

        if path in KNOWN_HOST_TEST_SCRIPTS or (
            path.startswith("scripts/tests/test-") and "lazy-content-type" in path
        ):
            mark(
                "run_host_regression" if path in KNOWN_HOST_TEST_SCRIPTS else "run_benchmark_contracts",
                reason=f"Host/lazy-layout regression contract changed ({path}).",
            )
            continue

        if _has_prefix(path, FULL_ONLY_PREFIXES):
            lanes["run_full_debug"] = True
            reasons.append(f"Full-only Android source changed ({path}).")
            continue

        if _has_prefix(path, PLAYSTORE_ONLY_PREFIXES):
            lanes["run_playstore_debug"] = True
            if base_ref == "main-build-testing":
                lanes["run_host_regression"] = True
                lanes["run_benchmark_contracts"] = True
            reasons.append(f"Play Store-only Android source changed ({path}).")
            continue

        if _has_prefix(path, (
            "composeApp/src/commonTest/",
            "composeApp/src/androidHostTest/",
            "composeApp/src/androidUnitTest/",
        )):
            lanes["run_host_regression"] = True
            reasons.append(f"Kotlin test source changed ({path}).")
            continue

        if _has_prefix(path, SHARED_ANDROID_PREFIXES):
            lanes["run_full_debug"] = True
            # The integration branch ships Full routinely. Explicit shared
            # packaging/security inputs retain both distribution checks.
            shared_packaging = (path.endswith(("/AndroidManifest.xml", "/network_security_config.xml")) or
                                any(segment in path.split("/") for segment in
                                    ("jniLibs", "cpp", "aidl")) or
                                path.endswith((".so", ".aar", ".jar")))
            routine_source = path.endswith((".kt", ".java", ".xml", ".png", ".webp", ".jpg", ".jpeg",
                                            ".svg", ".ttf", ".otf", ".json", ".properties", ".txt"))
            if base_ref != "main-build-testing" or shared_packaging or not routine_source:
                lanes["run_playstore_debug"] = True
            reasons.append(f"Shared Android/KMP source changed ({path}).")
            if base_ref == "main-build-testing" or _has_prefix(path, HOST_TEST_PREFIXES):
                lanes["run_host_regression"] = True
                lanes["run_benchmark_contracts"] = True
            continue

        if _has_prefix(path, ("composeApp/src/",)):
            if _has_prefix(path, IOS_OR_DESKTOP_PREFIXES):
                continue
            # New or unfamiliar source sets are not safe to classify narrowly.
            return _make_plan(
                _all_lanes(),
                mode="fail-open",
                reason=f"Unrecognized Compose source set ({path}); validate every lane.",
                paths=normalized,
            )

        if _has_prefix(path, IOS_OR_DESKTOP_PREFIXES):
            continue

        if path.startswith("androidApp/"):
            return _make_plan(
                _all_lanes(),
                mode="fail-open",
                reason=f"Unclassified Android application input ({path}); validate every lane.",
                paths=normalized,
            )

        if path.startswith("scripts/"):
            return _make_plan(
                _all_lanes(),
                mode="fail-open",
                reason=f"Unclassified build/test script changed ({path}); validate every lane.",
                paths=normalized,
            )

        if path.startswith("tools/"):
            return _make_plan(
                _all_lanes(),
                mode="fail-open",
                reason=f"Unclassified tooling input changed ({path}); validate every lane.",
                paths=normalized,
            )

        if path in NON_ANDROID_FILES or _has_prefix(path, NON_ANDROID_PREFIXES) or path.lower().endswith((".md", ".rst", ".txt")):
            continue

        if path.startswith("testFixtures/"):
            lanes["run_full_debug"] = True
            lanes["run_playstore_debug"] = True
            lanes["run_host_regression"] = True
            reasons.append(f"Shared test fixture changed ({path}).")
            continue

        return _make_plan(
            _all_lanes(),
            mode="fail-open",
            reason=f"Unknown input changed ({path}); validate every lane.",
            paths=normalized,
        )

    if not any(lanes.values()):
        reasons.append("Only documentation or known non-Android platform files changed.")
    elif not reasons:
        reasons.append("Validation lanes selected from the exact changed-file set.")

    return _make_plan(
        lanes,
        mode="scoped",
        reason=" ".join(dict.fromkeys(reasons)),
        paths=normalized,
    )


def changed_paths(base_sha: str, head_sha: str) -> list[str]:
    """Return exact changed paths using Git's merge-base (three-dot) diff."""
    if not base_sha or not head_sha:
        raise ValueError("Both base SHA and head SHA are required for a PR diff.")
    result = subprocess.run(
        ["git", "diff", "--name-only", "--no-renames", "-z", f"{base_sha}...{head_sha}"],
        check=True,
        capture_output=True,
        text=False,
    )
    # NUL-delimited paths preserve filenames containing newlines or tabs.
    return [os.fsdecode(path) for path in result.stdout.split(b"\0") if path]


def _write_github_outputs(plan: dict) -> None:
    output_path = os.environ.get("GITHUB_OUTPUT")
    if output_path:
        with open(output_path, "a", encoding="utf-8") as output:
            for lane in LANE_KEYS:
                output.write(f"{lane}={'true' if plan[lane] else 'false'}\n")
            output.write(f"mode={plan['mode']}\n")
            output.write("reason<<NUVIO_PLAN_REASON\n")
            output.write(f"{plan['reason']}\n")
            output.write("NUVIO_PLAN_REASON\n")
            output.write("plan_json<<NUVIO_PLAN_JSON\n")
            output.write(json.dumps(plan, sort_keys=True, separators=(",", ":")) + "\n")
            output.write("NUVIO_PLAN_JSON\n")

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as summary:
            summary.write("### Nuvio PR validation plan\n\n")
            summary.write(f"**Mode:** {plan['mode']}  \n")
            summary.write(f"**Changed files:** {plan['changed_files']}  \n")
            summary.write(f"**Reason:** {plan['reason']}\n\n")
            summary.write("| Validation lane | Run |\n|---|---:|\n")
            for lane in LANE_KEYS:
                label = lane.removeprefix("run_").replace("_", " ").title()
                summary.write(f"| {label} | {'yes' if plan[lane] else 'no'} |\n")
            if plan["changed_paths"]:
                summary.write("\n**Changed paths (first 30):**\n\n")
                summary.write("\n".join(f"- {path}" for path in plan["changed_paths"][:30]))
                summary.write("\n")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-sha", default="")
    parser.add_argument("--head-sha", default="")
    parser.add_argument("--draft", default="false")
    parser.add_argument("--event-name", default="pull_request")
    args = parser.parse_args(argv)

    draft = args.draft.strip().lower() in {"true", "1", "yes"}
    if args.event_name == "workflow_dispatch":
        plan = classify_paths([], force_all=True)
    elif draft:
        plan = classify_paths([], draft=True)
    else:
        try:
            paths = changed_paths(args.base_sha, args.head_sha)
            plan = classify_paths(paths, base_ref=os.environ.get("GITHUB_BASE_REF", ""))
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            plan = classify_paths([], diff_error=str(error))

    _write_github_outputs(plan)
    print(json.dumps(plan, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
