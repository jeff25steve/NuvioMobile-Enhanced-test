"""Research-only narrow independent-cold bookkeeping diagnostic.
Never modify/reuse history. No raw paths, hashes, timestamps or values returned.
"""
import hashlib, os, pathlib, re, stat
CACHEABLE="composeApp/build/kotlin/compileAndroidMain/cacheable"
LAST="last-build.bin"
CAP=50000
HEX=re.compile(r"[a-f0-9]{64}\Z")
HEADER=bytes.fromhex("aced0005770c")
EMPTY_MAP=b"\0"*4
def check(ok):
 if not ok:raise ValueError("Cold history diagnostic rejected")
def relpath(s):
 check(type(s) is str and 0<len(s)<=512 and not s.startswith("/") and "\\" not in s and all(x not in ("",".","..") for x in s.split("/")))
 return s
def flatten(declared):
 check(type(declared) is dict and 0<len(declared)<=64)
 result={}
 def put(key,value):
  check(key not in result and len(result)<CAP)
  check(type(value) is dict and value.get("kind") in ("absent","dir","file"))
  k=value["kind"]
  check(set(value)==({"kind","bytes","sha256"} if k=="file" else {"kind"}))
  if k=="file":check(type(value["bytes"]) is int and 0<=value["bytes"]<=256*1024**2 and type(value["sha256"]) is str and HEX.fullmatch(value["sha256"]))
  result[key]=value
 for root,entry in declared.items():
  relpath(root);check(type(entry) is dict)
  if entry.get("kind")=="dir":
   check(set(entry)=={"kind","entries"} and type(entry["entries"]) is dict)
   put((root,""),{"kind":"dir"})
   for path,value in entry["entries"].items():
    relpath(path);check(value.get("kind") in ("dir","file"));put((root,path),value)
  else:put((root,""),entry)
 return result
def category(root,path):
 if root!=CACHEABLE:return "non_history_output"
 if path==LAST:return "last_build_record"
 if path=="shrunk-classpath-snapshot.bin" or path=="abi-snapshot.bin":return "classpath_snapshot"
 if path.startswith("caches-jvm/"):return "incremental_cache_tables"
 if path.startswith("cri/"):return "reference_index_tables"
 return "other_history"
def compare_declared(prior,current):
 a,b=flatten(prior),flatten(current)
 added=set(b)-set(a);removed=set(a)-set(b)
 type_drift={k for k in set(a)&set(b) if a[k]["kind"]!=b[k]["kind"]}
 changed={k for k in set(a)&set(b) if a[k]!=b[k] and k not in type_drift}
 counts={}
 for k in added|removed|type_drift|changed:
  c=category(*k);counts[c]=counts.get(c,0)+1
 exact=not (added or removed or type_drift or changed)
 only_timestamp_candidate=not (added or removed or type_drift) and changed=={(CACHEABLE,LAST)}
 p=a.get((CACHEABLE,LAST),{});v=b.get((CACHEABLE,LAST),{})
 only_timestamp_candidate=only_timestamp_candidate and p.get("kind")==v.get("kind")=="file" and p.get("bytes")==v.get("bytes")==18 and p.get("sha256")!=v.get("sha256")
 return dict(exact=exact,inventory_equal=not(added or removed or type_drift),added=len(added),removed=len(removed),type_changes=len(type_drift),changed=len(changed),categories=dict(sorted(counts.items())),only_timestamp_candidate=only_timestamp_candidate)
def exact_empty_map_timestamp(raw,lower_ms,upper_ms):
 check(type(raw) is bytes and len(raw)==18 and raw[:6]==HEADER and raw[14:]==EMPTY_MAP)
 check(type(lower_ms) is int and type(upper_ms) is int and 0<lower_ms<=upper_ms and upper_ms-lower_ms<=3_600_000)
 stamp=int.from_bytes(raw[6:14],"big",signed=True)
 check(lower_ms<=stamp<=upper_ms)
 return True
