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
 def test_unknown_dry_task_line_and_actual_execution_rejected(self):
  for extra in ('\n:androidApp:unknown[other] SKIPPED','\n:another:build SKIPPED','\n> Task :unexpected:actual','\n> Task :buildSrc:compileKotlin FROM-CACHE'):
   with self.assertRaises(ValueError):d.diagnostic(self.valid()+extra,0,self.expected)
  self.assertEqual(d.diagnostic(self.valid()+'\n> Task :buildSrc:compileKotlin UP-TO-DATE',0,self.expected)['code'],'none')
  d.actual_task_ledger(['> Task :buildSrc:compileGroovy NO-SOURCE','> Task '+d.p.contract.BACKEND],backend=True)
  with self.assertRaises(ValueError):d.actual_task_ledger(['> Task '+d.p.contract.R8],backend=True)
 def test_unknown_and_duplicate_reject(self):
  for x in ('NUVIO_PACKAGE_DRY_REJECT=arbitrary-secret','NUVIO_PACKAGE_DRY_REJECT=graph_delta\nNUVIO_PACKAGE_DRY_REJECT=graph_delta','NUVIO_PACKAGE_DRY_MISSING=148'):
   with self.assertRaises(ValueError):d.diagnostic(x,1,self.expected)
 def test_fixed_category_before_guard(self):
  x=d.diagnostic('Could not resolve all dependencies for private path\ncargo-ndk: no such command secret',1,self.expected);self.assertEqual(x['categories'],['cargo_ndk_missing','dependency_resolution']);self.assertNotIn('secret',str(x))
 def test_partial_provider_schema_and_fixed_task_indices(self):
  import json
  keys=('roots','archive_roots','directory_roots','entries','backend_hits','exact_hits','mismatch_hits','direct_source_roots','other_exact_hits')
  counts={k:0 for k in keys};counts.update(roots=4,archive_roots=1,backend_hits=1,exact_hits=1,direct_source_roots=1)
  report={'status':'HOLD','counts':counts,'categories':{'root_missing':3}}
  text='NUVIO_PACKAGE_DRY_PROVIDER_DEPS=1,2\nPACKAGE_CLOSURE_DIAGNOSTIC '+json.dumps(report)
  x=d.provider_diagnostic(text,self.expected,True);self.assertEqual(x['dependency_tasks'],self.expected[1:3]);self.assertFalse(x['complete_runtime_closure']);self.assertEqual(x['named_entry_probe']['categories'],{'root_missing':3})
  for bad in (text.replace('root_missing','/secret/path'),text.replace('1,2','1,1'),text.replace('1,2','148'),text.replace('HOLD','PASS'),text.replace('exact_hits": 1','exact_hits": 2')):
   with self.assertRaises((ValueError,TypeError)):d.provider_diagnostic(bad,self.expected,True)
 def test_no_provider_complete_claim_on_partial_failure(self):
  self.assertEqual(d.provider_diagnostic('',self.expected,False),{'dependency_tasks':[],'named_entry_probe':None,'complete_runtime_closure':False})
  with self.assertRaises(ValueError):d.provider_diagnostic('',self.expected,True)
 def test_future_live_invalidation(self):
  x=d.invalidation_summary([d.MARKER,"  Value of input property 'incrementalCompilationEnabled$kotlin_gradle_plugin_common' changed for secret"]);self.assertEqual(x,('incremental_state',))
if __name__=='__main__':unittest.main()
