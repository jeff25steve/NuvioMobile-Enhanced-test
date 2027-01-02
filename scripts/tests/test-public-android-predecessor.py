#!/usr/bin/env python3
"""Pure research-capsule contract tests; no compiler, network or credentials."""
import datetime,hashlib,json,sys,tempfile,unittest,zipfile
from pathlib import Path
sys.dont_write_bytecode=True
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'ci/android-predecessor'))
import android_predecessor as h
import download as d
import source_admission as s

class Source(unittest.TestCase):
 def test_exact_capsule_delta(self):
  old={'existing.kt':('100644','1'*40)};new={**old,**{p:('100644','2'*40) for p in s.PATHS}};s.check_delta(old,new)
  for bad in ({**new,'extra.kt':('100644','3'*40)},{**new,'existing.kt':('100644','4'*40)},{**new,next(iter(s.PATHS)):('120000','2'*40)}):
   with self.assertRaises(ValueError):s.check_delta(old,bad)
  with self.assertRaises(ValueError):s.check_delta({**old,next(iter(s.PATHS)):('100644','2'*40)},new)
 def test_exact_edit_status(self):
  h.check_status(b'',False);h.check_status(b' M '+h.EDIT.encode()+b'\0',True)
  for wrong in (b'',b'M  '+h.EDIT.encode()+b'\0',b' M '+h.EDIT.encode()+b'\0?? extra\0'):
   with self.assertRaises(ValueError):h.check_status(wrong,True)
  with self.assertRaises(ValueError):h.patch_bytes(h.OLD)
 def test_exact_donor_lock(self):
  p=Path(d.__file__).parent/'donor-lock.json';self.assertEqual(json.loads(p.read_text()),h.PUBLISHED_DONOR);self.assertEqual(h.DONOR_BYTES,49027568);self.assertEqual(h.EVENT,'b88722c77662ab698087f796814165048d3a25d5')

class Donor(unittest.TestCase):
 def setUp(self):
  self.run={'id':int(h.RUN),'run_attempt':1,'workflow_id':d.WORKFLOW,'head_sha':h.EVENT,'head_branch':d.DONOR_REF,'event':'push','status':'completed','conclusion':'success','repository':{'id':d.REPOSITORY_ID},'head_repository':{'id':d.REPOSITORY_ID}}
  self.art={'id':h.PUBLISHED_DONOR['artifactId'],'name':d.NAME,'size_in_bytes':h.DONOR_BYTES,'digest':'sha256:'+h.PUBLISHED_DONOR['artifactSha256'],'expired':False,'expires_at':d.EXPIRY,'workflow_run':{'id':int(h.RUN),'head_sha':h.EVENT,'head_branch':d.DONOR_REF,'repository_id':d.REPOSITORY_ID,'head_repository_id':d.REPOSITORY_ID}}
  self.now=datetime.datetime.fromisoformat(d.EXPIRY.replace('Z','+00:00'))-datetime.timedelta(hours=2)
 def test_exact_run_artifact_and_expiry(self):
  d.validate_metadata(self.run,self.art,self.now)
  for change in ({'head_sha':'0'*40},{'run_attempt':2},{'conclusion':'failure'},{'head_branch':'main-build-testing'},{'workflow_id':1}):
   with self.assertRaises(ValueError):d.validate_metadata({**self.run,**change},self.art,self.now)
  for change in ({'expired':True},{'digest':'sha256:'+'0'*64},{'name':'other'},{'size_in_bytes':1},{'workflow_run':{}}):
   with self.assertRaises(ValueError):d.validate_metadata(self.run,{**self.art,**change},self.now)
  with self.assertRaises(ValueError):d.validate_metadata(self.run,self.art,self.now+datetime.timedelta(hours=1,minutes=30))
 def test_storage_redirect_scope(self):
  good='https://safe.blob.core.windows.net/path?signature=x';self.assertEqual(d.storage_url(good),good)
  for u in ('http://safe.blob.core.windows.net/p','https://evil.example/p','https://blob.core.windows.net/p','https://safe.blob.core.windows.net:123/p','https://user@safe.blob.core.windows.net/p','https://safe.blob.core.windows.net/p#fragment'):
   with self.assertRaises(ValueError):d.storage_url(u)
 def test_outer_archive_allowlist(self):
  blob=b'public synthetic';expected={'media/a.txt':hashlib.sha256(blob).hexdigest()}
  with tempfile.TemporaryDirectory() as t:
   r=Path(t);raw=r/'good.zip'
   with zipfile.ZipFile(raw,'w') as z:z.writestr('media/a.txt',blob)
   d.extract(raw,r/'out',expected);self.assertEqual((r/'out/media/a.txt').read_bytes(),blob)
   for j,name,mode,data in ((1,'../escape',0,blob),(2,'media/a.txt',0o120777,blob),(3,'media/a.txt',0,b'wrong')):
    raw=r/f'bad{j}.zip';row=zipfile.ZipInfo(name);row.external_attr=mode<<16
    with zipfile.ZipFile(raw,'w') as z:z.writestr(row,data)
    with self.assertRaises(ValueError):d.extract(raw,r/f'badout{j}',expected)

