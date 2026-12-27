#!/usr/bin/env python3
"""Research only: transfer exact stable Kotlin task cache, run fresh host suite."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time

TASK = ':composeApp:compileAndroidMain'
BRANCH = 'refs/heads/dot/ci-qualify-exact-host-stage-transfer'
KEY_PATTERN = '[0-9a-f]{32,64}'
SHA_PATTERN = '[0-9a-f]{64}'

class TrialError(RuntimeError):
    pass

def compiler_observations(log):
    keys=sorted(set(re.findall(r"Build cache key for task ':composeApp:compileAndroidMain' is ("+KEY_PATTERN+r")\b",log)))
    outcomes=re.findall(r'(?m)^> Task :composeApp:compileAndroidMain(?: ([A-Z-]+))?$',log)
    terminal=re.findall(r'(?m)^NUVIO_QUALIFICATION_COMPILER_OUTCOME=([A-Z-]+)$',log)
    if max(len(keys),len(outcomes),len(terminal))>8:raise TrialError('Unbounded compiler task observations')
    return {'keys':keys,'progress':[x or 'EXECUTED' for x in outcomes],'terminal':terminal}

def compiler_key(log, restored):
    evidence=compiler_observations(log)
    if len(evidence['keys'])!=1:
        raise TrialError('Missing unique compiler cache key')
    expected='FROM-CACHE' if restored else 'SUCCESS'
    if evidence['terminal']!=[expected]:
        raise TrialError('Expected exactly one authoritative compiler terminal execution or cache restoration')
    return evidence['keys'][0]

def digest(path):
    with path.open('rb') as handle:
        return hashlib.file_digest(handle, 'sha256').hexdigest()

def verify_media3(root, path):
    """Confirm the public pinned AAR against the existing preparation script."""
    script=root/'tools/media3/prepare-patched-ui-for-app-build.sh'
    if script.is_symlink() or not script.is_file() or script.stat().st_size>64*1024:
        raise TrialError('Missing bounded Media3 provenance contract')
    text=script.read_text()
    expected_sha=re.findall(r'(?m)^EXPECTED_UI_SHA256="([0-9a-f]{64})"$',text)
    expected_blob=re.findall(r'(?m)^EXPECTED_UI_GIT_BLOB="([0-9a-f]{40})"$',text)
    if len(expected_sha)!=1 or len(expected_blob)!=1:
        raise TrialError('Ambiguous pinned Media3 provenance contract')
    if path.is_symlink() or not path.is_file() or not 0<path.stat().st_size<32*1024**2:
        raise TrialError('Missing bounded public Media3 AAR')
    data=path.read_bytes()
    sha=hashlib.sha256(data).hexdigest()
    blob=hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()
    if sha!=expected_sha[0] or blob!=expected_blob[0]:
        raise TrialError('Pinned Media3 AAR identity mismatch')
    return sha

def output_identity(root):
    directory = root / 'composeApp/build/classes/kotlin/android/main'
    if not directory.is_dir() or directory.is_symlink():
        raise TrialError('Missing compiler output directory')
    files = {}
    total = 0
    for path in sorted(directory.rglob('*')):
        if path.is_symlink():
            raise TrialError('Unexpected compiler output symlink')
        if path.is_file():
            total += path.stat().st_size
            if len(files) >= 100000 or total > 2 * 1024**3:
                raise TrialError('Compiler output inventory exceeds bounds')
            files[path.relative_to(directory).as_posix()] = digest(path)
    if sum(k.endswith('.class') for k in files) < 1000:
        raise TrialError('Missing complete compiler output inventory')
    return {'output_sha256': hashlib.sha256(json.dumps(files, sort_keys=True, separators=(',', ':')).encode()).hexdigest(),
            'output_files': len(files)}

def entry(directory, name, strict):
    if not re.fullmatch(KEY_PATTERN, name) or not directory.is_dir() or directory.is_symlink():
        raise TrialError('Invalid dedicated compiler cache location or key')
    path = directory / name
    if not path.is_file() or path.is_symlink() or not 1000000 < path.stat().st_size < 150 * 1024**2:
        raise TrialError('Missing bounded exact compiler task entry')
    if strict and list(directory.iterdir()) != [path]:
        raise TrialError('Unexpected files in exact transfer cache')
    return {'name': name, 'sha256': digest(path), 'bytes': path.stat().st_size}

def validate_identity(identity):
    if (set(identity) != {'name', 'sha256', 'bytes', 'output_sha256', 'output_files'}
        or not isinstance(identity['name'], str) or not re.fullmatch(KEY_PATTERN, identity['name'])
        or not isinstance(identity['sha256'], str) or not re.fullmatch(SHA_PATTERN, identity['sha256'])
        or not isinstance(identity['output_sha256'], str) or not re.fullmatch(SHA_PATTERN, identity['output_sha256'])
        or type(identity['bytes']) is not int or not 1000000 < identity['bytes'] < 150*1024**2
        or type(identity['output_files']) is not int or not 1000 <= identity['output_files'] < 100000):
        raise TrialError('Invalid exact transfer metadata')
    return identity

def build(root, cache, restore, log_path):
    command = ['./gradlew', ':composeApp:testAndroidHostTest' if restore else TASK,
        '-Pnuvio.android.distribution=playstore', '-Pnuvio.ios.distribution=appstore',
        '-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources=false', '-Pkotlin.kmp.separateCompilation=false',
        '--build-cache', '--configuration-cache', '--configure-on-demand', '--max-workers=2',
        '--console=plain', '--profile', '--stacktrace', '--info',
        '--init-script', 'scripts/gradle/qualify-host-stage-transfer.init.gradle',
        '--init-script', 'scripts/gradle/host-test-outcome.init.gradle',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Dorg.gradle.vfs.watch=false', '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    env = dict(os.environ, NUVIO_HOST_STAGE_CACHE=str(cache), NUVIO_HOST_STAGE_READ_ONLY=str(restore).lower())
    started = time.monotonic()
    with log_path.open('xb') as log:
        result = subprocess.run(command, cwd=root, env=env, stdout=log, stderr=subprocess.STDOUT, timeout=1800)
    if log_path.stat().st_size > 64*1024**2:
        raise TrialError('Qualification evidence exceeds bound')
    log = log_path.read_text(errors='replace')
    print(json.dumps({'stage':'host' if restore else 'compiler', 'gradle_exit':result.returncode,
        'wall_ms':round((time.monotonic()-started)*1000),
        'ir_mismatch':'EXPECT_ACTUAL_IR_MISMATCH' in log,
        'dependency_failure':'Could not resolve' in log,
        'oom':'OutOfMemoryError' in log}, sort_keys=True), flush=True)
    if not any(str(cache) in line for line in log.splitlines() if 'Using local directory build cache' in line):
        raise TrialError('Dedicated local cache location not observed')
    if not restore and result.returncode != 0:
        raise TrialError('Actual stable compiler stage failed')
    if restore and 'QUALIFICATION_HOST_STAGE_TIMEOUT_SECONDS=30' not in log:
        raise TrialError('Restore-only compiler guard not observed')
    print(json.dumps({'stage':'exact_host_compiler_observations','restored':restore,**compiler_observations(log)},sort_keys=True),flush=True)
    if restore:
        results=root/'composeApp/build/test-results/testAndroidHostTest'
        checker=subprocess.run(['python3','scripts/tests/check-host-test-baseline.py',str(results),str(log_path)],cwd=root,capture_output=True,text=True)
        for line in checker.stdout.splitlines():
            if re.fullmatch(r'(?:Host tests discovered|Known baseline failures still present|Previously failing tests recovered): [0-9]+',line):
                print(line,flush=True)
        print(json.dumps({'stage':'fresh_host_baseline_evidence','passed':checker.returncode==0},sort_keys=True),flush=True)
        if checker.returncode!=0:raise TrialError('Fresh host baseline or task-outcome gate failed')
    return compiler_key(log, restore)

def qualify(root, stage):
    if (os.environ.get('GITHUB_ACTIONS') != 'true' or os.environ.get('GITHUB_EVENT_NAME') != 'push'
        or os.environ.get('GITHUB_REF') != BRANCH or (root/'local.properties').exists()
        or (root/'local.properties').is_symlink()):
        raise TrialError('Expected isolated synthetic push branch with no pre-existing properties')
    if subprocess.check_output(['git','rev-parse','HEAD'], cwd=root).decode().strip() != os.environ.get('GITHUB_SHA'):
        raise TrialError('Unexpected checkout revision')
    if (root/'composeApp/build/classes/kotlin/android/main').exists():
        raise TrialError('Compiler outputs must not already exist')
    cache = Path(os.environ['RUNNER_TEMP'])/'nuvio-exact-host-stage-task-cache'
    export = Path(os.environ['RUNNER_TEMP'])/'nuvio-exact-host-stage-entry'
    if cache.exists() or cache.is_symlink():
        raise TrialError('Dedicated cache must start empty')
    cache.mkdir()
    expected = None
    if stage == 'host':
        expected = validate_identity(json.loads(os.environ['EXPECTED_TRANSFER']))
        if entry(export,expected['name'],True) != {k:expected[k] for k in ('name','sha256','bytes')}:
            raise TrialError('Restored exact entry differs from compiler-stage output')
        shutil.copyfile(export/expected['name'],cache/expected['name'])
        if entry(cache,expected['name'],True) != {k:expected[k] for k in ('name','sha256','bytes')}:
            raise TrialError('Local seeded entry identity differs')
    elif export.exists() or export.is_symlink():
        raise TrialError('Export directory unexpectedly exists')
    started=time.monotonic()
    try:
        subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
        with tempfile.TemporaryDirectory() as tmp:
            log_path=Path(tmp)/'gradle.log'
            key=build(root,cache,stage=='host',log_path)
            identity=validate_identity({**entry(cache,key,False),**output_identity(root)})
            if stage=='compiler':
                export.mkdir()
                shutil.copyfile(cache/key,export/key)
                if entry(export,key,True) != {k:identity[k] for k in ('name','sha256','bytes')}:
                    raise TrialError('Exact export identity differs')
                with open(os.environ['GITHUB_OUTPUT'],'a') as handle:
                    handle.write('identity='+json.dumps(identity,separators=(',',':'))+'\n')
            else:
                if identity!=expected:
                    raise TrialError('Restored compiler input key or output bytes differ')
            print(json.dumps({'phase':stage,'identity':identity,'host_baseline_passed':stage=='host',
                'elapsed_ms':round((time.monotonic()-started)*1000),'production_change':False},sort_keys=True),flush=True)
    finally:
        (root/'local.properties').unlink(missing_ok=True)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('stage',choices=['compiler','host','verify-media3'])
    parser.add_argument('--aar',type=Path)
    args=parser.parse_args()
    try:
        root=Path(__file__).resolve().parents[2]
        if args.stage=='verify-media3':
            if args.aar is None:raise TrialError('Expected exact public AAR path')
            print('Verified pinned public Media3 UI SHA-256: '+verify_media3(root,args.aar))
        else:
            qualify(root,args.stage)
    except (TrialError,OSError,subprocess.SubprocessError,ValueError) as e:
        parser.exit(1,'Exact host stage qualification failed: '+(str(e) if isinstance(e,TrialError) else 'command failed')+'\n')
