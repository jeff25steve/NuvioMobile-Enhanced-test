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
  '>> "$GITHUB_STEP_SUMMARY"' \
  'name: Create Android host diagnostic checksums' \
  'find . -type f ! -name SHA256SUMS -print0' \
  'sha256sum --check SHA256SUMS'; do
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
    <testcase classname="com.nuvio.PlayerTest" name="reports multiple assertions">
      <failure message="first assertion"/>
      <failure message="second assertion"/>
    </testcase>
    <testcase classname="com.nuvio.DownloadTest" name="reports mixed diagnostics">
      <failure message="assertion failed"/>
      <error message="fixture teardown failed"/>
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
mkdir -p "$REPORTS/other"
printf '<testsuite><testcase>' > "$REPORTS/nested/malformed.xml"
printf '<testsuite><testcase>' > "$REPORTS/other/malformed.xml"
OUTPUT="$TMP/summary.md"
python3 "$SUMMARIZER" --reports-dir "$TMP" --output "$OUTPUT" > "$TMP/stdout"
grep -Fq 'Test cases: **7**' "$OUTPUT"
grep -Fq 'Passed: **2**' "$OUTPUT"
grep -Fq 'Failed: **2**' "$OUTPUT"
grep -Fq 'Errors: **2**' "$OUTPUT"
grep -Fq 'Skipped: **1**' "$OUTPUT"
grep -Fq 'com.nuvio.PlayerTest &gt; rejects stale callback' "$OUTPUT"
grep -Fq 'com.nuvio.DownloadTest &gt; restores job' "$OUTPUT"
grep -Fq 'com.nuvio.PlayerTest &gt; reports multiple assertions' "$OUTPUT"
grep -Fq 'com.nuvio.DownloadTest &gt; reports mixed diagnostics' "$OUTPUT"
grep -Fq 'Malformed XML files: **2**' "$OUTPUT"
grep -Fq 'Summary is incomplete; 2 malformed XML report(s) were excluded' "$OUTPUT"
grep -Fq 'nested/malformed.xml' "$OUTPUT"
grep -Fq 'other/malformed.xml' "$OUTPUT"
python3 "$SUMMARIZER" --reports-dir "$TMP/no-reports" --output "$TMP/empty.md" >/dev/null
grep -Fq 'No JUnit XML reports were found' "$TMP/empty.md"

# The retained diagnostic artifact carries a per-file integrity manifest. Exercise
# the exact production collection command, including paths containing spaces.
ARTIFACTS="$TMP/diagnostics"
mkdir -p "$ARTIFACTS/nested"
printf '%s\n' 'Gradle failure evidence' > "$ARTIFACTS/nested/host test.log"
(
  cd "$ARTIFACTS"
  find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 -r sha256sum > SHA256SUMS
  sha256sum --check SHA256SUMS
)
printf '%s\n' tampered >> "$ARTIFACTS/nested/host test.log"
if (cd "$ARTIFACTS" && sha256sum --check SHA256SUMS >/dev/null 2>&1); then
  echo "FAIL: modified diagnostic evidence passed checksum verification." >&2
  exit 1
fi
echo "PASS: diagnostic checksums verify original files and reject tampering."

echo "PASS: JUnit summary counts namespaced nested reports, separates failures/errors/skips, records malformed XML and handles missing reports."
