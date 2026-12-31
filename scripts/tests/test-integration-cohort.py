"""Actual local Git object tests for the controlled integration cohort policy."""
import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
VALIDATOR = HERE.parent / "ci" / "integration-cohort.py"
PLANNER = HERE.parent / "ci" / "pr-validation-plan.py"
REPO = "jeff25steve/NuvioMobile-Enhanced-test"
P = "composeApp/src/commonMain/kotlin/com/nuvio/app/features/"
A, B, C = (P + x + ".kt" for x in ("A", "B", "C"))


def load(path, name):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module


class CohortTest(unittest.TestCase):
    def setUp(self):
        self.assertTrue(VALIDATOR.is_file(), "controlled cohort validator is missing")
        self.v = load(VALIDATOR, "integration_cohort")
        self.plan = load(PLANNER, "cohort_test_plan").classify_paths
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.git("init", "-q")
        self.git("config", "user.name", "Cohort fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.write(A, "old-a")
        self.write(C, "old-c")
        self.base = self.commit("base")
        self.origin1 = self.origin(self.base, {A: "new-a"}, "origin1")
        self.origin2 = self.origin(self.base, {B: "new-b"}, "origin2")
        self.git("checkout", "--detach", self.base)
        self.write(C, "new-c")
        self.current = self.commit("current disjoint")
        self.origins = [self.origin_record(101, self.base, self.origin1), self.origin_record(102, self.base, self.origin2)]

    def git(self, *args, **kw):
        return subprocess.run(["git", *args], cwd=self.root, check=True, stdout=subprocess.PIPE,
                              stderr=subprocess.PIPE, text=True, **kw).stdout.strip()

    def write(self, name, value):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(value, encoding="utf-8")

    def commit(self, msg):
        self.git("add", "-A")
        self.git("commit", "-qm", msg)
        return self.git("rev-parse", "HEAD")

    def origin(self, base, changes, message):
        self.git("checkout", "--detach", base)
        for name, value in changes.items():
            self.write(name, value)
        return self.commit(message)

    def origin_record(self, number, base, head):
        body = f"Nuvio integration origin review: {head} CLEAR\nReviewer: independent native fixture\nEvidence: focused local regression"
        return {"number": number, "base": base, "head": head, "review_comment": number + 1000,
                "review_sha256": hashlib.sha256(body.encode()).hexdigest()}

    def metadata(self, origin):
        body = f"Nuvio integration origin review: {origin['head']} CLEAR\nReviewer: independent native fixture\nEvidence: focused local regression"
        pr = {"number": origin["number"], "state": "open", "merged": False, "body": "focused change",
              "head": {"sha": origin["head"], "ref": "dot/fix-origin", "repo": {"full_name": REPO}},
              "base": {"ref": "main-build-testing", "repo": {"full_name": REPO}}}
        comment = {"id": origin["review_comment"], "issue_url": f"https://api.github.com/repos/{REPO}/issues/{origin['number']}",
                   "author_association": "OWNER", "user": {"login": "jeff25steve"}, "body": body}
        return pr, comment

    def candidate(self, changes=None, origins=None, base=None, manifest_mutator=None):
        base = base or self.current
        self.git("checkout", "--detach", base)
        for name, value in (changes if changes is not None else {A: "new-a", B: "new-b"}).items():
            self.write(name, value)
        self.git("add", "-A")
        tree = self.git("write-tree")
        manifest = {"base": base, "tree": tree, "origins": origins or self.origins}
        if manifest_mutator:
            manifest_mutator(manifest)
        message = "chore: atomic integration fixture\n\nNuvio-Integration-Cohort-v1\n" + json.dumps(manifest)
        head = self.commit(message)
        merge = self.git("commit-tree", tree, "-p", base, "-p", head, input="synthetic\n")
        return head, merge, manifest

    def verify(self, head, merge, metadata=None, classifier=None, base=None):
        return self.v.verify_cohort(self.root, REPO, 999, base or self.current, head, merge,
                                    metadata or self.metadata, classifier or self.plan)

    def assert_rejected(self, head, merge, **kw):
        with self.assertRaises(self.v.AdmissionError):
            self.verify(head, merge, **kw)

    def test_exact_disjoint_origins_and_current_base_qualify(self):
        head, merge, manifest = self.candidate()
        proof = self.verify(head, merge)
        self.assertEqual(manifest["tree"], proof["tree"])
        self.assertEqual([101, 102], proof["origins"])
        self.assertEqual([A, B], proof["paths"])
        self.assertTrue(proof["lanes"]["run_full_debug"])
        self.assertTrue(proof["lanes"]["run_host_regression"])
        self.assertTrue(proof["lanes"]["run_benchmark_contracts"])

    def test_sparse_trusted_checkout_recomputes_complete_tree(self):
        head, merge, manifest = self.candidate()
        self.git("checkout", "--detach", self.current)
        self.git("sparse-checkout", "init", "--no-cone")
        self.git("sparse-checkout", "set", "/" + C)
        self.assertFalse((self.root / A).exists())
        self.assertEqual(manifest["tree"], self.verify(head, merge)["tree"])
        self.assertFalse((self.root / A).exists(), "must never check out an origin")

    def test_extra_or_wrong_origin_blob_is_rejected(self):
        for changes in ({A: "new-a", B: "new-b", C: "drive-by"}, {A: "wrong-a", B: "new-b"}, {A: "new-a"}):
            with self.subTest(changes=changes):
                head, merge, _ = self.candidate(changes)
                self.assert_rejected(head, merge)

    def test_overlapping_origin_paths_rejected_even_equal_output(self):
        duplicate = self.origin(self.base, {A: "new-a"}, "duplicate")
        origins = [self.origins[0], self.origin_record(103, self.base, duplicate)]
        head, merge, _ = self.candidate({A: "new-a"}, origins=origins)
        self.assert_rejected(head, merge)

    def test_changed_current_preimage_rejected(self):
        changed = self.origin(self.current, {A: "changed-current"}, "base drift")
        head, merge, _ = self.candidate(base=changed)
        self.assert_rejected(head, merge, base=changed)

    def test_wrong_base_or_tree_or_merge_parents_rejected(self):
        for mutator in (lambda m: m.update(base=self.base), lambda m: m.update(tree="0" * 40)):
            head, merge, _ = self.candidate(manifest_mutator=mutator)
            self.assert_rejected(head, merge)
        head, merge, manifest = self.candidate()
        wrong_merge = self.git("commit-tree", manifest["tree"], "-p", self.base, "-p", head, input="wrong\n")
        self.assert_rejected(head, wrong_merge)

    def test_origin_drift_or_external_or_unreviewed_rejected(self):
        head, merge, _ = self.candidate()
        for change in (
            lambda p, c: p["head"].update(sha="0" * 40),
            lambda p, c: p["head"]["repo"].update(full_name="another/fork"),
            lambda p, c: p.update(state="closed"),
            lambda p, c: p["base"].update(ref="other"),
            lambda p, c: c.update(body=c["body"] + " edited"),
            lambda p, c: c.update(author_association="CONTRIBUTOR"),
            lambda p, c: c.update(issue_url="https://api.github.com/repos/other/fork/issues/101"),
        ):
            def metadata(origin):
                p, c = self.metadata(origin)
                change(p, c)
                return p, c
            with self.subTest(change=change):
                self.assert_rejected(head, merge, metadata=metadata)

    def test_nested_or_unapproved_source_path_rejected(self):
        for path in (".github/workflows/evil.yml", "scripts/ci/fake.py", "composeApp/build.gradle.kts"):
            other = self.origin(self.base, {path: "unapproved"}, "outside")
            origins = [self.origins[0], self.origin_record(103, self.base, other)]
            head, merge, _ = self.candidate({A: "new-a", path: "unapproved"}, origins=origins)
            self.assert_rejected(head, merge)
        head, merge, _ = self.candidate()
        def nested(origin):
            p, c = self.metadata(origin)
            p["body"] = "- [x] Atomic integration cohort"
            return p, c
        self.assert_rejected(head, merge, metadata=nested)

    def test_mode_change_delete_and_symlink_are_rejected(self):
        for mutation in ("mode", "delete", "symlink"):
            self.git("checkout", "--detach", self.base)
            p = self.root / A
            if mutation == "mode":
                p.chmod(0o755)
            elif mutation == "delete":
                p.unlink()
            else:
                p.unlink()
                p.symlink_to("C.kt")
            other = self.commit(mutation)
            origins = [self.origin_record(103, self.base, other), self.origins[1]]
            head, merge, _ = self.candidate({A: "new-a", B: "new-b"}, origins=origins)
            self.assert_rejected(head, merge)

    def test_union_must_cover_every_origin_lane(self):
        head, merge, _ = self.candidate()
        def weakened(paths, **kwargs):
            plan = self.plan(paths, **kwargs)
            if len(paths) > 1:
                plan["run_host_regression"] = False
            return plan
        self.assert_rejected(head, merge, classifier=weakened)

    def test_pilot_rejects_even_fully_covered_extra_required_lanes(self):
        head, merge, _ = self.candidate()
        for extra in ("run_playstore_debug", "run_profile_variants", "run_media3_source_tests"):
            def extra_lane(paths, **kwargs):
                plan = self.plan(paths, **kwargs)
                plan[extra] = True
                return plan
            with self.subTest(extra=extra):
                self.assert_rejected(head, merge, classifier=extra_lane)

    def test_manifest_strict_duplicate_keys_numbers_and_bounds(self):
        head, merge, manifest = self.candidate()
        for raw in (
            '{"base":' + json.dumps(self.current) + ',"base":' + json.dumps(self.current) + ',"tree":"x","origins":[]}',
            json.dumps({**manifest, "extra": 1}),
            json.dumps({**manifest, "origins": [self.origins[0], self.origins[0]]}),
            json.dumps({**manifest, "origins": [self.origins[0]]}),
            json.dumps({**manifest, "origins": [dict(self.origins[0], number=True), self.origins[1]]}),
        ):
            with self.subTest(raw=raw):
                with self.assertRaises(self.v.AdmissionError):
                    self.v.parse_manifest("title\n\nNuvio-Integration-Cohort-v1\n" + raw)
        with self.assertRaises(self.v.AdmissionError):
            self.v.parse_manifest("title\n" + "x" * 17000)

    def test_promotion_requires_active_strict_actions_checks_no_bypass_and_current_base(self):
        checked = [{"context": name, "integration_id": 15368} for name in self.v.REQUIRED_PROMOTION_CHECKS]
        rule = {"type": "required_status_checks", "ruleset_id": 17,
                "parameters": {"strict_required_status_checks_policy": True, "required_status_checks": checked}}
        pr_rule = {"type": "pull_request", "ruleset_id": 17}
        detail = {"id": 17, "source_type": "Repository", "source": REPO, "target": "branch",
                  "enforcement": "active", "bypass_actors": [], "rules": [rule, pr_rule]}
        self.v.verify_promotion(self.current, self.current, [rule, pr_rule], lambda _: detail)
        cases = [
            (self.base, [rule, pr_rule], detail),
            (self.current, [], detail),
            (self.current, [rule], detail),
            (self.current, [{**rule, "parameters": {**rule["parameters"], "strict_required_status_checks_policy": False}}, pr_rule], detail),
            (self.current, [{**rule, "parameters": {**rule["parameters"], "required_status_checks": checked[:-1]}}, pr_rule], detail),
            (self.current, [{**rule, "parameters": {**rule["parameters"], "required_status_checks": [{**x, "integration_id": 1} for x in checked]}}, pr_rule], detail),
            (self.current, [rule, pr_rule], {k: v for k, v in detail.items() if k != "bypass_actors"}),
            (self.current, [rule, pr_rule], {**detail, "bypass_actors": [{"actor_type": "RepositoryRole"}]}),
            (self.current, [rule, pr_rule], {**detail, "enforcement": "disabled"}),
            (self.current, [rule, pr_rule], {**detail, "rules": [pr_rule]}),
        ]
        for branch, rules, info in cases:
            with self.subTest(branch=branch, rules=rules, info=info):
                with self.assertRaises(self.v.AdmissionError):
                    self.v.verify_promotion(self.current, branch, rules, lambda _: info)

COHORT_CHECKLIST = (
    "I have read and understood `CONTRIBUTING.md`.",
    "Each origin is one focused independently reviewed implementation PR.",
    "This cohort contains only exact approved origin changes.",
    "Every ordinary required validation lane remains required.",
    "All origin scope, security, UI evidence, and testing requirements remain in force.",
    "The original branches and PR records will be retained.",
    "I will promote only the exact current-base tested combined tree under strict branch protection.",
    "I listed the testing performed below.",
)


class WorkflowPolicyTest(unittest.TestCase):
    def setUp(self):
        self.workflow = (HERE.parent.parent / ".github" / "workflows" / "pr-template-check.yml").read_text()
        lines = self.workflow.splitlines()
        start = next(i for i, line in enumerate(lines) if line.strip() == "script: |")
        script = []
        for line in lines[start + 1:]:
            if line and not line.startswith(" " * 12):
                break
            script.append(line[12:])
        self.script = "\n".join(script)

    def body(self, cohort=False, checklist=None, approval=True):
        policy = checklist if checklist is not None else (COHORT_CHECKLIST if cohort else ("I read the policy.",))
        return "\n".join([
            "## Summary", "Focused integration proof",
            "## PR type", "- [x] " + ("Atomic integration cohort" if cohort else "Reproducible bug fix"),
            "## Why", "Restore verified behavior",
            "## Issue or approval", ("Maintainer approval: Approved by the repository owner for controlled integration." if approval else "#123"),
            "## UI / behavior impact", "- [x] Behavior change has explicit maintainer approval",
            "## Policy check", *("- [x] " + item for item in policy),
            "## Scope boundaries", "Only approved exact changes",
            "## Testing", "Actual fixture tests and required native gates",
            "## Screenshots / Video", "Not a UI change",
            "## Breaking changes", "None",
            "## Linked issues", "#123",
        ])

    def invoke(self, body, marker="false", head_repo=REPO, base_ref="main-build-testing", head_ref=None):
        wrapper = """const fs=require("node:fs"); const data=JSON.parse(fs.readFileSync(0,"utf8"));
const context={payload:{pull_request:data.pr},repo:{owner:"jeff25steve",repo:"NuvioMobile-Enhanced-test"}};
process.env.COHORT_MARKER=data.marker;
const result={failures:[],outputs:{}}; const core={info:()=>{},setFailed:x=>result.failures.push(x),setOutput:(k,v)=>result.outputs[k]=v};
(async()=>{ await (async()=>{ SCRIPT })(); console.log(JSON.stringify(result)); })().catch(e=>{ console.error(e);process.exit(1); });
""".replace("SCRIPT", self.script)
        head_ref = head_ref or ("dot/integration-cohort/fixture" if "- [x] Atomic integration cohort" in body else "dot/fix-fixture")
        payload = {"marker": marker, "pr": {"body": body, "base": {"ref": base_ref},
                                                 "head": {"ref": head_ref, "repo": {"full_name": head_repo}}}}
        result = subprocess.run(["node", "-e", wrapper], input=json.dumps(payload), text=True, capture_output=True, check=True)
        return json.loads(result.stdout)

    def test_existing_ordinary_body_unchanged(self):
        self.assertEqual([], self.invoke(self.body())["failures"])

    def test_cohort_requires_exact_truthful_checklist_marker_and_approval(self):
        valid = self.invoke(self.body(cohort=True), marker="true")
        self.assertEqual([], valid["failures"])
        self.assertEqual("true", valid["outputs"].get("cohort"))
        self.assertTrue(self.invoke(self.body(cohort=True), marker="true", head_ref="dot/fix-ordinary")["failures"])
        self.assertTrue(self.invoke(self.body(), head_ref="dot/integration-cohort/fixture")["failures"])
        cases = [
            (self.body(cohort=True, checklist=("I read policy.",)), "true", REPO, "main-build-testing"),
            (self.body(cohort=True, checklist=COHORT_CHECKLIST + (COHORT_CHECKLIST[0],)), "true", REPO, "main-build-testing"),
            (self.body(cohort=True, approval=False), "true", REPO, "main-build-testing"),
            (self.body(cohort=True), "false", REPO, "main-build-testing"),
            (self.body(cohort=True), "unknown", REPO, "main-build-testing"),
            (self.body(cohort=True), "true", "other/fork", "main-build-testing"),
            (self.body(cohort=True), "true", REPO, "enhanced"),
            (self.body(), "true", REPO, "main-build-testing"),
        ]
        for body, marker, repo, base in cases:
            with self.subTest(marker=marker, repo=repo, base=base, body=body[:90]):
                self.assertTrue(self.invoke(body, marker, repo, base)["failures"])

    def test_workflow_uses_trusted_base_checker_and_keeps_read_only_ordinary_gate(self):
        self.assertNotIn("pull_request_target:", self.workflow)
        self.assertNotIn("contents: write", self.workflow)
        self.assertNotIn("pull-requests: write", self.workflow)
        self.assertIn("fetch-depth: 2", self.workflow)
        self.assertIn("ref: ${{ github.event.pull_request.base.sha }}", self.workflow)
        self.assertIn("working-directory: trusted-cohort", self.workflow)
        trusted_job = self.workflow.split("\n  validate_integration_cohort:", 1)[1]
        self.assertIn("name: Verify controlled integration cohort", trusted_job)
        self.assertIn("startsWith(github.event.pull_request.head.ref, 'dot/integration-cohort/')", trusted_job)
        self.assertNotIn("needs:", trusted_job)
        self.assertNotIn("scripts/tests/", trusted_job)
        self.assertNotIn("policy-inputs", trusted_job)
        self.assertEqual(1, trusted_job.count("uses: actions/checkout@"))
        self.assertIn("if: steps.policy-inputs.outputs.policy_changed == 'true'", self.workflow)
        self.assertIn("python3 scripts/ci/integration-cohort.py", self.workflow)
        self.assertIn("python3 scripts/tests/test-integration-cohort.py", self.workflow)
        self.assertEqual(self.workflow.count("uses: actions/checkout@"), self.workflow.count("persist-credentials: false"))



if __name__ == "__main__":
    unittest.main()
