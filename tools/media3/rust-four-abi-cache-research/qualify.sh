#!/bin/bash
set -euo pipefail

root="$(CDPATH= cd -- "$(dirname -- "$0")/../../.." && pwd)"
tools="$root/tools/media3/rust-four-abi-cache-research"
work="$(realpath -m "${1:?fresh isolated research workspace required}")"
[[ ! -e "$work" && "$work" != / ]]
case "$work/" in "$root/"*) echo "Research workspace must be outside app source" >&2; exit 1 ;; esac
mkdir -p "$work/evidence" "$work/producer-cache"
evidence="$work/evidence"
producer="$work/producer"
consumer="$work/consumer"
head="$(git -C "$root" rev-parse HEAD)"
readelf="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
[[ -x "$readelf" ]]
git -C "$root" worktree add --detach "$producer" "$head"
git -C "$root" worktree add --detach "$consumer" "$head"
for checkout in "$producer" "$consumer"; do
    [[ "$(git -C "$checkout" rev-parse HEAD)" == "$head" ]]
    [[ -z "$(git -C "$checkout" status --porcelain --ignored --untracked-files=all)" ]]
    [[ ! -e "$checkout/native/target" ]]
    (cd "$checkout" && python3 scripts/ci/prepare-host-runtime-properties.py)
done
{
    printf 'app_head=%s\nnative_tree=%s\n' "$head" "$(git -C "$root" rev-parse "$head:native")"
    sha256sum "$root/native/Cargo.lock" "$root/native/Cargo.toml" "$root/androidApp/build.gradle.kts" \
        "$root/gradle/libs.versions.toml" "$root/gradle/wrapper/gradle-wrapper.jar" \
        "$root/gradle/wrapper/gradle-wrapper.properties"
    java -version
} > "$evidence/source-identity.txt" 2>&1
# Exact actual installed toolchain content and measured fingerprint overhead.
python3 "$tools/fingerprint-toolchain.py" "$producer/native" "$evidence/toolchain-before.json"
export NUVIO_RUST_TOOLCHAIN_SHA256="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["combined_sha256"])' "$evidence/toolchain-before.json")"
[[ "$NUVIO_RUST_TOOLCHAIN_SHA256" =~ ^[0-9a-f]{64}$ ]]

new_gradle_home() {
    local target="$1"
    [[ ! -e "$target" ]]
    mkdir -p "$target/init.d"
    install -m 0644 "$root/.github/gradle/maven-central-mirror.init.gradle" "$target/init.d/00-maven-central-mirror.init.gradle"
    install -m 0644 "$tools/rust-cache.init.gradle" "$target/init.d/99-nuvio-rust-cache.init.gradle"
    export GRADLE_USER_HOME="$target"
}

run_rust() {
    local checkout="$1" phase="$2"
    shift 2
    touch "$work/$phase-started"
    SECONDS=0
    (cd "$checkout" && ./gradlew :androidApp:buildRust "$@" \
        -Pnuvio.android.distribution=full -Pnuvio.ios.distribution=appstore \
        --no-daemon --no-configuration-cache --console=plain --info --profile --max-workers=2 --stacktrace \
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC') \
        2>&1 | tee "$work/$phase.log"
    printf '%s_seconds=%s\n' "$phase" "$SECONDS" >> "$evidence/timings.txt"
    grep -E "Build cache key for task ':androidApp:buildRust'|Stored cache entry for task ':androidApp:buildRust'|^> Task :androidApp:buildRust|Finished .release. profile|BUILD SUCCESSFUL" \
        "$work/$phase.log" > "$evidence/$phase-task-evidence.txt" || true
    local profiles="$evidence/$phase-profile"
    mkdir "$profiles"
    if [ -d "$checkout/build/reports/profile" ]; then
        find "$checkout/build/reports/profile" -maxdepth 1 -type f -name 'profile-*.html' -newer "$work/$phase-started" -exec cp {} "$profiles/" \;
    fi
}

new_gradle_home "$work/producer-gradle"
export NUVIO_RUST_CACHE_MODE=producer NUVIO_RUST_CACHE_ROOT="$producer" NUVIO_RUST_CACHE_DIRECTORY="$work/producer-cache"
run_rust "$producer" producer --build-cache
python3 "$tools/verify-native-cache.py" admit "$producer/androidApp/build/cargo/jniLibs" "$readelf" "$work/producer.log" \
    "$work/producer-cache" "$work/consumer-cache" "$evidence/admitted.json"

# Consumer receives only that vetted public native Task archive. All checkout,
# Gradle home, project target outputs and dependency transforms are fresh; no
# transfer of arbitrary compiler state or Cargo target files.
new_gradle_home "$work/consumer-gradle"
export NUVIO_RUST_CACHE_MODE=consumer NUVIO_RUST_CACHE_ROOT="$consumer" NUVIO_RUST_CACHE_DIRECTORY="$work/consumer-cache"
run_rust "$consumer" consumer --build-cache
python3 "$tools/verify-native-cache.py" compare "$evidence/admitted.json" "$consumer/androidApp/build/cargo/jniLibs" \
    "$readelf" "$work/consumer.log" "$work/consumer-cache" "$evidence/consumer.json"

# A hit did not execute Cargo, so its independent checkout target must remain
# empty. Execute the real same task once without any build cache, force only
# this task and compare all four raw binaries exactly.
[[ ! -e "$consumer/native/target" ]] || { echo "Unexpected Cargo target state after cache hit" >&2; exit 1; }
export NUVIO_RUST_CACHE_MODE=oracle
run_rust "$consumer" oracle --rerun --no-build-cache
python3 "$tools/verify-native-cache.py" oracle "$evidence/consumer.json" "$consumer/androidApp/build/cargo/jniLibs" \
    "$readelf" "$work/oracle.log" "$evidence/oracle.json"
# The standard installed toolchain used for both checkouts must not have changed.
python3 "$tools/fingerprint-toolchain.py" "$consumer/native" "$evidence/toolchain-after.json"
[[ "$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["combined_sha256"])' "$evidence/toolchain-after.json")" == "$NUVIO_RUST_TOOLCHAIN_SHA256" ]]
echo "PASS: exact four-ABI task cache relocation and fresh public Rust output oracle"
