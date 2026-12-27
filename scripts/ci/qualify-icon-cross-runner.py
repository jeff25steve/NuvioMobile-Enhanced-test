#!/usr/bin/env python3
"""Same-run actual pre/edit selected icon cache across two independent runners."""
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

spec=importlib.util.spec_from_file_location('fixture',Path(__file__).with_name('qualify-icon-source-module.py'))
fixture=importlib.util.module_from_spec(spec);spec.loader.exec_module(fixture)
TASKS=(':materialIconsSubset:extractSelectedMaterialIcons',':materialIconsSubset:compileAndroidMain')
PATTERN='[0-9a-f]{32,64}'
BRANCH='refs/heads/dot/ci-qualify-icon-cross-runner'
class TrialError(RuntimeError):pass

def observations(log):
    facts={}
    for task in TASKS:
        keys=sorted(set(re.findall(r'Build cache key for task '+re.escape("'"+task+"'")+r' is ('+PATTERN+r')\b',log)))
        outcomes=re.findall(r'(?m)^> Task '+re.escape(task)+r'(?: ([A-Z-]+))?$',log)
        terminal=re.findall(r'(?m)^NUVIO_QUALIFICATION_ICON_OUTCOME='+re.escape(task)+r':([A-Z-]+)$',log)
        if max(len(keys),len(outcomes),len(terminal))>8:raise TrialError('Unbounded task observation')
        facts[task]={'keys':keys,'outcomes':[o or 'EXECUTED' for o in outcomes],'terminal':terminal}
    return facts

def task_keys(log,restore):
    result={}
    for task,facts in observations(log).items():
        if len(facts['keys'])!=1 or facts['terminal']!=['FROM-CACHE' if restore else 'SUCCESS']:
            raise TrialError('Expected unique exact icon task key and execution state')
        result[task]=facts['keys'][0]
    if len(set(result.values()))!=len(TASKS):raise TrialError('Ambiguous icon task cache key')
    return result

def digest(path):
    with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()

def entries(root,names,strict):
    if root.is_symlink() or not root.is_dir() or len(set(names))!=len(TASKS):raise TrialError('Invalid cache directory or key inventory')
    result={}
    for name in names:
        if not re.fullmatch(PATTERN,name):raise TrialError('Invalid exact task key')
        p=root/name
        if not p.is_file() or p.is_symlink() or not 1000<p.stat().st_size<32*1024**2:raise TrialError('Missing bounded exact task entry')
        result[name]={'bytes':p.stat().st_size,'sha256':digest(p)}
    if strict and set(p.name for p in root.iterdir())!=set(names):raise TrialError('Unexpected files in transport cache')
    return result

def tree_identity(root):
    result={};total=0
    for p in sorted(root.rglob('*')):
        if p.is_symlink():raise TrialError('Unexpected output symlink')
        if p.is_file():
            total+=p.stat().st_size
            if total>32*1024**2 or len(result)>1000:raise TrialError('Output inventory outside bounds')
            result[p.relative_to(root).as_posix()]=digest(p)
    if not result:raise TrialError('Missing actual icon output')
    return {'files':len(result),'sha256':hashlib.sha256(json.dumps(result,sort_keys=True,separators=(',',':')).encode()).hexdigest()}

