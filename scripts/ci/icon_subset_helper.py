#!/usr/bin/env python3
"""Isolated public icon-only research; no app or private output."""
import hashlib,json,os,pathlib,re,signal,stat,subprocess,sys,time,tempfile,shutil
P=pathlib.Path
BASE='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
BASE_TREE='5299bfe541abe41c99779e9d6f7d9fa228283c02'
SOURCE='c962811ead86877a89ca2ef27d2e02167d2f1981'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/material-icon-subset-20270102'
PILOT={'.github/workflows/research-material-icon-subset.yml','scripts/ci/icon-subset-proof.py','scripts/gradle/icon-subset-proof.init.gradle'}
MODULE='materialIconsSubset'
COMPILE=':materialIconsSubset:compileAndroidMain'
EXTRACT=':materialIconsSubset:extractSelectedMaterialIcons'
ARCHIVE='4e23237644f7da35c391cc4c0263b95248605f499ab46f6d2c92d4fe48793d5a'
MANIFEST='95ee202e54704f9ed001a1eff19e58c3d1bd1c8d79c809d4d1df61e91eb45483'
MARKER='406b9efb67a070bc32c23c3ac6c886a8d25cfac10b1861ef92e4166708aa6ce1'
SOURCE_RECEIPT={'files':144,'bytes':412582,'digest':'ae4ebfbb6face0908fa75a4da6d1f283f220c85002a37f946094e47e074d1dae'}
MAX_LOG=32*1024**2
TASK_ID=re.compile(r':materialIconsSubset:[A-Za-z][A-Za-z0-9]{0,100}\Z')
STATUSES={'FAILED','UP-TO-DATE','NO-SOURCE','FROM-CACHE','SKIPPED','FRESH','NO-WORK'}
GUARDS={'GRAPH_REJECTED','NOT_FRESH','OUTPUT_ESCAPE'}
CATEGORIES=(('SDK_TARGET',r'Failed to find target with hash string|SDK location not found|Android SDK not found'),
 ('DEPENDENCY_RESOLUTION',r'Could not resolve all|Could not find [a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+|Could not resolve [a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+'),
 ('KOTLIN_COMPILATION',r'Compilation error\.|Kotlin compilation failed|Kotlin compiler failed'),
 ('KOTLIN_DAEMON',r'Could not connect to Kotlin compile daemon|Kotlin daemon compilation failed'),
 ('OUT_OF_MEMORY',r'OutOfMemoryError|Java heap space|GC overhead limit exceeded'),
 ('GRADLE_CONFIGURATION',r'A problem occurred configuring project|Could not determine the dependencies of task|Script compilation error'),
 ('VARIANT_RESOLUTION',r'No matching variant|Cannot choose between|Incompatible because'),
 ('GRADLE_TASK_PROPERTY',r'Some problems were found with the configuration of task|Cannot query the value of property|Could not get unknown property'),
 ('GRADLE_METHOD_API',r'Could not find method|No signature of method'),
 ('MISSING_INPUT',r'specified for property .* does not exist|Input file does not exist'),
 ('KOTLIN_METADATA',r'Module was compiled with an incompatible version of Kotlin|Inconsistent JVM-target compatibility'),
 ('ICON_ARCHIVE',r'Upstream icon source archive digest changed|Selected icon source license notice missing|Invalid upstream icon source archive|Expected one pinned Material icon source archive'),
 ('ICON_PATH',r'Unsafe icon output ancestor|Unsafe icon output member|Unexpected icon source output location|Icon source input and output overlap'),
 ('UNEXPECTED_PROJECT',r'Icon-only project rejection'))
COMPILER_LINE=re.compile(r'^e: (?:file://)?[^\r\n]*?/materialIconsSubset/build/generated/nuvio/materialIcons/[^\r\n]*/([A-Za-z][A-Za-z0-9_]{0,120}\.kt):([0-9]{1,6}):([0-9]{1,6})\s+(.{1,1000})$')
def check(ok,msg):
 if not ok:raise ValueError(msg)
