#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
WORKFLOW="$ROOT_DIR/.github/workflows/android-startup-profile-benchmark.yml"
[ -f "$WORKFLOW" ] || { echo "FAIL: benchmark workflow not found: $WORKFLOW" >&2; exit 1; }

APP_BUILD_FILE="$ROOT_DIR/androidApp/build.gradle.kts"
[ -f "$APP_BUILD_FILE" ] || { echo "FAIL: Android app build configuration not found: $APP_BUILD_FILE" >&2; exit 1; }

HOST_WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"
[ -f "$HOST_WORKFLOW" ] || { echo "FAIL: shared Android host regression workflow not found: $HOST_WORKFLOW" >&2; exit 1; }

LEGACY_WORKFLOW="$ROOT_DIR/.github/workflows/android-startup-profile-benchmark-ci.yml"
[ -f "$LEGACY_WORKFLOW" ] || { echo "FAIL: legacy benchmark workflow not found: $LEGACY_WORKFLOW" >&2; exit 1; }

CONTRACT_WORKFLOW="$ROOT_DIR/.github/workflows/android-startup-benchmark-contract.yml"
[ -f "$CONTRACT_WORKFLOW" ] || { echo "FAIL: PR benchmark contract workflow not found: $CONTRACT_WORKFLOW" >&2; exit 1; }

require_build_type_setting() {
  build_type="$1"
  expected="$2"
  awk -v build_type="create(\"$build_type\")" -v expected="$expected" '
    index($0, build_type) { in_block=1; next }
    in_block && /^[[:space:]]*}/ { exit }
    in_block && index($0, expected) { found=1 }
    END { if (!found) exit 1 }
  ' "$APP_BUILD_FILE" || {
    echo "FAIL: $build_type must declare '$expected' in its custom build-type block." >&2
    exit 1
  }
}

require_build_type_setting benchmarkRelease 'initWith(getByName("release"))'
require_build_type_setting benchmarkRelease 'isMinifyEnabled = true'
require_build_type_setting benchmarkRelease 'isShrinkResources = true'
require_build_type_setting benchmarkRelease 'applicationIdSuffix = ".benchmark"'
require_build_type_setting benchmarkRelease 'signingConfig = signingConfigs.getByName("debug")'
require_build_type_setting nonMinifiedRelease 'initWith(getByName("release"))'
require_build_type_setting nonMinifiedRelease 'applicationIdSuffix = ".benchmark"'
require_build_type_setting nonMinifiedRelease 'signingConfig = signingConfigs.getByName("debug")'

# Keep non-sensitive Sentry variant labels out of the expensive common
# Kotlin input. The app manifest, not requested Gradle task names, owns them.
require_build_type_setting benchmarkRelease 'manifestPlaceholders["nuvioSentryEnvironment"] = "benchmark"'
require_build_type_setting nonMinifiedRelease 'manifestPlaceholders["nuvioSentryEnvironment"] = "production"'
grep -Fq 'manifestPlaceholders["nuvioSentryEnvironment"] = "debug"' "$APP_BUILD_FILE" &&
grep -Fq 'manifestPlaceholders["nuvioSentryEnvironment"] = "production"' "$APP_BUILD_FILE" || {
  echo "FAIL: app debug and production builds must declare stable diagnostics environments." >&2
  exit 1
}
if grep -Fq 'sentryEnvironment' "$ROOT_DIR/composeApp/build.gradle.kts" ||
   grep -Fq 'SentryConfig.ENVIRONMENT' "$ROOT_DIR/composeApp/src/androidMain/kotlin/com/nuvio/app/core/diagnostics/SentryInitializer.kt"; then
  echo "FAIL: variant-dependent Sentry environment must not invalidate shared Kotlin source." >&2
  exit 1
fi
python3 "$ROOT_DIR/scripts/ci/verify-sentry-environment.py" --self-test
grep -Fq 'verify-sentry-environment.py' "$WORKFLOW" || {
  echo "FAIL: actual benchmark APK manifest must verify Sentry environment and opt-in initialization." >&2
  exit 1
}

