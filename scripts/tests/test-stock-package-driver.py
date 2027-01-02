import importlib.util,pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('driver',ROOT/'scripts/ci/private-stock-package.py');p=importlib.util.module_from_spec(spec);spec.loader.exec_module(p)
class Contract(unittest.TestCase):
 def test_scoped_sentry_marker(self):
  exact='> Task '+p.UPLOAD+'\n> skipping upload.\n> Task :androidApp:another\n'
  self.assertTrue(p.scoped_sentry_skip(exact))
  for text in (exact.replace('> skipping upload.','other'),exact+exact,'> Task '+p.UPLOAD+'\n> Task :androidApp:another\n> skipping upload.\n'):
   with self.assertRaises(ValueError):p.scoped_sentry_skip(text)
 def test_no_outgoing_or_real_secret_and_exact_scope(self):
  workflow=(ROOT/'.github/workflows/research-stock-package-semantics.yml').read_text()
  for bad in ('actions/upload-artifact@','actions/cache@','secrets.','pull_request:','workflow_dispatch:'):self.assertNotIn(bad,workflow)
  self.assertNotIn('actions/download-artifact@',workflow);self.assertIn('package-dry-media-lock.json',workflow)
  self.assertIn('ndk;28.2.13676358',workflow);self.assertIn('cmake;3.22.1',workflow)
  s=(ROOT/'scripts/ci/private-stock-package.py').read_text()
  self.assertIn('Independent cold history remains HOLD',s);self.assertIn('mapped.verify',s)
  self.assertIn('actual==prior[\'declared\']',s)
if __name__=='__main__':unittest.main()
