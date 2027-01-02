"""Research-only representative synthetic Supabase DEX dataflow witness.
No arbitrary string search, no private values/logs, no production APK claim.
Optimized-away or unsupported method shape is INCONCLUSIVE and never passes.
"""
import json, os, pathlib, re, selectors, signal, stat, subprocess, time
P=pathlib.Path
OWNER="com.nuvio.app.core.network.ServerConfigurationKt"
CONFIG="com.nuvio.app.core.network.ServerConfiguration"
MAX_MAP=256*1024**2
MAX_CODE=4*1024**2
CLASS=re.compile(r"^([^\s]+) -> ([^\s]+):$")
METHOD=re.compile(r"^\s+(?:[0-9]+:[0-9]+:)?([^\s]+) ([^\s(]+)\(([^)]*)\)(?::[0-9]+(?::[0-9]+)?)? -> ([^\s]+)$")
REG=re.compile(r"[vp][0-9]{1,5}\Z")
IDENT=re.compile(r"[A-Za-z0-9_$.\-/]+\Z")
STRING="Ljava/lang/String;"

def check(ok):
 if not ok: raise ValueError("Mapped synthetic DEX witness inconclusive")

def regular(path,cap):
 p=P(path).absolute();check(p==p.resolve(strict=True));s=p.lstat()
 check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and 0<s.st_size<=cap)
 return p

def mapping_candidates(path):
 p=regular(path,MAX_MAP);owner=None;obf=None;config=None;candidates=set();total=0
 with p.open('rb') as f:
  while True:
   raw=f.readline(65537)
   if not raw:break
   total+=len(raw);check(total<=MAX_MAP and len(raw)<=65536)
   line=raw.decode('utf-8','strict').rstrip('\r\n')
   h=CLASS.fullmatch(line)
   if h:
    owner,obf=h.groups()
    if owner==CONFIG:
     check(config is None or config==obf);config=obf
    continue
   m=METHOD.fullmatch(line)
   if m:
    ret,name,args,renamed=m.groups()
    direct=(owner==OWNER and name=="officialConfiguration")
    qualified=name==OWNER+".officialConfiguration"
    if (direct or qualified) and ret==CONFIG and args=="":
     check(obf is not None and IDENT.fullmatch(obf) and IDENT.fullmatch(renamed))
     candidates.add((obf,renamed));check(len(candidates)<=8)
 check(config is not None and IDENT.fullmatch(config) and candidates)
 return config,sorted(candidates)

def descriptor(name):
 check(IDENT.fullmatch(name));return "L"+name.replace('.','/')+";"

def registers(s):
 s=s.strip()
 if " .. " in s:
  a,b=s.split(" .. ");check(REG.fullmatch(a) and REG.fullmatch(b) and a[0]==b[0])
  start,end=int(a[1:]),int(b[1:]);check(0<=end-start<=32)
  return [a[0]+str(i) for i in range(start,end+1)]
 out=[x.strip() for x in s.split(",")] if s else []
 check(len(out)<=33 and all(REG.fullmatch(x) for x in out));return out

def argument_width(desc):
 count=0;i=0
 while i<len(desc):
  c=desc[i];i+=1
  if c=="[":
   while i<len(desc) and desc[i]=="[":i+=1
   check(i<len(desc));c=desc[i];i+=1
   if c=="L":end=desc.find(";",i);check(end>=i);i=end+1
   else:check(c in "ZBSCIFJD")
   count+=1
  elif c=="L":end=desc.find(";",i);check(end>=i);i=end+1;count+=1
  else:check(c in "ZBSCIFJD");count+=2 if c in "JD" else 1
 check(count<=32);return count

def method_lines(code,klass,method,config):
 check(len(code)<=MAX_CODE)
 klassdesc=descriptor(klass);configdesc=descriptor(config)
 heads=[l for l in code.splitlines() if l.startswith(".class ")]
 check(not heads or (len(heads)==1 and heads[0].split()[-1]==klassdesc))
 # Official --class/--method emits only the method; full class output is
 # accepted only with its exact matching class header.
 if not heads:check(sum(l.startswith(".method ") for l in code.splitlines())==1)
 target=method+"()"+configdesc
 found=[];active=None
 for raw in code.splitlines():
  line=raw.strip()
  if line.startswith(".method "):
   check(active is None)
   if line.split()[-1]==target:check("static" in line.split());active=[]
   else:active=False
  elif line==".end method":
   if isinstance(active,list):found.append(active)
   active=None
  elif isinstance(active,list):
   active.append(line);check(len(active)<=2048)
 check(len(found)==1 and active is None)
 return found[0]