# Routine Full pushes and explicit manual qualification share one strict pipeline.
# The old sequential runner must not also run on integration pushes.
awk '
  /^on:[[:space:]]*$/ { in_on=1; seen_on=1; next }
  in_on && /^[^[:space:]#][^:]*:/ { in_on=0 }
  in_on && /^  push:[[:space:]]*$/ { push=1; in_push=1; next }
  in_on && /^  workflow_dispatch:[[:space:]]*$/ { manual=1; in_push=0; next }
  in_on && /^  workflow_call:[[:space:]]*$/ { reusable=1; in_push=0; next }
  in_on && /^  [A-Za-z0-9_-]+:[[:space:]]*$/ { unexpected=1; in_push=0 }
  in_push && /^      - main-build-testing[[:space:]]*$/ { main_branch=1 }
  END {
    if (!seen_on || !push || !main_branch || !manual || !reusable || unexpected) {
      print "FAIL: parallel benchmark workflow must use scoped push(main-build-testing) and explicit manual dispatch." > "/dev/stderr"
      exit 1
    }
  }
' "$WORKFLOW"

awk '
  /^on:[[:space:]]*$/ { in_on=1; next }
  in_on && /^  push:[[:space:]]*$/ { in_push=1; next }
  in_on && /^  workflow_dispatch:[[:space:]]*$/ { in_push=0 }
  in_push && /^    paths:[[:space:]]*$/ { in_push=0 }
  in_push && /^      - main-build-testing[[:space:]]*$/ { routed_to_main=1 }
  END {
    if (routed_to_main) {
      print "FAIL: legacy sequential runner must not push-trigger on main-build-testing." > "/dev/stderr"
      exit 1
    }
  }
' "$LEGACY_WORKFLOW"

# PR workflows retain stable check contexts and let the trusted planner select
# expensive lanes; do not use workflow-level path filters that can leave a
# required check pending when a workflow is skipped.
grep -Fq 'run_benchmark_contracts' "$CONTRACT_WORKFLOW" &&
  grep -Fq 'python3 scripts/ci/pr-validation-plan.py' "$CONTRACT_WORKFLOW" || {
  echo "FAIL: PR contract workflow must use the trusted changed-file planner." >&2
  exit 1
}
if grep -Fq '    paths:' "$CONTRACT_WORKFLOW"; then
  echo "FAIL: PR contract workflow must not suppress its stable check context with workflow-level paths filters." >&2
  exit 1
fi

# Wrapper launcher edits remain build inputs for the trusted push-time pipeline.
for launcher in gradlew gradlew.bat; do
  grep -Fq "      - '$launcher'" "$WORKFLOW" || {
    echo "FAIL: parallel benchmark workflow must trigger when $launcher changes." >&2
    exit 1
  }
done

grep -Fq 'workflow_call:' "$HOST_WORKFLOW" || {
  echo "FAIL: shared Android host workflow must be callable by the PR and push workflows." >&2
  exit 1
}
grep -Fq ':composeApp:testAndroidHostTest' "$HOST_WORKFLOW" || {
  echo "FAIL: shared Android host workflow must run the full Android host regression suite." >&2
  exit 1
}
grep -Fq './gradlew -p buildSrc test' "$HOST_WORKFLOW" || {
  echo "FAIL: shared Android host workflow must also test build logic." >&2
  exit 1
}

# The shared host workflow must install the checked-in Maven Central mirror
# after Gradle setup and before resolving host-test dependencies.
MIRROR_INIT_SCRIPT="$ROOT_DIR/.github/gradle/maven-central-mirror.init.gradle"
[ -s "$MIRROR_INIT_SCRIPT" ] || {
  echo "FAIL: trusted Maven Central mirror init script is missing or empty." >&2
  exit 1
}
grep -Fq 'Route Maven Central through the existing trusted mirror' "$HOST_WORKFLOW" &&
grep -Fq 'init_dir="${GRADLE_USER_HOME:-$HOME/.gradle}/init.d"' "$HOST_WORKFLOW" &&
grep -Fq 'install -m 0644 .github/gradle/maven-central-mirror.init.gradle "$init_dir/maven-central-mirror.init.gradle"' "$HOST_WORKFLOW" &&
grep -Fq 'test -s "$init_dir/maven-central-mirror.init.gradle"' "$HOST_WORKFLOW" || {
  echo "FAIL: Android host workflow must install and verify the trusted Maven Central init script." >&2
  exit 1
}
gradle_setup_line="$(grep -n -F 'uses: gradle/actions/setup-gradle@v6' "$HOST_WORKFLOW" | head -n 1 | cut -d: -f1)"
mirror_install_line="$(grep -n -F 'Route Maven Central through the existing trusted mirror' "$HOST_WORKFLOW" | head -n 1 | cut -d: -f1)"
[ -n "$gradle_setup_line" ] && [ -n "$mirror_install_line" ] &&
  [ "$gradle_setup_line" -lt "$mirror_install_line" ] || {
  echo "FAIL: trusted Maven Central mirror must be installed after Gradle setup." >&2
  exit 1
}
grep -Fq 'uses: ./.github/workflows/android-host-regression.yml' "$WORKFLOW" || {
  echo "FAIL: parallel APK workflow must use the shared host regression workflow." >&2
  exit 1
}
if grep -Fq '  patched-media3-ui:' "$WORKFLOW"; then
  echo "FAIL: benchmark must not duplicate the host's public Media3 UI build." >&2
  exit 1
fi
grep -Fq 'publish_patched_media3_ui: true' "$WORKFLOW" || {
  echo "FAIL: the fresh host workflow must produce the verified public Media3 UI AAR." >&2
  exit 1
}
grep -Fq 'needs: [preflight, host-tests]' "$WORKFLOW" || {
  echo "FAIL: no APK matrix leg may start before preflight and host tests pass." >&2
  exit 1
}
host_gate_line="$(grep -n -F 'Enforce no new Android host regression failures' "$HOST_WORKFLOW" | cut -d: -f1)"
host_publish_line="$(grep -n -F 'Upload patched Media3 UI AAR' "$HOST_WORKFLOW" | cut -d: -f1)"
[ -n "$host_gate_line" ] && [ -n "$host_publish_line" ] &&
  [ "$host_gate_line" -lt "$host_publish_line" ] || {
  echo "FAIL: public AAR publication must follow the fresh host gate." >&2
  exit 1
}

line_of() {
  grep -n -F -- "$1" "$WORKFLOW" | head -n 1 | cut -d: -f1
}

# One signing certificate must be used for all four isolated runners and all eight APKs.
for required in \
  '-storetype PKCS12' \
  '-alias AndroidDebugKey' \
  'keytool -list -v' \
  'debug_cert_sha256:' \
  'nuvio-benchmark-signing-key' \
  'name: Download shared benchmark signing key' \
  'path: ${{ runner.temp }}/signing-key' \
  'EXPECTED_CERT_SHA256' \
  '"$apksigner_bin" sign' \
  '--ks "$benchmark_keystore"' \
  '--ks-type PKCS12' \
  'unsigned app APK' \
  'already signed with an unexpected certificate' \
  'extract-apk-signer-certificate-sha256.sh' \
  'is-unsigned-apk-verification-output.sh' \
  'sh scripts/is-unsigned-apk-verification-output.sh' \
  'apksigner_bin="$(command -v apksigner || true)"' \
  'verify --verbose --print-certs "$signed_apk"'; do
  grep -Fq -- "$required" "$WORKFLOW" || {
    echo "FAIL: shared Android debug signing contract is missing '$required'." >&2
    exit 1
  }
done

# Both legacy and v3.1 signer labels must use the shared parser in the
# unsigned-only decision and the final certificate verification.
[ "$(grep -Fc 'sh scripts/extract-apk-signer-certificate-sha256.sh' "$WORKFLOW")" -eq 2 ] || {
  echo "FAIL: both APK signer checks must use the tested signer-label parser." >&2
  exit 1
}

# apksigner output differs for ordinary signers and v3.1 rotated signers.
# Both labels must resolve to the SHA-256 of the signer; Source Stamp labels
# must never be mistaken for the APK package signer.
CERTIFICATE_PARSER="$ROOT_DIR/scripts/extract-apk-signer-certificate-sha256.sh"
[ -f "$CERTIFICATE_PARSER" ] || {
  echo "FAIL: APK signer certificate parser helper is missing." >&2
  exit 1
}
expected_test_cert='db5027be7032684b12d989375025c16b3407fd679bad546250cf88f815177b59'
legacy_output="Signer #1 certificate DN: CN=Android Debug
Signer #1 certificate SHA-256 digest: $expected_test_cert"
v31_output="Signer (minSdkVersion=33, maxSdkVersion=2147483647) certificate DN: CN=Android Debug
Signer (minSdkVersion=33, maxSdkVersion=2147483647) certificate SHA-256 digest: $expected_test_cert"
# Build Tools 37+ may identify the signer by signature scheme (the CI failure
# emitted this V2 form) instead of the legacy generic signer label.
v2_output="V2 Signer: certificate DN: CN=Android Debug
V2 Signer: certificate SHA-256 digest: $expected_test_cert"
v3_output="V3 Signer: certificate DN: CN=Android Debug
V3 Signer: certificate SHA-256 digest: $expected_test_cert"
for output in "$legacy_output" "$v31_output" "$v2_output" "$v3_output"; do
  parsed_cert="$(printf '%s\n' "$output" | sh "$CERTIFICATE_PARSER")" || {
    echo "FAIL: APK signer SHA-256 parser rejected a supported apksigner signer label." >&2
    exit 1
  }
  [ "$parsed_cert" = "$expected_test_cert" ] || {
    echo "FAIL: APK signer SHA-256 parser returned '$parsed_cert' instead of '$expected_test_cert'." >&2
    exit 1
  }
done
if printf '%s\n' 'Source Stamp Signer certificate SHA-256 digest: db5027be7032684b12d989375025c16b3407fd679bad546250cf88f815177b59' | sh "$CERTIFICATE_PARSER" >/dev/null 2>&1; then
  echo "FAIL: APK signer parser must not treat a Source Stamp as the package signer." >&2
  exit 1
fi

mixed_signer_output="$v2_output
Source Stamp Signer certificate SHA-256 digest: db5027be7032684b12d989375025c16b3407fd679bad546250cf88f815177b59"
mixed_parsed_cert="$(printf '%s\n' "$mixed_signer_output" | sh "$CERTIFICATE_PARSER")" || {
  echo "FAIL: APK signer parser rejected a package signer when a Source Stamp was also present." >&2
  exit 1
}
[ "$mixed_parsed_cert" = "$expected_test_cert" ] || {
  echo "FAIL: APK signer parser selected the Source Stamp instead of the package signer." >&2
  exit 1
}


# AOSP apksigner reports a genuinely unsigned ZIP/APK with this exact pair:
# a failed verification plus the single "No JAR signatures" issue. Only this
# case is eligible for the recovery signing step; corrupt or invalidly signed
# APKs must remain hard failures.
UNSIGNED_CLASSIFIER="$ROOT_DIR/scripts/is-unsigned-apk-verification-output.sh"
[ -f "$UNSIGNED_CLASSIFIER" ] || {
  echo "FAIL: unsigned APK verification-output classifier is missing." >&2
  exit 1
}
unsigned_output='DOES NOT VERIFY
ERROR: No JAR signatures'
printf '%s\n' "$unsigned_output" | sh "$UNSIGNED_CLASSIFIER" || {
  echo "FAIL: exact unsigned APK apksigner output was not accepted." >&2
  exit 1
}
for invalid_output in \
  'DOES NOT VERIFY' \
  'ERROR: No JAR signatures' \
  'DOES NOT VERIFY
ERROR: Failed to verify APK Signature Scheme v2 signature' \
  'DOES NOT VERIFY
ERROR: No JAR signatures
ERROR: Unexpected verifier error' \
  'Verifies
WARNING: No signer warnings'; do
  if printf '%s\n' "$invalid_output" | sh "$UNSIGNED_CLASSIFIER" >/dev/null 2>&1; then
    echo "FAIL: non-canonical or invalid apksigner output was treated as unsigned." >&2
    exit 1
  fi
done

if grep -Fq 'androiddebugkey' "$WORKFLOW"; then
  echo "FAIL: debug keystore alias must match AGP's case-sensitive AndroidDebugKey alias." >&2
  exit 1
fi

# Prove the actual selector emits exactly two complete pairs for each selected
# distribution and never routes an automatic push to Play Store.
python3 - "$ROOT_DIR" <<'PYTHON'
import importlib.util, pathlib, sys
root = pathlib.Path(sys.argv[1])
spec = importlib.util.spec_from_file_location("scope", root / "scripts/ci/benchmark-variant-scope.py")
scope = importlib.util.module_from_spec(spec)
spec.loader.exec_module(scope)
ref = "refs/heads/main-build-testing"
for event, requested, flavors in (
    ("push", "", ("full",)),
    ("workflow_dispatch", "full", ("full",)),
    ("workflow_dispatch", "playstore", ("playstore",)),
    ("workflow_dispatch", "both", ("full", "playstore")),
):
    assert scope.selected_flavors(event, ref, requested) == flavors
    rows = scope.build_matrix(flavors)["include"]
    assert {row["id"] for row in rows} == {
        f"{f}-{v}" for f in flavors for v in ("profile-capture", "r8-benchmark")
    }
    assert len(rows) == 2 * len(flavors)
    for row in rows:
        prefix = {"full": "Full", "playstore": "Playstore"}[row["distribution"]]
        suffix = "NonMinifiedRelease" if row["id"].endswith("profile-capture") else "BenchmarkRelease"
        assert row["tasks"] == f":androidApp:assemble{prefix}{suffix} :baselineProfile:assemble{prefix}{suffix}"
for args in (("push", ref, "playstore"), ("workflow_dispatch", ref, ""), ("workflow_dispatch", ref, "other"),
             ("pull_request", ref, ""), ("workflow_dispatch", "refs/heads/enhanced", "both")):
    try:
        scope.selected_flavors(*args)
    except ValueError:
        pass
    else:
        raise AssertionError(f"unsafe benchmark scope: {args}")
PYTHON
grep -Fq 'matrix: ${{ fromJSON(needs.preflight.outputs.matrix) }}' "$WORKFLOW"
grep -Fq 'name: nuvio-android-startup-outputs-${{ matrix.id }}' "$WORKFLOW"
grep -Fq 'fail-fast: false' "$WORKFLOW" || {
  echo "FAIL: a failed matrix leg must not cancel diagnostics from other build legs." >&2
  exit 1
}
grep -Fq 'needs: [preflight, build]' "$WORKFLOW" || {
  echo "FAIL: bundle assembly must wait for preflight and all four build legs." >&2
  exit 1
}

# Parallel matrix legs use unique primary cache keys while restoring compatible prior caches.
for required in \
  'cargo-registry-${{ matrix.id }}-${{ hashFiles(' \
  'cargo-android-arm64-${{ steps.rust-toolchain.outputs.cache-key }}-ndk-28.2.13676358-${{ matrix.id }}-${{ hashFiles(' \
  'cargo-ndk-${{ matrix.id }}-4.1.2' \
  '${{ runner.os }}-cargo-registry-${{ matrix.id }}-' \
  '${{ runner.os }}-cargo-android-arm64-${{ steps.rust-toolchain.outputs.cache-key }}-ndk-28.2.13676358-${{ matrix.id }}-' \
  '${{ runner.os }}-cargo-ndk-${{ matrix.id }}-'; do
  grep -Fq -- "$required" "$WORKFLOW" || {
    echo "FAIL: matrix-specific Cargo cache partition is missing '$required'." >&2
    exit 1
  }
done
grep -Fq 'cache-read-only: false' "$WORKFLOW" || {
  echo "FAIL: main-build-testing must be able to maintain its branch-scoped Gradle cache." >&2
  exit 1
}
grep -Fq 'validate-wrappers: true' "$WORKFLOW" || {
  echo "FAIL: Gradle wrapper checksum validation must remain enabled." >&2
  exit 1
}
grep -Fq "MIN_GRADLE_VERSION: '9.9.4'" "$WORKFLOW" || {
  echo "FAIL: workflow must not allow the checked-in Gradle 9.9.4 wrapper to be downgraded." >&2
  exit 1
}
grep -Fq 'sort -V -C' "$WORKFLOW" || {
  echo "FAIL: Gradle version comparison must be semantic/version-aware, not string equality." >&2
  exit 1
}

# Preserve all three cache domains: registry, compiled target and cargo-ndk tool.
[ "$(grep -Fc 'uses: actions/cache@v6' "$WORKFLOW")" -eq 2 ] || {
  echo "FAIL: expected separate Cargo registry and cargo-ndk caches." >&2
  exit 1
}
grep -Fq 'uses: actions/cache/restore@v6' "$WORKFLOW" &&
grep -Fq 'uses: actions/cache/save@v6' "$WORKFLOW" || {
  echo "FAIL: native Cargo target must use explicit restore/save so it is saved after a failed Gradle phase." >&2
  exit 1
}
grep -Fq 'rustup target add aarch64-linux-android' "$WORKFLOW" || {
  echo "FAIL: phone-only native builds must install the arm64 Rust target." >&2
  exit 1
}
if grep -Eq 'rustup target add .* (armv7-linux-androideabi|i686-linux-android|x86_64-linux-android)' "$WORKFLOW"; then
  echo "FAIL: phone-only benchmark CI must not install unused non-arm64 Rust targets." >&2
  exit 1
fi
grep -Fq 'bash scripts/ci/ensure-cargo-ndk.sh' "$WORKFLOW" || {
  echo "FAIL: cargo-ndk must be version-pinned and installed only on a cache miss." >&2
  exit 1
}
grep -Fq 'native/target/' "$WORKFLOW" || {
  echo "FAIL: native Rust build outputs must be cached across CI runs." >&2
  exit 1
}
grep -Fq "hashFiles('native/target/**') != ''" "$WORKFLOW" || {
  echo "FAIL: native cache save must be skipped when Gradle did not produce target files." >&2
  exit 1
}
grep -Fq 'id: rust-toolchain' "$WORKFLOW" &&
grep -Fq '>> "$GITHUB_OUTPUT"' "$WORKFLOW" &&
grep -Fq 'steps.rust-toolchain.outputs.cache-key' "$WORKFLOW" || {
  echo "FAIL: Rust toolchain fingerprint must feed the cache keys." >&2
  exit 1
}

# Resource telemetry and the bounded Gradle/Kotlin worker budget are retained per matrix runner.
for required in \
  '-Dorg.gradle.jvmargs=' \
  '-Xmx6g' \
  '-Pkotlin.daemon.jvmargs=' \
  "GRADLE_MAX_WORKERS: '2'" \
  '--max-workers="${GRADLE_MAX_WORKERS:-2}"' \
  'record_runner_snapshot() {' \
  'free -h' \
  'df -hT' \
  'memory.events' \
  'ps -eo pid,ppid,rss,%cpu,etime,comm' \
  'bash scripts/record-runner-cpu.sh || true' \
  'benchmark-diagnostics/runner-resources/' \
  'benchmark-diagnostics/gradle-logs/' \
  'benchmark-diagnostics/gradle-profiles/' \
  'configanalyzer.html'; do
  grep -Fq -- "$required" "$WORKFLOW" || {
    echo "FAIL: per-runner resource/build diagnostics are missing '$required'." >&2
    exit 1
  }
done
# Numeric CPU diagnostics are best-effort, with explicit fixture checks against
# leaking arbitrary process names or cgroup paths.
bash "$ROOT_DIR/scripts/tests/test-record-runner-cpu.sh"
grep -Fq 'run_gradle_group "$BUILD_GROUP"' "$WORKFLOW" || {
  echo "FAIL: each matrix leg must invoke the isolated Gradle task group." >&2
  exit 1
}
[ "$(grep -Fc './gradlew "$@"' "$WORKFLOW")" -eq 1 ] || {
  echo "FAIL: the Gradle helper must retain one controlled entry point." >&2
  exit 1
}
grep -Fq -- '--profile' "$WORKFLOW" || {
  echo "FAIL: Gradle build profiling must remain enabled." >&2
  exit 1
}


# The checked-in wrapper must never move below the workflow's supported minimum.
WRAPPER_PROPERTIES="$ROOT_DIR/gradle/wrapper/gradle-wrapper.properties"
[ -f "$WRAPPER_PROPERTIES" ] || { echo "FAIL: Gradle wrapper properties not found." >&2; exit 1; }
minimum_gradle_version="$(sed -nE "s/^[[:space:]]*MIN_GRADLE_VERSION: '([^']+)'$/\1/p" "$WORKFLOW")"
wrapper_version="$(sed -nE 's#.*gradle-([0-9]+([.][0-9]+)*)-bin[.]zip.*#\1#p' "$WRAPPER_PROPERTIES")"
[ -n "$minimum_gradle_version" ] || { echo "FAIL: could not read workflow Gradle minimum." >&2; exit 1; }
[ -n "$wrapper_version" ] || { echo "FAIL: could not read Gradle wrapper version." >&2; exit 1; }
printf '%s\n%s\n' "$minimum_gradle_version" "$wrapper_version" | sort -V -C || {
  echo "FAIL: Gradle wrapper $wrapper_version is below workflow minimum $minimum_gradle_version." >&2
  exit 1
}

