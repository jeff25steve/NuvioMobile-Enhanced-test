#!/usr/bin/env python3
"""Isolated synthetic config ABI cross-runner app consumer cache qualification."""
import argparse
from contextlib import redirect_stdout
import io
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import tarfile
import time
import zipfile

APP=':composeApp:compileAndroidMain'
CONFIG=':runtimeConfig:compileAndroidMain'
BRANCH='refs/heads/dot/ci-qualify-config-cross-runner'
PRIOR='8a42d89c099209f77a4c599691a266b110693938'
PRIOR_BLOB='0110fb3fa91b196907c5e6bd237f5544af2e1e98'
APK_ORACLE='200d1714261c2708c03229a88c8e386f341c9af6'
APK_BLOB='c7449c76cac9bedbedf0ce8462e936151beb74fb'
HOST=':composeApp:testAndroidHostTest'
PACKAGE=':androidApp:assemblePlaystoreBenchmarkRelease'
R8=':androidApp:minifyPlaystoreBenchmarkReleaseWithR8'
PATTERN='[0-9a-f]{32,64}'
class TrialError(RuntimeError):pass

def task_outcomes(log):
    return {t:re.findall(r'(?m)^NUVIO_CONFIG_RESEARCH_OUTCOME='+re.escape(t)+r':([A-Z-]+)$',log) for t in (APP,CONFIG)}

def cache_keys(log):
    return sorted(set(re.findall(r"Build cache key for task '"+re.escape(APP)+r"' is ("+PATTERN+r")\b",log)))

def task_key(log,restore):
    keys=cache_keys(log);outcomes=task_outcomes(log)
    print(json.dumps({'stage':'exact_config_task_evidence','keys':keys,'terminal':outcomes},sort_keys=True),flush=True)
    if len(keys)!=1 or outcomes[APP]!=['FROM-CACHE' if restore else 'SUCCESS'] or outcomes[CONFIG]!=['SUCCESS']:
        raise TrialError('Expected exact consumer cache key and fresh credential-bearing config compilation')
    return keys[0]

def verify_clean_outcomes(log):
    outcomes=task_outcomes(log)
    print(json.dumps({'stage':'clean_config_package_outcomes','terminal':outcomes},sort_keys=True),flush=True)
    if cache_keys(log) or any(outcomes[t]!=['SUCCESS'] for t in (APP,CONFIG)):
        raise TrialError('Expected actual fresh clean app and config compilation')

def package_equal(candidate,clean):
    keys={'classes','config','payload','mapping','facts'}
    return set(candidate)==set(clean)==keys and candidate==clean

def fingerprint(files):return hashlib.sha256(json.dumps(files,sort_keys=True,separators=(',',':')).encode()).hexdigest()

def digest(path):
    with path.open('rb') as binary:return hashlib.file_digest(binary,'sha256').hexdigest()

# Synthetic-only transport qualification, pinned to observed Gradle 9.9.4
# archive layout and Kotlin 2.5.0 cacheable task output properties. No generic
# DLP guarantee; the separate existing canary scan remains mandatory.
MAX_ENTRY_BYTES=150*1024**2
MAX_MEMBER_BYTES=256*1024**2
MAX_DECODED_BYTES=2*1024**3
MAX_MEMBERS=100_000

def compiler_tree(root):
    if not root.is_dir() or root.is_symlink():raise TrialError('Missing actual compiler output directory')
    files={};dirs={''};total=0
    for p in root.rglob('*'):
        if p.is_symlink() or len(files)+len(dirs)>=MAX_MEMBERS:raise TrialError('Invalid compiler output inventory')
        rel=p.relative_to(root).as_posix()
        if p.is_dir():dirs.add(rel);continue
        if not p.is_file():raise TrialError('Unexpected compiler output type')
        size=p.stat().st_size;total+=size
        if size>MAX_MEMBER_BYTES or total>MAX_DECODED_BYTES:raise TrialError('Oversized compiler output')
        files[rel]=(size,digest(p))
    return files,dirs

