#!/usr/bin/env python3
"""Synthetic A/B package behavior research only; cold history remains HOLD.
No production promotion, no real secrets or outgoing APK/cache/log publication.
"""
import argparse, hashlib, importlib.util, json, os, pathlib, re, shutil, signal, stat, subprocess, sys, time, xml.etree.ElementTree as ET, zipfile
import package_contract as contract
import apk_payload_contract as apk_contract
import mapped_config_field_witness as mapped
import profile_semantics
from stage_b_contract import create_fixture, verify_fixture, advance_fixture
from stock_invalidation import MARKER, LIMIT, MAX_LINE, diagnose
P=pathlib.Path
ROOT=P(__file__).resolve().parents[2]
SPEC=importlib.util.spec_from_file_location('stock_private',ROOT/'scripts/ci/private-stock-proof.py')
private=importlib.util.module_from_spec(SPEC);SPEC.loader.exec_module(private)
ANDROID_NS='{http://schemas.android.com/apk/res/android}'
APP_ID='com.nuvio.media.benchmark'
TEST_ID='com.nuvio.android.baselineprofile'
UPLOAD=':androidApp:uploadSentryProguardMappingsFullBenchmarkRelease'
MAX_LOG=64*1024**2

def check(ok,msg):
 if not ok:raise ValueError(msg)

def disk_guard(scratch):
 check(shutil.disk_usage(scratch).free>=5*1024**3,'Synthetic package disk headroom below 5 GiB')

def local(args,env,cwd,scratch,label,timeout=60,cap=2*1024**2,input_bytes=None):
 """Trusted fixed tool command; never emit raw tool stdout/stderr."""
 out=scratch/(label+'.stdout');err=scratch/(label+'.stderr');start=time.monotonic()
 with out.open('xb') as stdout,err.open('xb') as stderr:
  proc=subprocess.Popen([str(x) for x in args],cwd=cwd,env=env,stdout=stdout,stderr=stderr,stdin=subprocess.PIPE if input_bytes is not None else subprocess.DEVNULL,start_new_session=True)
  def cancel(_signum,_frame):raise KeyboardInterrupt('Synthetic package proof cancelled')
  signal.signal(signal.SIGTERM,cancel);signal.signal(signal.SIGINT,cancel)
  try:
   if input_bytes is not None:
    check(len(input_bytes)<=2*1024**2,'Tool input bound')
    proc.communicate(input=input_bytes,timeout=timeout)
   else:
    while proc.poll() is None:
     check(time.monotonic()-start<=timeout and out.stat().st_size<=cap and err.stat().st_size<=cap,'Tool execution bound')
     time.sleep(.2)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 check(proc.returncode==0 and out.stat().st_size<=cap and err.stat().st_size<=cap,'Synthetic package tool failed')
 return out.read_bytes()

def prepare_tools(root,scratch,env):
 # Only the standard preinstalled hosted public Rust toolchain is reused.
 # Registry/bin/target outputs are scoped to this disposable workspace.
 runner_bin=P('/home/runner/.cargo/bin');rustup=P('/home/runner/.rustup')
 check(runner_bin.is_dir() and rustup.is_dir() and (runner_bin/'rustup').is_file() and (runner_bin/'cargo').is_file(),'Hosted public Rust toolchain missing')
 cargo=scratch/'cargo';cargo.mkdir(mode=0o700);(cargo/'bin').mkdir(mode=0o700)
 pe=dict(env,CARGO_HOME=str(cargo),RUSTUP_HOME=str(rustup),PATH=str(cargo/'bin')+':'+str(runner_bin)+':'+env['PATH'])
 local([runner_bin/'rustup','target','add','aarch64-linux-android'],pe,root,scratch,'rust-target',180)
 local(['/bin/bash',root/'scripts/ci/ensure-cargo-ndk.sh'],pe,root,scratch,'cargo-ndk-install',420,MAX_LOG)
 check(local(['cargo','ndk','--version'],pe,root,scratch,'cargo-ndk-version').strip()==b'cargo-ndk 4.1.2','Wrong public Cargo NDK version')
 rust=local(['rustc','--version','--verbose'],pe,root,scratch,'rust-version')
 check(rust.startswith(b'rustc ') and b'host: x86_64-unknown-linux-gnu' in rust,'Wrong public Rust toolchain')
 sdk=P(env['ANDROID_HOME'])
 for package,revision in ((sdk/'ndk/28.2.13676358/source.properties','28.2.13676358'),(sdk/'cmake/3.22.1/source.properties','3.22.1')):
  check(package.is_file() and re.search(r'^Pkg\.Revision\s*=\s*'+re.escape(revision)+r'\s*$',package.read_text(),re.M),'Exact NDK/CMake revision missing')
 check((sdk/'cmake/3.22.1/bin/cmake').is_file(),'Exact CMake executable missing')
 return pe,rust

