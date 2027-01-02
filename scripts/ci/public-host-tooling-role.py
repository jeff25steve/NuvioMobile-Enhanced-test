#!/usr/bin/env python3
"""Read-only public host role witness; no upload, no cache restoration, no other entries."""
from __future__ import annotations
import hashlib, importlib.util, io, json, os, re, stat, subprocess, sys, zipfile
from pathlib import Path
sys.dont_write_bytecode=True
spec=importlib.util.spec_from_file_location("stock_cache_witness",Path(__file__).with_name("public-host-cache-witness.py"))
w=importlib.util.module_from_spec(spec);spec.loader.exec_module(w)
BASE="5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5"
FIXTURE="c5cc46dce5d582ee791bab54ac8ba9ab686d60d4216b160078ac283e00918e10"
STUB="3e19d0ef3e1413764eb645414ffa8bb61c68ef96befc5cc0e26f3b3ccfd9f9b4"
STUB_CLASS="627aa433117220030ce4932a826fe04645bf29c99acc84c04b603b56c87daf1b"
STUB_NAME="com/nuvio/app/core/build/abi/AppVersionBackend.class"
TASK=":composeApp:compileAndroidMain"
PINS={
    "composeApp/build.gradle.kts":"0929f8848e2909e8ecdf29df35bf621289686951",
    "buildSrc/src/main/kotlin/com/nuvio/build/AppVersionAbi.kt":"9e1d41b7cf0d2717900bebc942094acffc3a5c25",
    "scripts/ci/prepare-host-runtime-properties.py":"29911474f136fa338b62c2c6710cb1aa160dfa71",
}
def sha(b):return hashlib.sha256(b).hexdigest()
def blob(b):return hashlib.sha1(f"blob {len(b)}\0".encode()+b).hexdigest()
def read(path,limit):
    with w.readonly(path,limit) as stream:data=stream.read(limit+1)
    w.need(len(data)<=limit,"input bound");return data
def private_json(path):
    w.need(stat.S_IMODE(path.lstat().st_mode)==0o600,"nonprivate witness file")
    def unique(rows):
        out={}
        for k,v in rows:w.need(k not in out,"duplicate witness field");out[k]=v
        return out
    return json.loads(read(path,16384),object_pairs_hook=unique)
def runtime_sources():
    # Exact current legacy generator + known nonsecret fixture, no network/credential lookup.
    values={
        "core/network/SupabaseConfig":dict(URL="https://host-validation.example.invalid",ANON_KEY="synthetic-host-publishable-key",FALLBACK_URL=""),
        "core/diagnostics/SentryConfig":dict(DSN=""),
        "features/tmdb/TmdbConfig":dict(API_KEY="synthetic-host-bundled-key"),
        "features/trakt/TraktConfig":dict(CLIENT_ID="",REDIRECT_URI="nuvio://auth/trakt"),
        "features/simkl/SimklConfig":dict(CLIENT_ID="",REDIRECT_URI="nuvio://auth/simkl",APP_NAME="nuvio"),
        "features/mdblist/MdbListConfig":dict(CLIENT_ID=""),
        "features/player/skip/IntroDbConfig":dict(URL=""),
        "features/details/ImdbEpisodeRatingsConfig":dict(IMDB_RATINGS_API_BASE_URL="",IMDB_TAPFRAME_API_BASE_URL="",OMDB_API_KEY=""),
        "features/debrid/PremiumizeConfig":dict(CLIENT_ID=""),
        "features/settings/CommunityConfig":dict(CONTRIBUTIONS_URL="https://host-validation.example.invalid/contributors",
            SUPPORTERS_WALL_URL="https://host-validation.example.invalid/supporters",DONATIONS_BASE_URL="",DONATIONS_DONATE_URL=""),
    }
    out={}
    for rel,constants in values.items():
        package,name=rel.rsplit("/",1)
        body=["package com.nuvio.app."+package.replace("/","."),"","object "+name+" {"]
        body+=['    const val '+k+' = "'+v+'"' for k,v in constants.items()]
        body+=["}"]
        out["com/nuvio/app/"+rel+".kt"]="\n".join(body).encode()
    return out