def prove_method(code,klass,method,config,label):
 check(label in ("a","b"));cfg=descriptor(config)
 want_url="https://stage-"+label+".example.invalid"
 want_key="synthetic-stage-"+label+"-nonsecret"
 values={};objects={};serial=0;returns=0;witnesses=0
 # Conservative straight-line abstract interpreter. Only known literal strings,
 # object identity, and constructor use count; unknown operations never pass.
 for line in method_lines(code,klass,method,config):
  if not line or line.startswith("#") or line.startswith((".registers ",".locals ",".line ",".prologue",".local ",".end local",".restart local")):continue
  if returns:check(False)
  m=re.fullmatch(r'const-string(?:/jumbo)? ([vp][0-9]+), ("(?:[^"\\]|\\.)*")',line)
  if m:
   values[m[1]]=("literal",json.loads(m[2]));continue
  m=re.fullmatch(r'new-instance ([vp][0-9]+), (L[^;]+;)',line)
  if m:
   serial+=1;values[m[1]]=("object",serial);objects[serial]=[m[2],False];continue
  m=re.fullmatch(r'move-object(?:/from16|/16)? ([vp][0-9]+), ([vp][0-9]+)',line)
  if m:values[m[1]]=values.get(m[2]);continue
  m=re.fullmatch(r'const(?:/4|/16|/high16|-wide(?:/16|/32|/high16)?)? ([vp][0-9]+), -?(?:0x[0-9a-fA-F]+|[0-9]+)(?:L)?',line)
  if m:
   values[m[1]]=None
   if line.startswith('const-wide'):values[m[1][0]+str(int(m[1][1:])+1)]=None
   continue
  m=re.fullmatch(r'invoke-direct(?:/range)? \{([^}]*)\}, (L[^;]+;)-><init>\(([^)]*)\)V',line)
  if m:
   regs=registers(m[1]);check(len(regs)==1+argument_width(m[3]))
   recv=values.get(regs[0]);check(recv and recv[0]=="object" and objects.get(recv[1],[None])[0]==m[2])
   # Any constructor of other objects is allowed only if no witnessed object
   # is passed, preserving the selected receiver's identity/contents.
   for r in regs[1:]:
    arg=values.get(r);check(not(arg and arg[0]=="object" and objects[arg[1]][1]))
   if m[2]==cfg:
    check(m[3].startswith(STRING+STRING) and len(regs)>=3 and values.get(regs[1])==("literal",want_url) and values.get(regs[2])==("literal",want_key))
    check(not objects[recv[1]][1]);objects[recv[1]][1]=True;witnesses+=1
   continue
  m=re.fullmatch(r'return-object ([vp][0-9]+)',line)
  if m:
   v=values.get(m[1]);check(v and v[0]=="object" and objects.get(v[1])==[cfg,True]);returns+=1;continue
  # Branches, calls with unknown effects, moves of primitives into tracked
  # registers, field writes, try/catch and unsupported optimizer shapes HOLD.
  check(False)
 check(witnesses==1 and returns==1)
 return True

def bounded_method_code(executable,apk,klass,target,env):
 p=P(executable).absolute();check(p==p.resolve(strict=True) and p.is_file())
 apk=regular(apk,512*1024**2)
 check(IDENT.fullmatch(klass) and type(target) is str and 0<len(target)<=4096 and re.fullmatch(r"[A-Za-z0-9_$<>]+\([^\s()]*\)[^\s()]+",target))
 args=[str(p),"dex","code","--class",klass,"--method",target,str(apk)]
 proc=subprocess.Popen(args,env=env,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,start_new_session=True)
 output=bytearray();deadline=time.monotonic()+30
 try:
  with selectors.DefaultSelector() as sel:
   sel.register(proc.stdout,selectors.EVENT_READ)
   while True:
    check(time.monotonic()<deadline)
    if not sel.select(min(0.5,max(0,deadline-time.monotonic()))):
     if proc.poll() is not None:break
     continue
    block=os.read(proc.stdout.fileno(),min(65536,MAX_CODE+1-len(output)))
    if not block:break
    output.extend(block);check(len(output)<=MAX_CODE)
  check(proc.wait(timeout=max(0.1,deadline-time.monotonic()))==0)
 finally:
  if proc.poll() is None:
   os.killpg(proc.pid,signal.SIGKILL);proc.wait()
  proc.stdout.close()
 return output.decode('utf-8','strict')

def bounded_code(executable,apk,klass,method,config,env):
 return bounded_method_code(executable,apk,klass,method+"()"+descriptor(config),env)

def verify(apkanalyzer,apk,mapping,label,env):
 """True only for a unique mapping-backed direct constructor/return witness."""
 check(label in ("a","b"))
 config,candidates=mapping_candidates(mapping);passed=0
 for klass,name in candidates:
  try:
   code=bounded_code(apkanalyzer,apk,klass,name,config,env)
   if prove_method(code,klass,name,config,label):passed+=1
  except (ValueError,OSError,UnicodeError,subprocess.SubprocessError):continue
 check(passed==1)
 return True
