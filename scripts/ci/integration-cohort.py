#!/usr/bin/env python3
"""Read-only admission for an owner-approved, exact integration cohort.

Run only in the clean event-base checkout of the dedicated admission job.
Candidate/origin commits are Git objects, never checked out or executed by this
checker. The pull_request workflow definition is not an immutable trust root;
the owner must independently verify its unchanged identity, the exact tree,
and the actual admission step. Normal Android validation and review still apply.
"""
from __future__ import annotations

import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request

REPOSITORY = "jeff25steve/NuvioMobile-Enhanced-test"
BASE_REF = "main-build-testing"
COHORT_REF_PREFIX = "dot/integration-cohort/"
MARKER = "Nuvio-Integration-Cohort-v1"
SHA = re.compile(r"[0-9a-f]{40}\Z")
SHA256 = re.compile(r"[0-9a-f]{64}\Z")
ZERO = "0" * 40
MAX_MESSAGE = 16_384
MAX_ORIGIN_PATHS = 20
MAX_PATHS = 40
MAX_API_BYTES = 1_048_576
MAX_GIT_OUTPUT = 1_048_576
KOTLIN_PATH = re.compile(
    r"composeApp/src/(?:commonMain|androidMain|androidFull|commonTest|androidHostTest)/"
    r"kotlin/(?:[A-Za-z0-9_][A-Za-z0-9_-]*/)+[A-Za-z0-9_][A-Za-z0-9_-]*\.kt\Z"
)
# Actual current GitHub Actions check-run app ID, not an arbitrary status source.
GITHUB_ACTIONS_APP_ID = 15368
REQUIRED_PROMOTION_CHECKS = (
    "validate_pr_body",
    "Verify controlled integration cohort",
    "Build fullDebug APK",
    "Run Android host regression suite / Android host regression suite",
    "Validate startup benchmark contracts",
)


class AdmissionError(RuntimeError):
    """Fail closed without echoing untrusted data or API tokens."""


def require(condition, reason):
    if not condition:
        raise AdmissionError(reason)


def is_sha(value):
    return isinstance(value, str) and SHA.fullmatch(value) is not None and value != ZERO


def positive_id(value):
    return type(value) is int and 0 < value <= 2**53 - 1


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, "duplicate manifest field")
        result[key] = value
    return result


def parse_manifest(message):
    require(isinstance(message, str) and len(message.encode("utf-8")) <= MAX_MESSAGE,
            "head commit message exceeds cohort bound")
    lines = message.strip().splitlines()
    require(len(lines) >= 3 and lines.count(MARKER) == 1 and lines[-2] == MARKER,
            "head must contain one final immutable cohort manifest")
    try:
        manifest = json.loads(lines[-1], object_pairs_hook=unique_object,
                              parse_constant=lambda _: (_ for _ in ()).throw(AdmissionError("nonfinite manifest field")))
    except (ValueError, RecursionError) as error:
        raise AdmissionError("invalid cohort manifest JSON") from error
    require(isinstance(manifest, dict) and set(manifest) == {"base", "tree", "origins"}, "invalid manifest fields")
    require(is_sha(manifest["base"]) and is_sha(manifest["tree"]), "invalid manifest object identity")
    origins = manifest["origins"]
    require(isinstance(origins, list) and 2 <= len(origins) <= 4, "cohort must contain two to four origins")
    for origin in origins:
        require(isinstance(origin, dict) and set(origin) == {
            "number", "base", "head", "review_comment", "review_sha256",
        }, "invalid origin fields")
        require(positive_id(origin["number"]) and positive_id(origin["review_comment"]), "invalid origin identifier")
        require(is_sha(origin["base"]) and is_sha(origin["head"]) and origin["base"] != origin["head"],
                "invalid origin commit identities")
        digest = origin["review_sha256"]
        require(isinstance(digest, str) and SHA256.fullmatch(digest) is not None, "invalid origin review digest")
    for field in ("number", "head", "review_comment"):
        require(len({origin[field] for origin in origins}) == len(origins), "duplicate origin identity")
    return manifest


