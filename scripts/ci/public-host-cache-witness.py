#!/usr/bin/env python3
"""Read-only passive stock Gradle 9.9.4 cache witness. Never exports or restores."""
from __future__ import annotations
import hashlib, io, json, os, re, stat, tarfile, zlib
from pathlib import Path
from urllib.parse import unquote_plus, quote_plus

MAX_COMPRESSED = 256 * 1024**2
MAX_EXPANDED = 768 * 1024**2
MAX_FILE = 256 * 1024**2
MAX_MEMBERS = 50000
CHUNK = 1024**2
KEY = re.compile(r"[a-f0-9]{32}\Z")
PROPERTY = re.compile(r"[A-Za-z0-9_$.-]{1,180}\Z")
PREFIX = "NUVIO_PASSIVE_FRESH_COMPILER_ROOTS="

def need(ok, reason):
    if not ok: raise ValueError(reason)

def canonical(path):
    p = Path(path).absolute()
    need(p == p.resolve(strict=True), "noncanonical path")
    return p

def safe_name(name):
    need(type(name) is str and 0 < len(name) <= 1024 and all(
        part not in ("", ".", "..") and not any(ord(c) < 32 or c in "\\:" for c in part)
        for part in name.split("/")), "unsafe member path")
    return name

def output_property(encoded):
    # Gradle 9.9.4 TarBuildCacheEntryPacker.escape uses Java URLEncoder.
    # Admit only a canonical roundtrip of a bounded known-safe property name;
    # never decode the relative member path or use this as a filesystem path.
    need(type(encoded) is str and 0<len(encoded)<=540,"unknown output property")
    try: decoded=unquote_plus(encoded,encoding="utf-8",errors="strict")
    except UnicodeError: raise ValueError("noncanonical output property") from None
    need(PROPERTY.fullmatch(decoded) and quote_plus(decoded,safe="*-._")==encoded,"noncanonical output property")
    return decoded

def file_hash(stream, bound=MAX_FILE):
    h = hashlib.sha256(); size = 0
    while block := stream.read(CHUNK):
        size += len(block); need(size <= bound, "file size limit"); h.update(block)
    return size,h.hexdigest()

def readonly(path, bound):
    p = canonical(path)
    fd = os.open(p, os.O_RDONLY | os.O_NOFOLLOW)
    stream = os.fdopen(fd,"rb")
    st = os.fstat(fd)
    if not (stat.S_ISREG(st.st_mode) and st.st_nlink == 1 and st.st_size <= bound):
        stream.close(); raise ValueError("unsafe regular file")
    return stream

class SingleGzip(io.RawIOBase):
    """Bounded single gzip stream; no filename/comment/extra field, no trailing bytes."""
    def __init__(self, source):
        self.source = source; self.hash = hashlib.sha256(); self.in_count = self.out_count = 0
        self.decoder = zlib.decompressobj(31); self.pending = b""; self.finished = False
        head = self._read(10)
        need(len(head)==10 and head[:3]==b"\x1f\x8b\x08" and head[3]==0, "unexpected gzip header")
        self.pending = head
    def _read(self,n):
        b=self.source.read(n); self.in_count+=len(b); self.hash.update(b)
        need(self.in_count<=MAX_COMPRESSED,"compressed size limit")
        return b
    def readable(self): return True
    def readinto(self, dest):
        if self.finished: return 0
        while True:
            if not self.pending: self.pending=self._read(CHUNK)
            need(bool(self.pending),"truncated gzip")
            data=self.decoder.decompress(self.pending,min(len(dest),CHUNK))
            self.pending=self.decoder.unconsumed_tail
            self.out_count+=len(data); need(self.out_count<=MAX_EXPANDED,"expanded size limit")
            if self.decoder.eof:
                need(not self.decoder.unused_data and not self.pending and not self._read(1),"trailing compressed bytes")
                self.finished=True
            if data:
                dest[:len(data)]=data; return len(data)
            if self.finished: return 0

