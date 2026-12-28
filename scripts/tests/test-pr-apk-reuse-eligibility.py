#!/usr/bin/env python3
"""Offline negative fixtures for the research-only same-PR eligibility oracle."""
import copy
import datetime as dt
import hashlib
import importlib.util
import io
import json
import pathlib
import sys
import unittest
import zipfile
from dataclasses import replace

ROOT = pathlib.Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("reuse_oracle", ROOT / "scripts/ci/qualify-pr-apk-reuse.py")
oracle = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = oracle
SPEC.loader.exec_module(oracle)

NOW = dt.datetime(2026, 12, 28, 12, tzinfo=dt.timezone.utc)
EXPIRES = "2027-01-03T00:00:00Z"


def record(path=b"composeApp/src/androidHostTest/kotlin/com/nuvio/app/Test.kt",
           old=b"a"*40, new=b"b"*40, mode=b"100644", status=b"M"):
    return b":100644 " + mode + b" " + old + b" " + new + b" " + status + b"\0" + path + b"\0"


def archive(body, name="provenance.json", extra=False, symlink=False):
    data = io.BytesIO()
    with zipfile.ZipFile(data, "w", compression=zipfile.ZIP_DEFLATED) as z:
        info = zipfile.ZipInfo(name)
        info.compress_type = zipfile.ZIP_DEFLATED
        if symlink:
            info.create_system = 3
            info.external_attr = 0o120777 << 16
        z.writestr(info, body)
        if extra:
            z.writestr("unexpected.txt", b"unexpected")
    return data.getvalue()


