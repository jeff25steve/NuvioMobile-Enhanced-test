import pathlib,tempfile,unittest,zipfile,os,importlib.util
import closure_diagnostic as d
spec=importlib.util.spec_from_file_location('legacy',pathlib.Path(__file__).resolve().parents[2]/'scripts/ci/package_contract.py');legacy=importlib.util.module_from_spec(spec);spec.loader.exec_module(legacy)
class Test(unittest.TestCase):
 def setUp(self):self.tmp=tempfile.TemporaryDirectory();self.root=pathlib.Path(self.tmp.name);self.base=self.jar('backend.jar',[(d.CLASS,b'\xca\xfe\xba\xbeABCD')]);self.other=self.jar('other.jar',[('a.class',b'other')])
 def tearDown(self):self.tmp.cleanup()
 def jar(self,name,rows):
  p=self.root/name
  with zipfile.ZipFile(p,'w') as z:
   for n,b in rows:z.writestr(n,b)
  return str(p)
 def reject(self,roots,category):
  try:legacy.program_closure(roots,self.base)
  except Exception:pass
  else:self.fail('old strict closure should have rejected')
  x=d.audit(roots,self.base);self.assertEqual(x['status'],'HOLD');self.assertIn(category,x['categories']);self.assertNotIn(str(self.root),str(x));return x
 def test_exact_and_transformed_same_bytes(self):
  self.assertTrue(legacy.program_closure([self.base,self.other],self.base));x=d.audit([self.base,self.other],self.base);self.assertEqual(x['status'],'PASS');self.assertEqual(x['counts']['direct_source_roots'],1)
  copy=self.jar('transformed.jar',[(d.CLASS,b'\xca\xfe\xba\xbeABCD'),('other.class',b'a')]);self.assertTrue(legacy.program_closure([copy,self.other],self.base));x=d.audit([copy,self.other],self.base);self.assertEqual(x['status'],'PASS');self.assertEqual(x['counts']['other_exact_hits'],1)
 def test_empty_zip_still_holds(self):self.reject([self.base,self.jar('empty.zip',[])],'archive_empty')
 def test_missing_still_holds(self):self.reject([self.base,str(self.root/'missing')],'root_missing')
 def test_symlink_hardlink_still_hold(self):
  s=self.root/'link.jar';s.symlink_to(self.other);self.reject([self.base,str(s)],'root_noncanonical')
  h=self.root/'hard.jar';os.link(self.other,h);self.reject([self.base,str(h)],'root_hardlink')
 def test_wrong_bytes_and_duplicate_still_hold(self):
  wrong=self.jar('wrong.jar',[(d.CLASS,b'\xca\xfe\xba\xbeWXYZ')]);self.reject([wrong,self.other],'backend_mismatch')
  copy=self.jar('copy.jar',[(d.CLASS,b'\xca\xfe\xba\xbeABCD')]);self.reject([self.base,copy],'backend_count')
 def test_bad_zip_and_no_backend_hold(self):
  p=self.root/'notzip.jar';p.write_bytes(b'badzip');self.reject([self.base,str(p)],'archive_bad');self.reject([self.other],'backend_count')
 def test_directory_exact(self):
  p=self.root/'classes'/d.CLASS;p.parent.mkdir(parents=True);p.write_bytes(b'\xca\xfe\xba\xbeABCD');roots=[str(self.root/'classes'),self.other];self.assertTrue(legacy.program_closure(roots,self.base));self.assertEqual(d.audit(roots,self.base)['status'],'PASS')
if __name__=='__main__':unittest.main()
