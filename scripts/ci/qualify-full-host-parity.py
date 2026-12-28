#!/usr/bin/env python3
"""Synthetic Full-host feasibility only; no APK, reuse promotion or cache export."""
from collections import Counter
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import stat
import sys
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

REPO = "jeff25steve/NuvioMobile-Enhanced-test"
HEAD = "8eaf7a41cbe68ab23ddd400ae600a162d522f9f5"
RUN = 52236489307
JOB = 161535879125
ARTIFACTS = {
    18025623659: ("nuvio-android-host-regression-" + HEAD + "-1", 3449633,
                 "ddc5ef5cbbc125f2b16fcf9ffaf79119a8736f22422028eb1305efb1b15911cc"),
    18026826275: ("nuvio-patched-media3-ui-1.11.1", 316196,
                 "0ec1446990753832bc3d73fffebb3c800dcd9856fe5797b9cd014c6cf3d8cdc7"),
}
EXPECTED_FULL_CASES = {
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "overlappingAccountCleanupHoldsRemainClosedUntilAllFinish", "pass"),
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "failedCleanupStartRollsBackItsGateDepth", "pass"),
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "failedNestedCleanupStartPreservesTheExistingCleanupLease", "pass"),
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "accountCleanupBlocksNewPluginWorkUntilCleanupFinishes", "pass"),
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "profileChangeInvalidatesPreviousPluginRefresh", "pass"),
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "accountCleanupInvalidatesPendingPluginCacheWrites", "pass"),
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "returningToEarlierProfileDoesNotReviveOldRefresh", "pass"),
    ("com.nuvio.app.features.plugins.PluginProfileOperationGateTest", "repeatedReadsForSameProfileKeepCurrentRefreshValid", "pass"),
    ("com.nuvio.app.features.plugins.PluginProviderTestLogicTest", "recent titles keep the latest six and move repeated titles to the front", "pass"),
    ("com.nuvio.app.features.plugins.PluginScraperCodeFileStoreTest", "scraperCodeRoundTripsWithoutRewritingUnlessRequested", "pass"),
    ("com.nuvio.app.features.plugins.PluginSettingsLayoutTest", "optionsAcceptObjectsAndPlainValuesAndSkipTheRest", "pass"),
    ("com.nuvio.app.features.plugins.PluginSettingsLayoutTest", "valuesOfAnotherTypeAreIgnored", "pass"),
    ("com.nuvio.app.features.plugins.PluginSettingsLayoutTest", "malformedEditableFieldsNeverCreateAnEmptyKey", "pass"),
    ("com.nuvio.app.features.plugins.PluginSyncTest", "emptyRemoteRemovesCachedPluginsWithoutUploadingAndStaysEmptyAfterReload", "pass"),
    ("com.nuvio.app.features.plugins.PluginSyncTest", "nonemptyRemoteRemovesOnlyDeletedPluginsWithoutUploading", "pass"),
    ("com.nuvio.app.features.plugins.PluginSyncTest", "failedPullPreservesCachedPluginsWithoutUploading", "pass"),
    ("com.nuvio.app.features.plugins.PluginSyncTest", "automaticRefreshDoesNotUploadPlugins", "pass"),
    ("com.nuvio.app.features.plugins.PluginSyncTest", "explicitRemovalStillUploadsTheUpdatedPlugins", "pass"),
    ("com.nuvio.app.features.plugins.PluginSyncTest", "emptyRemoteRemovesCachedAddonsWithoutUploadingAndStaysEmptyAfterReload", "pass"),
    ("com.nuvio.app.features.plugins.runtime.BinaryFetchTest", "rawRequestAndResponseBodiesPreserveExactBytes", "pass"),
    ("com.nuvio.app.features.trailer.InAppYouTubeExtractorSingleUrlTest", "single url mode uses the master playlist, not the best variant", "pass"),
    ("com.nuvio.app.features.trailer.InAppYouTubeExtractorSingleUrlTest", "single url mode has no manifest when there is none or it is blank", "pass"),
    ("com.nuvio.app.features.trailer.InAppYouTubeExtractorSingleUrlTest", "blank input resolves to nothing without a network call", "pass"),
    ("com.nuvio.app.features.trailer.TrailerReachabilityProbeTest", "probe returns after status without consuming the delayed body", "pass"),
    ("com.nuvio.app.features.trailer.TrailerReachabilityProbeTest", "cancelling the probe cancels the pending okhttp call", "pass"),
    ("com.nuvio.app.features.trailer.TrailerReachabilityProbeTest", "non successful http responses are not reachable", "pass"),
    ("com.nuvio.app.features.updater.AppUpdaterControllerTest", "forcedChecksDoNotOfferEqualOrOlderVersions", "pass"),
    ("com.nuvio.app.features.updater.AppUpdaterControllerTest", "manualChecksCanShowAnIgnoredNewerRelease", "pass"),
    ("com.nuvio.app.features.updater.AppUpdaterControllerTest", "channelChangeDiscardsPendingUpdate", "pass"),
    ("com.nuvio.app.features.updater.AppUpdaterControllerTest", "channelChangeChecksNewChannelAndIgnoresLateResults", "pass"),
    ("com.nuvio.app.features.updater.AppUpdaterControllerTest", "noEligibleReleaseDoesNotOpenErrorDialog", "pass"),
    ("com.nuvio.app.features.updater.AppUpdaterControllerTest", "channelChangeCancelsDebugDownloadAndClearsItsState", "pass"),
    ("com.nuvio.app.features.updater.UpdatePreferencesTest", "betaDefaultSurvivesPromotionToStable", "pass"),
    ("com.nuvio.app.features.updater.UpdatePreferencesTest", "stableChoiceSurvivesInstallingABetaBuild", "pass"),
    ("com.nuvio.app.features.updater.UpdatePreferencesTest", "changingChannelClearsIgnoredRelease", "pass"),
    ("com.nuvio.app.features.updater.UpdatePreferencesTest", "initializationAndReselectingChannelPreserveIgnoredRelease", "pass"),
    ("com.nuvio.app.features.updater.UpdatePreferencesTest", "invalidSavedChannelIsReplacedByBuildDefault", "pass"),
}


