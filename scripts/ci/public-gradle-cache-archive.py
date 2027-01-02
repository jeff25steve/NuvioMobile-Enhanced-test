#!/usr/bin/env python3
"""Isolated public compiler cache only: bounded opaque whole-cache archive, no Gradle entry parsing."""
import argparse, hashlib, json, os, re, stat, zipfile
from pathlib import Path
MAX_ARCHIVE=512*1024*1024
MAX_FILE=256*1024*1024
MAX_ENTRIES=4096
MAX_RECEIPT=1024*1024
CHUNK=1024*1024
PART=re.compile(r"[A-Za-z0-9._-]{1,128}\Z")
def require(ok,msg):
    if not ok: raise ValueError(msg)
def canonical(p,exists=True):
    p=Path(p).absolute()
    require(p==p.resolve(strict=exists), "Noncanonical or symlink path")
    return p
def namecheck(n):
    require(type(n) is str and 0<len(n)<=512 and all(
        PART.fullmatch(x) and x not in (".","..") for x in n.split("/")), "Invalid entry name")
def strict_object(rows):
    out={}
    for k,v in rows:
        require(k not in out,"Duplicate receipt key");out[k]=v
    return out
def invalid_constant(_): raise ValueError("Invalid receipt constant")
def hash_stream(f,dest=None,limit=MAX_ARCHIVE):
    h=hashlib.sha256();size=0
    while True:
        b=f.read(CHUNK)
        if not b:break
        size+=len(b);require(size<=limit,"Byte bound exceeded")
        h.update(b)
        if dest is not None:dest.write(b)
    return size,h.hexdigest()
def strict_read(p,max_bytes):
    p=canonical(p);require(p.is_file() and p.stat().st_nlink==1,"Invalid regular input")
    with p.open("rb") as f:
        b=f.read(max_bytes+1)
    require(len(b)<=max_bytes,"Input too large")
    return b
def pack(root,archive,receipt):
    root,archive,receipt=canonical(root),canonical(archive,False),canonical(receipt,False)
    require(root.is_dir() and not archive.is_relative_to(root) and not receipt.is_relative_to(root)
            and archive!=receipt and not archive.exists() and not receipt.exists(),"Invalid pack paths")
    entries=[];total=0
    # Controlled, quiescent synthetic output tree; no concurrent writer.
    with zipfile.ZipFile(archive,"x",compression=zipfile.ZIP_STORED) as z:
        def collect(p,kind):
            nonlocal total
            require(len(entries)<MAX_ENTRIES,"Entry cap")
            name=p.relative_to(root).as_posix();namecheck(name)
            st=p.lstat()
            info=zipfile.ZipInfo(name+("/" if kind=="dir" else ""), (2000,1,1,0,0,0))
            info.create_system=3
            info.external_attr=((stat.S_IFDIR|0o700) if kind=="dir" else (stat.S_IFREG|0o600))<<16
            if kind=="dir":
                require(stat.S_ISDIR(st.st_mode),"Non-directory child")
                z.writestr(info,b"");entries.append(dict(path=name,kind=kind,size=0))
            else:
                require(stat.S_ISREG(st.st_mode) and st.st_nlink==1 and st.st_size<=MAX_FILE,"Invalid regular child")
                require(total+st.st_size<=MAX_ARCHIVE,"Total byte cap before streaming")
                with p.open("rb") as f,z.open(info,"w") as w:
                    size,sha=hash_stream(f,w,MAX_FILE)
                require(size==st.st_size,"Changed file")
                total+=size;require(total<=MAX_ARCHIVE,"Total byte cap")
                entries.append(dict(path=name,kind=kind,size=size,sha256=sha))
        for base,dirs,files in os.walk(root,followlinks=False):
            dirs.sort();files.sort()
            for n in dirs:collect(Path(base)/n,"dir")
            for n in files:collect(Path(base)/n,"file")
    require(entries and any(e["kind"]=="file" for e in entries),"Empty cache")
    with archive.open("rb") as f:size,sha=hash_stream(f)
    doc=dict(schema=1,archiveBytes=size,archiveSha256=sha,entries=sorted(entries,key=lambda e:e["path"]))
    raw=(json.dumps(doc,sort_keys=True,separators=(",",":"))+"\n").encode()
    require(len(raw)<=MAX_RECEIPT,"Receipt too large")
    with receipt.open("xb") as f:f.write(raw)
    print(hashlib.sha256(raw).hexdigest())