def sha(b):return hashlib.sha256(b).hexdigest()
def git(*a):return subprocess.check_output(['git',*a],timeout=30)
def no_links(root,exclude_git=False):
 root=P(root).absolute();check(root==root.resolve(strict=True),'Linked checkout or module root')
 count=0
 for d,dirs,files in os.walk(root,followlinks=False):
  for n in dirs+files:
   p=P(d)/n;s=p.lstat();count+=1
   check(count<=100000 and not stat.S_ISLNK(s.st_mode) and (stat.S_ISDIR(s.st_mode) or stat.S_ISREG(s.st_mode)),'Linked or special checkout member')
  if exclude_git and P(d)==root and '.git' in dirs:dirs.remove('.git')
def regular(p,cap):
 p=P(p).absolute();check(p==p.resolve(strict=True),'Linked file')
 s=p.lstat();check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and 0<s.st_size<=cap,'Unexpected regular file')
 return p
def leaves(ref):
 out={}
 for row in git('ls-tree','-rz',ref).split(b'\0'):
  if not row:continue
  meta,p=row.split(b'\t',1);mode,kind,oid=meta.decode('ascii').split();p=p.decode()
  check(p not in out and mode!='120000' and re.fullmatch('[0-9a-f]{40}',oid),'Invalid tracked file')
  out[p]=(mode,oid)
 return out
def tree_hash(entries):
 root={}
 for p,v in entries.items():
  n=root;a=p.split('/')
  for x in a[:-1]:n=n.setdefault(x,{})
  n[a[-1]]=v
 def digest(node):
  rows=[]
  for k,v in node.items():
   if isinstance(v,dict):mode,oid,key='40000',digest(v),k+'/'
   else:mode,oid=v;key=k
   rows.append((key.encode(),mode.encode()+b' '+k.encode()+b'\0'+bytes.fromhex(oid)))
  data=b''.join(x for _,x in sorted(rows));return hashlib.sha1(f'tree {len(data)}\0'.encode()+data).hexdigest()
 return digest(root)
def marker(root):
 p=regular(root/MODULE/'androidPackagingResources/META-INF/androidx.compose.material_material-icons-extended.version',16)
 raw=p.read_bytes();check(raw==b'1.7.6\n' and sha(raw)==MARKER,'Icon version marker drift')
def source_manifest(root):
 raw=regular(root/MODULE/'selected-icons.txt',65536).read_bytes();check(sha(raw)==MANIFEST,'Icon manifest drift')
 result={}
 for line in raw.decode('ascii').splitlines():
  if line.startswith('#'):continue
  m=re.fullmatch(r'([0-9a-f]{64})  commonMain/(androidx/compose/material/icons/(?:automirrored/)?(?:filled|outlined|rounded|sharp|twotone)/[A-Za-z][A-Za-z0-9_]*\.kt)',line)
  check(m is not None and m[2] not in result,'Invalid icon manifest entry');result[m[2]]=m[1]
 check(len(result)==144,'Wrong selected icon count')
 return result
