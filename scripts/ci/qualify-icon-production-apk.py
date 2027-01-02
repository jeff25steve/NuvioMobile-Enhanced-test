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
import stat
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
ICON_VERSION_MARKER='META-INF/androidx.compose.material_material-icons-extended.version'
ICON_VERSION_SHA='406b9efb67a070bc32c23c3ac6c886a8d25cfac10b1861ef92e4166708aa6ce1'
# Maven Central Kotlin compiler 2.4.21; downloaded public artifact matched published SHA-1.
# This identifies bytes only, not a task's ownership or an acceptable second daemon.
SECONDARY_COMPILER_NAME='kotlin-compiler-embeddable-2.4.21.jar'
SECONDARY_COMPILER_SIZE=58593291
SECONDARY_COMPILER_SHA256='ef19419c765e7ac8404465fa026ca8fc4dbb8a822de0fc79aa53c8dce29f1d02'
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

def digest_file(path):
    if not path.is_file() or path.is_symlink():raise TrialError('Missing exact expected file')
    with path.open('rb') as binary:return hashlib.file_digest(binary,'sha256').hexdigest()

def metadata_diagnostics(original,candidate):
    differences={n for n in set(original)|set(candidate) if original.get(n)!=candidate.get(n)}
    return {'original_marker_exact':original.get(ICON_VERSION_MARKER)==ICON_VERSION_SHA,
            'candidate_marker_exact':candidate.get(ICON_VERSION_MARKER)==ICON_VERSION_SHA,
            'other_meta_inf_difference_count':sum(n.startswith('META-INF/') and n!=ICON_VERSION_MARKER for n in differences)}

def consumer_fingerprint(path,min_classes=1000):
    if not path.is_dir() or path.is_symlink():raise TrialError('Missing actual app compiler output')
    items={};total=0
    for p in sorted(path.rglob('*')):
        if p.is_symlink():raise TrialError('Unexpected compiler output link')
        if not p.is_file():continue
        size=p.stat().st_size;total+=size
        if size>64*1024**2 or total>2*1024**3 or len(items)>=100000:raise TrialError('Compiler output exceeds bound')
        items[p.relative_to(path).as_posix()]=digest_file(p)
    if sum(k.endswith('.class') for k in items)<min_classes or sum(k.endswith('.kotlin_module') for k in items)!=1:
        raise TrialError('Missing exact consumer class/metadata inventory')
    return items

def screen_order(first):
    if first=='candidate':return (True,False)
    if first=='original':return (False,True)
    raise TrialError('Invalid compiler screen order')

def isolated_command(launcher,tasks,distribution,enabled,registry,marker):
    # Kotlin 2.5 daemon discovery chooses memorywise-compatible processes, not
    # arbitrary JVM argument equality. An ErrorFile marker alone cannot isolate
    # a compiler from an already running prime daemon. Pin the supported
    # daemon discovery directory in the actual Gradle VM, separately for every
    # prime/arm, and still demand the exact marker on the compiler VM.
    if not registry.is_absolute() or re.search(r'[\s,=]',str(registry)) or marker!=str(registry/'error.log'):
        raise TrialError('Unexpected isolated Kotlin daemon registry path')
    opts=flags(distribution,enabled);opts.remove('--configuration-cache')
    for i,arg in enumerate(opts):
        if arg.startswith('-Dorg.gradle.jvmargs='):
            opts[i]=arg+' -XX:ErrorFile='+marker+' -Dkotlin.daemon.options=runFilesPath='+str(registry)
        elif arg.startswith('-Pkotlin.daemon.jvmargs='):
            opts[i]=arg+' -XX:ErrorFile='+marker
    return [*launcher,*tasks,*opts,'--no-configuration-cache','--no-daemon','--profile','-Pkotlin.daemon.useFallbackStrategy=false']



def pinned_secondary_compiler(args,cache):
    # Diagnostic only: a filename substring is not compiler provenance. Require
    # one exact compiler classpath entry and the public pinned artifact bytes.
    # Never print a classpath, process ID, path or unknown artifact digest.
    classpaths=[args[i+1] for i,a in enumerate(args[:-1]) if a in (b'-cp',b'-classpath',b'--class-path')]
    if len(classpaths)!=1:return False
    jars=[Path(os.fsdecode(a)) for a in classpaths[0].split(os.pathsep.encode())
          if Path(os.fsdecode(a)).name.startswith('kotlin-compiler-embeddable-') and a.endswith(b'.jar')]
    if len(jars)!=1 or jars[0].name!=SECONDARY_COMPILER_NAME or not jars[0].is_absolute():return False
    path=jars[0]
    def identity(info):
        return (info.st_dev,info.st_ino,info.st_size,info.st_mtime_ns,info.st_ctime_ns)
    try:
        # Nonblocking and no final symlink: even malformed synthetic proc fixtures
        # must not turn sampling into a FIFO/file scan. Hash at most one fixed-size
        # artifact per stat identity; repeated 500ms samples reuse the verdict.
        with os.fdopen(os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK),'rb') as binary:
            before=os.fstat(binary.fileno())
            if not stat.S_ISREG(before.st_mode) or before.st_size!=SECONDARY_COMPILER_SIZE:return False
            key=identity(before)
            if key in cache:return cache[key]
            if len(cache)>=16:return False
            digest=hashlib.sha256();remaining=SECONDARY_COMPILER_SIZE
            while remaining:
                chunk=binary.read(min(remaining,1024*1024))
                if not chunk:return False
                digest.update(chunk);remaining-=len(chunk)
            if binary.read(1) or identity(os.fstat(binary.fileno()))!=key:return False
            exact=digest.hexdigest()==SECONDARY_COMPILER_SHA256
            cache[key]=exact
            return exact
    except (OSError,ValueError):return False

