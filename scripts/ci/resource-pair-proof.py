#!/usr/bin/env python3
"""Compare exact public stock application compiler inputs and outputs, no cache or package."""
import argparse,hashlib,importlib.util,json,os,pathlib,re,shlex,shutil,signal,stat,subprocess,sys,time,urllib.request
sys.dont_write_bytecode=True
from audit_generated_resources import inventory,prepared_compare
from audit_stock_header_reflow import compare as generation_compare
P=pathlib.Path
BASE='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
BASE_TREE='5299bfe541abe41c99779e9d6f7d9fa228283c02'
DONOR='b88722c77662ab698087f796814165048d3a25d5'
DONOR_TREE='0cccd3539c8329dbc1e0900dd611fc39f14f5c3b'
BASELINE_SOURCE='513c05df48a5a99bceb804b5c719cd4dbc978901'
SOURCE='5613245b0b53c089c2c70f04e9c5c0c7ced5e42a'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/compose-resource-boundary-classpath-20270102'
PILOT={'.github/workflows/research-resource-pair.yml','scripts/ci/resource-pair-proof.py',
       'scripts/gradle/resource-pair.init.gradle','scripts/ci/audit_generated_resources.py',
       'scripts/ci/audit_stock_header_reflow.py','scripts/ci/KotlinModuleUnionWitness.java'}
DRIVER='scripts/ci/full-public-compiler-cache.py'
DRIVER_SHA='5b0cb59aa5af1edb6e6de6c2c44bdb604fddfbc25ace012466b809b8f9a56a0c'
APP=':composeApp:compileAndroidMain'
RESOURCE=':composeResources:compileAndroidMain'
RES_PKG='nuvio/composeapp/generated/resources/'
MAX_LOG=64*1024**2
TASK_ID=re.compile(r':(?:composeApp|composeResources):[A-Za-z][A-Za-z0-9]{0,100}\Z')
def check(ok,msg):
 if not ok:raise ValueError(msg)
def sha(b):return hashlib.sha256(b).hexdigest()
def encoded(x):return json.dumps(x,sort_keys=True,separators=(',',':'),allow_nan=False).encode()
def canonical(p):
 p=P(p).absolute();check(p==p.resolve(strict=True),'Linked or noncanonical path');return p
def regular(p,cap=256*1024**2):
 p=canonical(p);s=p.lstat();check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and 0<=s.st_size<=cap,'Invalid bounded file');return p
def git(root,*args):
 env={k:os.environ[k] for k in ('PATH','HOME','LANG','LC_ALL') if k in os.environ}
 env.update(GIT_CONFIG_NOSYSTEM='1',GIT_CONFIG_GLOBAL='/dev/null',GIT_TERMINAL_PROMPT='0')
 return subprocess.check_output(['git','-c','core.fsmonitor=false','-c','core.hooksPath=/dev/null','-C',str(root),*args],env=env,timeout=30)
def leaves(root,ref):
 result={}
 for row in git(root,'ls-tree','-rz',ref).split(b'\0'):
  if not row:continue
  meta,path=row.split(b'\t',1);mode,kind,oid=meta.decode('ascii').split();p=path.decode()
  check(p not in result and mode!='120000' and re.fullmatch('[0-9a-f]{40}',oid),'Invalid tracked tree')
  result[p]=(mode,oid)
 check(0<len(result)<20000,'Tracked inventory bound');return result
def tree_hash(entries):
 nodes={}
 for p,v in entries.items():
  n=nodes;a=p.split('/')
  for x in a[:-1]:n=n.setdefault(x,{})
  n[a[-1]]=v
 def digest(node):
  rows=[]
  for k,v in node.items():
   if isinstance(v,dict):mode,oid,key='40000',digest(v),k+'/'
   else:mode,oid=v;key=k
   rows.append((key.encode(),mode.encode()+b' '+k.encode()+b'\0'+bytes.fromhex(oid)))
  data=b''.join(x for _,x in sorted(rows));return hashlib.sha1(f'tree {len(data)}\0'.encode()+data).hexdigest()
 return digest(nodes)
def workspace():return canonical(os.environ['GITHUB_WORKSPACE'])
def clean(root):
 check(not git(root,'status','--porcelain=v1','-z','--untracked-files=all') and not os.path.lexists(root/'local.properties'),'Dirty/private checkout')
