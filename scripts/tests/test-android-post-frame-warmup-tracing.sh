#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/core/startup/StartupPreloader.kt"
COMMON_TEST="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/core/startup/StartupPreloaderTest.kt"

for file in "$SOURCE" "$COMMON_TEST"; do
  [ -s "$file" ] || { echo "FAIL: missing post-frame tracing source: $file" >&2; exit 1; }
done

trace_helper="$(sed -n '/^internal suspend inline fun <T> tracePostFrameWarmup(/,/^}/p' "$SOURCE")"
printf '%s\n' "$trace_helper" | grep -Fq 'android.os.Trace.beginSection(sectionName)' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'finally {' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'android.os.Trace.endSection()' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'started.elapsedNow().inWholeMilliseconds' || {
    echo "FAIL: warmup tracing must be balanced and duration-measured in finally." >&2
    exit 1
  }

expected='downloadsTransferStore downloadsRepository liveTv playerSettings p2pSettings servers metaScreen library'
actual="$(sed -n '/internal val POST_FRAME_WARMUP_TRACE_LABELS = listOf(/,/^)/p' "$SOURCE" |
  sed -n 's/^[[:space:]]*"\([^"]*\)".*/\1/p' | tr '\n' ' ' | sed 's/ $//')"
[ "$actual" = "$expected" ] || {
  echo "FAIL: trace label inventory changed: '$actual'." >&2
  exit 1
}

for name in $expected; do
  grep -Fq "tracePostFrameWarmup(\"$name\")" "$SOURCE" || {
    echo "FAIL: post-frame operation '$name' has no trace span." >&2
    exit 1
  }
done

# Trace instrumentation must remain inside existing structured warmup jobs and step wrappers.
for name in $expected; do
  grep -Fq "step(\"$name\")" "$SOURCE" || {
    echo "FAIL: original failure-isolating step wrapper for '$name' is missing." >&2
    exit 1
  }
done

grep -Fq 'postFramePhase = ::preloadPostFramePhase' "$SOURCE"
grep -Fq 'downloadsWarmup.await()' "$SOURCE"
grep -Fq 'runStartupPreloadWork(' "$SOURCE"

grep -Fq 'POST_FRAME_WARMUP_TRACE_LABELS' "$COMMON_TEST" || {
  echo "FAIL: common regression test must lock the trace label inventory." >&2
  exit 1
}
grep -Fq 'post frame trace section names stay within Android trace label limit' "$COMMON_TEST" || {
  echo "FAIL: common regression test must enforce Android trace label length." >&2
  exit 1
}

printf 'PASS: all post-frame warmup operations have balanced trace instrumentation and stable labels.\n'