def daemon_observation(marker,registry,proc_root=Path('/proc'),secondary_digest_cache=None):
    # Only inspect exact synthetic registry, marker and compiler identities.
    # Never publish JVM argument strings, process identifiers or paths.
    if secondary_digest_cache is None:secondary_digest_cache={}
    found={k:set() for k in ('matching','marker_only','registry_only','other_compiler','wrong_version','pinned_secondary')}
    for process in proc_root.glob('[0-9]*'):
        try:
            if (process/'comm').read_text().strip()!='java':continue
            args=(process/'cmdline').read_bytes().split(b'\0')
            if b'org.jetbrains.kotlin.daemon.KotlinCompileDaemon' not in args:continue
            mark=('-XX:ErrorFile='+marker).encode() in args
            path=str(registry).encode()
            registered=any(a==b'--daemon-runFilesPath' and i+1<len(args) and args[i+1]==path for i,a in enumerate(args)) or b'--daemon-runFilesPath='+path in args
            version=any(b'kotlin-compiler-embeddable-2.5.0.jar' in a for a in args)
            if not version and not (mark or registered):continue
            _,stat=(process/'stat').read_text().rsplit(')',1)
            identity=(process.name,int(stat.split()[19])) # kernel start time, not reusable PID alone
            key=('wrong_version' if not version else 'matching' if mark and registered else
                 'marker_only' if mark else 'registry_only' if registered else 'other_compiler')
            found[key].add(identity)
            # Keep wrong_version unchanged. A verified secondary jar is still
            # disallowed until independent task/time/role attribution is proven.
            if key=='wrong_version' and mark and registered and pinned_secondary_compiler(args,secondary_digest_cache):
                found['pinned_secondary'].add(identity)
        except (OSError,ValueError,IndexError):continue
    return found


def assert_isolated(observed):
    if len(observed['matching'])!=1 or any(observed[k] for k in ('marker_only','registry_only','wrong_version')):
        raise TrialError('Expected exactly one fresh Kotlin 2.5 compiler daemon in exact isolated registry')
    return next(iter(observed['matching']))


def isolated_compile(root,tasks,distribution,enabled,label,timeout=1200,launcher=None):
    # Fresh private empty directory under the ephemeral runner. Never delete or
    # kill another process's registry. Single-use Gradle client exits before the
    # bounded natural daemon shutdown check; memory from a previous arm cannot
    # compete with the next one.
    launcher=launcher or ['./gradlew']
    with tempfile.TemporaryDirectory(prefix='nuvio-icon-daemon-',dir=os.environ['RUNNER_TEMP']) as d:
        registry=Path(d)/'registry';registry.mkdir(mode=0o700)
        marker=str(registry/'error.log')
        command=isolated_command(launcher,tasks,distribution,enabled,registry,marker)
        secondary_digest_cache={}
        empty=daemon_observation(marker,registry,secondary_digest_cache=secondary_digest_cache)
        if any(empty[k] for k in ('matching','marker_only','registry_only','wrong_version')):raise TrialError('Nonempty fresh compiler registry identity')
        seen={k:set() for k in empty};start=time.monotonic()
        with tempfile.TemporaryFile() as output:
            with subprocess.Popen(command,cwd=root,stdout=output,stderr=subprocess.STDOUT) as proc:
                while proc.poll() is None:
                    for key,identities in daemon_observation(marker,registry,secondary_digest_cache=secondary_digest_cache).items():seen[key].update(identities)
                    if time.monotonic()-start>timeout:
                        proc.kill();raise TrialError('Bounded compiler screen timed out')
                    time.sleep(.5)
            if output.tell()>64*1024**2:raise TrialError('Compiler screen diagnostics exceed bounds')
            output.seek(0);log=output.read().decode(errors='replace')
        wall=round((time.monotonic()-start)*1000)
        print(json.dumps({'stage':'icon_compiler_daemon_screen','label':label,'candidate':enabled,'gradle_exit':proc.returncode,
                          'daemon_counts':{k:len(v) for k,v in seen.items()},'command_wall_ms':wall,
                          'failure_markers':[m for m in ('Unresolved reference','OutOfMemoryError','Could not resolve','EXPECT_ACTUAL_IR_MISMATCH') if m in log]},sort_keys=True),flush=True)
        if proc.returncode:raise TrialError('Synthetic compiler screen failed')
        identity=assert_isolated(seen)
        deadline=time.monotonic()+60
        while time.monotonic()<deadline:
            alive=daemon_observation(marker,registry,secondary_digest_cache=secondary_digest_cache)
            if not any(alive[k] for k in ('matching','marker_only','registry_only','wrong_version')):break
            time.sleep(.5)
        else:raise TrialError('Prior isolated compiler did not exit after single-use Gradle client')
        return wall,identity


