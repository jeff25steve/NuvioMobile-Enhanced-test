#!/usr/bin/env python3
"""One-way public replay -> synthetic private no-cache compiler research.
No private cache admission or publication, no source-guard change.
"""
import argparse, hashlib, importlib.util, json, os, pathlib, re, shutil, signal, stat, subprocess, sys, time
sys.dont_write_bytecode=True
P=pathlib.Path
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/full-stock-package-class-producer-dry-20270102'
DONOR='b88722c77662ab698087f796814165048d3a25d5'
TREE='0cccd3539c8329dbc1e0900dd611fc39f14f5c3b'
PARENT='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
ARTIFACT=18461296317
RUN='53285344156'
KEY='cf20cfd764f7acb167c051eed4387606'
PROOF='b0db918a6cdb2a1625a7a97f9f1aa1a30bf36dddc039c0fbd8d98534b28be1ce'
CACHE_RECEIPT='3bb109d929bfdf4e8c6404b21f33e6717d12ebe0583c93877b8e31f448dd3b0b'
DRIVER_SHA='5b0cb59aa5af1edb6e6de6c2c44bdb604fddfbc25ace012466b809b8f9a56a0c'
from stock_invalidation import MARKER, LIMIT, MAX_LINE, diagnose
from stage_b_contract import STOCK_PRIVATE_FLAGS, create_fixture, verify_fixture, advance_fixture

def check(ok,msg):
 if not ok: raise ValueError(msg)

def load_driver(root):
 path=root/'scripts/ci/full-public-compiler-cache.py'
 check(hashlib.sha256(path.read_bytes()).hexdigest()==DRIVER_SHA,'Wrong donor driver')
 check(hashlib.sha256((path.parent/'stock_invalidation.py').read_bytes()).hexdigest()=='02fa0ffcd094e18fbd5db4ae82fdda26085c21bf7cea84390faa292bc3462f95','Wrong donor classifier')
 check(hashlib.sha256((root/'scripts/gradle/full-public-compiler-cache.init.gradle').read_bytes()).hexdigest()=='da489c6ed8976889d431ff76f0fd690e5a58324c38643a3a3e69016dc5d88a55','Wrong donor guard')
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

