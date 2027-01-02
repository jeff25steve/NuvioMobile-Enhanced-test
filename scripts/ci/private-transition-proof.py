#!/usr/bin/env python3
"""One-way public replay -> synthetic private no-cache compiler research.
No APK, no private cache admission or publication, no source-guard change.
"""
import argparse, hashlib, importlib.util, json, os, pathlib, re, shutil, signal, stat, subprocess, sys, time
sys.dont_write_bytecode=True
P=pathlib.Path
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/full-public-private-transition-20270102'
DONOR='6e227058585aada05353d37dfbed7bdd627c27e2'
TREE='bbec391496d7b4808a4a439e6feea7a0ac1d686c'
PARENT='4cac5b0779d8f4dbbb94665b775c7c3fc4179326'
ARTIFACT=18459112803
RUN='53280846383'
KEY='fc577cb297ebbdca2872c2c8b9ba90c1'
PROOF='ecefc9d24e10e48fd5affc80590a052872946374cc9005f60a7c39748df2259b'
CACHE_RECEIPT='b64d5c6da704492f8ae798aabbd39ca221f0f731475f7bbd5953741bb964d000'
DRIVER_SHA='6f4f7dc95eb8ec029e1e794e40cb2b6348380645f301b939074a6df6881d0752'
FIXTURE=b'''NUVIO_ANDROID_DISTRIBUTION=full
NUVIO_IOS_DISTRIBUTION=appstore
NUVIO_SUPABASE_URL=https://stage-a.example.invalid
NUVIO_SUPABASE_ANON_KEY=synthetic-stage-a-nonsecret
NUVIO_SUPABASE_FALLBACK_URL=https://stage-a.example.invalid/fallback
SENTRY_DSN=https://synthetic-stage-a@example.invalid/1
TMDB_API_KEY=synthetic-stage-a-tmdb
TRAKT_CLIENT_ID=synthetic-stage-a-trakt
TRAKT_REDIRECT_URI=nuvio://auth/trakt
SIMKL_CLIENT_ID=synthetic-stage-a-simkl
SIMKL_REDIRECT_URI=nuvio://auth/simkl
SIMKL_APP_NAME=synthetic-stage-a
MDBLIST_CLIENT_ID=synthetic-stage-a-mdblist
INTRODB_API_URL=https://stage-a.example.invalid/intro
IMDB_RATINGS_API_BASE_URL=https://stage-a.example.invalid/imdb
IMDB_TAPFRAME_API_BASE_URL=https://stage-a.example.invalid/tapframe
OMDB_API_KEY=synthetic-stage-a-omdb
PREMIUMIZE_CLIENT_ID=synthetic-stage-a-premiumize
CONTRIBUTIONS_URL=https://stage-a.example.invalid/contributors
SUPPORTERS_WALL_URL=https://stage-a.example.invalid/supporters
DONATIONS_BASE_URL=https://stage-a.example.invalid/donations
DONATIONS_DONATE_URL=https://stage-a.example.invalid/donate
'''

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

def fixture(root,create=False):
 path=root/'local.properties'
 if create:
  check(not os.path.lexists(path),'Existing synthetic fixture')
  fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o600)
  with os.fdopen(fd,'wb') as f:f.write(FIXTURE)
 st=path.lstat();check(stat.S_ISREG(st.st_mode) and st.st_nlink==1 and stat.S_IMODE(st.st_mode)==0o600 and st.st_size==len(FIXTURE) and path.read_bytes()==FIXTURE,'Synthetic fixture changed')

def private_flags(flags):
 check(flags.count('--build-cache')==1 and flags.count('-Pnuvio.runtimeConfig.phase=producer')==1,'Unexpected public flags')
 return ['--no-build-cache' if x=='--build-cache' else '-Pnuvio.runtimeConfig.phase=private' if x=='-Pnuvio.runtimeConfig.phase=producer' else x for x in flags]

def run_private(root,scratch,env,d,mode,graph,guard):
 argv=[str(root/'gradlew'),*private_flags(d.FLAGS),'--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.transition.mode={mode}',f'-Dnuvio.transition.root={root}',f'-Dnuvio.transition.graph={json.dumps(graph,separators=(",",":"))}',d.TASK]
 log=scratch/'private.log';started=time.monotonic();failure=None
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

def private_payload(root,log,d,mode,prior):
 fixture(root);check(not d.git(root,'status','--porcelain'),'Synthetic private source changed')
 for module in ('composeApp','androidApp'):
  for family in ('app-version-abi','runtime-config-abi-v1'):
   for wrong in ('host','package','ios-kotlin'):
    check(not os.path.lexists(root/module/'build/generated'/family/wrong),'Unexpected private backend output')
 text=d.regular(log,d.MAX_LOG).read_text(encoding='utf-8');check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Private compiler did not succeed')
 graph=d.marker(text,'NUVIO_STAGE_A_PRIVATE_GRAPH=');result=d.marker(text,'NUVIO_STAGE_A_PRIVATE_COMPILE=');expected='UP-TO-DATE' if mode=='transition' else 'SUCCESS'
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

def main():
 p=argparse.ArgumentParser();p.add_argument('--mode',choices=('transition','cold'),required=True);p.add_argument('--root',type=P,required=True);p.add_argument('--scratch',type=P,required=True);a=p.parse_args();os.umask(0o077)
 root=a.root.resolve(strict=True);scratch=a.scratch.resolve(strict=True);check(scratch==P(os.environ['RUNNER_TEMP']).resolve()/'nuvio-stage-a','Wrong scratch');d=load_driver(root);ctx=admit_source(root,d);transport=d.canonical(scratch/'transport');prior=d.verify_proof(transport,PROOF,ctx);check(prior['key']==KEY and prior['cacheReceiptSha256']==CACHE_RECEIPT,'Wrong immutable prior proof');d.install_media(root,transport)
 env,identity=d.tool_environment(root,scratch);check(identity==prior['toolchain'],'Donor toolchain mismatch')
 if a.mode=='transition':
  d.archive(root,'restore',scratch,CACHE_RECEIPT)
  log,ms=d.run_gradle(root,scratch,env,'replay',KEY);key,payload=d.audit(root,log,'replay');check(key==KEY and payload==prior['payload'],'Public replay bytes drift')
  print(f'STAGE A PUBLIC REPLAY PASS {ms} ms; key and 13091 class/module bytes exact')
  shutil.rmtree(scratch/'cache')
 else:check(not os.path.lexists(scratch/'cache') and not os.path.lexists(root/'composeApp/build/classes/kotlin/android/main'),'Cold comparator contains public output/cache')
 shutil.rmtree(transport);check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Public transport/cache not retired')
 fixture(root,create=True);guard=P(__file__).resolve().parents[1]/'gradle/private-transition-proof.init.gradle';log,ms=run_private(root,scratch,env,d,a.mode,prior['payload']['graph'],guard);count=private_payload(root,log,d,a.mode,prior['payload']);check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Retired public cache reappeared')
 print(f'STAGE A {a.mode.upper()} PASS: {count} exact classes, declared output bytes identical, private cache disabled, Gradle {ms} ms. No APK or production claim.')
if __name__=='__main__':main()