def git(repo, *args, data=None, env=None, timeout=30):
    child_env = {**os.environ, "GIT_TERMINAL_PROMPT": "0", "GIT_NO_LAZY_FETCH": "1"}
    # Git object processing must never inherit the read-only API token.
    child_env.pop("GH_TOKEN", None)
    if env:
        child_env.update(env)
    try:
        result = subprocess.run(["git", "-c", "protocol.file.allow=never", *args], cwd=repo,
                                input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                env=child_env, timeout=timeout, check=True)
    except (subprocess.SubprocessError, OSError) as error:
        raise AdmissionError(f"Git object admission failed ({args[0]})") from error
    require(len(result.stdout) <= MAX_GIT_OUTPUT, "Git object response exceeds cohort bound")
    return result.stdout


def git_text(repo, *args):
    try:
        return git(repo, *args).decode("utf-8").strip()
    except UnicodeError as error:
        raise AdmissionError("non-UTF-8 Git object metadata") from error


def exact_commit(repo, sha):
    require(is_sha(sha) and git_text(repo, "rev-parse", "--verify", sha + "^{commit}") == sha,
            "missing exact commit")
    return sha


def parents(repo, sha):
    fields = git_text(repo, "rev-list", "--parents", "-n", "1", sha).split()
    require(bool(fields) and fields[0] == sha, "invalid commit identity")
    return fields[1:]


def tree(repo, sha):
    return git_text(repo, "rev-parse", sha + "^{tree}")


def check_path(path):
    require(len(path) <= 240 and KOTLIN_PATH.fullmatch(path) is not None,
            "cohort pilot permits only ordinary Kotlin source/test paths")


