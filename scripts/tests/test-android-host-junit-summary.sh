#!/usr/bin/env bash
set -Eeuo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SUMMARIZER="$ROOT_DIR/scripts/summarize-android-host-test-results.py"
WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"

expect_contains() {
  local expected="$1"
  local file="$2"
  grep -Fq -- "$expected" "$file" || {
    echo "FAIL: expected '$expected' in $file." >&2
    exit 1
  }
}

expect_not_contains() {
  local unexpected="$1"
  local file="$2"
  if grep -Fq -- "$unexpected" "$file"; then
    echo "FAIL: unexpected '$unexpected' in $file." >&2
    exit 1
  fi
}
for expected in \
  'name: Summarize Android host test failures' \
  'if: always()' \
  '--reports-dir benchmark-diagnostics/host-tests' \
  '--gradle-log benchmark-diagnostics/host-tests/gradle.log' \
  '--output benchmark-diagnostics/host-tests/junit-summary.md' \
  '>> "$GITHUB_STEP_SUMMARY"' \
  'name: Create Android host diagnostic checksums' \
  'find benchmark-diagnostics -type f ! -name SHA256SUMS -print0' \
  'sha256sum --check --strict benchmark-diagnostics/SHA256SUMS'; do
  expect_contains "$expected" "$WORKFLOW"
done

# Summary generation is diagnostic, but a broken summarizer must remain visible.
if grep -A5 -F 'name: Summarize Android host test failures' "$WORKFLOW" | grep -Fq 'continue-on-error: true'; then
  echo "FAIL: host JUnit summary errors must not be silently suppressed." >&2
  exit 1
fi

# Reject the legacy non-strict invocation in the checksum step itself.
if grep -A5 -F 'name: Create Android host diagnostic checksums' "$WORKFLOW" |
  grep -Eq 'sha256sum[[:space:]]+--check[[:space:]]+benchmark-diagnostics/SHA256SUMS'; then
  echo "FAIL: diagnostic checksum verification must use --strict." >&2
  exit 1
fi
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
REPORTS="$TMP/reports"
mkdir -p "$REPORTS/nested"
cat > "$REPORTS/nested/TEST-results.xml" <<'XML'
<testsuites xmlns="urn:junit">
  <testsuite name="host" tests="7" failures="2" errors="2" skipped="1">
    <testcase classname="com.nuvio.PlayerTest" name="plays normally"/>
    <testcase classname="com.nuvio.PlayerTest" name="rejects stale callback">
      <failure message="expected active generation">stale callback accepted</failure>
    </testcase>
    <testcase classname="com.nuvio.DownloadTest" name="restores job">
      <error message="scheduler unavailable">lookup failed</error>
    </testcase>
    <testcase classname="com.nuvio.LibraryTest" name="skips unsupported device">
      <skipped message="not supported"/>
    </testcase>
    <testcase classname="com.nuvio.PlayerTest" name="reports multiple assertions">
      <failure message="first assertion"/>
      <failure message="second assertion"/>
    </testcase>
    <testcase classname="com.nuvio.DownloadTest" name="reports mixed diagnostics">
      <failure message="assertion failed"/>
      <error message="fixture teardown failed"/>
    </testcase>
    <testcase classname="com.nuvio.NetworkTest" name="recovers after retry">
      <flakyFailure message="first attempt timed out">retry succeeded</flakyFailure>
    </testcase>
  </testsuite>
</testsuites>
XML
mkdir -p "$REPORTS/buildSrc-test-results"
cat > "$REPORTS/buildSrc-test-results/TEST-buildSrc.xml" <<'XML'
<testsuite name="buildSrc" tests="2">
  <testcase classname="com.nuvio.BuildLogicTest" name="configures android variants"/>
