#!/usr/bin/env python3
"""Isolated current Full icon pair. Public research only, no artifact/cache/key publication."""
import hashlib,json,os,pathlib,re,shutil,signal,stat,subprocess,sys,time,urllib.request,datetime,xml.etree.ElementTree as ET,zipfile
sys.dont_write_bytecode=True
import icon_pair_contract as contract
import icon_subset_helper as icon
from stage_b_contract import create_fixture,verify_fixture
P=pathlib.Path
BASE='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
BASE_TREE='5299bfe541abe41c99779e9d6f7d9fa228283c02'
SOURCE='c962811ead86877a89ca2ef27d2e02167d2f1981'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/material-icon-paired-full-dry-20270102'
RUN=53284286258
ARTIFACTS={'ui':(18460487049,'nuvio-patched-media3-ui-1.11.1',316196,'935d3ca06c444153f2abf57ab68e35d4a3cd42d315055089d81a9b50209a724c','2027-01-03T10:31:57Z'),
 'exo':(18460159312,'nuvio-official-exoplayer-1.11.1',2871013,'fee070102979dbfb1fab0bec7f0d74d2a5548de3258a6689fe50d74547dd7648','2027-01-03T10:31:59Z')}
PILOT={'.github/workflows/research-material-icon-paired-full.yml','scripts/ci/icon-pair-full.py','scripts/ci/icon_pair_contract.py','scripts/ci/icon_subset_helper.py','scripts/ci/stage_b_contract.py','scripts/tests/test_icon_pair_contract.py','scripts/tests/test_icon_pair_driver.py','scripts/ci/icon-pair-dry.py','scripts/tests/test_icon_pair_dry.py','scripts/gradle/icon-pair-full.init.gradle'}
UI='95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab'
GAV=P('androidx/media3/media3-exoplayer/1.11.1')
PAIR=(':androidApp:assembleFullBenchmarkRelease',':baselineProfile:assembleFullBenchmarkRelease')
COMPILE=':composeApp:compileAndroidMain'
APP_COMPILE=':androidApp:compileFullBenchmarkReleaseKotlin'
R8=':androidApp:minifyFullBenchmarkReleaseWithR8'
UPLOAD=':androidApp:uploadSentryProguardMappingsFullBenchmarkRelease'
MAX_LOG=64*1024**2
ANDROID='{http://schemas.android.com/apk/res/android}'
def check(ok,msg):
 if not ok:raise ValueError(msg)
def sha(p):
 with contract.regular(p,512*1024**2).open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def git(root,*args):
 return subprocess.check_output(['git','-C',str(root),*args],stderr=subprocess.DEVNULL,timeout=60).decode().strip()
