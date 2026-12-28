#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest
from collections import Counter
import hashlib

spec = importlib.util.spec_from_file_location("parity", pathlib.Path(__file__).resolve().parents[1] / "ci/qualify-full-host-parity.py")
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


class FullHostParityTest(unittest.TestCase):
    def test_existing_outcome_not_replaced(self):
        store = Counter({("a.SharedTest", "case", "pass"): 1, ("a.SharedTest", "skip", "skipped"): 1})
        full = store + Counter({k: 1 for k in m.EXPECTED_FULL_CASES})
        self.assertTrue(m.compare(store, full)["parity"])
        for bad in [full - Counter({("a.SharedTest", "case", "pass"): 1}),
                    full - Counter({("a.SharedTest", "skip", "skipped"): 1}),
                    full + Counter({("a.SharedTest", "new", "failure"): 1}),
                    full - Counter({next(iter(m.EXPECTED_FULL_CASES)): 1}),
                    full + Counter({("a.SharedTest", "unexpected", "pass"): 1})]:
            with self.subTest():
                self.assertFalse(m.compare(store, bad)["parity"])

    def test_xml_count_and_outcome(self):
        xml = b'<testsuite tests="2" failures="0" errors="0" skipped="1"><testcase classname="a" name="p"/><testcase classname="a" name="s"><skipped/></testcase></testsuite>'
        self.assertEqual(m.cases({"TEST-a.xml": xml}), Counter({("a","p","pass"):1, ("a","s","skipped"):1}))
        for raw in [xml.replace(b'tests="2"', b'tests="1"'), xml.replace(b'skipped="1"', b'skipped="0"'),
                    xml.replace(b"<skipped/>", b"<skipped/><error/>")]:
            with self.assertRaises(ValueError):
                m.cases({"TEST-a.xml": raw})

    def test_complete_checksum_inventory(self):
        data = b"fixture"
        row = hashlib.sha256(data).hexdigest().encode() + b"  benchmark-diagnostics/a\n"
        m.verified_inventory({"a": data, "SHA256SUMS": row})
        for rows in [{"a": data+b"x", "SHA256SUMS": row},
                     {"a": data, "b": data, "SHA256SUMS": row},
                     {"a": data, "SHA256SUMS": row+row}]:
            with self.assertRaises(ValueError):
                m.verified_inventory(rows)


if __name__ == "__main__":
    unittest.main()
