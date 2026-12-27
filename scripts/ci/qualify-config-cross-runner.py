#!/usr/bin/env python3
"""Isolated synthetic config ABI cross-runner app consumer cache qualification."""
import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time

APP=':composeApp:compileAndroidMain'
CONFIG=':runtimeConfig:compileAndroidMain'
BRANCH='refs/heads/dot/ci-qualify-config-cross-runner'
PRIOR='8a42d89c099209f77a4c599691a266b110693938'
PRIOR_BLOB='0110fb3fa91b196907c5e6bd237f5544af2e1e98'
PATTERN='[0-9a-f]{32,64}'
class TrialError(RuntimeError):pass

def task_key(log,restore):
    keys=sorted(set(re.findall(r"Build cache key for task '"+re.escape(APP)+r"' is ("+PATTERN+r")\b",log)))
    outcomes={t:re.findall(r'(?m)^NUVIO_CONFIG_RESEARCH_OUTCOME='+re.escape(t)+r':([A-Z-]+)$',log) for t in (APP,CONFIG)}
    print(json.dumps({'stage':'exact_config_task_evidence','keys':keys,'terminal':outcomes},sort_keys=True),flush=True)
    if len(keys)!=1 or outcomes[APP]!=['FROM-CACHE' if restore else 'SUCCESS'] or outcomes[CONFIG]!=['SUCCESS']:
        raise TrialError('Expected exact consumer cache key and fresh credential-bearing config compilation')
    return keys[0]

def fingerprint(files):return hashlib.sha256(json.dumps(files,sort_keys=True,separators=(',',':')).encode()).hexdigest()

def digest(path):
    with path.open('rb') as binary:return hashlib.file_digest(binary,'sha256').hexdigest()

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

def verify_media3(root,path):
    script=root/'tools/media3/prepare-patched-ui-for-app-build.sh'
    expected_sha=re.findall(r'(?m)^EXPECTED_UI_SHA256="([0-9a-f]{64})"$',script.read_text())
    expected_blob=re.findall(r'(?m)^EXPECTED_UI_GIT_BLOB="([0-9a-f]{40})"$',script.read_text())
    if not path.is_file() or path.is_symlink() or not 0<path.stat().st_size<32*1024**2 or len(expected_sha)!=1 or len(expected_blob)!=1:raise TrialError('Invalid pinned public Media3 contract')
    data=path.read_bytes()
    if hashlib.sha256(data).hexdigest()!=expected_sha[0] or hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=expected_blob[0]:raise TrialError('Pinned public Media3 identity mismatch')

def run(root,cache,restore):
    cmd=['./gradlew',APP,'-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore',
        '--build-cache','--configuration-cache','--configure-on-demand','--max-workers=2','--console=plain','--info','--profile',
        '--init-script','scripts/gradle/qualify-config-cross-runner.init.gradle',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    env=dict(os.environ,NUVIO_CONFIG_RESEARCH_CACHE=str(cache),NUVIO_CONFIG_RESEARCH_RESTORE=str(restore).lower())
    start=time.monotonic()
    with tempfile.TemporaryFile() as out:
        r=subprocess.run(cmd,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,timeout=1400)
        if out.tell()>64*1024**2:raise TrialError('Qualification diagnostics exceed bound')
        out.seek(0);log=out.read().decode(errors='replace')
    print(json.dumps({'stage':'actual_config_consumer_compile','restore':restore,'exit':r.returncode,'wall_ms':round((time.monotonic()-start)*1000),
        'failure_kind':[m for m in ('Unresolved reference','Could not resolve','OutOfMemoryError','EXPECT_ACTUAL_IR_MISMATCH','Configuration cache problems') if m in log]},sort_keys=True),flush=True)
    if r.returncode:raise TrialError('Actual synthetic compiler failed')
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
            task=run(root,cache,restore)
            cached=entry(cache,task,False)
            appfiles,app_markers=prior.snapshot(root/'composeApp',1000)
            configfiles,config_markers=prior.snapshot(module,11)
            if app_markers or config_markers!={(label,0),(label,1)}:raise TrialError('Synthetic values escaped or absent from config module')
            # Audit only the exact newly computed/restored consumer archive before any export.
            audit_home=tmp/'audit';audit_dir=audit_home/'caches/build-cache-qualification';audit_dir.mkdir(parents=True)
            shutil.copyfile(cache/task,audit_dir/task)
            report=prior.audit_changed_cache(audit_home,{})
            if report['cache_entries']!=1 or report['synthetic_task_entries'] or report['synthetic_transform_entries']:raise TrialError('Unexpected consumer archive audit')
            identity={'entry':cached,'consumer_files':len(appfiles),'consumer_sha256':fingerprint(appfiles),'config_sha256':fingerprint(configfiles)}
            if restore:
                if any(identity[k]!=expected[k] for k in ('entry','consumer_files','consumer_sha256')) or identity['config_sha256']==expected['config_sha256']:
                    raise TrialError('Expected exact consumer output and changed config module')
                prior.verify_getters(root)
            else:
                export.mkdir();shutil.copyfile(cache/task,export/task)
                if entry(export,task,True)!=cached:raise TrialError('Exact audited export identity differs')
                with open(os.environ['GITHUB_OUTPUT'],'a') as f:f.write('identity='+json.dumps(identity,separators=(',',':'))+'\n')
            print(json.dumps({'stage':'exact_config_cross_runner_identity','phase':stage,'identity':identity,'audit':report,'synthetic_values_confined':True,'production_change':False},sort_keys=True),flush=True)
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