def control():
 check(os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')==REF and os.environ.get('GITHUB_EVENT_NAME')=='push' and os.environ.get('GITHUB_RUN_ATTEMPT')=='1','Wrong research event')
 root=canonical(workspace()/'control');event=os.environ['GITHUB_SHA'];check(re.fullmatch('[0-9a-f]{40}',event) and git(root,'rev-parse','HEAD').decode().strip()==event,'Wrong event ref')
 check(git(root,'rev-list','--parents','-n','1','HEAD').decode().split()[1:]==[BASE] and git(root,'rev-parse',BASE+'^{tree}').decode().strip()==BASE_TREE,'Wrong protected parent')
 check(git(root,'ls-remote','--exit-code','origin','refs/heads/main-build-testing').decode().split()[0]==BASE,'Protected parent moved')
 head,old=leaves(root,'HEAD'),leaves(root,BASE)
 check(all(p not in old and head.get(p,('',))[0]=='100644' for p in PILOT) and tree_hash({k:v for k,v in head.items() if k not in PILOT})==SOURCE,'Wrong combined source tree')
 clean(root);return root
def roots():
 control_root=control();a=canonical(workspace()/'pair/baseline/repo');b=canonical(workspace()/'pair/modular/repo')
 check(git(a,'rev-parse','HEAD').decode().strip()==DONOR and git(a,'rev-parse','HEAD^{tree}').decode().strip()==DONOR_TREE,'Wrong stock donor')
 check(git(b,'rev-parse','HEAD').decode().strip()==os.environ['GITHUB_SHA'] and git(b,'rev-parse','HEAD^{tree}')==git(control_root,'rev-parse','HEAD^{tree}'),'Wrong modular source')
 for root in (a,b):
  clean(root)
  check(not any(os.path.lexists(root/p) for p in ('.gradle','build','buildSrc/build','composeApp/build','composeApp/resources/build','androidApp/build','baselineProfile/build')),'Pre-existing compiler state')
  check(not git(root,'ls-files','--others','--ignored','--exclude-standard','-z'),'Ignored pre-existing checkout state')
 return control_root,a,b
def load_driver(a):
 p=regular(a/DRIVER,1024**2);check(sha(p.read_bytes())==DRIVER_SHA,'Stock driver digest mismatch')
 sys.path.insert(0,str(p.parent));spec=importlib.util.spec_from_file_location('stock_driver',p);d=importlib.util.module_from_spec(spec);spec.loader.exec_module(d)
 check(d.TASK==APP and d.FLAGS.count('--build-cache')==1,'Stock task or flags drift')
 return d
def metadata():
 c,a,b=roots();token=os.environ.pop('PUBLIC_ARTIFACT_READ_TOKEN','');check(token,'Missing read-only token')
 lock=json.loads(regular(a/'scripts/ci/public-full-research-lock.json',1024**2).read_text())
 sys.path.insert(0,str(a/'scripts/ci'));from media_admission import validate_metadata
 class NoRedirect(urllib.request.HTTPRedirectHandler):
  def redirect_request(self,*args,**kwargs):return None
 opener=urllib.request.build_opener(NoRedirect())
 def get(path):
  req=urllib.request.Request('https://api.github.com/repos/'+REPO+'/actions/'+path,headers={'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28'})
  with opener.open(req,timeout=30) as f:
   raw=f.read(1024**2+1);check(f.status==200 and len(raw)<=1024**2,'Public metadata bound');return json.loads(raw)
 run=get('runs/'+str(lock['run']))
 for k in ('ui','exo'):validate_metadata(lock,run,get('artifacts/'+str(lock['artifacts'][k]['id'])),k)
 print('Exact public Media3 metadata admitted; no compiler checkpoint imported.')
def media(d,scratch):
 downloads=canonical(P(os.environ['RUNNER_TEMP'])/'nuvio-resource-pair-media')
 transport=scratch/'transport';transport.mkdir(mode=0o700)
 expected={'ui':{'media3-ui-1.11.1.aar':d.UI},'exo':d.EXO}
 for k,files in expected.items():
  folder=canonical(downloads/k);check({p.name for p in folder.iterdir()}==set(files),'Unexpected public media member')
  for name,digest in files.items():
   p=regular(folder/name,32*1024**2);check(sha(p.read_bytes())==digest,'Public media byte drift')
   target=transport/'media/ui.aar' if k=='ui' else transport/'media/exo'/d.GAV/name
   target.parent.mkdir(parents=True,exist_ok=True)
   with target.open('xb') as f:f.write(p.read_bytes())
 return transport
def reports(root,task):
 found=[]
 for folder in (root/'build/reports/kotlin-build',root/'composeApp/build/reports/kotlin-build',root/'composeApp/resources/build/reports/kotlin-build'):
  if not folder.exists():continue
  for p in folder.glob('*.txt'):
   if len(found)>8:raise ValueError('Ambiguous compiler report')
   text=regular(p,16*1024**2).read_text()
   lines=text.splitlines()
   heads=[i for i,l in enumerate(lines) if re.fullmatch(r"Task '"+re.escape(task)+r"' finished in [0-9,]+\.[0-9]{3} s",l)]
   for i in heads:
    end=next((j for j in range(i+1,len(lines)) if re.match(r"^Task '[^']+' (?:finished in|was skipped:)",lines[j])),len(lines))
    found.append('\n'.join(lines[i:end]))
 check(len(found)==1,'Expected one actual compiler task report')
 sec=found[0];lines=sec.splitlines()
 opts=[l for l in lines if 'Options for KOTLIN DAEMON: IncrementalCompilationOptions(' in l]
 check(len(opts)==1 and all(x in opts[0] for x in ('enableUnsafeIncrementalCompilationForMultiplatform=false','generateCompilerRefIndex=false','compilerMode=INCREMENTAL_COMPILER','targetPlatform=JVM','sourceChanges=org.jetbrains.kotlin.buildtools.api.SourcesChanges$Unknown')) and 'Finished executing kotlin compiler using DAEMON strategy' in sec,'Wrong actual stock cold compiler')
 args=[l.split('Kotlin compiler args: ',1)[1] for l in lines if 'Kotlin compiler args: ' in l]
 counts=[int(m[1].replace(',','')) for l in lines if (m:=re.fullmatch(r'\s*Number of lines analyzed: ([0-9,]+)',l))]
 check(len(args)==len(counts)==1 and 0<counts[0]<=10000000,'Missing actual ordered compiler input report')
 return shlex.split(args[0]),counts[0]
def compiler_inputs(args,root,scratch,env,resource=False):
 prefixes={str(root):'$ROOT',str(scratch):'$SCRATCH',env['JAVA_HOME']:'$JDK',env['ANDROID_HOME']:'$SDK',env['GRADLE_USER_HOME']:'$GUH',env['HOME']:'$HOME',env['TMPDIR']:'$TMP'}
 def norm(s):
  for pre,to in sorted(prefixes.items(),key=lambda x:-len(x[0])):s=s.replace(pre+'/',to+'/')
  return s
 count,total=0,0
 def finger(path):
  nonlocal count,total
  p=canonical(path)
  check(any(str(p).startswith(x+'/') for x in prefixes),'Compiler input outside public roots')
  def f(x):
   nonlocal count,total
   x=regular(x);count+=1;total+=x.stat().st_size
   check(count<=100000 and total<=3*1024**3,'Compiler input byte/entry bound')
   with x.open('rb') as stream:return [x.stat().st_size,hashlib.file_digest(stream,'sha256').hexdigest()]
  if p.is_file():return f(p)
  check(p.is_dir(),'Unsupported compiler input')
  rows={}
  for x in p.rglob('*'):
   check(not x.is_symlink() and x==x.resolve(),'Linked compiler input')
   if x.is_file():rows[x.relative_to(p).as_posix()]=f(x)
   else:check(x.is_dir(),'Unsupported compiler directory member')
  return [len(rows),sha(encoded(rows))]
 check(args.count('-classpath')==1,'Missing ordered classpath')
 cp=args[args.index('-classpath')+1].split(os.pathsep)
 fragments=[x for a in args if a.startswith('-Xfragment-sources=') for x in a.split('=',1)[1].split(',')]
 plugins=[x for a in args if a.startswith('-Xplugin=') for x in a.split('=',1)[1].split(',')]
 check(0<len(cp)<=512 and 0<len(fragments)<=20000 and 0<len(plugins)<=128,'Compiler input extent')
 def category(path):
  p=P(path)
  if p.is_relative_to(root/'composeApp/resources/build'):return 'resource_module'
  return 'existing'
 classpath=[[category(x),finger(x)] for x in cp]
 pluginmap=[finger(x) for x in plugins]
 sources=[]
 for value in fragments:
  frag,sep,p=value.partition(':')
  check(sep and frag and p.endswith('.kt') and P(p).is_absolute(),'Invalid fragment source')
  sources.append([frag,norm(p),finger(p)])
 generated=[x for x in sources if '/generated/compose/resourceGenerator/kotlin/' in x[1]]
 retained=[x for x in sources if x not in generated]
 # Positional generated sources can repeat fragment sources; omit only exact
 # reported source paths and compare all remaining ordered compiler arguments.
 sourcepaths={v.partition(':')[2] for v in fragments}
 flags=[];skip=False
 for x in args:
  if skip:skip=False;continue
  if x=='-classpath':skip=True;continue
  if x.startswith(('-Xfragment-sources=','-Xplugin=')) or x in sourcepaths:continue
  flags.append(norm(x))
 return {'classpath':classpath,'plugins':pluginmap,'sources':retained,'generated':generated,'flags':flags}
def walk_files(root,cap=50000):
 root=canonical(root);check(root.is_dir(),'Missing witness directory');out={};total=0
 for p in root.rglob('*'):
  check(not p.is_symlink() and p==p.resolve(),'Linked output')
  if p.is_dir():continue
  p=regular(p);total+=p.stat().st_size;check(len(out)<cap and total<=512*1024**2,'Output inventory bound')
  with p.open('rb') as stream:out[p.relative_to(root).as_posix()]=[p.stat().st_size,hashlib.file_digest(stream,'sha256').hexdigest()]
 return out
def class_parts(root):
 rows=walk_files(root);classes={p:v for p,v in rows.items() if p.endswith('.class')};mods=[p for p in rows if re.fullmatch(r'META-INF/[A-Za-z0-9_.-]+\.kotlin_module',p)]
 check(len(rows)==len(classes)+len(mods) and len(mods)==1 and classes,'Unexpected Kotlin class/module inventory')
 for p,v in classes.items():
  with (root/p).open('rb') as stream:check(v[0]>8 and stream.read(4)==b'\xca\xfe\xba\xbe','Invalid class output')
 return classes,root/mods[0]
def descriptors(jdk,root,classes):
 names=[p[:-6].replace('/','.') for p in sorted(classes)]
 check(0<len(names)<=200,'Resource class descriptor extent')
 data=subprocess.check_output([str(P(jdk)/'bin/javap'),'-p','-s','-classpath',str(root),*names],timeout=60)
 check(0<len(data)<=8*1024**2,'Descriptor output bound')
 return data
def normalize_instruction_line(raw):
 # javap instruction operand indexes can change with identical semantic
 # constant-pool references. Preserve opcode, instruction/branch offsets,
 # comments (including all literal values), and bootstrap indices in comments.
 # A constant pool index is normalized only on a real disassembled instruction
 # line with a semantic javap comment; never normalize arbitrary text.
 line=raw.decode('utf-8','strict')
 if re.match(r'^\s*[0-9]+:\s+[a-z0-9_]+\s+',line) and '//' in line:
  code,comment=line.split('//',1);code=re.sub(r'(?<![A-Za-z0-9_])#[0-9]+\b','#CP',code)
  line=code.rstrip()+' //'+comment
 return line.encode()
def code_witness(jdk,root,classes,scratch):
 names=[p[:-6].replace('/','.') for p in sorted(classes)]
 check(0<len(names)<=200,'Resource class code witness bound')
 path=scratch/'resource-javap-code.txt';start=time.monotonic()
 with path.open('xb') as f:
  proc=subprocess.Popen([str(P(jdk)/'bin/javap'),'-p','-s','-c','-classpath',str(root),*names],stdout=f,stderr=subprocess.DEVNULL,start_new_session=True)
  try:
   while proc.poll() is None:
    check(time.monotonic()-start<=120 and path.stat().st_size<=256*1024**2,'Resource disassembly bound')
    time.sleep(.2)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(10)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 check(proc.returncode==0 and 0<path.stat().st_size<=256*1024**2,'Resource disassembly failed')
 digest=hashlib.sha256();lines=0
 with path.open('rb') as f:
  for line in f:
   check(len(line)<=1024**2,'Disassembly line bound')
   digest.update(normalize_instruction_line(line));lines+=1
 return {'lines':lines,'sha256':digest.hexdigest()}

def without_debug(raw):
 # Diagnostic only: never admit a changed consumer class. Retain the full
 # constant pool, code bytes, exception table and every other attribute.
 import struct
 check(len(raw)>=10 and raw[:4]==b'\xca\xfe\xba\xbe','Invalid classfile')
 n=struct.unpack_from('>H',raw,8)[0];off=10;i=1;utf={}
 while i<n:
  tag=raw[off];off+=1
  if tag==1:
   size=struct.unpack_from('>H',raw,off)[0];off+=2
   utf[i]=raw[off:off+size];off+=size
  elif tag in (3,4,9,10,11,12,17,18):off+=4
  elif tag in (5,6):off+=8;i+=1
  elif tag in (7,8,16,19,20):off+=2
  elif tag==15:off+=3
  else:raise ValueError('Unknown class constant')
  i+=1
 prefix=raw[:off];debug={b'LineNumberTable',b'LocalVariableTable',b'LocalVariableTypeTable',b'SourceDebugExtension'}
 def u2(pos):return struct.unpack_from('>H',raw,pos)[0]
 def attrs(pos,in_code=False):
  count=u2(pos);pos+=2;out=[]
  for _ in range(count):
   idx,size=struct.unpack_from('>HI',raw,pos);pos+=6;start=pos;end=pos+size
   check(end<=len(raw),'Malformed class attributes');name=utf.get(idx,b'')
   if name not in debug:
    body=raw[start:end]
    if name==b'Code' and not in_code:
     length=struct.unpack_from('>I',raw,start+4)[0]
     p=start+8+length;p+=2+8*u2(p)
     nested,finish=attrs(p,True);check(finish==end,'Malformed code attributes')
     body=raw[start:p]+nested
    out.append(struct.pack('>HI',idx,len(body))+body)
   pos=end
  return struct.pack('>H',len(out))+b''.join(out),pos
 # access, this, super, interfaces
 p=off+6;interfaces=u2(p);p+=2+2*interfaces;out=prefix+raw[off:p]
 for _ in range(2):
  count=u2(p);out+=raw[p:p+2];p+=2
  for _ in range(count):
   out+=raw[p:p+6];p+=6
   a,p=attrs(p);out+=a
 a,p=attrs(p);check(p==len(raw),'Trailing class bytes');return out+a
def debug_difference_counts(oldroot,newroot,old,new):
 changed=[p for p in set(old)&set(new) if old[p]!=new[p]]
 result={'differentCommon':len(changed),'debugOnlyExactConstantPool':0,'unclassified':0,'notExamined':max(0,len(changed)-256)}
 for p in sorted(changed)[:256]:
  try:
   a=regular(oldroot/p).read_bytes();b=regular(newroot/p).read_bytes()
   exact=without_debug(a)==without_debug(b)
  except Exception:
   exact=False
  result['debugOnlyExactConstantPool' if exact else 'unclassified']+=1
 return result

def bootstrap_semantics(raw):
 # Compare actual class-file bootstrap methods and dynamic constants by
 # symbolic constant-pool meaning, not by their incidental pool indexes.
 import struct
 check(len(raw)>=10 and raw[:4]==b'\xca\xfe\xba\xbe','Invalid classfile')
 n=struct.unpack_from('>H',raw,8)[0];off=10;i=1;cp={}
 def read2(pos):return struct.unpack_from('>H',raw,pos)[0]
 while i<n:
  tag=raw[off];off+=1
  if tag==1:
   size=read2(off);off+=2;cp[i]=(tag,raw[off:off+size].hex());off+=size
  elif tag in (3,4):cp[i]=(tag,raw[off:off+4].hex());off+=4
  elif tag in (5,6):cp[i]=(tag,raw[off:off+8].hex());off+=8;i+=1
  elif tag in (7,8,16,19,20):cp[i]=(tag,read2(off));off+=2
  elif tag in (9,10,11,12,17,18):cp[i]=(tag,read2(off),read2(off+2));off+=4
  elif tag==15:cp[i]=(tag,raw[off],read2(off+1));off+=3
  else:raise ValueError('Unknown class constant')
  i+=1
 bs=None
 def attributes(pos,top=False):
  nonlocal bs
  count=read2(pos);pos+=2
  for _ in range(count):
   idx,size=struct.unpack_from('>HI',raw,pos);pos+=6;end=pos+size
   check(end<=len(raw),'Malformed class attributes')
   if top and cp.get(idx)==(1,b'BootstrapMethods'.hex()):
    check(bs is None,'Duplicate bootstrap attribute');rows=[];num=read2(pos);p=pos+2;check(num<=8192,'Bootstrap count bound')
    for _ in range(num):
     ref,argc=struct.unpack_from('>HH',raw,p);p+=4;check(argc<=4096,'Bootstrap argument bound')
     vals=[read2(p+2*k) for k in range(argc)];p+=2*argc;rows.append((ref,vals))
    check(p==end,'Malformed bootstrap attribute');bs=rows
   pos=end
  return pos
 p=off+6;interfaces=read2(p);p+=2+2*interfaces
 for _ in range(2):
  count=read2(p);p+=2
  for _ in range(count):p=attributes(p+6)
 p=attributes(p,True);check(p==len(raw),'Trailing class bytes')
 bs=bs or []
 memo={};resolving=set()
 def resolve(i,depth=0):
  check(i in cp and depth<=32 and i not in resolving,'Invalid/cyclic constant reference')
  if i in memo:return memo[i]
  resolving.add(i);v=cp[i];tag=v[0]
  if tag in (1,3,4,5,6):result=v
  elif tag in (7,8,16,19,20):result=(tag,resolve(v[1],depth+1))
  elif tag in (9,10,11,12):result=(tag,resolve(v[1],depth+1),resolve(v[2],depth+1))
  elif tag==15:result=(tag,v[1],resolve(v[2],depth+1))
  else:
   check(tag in (17,18) and 0<=v[1]<len(bs),'Invalid dynamic constant reference')
   result=(tag,bootstrap(v[1],depth+1),resolve(v[2],depth+1))
  resolving.remove(i);memo[i]=result;return result
 def bootstrap(index,depth):
  check(depth<=32 and 0<=index<len(bs),'Bootstrap depth/index')
  ref,args=bs[index];check(cp.get(ref,(0,))[0]==15,'Invalid bootstrap method handle')
  return (resolve(ref,depth+1),tuple(resolve(x,depth+1) for x in args))
 methods=[bootstrap(i,0) for i in range(len(bs))]
 dynamic=sorted((resolve(i) for i,v in cp.items() if v[0] in (17,18)),key=lambda x:encoded(x))
 return {'methodCount':len(methods),'dynamicCount':len(dynamic),'digest':sha(encoded([methods,dynamic]))}
def bootstrap_directory(root,classes):
 result={};methods=dynamic=0
 for p in sorted(classes):
  row=bootstrap_semantics(regular(root/p,16*1024**2).read_bytes());methods+=row['methodCount'];dynamic+=row['dynamicCount'];result[p]=row['digest']
 return {'methodCount':methods,'dynamicCount':dynamic,'digest':sha(encoded(result))}

def no_private(root):
 clean(root)
 for module in ('composeApp','androidApp'):
  for family in ('app-version-abi','runtime-config-abi-v1'):
   for role in ('host','package','ios-kotlin'):
    check(not os.path.lexists(root/module/'build/generated'/family/role),'Unexpected runtime implementation')
  check(not any(p.is_file() and p.suffix in ('.apk','.so') for p in (root/module/'build').rglob('*')),'Unexpected package/native output')
def disk_guard(path):
 check(shutil.disk_usage(path).free>=5*1024**3,'Public pair disk headroom below 5GiB')
BASE_GRAPH=sorted(':composeApp:'+t for t in ("androidPreBuild","checkKotlinGradlePluginConfigurationErrors","compileAndroidMain","convertXmlValueResourcesForAndroidMain","convertXmlValueResourcesForCommonMain","copyAndroidMainComposeResourcesToAndroidAssets","copyNonXmlValueResourcesForAndroidMain","copyNonXmlValueResourcesForCommonMain","downloadAudioSyncRuntime","generateActualResourceCollectorsForAndroidMain","generateAndroidMainEmptyResourceFiles","generateAndroidMainRFile","generateAppVersionAbiStub","generateComposeResClass","generateExpectResourceCollectorsForCommonMain","generateResourceAccessorsForAndroidMain","generateResourceAccessorsForCommonMain","generateRuntimeConfigAbiStub","kmpPartiallyResolvedDependenciesChecker","packageAndroidMainResources","parseAndroidMainLocalResources","preAndroidMainBuild","prepareComposeResourcesTaskForAndroidMain","prepareComposeResourcesTaskForCommonMain"))
DRY_STAGES=('invocation','settings','graph','compiler')
DRY_REJECT={'invocation','root','settings','graph_inventory','graph_delta','compiler_task','compiler_incremental','compiler_ref_index','compiler_input_evaluation','classpath_config','classpath_resolution','classpath_file','classpath_component','classpath_bound'}
def dry_diagnostic(raw,mode):
 check(mode in ('baseline','modular'),'Invalid diagnostic mode');known=BASE_GRAPH if mode=='baseline' else [APP,RESOURCE]
 lines=raw.splitlines();check(len(lines)<=250000,'Diagnostic line bound')
 stages=[m[1] for l in lines if (m:=re.fullmatch(r'RESOURCE_PAIR_DRY_STAGE=([a-z_]{1,32})',l))];check(tuple(stages)==DRY_STAGES[:len(stages)],'Invalid diagnostic stages')
 reject=[l.removeprefix('RESOURCE_PAIR_DRY_REJECT=') for l in lines if l.startswith('RESOURCE_PAIR_DRY_REJECT=')];check(len(reject)<=1 and all(x in DRY_REJECT for x in reject),'Invalid reject marker')
 graphs=[m.groups() for l in lines if (m:=re.fullmatch(r'RESOURCE_PAIR_DRY_GRAPH=([0-9]{1,3}),([0-9]{1,3}),([0-9]{1,3})',l))];check(len(graphs)<=1,'Invalid graph marker')
 missing=[int(m[1]) for l in lines if (m:=re.fullmatch(r'RESOURCE_PAIR_DRY_MISSING=([0-9]{1,3})',l))];extra=[m[1] for l in lines if (m:=re.fullmatch(r'RESOURCE_PAIR_DRY_EXTRA=([0-9a-f]{64})',l))]
 check(len(missing)+len(extra)<=32 and len(set(missing))==len(missing) and len(set(extra))==len(extra) and all(0<=i<len(known) for i in missing),'Invalid graph delta')
 rules={'init_script_compilation':r'(?i)could not compile initialization script|initialization script.*startup failed|unexpected input:', 'dependency_resolution':r'(?i)could not resolve all|could not resolve|could not find', 'sdk_configuration':r'(?i)(?:NDK|CMake|SDK).*(?:not found|not installed|missing|license)', 'memory':r'(?i)OutOfMemoryError|Java heap space|GC overhead limit exceeded', 'producer_admission':r'Compiler producer requires explicit distribution|Isolated runtime phase requires configuration cache disabled|CI must explicitly select an isolated runtime phase|Compiler producer requires only', 'gradle_daemon':r'(?i)Gradle build daemon disappeared|could not start the daemon'}
 categories=sorted(k for k,pattern in rules.items() if any(re.search(pattern,l) for l in lines))
 return {'stage':stages[-1] if stages else 'before_invocation','code':reject[0] if reject else 'unclassified','graph':list(map(int,graphs[0])) if graphs else [],'missing':[known[i] for i in missing],'extra_hashes':extra,'categories':categories}

def run(root,control_root,scratch,env,d,mode,dry):
 check(dry,'Classpath diagnostic cannot execute tasks')
 disk_guard(scratch)
 flags=['--no-build-cache' if x=='--build-cache' else x for x in d.FLAGS]
 args=[str(root/'gradlew'),*flags,'--project-cache-dir',str(scratch/'project'),'-I',str(control_root/'scripts/gradle/resource-pair.init.gradle'),f'-Dnuvio.resourcePair.mode={mode}',f'-Dnuvio.resourcePair.root={root}']
 if dry:args.append('--dry-run')
 log=scratch/('dry.log' if dry else 'compile.log');start=time.monotonic()
 with log.open('x') as out:
  proc=subprocess.Popen(args+[APP],cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
  try:
   while proc.poll() is None:
    check(log.stat().st_size<=MAX_LOG and time.monotonic()-start<900,'Public pair invocation bound')
    disk_guard(scratch);time.sleep(1)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 check(log.stat().st_size<=MAX_LOG,'Public pair log bound');text=log.read_text(errors='replace')
 def parse(prefix):return [json.loads(x[len(prefix):]) for x in text.splitlines() if x.startswith(prefix)]
 if proc.returncode!=0:
  print('RESOURCE_PAIR_DIAGNOSTIC '+json.dumps({'mode':mode,'phase':'dry' if dry else 'actual',**dry_diagnostic(text,mode)},sort_keys=True),flush=True)
  rows=parse('RESOURCE_PAIR_STATUS=');safe=[]
  for row in rows[-12:]:
   if type(row) is dict and type(row.get('task')) is str and TASK_ID.fullmatch(row['task']):
    safe.append({k:row[k] for k in ('task','status','ms','causes') if k in row})
  print('RESOURCE_PAIR_FAILURE='+json.dumps({'mode':mode,'phase':'dry' if dry else 'actual','recent':safe},sort_keys=True),flush=True)
  raise ValueError('Public pair Gradle failure')
 check(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Public pair Gradle success not proved')
 diagnostic=dry_diagnostic(text,mode);check(diagnostic['stage']=='compiler' and len(diagnostic['graph'])==3 and diagnostic['graph'][1:]==[0,0] and not diagnostic['missing'] and not diagnostic['extra_hashes'],'Exact diagnostic admission not proved')
 graphs=parse('RESOURCE_PAIR_GRAPH=');check(len(graphs)==1 and type(graphs[0]) is list and all(type(t) is str and TASK_ID.fullmatch(t) for t in graphs[0]),'Missing exact graph')
 return graphs[0],parse('RESOURCE_PAIR_RESULT='),parse('RESOURCE_PAIR_STATUS='),round((time.monotonic()-start)*1000)
def prepare_single(root,control_root,scratch,d,transport,mode):
 scratch.mkdir(mode=0o700);disk_guard(scratch);d.install_media(root,transport);env,identity=d.tool_environment(root,scratch)
 graph,rows,status,dry_ms=run(root,control_root,scratch,env,d,mode,True)
 check(not rows and not status,'Dry run executed a compiler')
 print('RESOURCE_PAIR_DRY_GRAPH '+json.dumps({'mode':mode,'graph':graph},sort_keys=True),flush=True)
 check(not os.path.lexists(root/'composeApp/build/classes') and not os.path.lexists(root/'composeApp/resources/build/classes'),'Dry compiler state')
 return env,identity,graph,dry_ms
def single(root,control_root,scratch,d,mode,prepared):
 env,identity,graph,dry_ms=prepared;disk_guard(scratch)
 check(not os.path.lexists(root/'composeApp/build/classes') and not os.path.lexists(root/'composeApp/resources/build/classes'),'Unexpected compiler state after paired dry runs')
 actual,rows,status,wall_ms=run(root,control_root,scratch,env,d,mode,False)
 check(actual==graph and len(rows)==(1 if mode=='baseline' else 2),'Actual graph/compiler identity drift')
 results={r['task']:canonical(root/r['destination']) for r in rows}
 check(set(results)==({APP} if mode=='baseline' else {APP,RESOURCE}) and all(p.is_relative_to(root/'composeApp/build') or p.is_relative_to(root/'composeApp/resources/build') for p in results.values()),'Compiler destination mismatch')
 no_private(root)
 timings={r['task']:r['ms'] for r in status if r['task'] in graph}
 check(len(timings)==len(graph),'Task timing inventory missing')
 inputs={}
 for task in results:
  args,lines=reports(root,task);inputs[task]=compiler_inputs(args,root,scratch,env,task==RESOURCE);inputs[task]['analyzedLines']=lines
 stub={x:sha(regular(root/'composeApp/build/generated'/x/'stub/backend.jar',1024**2).read_bytes()) for x in ('app-version-abi','runtime-config-abi-v1')}
 return dict(results=results,inputs=inputs,identity=identity,graph=graph,timings=timings,dry_ms=dry_ms,wall_ms=wall_ms,stub=stub,env=env)
def compare_inputs(a,b):
 x,y=a[APP],b[APP]
 check(x['flags']==y['flags'] and x['plugins']==y['plugins'],'Ordered non-source compiler flags/plugins changed')
 check(x['sources']==y['sources'],'Ordered application source bytes changed')
 check(not y['generated'] and x['generated'],'Unexpected application generator inputs')
 check(x['classpath']==[r for r in y['classpath'] if r[0]=='existing'] and any(r[0]=='resource_module' for r in y['classpath']),'Existing ordered classpath changed beyond resource module')
 check(not b[RESOURCE]['sources'] and b[RESOURCE]['generated'],'Resource module compiler includes non-resource source')
 return {'baselineAnalyzedLines':x['analyzedLines'],'modularAppAnalyzedLines':y['analyzedLines'],'modularResourceAnalyzedLines':b[RESOURCE]['analyzedLines'],
         'baselineGeneratedSources':len(x['generated']),'resourceGeneratedSources':len(b[RESOURCE]['generated']),'retainedAppSources':len(y['sources']),'addedResourceClasspathEntries':sum(r[0]=='resource_module' for r in y['classpath'])}
def cp_data(log):
 from collections import Counter
 text=regular(log,MAX_LOG).read_text(errors='strict')
 def one(prefix):
  rows=[json.loads(l[len(prefix):]) for l in text.splitlines() if l.startswith(prefix)];check(len(rows)==1,'Missing classpath dry receipt');return rows[0]
 data=one('RESOURCE_CP_COMPONENTS=');rows=one('RESOURCE_CP_ORDER=')
 check(type(data) is dict and set(data)=={'components','artifacts'} and type(rows) is list and 0<len(rows)<=512,'Unexpected classpath receipt')
 check(type(data['components']) is list and len(data['components'])<=2048 and data['components']==sorted(set(data['components'])) and all(type(x) is str and re.fullmatch(r'[A-Za-z0-9_.+:-]{3,240}',x) for x in data['components']),'Invalid component IDs')
 check(type(data['artifacts']) is list and len(data['artifacts'])<=2048,'Invalid component artifact inventory')
 def payload(row):
  kind=row.get('kind');check(kind in ('file','directory','planned_missing'),'Invalid classpath payload role');out={'kind':kind}
  if kind=='planned_missing':return out
  check(type(row.get('bytes')) is int and 0<=row['bytes']<=3*1024**3 and type(row.get('sha')) is str and re.fullmatch('[0-9a-f]{64}',row['sha']),'Invalid artifact digest');out.update(bytes=row['bytes'],sha=row['sha'])
  if kind=='directory':check(type(row.get('files')) is int and 0<=row['files']<=50000,'Invalid directory inventory');out['files']=row['files']
  return out
 for item in data['artifacts']:
  check(type(item) is dict and item.get('component') in data['components'] and type(item.get('name')) is str and re.fullmatch(r'[A-Za-z0-9_.$+-]{1,200}',item['name']) and item.get('kind')!='planned_missing','Invalid public component artifact')
  expected=payload(item);check(set(item)==set(expected)|{'component','name'},'Unexpected artifact field')
 for index,row in enumerate(rows):
  check(type(row) is dict and type(row.get('position')) is int and row['position']==index and row.get('role') in ('resource_module','app_public_generated','gradle_public_artifact','sdk_public','jdk_public','media_public'),'Invalid ordered classpath row')
  check(type(row.get('name')) is str and re.fullmatch(r'[A-Za-z0-9_.$+-]{1,200}',row['name']),'Invalid public artifact filename')
  rel=row.get('projectPath');check(rel is None or (type(rel) is str and re.fullmatch(r'(?:composeApp/(?:resources/)?build|composeApp/libs|libs|tools/media3/repository)/[A-Za-z0-9_$.+/-]{1,400}',rel) and '..' not in P(rel).parts),'Invalid public project role path')
  check((rel is not None)==(row['role'] in ('resource_module','app_public_generated','media_public')) and (row['role']=='resource_module')==bool(rel and rel.startswith('composeApp/resources/build/')),'Wrong project classpath role')
  check(row.get('kind')!='planned_missing' or row['role'] in ('resource_module','app_public_generated'),'Missing external classpath artifact')
  expected=payload(row);check(set(row)==set(expected)|{'position','role','name','projectPath'},'Unexpected classpath row field')
 return data,rows

def classpath_compare(a,b):
 from collections import Counter
 x,old=a;y,new=b
 added=[r for r in new if r['role']=='resource_module'];check(not any(r['role']=='resource_module' for r in old),'Baseline unexpectedly has resource module')
 retained=[r for r in new if r['role']!='resource_module']
 def without_position(row):return {k:v for k,v in row.items() if k!='position'}
 def fingerprint(row):return encoded(without_position(row)).decode('utf-8')
 oldkeys=[fingerprint(r) for r in old];newkeys=[fingerprint(r) for r in retained]
 c,d=Counter(oldkeys),Counter(newkeys)
 missing=[json.loads(k) for k,n in sorted((c-d).items()) for _ in range(n)];extra=[json.loads(k) for k,n in sorted((d-c).items()) for _ in range(n)]
 check(len(missing)+len(extra)<=1024,'Classpath diagnostic overflow')
 first=next((i for i,(l,r) in enumerate(zip(oldkeys,newkeys)) if l!=r),min(len(oldkeys),len(newkeys)) if len(oldkeys)!=len(newkeys) else None)
 old_pos={k:[i for i,v in enumerate(oldkeys) if k==v] for k in c};new_pos={k:[i for i,v in enumerate(newkeys) if k==v] for k in d}
 moved=[{'entry':json.loads(k),'before':old_pos[k],'after':new_pos[k]} for k in sorted(c.keys()&d.keys()) if old_pos[k]!=new_pos[k]]
 def artifact_keys(data):return Counter(encoded(r).decode('utf-8') for r in data['artifacts'])
 ca,cb=artifact_keys(x),artifact_keys(y)
 return dict(componentIDsEqual=x['components']==y['components'],componentMissing=sorted(set(x['components'])-set(y['components'])),componentExtra=sorted(set(y['components'])-set(x['components'])),componentArtifactMultisetEqual=ca==cb,componentArtifactMissing=[json.loads(k) for k,n in sorted((ca-cb).items()) for _ in range(n)],componentArtifactExtra=[json.loads(k) for k,n in sorted((cb-ca).items()) for _ in range(n)],orderedExistingEqual=oldkeys==newkeys,existingMultisetEqual=c==d,baselineCount=len(old),modularCount=len(new),firstDifference=first,missing=missing,extra=extra,moved=moved,resourceModulePlanned=added,baselineMissingCount=sum(r['kind']=='planned_missing' for r in old),modularMissingCount=sum(r['kind']=='planned_missing' for r in new),scope='dry plan only; missing project outputs not yet compiler args; no class/metadata/Gradle task execution claim')

def pair():
 c,a,b=roots();d=load_driver(a);scratch=canonical(os.environ['RUNNER_TEMP'])/'nuvio-resource-pair';check(not os.path.lexists(scratch),'Stale pair scratch');scratch.mkdir(mode=0o700)
 transport=media(d,scratch);signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
 baseline=prepare_single(a,c,scratch/'baseline',d,transport,'baseline')
 modular=prepare_single(b,c,scratch/'modular',d,transport,'modular')
 check(baseline[1]==modular[1],'Dry-run toolchain mismatch')
 x=cp_data(scratch/'baseline/dry.log');y=cp_data(scratch/'modular/dry.log')
 check(all(item[0]['components'] and item[0]['artifacts'] for item in (x,y)),'Real external component evidence missing')
 # Public source-only bounded exact rows. No raw absolute paths or compiler logs.
 print('RESOURCE_CP_BASELINE '+json.dumps(x,sort_keys=True,separators=(',',':')),flush=True)
 print('RESOURCE_CP_MODULAR '+json.dumps(y,sort_keys=True,separators=(',',':')),flush=True)
 print('RESOURCE_CP_DIAGNOSTIC '+json.dumps(classpath_compare(x,y),sort_keys=True,separators=(',',':')),flush=True)
 print('RESOURCE_CP_DRY_ONLY_PASS: diagnostic complete; previous ordered actual classpath HOLD unchanged.',flush=True)
def self_test():
 a={APP:{'flags':['same'],'plugins':[[1,'p']],'sources':[['common','x',[1,'s']]],'generated':[['common','gen',[1,'g']]],'classpath':[['existing',[1,'a']]],'analyzedLines':100}}
 b={APP:{**a[APP],'generated':[],'classpath':[['existing',[1,'a']],['resource_module',[1,'b']]],'analyzedLines':70},RESOURCE:{'sources':[],'generated':[['common','gen',[1,'g']]],'analyzedLines':30}}
 check(compare_inputs(a,b)['addedResourceClasspathEntries']==1,'Pair input positive')
 for bad in ('flags','plugins','sources','classpath'):
  changed=json.loads(json.dumps(b));changed[APP][bad]=[]
  try:compare_inputs(a,changed)
  except ValueError:pass
  else:raise AssertionError(bad)
 x=b'  1: ldc #12 // String #456 resource\\n'
 y=b'  1: ldc #999   // String #456 resource\\n'
 z=b'  1: ldc #99 // String #457 resource\\n'
 check(normalize_instruction_line(x)==normalize_instruction_line(y) and normalize_instruction_line(x)!=normalize_instruction_line(z),'JVM code literal witness')
 test='RESOURCE_PAIR_DRY_STAGE=invocation\nRESOURCE_PAIR_DRY_STAGE=settings\nRESOURCE_PAIR_DRY_GRAPH=24,1,1\nRESOURCE_PAIR_DRY_MISSING=0\nRESOURCE_PAIR_DRY_EXTRA='+'a'*64+'\nRESOURCE_PAIR_DRY_REJECT=graph_delta\nsecret.example?q=never-print'
 result=dry_diagnostic(test,'baseline');check(result['missing']==[BASE_GRAPH[0]] and result['extra_hashes']==['a'*64] and 'secret.example' not in json.dumps(result),'Bounded diagnostic witness')
 check(dry_diagnostic(test,'modular')['missing']==[APP],'Modular diagnostic fixed IDs')
 check(dry_diagnostic('Could not compile initialization script. private_url','baseline')['categories']==['init_script_compilation'],'Generic startup category')
 arow={'position':0,'role':'gradle_public_artifact','name':'a.jar','projectPath':None,'kind':'file','bytes':1,'sha':'a'*64}
 brow={**arow,'position':1,'name':'b.jar','sha':'b'*64};resource={'position':2,'role':'resource_module','name':'classes.jar','projectPath':'composeApp/resources/build/classes.jar','kind':'planned_missing'}
 empty={'components':[],'artifacts':[]}
 order=classpath_compare((empty,[arow,brow]),(empty,[{**brow,'position':0},{**arow,'position':1},resource]))
 check(order['existingMultisetEqual'] and not order['orderedExistingEqual'] and len(order['moved'])==2 and order['firstDifference']==0,'Order-only diagnostic')
 altered=classpath_compare((empty,[arow,brow]),(empty,[arow,{**brow,'sha':'c'*64},resource]));check(not altered['existingMultisetEqual'] and len(altered['missing'])==len(altered['extra'])==1,'Payload change diagnostic')
 print('Resource pair input, fixed dry diagnostic, ordered/multiset comparison self-test PASS')
if __name__=='__main__':
 check(len(sys.argv)==2 and sys.argv[1] in ('admit','media-metadata','pair','self-test'),'Exact invocation required')
 os.umask(0o077)
 {'admit':control,'media-metadata':metadata,'pair':pair,'self-test':self_test}[sys.argv[1]]()