# Exercise the exact transport scripts without Android, uploading or a real mapping.
python3 - "$WORKFLOW" <<'PYTHON'
import os, pathlib, shutil, subprocess, sys, tempfile, textwrap

source = pathlib.Path(sys.argv[1]).read_text()
compress = source.split("      - name: Compress large R8 mappings for transfer", 1)[1]
assert "if: endsWith(matrix.id, '-r8-benchmark')" in compress.split("run: |", 1)[0]
assert "            ${{ steps.mapping.outputs.exclude }}" in compress
compress = textwrap.dedent(compress.split("run: |\n", 1)[1].split("\n\n", 1)[0])
check = source[source.index('                mapping_file="'):source.index('              native_abis=')]
check = check.rsplit('              fi', 1)[0]
if shutil.which("zstd"):
    with tempfile.TemporaryDirectory() as work:
        root = pathlib.Path(work)
        path = pathlib.Path("androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt")
        raw, packed = root / path, root / (str(path) + ".zst")
        raw.parent.mkdir(parents=True)
        output = root / "step-output"
        output.touch()
        def run(script, success=True):
            result = subprocess.run(["bash", "-ec", "set -euo pipefail\n" + script],
                                    cwd=root, capture_output=True,
                                    env=dict(os.environ, GITHUB_OUTPUT=str(output), FLAVOR="full", flavor="full"))
            if (result.returncode == 0) != success:
                raise SystemExit(f"FAIL: R8 mapping transport: {result}")
        run(check, False)
        raw.write_bytes(b"small mapping")
        run(compress)
        assert not packed.exists() and not output.read_bytes()
        run(check)
        with raw.open("ab") as mapping:
            mapping.truncate(33 * 1024 * 1024)
        run(compress)
        assert output.read_text().strip() == f"exclude=!{path}"
        assert raw.is_file() and packed.is_file()
        run(check, False)  # Reject ambiguous raw + compressed inputs.
        original = raw.read_bytes()
        raw.unlink()
        run(check)
        assert raw.read_bytes() == original
        raw.unlink()
        packed.write_bytes(packed.read_bytes()[:-2])
        run(check, False)
