import importlib.util
import pathlib
import tempfile
import unittest
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("verify_source_tests", pathlib.Path(__file__).with_name("verify-source-tests.py"))
verify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)


class SourceTestQualification(unittest.TestCase):
    def make_reports(self, directory):
        root = ET.Element("testsuite", tests=str(verify.MIN_CASES), failures="0", errors="0", skipped=str(verify.MAX_SKIPS))
        for name in sorted(verify.FOCUS):
            ET.SubElement(root, "testcase", classname=verify.FOCUS_CLASS, name=name)
        for index in range(verify.MIN_CASES - len(verify.FOCUS)):
            case = ET.SubElement(root, "testcase", classname=f"fixture.Class{index % (verify.MIN_CLASSES - 1)}", name=f"case{index}")
            if index < verify.MAX_SKIPS:
                ET.SubElement(case, "skipped")
        path = directory / "TEST-fixture.xml"
        ET.ElementTree(root).write(path)
        return path, root

    def test_exact_floor_missing_skipped_focus_duplicate_and_malformed(self):
        with tempfile.TemporaryDirectory() as d:
            directory = pathlib.Path(d)
            path, root = self.make_reports(directory)
            self.assertTrue(verify.inspect(directory)["qualified"])
            missing = root[-1]
            root.remove(missing)
            root.set("tests", str(verify.MIN_CASES - 1))
            ET.ElementTree(root).write(path)
            self.assertFalse(verify.inspect(directory)["qualified"])
            root.append(missing)
            root.set("tests", str(verify.MIN_CASES))
            # Move an existing skip to a mandatory focus while retaining count.
            old_skip = root[len(verify.FOCUS)].find("skipped")
            root[len(verify.FOCUS)].remove(old_skip)
            ET.SubElement(root[0], "skipped")
            ET.ElementTree(root).write(path)
            self.assertFalse(verify.inspect(directory)["qualified"])
            root[0].remove(root[0].find("skipped"))
            ET.SubElement(root[len(verify.FOCUS)], "skipped")
            root[-1].set("classname", root[0].get("classname"))
            root[-1].set("name", root[0].get("name"))
            ET.ElementTree(root).write(path)
            with self.assertRaises(ValueError):
                verify.inspect(directory)
            path, root = self.make_reports(directory)
            root.set("errors", "1")
            ET.ElementTree(root).write(path)
            with self.assertRaises(ValueError):
                verify.inspect(directory)


if __name__ == "__main__":
    unittest.main()