def changes(repo, base, head):
    raw = git(repo, "diff-tree", "--no-commit-id", "-r", "--raw", "--no-renames", "--abbrev=40", "-z", base, head)
    try:
        fields = raw.decode("utf-8").split("\0")
    except UnicodeError as error:
        raise AdmissionError("non-UTF-8 origin path") from error
    require(fields[-1] == "" and (len(fields) - 1) % 2 == 0, "invalid Git diff records")
    require(1 <= (len(fields) - 1) // 2 <= MAX_ORIGIN_PATHS, "origin exceeds focused path bound")
    result = {}
    for header, path in zip(fields[0:-1:2], fields[1:-1:2]):
        match = re.fullmatch(r":([0-7]{6}) ([0-7]{6}) ([0-9a-f]{40}) ([0-9a-f]{40}) ([AM])", header)
        require(match is not None, "origin contains unsupported deletion, rename, mode or diff status")
        old_mode, new_mode, old, new, status = match.groups()
        require(new_mode == "100644" and is_sha(new), "origin contains executable, symlink or non-blob output")
        require((status == "A" and old_mode == "000000" and old == ZERO) or
                (status == "M" and old_mode == "100644" and is_sha(old)),
                "origin changes file type or mode")
        check_path(path)
        require(path not in result, "duplicate origin path")
        result[path] = (old, new)
    return result


def current_blob(repo, base, path):
    raw = git(repo, "ls-tree", "-z", base, "--", path)
    if not raw:
        return ZERO
    try:
        match = re.fullmatch(r"100644 blob ([0-9a-f]{40})\t([^\0]+)\0", raw.decode("utf-8"))
    except UnicodeError as error:
        raise AdmissionError("invalid current path metadata") from error
    require(match is not None and match[2] == path, "current path is not a regular blob")
    return match[1]


def verify_metadata(repo_name, origin, pr, comment):
    require(isinstance(pr, dict) and isinstance(comment, dict), "origin metadata unavailable")
    require(pr.get("number") == origin["number"] and pr.get("state") == "open" and pr.get("merged") is False,
            "origin is no longer an open implementation PR")
    head, base = pr.get("head") or {}, pr.get("base") or {}
    require((head.get("repo") or {}).get("full_name") == repo_name and
            (base.get("repo") or {}).get("full_name") == repo_name and base.get("ref") == BASE_REF and
            head.get("sha") == origin["head"] and isinstance(head.get("ref"), str) and
            not head["ref"].startswith(COHORT_REF_PREFIX), "origin repository, target or frozen head changed")
    body = pr.get("body") or ""
    require(isinstance(body, str) and not re.search(r"^\s*-\s+\[[xX]\]\s+Atomic integration cohort\s*$", body, re.M),
            "nested cohorts are not implementation origins")
    review = comment.get("body")
    require(comment.get("id") == origin["review_comment"] and
            comment.get("issue_url") == f"https://api.github.com/repos/{repo_name}/issues/{origin['number']}" and
            comment.get("author_association") == "OWNER" and
            (comment.get("user") or {}).get("login") == repo_name.split("/")[0] and isinstance(review, str),
            "owner-recorded independent origin review unavailable")
    require(len(review.encode("utf-8")) <= MAX_MESSAGE and hashlib.sha256(review.encode("utf-8")).hexdigest() == origin["review_sha256"],
            "origin review evidence changed")
    first = f"Nuvio integration origin review: {origin['head']} CLEAR"
    lines = review.splitlines()
    require(bool(lines) and lines[0] == first and
            any(line.startswith("Reviewer: ") and line[len("Reviewer: "):].strip() for line in lines[1:]) and
            any(line.startswith("Evidence: ") and line[len("Evidence: "):].strip() for line in lines[1:]),
            "origin review does not attest exact head and evidence")


def expected_tree(repo, base, union):
    # A disposable index avoids altering the checkout. The missing blobs are
    # already authenticated by exact Git origin trees in a blob-filtered fetch.
    with tempfile.TemporaryDirectory(prefix="nuvio-cohort-index-") as directory:
        env = {"GIT_INDEX_FILE": str(Path(directory) / "index")}
        git(repo, "read-tree", base + "^{tree}", env=env)
        payload = b"".join(f"100644 {new}\t{path}\0".encode("utf-8") for path, (_, new) in sorted(union.items()))
        git(repo, "update-index", "-z", "--index-info", data=payload, env=env)
        return git(repo, "write-tree", "--missing-ok", env=env).decode("ascii").strip()


def lanes(classifier, paths):
    plan = classifier(sorted(paths), base_ref=BASE_REF)
    keys = (
        "run_full_debug", "run_playstore_debug", "run_host_regression",
        "run_benchmark_contracts", "run_profile_variants", "run_media3_source_tests",
    )
    require(isinstance(plan, dict) and all(type(plan.get(key)) is bool for key in keys),
            "trusted planner yielded invalid lane output")
    return {key: plan[key] for key in keys}


def verify_cohort(repo, repo_name, number, event_base, head, merge, metadata, classifier):
    require(repo_name == REPOSITORY and positive_id(number), "cohort is outside the approved repository")
    for sha in (event_base, head, merge):
        exact_commit(repo, sha)
    require(parents(repo, head) == [event_base], "cohort head must be one commit directly on the event base")
    require(parents(repo, merge) == [event_base, head], "synthetic merge has the wrong exact parents")
    message = git_text(repo, "show", "-s", "--format=%B", head)
    manifest = parse_manifest(message)
    require(manifest["base"] == event_base and manifest["tree"] == tree(repo, head) == tree(repo, merge),
            "cohort manifest, head or synthetic tree does not match the event")
    union, origin_lanes = {}, []
    for origin in manifest["origins"]:
        require(origin["number"] != number and origin["head"] not in (head, merge, event_base), "invalid nested origin identity")
        pr, comment = metadata(origin)
        verify_metadata(repo_name, origin, pr, comment)
        exact_commit(repo, origin["base"])
        exact_commit(repo, origin["head"])
        require(git_text(repo, "merge-base", event_base, origin["head"]) == origin["base"],
                "origin does not have the recorded current merge base")
        require(MARKER not in git_text(repo, "show", "-s", "--format=%B", origin["head"]).splitlines(),
                "nested cohort commit is not an implementation origin")
        changed = changes(repo, origin["base"], origin["head"])
        for path, (old, _) in changed.items():
            require(path not in union, "origin paths overlap")
            require(current_blob(repo, event_base, path) == old, "origin preimage changed on the current base")
        union.update(changed)
        require(len(union) <= MAX_PATHS, "aggregate path count exceeds cohort bound")
        origin_lanes.append(lanes(classifier, changed))
    require(expected_tree(repo, event_base, union) == manifest["tree"], "cohort tree contains missing, incorrect or extra changes")
    union_lanes = lanes(classifier, union)
    require(all(not required or union_lanes[key] for origin_plan in origin_lanes for key, required in origin_plan.items()),
            "aggregate validation plan omits an origin-required lane")
    require(all(union_lanes[key] for key in ("run_full_debug", "run_host_regression", "run_benchmark_contracts")),
            "cohort must retain ordinary Android Full, host and contract validation")
    require(not any(union_lanes[key] for key in ("run_playstore_debug", "run_profile_variants", "run_media3_source_tests")),
            "cohort pilot does not cover extra Store/profile/Media3 source gates")
    return {"base": event_base, "head": head, "merge": merge, "tree": manifest["tree"],
            "origins": [o["number"] for o in manifest["origins"]], "origin_manifest": manifest["origins"],
            "paths": sorted(union), "lanes": union_lanes,
            "manifest_sha256": hashlib.sha256(message.splitlines()[-1].encode("utf-8")).hexdigest()}


def verify_promotion(base, branch_head, rules, ruleset):
    """Require a server-side current-base gate, not a mutable last-read proxy.

    No settings changes, direct pushes or bypass are allowed by this checker.
    Missing/hidden bypass details fail closed and need separate owner action.
    """
    require(branch_head == base, "cohort promotion HOLD: integration base advanced")
    require(isinstance(rules, list), "cohort promotion HOLD: active branch rules unavailable")
    def strict_actions(rule):
        if not isinstance(rule, dict) or rule.get("type") != "required_status_checks":
            return False
        params = rule.get("parameters") or {}
        checks = params.get("required_status_checks")
        if params.get("strict_required_status_checks_policy") is not True or not isinstance(checks, list):
            return False
        names = {check.get("context") for check in checks if isinstance(check, dict) and
                 check.get("integration_id") == GITHUB_ACTIONS_APP_ID}
        return set(REQUIRED_PROMOTION_CHECKS) <= names

    pr_rule_ids = {r.get("ruleset_id") for r in rules if isinstance(r, dict) and r.get("type") == "pull_request"}
    for rule in rules:
        if not strict_actions(rule):
            continue
        rule_id = rule.get("ruleset_id")
        if not positive_id(rule_id) or rule_id not in pr_rule_ids:
            continue
        detail = ruleset(rule_id)
        if not (isinstance(detail, dict) and detail.get("id") == rule_id and detail.get("source_type") == "Repository" and
                detail.get("source") == REPOSITORY and detail.get("target") == "branch" and
                detail.get("enforcement") == "active" and detail.get("bypass_actors") == []):
            continue
        # The detail can have changed since the active branch-rule response.
        current_rules = detail.get("rules")
        if (isinstance(current_rules, list) and any(strict_actions(r) for r in current_rules) and
                any(isinstance(r, dict) and r.get("type") == "pull_request" for r in current_rules)):
            return
    raise AdmissionError("cohort promotion HOLD: strict current-base GitHub Actions checks and no bypass are not verified")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def api(path):
    token = os.environ.get("GH_TOKEN")
    require(bool(token), "read-only GitHub token unavailable")
    require(path.startswith(f"/repos/{REPOSITORY}/"), "unexpected GitHub API resource")
    request = urllib.request.Request("https://api.github.com" + path, headers={
        "Accept": "application/vnd.github+json", "Authorization": "Bearer " + token,
        "X-GitHub-Api-Version": "2022-11-28",
    })
    try:
        with urllib.request.build_opener(NoRedirect()).open(request, timeout=10) as response:
            data = response.read(MAX_API_BYTES + 1)
        require(len(data) <= MAX_API_BYTES, "GitHub metadata exceeds cohort bound")
        return json.loads(data)
    except (urllib.error.URLError, OSError, ValueError, RecursionError) as error:
        raise AdmissionError("read-only GitHub cohort metadata unavailable") from error


def fetch_objects(repo, shas, depth):
    require(1 <= len(shas) <= 10 and all(is_sha(sha) for sha in shas), "invalid exact fetch identities")
    git(repo, "fetch", "--no-tags", "--filter=blob:none", f"--depth={depth}",
        f"https://github.com/{REPOSITORY}.git", *sorted(set(shas)), timeout=120)


def main():
    require(os.environ.get("GITHUB_EVENT_NAME") == "pull_request" and os.environ.get("GITHUB_REPOSITORY") == REPOSITORY,
            "cohort checker requires the approved pull_request event")
    event_path = os.environ.get("GITHUB_EVENT_PATH")
    require(bool(event_path), "exact PR event unavailable")
    with open(event_path, "rb") as event_file:
        data = event_file.read(MAX_API_BYTES + 1)
    require(len(data) <= MAX_API_BYTES, "PR event exceeds cohort bound")
    event = json.loads(data)
    pr = event.get("pull_request") or {}
    event_base, head = (pr.get("base") or {}).get("sha"), (pr.get("head") or {}).get("sha")
    merge = os.environ.get("GITHUB_SHA")
    require(is_sha(event_base) and is_sha(head) and is_sha(merge) and
            (pr.get("base") or {}).get("ref") == BASE_REF and
            ((pr.get("head") or {}).get("repo") or {}).get("full_name") == REPOSITORY and
            isinstance((pr.get("head") or {}).get("ref"), str) and pr["head"]["ref"].startswith(COHORT_REF_PREFIX),
            "wrong exact cohort event")
    repo = Path.cwd()
    require(git_text(repo, "rev-parse", "HEAD") == event_base, "cohort checker is not running from its trusted event base")
    fetch_objects(repo, [head, merge], depth=2)
    manifest = parse_manifest(git_text(repo, "show", "-s", "--format=%B", head))
    require(manifest["base"] == event_base, "cohort manifest names a stale event base")
    fetch_objects(repo, [event_base] + [o[name] for o in manifest["origins"] for name in ("base", "head")], depth=64)
    planner = Path(__file__).with_name("pr-validation-plan.py")
    spec = importlib.util.spec_from_file_location("trusted_cohort_plan", planner)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    prefix = f"/repos/{REPOSITORY}"
    proof = verify_cohort(repo, REPOSITORY, pr.get("number"), event_base, head, merge,
                          lambda o: (api(f"{prefix}/pulls/{o['number']}"), api(f"{prefix}/issues/comments/{o['review_comment']}")),
                          module.classify_paths)
    policy_paths = (".github/workflows/pr-template-check.yml", ".github/PULL_REQUEST_TEMPLATE.md", "CONTRIBUTING.md",
                    "scripts/ci/integration-cohort.py", "scripts/ci/pr-validation-plan.py")
    proof["trusted_policy_blobs"] = {path: current_blob(repo, event_base, path) for path in policy_paths}
    require(all(is_sha(value) for value in proof["trusted_policy_blobs"].values()), "trusted base policy identity is incomplete")
    print("Cohort exact source and lane proof:", json.dumps(proof, sort_keys=True))
    branch = api(f"{prefix}/branches/{BASE_REF}")
    require(branch.get("protected") is True, "cohort promotion HOLD: integration branch is not protected")
    try:
        rules = api(f"{prefix}/rules/branches/{BASE_REF}")
        verify_promotion(event_base, (branch.get("commit") or {}).get("sha"), rules,
                         lambda rule_id: api(f"{prefix}/rulesets/{rule_id}"))
    except AdmissionError as error:
        raise AdmissionError("cohort promotion HOLD: strict current-base protection or bypass evidence unavailable") from error
    print("Cohort strict current-base admission verified; ordinary required gates and independent review still mandatory.")


if __name__ == "__main__":
    try:
        main()
    except (AdmissionError, OSError, ValueError, TypeError, KeyError, AttributeError) as error:
        # Only known admission messages are safe to print; never echo raw input.
        print(str(error) if isinstance(error, AdmissionError) else "cohort admission failed closed", file=sys.stderr)
        sys.exit(1)
