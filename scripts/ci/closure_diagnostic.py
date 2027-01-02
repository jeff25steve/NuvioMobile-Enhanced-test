"""Bounded read-only classification of exact AGP R8 program-root closure. No paths/values escape."""
from collections import Counter
import hashlib, json, os, pathlib, stat, sys, zipfile
P=pathlib.Path
CLASS='com/nuvio/app/core/build/abi/RuntimeConfigBackend.class'
MAX_ROOTS=4096
MAX_ZIP=512*1024**2
MAX_ENTRIES=200000
MAX_AGGREGATE_ENTRIES=2000000
MAX_CLASS=64*1024
CATEGORIES=frozenset({'input_inventory','root_missing','root_noncanonical','root_special','root_hardlink','root_size','root_io','archive_bad','archive_empty','archive_entries','archive_aggregate','archive_duplicate_backend','backend_source_inventory','backend_source_invalid','member_invalid','member_size','member_codec','class_magic','backend_mismatch','backend_count','duplicate_roots'})
class Rejected(ValueError):
 def __init__(self,code):self.code=code;super().__init__('Closure diagnostic rejected')
def require(ok,code):
 if not ok:raise Rejected(code)
def root_type(path,cap):
 p=P(path).absolute()
 try:
  # lstat rejects missing paths and preserves symlink distinctions before resolve.
  s=p.lstat()
  require(p==p.resolve(strict=True),'root_noncanonical')
 except FileNotFoundError:raise Rejected('root_missing')
 except (OSError,RuntimeError):raise Rejected('root_io')
 if stat.S_ISDIR(s.st_mode):return p,'directory'
 require(stat.S_ISREG(s.st_mode),'root_special')
 require(s.st_nlink==1,'root_hardlink');require(0<s.st_size<=cap,'root_size');return p,'archive'
def class_bytes(raw):
 require(8<=len(raw)<=MAX_CLASS,'member_size');require(raw[:4]==b'\xca\xfe\xba\xbe','class_magic');return hashlib.sha256(raw).digest()
def archive_member(p,counts,exact=False):
 try:
  with zipfile.ZipFile(p) as z:
   infos=z.infolist();counts['entries']+=len(infos)
   require(len(infos)<=MAX_ENTRIES,'archive_entries');require(counts['entries']<=MAX_AGGREGATE_ENTRIES,'archive_aggregate')
   require(len(infos)>0,'archive_empty') # old strict policy retained; diagnostic only
   hits=[x for x in infos if x.filename==CLASS]
   require(len(hits)<=1,'archive_duplicate_backend')
   if exact:require(len(infos)==len(hits)==1,'backend_source_inventory')
   if not hits:return None
   x=hits[0];require(not x.is_dir() and stat.S_IFMT(x.external_attr>>16) in (0,stat.S_IFREG) and not x.flag_bits&1,'member_invalid')
   require(8<=x.file_size<=MAX_CLASS and 0<x.compress_size<=1024**2,'member_size')
   require(x.compress_type in (zipfile.ZIP_STORED,zipfile.ZIP_DEFLATED),'member_codec')
   with z.open(x) as stream:raw=stream.read(MAX_CLASS+1)
   require(len(raw)==x.file_size,'member_size');return class_bytes(raw)
 except (zipfile.BadZipFile,RuntimeError,NotImplementedError,EOFError):raise Rejected('archive_bad')
 except OSError:raise Rejected('root_io')
def audit(roots,backend):
 counts=Counter({'roots':0,'archive_roots':0,'directory_roots':0,'entries':0,'backend_hits':0,'exact_hits':0,'mismatch_hits':0,'direct_source_roots':0,'other_exact_hits':0});errors=Counter()
 def mark(e):errors[e.code if e.code in CATEGORIES else 'input_inventory']+=1
 if type(roots) is not list or not 0<len(roots)<=MAX_ROOTS or type(backend) is not str or len(backend)>4096 or not all(type(x) is str and 0<len(x)<=4096 for x in roots):
  errors['input_inventory']+=1;return {'status':'HOLD','counts':dict(counts),'categories':dict(errors)}
 counts['roots']=len(roots)
 expected=None
 try:
  p,kind=root_type(backend,MAX_ZIP);require(kind=='archive','backend_source_invalid');expected=archive_member(p,counts,True);require(expected is not None,'backend_source_invalid')
 except Rejected as e:mark(e);errors['backend_source_invalid']+=int(e.code!='backend_source_invalid')
 if len(set(roots))!=len(roots):errors['duplicate_roots']+=1
 for path in roots:
  try:
   p,kind=root_type(path,MAX_ZIP)
   if p==P(backend).absolute():counts['direct_source_roots']+=1
   if kind=='directory':
    counts['directory_roots']+=1
    target=p/CLASS
    if not os.path.lexists(target):continue
    target,target_kind=root_type(target,MAX_CLASS);require(target_kind=='archive','root_special')
    raw=target.read_bytes();got=class_bytes(raw)
   else:
    counts['archive_roots']+=1;got=archive_member(p,counts)
   if got is None:continue
   counts['backend_hits']+=1
   if expected is not None and got==expected:
    counts['exact_hits']+=1
    if p!=P(backend).absolute():counts['other_exact_hits']+=1
   else:counts['mismatch_hits']+=1;errors['backend_mismatch']+=1
  except Rejected as e:mark(e)
  except OSError:errors['root_io']+=1
 if counts['backend_hits']!=1 or counts['exact_hits']!=1:errors['backend_count']+=1
 return {'status':'PASS' if not errors else 'HOLD','counts':dict(counts),'categories':dict(sorted(errors.items()))}
def cli():
 try:
  raw=sys.stdin.buffer.read(2*1024**2+1);require(len(raw)<=2*1024**2,'input_inventory');data=json.loads(raw);require(type(data) is dict and set(data)=={'roots','backend'},'input_inventory');result=audit(data['roots'],data['backend'])
 except (ValueError,TypeError,KeyError,UnicodeError):result=audit([],None)
 print('PACKAGE_CLOSURE_DIAGNOSTIC '+json.dumps(result,sort_keys=True,separators=(',',':')))
 return 0 if result['status']=='PASS' else 1
if __name__=='__main__':raise SystemExit(cli())
