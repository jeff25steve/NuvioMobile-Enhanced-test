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
SOURCE='93631f8165e14ba3365bdfac824340b3425b29a6'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/compose-resource-boundary-replay-prep-20270102'
PILOT={'.github/workflows/research-resource-pair.yml','scripts/ci/resource-pair-proof.py',
       'scripts/gradle/resource-pair.init.gradle','scripts/ci/audit_generated_resources.py',
       'scripts/ci/audit_stock_header_reflow.py','scripts/ci/KotlinModuleUnionWitness.java'}
DRIVER='scripts/ci/full-public-compiler-cache.py'
DRIVER_SHA='5b0cb59aa5af1edb6e6de6c2c44bdb604fddfbc25ace012466b809b8f9a56a0c'
DONOR_RUN=53285344156
DONOR_ARTIFACT=18461296317
DONOR_SHA='5d4ace0d1d61d874d31de71d2d122320525dd485fc2eb1669d6d1d1b35a1a088'
DONOR_PROOF='b0db918a6cdb2a1625a7a97f9f1aa1a30bf36dddc039c0fbd8d98534b28be1ce'
DONOR_KEY='cf20cfd764f7acb167c051eed4387606'
DONOR_CACHE='3bb109d929bfdf4e8c6404b21f33e6717d12ebe0583c93877b8e31f448dd3b0b'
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
 class NoRedirect(urllib.request.HTTPRedirectHandler):
  def redirect_request(self,*args,**kwargs):return None
 opener=urllib.request.build_opener(NoRedirect())
 def get(path):
  req=urllib.request.Request('https://api.github.com/repos/'+REPO+'/actions/'+path,headers={'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28'})
  with opener.open(req,timeout=30) as f:
   raw=f.read(1024**2+1);check(f.status==200 and len(raw)<=1024**2,'Public metadata bound');return json.loads(raw)
 run=get('runs/'+str(DONOR_RUN));art=get('artifacts/'+str(DONOR_ARTIFACT));w=art['workflow_run']
 check(run['id']==DONOR_RUN and run['workflow_id']==477691490 and run['head_sha']==DONOR and run['head_branch']=='research/full-public-stock-cache-20270102' and run['event']=='push' and run['run_attempt']==1 and run['status']=='completed' and run['conclusion']=='success' and run['repository']['id']==run['head_repository']['id']==1400738910,'Public donor run mismatch')
 check(art['id']==DONOR_ARTIFACT and art['name']=='full-public-stock-cache-53285344156-1' and art['size_in_bytes']==49027568 and art['digest']=='sha256:'+DONOR_SHA and art['expired'] is False and art['expires_at']=='2027-01-03T10:40:05Z' and w['id']==DONOR_RUN and w['head_sha']==DONOR and w['head_branch']=='research/full-public-stock-cache-20270102' and w['repository_id']==w['head_repository_id']==1400738910,'Exact public donor artifact mismatch')
 import datetime
 check(datetime.datetime.fromisoformat(art['expires_at'].replace('Z','+00:00'))-datetime.datetime.now(datetime.timezone.utc)>=datetime.timedelta(minutes=45),'Donor artifact expiry too close')
 print('Exact current public stock donor artifact metadata admitted; isolated replay only.')

