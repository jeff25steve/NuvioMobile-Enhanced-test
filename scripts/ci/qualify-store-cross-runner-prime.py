#!/usr/bin/env python3
"""Research only: exact synthetic Store compiler cache entry across separate trusted branch runners."""
import argparse
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import time
import unittest

TASK=':composeApp:compileAndroidMain'
PARENT='3aed40032d12eea2410d3c1a35e5f603f6874f7e'
FILES={
    'composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/Components.kt':('80d435e47aa001616ff309cfd0d3cdc7deb5f8ee','ed8cfe035c2f9bc925bc7e5ce86b5d4c06e2f76b'),
    'composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchDebounce.kt':(None,'d3b8eca36e46cf045683aeff23e5325609e0445d'),
    'composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchScreen.kt':('ee00788a4843294ab8d624f8bd7b80cd14d56759','f11b13f9efd7c3972493d4ed3975416e1ae7abc5'),
}
PROBE='com/nuvio/app/features/search/SearchDebounce.class'
STABLE='kotlin = "2.5.0"'
BETA='kotlin = "2.5.20-Beta1"'
class TrialError(RuntimeError):pass

def verify(data,sha):
    actual=hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()
    if actual!=sha:raise TrialError('Unexpected historical source identity')
    return data

def beta_catalog(data):
    if data.count(STABLE.encode())!=1 or BETA.encode() in data:raise TrialError('Unexpected production compiler version anchor')
    return data.replace(STABLE.encode(),BETA.encode())

def manifest(root):
    directory=root/'composeApp/build/classes/kotlin/android/main'
    if not directory.is_dir() or directory.is_symlink():raise TrialError('Missing actual compiler outputs')
    result={};total=0
    for p in sorted(directory.rglob('*')):
        if p.is_symlink():raise TrialError('Unexpected compiler output symlink')
        if p.is_file():
            total+=p.stat().st_size
            if len(result)>=100000 or total>2*1024**3:raise TrialError('Compiler output exceeds bounds')
            with p.open('rb') as f:result[p.relative_to(directory).as_posix()]=hashlib.file_digest(f,'sha256').hexdigest()
    if sum(k.endswith('.class') for k in result)<1000:raise TrialError('Incomplete real compiler class inventory')
    return result

def report_metrics(report):
    sections=re.split(r"(?m)(?=^Task '[^']+' (?:finished in|was skipped:))",report)
    matches=[s for s in sections if s.startswith((f"Task '{TASK}' ","Task ':compileAndroidMain' "))]
    if len(matches)!=1:raise TrialError('Missing unique actual compiler report')
    s=matches[0];h=re.match(r"^Task '[^']+' finished in ([0-9,]+)\.([0-9]{3}) s(?:\n|$)",s)
    if not h:raise TrialError('Actual compiler task was not executed')
    iterations=sources=0;active=False
    for line in s.splitlines():
        if line.strip()=='Compile iteration:':iterations+=1;active=True
        elif active:
            if line.startswith('    ') and re.search(r'\.(?:kt|java)(?:\s|$)',line):sources+=1
            else:active=False
    return {'task_ms':1000*int(h[1].replace(',',''))+int(h[2]),'iterations':iterations,'sources':sources,
            'fallback':'REBUILD_REASON:' in s or 'Non-incremental compilation will be performed' in s}