def admit():
 root=P.cwd().absolute();check(root==P(os.environ['GITHUB_WORKSPACE']).absolute()==root.resolve(strict=True),'Wrong checkout root')
 check(os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')==REF and os.environ.get('GITHUB_EVENT_NAME')=='push','Wrong research context')
 no_links(root,True)
 check(git('rev-parse','HEAD').decode().strip()==os.environ['GITHUB_SHA'],'Wrong event')
 check(git('rev-list','--parents','-n','1','HEAD').decode().split()[1:]==[BASE] and git('rev-parse',BASE+'^{tree}').decode().strip()==BASE_TREE,'Wrong protected parent')
 check(git('ls-remote','--exit-code','origin','refs/heads/main-build-testing').decode().split()[0]==BASE,'Protected parent moved')
 check(not git('status','--porcelain').strip() and not os.path.lexists(root/'local.properties'),'Dirty/private checkout')
 head,old=leaves('HEAD'),leaves(BASE)
 check(all(p not in old and head.get(p,('',))[0]=='100644' for p in PILOT) and tree_hash({k:v for k,v in head.items() if k not in PILOT})==SOURCE,'Exact guarded source mismatch')
 check(not os.path.lexists(root/MODULE/'build'),'Stale icon module build root')
 marker(root);source_manifest(root)
 return root
def output_path(owner,rel):
 check(type(rel) is str and rel and not P(rel).is_absolute() and '..' not in P(rel).parts,'Unsafe output relative path')
 p=owner/rel;check(p.resolve()==p and p.is_relative_to(owner) and p!=owner,'Output escaped module')
 return p
def exact_sources(root,expected):
 no_links(root);rows={}
 for p in root.rglob('*'):
  if p.is_dir():continue
  rel=p.relative_to(root).as_posix()
  check(rel in expected,'Unexpected generated source')
  raw=regular(p,65536).read_bytes();check(sha(raw)==expected[rel] and b'Licensed under the Apache License, Version 2.0' in raw,'Icon source or license drift')
  rows[rel]=[len(raw),sha(raw)]
 check(set(rows)==set(expected),'Selected icon source inventory drift')
 receipt={'files':len(rows),'bytes':sum(x[0] for x in rows.values()),'digest':sha(json.dumps(rows,sort_keys=True,separators=(',',':')).encode())}
 check(receipt==SOURCE_RECEIPT,'Icon source aggregate drift')
 return receipt
def exact_classes(root,expected):
 no_links(root);primary={p[:-3]+'Kt.class' for p in expected};rows={};found=set();modules=0;total=0
 for p in root.rglob('*'):
  if p.is_dir():continue
  rel=p.relative_to(root).as_posix();raw=regular(p,1024**2).read_bytes();total+=len(raw)
  if rel in primary:
   check(raw[:4]==b'\xca\xfe\xba\xbe','Invalid icon class bytes');found.add(rel)
  elif re.fullmatch(r'META-INF/[A-Za-z0-9_.-]+\.kotlin_module',rel):modules+=1
  else:
   # Only compiler-generated nested classes of the admitted source owner.
   parent=rel.split('$',1)[0]+'.class'
   check(parent in primary and '$' in rel and rel.endswith('.class') and raw[:4]==b'\xca\xfe\xba\xbe','Unexpected icon class')
  rows[rel]=[len(raw),sha(raw)]
  check(len(rows)<=2048 and total<=128*1024**2,'Icon class inventory bound')
 check(found==primary and modules==1,'Incomplete primary icon classes')
 return {'primary':len(found),'files':len(rows),'bytes':total,'digest':sha(json.dumps(rows,sort_keys=True,separators=(',',':')).encode())}
def diagnostic(text,phase):
 check(phase in ('dry','actual') and len(text)<=MAX_LOG,'Diagnostic bound')
 cats=set();guards=set();tasks=[];compiler=[]
 for line in text.splitlines():
  if len(line)>4096:continue
  if line.startswith('ICON_STATUS='):
   try:r=json.loads(line.split('=',1)[1])
   except (ValueError,TypeError):continue
   if type(r) is dict and set(r)=={'task','status'} and type(r['task']) is str and TASK_ID.fullmatch(r['task']) and type(r['status']) is str and r['status'] in STATUSES and len(tasks)<64:tasks.append(r)
  elif line.startswith('ICON_GUARD='):
   g=line.split('=',1)[1]
   if g in GUARDS:guards.add(g)
  for cat,pattern in CATEGORIES:
   if re.search(pattern,line):cats.add(cat)
  m=COMPILER_LINE.fullmatch(line)
  if m and len(compiler)<12:
   f,row,col,msg=m.groups()
   category='UNRESOLVED_REFERENCE' if 'Unresolved reference' in msg else 'INTERNAL_VISIBILITY' if 'Cannot access' in msg else 'TYPE_MISMATCH' if 'Type mismatch' in msg else 'OTHER_KOTLIN_DIAGNOSTIC'
   compiler.append({'file':f,'line':int(row),'column':int(col),'category':category});cats.add('KOTLIN_COMPILATION')
 return {'phase':phase,'categories':sorted(cats or {'UNCLASSIFIED'}),'guards':sorted(guards),'recentTaskStatuses':tasks[-12:],'compilerDiagnostics':compiler}
def run(root,env,scratch,dry):
 args=[str(root/'gradlew'),'--no-daemon','--no-build-cache','--no-configuration-cache','--configure-on-demand','--max-workers=2',
  '--console=plain','--stacktrace','--info','-Dorg.gradle.vfs.watch=false','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
  '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC','-Pnuvio.icon.subset=on','--project-cache-dir',str(scratch/'project'),'-I',str(root/'scripts/gradle/icon-subset-proof.init.gradle')]
 if dry:args.append('--dry-run')
 log=scratch/('graph.log' if dry else 'compile.log');start=time.monotonic();failure=None
 with log.open('x') as out:
  proc=subprocess.Popen(args+[COMPILE],cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
  try:
   while proc.poll() is None:
    if time.monotonic()-start>600 or log.stat().st_size>MAX_LOG:failure='BOUND';break
    time.sleep(1)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 if failure or log.stat().st_size>MAX_LOG:
  print('ICON_FAILURE_DIAGNOSTIC={"categories":["BOUND"]}',flush=True);raise ValueError('Icon invocation bound')
 text=log.read_text(encoding='utf-8',errors='replace')
 if proc.returncode!=0:
  print('ICON_FAILURE_DIAGNOSTIC='+json.dumps(diagnostic(text,'dry' if dry else 'actual'),sort_keys=True,separators=(',',':')),flush=True)
  raise ValueError('Icon invocation failed')
 check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Icon Gradle success not proved')
 def records(prefix):return [json.loads(l[len(prefix):]) for l in text.splitlines() if l.startswith(prefix)]
 graph=records('ICON_GRAPH=');check(len(graph)==1 and type(graph[0]) is list and all(type(t) is str and TASK_ID.fullmatch(t) for t in graph[0]) and len(graph[0])==len(set(graph[0])),'Invalid icon graph')
 return graph[0],records('ICON_RESULT='),round((time.monotonic()-start)*1000)
def compile():
 root=admit();os.umask(0o077);scratch=P(os.environ['RUNNER_TEMP']).resolve(strict=True)/'nuvio-icon-only'
 check(not os.path.lexists(scratch),'Stale isolated scratch');scratch.mkdir(mode=0o700)
 for n in ('home','gradle','tmp','home/.android','gradle/init.d'):(scratch/n).mkdir(mode=0o700)
 shutil.copyfile(regular(root/'.github/gradle/maven-central-mirror.init.gradle',1024**2),scratch/'gradle/init.d/00-maven-central-mirror.init.gradle')
 java=P(os.environ['JAVA_HOME']).resolve(strict=True);sdk=P(os.environ['ANDROID_HOME']).resolve(strict=True)
 check((sdk/'platforms/android-37.1/android.jar').is_file() and (sdk/'build-tools/36.0.0').is_dir(),'Exact SDK missing')
 env=dict(HOME=str(scratch/'home'),JAVA_HOME=str(java),ANDROID_HOME=str(sdk),ANDROID_SDK_ROOT=str(sdk),ANDROID_USER_HOME=str(scratch/'home/.android'),
  GRADLE_USER_HOME=str(scratch/'gradle'),TMPDIR=str(scratch/'tmp'),GITHUB_ACTIONS='true',LANG='C.UTF-8',JAVA_TOOL_OPTIONS=f"-Duser.home={scratch/'home'} -Djava.io.tmpdir={scratch/'tmp'}",PATH=f'{java}/bin:{sdk}/build-tools/36.0.0:/usr/bin:/bin')
 version=subprocess.check_output([str(java/'bin/java'),'-version'],env=env,stderr=subprocess.STDOUT,text=True,timeout=30)
 check(re.search(r'version "27(?:[.\-+"])',version) and 'Temurin' in version,'Wrong exact Java27')
 check('distributionSha256Sum=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b' in regular(root/'gradle/wrapper/gradle-wrapper.properties',65536).read_text().splitlines(),'Wrong Gradle wrapper pin')
 signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
 old,rows,dry_ms=run(root,env,scratch,True);check(not rows and EXTRACT in old and COMPILE in old,'Dry icon graph invalid')
 print('ICON_DRY_GRAPH='+json.dumps(old,separators=(',',':')),flush=True)
 # Recheck filesystem before the actual Gradle engine may clean/write output trees.
 no_links(root,True);module=root/MODULE
 if os.path.lexists(module/'build'):no_links(module/'build')
 check(not os.path.lexists(module/'build/generated/nuvio/materialIcons') and not os.path.lexists(module/'build/classes') and not os.path.lexists(root/'local.properties'),'Unexpected dry-run outputs')
 graph,rows,compile_ms=run(root,env,scratch,False);check(graph==old and len(rows)==2,'Actual icon graph/outcomes drift')
 receipts={r['task']:r for r in rows};check(set(receipts)=={COMPILE,EXTRACT},'Wrong icon result tasks')
 owner=module/'build';no_links(owner)
 for r in rows:
  check(set(r)=={'task','destination','outputs','archive'} and type(r['outputs']) is list and 0<len(r['outputs'])<=32 and len(r['outputs'])==len(set(r['outputs'])),'Wrong icon output inventory')
  dest=output_path(owner,r['destination']);check(any(dest.is_relative_to(output_path(owner,x)) for x in r['outputs']),'Undeclared icon destination')
 ex=receipts[EXTRACT];co=receipts[COMPILE]
 check(ex['archive']==ARCHIVE and ex['destination']=='generated/nuvio/materialIcons' and co['archive'] is None,'Wrong icon archive or role')
 expected=source_manifest(root);sources=exact_sources(output_path(owner,ex['destination']),expected);classes=exact_classes(output_path(owner,co['destination']),expected)
 marker(root)
 for p in (root/'composeApp/build',root/'androidApp/build',root/'baselineProfile/build'):
  check(not os.path.lexists(p),'Application/host/native output unexpectedly created')
 check(not any(p.is_file() and p.suffix in ('.apk','.so') for p in owner.rglob('*')),'Unexpected package/native output')
 check(not os.path.lexists(root/'local.properties') and not git('status','--porcelain').strip(),'Source/private drift')
 print('ICON_ONLY_PROOF '+json.dumps({'graph':graph,'dry_ms':dry_ms,'compile_ms':compile_ms,'sources':sources,'classes':classes,'archive_verified':True,'source_version_marker_verified':True,'license_notices':144,'default_off':True},sort_keys=True,separators=(',',':')))
def self_test():
 with tempfile.TemporaryDirectory() as t:
  root=P(t);a=root/'module';a.mkdir();(a/'file').write_text('ok');no_links(root)
  (a/'link').symlink_to(a/'file')
  try:no_links(root)
  except ValueError:pass
  else:raise AssertionError('Linked member accepted')
  for bad in ('../escape','/absolute'):
   try:output_path(a,bad)
   except ValueError:pass
   else:raise AssertionError('Escaped output accepted')
 d=diagnostic("ICON_STATUS={\"task\":\":materialIconsSubset:compileAndroidMain\",\"status\":\"FAILED\"}\nICON_STATUS={\"task\":\":app:PRIVATE\",\"status\":\"FAILED\"}\ne: file:///tmp/private/materialIconsSubset/build/generated/nuvio/materialIcons/androidx/compose/material/icons/rounded/Add.kt:4:2 Unresolved reference 'SECRET-value'\n", 'actual')
 check(d['categories']==['KOTLIN_COMPILATION'] and len(d['recentTaskStatuses'])==1 and d['compilerDiagnostics']==[{'file':'Add.kt','line':4,'column':2,'category':'UNRESOLVED_REFERENCE'}] and 'SECRET' not in json.dumps(d) and '/tmp/private' not in json.dumps(d),'Diagnostic leaked or lost evidence')
 print('Icon source-only self-test PASS')
if __name__=='__main__':
 check(len(sys.argv)==2 and sys.argv[1] in ('admit','compile','self-test'),'Exact invocation required')
 {'admit':admit,'compile':compile,'self-test':self_test}[sys.argv[1]]()
