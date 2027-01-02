#!/usr/bin/env python3
"""Pure research pilot contract; actual compiler/hosted proof remains separate."""
import contextlib,copy,datetime,hashlib,importlib.util,io,json,pathlib,sys,tempfile,unittest,zipfile
from types import SimpleNamespace
from unittest.mock import patch
ROOT=pathlib.Path(__file__).resolve().parents[2]; CI=ROOT/'scripts/ci';sys.path.insert(0,str(CI))
def load(name,file):
 spec=importlib.util.spec_from_file_location(name,CI/file);module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module
archive=load('opaque_archive','public-gradle-cache-archive.py');driver=load('public_driver','full-public-compiler-cache.py');source=load('source_admission','public-full-source-admission.py')
from media_admission import validate_metadata,validate_archive,materialize_public
from download_public_media import validate_storage_url
class Contract(unittest.TestCase):
 def test_research_scope(self):
  workflow=(ROOT/'.github/workflows/research-full-public-stock-cache.yml').read_text();self.assertIn('branches:\n      - research/full-public-stock-cache-20270102',workflow);self.assertNotIn('workflow_dispatch',workflow);self.assertNotIn('pull_request:',workflow);self.assertNotIn('actions/cache',workflow);self.assertNotIn('setup-gradle@',workflow);self.assertNotIn('secrets.',workflow);self.assertIn('actions: read',workflow);self.assertIn('PUBLIC_ARTIFACT_READ_TOKEN: ${{ github.token }}',workflow);self.assertEqual(workflow.count('uses: actions/upload-artifact@'),1);self.assertIn('artifact-ids: ${{ needs.producer.outputs.artifact_id }}',workflow);self.assertIn('digest-mismatch: error',workflow);self.assertEqual(driver.REF,'refs/heads/research/full-public-stock-cache-20270102');self.assertIn('--no-configuration-cache',driver.FLAGS);self.assertIn('-Pnuvio.runtimeConfig.phase=producer',driver.FLAGS);self.assertEqual(driver.TASK,':composeApp:compileAndroidMain')
 def test_proof_context_exact(self):
  ctx={'run':'1','attempt':'1','tree':'a'*40};base=dict(context=ctx,toolchain={},key='a'*32,payload={k:{} for k in ('graph','destination','declared','classes','stubs')},cacheReceiptSha256='b'*64,timingMs={'gradle':10,'pack':1});self.assertIs(driver.validate_proof_document(base,ctx),base)
  for change in ({'context':ctx|{'attempt':'2'}},{'key':'a'*31},{'cacheReceiptSha256':'b'*63},{'timingMs':{'gradle':-1,'pack':1}},{'payload':{}}):
   with self.subTest(change=change),self.assertRaises(ValueError):driver.validate_proof_document(base|change,ctx)
 def test_producer_refuses_extra_transport_before_ready(self):
  # Drive the actual producer's completion flow with fake compiler outputs.
  # The real exact transport verifier must run BEFORE ready/proof outputs.
  for extra in (False,True):
   with self.subTest(extra=extra),tempfile.TemporaryDirectory() as d:
    p=pathlib.Path(d);scratch=p/'scratch';transport=scratch/'transport';transport.mkdir(parents=True)
    media=transport/'media/ui.aar';media.parent.mkdir();media.write_bytes(b'public')
    ctx={'run':'1','attempt':'1','tree':'a'*40}
    payload={k:{} for k in ('graph','destination','declared','classes','stubs')}
    outputs=[]
    def pack(root,mode,location,receipt_sha=None):
     cache=transport/'cache.zip';cache.write_bytes(b'opaque')
     receipt=transport/'cache.json';receipt.write_bytes(b'fixture receipt')
     if extra:(transport/'unexpected-private-sibling').write_bytes(b'not for publication')
     return hashlib.sha256(receipt.read_bytes()).hexdigest()
    args=SimpleNamespace(tree=ctx['tree'],scratch=scratch,mode='producer',proof_sha=None)
    with patch.object(driver,'context',return_value=(p,ctx)),patch.object(driver,'scratch_path',return_value=scratch),patch.object(driver,'verify_media'),patch.object(driver,'media_paths',return_value={'media/ui.aar':'a'*64}),patch.object(driver,'tool_environment',return_value=({},{})),patch.object(driver,'run_gradle',return_value=(p/'log',10)),patch.object(driver,'audit',return_value=('a'*32,payload)),patch.object(driver,'archive',side_effect=pack),patch.object(driver,'output',side_effect=lambda key,value:outputs.append((key,value))):
     if extra:
      with self.assertRaisesRegex(ValueError,'Unexpected or absent transport entry'):driver.compile_public(args)
      self.assertEqual(outputs,[])
     else:
      driver.compile_public(args)
      self.assertEqual([x[0] for x in outputs],['proof_sha','ready'])
      self.assertEqual(outputs[-1],('ready','true'))
 def test_opaque_cache_roundtrip_and_tamper(self):
  with tempfile.TemporaryDirectory() as d:
   p=pathlib.Path(d);c=p/'cache';c.mkdir();(c/'nested').mkdir();(c/'nested/entry').write_bytes(b'public fixture');(c/'root-entry').write_bytes(b'opaque');a=p/'cache.zip';r=p/'receipt.json';with_capture=io.StringIO()
   with contextlib.redirect_stdout(with_capture):archive.pack(c,a,r)
   h=hashlib.sha256(r.read_bytes()).hexdigest();self.assertEqual(with_capture.getvalue().strip(),h)
   with contextlib.redirect_stdout(io.StringIO()):archive.restore(a,r,p/'restore',h)
   self.assertEqual((p/'restore/nested/entry').read_bytes(),b'public fixture')
   with self.assertRaises(ValueError):archive.restore(a,r,p/'wrong-receipt','0'*64)
   a.write_bytes(a.read_bytes()+b'x')
   with self.assertRaises(ValueError):archive.restore(a,r,p/'tampered',h)
   self.assertFalse((p/'tampered').exists())
 def test_artifact_wrong_revision_or_inventory(self):
  lock={'run':10,'attempt':1,'head':'a'*40,'repository_id':20,'workflow_id':30,'artifacts':{'ui':{'id':40,'name':'ui','bytes':1,'sha256':'b'*64,'expires_at':'2030-01-03T00:00:00Z'}}};run={'id':10,'run_attempt':1,'head_sha':'a'*40,'head_branch':'main-build-testing','event':'push','status':'completed','conclusion':'success','workflow_id':30,'repository':{'id':20},'head_repository':{'id':20}};meta={'id':40,'name':'ui','size_in_bytes':1,'digest':'sha256:'+'b'*64,'expired':False,'expires_at':'2030-01-03T00:00:00Z','workflow_run':{'id':10,'head_sha':'a'*40,'head_branch':'main-build-testing','repository_id':20,'head_repository_id':20}}
  now=datetime.datetime(2030,1,1,tzinfo=datetime.timezone.utc)
  validate_metadata(lock,run,meta,'ui',now)
  with self.assertRaises(ValueError):validate_metadata(lock,run|{'run_attempt':2},meta,'ui',now)
  with self.assertRaises(ValueError):validate_metadata(lock,run,meta|{'name':'signing-key'},'ui',now)
  with self.assertRaises(ValueError):validate_metadata(lock,run,meta|{'expires_at':'2030-01-04T00:00:00Z'},'ui',now)
  with self.assertRaises(ValueError):validate_metadata(lock,run,meta,'ui',datetime.datetime(2030,1,2,23,16,tzinfo=datetime.timezone.utc))
  with self.assertRaises(ValueError):validate_metadata(lock,run,meta|{'expired':True},'ui',now)
  with tempfile.TemporaryDirectory() as d:
   p=pathlib.Path(d)/'archive.zip';payload=b'public fixture';name='resource.aar';h=hashlib.sha256(payload).hexdigest()
   with zipfile.ZipFile(p,'w') as z:z.writestr(name,payload)
   a={'bytes':p.stat().st_size,'sha256':hashlib.sha256(p.read_bytes()).hexdigest()};self.assertEqual(validate_archive(p,a,{name:h}),{name:payload})
   with self.assertRaises(ValueError):validate_archive(p,a,{'../resource.aar':h})
   with self.assertRaises(ValueError):validate_archive(p,a,{name:'0'*64})
 def test_exact_source_only_overlay_and_research_inventory(self):
  def gitblob(data):return hashlib.sha1(f'blob {len(data)}\0'.encode()+data).hexdigest()
  parent={'base.txt':('100644',gitblob(b'base'))};head=dict(parent);rows=[];blobs={}
  for i in range(26):
   path=f'file-{i}.kt';data=f'exact {i}'.encode();oid=gitblob(data);blobs[oid]=data;post=['100644',oid];head[path]=tuple(post)
   rows.append(dict(path=path,pre=None,post=post,sha256=hashlib.sha256(data).hexdigest(),bytes=len(data)))
  lock=dict(source_overlay=rows,expected_base_tree=source.tree_hash(parent),expected_source_only_tree=source.tree_hash(head))
  for path in source.PILOT_PATHS:head[path]=('100644',gitblob(b'research'))
  self.assertEqual(source.validate_overlay(parent,head,lock,blobs.__getitem__),lock['expected_source_only_tree'])
  for changed in (head|{'unexpected.txt':('100644',gitblob(b'other'))}, {k:v for k,v in head.items() if k!='file-1.kt'}, head|{'file-0.kt':('100644','a'*40)}, {k:v for k,v in head.items() if k not in source.PILOT_PATHS}):
   with self.assertRaises(ValueError):source.validate_overlay(parent,changed,lock,blobs.__getitem__)
  with self.assertRaises(ValueError):source.validate_overlay(parent,head,lock|{'expected_base_tree':'a'*40},blobs.__getitem__)
  with self.assertRaises(ValueError):source.validate_overlay(parent,head,lock,lambda _:b'bad')
 def test_stock_flags_and_actual_input_guard(self):
  self.assertEqual(driver.FLAGS.count('--build-cache'),1)
  self.assertIn('--no-configuration-cache',driver.FLAGS);self.assertIn('--no-daemon',driver.FLAGS)
  self.assertFalse(any('kotlin.incremental' in x or 'compiler.execution.strategy' in x or 'generateCompilerRefIndex' in x or x=='--configure-on-demand' for x in driver.FLAGS))
  guard=(ROOT/'scripts/gradle/full-public-compiler-cache.init.gradle').read_text()
  self.assertIn("['incrementalCompilationEnabled$kotlin_gradle_plugin_common'] != Boolean.TRUE",guard)
  self.assertIn("['generateCompilerRefIndex$kotlin_gradle_plugin_common'] != Boolean.FALSE",guard)
 def test_exact_public_media_predecessor_delta(self):
  path='composeApp/src/commonMain/kotlin/com/nuvio/app/features/audiosync/SubtitleAudioAligner.kt'
  media={path:('100644','a'*40),'media.lock':('100644','b'*40)}
  parent=media|{path:('100644','c'*40)}
  lock={'media_source_tree':source.tree_hash(media),'media_source_exact_delta':{'path':path,'pre':['100644','a'*40],'post':['100644','c'*40]}}
  source.validate_media_predecessor(parent,media,lock)
  for changed in (parent|{'media.lock':('100644','d'*40)},parent|{'new.txt':('100644','e'*40)},media):
   with self.assertRaises(ValueError):source.validate_media_predecessor(changed,media,lock)
  with self.assertRaises(ValueError):source.validate_media_predecessor(parent,media,lock|{'media_source_tree':'f'*40})
 def test_redirect_is_public_https(self):
  self.assertEqual(validate_storage_url('https://x.blob.core.windows.net/x'),'https://x.blob.core.windows.net/x')
  for value in ('http://x.blob.core.windows.net/x','https://x.blob.core.windows.net.evil/x','https://user:pass@x.blob.core.windows.net/x','https://localhost/x'):
   with self.subTest(value=value),self.assertRaises(ValueError):validate_storage_url(value)
if __name__=='__main__':unittest.main()
