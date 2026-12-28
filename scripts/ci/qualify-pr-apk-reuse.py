#!/usr/bin/env python3
"""Research-only eligibility oracle for retaining a prior same-PR debug APK.

No network, workflow routing, artifact publication, or current-head approval.
The caller must independently obtain exact Git objects/diffs and API records.
An eligible result identifies the ORIGINAL artifact and is conditional on
fresh current-head host, contract and applicable visual validation. It does
not verify the current runtime configuration or relabel prior bytes.
"""
from __future__ import annotations

import datetime as dt
import hashlib
import io
import json
import re
import stat
import struct
import zipfile
import zlib
from dataclasses import dataclass

SHA = re.compile(r"[0-9a-f]{40}")
DIGEST = re.compile(r"[0-9a-f]{64}")
RAW_MODIFICATION = re.compile(rb":100644 100644 ([0-9a-f]{40}) ([0-9a-f]{40}) M")
HOST_TEST = re.compile(rb"composeApp/src/androidHostTest/kotlin/(?:[A-Za-z0-9_]+/)*[A-Za-z0-9_]+\.kt")
MAX_DIFF = 1024 * 1024
MAX_PROVENANCE_ZIP = 64 * 1024
MAX_PROVENANCE_JSON = 32 * 1024
MAX_APK = 1024 * 1024 * 1024
WORKFLOW_NAME = "PR Full Debug Build"
WORKFLOW_PATH = ".github/workflows/pr-full-debug-build.yml"
JOB_NAME = "Build fullDebug APK"
REQUIRED_STEPS = (
    "Build Full debug APK",
    "Upload Full debug APK",
    "Build Play Store debug APK on the shared runner",
    "Upload Play Store debug APK",
    "Generate APK provenance manifest",
    "Verify generated APK provenance against built files",
    "Upload APK provenance manifest",
)
APK_VARIANTS = {
    "full-debug": "androidApp-full-debug.apk",
    "playstore-debug": "androidApp-playstore-debug.apk",
}


@dataclass(frozen=True)
class CurrentEvent:
    repository: str
    repository_id: int
    head_repository_id: int
    base_repository_id: int
    event_name: str
    draft: bool
    pr_number: int
    base_ref: str
    base_sha: str
    head_ref: str
    head_sha: str
    tested_commit: str
    workflow_id: int
    run_id: int
    # Exact current wrapper values obtained from the independently checked-out tree.
    gradle: dict


@dataclass(frozen=True)
class GitEvidence:
    # Each tuple is the exact parent list of its named immutable Git object.
    prior_tested_commit: str
    prior_tested_parents: tuple[str, ...]
    current_tested_parents: tuple[str, ...]
    current_head_parents: tuple[str, ...]
    # git diff --raw --no-abbrev --no-renames -z PRIOR_TESTED CURRENT_TESTED
    raw_diff: bytes


def exact_host_test_amendment(raw: bytes) -> bool:
    """Only nonempty, normal modifications to existing Android host Kotlin tests."""
    if not isinstance(raw, bytes) or not raw or len(raw) > MAX_DIFF or not raw.endswith(b"\0"):
        return False
    fields = raw[:-1].split(b"\0")
    if len(fields) % 2:
        return False
    seen = set()
    for header, path in zip(fields[::2], fields[1::2]):
        match = RAW_MODIFICATION.fullmatch(header)
        if (match is None or match[1] == match[2] or not HOST_TEST.fullmatch(path)
                or path in seen):
            return False
        seen.add(path)
    return bool(seen)


def _positive_int(value):
    return type(value) is int and value > 0


def _sha(value):
    return isinstance(value, str) and SHA.fullmatch(value) is not None


def _digest(value):
    return isinstance(value, str) and DIGEST.fullmatch(value) is not None


def _date(value):
    parsed = dt.datetime.fromisoformat(value)
    if parsed.tzinfo is None:
        raise ValueError("Missing timezone")
    return parsed


def _unique(items, predicate):
    if not isinstance(items, list):
        raise ValueError("Invalid collection")
    matched = [item for item in items if isinstance(item, dict) and predicate(item)]
    if len(matched) != 1:
        raise ValueError("Missing or duplicate evidence")
    return matched[0]


def _strict_json(raw):
    def pairs(items):
        result = {}
        for key, value in items:
            if key in result:
                raise ValueError("Duplicate JSON property")
            result[key] = value
        return result

    def reject_constant(_):
        raise ValueError("Invalid JSON numeric constant")

    return json.loads(raw.decode("utf-8"), object_pairs_hook=pairs, parse_constant=reject_constant)