PYTHON

# Run the actual workflow fan-out and join with a failing child in every
# position. No failure may reach provenance generation, even if the last
# child succeeds. A missing pair is also a failure of this contract.
python3 - "$WORKFLOW" <<'PYTHON'
import pathlib, subprocess, sys, textwrap

source = pathlib.Path(sys.argv[1]).read_text()
start = source.index('          case "$BUNDLE_SCOPE" in')
stop = source.index("          cp scripts/nuvio-phone-benchmark.sh", start)
join = textwrap.dedent(source[start:stop])
for scope, flavors in (("full", ("full",)), ("playstore", ("playstore",)), ("both", ("full", "playstore"))):
    pairs = sorted(f"{flavor}/{variant}" for flavor in flavors
                   for variant in ("nonMinifiedRelease", "benchmarkRelease"))
    for failure in ["", *pairs]:
        script = """set -euo pipefail
verify_pair() {
    echo "$1/$2"
    [[ "$1/$2" != "$FAIL" ]]
    true
}
""" + join + "echo publish\n"
        check = subprocess.run(["bash", "-c", script], env={"FAIL": failure, "BUNDLE_SCOPE": scope},
                               capture_output=True, text=True)
        expected = pairs if failure else [*pairs, "publish"]
        if sorted(check.stdout.splitlines()) != sorted(expected) or bool(check.returncode) != bool(failure):
            raise SystemExit(f"FAIL: APK verifier join failed for {scope}/{failure!r}: {check}")
