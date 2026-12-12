#!/usr/bin/env bash
set -Eeuo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SUMMARIZER="$ROOT_DIR/scripts/summarize-android-host-test-results.py"
WORKFLOW="$ROOT_DIR/.github/workflows/android-host-regression.yml"
for expected in \
  'name: Summarize Android host test failures' \
  'if: always()' \
  'continue-on-error: true' \
  '--reports-dir benchmark-diagnostics/host-tests' \
  '--output benchmark-diagnostics/host-tests/junit-summary.md' \
  '>> "$GITHUB_STEP_SUMMARY"'; do
  grep -Fq -- "$expected" "$WORKFLOW" || {
    echo "FAIL: host JUnit summary workflow contract missing '$expected'." >&2
    exit 1
  }
done
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
REPORTS="$TMP/reports"
mkdir -p "$REPORTS/nested"
cat > "$REPORTS/nested/TEST-results.xml" <<'XML'
<testsuites xmlns="urn:junit">
  <testsuite name="host" tests="4" failures="1" errors="1" skipped="1">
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
  </testsuite>
</testsuites>
XML
mkdir -p "$TMP/buildSrc-test-results"
cat > "$TMP/buildSrc-test-results/TEST-buildSrc.xml" <<'XML'
<testsuite name="buildSrc">
  <testcase classname="com.nuvio.BuildLogicTest" name="configures android variants"/>
</testsuite>
XML
printf '<testsuite><testcase>' > "$REPORTS/malformed.xml"
OUTPUT="$TMP/summary.md"
python3 "$SUMMARIZER" --reports-dir "$TMP" --output "$OUTPUT" > "$TMP/stdout"
grep -Fq 'Test cases: **5**' "$OUTPUT"
grep -Fq 'Passed: **2**' "$OUTPUT"
grep -Fq 'Failed: **1**' "$OUTPUT"
grep -Fq 'Errors: **1**' "$OUTPUT"
grep -Fq 'Skipped: **1**' "$OUTPUT"
grep -Fq 'com.nuvio.PlayerTest &gt; rejects stale callback' "$OUTPUT"
grep -Fq 'com.nuvio.DownloadTest &gt; restores job' "$OUTPUT"
grep -Fq 'Malformed XML files: **1**' "$OUTPUT"
python3 "$SUMMARIZER" --reports-dir "$TMP/no-reports" --output "$TMP/empty.md" >/dev/null
grep -Fq 'No JUnit XML reports were found' "$TMP/empty.md"
echo "PASS: JUnit summary counts namespaced nested reports, separates failures/errors/skips, records malformed XML and handles missing reports."
