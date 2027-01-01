"""Regression tests for bounded immutable paired evidence snapshots (synthetic only)."""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import evidence
from test_benchmark import report


class EvidenceSnapshot(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def test_hash_is_the_same_bytes_as_validated_even_if_path_changes_after_parse(self):
        original = json.dumps(report()).encode("utf-8")
        changed = json.dumps(report("replacement")).encode("utf-8")
        target = self.root / "report.json"
        target.write_bytes(original)
        (self.root / "home.perfetto-trace").write_bytes(b"fixture only")
        parsed = evidence.validator.get("read_report_bytes", evidence.validator["read_report"])
        key = "read_report_bytes" if "read_report_bytes" in evidence.validator else "read_report"

        def mutate_after_parse(*args, **kwargs):
            result = parsed(*args, **kwargs)
            target.write_bytes(changed)
            return result

        with patch.dict(evidence.validator, {key: mutate_after_parse}):
            sample = evidence.observation(self.root, "t", [800, 1400])
        self.assertEqual(sample["metrics"]["readyMs"], 800)
        self.assertEqual(target.read_bytes(), changed)
        self.assertEqual(sample["reportHash"], hashlib.sha256(original).hexdigest())
        self.assertNotEqual(sample["reportHash"], hashlib.sha256(changed).hexdigest())

    def test_bounded_snapshot_rejects_empty_missing_oversize_directory_and_leaf_link(self):
        target = self.root / "snapshot"
        with self.assertRaises(ValueError):
            evidence.read_evidence_bytes(target, 4)
        target.write_bytes(b"")
        with self.assertRaises(ValueError):
            evidence.read_evidence_bytes(target, 4)
        target.write_bytes(b"abcd")
        self.assertEqual(evidence.read_evidence_bytes(target, 4), b"abcd")
        with self.assertRaises(ValueError):
            evidence.read_evidence_bytes(target, 3)
        with self.assertRaises(ValueError):
            evidence.read_evidence_bytes(self.root, 4)
        link = self.root / "linked"
        try:
            link.symlink_to(target)
        except (OSError, NotImplementedError):
            self.skipTest("leaf symlink unavailable")
        with self.assertRaises(ValueError):
            evidence.read_evidence_bytes(link, 4)

    def test_same_report_bytes_api_preserves_validator_contract(self):
        raw = json.dumps(report()).encode("utf-8")
        target = self.root / "report.json"
        target.write_bytes(raw)
        checked = evidence.validator["read_report_bytes"](raw, {evidence.CASE})
        self.assertEqual(checked, evidence.validator["read_report"](target, {evidence.CASE}))
        for invalid in (bytearray(raw), b"\xff", b"\xef\xbb\xbf" + raw,
                        b'{"a":1,"a":2}', b'{"a":NaN}'):
            with self.assertRaises(ValueError):
                evidence.validator["read_report_bytes"](invalid, {evidence.CASE})

    def test_canonical_timing_record_is_same_bytes_hashed_and_reparsed(self):
        target = self.root / "timing.txt"
        token = "session-01-A"
        raw = evidence.make_timing_record(token, [800, 1400])
        self.assertEqual(raw, b"NUVIO_JOURNEY session-01-A 800 1400\n")
        target.write_bytes(raw)
        times, sha = evidence.read_timing_record(target, token)
        self.assertEqual(times, [800, 1400])
        self.assertEqual(sha, hashlib.sha256(raw).hexdigest())
        for wrong in (
            raw + raw, raw[:-1], raw.replace(b"800", b"0800"),
            raw.replace(b"session-01-A", b"session-01-B"),
            raw.replace(b"800", b"0"), raw.replace(b"1400", b"800"),
            b"NUVIO_JOURNEY session-01-A 1 9223372036854775808\n",
            b"x" * (evidence.TIMING_LIMIT + 1),
        ):
            target.write_bytes(wrong)
            with self.assertRaises(ValueError):
                evidence.read_timing_record(target, token)
        for token, times in (("bad token", [1, 2]), ("x" * 129, [1, 2]),
                             ("x", [True, 2]), ("x", [1, 1])):
            with self.assertRaises(ValueError):
                evidence.make_timing_record(token, times)

    def test_timing_snapshot_hash_and_parser_share_the_read_bytes(self):
        target = self.root / "timing.txt"
        original = evidence.make_timing_record("t", [800, 1400])
        replacement = evidence.make_timing_record("t", [900, 1500])
        target.write_bytes(original)
        read = evidence.read_evidence_bytes

        def mutate_after_read(*args, **kwargs):
            raw = read(*args, **kwargs)
            target.write_bytes(replacement)
            return raw

        with patch.object(evidence, "read_evidence_bytes", mutate_after_read):
            times, sha = evidence.read_timing_record(target, "t")
        self.assertEqual(times, [800, 1400])
        self.assertEqual(sha, hashlib.sha256(original).hexdigest())
        self.assertNotEqual(sha, hashlib.sha256(replacement).hexdigest())


    def test_capture_size_limits_apply_to_replay_before_reading(self):
        target = self.root / "report.json"
        trace = self.root / "home.perfetto-trace"
        target.write_bytes(json.dumps(report()).encode("utf-8"))
        with trace.open("wb") as stream:
            stream.truncate(240 * 1024 * 1024 + 1)
        # Sparse fixture: failure must occur before opening the trace at all.
        from builtins import open as builtin_open
        path_open = Path.open
        def forbid_trace_open(name, *args, **kwargs):
            if Path(name) == trace:
                self.fail("oversized trace opened")
            return builtin_open(name, *args, **kwargs)
        def forbid_trace_path_open(name, *args, **kwargs):
            if name == trace:
                self.fail("oversized trace opened")
            return path_open(name, *args, **kwargs)
        with patch.object(evidence, "open", forbid_trace_open, create=True), \
                patch.object(Path, "open", forbid_trace_path_open):
            with self.assertRaises(ValueError):
                evidence.observation(self.root, "t", [800, 1400])
        trace.write_bytes(b"fixture only")
        with target.open("ab") as stream:
            stream.truncate(16 * 1024 * 1024 + 1)
        def forbid_report_open(name, *args, **kwargs):
            if Path(name) == target:
                self.fail("oversized report opened")
            return builtin_open(name, *args, **kwargs)
        with patch.object(evidence, "open", forbid_report_open, create=True):
            with self.assertRaises(ValueError):
                evidence.observation(self.root, "t", [800, 1400])

    def test_trace_hash_regular_file_exact_limit_and_leaf_link(self):
        trace = self.root / "trace"
        trace.write_bytes(b"abcd")
        self.assertEqual(evidence.digest(trace, 4), hashlib.sha256(b"abcd").hexdigest())
        with self.assertRaises(ValueError):
            evidence.digest(trace, 3)
        link = self.root / "linked"
        try:
            link.symlink_to(trace)
        except (OSError, NotImplementedError):
            self.skipTest("leaf symlink unavailable")
        with self.assertRaises(ValueError):
            evidence.digest(link, 4)
        trace.write_bytes(b"")
        with self.assertRaises(ValueError):
            evidence.digest(trace, 4)

    def test_trace_hash_rejects_growing_or_replaced_descriptor(self):
        for mutation in ("grow", "replace"):
            with self.subTest(mutation=mutation):
                trace = self.root / "trace"
                trace.write_bytes(b"abcd")
                real_hash = hashlib.sha256()
                class MutatingHash:
                    def update(self, chunk):
                        real_hash.update(chunk)
                        if mutation == "grow":
                            with trace.open("ab") as writer:
                                writer.write(b"more")
                        else:
                            replacement = trace.parent / "replacement"
                            replacement.write_bytes(b"wxyz")
                            replacement.replace(trace)
                    def hexdigest(self):
                        return real_hash.hexdigest()
                with patch.object(evidence.hashlib, "sha256", return_value=MutatingHash()):
                    with self.assertRaises(ValueError):
                        evidence.digest(trace, 8)

if __name__ == "__main__":
    unittest.main()