def signer(root,scratch,env):
 key=P(env['ANDROID_USER_HOME'])/'debug.keystore';check(not os.path.lexists(key),'Unexpected existing key')
 java=P(env['JAVA_HOME'])/'bin/keytool'
 local([java,'-genkeypair','-keystore',key,'-storetype','JKS','-storepass','android','-keypass','android','-alias','androiddebugkey','-dname','CN=Android Debug,O=Android,C=US','-keyalg','RSA','-keysize','2048','-validity','10000'],env,root,scratch,'synthetic-signer',60)
 check(key.is_file() and key==key.resolve() and stat.S_IMODE(key.stat().st_mode)==0o600,'Ephemeral signer ownership/mode')
 raw=local([java,'-exportcert','-keystore',key,'-storepass','android','-alias','androiddebugkey'],env,root,scratch,'synthetic-cert')
 check(100<len(raw)<16384,'Synthetic certificate extent')
 return key,hashlib.sha256(raw).hexdigest()

LIVE_STAGES=('invocation','settings','graph','compiler_inputs','sentry','r8_closure')
LIVE_CODES=frozenset({'invocation','context','source','graph_delta','compiler_inputs','sentry_policy','sentry_authorization','r8_unsupported','backend_missing','closure_bound','closure_rejected','compiler_reuse_miss','compiler_output_owner','required_task_not_fresh','compiler_failed','backend_failed','r8_failed'})

def live_diagnostic(text,failure,returncode):
 """Fixed vocabulary only. Never return raw task errors, paths, input names/values or runtime properties."""
 lines=text.splitlines()
 stages=[l.removeprefix('NUVIO_PACKAGE_LIVE_STAGE=') for l in lines if l.startswith('NUVIO_PACKAGE_LIVE_STAGE=')]
 codes=[l.removeprefix('NUVIO_PACKAGE_LIVE_REJECT=') for l in lines if l.startswith('NUVIO_PACKAGE_LIVE_REJECT=')]
 valid_stages=len(stages)<=len(LIVE_STAGES) and tuple(stages)==LIVE_STAGES[:len(stages)]
 valid_codes=len(codes)<=8 and all(x in LIVE_CODES for x in codes)
 invalidation=()
 hits=[i for i,l in enumerate(lines) if l==MARKER]
 if len(hits)==1:invalidation=diagnose(lines[hits[0]:hits[0]+LIMIT+1])
 elif len(hits)>1:invalidation=('other_unclassified',)
 categories=set()
 for l in lines:
  if re.search(r'(?i)\bcargo[- ]ndk\b.*(?:not found|no such command|cannot run|could not start)',l):categories.add('cargo_ndk_missing')
  if re.search(r'(?i)\b(?:Could not resolve all|Could not resolve|Could not find)\b',l):categories.add('dependency_resolution')
  if re.search(r'(?i)\b(?:NDK|CMake|SDK)\b.*(?:not found|not installed|missing|license)',l):categories.add('sdk_native_configuration')
  if re.search(r'(?i)\b(?:OutOfMemoryError|Java heap space|GC overhead limit exceeded)\b',l):categories.add('memory')
 code=failure if failure in ('compiler_invalidation','compiler_source_execution','resource_bound') else ('guard_rejected' if codes else ('none' if returncode==0 else 'configuration_or_process_failure'))
 if not valid_stages or not valid_codes or (returncode==0 and (tuple(stages)!=LIVE_STAGES or codes)):code='marker_inconsistent'
 return {'stage':stages[-1] if valid_stages and stages else 'before_invocation','code':code,'guard_codes':sorted(set(codes)) if valid_codes else ['unclassified_guard'],'invalidation':list(invalidation),'categories':sorted(categories),'compiler_marker':sum(l.startswith('NUVIO_PACKAGE_COMPILE=') for l in lines)==1,'backend_marker':lines.count('NUVIO_PACKAGE_BACKEND=EXECUTED')==1,'r8_marker':lines.count('NUVIO_PACKAGE_R8=EXECUTED')==1,'closure_marker':lines.count('NUVIO_PACKAGE_CLOSURE=EXACT_ONE_BACKEND')==1}