check = subprocess.run(["bash", "-c", "set -euo pipefail\n" + join + "echo publish\n"],
                       env={"BUNDLE_SCOPE": "unknown"}, capture_output=True, text=True)
assert check.returncode != 0 and "publish" not in check.stdout

PYTHON

# The final job must fail closed on missing/ambiguous APKs and verify actual APK metadata.
for required in \
  'manifest application-id' \
  'verify-sentry-environment.py --benchmark-app' \
  'manifest print' \
  'outputs/mapping/' \
  'mapping.txt' \
  'must produce exactly one app APK' \
  'must produce exactly one test APK' \
  'baseline.prof' \
  'arm64-v8a' \
  'BUILD-PROVENANCE.txt' \
  'SHA256SUMS.txt'; do
  grep -Fq -- "$required" "$WORKFLOW" || {
    echo "FAIL: phone bundle audit is missing '$required'." >&2
    exit 1
  }
done

for provenance_field in \
  'source_commit=$GITHUB_SHA' \
  'workflow_run_id=$GITHUB_RUN_ID' \
  'workflow_run_attempt=$GITHUB_RUN_ATTEMPT' \
  'workflow_ref=$GITHUB_WORKFLOW_REF' \
  'run_url=$GITHUB_SERVER_URL/$GITHUB_REPOSITORY/actions/runs/$GITHUB_RUN_ID' \
  'debug_signing_certificate_sha256=$EXPECTED_CERT_SHA256' \
  'target_abi=arm64-v8a'; do
  grep -Fq "$provenance_field" "$WORKFLOW" || {
    echo "FAIL: phone bundle build provenance is missing '$provenance_field'." >&2
    exit 1
  }
