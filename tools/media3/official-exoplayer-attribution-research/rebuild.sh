#!/bin/bash
set -euo pipefail

repo_root="$(CDPATH= cd -- "$(dirname -- "$0")/../../.." && pwd)"
source_root="$(realpath -e "${1:?exact official source checkout required}")"
out_root="$(realpath -m "${2:?new evidence/output directory required}")"
qualified_repo="$(realpath -e "${3:?exact prior qualified publication required}")"
expected_source=8c6678b657ede1e7883fc164ef73ed483c7796c3
patch="$repo_root/tools/media3/official-exoplayer-attribution-research/0031-exoplayer-progressive-retry-position.patch"
toolchain="$repo_root/tools/media3/patches/1.11.1/0021-gradle-wrapper-checksum.patch"
notice="$repo_root/tools/media3/official-exoplayer-attribution-research/0032-exoplayer-modification-notices.patch"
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
[[ "$(sha256sum "$notice" | awk '{print $1}')" == a567ef8409206758c3140191e894086a9c8d10424b6cb8266e95c0fda466b89b ]]
git -C "$source_root" apply --check "$patch"
git -C "$source_root" apply --check "$toolchain"
git -C "$source_root" apply "$toolchain"
git -C "$source_root" apply "$patch"
git -C "$source_root" diff --check
mkdir -p "$out_root"
(cd "$source_root" && sha256sum "$period_path" "$extractor_path" "$test_path") > "$out_root/functional-source.sha256"
git -C "$source_root" apply --check "$notice"
git -C "$source_root" apply "$notice"
git -C "$source_root" diff --check
python3 - "$source_root" "$out_root/functional-source.sha256" <<'PYCODE'
import hashlib, pathlib, sys
root = pathlib.Path(sys.argv[1])
for row in pathlib.Path(sys.argv[2]).read_text().splitlines():
    digest, path = row.split('  ', 1)
    body = (root / path).read_bytes()
    line = b' * Modified by Nuvio: adapted progressive retry-position correction (AndroidX 9cd61d99).\n'
    if path.endswith('ProgressiveMediaPeriodTest.java'):
        line = b' * Modified by Nuvio: adapted progressive retry-position regression tests (AndroidX 9cd61d99).\n'
    assert body.splitlines(keepends=True)[2] == line and body.count(line) == 1
    assert hashlib.sha256(body.replace(line, b' *\n', 1)).hexdigest() == digest
print('PASS: all three modified Java files differ from functional postimages by exactly one notice line.')
PYCODE
[[ "$(sha256sum "$source_root/gradle/wrapper/gradle-wrapper.jar" | awk '{print $1}')" == 575098db54a998ff1c6770b352c3b16766c09848bee7555dab09afc34e8cf590 ]]
grep -Fxq 'distributionSha256Sum=61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83' "$source_root/gradle/wrapper/gradle-wrapper.properties"
{
    printf 'source=%s\napp_head=%s\n' "$(git -C "$source_root" rev-parse HEAD)" "$(git -C "$repo_root" rev-parse HEAD)"
    sha256sum "$patch" "$notice" "$toolchain"
    java -version
    cat "$sdk_root/platforms/android-36/source.properties" "$sdk_root/build-tools/36.0.0/source.properties"
    sha256sum "$sdk_root/platforms/android-36/android.jar" "$source_root/gradle/wrapper/gradle-wrapper.jar"
    grep '^distributionSha256Sum=' "$source_root/gradle/wrapper/gradle-wrapper.properties"
    find "$GRADLE_USER_HOME/init.d" -maxdepth 1 -type f -print0 | sort -z | xargs -0 sha256sum
} > "$out_root/toolchain.txt" 2>&1
# Fresh attribution-only source build. Prior independently qualified bytes
# are read only as the comparison oracle, never admitted to the build.
(cd "$source_root" && ./gradlew :lib-exoplayer:publishReleasePublicationToMavenRepository \
  "-PmavenRepo=$out_root/repository" --no-daemon --no-configuration-cache --no-build-cache --rerun-tasks \
  --max-workers=2 --stacktrace) 2>&1 | tee "$out_root/rebuild.log"
python3 "$repo_root/tools/media3/official-exoplayer-attribution-research/verify-attribution.py" \
  "$qualified_repo" "$out_root/repository" "$out_root"

cp "$repo_root/tools/media3/official-exoplayer-attribution-research/LICENSE" "$out_root/candidate/LICENSE"
cp "$repo_root/tools/media3/official-exoplayer-attribution-research/NOTICE.md" "$out_root/candidate/NOTICE.md"
