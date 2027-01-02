#!/usr/bin/env python3
"""One-way public replay -> synthetic private no-cache compiler research.
No private cache admission or publication, no source-guard change.
"""
import argparse, hashlib, importlib.util, json, os, pathlib, re, shutil, signal, stat, subprocess, sys, time
sys.dont_write_bytecode=True
P=pathlib.Path
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/full-public-private-stock-20270102'
DONOR='6e227058585aada05353d37dfbed7bdd627c27e2'
TREE='bbec391496d7b4808a4a439e6feea7a0ac1d686c'
PARENT='4cac5b0779d8f4dbbb94665b775c7c3fc4179326'
ARTIFACT=18459112803
RUN='53280846383'
KEY='fc577cb297ebbdca2872c2c8b9ba90c1'
PROOF='ecefc9d24e10e48fd5affc80590a052872946374cc9005f60a7c39748df2259b'
CACHE_RECEIPT='b64d5c6da704492f8ae798aabbd39ca221f0f731475f7bbd5953741bb964d000'
DRIVER_SHA='6f4f7dc95eb8ec029e1e794e40cb2b6348380645f301b939074a6df6881d0752'
from stage_b_contract import STOCK_PRIVATE_FLAGS, create_fixture, verify_fixture, advance_fixture

def check(ok,msg):
 if not ok: raise ValueError(msg)

def load_driver(root):
 path=root/'scripts/ci/full-public-compiler-cache.py'
 check(hashlib.sha256(path.read_bytes()).hexdigest()==DRIVER_SHA,'Wrong donor driver')
 spec=importlib.util.spec_from_file_location('public_donor',path);module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module

