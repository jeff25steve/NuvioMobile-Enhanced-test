#!/usr/bin/env python3
"""Read-only synthetic Store cold compile experiment; never publish raw logs or outputs."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time
import uuid

TASK=':composeApp:compileAndroidMain'
SOURCE=Path('composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/PublicDetails.kt')
BEFORE='652470e61e135f327929ff90c823442daa68f442f79d1659d0cb960cc89b3fd6'
AFTER='4c2e6c70bd2edf9b2ca147ab49f59370f633bf6cff4e9ef1c7135c8d5923b632'
OUTPUT=Path('composeApp/build/classes/kotlin/android/main')


def command(threads,marker):
    if threads not in (1,4):raise ValueError('Unexpected trial thread count')
    extra=' -XX:ErrorFile='+marker
    return ['./gradlew',':composeApp:clean',TASK,'-Pnuvio.android.distribution=playstore',
        '-Pnuvio.ios.distribution=appstore','--no-build-cache','--no-daemon','--no-configuration-cache',
        '--configure-on-demand','--init-script','scripts/gradle/qualify-kotlin-backend-threads.init.gradle',
        '--console=plain','--max-workers=2','-Dorg.gradle.vfs.watch=false','-Pkotlin.daemon.useFallbackStrategy=false',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'+extra,
        '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'+extra]


def interval(log,threads):
    if re.findall(r'(?m)^NUVIO_BACKEND_FLAG=(\d+)$',log)!=[str(threads)]:raise ValueError('Unexpected actual backend compiler flag')
    rows=re.findall(r'(?m)^NUVIO_BACKEND '+re.escape(TASK)+r' (\d+) (\d+) (\w+)$',log)
    if len(rows)!=1:raise ValueError('Missing unique Gradle task timing')
    start,end,status=rows[0]
    if status!='EXECUTED' or int(start)>=int(end):raise ValueError('Expected fresh executed compiler task')
    return int(end)-int(start)


def classes(root,min_classes=10000):
    if root.is_symlink() or not root.is_dir():raise ValueError('Missing exact class directory')
    files={}
    for p in root.rglob('*'):
        if p.is_symlink():raise ValueError('Unexpected output link')
        if not p.is_file():continue
        with p.open('rb') as f:files[str(p.relative_to(root))]=hashlib.file_digest(f,'sha256').hexdigest()
    if sum(p.endswith('.class') for p in files)<min_classes or sum(p.endswith('.kotlin_module') for p in files)!=1:
        raise ValueError('Incomplete real compiler class/metadata inventory')
    return files


def daemon_ids(marker):
    # Only inspect exact fresh trial marker and compiler process identity; never emit JVM arguments.
    found=set()
    for p in Path('/proc').glob('[0-9]*'):
        try:
            if (p/'comm').read_text().strip()!='java':continue
            args=(p/'cmdline').read_bytes().split(b'\0')
            if (b'org.jetbrains.kotlin.daemon.KotlinCompileDaemon' in args and
                ('-XX:ErrorFile='+marker).encode() in args and
                any(b'kotlin-compiler-embeddable-2.5.0.jar' in a for a in args)):
                found.add(p.name)
        except OSError:continue
    return found


def compile_arm(threads,label):
    marker=str(Path(os.environ['RUNNER_TEMP'])/('nuvio-backend-'+uuid.uuid4().hex+'.log'))
    env=dict(os.environ,NUVIO_RESEARCH_BACKEND_THREADS=str(threads))
    seen=set();start=time.monotonic()
    with tempfile.TemporaryFile() as out:
        with subprocess.Popen(command(threads,marker),env=env,stdout=out,stderr=subprocess.STDOUT) as proc:
            while proc.poll() is None:
                seen |= daemon_ids(marker)
                if time.monotonic()-start>1200:
                    proc.kill();raise ValueError('Bounded compiler trial timed out')
                time.sleep(2)
        if out.tell()>64*1024**2:raise ValueError('Compiler evidence exceeds bound')
        out.seek(0);log=out.read().decode(errors='replace')
    if proc.returncode:
        print(json.dumps({'stage':label,'gradle_exit':proc.returncode,'failure_markers':[x for x in ('Unresolved reference','OutOfMemoryError','Could not resolve','Compilation error','Backend Internal error','EXPECT_ACTUAL_IR_MISMATCH') if x in log]}),flush=True)
        raise ValueError('Actual compiler execution failed')
    if len(seen)!=1:raise ValueError('Expected one fresh Kotlin 2.5 compiler daemon')
    duration=interval(log,threads)
    inventory=classes(OUTPUT)
    print(json.dumps({'stage':label,'backend_threads':threads,'compile_task_ms':duration,'command_wall_ms':round((time.monotonic()-start)*1000),'fresh_daemon_count':len(seen),'output_files':len(inventory)},sort_keys=True),flush=True)
    return duration,inventory,next(iter(seen))


def main(first):
    if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push' or os.environ.get('GITHUB_REF')!='refs/heads/dot/ci-qualify-kotlin-backend-threads':raise ValueError('Expected exact isolated qualification push')
    if Path('local.properties').exists() or Path('local.properties').is_symlink():raise ValueError('Unexpected runtime config')
    before=(Path(os.environ['RUNNER_TEMP'])/'PublicDetails.before').read_bytes();after=SOURCE.read_bytes()
    if hashlib.sha256(before).hexdigest()!=BEFORE or hashlib.sha256(after).hexdigest()!=AFTER:raise ValueError('Actual source-edit identity differs')
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],check=True)
    try:
        SOURCE.write_bytes(before)
        _,pre,pre_pid=compile_arm(1,'pinned_preimage')
        SOURCE.write_bytes(after)
        results={}
        for threads in ((1,4) if first=='default' else (4,1)):
            results[threads]=compile_arm(threads,'cold_real_postimage')
        a,b=results[1],results[4]
        if len({pre_pid,a[2],b[2]})!=3:raise ValueError('Compiler daemon freshness differs')
        if a[1]!=b[1]:raise ValueError('Candidate class/metadata outputs differ')
        changed=sum(pre.get(p)!=a[1].get(p) for p in pre.keys()|a[1].keys() if p.endswith('.class'))
        if changed==0:raise ValueError('Source edit does not produce actual changed bytecode')
        print(json.dumps({'stage':'exact_postimage_oracle','first':first,'changed_classes':changed,'exact_class_metadata_files':len(a[1]),'default_ms':a[0],'candidate_ms':b[0],'candidate_over_default':b[0]/a[0],'saved_ms':a[0]-b[0]},sort_keys=True),flush=True)
    finally:
        SOURCE.write_bytes(after);Path('local.properties').unlink(missing_ok=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('first',choices=('default','candidate'))
    try:main(p.parse_args().first)
    except (ValueError,OSError,subprocess.SubprocessError) as e:p.exit(1,'Kotlin backend qualification failed: '+(str(e) if isinstance(e,ValueError) else 'command failed')+'\n')