def run_package(root,scratch,env,d,label):
 verify_fixture(root,label);guard=ROOT/'scripts/gradle/private-stock-package.init.gradle';helper=ROOT/'scripts/ci/package_contract.py'
 args=[str(root/'gradlew'),*private.aligned_private_flags(d.FLAGS),'--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.package.root={root}',f'-Dnuvio.package.project={scratch/"project"}',f'-Dnuvio.package.helper={helper}',f'-Dnuvio.package.graph={json.dumps(contract.GRAPH,separators=(",",":"))}',*contract.PAIR]
 log=scratch/('package-'+label+'.log');start=time.monotonic()
 with log.open('xb') as out:
  proc=subprocess.Popen(args,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
  def cancel(_signum,_frame):raise KeyboardInterrupt('Synthetic package cancelled')
  signal.signal(signal.SIGTERM,cancel);signal.signal(signal.SIGINT,cancel)
  failure=None;active=False
  try:
   with log.open('r',encoding='utf-8',errors='strict') as reader:
    while proc.poll() is None:
     if time.monotonic()-start>=1800 or log.stat().st_size>MAX_LOG:failure='resource_bound';break
     while True:
      pos=reader.tell();line=reader.readline(MAX_LINE+1)
      if not line.endswith('\n'):
       if len(line)>MAX_LINE:
        # Skip a long local line in bounded chunks; never publish it.
        while line and not line.endswith('\n'):line=reader.readline(MAX_LINE+1)
        continue
       reader.seek(pos);break
      if line.startswith('> Task '):active=line.rstrip() == '> Task '+d.TASK
      if MARKER in line:
       failure='compiler_invalidation';break
      if active and line.startswith('Kotlin source files:'):
       failure='compiler_source_execution';break
     if failure:break
     time.sleep(1)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 if log.stat().st_size<=MAX_LOG:
  summary=live_diagnostic(d.regular(log,MAX_LOG).read_text(encoding='utf-8'),failure,proc.returncode)
 else:summary=live_diagnostic('', 'resource_bound',proc.returncode)
 print('SYNTHETIC PACKAGE LIVE DIAGNOSTIC '+json.dumps(summary,separators=(',',':'),sort_keys=True),flush=True)
 check(failure is None and proc.returncode==0 and log.stat().st_size<=MAX_LOG and summary['code']=='none','Synthetic package failed or recompilation detected; no raw log export')
 return log,round((time.monotonic()-start)*1000)

def scoped_sentry_skip(text):
 lines=text.splitlines();hits=[i for i,l in enumerate(lines) if l=='> Task '+UPLOAD]
 check(len(hits)==1,'Expected exact Sentry task event')
 i=hits[0];end=next((k for k in range(i+1,min(len(lines),i+64)) if lines[k].startswith('> Task ')),min(len(lines),i+64))
 check(lines[i+1:end].count('> skipping upload.')==1,'Sentry no-upload action not proven')
 return True

def package_payload(root,log,d,prior,label):
 verify_fixture(root,label);check(not d.git(root,'status','--porcelain'),'Synthetic package source changed')
 for module in ('composeApp','androidApp'):
  for family in ('app-version-abi','runtime-config-abi-v1'):
   for role in ('host','ios-kotlin','package'):
    p=root/module/'build/generated'/family/role
    if role=='package' and module=='androidApp':
     check(p.is_dir() and p==p.resolve() and list(p.iterdir())==[p/'backend.jar'],'Wrong package role inventory')
    else:check(not os.path.lexists(p),'Unexpected backend role')
 text=d.regular(log,MAX_LOG).read_text(encoding='utf-8')
 check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Synthetic package did not succeed')
 graph=d.marker(text,'NUVIO_PACKAGE_GRAPH=');result=d.marker(text,'NUVIO_PACKAGE_COMPILE=')
 check(result['outcome']=='UP-TO-DATE' and result['destination']==prior['destination'] and set(result['declaredOutputs'])==set(prior['declared']),'Package compiler role/roots differ')
 budget=[0,0];actual={rel:d.snapshot(d.safe_output(root,rel),budget) for rel in result['declaredOutputs']}
 dest=d.safe_output(root,result['destination']);classes={}
 for f in dest.rglob('*'):
  check(not f.is_symlink() and f==f.resolve(),'Linked compiler output')
  if f.is_dir():continue
  name=f.relative_to(dest).as_posix()
  check(name.endswith(('.class','.kotlin_module')) and not name.endswith(('AppVersionBackend.class','RuntimeConfigBackend.class')),'Wrong compiler class role')
  classes[name]=d.sha(d.regular(f,256*1024**2))
 stubs={family:d.sha(d.regular(root/'composeApp/build/generated'/family/'stub/backend.jar',1024**2)) for family in ('app-version-abi','runtime-config-abi-v1')}
 same=actual==prior['declared'] and classes==prior['classes'] and stubs==prior['stubs']
 for marker in ('NUVIO_PACKAGE_BACKEND=EXECUTED','NUVIO_PACKAGE_R8=EXECUTED','NUVIO_PACKAGE_CLOSURE=EXACT_ONE_BACKEND'):check(text.count(marker)==1,'Missing actual package task/closure proof')
 check(scoped_sentry_skip(text),'Sentry no upload not proven')
 contract.proof_admitted(dict(graph=graph,compile=result['outcome'],runtime_backend='EXECUTED',r8='EXECUTED',closure='EXACT_ONE_BACKEND',sentry_upload=False,same_compiler_bytes=same))
 return len(classes)

def exact_apk(root,module):
 owner=root/module/'build/outputs/apk/full/benchmarkRelease'
 check(owner.is_dir() and owner==owner.resolve(),'Wrong APK output owner')
 hits=list(owner.rglob('*.apk'));check(len(hits)==1,'Expected exactly one role APK')
 return apk_contract.regular(hits[0],512*1024**2)

def copy_arm(root,scratch,label):
 out=scratch/('arm-'+label);out.mkdir(mode=0o700)
 app=exact_apk(root,'androidApp');test=exact_apk(root,'baselineProfile')
 mapping=apk_contract.regular(root/'androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt',512*1024**2)
 for src,n in ((app,'app.apk'),(test,'test.apk'),(mapping,'mapping.txt')):
  dst=out/n
  with src.open('rb') as r,dst.open('xb') as w:shutil.copyfileobj(r,w,1024**2)
  check(dst.stat().st_size==src.stat().st_size,'Package evidence copy drift')
 return out

def manifest_bytes(tool,apk,env,root,scratch,label):
 return local([tool,'manifest','print',apk],env,root,scratch,label,60,2*1024**2)

def apk_policy(root,scratch,arm,env,certificate,label):
 sdk=P(env['ANDROID_HOME']);analyzer=sdk/'cmdline-tools/latest/bin/apkanalyzer';signer=sdk/'build-tools/36.0.0/apksigner'
 analyzer=analyzer.resolve(strict=True);signer=signer.resolve(strict=True)
 check(analyzer.is_file() and signer.is_file() and analyzer.is_relative_to(sdk) and signer.is_relative_to(sdk),'Official APK tools missing')
 app=arm/'app.apk';test=arm/'test.apk';mapping=arm/'mapping.txt'
 for apk,role,expected in ((app,'app',APP_ID),(test,'test',TEST_ID)):
  x=local([signer,'verify','--verbose','--print-certs',apk],env,root,scratch,label+'-'+role+'-signature',90).decode()
  digests=[m[1].lower() for line in x.splitlines() if (m:=re.fullmatch(r'Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})',line))]
  check(digests==[certificate] and 'Verified using v2 scheme (APK Signature Scheme v2): true' in x,'APK signer or v2 verification mismatch')
  check(local([analyzer,'manifest','application-id',apk],env,root,scratch,label+'-'+role+'-id').strip()==expected.encode(),'APK application identity mismatch')
 raw=manifest_bytes(analyzer,app,env,root,scratch,label+'-app-manifest')
 m=ET.fromstring(raw);app_node=m.find('application');check(app_node is not None,'Missing app manifest role')
 profile=app_node.findall('profileable');check(len(profile)==1 and profile[0].get(ANDROID_NS+'shell')=='true','APK profileable shell contract')
 check(local([analyzer,'manifest','debuggable',app],env,root,scratch,label+'-debuggable').strip()==b'false','Optimized APK debuggable')
 local(['/usr/bin/python3',root/'scripts/ci/verify-sentry-environment.py','benchmark'],env,root,scratch,label+'-sentry-policy',input_bytes=raw)
 local(['/bin/bash',root/'tools/media3/official-exoplayer/verify-apk-notices.sh',app],env,root,scratch,label+'-media-notices')
 t=ET.fromstring(manifest_bytes(analyzer,test,env,root,scratch,label+'-test-manifest'));inst=t.findall('instrumentation')
 check(len(inst)==1 and inst[0].get(ANDROID_NS+'targetPackage')==APP_ID,'Instrumentation target mismatch')
 inv=apk_contract.inventory(app,mapping);abis={n.split('/')[1] for n in inv if n.startswith('lib/') and len(n.split('/'))>=3}
 check(abis=={'arm64-v8a'} and 0<inv.get('assets/dexopt/baseline.prof',(0,''))[0]<1572864,'APK native ABI/profile contract')
 # Intentional DEX differences may alter binary profile checksums. Official
 # strict dump validates each against its own APK and corresponding R8 map;
 # compare canonical human-readable rules later, never waive profile quality.
 profgen=(sdk/'cmdline-tools/latest/bin/profgen').resolve(strict=True)
 check(profgen.is_file() and profgen.is_relative_to(sdk),'Official profile tool missing')
 profile=arm/'baseline.prof';hrf=arm/'profile.hrf'
 with profile.open('xb') as f:f.write(profile_semantics.profile_bytes(app))
 local([profgen,'dumpProfile','--strict','--profile',profile,'--apk',app,'--map',mapping,'--output',hrf],env,root,scratch,label+'-profile-strict',120)
 profile_semantics.canonical_hrf(hrf)

 # Strong representative mapped field dataflow. Optimizer-eliminated or
 # unknown method/constructor shape is HOLD; no string-only fallback.
 check(mapped.verify(analyzer,app,mapping,label,env),'Mapped representative field dataflow inconclusive')
 return True

def package_backend(root,scratch,env,d,label):
 verify_fixture(root,label);jar=d.regular(root/'androidApp/build/generated/runtime-config-abi-v1/package/backend.jar',1024**2)
 x=local([P(env['JAVA_HOME'])/'bin/java',ROOT/'scripts/ci/BackendWitness.java',jar,label],env,root,scratch,label+'-backend-witness',30)
 check(x.strip()==b'STOCK PRIVATE BACKEND WITNESS PASS count=20','Package backend getter witness rejected')
 return d.sha(jar)

def main():
 p=argparse.ArgumentParser();p.add_argument('--root',type=P,required=True);p.add_argument('--scratch',type=P,required=True);a=p.parse_args();os.umask(0o077)
 root=a.root.resolve(strict=True);scratch=a.scratch.resolve(strict=True)
 check(scratch==P(os.environ['RUNNER_TEMP']).resolve()/'nuvio-stock-package-semantics','Wrong package scratch')
 disk_guard(scratch)
 d=private.load_driver(root);ctx=private.admit_source(root,d);transport=d.canonical(scratch/'transport')
 prior=d.verify_proof(transport,private.PROOF,ctx);check(prior['key']==private.KEY and prior['cacheReceiptSha256']==private.CACHE_RECEIPT,'Wrong stock checkpoint')
 d.install_media(root,transport);env,identity=d.tool_environment(root,scratch);check(identity==prior['toolchain'],'Wrong stock toolchain')
 d.archive(root,'restore',scratch,private.CACHE_RECEIPT);log,ms=d.run_gradle(root,scratch,env,'replay',private.KEY);key,payload=d.audit(root,log,'replay')
 check(key==prior['key'] and payload==prior['payload'],'Public replay bytes drift')
 print(f'SYNTHETIC PACKAGE PUBLIC REPLAY PASS {ms} ms',flush=True)
 shutil.rmtree(scratch/'cache');shutil.rmtree(transport)
 check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Public transport/cache not retired')
 pe,rust=prepare_tools(root,scratch,env);disk_guard(scratch);signer_path,cert=signer(root,scratch,env);signer_sha=d.sha(d.regular(signer_path,64*1024**2))
 create_fixture(root,'a')
 try:
  guard=ROOT/'scripts/gradle/private-stock-proof.init.gradle'
  log,ms=private.run_private(root,scratch,env,d,'transition',prior['payload']['graph'],guard,'a')
  count=private.private_payload(root,log,d,'transition',prior['payload'],'a')
  print(f'SYNTHETIC PACKAGE PRIVATE COMPILE PASS {count} classes {ms} ms',flush=True)
  results={}
  for label in ('a','b'):
   disk_guard(scratch)
   if label=='b':advance_fixture(root)
   log,timing=run_package(root,scratch,pe,d,label);check(package_payload(root,log,d,prior['payload'],label)==count,'Package compiler bytes drift')
   backend=package_backend(root,scratch,pe,d,label);disk_guard(scratch);arm=copy_arm(root,scratch,label)
   check(apk_policy(root,scratch,arm,pe,cert,label),'Package policy failed')
   check(d.sha(d.regular(signer_path,64*1024**2))==signer_sha,'Synthetic signer changed')
   check(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport),'Public cache reappeared')
   version_backend=d.sha(d.regular(root/'androidApp/build/generated/app-version-abi/package/backend.jar',1024**2))
   results[label]=(arm,backend,timing,version_backend)
   print(f'SYNTHETIC PACKAGE ARM {label.upper()} PASS: backend20, representative URL/key fields, R8 executed, compiler UP-TO-DATE, signer and profile policy; Gradle {timing} ms',flush=True)
  aa,ab=results['a'][0],results['b'][0]
  check(results['a'][1]!=results['b'][1] and results['a'][3]==results['b'][3],'Synthetic runtime/backend version role mismatch')
  check(local(['rustc','--version','--verbose'],pe,root,scratch,'rust-version-final')==rust,'Public native toolchain changed')
  profile_proof=profile_semantics.make_receipt(aa/'app.apk',ab/'app.apk',aa/'baseline.prof',ab/'baseline.prof',aa/'profile.hrf',ab/'profile.hrf')
  proof=apk_contract.compare(aa/'app.apk',ab/'app.apk',aa/'mapping.txt',ab/'mapping.txt',aa/'test.apk',ab/'test.apk',profile_proof)
  check(all(proof.values()),'Synthetic package A/B parity rejected')
  print('SYNTHETIC PACKAGE SEMANTICS PASS: 40 exact backend getters, representative mapped URL/key field closure, changed DEX, exact other noncode+instrumentation payload and official strict canonical HRF parity, no upload. Independent cold history remains HOLD; no production cache eligibility.',flush=True)
 finally:
  (root/'local.properties').unlink(missing_ok=True)
if __name__=='__main__':main()
