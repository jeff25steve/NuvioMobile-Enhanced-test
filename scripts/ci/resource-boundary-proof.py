#!/usr/bin/env python3
"""Source-only resource boundary experiment; no caches or artifacts published."""
import hashlib, json, os, pathlib, re, signal, stat, subprocess, sys, time
P=pathlib.Path
BASE="5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5"
SOURCE="15aae31faa3532fd7141d25f707b2c8cea2477f1"
REF="refs/heads/research/compose-resource-boundary-runtime-20270102"
REPO="jeff25steve/NuvioMobile-Enhanced-test"
PILOT={".github/workflows/research-compose-resource-boundary.yml",
       "scripts/ci/resource-boundary-proof.py","scripts/gradle/resource-boundary-proof.init.gradle"}
TASK=":composeResources:compileAndroidMain"
ASSET=":composeResources:copyAndroidMainComposeResourcesToAndroidAssets"
def need(c,msg):
    if not c: raise ValueError(msg)
def git(*a): return subprocess.check_output(["git",*a],timeout=30)
def leaves(ref):
    out={}
    for row in git("ls-tree","-rz",ref).split(b"\0"):
        if not row: continue
        meta,p=row.split(b"\t",1); mode,kind,oid=meta.decode().split()
        p=p.decode();need(p not in out,"duplicate tracked path");out[p]=(mode,oid)
    return out
def tree_hash(entries):
    root={}
    for p,v in entries.items():
        n=root; a=p.split("/")
        for x in a[:-1]: n=n.setdefault(x,{})
        n[a[-1]]=v
    def digest(node):
        rows=[]
        for k,v in node.items():
            if isinstance(v,dict): mode,oid,key="40000",digest(v),k+"/"
            else: mode,oid=v; key=k
            rows.append((key.encode(),mode.encode()+b" "+k.encode()+b"\0"+bytes.fromhex(oid)))
        data=b"".join(x for _,x in sorted(rows))
        return hashlib.sha1(f"tree {len(data)}\0".encode()+data).hexdigest()
    return digest(root)
def admit():
    need(os.environ.get("GITHUB_REPOSITORY")==REPO and os.environ.get("GITHUB_REF")==REF and
         os.environ.get("GITHUB_EVENT_NAME")=="push","wrong research context")
    need(git("rev-parse","HEAD").decode().strip()==os.environ["GITHUB_SHA"],"wrong event")
    need(git("rev-parse","HEAD^").decode().strip()==BASE and
         git("rev-list","--parents","-n","1","HEAD").decode().split()[1:]==[BASE],"wrong sole parent")
    need(git("ls-remote","--exit-code","origin","refs/heads/main-build-testing").decode().split()[0]==BASE,
         "protected parent moved")
    need(not git("status","--porcelain").strip() and not os.path.lexists("local.properties"),"dirty/private checkout")
    head=leaves("HEAD"); old=leaves(BASE)
    need(all(p not in old and head.get(p,("",))[0]=="100644" for p in PILOT),"research file drift")
    need(tree_hash({k:v for k,v in head.items() if k not in PILOT})==SOURCE,"resource source tree drift")
