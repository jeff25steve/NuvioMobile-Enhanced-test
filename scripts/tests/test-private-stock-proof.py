#!/usr/bin/env python3
import importlib.util, pathlib, tempfile, unittest, stat
ROOT=pathlib.Path(__file__).resolve().parents[2]
import sys
sys.path.insert(0,str(ROOT/'scripts/ci'))
spec=importlib.util.spec_from_file_location('proof',ROOT/'scripts/ci/private-stock-proof.py');proof=importlib.util.module_from_spec(spec);spec.loader.exec_module(proof)
class Contract(unittest.TestCase):
 def test_matched_stock_flags_only_cache_and_phase_change(self):
  public=['--build-cache' if x=='--no-build-cache' else '-Pnuvio.runtimeConfig.phase=producer' if x=='-Pnuvio.runtimeConfig.phase=private' else x for x in proof.STOCK_PRIVATE_FLAGS]
  self.assertEqual(proof.aligned_private_flags(public),list(proof.STOCK_PRIVATE_FLAGS))
  with self.assertRaises(ValueError):proof.aligned_private_flags(public+['-Pkotlin.incremental=false'])
  with self.assertRaises(ValueError):proof.aligned_private_flags(public+['--build-cache'])
 def test_current_donor_exact_context(self):
  self.assertEqual(proof.DONOR,'b88722c77662ab698087f796814165048d3a25d5')
  self.assertEqual(proof.KEY,'cf20cfd764f7acb167c051eed4387606')
  self.assertEqual(proof.ARTIFACT,18461296317)
 def test_workflow_and_guard_are_research_only(self):
  workflow=(ROOT/'.github/workflows/research-full-current-stock-private.yml').read_text();self.assertIn('research/full-current-stock-private-20270102',workflow);self.assertNotIn('pull_request:',workflow);self.assertNotIn('workflow_dispatch:',workflow);self.assertNotIn('actions/upload-artifact@',workflow);self.assertNotIn('actions/cache@',workflow);self.assertNotIn('setup-gradle@',workflow);self.assertNotIn('secrets.',workflow);self.assertIn('artifact-ids: 18461296317',workflow);self.assertIn('run-id: 53285344156',workflow);self.assertIn('ref: b88722c77662ab698087f796814165048d3a25d5',workflow)
  guard=(ROOT/'scripts/gradle/private-stock-proof.init.gradle').read_text();self.assertIn('gradle.startParameter.buildCacheEnabled',guard);self.assertIn('settings.buildCache.local { enabled = false; push = false }',guard);self.assertIn("state.skipMessage == 'UP-TO-DATE'",guard);self.assertIn("[':composeApp:compileAndroidMain']",guard);self.assertIn('NUVIO_STAGE_B_HOST_EXECUTED',guard)
if __name__=='__main__':unittest.main()
