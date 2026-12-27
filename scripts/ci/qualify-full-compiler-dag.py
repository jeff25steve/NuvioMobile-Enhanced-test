#!/usr/bin/env python3
"""Synthetic Full compiler producer: overlap host validation, release only exact compiler cache after host success."""
import argparse
import datetime as dt
import hashlib
import importlib.util
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import tarfile
import tempfile
import time
import urllib.error
import urllib.request

APP = ':composeApp:compileAndroidMain'
CONFIG = ':runtimeConfig:compileAndroidMain'
BRANCH = 'refs/heads/dot/ci-full-compiler-dag'
HOST_NAME = 'Run Android host regression suite / Android host regression suite'
BASELINE_STEP = 'Enforce no new Android host regression failures'
SOURCE = '1cdf39ff8bb32a35b8de12aab65bf69ac7d73246'
PREDECESSOR = '6f5797dbfb991b6cc0d5c5cca4b0d9daf65c444e'
PRIOR = '8a42d89c099209f77a4c599691a266b110693938'
PRIOR_BLOB = '0110fb3fa91b196907c5e6bd237f5544af2e1e98'
KEY = r'[0-9a-f]{32,64}'
MAX_FILE = 256 * 1024**2
MAX_BYTES = 2 * 1024**3
MAX_MEMBERS = 100_000
RESEARCH_FILES = {'.github/workflows/qualify-full-compiler-dag.yml', '.github/workflows/android-host-regression.yml',
                  '.github/actions/full-compiler-dag-setup/action.yml', 'scripts/ci/qualify-full-compiler-dag.py',
                  'scripts/ci/test-qualify-full-compiler-dag.py','scripts/gradle/qualify-full-compiler-dag.init.gradle'}


class TrialError(RuntimeError): pass


def digest(path):
    with path.open('rb') as binary: return hashlib.file_digest(binary,'sha256').hexdigest()


def fingerprint(files):
    return hashlib.sha256(json.dumps(files,sort_keys=True,separators=(',',':')).encode()).hexdigest()


def tree(root):
    if not root.is_dir() or root.is_symlink(): raise TrialError('Missing actual task output tree')
    paths={}; dirs={''}; total=0
    for p in sorted(root.rglob('*')):
        if p.is_symlink(): raise TrialError('Unexpected task output symlink')
        if len(paths)+len(dirs)>=MAX_MEMBERS:raise TrialError('Unexpected oversized output inventory')
        if p.is_dir(): dirs.add(p.relative_to(root).as_posix()); continue
        size=p.stat().st_size
        if not p.is_file() or size>MAX_FILE or total+size>MAX_BYTES or len(paths)>=MAX_MEMBERS:
            raise TrialError('Unexpected or oversized task output')
        paths[p.relative_to(root).as_posix()]=digest(p); total+=size
    return paths,dirs


def origin_fields(data):
    # Gradle 9.9.4 writes Java properties with two comments and seven
    # origin fields. Only allow the observed shape for the app archive.
    try:lines=data.decode('ascii').splitlines()
    except UnicodeError:return None
    if (len(lines)!=9 or lines[0]!='#Generated origin information' or
        not re.fullmatch(r'#[A-Za-z]{3} [A-Za-z]{3} [ 0-9][0-9] [0-9]{2}:[0-9]{2}:[0-9]{2} (?:UTC|GMT) [0-9]{4}',lines[1])):
        return None
    fields={}
    for line in lines[2:]:
        field,sep,value=line.partition('=')
        if not sep or field in fields:return None
        fields[field]=value
    if set(fields)!={'buildCacheKey','buildInvocationId','creationTime','executionTime','gradleVersion','identity','type'}:return None
    return fields


