#!/usr/bin/env python3
import argparse
import hashlib
import os
import pathlib
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import json
import unittest

class QualificationError(RuntimeError):
    pass

def digest(items):
    return hashlib.sha256(json.dumps(sorted(items), ensure_ascii=True, separators=(',', ':')).encode()).hexdigest()


BASE = "3bec0c5c91d5208f6b29139ff683d58c7649d3e5"
EXPECTED_TREE = "a507f5455cdeace7a9e0fd8e0a17bd9a6ebdaf89"
HOME_FIXTURE = "7e554729e90e26d547030b8396ae1fb29e5975b2"
HOME_TEST = "composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/home/HomeCatalogSettingsRepositoryTest.kt"
BASE_COUNT = 5681
BASE_IDENTITIES = "a10b38477e6724ca0f436a95f9916ff723c53f31915f9a78a1d46e4d6efd489f"
BASE_SKIPS = "c9a2455db5fc950e814609cdc045aaf4a0639dd31d8a7eecb152005fe2c61b34"
COMMITS = ['3664dc3759e23abf7f82f20e5d3a47d03d545cad',
 'b51aa38af87136c15d741c0b9f910ceec14f994a',
 'c24607178e33c64ef84133dd8489e3285b85257b',
 '664f8dcbf016dff3bd667e406b02112267a14f60',
 'a32f512a8d25e2e7d27a69c95bacc54a71b2679a',
 'c589d45fc2884e7b1228f679c7f6e9c2239c82de',
 'f43ad184b9bb68f82bee23233937af65e39f83d2',
 '8117fb7a4fd98c6aaeae41e3d622c48edffef5fc',
 'dcc151ec5c4d862118cc1a981f52ec4059cf9413',
 'c65520761efbefd4db9dd0ef5aef327bed693619',
 'bb466f8dc0ff475e7d6e9371774aa4696bacf15b']
