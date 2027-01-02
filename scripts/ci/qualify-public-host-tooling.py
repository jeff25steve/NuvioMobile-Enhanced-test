#!/usr/bin/env python3
"""Read-only checks for isolated actual host Tooling witness; no upload or cache transfer."""
import hashlib,importlib.util,json,os,pathlib,re,signal,stat,subprocess,sys,time,xml.etree.ElementTree as ET
P=pathlib.Path
BASE='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
BASE_TREE='5299bfe541abe41c99779e9d6f7d9fa228283c02'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/public-host-tooling-witness-20270102'
ADDED={
 '.github/workflows/research-public-host-tooling-witness.yml',
 'scripts/ci/PublicHostToolingLauncher.java','scripts/ci/public-host-cache-witness.py',
 'scripts/ci/public-host-tooling-role.py','scripts/gradle/host-tooling-passive-witness.init.gradle',
 'scripts/tests/PublicHostToolingLauncherTest.java','scripts/tests/test-public-host-cache-witness.py',
 'scripts/ci/public_host_media_admission.py','scripts/ci/download-public-host-media.py',
 'scripts/ci/qualify-public-host-tooling.py','scripts/tests/test-qualify-public-host-tooling.py',
}
APP='590d149d34c3ac1ecb970ea8b76c50ccb9eace73567482c857c2b1c17b6ee313'
BUILD='a9f6e6fb01d7260ea95c8f68cb5d1c74ed3d4aa4da6fed6a6e02183f84967099'
TASK=':composeApp:compileAndroidMain'
HOST=':composeApp:testAndroidHostTest'
JVM='-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'
KOTLIN='-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'
MAX_LOG=32*1024**2
CREDENTIALS={'SIGNING_KEY_ALIAS', 'RELEASE_PROPERTIES_BASE64', 'NUVIO_LOCAL_PROPERTIES_BASE64', 'ACTIONS_ID_TOKEN_REQUEST_TOKEN', 'SENTRY_ORG', 'ACTIONS_ID_TOKEN_REQUEST_URL', 'KEYSTORE_PASSWORD', 'ACTIONS_RESULTS_URL', 'KEY_PASSWORD', 'PUBLIC_ARTIFACT_READ_TOKEN', 'NUVIO_RELEASE_KEYSTORE_BASE64', 'ACTIONS_CACHE_URL', 'GH_TOKEN', 'SENTRY_AUTH_TOKEN', 'SENTRY_PROJECT', 'GITHUB_TOKEN', 'RELEASE_KEYSTORE_BASE64', 'GRADLE_ENCRYPTION_KEY', 'LOCAL_PROPERTIES_BASE64', 'ACTIONS_RUNTIME_TOKEN', 'ACTIONS_RUNTIME_URL', 'NUVIO_RELEASE_STORE_FILE'}
def need(ok,msg):
 if not ok:raise ValueError(msg)
def sha(b):return hashlib.sha256(b).hexdigest()
def git(*a):return subprocess.check_output(['git',*a],timeout=30)
def canonical(p):
 p=P(p).absolute();need(p==p.resolve(strict=True),'Linked path');return p
def no_links(root):
 root=canonical(root);n=0
 for d,dirs,files in os.walk(root,followlinks=False):
  for name in dirs+files:
   p=P(d)/name;st=p.lstat();n+=1
   need(n<=100000 and not stat.S_ISLNK(st.st_mode) and (stat.S_ISDIR(st.st_mode) or stat.S_ISREG(st.st_mode)),'Linked/special checkout path')
  if P(d)==root and '.git' in dirs:dirs.remove('.git')
def context():
 e=os.environ;root=canonical(e['GITHUB_WORKSPACE'])
 need(e.get('GITHUB_ACTIONS')=='true' and e.get('GITHUB_REPOSITORY')==REPO and e.get('GITHUB_REF')==REF and e.get('GITHUB_EVENT_NAME')=='push' and e.get('GITHUB_RUN_ATTEMPT')=='1' and P.cwd().resolve()==root,'Wrong research context')
 return root
