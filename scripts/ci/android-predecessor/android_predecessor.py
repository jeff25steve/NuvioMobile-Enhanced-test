#!/usr/bin/env python3
"""Research-only exact public stock predecessor -> Android body edit -> clean parity.
Never selects package/host/native tasks. No remote writes or private state.
Execution intentionally requires a separately authorized research run and a pinned donor receipt.
"""
from __future__ import annotations
import argparse, hashlib, importlib.util, json, os, re, shlex, shutil, stat, subprocess, sys, time, zipfile
from pathlib import Path

EVENT='b88722c77662ab698087f796814165048d3a25d5'
TREE='0cccd3539c8329dbc1e0900dd611fc39f14f5c3b'
RUN='53285344156'
ATTEMPT='1'
TASK=':composeApp:compileAndroidMain'
EDIT='composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/MpvStartupWatchdogPolicy.kt'
PRE='5248442995d32debfba9592746600e749fceee93'
POST='0c8e82c728368d714b4961cd20599eaf9f1826d8'
PRE_SHA='4e4ea04d5a2c779181063481a1687b2ef675b4cdc53dec19642d23525ee6b92f'
POST_SHA='842a7a782a6adae555ced4e01d940702450a05dc4609d6d4e328f16b6e85bc93'
OLD=b'return currentSec > previousSec + MIN_CACHE_GROWTH_SEC'
NEW=b'return currentSec >= previousSec + MIN_CACHE_GROWTH_SEC'
DRIVER='scripts/ci/full-public-compiler-cache.py'
GUARD='scripts/gradle/full-public-compiler-cache.init.gradle'
PINS={DRIVER:'5b0cb59aa5af1edb6e6de6c2c44bdb604fddfbc25ace012466b809b8f9a56a0c',GUARD:'da489c6ed8976889d431ff76f0fd690e5a58324c38643a3a3e69016dc5d88a55','scripts/ci/public-gradle-cache-archive.py':'5041f721a5383890450ab76dab676077e3617f3e3cf7f4ab1f32ebe0556f8581','scripts/ci/stock_invalidation.py':'02fa0ffcd094e18fbd5db4ae82fdda26085c21bf7cea84390faa292bc3462f95'}
HEX64=re.compile('[0-9a-f]{64}\\Z')
MAX_REPORT=16*1024**2
# Exact independently verified public donor/replay. Separate peer approval remains required.
PUBLISHED_DONOR={'run':RUN,'attempt':ATTEMPT,'artifactId':18461296317,'artifactSha256':'5d4ace0d1d61d874d31de71d2d122320525dd485fc2eb1669d6d1d1b35a1a088','proofSha256':'b0db918a6cdb2a1625a7a97f9f1aa1a30bf36dddc039c0fbd8d98534b28be1ce'}
DONOR_KEY='cf20cfd764f7acb167c051eed4387606'
DONOR_RECEIPT='3bb109d929bfdf4e8c6404b21f33e6717d12ebe0583c93877b8e31f448dd3b0b'
DONOR_CACHE_SHA='13647b76add5eadfba34b753f4b0a17eb89fc09e6cf7f58c93bb2be34e2f1076'
DONOR_BYTES=49027568
# Two native peer reviews cleared the source; hosted context and root-approved push remain mandatory.
PEER_REVIEW_APPROVED=True

def need(ok,msg):
    if not ok: raise ValueError(msg)