NEW_CASES = set(map(tuple, [['com.nuvio.app.features.autosync.AutoSyncActivityRejectionTest',
  'estimatedReferenceEndsDoNotProveActivityRejection'],
 ['com.nuvio.app.features.autosync.AutoSyncActivityRejectionTest',
  'shortTimelineDoesNotClaimFullActivityRejection'],
 ['com.nuvio.app.features.autosync.AutoSyncActivityRejectionTest',
  'unrelatedPartialTimelineDoesNotClaimFullActivityRejection'],
 ['com.nuvio.app.features.autosync.AutoSyncExtraCueEvidenceTest',
  'exactReferenceCoverageRecoversExtraTargetCues'],
 ['com.nuvio.app.features.autosync.AutoSyncExtraCueEvidenceTest', 'ordinaryExactDelayRemainsConfident'],
 ['com.nuvio.app.features.autosync.AutoSyncExtraCueEvidenceTest', 'referenceProofRejectsAmbiguousNeighbors'],
 ['com.nuvio.app.features.autosync.AutoSyncExtraCueEvidenceTest',
  'referenceProofRejectsMissingTemporalThirdAndWrongEnds'],
 ['com.nuvio.app.features.autosync.AutoSyncExtraCueEvidenceTest',
  'spliceWithDifferentOffsetsCannotUseReferenceDelayEvidence'],
 ['com.nuvio.app.features.autosync.AutoSyncExtraCueEvidenceTest', 'unrelatedReferenceDoesNotLock'],
 ['com.nuvio.app.features.autosync.AutoSyncReferenceGapTest', 'delayAlignmentBridgesLongMissingReferenceRun'],
 ['com.nuvio.app.features.autosync.AutoSyncReferenceGapTest', 'fpsAlignmentBridgesLongMissingReferenceRun'],
 ['com.nuvio.app.features.autosync.AutoSyncReferenceGapTest', 'ordinaryDelayStillLocks'],
 ['com.nuvio.app.features.autosync.AutoSyncReferenceGapTest', 'unrelatedSparseTargetIsNotAccepted'],
 ['com.nuvio.app.features.autosync.AutoSyncReliabilityAndEdgeCasesTest',
  'quietCommentaryDoesNotBecomeAReferenceEvenWithMatchingTiming'],
 ['com.nuvio.app.features.autosync.AutoSyncReliabilityAndEdgeCasesTest',
  'unrelatedQuietIndexedTimelineRemainsUnmatched'],
 ['com.nuvio.app.features.autosync.AutoSyncSparseExactTimelineTest',
  'estimatedReferenceEndsDoNotProveExactBoundaryMatch'],
 ['com.nuvio.app.features.autosync.AutoSyncSparseExactTimelineTest',
  'propagatesCancellationDuringSparseProof'],
 ['com.nuvio.app.features.autosync.AutoSyncSparseExactTimelineTest', 'rejectsAmbiguousRepeatedSparseTiming'],
 ['com.nuvio.app.features.autosync.AutoSyncSparseExactTimelineTest',
  'rejectsSparseTimelineWithWrongDurations'],
 ['com.nuvio.app.features.autosync.AutoSyncDelayPrecisionTest', 'cleanDelayRetainsPreciseOffsetAndDuration'],
 ['com.nuvio.app.features.autosync.AutoSyncDelayPrecisionTest',
  'estimatedDurationsPreserveMillisecondCueStartPrecision'],
 ['com.nuvio.app.features.autosync.AutoSyncDelayPrecisionTest',
  'refinementRejectsInconsistentAndReusedCueStarts'],
 ['com.nuvio.app.features.autosync.AutoSyncDelayPrecisionTest',
  'refinementToleratesAnOutlierButStaysInsideValidatedBin'],
 ['com.nuvio.app.features.autosync.AutoSyncNonstandardAffineTest',
  'affineEvidenceRecoversBothSignsOfNonstandardDrift'],
 ['com.nuvio.app.features.autosync.AutoSyncNonstandardAffineTest',
  'affineEvidenceRejectsRepeatingAndUnrelatedLocalPatterns'],
 ['com.nuvio.app.features.autosync.AutoSyncNonstandardAffineTest',
  'nonstandardDriftWithUnmatchedIntroAndCredits'],
 ['com.nuvio.app.features.autosync.AutoSyncNonstandardAffineTest', 'unrelatedUnevenCadencesDoNotLock'],
 ['com.nuvio.app.features.autosync.AutoSyncNonstandardAffineTest', 'usualFpsRatioRemainsAccurate'],
 ['com.nuvio.app.features.autosync.AutoSyncPeriodicAlignmentTest',
  'irregularDialogueStillLocksAtItsTrueOffset'],
 ['com.nuvio.app.features.autosync.AutoSyncPeriodicAlignmentTest', 'repeatedTimingCannotProveAUniqueDelay'],
 ['com.nuvio.app.features.autosync.AutoSyncSubtitleCueParserTest',
  'srtContinuesAcceptingWhitespaceOnlyCueSeparators'],
 ['com.nuvio.app.features.autosync.AutoSyncSubtitleCueParserTest',
  'webVttCueCanStartWithWhitespaceOnlyLineAndUseCrLf'],
 ['com.nuvio.app.features.autosync.AutoSyncSubtitleCueParserTest',
  'webVttStillRecoversWhitespaceOnlySeparatorsBeforeNextCue'],
 ['com.nuvio.app.features.autosync.AutoSyncSubtitleCueParserTest',
  'webVttWhitespaceOnlyLinesDoNotTruncateDialogue'],
 ['com.nuvio.app.features.autosync.AutoSyncTimelineTimeMapperTest',
  'nearbyTimesUseScaledDisplacementAndExactBoundariesKeepLocalAdjustment'],
 ['com.nuvio.app.features.autosync.AutoSyncTimelineTimeMapperTest',
  'nearbyUnmatchedAssSignsAndKaraokeRetainTheirOwnTimestamps'],
 ['com.nuvio.app.features.autosync.AutoSyncWideEndpointOffsetTest',
  'fullLengthFpsDriftAndWideOffsetRetainAffineAccuracy'],
 ['com.nuvio.app.features.autosync.AutoSyncWideEndpointOffsetTest',
  'fullLengthIdenticalCueTimelinesDiscoverWideDelayInEitherDirection'],
 ['com.nuvio.app.features.autosync.AutoSyncWideEndpointOffsetTest',
  'unrelatedWideTimelinesStillFailConfidenceGates'],
 ['com.nuvio.app.features.autosync.AutoSyncWideEndpointOffsetTest',
  'wideEndpointSearchEvidenceRemainsSparseAndReusable'],
 ['com.nuvio.app.features.autosync.AutoSyncWideEndpointOffsetTest',
  'wideNegativeOffsetWithUnmatchedRecapPrefix']]))