def admit():
 root=context();no_links(root)
 need(git('rev-parse','HEAD').decode().strip()==os.environ['GITHUB_SHA'] and git('rev-list','--parents','-n','1','HEAD').decode().split()[1:]==[BASE] and git('rev-parse',BASE+'^{tree}').decode().strip()==BASE_TREE,'Wrong exact protected source')
 changes=git('diff-tree','--no-commit-id','--name-status','-r','-z','--no-renames',BASE,'HEAD').split(b'\0')
 need(changes[-1]==b'' and len(changes)==2*len(ADDED)+1 and all(changes[i]==b'A' for i in range(0,len(changes)-1,2)) and {changes[i].decode() for i in range(1,len(changes)-1,2)}==ADDED,'Unexpected source change')
 for p in ADDED:
  line=git('ls-tree','HEAD','--',p).split(b'\t',1)[0].split()
  need(len(line)==3 and line[0:2]==[b'100644',b'blob'],'Wrong research path mode')
 need(not git('status','--porcelain').strip() and not os.path.lexists(root/'local.properties'),'Dirty/private checkout')
 for p in ('composeApp/build','androidApp/build','baselineProfile/build','buildSrc/build'):
  need(not os.path.lexists(root/p),'Unexpected prior build output')
 print('Exact protected public host source admitted.')
def reports(path,count,skips,digest):
 root=canonical(path);rows={};total=0
 for f in sorted(root.glob('TEST-*.xml')):
  need(f==f.resolve() and f.is_file() and f.stat().st_nlink==1 and f.stat().st_size<=32*1024**2,'Invalid JUnit report')
  raw=f.read_bytes();total+=len(raw);need(total<=256*1024**2 and b'<!DOCTYPE' not in raw.upper() and b'<!ENTITY' not in raw.upper(),'Unsafe/large JUnit XML')
  xml=ET.fromstring(raw)
  for c in xml.iter('testcase'):
   identity=c.get('classname','')+'#'+c.get('name','')
   need(c.get('classname') and c.get('name') and not any(x in identity for x in ('\t','\r','\n')) and identity not in rows,'Duplicate/malformed testcase')
   children={x.tag for x in c}
   need(not children.intersection({'failure','error','flakyFailure','flakyError','rerunFailure','rerunError'}),'Nonpassing testcase')
   rows[identity]='SKIP' if 'skipped' in children else 'PASS'
   need(len(rows)<=10000,'JUnit testcase bound')
 out=''.join(k+'\t'+rows[k]+'\n' for k in sorted(rows)).encode()
 need(len(rows)==count and sum(v=='SKIP' for v in rows.values())==skips and sha(out)==digest,'Exact host method inventory drift')
 return {'tests':count,'skips':skips,'sha256':digest}
def check_host_logs(host,build):
 def read(p):
  p=canonical(p);need(p.is_file() and p.stat().st_size<=MAX_LOG,'Host log bound');return p.read_text(errors='replace')
 h=read(host);b=read(build)
 need(h.splitlines().count('NUVIO_HOST_TASK_OUTCOME=SUCCESS')==1 and h.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in h,'Fresh host outcome not proved')
 test_lines=[l for l in b.splitlines() if re.fullmatch(r'> Task :test(?: [A-Z-]+)?',l)]
 need(bool(test_lines) and all(l=='> Task :test' for l in test_lines) and b.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in b,'Fresh BuildSrc test outcome not proved')
def load_role():
 sys.dont_write_bytecode=True
 spec=importlib.util.spec_from_file_location('host_role',P(__file__).with_name('public-host-tooling-role.py'))
 role=importlib.util.module_from_spec(spec);spec.loader.exec_module(role);return role