def verify_role(root):
    w.need(sha(read(root/"local.properties",1024))==FIXTURE,"synthetic runtime fixture drift")
    for p,h in PINS.items():w.need(blob(read(root/p,1024**2))==h,"public runtime recipe drift")
    expected=runtime_sources();actual={}
    generated=w.canonical(root/"composeApp/build/generated/runtime-config/legacy-kotlin")
    for p in generated.rglob("*"):
        w.need(p==p.resolve(strict=True),"linked generated runtime")
        if p.is_dir():continue
        rel=p.relative_to(generated).as_posix()
        w.need(rel in expected,"unexpected generated runtime source")
        data=read(p,65536);w.need(data==expected[rel],"generated public runtime mismatch")
        actual[rel]=sha(data)
    w.need(set(actual)==set(expected),"incomplete runtime generation")
    stub=root/"composeApp/build/generated/app-version-abi/stub/backend.jar"
    backend=root/"composeApp/build/generated/app-version-abi/host/backend.jar"
    w.need(sha(read(stub,1024**2))==STUB,"compile-only AppVersion stub mismatch")
    with zipfile.ZipFile(stub) as archive:
        w.need(archive.namelist()==[STUB_NAME] and sha(archive.read(STUB_NAME))==STUB_CLASS,"stub class mismatch")
    with zipfile.ZipFile(io.BytesIO(read(backend,1024**2))) as archive:
        w.need(archive.namelist()==[STUB_NAME] and archive.getinfo(STUB_NAME).file_size<=1024**2 and sha(archive.read(STUB_NAME))!=STUB_CLASS,"host runtime version backend missing")
    for path in ("androidApp/build","baselineProfile/build","composeApp/build/generated/runtime-config-abi-v1",
                 "composeApp/build/generated/app-version-abi/package","composeApp/build/generated/app-version-abi/ios-kotlin"):
        w.need(not os.path.lexists(root/path),"unexpected nonhost output scope")
    # Positive exact source classes for all ten runtime configurations. No backend stub in app output.
    dest=w.canonical(root/"composeApp/build/classes/kotlin/android/main")
    count=0;modules=0;total=0;rows={}
    for p in dest.rglob("*"):
        w.need(p==p.resolve(strict=True),"linked class result")
        if p.is_dir():continue
        rel=p.relative_to(dest).as_posix();count+=1
        w.need(count<=50000 and rel!=STUB_NAME,"unexpected class inventory")
        data=read(p,16*1024**2);total+=len(data);w.need(total<=512*1024**2,"class output byte bound")
        if rel.endswith(".class"):w.need(data[:4]==b"\xca\xfe\xba\xbe","invalid class")
        elif rel.endswith(".kotlin_module"):modules+=1
        else:raise ValueError("unexpected compiler destination entry")
        rows[rel]=sha(data)
    w.need(count>10000 and modules==1 and all(p[:-3]+".class" in rows for p in expected),"incomplete public host class result")
    return {"runtimeSources":actual,"stubSha256":STUB,"classAndModuleFiles":count,"classManifestSha256":sha(json.dumps(rows,sort_keys=True,separators=(",",":")).encode())}
def main():
    e=os.environ
    w.need(e.get("NUVIO_PUBLIC_HOST_TOOLING_WITNESS")=="1" and e.get("GITHUB_ACTIONS")=="true" and
           e.get("GITHUB_REPOSITORY")=="jeff25steve/NuvioMobile-Enhanced-test" and
           e.get("GITHUB_EVENT_NAME")=="push" and e.get("GITHUB_REF")=="refs/heads/research/public-host-tooling-witness-20270102","wrong research context")
    root=w.canonical(e["GITHUB_WORKSPACE"])
    w.need(root==Path.cwd().resolve(),"wrong checkout")
    def git(*args):
        return subprocess.check_output(["git","-C",str(root),*args],timeout=30,text=True).strip()
    w.need(git("rev-parse","HEAD")==e["GITHUB_SHA"] and git("rev-list","--parents","-n","1","HEAD").split()[1:]==[BASE] and not git("status","--porcelain","--untracked-files=normal"),"wrong source parent/head or dirty checkout")
    witness=w.canonical(Path(e["RUNNER_TEMP"])/"nuvio-public-host-tooling-witness")
    event=private_json(witness/"event.json");roots=private_json(witness/"roots.json")
    w.need(type(event) is dict and set(event)=={"schema","task","key","freshStore"} and type(event["schema"]) is int and
           event["schema"]==1 and event["task"]==TASK and event["freshStore"] is True and type(event["key"]) is str and w.KEY.fullmatch(event["key"]),"invalid tooling event")
    role=verify_role(root)
    guh=w.canonical(e.get("GRADLE_USER_HOME",str(Path(e["HOME"])/".gradle")))
    result=w.audit_entry(root,guh/"caches/build-cache-1",event["key"],roots,TASK,"composeApp/build")
    # No raw file contents, no cache bytes, no artifact upload. Only finite public digest receipt.
    print("PUBLIC_HOST_TOOLING_WITNESS="+json.dumps({"role":role,"stockEntry":result},sort_keys=True,separators=(",",":")))
if __name__=="__main__":
    try:main()
    except Exception:print("PUBLIC_HOST_TOOLING_WITNESS=UNAVAILABLE");sys.exit(2)