</testsuite>
XML
mkdir -p "$REPORTS/other"
printf '<testsuite><testcase>' > "$REPORTS/nested/malformed.xml"
printf '<testsuite><testcase>' > "$REPORTS/other/malformed.xml"
printf '\377\376\377' > "$REPORTS/other/invalid-encoding.xml"
GRADLE_LOG="$TMP/gradle.log"
cat > "$GRADLE_LOG" <<'LOG'
> Task :composeApp:compileAndroidHostTest FAILED
e: file:///home/runner/work/NuvioMobile-Enhanced-test/NuvioMobile-Enhanced-test/composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/downloads/AndroidDownloadTransferTest.kt:107:13 Type inference failed. Specify the type parameter explicitly.
BUILD FAILED in 4m 6s
LOG
OUTPUT="$TMP/summary.md"
python3 "$SUMMARIZER" --reports-dir "$REPORTS" --gradle-log "$GRADLE_LOG" --output "$OUTPUT" > "$TMP/stdout"
expect_contains '### Compose Android host regression tests' "$OUTPUT"
expect_contains 'Test cases: **7**' "$OUTPUT"
expect_contains 'Passed: **1**' "$OUTPUT"
expect_contains 'Gradle execution diagnostics' "$OUTPUT"
expect_contains 'AndroidDownloadTransferTest.kt:107:13' "$OUTPUT"
expect_contains 'composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/downloads/AndroidDownloadTransferTest.kt:107:13' "$OUTPUT"
expect_not_contains 'NuvioMobile-Enhanced-test/composeApp/src/androidHostTest/' "$OUTPUT"
expect_contains 'Type inference failed' "$OUTPUT"
expect_contains '### Gradle build-logic tests' "$OUTPUT"
expect_contains 'Test cases: **1**' "$OUTPUT"
expect_contains 'Passed: **1**' "$OUTPUT"
expect_contains 'Failed: **2**' "$OUTPUT"
expect_contains 'Errors: **2**' "$OUTPUT"
expect_contains 'Skipped: **1**' "$OUTPUT"
expect_contains 'Flaky retries: **1**' "$OUTPUT"
expect_contains 'com.nuvio.NetworkTest &gt; recovers after retry' "$OUTPUT"
expect_contains '(flaky retry): first attempt timed out' "$OUTPUT"
expect_contains 'com.nuvio.PlayerTest &gt; rejects stale callback' "$OUTPUT"
expect_contains 'com.nuvio.DownloadTest &gt; restores job' "$OUTPUT"
expect_contains 'com.nuvio.PlayerTest &gt; reports multiple assertions' "$OUTPUT"
expect_contains 'com.nuvio.DownloadTest &gt; reports mixed diagnostics' "$OUTPUT"
expect_contains 'Malformed XML files: **3**' "$OUTPUT"
expect_contains 'Summary is incomplete; 3 malformed XML report(s) were excluded' "$OUTPUT"
expect_contains 'nested/malformed.xml' "$OUTPUT"
expect_contains 'other/malformed.xml' "$OUTPUT"
expect_contains 'other/invalid-encoding.xml' "$OUTPUT"
expect_contains 'JUnit suite metadata disagrees with testcase elements in 1 comparison(s)' "$OUTPUT"
expect_contains 'buildSrc-test-results/TEST-buildSrc.xml: testsuite tests reports 2 but observed 1' "$OUTPUT"
python3 "$SUMMARIZER" --reports-dir "$TMP/no-reports" --output "$TMP/empty.md" >/dev/null
expect_contains 'No JUnit XML reports were found' "$TMP/empty.md"
EMPTY_SUITE="$TMP/empty-suite"
mkdir -p "$EMPTY_SUITE"
printf '%s\n' '<testsuite name="empty" tests="0"/>' > "$EMPTY_SUITE/TEST-empty.xml"
python3 "$SUMMARIZER" --reports-dir "$EMPTY_SUITE" --output "$TMP/zero-tests.md" >/dev/null
expect_contains 'Warning:** No testcase elements were found' "$TMP/zero-tests.md"

# The retained diagnostic artifact carries a per-file integrity manifest. Exercise
# the exact production collection command, including paths containing spaces.
ARTIFACTS="$TMP/diagnostics"
mkdir -p "$ARTIFACTS/nested"
printf '%s\n' 'Gradle failure evidence' > "$ARTIFACTS/nested/host test.log"
(
  cd "$ARTIFACTS"
  find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 -r sha256sum > SHA256SUMS
  sha256sum --check --strict SHA256SUMS
)
printf '%s\n' tampered >> "$ARTIFACTS/nested/host test.log"
if (cd "$ARTIFACTS" && sha256sum --check --strict SHA256SUMS >/dev/null 2>&1); then
  echo "FAIL: modified diagnostic evidence passed checksum verification." >&2
  exit 1
fi
echo "PASS: diagnostic checksums verify original files and reject tampering."

echo "PASS: host/build-logic totals, metadata reconciliation, nested reports, failure classes, malformed/empty reports and checksum tampering are covered."