def verify_app_origin(data,key):
    fields=origin_fields(data)
    if (not fields or fields['buildCacheKey']!=key or fields['gradleVersion']!='9.9.4' or
        fields['type']!='org.gradle.api.internal.tasks.execution.TaskExecution' or
        fields['identity']!=r'\:composeApp\:compileAndroidMain' or
        not re.fullmatch(r'[a-z2-7]{26}',fields['buildInvocationId']) or
        not re.fullmatch(r'[1-9][0-9]{12}',fields['creationTime']) or
        not re.fullmatch(r'[0-9]{1,10}',fields['executionTime'])):
        raise TrialError('Unexpected exact app archive origin metadata')


def audit_archive(path, app, cache, app_dirs, cache_dirs):
    """Accept only known Gradle task-output roots, with exact live output file hashes."""
    if not path.is_file() or path.is_symlink() or not 0<path.stat().st_size<150*1024**2:
        raise TrialError('Invalid bounded Gradle cache entry')
    by_tree={'app':{},'cache':{}}; by_dirs={'app':set(),'cache':set()}; names=set(); roots={}; total=metadata=0
    for tar in (tarfile.open(path,'r:*'),):
        with tar:
            for member in tar:
                name=member.name; parts=name.split('/')
                if (len(names)>=MAX_MEMBERS or name in names or not name or '\\' in name or
                    any(p in ('','.', '..') for p in parts) or PurePosixPath(name).is_absolute() or
                    member.type not in (tarfile.REGTYPE,tarfile.AREGTYPE,tarfile.DIRTYPE) or
                    member.sparse is not None or member.linkname or member.uname or member.gname or
                    member.uid!=0 or member.gid!=0 or set(member.pax_headers)-{'mtime','path'} or
                    ('mtime' in member.pax_headers and not re.fullmatch(r'[0-9]{1,13}(?:\.[0-9]{1,9})?',member.pax_headers['mtime'])) or
                    ('path' in member.pax_headers and member.pax_headers['path']!=name and
                     not (member.isdir() and member.pax_headers['path']==name+'/'))):
                    raise TrialError('Unsafe or duplicate task cache archive member')
                names.add(name)
                if name=='METADATA':
                    if not member.isfile() or not 0<member.size<=4096: raise TrialError('Malformed Gradle cache metadata')
                    with tar.extractfile(member) as f:verify_app_origin(f.read(),path.name)
                    metadata+=1; continue
                if parts[0]=='tree-destinationDirectory': kind='app'
                # Gradle 9.9.4 URI-encodes the internal Kotlin 2.5.0
                # output getter name. Admit exactly the canonical root from
                # the observed producer, or the unsuffixed property only.
                elif parts[0] in ('tree-taskBuildCacheableOutputDirectory',
                                  'tree-taskBuildCacheableOutputDirectory%24kotlin_gradle_plugin_common'): kind='cache'
                else:
                    # No path text printed: only safe known-root categories are exported.
                    raise TrialError('Unknown task cache output-property root digest '+hashlib.sha256(parts[0].encode()).hexdigest())
                if roots.setdefault(kind,parts[0])!=parts[0]: raise TrialError('Ambiguous task cache output-property root')
                if member.isdir():
                    if member.size!=0:raise TrialError('Invalid compiler archive directory')
                    by_dirs[kind].add('/'.join(parts[1:]));continue
                if len(parts)<2 or member.size>MAX_FILE or total+member.size>MAX_BYTES: raise TrialError('Oversized task cache member')
                with tar.extractfile(member) as f: identity=hashlib.file_digest(f,'sha256').hexdigest()
                by_tree[kind]['/'.join(parts[1:])]=identity; total+=member.size
            tar.fileobj.seek(tar.offset)
            tail=tar.fileobj.read(10_241)
            if not 1024<=len(tail)<=10_240 or len(tail)%512 or any(tail):
                raise TrialError('Unexpected trailing compiler archive data')
    if (metadata!=1 or by_tree['app']!=app or by_tree['cache']!=cache or not app or
        by_dirs['app']!=app_dirs or by_dirs['cache']!=cache_dirs):
        raise TrialError('Archive differs from exact compiler output inventory')
    return {'app_files':len(app),'cache_files':len(cache),'archive_members':len(names),'decoded_output_bytes':total}