def admit_source(root,d):
 check(os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')==REF and os.environ.get('GITHUB_EVENT_NAME')=='push','Wrong isolated research event')
 check(d.git(root,'rev-parse','HEAD')==DONOR and d.git(root,'rev-parse','HEAD^{tree}')==TREE and not d.git(root,'status','--porcelain'),'Wrong exact donor checkout')
 check(not os.path.lexists(root/'local.properties'),'Unexpected runtime fixture before public admission')
 return dict(schema=1,event=DONOR,tree=TREE,run=RUN,attempt='1',task=d.TASK,phase='producer',distribution='full',ios='appstore',flags=d.FLAGS)

def run_private(root,scratch,env,d,mode,graph,guard,label):
 argv=[str(root/'gradlew'),*STOCK_PRIVATE_FLAGS,'--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.transition.mode={mode}',f'-Dnuvio.transition.root={root}',f'-Dnuvio.transition.graph={json.dumps(graph,separators=(",",":"))}',d.TASK]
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
        failure='Public to private transition invalidates compile task';break
      if failure:break
     time.sleep(1)
  finally:
   if child.poll() is None:
    os.killpg(child.pid,signal.SIGTERM)
    try:child.wait(15)
    except subprocess.TimeoutExpired:os.killpg(child.pid,signal.SIGKILL);child.wait()
 check(failure is None and child.returncode==0,failure or 'Synthetic private compile failed; raw private log not exported')
 return log,round((time.monotonic()-started)*1000)

def private_payload(root,log,d,mode,prior,label):
 verify_fixture(root,label);check(not d.git(root,'status','--porcelain'),'Synthetic private source changed')
 for module in ('composeApp','androidApp'):
  for family in ('app-version-abi','runtime-config-abi-v1'):
   for wrong in ('package','ios-kotlin'):
    check(not os.path.lexists(root/module/'build/generated'/family/wrong),'Unexpected private backend output')
 text=d.regular(log,d.MAX_LOG).read_text(encoding='utf-8');check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Private compiler did not succeed')
 graph=d.marker(text,'NUVIO_STAGE_B_PRIVATE_GRAPH=');result=d.marker(text,'NUVIO_STAGE_B_PRIVATE_COMPILE=');expected='UP-TO-DATE' if mode=='transition' else 'SUCCESS'
 check(result['mode']==mode and result['outcome']==expected and graph==prior['graph'],'Wrong private task outcome/graph')
 roots=result['declaredOutputs'];check(set(roots)==set(prior['declared']) and result['destination']==prior['destination'],'Private declared output roots drift')
 budget=[0,0];declared={rel:d.snapshot(d.safe_output(root,rel),budget) for rel in roots};check(declared==prior['declared'],'Private declared output bytes drift')
 dest=d.safe_output(root,result['destination']);classes={}
 for path in dest.rglob('*'):
  check(not path.is_symlink() and path==path.resolve(),'Linked compiler output')
  if path.is_dir():continue
  rel=path.relative_to(dest).as_posix();check(rel.endswith(('.class','.kotlin_module')) and not rel.endswith(('AppVersionBackend.class','RuntimeConfigBackend.class')),'Wrong compiler role output');classes[rel]=d.sha(d.regular(path,256*1024**2))
 check(classes==prior['classes'],'Private class bytes drift')
 stubs={family:d.sha(d.regular(root/'composeApp/build/generated'/family/'stub/backend.jar',1024**2)) for family in ('app-version-abi','runtime-config-abi-v1')};check(stubs==prior['stubs'],'Private compile-only stub bytes drift')
 return len(classes)

def host_witness(root,scratch,env,d,label):
 verify_fixture(root,label)
 guard=P(__file__).resolve().parents[1]/'gradle/private-stock-proof.init.gradle'
 task=':composeApp:generateHostRuntimeConfigBackend'
 args=[str(root/'gradlew'),*STOCK_PRIVATE_FLAGS,'--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.transition.mode=host',f'-Dnuvio.transition.root={root}',task]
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
 check(result.returncode==0 and result.stdout.strip()==b'STAGE B BACKEND WITNESS PASS count=20','Host backend getter witness rejected')
 verify_fixture(root,label)
 return d.sha(d.regular(jar,1024**2))

def main():
 p=argparse.ArgumentParser();p.add_argument('--mode',choices=('transition','cold'),required=True);p.add_argument('--root',type=P,required=True);p.add_argument('--scratch',type=P,required=True);a=p.parse_args();os.umask(0o077)
 root=a.root.resolve(strict=True);scratch=a.scratch.resolve(strict=True);check(scratch==P(os.environ['RUNNER_TEMP']).resolve()/'nuvio-stage-b','Wrong scratch');d=load_driver(root);ctx=admit_source(root,d);transport=d.canonical(scratch/'transport');prior=d.verify_proof(transport,PROOF,ctx);check(prior['key']==KEY and prior['cacheReceiptSha256']==CACHE_RECEIPT,'Wrong immutable prior proof');d.install_media(root,transport)
 env,identity=d.tool_environment(root,scratch);check(identity==prior['toolchain'],'Donor toolchain mismatch')
 if a.mode=='transition':
  d.archive(root,'restore',scratch,CACHE_RECEIPT)
  log,ms=d.run_gradle(root,scratch,env,'replay',KEY);key,payload=d.audit(root,log,'replay');check(key==KEY and payload==prior['payload'],'Public replay bytes drift')
  print(f'STAGE B PUBLIC REPLAY PASS {ms} ms; key and 13091 class/module bytes exact')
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
  print(f'STAGE B STOCK {a.mode.upper()} PASS: {count} exact classes, declared output bytes identical, private cache disabled, Gradle {ms} ms.')
  if a.mode=='transition':
   first=host_witness(root,scratch,env,d,'a')
   check(private_payload(root,log,d,'transition',prior['payload'],'a')==count,'Host A changed compile outputs')
   advance_fixture(root)
   log,ms=run_private(root,scratch,env,d,'transition',prior['payload']['graph'],guard,'b')
   check(private_payload(root,log,d,'transition',prior['payload'],'b')==count,'Second fixture compiler output mismatch')
   second=host_witness(root,scratch,env,d,'b')
   check(first!=second and private_payload(root,log,d,'transition',prior['payload'],'b')==count,'Synthetic role backend or compile outputs drift')
   check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Retired public cache reappeared')
   print('STAGE B HOST A/B PASS: 40 exact getter witnesses, compile outputs unchanged. No APK claim.')
 finally:
  (root/'local.properties').unlink(missing_ok=True)
if __name__=='__main__':main()
