#!/usr/bin/env python3
"""One-way public replay -> synthetic private no-cache compiler research.
No private cache admission or publication, no source-guard change.
"""
import argparse, hashlib, importlib.util, json, os, pathlib, re, shutil, signal, stat, subprocess, sys, time
sys.dont_write_bytecode=True
P=pathlib.Path
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/full-stock-cold-history-20270102'
DONOR='b88722c77662ab698087f796814165048d3a25d5'
TREE='0cccd3539c8329dbc1e0900dd611fc39f14f5c3b'
PARENT='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
ARTIFACT=18461296317
RUN='53285344156'
KEY='cf20cfd764f7acb167c051eed4387606'
PROOF='b0db918a6cdb2a1625a7a97f9f1aa1a30bf36dddc039c0fbd8d98534b28be1ce'
CACHE_RECEIPT='3bb109d929bfdf4e8c6404b21f33e6717d12ebe0583c93877b8e31f448dd3b0b'
DRIVER_SHA='5b0cb59aa5af1edb6e6de6c2c44bdb604fddfbc25ace012466b809b8f9a56a0c'
from cold_history_contract import verify_cold_history, CACHE_ROOT, LAST_BUILD
from stage_b_contract import STOCK_PRIVATE_FLAGS, create_fixture, verify_fixture, advance_fixture

def check(ok,msg):
 if not ok: raise ValueError(msg)

def load_driver(root):
 path=root/'scripts/ci/full-public-compiler-cache.py'
 check(hashlib.sha256(path.read_bytes()).hexdigest()==DRIVER_SHA,'Wrong donor driver')
 check(hashlib.sha256((path.parent/'stock_invalidation.py').read_bytes()).hexdigest()=='02fa0ffcd094e18fbd5db4ae82fdda26085c21bf7cea84390faa292bc3462f95','Wrong donor classifier')
 check(hashlib.sha256((root/'scripts/gradle/full-public-compiler-cache.init.gradle').read_bytes()).hexdigest()=='da489c6ed8976889d431ff76f0fd690e5a58324c38643a3a3e69016dc5d88a55','Wrong donor guard')
 sys.path.insert(0,str(path.parent))
 spec=importlib.util.spec_from_file_location('public_donor',path);module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module

