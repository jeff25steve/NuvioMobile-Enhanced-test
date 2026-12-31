#!/bin/bash
set -euo pipefail

repo_root="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
output_repo="$repo_root/tools/media3/repository"
module="$output_repo/androidx/media3/media3-exoplayer/1.11.1"
verify="$repo_root/tools/media3/official-exoplayer/verify-publication.py"
patch="$repo_root/tools/media3/official-exoplayer/0031-exoplayer-progressive-retry-position.patch"
notice_patch="$repo_root/tools/media3/official-exoplayer/0032-exoplayer-modification-notices.patch"
toolchain="$repo_root/tools/media3/patches/1.11.1/0021-gradle-wrapper-checksum.patch"
expected_source=8c6678b657ede1e7883fc164ef73ed483c7796c3
attribution="$repo_root/tools/media3/official-exoplayer/verify-attribution.sh"
bash "$attribution"

if [[ "${1:-}" == "--verify-only" ]]; then
    [[ "$#" == 1 ]]
    exec python3 "$verify" --check "$output_repo"
fi
if [[ "${1:-}" == "--admit-transport" ]]; then
    [[ "$#" == 2 ]]
    python3 "$verify" --check "$2"
    exec python3 "$verify" --install "$2" "$output_repo"
fi
qualify=false
if [[ "${1:-}" == "--qualify-source" ]]; then
    [[ "$#" == 2 ]]
    qualify=true
    evidence="$(realpath -m "$2")"
    [[ ! -e "$evidence" && "$evidence" != "/" ]]
    case "$evidence/" in
        "$repo_root/"*) echo "Qualification evidence must be outside the app source tree" >&2; exit 1 ;;
    esac
    mkdir -p "$evidence"
else
    [[ "$#" == 0 ]]
fi
if [[ "$qualify" == false && ( -e "$module" || -L "$module" ) ]]; then
    exec python3 "$verify" --check "$output_repo"
fi
if [[ "$qualify" == false && -n "${MEDIA3_EXOPLAYER_CACHE_DIR:-}" ]]; then
    if python3 "$verify" --check "$MEDIA3_EXOPLAYER_CACHE_DIR"; then
        python3 "$verify" --install "$MEDIA3_EXOPLAYER_CACHE_DIR" "$output_repo"
        exit 0
    fi
    echo "Ignoring invalid ExoPlayer cache; rebuild pinned official source." >&2
fi

# Cold source execution must not inherit application/release credential inputs.
# A caller accidentally exposing one of these variables fails before cloning or
# launching Gradle, without reading or printing its value.
for secret_name in RELEASE_PROPERTIES_BASE64 RELEASE_KEYSTORE_BASE64 LOCAL_PROPERTIES_BASE64 NUVIO_LOCAL_PROPERTIES_BASE64 NUVIO_RELEASE_KEYSTORE_BASE64; do
    if [[ -n "${!secret_name:-}" ]]; then
        printf 'Refusing official ExoPlayer source execution with credential input present: %s\n' "$secret_name" >&2
        exit 1
    fi
    unset "$secret_name"
done
# This public Git/Gradle source build needs no caller GitHub credentials,
# ID-token, or cache-encryption key. Changes stay inside this subprocess.
unset GH_TOKEN GITHUB_TOKEN ACTIONS_RUNTIME_TOKEN ACTIONS_ID_TOKEN_REQUEST_TOKEN ACTIONS_ID_TOKEN_REQUEST_URL GRADLE_ENCRYPTION_KEY
unset GIT_CONFIG_COUNT GIT_CONFIG_PARAMETERS GIT_ASKPASS SSH_ASKPASS
export GIT_TERMINAL_PROMPT=0 GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null

java_major="$(java -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p')"
[[ "$java_major" == 21 ]]
sdk_root="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK is required}}"
[[ -s "$sdk_root/platforms/android-36/android.jar" && -s "$sdk_root/build-tools/36.0.0/source.properties" ]]
[[ "$(sha256sum "$patch" | awk '{print $1}')" == 458776b312dac55bc825e5c97b6f5fa187738ab065405a46e0fe301eeae00654 ]]
[[ "$(sha256sum "$notice_patch" | awk '{print $1}')" == a567ef8409206758c3140191e894086a9c8d10424b6cb8266e95c0fda466b89b ]]
[[ "$(sha256sum "$toolchain" | awk '{print $1}')" == 760b2303cce7f8fa0aedf0f2cf6137545cbb9489e11e0bac41b732a8068a7386 ]]
mirror="$repo_root/.github/gradle/maven-central-mirror.init.gradle"
[[ "$(sha256sum "$mirror" | awk '{print $1}')" == 73c122ae26a6563b3a954c9ee82df3bf7bc1d034a43ca9df3b004610cbf7a751 ]]

