#!/bin/bash
set -euo pipefail

repo_root="$(CDPATH= cd -- "$(dirname -- "$0")/../../.." && pwd)"
source_root="$(realpath -e "${1:?exact official source checkout required}")"
out_root="$(realpath -m "${2:?new evidence/output directory required}")"
expected_source=8c6678b657ede1e7883fc164ef73ed483c7796c3
patch="$repo_root/tools/media3/official-exoplayer-repro-local/0031-exoplayer-progressive-retry-position.patch"
toolchain="$repo_root/tools/media3/patches/1.11.1/0021-gradle-wrapper-checksum.patch"
test_path=libraries/exoplayer/src/test/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriodTest.java
period_path=libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriod.java
extractor_path=libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/ProgressiveMediaExtractor.java

[[ "$(git -C "$source_root" rev-parse HEAD)" == "$expected_source" ]]
[[ -z "$(git -C "$source_root" status --porcelain --ignored --untracked-files=all)" ]]
[[ ! -e "$out_root" && "$out_root" != "/" ]]
case "$out_root/" in
    "$source_root/"*|"$repo_root/"*) echo "Output must be outside both source trees" >&2; exit 1 ;;
esac
[[ -n "${GRADLE_USER_HOME:-}" && -d "$GRADLE_USER_HOME" ]]
[[ "$(sha256sum "$GRADLE_USER_HOME/init.d/maven-central-mirror.init.gradle" | awk '{print $1}')" == 73c122ae26a6563b3a954c9ee82df3bf7bc1d034a43ca9df3b004610cbf7a751 ]]
java_major="$(java -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p')"
[[ "$java_major" == 21 ]]
sdk_root="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK is required}}"
[[ -s "$sdk_root/platforms/android-36/android.jar" && -s "$sdk_root/build-tools/36.0.0/source.properties" ]]
[[ "$(git -C "$source_root" hash-object "$test_path")" == 85cd7772ec7f063cceb3b5b785a5ef8020cd678c ]]
[[ "$(git -C "$source_root" hash-object "$period_path")" == a30c98dbee034f46c60161597cc0be5af1f8c726 ]]
[[ "$(git -C "$source_root" hash-object "$extractor_path")" == 3ea7c402f9d8a871ad1016c611bacb8853186c71 ]]
[[ "$(sha256sum "$patch" | awk '{print $1}')" == 458776b312dac55bc825e5c97b6f5fa187738ab065405a46e0fe301eeae00654 ]]
[[ "$(sha256sum "$toolchain" | awk '{print $1}')" == 760b2303cce7f8fa0aedf0f2cf6137545cbb9489e11e0bac41b732a8068a7386 ]]
git -C "$source_root" apply --check "$patch"
git -C "$source_root" apply --check "$toolchain"
git -C "$source_root" apply "$toolchain"
git -C "$source_root" apply "$patch"
git -C "$source_root" diff --check
mkdir -p "$out_root"
{
    java -version
    cat "$sdk_root/platforms/android-36/source.properties" "$sdk_root/build-tools/36.0.0/source.properties"
    sha256sum "$sdk_root/platforms/android-36/android.jar" "$source_root/gradle/wrapper/gradle-wrapper.jar"
    grep '^distributionSha256Sum=' "$source_root/gradle/wrapper/gradle-wrapper.properties"
    find "$GRADLE_USER_HOME/init.d" -maxdepth 1 -type f -print0 | sort -z | xargs -0 sha256sum
} > "$out_root/toolchain.txt" 2>&1
# Same source and publication as the already qualified experiment, but no
# restored build outputs or downloaded candidate. Exact bytes are the oracle.
(cd "$source_root" && ./gradlew :lib-exoplayer:publishReleasePublicationToMavenRepository \
  "-PmavenRepo=$out_root/repository" --no-daemon --no-configuration-cache --no-build-cache --rerun-tasks \
  --max-workers=2 --stacktrace) 2>&1 | tee "$out_root/rebuild.log"
python3 "$repo_root/tools/media3/official-exoplayer-repro-local/verify-rebuild.py" \
  "$out_root/repository" "$out_root/reproducibility.json"