done

if grep -Fq 'using the first' "$WORKFLOW"; then
  echo "FAIL: ambiguous APK matches must never be silently accepted." >&2
  exit 1
fi

# The phone instructions and checksums must be created and verified before upload.
provenance_create="$(line_of "cat > phone-benchmark/BUILD-PROVENANCE.txt <<EOF")"
provenance_check="$(line_of 'test -s phone-benchmark/BUILD-PROVENANCE.txt')"
instructions_create="$(line_of "cat > phone-benchmark/START-HERE.txt <<'EOF'")"
instructions_check="$(line_of 'test -s phone-benchmark/START-HERE.txt')"
checksum_create="$(line_of 'find . -type f ! -name SHA256SUMS.txt -print0 | sort -z | xargs -0 sha256sum > "$checksum_tmp"')"
checksum_publish="$(line_of 'mv "$checksum_tmp" SHA256SUMS.txt')"
checksum_verify="$(line_of 'sha256sum --check SHA256SUMS.txt')"
bundle_count_check="$(line_of 'Phone bundle must contain the selected APKs, two scripts, START-HERE.txt, BUILD-PROVENANCE.txt and SHA256SUMS.txt.')"
upload_step="$(line_of '- name: Upload phone-ready benchmark APK bundle')"
for value in "$provenance_create" "$provenance_check" "$instructions_create" "$instructions_check" "$checksum_create" "$checksum_publish" "$checksum_verify" "$bundle_count_check" "$upload_step"; do
  [ -n "$value" ] || { echo "FAIL: phone bundle assembly/checksum/provenance/upload operation is missing." >&2; exit 1; }