class AuditTarInfo(tarfile.TarInfo):
    # Reject hidden global/longname records and bound local PAX before parsing.
    def _proc_pax(self, archive):
        need(self.type==tarfile.XHDTYPE and 0<self.size<=64*1024,"unsupported extended header")
        return super()._proc_pax(archive)
    def _proc_gnulong(self, archive):
        raise ValueError("unsupported GNU extension")

def metadata(raw, key, task, gradle):
    need(len(raw)<=4096,"origin metadata size")
    rows={}
    for line in raw.decode("ascii").splitlines():
        if line.startswith("#"):
            need(line=="#Generated origin information" or re.fullmatch(r"#[A-Za-z]{3} [A-Za-z]{3} [0-9]{2} [0-9:]{8} [A-Z]{2,5} [0-9]{4}",line),"unexpected origin comment")
            continue
        name,sep,value=line.partition("=")
        need(sep and name not in rows,"duplicate/invalid origin field"); rows[name]=value
    need(set(rows)=={"buildCacheKey","buildInvocationId","creationTime","executionTime","gradleVersion","identity","type"},"unknown origin fields")
    need(rows["buildCacheKey"]==key and rows["gradleVersion"]==gradle and
         rows["identity"]==task.replace(":","\\:") and rows["type"]=="org.gradle.api.internal.tasks.execution.TaskExecution" and
         re.fullmatch(r"[a-z0-9]{26}",rows["buildInvocationId"]) and
         re.fullmatch(r"[0-9]{1,16}",rows["creationTime"]) and re.fullmatch(r"[0-9]{1,12}",rows["executionTime"]),"origin identity mismatch")

def parse_log(log, task):
    key_pat=re.compile(r"Build cache key for task '"+re.escape(task)+r"' is ([a-f0-9]{32})\Z")
    stored_pat=re.compile(r"Stored cache entry for task '"+re.escape(task)+r"' with cache key ([a-f0-9]{32})\Z")
    keys=[]; stored=[]; roots=[]
    with readonly(log,64*1024**2) as stream:
        while raw:=stream.readline(256*1024+1):
            need(len(raw)<=256*1024,"log line bound")
            line=raw.decode("utf-8").rstrip("\r\n")
            if m:=key_pat.fullmatch(line): keys.append(m[1])
            if m:=stored_pat.fullmatch(line): stored.append(m[1])
            if line.startswith(PREFIX): roots.append(json.loads(line[len(PREFIX):]))
    need(len(keys)==len(stored)==len(roots)==1 and keys==stored,"not exactly one fresh stored compiler witness")
    paths=roots[0]
    need(type(paths) is list and 0<len(paths)<=64 and all(type(x) is str for x in paths) and len(paths)==len(set(paths)),"invalid declared roots")
    return keys[0],paths

def snapshots(project, roots, allowed):
    project=canonical(project); allowed=canonical(project/allowed)
    result={}; budget=[0,0]
    for name in roots:
        safe_name(name)
        p=project/name
        need(p.is_relative_to(allowed) and p!=allowed and p==p.resolve(strict=False),"declared root escapes")
        need(not any(p.is_relative_to(project/x) or (project/x).is_relative_to(p) for x in result),"overlapping declared roots")
        rows={}
        def add(f, rel):
            budget[0]+=1; need(budget[0]<=MAX_MEMBERS and f==f.resolve(strict=True),"linked/large output tree")
            s=f.lstat()
            if stat.S_ISDIR(s.st_mode): rows[rel]=("dir",)
            else:
                need(stat.S_ISREG(s.st_mode),"nonregular output")
                with readonly(f,MAX_FILE) as stream: size,digest=file_hash(stream)
                budget[1]+=size; need(budget[1]<=MAX_EXPANDED,"output byte limit")
                rows[rel]=("file",size,digest)
        if not p.exists(): rows[""]=("absent",)
        else:
            add(p,"")
            if p.is_dir():
                for x in p.rglob("*"):
                    rel=x.relative_to(p).as_posix(); safe_name(rel); add(x,rel)
        result[name]=rows
    return result