def cli_parity(root,temp,expected_key):
 path=temp/'ordinary-cli-compile-parity.log'
 args=[str(root/'gradlew'),TASK,'-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore',
   '--configuration-cache','--init-script','scripts/gradle/host-test-outcome.init.gradle',
   '-Dorg.gradle.jvmargs='+JVM,'-Dorg.gradle.vfs.watch=false','-Pkotlin.daemon.jvmargs='+KOTLIN,
   '--max-workers=2','--configure-on-demand','--stacktrace','--profile','--console=plain','--info']
 started=time.monotonic();failure=False
 try:
  with path.open('x') as out:
   process=subprocess.Popen(args,cwd=root,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
   try:
    while process.poll() is None:
     if time.monotonic()-started>120 or path.stat().st_size>MAX_LOG:failure=True;break
     time.sleep(0.5)
   finally:
    if process.poll() is None:
     os.killpg(process.pid,signal.SIGTERM)
     try:process.wait(10)
     except subprocess.TimeoutExpired:os.killpg(process.pid,signal.SIGKILL);process.wait()
  need(not failure and process.returncode==0 and path.stat().st_size<=MAX_LOG,'Ordinary CLI parity unavailable')
  text=path.read_text(errors='replace');check_cli(text,expected_key)
  return round((time.monotonic()-started)*1000)
 finally:
  if path.exists():path.unlink()
def check_cli(text,key):
 pat=re.compile(r"Build cache key for task '"+re.escape(TASK)+r"' is ([a-f0-9]{32})\Z")
 keys=[m[1] for l in text.splitlines() if (m:=pat.fullmatch(l))]
 need(keys==[key] and text.splitlines().count('> Task '+TASK+' UP-TO-DATE')==1 and
      text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text and
      not any(l.startswith('> Task '+HOST) or l.startswith('> Task :androidApp:') or l.startswith('> Task :baselineProfile:') for l in text.splitlines()),'CLI key/outcome drift or duplicate work')
def qualify():
 need(not CREDENTIALS.intersection(os.environ),'Unexpected credential environment')
 root=context();temp=canonical(P(os.environ['RUNNER_TEMP'])/'nuvio-public-host-evidence')
 check_host_logs(temp/'host.log',temp/'buildsrc.log')
 app=reports(root/'composeApp/build/test-results/testAndroidHostTest',7004,14,APP)
 build=reports(root/'buildSrc/build/test-results/test',50,0,BUILD)
 role=load_role(); witness=canonical(P(os.environ['RUNNER_TEMP'])/'nuvio-public-host-tooling-witness')
 event=role.private_json(witness/'event.json');roots=role.private_json(witness/'roots.json')
 need(type(event) is dict and set(event)=={'schema','task','key','freshStore'} and type(event['schema']) is int and event['schema']==1 and event['task']==TASK and event['freshStore'] is True and type(event['key']) is str and re.fullmatch('[a-f0-9]{32}',event['key']),'Invalid Tooling event')
 before=role.verify_role(root)
 cache=canonical(P(os.environ['GRADLE_USER_HOME'])/'caches/build-cache-1')
 entry=role.w.audit_entry(root,cache,event['key'],roots,TASK,'composeApp/build')
 ms=cli_parity(root,temp,event['key'])
 after=role.verify_role(root)
 need(before==after and entry==role.w.audit_entry(root,cache,event['key'],roots,TASK,'composeApp/build'),'Compiler outputs/cache entry changed during CLI parity')
 need(not git('status','--porcelain').strip(),'Source drift after host/CLI')
 print('PUBLIC_HOST_TOOLING_PROOF '+json.dumps({'head':os.environ['GITHUB_SHA'],'app':app,'buildSrc':build,'role':before,'stockEntry':entry,'ordinaryCliOutcome':'UP-TO-DATE','ordinaryCliMs':ms},sort_keys=True,separators=(',',':')))
if __name__=='__main__':
 signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
 try:
  need(len(sys.argv)==2 and sys.argv[1] in ('admit','qualify'),'Wrong invocation')
  {'admit':admit,'qualify':qualify}[sys.argv[1]]()
 except KeyboardInterrupt:print('PUBLIC_HOST_TOOLING_PROOF=CANCELLED');raise SystemExit(130)
 except Exception:print('PUBLIC_HOST_TOOLING_PROOF=UNAVAILABLE');raise SystemExit(2)