def require(ok, msg):
    if not ok:
        raise ValueError(msg)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def api(path):
    req = urllib.request.Request("https://api.github.com/repos/" + REPO + path,
                                 headers={"Authorization": "Bearer " + os.environ["GITHUB_TOKEN"],
                                          "Accept": "application/vnd.github+json"})
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=30) as result:
        return json.load(result)


def verify_metadata():
    run = api(f"/actions/runs/{RUN}")
    require(run["id"] == RUN and run["repository"]["full_name"] == REPO
            and run["head_repository"]["full_name"] == REPO and run["run_attempt"] == 1
            and run["head_sha"] == HEAD and run["head_branch"] == "main-build-testing"
            and run["event"] == "push", "Wrong prior run identity")
    jobs = api(f"/actions/runs/{RUN}/jobs?per_page=100")["jobs"]
    found = [j for j in jobs if j["id"] == JOB]
    require(len(found) == 1, "Missing exact Store host job")
    job = found[0]
    require(job["run_id"] == RUN and job["run_attempt"] == 1 and job["head_sha"] == HEAD
            and job["conclusion"] == "success", "Prior strict host not successful")
    names = ("Run Android host regression tests", "Enforce no new Android host regression failures",
             "Upload Android host regression diagnostics", "Verify patched Media3 UI AAR for benchmark publication",
             "Upload patched Media3 UI AAR")
    for name in names:
        steps = [s for s in job["steps"] if s["name"] == name]
        require(len(steps) == 1 and steps[0]["conclusion"] == "success", "Missing prior exact step: " + name)
    records = api(f"/actions/runs/{RUN}/artifacts?per_page=100")["artifacts"]
    for aid, (name, size, digest) in ARTIFACTS.items():
        matches = [a for a in records if a["id"] == aid]
        require(len(matches) == 1, "Missing exact artifact")
        a = matches[0]
        require(a["name"] == name and not a["expired"] and a["size_in_bytes"] == size
                and a["digest"] == "sha256:" + digest, "Wrong artifact metadata")
        link = a["workflow_run"]
        require(link["id"] == RUN and link["repository_id"] == run["repository"]["id"]
                and link["head_repository_id"] == run["head_repository"]["id"]
                and link["head_sha"] == HEAD and link["head_branch"] == "main-build-testing",
                "Invalid artifact association")


def raw_archive(directory, artifact):
    name, size, digest = ARTIFACTS[artifact]
    files = list(Path(directory).iterdir())
    require(len(files) == 1 and files[0].is_file() and not files[0].is_symlink(), "Unexpected download")
    raw = files[0].read_bytes()
    require(len(raw) == size and hashlib.sha256(raw).hexdigest() == digest, "Raw ZIP identity differs")
    result = {}
    total = 0
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        for i in z.infolist():
            p = PurePosixPath(i.filename)
            require(not p.is_absolute() and ".." not in p.parts and "\\" not in i.filename
                    and not stat.S_ISLNK(i.external_attr >> 16), "Unsafe diagnostic ZIP entry")
            if i.is_dir():
                continue
            require(i.filename == p.as_posix() and i.filename not in result, "Duplicate or noncanonical entry")
            total += i.file_size
            require(total < 200_000_000 and i.file_size < 60_000_000, "Diagnostic ZIP too large")
            result[i.filename] = z.read(i)
    return result