# Public source-only failure witness. Only fixed categories, admitted task names,
# simple generated Kotlin filenames, numeric coordinates and public compiler
# message categories are emitted. Never emit raw Gradle messages or full log.
TASK_ID=re.compile(r":composeResources:[A-Za-z][A-Za-z0-9]{0,100}\Z")
STATUS=set(("FAILED","UP-TO-DATE","NO-SOURCE","FROM-CACHE","SKIPPED","FRESH","NO-WORK"))
GUARD=set(("NOT_FRESH","DECLARED_OUTPUT_ESCAPE","COMPILER_DESTINATION_ESCAPE","COMPOSE_RUNTIME_CLASSPATH_MISSING"))
CATEGORY_RULES=(
    ("SDK_TARGET",r"Failed to find target with hash string|SDK location not found|Android SDK not found"),
    ("DEPENDENCY_RESOLUTION",r"Could not resolve all|Could not find [a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+|Could not resolve [a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+"),
    ("KOTLIN_COMPILATION",r"Compilation error\.|Kotlin compilation failed|Kotlin compiler failed"),
    ("COMPOSE_RUNTIME_MISSING",r"The Compose Compiler requires the Compose Runtime|IncompatibleComposeRuntimeVersionException"),
    ("KOTLIN_DAEMON",r"Could not connect to Kotlin compile daemon|Kotlin daemon compilation failed"),
    ("OUT_OF_MEMORY",r"OutOfMemoryError|Java heap space|GC overhead limit exceeded"),
    ("GRADLE_CONFIGURATION",r"A problem occurred configuring project|Could not determine the dependencies of task|Script compilation error"),
    ("VARIANT_RESOLUTION",r"No matching variant|Cannot choose between|Incompatible because"),
    ("GRADLE_TASK_PROPERTY",r"Some problems were found with the configuration of task|Cannot query the value of property|Could not get unknown property"),
    ("GRADLE_METHOD_API",r"Could not find method|No signature of method"),
    ("MISSING_INPUT",r"specified for property .* does not exist|Input file does not exist"),
    ("KOTLIN_METADATA",r"Module was compiled with an incompatible version of Kotlin|Inconsistent JVM-target compatibility"),
    ("RESOURCE_GENERATION",r"Resource generation failed|Failed to generate resource|Failed to process resources"),
    ("ANDROID_RESOURCE_LINK",r"Android resource linking failed|AAPT2.*failed"),
    ("UNEXPECTED_PROJECT",r"Non-resource project configuration|Refusing non-resource project"),
    ("GRAPH_REJECTED",r"Unadmitted resource-only graph"),
)
COMPILER_RULES=(
    ("UNRESOLVED_REFERENCE",r"Unresolved reference"),
    ("INTERNAL_VISIBILITY",r"Cannot access .*internal|Cannot access .*private"),
    ("TYPE_MISMATCH",r"Type mismatch|Argument type mismatch|Return type mismatch|Initializer type mismatch"),
    ("EXPECT_ACTUAL",r"has no corresponding expected|has no corresponding actual|Expected .* has no actual"),
    ("DUPLICATE_DECLARATION",r"Conflicting overloads|Redeclaration|Overload resolution ambiguity"),
    ("SYNTAX",r"Syntax error|Expecting "),
    ("COMPILER_INTERNAL",r"Backend Internal error|Exception while analyzing expression|CompilationException"),
)
# Extract only a syntactically constrained generated source basename/line/column.
# No source text, arbitrary symbols, paths, URLs, property values or stacks leave.
COMPILE_LINE=re.compile(r"^e: (?:file://)?[^\r\n]*?/generated/compose/resourceGenerator/kotlin/[^\r\n]*/([A-Za-z][A-Za-z0-9_]{0,120}\.kt):([0-9]{1,6}):([0-9]{1,6})\s+(.{1,1000})$")
def failure_diagnostic(text,phase):
    need(phase in ("dry","actual") and len(text)<=32*1024**2,"failure diagnostic bound")
    tasks=[];guards=set();cats=set();compiler=[];graph_rejected=[];messages=[]
    for line in text.splitlines():
        if len(line)>4096:continue
        if line.startswith("RESOURCE_TASK_STATUS="):
            try:r=json.loads(line.split("=",1)[1])
            except (ValueError,TypeError):continue
            if type(r) is dict and set(r)=={"task","status"} and type(r["task"]) is str and TASK_ID.fullmatch(r["task"]) and type(r["status"]) is str and r["status"] in STATUS and len(tasks)<64:
                tasks.append(r)
        elif line.startswith("RESOURCE_GUARD_FAILURE="):
            tag=line.split("=",1)[1]
            if tag in GUARD:guards.add(tag)
        elif line.startswith("RESOURCE_REJECTED_GRAPH="):
            try:r=json.loads(line.split("=",1)[1])
            except (ValueError,TypeError):continue
            if type(r) is list and len(r)<=64:
                graph_rejected=[p for p in r if type(p) is str and TASK_ID.fullmatch(p)]
                cats.add("GRAPH_REJECTED")
        # Exact safe Gradle sentence forms; arbitrary message bodies are never copied.
        clean=line.strip()
        m=re.fullmatch(r"Execution failed for task '(:composeResources:[A-Za-z][A-Za-z0-9]{0,100})'\.",clean)
        if m and len(messages)<8:messages.append("Execution failed for task "+m.group(1))
        m=re.fullmatch(r"Could not resolve all files for configuration '(:composeResources:[A-Za-z][A-Za-z0-9]{0,100})'\.",clean)
        if m and len(messages)<8:messages.append("Could not resolve files for "+m.group(1))
        for cat,pattern in CATEGORY_RULES:
            if re.search(pattern,line):cats.add(cat)
        match=COMPILE_LINE.fullmatch(line)
        if match and len(compiler)<12:
            f,row,col,msg=match.groups()
            cat=next((k for k,p in COMPILER_RULES if re.search(p,msg)),"OTHER_KOTLIN_DIAGNOSTIC")
            item={"file":f,"line":int(row),"column":int(col),"category":cat}
            # Only known Compose resource API symbols can be emitted, not
            # arbitrary raw literals or user-controlled identifiers.
            known=("Res","StringResource","DrawableResource","FontResource","PluralStringResource",
                   "StringArrayResource","ResourceItem","getResourceUri","readBytes","InternalResourceApi",
                   "ExperimentalResourceApi","ResourceContentHash","Qualifier","LanguageQualifier",
                   "RegionQualifier","ThemeQualifier","DensityQualifier")
            found=[name for name in known if re.search(r"(?<![A-Za-z0-9_])"+name+r"(?![A-Za-z0-9_])",msg)]
            if found:item["knownResourceSymbols"]=found
            compiler.append(item)
            cats.add("KOTLIN_COMPILATION")
    return {"phase":phase,"categories":sorted(cats or {"UNCLASSIFIED"}),"guards":sorted(guards),
            "recentTaskStatuses":tasks[-12:],"rejectedResourcePaths":graph_rejected,
            "compilerDiagnostics":compiler,"safeGradleMessages":messages}
