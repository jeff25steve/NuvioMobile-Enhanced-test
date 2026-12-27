#!/usr/bin/env python3
"""Actual minified source-module qualification against pinned original APK oracle."""
import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time
import zipfile

ORACLE_COMMIT='200d1714261c2708c03229a88c8e386f341c9af6'
ORACLE_PATH='scripts/ci/qualify-material-icon-subset.py'
ORACLE_BLOB='c7449c76cac9bedbedf0ce8462e936151beb74fb'
BRANCH='refs/heads/dot/ci-material-icon-production-qualification'
# The Android dependency is a three-node metadata chain, not two nodes.
# JetBrains 1.7.3 releaseRuntimeElements requires the AndroidX 1.7.6
# root module whose runtime variant is available-at its exact 1.7.6 Android AAR.
EXTENDED={'org.jetbrains.compose.material:material-icons-extended:1.7.3',
          'androidx.compose.material:material-icons-extended:1.7.6',
          'androidx.compose.material:material-icons-extended-android:1.7.6'}
GATES=('consumer_classes_exact','consumer_metadata_exact','native_exact','manifest_signer_exact','noncode_exact','dex_exact','icon_references_exact','external_graph_exact','module_reused','baseline_profile_exact')
class TrialError(RuntimeError):pass

def all_gates(flags):return all(flags.get(k) is True for k in GATES)
def with_mode(command,enabled):
    if any(arg.startswith('-Pnuvio.icon.subset=') for arg in command):raise TrialError('Unexpected duplicate icon mode')
    return [*command,'-Pnuvio.icon.subset='+('on' if enabled else 'off')]

def graph_exact(original,candidate):
    return EXTENDED<=original and candidate==original-EXTENDED

def read_oracle(root,temporary):
    data=subprocess.check_output(['git','show',ORACLE_COMMIT+':'+ORACLE_PATH],cwd=root)
    sha=hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()
    if sha!=ORACLE_BLOB or len(data)>128*1024:raise TrialError('Pinned prior APK oracle identity changed')
    p=temporary/'oracle.py';p.write_bytes(data)
    spec=importlib.util.spec_from_file_location('nuvio_icon_apk_oracle',p)
    oracle=importlib.util.module_from_spec(spec);spec.loader.exec_module(oracle)
    return oracle

