#!/usr/bin/env python3
import importlib.util, pathlib, tempfile, unittest, stat
ROOT=pathlib.Path(__file__).resolve().parents[2]
import sys
sys.path.insert(0,str(ROOT/'scripts/ci'))
spec=importlib.util.spec_from_file_location('proof',ROOT/'scripts/ci/private-stock-proof.py');proof=importlib.util.module_from_spec(spec);spec.loader.exec_module(proof)
class Contract(unittest.TestCase):
 def test_workflow_and_guard_are_research_only(self):
  workflow=(ROOT/'.github/workflows/research-full-public-private-stock.yml').read_text();self.assertIn('research/full-public-private-stock-20270102',workflow);self.assertNotIn('pull_request:',workflow);self.assertNotIn('workflow_dispatch:',workflow);self.assertNotIn('actions/upload-artifact@',workflow);self.assertNotIn('actions/cache@',workflow);self.assertNotIn('setup-gradle@',workflow);self.assertNotIn('secrets.',workflow);self.assertIn('artifact-ids: 18459112803',workflow);self.assertIn('run-id: 53280846383',workflow);self.assertIn('ref: 6e227058585aada05353d37dfbed7bdd627c27e2',workflow)
  guard=(ROOT/'scripts/gradle/private-stock-proof.init.gradle').read_text();self.assertIn('gradle.startParameter.buildCacheEnabled',guard);self.assertIn('settings.buildCache.local { enabled = false; push = false }',guard);self.assertIn("state.skipMessage == 'UP-TO-DATE'",guard);self.assertIn("[':composeApp:compileAndroidMain']",guard);self.assertIn('NUVIO_STAGE_B_HOST_EXECUTED',guard)
if __name__=='__main__':unittest.main()
