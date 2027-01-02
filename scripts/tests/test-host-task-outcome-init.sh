#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
INIT_SCRIPT="$ROOT_DIR/scripts/gradle/host-test-outcome.init.gradle"
FIXTURE="$(mktemp -d)"
trap 'rm -rf "$FIXTURE"' EXIT

mkdir -p "$FIXTURE/composeApp" "$FIXTURE/included-build/composeApp"
cat > "$FIXTURE/settings.gradle" <<'GRADLE'
rootProject.name = 'host-outcome-fixture'
include ':composeApp'
includeBuild 'included-build'
GRADLE
cat > "$FIXTURE/build.gradle" <<'GRADLE'
// Minimal root project for the init-script fixture.
GRADLE
cat > "$FIXTURE/composeApp/build.gradle" <<'GRADLE'
def failThisRun = providers.gradleProperty('failHostTask').map { it == 'true' }.getOrElse(false)
// IncludedBuild.name is derived from the included directory, not rootProject.name.
def included = gradle.includedBuild('included-build')

tasks.register('testAndroidHostTest') {
    dependsOn included.task(':composeApp:testAndroidHostTest')
    def marker = layout.buildDirectory.file('execution-count.txt')
    def processMarker = layout.buildDirectory.file('process-identity.txt')
    outputs.file(marker)
    outputs.file(processMarker)
    doLast {
        def file = marker.get().asFile
        file.parentFile.mkdirs()
        int count = file.exists() ? file.text.trim().toInteger() : 0
        file.text = "${count + 1}\n"
        processMarker.get().asFile.text = "${ProcessHandle.current().pid()}:${java.lang.management.ManagementFactory.runtimeMXBean.startTime}\n"
        if (failThisRun) {
            throw new GradleException('Intentional host outcome fixture failure')
        }
    }
}
GRADLE
cat > "$FIXTURE/included-build/settings.gradle" <<'GRADLE'
rootProject.name = 'included-host-fixture'
include ':composeApp'
GRADLE
cat > "$FIXTURE/included-build/build.gradle" <<'GRADLE'
// Included build deliberately has the same project/task path as the root build.
GRADLE
cat > "$FIXTURE/included-build/composeApp/build.gradle" <<'GRADLE'
tasks.register('testAndroidHostTest') {
    def marker = layout.buildDirectory.file('execution-count.txt')
    outputs.file(marker)
    outputs.upToDateWhen { false }
    doLast {
        def file = marker.get().asFile
        file.parentFile.mkdirs()
        int count = file.exists() ? file.text.trim().toInteger() : 0
        file.text = "${count + 1}\n"
    }
}
GRADLE

# Keep the first cache-miss JVM independent from the cache-hit replay.
# CI warms one compatible daemon for the latter fixture calls and following builds.
# Standalone callers still leave no daemon behind.
daemon_args=(--no-daemon)
if [[ -n "${HOST_GRADLE_JVMARGS:-}" ]]; then
    daemon_args=(--daemon "-Dorg.gradle.jvmargs=$HOST_GRADLE_JVMARGS" -Dorg.gradle.vfs.watch=false)
fi

run_gradle() {
    local log="$1"
    shift
    local status
    local -a invocation_args=("${daemon_args[@]}")
    if [[ -n "${HOST_GRADLE_JVMARGS:-}" && "$log" == "$FIRST_LOG" ]]; then
        invocation_args=(--no-daemon "-Dorg.gradle.jvmargs=$HOST_GRADLE_JVMARGS" -Dorg.gradle.vfs.watch=false)
    fi
    set +e
    "$ROOT_DIR/gradlew" "${invocation_args[@]}" --console=plain --configuration-cache \
        --init-script "$INIT_SCRIPT" -p "$FIXTURE" \
        :composeApp:testAndroidHostTest "$@" > "$log" 2>&1
    status=$?
    set -e
    return "$status"
}

assert_one_outcome() {
    local log="$1"
    local expected="$2"
    local count
    count="$(grep -Ec '^NUVIO_HOST_TASK_OUTCOME=' "$log" || true)"
    [[ "$count" == 1 ]] || {
        cat "$log" >&2
        echo "FAIL: expected exactly one terminal outcome marker, found $count." >&2
        exit 1
    }
    grep -Fxq "NUVIO_HOST_TASK_OUTCOME=$expected" "$log" || {
        cat "$log" >&2
        echo "FAIL: expected terminal outcome $expected." >&2
        exit 1
    }
}

FIRST_LOG="$FIXTURE/first.log"
run_gradle "$FIRST_LOG" || {
    cat "$FIRST_LOG" >&2
    exit 1
}
assert_one_outcome "$FIRST_LOG" SUCCESS
grep -Fq 'Configuration cache entry stored' "$FIRST_LOG" || {
    cat "$FIRST_LOG" >&2
    echo "FAIL: first fixture invocation did not store a configuration-cache entry." >&2
    exit 1
}

first_process="$(cat "$FIXTURE/composeApp/build/process-identity.txt")"
[[ "$first_process" =~ ^[0-9]+:[0-9]+$ ]] || { echo "FAIL: missing first fixture JVM identity." >&2; exit 1; }

SECOND_LOG="$FIXTURE/second.log"
run_gradle "$SECOND_LOG" || {
    cat "$SECOND_LOG" >&2
    exit 1
}
assert_one_outcome "$SECOND_LOG" SUCCESS
grep -Fq 'Reusing configuration cache' "$SECOND_LOG" || {
    cat "$SECOND_LOG" >&2
    echo "FAIL: second fixture invocation did not reuse the configuration cache." >&2
    exit 1
}
second_process="$(cat "$FIXTURE/composeApp/build/process-identity.txt")"
[[ "$second_process" =~ ^[0-9]+:[0-9]+$ && "$first_process" != "$second_process" ]] || {
    echo "FAIL: configuration-cache replay must cross an independent Gradle JVM process." >&2
    exit 1
}
[[ "$(cat "$FIXTURE/composeApp/build/execution-count.txt")" == 2 ]] || {
    echo "FAIL: root host evidence task did not execute freshly on the cache hit." >&2
    exit 1
}
[[ "$(cat "$FIXTURE/included-build/composeApp/build/execution-count.txt")" == 2 ]] || {
    echo "FAIL: included-build same-path task did not execute on both invocations." >&2
    exit 1
}

FAILED_LOG="$FIXTURE/failed.log"
# The intentional negative control is not a failed Nuvio build. Scope the
# setup-gradle reporting opt-out to this invocation only so a passing host
# job can perform its normal on-success Gradle User Home cache cleanup.
if GRADLE_ACTIONS_SKIP_BUILD_RESULT_CAPTURE=true run_gradle "$FAILED_LOG" -PfailHostTask=true; then
    cat "$FAILED_LOG" >&2
    echo "FAIL: intentional failure fixture unexpectedly succeeded." >&2
    exit 1
fi
assert_one_outcome "$FAILED_LOG" FAILED
grep -Fq 'BUILD FAILED' "$FAILED_LOG" || {
    cat "$FAILED_LOG" >&2
    echo "FAIL: failed fixture did not report a failed Gradle build." >&2
    exit 1
}

printf 'PASS: root-build outcome is unique across a same-path included build, on configuration-cache miss/hit and task failure.\n'
