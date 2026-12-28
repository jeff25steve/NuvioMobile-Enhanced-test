#!/usr/bin/env python3
"""Read-only historical #815 qualification. No production check or APK publication."""
from __future__ import annotations

import datetime as dt
import hashlib
import importlib.util
import io
import json
import os
import pathlib
import re
import struct
import subprocess
import sys
import time
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("reuse_oracle", ROOT / "scripts/ci/qualify-pr-apk-reuse.py")
oracle = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = oracle
SPEC.loader.exec_module(oracle)

REPO = "jeff25steve/NuvioMobile-Enhanced-test"
REPO_ID = 1400738910
BASE = "bca2d325b1e9378bf5532cca2e186c50e4bdcdbc"
OLD_HEAD = "f7c4e6edc8c30b9a9aa1e63dfbe124269eb44a51"
NEW_HEAD = "76dca9bbd9314481e1aee16c072e3eab17aa955e"
OLD_TESTED = "9a893abba3c09b8505293acd0062f23ab1ea12ac"
NEW_TESTED = "075a1cba8542a980fe93598116274155398e9f1c"
BRANCH = "dot/keyless-owned-similar-credit-artwork"
OLD_RUN = 52231080501
NEW_RUN = 52233258152
HOST_RUN = 52233258082
MAX_API = 4 * 1024 * 1024


def require(condition, label):
    if not condition:
        raise SystemExit("FAIL: " + label)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def github(path):
    # Only the fixed official API origin and hardcoded repository/run endpoints.
    request = urllib.request.Request("https://api.github.com/repos/" + REPO + path, headers={
        "Accept": "application/vnd.github+json",
        "Authorization": "Bearer " + os.environ["GITHUB_TOKEN"],
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "nuvio-pr-apk-reuse-research",
    })
    with urllib.request.build_opener(NoRedirect).open(request, timeout=30) as response:
        require(response.status == 200, "GitHub API status")
        raw = response.read(MAX_API + 1)
    require(len(raw) <= MAX_API, "GitHub API response bound")
    return json.loads(raw)


def run_data(run_id):
    run = github(f"/actions/runs/{run_id}")
    pages = github(f"/actions/runs/{run_id}/jobs?per_page=100")
    artifacts = github(f"/actions/runs/{run_id}/artifacts?per_page=100")
    require(pages["total_count"] == len(pages["jobs"]), "truncated jobs")
    require(artifacts["total_count"] == len(artifacts["artifacts"]), "truncated artifacts")
    return run, pages["jobs"], artifacts["artifacts"]


def downloaded(directory, max_bytes):
    path = pathlib.Path(directory)
    require(path.is_dir() and not path.is_symlink(), "download directory")
    entries = list(path.rglob("*"))
    require(not any(item.is_symlink() for item in entries), "download symlink")
    files = [item for item in entries if item.is_file()]
    require(len(files) == 1 and 1 <= files[0].stat().st_size <= max_bytes, "download count/size")
    return files[0].read_bytes()


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, timeout=30,
                                   env={**os.environ, "GIT_NO_LAZY_FETCH": "1"})


def parents(sha):
    require(git("cat-file", "-t", sha).strip() == b"commit", "exact git commit")
    raw = git("cat-file", "-p", sha).split(b"\n\n", 1)[0]
    return tuple(line[7:].decode("ascii") for line in raw.splitlines() if line.startswith(b"parent "))


def check_step(job, name):
    step = oracle._unique(job["steps"], lambda x: x.get("name") == name)
    require(step["status"] == "completed" and step["conclusion"] == "success", name)


def verify_run(run, head, name, workflow_id):
    require(run["repository"]["id"] == REPO_ID and run["head_repository"]["id"] == REPO_ID
            and run["head_sha"] == head and run["head_branch"] == BRANCH
            and run["name"] == name and run["workflow_id"] == workflow_id
            and run["event"] == "pull_request" and run["status"] == "completed"
            and run["conclusion"] == "success" and run["run_attempt"] == 1,
            "historical exact run")


