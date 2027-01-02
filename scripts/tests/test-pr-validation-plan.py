#!/usr/bin/env python3
"""Behavioral tests for the conservative Nuvio PR validation planner."""

import importlib.util
import os
import pathlib
import unittest
from unittest.mock import patch

ROOT = pathlib.Path(os.environ.get("NUVIO_REPO_ROOT", pathlib.Path(__file__).resolve().parents[2]))
PLANNER_PATH = ROOT / "scripts" / "ci" / "pr-validation-plan.py"
SPEC = importlib.util.spec_from_file_location("pr_validation_plan", PLANNER_PATH)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError(f"Cannot load planner from {PLANNER_PATH}")
planner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(planner)


class ValidationPlanTests(unittest.TestCase):
    def test_exact_home_hero_metadata_contract_keeps_required_lanes(self):
        fixture = "scripts/tests/test-home-hero-metadata-dedup.sh"
        workflow = (ROOT / ".github/workflows/android-startup-benchmark-contract.yml").read_text(encoding="utf-8")
        phone = (ROOT / "scripts/tests/test-nuvio-phone-benchmark.sh").read_text(encoding="utf-8")
        readiness = (ROOT / "scripts/tests/test-android-startup-readiness.sh").read_text(encoding="utf-8")
        self.assertIn("sh scripts/tests/test-nuvio-phone-benchmark.sh", workflow)
        self.assertIn('sh "$SCRIPT_DIR/tests/test-android-startup-readiness.sh"', phone)
        self.assertIn(f'sh "$ROOT_DIR/{fixture}"', readiness)
        def enabled(paths, base="main-build-testing"):
            plan = planner.classify_paths(paths, base_ref=base)
            return {key for key in planner.LANE_KEYS if plan[key]}

        self.assertEqual(enabled([fixture]), {"run_benchmark_contracts"})
        app = ["composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeHeroMetaRepository.kt",
               "composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/HomeHeroMetaRepositoryTest.kt"]
        self.assertEqual(enabled(app + [fixture]), enabled(app) | {"run_benchmark_contracts"})
        for path in ("native/Cargo.lock", "scripts/tests/test-unknown-native.sh", fixture + ".new"):
            with self.subTest(path=path):
                self.assertEqual(enabled(app + [fixture, path]), set(planner.LANE_KEYS))
        for base in ("", "enhanced"):
            self.assertEqual(enabled([fixture], base), set(planner.LANE_KEYS))

    def test_shared_android_sources_build_both_distributions_and_run_host_tests(self):
        plan = planner.classify_paths([
            "composeApp/src/commonMain/kotlin/com/nuvio/app/Home.kt",
            "androidApp/src/main/res/drawable/app_logo.xml",
        ])
        self.assertTrue(plan["run_full_debug"])
        self.assertTrue(plan["run_playstore_debug"])
        self.assertTrue(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])

    def test_integration_routine_shared_sources_keep_full_host_contract_only(self):
        path = "composeApp/src/commonMain/kotlin/com/nuvio/Home.kt"
        plan = planner.classify_paths([path], base_ref="main-build-testing")
        self.assertTrue(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertTrue(plan["run_host_regression"])
        self.assertTrue(plan["run_benchmark_contracts"])
        for sensitive in ("androidApp/src/main/AndroidManifest.xml",
                          "androidApp/src/main/jniLibs/arm64-v8a/libnative.so",
                          "androidApp/src/main/aidl/Service.aidl"):
            self.assertTrue(planner.classify_paths([path, sensitive], base_ref="main-build-testing")["run_playstore_debug"])

    def test_compose_resource_module_preserves_original_routing(self):
        # The producer is a separate project, but resource changes must be
        # admitted with the same scope as before the physical move.
        for source in ("commonMain", "iosMain"):
            for resource in ("values/strings.xml", "drawable/picture.png", "files/vad.bin"):
                for base in ("main-build-testing", "enhanced", ""):
                    with self.subTest(source=source, resource=resource, base=base):
                        old = f"composeApp/src/{source}/composeResources/{resource}"
                        moved = f"composeApp/resources/src/{source}/composeResources/{resource}"
                        original = planner.classify_paths([old], base_ref=base)
                        current = planner.classify_paths([moved], base_ref=base)
                        self.assertEqual({key: current[key] for key in planner.LANE_KEYS},
                                         {key: original[key] for key in planner.LANE_KEYS})
        for path in ("composeApp/resources/src/commonMain/kotlin/New.kt",
                     "composeApp/resources/src/androidMain/AndroidManifest.xml",
                     "composeApp/resources/unknown.conf"):
            self.assertTrue(all(planner.classify_paths([path], base_ref="main-build-testing")[key]
                                for key in planner.LANE_KEYS))
        self.assertEqual(planner.classify_paths(["composeApp/resources/build.gradle.kts"],
                                               base_ref="main-build-testing")["mode"], "app-build")

    def test_compose_resource_module_source_boundary_contract(self):
        producer = ROOT / "composeApp/resources"
        consumer = ROOT / "composeApp"
        build = (producer / "build.gradle.kts").read_text(encoding="utf-8")
        consumer_build = (consumer / "build.gradle.kts").read_text(encoding="utf-8")
        settings = (ROOT / "settings.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('include(":composeResources")', settings)
        self.assertIn('project(":composeResources").projectDir = file("composeApp/resources")', settings)
        for token in ('publicResClass = true', 'packageOfResClass = "nuvio.composeapp.generated.resources"',
                      'generateResClass = always', 'androidResources.enable = true',
                      'iosArm64()', 'iosSimulatorArm64()', 'JvmTarget.JVM_11',
                      'api(libs.compose.components.resources)'):
            self.assertIn(token, build)
        self.assertIn('generateResClass = never', consumer_build)
        self.assertIn('implementation(project(":composeResources"))', consumer_build)
        for token in ("local.properties", "generateRuntimeConfigs", "nuvio.android.distribution", "nuvio.ios.distribution"):
            self.assertNotIn(token, build)
        # No app Kotlin in the resource module. The single pre-existing packed
        # mode helper is part of the opt-in generator, not the normal source graph.
        packed = producer / "src/packedStrings/kotlin/nuvio/composeapp/generated/resources/PageItems.kt"
        self.assertEqual(list((producer / "src").rglob("*.kt")), [packed])
        self.assertFalse((consumer / "src/packedStrings").exists())
        for token in ('providers.gradleProperty("nuvio.android.stringLayouts").orElse("false")',
                      'setOf("true", "indexed", "packed")', 'dependsOn("generateResourceAccessorsForCommonMain")',
                      'indexed.set(stringLayouts != "true")', 'packed.set(stringLayouts == "packed")',
                      'kotlin.setSrcDirs(listOf(retained, outlined.flatMap { it.destination }))',
                      'if (stringLayouts == "packed") kotlin.srcDir("src/packedStrings/kotlin")'):
            self.assertIn(token, build)
        self.assertIn('require(configuredAndroidDistribution != null)', consumer_build)
        self.assertIn('dependsOn(":composeResources:outlineAndroidStringLayouts")', consumer_build)
        self.assertNotIn('dependsOn("generateResourceAccessorsForCommonMain")', consumer_build)
        for source in ("commonMain", "iosMain"):
            self.assertTrue((producer / "src" / source / "composeResources").is_dir())
            self.assertFalse((consumer / "src" / source / "composeResources").exists())
        # Existing Android host fixtures read the source files relative to the
        # composeApp test working directory; no duplicate legacy resource tree.
        for path in (consumer / "src/androidHostTest/kotlin").rglob("*.kt"):
            self.assertNotIn('"src/commonMain/composeResources', path.read_text(encoding="utf-8"), str(path))
        generator = (ROOT / "scripts/generate_app_icon_assets.py").read_text(encoding="utf-8")
        self.assertIn("composeApp/resources/src/commonMain/composeResources/", generator)
        self.assertNotIn("composeApp/src/commonMain/composeResources/", generator)
        workflow = (ROOT / ".github/workflows/android-startup-profile-benchmark.yml").read_text(encoding="utf-8")
        self.assertIn("'composeApp/**'", workflow)

    def test_explicit_store_change_keeps_shared_host_contracts(self):
        plan = planner.classify_paths(["composeApp/src/androidPlaystore/kotlin/Store.kt"], base_ref="main-build-testing")
        self.assertTrue(plan["run_playstore_debug"])
        self.assertTrue(plan["run_host_regression"])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])

    def test_full_distribution_only_change_does_not_build_play_store(self):
        plan = planner.classify_paths([
            "composeApp/src/fullCommonMain/kotlin/com/nuvio/app/FullPolicy.kt",
            "androidApp/src/full/AndroidManifest.xml",
        ])
        self.assertTrue(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_play_store_only_change_does_not_build_full(self):
        plan = planner.classify_paths([
            "composeApp/src/androidPlaystore/kotlin/com/nuvio/app/StorePolicy.kt",
            "androidApp/src/playstore/res/xml/network_security_config.xml",
        ])
        self.assertFalse(plan["run_full_debug"])
        self.assertTrue(plan["run_playstore_debug"])

    def test_documentation_only_change_skips_android_lanes(self):
        plan = planner.classify_paths([
            "docs/engineering/pr-review-guide.md",
            "README.md",
        ])
        for lane in planner.LANE_KEYS:
            self.assertFalse(plan[lane], lane)
        self.assertEqual(plan["mode"], "scoped")

    def test_gradle_build_logic_fails_open_to_broad_validation(self):
        plan = planner.classify_paths(["gradle/libs.versions.toml"])
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertEqual(plan["mode"], "broad")

    def test_app_build_inputs_keep_all_app_checks_and_local_media_contracts(self):
        for path in (
            "composeApp/build.gradle.kts", "androidApp/build.gradle.kts",
            "baselineProfile/build.gradle.kts", "gradle/wrapper/gradle-wrapper.properties",
            "buildSrc/src/main/kotlin/com/nuvio/build/KotlinStringLiteral.kt",
            "buildSrc/build.gradle.kts", "buildSrc/settings.gradle.kts",
        ):
            with self.subTest(path=path):
                for paths in ([path], [path, "scripts/tests/test-media3-build-pipeline-contract.sh"]):
                    plan = planner.classify_paths(paths, base_ref="main-build-testing")
                    self.assertEqual(plan["mode"], "app-build")
                    self.assertEqual({k for k in planner.LANE_KEYS if not plan[k]},
                                     {"run_media3_source_tests"})
                for base in ("enhanced", ""):
                    self.assertTrue(all(planner.classify_paths([path], base_ref=base)[k]
                                        for k in planner.LANE_KEYS))

    def test_app_build_route_is_closed_to_every_other_input(self):
        app = "composeApp/build.gradle.kts"
        for other in (
            "gradle/libs.versions.toml", "settings.gradle.kts", "gradle.properties",
            "gradle/wrapper/gradle-wrapper.jar", ".github/gradle/maven-central-mirror.init.gradle",
            "tools/media3/patches/fix.patch", "tools/media3/manifest/1.11.1.json",
            ".github/workflows/test-media3-source-patches.yml", "native/Cargo.lock",
            "scripts/tests/test-media3-build-pipeline-contract.sh.bak",
            "buildSrc/src/main/kotlin/com/nuvio/build/Unknown.kt", app + "\n",
            "composeApp/src/commonMain/kotlin/Feature.kt", "unknown",
        ):
            with self.subTest(other=other):
                plan = planner.classify_paths([app, other], base_ref="main-build-testing")
                self.assertTrue(all(plan[k] for k in planner.LANE_KEYS))
        for override in ({"diff_error": "missing"}, {"force_all": True}):
            plan = planner.classify_paths([app], base_ref="main-build-testing", **override)
            self.assertTrue(all(plan[k] for k in planner.LANE_KEYS))
        contract = "scripts/tests/test-media3-build-pipeline-contract.sh"
        contract_only = planner.classify_paths([contract], base_ref="main-build-testing")
        self.assertTrue(contract_only["run_media3_source_tests"])

    def test_app_build_route_executes_media3_local_contracts(self):
        workflow = (ROOT / ".github/workflows/android-startup-benchmark-contract.yml").read_text()
        self.assertIn("mode: ${{ steps.validation-plan.outputs.mode }}", workflow)
        block = workflow.split("Validate app build against pinned Media3 contracts")[1].split("      - name:")[0]
        self.assertIn("if: needs.plan.outputs.mode == 'app-build'", block)
        self.assertIn("set -euo pipefail", block)
        self.assertNotIn("continue-on-error", block)
        source = (ROOT / ".github/workflows/test-media3-source-patches.yml").read_text()
        before_checkout = source.split("Checkout pinned custom Media3 source")[0]
        for line in before_checkout.splitlines():
            if line.strip().startswith("sh "):
                self.assertIn(line.strip(), block if "test-media3-build-pipeline-contract.sh" not in line else workflow)
        self.assertIn("python3 scripts/ci/summarize-media3-junit.py --self-test", block)

    def test_baseline_profile_change_runs_profile_and_contract_checks_only(self):
        plan = planner.classify_paths([
            "baselineProfile/src/main/kotlin/com/nuvio/profile/NuvioBaselineProfile.kt"
        ])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertTrue(plan["run_profile_variants"])
        self.assertTrue(plan["run_benchmark_contracts"])

    def test_exact_official_exoplayer_inputs_route_full_host_contract_without_custom_source(self):
        def enabled(paths, base="main-build-testing"):
            plan = planner.classify_paths(paths, base_ref=base)
            return {key for key in planner.LANE_KEYS if plan[key]}
        expected = {"run_full_debug", "run_host_regression", "run_benchmark_contracts"}
        self.assertTrue(planner.OFFICIAL_EXOPLAYER_INPUTS)
        self.assertTrue(planner.OFFICIAL_EXOPLAYER_CONTRACTS)
        for path in planner.OFFICIAL_EXOPLAYER_INPUTS:
            with self.subTest(path=path):
                self.assertEqual(expected, enabled([path]))
                for base in ("", "enhanced"):
                    self.assertEqual(set(planner.LANE_KEYS), enabled([path], base))
        for path in planner.OFFICIAL_EXOPLAYER_CONTRACTS:
            self.assertEqual({"run_benchmark_contracts"}, enabled([path]))
        for path in planner.OFFICIAL_EXOPLAYER_SHARED_INPUTS:
            self.assertEqual(set(planner.LANE_KEYS), enabled([path]))
        self.assertEqual(set(planner.LANE_KEYS), enabled([
            "tools/media3/official-exoplayer/unknown-new-input.py",
            "tools/media3/official-exoplayer/publication.sha256",
        ]))
        mixed = ["tools/media3/official-exoplayer/publication.sha256", "composeApp/src/androidPlaystore/Store.kt"]
        self.assertEqual(expected | {"run_playstore_debug"}, enabled(mixed))

    def test_media3_patch_change_runs_patch_tests_but_not_mobile_apk_builds(self):
        plan = planner.classify_paths([
            "tools/media3/patches/1.11.1/0025-example.patch",
            "tools/media3/manifest/1.11.1.json",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_maven_central_mirror_init_script_runs_media3_source_validation_only(self):
        plan = planner.classify_paths([
            ".github/gradle/maven-central-mirror.init.gradle"
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        for lane in (
            "run_full_debug",
            "run_playstore_debug",
            "run_host_regression",
            "run_benchmark_contracts",
            "run_profile_variants",
        ):
            self.assertFalse(plan[lane], lane)

    def test_media3_documentation_change_does_not_rebuild_or_retest(self):
        plan = planner.classify_paths([
            "docs/engineering/media3-custom-aar-provenance.md"
        ])
        self.assertFalse(plan["run_media3_source_tests"])
        self.assertFalse(plan["run_full_debug"])

    def test_media3_patch_markdown_does_not_trigger_source_validation(self):
        plan = planner.classify_paths([
            "tools/media3/patches/1.11.1/README.md"
        ])
        for lane in planner.LANE_KEYS:
            self.assertFalse(plan[lane], lane)
        self.assertEqual(plan["mode"], "scoped")

    def test_patched_ui_bootstrap_and_local_maven_metadata_use_media3_lane(self):
        plan = planner.classify_paths([
            "tools/media3/prepare-patched-ui-for-app-build.sh",
            "tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.pom",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        for lane in (
            "run_full_debug",
            "run_playstore_debug",
            "run_host_regression",
            "run_benchmark_contracts",
            "run_profile_variants",
        ):
            self.assertFalse(plan[lane], lane)

    def test_media3_native_build_and_cpp_contract_inputs_use_media3_lane(self):
        plan = planner.classify_paths([
            "tools/media3/build-ffmpeg-6.1.sh",
            "tools/media3/prepare-native-dependencies.sh",
            "tools/media3/tests/downmix_math_test.cc",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])

    def test_ffmpeg_9_1_native_builder_and_patch_inputs_use_media3_lane(self):
        plan = planner.classify_paths([
            "tools/media3/build-ffmpeg-9.1.sh",
            "tools/media3/apply-ffmpeg-9.1-patches.sh",
            "tools/media3/ffmpeg-patches/9.1/0001-example.patch",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        for lane in (
            "run_full_debug",
            "run_playstore_debug",
            "run_host_regression",
            "run_benchmark_contracts",
            "run_profile_variants",
        ):
            self.assertFalse(plan[lane], lane)

    def test_unknown_implementation_path_runs_every_lane(self):
        plan = planner.classify_paths(["tools/unclassified/new-build-tool.py"])
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertEqual(plan["mode"], "fail-open")

    def test_draft_pr_suppresses_every_expensive_lane(self):
        plan = planner.classify_paths(
            ["gradle/libs.versions.toml", "composeApp/src/commonMain/App.kt"],
            draft=True,
        )
        for lane in planner.LANE_KEYS:
            self.assertFalse(plan[lane], lane)
        self.assertEqual(plan["mode"], "draft")

    def test_diff_failure_fails_open(self):
        plan = planner.classify_paths([], diff_error="git diff failed")
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertIn("git diff failed", plan["reason"])

    def test_empty_changed_file_list_fails_open(self):
        plan = planner.classify_paths([])
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertEqual(plan["mode"], "fail-open")

    def test_changed_paths_splits_nul_delimited_filenames(self):
        completed = planner.subprocess.CompletedProcess(
            args=[], returncode=0, stdout=b"first.py\0second.py\0", stderr=b""
        )
        with patch.object(planner.subprocess, "run", return_value=completed):
            paths = planner.changed_paths("base-sha", "head-sha")
        self.assertEqual(paths, ["first.py", "second.py"])

    def test_control_characters_in_paths_and_errors_are_escaped(self):
        plan = planner.classify_paths(
            ["tools/unclassified/unsafe\nrun_full_debug=false.py"],
            diff_error="git diff failed\nrun_playstore_debug=false",
        )
        self.assertEqual(plan["mode"], "fail-open")
        self.assertNotIn("\n", plan["reason"])
        self.assertNotIn("\n", plan["changed_paths"][0])
        self.assertIn("\\x0a", plan["reason"])
        self.assertIn("\\x0a", plan["changed_paths"][0])

    def test_android_host_test_changes_run_host_regression_without_apk_build(self):
        plan = planner.classify_paths([
            "composeApp/src/androidHostTest/kotlin/com/nuvio/app/PlayerTest.kt"
        ])
        self.assertTrue(plan["run_host_regression"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_benchmark_workflow_yaml_change_runs_contracts_without_profile_builds(self):
        plan = planner.classify_paths([
            ".github/workflows/android-startup-profile-benchmark.yml"
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_profile_variants"])

    def test_startup_profile_runner_implementation_change_runs_profile_variants(self):
        plan = planner.classify_paths([
            "scripts/run-android-startup-profile-benchmark.sh"
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertTrue(plan["run_profile_variants"])

    def test_paired_analysis_is_host_only_but_instrumentation_keeps_profile_builds(self):
        def lanes(*paths):
            plan = planner.classify_paths(list(paths), base_ref="main-build-testing")
            return {key for key in planner.LANE_KEYS if plan[key]}

        analysis = "benchmarks/android/decision.py"
        self.assertEqual(lanes(analysis), {"run_benchmark_contracts"})
        self.assertEqual(lanes(analysis, "baselineProfile/src/main/java/PairedHomeBenchmark.java"),
                         {"run_profile_variants", "run_benchmark_contracts"})
        self.assertEqual(lanes(analysis, "benchmarks/android/unclassified.py"), set(planner.LANE_KEYS))
        workflow = (ROOT / ".github/workflows/android-startup-benchmark-contract.yml").read_text()
        self.assertIn("python3 -B -m unittest discover -s benchmarks/android", workflow)

    def test_paired_evidence_snapshot_is_exact_main_only_analysis_input(self):
        path = "benchmarks/android/test_evidence_snapshot.py"
        java = "baselineProfile/src/main/java/com/nuvio/android/baselineprofile/PairedHomeBenchmark.java"
        app = "composeApp/src/commonMain/kotlin/com/nuvio/app/Home.kt"

        def lanes(*paths, base="main-build-testing"):
            plan = planner.classify_paths(list(paths), base_ref=base)
            return {key for key in planner.LANE_KEYS if plan[key]}

        self.assertEqual(lanes(path), {"run_benchmark_contracts"})
        for base in ("", "enhanced"):
            with self.subTest(base=base):
                self.assertEqual(lanes(path, base=base), set(planner.LANE_KEYS))
        self.assertEqual(lanes(path + ".new"), set(planner.LANE_KEYS))
        self.assertEqual(lanes(path, "benchmarks/android/test_new.py"), set(planner.LANE_KEYS))
        self.assertEqual(lanes(path, java), {"run_profile_variants", "run_benchmark_contracts"})
        self.assertEqual(lanes(path, java, app), lanes(java, app) | {"run_benchmark_contracts"})
        self.assertTrue({"run_full_debug", "run_host_regression", "run_profile_variants"} <= lanes(path, java, app))

    def test_macrobenchmark_contract_tests_and_validator_do_not_build_apks(self):
        plan = planner.classify_paths([
            "scripts/tests/test-android-macrobenchmark-domain-ranges.py",
            "scripts/tests/test-android-macrobenchmark-sampled-metrics.py",
            "scripts/validate-android-macrobenchmark-json.py",
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])
        self.assertFalse(plan["run_media3_source_tests"])

    def test_media3_workflow_changes_run_media3_tests_and_contracts(self):
        plan = planner.classify_paths([
            ".github/workflows/build-media3-custom-aars.yml",
            ".github/workflows/test-media3-source-patches.yml",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_host_regression_workflow_change_runs_host_and_contract_validation(self):
        plan = planner.classify_paths([
            ".github/workflows/android-host-regression.yml"
        ])
        self.assertTrue(plan["run_host_regression"])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_application_jdk_pin_change_requires_every_app_lane(self):
        for path in (".github/actions/android-java27/action.yml", "scripts/ci/download-android-jdk27.sh"):
            with self.subTest(path=path):
                plan = planner.classify_paths([path], base_ref="main-build-testing")
                self.assertEqual({k for k in planner.LANE_KEYS if not plan[k]}, {"run_media3_source_tests"})
                mixed = planner.classify_paths([path, "native/Cargo.lock"], base_ref="main-build-testing")
                self.assertTrue(all(mixed[k] for k in planner.LANE_KEYS))

    def test_pr_workflow_change_runs_contract_validation_without_android_builds(self):
        plan = planner.classify_paths([
            ".github/workflows/pr-full-debug-build.yml",
            ".github/actions/pr-validation-plan/action.yml",
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])
        self.assertFalse(plan["run_media3_source_tests"])

    def test_android_workflow_contract_scripts_do_not_trigger_app_builds(self):
        for path in (
            "scripts/tests/test-android-host-pr-invocation.sh",
            "scripts/tests/test-android-home-scroll-benchmark.sh",
        ):
            with self.subTest(path=path):
                plan = planner.classify_paths([path])
                self.assertTrue(plan["run_benchmark_contracts"])
                self.assertFalse(plan["run_full_debug"])
                self.assertFalse(plan["run_playstore_debug"])
                self.assertFalse(plan["run_host_regression"])
                self.assertFalse(plan["run_profile_variants"])
                self.assertFalse(plan["run_media3_source_tests"])

    def test_known_contract_tests_select_only_the_workflow_checks(self):
        for name in (
            "test-cargo-ndk-setup.sh",
            "test-kotlin-compile-metrics.py",
            "test-pr-host-regression-wiring.py",
            "test-pr-validation-media-cache.py",
            "test-pr-validation-ios.py",
            "test-apk-provenance.py",
        ):
            with self.subTest(name=name):
                plan = planner.classify_paths([
                    ".github/workflows/pr-full-debug-build.yml",
                    f"scripts/tests/{name}",
                ], base_ref="main-build-testing")
                self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                                 {"run_benchmark_contracts"})

    def test_integration_only_fixtures_have_executable_contract_coverage(self):
        def read(path):
            return (ROOT / path).read_text(encoding="utf-8")

        workflow = read(".github/workflows/android-startup-benchmark-contract.yml")
        phone = read("scripts/tests/test-nuvio-phone-benchmark.sh")
        startup = read("scripts/tests/test-android-startup-initialization.sh")
        self.assertIn("sh scripts/tests/test-nuvio-phone-benchmark.sh", workflow)
        self.assertIn('sh "$SCRIPT_DIR/tests/test-android-startup-initialization.sh"', phone)
        for name in (
            "test-android-baseline-profile.sh",
            "test-android-ui-automator-stale-retry.sh",
            "test-home-poster-style-propagation.sh",
            "test-library-provider-order-key-memoization.sh",
            "test-library-vertical-row-window.sh",
            "test-live-tv-channel-grid-allocation.sh",
            "test-stream-search-index-cache.sh",
            "test-android-app-icon-initialization.sh",
            "test-android-artwork-memory-lifecycle.sh",
        ):
            with self.subTest(name=name):
                path = f"scripts/tests/{name}"
                self.assertTrue(f'sh "$SCRIPT_DIR/tests/{name}"' in phone or
                                f'sh "$ROOT_DIR/{path}"' in startup)
                plan = planner.classify_paths([path], base_ref="main-build-testing")
                self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                                 {"run_benchmark_contracts"})
                for base in ("", "enhanced"):
                    broad = planner.classify_paths([path], base_ref=base)
                    self.assertTrue(all(broad[key] for key in planner.LANE_KEYS))

    def test_fixture_edits_never_suppress_source_validation(self):
        fixture = "scripts/tests/test-library-vertical-row-window.sh"
        for other in ("composeApp/src/commonMain/kotlin/Home.kt", "androidApp/src/full/res/icon.xml",
                      fixture + ".new", "gradle/libs.versions.toml", "native/Cargo.toml"):
            with self.subTest(other=other):
                source = planner.classify_paths([other], base_ref="main-build-testing")
                mixed = planner.classify_paths([fixture, other], base_ref="main-build-testing")
                self.assertTrue(mixed["run_benchmark_contracts"])
                self.assertTrue(all(mixed[k] for k in planner.LANE_KEYS if source[k]))

    def test_contract_files_cannot_mask_native_inputs_or_unknown_tests(self):
        for other in ("native/Cargo.lock", "scripts/tests/test-pr-validation-unknown.py"):
            with self.subTest(other=other):
                plan = planner.classify_paths(["scripts/tests/test-pr-host-regression-wiring.py", other], base_ref="main-build-testing")
                self.assertTrue(all(plan[key] for key in planner.LANE_KEYS))

    def test_contract_files_preserve_distribution_selection(self):
        plan = planner.classify_paths([
            "scripts/tests/test-pr-host-regression-wiring.py",
            "composeApp/src/androidFull/kotlin/com/nuvio/app/Feature.kt",
        ], base_ref="main-build-testing")
        self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                         {"run_benchmark_contracts", "run_full_debug"})

    def test_only_exact_build_logic_tests_use_their_owning_host_job(self):
        host = (ROOT / ".github/workflows/android-host-regression.yml").read_text()
        self.assertIn("./gradlew -p buildSrc test", host)
        fixtures = ["buildSrc/src/test/kotlin/com/nuvio/build/BuildLogicBytecodeTest.kt",
                    "buildSrc/src/test/kotlin/com/nuvio/build/KotlinStringLiteralTest.kt"]
        for paths in (fixtures, fixtures[:1], fixtures[1:]):
            plan = planner.classify_paths(paths, base_ref="main-build-testing")
            self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                             {"run_host_regression", "run_benchmark_contracts"})
            for other in (paths[0] + ".new", "buildSrc/src/test/kotlin/Unknown.kt",
                          "buildSrc/src/main/kotlin/com/nuvio/build/KotlinStringLiteral.kt",
                          "native/Cargo.toml", "composeApp/src/commonMain/kotlin/Example.kt"):
                mixed = planner.classify_paths([*paths, other], base_ref="main-build-testing")
                self.assertTrue(all(mixed[key] for key in planner.LANE_KEYS))
            for base in ("", "enhanced"):
                plan = planner.classify_paths(paths, base_ref=base)
                self.assertTrue(all(plan[key] for key in planner.LANE_KEYS))

    def test_host_only_instrumentation_keeps_full_host_validation(self):
        for path in (
            "scripts/ci/prepare-host-runtime-properties.py",
            "scripts/gradle/host-test-outcome.init.gradle",
            "scripts/tests/test-host-task-outcome-init.sh",
            "scripts/tests/check-host-test-baseline.py",
            "scripts/tests/known-host-test-failures.txt",
            "scripts/tests/test-android-host-junit-summary.sh",
            "scripts/summarize-android-host-test-results.py",
        ):
            with self.subTest(path=path):
                plan = planner.classify_paths([path], base_ref="main-build-testing")
                self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                                 {"run_host_regression", "run_benchmark_contracts"})
                for base_ref in ("enhanced", "", "another-branch"):
                    plan = planner.classify_paths([path], base_ref=base_ref)
                    self.assertTrue(all(plan[key] for key in planner.LANE_KEYS))

    def test_host_runtime_helper_does_not_mask_other_inputs(self):
        helper = "scripts/ci/prepare-host-runtime-properties.py"
        plan = planner.classify_paths([helper, "composeApp/src/commonMain/kotlin/Foo.kt"],
                                      base_ref="main-build-testing")
        self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                         {"run_full_debug", "run_host_regression", "run_benchmark_contracts"})
        plan = planner.classify_paths([helper, "native/Cargo.lock"],
                                      base_ref="main-build-testing")
        self.assertTrue(all(plan[key] for key in planner.LANE_KEYS))

    def test_host_instrumentation_does_not_mask_app_or_unknown_inputs(self):
        host = "scripts/gradle/host-test-outcome.init.gradle"
        for other in ("native/Cargo.lock", "scripts/gradle/unknown.init.gradle",
                      "scripts/tests/test-host-task-outcome-unknown.sh"):
            with self.subTest(other=other):
                plan = planner.classify_paths([host, other], base_ref="main-build-testing")
                self.assertTrue(all(plan[key] for key in planner.LANE_KEYS))
        plan = planner.classify_paths([host, "composeApp/src/commonMain/kotlin/Foo.kt"],
                                      base_ref="main-build-testing")
        self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                         {"run_full_debug", "run_host_regression", "run_benchmark_contracts"})
        plan = planner.classify_paths([host, "composeApp/src/androidFull/kotlin/Foo.kt"],
                                      base_ref="main-build-testing")
        self.assertEqual({key for key in planner.LANE_KEYS if plan[key]},
                         {"run_full_debug", "run_host_regression", "run_benchmark_contracts"})

    def test_contract_optimization_requires_the_integration_target(self):
        for base_ref in ("enhanced", "", "another-branch"):
            with self.subTest(base_ref=base_ref):
                plan = planner.classify_paths(
                    ["scripts/tests/test-pr-host-regression-wiring.py"], base_ref=base_ref
                )
                self.assertTrue(all(plan[key] for key in planner.LANE_KEYS))

    def test_validation_planner_change_runs_contract_validation_without_android_builds(self):
        plan = planner.classify_paths([
            "scripts/ci/pr-validation-plan.py",
            "scripts/tests/test-pr-validation-plan.py",
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])
        self.assertFalse(plan["run_media3_source_tests"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