def restore(archive,receipt,target,expected):
    archive,receipt,target=canonical(archive),canonical(receipt),canonical(target,False)
    require(archive.is_file() and archive.stat().st_nlink==1 and not target.exists()
            and not archive.is_relative_to(target) and not receipt.is_relative_to(target),"Invalid restore paths")
    raw=strict_read(receipt,MAX_RECEIPT)
    require(re.fullmatch(r"[a-f0-9]{64}",expected) and hashlib.sha256(raw).hexdigest()==expected,"Receipt identity mismatch")
    d=json.loads(raw,object_pairs_hook=strict_object,parse_constant=invalid_constant)
    require(type(d) is dict and set(d)=={"schema","archiveBytes","archiveSha256","entries"} and type(d["schema"]) is int and d["schema"]==1,
            "Receipt schema")
    require(type(d["archiveBytes"]) is int and 0<d["archiveBytes"]<=MAX_ARCHIVE and
            type(d["archiveSha256"]) is str and re.fullmatch(r"[a-f0-9]{64}",d["archiveSha256"]),"Archive identity")
    rows=d["entries"];require(type(rows) is list and 0<len(rows)<=MAX_ENTRIES,"Entry inventory")
    by={};total=0
    for e in rows:
        require(type(e) is dict and e.get("kind") in ("dir","file"),"Entry schema")
        k=e["kind"];require(set(e)==({"path","kind","size"} if k=="dir" else {"path","kind","size","sha256"}),"Entry fields")
        n=e["path"];namecheck(n);require(n not in by and type(e["size"]) is int and 0<=e["size"]<=MAX_FILE,"Duplicate or invalid size")
        require((e["size"]==0 if k=="dir" else type(e["sha256"]) is str and re.fullmatch(r"[a-f0-9]{64}",e["sha256"])),"Entry digest/dir size")
        by[n]=e;total+=e["size"]
    require(total<=MAX_ARCHIVE and any(e["kind"]=="file" for e in rows),"Total size")
    for n in by:
        for parent in Path(n).parents:
            if str(parent)!=".":require(by.get(parent.as_posix(),{}).get("kind")=="dir","Missing/conflicting parent")
    with archive.open("rb") as af:
        size,sha=hash_stream(af)
        require(size==d["archiveBytes"] and sha==d["archiveSha256"],"Archive bytes mismatch")
        af.seek(0)
        with zipfile.ZipFile(af) as z:
            infos=z.infolist();require(len(infos)==len(by),"Archive inventory count")
            seen={}
            for info in infos:
                n=info.filename[:-1] if info.is_dir() else info.filename
                namecheck(n);e=by.get(n);require(e is not None and n not in seen,"Unexpected/duplicate archive entry")
                mode=info.external_attr>>16
                require(info.create_system==3 and info.compress_type==zipfile.ZIP_STORED and not(info.flag_bits&1)
                        and info.file_size==info.compress_size==e["size"] and
                        ((info.is_dir() and e["kind"]=="dir" and stat.S_ISDIR(mode)) or
                         (not info.is_dir() and e["kind"]=="file" and stat.S_ISREG(mode))),"Invalid archive type/size")
                seen[n]=info
            target.mkdir(mode=0o700)
            for n,e in sorted(by.items(),key=lambda kv:(kv[0].count("/"),kv[0])):
                dest=target/n
                if e["kind"]=="dir":dest.mkdir(mode=0o700)
                else:
                    with z.open(seen[n],"r") as f,dest.open("xb") as w:
                        size,sha=hash_stream(f,w,MAX_FILE)
                    require(size==e["size"] and sha==e["sha256"],"Restored file hash mismatch")
    print("Opaque synthetic cache restore verified; no Gradle entry decoded")
def main():
    a=argparse.ArgumentParser(description=__doc__);a.add_argument("mode",choices=["pack","restore"])
    a.add_argument("--root",required=True);a.add_argument("--archive",required=True);a.add_argument("--receipt",required=True)
    a.add_argument("--receipt-sha");o=a.parse_args()
    if o.mode=="pack":
        require(o.receipt_sha is None,"Unexpected expected receipt");pack(o.root,o.archive,o.receipt)
    else:
        require(o.receipt_sha is not None,"Missing expected receipt");restore(o.archive,o.receipt,o.root,o.receipt_sha)
if __name__=="__main__":main()