def verify_host_archive(raw):
    expected = "848f9052c9a253def7375cdf97b9088451c80548a31007fdc89bf86b07798d72"
    require(hashlib.sha256(raw).hexdigest() == expected, "corrected host raw archive hash")
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        infos = z.infolist()
        names = {x.filename for x in infos}
        require(len(infos) == len(names) == 2095 and sum(x.file_size for x in infos) < 32*1024*1024
                and all(not x.is_dir() and 0 <= x.file_size < 4*1024*1024 for x in infos),
                "host archive bounded inventory")
        checks = {}
        for line in z.read("SHA256SUMS").decode("utf-8").splitlines():
            match = re.fullmatch(r"([0-9a-f]{64})  benchmark-diagnostics/(.+)", line)
            require(match is not None, "host checksum grammar")
            digest, name = match.groups()
            require(name not in checks and name in names and name != "SHA256SUMS", "host checksum membership")
            checks[name] = digest
        require(set(checks) == names - {"SHA256SUMS"}, "host checksum inventory")
        for name, digest in checks.items():
            require(hashlib.sha256(z.read(name)).hexdigest() == digest, "host checksum mismatch")
        totals = {}
        for label, prefix in (
            ("compose", "host-tests/test-results/testAndroidHostTest/TEST-"),
            ("build_logic", "host-tests/buildSrc-test-results/test/TEST-"),
        ):
            reports = [name for name in names if name.startswith(prefix) and name.endswith(".xml")]
            sums = [0, 0, 0, 0]
            for report in reports:
                suite = ET.fromstring(z.read(report))
                require(suite.tag == "testsuite", "JUnit root")
                counts = [int(suite.attrib[key]) for key in ("tests", "failures", "errors", "skipped")]
                cases = suite.findall("testcase")
                require(counts[0] == len(cases), "JUnit case count")
                for i, key in enumerate(("failure", "error", "skipped"), 1):
                    require(counts[i] == sum(case.find(key) is not None for case in cases), "JUnit outcome count")
                sums = [x+y for x,y in zip(sums,counts)]
            totals[label] = {"reports": len(reports), "tests": sums[0], "failures": sums[1],
                             "errors": sums[2], "skipped": sums[3]}
        require(totals == {"compose": {"reports":952,"tests":6569,"failures":0,"errors":0,"skipped":14},
                           "build_logic": {"reports":2,"tests":5,"failures":0,"errors":0,"skipped":0}},
                "corrected host exact outcomes")
        require("Terminal build outcome: **BUILD SUCCESSFUL**" in z.read("host-tests/junit-summary.md").decode(),
                "host build terminal evidence")
        visual = ET.fromstring(z.read("host-tests/test-results/testAndroidHostTest/TEST-com.nuvio.app.features.details.components.AddonRelatedRailVisualTest.xml"))
        require({case.attrib["name"] for case in visual.findall("testcase")} ==
                {"tabletAddonRailDisappearsWhenCurrentPermissionRetired",
                 "phoneCurrentAddonRailOpensExactPinnedCardWithoutViewAll"}
                and all(case.find(key) is None for case in visual.findall("testcase")
                        for key in ("failure", "error", "skipped")), "actual corrected visual host tests")
        expected_png = {
            "phone-before": (358,812,"b970ada2df835d1830ac6b6713e3bebb6a8f30700f3a2dc07735448b520f59e7"),
            "phone-after": (358,812,"6e3fc6c610a673a3eded4230b1f7dcb136ef7b75abcff60e61ef0e990b99d0cf"),
            "tablet-before": (992,736,"9d49f950b5694b410d0dadc34cfff495a0ba306b419f823e816902451d77ad56"),
            "tablet-after": (992,736,"d7abd1e8d212ecc0841f6e778bfbf7d47c7a488dfe0ab3c3d3e5d4985ccac369"),
        }
        visuals = {}
        for label,(width,height,digest) in expected_png.items():
            png = z.read(f"host-tests/test-results/testAndroidHostTest/visual-evidence/addon-related-rail-{label}.png")
            require(png.startswith(b"\x89PNG\r\n\x1a\n") and png[12:16] == b"IHDR"
                    and struct.unpack(">II",png[16:24])==(width,height)
                    and hashlib.sha256(png).hexdigest()==digest, "exact visual fixture PNG")
            visuals[label] = {"width":width,"height":height,"sha256":digest}
        return totals, visuals