def compile_screen(root,distribution,first,oracle):
    module=root/'materialIconsSubset/build/classes/kotlin/android/main'
    _,prime_identity=isolated_compile(root,[':materialIconsSubset:compileAndroidMain'],distribution,True,'screen_stable_icon_prime',timeout=420)
    prime=class_fingerprint(module);profiles=root/'build/reports/profile';results={}
    for enabled in screen_order(first):
        prior=set(profiles.glob('profile-*.html'))
        wall,identity=isolated_compile(root,[':composeApp:clean',':composeApp:compileAndroidMain'],distribution,enabled,'screen_app')
        new=set(profiles.glob('profile-*.html'))-prior
        if len(new)!=1:raise TrialError('Expected unique compiler profile')
        profile=new.pop().read_text()
        duration=oracle.profile_task_ms(profile,':composeApp:compileAndroidMain')
        if enabled and (not profile_reuse(profile) or class_fingerprint(module)!=prime):raise TrialError('Expected stable selected module reuse')
        files=consumer_fingerprint(root/'composeApp/build/classes/kotlin/android/main')
        results[enabled]=(duration,files,identity)
        print(json.dumps({'stage':'icon_compiler_screen_arm','candidate':enabled,'distribution':distribution,
            'kotlin_task_ms':duration,'command_wall_ms':wall,'fresh_daemon_count':1,'output_files':len(files)},sort_keys=True),flush=True)
    orig,cand=results[False],results[True]
    if len({prime_identity,orig[2],cand[2]})!=3 or orig[1]!=cand[1]:raise TrialError('Independent fresh app compiler output differs')
    print(json.dumps({'stage':'icon_compiler_screen_exact','distribution':distribution,'first':first,
        'original_ms':orig[0],'candidate_ms':cand[0],'candidate_over_original':cand[0]/orig[0],
        'saved_ms':orig[0]-cand[0],'exact_output_files':len(orig[1]),'production_activation':False},sort_keys=True),flush=True)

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

def execute(root,distribution,screen_first=None):
    props=root/'local.properties'
    if (os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push'
        or os.environ.get('GITHUB_REF')!=BRANCH or props.exists() or props.is_symlink()):
        raise TrialError('Expected isolated synthetic qualification branch')
    verify_checkout(root,os.environ.get('GITHUB_SHA'))
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        with tempfile.TemporaryDirectory() as d:
            tmp=Path(d);oracle=read_oracle(root,tmp)
            if screen_first is not None:
                # The prior real paired run proved exact graph selection in both
                # distributions. Screen compiler benefit without configuring APK/NDK.
                compile_screen(root,distribution,screen_first,oracle);return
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
                **metadata_diagnostics(p0,p1),
                'apk_delta_bytes':candidate['apk_bytes']-baseline['apk_bytes'],'dex_delta_bytes':candidate['dex_bytes']-baseline['dex_bytes'],
                'app_kotlin_delta_ms':candidate['kotlin_task_ms']-baseline['kotlin_task_ms'],'r8_delta_ms':candidate['r8_task_ms']-baseline['r8_task_ms'],
                'wall_delta_ms':candidate['build_wall_ms']-baseline['build_wall_ms'],'candidate_first':True,'order_confounded_timings':True}
            print(json.dumps({'stage':'exact_source_module_apk_oracle',**result},sort_keys=True),flush=True)
            if not all_gates(result):raise TrialError('Strict source-module APK or dependency invariant differed')
    finally:props.unlink(missing_ok=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--distribution',choices=('full','playstore'),required=True);p.add_argument('--screen-first',choices=('original','candidate'));a=p.parse_args()
    try:execute(Path(__file__).resolve().parents[2],a.distribution,a.screen_first)
    except (RuntimeError,subprocess.SubprocessError,OSError,ValueError) as e:p.exit(1,'Source module APK qualification failed: '+(str(e) if isinstance(e,TrialError) else 'command failed')+'\n')