def task_evidence(log, phase):
    keys=sorted(set(re.findall(r"Build cache key for task '"+re.escape(APP)+r"' is ("+KEY+r")\b",log)))
    states={task:re.findall(r'(?m)^NUVIO_FULL_DAG_TASK='+re.escape(task)+r':([A-Z-]+):([0-9]+):([0-9]+)$',log) for task in (APP,CONFIG)}
    if any(len(states[t])!=1 for t in (APP,CONFIG)) or states[APP][0][0]!=('FROM-CACHE' if phase=='restore' else 'SUCCESS') or states[CONFIG][0][0]!='SUCCESS':
        raise TrialError('Expected exact fresh config and compiler terminal outcomes')
    for t in (APP,CONFIG):
        if not 0<int(states[t][0][1])<=int(states[t][0][2]):raise TrialError('Invalid compiler task interval')
    if (phase=='clean' and keys) or (phase!='clean' and len(keys)!=1):raise TrialError('Unexpected app compiler cache key evidence')
    return {'key':keys[0] if keys else None,'outcome':states[APP][0][0],'start_ms':int(states[APP][0][1]),'end_ms':int(states[APP][0][2])}


def timestamp(value):
    try:
        d=dt.datetime.fromisoformat(value.replace('Z','+00:00'))
        if d.tzinfo is None:raise ValueError()
        return round(d.timestamp()*1000)
    except (AttributeError,TypeError,ValueError):raise TrialError('Invalid host job timestamp') from None


def admit_host(payload,run,attempt,head):
    jobs=payload.get('jobs') if isinstance(payload,dict) else None
    if not isinstance(jobs,list) or len(jobs)>100 or payload.get('total_count')!=len(jobs):raise TrialError('Incomplete exact attempt job inventory')
    hosts=[j for j in jobs if isinstance(j,dict) and j.get('name')==HOST_NAME]
    if not hosts:return None
    if len(hosts)!=1:raise TrialError('Ambiguous host job')
    job=hosts[0]
    if (job.get('run_id'),job.get('run_attempt'),job.get('head_sha'))!=(run,attempt,head):raise TrialError('Stale host job identity')
    if job.get('status')!='completed':return None
    steps=job.get('steps')
    markers=[s for s in steps if isinstance(s,dict) and s.get('name')==BASELINE_STEP] if isinstance(steps,list) else []
    if job.get('conclusion')!='success' or len(markers)!=1 or markers[0].get('status')!='completed' or markers[0].get('conclusion')!='success':
        raise TrialError('Exact full host job did not pass fresh regression baseline')
    start,end=timestamp(job.get('started_at')),timestamp(job.get('completed_at'))
    if not 0<start<=end:raise TrialError('Invalid exact host job interval')
    return {'host_start_ms':start,'host_end_ms':end}


def overlap(compiler,gate):
    start,end=compiler['start_ms'],compiler['end_ms']; hs,he=gate['host_start_ms'],gate['host_end_ms']
    if not 0<start<=end or not 0<hs<=he:raise TrialError('Invalid comparison interval')
    return {'compiler_ms':end-start,'overlap_ms':max(0,min(end,he)-max(start,hs)),
            'post_host_ms':max(0,end-max(he,start))}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args):return None


def identity_env():
    if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push' or os.environ.get('GITHUB_REF')!=BRANCH:
        raise TrialError('Expected exact isolated research push')
    repo=os.environ.get('GITHUB_REPOSITORY',''); head=os.environ.get('GITHUB_SHA',''); run=os.environ.get('GITHUB_RUN_ID',''); attempt=os.environ.get('GITHUB_RUN_ATTEMPT','')
    if repo!='jeff25steve/NuvioMobile-Enhanced-test' or not re.fullmatch(r'[0-9a-f]{40}',head) or not re.fullmatch(r'[1-9][0-9]*',run) or attempt!='1':
        raise TrialError('Expected exact first workflow attempt')
    return repo,head,int(run),int(attempt)