def flags(distribution,enabled):
    return with_mode(['-Pnuvio.android.distribution='+distribution,'-Pnuvio.ios.distribution=appstore',
        '--max-workers=2','--console=plain','--no-build-cache','--configuration-cache','--configure-on-demand',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Dorg.gradle.vfs.watch=false','-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'],enabled)

def invoke(root,cmd,label,env=None,required=True,log_path=None,timeout=1400):
    start=time.monotonic()
    with tempfile.TemporaryFile() as out:
        r=subprocess.run(cmd,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,timeout=timeout,check=False)
        if out.tell()>64*1024**2:raise TrialError('Qualification diagnostics exceed bound')
        out.seek(0);log=out.read()
    text=log.decode(errors='replace')
    print(json.dumps({'stage':label,'gradle_exit':r.returncode,'wall_ms':round((time.monotonic()-start)*1000),
        'failure_kind':[m for m in ('Unresolved reference','Duplicate class','Could not resolve','OutOfMemoryError','EXPECT_ACTUAL_IR_MISMATCH','Missing class','Configuration cache problems','Android app project missing','Expected resolvable benchmark runtime graph','Unresolved benchmark dependency graph','Could not find method','Could not get unknown property','Task with path','not found in','A problem occurred','Execution failed for task','Could not compile initialization script') if m in text]},sort_keys=True),flush=True)
    if log_path is not None:log_path.write_bytes(log)
    if required and r.returncode:raise TrialError('Actual qualification task failed: '+label)

def external_graph(root,distribution,enabled,tmp):
    output=tmp/('candidate-graph.json' if enabled else 'original-graph.json')
    env=dict(os.environ,NUVIO_ICON_GRAPH_DISTRIBUTION=distribution,NUVIO_ICON_GRAPH_OUTPUT=str(output))
    cmd=['./gradlew',':androidApp:nuvioQualifyIconRuntimeGraph','--init-script','scripts/gradle/qualify-icon-production-graph.init.gradle',*flags(distribution,enabled)]
    cmd.remove('--configuration-cache');cmd.append('--no-configuration-cache')
    invoke(root,cmd,'actual_external_graph_'+('candidate' if enabled else 'original'),env=env,timeout=420)
    data=json.loads(output.read_text())
    if not isinstance(data,list) or not 1<=len(data)<=2000 or len(set(data))!=len(data) or any(not re.fullmatch(r'[^:]+:[^:]+:[^:]+',v) or len(v)>300 for v in data):
        raise TrialError('Unexpected resolved external graph')
    return set(data)

def class_fingerprint(path):
    if not path.is_dir() or path.is_symlink():raise TrialError('Missing stable icon module output')
    items={}
    for p in sorted(path.rglob('*')):
        if p.is_symlink():raise TrialError('Unexpected module output link')
        if p.is_file():
            if len(items)>1024 or p.stat().st_size>8*1024**2:raise TrialError('Module output exceeds bound')
            with p.open('rb') as binary:items[p.relative_to(path).as_posix()]=hashlib.file_digest(binary,'sha256').hexdigest()
    if sum(k.endswith('.class') for k in items)!=144:raise TrialError('Expected exactly 144 selected icon classes')
    return items

def profile_identity(apk):
    # The pinned #619 oracle excluded these two entries. Compare exact profile
    # bytes and compression before the next build overwrites the APK.
    if not apk.is_file() or apk.is_symlink():raise TrialError('Missing exact benchmark APK for profile comparison')
    names=('assets/dexopt/baseline.prof','assets/dexopt/baseline.profm')
    with zipfile.ZipFile(apk) as archive:
        entries=archive.infolist()
        if len({i.filename for i in entries})!=len(entries):raise TrialError('Duplicate APK entries')
        present={i.filename:i for i in entries if i.filename in names}
        if names[0] not in present:raise TrialError('Required baseline profile missing')
        result={}
        for name,info in present.items():
            if not 0<info.file_size<1572864:raise TrialError('Empty or oversized baseline profile payload')
            with archive.open(info) as binary:
                result[name]=(hashlib.file_digest(binary,'sha256').hexdigest(),info.file_size,info.compress_type)
        return result

def benchmark_profile(root,distribution):
    apks=list((root/f'androidApp/build/outputs/apk/{distribution}/benchmarkRelease').glob('*.apk'))
    if len(apks)!=1:raise TrialError('Expected exactly one minified benchmark APK for profile proof')
    return profile_identity(apks[0])

def profile_reuse(text):
    tasks=(':materialIconsSubset:extractSelectedMaterialIcons',':materialIconsSubset:compileAndroidMain')
    return all([x.strip() for x in re.findall(re.escape(t)+r'</td>\s*<td class="numeric">[^<]+</td>\s*<td>([^<]*)</td>',text)]==['UP-TO-DATE'] for t in tasks)

def fresh_host(root,distribution,tmp):
    log=tmp/'host.log'
    invoke(root,['./gradlew',':composeApp:testAndroidHostTest',*flags(distribution,True),
        '--init-script','scripts/gradle/host-test-outcome.init.gradle','--stacktrace','--profile'],
        'actual_candidate_fresh_host',required=False,log_path=log)
    check=subprocess.run(['python3','scripts/tests/check-host-test-baseline.py',
        'composeApp/build/test-results/testAndroidHostTest',str(log)],cwd=root,capture_output=True,text=True)
    for line in check.stdout.splitlines():
        if re.fullmatch(r'(?:Host tests discovered|Known baseline failures still present|Previously failing tests recovered): [0-9]+',line):print(line,flush=True)
    print(json.dumps({'stage':'actual_candidate_fresh_host_baseline','passed':check.returncode==0},sort_keys=True),flush=True)
    if check.returncode:raise TrialError('Candidate fresh host baseline gate failed')

def verify_checkout(root,expected_sha):
    if not re.fullmatch(r'[0-9a-f]{40}',expected_sha or ''):
        raise TrialError('Missing expected exact push commit')
    actual=subprocess.check_output(['git','rev-parse','HEAD'],cwd=root,text=True).strip()
    if actual!=expected_sha:raise TrialError('Qualification checkout does not match push SHA')
    if subprocess.check_output(['git','status','--porcelain','--untracked-files=no'],cwd=root):
        raise TrialError('Tracked qualification checkout unexpectedly changed')

def execute(root,distribution):
    props=root/'local.properties'
    if (os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push'
        or os.environ.get('GITHUB_REF')!=BRANCH or props.exists() or props.is_symlink()):
        raise TrialError('Expected isolated synthetic qualification branch')
    verify_checkout(root,os.environ.get('GITHUB_SHA'))
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        with tempfile.TemporaryDirectory() as d:
            tmp=Path(d);oracle=read_oracle(root,tmp)
            candidate_graph=external_graph(root,distribution,True,tmp)
            original_graph=external_graph(root,distribution,False,tmp)
            exact_graph=graph_exact(original_graph,candidate_graph)
            print(json.dumps({'stage':'resolved_graph_identity','original_modules':len(original_graph),'candidate_modules':len(candidate_graph),
                'external_graph_exact':exact_graph,'unexpected_removed_count':len(original_graph-candidate_graph-EXTENDED),
                'expected_removed_coordinates':sorted((original_graph-candidate_graph)&EXTENDED),
                'expected_missing_count':len(EXTENDED-(original_graph-candidate_graph)),
                'unexpected_added_count':len(candidate_graph-original_graph)},sort_keys=True),flush=True)
            if not exact_graph:raise TrialError('External dependency graph changed beyond selected Extended module')
            # Prime only public pinned stable source module; do not prime application.
            invoke(root,['./gradlew',':materialIconsSubset:compileAndroidMain',*flags(distribution,True)],'stable_icon_module_prime',timeout=420)
            module=root/'materialIconsSubset/build/classes/kotlin/android/main'
            prime=class_fingerprint(module)
            original_command=oracle.timed_build_command
            mode=True
            def command(distribution='playstore',transformed=False):
                return with_mode(original_command(distribution,transformed),mode)
            oracle.timed_build_command=command
            key=oracle.debug_key()
            profiles=root/'build/reports/profile';before=set(profiles.glob('profile-*.html'))
            candidate,c1,n1,f1,p1,d1,m1=oracle.run_trial(root,'source-module-candidate-first',oracle.BASE_VERSION,key,distribution)
            candidate_profile=benchmark_profile(root,distribution)
            new=set(profiles.glob('profile-*.html'))-before
            if len(new)!=1:raise TrialError('Expected exact candidate profile')
            module_reused=profile_reuse(new.pop().read_text()) and class_fingerprint(module)==prime
            print(json.dumps({'stage':'actual_module_reuse_before_host','module_reused':module_reused},sort_keys=True),flush=True)
            ref1=oracle.actual_references(root,c1,m1)
            if distribution=='playstore':fresh_host(root,distribution,tmp)
            mode=False
            baseline,c0,n0,f0,p0,d0,m0=oracle.run_trial(root,'original-extended-second',oracle.BASE_VERSION,key,distribution)
            baseline_profile=benchmark_profile(root,distribution)
            ref0=oracle.actual_references(root,c0,m0)
            result={'distribution':distribution,'consumer_classes_exact':{p:v for p,v in c0.items() if p.endswith('.class')}=={p:v for p,v in c1.items() if p.endswith('.class')},
                'consumer_metadata_exact':{p:v for p,v in c0.items() if p.endswith('.kotlin_module')}=={p:v for p,v in c1.items() if p.endswith('.kotlin_module')},
                'native_exact':n0==n1,'manifest_signer_exact':f0==f1,'noncode_exact':p0==p1,'dex_exact':d0==d1,'icon_references_exact':ref0==ref1,
                'external_graph_exact':exact_graph,'module_reused':module_reused,'baseline_profile_exact':candidate_profile==baseline_profile,'profile_entry_count':len(candidate_profile),'unexpected_payload_difference_categories':oracle.payload_difference_categories(p0,p1),
                'apk_delta_bytes':candidate['apk_bytes']-baseline['apk_bytes'],'dex_delta_bytes':candidate['dex_bytes']-baseline['dex_bytes'],
                'app_kotlin_delta_ms':candidate['kotlin_task_ms']-baseline['kotlin_task_ms'],'r8_delta_ms':candidate['r8_task_ms']-baseline['r8_task_ms'],
                'wall_delta_ms':candidate['build_wall_ms']-baseline['build_wall_ms'],'candidate_first':True,'order_confounded_timings':True}
            print(json.dumps({'stage':'exact_source_module_apk_oracle',**result},sort_keys=True),flush=True)
            if not all_gates(result):raise TrialError('Strict source-module APK or dependency invariant differed')
    finally:props.unlink(missing_ok=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--distribution',choices=('full','playstore'),required=True);a=p.parse_args()
    try:execute(Path(__file__).resolve().parents[2],a.distribution)
    except (RuntimeError,subprocess.SubprocessError,OSError,ValueError) as e:p.exit(1,'Source module APK qualification failed: '+(str(e) if isinstance(e,TrialError) else 'command failed')+'\n')
