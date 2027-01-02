import importlib.util, pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('dry',ROOT/'scripts/ci/private-stock-package-dry.py');d=importlib.util.module_from_spec(spec);spec.loader.exec_module(d)
class Diagnostic(unittest.TestCase):
 def setUp(self):self.expected=d.p.contract.GRAPH
 def valid(self):return '\n'.join(['NUVIO_PACKAGE_DRY_STAGE=invocation','NUVIO_PACKAGE_DRY_STAGE=settings','NUVIO_PACKAGE_DRY_GRAPH=148,0,0','NUVIO_PACKAGE_DRY_STAGE=compiler','NUVIO_PACKAGE_DRY_STAGE=sentry','NUVIO_PACKAGE_DRY_ADMITTED=148',*(p+' SKIPPED' for p in self.expected),'BUILD SUCCESSFUL in 9s'])
 def test_valid(self):self.assertEqual(d.diagnostic(self.valid(),0,self.expected)['code'],'none')
 def test_exact_native_bracket_ids(self):
  for n in ('buildCMakeRelWithDebInfo','configureCMakeRelWithDebInfo'):
   full=':androidApp:'+n+'[arm64-v8a]';self.assertIn(full,self.expected);self.assertNotIn(':androidApp:'+n,self.expected)
   for bad in (full.replace('arm64-v8a','x86'),full.replace('[arm64-v8a]','')):
    with self.assertRaises(ValueError):d.diagnostic(self.valid().replace(full+' SKIPPED',bad+' SKIPPED'),0,self.expected)
 def test_invalid_zero_exit(self):
  for x in (self.valid().replace('NUVIO_PACKAGE_DRY_ADMITTED=148',''),self.valid().replace(self.expected[0]+' SKIPPED',self.expected[0]+' SUCCESS'),self.valid()+'\n> Task '+self.expected[0]):
   with self.assertRaises(ValueError):d.diagnostic(x,0,self.expected)
 def test_graph_delta_and_redaction(self):
  text='NUVIO_PACKAGE_DRY_STAGE=invocation\nNUVIO_PACKAGE_DRY_STAGE=settings\nNUVIO_PACKAGE_DRY_GRAPH=148,1,1\nNUVIO_PACKAGE_DRY_MISSING=2\nNUVIO_PACKAGE_DRY_EXTRA='+'a'*64+'\nNUVIO_PACKAGE_DRY_REJECT=graph_delta\nprivate path /secret/abc'
  x=d.diagnostic(text,1,self.expected);self.assertEqual(x['missing'],[self.expected[2]]);self.assertEqual(x['extra_hashes'],['a'*64]);self.assertNotIn('secret',str(x))
 def test_unknown_and_duplicate_reject(self):
  for x in ('NUVIO_PACKAGE_DRY_REJECT=arbitrary-secret','NUVIO_PACKAGE_DRY_REJECT=graph_delta\nNUVIO_PACKAGE_DRY_REJECT=graph_delta','NUVIO_PACKAGE_DRY_MISSING=148'):
   with self.assertRaises(ValueError):d.diagnostic(x,1,self.expected)
 def test_fixed_category_before_guard(self):
  x=d.diagnostic('Could not resolve all dependencies for private path\ncargo-ndk: no such command secret',1,self.expected);self.assertEqual(x['categories'],['cargo_ndk_missing','dependency_resolution']);self.assertNotIn('secret',str(x))
 def test_future_live_invalidation(self):
  x=d.invalidation_summary([d.MARKER,"  Value of input property 'incrementalCompilationEnabled$kotlin_gradle_plugin_common' changed for secret"]);self.assertEqual(x,('incremental_state',))
if __name__=='__main__':unittest.main()
