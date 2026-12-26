#!/usr/bin/env python3
"""Research only: isolate Full distribution from relocation-induced IR mismatch."""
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

def build(root,stage,incremental,clean=False):
    reports=root/'build/reports/kotlin-build'
    if reports.exists():
        if reports.is_symlink():raise TrialError('Unexpected report path')
        shutil.rmtree(reports)
    cmd=['./gradlew']+([':composeApp:clean'] if clean else [])+[TASK,
        '-Pnuvio.android.distribution=full','-Pnuvio.ios.distribution=appstore',
        '-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources='+str(incremental).lower(),
        '-Pkotlin.kmp.separateCompilation=false','--no-build-cache','--configuration-cache','--configure-on-demand',
        '--max-workers=2','--console=plain','--profile','--stacktrace',
        '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
        '-Dorg.gradle.vfs.watch=false','-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    start=time.monotonic()
    with tempfile.TemporaryFile() as log:
        result=subprocess.run(cmd,cwd=root,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=1400)
        elapsed=round((time.monotonic()-start)*1000)
        if log.tell()>64*1024**2:raise TrialError('Compiler evidence exceeds bound')
        log.seek(0);text=log.read().decode('utf-8',errors='replace')
        print(json.dumps({'stage':stage,'gradle_exit':result.returncode,'wall_ms':elapsed,
            'ir_mismatch':'EXPECT_ACTUAL_IR_MISMATCH' in text,'dependency_failure':'Could not resolve' in text,
            'compiler_backend_error':'Backend Internal error' in text,'oom':'OutOfMemoryError' in text,
            'unresolved_reference':'Unresolved reference' in text,'compiler_plugin_incompatible':'incompatible' in text.lower()},sort_keys=True),flush=True)
        if result.returncode:
            # Report only fixed diagnostic codes and public source coordinates,
            # not raw compiler messages, values or stack traces.
            ir_lines=[line for line in text.splitlines() if 'EXPECT_ACTUAL_IR_MISMATCH' in line]
            coords=sorted(set((m[0],int(m[1]),int(m[2])) for line in ir_lines
                for m in re.findall(r'(composeApp/src/(?:[A-Za-z0-9_]+/)*[A-Za-z0-9_.-]+\.kt):(\d+):(\d+)',line)))[:15]
            print(json.dumps({'stage':stage,'ir_diagnostic_lines':len(ir_lines),'public_source_coordinates':coords,
                'logger_qualifier_mentioned':any('Logger' in line or 'InAppLogger' in line for line in ir_lines)},sort_keys=True),flush=True)
            raise TrialError('Actual upstream trial compilation failed')
    roots=[p for p in reports.rglob('*.txt') if re.fullmatch(r'Nuvio-build-[0-9-]+\.txt',p.name)]
    if len(roots)!=1 or roots[0].is_symlink() or roots[0].stat().st_size>16*1024**2:raise TrialError('Missing unique bounded compiler report')
    metrics=report_metrics(roots[0].read_text());files=manifest(root)
    print(json.dumps({'stage':stage,'output_files':len(files),**metrics},sort_keys=True),flush=True)
    return files,metrics

def qualify(root):
    if os.environ.get('GITHUB_ACTIONS')!='true' or (root/'local.properties').exists() or (root/'local.properties').is_symlink():
        raise TrialError('Expected isolated synthetic hosted checkout')
    if subprocess.check_output(['git','status','--porcelain','--untracked-files=no'],cwd=root):raise TrialError('Tracked checkout not clean')
    catalog=root/'gradle/libs.versions.toml';original_catalog=catalog.read_bytes();candidate=beta_catalog(original_catalog)
    current={};before={}
    for path,(old,new) in FILES.items():
        file=root/path
        if file.is_symlink():raise TrialError('Unsafe source path')
        current[path]=verify(file.read_bytes(),new)
        if old is not None:before[path]=verify(subprocess.check_output(['git','show',PARENT+':'+path],cwd=root),old)
        elif subprocess.run(['git','cat-file','-e',PARENT+':'+path],cwd=root,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0:
            raise TrialError('Historical new file unexpectedly present')
    try:
        subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
        catalog.write_bytes(candidate)
        for path in FILES:
            if path in before:(root/path).write_bytes(before[path])
            else:(root/path).unlink()
        base,_=build(root,'beta_pre_edit',True)
        if PROBE in base:raise TrialError('Historical new class already present')
        for path,data in current.items():(root/path).write_bytes(data)
        edited,metrics=build(root,'beta_actual_multifile_edit',True)
        if metrics['fallback'] or not metrics['iterations'] or not metrics['sources']:
            raise TrialError('No verified incremental compilation after historical edit; do not spend another cold build')
        clean,oracle=build(root,'beta_clean_oracle',False,clean=True)
        if edited!=clean or PROBE not in clean or base==clean:raise TrialError('Edited output disagrees with independent same-version clean oracle')
        print(json.dumps({'exact_outputs':len(clean),'incremental_task_ms':metrics['task_ms'],'clean_task_ms':oracle['task_ms'],
              'incremental_sources':metrics['sources'],'beta_only':True,'production_change':False},sort_keys=True),flush=True)
    finally:
        catalog.write_bytes(original_catalog)
        for path,data in current.items():(root/path).write_bytes(data)
        (root/'local.properties').unlink(missing_ok=True)

class Tests(unittest.TestCase):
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