def diagnostic_self_test():
    sample=("RESOURCE_TASK_STATUS={\"task\":\":composeResources:compileAndroidMain\",\"status\":\"FAILED\"}\n"
            "RESOURCE_TASK_STATUS={\"task\":\":other:secret\",\"status\":\"FAILED\"}\n"
            "* What went wrong:\nCompilation error. See log for more details\n"
            "e: file:///tmp/private/generated/compose/resourceGenerator/kotlin/commonResClass/nuvio/composeapp/generated/resources/Res.kt:5:9 Unresolved reference 'SECRET-value'.\n"
            "SECRET-value=https://example.com/private?token=SECRET-value\n")
    d=failure_diagnostic(sample,"actual")
    need(d["categories"]==["KOTLIN_COMPILATION"] and d["recentTaskStatuses"]==[{"task":TASK,"status":"FAILED"}] and
        d["compilerDiagnostics"]==[{"file":"Res.kt","line":5,"column":9,"category":"UNRESOLVED_REFERENCE"}],"diagnostic positive")
    need("SECRET-value" not in json.dumps(d) and "/tmp/private" not in json.dumps(d),"diagnostic disclosure")
    q=failure_diagnostic("Failed to find target with hash string 'android-37.1' in: /private/root\n","dry")
    need(q["categories"]==["SDK_TARGET"],"SDK category")
    q=failure_diagnostic("RESOURCE_GUARD_FAILURE=NOT_FRESH\nRESOURCE_GUARD_FAILURE=UNKNOWN_PRIVATE\n","actual")
    need(q["guards"]==["NOT_FRESH"],"guard category")
    q=failure_diagnostic("The Compose Compiler requires the Compose Runtime to be on the class path, but none could be found.\n","actual")
    need(q["categories"]==["COMPOSE_RUNTIME_MISSING"],"Compose runtime category")
    q=failure_diagnostic("unknown PRIVATE value\n","actual")
    need(q["categories"]==["UNCLASSIFIED"] and "PRIVATE" not in json.dumps(q),"unknown disclosure")
    print("Resource diagnostic self-test PASS")

