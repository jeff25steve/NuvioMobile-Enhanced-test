#!/bin/bash
set -euo pipefail

# Research only: do not publish to any remote repository. The app consumes
# official Maven ExoPlayer, not the custom source-family ExoPlayer module.
repo_root="$(CDPATH= cd -- "$(dirname -- "$0")/../../.." && pwd)"
source_root="$(realpath -e "${1:?exact official source checkout required}")"
out_root="$(realpath -m "${2:?empty output directory required}")"
expected_source=8c6678b657ede1e7883fc164ef73ed483c7796c3
patch="$repo_root/tools/media3/official-exoplayer-research/0031-exoplayer-progressive-retry-position.patch"
toolchain="$repo_root/tools/media3/patches/1.11.1/0021-gradle-wrapper-checksum.patch"
test_path=libraries/exoplayer/src/test/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriodTest.java
period_path=libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriod.java
extractor_path=libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/ProgressiveMediaExtractor.java

[[ "$(git -C "$source_root" rev-parse HEAD)" == "$expected_source" ]]
[[ -z "$(git -C "$source_root" status --porcelain)" ]]
[[ ! -e "$out_root" ]]
mkdir -p "$out_root/old-tests" "$out_root/baseline-image-tests" "$out_root/final-tests" "$out_root/reference"
[[ "$(git -C "$source_root" hash-object "$test_path")" == 85cd7772ec7f063cceb3b5b785a5ef8020cd678c ]]
[[ "$(git -C "$source_root" hash-object "$period_path")" == a30c98dbee034f46c60161597cc0be5af1f8c726 ]]
[[ "$(git -C "$source_root" hash-object "$extractor_path")" == 3ea7c402f9d8a871ad1016c611bacb8853186c71 ]]
[[ "$(sha256sum "$patch" | awk '{print $1}')" == 458776b312dac55bc825e5c97b6f5fa187738ab065405a46e0fe301eeae00654 ]]
git -C "$source_root" apply --check "$patch"
git -C "$source_root" apply --check "$toolchain"
git -C "$source_root" apply "$toolchain"
git -C "$source_root" apply --include="$test_path" "$patch"
git -C "$source_root" diff --check

# The only acceptable red result is the actual two upstream assertions;
# any setup, compiler, missing-report or unrelated test failure stops research.
set +e
(cd "$source_root" && ./gradlew :lib-exoplayer:testDebugUnitTest \
  --tests '*ProgressiveMediaPeriodTest.seekToUs_outsideBufferAndFirstOpenFails_retriesLoadFromSeekPosition' \
  --tests '*ProgressiveMediaPeriodTest.continueLoading_openFailsAfterExtractorRequestedSeek_retriesLoadFromRequestedPosition' \
  --no-daemon --no-configuration-cache --max-workers=2 --stacktrace) \
  >"$out_root/old-tests/gradle.log" 2>&1
red_status=$?
set -e
[[ "$red_status" != 0 ]]
red_xml="$source_root/libraries/exoplayer/buildout/test-results/testDebugUnitTest/TEST-androidx.media3.exoplayer.source.ProgressiveMediaPeriodTest.xml"
test -s "$red_xml"
cp "$red_xml" "$out_root/old-tests/"
python3 "$repo_root/tools/media3/official-exoplayer-research/verify.py" tests red "$out_root/old-tests"

# Diagnose the one observed unrelated-looking image-playback failure on the
# exact unpatched production source. This is diagnostic only; it does not
# excuse any candidate failure or change the full-suite gate.
set +e
(cd "$source_root" && ./gradlew :lib-exoplayer:testDebugUnitTest \
    --tests '*ParameterizedImagePlaybackTest*' \
    --no-daemon --no-configuration-cache --max-workers=2 --stacktrace) \
    >"$out_root/baseline-image-tests/gradle.log" 2>&1
baseline_status=$?
set -e
printf '%s\n' "$baseline_status" >"$out_root/baseline-image-tests/exit-status.txt"
find "$source_root/libraries/exoplayer/buildout/test-results/testDebugUnitTest" \
    -maxdepth 1 -name 'TEST-*ParameterizedImagePlaybackTest*.xml' -type f -exec cp {} "$out_root/baseline-image-tests/" \;

git -C "$source_root" apply --include="$period_path" --include="$extractor_path" "$patch"
git -C "$source_root" diff --check
# Exclude stale baseline XML even if the full test task fails before execution.
# This directory is generated test output in the disposable official checkout.
rm -rf "$source_root/libraries/exoplayer/buildout/test-results/testDebugUnitTest"
# Always preserve raw full-suite evidence, including a failed qualification.
set +e
(cd "$source_root" && ./gradlew :lib-exoplayer:testDebugUnitTest \
    --no-daemon --no-configuration-cache --max-workers=2 --stacktrace) \
    2>&1 | tee "$out_root/final-tests/gradle.log"
statuses=("${PIPESTATUS[@]}")
green_status=${statuses[0]}
tee_status=${statuses[1]}
set -e
printf 'gradle=%s\ntee=%s\n' "$green_status" "$tee_status" >"$out_root/final-tests/exit-status.txt"
if [[ -d "$source_root/libraries/exoplayer/buildout/test-results/testDebugUnitTest" ]]; then
    find "$source_root/libraries/exoplayer/buildout/test-results/testDebugUnitTest" \
        -maxdepth 1 -name 'TEST-*.xml' -type f -exec cp {} "$out_root/final-tests/" \;
fi
python3 "$repo_root/tools/media3/official-exoplayer-research/verify.py" tests green "$out_root/final-tests"
[[ "$green_status" == 0 && "$tee_status" == 0 ]]
# No Maven candidate is produced until the complete actual test suite passes.
(cd "$source_root" && ./gradlew :lib-exoplayer:publishReleasePublicationToMavenRepository \
    "-PmavenRepo=$out_root/repository" --no-daemon --no-configuration-cache --max-workers=2 --stacktrace) \
    2>&1 | tee "$out_root/final-tests/publish.log"

# Public reference artifact and metadata only. No account data, signed app or
# user-specific credentials are needed to compare the replacement.
reference="https://dl.google.com/dl/android/maven2/androidx/media3/media3-exoplayer/1.11.1/media3-exoplayer-1.11.1"
for suffix in aar pom module; do
    curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' --max-time 120 \
        "$reference.$suffix" --output "$out_root/reference/media3-exoplayer-1.11.1.$suffix"
done
python3 "$repo_root/tools/media3/official-exoplayer-research/verify.py" artifact "$out_root" "$expected_source"
printf 'PASS: qualified official-source ExoPlayer candidate. Not installed or released.\n'
