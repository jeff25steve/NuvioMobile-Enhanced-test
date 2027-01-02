#!/usr/bin/env python3
import importlib.util, pathlib, tempfile, unittest, stat
ROOT=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('proof',ROOT/'scripts/ci/private-transition-proof.py');proof=importlib.util.module_from_spec(spec);spec.loader.exec_module(proof)
class Contract(unittest.TestCase):
 def test_no_private_cache_and_flags_exact(self):
  original=['--no-daemon','--no-configuration-cache','--build-cache','-Pkotlin.incremental=false','-Pnuvio.runtimeConfig.phase=producer']
  self.assertEqual(proof.private_flags(original),['--no-daemon','--no-configuration-cache','--no-build-cache','-Pkotlin.incremental=false','-Pnuvio.runtimeConfig.phase=private'])
  with self.assertRaises(ValueError):proof.private_flags(original+['--build-cache'])
 def test_fixture_exclusive_exact_and_mode(self):
  with tempfile.TemporaryDirectory() as d:
   root=pathlib.Path(d);proof.fixture(root,create=True);p=root/'local.properties';self.assertEqual(stat.S_IMODE(p.stat().st_mode),0o600);proof.fixture(root)
   with self.assertRaises(ValueError):proof.fixture(root,create=True)
   p.write_bytes(proof.FIXTURE+b'extra=bad\n')
   with self.assertRaises(ValueError):proof.fixture(root)
 def test_no_real_endpoint_or_duplicate_fixture(self):
  entries=dict(row.split(b'=',1) for row in proof.FIXTURE.splitlines());self.assertEqual(len(entries),22);self.assertEqual(len(proof.FIXTURE.splitlines()),22)
  for key,val in entries.items():
   if val.startswith(b'https://'):self.assertIn(b'example.invalid',val)
  self.assertEqual(entries[b'NUVIO_ANDROID_DISTRIBUTION'],b'full');self.assertEqual(entries[b'NUVIO_IOS_DISTRIBUTION'],b'appstore')
 def test_workflow_and_guard_are_research_only(self):
  workflow=(ROOT/'.github/workflows/research-full-public-private-transition.yml').read_text();self.assertIn('research/full-public-private-transition-20270102',workflow);self.assertNotIn('pull_request:',workflow);self.assertNotIn('workflow_dispatch:',workflow);self.assertNotIn('actions/upload-artifact@',workflow);self.assertNotIn('actions/cache@',workflow);self.assertNotIn('setup-gradle@',workflow);self.assertNotIn('secrets.',workflow);self.assertIn('artifact-ids: 18459112803',workflow);self.assertIn('run-id: 53280846383',workflow);self.assertIn('ref: 6e227058585aada05353d37dfbed7bdd627c27e2',workflow)
  guard=(ROOT/'scripts/gradle/private-transition-proof.init.gradle').read_text();self.assertIn('gradle.startParameter.buildCacheEnabled',guard);self.assertIn('settings.buildCache.local { enabled = false; push = false }',guard);self.assertIn("state.skipMessage == 'UP-TO-DATE'",guard);self.assertIn("[':composeApp:compileAndroidMain']",guard)
if __name__=='__main__':unittest.main()