def verify_suite(cases, expected_new, base_count, base_identities, base_skips):
    if not expected_new.issubset(cases) or any(cases[key] != "pass" for key in expected_new):
        raise QualificationError("An expected added regression is missing, skipped or failing")
    baseline = set(cases) - expected_new
    if len(baseline) != base_count or digest(baseline) != base_identities:
        raise QualificationError("Original host-case identities differ from the exact integration oracle")
    if digest(key for key in baseline if cases[key] == "skipped") != base_skips:
        raise QualificationError("Original host-case skip identities differ from the oracle")
    if any(outcome not in ("pass", "skipped") for outcome in cases.values()):
        raise QualificationError("Actual combined host tests still report failures or errors")

def collect_cases(root):
    cases = {}
    files = sorted(root.rglob("TEST-*.xml"))
    if not files or len(files) > 10000 or sum(p.stat().st_size for p in files) > 100*1024*1024:
        raise QualificationError("Missing or oversized host-test reports")
    for path in files:
        if path.is_symlink() or not path.resolve().is_relative_to(root.resolve()):
            raise QualificationError("Unsafe host-test report path")
        for case in ET.parse(path).iter("testcase"):
            identity = (case.get("classname"), case.get("name"))
            if not all(identity) or identity in cases or len(cases) >= 100000:
                raise QualificationError("Missing, duplicate or unbounded host-case identity")
            cases[identity] = next((name for name in ("failure", "error", "skipped")
                                    if case.find(name) is not None), "pass")
    return cases

def git(root, *args):
    return subprocess.check_output(["git", *args], cwd=root)

def fetch_exact(root, sha, depth=2):
    subprocess.run(["git", "fetch", "--no-tags", f"--depth={depth}", "origin", sha],
                   cwd=root, check=True)
    if git(root, "cat-file", "-t", sha).strip() != b"commit":
        raise QualificationError("Pinned candidate commit unavailable")

def prepare(root):
    if git(root, "rev-parse", "HEAD").decode().strip() != BASE or git(root, "status", "--porcelain", "--untracked-files=no"):
        raise QualificationError("Expected exact clean integration checkout")
    for sha in COMMITS:
        fetch_exact(root, sha)
        parents = [line.split()[1] for line in git(root, "cat-file", "-p", sha).decode().splitlines()
                   if line.startswith("parent ")]
        if len(parents) != 1:
            raise QualificationError("Unexpected qualification commit parents")
        parent = parents[0]
        if subprocess.run(["git", "cat-file", "-e", parent], cwd=root).returncode:
            fetch_exact(root, parent, 1)
        paths = git(root, "diff", "--name-only", "-z", parent, sha).decode().rstrip("\0").split("\0")
        if not paths or any(not any(path.startswith(f"composeApp/src/{source}/kotlin/com/nuvio/app/features/autosync/")
                                   for source in ("commonMain", "commonTest", "androidHostTest")) for path in paths):
            raise QualificationError("Pinned patch changes unrelated source")
        patch = git(root, "diff", "--binary", parent, sha)
        subprocess.run(["git", "apply", "--3way", "--index"], input=patch, cwd=root, check=True)
    # Include the already-qualified test-only HTTP initialization correction to avoid
    # inheriting known order dependence from another fixture. No implementation change.
    fetch_exact(root, HOME_FIXTURE)
    paths = git(root, "diff", "--name-only", "-z", BASE, HOME_FIXTURE).decode().rstrip("\0").split("\0")
    if paths != [HOME_TEST]:
        raise QualificationError("Unexpected Home test fixture scope")
    patch = git(root, "diff", "--binary", BASE, HOME_FIXTURE)
    subprocess.run(["git", "apply", "--3way", "--index"], input=patch, cwd=root, check=True)
    verify_tree(root)
    print(json.dumps({"combined_autosync_tree": EXPECTED_TREE, "pinned_patches": len(COMMITS)}, sort_keys=True), flush=True)

def verify_tree(root):
    if git(root, "rev-parse", "HEAD").decode().strip() != BASE or git(root, "write-tree").decode().strip() != EXPECTED_TREE:
        raise QualificationError("Combined candidate does not match the locally verified exact source tree")
    if subprocess.run(["git", "diff", "--quiet"], cwd=root).returncode:
        raise QualificationError("Unexpected unstaged tracked source changes")

