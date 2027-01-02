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
  for bad in (text.replace('UP-TO-DATE','FROM-CACHE'),text.replace(key,'b'*32),text+'BUILD FAILED',text+f'> Task {q.HOST}\n',text+f'> Task :androidApp:assemble\n',text+'> Task :composeApp:compileAndroidHostTest\n',text+'> Task :composeApp:generateHostAppVersionBackend\n',text+'> Task :composeApp:testOther\n',text+'> Task :buildSrc:test\n',text+text):
   with self.assertRaises(ValueError):q.check_cli(bad,key)
 def test_compiler_only_log(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/'compile.log'
   okay=f'> Task {q.TASK}\nBUILD SUCCESSFUL\nPUBLIC_HOST_TOOLING_STAGE=FRESH_COMPILER_STORE_WITNESSED\n'
   p.write_text(okay);q.check_compiler_log(p)
   for bad in (okay.replace(q.TASK,q.TASK+' FROM-CACHE'),okay+'BUILD FAILED',okay+f'> Task {q.HOST}\n',okay+'> Task :composeApp:generateHostAppVersionBackend\n',okay+'> Task :composeApp:testOther\n',okay+'> Task :buildSrc:test\n',okay.replace('FRESH_COMPILER_STORE_WITNESSED','OTHER')):
    p.write_text(bad)
    with self.assertRaises(ValueError):q.check_compiler_log(p)
if __name__=='__main__':unittest.main()