def run(root,env,scratch,dry):
    args=[str(root/"gradlew"),"--no-daemon","--no-build-cache","--no-configuration-cache",
          "--configure-on-demand","--max-workers=2","--console=plain","--stacktrace","--info",
          "-Dorg.gradle.vfs.watch=false","-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
          "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
          "-Pnuvio.android.stringLayouts=false","--project-cache-dir",str(scratch/"project"),
          "-I",str(root/"scripts/gradle/resource-boundary-proof.init.gradle")]
    if dry:args.append("--dry-run")
    log=scratch/("graph.log" if dry else "resource.log")
    start=time.monotonic()
    with log.open("x") as f:
        p=subprocess.Popen(args+[TASK,ASSET],cwd=root,env=env,stdout=f,stderr=subprocess.STDOUT,start_new_session=True)
        try:
            while p.poll() is None:
                need(time.monotonic()-start<600 and log.stat().st_size<=32*1024**2,"resource task bound")
                time.sleep(1)
        finally:
            if p.poll() is None:
                os.killpg(p.pid,signal.SIGTERM)
                try:p.wait(15)
                except subprocess.TimeoutExpired:os.killpg(p.pid,signal.SIGKILL);p.wait()
    need(log.stat().st_size<=32*1024**2,"resource log bound")
    text=log.read_text()
    if p.returncode!=0:
        detail=failure_diagnostic(text,"dry" if dry else "actual")
        print("RESOURCE_FAILURE_DIAGNOSTIC="+json.dumps(detail,sort_keys=True,separators=(",",":")),flush=True)
        raise ValueError("resource invocation failed")
    need(text.count("BUILD SUCCESSFUL")==1 and "BUILD FAILED" not in text,"actual resource build not successful")
    need(text.count("RESOURCE_RUNTIME_CLASSPATH=true")==1,"actual Compose runtime classpath proof missing")
    def markers(prefix):return [json.loads(l[len(prefix):]) for l in text.splitlines() if l.startswith(prefix)]
    graphs=markers("RESOURCE_GRAPH=")
    need(len(graphs)==1,"missing graph proof")
    return graphs[0],markers("RESOURCE_RESULT="),round((time.monotonic()-start)*1000)
def inventory(root,kind):
    need(root.is_dir() and root.resolve()==root and not root.is_symlink(),"wrong output root")
    result={};total=0
    for p in root.rglob("*"):
        need(not p.is_symlink() and p.resolve()==p,"linked output")
        if p.is_dir():continue
        s=p.lstat();need(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and s.st_size<=64*1024**2,"invalid file")
        rel=p.relative_to(root).as_posix()
        if kind=="class":
            need(rel.startswith("nuvio/composeapp/generated/resources/") and rel.endswith(".class") or
                 rel.startswith("META-INF/") and rel.endswith(".kotlin_module"),"non-resource Kotlin class")
        elif kind=="asset":need(rel.startswith("composeResources/nuvio.composeapp.generated.resources/"),"wrong asset path")
        else:need(rel.endswith(".kt") and "/nuvio/composeapp/generated/resources/" in "/"+rel,"wrong generated Kotlin")
        total+=s.st_size;need(total<=256*1024**2 and len(result)<20000,"output bound")
        result[rel]=[s.st_size,hashlib.sha256(p.read_bytes()).hexdigest()]
    need(result,"empty output")
    return {"files":len(result),"bytes":total,"sha256":hashlib.sha256(json.dumps(result,sort_keys=True,separators=(",",":")).encode()).hexdigest()}
def safe_output(owner,rel):
    need(type(rel) is str and rel and not P(rel).is_absolute() and ".." not in P(rel).parts,"wrong relative output")
    p=owner/rel;need(p.resolve()==p and p.is_relative_to(owner) and p!=owner,"output escaped")
    return p