def install_ui(directory, target):
    rows = raw_archive(directory, 18026826275)
    require(set(rows) == {"media3-ui-1.11.1.aar"}, "Unexpected AAR archive inventory")
    data = rows["media3-ui-1.11.1.aar"]
    require(hashlib.sha256(data).hexdigest() == "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab",
            "Wrong UI SHA")
    require(hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest() == "6ca522abe745785ef62b6a06793ff1af87399c35",
            "Wrong UI Git blob")
    with Path(target).open("xb") as f:
        f.write(data)


def verified_inventory(rows):
    checksum = rows.get("SHA256SUMS")
    require(checksum is not None, "Missing previous diagnostic checksum")
    seen = set()
    for line in checksum.decode().splitlines():
        m = re.fullmatch(r"([0-9a-f]{64})  benchmark-diagnostics/(.+)", line)
        require(m is not None, "Invalid checksum line")
        digest, name = m.groups()
        require(name not in seen and name in rows and name != "SHA256SUMS", "Missing/duplicate checksum target")
        require(hashlib.sha256(rows[name]).hexdigest() == digest, "Diagnostic file checksum mismatch")
        seen.add(name)
    require(seen == set(rows) - {"SHA256SUMS"}, "Checksum inventory differs")


def cases(xmls):
    result = Counter()
    require(len(xmls) > 0, "No test XML")
    for name, raw in sorted(xmls.items()):
        root = ET.fromstring(raw)
        require(root.tag == "testsuite", "Unexpected XML root")
        found = root.findall("testcase")
        require(len(found) == int(root.attrib["tests"]), "Testcase count mismatch")
        outcomes = Counter()
        for case in found:
            tags = [x for x in ("failure", "error", "skipped") if case.find(x) is not None]
            require(len(tags) <= 1, "Ambiguous test result")
            status = tags[0] if tags else "pass"
            outcomes[status] += 1
            result[(case.attrib["classname"], case.attrib["name"], status)] += 1
        for tag, attr in (("failure", "failures"), ("error", "errors"), ("skipped", "skipped")):
            require(outcomes[tag] == int(root.attrib.get(attr, "0")), "XML outcome count mismatch")
    return result


def compare(store, full):
    missing = store - full
    extra = full - store
    expected = Counter({key: 1 for key in EXPECTED_FULL_CASES})
    missing_full = expected - extra
    unexpected = extra - expected
    report = {
        "store_cases": sum(store.values()), "full_cases": sum(full.values()),
        "missing_or_changed_store": [list(k) + [n] for k,n in sorted(missing.items())],
        "extra_full": [list(k) + [n] for k,n in sorted(extra.items())],
        "expected_full_cases_missing": [list(k) + [n] for k,n in sorted(missing_full.items())],
        "unexpected_extra": [list(k) + [n] for k,n in sorted(unexpected.items())],
    }
    report["parity"] = not (missing or unexpected or missing_full)
    return report


def store_cases(directory):
    rows = raw_archive(directory, 18025623659)
    verified_inventory(rows)
    prefix = "host-tests/test-results/testAndroidHostTest/"
    return cases({name: raw for name, raw in rows.items()
                  if name.startswith(prefix) and name.endswith(".xml") and name.count("/") == 3})


def run_compare(directory, full_dir):
    store = store_cases(directory)
    full = cases({p.name: p.read_bytes() for p in Path(full_dir).glob("TEST-*.xml") if p.is_file() and not p.is_symlink()})
    result = compare(store, full)
    print(json.dumps(result, indent=2))
    require(result["parity"], "Full host is not an exact superset of Store host outcomes")


if __name__ == "__main__":
    if sys.argv[1:] == ["--verify-metadata"]:
        verify_metadata()
    elif len(sys.argv) == 3 and sys.argv[1] == "--verify-store":
        print("Verified Store raw cases:", sum(store_cases(sys.argv[2]).values()))
    elif len(sys.argv) == 4 and sys.argv[1] == "--install-ui":
        install_ui(*sys.argv[2:])
    elif len(sys.argv) == 4 and sys.argv[1] == "--compare":
        run_compare(*sys.argv[2:])
    else:
        raise SystemExit("Invalid research operation")