def wait_gate(root,manifest):
    repo,head,run,attempt=identity_env(); token=os.environ.get('MILESTONE_READ_TOKEN','')
    if not token or manifest['head']!=head or manifest['run']!=run or manifest['attempt']!=attempt:raise TrialError('Missing exact gate identity')
    url=f'https://api.github.com/repos/{repo}/actions/runs/{run}/attempts/{attempt}/jobs?per_page=100'
    opener=urllib.request.build_opener(NoRedirect()); started=time.monotonic(); transient=0
    while time.monotonic()-started<1800:
        try:
            req=urllib.request.Request(url,headers={'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28','User-Agent':'nuvio-full-dag-qualification'})
            with opener.open(req,timeout=15) as result:data=result.read(4*1024**2+1)
            if len(data)>4*1024**2:raise TrialError('Oversized exact host metadata')
            gate=admit_host(json.loads(data),run,attempt,head);transient=0
        except urllib.error.HTTPError as error:
            if error.code not in (429,500,502,503,504):raise TrialError('Exact host metadata request rejected') from None
            transient+=1;gate=None
        except (urllib.error.URLError,TimeoutError):transient+=1;gate=None
        if gate is not None:
            check_transfer(root,Path(os.environ['RUNNER_TEMP'])/'full-dag-transfer',manifest)
            result={**gate,**overlap(manifest['compiler'],gate),'producer_gate_wait_ms':round((time.monotonic()-started)*1000),
                    'producer_ready_after_host_ms':max(0,time.time_ns()//1_000_000-gate['host_end_ms'])}
            print(json.dumps({'stage':'full_dag_exact_host_admission',**result},sort_keys=True),flush=True)
            output('host_verified','true');output('gate',json.dumps(result,separators=(',',':')));return
        if transient>=4:raise TrialError('Exact host metadata unavailable')
        time.sleep(10)
    raise TrialError('Host completion wait expired; no transfer allowed')


def output(name,value):
    with open(os.environ['GITHUB_OUTPUT'],'a',encoding='utf-8') as f:f.write(name+'='+value+'\n')


def checked_source(root):
    _,head,run,attempt=identity_env()
    if subprocess.check_output(['git','rev-parse','HEAD'],cwd=root,text=True).strip()!=head:raise TrialError('Wrong research checkout')
    if subprocess.run(['git','merge-base','--is-ancestor',SOURCE,head],cwd=root,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode:
        raise TrialError('Research checkout does not descend from exact source commit')
    allowed=set(subprocess.check_output(['git','diff','--name-only',SOURCE,head,'--'],cwd=root,text=True).splitlines())
    if not allowed or not allowed<=RESEARCH_FILES:raise TrialError('Unexpected production-tree change beyond pinned real source edit')
    old=subprocess.check_output(['git','diff','--name-only',PREDECESSOR,SOURCE,'--'],cwd=root,text=True).splitlines()
    if not any(p.startswith(('composeApp/src/commonMain/kotlin/','composeApp/src/androidMain/kotlin/')) and p.endswith('.kt') for p in old):
        raise TrialError('Pinned predecessor lacks genuine source edit')
    return head,run,attempt,len(old)


def read_prior(root,tmp):
    data=subprocess.check_output(['git','show',PRIOR+':scripts/ci/qualify-runtime-config-abi.py'],cwd=root)
    if len(data)>128*1024 or hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=PRIOR_BLOB:raise TrialError('Pinned synthetic ABI oracle mismatch')
    p=tmp/'prior.py';p.write_bytes(data);spec=importlib.util.spec_from_file_location('prior',p);m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m);return m


def verify_media3(root,path):
    script=root/'tools/media3/prepare-patched-ui-for-app-build.sh'; text=script.read_text()
    expected_sha=re.findall(r'(?m)^EXPECTED_UI_SHA256="([0-9a-f]{64})"$',text); expected_blob=re.findall(r'(?m)^EXPECTED_UI_GIT_BLOB="([0-9a-f]{40})"$',text)
    if not path.is_file() or path.is_symlink() or not 0<path.stat().st_size<32*1024**2 or len(expected_sha)!=1 or len(expected_blob)!=1:raise TrialError('Invalid pinned public Media3 input')
    data=path.read_bytes()
    if digest(path)!=expected_sha[0] or hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=expected_blob[0]:raise TrialError('Pinned public Media3 identity mismatch')


def compile_app(root,cache,phase):
    cmd=['./gradlew',APP,'-Pnuvio.android.distribution=full','-Pnuvio.ios.distribution=appstore',
         '--no-build-cache' if phase=='clean' else '--build-cache','--configuration-cache','--configure-on-demand','--max-workers=2','--console=plain','--info','--profile',
         '--init-script','scripts/gradle/qualify-full-compiler-dag.init.gradle',
         '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
         '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC','-Dorg.gradle.vfs.watch=false']
    env=dict(os.environ,NUVIO_FULL_DAG_CACHE=str(cache),NUVIO_FULL_DAG_PHASE=phase)
    started=time.monotonic()
    with tempfile.TemporaryFile() as out:
        result=subprocess.run(cmd,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,timeout=1800)
        if out.tell()>96*1024**2:raise TrialError('Compilation diagnostics exceed bound')
        out.seek(0);log=out.read().decode(errors='replace')
    print(json.dumps({'stage':'full_dag_compiler_invocation','phase':phase,'exit':result.returncode,'wall_ms':round((time.monotonic()-started)*1000),
        'failure_kind':[m for m in ('Unresolved reference','Could not resolve','OutOfMemoryError','EXPECT_ACTUAL_IR_MISMATCH','Configuration cache problems','Missing class','Duplicate class') if m in log]},sort_keys=True),flush=True)
    if result.returncode:raise TrialError('Actual Full synthetic compiler failed')
    if phase!='clean' and not any(str(cache) in line for line in log.splitlines() if 'Using local directory build cache' in line):raise TrialError('Dedicated local cache not observed')
    evidence=task_evidence(log,phase)
    print(json.dumps({'stage':'full_dag_compiler_terminal','phase':phase,**evidence},sort_keys=True),flush=True)
    return evidence,local_transform_store_keys(log) if phase=='prime' else set()


def local_transform_store_keys(log):
    # Gradle BuildCacheStep emits this for both task and artifact transform
    # execution. Only same-invocation stores with matching key and identity
    # are eligible for classification, never for transport.
    computed={(work,key) for work,key in re.findall(r'(?m)^Build cache key for (.+) is ('+KEY+r')$',log)
              if not work.startswith("task '")}
    stored={(work,key) for work,key in re.findall(r'(?m)^Stored cache entry for (.+) with cache key ('+KEY+r')$',log)
            if not work.startswith("task '")}
    task_stores=set(re.findall(r"(?m)^Stored cache entry for task '.+' with cache key ("+KEY+r")$",log))
    return {key for work,key in computed&stored}-task_stores


def local_origin_category(path):
    # Origin is a diagnostic only, never evidence to export a sibling.
    # An explicit task origin or mismatched key is a fail-closed signal.
    try:
        with tarfile.open(path,'r:gz') as archive:
            origin=archive.next()
            if origin is None or origin.name!='METADATA' or not origin.isfile() or not 0<origin.size<=4096:return 'unknown_shape'
            with archive.extractfile(origin) as f:data=f.read()
    except (OSError,ValueError,EOFError,tarfile.TarError):return 'unreadable'
    fields=origin_fields(data)
    # Detect task origin even if other fields make the overall shape invalid.
    if b'type=org.gradle.api.internal.tasks.execution.TaskExecution' in data:return 'task'
    if fields is None:return 'unknown_shape'
    if fields['buildCacheKey']!=path.name:return 'different_key'
    if fields['type']=='org.gradle.api.internal.artifacts.transform.ImmutableTransformExecution':
        return 'immutable_transform'
    if fields['type']=='org.gradle.api.internal.artifacts.transform.MutableTransformExecution':
        return 'mutable_transform'
    return 'unknown_type'


def cache_entry(cache,key,local_transform_keys):
    p=cache/key
    if not re.fullmatch(KEY,key) or not p.is_file() or p.is_symlink() or not 0<p.stat().st_size<150*1024**2:raise TrialError('Missing exact isolated app cache')
    local_transforms=0;local_bytes=0;unknown=[];unknown_count=0;local_categories={}
    for child in cache.iterdir():
        if child==p:continue
        if child.is_file() and not child.is_symlink():
            if child.name in ('gc.properties','build-cache-1.lock',cache.name+'.lock'):continue
            if (child.name in local_transform_keys and local_transforms<1024 and
                0<child.stat().st_size<=512*1024**2 and local_bytes+child.stat().st_size<=4*1024**3):
                category=local_origin_category(child)
                local_categories[category]=local_categories.get(category,0)+1
                # Siblings are not admitted or reused. The app archive is
                # selected independently and copied alone after exact audit.
                if category not in ('task','different_key'):
                    local_transforms+=1;local_bytes+=child.stat().st_size;continue
        # Never emit raw unknown filenames, member names, origin values or data.
        unknown_count+=1
        if len(unknown)<16:
            unknown.append({'name_sha256':hashlib.sha256(child.name.encode()).hexdigest(),
                'kind':'symlink' if child.is_symlink() else 'regular' if child.is_file() else 'other',
                'matches_observed_transform_key':child.name in local_transform_keys,
                'bytes':child.stat().st_size if child.is_file() and not child.is_symlink() else None})
    print(json.dumps({'stage':'full_dag_local_cache_inventory','local_transform_entries':local_transforms,
        'local_transform_bytes':local_bytes,'local_only_origin_categories':local_categories,'unknown_count':unknown_count,'unknown_samples':unknown,'only_app_entry_exportable':True},sort_keys=True),flush=True)
    if unknown:raise TrialError('Unexpected dedicated cache inventory')
    return p


def check_transfer(root,transfer,expected):
    _,head,run_id,attempt=identity_env()
    if transfer.is_symlink() or not transfer.is_dir() or {p.name for p in transfer.iterdir()}!={'compiler-entry.bin','media3-ui.aar'}:
        raise TrialError('Unexpected transfer inventory')
    if (expected['head'],expected['run'],expected['attempt'])!=(head,run_id,attempt) or not re.fullmatch(KEY,expected['compiler']['key']):
        raise TrialError('Wrong exact producer identity')
    entry=transfer/'compiler-entry.bin'
    if not entry.is_file() or entry.is_symlink() or not 0<entry.stat().st_size<150*1024**2 or entry.stat().st_size!=expected['entry_bytes'] or digest(entry)!=expected['entry_sha256']:
        raise TrialError('Transported app archive identity differs')
    verify_media3(root,transfer/'media3-ui.aar')
    return entry


def audit_entry(prior,entry,app,cacheable,app_dirs,cache_dirs,tmp):
    structural=audit_archive(entry,app,cacheable,app_dirs,cache_dirs)
    audit_home=tmp/'audit'; audit_dir=audit_home/'caches/build-cache-qualification';audit_dir.mkdir(parents=True)
    shutil.copyfile(entry,audit_dir/entry.name)
    prior.VALUES['host-fixture']=('synthetic-host-bundled-key','https://host-validation.example.invalid','synthetic-host-publishable-key')
    try:report=prior.audit_changed_cache(audit_home,{})
    finally:del prior.VALUES['host-fixture']
    if report['cache_entries']!=1 or report['synthetic_task_entries'] or report['synthetic_transform_entries']:raise TrialError('Synthetic marker/cache audit failed')
    print(json.dumps({'stage':'full_dag_exact_cache_audit',**structural,**report},sort_keys=True),flush=True)


def run(root,phase):
    head,run_id,attempt,changed=checked_source(root)
    props=root/'local.properties';module=root/'runtimeConfig';compose=root/'composeApp/build.gradle.kts';settings=root/'settings.gradle.kts'
    if any(p.exists() or p.is_symlink() for p in (props,module,root/'composeApp/build/classes/kotlin/android/main')):raise TrialError('Expected fresh synthetic compiler state')
    if os.environ.get('MILESTONE_READ_TOKEN') or os.environ.get('GRADLE_ENCRYPTION_KEY'):raise TrialError('Unexpected secret environment in compiler phase')
    temp=Path(os.environ['RUNNER_TEMP']); cache=temp/'full-dag-cache'; transfer=temp/'full-dag-transfer'
    if cache.exists() or cache.is_symlink():raise TrialError('Existing app cache')
    cache.mkdir();restore=phase=='restore'; expected=None
    if restore:
        expected=json.loads(os.environ['EXPECTED_FULL_DAG_TRANSFER']); gate=json.loads(os.environ['EXPECTED_FULL_DAG_GATE'])
        if gate['host_end_ms']<=0:raise TrialError('Wrong exact host gate identity')
        entry=check_transfer(root,transfer,expected)
        shutil.copyfile(entry,cache/expected['compiler']['key'])
    elif transfer.exists() or transfer.is_symlink():raise TrialError('Unexpected preexisting synthetic transfer')
    original_compose=compose.read_bytes();original_settings=settings.read_bytes()
    try:
        subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
        with tempfile.TemporaryDirectory() as d:
            tmp=Path(d);prior=read_prior(root,tmp)
            app,new_settings,build=prior.separate_config(original_compose.decode(),original_settings.decode())
            compose.write_text(app);settings.write_text(new_settings);module.mkdir();(module/'build.gradle.kts').write_text(build)
            label='two' if restore else 'one'; url,key_value=prior.VALUES[label]
            text=props.read_text()
            for name,value in [('NUVIO_ANDROID_DISTRIBUTION','full'),('NUVIO_SUPABASE_URL',url),('NUVIO_SUPABASE_ANON_KEY',key_value)]:
                text,count=re.subn(r'(?m)^'+name+r'=[^\n]*$',name+'='+value,text)
                if count!=1:raise TrialError('Unexpected canonical synthetic fixture')
            props.write_text(text)
            compiler,local_stores=compile_app(root,cache,phase); entry=cache_entry(cache,compiler['key'],local_stores)
            appfiles,app_markers=prior.snapshot(root/'composeApp',1000); configfiles,config_markers=prior.snapshot(module,11)
            if app_markers or config_markers!={(label,0),(label,1)}:raise TrialError('Synthetic values escaped or absent from configuration module')
            app_tree,app_dirs=tree(root/'composeApp/build/classes/kotlin/android/main')
            cacheable,cache_dirs=tree(root/'composeApp/build/kotlin/compileAndroidMain/cacheable')
            if app_tree!=appfiles:raise TrialError('App output changed since compiler snapshot')
            audit_entry(prior,entry,appfiles,cacheable,app_dirs,cache_dirs,tmp)
            manifest={'head':head,'run':run_id,'attempt':attempt,'real_source_diff_files':changed,'compiler':compiler,
                      'entry_bytes':entry.stat().st_size,'entry_sha256':digest(entry),'app_files':len(appfiles),
                      'app_sha256':fingerprint(appfiles),'config_sha256':fingerprint(configfiles),'cacheable_sha256':fingerprint(cacheable)}
            if restore:
                if compiler['key']!=expected['compiler']['key'] or any(manifest[k]!=expected[k] for k in ('entry_bytes','entry_sha256','app_files','app_sha256','cacheable_sha256')) or manifest['config_sha256']==expected['config_sha256']:
                    raise TrialError('Full replay did not exactly preserve app output and rotate configuration')
                prior.verify_getters(root)
                # Explicitly remove the app and config outputs before the clean
                # independent compiler task. No Gradle cache is used in this oracle.
                for directory in (root/'composeApp/build',module/'build'):
                    if not directory.is_dir() or directory.is_symlink():raise TrialError('Missing clean input output tree')
                    shutil.rmtree(directory)
                    if directory.exists():raise TrialError('Unable to clear actual task output')
                clean,_=compile_app(root,cache,'clean'); cleanfiles,markers=prior.snapshot(root/'composeApp',1000); cleanconfig,configmarkers=prior.snapshot(module,11)
                if cleanfiles!=appfiles or cleanconfig!=configfiles or markers or configmarkers!={('two',0),('two',1)}:
                    raise TrialError('Exact Full clean compiler oracle differs')
                clean_ms=clean['end_ms']-clean['start_ms']; restored_ms=compiler['end_ms']-compiler['start_ms']
                print(json.dumps({'stage':'full_dag_clean_compiler_oracle','app_files':len(appfiles),'app_exact':True,'config_exact':True,
                    'cold_clean_task_ms':clean_ms,'replayed_task_ms':restored_ms,'observed_task_delta_ms':clean_ms-restored_ms,
                    'counterfactual_before_transfer_ms':max(0,clean_ms-restored_ms-gate['producer_ready_after_host_ms']), 'clean_order_confounded':True, 'excludes_transfer_and_consumer_setup':True, 'not_full_apk_or_ci_claim':True},sort_keys=True),flush=True)
            else:
                transfer.mkdir();shutil.copyfile(entry,transfer/'compiler-entry.bin'); aar=root/'tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar'
                verify_media3(root,aar);shutil.copyfile(aar,transfer/'media3-ui.aar');verify_media3(root,transfer/'media3-ui.aar')
                if digest(transfer/'compiler-entry.bin')!=manifest['entry_sha256']:raise TrialError('Audited staged entry differs')
                (temp/'full-dag-manifest.json').write_text(json.dumps(manifest,separators=(',',':')))
                output('identity',json.dumps(manifest,separators=(',',':')))
            print(json.dumps({'stage':'full_dag_exact_consumer_identity','phase':phase,**manifest,'synthetic_only':True},sort_keys=True),flush=True)
    finally:
        compose.write_bytes(original_compose);settings.write_bytes(original_settings);props.unlink(missing_ok=True)
        if module.is_dir() and not module.is_symlink():shutil.rmtree(module)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('stage',choices=['prime','restore','gate','verify-transfer']);a=p.parse_args()
    root=Path(__file__).resolve().parents[2]
    try:
        if a.stage=='gate':
            checked_source(root);wait_gate(root,json.loads((Path(os.environ['RUNNER_TEMP'])/'full-dag-manifest.json').read_text()))
        elif a.stage=='verify-transfer':
            checked_source(root);check_transfer(root,Path(os.environ['RUNNER_TEMP'])/'full-dag-transfer',json.loads(os.environ['EXPECTED_FULL_DAG_TRANSFER']))
        else:run(root,a.stage)
    except (RuntimeError,OSError,subprocess.SubprocessError,ValueError,TypeError,KeyError,tarfile.TarError) as e:
        p.exit(1,'Full synthetic DAG qualification failed: '+(str(e) if isinstance(e,TrialError) else 'command or evidence failed')+'\n')