def compile():
    admit();root=P.cwd().resolve();scratch=P(os.environ["RUNNER_TEMP"])/"nuvio-resource-only"
    need(not os.path.lexists(scratch) and not os.path.lexists(root/"composeApp/resources/build"),"stale outputs")
    scratch.mkdir(mode=0o700)
    for n in ("home","gradle","tmp"):(scratch/n).mkdir(mode=0o700)
    (scratch/"home/.android").mkdir(mode=0o700);(scratch/"gradle/init.d").mkdir(mode=0o700)
    import shutil
    shutil.copyfile(root/".github/gradle/maven-central-mirror.init.gradle",scratch/"gradle/init.d/00-maven-central-mirror.init.gradle")
    java=P(os.environ["JAVA_HOME"]).resolve();sdk=P(os.environ["ANDROID_HOME"]).resolve()
    need((sdk/"platforms/android-37.1/android.jar").is_file(),"exact SDK missing")
    env=dict(HOME=str(scratch/"home"),JAVA_HOME=str(java),ANDROID_HOME=str(sdk),ANDROID_SDK_ROOT=str(sdk),
        ANDROID_USER_HOME=str(scratch/"home/.android"),GRADLE_USER_HOME=str(scratch/"gradle"),
        TMPDIR=str(scratch/"tmp"),GITHUB_ACTIONS="true",LANG="C.UTF-8",
        JAVA_TOOL_OPTIONS=f"-Duser.home={scratch/'home'} -Djava.io.tmpdir={scratch/'tmp'}",
        PATH=f"{java}/bin:{sdk}/build-tools/36.0.0:/usr/bin:/bin")
    version=subprocess.check_output([str(java/"bin/java"),"-version"],env=env,stderr=subprocess.STDOUT,text=True,timeout=30)
    need(re.search(r'version "27(?:[.\-+"])',version) and "Temurin" in version,"exact JDK27 missing")
    need("distributionSha256Sum=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b" in (root/"gradle/wrapper/gradle-wrapper.properties").read_text().splitlines(),"wrapper pin drift")
    signal.signal(signal.SIGTERM,lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
    old,markers,dry_ms=run(root,env,scratch,True);need(not markers,"dry-run executed a task")
    need(type(old) is list and 0<len(old)<=64 and all(type(t) is str and TASK_ID.fullmatch(t) for t in old),"dry graph identity")
    print("RESOURCE_DRY_GRAPH="+json.dumps(old,separators=(",",":")),flush=True)
    graph,markers,compile_ms=run(root,env,scratch,False);need(graph==old,"actual graph differs")
    receipts={x["task"]:x for x in markers}
    need(len(markers)==2 and set(receipts)=={TASK,ASSET},"wrong actual outcomes")
    owner=root/"composeApp/resources/build"
    for x in receipts.values():
        need(0<len(x["outputs"])<=32 and len(set(x["outputs"]))==len(x["outputs"]),"declared output inventory")
        for rel in x["outputs"]:safe_output(owner,rel)
    compiler=receipts[TASK];dest=safe_output(owner,compiler["destination"])
    need(any(dest.is_relative_to(safe_output(owner,x)) for x in compiler["outputs"]),"undeclared compiler destination")
    asset=receipts[ASSET];need(len(asset["outputs"])==1,"wrong asset declaration")
    for p in (root/"composeApp/build",root/"androidApp/build"):
        need(not p.exists() or not any(x.is_file() and x.suffix in (".class",".apk",".so") for x in p.rglob("*")),"unexpected application outputs")
    need(not any(x.is_file() and x.suffix in (".apk",".so") for x in owner.rglob("*")),"unexpected package/native output")
    result={"graph":graph,"dry_ms":dry_ms,"compile_ms":compile_ms,
        "classes":inventory(dest,"class"),"assets":inventory(safe_output(owner,asset["outputs"][0]),"asset"),
        "generator":inventory(owner/"generated/compose/resourceGenerator/kotlin","source")}
    need(result["generator"]=={"files":54,"bytes":12057815,"sha256":"a184f93d3562be09f2c7c545c37f4913796b6739955ce2bd7e5a45ba8b30e578"},"generated source digest drift")
    need(result["assets"]=={"files":563,"bytes":11671100,"sha256":"7e3b6c8a43c698b21cf8529c63099e71bb6aaee67516ec581997a17ec3e76849"},"generated asset digest drift")
    need(not os.path.lexists(root/"local.properties") and not git("status","--porcelain").strip(),"source/private drift")
    print("RESOURCE_ONLY_PROOF "+json.dumps(result,sort_keys=True,separators=(",",":")))
if __name__=="__main__":
    need(len(sys.argv)==2 and sys.argv[1] in ("admit","compile","diagnostic-self-test"),"exact command")
    {"admit":admit,"compile":compile,"diagnostic-self-test":diagnostic_self_test}[sys.argv[1]]()