def write_fixture(path):
    if path.exists() or path.is_symlink():
        raise QualificationError("Refusing to overwrite an existing runtime properties file")
    # Reserved nonroutable names and explicitly nonsecret fixture values only.
    # No telemetry endpoint, real service credentials, or live discovery.
    with path.open("x", encoding="utf-8") as file:
        file.write(
            "NUVIO_ANDROID_DISTRIBUTION=playstore\n"
            "NUVIO_IOS_DISTRIBUTION=appstore\n"
            "NUVIO_SUPABASE_URL=https://host-validation.example.invalid\n"
            "NUVIO_SUPABASE_ANON_KEY=synthetic-host-publishable-key\n"
            "NUVIO_SUPABASE_FALLBACK_URL=\n"
            "SENTRY_DSN=\n"
            "TMDB_API_KEY=synthetic-host-bundled-key\n"
            "TRAKT_CLIENT_ID=\n"
            "SIMKL_CLIENT_ID=\n"
            "MDBLIST_CLIENT_ID=\n"
            "PREMIUMIZE_CLIENT_ID=\n"
            "OMDB_API_KEY=\n"
            "INTRODB_API_URL=\n"
            "IMDB_RATINGS_API_BASE_URL=\n"
            "IMDB_TAPFRAME_API_BASE_URL=\n"
            "CONTRIBUTIONS_URL=https://host-validation.example.invalid/contributors\n"
            "SUPPORTERS_WALL_URL=https://host-validation.example.invalid/supporters\n"
            "DONATIONS_BASE_URL=\n"
            "DONATIONS_DONATE_URL=\n")



def execute(root):
    verify_tree(root)
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in
            ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
             "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
             "SENTRY_DSN", "TMDB_API_KEY", "NUVIO_IOS_DISTRIBUTION", "NUVIO_ANDROID_DISTRIBUTION")):
        raise QualificationError("Qualification requires isolated Actions checkout without runtime secrets")
    properties = root / "local.properties"
    write_fixture(properties)
    try:
        with tempfile.TemporaryDirectory(prefix="nuvio-autosync-combined-") as directory:
            log = pathlib.Path(directory) / "host.log"
            command = ["./gradlew", ":composeApp:testAndroidHostTest", "--configuration-cache",
                       "-Pnuvio.android.distribution=playstore", "-Pnuvio.ios.distribution=appstore",
                       "--init-script", "scripts/gradle/host-test-outcome.init.gradle",
                       "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                       "-Dorg.gradle.vfs.watch=false",
                       "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                       "--max-workers=2", "--stacktrace", "--profile", "--console=plain"]
            started = time.monotonic()
            with log.open("w", encoding="utf-8") as output, subprocess.Popen(
                    command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                    text=True, errors="replace", bufsize=1) as process:
                for line in process.stdout:
                    output.write(line)
                    print(line, end="", flush=True)
                status = process.wait()
            results = root / "composeApp/build/test-results/testAndroidHostTest"
            subprocess.run(["python3", "scripts/tests/check-host-test-baseline.py", str(results), str(log)],
                           cwd=root, check=True)
            cases = collect_cases(results)
            print(json.dumps({"count": len(cases), **{name: sum(value == name for value in cases.values())
                  for name in ("pass", "skipped", "failure", "error")},
                  "wall_ms": round((time.monotonic() - started) * 1000), "status": status}, sort_keys=True), flush=True)
            if status != 0:
                raise QualificationError("Combined Android host invocation did not fully pass")
            verify_suite(cases, NEW_CASES, BASE_COUNT, BASE_IDENTITIES, BASE_SKIPS)
            print(json.dumps({"combined_autosync_qualification": True,
                             "original_case_set_exact": True, "original_skips_exact": True,
                             "added_cases_passed": len(NEW_CASES), "failure_count": 0}, sort_keys=True), flush=True)
    finally:
        properties.unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def test_exact_baseline_plus_only_expected_passing_tests(self):
        baseline = {('a','old'): 'pass', ('a','skip'): 'skipped'}
        new = {('b','added')}
        cases = {**baseline, ('b','added'): 'pass'}
        args = (new, 2, digest(baseline), digest([('a','skip')]))
        verify_suite(cases, *args)
        for bad in ({**cases, ('b','added'): 'skipped'}, {**cases, ('a','old'): 'failure'},
                    {('a','skip'): 'skipped', ('b','added'): 'pass'}, {**cases, ('a','unexpected'): 'pass'}):
            with self.assertRaises(QualificationError):
                verify_suite(bad, *args)

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test", action="store_true")
    modes.add_argument("--prepare", action="store_true")
    modes.add_argument("--run", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__])
    else:
        try:
            if args.prepare:
                prepare(pathlib.Path.cwd().resolve())
            else:
                execute(pathlib.Path.cwd().resolve())
        except (QualificationError, OSError, subprocess.SubprocessError, ET.ParseError) as exc:
            detail = str(exc) if isinstance(exc, QualificationError) else "Combined qualification command failed"
            parser.exit(1, f"Qualification failed: {detail}\n")