def verify_archive_metadata(data,key):
    # Gradle writes Java Properties with these seven origin fields. Reject
    # extra fields/comments, duplicates, malformed values and wrong identity.
    try:lines=data.decode('ascii').splitlines()
    except UnicodeError:raise TrialError('Invalid Gradle origin metadata encoding') from None
    if (len(lines)!=9 or lines[0]!='#Generated origin information' or
        not re.fullmatch(r'#[A-Za-z]{3} [A-Za-z]{3} [ 0-9][0-9] [0-9]{2}:[0-9]{2}:[0-9]{2} (?:UTC|GMT) [0-9]{4}',lines[1])):
        raise TrialError('Invalid Gradle origin metadata shape')
    entries={}
    for line in lines[2:]:
        field,delimiter,value=line.partition('=')
        if not delimiter or field in entries:raise TrialError('Invalid Gradle origin metadata fields')
        entries[field]=value
    expected={'buildCacheKey':key,'gradleVersion':'9.9.4',
        'identity':r'\:composeApp\:compileAndroidMain','type':'org.gradle.api.internal.tasks.execution.TaskExecution'}
    if (set(entries)!=set(expected)|{'buildInvocationId','creationTime','executionTime'} or
        any(entries[k]!=v for k,v in expected.items()) or
        not re.fullmatch(r'[a-z2-7]{26}',entries.get('buildInvocationId','')) or
        not re.fullmatch(r'[1-9][0-9]{12}',entries.get('creationTime','')) or
        not re.fullmatch(r'[0-9]{1,10}',entries.get('executionTime',''))):
        raise TrialError('Unexpected Gradle origin metadata values')

def audit_compiler_archive(path,key,app_root,cache_root,app_snapshot):
    if (not re.fullmatch(PATTERN,key) or not path.is_file() or path.is_symlink() or
        not 0<path.stat().st_size<MAX_ENTRY_BYTES):raise TrialError('Invalid bounded compiler archive')
    app,app_dirs=compiler_tree(app_root);cache,cache_dirs=compiler_tree(cache_root)
    if not app or {name:identity[1] for name,identity in app.items()}!=app_snapshot:
        raise TrialError('App output changed since independent compiler snapshot')
    # Exact paths from the actual output roots, including empty directories.
    expected={}
    for prefix,files,dirs in (('tree-destinationDirectory',app,app_dirs),
                             ('tree-taskBuildCacheableOutputDirectory',cache,cache_dirs)):
        expected.update({prefix+('/'+name if name else ''):None for name in dirs})
        expected.update({prefix+'/'+name:value for name,value in files.items()})
    seen=set();total=0;metadata=False;cache_property=None
    canonical_cache='tree-taskBuildCacheableOutputDirectory'
    encoded_cache=canonical_cache+'%24kotlin_gradle_plugin_common'
    try:
        with tarfile.open(path,'r:gz') as archive:
            for member in archive:
                name=member.name
                # The observed Gradle TAR uses PAX mtime and may encode long
                # paths through PAX path. No arbitrary extension values.
                if (member.type not in (tarfile.REGTYPE,tarfile.AREGTYPE,tarfile.DIRTYPE) or
                    member.sparse is not None or member.linkname or member.uname or member.gname or
                    member.uid!=0 or member.gid!=0 or set(member.pax_headers)-{'mtime','path'} or
                    ('mtime' in member.pax_headers and not re.fullmatch(r'[0-9]{1,13}(?:\.[0-9]{1,9})?',member.pax_headers['mtime'])) or
                    ('path' in member.pax_headers and member.pax_headers['path']!=name and
                     not (member.isdir() and member.pax_headers['path']==name+'/'))):
                    raise TrialError('Unexpected compiler TAR extension metadata')
                # Gradle 9.9.4 URI-encodes the internal Kotlin 2.5.0
                # output getter name. Only these two exact roots can map
                # to the live cacheable directory, never both at once.
                prefix,separator,remainder=name.partition('/')
                if prefix in (canonical_cache,encoded_cache):
                    if cache_property is not None and cache_property!=prefix:
                        raise TrialError('Ambiguous compiler archive output-property root')
                    cache_property=prefix
                    name=canonical_cache+separator+remainder
                if len(seen)>=MAX_MEMBERS or name in seen:
                    raise TrialError('Duplicate or oversized compiler archive inventory')
                seen.add(name)
                if name=='METADATA':
                    if not member.isfile() or not 0<member.size<=4096:raise TrialError('Invalid Gradle origin metadata size')
                    with archive.extractfile(member) as f:verify_archive_metadata(f.read(),key)
                    metadata=True;continue
                if name not in expected:raise TrialError('Unknown compiler archive member')
                identity=expected[name]
                if identity is None:
                    if not member.isdir() or member.size!=0:raise TrialError('Invalid compiler archive directory')
                    continue
                total+=member.size
                if (not member.isfile() or member.size!=identity[0] or member.size>MAX_MEMBER_BYTES or
                    total>MAX_DECODED_BYTES):raise TrialError('Unexpected compiler member size or type')
                with archive.extractfile(member) as f:
                    if hashlib.file_digest(f,'sha256').hexdigest()!=identity[1]:
                        raise TrialError('Compiler archive payload differs from actual output')
            # tarfile stops at the first zero header. Consume and bound the
            # remaining logical TAR stream, accepting only end-block padding.
            archive.fileobj.seek(archive.offset)
            tail=archive.fileobj.read(10_241)
            if not 1024<=len(tail)<=10_240 or len(tail)%512 or any(tail):
                raise TrialError('Unexpected trailing compiler archive data')
    except (EOFError,OSError,ValueError,tarfile.TarError):
        raise TrialError('Malformed compiler archive') from None
    if not metadata or seen!=set(expected)|{'METADATA'}:
        raise TrialError('Compiler archive output inventory differs')
    return {'app_files':len(app),'cache_files':len(cache),'archive_members':len(seen),
        'decoded_output_bytes':total,'cacheable_sha256':fingerprint({name:value[1] for name,value in cache.items()})}

