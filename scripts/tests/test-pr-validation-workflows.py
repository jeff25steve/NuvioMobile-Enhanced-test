#!/usr/bin/env python3
"""Static contracts for Nuvio's PR validation Actions workflows."""

import hashlib
import os
import pathlib
import platform
import re
import subprocess
import tempfile
import textwrap
import unittest

ROOT = pathlib.Path(os.environ.get("NUVIO_REPO_ROOT", pathlib.Path(__file__).resolve().parents[2]))


def read(relative_path: str) -> str:
    return (ROOT / relative_path).read_text(encoding="utf-8")


class PrValidationWorkflowTests(unittest.TestCase):
    def test_full_workflow_gates_draft_and_preserves_broad_distribution_builds(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        self.assertIn("ready_for_review", workflow)
        self.assertIn("converted_to_draft", workflow)
        self.assertIn("python3 scripts/ci/pr-validation-plan.py", workflow)
        self.assertIn("needs: plan", workflow)
        self.assertIn("run_full_debug", workflow)
        self.assertIn("run_playstore_debug", workflow)
        self.assertIn(":androidApp:assembleFullDebug", workflow)
        self.assertIn(":androidApp:assemblePlaystoreDebug", workflow)
        self.assertIn("run_profile_variants", workflow)
        self.assertIn("cache-read-only: ${{ github.ref != 'refs/heads/main-build-testing' }}", workflow)
        self.assertIn("cache-encryption-key: ${{ !(github.event_name == 'workflow_dispatch' && inputs.benchmark_scope == 'native-prime' && github.ref == 'refs/heads/main-build-testing' && github.repository == 'jeff25steve/NuvioMobile-Enhanced-test' && needs.plan.result == 'success' && needs.plan.outputs.mode == 'native-cache-prime') && secrets.GRADLE_ENCRYPTION_KEY || '' }}", workflow)

    def test_full_build_waits_for_pinned_sdk_and_tools_before_gradle_use(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        before, group = workflow.split("\n      - parallel:\n", 1)
        group, after = group.split("\n      - name: ", 1)
        self.assertIn("Set up Java 21", before)
        self.assertIn("Install Android SDK 36", before)
        self.assertIn("Install pinned application NDK", group)
        self.assertIn("run: bash native/android/ensure-ndk.sh", group)
        self.assertIn("uses: gradle/actions/setup-gradle@v6", group)
        self.assertIn("uses: ./.github/actions/android-rust", group)
        self.assertEqual(group.count("if: needs.plan.result == 'success'"), 3)
        self.assertNotIn("continue-on-error", group)
        self.assertIn("prepare-patched-ui-for-app-build.sh", after)
        self.assertIn(":androidApp:assembleFullDebug", after)

    def test_store_only_workflow_does_not_duplicate_shared_builds(self):
        workflow = read(".github/workflows/pr-playstore-debug-build.yml")
        # PRs already have a trusted plan in the shared APK workflow.
        self.assertNotIn("pull_request:", workflow)
        self.assertIn("workflow_dispatch:", workflow)
        self.assertNotIn("  plan:", workflow)
        shared = read(".github/workflows/pr-full-debug-build.yml")
        self.assertIn("types: [opened, synchronize, reopened, ready_for_review, converted_to_draft]", shared)
        self.assertIn("run_playstore_debug: ${{ steps.validation-plan.outputs.run_playstore_debug }}", shared)
        self.assertIn(":androidApp:assemblePlaystoreDebug", workflow)

    def test_default_known_manual_entry_qualifies_store_without_duplicate_debug_or_host(self):
        full = read(".github/workflows/pr-full-debug-build.yml")
        called = read(".github/workflows/android-startup-profile-benchmark.yml")
        store = read(".github/workflows/pr-playstore-debug-build.yml")
        self.assertIn("default: playstore", full)
        self.assertIn("options: [debug, playstore, full, both, native-prime]", full)
        manual = full.split("  on-demand-benchmark:", 1)[1].split("\n  plan:", 1)[0]
        self.assertIn("github.event_name == 'workflow_dispatch'", manual)
        self.assertIn("(inputs.benchmark_scope || 'playstore') != 'debug'", manual)
        self.assertIn("uses: ./.github/workflows/android-startup-profile-benchmark.yml", manual)
        self.assertIn("scope: ${{ inputs.benchmark_scope || 'playstore' }}", manual)
        self.assertIn("actions: read", manual)
        self.assertIn("secrets: inherit", manual)
        plan = full.split("\n  plan:", 1)[1].split("\n  android-host-regression:", 1)[0]
        self.assertIn("github.event_name != 'workflow_dispatch' || (inputs.benchmark_scope || 'playstore') == 'debug'", plan)
        debug = full.split("\n  full-debug-build:", 1)[1].split("\n    steps:", 1)[0]
        self.assertIn("github.event_name != 'workflow_dispatch' || (inputs.benchmark_scope || 'playstore') == 'debug'", debug)
        self.assertIn("needs: [preflight, host-tests]", called)
        self.assertIn("workflow_call:", called)
        self.assertIn("matrix: ${{ fromJSON(needs.preflight.outputs.matrix) }}", called)
        self.assertIn("if: github.ref == 'refs/heads/main-build-testing'", called)
        self.assertIn("if: github.ref != 'refs/heads/main-build-testing'", called)
        self.assertLess(called.index("Reject unsupported benchmark ref"), called.index("      - name: Checkout"))
        self.assertIn("distribution_scope=$BUNDLE_SCOPE", called)
        for marker in ('"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify "$apk"',
                       'archive: false', 'id: upload-playstore',
                       '--apk "playstore-debug=$apk" --uploaded-sha256 "playstore-debug=$PLAYSTORE_DIGEST"',
                       'Upload APK provenance manifest'):
            self.assertIn(marker, store)
        self.assertIn("needs: store-manual-host", store)
        self.assertIn("if: needs.store-manual-host.result != 'success'", store)
        self.assertIn("Reject failed manual host regression", store)

    def test_native_cache_prime_remains_manual_main_only_and_not_an_apk_gate(self):
        full = read(".github/workflows/pr-full-debug-build.yml")
        self.assertNotIn("\n  push:", full)
        manual = full.split("  on-demand-benchmark:", 1)[1].split("\n  plan:", 1)[0]
        self.assertIn("inputs.benchmark_scope != 'native-prime'", manual)
        host = full.split("\n  android-host-regression:", 1)[1].split("\n  full-debug-build:", 1)[0]
        self.assertIn("needs.plan.outputs.mode != 'native-cache-prime'", host)
        job = full.split("\n  full-debug-build:", 1)[1]
        self.assertIn("Prime four-ABI Rust cache (not APK validation)", job)
        self.assertIn("'Execute selected APK builds'", job)
        self.assertEqual(full.count("name: Build fullDebug APK\n"), 1)
        self.assertIn("  required-apk-verdict:", full)
        self.assertIn("cache-write-only: ${{ github.event_name == 'workflow_dispatch' && inputs.benchmark_scope == 'native-prime' && github.ref == 'refs/heads/main-build-testing' && github.repository == 'jeff25steve/NuvioMobile-Enhanced-test' && needs.plan.result == 'success' && needs.plan.outputs.mode == 'native-cache-prime' }}", job)
        self.assertIn("cache-cleanup: ${{ github.event_name == 'workflow_dispatch' && inputs.benchmark_scope == 'native-prime' && github.ref == 'refs/heads/main-build-testing' && github.repository == 'jeff25steve/NuvioMobile-Enhanced-test' && needs.plan.result == 'success' && needs.plan.outputs.mode == 'native-cache-prime' && 'never' || 'on-success' }}", job)
        self.assertIn("github.ref != 'refs/heads/main-build-testing'", job)
        prime = job.split("      - name: Prime the public four-ABI Rust build cache", 1)[1].split("\n      # Build only", 1)[0]
        for marker in (
            "github.event_name == 'workflow_dispatch' && inputs.benchmark_scope == 'native-prime' && github.ref == 'refs/heads/main-build-testing' && github.repository == 'jeff25steve/NuvioMobile-Enhanced-test'",
            '[[ "$GITHUB_EVENT_NAME" == workflow_dispatch && "$GITHUB_REPOSITORY" == jeff25steve/NuvioMobile-Enhanced-test ]]',
            'git rev-parse HEAD',
            'git ls-remote --exit-code origin refs/heads/main-build-testing',
            "python3 scripts/ci/prepare-host-runtime-properties.py",
            "./gradlew :androidApp:buildRust -Pnuvio.android.distribution=full",
            "--build-cache --no-configuration-cache",
            "bash scripts/ci/verify-four-abi-rust-output.sh androidApp/build/cargo/jniLibs",
        ):
            self.assertIn(marker, prime)
        for forbidden in ("assembleFull", "assemblePlaystore", "secrets.", "upload-artifact", "api.nuvio.tv"):
            self.assertNotIn(forbidden, prime)
        for marker in (
            "Prepare runtime properties", "Build Full debug APK", "Upload Full debug APK",
            "Build Play Store debug APK on the shared runner", "Upload Play Store debug APK",
            "Build Full Macrobenchmark instrumentation APK", "Build Full profile-capture APK pair",
            "Build Play Store Macrobenchmark instrumentation APK", "Build Play Store profile-capture APK pair",
            "Summarize Kotlin compiler phase costs", "Verify packaged diagnostics environments",
            "Verify both Macrobenchmark instrumentation APK variants", "Upload Macrobenchmark instrumentation APKs",
            "Generate APK provenance manifest", "Verify generated APK provenance against built files",
            "Upload APK provenance manifest",
        ):
            step = job.split(f"      - name: {marker}\n", 1)[1].split("\n      - name:", 1)[0]
            self.assertIn("needs.plan.outputs.mode != 'native-cache-prime'", step.splitlines()[0], marker)

    def test_required_apk_verdict_contract_executes_actual_inline_shell(self):
        result = subprocess.run(
            ["python3", str(ROOT / "scripts/tests/test-pr-required-apk-gate.py")],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_parallel_profile_group_contract_executes_actual_signing_verifier(self):
        result = subprocess.run(
            ["python3", str(ROOT / "scripts/tests/test-pr-parallel-profile-group.py")],
            capture_output=True, text=True, timeout=60,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_native_cache_prime_plan_no_required_lanes_and_rejects_nonmain(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        classifier = workflow.split("      - name: Classify this PR's validation requirements", 1)[1].split("\n  # The startup contract", 1)[0]
        script = textwrap.dedent(classifier.split("        run: |\n", 1)[1])
        with tempfile.TemporaryDirectory() as directory:
            output = pathlib.Path(directory, "outputs")
            for ref, event, repository in (("refs/heads/another", "workflow_dispatch", "jeff25steve/NuvioMobile-Enhanced-test"), ("refs/heads/main-build-testing", "pull_request", "jeff25steve/NuvioMobile-Enhanced-test"), ("refs/heads/main-build-testing", "workflow_dispatch", "other/repo")):
                env = dict(os.environ, NATIVE_CACHE_PRIME="true", EVENT_NAME=event, GITHUB_REF=ref, GITHUB_REPOSITORY=repository, GITHUB_OUTPUT=str(output))
                result = subprocess.run(["bash", "-c", script], env=env, capture_output=True)
                self.assertNotEqual(0, result.returncode)
                self.assertFalse(output.exists())
            env = dict(os.environ, NATIVE_CACHE_PRIME="true", EVENT_NAME="workflow_dispatch", GITHUB_REF="refs/heads/main-build-testing", GITHUB_REPOSITORY="jeff25steve/NuvioMobile-Enhanced-test", GITHUB_OUTPUT=str(output))
            result = subprocess.run(["bash", "-c", script], env=env, capture_output=True)
            self.assertEqual(0, result.returncode, result.stderr)
            expected = {
                f"{lane}=false" for lane in (
                    "run_full_debug", "run_playstore_debug", "run_host_regression",
                    "run_benchmark_contracts", "run_profile_variants", "run_media3_source_tests",
                )
            } | {"mode=native-cache-prime"}
            self.assertEqual(expected, set(output.read_text().splitlines()))

    def test_native_raw_receipt_is_same_fixed_public_payload_in_prime_and_full(self):
        full = read(".github/workflows/pr-full-debug-build.yml")
        marker = "          # Public raw Gradle JNI outputs; compare separately from stripped APK entries.\n"
        self.assertEqual(full.count(marker), 2)
        prime = full.split("      - name: Prime the public four-ABI Rust build cache", 1)[1].split("\n      # Build only", 1)[0]
        build = full.split("      - name: Build Full debug APK\n", 1)[1].split("\n      - name: Upload Full debug APK", 1)[0]
        prime_receipt = prime.split(marker, 1)[1].rstrip()
        full_receipt = build.split(marker, 1)[1].split('\n          apk="', 1)[0].rstrip()
        call = "          bash scripts/ci/verify-four-abi-rust-output.sh androidApp/build/cargo/jniLibs"
        self.assertEqual(prime_receipt, call)
        self.assertEqual(full_receipt, call)
        self.assertLess(prime.index("./gradlew :androidApp:buildRust"), prime.index(marker))
        self.assertLess(build.index("./gradlew :androidApp:assembleFullDebug"), build.index(marker))
        self.assertLess(build.index(marker), build.index("apksigner"))
        script = ROOT / "scripts/ci/verify-four-abi-rust-output.sh"
        abis = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        relative = pathlib.Path("androidApp/build/cargo/jniLibs")
        with tempfile.TemporaryDirectory() as directory:
            base = pathlib.Path(directory)
            def fixture():
                root = pathlib.Path(tempfile.mkdtemp(dir=base))
                paths = [root / relative / abi / "libaiostreams_native.so" for abi in abis]
                for abi, path in zip(abis, paths):
                    path.parent.mkdir(parents=True)
                    path.write_bytes(abi.encode())
                return root, paths

            def run(root, argument=relative):
                return subprocess.run(["bash", str(script), str(argument)], cwd=root, capture_output=True, text=True)

            def reject(root, argument=relative):
                result = run(root, argument)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(result.stdout, "", "invalid inventory must not publish a partial receipt")
                self.assertEqual(result.stderr, "Invalid four-ABI Rust JNI output inventory.\n")

            root, paths = fixture()
            result = run(root)
            self.assertEqual(result.returncode, 0, result.stderr)
            expected = ["NUVIO_RAW_RUST_JNI_SHA256_V1"] + [
                f"{hashlib.sha256(abi.encode()).hexdigest()}  {path.relative_to(root)}"
                for abi, path in zip(abis, paths)
            ]
            self.assertEqual(result.stdout.splitlines(), expected)

            for mutation in ("missing", "empty", "wrong-type", "extra-lib", "nested", "hidden-root", "extra-abi", "hidden-abi", "newline-entry"):
                with self.subTest(mutation=mutation):
                    root, paths = fixture()
                    if mutation == "missing":
                        paths[0].unlink()
                    elif mutation == "empty":
                        paths[0].write_bytes(b"")
                    elif mutation == "wrong-type":
                        paths[0].unlink()
                        paths[0].mkdir()
                    elif mutation == "extra-lib":
                        (paths[0].parent / "libextra.so").write_bytes(b"unexpected")
                    elif mutation == "nested":
                        (paths[0].parent / "nested").mkdir()
                    elif mutation == "hidden-root":
                        (root / relative / ".unexpected").write_bytes(b"unexpected")
                    elif mutation == "extra-abi":
                        (root / relative / "riscv64").mkdir()
                    elif mutation == "hidden-abi":
                        (paths[0].parent / ".unexpected").write_bytes(b"unexpected")
                    else:
                        (paths[0].parent / "\n").write_bytes(b"unexpected")
                    reject(root)

            root, paths = fixture()
            reject(root, relative.parent / "not-jniLibs")
            paths[0].unlink()
            paths[0].symlink_to(paths[1])
            reject(root)

            root, paths = fixture()
            paths[0].unlink()
            paths[0].parent.rmdir()
            paths[0].parent.symlink_to(paths[1].parent, target_is_directory=True)
            reject(root)

            root, paths = fixture()
            outside = base / "outside-sentinel"
            outside.write_text("untouched")
            (paths[0].parent / "nested-link").symlink_to(outside)
            reject(root)
            self.assertEqual(outside.read_text(), "untouched")

            for ancestor in ("jniLibs", "cargo", "build"):
                with self.subTest(symlink=ancestor):
                    root, paths = fixture()
                    selected = {
                        "jniLibs": root / relative,
                        "cargo": root / relative.parent,
                        "build": root / relative.parent.parent,
                    }[ancestor]
                    moved = selected.with_name(selected.name + "-real")
                    selected.rename(moved)
                    selected.symlink_to(moved, target_is_directory=True)
                    reject(root)
                    self.assertTrue(moved.is_dir())

    def test_native_rust_output_validation_precedes_cacheable_task_success(self):
        app = read("androidApp/build.gradle.kts")
        task = app.split("@CacheableTask\nabstract class CargoNdkBuild", 1)[1].split("\nval native =", 1)[0]
        self.assertIn("@get:Input\n    abstract val abis: ListProperty<String>", task)
        self.assertIn("resetRustAndroidJniOutput(out)", task)
        self.assertNotIn("deleteRecursively()", task)
        self.assertLess(task.index("resetRustAndroidJniOutput(out)"), task.index("exec.exec {"))
        self.assertIn("validateRustAndroidJniOutputs(out, abis.get())", task)
        self.assertLess(task.index("exec.exec {"), task.index("validateRustAndroidJniOutputs(out, abis.get())"))
        self.assertIn('listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")', app)
        self.assertIn('listOf("arm64-v8a")', app)
        self.assertIn("val buildsArm64BenchmarkApks = requestedTaskNames.any", app)

    def test_manual_benchmark_reuses_only_explicit_same_run_verified_host_aar(self):
        host = read(".github/workflows/android-host-regression.yml")
        required = "success() && inputs.publish_patched_media3_ui && (github.event_name == 'push' || github.event_name == 'workflow_dispatch') && github.ref == 'refs/heads/main-build-testing'"
        for name in ("Verify patched Media3 UI AAR for benchmark publication", "Upload patched Media3 UI AAR"):
            step = host.split(f"      - name: {name}", 1)[1].split("\n      - name:", 1)[0]
            self.assertIn(required, step)
            self.assertNotIn("pull_request", step.split("\n", 2)[1])
        self.assertLess(host.index("Enforce no new Android host regression failures"), host.index("Verify patched Media3 UI AAR for benchmark publication"))
        self.assertLess(host.index("Verify patched Media3 UI AAR for benchmark publication"), host.index("Upload patched Media3 UI AAR"))
        caches = [line for line in host.splitlines() if "steps.media3-ui-cache.outputs.cache-hit" in line and "if:" in line]
        self.assertEqual(len(caches), 2)
        for condition in caches:
            self.assertIn("github.event_name == 'push'", condition)
            self.assertNotIn("workflow_dispatch", condition)

    def test_phone_and_result_contracts_are_independent_required_steps(self):
        workflow = read(".github/workflows/android-startup-benchmark-contract.yml")
        contract = workflow.split("\n  contracts:", 1)[1].split("\n  host-regression:", 1)[0]
        group = contract.split("\n      - parallel:\n", 1)[1]
        phone, results = group.split("          - name: ")[1:]
        self.assertIn("sh scripts/tests/test-nuvio-phone-benchmark.sh", phone)
        self.assertIn("sh scripts/tests/test-android-benchmark-bundle-assembly.sh", results)
        self.assertIn("bash scripts/tests/test-android-macrobenchmark-result-collection.sh", results)
        self.assertIn("set -euo pipefail", results)
        self.assertNotIn("continue-on-error", group)

    def test_startup_contract_and_host_regression_are_independent_lanes(self):
        workflow = read(".github/workflows/android-startup-benchmark-contract.yml")
        self.assertIn("python3 scripts/ci/pr-validation-plan.py", workflow)
        self.assertIn("run_benchmark_contracts", workflow)
        self.assertIn("run_host_regression", workflow)
        self.assertIn("needs: plan", workflow)
        self.assertIn("ready_for_review", workflow)

    def test_media3_source_tests_run_only_for_qualified_ready_prs(self):
        workflow = read(".github/workflows/test-media3-source-patches.yml")
        self.assertIn("pull_request:", workflow)
        self.assertIn("ready_for_review", workflow)
        self.assertIn("python3 scripts/ci/pr-validation-plan.py", workflow)
        self.assertIn("run_media3_source_tests", workflow)
        self.assertIn(":lib-common:test", workflow)
        self.assertIn(":lib-extractor:test", workflow)
        self.assertIn(":lib-exoplayer:test", workflow)
        self.assertIn("test-media3-custom-aar-compatibility.sh", workflow)
        self.assertIn("test-media3-aar-inventory.sh", workflow)
        self.assertIn("test-media3-mp4-prefetch-patch.sh", workflow)
        self.assertIn("needs: plan", workflow)

    def test_media3_ffmpeg_fate_runs_independently_without_reducing_validation(self):
        workflow = read(".github/workflows/test-media3-source-patches.yml")
        self.assertIn("\n  test-ffmpeg-fate:\n", workflow, "FATE must have its own independent job")
        jvm, fate = workflow.split("\n  test-ffmpeg-fate:\n", 1)
        jvm = jvm.split("\n  test-media3-jvm:\n", 1)[1]
        # Both independent jobs use the same validated plan and fail closed.
        for job in (jvm, fate):
            self.assertIn("needs: plan", job)
            self.assertIn("needs.plan.result != 'success'", job)
            self.assertIn("needs.plan.outputs.run_media3_source_tests == 'true'", job)
            self.assertIn("github.event.pull_request.draft == false", job)
            self.assertIn("runs-on: ubuntu-24.04", job)
            self.assertIn("Reject an invalid validation plan", job)
            self.assertIn("exit 1", job)
            self.assertIn("persist-credentials: false", job)
            self.assertNotIn("continue-on-error:", job)
        self.assertIn("Run FFmpeg renderer JVM policy regression", jvm)
        self.assertIn("Run common, extractor, UI and ExoPlayer host tests", jvm)
        self.assertNotIn("Run FFmpeg 9.1 TrueHD and Opus FATE regressions", jvm)
        for marker in (
            "Checkout pinned FFmpeg 9.1 decoder source",
            "Apply and inspect pinned FFmpeg decoder backports",
            "Verify FFmpeg 9.1 decoder patch idempotency",
            "Run FFmpeg 9.1 TrueHD and Opus FATE regressions",
            "fate-truehd-matroska-tail",
            "fate-opus-testvector02",
            "fate-opus-silk-lbrr-mono",
            "./configure --disable-doc --disable-x86asm",
            "make -j2 ffmpeg",
        ):
            self.assertIn(marker, fate)
        for marker in ("media3-source", "setup-java", "setup-gradle", "setup-android"):
            self.assertNotIn(marker, fate)

    def test_fate_sample_download_retries_connection_resets_with_a_bound(self):
        workflow = read(".github/workflows/test-media3-source-patches.yml")
        fetch = workflow.split("for sample in ", 1)[1].split("          done", 1)[0]
        self.assertIn("--retry 3 --retry-all-errors", fetch)
        self.assertIn("--connect-timeout 15 --max-time 60 --retry-max-time 90", fetch)
        self.assertIn("curl --fail", fetch)
        self.assertIn('https://fate-suite.ffmpeg.org/opus/$sample', fetch)
        self.assertIn('--output "$fate_samples/opus/$sample"', fetch)
        self.assertIn('test -s "$fate_samples/opus/$sample"', fetch)

    def test_media3_shards_cover_every_module_once_and_require_its_own_report(self):
        workflow = read(".github/workflows/test-media3-source-patches.yml")
        jvm = workflow.split("\n  test-media3-jvm:\n")[1].split("\n  test-ffmpeg-fate:")[0]
        self.assertIn("fail-fast: false", jvm)
        self.assertIn("name: media3-1.11.1-source-test-reports-${{ matrix.shard }}", jvm)
        self.assertIn("HOST_TASKS: ${{ matrix.tasks }}", jvm)
        self.assertIn("SHARD: ${{ matrix.shard }}", jvm)
        self.assertIn("if: needs.plan.result == 'success' && matrix.shard == 'playback'", jvm)
        self.assertEqual(jvm.count("--max-workers=2 :lib-decoder-ffmpeg:test"), 1)
        shards = re.findall(r"- shard: (\w+)\s+tasks: (.+)", jvm)
        self.assertEqual(shards, [("formats", ":lib-common:test :lib-extractor:test :lib-ui:test"),
                                  ("playback", ":lib-exoplayer:test")])
        run, verify = jvm.split("Verify host test reports after successful Gradle run")
        self.assertIn('--max-workers=2 "${tasks[@]}"', run)
        script = verify.split("run: |", 1)[1].split("      - name:", 1)[0]
        for shard, tasks in shards:
            with tempfile.TemporaryDirectory() as root:
                def check():
                    return subprocess.run(["bash", "-c", script], cwd=root,
                                          env=dict(os.environ, HOST_TASKS=tasks, SHARD=shard),
                                          capture_output=True).returncode
                modules = ["common", "extractor", "ui"] if shard == "formats" else ["decoder_ffmpeg", "exoplayer"]
                paths = []
                for module in modules:
                    path = pathlib.Path(root, "media3-source/libraries", module,
                                        "buildout/test-results/testDebugUnitTest/TEST-case.xml")
                    path.parent.mkdir(parents=True)
                    path.write_text("<testsuite><testcase/></testsuite>")
                    paths.append(path)
                self.assertEqual(check(), 0)
                for path in paths:
                    path.unlink()
                    self.assertNotEqual(check(), 0, path)
                    path.write_text("<testsuite><testcase/></testsuite>")

    def test_media3_original_check_requires_both_shards_and_native_success(self):
        workflow = read(".github/workflows/test-media3-source-patches.yml")
        gate = workflow.split("\n  test-source-patches:\n")[1]
        self.assertIn("name: Apply source patches and run common/extractor/UI/ExoPlayer host tests", gate)
        self.assertIn("needs: [plan, test-media3-jvm, test-ffmpeg-fate]", gate)
        self.assertIn("always() &&", gate)
        self.assertIn("needs.plan.outputs.run_media3_source_tests == 'true'", gate)
        for job in ("plan", "test-media3-jvm", "test-ffmpeg-fate"):
            self.assertIn(f"needs.{job}.result != 'success'", gate)
        self.assertIn("exit 1", gate)
        self.assertNotIn("continue-on-error", gate)

    def test_every_pr_planner_uses_trusted_base_code(self):
        for relative_path in (
            ".github/workflows/pr-full-debug-build.yml",
            ".github/workflows/android-startup-benchmark-contract.yml",
            ".github/workflows/test-media3-source-patches.yml",
        ):
            workflow = read(relative_path)
            self.assertIn("path: trusted", workflow, relative_path)
            checkout = workflow.split("path: trusted", 1)[1].split("- name:", 1)[0]
            self.assertIn("fetch-depth: 0", checkout)
            self.assertIn("sparse-checkout: scripts/ci/pr-validation-plan.py", checkout)
            self.assertIn("sparse-checkout-cone-mode: false", checkout)
            self.assertIn("git fetch --filter=blob:none --no-tags origin", workflow)
            self.assertIn("ref: main-build-testing", workflow, relative_path)
            self.assertNotIn("ref: ${{ github.event.pull_request.base.sha || github.sha }}", workflow, relative_path)
            self.assertIn("refs/pull/", workflow, relative_path)
            self.assertIn("working-directory: trusted", workflow, relative_path)
            self.assertIn("name: Require trusted validation planner", workflow, relative_path)
            self.assertIn("test -f scripts/ci/pr-validation-plan.py", workflow, relative_path)
            self.assertIn("ref: main-build-testing", workflow, relative_path)
            self.assertNotIn("git show", workflow, relative_path)
            self.assertNotIn("Bootstrap only during the first rollout PR", workflow, relative_path)
            self.assertLess(
                workflow.index("Require trusted validation planner"),
                workflow.index("Classify this PR's validation requirements"),
                relative_path,
            )
            self.assertIn("python3 scripts/ci/pr-validation-plan.py", workflow, relative_path)

    def test_full_workflow_runs_when_only_playstore_distribution_is_affected(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        gate = workflow.split("\n  full-debug-build:", 1)[1].split("    runs-on:", 1)[0]
        self.assertIn("needs.plan.result != 'success'", gate)
        self.assertIn("github.event.pull_request.draft == false", gate)
        self.assertIn("needs.plan.outputs.run_full_debug == 'true' ||", gate)
        self.assertIn("needs.plan.outputs.run_playstore_debug == 'true' ||", gate)
        self.assertNotIn("base.ref", gate)
        self.assertIn("needs.plan.outputs.run_profile_variants == 'true'", gate)
        for label, key in (("Full", "full"), ("Play Store", "playstore")):
            for task in ("Build", "Upload"):
                step = workflow.split(f"      - name: {task} {label} debug APK", 1)[1].split("\n      - ", 1)[0]
                self.assertIn(f"if: needs.plan.result == 'success' && (needs.plan.outputs.run_{key}_debug == 'true' || github.event_name == 'workflow_dispatch')", step)

    def test_enhanced_target_pr_uses_trusted_main_build_testing_classifier(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        self.assertIn(
            "ref: main-build-testing",
            workflow,
        )
        self.assertIn("BASE_SHA: ${{ github.event.pull_request.base.sha || '' }}", workflow)

    def test_shadow_scope_gate_precedes_checkout_and_fails_open(self):
        workflow = read(".github/workflows/pr-validation-shadow.yml")
        scope_step = workflow.index("Check whether Kotlin/build-graph changes affect tests")
        checkout_step = workflow.index("Checkout exact shadow head")
        self.assertLess(scope_step, checkout_step)
        self.assertIn("pull-requests: read", workflow)
        self.assertIn("gh api --paginate --slurp", workflow)
        self.assertIn("EXPECTED_CHANGED_FILES", workflow)
        self.assertIn('print(f"run_shadow={\'true\' if run_shadow else \'false\'}")', workflow)
        self.assertIn("len(files) >= 3000", workflow)
        self.assertIn("continue-on-error: true", workflow)
        self.assertIn("steps.scope.outcome != 'success'", workflow)
        self.assertIn('or "/src/" in f"/{path}"', workflow)
        self.assertIn('path.endswith(("gradle.properties", ".kt", ".java", ".kts", ".gradle"))', workflow)
        self.assertIn('"/testFixtures/" in f"/{path}"', workflow)
        self.assertIn('relevant_files = {"gradlew", "gradlew.bat"}', workflow)
        self.assertIn("gradle/", workflow)
        self.assertIn("native/", workflow)
        self.assertGreaterEqual(
            workflow.count("steps.scope.outputs.run_shadow == 'true'"),
            5,
        )

    def test_shadow_checks_out_both_exact_snapshots_and_preserves_manual_history(self):
        workflow = read(".github/workflows/pr-validation-shadow.yml")
        checkout = workflow.split("Checkout exact shadow head", 1)[1].split("Restore incremental", 1)[0]
        self.assertIn("fetch-depth: ${{ github.event_name == 'pull_request' && 2 || 0 }}", checkout)
        self.assertIn('git fetch --no-tags --depth=1 origin "$BASE"', checkout)
        self.assertIn('git cat-file -e "$BASE^{commit}"', checkout)
        self.assertIn('test "$(git rev-parse HEAD)" = "$HEAD_SHA"', checkout)
        self.assertIn('or path == ".github/workflows/pr-validation-shadow.yml"', workflow)
        self.assertLess(workflow.index("EXPECTED_CHANGED_FILES >= 3000"), workflow.index("gh api --paginate"))

    def test_shadow_analysis_runs_selector_once_and_only_for_relevant_changes(self):
        workflow = read(".github/workflows/pr-validation-shadow.yml")
        self.assertEqual(workflow.count("kt-affected select"), 1)
        self.assertIn("github.event_name == 'workflow_dispatch'", workflow)
        self.assertIn("no relevant Kotlin source or build-graph changes", workflow)
        self.assertNotIn("build-affected-test-shadow-report.py", workflow)
        self.assertNotIn("schema_version", workflow)

    def test_shadow_selector_uses_pinned_cli_without_broken_composite_wrapper(self):
        workflow = read(".github/workflows/pr-validation-shadow.yml")
        self.assertIn("KT_AFFECTED_SHA: cd95bb9fb07e7e1d2eac35b6689b410b35c5b0f6", workflow)
        self.assertIn("https://github.com/chrisjenx/kt-affected.git", workflow)
        self.assertIn('source_dir="$RUNNER_TEMP/kt-affected-source"', workflow)
        self.assertIn('git -C "$source_dir" fetch --depth 1 origin "$KT_AFFECTED_SHA"', workflow)
        self.assertIn('sh "$RUNNER_TEMP/kt-affected-source/scripts/install.sh"', workflow)
        self.assertNotIn(".github/actions/kt-affected", workflow)
        self.assertIn("kt-affected select", workflow)
        self.assertNotIn("uses: chrisjenx/kt-affected@", workflow)
        self.assertIn("uses: actions/cache@v6", workflow)
        self.assertIn("uses: actions/upload-artifact@v7", workflow)
        self.assertIn("name: Explain shadow-analysis result", workflow)

    def test_template_checkout_includes_the_credential_checker_and_all_workflows(self):
        template = read(".github/workflows/pr-template-check.yml")
        checkout = template.split("uses: actions/checkout@v7", 1)[1].split("      - name:", 1)[0]
        self.assertIn("persist-credentials: false", checkout)
        self.assertIn("sparse-checkout-cone-mode: false", checkout)
        paths = checkout.split("sparse-checkout: |", 1)[1].split()
        self.assertIn("/.github/workflows/", paths)
        self.assertIn("/scripts/tests/test-android-pr-checkout-security.sh", paths)
        self.assertIn("run: bash scripts/tests/test-android-pr-checkout-security.sh", template)

    def test_ci_workflows_use_current_checkout_major(self):
        for relative_path in (
            ".github/workflows/pr-full-debug-build.yml",
            ".github/workflows/pr-playstore-debug-build.yml",
            ".github/workflows/android-startup-benchmark-contract.yml",
            ".github/workflows/test-media3-source-patches.yml",
            ".github/workflows/build-media3-custom-aars.yml",
            ".github/workflows/pr-validation-contracts.yml",
            ".github/workflows/pr-validation-shadow.yml",
            ".github/workflows/pr-template-check.yml",
        ):
            workflow = read(relative_path)
            self.assertIn("actions/checkout@v7", workflow, relative_path)
            self.assertNotIn("actions/checkout@v6", workflow, relative_path)

    def test_actionlint_knows_the_repository_custom_runner_labels(self):
        config = read(".github/actionlint.yaml")
        self.assertIn("self-hosted-runner:", config)
        self.assertRegex(config, r"(?m)^\s+- xcode-27\s*$")

    def test_all_workflow_checkout_tags_use_current_major(self):
        workflow_dir = ROOT / ".github" / "workflows"
        workflow_files = sorted(workflow_dir.glob("*.yml")) + sorted(workflow_dir.glob("*.yaml"))
        self.assertTrue(workflow_files, "No GitHub Actions workflow files were found.")

        for workflow_path in workflow_files:
            for line_number, line in enumerate(
                workflow_path.read_text(encoding="utf-8").splitlines(), start=1
            ):
                # Full-SHA pins intentionally bypass this major-tag policy check.
                match = re.search(
                    r"^\s*uses:\s*actions/checkout@v(\d+)(?=[.\s]|$)",
                    line,
                )
                if match:
                    self.assertEqual(
                        match.group(1),
                        "7",
                        f"{workflow_path.relative_to(ROOT)}:{line_number} "
                        f"uses unsupported checkout major v{match.group(1)}.",
                    )

    def test_affected_test_analysis_is_pinned_and_non_blocking(self):
        workflow = read(".github/workflows/pr-validation-shadow.yml")
        self.assertIn("KT_AFFECTED_SHA: cd95bb9fb07e7e1d2eac35b6689b410b35c5b0f6", workflow)
        self.assertIn("KT_AFFECTED_VERSION: v0.7.0", workflow)
        self.assertIn("https://github.com/chrisjenx/kt-affected.git", workflow)
        self.assertIn('sh "$RUNNER_TEMP/kt-affected-source/scripts/install.sh"', workflow)
        self.assertNotIn(".github/actions/kt-affected", workflow)
        self.assertIn("continue-on-error: true", workflow)
        self.assertIn("pull_request.base.sha", workflow)
        self.assertIn("pull_request.head.sha", workflow)
        self.assertIn("upload-artifact", workflow)
        self.assertNotIn("uses: chrisjenx/kt-affected@", workflow)
        self.assertNotIn("./gradlew", workflow)

    def test_shadow_artifact_is_bound_to_pr_head_and_run_by_its_name(self):
        workflow = read(".github/workflows/pr-validation-shadow.yml")
        self.assertIn("github.event.pull_request.base.sha", workflow)
        self.assertIn("github.event.pull_request.head.sha", workflow)
        self.assertIn("github.run_id", workflow)
        self.assertIn("github.run_attempt", workflow)
        self.assertIn("kt-affected-shadow-plan-pr-${{ github.event.pull_request.number || 'manual' }}-head-${{ github.event.pull_request.head.sha || github.sha }}-run-${{ github.run_id }}-attempt-${{ github.run_attempt }}", workflow)
        self.assertIn("This proposal did not skip or replace any Nuvio validation.", workflow)
        self.assertNotIn("build-affected-test-shadow-report.py", workflow)

    def test_contract_lint_uses_the_event_merge_parents_only_on_integration_prs(self):
        workflow = read(".github/workflows/pr-validation-contracts.yml")
        self.assertIn("fetch-depth: ${{ github.event_name == 'pull_request' && github.base_ref == 'main-build-testing' && 2 || 0 }}", workflow)
        self.assertIn('test "$(git rev-parse HEAD^1)" = "$BASE_SHA"', workflow)
        self.assertIn('test "$(git rev-parse HEAD^2)" = "$HEAD_SHA"', workflow)
        self.assertIn('range="$BASE_SHA..HEAD"', workflow)
        self.assertIn('range="origin/main-build-testing...HEAD"', workflow)
        self.assertIn("filter: ${{ (github.event_name != 'pull_request' || github.base_ref != 'main-build-testing') && 'blob:none' || '' }}", workflow)
        self.assertIn('git fetch --filter=blob:none --no-tags origin main-build-testing:', workflow)
        self.assertIn('git diff --name-only --diff-filter=ACMRT --no-renames -z "$range"', workflow)

    def test_ci_contract_workflow_pins_actionlint_and_checks_every_workflow(self):
        workflow = read(".github/workflows/pr-validation-contracts.yml")
        self.assertIn("actionlint v1.7.12", workflow)
        self.assertIn("8aca8db96f1b94770f1b0d72b6dddcb1ebb8123cb3712530b08cc387b349a3d8", workflow)
        self.assertIn("git diff --name-only --diff-filter=ACMRT", workflow)
        self.assertIn('actionlint -color "${workflow_files[@]}"', workflow)
        self.assertNotIn("actionlint -color .github/workflows/*.yml", workflow)
        self.assertIn("branches:", workflow)
        self.assertIn("'ci/**'", workflow)
        self.assertIn("paths:", workflow)
        self.assertIn("'.github/workflows/**'", workflow)
        self.assertIn("'scripts/ci/**'", workflow)
        self.assertIn("'.github/gradle/**'", workflow)
        self.assertIn("'scripts/tests/test-media3-build-pipeline-contract.sh'", workflow)
        self.assertIn("sh scripts/tests/test-media3-build-pipeline-contract.sh", workflow)
        self.assertIn("python3 scripts/ci/summarize-media3-junit.py --self-test", workflow)

    def test_media3_aar_build_is_read_only_premerge_and_postmerge_and_does_not_run_for_docs(self):
        workflow = read(".github/workflows/build-media3-custom-aars.yml")
        self.assertIn("pull_request:", workflow)
        self.assertIn("push:", workflow)
        self.assertIn("branches:\n      - main-build-testing", workflow)
        self.assertNotIn("workflow_dispatch:", workflow)
        self.assertNotIn("docs/engineering/media3-custom-aar-provenance.md", workflow)
        self.assertIn("tools/media3/patches/**", workflow)
        self.assertIn("!tools/media3/patches/**/*.md", workflow)
        self.assertIn("tools/media3/manifest/**", workflow)
        # Changes to this qualification workflow itself must rerun its contract and build gates.
        self.assertIn(".github/workflows/build-media3-custom-aars.yml", workflow)
        self.assertNotIn("scripts/media3/**", workflow)
        self.assertNotIn("scripts/tests/test-media3-*", workflow)
        self.assertIn("permissions:\n  contents: read", workflow)
        self.assertNotIn("contents: write", workflow)
        self.assertNotIn("publish-verified-aar-family:", workflow)
        self.assertNotIn("git push", workflow)
        self.assertIn("Upload the complete verified custom AAR family and provenance", workflow)


    def test_benchmark_push_excludes_only_pr_contract_tests(self):
        benchmark = read(".github/workflows/android-startup-profile-benchmark.yml")
        push = benchmark.split("  push:\n", 1)[1].split("  workflow_dispatch:", 1)[0]
        paths = re.findall(r"^      - '([^']+)'$", push.split("    paths:\n", 1)[1], re.M)
        pr = read(".github/workflows/pr-validation-contracts.yml")
        isolated = {
            "scripts/tests/test-pr-host-regression-wiring.py",
            "scripts/tests/test-pr-validation-plan.py",
            "scripts/tests/test-pr-validation-workflows.py",
        }
        self.assertEqual({p[1:] for p in paths if p.startswith("!")}, isolated)

        # The positive rules here are exact paths or directory/** prefixes.
        # GitHub applies exclusions in order per file, then accepts any match.
        def included(path):
            result = False
            for pattern in paths:
                rule = pattern.removeprefix("!")
                if path == rule or (rule.endswith("/**") and path.startswith(rule[:-2])):
                    result = not pattern.startswith("!")
            return result

        for test in isolated:
            self.assertIn(f"python3 {test}", pr)
            self.assertFalse(included(test))
            for other in ("androidApp/build.gradle.kts", "composeApp/src/commonMain/App.kt",
                          "scripts/tests/test-nuvio-phone-benchmark.sh", "scripts/ci/benchmark-push-plan.py",
                          "scripts/tests/test-pr-validation-workflows.py.bak", "gradle.properties"):
                self.assertTrue(any(map(included, (test, other))), other)

    def test_android_gradle_launcher_and_media3_are_separate(self):
        for workflow_name in ("pr-full-debug-build", "pr-playstore-debug-build",
                              "android-startup-profile-benchmark", "android-startup-profile-benchmark-ci",
                              "android-host-regression"):
            with self.subTest(workflow=workflow_name):
                workflow = read(f".github/workflows/{workflow_name}.yml")
                lanes = [workflow]
                if workflow_name == "pr-full-debug-build":
                    full, tail = workflow.split("\n  split-profile-build:", 1)
                    profile = tail.split("\n  required-apk-verdict:", 1)[0]
                    lanes = [full, profile]
                for lane in lanes:
                    before, after = lane.split("run: sh tools/media3/prepare-patched-ui-for-app-build.sh", 1)
                    self.assertIn("java-version: '21'", before)
                    self.assertIn("uses: ./.github/actions/android-java27", after)
                    self.assertNotIn("java-version: '17'", after)
                    self.assertNotIn("java-version: '21'", after)
                    self.assertNotIn("Gradle 9.9.3", after)
                    if workflow_name == "android-host-regression":
                        self.assertLess(after.index("uses: ./.github/actions/android-java27"), after.index(":composeApp:testAndroidHostTest"))
                    if "Verify Java and Gradle toolchains" in after:
                        self.assertIn("java.specification.version = 27", after)
                        self.assertIn("Launcher JVM:[[:space:]]+27", after)

    def test_android_java27_uses_one_pinned_verified_release(self):
        for workflow_name in ("pr-full-debug-build", "pr-playstore-debug-build",
                              "android-startup-profile-benchmark", "android-startup-profile-benchmark-ci",
                              "android-host-regression"):
            with self.subTest(workflow=workflow_name):
                workflow = read(f".github/workflows/{workflow_name}.yml")
                expected_count = 2 if workflow_name in ("android-startup-profile-benchmark", "pr-full-debug-build") else 1
                self.assertEqual(workflow.count("uses: ./.github/actions/android-java27"), expected_count)
        action = read(".github/actions/android-java27/action.yml")
        self.assertIn("uses: actions/setup-java@v6", action)
        self.assertIn("distribution: jdkfile", action)
        self.assertIn("java-version: '27.0.1+100000004'", action)
        self.assertIn("force-download: true", action)
        self.assertIn("cache-jdk: false", action)
        script = read("scripts/ci/download-android-jdk27.sh")
        self.assertIn("https://github.com/adoptium/temurin27-binaries/releases/download/jdk-27.0.1.1%2B4/OpenJDK27U-jdk_x64_linux_hotspot_27.0.1.1_4.tar.gz", script)
        self.assertIn("005e57ee860978acfeeff1be2b30f770664fe2b941e9b803c61c76992086d107", script)
        self.assertIn("sha256sum --check --strict", script)
        self.assertNotIn("api.adoptium.net", script)

    @unittest.skipUnless(platform.system() == "Linux" and platform.machine() == "x86_64",
                         "The pinned archive is Linux x86_64")
    def test_android_java27_rejects_bad_archive_before_publication(self):
        with tempfile.TemporaryDirectory() as work:
            folder = pathlib.Path(work)
            fake_curl = folder / "curl"
            fake_curl.write_text(
                '#!/bin/sh\n'
                'while [ "$#" -gt 0 ]; do\n'
                '  if [ "$1" = "--output" ]; then printf corrupt > "$2"; exit 0; fi\n'
                '  shift\n'
                'done\nexit 2\n'
            )
            fake_curl.chmod(0o755)
            destination = folder / "jdk.tar.gz"
            p = subprocess.run(
                ["bash", str(ROOT / "scripts/ci/download-android-jdk27.sh"), str(destination)],
                env={**os.environ, "PATH": f"{work}:{os.environ['PATH']}"},
                text=True, capture_output=True,
            )
            self.assertNotEqual(p.returncode, 0)
            self.assertIn("FAILED", p.stdout)
            self.assertFalse(destination.exists())
            self.assertEqual(list(folder.glob("jdk.tar.gz.*")), [])

    def test_debug_jobs_reuse_native_tools_without_writing_pr_caches(self):
        for flavor in ("full", "playstore"):
            workflow = read(f".github/workflows/pr-{flavor}-debug-build.yml")
            self.assertIn("uses: ./.github/actions/android-rust", workflow)
        action = read(".github/actions/android-rust/action.yml")
        self.assertEqual(action.count("uses: actions/cache/restore@v6"), 2)
        self.assertNotIn("actions/cache/save", action)
        self.assertNotIn("native/target", action)
        self.assertIn("hashFiles('native/Cargo.lock')", action)
        producer = read(".github/workflows/android-startup-profile-benchmark.yml")
        import runpy
        selector = runpy.run_path(str(ROOT / "scripts/ci/benchmark-variant-scope.py"))
        ref = "refs/heads/main-build-testing"
        routine = selector["build_matrix"](selector["selected_flavors"]("push", ref, ""))["include"]
        store = selector["build_matrix"](selector["selected_flavors"]("workflow_dispatch", ref, "playstore"))["include"]
        both = selector["build_matrix"](selector["selected_flavors"]("workflow_dispatch", ref, "both"))["include"]
        self.assertEqual({row["id"] for row in routine}, {"full-profile-capture", "full-r8-benchmark"})
        self.assertEqual({row["id"] for row in store}, {"playstore-profile-capture", "playstore-r8-benchmark"})
        self.assertEqual({row["id"] for row in both}, {row["id"] for row in routine + store})
        self.assertIn("matrix: ${{ fromJSON(needs.preflight.outputs.matrix) }}", producer)
        capture_ids = [row["id"] for row in routine if row["distribution"] == "full" and row["id"].endswith("-profile-capture")]
        self.assertEqual(capture_ids, ["full-profile-capture"])
        for key in re.findall(r"^ +key: (.+)$", action, re.MULTILINE):
            self.assertIn("key: " + key, producer.replace("${{ matrix.id }}", capture_ids[0]))
        self.assertIn("rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android", action)
        self.assertIn("bash scripts/ci/ensure-cargo-ndk.sh", action)

    def test_debug_apks_are_checked_and_uploaded_before_unrelated_work(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        for flavor, title, next_step in (
            ("full", "Full", "Build Play Store debug APK on the shared runner"),
            ("playstore", "Play Store", "Build Full Macrobenchmark instrumentation APK"),
        ):
            start = workflow.index(f"Build {title} debug APK")
            upload = workflow.index(f"Upload {title} debug APK")
            end = workflow.index(next_step)
            self.assertLess(start, upload)
            self.assertLess(upload, end)
            apk = f"androidApp/build/outputs/apk/{flavor}/debug/androidApp-{flavor}-debug.apk"
            self.assertIn(f'apk="{apk}"', workflow[start:upload])
            self.assertIn('apksigner" verify "$apk"', workflow[start:upload])
            self.assertIn('verify-sentry-environment.py debug --apk "$apk"', workflow[start:upload])
            self.assertIn(f"path: {apk}", workflow[upload:end])
            self.assertIn("archive: false", workflow[upload:end])
            self.assertIn("if-no-files-found: error", workflow[upload:end])
            self.assertIn(f"id: upload-{flavor}", workflow[upload:end])
            self.assertIn(f"steps.upload-{flavor}.outputs.artifact-digest", workflow)
        self.assertIn("--uploaded-sha256", workflow)
        self.assertLess(workflow.index("Verify both Macrobenchmark instrumentation APK variants"),
                        workflow.index("Generate APK provenance manifest"))

    def test_full_debug_build_verifies_provenance_before_upload(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        self.assertIn("name: Verify generated APK provenance against built files", workflow)
        self.assertIn("scripts/ci/verify_apk_provenance.py", workflow)
        self.assertIn('--manifest "$RUNNER_TEMP/nuvio-apk-provenance/provenance.json"', workflow)
        self.assertLess(
            workflow.index("Verify generated APK provenance against built files"),
            workflow.index("Upload APK provenance manifest"),
        )

    def test_full_debug_build_uploads_a_separate_exact_build_apk_provenance_manifest(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        self.assertIn("name: Generate APK provenance manifest", workflow)
        self.assertIn("scripts/ci/apk_provenance.py", workflow)
        self.assertIn("PR_HEAD_SHA:", workflow)
        self.assertIn("PR_BASE_SHA:", workflow)
        self.assertIn("name: Upload APK provenance manifest", workflow)
        self.assertIn("nuvio-apk-provenance-", workflow)
        self.assertIn("github.run_id", workflow)
        self.assertIn("github.run_attempt", workflow)
        self.assertIn("retention-days: 14", workflow)
        self.assertIn("if-no-files-found: error", workflow)

    def test_startup_profile_benchmark_reuses_or_repairs_restored_cargo_ndk(self):
        workflow = read(".github/workflows/android-startup-profile-benchmark.yml")
        self.assertIn("run: bash scripts/ci/ensure-cargo-ndk.sh", workflow)
        install_step = read("scripts/ci/ensure-cargo-ndk.sh")
        self.assertIn('version=$(cargo ndk --version)', install_step)
        self.assertIn("cargo install cargo-ndk --version 4.1.2 --locked --force", install_step)
        self.assertIn("cargo install cargo-ndk --version 4.1.2 --locked", install_step)
        self.assertNotIn("steps.cargo-ndk.outputs.cache-hit", install_step)


if __name__ == "__main__":
    unittest.main(verbosity=2)