def build(root,cache,distribution,restore):
    command=['./gradlew',':materialIconsSubset:clean',':materialIconsSubset:compileAndroidMain',
        '-Pnuvio.android.distribution='+distribution,'-Pnuvio.ios.distribution=appstore','-Pnuvio.icon.subset=on',
        '--build-cache','--configuration-cache','--configure-on-demand','--max-workers=2','--console=plain','--info','--profile',
        '--init-script','scripts/gradle/qualify-icon-cross-runner.init.gradle',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    env=dict(os.environ,NUVIO_ICON_RESEARCH_CACHE=str(cache),NUVIO_ICON_RESEARCH_RESTORE=str(restore).lower())
    started=time.monotonic()
    with tempfile.TemporaryFile() as out:
        result=subprocess.run(command,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,timeout=600,check=False)
        if out.tell()>64*1024**2:raise TrialError('Qualification diagnostics exceed bound')
        out.seek(0);log=out.read().decode(errors='replace')
    print(json.dumps({'stage':'cross_runner_icon_module','distribution':distribution,'restored':restore,'gradle_exit':result.returncode,'wall_ms':round((time.monotonic()-started)*1000),'failure_kind':fixture.failure_kind(log)},sort_keys=True),flush=True)
    if result.returncode:raise TrialError('Actual stable icon module failed')
    if not any(str(cache) in line for line in log.splitlines() if 'Using local directory build cache' in line):raise TrialError('Dedicated cache location not observed')
    print(json.dumps({'stage':'exact_icon_task_observations','distribution':distribution,'tasks':observations(log)},sort_keys=True),flush=True)
    keys=task_keys(log,restore)
    mod=root/'materialIconsSubset/build'
    source=mod/'generated/nuvio/materialIcons'
    classes=mod/'classes/kotlin/android/main'
    if len(list(source.rglob('*.kt')))!=144 or len(list(classes.rglob('*.class')))!=144:raise TrialError('Exact source or class inventory changed')
    return {'keys':keys,'entries':entries(cache,list(keys.values()),False),'source':tree_identity(source),'classes':tree_identity(classes)}

def validate_metadata(value):
    if set(value)!={'keys','entries','source','classes'} or set(value['keys'])!=set(TASKS) or set(value['entries'])!=set(value['keys'].values()):raise TrialError('Unexpected exact transfer manifest')
    if any(not isinstance(k,str) or not re.fullmatch(PATTERN,k) for k in value['entries']):raise TrialError('Malformed exact cache key')
    for v in value['entries'].values():
        if set(v)!={'bytes','sha256'} or type(v['bytes']) is not int or not 1000<v['bytes']<32*1024**2 or not re.fullmatch('[0-9a-f]{64}',v['sha256']):raise TrialError('Malformed task cache entry identity')
    for v in (value['source'],value['classes']):
        if set(v)!={'files','sha256'} or type(v['files']) is not int or not 144<=v['files']<=1000 or not re.fullmatch('[0-9a-f]{64}',v['sha256']):raise TrialError('Malformed output fingerprint')
    return value

def execute(root,stage):
    if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push' or os.environ.get('GITHUB_REF')!=BRANCH or (root/'local.properties').exists() or (root/'local.properties').is_symlink():raise TrialError('Expected isolated synthetic push branch')
    if subprocess.check_output(['git','rev-parse','HEAD'],cwd=root).decode().strip()!=os.environ.get('GITHUB_SHA'):raise TrialError('Unexpected exact checkout')
    before,after=fixture.historical_fixture(root)
    cache=Path(os.environ['RUNNER_TEMP'])/'nuvio-selected-icon-cache'
    export=Path(os.environ['RUNNER_TEMP'])/'nuvio-selected-icon-entry'
    if cache.exists() or cache.is_symlink():raise TrialError('Dedicated cache must start empty')
    cache.mkdir()
    if stage=='restore':
        expected=validate_metadata(json.loads(os.environ['EXPECTED_ICON_TRANSFER']))
        if entries(export,list(expected['entries']),True)!=expected['entries']:raise TrialError('Exact transport identity mismatch')
        for name in expected['entries']:shutil.copyfile(export/name,cache/name)
        if entries(cache,list(expected['entries']),True)!=expected['entries']:raise TrialError('Local exact seed identity mismatch')
    elif export.exists() or export.is_symlink():raise TrialError('Unexpected pre-existing export')
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        if stage=='prime':
            fixture.apply_fixture(root,before)
            actual=validate_metadata(build(root,cache,'playstore',False))
            export.mkdir()
            for name in actual['entries']:shutil.copyfile(cache/name,export/name)
            if entries(export,list(actual['entries']),True)!=actual['entries']:raise TrialError('Exact export identity mismatch')
            with open(os.environ['GITHUB_OUTPUT'],'a') as f:f.write('identity='+json.dumps(actual,separators=(',',':'))+'\n')
            print(json.dumps({'phase':'pre_edit_icon_prime','identity':actual},sort_keys=True),flush=True)
        else:
            for distribution in ('playstore','full'):
                actual=validate_metadata(build(root,cache,distribution,True))
                if actual!=expected:raise TrialError('Cross-runner exact source/class or cache key identity changed')
                print(json.dumps({'phase':'post_edit_exact_icon_restore','distribution':distribution,'identity':actual,'source_edit_files':len(after),'production_change':False},sort_keys=True),flush=True)
    finally:fixture.apply_fixture(root,after);(root/'local.properties').unlink(missing_ok=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('stage',choices=['prime','restore']);a=p.parse_args()
    try:execute(Path(__file__).resolve().parents[2],a.stage)
    except (TrialError,fixture.ProofError,subprocess.SubprocessError,OSError,ValueError) as e:p.exit(1,'Exact icon transfer qualification failed: '+(str(e) if isinstance(e,(TrialError,fixture.ProofError)) else 'command failed')+'\n')