def build(root,stage,incremental,clean=False,cache=None,guard=False):
    reports=root/'build/reports/kotlin-build'
    if reports.exists():
        if reports.is_symlink():raise TrialError('Unexpected report path')
        shutil.rmtree(reports)
    cmd=['./gradlew']+([':composeApp:clean'] if clean else [])+[TASK,
        '-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore',
        '-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources='+str(incremental).lower(),
        '-Pkotlin.kmp.separateCompilation=false',('--build-cache' if cache else '--no-build-cache'),'--configuration-cache','--configure-on-demand',
        '--max-workers=2','--console=plain','--profile','--stacktrace',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Dorg.gradle.vfs.watch=false','-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    env=os.environ.copy()
    if cache:
        init=root/'scripts/gradle/qualify-store-cross-runner-prime.init.gradle'
        cmd.extend(['--init-script',str(init),'--info'])
        env.update({'NUVIO_SYNTHETIC_TASK_CACHE':str(cache),'NUVIO_SYNTHETIC_PRIME_GUARD':'true' if guard else 'false'})
    start=time.monotonic()
    with tempfile.TemporaryFile() as log:
        result=subprocess.run(cmd,cwd=root,env=env,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=1400)
        elapsed=round((time.monotonic()-start)*1000)
        if log.tell()>64*1024**2:raise TrialError('Compiler evidence exceeds bound')
        log.seek(0);text=log.read().decode('utf-8',errors='replace')
        print(json.dumps({'stage':stage,'gradle_exit':result.returncode,'wall_ms':elapsed,
            'ir_mismatch':'EXPECT_ACTUAL_IR_MISMATCH' in text,'dependency_failure':'Could not resolve' in text,
            'compiler_backend_error':'Backend Internal error' in text,'oom':'OutOfMemoryError' in text,
            'unresolved_reference':'Unresolved reference' in text,'compiler_plugin_incompatible':'incompatible' in text.lower()},sort_keys=True),flush=True)
        if result.returncode:raise TrialError('Actual upstream trial compilation failed')
    task_cache_key=None
    if cache:
        locations=[line for line in text.splitlines() if 'Using local directory build cache' in line]
        dedicated=any(str(cache) in line for line in locations)
        keys=set(re.findall(r"Build cache key for task ':composeApp:compileAndroidMain' is ([0-9a-f]{32,64})\b",text))
        print(json.dumps({'stage':stage,'dedicated_cache_location_observed':dedicated,'compiler_cache_key_count':len(keys)},sort_keys=True),flush=True)
        if not dedicated or len(keys)!=1:raise TrialError('Missing exact dedicated task cache location or key')
        task_cache_key=keys.pop()
    if guard:
        if 'QUALIFICATION_PRIME_TIMEOUT_SECONDS=15' not in text or not re.search(r'(?m)^> Task :composeApp:compileAndroidMain FROM-CACHE$',text):
            raise TrialError('Exact cross-runner predecessor compiler cache hit not observed')
        return manifest(root),{'wall_ms':elapsed,'from_cache':True,'task_cache_key':task_cache_key}
    roots=[p for p in reports.rglob('*.txt') if re.fullmatch(r'Nuvio-build-[0-9-]+\.txt',p.name)]
    if len(roots)!=1 or roots[0].is_symlink() or roots[0].stat().st_size>16*1024**2:raise TrialError('Missing unique bounded compiler report')
    metrics=report_metrics(roots[0].read_text());metrics['wall_ms']=elapsed;files=manifest(root)
    if task_cache_key:metrics['task_cache_key']=task_cache_key
    print(json.dumps({'stage':stage,'output_files':len(files),**metrics},sort_keys=True),flush=True)
    return files,metrics

def output_fingerprint(files):
    return hashlib.sha256(json.dumps(files,sort_keys=True,separators=(',',':')).encode()).hexdigest()

def cache_entry(directory, expected_name=None):
    if not directory.is_dir() or directory.is_symlink():raise TrialError('Missing dedicated synthetic cache')
    files=[p for p in directory.iterdir() if re.fullmatch(r'[0-9a-f]{32,64}',p.name)]
    if expected_name is not None:
        if not re.fullmatch(r'[0-9a-f]{32,64}',expected_name):raise TrialError('Invalid compiler task key')
        selected=[p for p in files if p.name==expected_name]
        print(json.dumps({'dedicated_cache_entries':len(files),'selected_key_present':len(selected)==1,'selected_entry_bytes':selected[0].stat().st_size if len(selected)==1 and selected[0].is_file() and not selected[0].is_symlink() else None},sort_keys=True),flush=True)
        files=selected
    if len(files)!=1 or not files[0].is_file() or files[0].is_symlink() or not 1000000<files[0].stat().st_size<150*1024**2:
        raise TrialError('Expected exactly one bounded synthetic Kotlin task cache entry')
    with files[0].open('rb') as f:sha=hashlib.file_digest(f,'sha256').hexdigest()
    return {'entry_name':files[0].name,'entry_sha256':sha,'entry_bytes':files[0].stat().st_size}

def qualify(root):
    if (os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push'
        or os.environ.get('GITHUB_REF')!='refs/heads/dot/ci-qualify-store-cross-runner-prime'
        or (root/'local.properties').exists() or (root/'local.properties').is_symlink()):
        raise TrialError('Expected exact isolated synthetic push branch')
    if subprocess.check_output(['git','status','--porcelain','--untracked-files=no'],cwd=root):raise TrialError('Tracked checkout not clean')
    phase=json.loads((root/'scripts/ci/store-cross-runner-prime-phase.json').read_text())
    if phase.get('phase') not in ('baseline','edited'):raise TrialError('Unknown phase')
    cache=pathlib.Path(os.environ['RUNNER_TEMP'])/'nuvio-synthetic-store-task-cache'
    export=pathlib.Path(os.environ['RUNNER_TEMP'])/'nuvio-synthetic-store-task-entry'
    if cache.exists() or cache.is_symlink():raise TrialError('Isolated task cache must be fresh')
    if phase['phase']=='baseline' and (export.exists() or export.is_symlink()):raise TrialError('Synthetic export must be fresh')
    if phase['phase']=='edited':
        expected=phase.get('entry')
        if cache_entry(export)!=expected or len(list(export.iterdir()))!=1:raise TrialError('Restored synthetic cache entry identity differs')
        cache.mkdir()
        shutil.copyfile(export/expected['entry_name'],cache/expected['entry_name'])
        if cache_entry(cache)!=expected:raise TrialError('Local cache seed identity differs')
    catalog=root/'gradle/libs.versions.toml';original_catalog=catalog.read_bytes();candidate=beta_catalog(original_catalog)
    current={};before={}
    for path,(old,new) in FILES.items():
        file=root/path
        if file.is_symlink():raise TrialError('Unsafe source path')
        current[path]=verify(file.read_bytes(),new)
        if old is not None:before[path]=verify(subprocess.check_output(['git','show',PARENT+':'+path],cwd=root),old)
        elif subprocess.run(['git','cat-file','-e',PARENT+':'+path],cwd=root,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0:
            raise TrialError('Historical new file unexpectedly present')
    start=time.monotonic()
    try:
        subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
        catalog.write_bytes(candidate)
        for path in FILES:
            if path in before:(root/path).write_bytes(before[path])
            else:(root/path).unlink()
        if phase['phase']=='baseline':
            base,metrics=build(root,'actual_distinct_runner_baseline',True,cache=cache)
            if PROBE in base:raise TrialError('Historical new class already present')
            entry=cache_entry(cache,metrics['task_cache_key'])
            export.mkdir()
            shutil.copyfile(cache/entry['entry_name'],export/entry['entry_name'])
            if cache_entry(export)!=entry or len(list(export.iterdir()))!=1:raise TrialError('Synthetic export identity differs')
            print(json.dumps({'phase':'baseline','fingerprint':output_fingerprint(base),'output_files':len(base),'entry':entry},sort_keys=True),flush=True)
            return
        primed,prime=build(root,'actual_cross_runner_predecessor_prime',True,cache=cache,guard=True)
        if output_fingerprint(primed)!=phase.get('fingerprint') or PROBE in primed or prime['task_cache_key']!=phase['entry']['entry_name']:raise TrialError('Cross-runner restored output or compiler cache key differs')
        for path,data in current.items():(root/path).write_bytes(data)
        edited,metrics=build(root,'actual_cross_runner_source_edit',True,cache=cache)
        if metrics['fallback'] or not metrics['iterations'] or not metrics['sources']:
            raise TrialError('No verified incremental compilation after historical edit')
        elapsed=round((time.monotonic()-start)*1000)
        clean,oracle=build(root,'actual_cross_runner_clean_oracle',False,clean=True)
        if edited!=clean or PROBE not in clean or primed==clean:raise TrialError('Cross-runner edited output disagrees with clean oracle')
        print(json.dumps({'phase':'edited','exact_outputs':len(clean),'predecessor_exact':True,'incremental_task_ms':metrics['task_ms'],
              'clean_task_ms':oracle['task_ms'],'prime_wall_ms':prime['wall_ms'],'net_ms_before_actions_restore_overhead':oracle['wall_ms']-elapsed,
              'incremental_sources':metrics['sources'],'beta_only':True,'production_change':False},sort_keys=True),flush=True)
    finally:
        catalog.write_bytes(original_catalog)
        for path,data in current.items():(root/path).write_bytes(data)
        (root/'local.properties').unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def test_single_bounded_cache_entry_identity(self):
        with tempfile.TemporaryDirectory() as d:
            base=pathlib.Path(d);data=b"synthetic"*125001;p=base/("a"*32);p.write_bytes(data)
            self.assertEqual(cache_entry(base),{"entry_name":p.name,"entry_sha256":hashlib.sha256(data).hexdigest(),"entry_bytes":len(data)})
            (base/("b"*32)).write_bytes(data)
            with self.assertRaises(TrialError):cache_entry(base)
            self.assertEqual(cache_entry(base,p.name)['entry_sha256'],hashlib.sha256(data).hexdigest())
            with self.assertRaises(TrialError):cache_entry(base,'c'*32)

    def test_exact_catalog_change_only(self):
        self.assertEqual(beta_catalog(b'a\nkotlin = "2.5.0"\nb'),b'a\nkotlin = "2.5.20-Beta1"\nb')
        for bad in (b'kotlin = "2.4.0"',(STABLE+STABLE).encode()):
            with self.assertRaises(TrialError):beta_catalog(bad)
    def test_report_requires_executed_unique_task_and_preserves_fallback(self):
        sample="Task ':composeApp:compileAndroidMain' finished in 12.345 s\nCompile iteration:\n    A.kt\n    B.kt\n"
        self.assertEqual(report_metrics(sample),{'task_ms':12345,'iterations':1,'sources':2,'fallback':False})
        self.assertTrue(report_metrics(sample+'REBUILD_REASON: anything')['fallback'])
        with self.assertRaises(TrialError):report_metrics(sample+sample)
    def test_blob_identity(self):
        v=b'example';sha=hashlib.sha1(b'blob 7\0example').hexdigest()
        self.assertEqual(verify(v,sha),v)
        with self.assertRaises(TrialError):verify(b'other',sha)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);mode=p.add_mutually_exclusive_group(required=True)
    mode.add_argument('--run',action='store_true');mode.add_argument('--self-test',action='store_true');a=p.parse_args()
    if a.self_test:unittest.main(argv=[__file__])
    else:
        try:qualify(pathlib.Path(__file__).resolve().parents[2])
        except (TrialError,OSError,subprocess.SubprocessError,ValueError) as e:p.exit(1,'Upstream IR qualification failed: '+(str(e) if isinstance(e,TrialError) else 'command failed')+'\n')