def _provenance(raw, artifact):
    if (not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_PROVENANCE_ZIP
            or artifact["size_in_bytes"] != len(raw)
            or artifact["digest"] != "sha256:" + hashlib.sha256(raw).hexdigest()):
        raise ValueError("Invalid original provenance archive fingerprint")
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        members = archive.infolist()
        if len(members) != 1:
            raise ValueError("Unexpected provenance archive members")
        member = members[0]
        mode = member.external_attr >> 16
        if (member.filename != "provenance.json" or member.is_dir()
                or stat.S_IFMT(mode) not in (0, stat.S_IFREG)
                or member.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)
                or member.flag_bits & 1 or not 1 <= member.file_size <= MAX_PROVENANCE_JSON):
            raise ValueError("Invalid provenance member")
        with archive.open(member) as stream:
            body = stream.read(MAX_PROVENANCE_JSON + 1)
        if len(body) != member.file_size:
            raise ValueError("Invalid provenance length")
    return _strict_json(body)


def _check_artifact(artifact, event, run, now, max_bytes):
    identity = artifact["workflow_run"]
    if (not _positive_int(artifact.get("id")) or artifact.get("expired") is not False
            or not _positive_int(artifact.get("size_in_bytes")) or artifact["size_in_bytes"] > max_bytes
            or not isinstance(artifact.get("digest"), str)
            or not artifact["digest"].startswith("sha256:") or not _digest(artifact["digest"][7:])
            or _date(artifact["expires_at"]) <= now + dt.timedelta(hours=1)
            or identity.get("id") != run["id"] or identity.get("repository_id") != event.repository_id
            or identity.get("head_repository_id") != event.repository_id
            or identity.get("head_sha") != run["head_sha"] or identity.get("head_branch") != event.head_ref):
        raise ValueError("Original artifact identity, digest or retention invalid")


