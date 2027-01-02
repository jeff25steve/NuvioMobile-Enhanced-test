#!/usr/bin/env python3
"""Read-only checks for isolated actual host Tooling witness; no upload or cache transfer."""
import hashlib,importlib.util,json,os,pathlib,re,signal,stat,subprocess,sys,time,xml.etree.ElementTree as ET
P=pathlib.Path
BASE='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
BASE_TREE='5299bfe541abe41c99779e9d6f7d9fa228283c02'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/public-host-tooling-compile-20270102'
ADDED={
 '.github/workflows/research-public-host-tooling-compile-witness.yml',
 'scripts/ci/PublicHostToolingLauncher.java','scripts/ci/public-host-cache-witness.py',
 'scripts/ci/public-host-tooling-role.py','scripts/gradle/host-tooling-passive-witness.init.gradle',
 'scripts/tests/PublicHostToolingLauncherTest.java','scripts/tests/test-public-host-cache-witness.py',
 'scripts/ci/public_host_media_admission.py','scripts/ci/download-public-host-media.py',
 'scripts/ci/qualify-public-host-tooling.py','scripts/tests/test-qualify-public-host-tooling.py',
}
PRIOR_HOST={"run":53294160402,"job":165045106999,"head":"1025ae87917ae761f530a8e713b423439c38c4d7",
 "base":BASE,"hostStep":"success","baselineStep":"success","qualifierStep":"failure"}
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
def noncompiler_scope(path):
 if path==":test" or path.startswith((":buildSrc:test",":androidApp:",":baselineProfile:")):return True
 if not path.startswith(":composeApp:"):return False
 name=path.removeprefix(":composeApp:")
 return name.startswith("test") or "Test" in name or name=="generateHostAppVersionBackend"
def noncompiler_log(lines):
 return any(noncompiler_scope(m[1]) for line in lines if (m:=re.match(r"> Task (:[A-Za-z0-9_:.-]+)(?: |$)",line)))
def check_compiler_log(path):
 path=canonical(path);need(path.is_file() and path.stat().st_size<=MAX_LOG,"Compiler log bound")
 text=path.read_text(errors="replace")
 lines=text.splitlines()
 outcomes=[l for l in lines if re.fullmatch(r"> Task "+re.escape(TASK)+r"(?: [A-Z-]+)?",l)]
 need(bool(outcomes) and all(l=="> Task "+TASK for l in outcomes) and text.count("BUILD SUCCESSFUL")==1 and "BUILD FAILED" not in text and
      not noncompiler_log(lines),"Fresh compiler-only outcome not proved")
 need(lines.count("PUBLIC_HOST_TOOLING_STAGE=FRESH_COMPILER_STORE_WITNESSED")==1,"Compiler store marker missing")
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
      not noncompiler_log(text.splitlines()),'CLI key/outcome drift or duplicate work')
def qualify():
 need(not CREDENTIALS.intersection(os.environ),'Unexpected credential environment')
 root=context();temp=canonical(P(os.environ['RUNNER_TEMP'])/'nuvio-public-host-evidence')
 check_compiler_log(temp/'compile.log')
 role=load_role()
 prior=role.private_json(canonical(P(os.environ['RUNNER_TEMP'])/'nuvio-public-host-media/prior-host-evidence.json'))
 need(prior==PRIOR_HOST,"Prior host step evidence mismatch")
 print('PUBLIC_HOST_TOOLING_STAGE=SEPARATE_PRIOR_HOST_EVIDENCE_VERIFIED',flush=True)
 witness=canonical(P(os.environ['RUNNER_TEMP'])/'nuvio-public-host-tooling-witness')
 event=role.private_json(witness/'event.json');roots=role.private_json(witness/'roots.json')
 need(type(event) is dict and set(event)=={'schema','task','key','freshStore'} and type(event['schema']) is int and event['schema']==1 and event['task']==TASK and event['freshStore'] is True and type(event['key']) is str and re.fullmatch('[a-f0-9]{32}',event['key']),'Invalid Tooling event')
 before=role.verify_role(root)
 print('PUBLIC_HOST_TOOLING_STAGE=PUBLIC_ROLE_VERIFIED',flush=True)
 cache=canonical(P(os.environ['GRADLE_USER_HOME'])/'caches/build-cache-1')
 entry=role.w.audit_entry(root,cache,event['key'],roots,TASK,'composeApp/build')
 print('PUBLIC_HOST_TOOLING_STAGE=STOCK_ENTRY_VERIFIED',flush=True)
 ms=cli_parity(root,temp,event['key'])
 after=role.verify_role(root)
 need(before==after and entry==role.w.audit_entry(root,cache,event['key'],roots,TASK,'composeApp/build'),'Compiler outputs/cache entry changed during CLI parity')
 need(git('rev-parse','HEAD').decode().strip()==os.environ['GITHUB_SHA'] and not git('status','--porcelain').strip(),'Source drift after host/CLI')
 print('PUBLIC_HOST_TOOLING_PROOF '+json.dumps({'head':os.environ['GITHUB_SHA'],'scope':'compiler-only; no new host tests','separatePriorHostEvidence':prior,'role':before,'stockEntry':entry,'ordinaryCliOutcome':'UP-TO-DATE','ordinaryCliMs':ms},sort_keys=True,separators=(',',':')))
if __name__=='__main__':
 signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
 try:
  need(len(sys.argv)==2 and sys.argv[1] in ('admit','qualify'),'Wrong invocation')
  {'admit':admit,'qualify':qualify}[sys.argv[1]]()
 except KeyboardInterrupt:print('PUBLIC_HOST_TOOLING_PROOF=CANCELLED');raise SystemExit(130)
 except Exception as error:
  # Only fixed categories; never emit exception text, paths, values, or raw logs.
  categories={
   'unknown output property':'OUTPUT_PROPERTY',
   'noncanonical output property':'OUTPUT_PROPERTY_ENCODING',
   'property mapping ambiguous or unmatched':'OUTPUT_MAPPING',
   'property mapping is not bijective':'OUTPUT_MAPPING',
   'origin/declared property count mismatch':'OUTPUT_COUNT',
   'origin identity mismatch':'ORIGIN_IDENTITY',
   'unknown origin fields':'ORIGIN_FIELDS',
   'generated public runtime mismatch':'PUBLIC_ROLE_SOURCE',
   'incomplete runtime generation':'PUBLIC_ROLE_SOURCE',
   'compile-only AppVersion stub mismatch':'PUBLIC_ROLE_STUB',
   'incomplete public host class result':'PUBLIC_ROLE_CLASSES',
   'Fresh compiler-only outcome not proved':'COMPILER_OUTCOME',
   'Compiler store marker missing':'EVENT_RECEIPT',
   'Prior host step evidence mismatch':'PRIOR_HOST_EVIDENCE',
   'CLI key/outcome drift or duplicate work':'CLI_KEY_OR_OUTCOME',
   'Compiler outputs/cache entry changed during CLI parity':'CLI_OUTPUT_DRIFT',
   'Invalid Tooling event':'EVENT_RECEIPT',
   'Ordinary CLI parity unavailable':'CLI_UNAVAILABLE',
  }
  code=categories.get(str(error),'UNCLASSIFIED') if isinstance(error,ValueError) else 'UNCLASSIFIED'
  print('PUBLIC_HOST_TOOLING_PROOF=UNAVAILABLE_'+code);raise SystemExit(2)
