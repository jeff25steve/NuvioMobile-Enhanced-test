"""Synthetic changed-DEX profile witness, never a production profile waiver.
Official profgen strict dump must individually bind profile to corresponding APK.
Only a proven canonical HRF equality receipt can excuse baseline.prof bytes.
"""
import hashlib, pathlib, re, stat, zipfile
P=pathlib.Path
PROFILE='assets/dexopt/baseline.prof'
MAX_PROFILE=1572864
MAX_HRF=32*1024**2
RULE=re.compile(r'[HSP]*L[^\s;]+;(?:->[^\s]+)?\Z')
def check(ok):
 if not ok:raise ValueError('Synthetic baseline profile semantics rejected')
def regular(p,cap):
 p=P(p).absolute();check(p==p.resolve(strict=True));s=p.lstat()
 check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and 0<s.st_size<=cap);return p
def sha(p):
 with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def profile_bytes(apk):
 p=regular(apk,512*1024**2)
 with zipfile.ZipFile(p) as z:
  hits=[i for i in z.infolist() if i.filename==PROFILE]
  check(len(hits)==1);i=hits[0]
  check(not i.is_dir() and stat.S_IFMT(i.external_attr>>16) in (0,stat.S_IFREG) and not i.flag_bits&1 and 0<i.file_size<MAX_PROFILE)
  with z.open(i) as f:b=f.read(MAX_PROFILE)
  check(len(b)==i.file_size)
 return b
def canonical_hrf(path):
 raw=regular(path,MAX_HRF).read_bytes();lines=raw.decode('utf-8','strict').splitlines()
 check(0<len(lines)<=200000 and all(0<len(l)<=4096 and RULE.fullmatch(l) for l in lines))
 # Preserve multiplicity and every H/S/P flag/descriptor; only order is canonicalized.
 return tuple(sorted(lines))
def make_receipt(app_a,app_b,profile_a,profile_b,hrf_a,hrf_b):
 a=regular(app_a,512*1024**2);b=regular(app_b,512*1024**2)
 pa=regular(profile_a,MAX_PROFILE-1).read_bytes();pb=regular(profile_b,MAX_PROFILE-1).read_bytes()
 check(pa==profile_bytes(a) and pb==profile_bytes(b))
 ha,hb=canonical_hrf(hrf_a),canonical_hrf(hrf_b);check(ha==hb)
 # Local-only receipt after official strict profiler success for each arm.
 return dict(kind='official-profgen-strict-hrf',rules=len(ha),apkA=sha(a),apkB=sha(b),profileA=hashlib.sha256(pa).hexdigest(),profileB=hashlib.sha256(pb).hexdigest())
def admit_receipt(receipt,app_a,app_b,profile_a_sha,profile_b_sha):
 check(type(receipt) is dict and set(receipt)=={'kind','rules','apkA','apkB','profileA','profileB'} and receipt['kind']=='official-profgen-strict-hrf' and type(receipt['rules']) is int and 0<receipt['rules']<=200000)
 check(receipt['apkA']==sha(regular(app_a,512*1024**2)) and receipt['apkB']==sha(regular(app_b,512*1024**2)) and receipt['profileA']==profile_a_sha and receipt['profileB']==profile_b_sha)
 return True