def audit(project, cache_dir, log, task, allowed, gradle="9.9.4"):
    key,root_paths=parse_log(log,task)
    return audit_entry(project,cache_dir,key,root_paths,task,allowed,gradle)

def audit_entry(project, cache_dir, key, root_paths, task, allowed, gradle="9.9.4"):
    need(type(key) is str and KEY.fullmatch(key),"invalid cache key")
    need(type(root_paths) is list and 0<len(root_paths)<=64 and all(type(x) is str for x in root_paths) and len(root_paths)==len(set(root_paths)),"invalid declared roots")
    expected=snapshots(project,root_paths,allowed)
    path=canonical(cache_dir)/key
    groups={}; seen=set(); budget=0; origin=False
    with readonly(path,MAX_COMPRESSED) as source:
        original=os.fstat(source.fileno()); gzip=SingleGzip(source)
        with io.BufferedReader(gzip,buffer_size=64*1024) as decoded:
            with tarfile.open(fileobj=decoded,mode="r|",tarinfo=AuditTarInfo) as archive:
                for entry in archive:
                    name=safe_name(entry.name)
                    need(name not in seen and len(seen)<MAX_MEMBERS,"duplicate/large tar")
                    seen.add(name)
                    need(entry.uid==entry.gid==0 and not entry.uname and not entry.gname and
                         entry.type in (tarfile.REGTYPE,tarfile.DIRTYPE) and not entry.linkname and
                         set(entry.pax_headers)<= {"mtime","path"} and
                         ("path" not in entry.pax_headers or entry.pax_headers["path"].rstrip("/")==name) and
                         ("mtime" not in entry.pax_headers or re.fullmatch(r"[0-9]{1,16}(?:\.[0-9]{1,12})?",entry.pax_headers["mtime"])),"unsupported tar member metadata")
                    if name=="METADATA":
                        need(not origin and entry.isfile() and entry.size<=4096,"origin metadata shape")
                        metadata(archive.extractfile(entry).read(),key,task,gradle); origin=True; continue
                    first,sep,rel=name.partition("/")
                    absent=first.startswith("missing-tree-")
                    need(absent or first.startswith("tree-"),"unknown output property")
                    prop=output_property(first.removeprefix("missing-tree-" if absent else "tree-"))
                    rows=groups.setdefault(prop,{})
                    need(rel not in rows,"duplicate output member")
                    if absent:
                        need(not sep and entry.isfile() and entry.size==0,"missing output shape")
                        rows[rel]=("absent",)
                    elif entry.isdir(): need(entry.size==0,"directory payload"); rows[rel]=("dir",)
                    else:
                        need(0<=entry.size<=MAX_FILE,"output entry bound")
                        size,digest=file_hash(archive.extractfile(entry))
                        budget+=size; need(size==entry.size and budget<=MAX_EXPANDED,"payload bound")
                        rows[rel]=("file",size,digest)
                # The tar stream may buffer beyond its zero end marker; all remaining bytes must be zero.
                while tail:=archive.fileobj.read(CHUNK): need(not any(tail),"nonzero tar trailer")
            need(gzip.finished,"gzip did not reach validated end")
        after=os.fstat(source.fileno())
        need((original.st_dev,original.st_ino,original.st_size,original.st_mtime_ns)==(after.st_dev,after.st_ino,after.st_size,after.st_mtime_ns),"cache entry changed")
    need(origin and len(groups)==len(expected),"origin/declared property count mismatch")
    mapping={}
    for prop,rows in groups.items():
        matches=[name for name,inventory in expected.items() if inventory==rows]
        need(len(matches)==1,"property mapping ambiguous or unmatched")
        mapping[prop]=matches[0]
    need(len(set(mapping.values()))==len(expected),"property mapping is not bijective")
    return {"key":key,"bytes":gzip.in_count,"sha256":gzip.hash.hexdigest(),"properties":mapping,"members":len(seen)}