done
[ "$provenance_create" -lt "$provenance_check" ] &&
[ "$provenance_check" -lt "$instructions_create" ] &&
[ "$instructions_create" -lt "$instructions_check" ] &&
[ "$instructions_check" -lt "$checksum_create" ] &&
[ "$checksum_create" -lt "$checksum_publish" ] &&
[ "$checksum_publish" -lt "$checksum_verify" ] &&
[ "$checksum_verify" -lt "$bundle_count_check" ] &&
[ "$bundle_count_check" -lt "$upload_step" ] || {
  echo "FAIL: bundle creation, checksum validation and exact file-count checks must precede upload." >&2
  exit 1
}

# Every script contract remains in preflight exactly once.
for script in \
  test-nuvio-phone-benchmark.sh \
  test-android-benchmark-bundle-assembly.sh \
  test-android-startup-readiness.sh \
  test-android-startup-metric-contract.sh; do
  [ "$(grep -Fc "sh scripts/tests/$script" "$WORKFLOW")" -eq 1 ] || {
    echo "FAIL: preflight must invoke sh scripts/tests/$script exactly once." >&2
    exit 1
  }
done

python3 "$ROOT_DIR/scripts/ci/benchmark-push-plan.py" --self-test

printf 'PASS: scoped matrix, signing, cache isolation, APK provenance and bundle integrity contracts are present.\n'