def donor_transport(a,b,d,scratch):
 incoming=canonical(P(os.environ['RUNNER_TEMP'])/'nuvio-resource-donor')
 ctx=dict(schema=1,event=DONOR,tree=DONOR_TREE,run=str(DONOR_RUN),attempt='1',task=d.TASK,phase='producer',distribution='full',ios='appstore',flags=d.FLAGS)
 prior=d.verify_proof(incoming,DONOR_PROOF,ctx)
 check(prior['key']==DONOR_KEY and prior['cacheReceiptSha256']==DONOR_CACHE and len(prior['payload']['classes'])==13091,'Donor proof identity mismatch')
 d.install_media(a,incoming);d.install_media(b,incoming)
 arm=scratch/'baseline';arm.mkdir(mode=0o700)
 transport=arm/'transport';shutil.move(str(incoming),str(transport));check(not os.path.lexists(incoming) and d.verify_proof(transport,DONOR_PROOF,ctx)==prior,'Public transport move drift')
 return prior,transport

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
 cp_ids=[]
 for pos,(path,row) in enumerate(zip(cp,classpath)):
  name=P(path).name;safe=name if re.fullmatch(r'[A-Za-z0-9_.$+-]{1,200}',name) else 'name-sha256:'+sha(name.encode())
  cp_ids.append({'position':pos,'role':row[0],'name':safe,'fingerprint':row[1]})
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
 return {'classpath':classpath,'classpathIdentities':cp_ids,'plugins':pluginmap,'sources':retained,'generated':generated,'flags':flags}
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
def stage_call(root,control_root,scratch,env,d,phase,dry=False):
 check(phase in ('baseline','prep','compile') and (not dry or phase=='prep'),'Unexpected stage')
 disk_guard(scratch)
 flags=d.FLAGS if phase=='baseline' else ['--no-build-cache' if x=='--build-cache' else x for x in d.FLAGS]
 args=[str(root/'gradlew'),*flags,'--project-cache-dir',str(scratch/'project')]
 if phase=='baseline':args+=['-I',str(root/'scripts/gradle/full-public-compiler-cache.init.gradle'),'-Dnuvio.realCache.mode=replay',f'-Dnuvio.realCache.root={root}',f'-Dnuvio.realCache.dir={scratch/"cache"}']
 args+=['-I',str(control_root/'scripts/gradle/resource-pair.init.gradle'),f'-Dnuvio.resourcePair.phase={phase}',f'-Dnuvio.resourcePair.root={root}',f'-Dnuvio.resourcePair.project={scratch/"project"}']
 if dry:args.append('--dry-run')
 log=scratch/('dry.log' if dry else 'gradle.log' if phase=='baseline' else phase+'.log');start=time.monotonic();failure=None
 with log.open('x') as out:
  proc=subprocess.Popen(args+[APP],cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
  try:
   active=False
   with log.open('r',encoding='utf-8',errors='strict') as reader:
    while proc.poll() is None:
     if log.stat().st_size>MAX_LOG or time.monotonic()-start>=900:failure='resource_bound';break
     disk_guard(scratch)
     if phase in ('baseline','prep'):
      while True:
       pos=reader.tell();line=reader.readline(4*1024**2+1)
       if not line.endswith('\n'):
        if len(line)>4*1024**2:failure='line_bound';break
        reader.seek(pos);break
       line=line.rstrip('\r\n')
       if line.startswith('> Task '):active=line=='> Task '+APP
       match=d.KEY.fullmatch(line)
       if (phase=='baseline' and match and match[1]!=DONOR_KEY) or (phase=='baseline' and active and line.startswith("Caching disabled for task ':composeApp:compileAndroidMain'")) or (active and line.startswith('Kotlin source files:')):failure='unexpected_app_execution';break
      if failure:break
     time.sleep(1)
  finally:
   if proc.poll() is None:
    os.killpg(proc.pid,signal.SIGTERM)
    try:proc.wait(15)
    except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
 check(log.stat().st_size<=MAX_LOG,'Stage log bound');text=regular(log,MAX_LOG).read_text(errors='strict')
 def marks(prefix):return [json.loads(x[len(prefix):]) for x in text.splitlines() if x.startswith(prefix)]
 allowed={'invocation','context','settings','graph','compiler_inputs','argument_bound','argument_classpath','argument_capture','timing','prep_app_outcome','prep_output_inventory','app_outcome','resource_outcome','output_path'}
 rejected=[x.removeprefix('RESOURCE_STAGE_REJECT=') for x in text.splitlines() if x.startswith('RESOURCE_STAGE_REJECT=')];check(len(rejected)<=1 and all(x in allowed for x in rejected),'Unexpected stage marker')
 causes=[x.removeprefix('RESOURCE_STAGE_ARGUMENT_CAUSE=') for x in text.splitlines() if x.startswith('RESOURCE_STAGE_ARGUMENT_CAUSE=')]
 allowed_causes={'ClassNotFoundException','NoSuchFieldException','NoSuchMethodException','InvocationTargetException','IllegalAccessException','MissingMethodException','MissingPropertyException','IllegalStateException','IllegalArgumentException','ClassCastException','other'}
 check(len(causes)<=1 and all(x in allowed_causes for x in causes),'Unexpected argument capture cause')
 elapsed=round((time.monotonic()-start)*1000)
 ledger=marks('RESOURCE_STAGE_TASK=');check(len(ledger)<=46 and all(type(x) is dict and set(x)=={'task','status','ms'} and TASK_ID.fullmatch(x['task']) and x['status'] in {'FAILED','UP-TO-DATE','NO-SOURCE','FROM-CACHE','SKIPPED','FRESH','NO-WORK'} and type(x['ms']) is int and x['ms']>=0 for x in ledger),'Invalid stage task ledger')
 print('RESOURCE_STAGE_RECEIPT '+json.dumps({'phase':phase,'dry':dry,'wallMs':elapsed,'returncode':proc.returncode,'failure':failure,'reject':rejected,'argumentCauses':causes,'tasks':ledger},sort_keys=True),flush=True)
 check(failure is None and proc.returncode==0 and not rejected and text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Resource stage failed; raw public compiler log withheld')
 graph=marks('RESOURCE_STAGE_GRAPH=');check(len(graph)==1 and len(graph[0])==(24 if phase=='baseline' else 46) and len(set(graph[0]))==len(graph[0]) and all(TASK_ID.fullmatch(t) for t in graph[0]),'Wrong exact stage graph')
 argsrows=marks('RESOURCE_STAGE_ARGS=');results=marks('RESOURCE_STAGE_RESULT=')
 if dry:check(not ledger and not argsrows and not results,'Dry stage executed a task')
 else:
  check(len(argsrows)==1 and type(argsrows[0]) is list and all(type(x) is str for x in argsrows[0]) and len(ledger)==len(graph[0]) and {x['task'] for x in ledger}==set(graph[0]),'Incomplete actual stage witness')
  if phase=='prep':check(text.count('RESOURCE_STAGE_PREP_APP_SKIPPED=1')==1 and len(results)==1 and results[0]['task']==RESOURCE and {x['task']:x['status'] for x in ledger}[APP]=='SKIPPED','Prep app must deliberately skip')
  else:check(len(results)==(1 if phase=='baseline' else 2) and set(x['task'] for x in results)==({APP} if phase=='baseline' else {APP,RESOURCE}),'Actual compiler result inventory')
 return log,graph[0],argsrows[0] if argsrows else None,{x['task']:x['ms'] for x in ledger},results,elapsed

def clean_prep(root):
 no_private(root)
 for rel in ('composeApp/build/classes/kotlin/android/main','composeApp/build/kotlin/compileAndroidMain'):
  p=root/rel;check(not os.path.lexists(p) or (p.is_dir() and not any(x.is_file() for x in p.rglob('*'))),'Prep created app compiler outputs')

def stage_results(root,rows):
 result={}
 for row in rows:
  check(type(row) is dict and set(row)=={'task','destination'} and row['task'] not in result,'Invalid result entry')
  dest=canonical(root/row['destination']);check(dest.is_relative_to(root/'composeApp/build') or dest.is_relative_to(root/'composeApp/resources/build'),'Unexpected output root');result[row['task']]=dest
 return result

def stage_stub(root):return {x:sha(regular(root/'composeApp/build/generated'/x/'stub/backend.jar',1024**2).read_bytes()) for x in ('app-version-abi','runtime-config-abi-v1')}

def compare_inputs(a,b):
 x,y=a[APP],b[APP]
 check(x['flags']==y['flags'] and x['plugins']==y['plugins'],'Ordered non-source compiler flags/plugins changed')
 check(x['sources']==y['sources'],'Ordered application source bytes changed')
 check(not y['generated'] and x['generated'],'Unexpected application generator inputs')
 check(x['classpath']==[r for r in y['classpath'] if r[0]=='existing'] and any(r[0]=='resource_module' for r in y['classpath']),'Existing ordered classpath changed beyond resource module')
 check(not b[RESOURCE]['sources'] and b[RESOURCE]['generated'],'Resource module compiler includes non-resource source')
 return {'baselineAnalyzedLines':x['analyzedLines'],'modularAppAnalyzedLines':y['analyzedLines'],'modularResourceAnalyzedLines':b[RESOURCE]['analyzedLines'],
         'baselineGeneratedSources':len(x['generated']),'resourceGeneratedSources':len(b[RESOURCE]['generated']),'retainedAppSources':len(y['sources']),'addedResourceClasspathEntries':sum(r[0]=='resource_module' for r in y['classpath'])}
def resource_classpath_ownership(root,args,resource_dest,resource_classes):
 import zipfile
 entries=args[args.index('-classpath')+1].split(os.pathsep);owner=root/'composeApp/resources/build'
 found=[canonical(x) for x in entries if P(x).is_relative_to(owner)]
 check(0<len(found)<=2,'Unexpected resource module classpath additions')
 actual_names=set(resource_classes);check(actual_names and all(x.startswith(RES_PKG) for x in actual_names),'Unexpected resource compiler class names')
 receipts=[];saw_classes=False
 for entry in found:
  rel=entry.relative_to(owner).as_posix()
  if entry==resource_dest:
   check(not saw_classes,'Duplicate resource compiler classpath');saw_classes=True;receipts.append({'kind':'exact_resource_class_directory','classes':len(actual_names)});continue
  check(entry.is_file() and entry.suffix=='.jar','Unexpected resource classpath type')
  regular(entry,64*1024**2)
  with zipfile.ZipFile(entry) as z:
   infos=z.infolist();names=[x.filename for x in infos if not x.is_dir()]
   check(len(infos)<=10000 and len(names)==len(set(names)) and all(not x.filename.startswith('/') and '..' not in P(x.filename).parts and not x.flag_bits&1 and stat.S_IFMT(x.external_attr>>16) in (0,stat.S_IFREG,stat.S_IFDIR) for x in infos),'Unexpected resource classpath jar inventory')
   classes={x for x in names if x.endswith('.class')};other=set(names)-classes
   if 'bundleAndroidMainClassesToCompileJar' in P(rel).parts and entry.name=='classes.jar':
    check(not saw_classes and classes==actual_names and all(x=='META-INF/MANIFEST.MF' or (x.startswith('META-INF/') and x.endswith('.kotlin_module')) for x in other),'Resource compile JAR class ownership drift')
    saw_classes=True;receipts.append({'kind':'resource_compile_jar','classes':len(classes),'classNamesSha256':sha(encoded(sorted(classes)))})
   elif 'generateAndroidMainRFile' in P(rel).parts and entry.name in ('R.jar','R-class.jar'):
    check(all(re.fullmatch(r'com/nuvio/app/resources/R(?:\$[A-Za-z0-9_]+)?\.class',x) for x in classes) and all(x=='META-INF/MANIFEST.MF' for x in other),'Resource R.jar namespace drift')
    receipts.append({'kind':'resource_r_jar','classes':len(classes),'classNamesSha256':sha(encoded(sorted(classes)))})
   else:raise ValueError('Unrecognized resource module classpath artifact; HOLD')
 check(saw_classes,'Resource classpath lacks exact generated class owner')
 return receipts

def pair():
 c,a,b=roots();d=load_driver(a);scratch=canonical(os.environ['RUNNER_TEMP'])/'nuvio-resource-replay-prep';check(not os.path.lexists(scratch),'Stale staged scratch');scratch.mkdir(mode=0o700)
 signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
 prior,transport=donor_transport(a,b,d,scratch);base_s=scratch/'baseline';mod_s=scratch/'modular';mod_s.mkdir(mode=0o700)
 mod_env,mod_identity=d.tool_environment(b,mod_s);check(mod_identity==prior['toolchain'],'Candidate toolchain drift')
 dry=stage_call(b,c,mod_s,mod_env,d,'prep',True);clean_prep(b)
 base_env,base_identity=d.tool_environment(a,base_s);check(base_identity==prior['toolchain'],'Baseline replay toolchain drift')
 d.archive(a,'restore',base_s,DONOR_CACHE)
 replay=stage_call(a,c,base_s,base_env,d,'baseline');key,payload=d.audit(a,replay[0],'replay');check(key==DONOR_KEY and payload==prior['payload'],'Actual baseline cache replay bytes drift')
 shutil.rmtree(base_s/'cache');shutil.rmtree(transport);check(not os.path.lexists(base_s/'cache') and not os.path.lexists(transport),'Public transport/cache not retired')
 baseline_input=compiler_inputs(replay[2],a,base_s,base_env);baseline_input['analyzedLines']=None
 print('RESOURCE_BASELINE_REPLAY '+json.dumps({'classFiles':len(payload['classes']),'key':key,'gradleMs':replay[5],'priorProducerGradleMs':prior['timingMs']['gradle'],'scope':'exact cache replay, KGP beforeTask argument witness, not fresh compiler timing'},sort_keys=True),flush=True)
 prep=stage_call(b,c,mod_s,mod_env,d,'prep');check(prep[1]==dry[1],'Candidate dry/actual prep graph drift');clean_prep(b)
 prep_outputs=d.marker(regular(prep[0],MAX_LOG).read_text(),'RESOURCE_STAGE_PREP_OUTPUTS=');check(type(prep_outputs) is list and prep_outputs==sorted(prior['payload']['declared']),'Prep declared app outputs differ from exact donor; HOLD')
 prep_app=compiler_inputs(prep[2],b,mod_s,mod_env);prep_app['analyzedLines']=None
 res_args,res_lines=reports(b,RESOURCE);res_input=compiler_inputs(res_args,b,mod_s,mod_env,True);res_input['analyzedLines']=res_lines
 resource_before_files,resource_before_module=class_parts(stage_results(b,prep[4])[RESOURCE]);resource_before=(resource_before_files,sha(regular(resource_before_module,16*1024**2).read_bytes()))
 # Fail closed BEFORE any candidate application compiler execution. Preserve ordered classpath; never accept a multiset-only match.
 first_inputs={APP:baseline_input};second_inputs={APP:prep_app,RESOURCE:res_input}
 from collections import Counter
 old_cp=baseline_input['classpath'];new_cp=prep_app['classpath'];retained=[x for x in new_cp if x[0]=='existing']
 def cp_detail(before,after):
  # Diagnostic only: bind safe basename, category, actual file/tree hash and positions; never show raw argv or path.
  old=[{k:v for k,v in row.items() if k!='position'} for row in before['classpathIdentities']]
  new=[{k:v for k,v in row.items() if k!='position'} for row in after['classpathIdentities'] if row['role']=='existing']
  x=[encoded(row).decode() for row in old];y=[encoded(row).decode() for row in new];ca,cb=Counter(x),Counter(y)
  return {'oldCount':len(x),'newExistingCount':len(y),'orderedIdentitiesEqual':x==y,'missing':[json.loads(k) for k,n in sorted((ca-cb).items()) for _ in range(n)],'extra':[json.loads(k) for k,n in sorted((cb-ca).items()) for _ in range(n)],'moved':[{'entry':json.loads(k),'before':[i for i,v in enumerate(x) if v==k],'after':[i for i,v in enumerate(y) if v==k]} for k in sorted(ca.keys()&cb.keys()) if [i for i,v in enumerate(x) if v==k]!=[i for i,v in enumerate(y) if v==k]],'resourceEntries':[r for r in after['classpathIdentities'] if r['role']=='resource_module']}
 detail=cp_detail(baseline_input,prep_app)
 print('RESOURCE_PREP_CLASSPATH_DIAGNOSTIC '+json.dumps(detail,sort_keys=True,separators=(',',':')),flush=True)
 print('RESOURCE_PREP_INPUTS '+json.dumps({'baselineCount':len(old_cp),'candidateCount':len(new_cp),'resourceEntries':len(new_cp)-len(retained),'orderedExistingEqual':old_cp==retained,'existingMultisetEqual':Counter(map(lambda x:encoded(x),old_cp))==Counter(map(lambda x:encoded(x),retained)),'sourceEqual':baseline_input['sources']==prep_app['sources'],'flagsEqual':baseline_input['flags']==prep_app['flags'],'pluginsEqual':baseline_input['plugins']==prep_app['plugins']},sort_keys=True),flush=True)
 compare_inputs(first_inputs,second_inputs)
 ownership=resource_classpath_ownership(b,prep[2],stage_results(b,prep[4])[RESOURCE],resource_before_files)
 print('RESOURCE_PREP_RESOURCE_ARTIFACT_OWNERSHIP '+json.dumps(ownership,sort_keys=True),flush=True)
 check(detail['orderedIdentitiesEqual'],'Existing classpath artifact names/order differ; HOLD')
 check(stage_stub(a)==stage_stub(b),'Compile ABI stubs differ before app')
 print('RESOURCE_PREP_EXACT_INPUT_GATE_PASS: enabling only fresh candidate app compiler in same isolated workspace.',flush=True)
 fresh=stage_call(b,c,mod_s,mod_env,d,'compile');check(fresh[1]==dry[1],'Candidate graph changed after prep');no_private(b)
 actual_app,args_lines=reports(b,APP);actual_input=compiler_inputs(actual_app,b,mod_s,mod_env);actual_input['analyzedLines']=args_lines
 recaptured=compiler_inputs(fresh[2],b,mod_s,mod_env);check({k:v for k,v in actual_input.items() if k!='analyzedLines'}==recaptured=={k:v for k,v in prep_app.items() if k!='analyzedLines'},'Actual candidate compiler args differ from pre-admission')
 current_results=stage_results(b,fresh[4]);resource_after_files,resource_after_module=class_parts(current_results[RESOURCE]);check((resource_after_files,sha(regular(resource_after_module,16*1024**2).read_bytes()))==resource_before,'Resource class/module state changed after prep')
 first=dict(results=stage_results(a,replay[4]),inputs=first_inputs,identity=base_identity,graph=replay[1],timings=replay[3],wall_ms=replay[5],dry_ms=None,stub=stage_stub(a),env=base_env)
 second=dict(results=current_results,inputs={APP:actual_input,RESOURCE:res_input},identity=mod_identity,graph=fresh[1],timings={**fresh[3],RESOURCE:prep[3][RESOURCE]},wall_ms=prep[5]+fresh[5],dry_ms=dry[5],stub=stage_stub(b),env=mod_env)
 check(first['identity']==second['identity'] and first['stub']==second['stub'],'Actual toolchain or compile ABI stub drift')
 oldgen=a/'composeApp/build/generated/compose/resourceGenerator';newgen=b/'composeApp/resources/build/generated/compose/resourceGenerator'
 generated=generation_compare(inventory(oldgen/'kotlin'),inventory(newgen/'kotlin'))
 check(generated['files']==54 and generated['baseline_bytes']==12067797 and generated['candidate_bytes']==12057815 and generated['visibility_changes']==4879 and generated['changed_pages']==16 and generated['rewraps']==71 and generated['transitions']=={'by->one':56,'colon->type':5,'type->by':10},'Known generated visibility/header witness changed')
 prepared=prepared_compare(inventory(oldgen/'preparedResources'),inventory(newgen/'preparedResources'))
 check(prepared=={'files':563,'bytes':11671100,'digest':'f02a549772263a30e6db2a2c1f6e01676fcccdc7c62b8e11c942bc0046e5caf5'},'Prepared asset drift')
 aa=a/'composeApp/build/generated/assets/copyAndroidMainComposeResourcesToAndroidAssets';ba=b/'composeApp/resources/build/generated/assets/copyAndroidMainComposeResourcesToAndroidAssets'
 x,y=walk_files(aa),walk_files(ba);check(x==y and len(x)==563 and sum(v[0] for v in x.values())==11671100 and sha(encoded(x))=='7e3b6c8a43c698b21cf8529c63099e71bb6aaee67516ec581997a17ec3e76849' and all(p.startswith('composeResources/nuvio.composeapp.generated.resources/') for p in x),'Generated asset byte drift')
 old,oldmod=class_parts(first['results'][APP]);new,newmod=class_parts(second['results'][APP]);res,resmod=class_parts(second['results'][RESOURCE])
 oldres={k:v for k,v in old.items() if k.startswith(RES_PKG)};oldapp={k:v for k,v in old.items() if k not in oldres}
 check(not any(k.startswith(RES_PKG) for k in new) and all(k.startswith(RES_PKG) for k in res) and set(oldres)==set(res),'Resource FQN ownership/inventory drift')
 differences=sum(1 for k in set(oldapp)|set(new) if oldapp.get(k)!=new.get(k))
 detail=debug_difference_counts(first['results'][APP],second['results'][APP],oldapp,new) if differences else {}
 print('RESOURCE_PAIR_CONSUMER_CLASS_DIFFERENCES='+json.dumps({'baseline':len(oldapp),'candidate':len(new),'different':differences,'inventoryEqual':set(oldapp)==set(new),'diagnostic':detail}),flush=True)
 check(oldapp==new,'Non-resource consumer class bytes differ')
 left=descriptors(first['env']['JAVA_HOME'],first['results'][APP],oldres);right=descriptors(second['env']['JAVA_HOME'],second['results'][RESOURCE],res)
 check(left==right,'Resource class JVM descriptors differ')
 baseline_code=code_witness(first['env']['JAVA_HOME'],first['results'][APP],oldres,scratch/'baseline')
 candidate_code=code_witness(second['env']['JAVA_HOME'],second['results'][RESOURCE],res,scratch/'modular')
 check(baseline_code==candidate_code,'Resource JVM instructions differ beyond constant-pool slot numbers; HOLD')
 baseline_bootstrap=bootstrap_directory(first['results'][APP],oldres)
 candidate_bootstrap=bootstrap_directory(second['results'][RESOURCE],res)
 check(baseline_bootstrap==candidate_bootstrap,'Resource bootstrap methods/dynamic constants differ; HOLD')
 # Exact existing public module metadata parser, compiled from same pinned Kotlin compiler.
 libs=list((P(first['env']['GRADLE_USER_HOME'])/'caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compiler-embeddable/2.5.0').rglob('kotlin-compiler-embeddable-2.5.0.jar'))
 stds=list((P(first['env']['GRADLE_USER_HOME'])/'caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.5.0').rglob('kotlin-stdlib-2.5.0.jar'))
 check(len(libs)==len(stds)==1,'Ambiguous pinned metadata parser tooling');lib, std=libs[0],stds[0]
 check(sha(regular(lib).read_bytes())=='16f389272d6bfd2a02dde9b2f5b99048de8a55ffa03877accb45ec46fba15b81' and sha(regular(std).read_bytes())=='6163cdd7e635d01bf9f0329f9b4e7f67bb46454497c235e82d129fee470183a7','Pinned metadata parser compiler/stdlib mismatch')
 java=str(P(first['env']['JAVA_HOME'])/'bin/java');witness=c/'scripts/ci/KotlinModuleUnionWitness.java'
 out=subprocess.check_output([java,'-Xmx128m','--class-path',str(lib)+os.pathsep+str(std),str(witness),str(oldmod),str(newmod),str(resmod)],env=first['env'],timeout=60,text=True)
 check(len(out)<16384,'Module mapping receipt bound');union=json.loads(out)
 check(type(union) is dict and union.get('moduleUnionEqual') is True and set(union)=={'moduleUnionEqual','baselineRows','candidateAppRows','candidateResourceRows','canonicalRowsSha256'},'Wrong module mapping receipt')
 print('RESOURCE_PAIR_MODULE_UNION '+json.dumps(union,sort_keys=True),flush=True)
 inputs=compare_inputs(first['inputs'],second['inputs'])
 print('RESOURCE_PAIR_PROOF '+json.dumps({'baselineDryMs':first['dry_ms'],'candidateDryMs':second['dry_ms'],'baselineReplayWallMs':first['wall_ms'],'candidateWallMs':second['wall_ms'],'baselineReplayTaskMs':first['timings'][APP],'candidateAppKotlinMs':second['timings'][APP],'candidateResourceKotlinMs':second['timings'][RESOURCE],'baselineReplayTaskMsMap':first['timings'],'candidateTaskMs':second['timings'],'consumerClasses':len(new),'resourceClasses':len(res),'resourceClassByteDifferences':sum(oldres[k]!=res[k] for k in res),'resourceDescriptorSha256':sha(left),'resourceInstructionTextWitness':baseline_code,'resourceBootstrapSemanticWitness':baseline_bootstrap,'resourceClassMetadataByteEqualityNotClaimed':True,'resourceAnnotationAndDebugAttributeByteEqualityNotClaimed':True,'generated':generated,'prepared':prepared,'assetDigest':sha(encoded(x)),'inputs':inputs,'scope':'public compiler only, exact baseline cache replay and fresh candidate, no cold speedup/APK/runtime/native host claim'},sort_keys=True),flush=True)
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
 import tempfile,zipfile
 with tempfile.TemporaryDirectory(prefix='nuvio-resource-owner-test-') as tmp:
  root=P(tmp).resolve();owner=root/'composeApp/resources/build';dest=owner/'classes/kotlin/android/main';dest.mkdir(parents=True)
  compilejar=owner/'intermediates/compile_library_classes_jar/androidMain/bundleAndroidMainClassesToCompileJar/classes.jar';compilejar.parent.mkdir(parents=True)
  name=RES_PKG+'Res.class';actual={name:[1,'a']}
  with zipfile.ZipFile(compilejar,'w') as z:z.writestr(name,b'class');z.writestr('META-INF/test.kotlin_module',b'module')
  check(resource_classpath_ownership(root,['-classpath',str(compilejar)],dest,actual)[0]['classes']==1,'Known resource compile JAR ownership')
  with zipfile.ZipFile(compilejar,'a') as z:z.writestr('unexpected/Other.class',b'bad')
  try:resource_classpath_ownership(root,['-classpath',str(compilejar)],dest,actual)
  except ValueError:pass
  else:raise AssertionError('Unknown resource class admitted')
 print('Resource staged replay/prep exact input self-test PASS')
if __name__=='__main__':
 check(len(sys.argv)==2 and sys.argv[1] in ('admit','media-metadata','pair','self-test'),'Exact invocation required')
 os.umask(0o077)
 {'admit':control,'media-metadata':metadata,'pair':pair,'self-test':self_test}[sys.argv[1]]()
