#!/usr/bin/env python3
import importlib.util,tempfile,unittest,hashlib
from pathlib import Path
spec=importlib.util.spec_from_file_location('qualify',Path(__file__).parents[1]/'ci/qualify-public-host-tooling.py')
q=importlib.util.module_from_spec(spec);spec.loader.exec_module(q)
class Proof(unittest.TestCase):
 def test_exact_cli(self):
  key='a'*32
  text=f'> Task {q.TASK} UP-TO-DATE\nBuild cache key for task \'{q.TASK}\' is {key}\nBUILD SUCCESSFUL in 1s\n'
  q.check_cli(text,key)
  for bad in (text.replace('UP-TO-DATE','FROM-CACHE'),text.replace(key,'b'*32),text+'BUILD FAILED',text+f'> Task {q.HOST}\n',text+f'> Task :androidApp:assemble\n',text+text):
   with self.assertRaises(ValueError):q.check_cli(bad,key)
 def test_xml_exact(self):
  with tempfile.TemporaryDirectory() as d:
   root=Path(d);report=root/'TEST-a.xml';report.write_text('<testsuite><testcase classname="a" name="p"/><testcase classname="a" name="s"><skipped/></testcase></testsuite>')
   h=hashlib.sha256(b'a#p\tPASS\na#s\tSKIP\n').hexdigest()
   self.assertEqual(q.reports(root,2,1,h)['tests'],2)
   with self.assertRaises(ValueError):q.reports(root,2,1,'b'*64)
   report.write_text('<testsuite><testcase classname="a" name="p"/><testcase classname="a" name="p"/></testsuite>')
   with self.assertRaises(ValueError):q.reports(root,2,0,h)
   report.write_text('<!DOCTYPE testsuite><testsuite/>')
   with self.assertRaises(ValueError):q.reports(root,0,0,h)
 def test_actual_log_contract(self):
  with tempfile.TemporaryDirectory() as d:
   root=Path(d);h=root/'h';b=root/'b';h.write_text('NUVIO_HOST_TASK_OUTCOME=SUCCESS\nBUILD SUCCESSFUL\n');b.write_text('> Task :test\nBUILD SUCCESSFUL\n')
   q.check_host_logs(h,b)
   b.write_text('> Task :test FROM-CACHE\nBUILD SUCCESSFUL\n')
   with self.assertRaises(ValueError):q.check_host_logs(h,b)
if __name__=='__main__':unittest.main()