def qualify(event: CurrentEvent, git: GitEvidence, run: dict, jobs: list,
            artifacts: list, provenance_zip: bytes, now: dt.datetime, *,
            historical_pr: dict | None = None) -> dict | None:
    """Return original-artifact eligibility, not acceptance. Unknown evidence fails closed."""
    try:
        if (not isinstance(now, dt.datetime) or now.tzinfo is None
                or event.base_ref != "main-build-testing" or event.event_name != "pull_request"
                or event.draft is not False
                or event.head_repository_id != event.repository_id
                or event.base_repository_id != event.repository_id
                or not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", event.repository)
                or not isinstance(event.head_ref, str) or not event.head_ref
                or not all(_positive_int(x) for x in
                    (event.repository_id, event.head_repository_id, event.base_repository_id,
                     event.pr_number, event.workflow_id, event.run_id))
                or not all(_sha(x) for x in (event.base_sha, event.head_sha, event.tested_commit,
                                             git.prior_tested_commit, run["head_sha"]))
                or len({event.base_sha, event.head_sha, event.tested_commit,
                        git.prior_tested_commit, run["head_sha"]}) != 5
                or not exact_host_test_amendment(git.raw_diff)
                or git.current_head_parents != (run["head_sha"],)
                or git.prior_tested_parents != (event.base_sha, run["head_sha"])
                or git.current_tested_parents != (event.base_sha, event.head_sha)):
            return None

        # The nested run.pull_requests head SHA is MUTABLE after a PR pushes
        # again. Use only its PR number/repository/ref binding here, and the
        # original immutable run/artifact/provenance heads below.
        if historical_pr is None:
            pr = _unique(run["pull_requests"], lambda x: x.get("number") == event.pr_number)
            association = "live-run-pr-association"
        else:
            # GitHub removes the run's nested PR association after merge.
            # A closed-PR record is permitted ONLY for a historical research
            # counterfactual, never as proof for a live current-head gate.
            if (run["pull_requests"] != [] or historical_pr.get("number") != event.pr_number
                    or historical_pr.get("state") != "closed" or historical_pr.get("merged") is not True
                    or not _sha(historical_pr.get("merge_commit_sha"))
                    or historical_pr["head"]["sha"] != event.head_sha
                    or historical_pr["base"]["sha"] != event.base_sha):
                return None
            pr = historical_pr
            association = "closed-pr-historical-record"
        if (not _positive_int(run.get("id")) or run["id"] == event.run_id
                or run.get("workflow_id") != event.workflow_id
                or run.get("name") != WORKFLOW_NAME or run.get("path") != WORKFLOW_PATH
                or run.get("event") != "pull_request" or run.get("status") != "completed"
                or run.get("conclusion") != "success" or not _positive_int(run.get("run_attempt"))
                or run["repository"]["id"] != event.repository_id
                or run["head_repository"]["id"] != event.repository_id
                or run.get("head_branch") != event.head_ref
                or pr["head"]["repo"]["id"] != event.repository_id
                or pr["base"]["repo"]["id"] != event.repository_id
                or pr["head"]["ref"] != event.head_ref or pr["base"]["ref"] != event.base_ref):
            return None

        job = _unique(jobs, lambda x: x.get("name") == JOB_NAME)
        if (not _positive_int(job.get("id")) or job.get("run_id") != run["id"]
                or job.get("run_attempt") != run["run_attempt"] or job.get("workflow_name") != WORKFLOW_NAME
                or job.get("head_sha") != run["head_sha"] or job.get("head_branch") != event.head_ref
                or job.get("status") != "completed" or job.get("conclusion") != "success"):
            return None
        ordered = []
        for name in REQUIRED_STEPS:
            step = _unique(job["steps"], lambda x: x.get("name") == name)
            if (step.get("status") != "completed" or step.get("conclusion") != "success"
                    or not _positive_int(step.get("number"))):
                return None
            ordered.append(step["number"])
        if ordered != sorted(set(ordered)):
            return None

        provenance_name = f"nuvio-apk-provenance-{run['id']}-{run['run_attempt']}"
        archive = _unique(artifacts, lambda x: x.get("name") == provenance_name)
        _check_artifact(archive, event, run, now, MAX_PROVENANCE_ZIP)
        manifest = _provenance(provenance_zip, archive)
        if (set(manifest) != {"artifacts", "event_name", "gradle", "pull_request", "ref",
                              "repository", "run_attempt", "run_id", "schema_version",
                              "tested_commit", "workflow"}
                or manifest.get("schema_version") != 1 or type(manifest["schema_version"]) is not int
                or manifest.get("repository") != event.repository or manifest.get("workflow") != WORKFLOW_NAME
                or manifest.get("event_name") != "pull_request"
                or manifest.get("ref") != f"refs/pull/{event.pr_number}/merge"
                or manifest.get("run_id") != str(run["id"])
                or manifest.get("run_attempt") != run["run_attempt"] or type(manifest["run_attempt"]) is not int
                or manifest.get("tested_commit") != git.prior_tested_commit
                or manifest.get("gradle") != event.gradle
                or not isinstance(event.gradle, dict)
                or set(event.gradle) != {"version", "distribution_url", "distribution_sha256"}
                or not _digest(event.gradle["distribution_sha256"])
                or not isinstance(event.gradle["version"], str)
                or not re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,2}", event.gradle["version"])
                or event.gradle["distribution_url"] != f"https://services.gradle.org/distributions/gradle-{event.gradle['version']}-bin.zip"
                or type(manifest["pull_request"]["number"]) is not int
                or manifest.get("pull_request") != {
                    "number": event.pr_number, "base_sha": event.base_sha, "head_sha": run["head_sha"]}):
            return None

        rows = manifest["artifacts"]
        if not isinstance(rows, list) or len(rows) != len(APK_VARIANTS):
            return None
        proven = []
        for variant, name in APK_VARIANTS.items():
            artifact = _unique(artifacts, lambda x: x.get("name") == name)
            _check_artifact(artifact, event, run, now, MAX_APK)
            expected = {"variant": variant, "file_name": name,
                        "sha256": artifact["digest"][7:], "size_bytes": artifact["size_in_bytes"]}
            row = _unique(rows, lambda x: x.get("variant") == variant)
            if row != expected or type(row["size_bytes"]) is not int:
                return None
            proven.append({**expected, "artifact_id": artifact["id"]})
        if len({archive["id"], *(row["artifact_id"] for row in proven)}) != 3:
            return None

        return {
            "status": "eligible-prior-source-validation-only",
            "historical_only": historical_pr is not None, "association_evidence": association,
            "prior_run_id": run["id"], "prior_run_attempt": run["run_attempt"],
            "prior_head_sha": run["head_sha"], "prior_tested_commit": git.prior_tested_commit,
            "current_head_sha": event.head_sha, "current_tested_commit": event.tested_commit,
            "base_sha": event.base_sha, "test_only_diff_sha256": hashlib.sha256(git.raw_diff).hexdigest(),
            "original_provenance_artifact_id": archive["id"],
            "original_apk_artifacts": proven,
            "required_current_checks": ["strict Android host regression", "required contracts", "applicable visual proof"],
            "new_apk_built": False, "runtime_configuration_verified_for_current_head": False,
        }
    except (AttributeError, KeyError, TypeError, ValueError, UnicodeError, OSError,
            RuntimeError, OverflowError, EOFError, struct.error, zlib.error, zipfile.BadZipFile):
        return None