class Reports(unittest.TestCase):
 def fixture(self,kind):
  root=Path('/public/source');edit=h.EDIT.removeprefix('composeApp/')
  opts='SourcesChanges$Known' if kind=='incremental' else 'SourcesChanges$Unknown'
  cp='NoChanges' if kind=='incremental' else 'NotAvailableDueToMissingClasspathSnapshot'
  body=f"Task '{h.TASK}' finished in 1.234 s\n  Options for KOTLIN DAEMON: IncrementalCompilationOptions(compilerMode=INCREMENTAL_COMPILER, targetPlatform=JVM, generateCompilerRefIndex=false, sourceChanges=org.jetbrains.kotlin.buildtools.api.{opts}, classpathChanges={cp}, enableUnsafeIncrementalCompilationForMultiplatform=false)\n"
  if kind=='incremental':body+=f'  Source changes: Known(modified=[{root/h.EDIT}], removed=[], forDependencies=false)\n  Classpath changes info passed from Gradle task: NoChanges\n  Compile iteration:\n    {edit} <- was modified since last time\n  Incremental compilation completed\n'
  else:body+='  Non-incremental compilation will be performed: Unknown inputs changes\n  REBUILD_REASON: Unknown inputs changes\n'
  body+='  Finished executing kotlin compiler using DAEMON strategy\n  Kotlin compiler args: -classpath /public/a.jar -Xplugin=/public/p.jar\n  Number of lines analyzed: '+('4' if kind=='incremental' else '72')+'\n'
  return root,body
 def test_incremental_and_cold(self):
  root,x=self.fixture('incremental');_,y=self.fixture('cold');self.assertEqual(h.report_evidence(x,root,'incremental')['lines'],4);self.assertEqual(h.report_evidence(y,root,'cold')['lines'],72)
 def gradle_fixture(self,root,other=False):
  rows=[f"Task '{h.TASK}' is not up-to-date because:",f"  Input property 'multiplatformStructure.fragments.$0.sources' file {root/h.EDIT} has changed.",f"  Input property 'sources' file {root/h.EDIT} has changed."]
  if other:rows.append("  Input property 'unexpected' file /public/other.kt has changed.")
  return '\n'.join(rows)+'\n> Task :after\n'
 def test_leaf_diagnostic_exact_workload_and_input_scope(self):
  root,x=self.fixture('incremental');g=self.gradle_fixture(root);v=h.diagnostic_evidence(x,g,root)
  self.assertEqual(v['status'],'INCREMENTAL_EVIDENCE');self.assertEqual(v['analyzedLines'],4);self.assertEqual(v['actualGradleExpectedChangedSourceProperties'],2);self.assertEqual(v['actualGradleOtherChangedInputs'],0)
  self.assertEqual(h.diagnostic_evidence(x,self.gradle_fixture(root,True),root)['status'],'INCONCLUSIVE_REPORT')
  # Pinned BuildReportICReporter allows a path without the optional dirty reason.
  self.assertEqual(h.iteration_sources(['  Compile iteration:','    src/androidMain/kotlin/Leaf.kt','    src/androidMain/kotlin/Second.kt <- reason','  done']),['src/androidMain/kotlin/Leaf.kt','src/androidMain/kotlin/Second.kt'])
 def test_fixed_fallback_categories_and_no_raw_strings(self):
  root,x=self.fixture('incremental');g=self.gradle_fixture(root)
  for reason,expected in [('Incremental compilation might be incorrect (KT-62686)','KT_62686_NONLEAF_DIRTY_SET'),('unrecognized public report reason with arbitrary path','OTHER_REBUILD_REASON')]:
   bad=x.replace('Incremental compilation completed','Non-incremental compilation will be performed: '+reason+'\n  REBUILD_REASON: '+reason)
   v=h.diagnostic_evidence(bad,g,root);self.assertEqual(v['status'],'FULL_FALLBACK');self.assertEqual(v['rebuildCategories'],[expected]);self.assertNotIn(reason,json.dumps(v))
  self.assertEqual(h.diagnostic_evidence(x.replace('  Incremental compilation completed\n',''),g,root)['status'],'INCONCLUSIVE_REPORT')
 def test_reject_unsafe_other_source_and_fallback(self):
  root,x=self.fixture('incremental')
  for bad in (x.replace('false)','true)'),x.replace('modified=[','modified=[/other.kt, '),x.replace('classpathChanges=NoChanges','classpathChanges=Changed'),x.replace('Incremental compilation completed','Non-incremental compilation will be performed'),x+x):
   with self.assertRaises(ValueError):h.report_evidence(bad,root,'incremental')

if __name__=='__main__':unittest.main()