def main():
    start = time.monotonic()
    require(len(sys.argv) == 5, "usage: PRIOR_ZIP_DIR CURRENT_ZIP_DIR HOST_ZIP_DIR OUTPUT_JSON")
    old_zip = downloaded(sys.argv[1], oracle.MAX_PROVENANCE_ZIP)
    new_zip = downloaded(sys.argv[2], oracle.MAX_PROVENANCE_ZIP)
    host_zip = downloaded(sys.argv[3], 8*1024*1024)
    now = dt.datetime.now(dt.timezone.utc)
    old_run, old_jobs, old_artifacts = run_data(OLD_RUN)
    new_run, new_jobs, new_artifacts = run_data(NEW_RUN)
    host_run, host_jobs, host_artifacts = run_data(HOST_RUN)

    event = oracle.CurrentEvent(
        repository=REPO, repository_id=REPO_ID, head_repository_id=REPO_ID,
        base_repository_id=REPO_ID, event_name="pull_request", draft=False,
        pr_number=815, base_ref="main-build-testing", base_sha=BASE,
        head_ref=BRANCH, head_sha=NEW_HEAD, tested_commit=NEW_TESTED,
        workflow_id=372615405, run_id=NEW_RUN,
        gradle={"version":"9.9.4","distribution_url":"https://services.gradle.org/distributions/gradle-9.9.4-bin.zip",
                "distribution_sha256":"b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"})
    # The caller binds the independently fetched exact Git objects, not a mutable PR ref.
    raw_diff = git("diff","--raw","--no-abbrev","--no-renames","-z",OLD_TESTED,NEW_TESTED)
    evidence = oracle.GitEvidence(OLD_TESTED, parents(OLD_TESTED), parents(NEW_TESTED), parents(NEW_HEAD), raw_diff)
    require(raw_diff == (b":100644 100644 c77fb0a8d222c5817efea354b9bf5616044041be "
                         b"616e28033b9df369d528f4d0fbc81802c7a2dd87 M\0"
                         b"composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/details/components/AddonRelatedRailVisualTest.kt\0"),
            "exact actual Git diff")
    # The PR has since merged. The original run API's mutable nested PR
    # association disappeared. Obtain the actual closed PR record separately;
    # never manufacture or replace the run response's missing list.
    historical_pr = github("/pulls/815")
    require(historical_pr["merge_commit_sha"] == "8eaf7a41cbe68ab23ddd400ae600a162d522f9f5",
            "exact historical merge identity")
    proof = oracle.qualify(event,evidence,old_run,old_jobs,old_artifacts,old_zip,now,
                           historical_pr=historical_pr)
    require(proof is not None and proof["historical_only"], "historical-only association marker")
    require(proof is not None, "historical prior-only eligibility")
    require(proof["original_provenance_artifact_id"] == 18024188164
            and [r["artifact_id"] for r in proof["original_apk_artifacts"]] == [18024662556,18024239097],
            "pinned original artifact IDs")

    verify_run(new_run, NEW_HEAD, oracle.WORKFLOW_NAME, 372615405)
    current_archive = oracle._unique(new_artifacts, lambda a:a.get("name")=="nuvio-apk-provenance-52233258152-1")
    oracle._check_artifact(current_archive,event,new_run,now,oracle.MAX_PROVENANCE_ZIP)
    require(current_archive["id"]==18025174069,"exact corrected provenance ID")
    current = oracle._provenance(new_zip,current_archive)
    require(current["tested_commit"]==NEW_TESTED and current["pull_request"]=={"number":815,"base_sha":BASE,"head_sha":NEW_HEAD}
            and current["run_id"]==str(NEW_RUN) and current["run_attempt"]==1 and current["gradle"]==event.gradle,
            "corrected raw original provenance")
    for row in current["artifacts"]:
        artifact=oracle._unique(new_artifacts,lambda a:a.get("name")==row["file_name"])
        oracle._check_artifact(artifact,event,new_run,now,oracle.MAX_APK)
        require(artifact["digest"]=="sha256:"+row["sha256"] and artifact["size_in_bytes"]==row["size_bytes"],
                "corrected actual APK identity")
    new_job = oracle._unique(new_jobs, lambda j:j.get("name")==oracle.JOB_NAME)
    require(new_job["id"]==161525809880 and new_job["head_sha"]==NEW_HEAD and new_job["conclusion"]=="success",
            "corrected actual duplicate build job")
    for name in oracle.REQUIRED_STEPS:
        check_step(new_job,name)

    verify_run(host_run,NEW_HEAD,"Android Startup Benchmark Contract",441755507)
    host_job=oracle._unique(host_jobs,lambda j:j.get("name")=="Run Android host regression suite / Android host regression suite")
    require(host_job["id"]==161525798783 and host_job["head_sha"]==NEW_HEAD and host_job["conclusion"]=="success",
            "fresh corrected host job")
    for name in ("Run Android host regression tests","Enforce no new Android host regression failures",
                 "Upload Android host regression diagnostics","Validate Home, Library and Details lazy layouts",
                 "Validate Android host regression diagnostics contract","Validate Android host JUnit summary contract"):
        check_step(host_job,name)
    contract=oracle._unique(host_jobs,lambda j:j.get("name")=="Validate startup benchmark contracts")
    require(contract["conclusion"]=="success" and contract["head_sha"]==NEW_HEAD,"fresh corrected contract job")
    host_artifact=oracle._unique(host_artifacts,lambda a:a.get("name")==f"nuvio-android-host-regression-{NEW_TESTED}-1")
    oracle._check_artifact(host_artifact,event,host_run,now,8*1024*1024)
    require(host_artifact["id"]==18026180998 and host_artifact["digest"]=="sha256:"+hashlib.sha256(host_zip).hexdigest(),
            "pinned corrected host artifact identity")
    totals,visuals=verify_host_archive(host_zip)

    # Prove the already completed independent required checks, not a new one.
    other=[]
    for run_id,name,workflow_id in (
        (52233277233,"PR Template Check",372615407),
        (52233258130,"Test Media3 1.11.1 Common, Extractor, UI and ExoPlayer Patches",451653004),
        (52233258102,"PR Affected-Test Analysis (Shadow)",451919471),
        (52233258071,"PR Play Store Debug Build",446564625),
    ):
        run=github(f"/actions/runs/{run_id}")
        verify_run(run,NEW_HEAD,name,workflow_id)
        other.append(run)

    def interval(job):
        return (oracle._date(job["completed_at"])-oracle._date(job["started_at"])).total_seconds()
    correction_end=oracle._date(new_run["updated_at"])
    retained_end=max(oracle._date(x["updated_at"]) for x in [host_run,*other])
    upper=max(0,(correction_end-retained_end).total_seconds())
    proof["historical_current_host"]={"run_id":HOST_RUN,"artifact_id":18026180998,"totals":totals,
                                      "visual_fixture_assets":visuals,"host_fresh_at_tested_commit":NEW_TESTED}
    proof["historical_timing"]={"actual_repeated_apk_job_seconds":interval(new_job),
                                 "fresh_host_job_seconds":interval(host_job),
                                 "upper_bound_critical_path_seconds":upper,
                                 "research_script_elapsed_seconds":round(time.monotonic()-start,3)}
    proof["current_validation_accepted_by_this_research"]=False
    pathlib.Path(sys.argv[4]).write_text(json.dumps(proof,indent=2)+"\n")
    print("PASS: prior-only historical eligibility with independently verified fresh corrected evidence")
    print(json.dumps(proof["historical_timing"], sort_keys=True))


if __name__=="__main__":
    main()