def run_private(root,scratch,env,d,mode,graph,guard,label):
 argv=[str(root/'gradlew'),*aligned_private_flags(d.FLAGS),'--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.transition.mode={mode}',f'-Dnuvio.transition.root={root}',f'-Dnuvio.transition.graph={json.dumps(graph,separators=(",",":"))}',d.TASK]
 log=scratch/('private-'+label+'.log');started=time.monotonic();failure=None
 with log.open('x') as out:
  child=subprocess.Popen(argv,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
  def cancel(_signum,_frame):raise KeyboardInterrupt('Cancelled synthetic private proof')
  signal.signal(signal.SIGTERM,cancel);signal.signal(signal.SIGINT,cancel)
  try:
   active=False
   with log.open('r',encoding='utf-8',errors='strict') as reader:
    while child.poll() is None:
     if log.stat().st_size>d.MAX_LOG or time.monotonic()-started>900:failure='Private proof bound exceeded';break
     if mode=='transition':
      while True:
       pos=reader.tell();line=reader.readline()
       if not line.endswith('\n'):reader.seek(pos);break
       if line.startswith('> Task '):active=line.rstrip() == '> Task '+d.TASK
       if ("Task ':composeApp:compileAndroidMain' is not up-to-date because:" in line or (active and line.startswith('Kotlin source files:'))):
        failure='Public to private transition invalidates compile task'
        if line.rstrip('\r\n')==MARKER:
         reasons=[line]
         for _ in range(LIMIT):
          reason=reader.readline(MAX_LINE+1)
          if not reason.endswith('\n'):break
          reasons.append(reason)
         print('STOCK PRIVATE INVALIDATION: '+','.join(diagnose(reasons)))
        break
      if failure:break
     time.sleep(1)
  finally:
   if child.poll() is None:
    os.killpg(child.pid,signal.SIGTERM)
    try:child.wait(15)
    except subprocess.TimeoutExpired:os.killpg(child.pid,signal.SIGKILL);child.wait()
 check(failure is None and child.returncode==0,failure or 'Synthetic private compile failed; raw private log not exported')
 return log,round((time.monotonic()-started)*1000)

def private_payload(root,log,d,mode,prior,label,host_sha=None):
 verify_fixture(root,label);check(not d.git(root,'status','--porcelain'),'Synthetic private source changed')
 for module in ('composeApp','androidApp'):
  for family in ('app-version-abi','runtime-config-abi-v1'):
   for wrong in ('host','package','ios-kotlin'):
    candidate=root/module/'build/generated'/family/wrong
    if wrong=='host' and module=='composeApp' and family=='runtime-config-abi-v1' and host_sha is not None:
     check(candidate.is_dir() and candidate==candidate.resolve() and list(candidate.iterdir())==[candidate/'backend.jar'] and d.sha(d.regular(candidate/'backend.jar',1024**2))==host_sha,'Verified host backend drift')
    else:check(not os.path.lexists(candidate),'Unexpected private backend output')
 text=d.regular(log,d.MAX_LOG).read_text(encoding='utf-8');check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Private compiler did not succeed')
 graph=d.marker(text,'NUVIO_STAGE_B_PRIVATE_GRAPH=');result=d.marker(text,'NUVIO_STAGE_B_PRIVATE_COMPILE=');expected='UP-TO-DATE' if mode=='transition' else 'SUCCESS'
 check(result['mode']==mode and result['outcome']==expected and graph==prior['graph'],'Wrong private task outcome/graph')
 roots=result['declaredOutputs'];check(set(roots)==set(prior['declared']) and result['destination']==prior['destination'],'Private declared output roots drift')
 budget=[0,0];declared={rel:d.snapshot(d.safe_output(root,rel),budget) for rel in roots}
 dest=d.safe_output(root,result['destination']);classes={}
 for path in dest.rglob('*'):
  check(not path.is_symlink() and path==path.resolve(),'Linked compiler output')
  if path.is_dir():continue
  rel=path.relative_to(dest).as_posix();check(rel.endswith(('.class','.kotlin_module')) and not rel.endswith(('AppVersionBackend.class','RuntimeConfigBackend.class')),'Wrong compiler role output');classes[rel]=d.sha(d.regular(path,256*1024**2))
 class_equal=classes==prior['classes']
 stubs={family:d.sha(d.regular(root/'composeApp/build/generated'/family/'stub/backend.jar',1024**2)) for family in ('app-version-abi','runtime-config-abi-v1')};stub_equal=stubs==prior['stubs']
 if declared!=prior['declared'] or not class_equal or not stub_equal:
  print('STOCK PRIVATE PARITY REJECTED: classes_equal='+str(class_equal).lower()+', stubs_equal='+str(stub_equal).lower()+', declared_equal='+str(declared==prior['declared']).lower())
 check(declared==prior['declared'] and class_equal and stub_equal,'Private compiler output parity drift')
 return len(classes)

def host_witness(root,scratch,env,d,label):
 verify_fixture(root,label)
 guard=P(__file__).resolve().parents[1]/'gradle/private-stock-proof.init.gradle'
 task=':composeApp:generateHostRuntimeConfigBackend'
 args=[str(root/'gradlew'),*aligned_private_flags(d.FLAGS),'--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.transition.mode=host',f'-Dnuvio.transition.root={root}',task]
 # Fixed task, strict graph guard; never publish raw logs.
 log=scratch/('host-'+label+'.log')
 with log.open('x') as out:
  proc=subprocess.Popen(args,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
  deadline=time.monotonic()+120
  try:
   while proc.poll() is None:
    check(log.stat().st_size<=d.MAX_LOG and time.monotonic()<deadline,'Host witness bounds')
    time.sleep(.2)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 check(proc.returncode==0 and log.stat().st_size<=d.MAX_LOG,'Host backend generation failed')
 text=log.read_text();check(text.count('BUILD SUCCESSFUL')==1 and text.count('NUVIO_STAGE_B_HOST_EXECUTED')==1,'Host backend was not executed')
 jar=root/'composeApp/build/generated/runtime-config-abi-v1/host/backend.jar'
 witness=P(__file__).resolve().parent/'BackendWitness.java'
 result=subprocess.run([str(P(env['JAVA_HOME'])/'bin/java'),str(witness),str(jar),label],env=env,cwd=root,capture_output=True,timeout=30)
 check(result.returncode==0 and result.stdout.strip()==b'STOCK PRIVATE BACKEND WITNESS PASS count=20','Host backend getter witness rejected')
 verify_fixture(root,label)
 return d.sha(d.regular(jar,1024**2))

def main():
 p=argparse.ArgumentParser();p.add_argument('--mode',choices=('transition','cold'),required=True);p.add_argument('--root',type=P,required=True);p.add_argument('--scratch',type=P,required=True);a=p.parse_args();os.umask(0o077)
 root=a.root.resolve(strict=True);scratch=a.scratch.resolve(strict=True);check(scratch==P(os.environ['RUNNER_TEMP']).resolve()/'nuvio-current-stock-private','Wrong scratch');d=load_driver(root);ctx=admit_source(root,d);transport=d.canonical(scratch/'transport');prior=d.verify_proof(transport,PROOF,ctx);check(prior['key']==KEY and prior['cacheReceiptSha256']==CACHE_RECEIPT,'Wrong immutable prior proof');d.install_media(root,transport)
 env,identity=d.tool_environment(root,scratch);check(identity==prior['toolchain'],'Donor toolchain mismatch')
 if a.mode=='transition':
  d.archive(root,'restore',scratch,CACHE_RECEIPT)
  log,ms=d.run_gradle(root,scratch,env,'replay',KEY);key,payload=d.audit(root,log,'replay');check(key==KEY and payload==prior['payload'],'Public replay bytes drift')
  print(f'STOCK PRIVATE PUBLIC REPLAY PASS {ms} ms; key and {len(prior["payload"]["classes"])} class/module bytes exact')
  shutil.rmtree(scratch/'cache')
 else:check(not os.path.lexists(scratch/'cache') and not os.path.lexists(root/'composeApp/build/classes/kotlin/android/main'),'Cold comparator contains public output/cache')
 shutil.rmtree(transport);check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Public transport/cache not retired')
 guard=P(__file__).resolve().parents[1]/'gradle/private-stock-proof.init.gradle'
 create_fixture(root,'a')
 try:
  log,ms=run_private(root,scratch,env,d,a.mode,prior['payload']['graph'],guard,'a')
  count=private_payload(root,log,d,a.mode,prior['payload'],'a')
  check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Retired public cache reappeared')
  check(not os.path.lexists(root/'composeApp/build/generated/runtime-config-abi-v1/host'),'Unexpected host role before witness')
  print(f'STOCK PRIVATE {a.mode.upper()} PASS: {count} exact classes, declared output bytes identical, private cache disabled, Gradle {ms} ms.')
  if a.mode=='transition':
   first=host_witness(root,scratch,env,d,'a')
   check(private_payload(root,log,d,'transition',prior['payload'],'a',first)==count,'Host A changed compile outputs')
   advance_fixture(root)
   log,ms=run_private(root,scratch,env,d,'transition',prior['payload']['graph'],guard,'b')
   check(private_payload(root,log,d,'transition',prior['payload'],'b',first)==count,'Second fixture compiler output mismatch')
   second=host_witness(root,scratch,env,d,'b')
   check(first!=second and private_payload(root,log,d,'transition',prior['payload'],'b',second)==count,'Synthetic role backend or compile outputs drift')
   check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Retired public cache reappeared')
   print('STOCK PRIVATE HOST A/B PASS: 40 exact getter witnesses, compile outputs unchanged. No APK claim.')
 finally:
  (root/'local.properties').unlink(missing_ok=True)
if __name__=='__main__':main()
