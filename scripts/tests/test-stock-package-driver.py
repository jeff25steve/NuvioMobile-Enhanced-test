import importlib.util,pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('driver',ROOT/'scripts/ci/private-stock-package.py');p=importlib.util.module_from_spec(spec);spec.loader.exec_module(p)
class Contract(unittest.TestCase):
 def test_scoped_sentry_marker(self):
  exact='> Task '+p.UPLOAD+'\n> skipping upload.\n> Task :androidApp:another\n'
  self.assertTrue(p.scoped_sentry_skip(exact))
  for text in (exact.replace('> skipping upload.','other'),exact+exact,'> Task '+p.UPLOAD+'\n> Task :androidApp:another\n> skipping upload.\n'):
   with self.assertRaises(ValueError):p.scoped_sentry_skip(text)
 def test_live_package_diagnostics_fixed_and_redacted(self):
  exact='\n'.join('NUVIO_PACKAGE_LIVE_STAGE='+x for x in p.LIVE_STAGES)+'\nNUVIO_PACKAGE_COMPILE={}\nNUVIO_PACKAGE_BACKEND=EXECUTED\nNUVIO_PACKAGE_R8=EXECUTED\nNUVIO_PACKAGE_CLOSURE=EXACT_ONE_BACKEND'
  valid=p.live_diagnostic(exact,None,0);self.assertEqual(valid['code'],'none');self.assertTrue(valid['compiler_marker']);self.assertTrue(valid['r8_marker'])
  self.assertEqual(p.live_diagnostic('',None,0)['code'],'marker_inconsistent')
  x=p.live_diagnostic('NUVIO_PACKAGE_LIVE_STAGE=invocation\nNUVIO_PACKAGE_LIVE_REJECT=arbitrary-private-value\nprivate raw path',None,1)
  self.assertEqual(x['code'],'marker_inconsistent');self.assertNotIn('private',str(x))
  x=p.live_diagnostic(p.MARKER+"\n  Value of input property 'compilerOptions' changed at /private/value",'compiler_invalidation',1)
  self.assertEqual(x['invalidation'],['compiler_options']);self.assertNotIn('private',str(x))
 def test_exact_dry_bracket_graph(self):
  for n in ('buildCMakeRelWithDebInfo','configureCMakeRelWithDebInfo'):
   self.assertIn(':androidApp:'+n+'[arm64-v8a]',p.contract.GRAPH);self.assertNotIn(':androidApp:'+n,p.contract.GRAPH)
 def test_no_outgoing_or_real_secret_and_exact_scope(self):
  workflow=(ROOT/'.github/workflows/research-stock-package-semantics.yml').read_text()
  for bad in ('actions/upload-artifact@','actions/cache@','secrets.','pull_request:','workflow_dispatch:'):self.assertNotIn(bad,workflow)
  self.assertIn('artifact-ids: 18461296317',workflow);self.assertIn('run-id: 53285344156',workflow)
  self.assertIn('ndk;28.2.13676358',workflow);self.assertIn('cmake;3.22.1',workflow)
  s=(ROOT/'scripts/ci/private-stock-package.py').read_text()
  self.assertIn('Independent cold history remains HOLD',s);self.assertIn('mapped.verify',s)
  self.assertIn('actual==prior[\'declared\']',s)
if __name__=='__main__':unittest.main()