class EligibilityTests(unittest.TestCase):
    def setUp(self):
        self.event = oracle.CurrentEvent(
            repository="owner/repo", repository_id=123, head_repository_id=123,
            base_repository_id=123, event_name="pull_request", draft=False,
            pr_number=815, base_ref="main-build-testing", base_sha="1"*40,
            head_ref="dot/current", head_sha="2"*40, tested_commit="3"*40,
            workflow_id=99, run_id=456,
            gradle={"version": "9.9.4", "distribution_url": "https://services.gradle.org/distributions/gradle-9.9.4-bin.zip",
                    "distribution_sha256": "c"*64})
        self.run = {
            "id": 455, "workflow_id": 99, "name": oracle.WORKFLOW_NAME,
            "path": oracle.WORKFLOW_PATH, "head_sha": "4"*40, "head_branch": "dot/current",
            "event": "pull_request", "status": "completed", "conclusion": "success",
            "run_attempt": 1, "repository": {"id": 123}, "head_repository": {"id": 123},
            # GitHub's nested PR head is mutable. Its SHA is deliberately the
            # newer revision; the immutable prior manifest binds the old one.
            "pull_requests": [{"number": 815, "head": {"repo": {"id": 123}, "ref": "dot/current", "sha": "2"*40},
                               "base": {"repo": {"id": 123}, "ref": "main-build-testing", "sha": "1"*40}}],
        }
        self.git = oracle.GitEvidence("5"*40, ("1"*40,"4"*40),
                                       ("1"*40,"2"*40), ("4"*40,), record())
        self.jobs = [{
            "id": 457, "name": oracle.JOB_NAME, "run_id": 455, "run_attempt": 1,
            "workflow_name": oracle.WORKFLOW_NAME, "head_branch": "dot/current", "head_sha": "4"*40,
            "status": "completed", "conclusion": "success",
            "steps": [{"name": name, "number": i+1, "status": "completed", "conclusion": "success"}
                      for i, name in enumerate(oracle.REQUIRED_STEPS)],
        }]
        self.manifest = {
            "schema_version": 1, "event_name": "pull_request", "workflow": oracle.WORKFLOW_NAME,
            "repository": "owner/repo", "ref": "refs/pull/815/merge", "run_id": "455", "run_attempt": 1,
            "tested_commit": "5"*40, "pull_request": {"number": 815, "base_sha": "1"*40, "head_sha": "4"*40},
            "gradle": copy.deepcopy(self.event.gradle),
            "artifacts": [
                {"variant": "full-debug", "file_name": "androidApp-full-debug.apk", "sha256": "d"*64, "size_bytes": 100},
                {"variant": "playstore-debug", "file_name": "androidApp-playstore-debug.apk", "sha256": "e"*64, "size_bytes": 101},
            ],
        }
        self.artifacts = []
        for i, row in enumerate(self.manifest["artifacts"]):
            self.artifacts.append(self.artifact(i+20, row["file_name"], row["sha256"], row["size_bytes"]))
        self.set_archive(archive(json.dumps(self.manifest).encode()))

    def artifact(self, ident, name, digest, size):
        return {"id": ident, "name": name, "digest": "sha256:" + digest,
                "size_in_bytes": size, "expired": False, "expires_at": EXPIRES,
                "workflow_run": {"id": 455, "repository_id": 123, "head_repository_id": 123,
                                 "head_branch": "dot/current", "head_sha": "4"*40}}

    def set_archive(self, raw):
        self.raw = raw
        self.artifacts = self.artifacts[:2] + [
            self.artifact(22, "nuvio-apk-provenance-455-1", hashlib.sha256(raw).hexdigest(), len(raw))]

    def result(self, **kw):
        args = dict(event=self.event, git=self.git, run=self.run, jobs=self.jobs,
                    artifacts=self.artifacts, provenance_zip=self.raw, now=NOW)
        args.update(kw)
        return oracle.qualify(**args)

    def test_exact_prior_artifacts_never_become_current_output(self):
        result = self.result()
        self.assertIsNotNone(result)
        self.assertEqual(result["status"], "eligible-prior-source-validation-only")
        self.assertFalse(result["historical_only"])
        self.assertEqual(result["prior_head_sha"], "4"*40)
        self.assertEqual(result["current_head_sha"], "2"*40)
        self.assertEqual(result["original_provenance_artifact_id"], 22)
        self.assertEqual([x["artifact_id"] for x in result["original_apk_artifacts"]], [20,21])
        self.assertFalse(result["new_apk_built"])
        self.assertFalse(result["runtime_configuration_verified_for_current_head"])
        self.assertIn("strict Android host regression", result["required_current_checks"])
        self.assertIn("applicable visual proof", result["required_current_checks"])

    def test_only_existing_ordinary_host_test_edits(self):
        for raw in (b"", record()[:-1], record()+record(), record(mode=b"100755"),
                    record(mode=b"120000"), record(status=b"A"), record(status=b"D"),
                    record(status=b"R100"), record(old=b"a"*40,new=b"a"*40),
                    record(path=b"composeApp/src/commonMain/kotlin/Main.kt"),
                    record(path=b"composeApp/src/commonTest/kotlin/Test.kt"),
                    record(path=b"composeApp/src/androidHostTest/kotlin/../Main.kt"),
                    record(path=b"composeApp/src/androidHostTest/kotlin/Test.kt.bak"),
                    record(path=b"composeApp/src/androidHostTest/kotlin/Bad\nName.kt"),
                    b"x"*(oracle.MAX_DIFF+1)):
            with self.subTest(raw=raw[:90]):
                self.assertIsNone(self.result(git=replace(self.git, raw_diff=raw)))
        self.assertIsNotNone(self.result(git=replace(self.git, raw_diff=record()+record(path=b"composeApp/src/androidHostTest/kotlin/Second.kt"))))

    def test_current_identity_and_both_exact_merge_parent_lists(self):
        for key, value in (("head_repository_id", 999), ("base_repository_id", 999), ("draft", True),
                           ("event_name", "push"), ("base_ref", "enhanced"), ("base_sha", "a"*40),
                           ("tested_commit", "5"*40), ("run_id", 455), ("workflow_id", 98)):
            with self.subTest(key=key):
                self.assertIsNone(self.result(event=replace(self.event, **{key:value})))
        for key, value in (("prior_tested_parents", ("4"*40, "1"*40)),
                           ("current_tested_parents", ("9"*40, "2"*40)),
                           ("current_head_parents", ("4"*40,"9"*40)), ("prior_tested_commit","8"*40)):
            with self.subTest(key=key):
                self.assertIsNone(self.result(git=replace(self.git, **{key:value})))

    def test_original_workflow_job_and_ordered_successful_steps(self):
        for key, value in (("conclusion", "failure"), ("status", "in_progress"), ("head_sha", "2"*40),
                           ("head_branch", "other"), ("event", "workflow_dispatch"), ("workflow_id", 98),
                           ("path", ".github/workflows/other.yml"), ("run_attempt", 2),
                           ("head_repository", {"id":999}), ("pull_requests", [])):
            with self.subTest(key=key):
                altered = {**self.run, key:value}
                self.assertIsNone(self.result(run=altered))
        for key, value in (("conclusion","cancelled"), ("head_sha","2"*40), ("run_attempt",2),
                           ("run_id",999), ("workflow_name","other")):
            with self.subTest(key=key):
                self.assertIsNone(self.result(jobs=[{**self.jobs[0],key:value}]))
        self.assertIsNone(self.result(jobs=self.jobs+self.jobs))
        for i in range(len(oracle.REQUIRED_STEPS)):
            bad = copy.deepcopy(self.jobs)
            bad[0]["steps"][i]["conclusion"] = "skipped"
            self.assertIsNone(self.result(jobs=bad))
        bad=copy.deepcopy(self.jobs)
        bad[0]["steps"][0]["number"],bad[0]["steps"][1]["number"]=2,1
        self.assertIsNone(self.result(jobs=bad))
        bad=copy.deepcopy(self.jobs)
        bad[0]["steps"].append(bad[0]["steps"][0])
        self.assertIsNone(self.result(jobs=bad))

    def test_closed_pr_association_is_historical_only_and_live_empty_list_rejects(self):
        empty = {**self.run, "pull_requests": []}
        closed = {**copy.deepcopy(self.run["pull_requests"][0]), "state": "closed", "merged": True,
                  "merge_commit_sha": "6"*40}
        self.assertIsNone(self.result(run=empty))
        proof = self.result(run=empty, historical_pr=closed)
        self.assertIsNotNone(proof)
        self.assertTrue(proof["historical_only"])
        self.assertEqual(proof["association_evidence"], "closed-pr-historical-record")
        self.assertFalse(proof["new_apk_built"])
        self.assertIsNone(self.result(historical_pr=closed))  # never override actual live association
        for key,value in (("state","open"),("merged",False),("number",999),("merge_commit_sha","invalid")):
            self.assertIsNone(self.result(run=empty,historical_pr={**closed,key:value}))
        for side,key,value in (("head","sha","4"*40),("base","sha","9"*40),
                              ("head","ref","other"),("base","ref","enhanced"),("head","repo",{"id":999})):
            bad=copy.deepcopy(closed)
            bad[side][key]=value
            self.assertIsNone(self.result(run=empty,historical_pr=bad))

    def test_artifact_exact_run_digest_identity_retention_and_uniqueness(self):
        for i in range(3):
            for key, value in (("expired",True), ("expires_at","2026-12-28T12:05:00Z"),
                               ("expires_at","2027-01-03T00:00:00"), ("size_in_bytes",0),
                               ("digest","sha256:"+"0"*64), ("workflow_run",{"id":999})):
                with self.subTest(i=i,key=key):
                    bad=copy.deepcopy(self.artifacts)
                    bad[i][key]=value
                    self.assertIsNone(self.result(artifacts=bad))
        self.assertIsNone(self.result(artifacts=self.artifacts+[self.artifacts[0]]))
        bad=copy.deepcopy(self.artifacts)
        bad[1]["id"]=bad[0]["id"]
        self.assertIsNone(self.result(artifacts=bad))
        self.assertIsNone(self.result(artifacts=self.artifacts[:-1]))

    def test_archive_fingerprint_structure_and_original_provenance(self):
        self.assertIsNone(self.result(provenance_zip=self.raw+b"x"))
        for raw in (b"not a zip", archive(b"{}",name="../provenance.json"),
                    archive(b"{}",extra=True), archive(b"{}",symlink=True),
                    archive(b"x"*(oracle.MAX_PROVENANCE_JSON+1)),
                    archive(b'{"schema_version":1,"schema_version":1}')):
            self.set_archive(raw)
            self.assertIsNone(self.result())
        corrupt = bytearray(archive(json.dumps(self.manifest).encode()))
        # Change the first compressed byte; the outer artifact hash will be
        # deliberately recomputed so the ZIP parser itself must fail closed.
        corrupt[30 + len("provenance.json")] ^= 0xff
        self.set_archive(bytes(corrupt))
        self.assertIsNone(self.result())
        for key,value in (("tested_commit","3"*40),("run_id","456"),("run_attempt",2),
                          ("ref","refs/pull/999/merge"),("repository","other/repo"),
                          ("gradle",{}),("schema_version",True),
                          ("pull_request",{"number":815,"base_sha":"1"*40,"head_sha":"2"*40}),
                          ("unexpected",True)):
            with self.subTest(key=key):
                self.set_archive(archive(json.dumps({**self.manifest,key:value}).encode()))
                self.assertIsNone(self.result())
        for key,value in (("sha256","f"*64),("size_bytes",102),("variant","other")):
            bad=copy.deepcopy(self.manifest)
            bad["artifacts"][0][key]=value
            self.set_archive(archive(json.dumps(bad).encode()))
            self.assertIsNone(self.result())


if __name__ == "__main__":
    unittest.main(verbosity=2)