def sha_bytes(b):return hashlib.sha256(b).hexdigest()
def blob(b):return hashlib.sha1(f'blob {len(b)}\0'.encode()+b).hexdigest()
def sha(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def canonical(p):
    p=Path(p).absolute();need(p==p.resolve(strict=True),'Linked or noncanonical path');return p

def regular(p,maxbytes=256*1024**2,empty=False):
    p=canonical(p);s=p.lstat();need(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and (0 if empty else 1)<=s.st_size<=maxbytes,'Invalid bounded regular file');return p

def git(root,*args,ok=(0,)):
    env={k:os.environ[k] for k in ('PATH','HOME','LANG','LC_ALL') if k in os.environ}
    env.update(GIT_CONFIG_NOSYSTEM='1',GIT_CONFIG_GLOBAL='/dev/null',GIT_TERMINAL_PROMPT='0')
    r=subprocess.run(['git','-c','core.fsmonitor=false','-c','core.hooksPath=/dev/null','-C',str(root),*args],env=env,stdout=subprocess.PIPE,stderr=subprocess.PIPE,check=False)
    need(r.returncode in ok,'Git source admission failed');return r.stdout,r.returncode

def check_status(raw,edited):
    need(raw==(b' M '+EDIT.encode()+b'\0' if edited else b''),'Unexpected tracked/untracked or staged source delta')

def patch_bytes(raw):
    need(len(raw)==5069 and blob(raw)==PRE and sha_bytes(raw)==PRE_SHA and raw.count(OLD)==1,'Exact body edit preimage mismatch')
    dst=raw.replace(OLD,NEW)
    need(blob(dst)==POST and sha_bytes(dst)==POST_SHA,'Exact body edit postimage mismatch');return dst

def admit_source(root,edited=False):
    root=canonical(root)
    need(git(root,'rev-parse','HEAD')[0].decode().strip()==EVENT and git(root,'rev-parse','HEAD^{tree}')[0].decode().strip()==TREE,'Donor event/tree mismatch')
    need(git(root,'symbolic-ref','-q','HEAD',ok=(0,1))[1]==1,'Research checkout must be detached')
    need(not os.path.lexists(root/'local.properties'),'Runtime properties must be absent')
    check_status(git(root,'status','--porcelain=v1','-z','--untracked-files=all')[0],edited)
    p=regular(root/EDIT,65536);need(stat.S_IMODE(p.stat().st_mode)==0o644 and p.read_bytes().count(NEW if edited else OLD)==1,'Edit mode/selector mismatch')
    raw=p.read_bytes();need(blob(raw)==(POST if edited else PRE) and sha_bytes(raw)==(POST_SHA if edited else PRE_SHA),'Admitted edit byte identity mismatch')
    for name,digest in PINS.items():need(sha(regular(root/name,2*1024**2))==digest,'Donor research tool drift')
    return root

def apply_edit(root):
    root=admit_source(root);p=root/EDIT;b=patch_bytes(p.read_bytes())
    # Write only the exactly admitted regular file in this detached checkout.
    fd=os.open(p,os.O_RDWR|os.O_NOFOLLOW)
    with os.fdopen(fd,'r+b') as f:
        st=os.fstat(f.fileno());need(stat.S_ISREG(st.st_mode) and st.st_nlink==1 and stat.S_IMODE(st.st_mode)==0o644,'Edit file descriptor not regular')
        need(patch_bytes(f.read(65537))==b,'Edit preimage changed before write')
        f.seek(0);f.write(b);f.truncate();f.flush();os.fsync(f.fileno())
    admit_source(root,True)

def load_driver(root):
    admit_source(root);sys.dont_write_bytecode=True
    sys.path.insert(0,str(root/'scripts/ci'))
    spec=importlib.util.spec_from_file_location('public_stock_driver',root/DRIVER)
    d=importlib.util.module_from_spec(spec);spec.loader.exec_module(d)
    need(d.TASK==TASK and d.REF=='refs/heads/research/full-public-stock-cache-20270102','Unexpected stock driver task')
    return d

def json_unique(p,maxbytes=1024**2):
    def pairs(xs):
        d={}
        for k,v in xs:need(k not in d,'Duplicate JSON key');d[k]=v
        return d
    return json.loads(regular(p,maxbytes).read_text(),object_pairs_hook=pairs,parse_constant=lambda s:(_ for _ in ()).throw(ValueError('Nonfinite JSON')))

def verify_transport(d,root,transport,raw_archive,lock):
    transport=canonical(transport);raw_archive=regular(raw_archive,600*1024**2)
    l=json_unique(lock)
    need(PUBLISHED_DONOR is not None and l==PUBLISHED_DONOR,'Published exact donor binding still withheld')
    need(set(l)=={'run','attempt','artifactId','artifactSha256','proofSha256'} and l['run']==RUN and l['attempt']==ATTEMPT and type(l['artifactId']) is int and l['artifactId']>0 and all(isinstance(l[k],str) and HEX64.fullmatch(l[k]) for k in ('artifactSha256','proofSha256')),'Invalid independently pinned donor receipt')
    need(raw_archive.stat().st_size==DONOR_BYTES and sha(raw_archive)==l['artifactSha256'],'Outer artifact bytes/SHA mismatch')
    ctx=dict(schema=1,event=EVENT,tree=TREE,run=RUN,attempt=ATTEMPT,task=TASK,phase='producer',distribution='full',ios='appstore',flags=d.FLAGS)
    proof=d.verify_proof(transport,l['proofSha256'],ctx)
    need(proof['key']==DONOR_KEY and proof['cacheReceiptSha256']==DONOR_RECEIPT and sha(regular(transport/'cache.zip',512*1024**2))==DONOR_CACHE_SHA,'Exact stock donor cache key/receipt/archive drift')
    d.verify_media(root,transport)
    # Bind the supplied extracted transport to the independently pinned exact outer ZIP.
    expected={f.relative_to(transport).as_posix():f for f in transport.rglob('*') if f.is_file()}
    with zipfile.ZipFile(raw_archive) as z:
        rows=z.infolist();files=[x for x in rows if not x.is_dir()]
        dirs={a.as_posix()+'/' for name in expected for a in Path(name).parents if a!=Path('.')}
        need(len({x.filename for x in rows})==len(rows) and all(x.filename in dirs for x in rows if x.is_dir()) and all(((x.external_attr>>16)&0o170000) in ((0,0o040000) if x.is_dir() else (0,0o100000)) for x in rows),'Unexpected outer directory/link')
        need(len(rows)<=128 and len(files)==len(expected) and set(x.filename for x in files)==set(expected) and len({x.filename for x in files})==len(files),'Outer transport inventory mismatch')
        for x in files:
            p=regular(expected[x.filename],512*1024**2)
            need(((x.external_attr>>16)&0o170000) in (0,0o100000) and x.file_size==p.stat().st_size,'Outer transport path/size mismatch')
            with z.open(x) as f:need(hashlib.file_digest(f,'sha256').hexdigest()==sha(p),'Outer artifact/extracted bytes mismatch')
    return proof

def report_files(root):
    rows={}
    for p in (root/'build/reports/kotlin-build',root/'composeApp/build/reports/kotlin-build'):
        if p.exists():
            for f in p.glob('*.txt'):
                rows[str(regular(f,MAX_REPORT))]=sha(f)
    need(len(rows)<=16,'Kotlin report inventory bound');return rows

def task_section(text,task=TASK):
    head=re.compile(r"^Task '"+re.escape(task)+r"' finished in ([0-9]+(?:,[0-9]{3})*\.[0-9]{3}) s$")
    lines=text.splitlines();matches=[i for i,l in enumerate(lines) if head.fullmatch(l)]
    need(len(matches)==1,'Expected one actual completed Kotlin task report')
    start=matches[0];end=next((i for i in range(start+1,len(lines)) if re.match(r"^Task '[^']+' (?:finished in|was skipped:)",lines[i])),len(lines))
    ms=round(float(head.fullmatch(lines[start])[1].replace(',',''))*1000)
    return '\n'.join(lines[start:end]),ms

# Fixed public diagnostic categories from pinned Kotlin BuildAttribute, never raw report text.
REBUILD_CATEGORIES={
 'Build history file not found':'HISTORY_MISSING', 'ABI snapshot not found':'ABI_SNAPSHOT_MISSING',
 'Last build info not found':'LAST_BUILD_MISSING', 'Last build info corrupted':'LAST_BUILD_CORRUPT',
 'Classpath snapshot not found':'CLASSPATH_SNAPSHOT_MISSING', 'Failed to get changed files':'CHANGED_FILES_FAILED',
 'Failed to compute files to recompile':'DIRTY_SET_FAILED', 'Failed to compile incrementally':'IC_FAILED',
 'Failed to close caches':'CACHE_CLOSE_FAILED', 'Unknown inputs changes':'UNKNOWN_INPUT_CHANGES',
 'Untracked Java file is removed':'UNTRACKED_JAVA_REMOVAL', 'Java PSI file is expected':'JAVA_PSI_EXPECTED',
 'Unknown Java qualifier name':'UNKNOWN_JAVA_QUALIFIER', 'New dependency has been added':'DEPENDENCY_ADDED',
 'Dependency has been removed':'DEPENDENCY_REMOVED', 'Dependency history not found':'DEP_HISTORY_MISSING',
 'Dependency history can not be read':'DEP_HISTORY_UNREADABLE', 'Dependency history id not available':'DEP_HISTORY_ID_MISSING',
 'Non incremental build in history':'NON_INCREMENTAL_HISTORY', 'In-process execution':'IN_PROCESS',
 'Incremental compilation is not enabled':'IC_DISABLED',
 'Incremental compilation might be incorrect (KT-62686)':'KT_62686_NONLEAF_DIRTY_SET',
 'Compiler arguments changed':'COMPILER_ARGS_CHANGED', 'Incremental compilation configuration changed':'IC_CONFIG_CHANGED',
}

def iteration_sources(lines):
    changed=[];inside=False
    for line in lines:
        if line.strip()=='Compile iteration:':inside=True;continue
        if inside and line.startswith('    '):
            # Pinned BuildReportICReporter emits optional " <- reason" suffix.
            path=line.strip().split(' <- ',1)[0]
            if path.endswith(('.kt','.kts')) and '..' not in Path(path).parts:
                changed.append(path);need(len(changed)<=50000,'Compiler iteration source bound');continue
        if inside:inside=False
    return changed

def diagnostic_evidence(text,gradle_text,root,task=TASK,edit=EDIT,require_ci=True):
    section,elapsed=task_section(text,task);lines=section.splitlines()
    count=[int(m[1].replace(',','')) for line in lines if (m:=re.fullmatch(r'\s*Number of lines analyzed: ([0-9]+(?:,[0-9]{3})*)',line))]
    need(len(count)==1 and 0<count[0]<=10000000,'Missing bounded actual analyzed workload')
    categories=set();reason_seen=False
    for line in lines:
        line=line.strip()
        for prefix in ('REBUILD_REASON: ','Non-incremental compilation will be performed: '):
            if line.startswith(prefix):
                reason_seen=True;label=line[len(prefix):];categories.add(REBUILD_CATEGORIES.get(label,'OTHER_REBUILD_REASON'));break
    opts=[l for l in lines if 'Options for KOTLIN DAEMON: IncrementalCompilationOptions(' in l]
    exact_opts=len(opts)==1 and all(x in opts[0] for x in ('enableUnsafeIncrementalCompilationForMultiplatform=false','compilerMode=INCREMENTAL_COMPILER','targetPlatform=JVM','sourceChanges=org.jetbrains.kotlin.buildtools.api.SourcesChanges$Known','classpathChanges=NoChanges')) and (not require_ci or 'generateCompilerRefIndex=false' in opts[0])
    exact_source=lines.count(f'  Source changes: Known(modified=[{root/edit}], removed=[], forDependencies=false)')==1
    classpath='Classpath changes info passed from Gradle task: NoChanges' in section
    completed=lines.count('  Incremental compilation completed')==1
    iterations=iteration_sources(lines);expected_paths={edit, edit.removeprefix('composeApp/'), str(root/edit)}
    has_edit=any(p in expected_paths for p in iterations)
    # Only the actual compiler task's up-to-date reason block, no arbitrary raw paths emitted.
    glines=gradle_text.splitlines();heads=[i for i,l in enumerate(glines) if l==f"Task '{task}' is not up-to-date because:"]
    actual=[]
    if len(heads)==1:
        for line in glines[heads[0]+1:]:
            if not line.startswith('  '):break
            m=re.fullmatch(r"  Input property '([^']+)' file (.+) has changed\.",line)
            if m:actual.append((m[1],m[2]))
            else:actual.append(('OTHER',''))
    expected_props=sum(1 for prop,path in actual if (prop=='sources' or re.fullmatch(r'multiplatformStructure\.fragments\.\$[0-9]+\.sources',prop)) and path==str(root/edit))
    exact_task_inputs=len(heads)==1 and expected_props==len(actual) and expected_props>0
    status='INCREMENTAL_EVIDENCE' if exact_opts and exact_source and classpath and completed and not reason_seen and has_edit and exact_task_inputs else ('FULL_FALLBACK' if reason_seen and not completed else 'INCONCLUSIVE_REPORT')
    return dict(status=status,analyzedLines=count[0],taskMs=elapsed,rebuildCategories=sorted(categories),exactOneModifiedSource=exact_source,actualKnownStockOptions=exact_opts,classpathNoChanges=classpath,completionMarker=completed,editedSourceInIteration=has_edit,iterationSourceCount=len(iterations),commonIterationSourceCount=sum('/commonMain/' in '/'+p for p in iterations),actualGradleExpectedChangedSourceProperties=expected_props,actualGradleOtherChangedInputs=len(actual)-expected_props,actualGradleInputBlockCount=len(heads))

def report_evidence(text,root,kind,task=TASK,edit=EDIT,require_ci=True):
    section,elapsed=task_section(text,task)
    lines=section.splitlines()
    count=[int(m[1].replace(',','')) for line in lines if (m:=re.fullmatch(r'\s*Number of lines analyzed: ([0-9]+(?:,[0-9]{3})*)',line))]
    need(len(count)==1 and count[0]>0,'Missing exact analyzed workload')
    opts=[l for l in lines if 'Options for KOTLIN DAEMON: IncrementalCompilationOptions(' in l]
    need(len(opts)==1 and 'enableUnsafeIncrementalCompilationForMultiplatform=false' in opts[0] and 'compilerMode=INCREMENTAL_COMPILER' in opts[0] and 'targetPlatform=JVM' in opts[0],'Not stock safe Kotlin incremental daemon')
    if require_ci:need('generateCompilerRefIndex=false' in opts[0],'Compiler reference index not stock CI')
    need('Finished executing kotlin compiler using DAEMON strategy' in section,'Wrong compiler execution strategy')
    reasons=[l.strip() for l in lines if 'REBUILD_REASON:' in l or 'Non-incremental compilation will be performed:' in l]
    if kind=='incremental':
        expected=f'  Source changes: Known(modified=[{root/edit}], removed=[], forDependencies=false)'
        need(lines.count(expected)==1 and 'sourceChanges=org.jetbrains.kotlin.buildtools.api.SourcesChanges$Known' in opts[0] and 'classpathChanges=NoChanges' in opts[0] and 'Classpath changes info passed from Gradle task: NoChanges' in section,'Not exact one-file stock incremental admission')
        need(not reasons and 'Incremental compilation completed' in section,'Compiler fell back; no incremental claim')
        # Compiler iteration may validly include other dirty dependent Kotlin files.
        changed=iteration_sources(lines)
        expected_paths={edit, edit.removeprefix('composeApp/'), str(root/edit)}
        need(any(p in expected_paths for p in changed),'Edited source absent from actual compile iteration')
    elif kind=='cold':
        need('sourceChanges=org.jetbrains.kotlin.buildtools.api.SourcesChanges$Unknown' in opts[0] and any('Unknown inputs changes' in x for x in reasons),'Independent child did not cold-compile');changed=[]
    else:raise ValueError('Unknown compiler evidence mode')
    args=[l.split('Kotlin compiler args: ',1)[1] for l in lines if 'Kotlin compiler args: ' in l]
    need(len(args)==1,'Missing unique actual compiler argument vector')
    return dict(lines=count[0],elapsedMs=elapsed,iterationSources=changed,reasons=reasons,args=shlex.split(args[0]))

def select_new_report(root,before):
    after=report_files(root);new=[p for p,h in after.items() if before.get(p)!=h]
    need(len(new)==1,'Missing or ambiguous actual new Kotlin report');p=Path(new[0]);return p.read_text(),after[new[0]]

def normalize_args(args,root,env,scratch):
    prefixes={str(root):'$ROOT',str(scratch):'$SCRATCH',env['JAVA_HOME']:'$JDK',env['ANDROID_HOME']:'$SDK',env['GRADLE_USER_HOME']:'$GRADLE',env['HOME']:'$HOME',env['TMPDIR']:'$TMP'}
    pairs=sorted(prefixes.items(),key=lambda x:-len(x[0]))
    def norm(s):
        for prefix,to in pairs:s=s.replace(prefix+'/',to+'/')
        return s
    return [norm(s) for s in args],norm

def actual_inputs(args,root,env,scratch):
    normalized,norm=normalize_args(args,root,env,scratch)
    need(args.count('-classpath')==1,'Missing exact compiler classpath argument')
    cp=args[args.index('-classpath')+1].split(os.pathsep)
    plugins=[p for a in args if a.startswith('-Xplugin=') for p in a.split('=',1)[1].split(',')]
    fragments=[x for a in args if a.startswith('-Xfragment-sources=') for x in a.split('=',1)[1].split(',')]
    need(0<len(cp)<=512 and 0<len(plugins)<=128 and 0<len(fragments)<=20000,'Unexpected compiler input extent')
    count=0;total=0
    def fingerprint(path):
        nonlocal count,total
        need(Path(path).is_absolute(),'Nonabsolute actual compiler input');p=canonical(path);need(any(str(p).startswith(base+'/') for base in (str(root),env['GRADLE_USER_HOME'],env['ANDROID_HOME'],env['JAVA_HOME'])),'Compiler input outside public roots')
        def file(f):
            nonlocal count,total
            f=regular(f,256*1024**2,empty=True);count+=1;total+=f.stat().st_size
            need(count<=100000 and total<=3*1024**3,'Compiler input witness bound');return {'bytes':f.stat().st_size,'sha256':sha(f)}
        if p.is_file():return file(p)
        need(p.is_dir(),'Invalid classpath input')
        h=hashlib.sha256();n=0
        for f in sorted(p.rglob('*')):
            need(not f.is_symlink() and f==f.resolve(),'Linked compiler classpath entry')
            if f.is_file():h.update(json.dumps([f.relative_to(p).as_posix(),file(f)],sort_keys=True,separators=(',',':')).encode());n+=1
            else:need(f.is_dir(),'Unsupported compiler directory entry')
        return dict(entries=n,sha256=h.hexdigest())
    sources=[]
    for f in fragments:
        frag,sep,p=f.partition(':');need(sep and frag and p.endswith('.kt') and Path(p).is_absolute(),'Invalid source fragment argument');sources.append([frag,norm(p),fingerprint(p)])
    need(any(row[1]=='$ROOT/'+EDIT and row[2]['sha256']==POST_SHA for row in sources),'Actual edited compiler source missing')
    return dict(args=normalized,classpath=[[norm(p),fingerprint(p)] for p in cp],plugins=[[norm(p),fingerprint(p)] for p in plugins],sources=sources)

def audit_child(d,root,log,prior):
    admit_source(root,True);text=regular(log,d.MAX_LOG).read_text()
    need(text.count('BUILD SUCCESSFUL')==1 and 'BUILD FAILED' not in text,'Actual child compile failed')
    graph=d.marker(text,'NUVIO_FULL20_CACHE_GRAPH=')
    need(sorted(graph)==prior['payload']['graph'] and len(graph)==len(set(graph)),'Actual child graph drift')
    need(text.count('NUVIO_GENERATE_COMPILER_REF_INDEX=false')==1 and text.count('NUVIO_STOCK_INCREMENTAL_ENABLED=true')==1,'Missing actual stock input proof')
    result=d.marker(text,'NUVIO_FULL20_CACHE_COMPILE=')
    need(result['mode']=='producer' and result['outcome']=='SUCCESS' and result['destination']==prior['payload']['destination'] and set(result['declaredOutputs'])==set(prior['payload']['declared']),'Actual child output role/roots drift')
    keys=[m[1] for l in text.splitlines() if (m:=d.KEY.fullmatch(l))]
    need(len(keys)==1 and keys[0]!=prior['key'] and f"Stored cache entry for task '{TASK}' with cache key {keys[0]}" in text,'Child must execute and store a new ordinary cache key')
    for module in ('composeApp','androidApp'):
        for family in ('app-version-abi','runtime-config-abi-v1'):
            for role in ('host','package','ios-kotlin'):
                need(not os.path.lexists(root/module/'build/generated'/family/role),'Unexpected runtime role')
    dest=d.safe_output(root,result['destination']);classes={}
    need(dest.is_dir(),'Missing actual class output')
    for f in dest.rglob('*'):
        need(not f.is_symlink() and f==f.resolve(),'Linked class output')
        if f.is_file():
            rel=f.relative_to(dest).as_posix();need(rel.endswith(('.class','.kotlin_module')) and not rel.endswith(('AppVersionBackend.class','RuntimeConfigBackend.class')),'Unexpected runtime class');classes[rel]=sha(regular(f));need(len(classes)<=50000,'Class inventory limit')
        else:need(f.is_dir(),'Unexpected class output')
    need(len(classes)>10000,'Incomplete class output')
    budget=[0,0]
    for rel in result['declaredOutputs']:d.snapshot(d.safe_output(root,rel),budget)
    for family,h in prior['payload']['stubs'].items():need(sha(regular(root/'composeApp/build/generated'/family/'stub/backend.jar',1024**2))==h,'Compiler stub drift')
    return keys[0],classes

def require_fresh(scratch,root):
    need(not any(os.path.lexists(scratch/n) for n in ('home','gradle','tmp','cache','project','transport','gradle.log')),'Nonfresh research state')
    need(not any(os.path.lexists(root/n) for n in ('.gradle','build','composeApp/build','androidApp/build','baselineProfile/build','buildSrc/build')),'Preexisting compiled/project state')
    need(not git(root,'ls-files','--others','--ignored','--exclude-standard','-z')[0],'Ignored preexisting checkout files are not admitted')
    need(git(root,'config','--local','--name-only','--get-regexp',r'^http\..*\.extraheader$',ok=(0,1))[1]==1,'Authenticated checkout config not admitted')

def disk_guard(scratch):need(shutil.disk_usage(scratch).free>=5*1024**3,'Research disk headroom below 5 GiB')

def execute(args):
    need(PUBLISHED_DONOR is not None,'Execution withheld until verified donor binding')
    need(PEER_REVIEW_APPROVED,'Execution withheld pending independent peer review')
    need(0<=args.artifact_transfer_ms<=900000,'Measured artifact transfer time bound')
    need(os.environ.get('NUVIO_AUTHORIZED_PUBLIC_IC_RESEARCH')=='1','Execution withheld until independently authorized')
    sys.dont_write_bytecode=True
    from source_admission import admit_control, require
    control=admit_control()
    need(canonical(args.lock)==control/'scripts/ci/android-predecessor/donor-lock.json','Unexpected hosted donor lock')
    need(canonical(args.scratch)==canonical(Path(os.environ['GITHUB_WORKSPACE'])/'experiment'),'Unexpected hosted research scratch')
    scratch=canonical(args.scratch);warm=canonical(scratch/'warm');cold=canonical(scratch/'cold');wr=admit_source(warm/'repo');cr=admit_source(cold/'repo')
    need(wr!=cr and not wr.is_relative_to(cr) and not cr.is_relative_to(wr),'Independent checkouts required')
    require_fresh(warm,wr);require_fresh(cold,cr);disk_guard(scratch);d=load_driver(wr)
    prior=verify_transport(d,wr,args.transport,args.artifact,args.lock);transport=canonical(args.transport)
    need(not transport.is_relative_to(wr) and not transport.is_relative_to(cr),'Transport inside checkout')
    d.install_media(wr,transport);d.install_media(cr,transport)
    # The only cross-workspace state is the authenticated, ordinary stock Gradle cache archive.
    copy_start=time.monotonic();shutil.copytree(transport,warm/'transport',symlinks=True);d.verify_proof(warm/'transport',PUBLISHED_DONOR['proofSha256'],prior['context']);copy_ms=round((time.monotonic()-copy_start)*1000);start=time.monotonic();d.archive(wr,'restore',warm,prior['cacheReceiptSha256']);restore=round((time.monotonic()-start)*1000)
    we,wi=d.tool_environment(wr,warm);need(wi==prior['toolchain'],'Replay toolchain drift')
    disk_guard(scratch);wl,replay_ms=d.run_gradle(wr,warm,we,'replay',prior['key']);key,payload=d.audit(wr,wl,'replay')
    need(key==prior['key'] and payload==prior['payload'],'Actual predecessor replay drift')
    wl.rename(warm/'replay.log');before=report_files(wr);apply_edit(wr)
    # Same checkout/GUH/project cache, stock producer mode allows genuine task execution.
    disk_guard(scratch);wl,inc_ms=d.run_gradle(wr,warm,we,'producer',None);ik,ic=audit_child(d,wr,wl,prior)
    ir,irsha=select_new_report(wr,before);diagnostic=diagnostic_evidence(ir,regular(wl,d.MAX_LOG).read_text(),wr);print('NUVIO_PUBLIC_IC_DIAGNOSTIC='+json.dumps(diagnostic,sort_keys=True),flush=True);need(diagnostic['status']=='INCREMENTAL_EVIDENCE','Actual public leaf did not prove incremental compilation; clean comparator withheld');ie=report_evidence(ir,wr,'incremental');ii=actual_inputs(ie.pop('args'),wr,we,warm)
    need(any('MpvStartupWatchdogPolicy' in p and ic[p]!=prior['payload']['classes'].get(p) for p in ic),'Edited class did not change')
    apply_edit(cr);(cold/'cache').mkdir(mode=0o700)
    ce,ci=d.tool_environment(cr,cold);need(ci==wi,'Independent clean toolchain drift');before=report_files(cr)
    disk_guard(scratch);cl,cold_ms=d.run_gradle(cr,cold,ce,'producer',None);ck,cc=audit_child(d,cr,cl,prior)
    rr,rsha=select_new_report(cr,before);c=report_evidence(rr,cr,'cold');co=actual_inputs(c.pop('args'),cr,ce,cold)
    need(ik==ck and ic==cc and ii==co and ie['lines']<c['lines'],'Incremental vs clean child output/input/workload parity not proven')
    result=dict(donor=EVENT,tree=TREE,pre=PRE,post=POST,donorKey=key,childKey=ik,classes=len(ic),classManifestSha256=sha_bytes(d.encoded(ic)),inputManifestSha256=sha_bytes(d.encoded(ii)),incremental=ie,cold=c,incrementalReportSha256=irsha,coldReportSha256=rsha,artifactTransferMs=args.artifact_transfer_ms,transportCopyMs=copy_ms,restoreMs=restore,replayMs=replay_ms,incrementalInvocationMs=inc_ms,coldInvocationMs=cold_ms,observedInvocationDeltaMs=cold_ms-args.artifact_transfer_ms-copy_ms-restore-replay_ms-inc_ms,diagnostic=diagnostic,scope='public compiler only, no APK/runtime claim')
    d.write(scratch/'result.json',result);print(json.dumps(result,sort_keys=True))

def main():
    p=argparse.ArgumentParser(description=__doc__);sub=p.add_subparsers(dest='command',required=True)
    q=sub.add_parser('admit-source');q.add_argument('root',type=Path);q.add_argument('--edited',action='store_true')
    r=sub.add_parser('execute');
    for n in ('scratch','transport','artifact','lock'):r.add_argument('--'+n,type=Path,required=True)
    r.add_argument('--artifact-transfer-ms',type=int,required=True)
    a=p.parse_args();os.umask(0o077)
    if a.command=='admit-source':admit_source(a.root,a.edited);print('Exact detached source admitted')
    else:execute(a)
if __name__=='__main__':main()