def entry(cache,key,strict):
    if not re.fullmatch(PATTERN,key) or not cache.is_dir() or cache.is_symlink():raise TrialError('Invalid exact consumer cache location')
    p=cache/key
    if not p.is_file() or p.is_symlink() or not 1_000_000<p.stat().st_size<150*1024**2:raise TrialError('Missing bounded consumer cache entry')
    if strict and list(cache.iterdir())!=[p]:raise TrialError('Unexpected consumer cache transport contents')
    return {'name':key,'bytes':p.stat().st_size,'sha256':digest(p)}

def read_prior(root,tmp):
    data=subprocess.check_output(['git','show',PRIOR+':scripts/ci/qualify-runtime-config-abi.py'],cwd=root)
    if len(data)>128*1024 or hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=PRIOR_BLOB:raise TrialError('Pinned prior ABI oracle changed')
    p=tmp/'prior.py';p.write_bytes(data);spec=importlib.util.spec_from_file_location('abi',p)
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module

def read_apk_oracle(root,tmp):
    data=subprocess.check_output(['git','show',APK_ORACLE+':scripts/ci/qualify-material-icon-subset.py'],cwd=root)
    if len(data)>128*1024 or hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=APK_BLOB:
        raise TrialError('Pinned prior APK oracle changed')
    p=tmp/'apk_oracle.py';p.write_bytes(data);spec=importlib.util.spec_from_file_location('apk_oracle',p)
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module

def package_identity(root,prior,oracle,key):
    apks=list((root/'androidApp/build/outputs/apk/playstore/benchmarkRelease').glob('*.apk'))
    if len(apks)!=1 or not apks[0].is_file() or apks[0].is_symlink():raise TrialError('Expected exact benchmark APK')
    apk=apks[0]
    mapping=root/'androidApp/build/outputs/mapping/playstoreBenchmarkRelease/mapping.txt'
    if mapping.is_symlink() or oracle.mapping_version(mapping)!=oracle.BASE_VERSION or not 1000<mapping.stat().st_size<512*1024**2:
        raise TrialError('Missing expected unchanged R8 mapping')
    metrics=prior.inspect_minified_apk(apk)
    facts=oracle.verify_apk(apk,root,key)
    payload={};total=0
    with zipfile.ZipFile(apk) as archive:
        inventory=oracle.inventory(archive)
        if len(inventory)>100_000:raise TrialError('APK entry inventory exceeds bound')
        for name,info in inventory.items():
            if info.is_dir() or re.fullmatch(r'META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))',name,re.I):continue
            total+=info.file_size
            if total>2*1024**3 or info.file_size>256*1024**2:raise TrialError('APK payload exceeds bounds')
            if name==oracle.SENTRY_ASSET:
                oracle.verified_sentry_metadata(archive.read(info),mapping)
            with archive.open(info) as binary:
                payload[name]=[hashlib.file_digest(binary,'sha256').hexdigest(),info.compress_type,info.file_size]
        if oracle.SENTRY_ASSET not in payload:raise TrialError('Missing mapping-bound Sentry asset')
    app=oracle.class_outputs(root,'playstore')
    config,markers=prior.snapshot(root/'runtimeConfig',11)
    if markers!={('two',0),('two',1)}:raise TrialError('Wrong synthetic config in clean package input')
    print(json.dumps({'stage':'actual_config_package_identity','apk_entries':len(payload),'class_files':len(app),'config_files':len(config),**metrics},sort_keys=True),flush=True)
    return {'classes':app,'config':config,'payload':payload,'mapping':digest(mapping),'facts':facts}

