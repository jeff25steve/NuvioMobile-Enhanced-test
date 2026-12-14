#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/core/startup/StartupPreloader.kt"
COMMON_TEST="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/core/startup/StartupPreloaderTest.kt"
ANDROID_TRACE="$ROOT_DIR/composeApp/src/androidMain/kotlin/com/nuvio/app/core/startup/PlatformTrace.android.kt"
EXPECT_TRACE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/core/startup/PlatformTrace.kt"
IOS_TRACE="$ROOT_DIR/composeApp/src/iosMain/kotlin/com/nuvio/app/core/startup/PlatformTrace.ios.kt"
DESKTOP_TRACE="$ROOT_DIR/composeApp/src/desktopMain/kotlin/com/nuvio/app/core/startup/PlatformTrace.desktop.kt"

for file in "$SOURCE" "$COMMON_TEST" "$EXPECT_TRACE" "$ANDROID_TRACE" "$IOS_TRACE" "$DESKTOP_TRACE"; do
  [ -s "$file" ] || { echo "FAIL: missing post-frame tracing source: $file" >&2; exit 1; }
done

trace_helper="$(sed -n '/^internal suspend inline fun <T> tracePostFrameWarmup(/,/^}/p' "$SOURCE")"
printf '%s\n' "$trace_helper" | grep -Fq 'runCatching { beginTrace(sectionName) }.getOrNull()' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'val traceCookie' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'if (traceCookie != null)' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'runCatching { endTrace(sectionName, traceCookie) }' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'finally {' &&
  printf '%s\n' "$trace_helper" | grep -Fq 'started.elapsedNow().inWholeMilliseconds' || {
    echo "FAIL: async warmup tracing must pair its original name/cookie and measure duration in finally." >&2
    exit 1
  }

# Android system tracing must stay in androidMain; shared and non-Android source sets
# must not reference android.os.Trace directly.
grep -Fq 'internal expect fun beginPlatformAsyncTraceSection(name: String): Int?' "$EXPECT_TRACE"
grep -Fq 'internal expect fun endPlatformAsyncTraceSection(name: String, cookie: Int)' "$EXPECT_TRACE"
grep -Fq 'Trace.beginAsyncSection(name, cookie)' "$ANDROID_TRACE"
grep -Fq 'Trace.endAsyncSection(name, cookie)' "$ANDROID_TRACE"
grep -Fq 'AtomicInteger' "$ANDROID_TRACE"
grep -Fq 'Build.VERSION.SDK_INT < Build.VERSION_CODES.Q' "$ANDROID_TRACE"
! grep -Fq 'Trace.beginSection(name)' "$ANDROID_TRACE"
! grep -Fq 'Trace.endSection()' "$ANDROID_TRACE"
! grep -Fq 'android.os.Trace' "$SOURCE"
grep -Fq 'actual fun beginPlatformAsyncTraceSection(name: String): Int? = null' "$IOS_TRACE"
grep -Fq 'actual fun endPlatformAsyncTraceSection(name: String, cookie: Int) = Unit' "$IOS_TRACE"
grep -Fq 'actual fun beginPlatformAsyncTraceSection(name: String): Int? = null' "$DESKTOP_TRACE"
grep -Fq 'actual fun endPlatformAsyncTraceSection(name: String, cookie: Int) = Unit' "$DESKTOP_TRACE"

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

grep -Fq 'StartupPhaseCoordinator(scope, ::preloadCriticalPhase, ::preloadPostFramePhase)' "$SOURCE"
grep -Fq 'downloadsWarmup.await()' "$SOURCE"
grep -Fq 'runStartupPreloadWork(' "$SOURCE"

grep -Fq 'POST_FRAME_WARMUP_TRACE_LABELS' "$COMMON_TEST" && grep -Fq 'async trace cookie remains paired across dispatcher switch' "$COMMON_TEST" || {
  echo "FAIL: common regression test must lock the trace label inventory." >&2
  exit 1
}
grep -Fq 'post frame async trace labels stay within Android trace label limit' "$COMMON_TEST" || {
  echo "FAIL: common regression test must enforce Android trace label length." >&2
  exit 1
}

printf 'PASS: all post-frame warmup operations have balanced trace instrumentation and stable labels.\n'