def verify_timestamp_record(root,declared,lower_ms,upper_ms):
 """Open only the exact pinned file after matching declared raw hash.
 Verify 18-byte empty-map format and in-run time; return boolean only.
 """
 root=pathlib.Path(root).absolute();check(root==root.resolve(strict=True))
 p=root/CACHEABLE/LAST
 check(p==p.resolve(strict=True))
 record=flatten(declared).get((CACHEABLE,LAST),{});check(record.get("kind")=="file" and record.get("bytes")==18)
 fd=os.open(p,os.O_RDONLY|os.O_NOFOLLOW)
 with os.fdopen(fd,"rb") as f:
  s=os.fstat(f.fileno());check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and s.st_size==18)
  raw=f.read(19)
 check(hashlib.sha256(raw).hexdigest()==record["sha256"])
 return exact_empty_map_timestamp(raw,lower_ms,upper_ms)
def cold_result(prior,current,classes_equal,stubs_equal,public_timestamp_verified,cold_timestamp_verified):
 diff=compare_declared(prior,current)
 check(type(classes_equal) is bool and type(stubs_equal) is bool and type(public_timestamp_verified) is bool and type(cold_timestamp_verified) is bool)
 if classes_equal and stubs_equal and diff["exact"]:verdict="EXACT_COLD_PARITY"
 elif classes_equal and stubs_equal and diff["only_timestamp_candidate"] and public_timestamp_verified and cold_timestamp_verified:verdict="COLD_SEMANTIC_PARITY_EXPECTED_LAST_BUILD_TIMESTAMP"
 else:verdict="HOLD"
 return dict(verdict=verdict,classes_equal=classes_equal,stubs_equal=stubs_equal,public_timestamp_verified=public_timestamp_verified,cold_timestamp_verified=cold_timestamp_verified,**diff)

# Exact authenticated public donor runner interval, observed 2027-01-02T10:34:45.643Z–10:40:07.260Z.
# This bounded proof is only for the public producer's fixed 18-byte KGP history record.
CACHE_ROOT=CACHEABLE
LAST_BUILD=LAST
CLASS_ROOT="composeApp/build/classes/kotlin/android/main"
DONOR_START_MS=1798886085643
DONOR_END_MS=1798886407260
def verify_public_donor_timestamp(prior):
 check(set(prior)=={CLASS_ROOT,CACHEABLE})
 record=flatten(prior).get((CACHEABLE,LAST),{})
 check(record.get("kind")=="file" and record.get("bytes")==18 and HEX.fullmatch(record.get("sha256","")))
 check(0<DONOR_END_MS-DONOR_START_MS<400_000)
 expected=record["sha256"]
 # All candidates have exact Java OOS primitive stream header, a single time
 # in the authenticated public producer interval, and zero ABI map entries.
 matches=0
 for stamp in range(DONOR_START_MS,DONOR_END_MS+1):
  candidate=HEADER+stamp.to_bytes(8,"big",signed=True)+EMPTY_MAP
  if hashlib.sha256(candidate).hexdigest()==expected: matches+=1
 check(matches==1)
 return True

def verify_cold_history(prior,current,raw,wall_start,wall_end):
 check(set(prior)==set(current)=={CLASS_ROOT,CACHEABLE})
 diff=compare_declared(prior,current)
 # Fixed-category counts only; no paths, hashes or values emitted.
 if not diff["only_timestamp_candidate"]:
  print("STOCK COLD HISTORY HOLD: "+str(diff["categories"])+", inventory_equal="+str(diff["inventory_equal"]).lower())
  raise ValueError("Independent cold history differs beyond exact known timestamp")
 check(verify_public_donor_timestamp(prior))
 record=flatten(current).get((CACHEABLE,LAST),{})
 check(hashlib.sha256(raw).hexdigest()==record["sha256"])
 check(exact_empty_map_timestamp(raw,wall_start,wall_end))
 print("STOCK COLD HISTORY CATEGORY: last_build_record=1, inventory_equal=true, public_timestamp_verified=true, cold_timestamp_verified=true")
 return True