def verify_media3(root,path):
    script=root/'tools/media3/prepare-patched-ui-for-app-build.sh'
    expected_sha=re.findall(r'(?m)^EXPECTED_UI_SHA256="([0-9a-f]{64})"$',script.read_text())
    expected_blob=re.findall(r'(?m)^EXPECTED_UI_GIT_BLOB="([0-9a-f]{40})"$',script.read_text())
    if not path.is_file() or path.is_symlink() or not 0<path.stat().st_size<32*1024**2 or len(expected_sha)!=1 or len(expected_blob)!=1:raise TrialError('Invalid pinned public Media3 contract')
    data=path.read_bytes()
    if hashlib.sha256(data).hexdigest()!=expected_sha[0] or hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=expected_blob[0]:raise TrialError('Pinned public Media3 identity mismatch')

def source_backed_host_failures(root,failures):
    # Test display names can contain arbitrary runtime values. Only publish literal
    # class and method names verified in checked-out test source. Hash everything
    # else so parameterized/dynamic cases can be correlated without exposing them.
    named=[];unidentified=[]
    for identity in sorted(failures):
        match=re.fullmatch(r'([A-Za-z_][A-Za-z0-9_]{0,127})#([A-Za-z0-9_][A-Za-z0-9_ -]{0,127})',identity)
        found=False
        if match:
            name,method=match.groups()
            for source in (root/'composeApp/src').glob(f'*Test/kotlin/**/{name}.kt'):
                if (not source.is_file() or source.is_symlink() or
                    not source.resolve().is_relative_to(root.resolve()) or source.stat().st_size>1024**2):
                    continue
                text=source.read_text(errors='replace')
                if (re.search(r'\bclass\s+'+re.escape(name)+r'\b',text) and
                    re.search(r'\bfun\s+(?:'+re.escape(method)+r'|`'+re.escape(method)+r'`)\s*\(',text)):
                    found=True;break
        if found:named.append(identity)
        else:unidentified.append(hashlib.sha256(identity.encode()).hexdigest())
    return named,unidentified

def verify_host_baseline(root,results,hostlog,exit_code):
    # Reuse the exact repository gate rather than reimplementing failure
    # allowances, XML identity/completeness checks or terminal task validation.
    # Its human-readable report may include raw assertion messages, so capture
    # and discard it and use the structured returned failure identities instead.
    script=root/'scripts/tests/check-host-test-baseline.py'
    spec=importlib.util.spec_from_file_location('host_baseline',script)
    checker=importlib.util.module_from_spec(spec);spec.loader.exec_module(checker)
    try:
        log=hostlog.read_text(errors='replace')
        with redirect_stdout(io.StringIO()):
            total,failures,new=checker.compare(results,gradle_log=hostlog)
        baseline,_=checker.load_baseline()
        outcomes=re.findall(r'(?m)^NUVIO_HOST_TASK_OUTCOME=(SUCCESS|FAILED)$',log)
        status_exact=(outcomes==['SUCCESS'] and exit_code==0) or (outcomes==['FAILED'] and exit_code==1)
        named,unidentified=source_backed_host_failures(root,new)
    except (RuntimeError,OSError,ValueError):
        print(json.dumps({'stage':'config_producer_fresh_host_baseline','passed':False,
            'evidence_valid':False},sort_keys=True),flush=True)
        raise TrialError('Fresh producer host baseline evidence invalid') from None
    print(f'Host tests discovered: {total}',flush=True)
    print(f'Known baseline failures still present: {len(failures & baseline)}',flush=True)
    print(f'Previously failing tests recovered: {len(baseline-failures)}',flush=True)
    passed=status_exact and not new
    print(json.dumps({'stage':'config_producer_fresh_host_baseline','passed':passed,
        'evidence_valid':status_exact,'new_failure_count':len(new),
        'source_backed_failures':named,'unidentified_failure_sha256':unidentified},sort_keys=True),flush=True)
    if not passed:raise TrialError('Fresh producer host baseline gate failed')

