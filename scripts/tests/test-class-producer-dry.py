import importlib.util,pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('classgraph',ROOT/'scripts/ci/class_producer_contract.py');d=importlib.util.module_from_spec(spec);spec.loader.exec_module(d)
class Dry(unittest.TestCase):
 def valid(self):
  tasks=sorted(set(d.REQUIRED)|{':androidApp:compileFullBenchmarkReleaseKotlin',':composeApp:bundleAndroidMainClassesToRuntimeJar'})
  ids=lambda xs:','.join(str(d.FULL.index(x)) for x in sorted(xs) if x!=d.TASK)
  return '\n'.join(['NUVIO_CLASS_DRY_STAGE='+x for x in d.STAGES[:3]]+['NUVIO_CLASS_DRY_DIRECT='+ids(d.DIRECT),'NUVIO_CLASS_DRY_STAGE=provider','NUVIO_CLASS_DRY_STAGE=policy','NUVIO_CLASS_DRY_ACTUAL='+ids(tasks),'NUVIO_CLASS_DRY_MISSING=','NUVIO_CLASS_DRY_EXTRA_KNOWN=','NUVIO_CLASS_DRY_STAGE=graph','NUVIO_CLASS_DRY_STAGE=compiler_inputs']+[x+' SKIPPED' for x in tasks])
 def test_valid(self):
  report=d.diagnostic(self.valid(),0);self.assertEqual(report['direct_provider_tasks'],d.DIRECT);self.assertFalse(report['actual_class_execution'])
 def test_exact_prior_filter(self):
  self.assertEqual(len(d.PUBLIC_COMPILE),24);self.assertEqual(len(d.DIRECT),4)
  self.assertTrue(d.TASK.split(':')[-1].startswith('assemble') and 'BenchmarkRelease' in d.TASK)
  for x in (':androidApp:minifyFullBenchmarkReleaseWithR8',':androidApp:buildRust',':androidApp:packageFullBenchmarkRelease',':androidApp:validateSigningFullBenchmarkRelease',':baselineProfile:assembleFullBenchmarkRelease',':androidApp:uploadSentryProguardMappingsFullBenchmarkRelease',':composeApp:testAndroidHostTest'):
   self.assertNotIn(x,d.ALLOWED)
 def test_missing_extra_or_actual_rejected(self):
  s=self.valid()
  for bad in (s.replace(d.TASK+' SKIPPED',''),s+'\n:androidApp:buildRust SKIPPED',s+'\n> Task :androidApp:compileFullBenchmarkReleaseKotlin',s+'\n> Task :unknown:run'):
   with self.assertRaises(ValueError):d.diagnostic(bad,0)
 def test_known_extra_and_unknown_hash_fixed(self):
  idx=d.FULL.index(':androidApp:buildRust');text='NUVIO_CLASS_DRY_STAGE=invocation\nNUVIO_CLASS_DRY_EXTRA_KNOWN='+str(idx)+'\nNUVIO_CLASS_DRY_EXTRA_UNKNOWN='+'a'*64+'\nNUVIO_CLASS_DRY_REJECT=graph_delta\nprivate path not emitted'
  x=d.diagnostic(text,1);self.assertEqual(x['extra_known'],[':androidApp:buildRust']);self.assertEqual(x['extra_unknown_hashes'],['a'*64]);self.assertNotIn('private',str(x))
 def test_bad_indices_codes_rejected(self):
  for x in ('NUVIO_CLASS_DRY_ACTUAL=999','NUVIO_CLASS_DRY_ACTUAL=1,1','NUVIO_CLASS_DRY_REJECT=/secret/path','NUVIO_CLASS_DRY_STAGE=graph'):
   with self.assertRaises(ValueError):d.diagnostic(x,1)
if __name__=='__main__':unittest.main()