def admit_source(root,d):
 check(os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')==REF and os.environ.get('GITHUB_EVENT_NAME')=='push','Wrong isolated research event')
 check(d.git(root,'rev-parse','HEAD')==DONOR and d.git(root,'rev-parse','HEAD^{tree}')==TREE and not d.git(root,'status','--porcelain'),'Wrong exact donor checkout')
 check(not os.path.lexists(root/'local.properties'),'Unexpected runtime fixture before public admission')
 return dict(schema=1,event=DONOR,tree=TREE,run=RUN,attempt='1',task=d.TASK,phase='producer',distribution='full',ios='appstore',flags=d.FLAGS)

def aligned_private_flags(public):
 check(public.count('--build-cache')==1 and public.count('-Pnuvio.runtimeConfig.phase=producer')==1,'Wrong stock producer flags')
 private=['--no-build-cache' if x=='--build-cache' else '-Pnuvio.runtimeConfig.phase=private' if x=='-Pnuvio.runtimeConfig.phase=producer' else x for x in public]
 check(len(private)==len(STOCK_PRIVATE_FLAGS) and set(private)==set(STOCK_PRIVATE_FLAGS),'Stock private flags drift')
 return private

def run_private(root,scratch,env,d,graph,guard):
 argv=[str(root/'gradlew'),*aligned_private_flags(d.FLAGS),'--project-cache-dir',str(scratch/'project'),'-I',str(guard),'-Dnuvio.transition.mode=cold',f'-Dnuvio.transition.root={root}',f'-Dnuvio.transition.graph={json.dumps(graph,separators=(",",":"))}',d.TASK]
 log=scratch/'private-cold.log';started=time.monotonic();wall_start=time.time_ns()//1000000
 with log.open('x') as out:
  child=subprocess.Popen(argv,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
  def cancel(_signum,_frame):raise KeyboardInterrupt('Cancelled synthetic private cold proof')
  signal.signal(signal.SIGTERM,cancel);signal.signal(signal.SIGINT,cancel)
  try:
   while child.poll() is None:
    check(log.stat().st_size<=d.MAX_LOG and time.monotonic()-started<=900,'Private cold proof bound exceeded')
    time.sleep(1)
  finally:
   if child.poll() is None:
    os.killpg(child.pid,signal.SIGTERM)
    try:child.wait(15)
    except subprocess.TimeoutExpired:os.killpg(child.pid,signal.SIGKILL);child.wait()
 check(child.returncode==0,'Synthetic private cold compile failed; raw private log not exported')
 return log,round((time.monotonic()-started)*1000),wall_start,time.time_ns()//1000000

def private_payload(root,log,d,prior,wall_start,wall_end):
 verify_fixture(root,'a');check(not d.git(root,'status','--porcelain'),'Synthetic private source changed')
 for module in ('composeApp','androidApp'):
  for family in ('app-version-abi','runtime-config-abi-v1'):
   for wrong in ('host','package','ios-kotlin'):
    check(not os.path.lexists(root/module/'build/generated'/family/wrong),'Unexpected private backend output')
 text=d.regular(log,d.MAX_LOG).read_text(encoding='utf-8');check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Private compiler did not succeed')
 graph=d.marker(text,'NUVIO_STAGE_B_PRIVATE_GRAPH=');result=d.marker(text,'NUVIO_STAGE_B_PRIVATE_COMPILE=');expected='SUCCESS'
 check(result['mode']=='cold' and result['outcome']==expected and graph==prior['graph'],'Wrong private task outcome/graph')
 roots=result['declaredOutputs'];check(set(roots)==set(prior['declared']) and result['destination']==prior['destination'],'Private declared output roots drift')
 budget=[0,0];declared={rel:d.snapshot(d.safe_output(root,rel),budget) for rel in roots}
 dest=d.safe_output(root,result['destination']);classes={}
 for path in dest.rglob('*'):
  check(not path.is_symlink() and path==path.resolve(),'Linked compiler output')
  if path.is_dir():continue
  rel=path.relative_to(dest).as_posix();check(rel.endswith(('.class','.kotlin_module')) and not rel.endswith(('AppVersionBackend.class','RuntimeConfigBackend.class')),'Wrong compiler role output');classes[rel]=d.sha(d.regular(path,256*1024**2))
 class_equal=classes==prior['classes']
 stubs={family:d.sha(d.regular(root/'composeApp/build/generated'/family/'stub/backend.jar',1024**2)) for family in ('app-version-abi','runtime-config-abi-v1')};stub_equal=stubs==prior['stubs']
 check(class_equal and stub_equal,'Cold semantic class/stub parity drift')
 fixed=d.regular(root/CACHE_ROOT/LAST_BUILD,18).read_bytes()
 verify_cold_history(prior['declared'],declared,fixed,wall_start,wall_end)
 return len(classes)

def main():
 p=argparse.ArgumentParser();p.add_argument('--root',type=P,required=True);p.add_argument('--scratch',type=P,required=True);a=p.parse_args();os.umask(0o077)
 root=a.root.resolve(strict=True);scratch=a.scratch.resolve(strict=True);check(scratch==P(os.environ['RUNNER_TEMP']).resolve()/'nuvio-stock-cold-history','Wrong scratch');d=load_driver(root);ctx=admit_source(root,d);transport=d.canonical(scratch/'transport');prior=d.verify_proof(transport,PROOF,ctx);check(prior['key']==KEY and prior['cacheReceiptSha256']==CACHE_RECEIPT,'Wrong immutable prior proof');d.install_media(root,transport)
 env,identity=d.tool_environment(root,scratch);check(identity==prior['toolchain'],'Donor toolchain mismatch')
 check(not os.path.lexists(scratch/'cache') and not os.path.lexists(root/'composeApp/build/classes/kotlin/android/main'),'Cold comparator contains public output/cache')
 shutil.rmtree(transport);check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Public transport/cache not retired')
 create_fixture(root,'a')
 try:
  guard=P(__file__).resolve().parents[1]/'gradle/private-stock-cold.init.gradle'
  log,ms,start,end=run_private(root,scratch,env,d,prior['payload']['graph'],guard)
  count=private_payload(root,log,d,prior['payload'],start,end)
  check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Retired public cache reappeared')
  print(f'STOCK PRIVATE COLD HISTORY PASS: {count} exact classes and stub bytes; all declared entries identical except one independently proven compiler start timestamp; private cache disabled; Gradle {ms} ms. No APK claim.')
 finally:
  (root/'local.properties').unlink(missing_ok=True)
if __name__=='__main__':main()