def run(root,cache,phase,tmp):
    restore=phase=='restore';clean=phase=='clean';host=phase=='prime'
    tasks=[':composeApp:clean',':runtimeConfig:clean',':androidApp:clean',PACKAGE] if clean else [HOST if host else PACKAGE]
    cmd=['./gradlew',*tasks,'-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore',
        '--no-build-cache' if clean else '--build-cache','--configuration-cache','--configure-on-demand','--max-workers=2','--console=plain','--info','--profile',
        '--init-script','scripts/gradle/qualify-config-cross-runner.init.gradle',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Dorg.gradle.vfs.watch=false','--stacktrace']
    if host:
        results=root/'composeApp/build/test-results/testAndroidHostTest'
        if results.exists() or results.is_symlink():raise TrialError('Existing host test evidence')
        cmd.extend(['--init-script','scripts/gradle/host-test-outcome.init.gradle'])
    env=dict(os.environ,NUVIO_CONFIG_RESEARCH_CACHE=str(cache),NUVIO_CONFIG_RESEARCH_RESTORE=str(restore).lower())
    start=time.monotonic()
    with tempfile.TemporaryFile() as out:
        r=subprocess.run(cmd,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,timeout=1800)
        if out.tell()>96*1024**2:raise TrialError('Qualification diagnostics exceed bound')
        out.seek(0);log=out.read().decode(errors='replace')
    print(json.dumps({'stage':'actual_config_host_or_package','phase':phase,'exit':r.returncode,'wall_ms':round((time.monotonic()-start)*1000),
        'failure_kind':[m for m in ('Unresolved reference','Could not resolve','OutOfMemoryError','EXPECT_ACTUAL_IR_MISMATCH','Configuration cache problems','Missing class','Duplicate class') if m in log]},sort_keys=True),flush=True)
    if host:
        hostlog=tmp/'host.log';hostlog.write_text(log)
        verify_host_baseline(root,results,hostlog,r.returncode)
    elif r.returncode:raise TrialError('Actual synthetic minified package failed')
    if not host:
        r8=re.findall(r'(?m)^NUVIO_CONFIG_RESEARCH_OUTCOME='+re.escape(R8)+r':([A-Z-]+)$',log)
        print(json.dumps({'stage':'actual_config_package_r8','phase':phase,'terminal':r8},sort_keys=True),flush=True)
        if r8!=['SUCCESS']:raise TrialError('Expected fresh unchanged R8 execution')
    if clean:
        verify_clean_outcomes(log);return None
    if not any(str(cache) in line for line in log.splitlines() if 'Using local directory build cache' in line):raise TrialError('Dedicated local cache not observed')
    return task_key(log,restore)

def execute(root,stage):
    props=root/'local.properties';module=root/'runtimeConfig';compose=root/'composeApp/build.gradle.kts';settings=root/'settings.gradle.kts'
    if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push' or os.environ.get('GITHUB_REF')!=BRANCH or any(p.exists() or p.is_symlink() for p in (props,module)):
        raise TrialError('Expected isolated synthetic branch with no real config')
    if subprocess.check_output(['git','rev-parse','HEAD'],cwd=root).decode().strip()!=os.environ.get('GITHUB_SHA'):raise TrialError('Unexpected exact checkout')
    cache=Path(os.environ['RUNNER_TEMP'])/'nuvio-config-app-cache';export=Path(os.environ['RUNNER_TEMP'])/'nuvio-config-entry'
    if cache.exists() or cache.is_symlink():raise TrialError('Existing app cache')
    cache.mkdir();restore=stage=='restore';expected=None
    if restore:
        expected=json.loads(os.environ['EXPECTED_CONFIG_TRANSFER'])
        key=expected['entry']['name']
        if entry(export,key,True)!=expected['entry']:raise TrialError('Exact transported entry mismatch')
        shutil.copyfile(export/key,cache/key)
        if entry(cache,key,True)!=expected['entry']:raise TrialError('Local seeded consumer archive mismatch')
    elif export.exists() or export.is_symlink():raise TrialError('Unexpected pre-existing transport')
    original_compose=compose.read_bytes();original_settings=settings.read_bytes()
    try:
        # Canonical host synthetic fixture rejects ambient runtime credentials.
        subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
        with tempfile.TemporaryDirectory() as d:
            tmp=Path(d);prior=read_prior(root,tmp)
            app,new_settings,build=prior.separate_config(original_compose.decode(),original_settings.decode())
            compose.write_text(app);settings.write_text(new_settings);module.mkdir();(module/'build.gradle.kts').write_text(build)
            label='two' if restore else 'one';url,key_value=prior.VALUES[label]
            text=props.read_text()
            for name,value in [('NUVIO_SUPABASE_URL',url),('NUVIO_SUPABASE_ANON_KEY',key_value)]:
                text,count=re.subn(r'(?m)^'+name+r'=[^\n]*$',name+'='+value,text)
                if count!=1:raise TrialError('Unexpected canonical synthetic fixture')
            props.write_text(text)
            task=run(root,cache,stage,tmp)
            cached=entry(cache,task,False)
            appfiles,app_markers=prior.snapshot(root/'composeApp',1000)
            configfiles,config_markers=prior.snapshot(module,11)
            if app_markers or config_markers!={(label,0),(label,1)}:raise TrialError('Synthetic values escaped or absent from config module')
            # Bind every archive member to actual exact Kotlin output trees.
            structure=audit_compiler_archive(cache/task,task,root/'composeApp/build/classes/kotlin/android/main',
                root/'composeApp/build/kotlin/compileAndroidMain/cacheable',appfiles)
            # Audit only the exact newly computed/restored consumer archive before any export.
            audit_home=tmp/'audit';audit_dir=audit_home/'caches/build-cache-qualification';audit_dir.mkdir(parents=True)
            shutil.copyfile(cache/task,audit_dir/task)
            # Also exclude the other nonempty synthetic credential/endpoint
            # fixtures from the exact entry; distribution names are public inputs.
            prior.VALUES['host-fixture']=('synthetic-host-bundled-key','https://host-validation.example.invalid','synthetic-host-publishable-key')
            try:report=prior.audit_changed_cache(audit_home,{})
            finally:del prior.VALUES['host-fixture']
            if report['cache_entries']!=1 or report['synthetic_task_entries'] or report['synthetic_transform_entries']:raise TrialError('Unexpected consumer archive audit')
            identity={'entry':cached,'consumer_files':len(appfiles),'consumer_sha256':fingerprint(appfiles),'cacheable_sha256':structure['cacheable_sha256'],'config_sha256':fingerprint(configfiles)}
            if restore:
                if any(identity[k]!=expected[k] for k in ('entry','consumer_files','consumer_sha256','cacheable_sha256')) or identity['config_sha256']==expected['config_sha256']:
                    raise TrialError('Expected exact consumer output and changed config module')
                prior.verify_getters(root)
                # Synthetic packages only. Read-only dependency setup, isolated audited app entry,
                # no APK, config module, task cache or transform state exported from this job.
                oracle=read_apk_oracle(root,tmp);debug_key=oracle.debug_key()
                candidate=package_identity(root,prior,oracle,debug_key)
                run(root,cache,'clean',tmp)
                clean=package_identity(root,prior,oracle,debug_key)
                exact=package_equal(candidate,clean)
                print(json.dumps({'stage':'clean_config_package_oracle','exact':exact,
                    'class_outputs_exact':candidate['classes']==clean['classes'],
                    'config_outputs_exact':candidate['config']==clean['config'],
                    'apk_payload_exact':candidate['payload']==clean['payload'],
                    'raw_mapping_exact':candidate['mapping']==clean['mapping'],
                    'signer_manifest_exact':candidate['facts']==clean['facts'],
                    'apk_payload_difference_categories':oracle.payload_difference_categories(candidate['payload'],clean['payload'])},sort_keys=True),flush=True)
                if not exact:raise TrialError('Exact independent clean synthetic package differs')
            else:
                export.mkdir();shutil.copyfile(cache/task,export/task)
                if entry(export,task,True)!=cached:raise TrialError('Exact audited export identity differs')
                with open(os.environ['GITHUB_OUTPUT'],'a') as f:f.write('identity='+json.dumps(identity,separators=(',',':'))+'\n')
            print(json.dumps({'stage':'exact_config_cross_runner_identity','phase':stage,'identity':identity,'audit':report,'structural_audit':structure,'synthetic_values_confined':True,'production_change':False},sort_keys=True),flush=True)
    finally:
        compose.write_bytes(original_compose);settings.write_bytes(original_settings);props.unlink(missing_ok=True)
        if module.is_dir() and not module.is_symlink():shutil.rmtree(module)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('stage',choices=['prime','restore','verify-media3']);p.add_argument('--aar',type=Path);a=p.parse_args()
    root=Path(__file__).resolve().parents[2]
    try:
        if a.stage=='verify-media3':
            if a.aar is None:raise TrialError('Expected public Media3 path')
            verify_media3(root,a.aar)
        else:execute(root,a.stage)
    except (RuntimeError,OSError,subprocess.SubprocessError,ValueError) as e:p.exit(1,'Config cross-runner qualification failed: '+(str(e) if isinstance(e,TrialError) else 'command failed')+'\n')