def root_admit():
 root=P.cwd().absolute();check(root==P(os.environ['GITHUB_WORKSPACE']).absolute()==root.resolve(strict=True),'Wrong paired checkout')
 icon.no_links(root,True)
 check(os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')==REF and os.environ.get('GITHUB_EVENT_NAME')=='push','Wrong isolated paired event')
 check(git(root,'rev-parse','HEAD')==os.environ['GITHUB_SHA'] and git(root,'rev-list','--parents','-n','1','HEAD').split()[1:]==[BASE] and git(root,'rev-parse',BASE+'^{tree}')==BASE_TREE,'Wrong paired source parent')
 check(git(root,'ls-remote','--exit-code','origin','refs/heads/main-build-testing').split()[0]==BASE,'Protected main advanced')
 check(not git(root,'status','--porcelain') and not os.path.lexists(root/'local.properties'),'Dirty/private checkout')
 head,old=icon.leaves('HEAD'),icon.leaves(BASE)
 check(all(p not in old and head.get(p,('',))[0]=='100644' for p in PILOT) and icon.tree_hash({k:v for k,v in head.items() if k not in PILOT})==SOURCE,'Guarded icon source tree differs')
 icon.marker(root);icon.source_manifest(root)
 return root
def metadata():
 token=os.environ.get('PUBLIC_ARTIFACT_READ_TOKEN','');check(token,'Missing read-only token')
 class NoRedirect(urllib.request.HTTPRedirectHandler):
  def redirect_request(self,*a,**k):return None
 opener=urllib.request.build_opener(NoRedirect())
 def get(path):
  q=urllib.request.Request('https://api.github.com/repos/'+REPO+'/actions/'+path,headers={'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28'})
  with opener.open(q,timeout=20) as r:b=r.read(1024**2+1);check(len(b)<=1024**2,'Metadata bound');return json.loads(b)
 run=get('runs/'+str(RUN))
 check(run['id']==RUN and run['head_sha']==BASE and run['workflow_id']==418653248 and run['run_attempt']==1 and run['head_branch']=='main-build-testing' and run['event']=='push' and run['status']=='completed' and run['conclusion']=='success' and run['repository']['id']==run['head_repository']['id']==1400738910,'Wrong successful protected run')
 for aid,name,size,digest,expiry in ARTIFACTS.values():
  a=get('artifacts/'+str(aid));w=a['workflow_run']
  check(a['id']==aid and a['name']==name and a['size_in_bytes']==size and a['digest']=='sha256:'+digest and a['expired'] is False and a['expires_at']==expiry and w['id']==RUN and w['head_sha']==BASE and w['head_branch']=='main-build-testing' and w['repository_id']==w['head_repository_id']==1400738910,'Wrong immutable public media')
  check(datetime.datetime.fromisoformat(expiry.replace('Z','+00:00'))-datetime.datetime.now(datetime.timezone.utc)>=datetime.timedelta(minutes=45),'Public media expiry too close')
 prior=get('runs/53293989492');job=get('jobs/165044563556')
 check(prior['id']==53293989492 and prior['head_sha']=='92548967eb5247854b2ad0f0df60458a124e98e6' and prior['head_branch']=='research/material-icon-paired-full-20270102' and prior['run_attempt']==1 and prior['status']=='completed' and prior['conclusion']=='failure' and prior['repository']['id']==prior['head_repository']['id']==1400738910,'Prior icon failure evidence missing')
 check(job['id']==165044563556 and job['run_id']==prior['id'] and job['run_attempt']==1 and job['head_sha']==prior['head_sha'] and job['status']=='completed' and job['conclusion']=='failure','Prior icon failure job mismatch')
 print('Exact current protected public Media3 metadata and prior icon failure admitted.')
def local(args,env,cwd,scratch,label,timeout=60,cap=2*1024**2,input_bytes=None):
 out=scratch/(label+'.stdout');err=scratch/(label+'.stderr');start=time.monotonic()
 with out.open('xb') as stdout,err.open('xb') as stderr:
  proc=subprocess.Popen([str(x) for x in args],cwd=cwd,env=env,stdout=stdout,stderr=stderr,stdin=subprocess.PIPE if input_bytes is not None else subprocess.DEVNULL,start_new_session=True)
  try:
   if input_bytes is not None:
    check(len(input_bytes)<=2*1024**2,'Tool input bound');proc.communicate(input=input_bytes,timeout=timeout)
   else:
    while proc.poll() is None:
     check(time.monotonic()-start<=timeout and out.stat().st_size<=cap and err.stat().st_size<=cap,'Tool execution bound');time.sleep(.2)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 check(proc.returncode==0 and out.stat().st_size<=cap and err.stat().st_size<=cap,'Pair tool failed: '+label)
 return out.read_bytes()
def env_for(scratch,java,sdk):
 for n in ('home','gradle','tmp','cargo','home/.android','gradle/init.d','cargo/bin'):(scratch/n).mkdir(mode=0o700)
 return dict(HOME=str(scratch/'home'),JAVA_HOME=str(java),ANDROID_HOME=str(sdk),ANDROID_SDK_ROOT=str(sdk),ANDROID_USER_HOME=str(scratch/'home/.android'),
  GRADLE_USER_HOME=str(scratch/'gradle'),TMPDIR=str(scratch/'tmp'),CARGO_HOME=str(scratch/'cargo'),RUSTUP_HOME='/home/runner/.rustup',GITHUB_ACTIONS='true',LANG='C.UTF-8',
  JAVA_TOOL_OPTIONS=f"-Duser.home={scratch/'home'} -Djava.io.tmpdir={scratch/'tmp'}",PATH=f"{scratch/'cargo/bin'}:/home/runner/.cargo/bin:{java}/bin:{sdk}/build-tools/36.0.0:/usr/bin:/bin")
def sdk_tools(root,env,scratch):
 java=P(env['JAVA_HOME']);sdk=P(env['ANDROID_HOME'])
 v=local([java/'bin/java','-version'],env,root,scratch,'java-version',30) # java writes stderr; verify separately
 j=(scratch/'java-version.stderr').read_text();check('Temurin-27.0.1.1+4' in j,'Exact Java runtime missing')
 for path,revision in ((sdk/'ndk/28.2.13676358/source.properties','28.2.13676358'),(sdk/'cmake/3.22.1/source.properties','3.22.1')):
  check(path.is_file() and re.search(r'^Pkg\.Revision\s*=\s*'+re.escape(revision)+r'\s*$',path.read_text(),re.M),'Exact native toolchain missing')
 check((sdk/'platforms/android-37.1/android.jar').is_file() and (sdk/'build-tools/36.0.0/apksigner').is_file(),'Exact Android SDK missing')
 wrapper=(root/'gradle/wrapper/gradle-wrapper.properties').read_text().splitlines();check('distributionSha256Sum=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b' in wrapper and any(x.startswith('distributionUrl=') and x.endswith('/gradle-9.9.4-bin.zip') for x in wrapper),'Wrong wrapper pin')
def prepare(root,scratch,java,sdk):
 p=scratch/'public-tools';p.mkdir(mode=0o700);env=env_for(p,java,sdk);sdk_tools(root,env,p)
 local(['/home/runner/.cargo/bin/rustup','target','add','aarch64-linux-android'],env,root,p,'rust-target',180)
 local(['/bin/bash',root/'scripts/ci/ensure-cargo-ndk.sh'],env,root,p,'cargo-ndk-install',420,MAX_LOG)
 check(local(['cargo','ndk','--version'],env,root,p,'cargo-ndk-version').strip()==b'cargo-ndk 4.1.2','Wrong Cargo NDK')
 rust=local(['rustc','--version','--verbose'],env,root,p,'rust-version')
 check(rust.startswith(b'rustc ') and b'host: x86_64-unknown-linux-gnu' in rust,'Wrong Rust toolchain')
 key=p/'home/.android/debug.keystore';check(not os.path.lexists(key),'Existing signer')
 keytool=java/'bin/keytool'
 local([keytool,'-genkeypair','-keystore',key,'-storetype','PKCS12','-storepass','android','-keypass','android','-alias','androiddebugkey','-dname','CN=Android Debug,O=Android,C=US','-keyalg','RSA','-keysize','2048','-validity','10000'],env,root,p,'signer',60)
 check(key.is_file() and key==key.resolve() and stat.S_IMODE(key.stat().st_mode)==0o600,'Signer mode')
 cert=local([keytool,'-exportcert','-keystore',key,'-storepass','android','-alias','androiddebugkey'],env,root,p,'cert')
 check(100<len(cert)<16384,'Certificate extent')
 binary=contract.regular(p/'cargo/bin/cargo-ndk',64*1024**2)
 return key,hashlib.sha256(cert).hexdigest(),binary,rust
def install_media(root,transport,env,scratch):
 ui=transport/'ui/media3-ui-1.11.1.aar';exo=transport/'exo'
 icon.no_links(transport)
 check(set(p.name for p in (transport/'ui').iterdir())=={ui.name} and sha(ui)==UI,'Current UI payload mismatch')
 expected={}
 for line in (root/'tools/media3/official-exoplayer/publication.sha256').read_text().splitlines():
  m=re.fullmatch(r'([a-f0-9]{64})  ([a-z0-9.-]+)',line);check(m is not None and m[2] not in expected,'Wrong pinned Exo manifest');expected[m[2]]=m[1]
 check(len(expected)==4 and set(p.name for p in (exo/GAV).iterdir())==set(expected),'Wrong Exo transport')
 for n,h in expected.items():check(sha(exo/GAV/n)==h,'Exo public member mismatch')
 target=root/'tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar'
 check(target.parent==target.parent.resolve(strict=True) and not os.path.lexists(target),'Unexpected UI destination')
 with target.open('xb') as f:f.write(ui.read_bytes())
 local(['/usr/bin/python3',root/'tools/media3/official-exoplayer/verify-publication.py','--install',exo,root/'tools/media3/repository'],env,root,scratch,'exo-install')
 check(sha(target)==UI and not git(root,'status','--porcelain'),'Public media changed source')
def markers(text,prefix):
 return [json.loads(l[len(prefix):]) for l in text.splitlines() if l.startswith(prefix)]
def single(text,prefix):
 rows=markers(text,prefix);check(len(rows)==1,'Missing unique pair receipt');return rows[0]
def sentry_skip(text):
 lines=text.splitlines();hits=[i for i,l in enumerate(lines) if l=='> Task '+UPLOAD]
 check(len(hits)==1,'Missing Sentry task event')
 i=hits[0];end=next((k for k in range(i+1,min(len(lines),i+64)) if lines[k].startswith('> Task ')),min(len(lines),i+64))
 check(lines[i+1:end].count('> skipping upload.')==1,'Sentry no-upload not proven')
def run_pair(root,control,scratch,env,mode):
 guard=control/'scripts/gradle/icon-pair-full.init.gradle'
 flags=['--no-daemon','--no-build-cache','--no-configuration-cache','--max-workers=2','--console=plain','--stacktrace','--profile','--info',
 '-Dorg.gradle.vfs.watch=false','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
 '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC','-Pnuvio.android.distribution=full','-Pnuvio.ios.distribution=appstore','-Pnuvio.icon.subset='+mode,
 '--project-cache-dir',str(scratch/'project'),'-I',str(guard),'-Dnuvio.icon.moduleTasks='+','.join(sorted(contract.MODULE_TASKS)),'-Dnuvio.icon.offGraph='+','.join(contract.OFF_GRAPH)]
 log=scratch/'gradle.stdout';err=scratch/'gradle.stderr';start=time.monotonic()
 with log.open('xb') as out,err.open('xb') as stderr:
  proc=subprocess.Popen([str(root/'gradlew'),*flags,*PAIR],cwd=root,env=env,stdout=out,stderr=stderr,start_new_session=True)
  try:
   while proc.poll() is None:
    check(time.monotonic()-start<1800 and log.stat().st_size+err.stat().st_size<=MAX_LOG,'Pair Gradle bound');disk(scratch,5);time.sleep(1)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 check(log.stat().st_size+err.stat().st_size<=MAX_LOG,'Pair log bound')
 text=log.read_text(encoding='utf-8',errors='replace')
 if proc.returncode!=0:
  errtext=err.read_text(encoding='utf-8',errors='replace')
  # Fixed categories only; no raw lines, paths, credentials or runtime values.
  cats=[k for k,pattern in icon.CATEGORIES if re.search(pattern,text+'\n'+errtext)]
  print('ICON_PAIR_FAILURE '+json.dumps({'mode':mode,'categories':sorted(set(cats) or {'UNCLASSIFIED'}),'observed_task_count':len(markers(text,'ICON_PAIR_TASK='))}),flush=True)
  raise ValueError('Pair Gradle invocation failed')
 check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Gradle success not proved')
 sentry_skip(text)
 check(text.splitlines().count('ICON_PAIR_COMPOSE_CONFIG=androidCompileClasspath')==1,'Exact KMP compile configuration not proved')
 graph=single(text,'ICON_PAIR_GRAPH=');task_rows=markers(text,'ICON_PAIR_TASK=')
 needed={COMPILE,APP_COMPILE,R8,':androidApp:packageFullBenchmarkRelease',':baselineProfile:compileFullBenchmarkReleaseKotlin',':baselineProfile:packageFullBenchmarkRelease'}
 if mode=='on':needed|={':materialIconsSubset:compileAndroidMain',':materialIconsSubset:extractSelectedMaterialIcons'}
 check(len(task_rows)==len(needed) and {r['task'] for r in task_rows}==needed,'Missing fresh pair tasks')
 check(all(set(r)=={'task','executed','ms','destination'} and r['executed'] is True and type(r['ms']) is int and r['ms']>=0 for r in task_rows),'Invalid task timing evidence')
 return graph,{r['task']:r for r in task_rows},single(text,'ICON_PAIR_DEPENDENCIES='),single(text,'ICON_PAIR_EXTERNAL_ARTIFACTS='),round((time.monotonic()-start)*1000)
def class_path(root,row):
 rel=row['destination'];check(type(rel) is str and rel and not P(rel).is_absolute() and '..' not in P(rel).parts,'Bad compiler destination')
 p=root/rel;check(p==p.resolve(strict=True) and p.is_relative_to(root),'Compiler destination escape')
 return p
def apk_policy(root,app,test,env,scratch,cert):
 sdk=P(env['ANDROID_HOME']);analyzer=(sdk/'cmdline-tools/latest/bin/apkanalyzer').resolve(strict=True);signer=(sdk/'build-tools/36.0.0/apksigner').resolve(strict=True)
 check(analyzer.is_relative_to(sdk) and signer.is_relative_to(sdk),'Official APK tools missing')
 for apk,role,expected in ((app,'app','com.nuvio.media.benchmark'),(test,'test','com.nuvio.android.baselineprofile')):
  x=local([signer,'verify','--verbose','--print-certs',apk],env,root,scratch,role+'-signature',90).decode()
  digests=[m[1].lower() for line in x.splitlines() if (m:=re.fullmatch(r'Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})',line))]
  check(digests==[cert] and 'Verified using v2 scheme (APK Signature Scheme v2): true' in x,'Same signer not proven')
  check(local([analyzer,'manifest','application-id',apk],env,root,scratch,role+'-id').strip()==expected.encode(),'APK application identity mismatch')
 raw=local([analyzer,'manifest','print',app],env,root,scratch,'app-manifest')
 m=ET.fromstring(raw);n=m.find('application');check(n is not None,'Missing app manifest')
 profile=n.findall('profileable');check(len(profile)==1 and profile[0].get(ANDROID+'shell')=='true','Missing shell profileable')
 check(local([analyzer,'manifest','debuggable',app],env,root,scratch,'debuggable').strip()==b'false','Optimized APK debuggable')
 local(['/usr/bin/python3',root/'scripts/ci/verify-sentry-environment.py','benchmark'],env,root,scratch,'sentry-policy',input_bytes=raw)
 local(['/bin/bash',root/'tools/media3/official-exoplayer/verify-apk-notices.sh',app],env,root,scratch,'media-notices')
 t=ET.fromstring(local([analyzer,'manifest','print',test],env,root,scratch,'test-manifest'));inst=t.findall('instrumentation')
 check(len(inst)==1 and inst[0].get(ANDROID+'targetPackage')=='com.nuvio.media.benchmark','Wrong instrumentation target')
 with zipfile.ZipFile(app) as z:
  abis={n.split('/')[1] for n in z.namelist() if n.startswith('lib/') and len(n.split('/'))>=3};check(abis=={'arm64-v8a'},'Wrong Full ABI')
def disk(scratch,minimum=5):
 check(shutil.disk_usage(scratch).free>=minimum*1024**3,'Pair disk headroom below bound')
def copy_proof(root,out):
 out.mkdir(mode=0o700)
 paths={'app.apk':root/'androidApp/build/outputs/apk/full/benchmarkRelease/androidApp-full-arm64-v8a-benchmarkRelease.apk','test.apk':root/'baselineProfile/build/outputs/apk/full/benchmarkRelease/baselineProfile-full-benchmarkRelease.apk','mapping.txt':root/'androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt'}
 for name,p in paths.items():
  p=contract.regular(p,512*1024**2)
  if name.endswith('.apk'):check(list(p.parent.rglob('*.apk'))==[p],'Unexpected extra APK')
  q=out/name
  with p.open('rb') as a,q.open('xb') as b:shutil.copyfileobj(a,b,1024**2)
  check(sha(q)==sha(p),'Pair evidence copy mismatch')
 return out
def arm(control,scratch,transport,java,sdk,key,cert,cargo_binary,rust,mode):
 disk(scratch)
 root=scratch/('worktree-'+mode);role=scratch/('state-'+mode);role.mkdir(mode=0o700)
 check(not os.path.lexists(root),'Stale pair worktree')
 git(control,'worktree','add','--detach',str(root),git(control,'rev-parse','HEAD'));icon.no_links(root,True)
 check(git(root,'rev-parse','HEAD')==git(control,'rev-parse','HEAD') and not git(root,'status','--porcelain'),'Wrong clean worktree')
 for n in ('composeApp/build','androidApp/build','baselineProfile/build','materialIconsSubset/build','native/target'):
  check(not os.path.lexists(root/n),'Shared or stale build state')
 env=env_for(role,java,sdk);shutil.copyfile(root/'.github/gradle/maven-central-mirror.init.gradle',role/'gradle/init.d/00-maven-central-mirror.init.gradle')
 local_key=role/'home/.android/debug.keystore';shutil.copyfile(key,local_key);os.chmod(local_key,0o600);check(sha(local_key)==sha(key),'Local signer bytes drift')
 tool=role/'cargo/bin/cargo-ndk';shutil.copyfile(cargo_binary,tool);os.chmod(tool,0o700);check(sha(tool)==sha(cargo_binary),'Native tool drift')
 check(local(['rustc','--version','--verbose'],env,root,role,'rust')==rust and local(['cargo','ndk','--version'],env,root,role,'cargo-ndk').strip()==b'cargo-ndk 4.1.2','Rust environment mismatch')
 install_media(root,transport,env,role)
 create_fixture(root,'a')
 try:
  icon.no_links(root,True);verify_fixture(root,'a')
  start=time.monotonic();graph,tasks,nodes,artifacts,wall=run_pair(root,control,role,env,mode)
  verify_fixture(root,'a');check(not git(root,'status','--porcelain'),'Pair source drift')
  classes={k:contract.class_inventory(class_path(root,tasks[t])) for k,t in {'compose':COMPILE,'android':APP_COMPILE}.items()}
  if mode=='on':
   expected=icon.source_manifest(root);icon.exact_sources(root/'materialIconsSubset/build/generated/nuvio/materialIcons',expected)
   icon.exact_classes(class_path(root,tasks[':materialIconsSubset:compileAndroidMain']),expected);icon.marker(root)
  else:check(not os.path.lexists(root/'materialIconsSubset/build'),'Default-off icon module executed')
  evidence=copy_proof(root,scratch/('evidence-'+mode));apk_policy(root,evidence/'app.apk',evidence/'test.apk',env,role,cert)
  check(sha(local_key)==sha(key),'Ephemeral signer drift')
  summary={'mode':mode,'gradle_ms':wall,'task_ms':{t:r['ms'] for t,r in tasks.items()},'class_files':{k:len(v) for k,v in classes.items()}}
  print('ICON_PAIR_ARM '+json.dumps(summary,sort_keys=True,separators=(',',':')),flush=True)
  return graph,nodes,artifacts,classes,evidence,summary
 finally:
  (root/'local.properties').unlink(missing_ok=True)
  # Exact owned transient worktree/state only; independent second arm never inherits task/cache state.
  check(root.parent==role.parent==scratch and root!=role and root==root.resolve() and role==role.resolve(),'Wrong cleanup owner')
  git(control,'worktree','remove','--force',str(root));shutil.rmtree(role)
def main():
 root=root_admit();os.umask(0o077);scratch=P(os.environ['RUNNER_TEMP']).resolve(strict=True)/'nuvio-icon-paired-full'
 check(not os.path.lexists(scratch),'Stale pair scratch');scratch.mkdir(mode=0o700)
 transport=P(os.environ['RUNNER_TEMP']).resolve(strict=True)/'nuvio-icon-pair-inputs';check(transport.is_dir() and transport==transport.resolve(),'Missing public transport')
 java=P(os.environ['JAVA_HOME']).resolve(strict=True);sdk=P(os.environ['ANDROID_HOME']).resolve(strict=True)
 signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
 key,cert,cargo_binary,rust=prepare(root,scratch,java,sdk)
 a=arm(root,scratch,transport,java,sdk,key,cert,cargo_binary,rust,'off')
 b=arm(root,scratch,transport,java,sdk,key,cert,cargo_binary,rust,'on')
 check(contract.graphs(a[0],b[0]) and contract.dependency_cut(a[1],b[1]) and contract.external_artifacts(a[2],b[2]),'Dependency/graph pair mismatch')
 check(a[3]==b[3],'Consumer class/module payload mismatch')
 x,y=a[4],b[4];proof=contract.compare_payload(x/'app.apk',y/'app.apk',x/'mapping.txt',y/'mapping.txt',x/'test.apk',y/'test.apk')
 print('ICON_PAIR_FULL_PROOF '+json.dumps({'parity':proof,'consumer_classes_exact':True,'dependency_cut_exact':True,'same_signer':True,'apk_raw_equal':sha(x/'app.apk')==sha(y/'app.apk'),'off':a[5],'on':b[5],'order_confounded':True,'default_off':True},sort_keys=True,separators=(',',':')),flush=True)
if __name__=='__main__':
 check(len(sys.argv)==2 and sys.argv[1] in ('admit','metadata','compile'),'Exact command')
 {'admit':root_admit,'metadata':metadata,'compile':main}[sys.argv[1]]()