temp_root="$(mktemp -d)"
trap 'rm -rf "$temp_root"' EXIT
source_root="$temp_root/official-media3-source"
# Dependencies may be cached, but never accept unverified compiled outputs.
# A new checkout and --no-build-cache prevent accidental task-output reuse.
gradle_home="${GRADLE_USER_HOME:-$HOME/.gradle}"
source "$repo_root/tools/media3/official-exoplayer/source-mirror.sh"
official_source_mirror_args "$mirror" "$gradle_home"

for attempt in 1 2 3; do
    rm -rf "$source_root"
    if git -C "$temp_root" clone --filter=blob:none --no-checkout https://github.com/androidx/media.git "$source_root" &&
       git -C "$source_root" fetch --depth 1 origin "$expected_source" &&
       git -C "$source_root" checkout --detach "$expected_source" &&
       [[ "$(git -C "$source_root" rev-parse HEAD)" == "$expected_source" ]]; then
        break
    fi
    [[ "$attempt" != 3 ]] || exit 1
    sleep 10
done
[[ -z "$(git -C "$source_root" status --porcelain --ignored --untracked-files=all)" ]]
# Independently bind both tracked and packaged licenses to the pinned source checkout.
bash "$attribution" "$source_root"
[[ "$(git -C "$source_root" hash-object libraries/exoplayer/src/test/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriodTest.java)" == 85cd7772ec7f063cceb3b5b785a5ef8020cd678c ]]
[[ "$(git -C "$source_root" hash-object libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriod.java)" == a30c98dbee034f46c60161597cc0be5af1f8c726 ]]
[[ "$(git -C "$source_root" hash-object libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/ProgressiveMediaExtractor.java)" == 3ea7c402f9d8a871ad1016c611bacb8853186c71 ]]
git -C "$source_root" apply --check "$patch"
git -C "$source_root" apply --check "$toolchain"
git -C "$source_root" apply "$toolchain"
git -C "$source_root" apply "$patch"
git -C "$source_root" apply --check "$notice_patch"
git -C "$source_root" apply "$notice_patch"
git -C "$source_root" diff --check
[[ "$(sha256sum "$source_root/gradle/wrapper/gradle-wrapper.jar" | awk '{print $1}')" == 575098db54a998ff1c6770b352c3b16766c09848bee7555dab09afc34e8cf590 ]]
grep -Fxq 'distributionSha256Sum=61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83' "$source_root/gradle/wrapper/gradle-wrapper.properties"
if [[ "$qualify" == true ]]; then
    mkdir -p "$evidence/test-results"
    set +e
    (cd "$source_root" && ./gradlew "${SOURCE_MIRROR_ARGS[@]}" :lib-exoplayer:testDebugUnitTest --no-daemon --no-configuration-cache \
        --no-build-cache --rerun-tasks --max-workers=2 --stacktrace) 2>&1 | tee "$evidence/test.log"
    status=("${PIPESTATUS[@]}")
    set -e
    results="$source_root/libraries/exoplayer/buildout/test-results/testDebugUnitTest"
    if [[ -d "$results" ]]; then
        find "$results" -maxdepth 1 -type f -name 'TEST-*.xml' -exec cp {} "$evidence/test-results/" \;
    fi
    python3 "$repo_root/tools/media3/official-exoplayer/verify-source-tests.py" "$evidence/test-results" "$evidence/tests.json"
    [[ "${status[0]}" == 0 && "${status[1]}" == 0 ]]
fi
(cd "$source_root" && ./gradlew "${SOURCE_MIRROR_ARGS[@]}" :lib-exoplayer:publishReleasePublicationToMavenRepository \
    "-PmavenRepo=$temp_root/repository" --no-daemon --no-configuration-cache --no-build-cache --max-workers=2 --stacktrace)
if [[ "$qualify" == true ]]; then
    python3 "$verify" --check-source "$temp_root/repository"
    python3 "$verify" --install "$temp_root/repository" "$evidence/publication"
    (
        cd "$temp_root/repository/androidx/media3/media3-exoplayer/1.11.1"
        sha256sum media3-exoplayer-1.11.1.aar media3-exoplayer-1.11.1.pom media3-exoplayer-1.11.1.module media3-exoplayer-1.11.1-sources.jar
    ) > "$evidence/qualified-publication.sha256"
else
    python3 "$verify" --install "$temp_root/repository" "$output_repo"
fi
