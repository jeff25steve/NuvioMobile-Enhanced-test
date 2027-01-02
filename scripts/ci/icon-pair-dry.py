#!/usr/bin/env python3
"""Separate dry-only icon graph diagnosis, never actual app/host/native/R8 execution."""
import importlib.util,json,os,pathlib,re,shutil,signal,subprocess,sys,time
sys.dont_write_bytecode=True
P=pathlib.Path
ROOT=P(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('pair',ROOT/'scripts/ci/icon-pair-full.py')
base=importlib.util.module_from_spec(spec);spec.loader.exec_module(base)
from stage_b_contract import create_fixture,verify_fixture
from icon_pair_contract import OFF_GRAPH,MODULE,MODULE_TASKS
STAGES=['invocation','settings','graph','compiler','kmp','sentry']
CODES={'invocation','context','source','graph_inventory','graph_delta','compiler_task','compiler_reference_index','compiler_incremental','compiler_input_evaluation','kmp_target','kmp_provider','kmp_configuration','kmp_resolution','r8_task','sentry_extension','sentry_authorization'}|{f'sentry_property_{i}' for i in range(7)}
EXCEPTIONS={'GradleException','UnknownPropertyException','MissingMethodException','NoSuchElementException','IllegalStateException','InvalidUserDataException','ScriptCompilationException','ResolveException','OutOfMemoryError','UnsupportedOperationException','TaskExecutionException'}
BRACKETS={':androidApp:configureCMakeRelWithDebInfo[arm64-v8a]',':androidApp:buildCMakeRelWithDebInfo[arm64-v8a]'}
CAP=16*1024**2
def need(ok):
 if not ok:raise ValueError('Icon dry diagnostic rejected')
def task_id(s):return type(s) is str and (s in BRACKETS or bool(re.fullmatch(r':[A-Za-z0-9_:-]{1,160}',s)))
def diagnose(text,code,mode):
 need(mode in ('off','on') and len(text)<=CAP)
 lines=text.splitlines();need(len(lines)<=250000)
 stages=[m[1] for l in lines if (m:=re.fullmatch(r'ICON_DRY_STAGE=([a-z_]{1,32})',l))]
 need(stages==STAGES[:len(stages)])
 rejected=[l.split('=',1)[1] for l in lines if l.startswith('ICON_DRY_REJECT=')]
 need(len(rejected)<=1 and all(x in CODES for x in rejected))
 gs=[tuple(map(int,m.groups())) for l in lines if (m:=re.fullmatch(r'ICON_DRY_GRAPH=([0-9]{1,3}),([0-9]{1,3}),([0-9]{1,3})',l))]
 need(len(gs)<=1)
 missing=[int(m[1]) for l in lines if (m:=re.fullmatch(r'ICON_DRY_MISSING=([0-9]{1,3})',l))]
 mod=[m[1] for l in lines if (m:=re.fullmatch(r'ICON_DRY_MODULE=(:materialIconsSubset:[A-Za-z0-9_]{1,100})',l))]
 extra=[m[1] for l in lines if (m:=re.fullmatch(r'ICON_DRY_EXTRA_SHA=([0-9a-f]{64})',l))]
 need(len(missing)+len(mod)+len(extra)<=32 and len(missing)==len(set(missing)) and len(mod)==len(set(mod)) and len(extra)==len(set(extra)) and all(0<=i<len(OFF_GRAPH) for i in missing) and all(t[len(MODULE):] in MODULE_TASKS for t in mod))
 cats=set();exc=set()
 for line in lines:
  for k,pat in base.icon.CATEGORIES:
   if re.search(pat,line):cats.add(k)
  for e in EXCEPTIONS:
   if re.search(r'(?<![A-Za-z0-9_])'+e+r'(?![A-Za-z0-9_])',line):exc.add(e)
 result={'mode':mode,'stage':stages[-1] if stages else 'before_invocation','code':rejected[0] if rejected else ('none' if code==0 else 'configuration_or_process_failure'),
  'graph':list(gs[0]) if gs else [],'missing':[OFF_GRAPH[i] for i in missing],'moduleTasks':mod,'extraHashes':extra,'categories':sorted(cats),'exceptionClasses':sorted(exc)}
 if code==0:
  expected=sorted(OFF_GRAPH+mod)
  need(not rejected and stages==STAGES and gs==[(len(expected),0,len(mod))] and not missing and not extra and lines.count('ICON_DRY_ADMITTED='+str(len(expected)))==1)
  if mode=='off':need(not mod)
  else:need({MODULE+'compileAndroidMain',MODULE+'extractSelectedMaterialIcons'}<=set(mod))
  skipped=[l[:-8] for l in lines if l.endswith(' SKIPPED') and task_id(l[:-8])]
  need(sorted(skipped)==expected and not any(l.startswith('> Task ') and task_id(l.split(' ',2)[-1].split(' ')[0]) and not l.startswith('> Task :buildSrc:') for l in lines))
 return result
def dry(control,scratch,transport,java,sdk,mode,key):
 root=scratch/('worktree-'+mode);role=scratch/('state-'+mode);role.mkdir(mode=0o700)
 base.git(control,'worktree','add','--detach',str(root),base.git(control,'rev-parse','HEAD'));base.icon.no_links(root,True)
 need(base.git(root,'rev-parse','HEAD')==base.git(control,'rev-parse','HEAD') and not base.git(root,'status','--porcelain'))
 for n in ('composeApp/build','androidApp/build','baselineProfile/build','materialIconsSubset/build','native/target'):
  need(not os.path.lexists(root/n))
 env=base.env_for(role,java,sdk);shutil.copyfile(root/'.github/gradle/maven-central-mirror.init.gradle',role/'gradle/init.d/00-maven-central-mirror.init.gradle')
 local_key=role/'home/.android/debug.keystore';shutil.copyfile(key,local_key);os.chmod(local_key,0o600);need(base.sha(local_key)==base.sha(key))
 base.install_media(root,transport,env,role)
 create_fixture(root,'a')
 try:
  base.icon.no_links(root,True);verify_fixture(root,'a')
  argv=[str(root/'gradlew'),'--no-daemon','--no-build-cache','--no-configuration-cache','--max-workers=2','--console=plain','--stacktrace','--profile','--info',
   '-Dorg.gradle.vfs.watch=false','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
   '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC','-Pnuvio.android.distribution=full','-Pnuvio.ios.distribution=appstore','-Pnuvio.icon.subset='+mode,
   '--dry-run','--project-cache-dir',str(role/'project'),'-I',str(control/'scripts/gradle/icon-pair-full.init.gradle'),
   '-Dnuvio.icon.root='+str(root),'-Dnuvio.icon.project='+str(role/'project'),'-Dnuvio.icon.moduleTasks='+','.join(sorted(MODULE_TASKS)),'-Dnuvio.icon.offGraph='+','.join(OFF_GRAPH),*base.PAIR]
  log=role/'dry.log';start=time.monotonic()
  with log.open('xb') as f:
   proc=subprocess.Popen(argv,cwd=root,env=env,stdout=f,stderr=subprocess.STDOUT,start_new_session=True)
   try:
    while proc.poll() is None:
     need(time.monotonic()-start<600 and log.stat().st_size<=CAP);base.disk(role,5);time.sleep(.25)
   finally:
    if proc.poll() is None:
     os.killpg(proc.pid,signal.SIGTERM)
     try:proc.wait(15)
     except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
  need(log.stat().st_size<=CAP)
  result=diagnose(log.read_text(encoding='utf-8'),proc.returncode,mode)
  print('ICON_DRY_DIAGNOSTIC '+json.dumps(result,sort_keys=True,separators=(',',':')),flush=True)
  verify_fixture(root,'a');need(not base.git(root,'status','--porcelain'))
  for n in ('composeApp/build/classes','androidApp/build/classes','materialIconsSubset/build/classes','native/target'):
   need(not os.path.lexists(root/n))
  for owner in ('androidApp/build','baselineProfile/build','composeApp/build','materialIconsSubset/build'):
   need(not any(p.is_file() and p.suffix in ('.apk','.so') for p in (root/owner).rglob('*')))
  return proc.returncode==0
 finally:
  (root/'local.properties').unlink(missing_ok=True)
  need(root.parent==role.parent==scratch and root!=role and root==root.resolve() and role==role.resolve())
  base.git(control,'worktree','remove','--force',str(root));shutil.rmtree(role)
def main():
 control=base.root_admit();os.umask(0o077);scratch=P(os.environ['RUNNER_TEMP']).resolve(strict=True)/'nuvio-icon-paired-dry'
 need(not os.path.lexists(scratch));scratch.mkdir(mode=0o700)
 transport=P(os.environ['RUNNER_TEMP']).resolve(strict=True)/'nuvio-icon-pair-inputs';need(transport.is_dir() and transport==transport.resolve())
 java=P(os.environ['JAVA_HOME']).resolve(strict=True);sdk=P(os.environ['ANDROID_HOME']).resolve(strict=True)
 tools=scratch/'public-tools';tools.mkdir(mode=0o700);env=base.env_for(tools,java,sdk);base.sdk_tools(control,env,tools)
 # No cargo-ndk install or actual task required. Same local synthetic debug signer.
 key=tools/'home/.android/debug.keystore'
 base.local([java/'bin/keytool','-genkeypair','-keystore',key,'-storetype','PKCS12','-storepass','android','-keypass','android','-alias','androiddebugkey','-dname','CN=Android Debug,O=Android,C=US','-keyalg','RSA','-keysize','2048','-validity','10000'],env,control,tools,'signer',60)
 need(key.is_file() and key==key.resolve())
 signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
 first=dry(control,scratch,transport,java,sdk,'off',key)
 if not first:raise ValueError('Icon OFF dry graph not admitted')
 second=dry(control,scratch,transport,java,sdk,'on',key)
 need(second)
 print('ICON_DRY_PAIR_PASS: exact OFF and ON skipped graph; no app compiler/native/R8/package execution; default OFF.',flush=True)
if __name__=='__main__':main()
