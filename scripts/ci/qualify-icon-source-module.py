#!/usr/bin/env python3
"""Actual cold Android Kotlin qualification of the stable selected icon source module."""
import argparse
import decimal
import hashlib
import json
import os
import pathlib
import re
import subprocess
import tempfile
import time
import unittest

class ProofError(RuntimeError):pass

def duration(profile,task):
    rows=re.findall(re.escape(task)+r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>',profile)
    if len(rows)!=1 or rows[0][1].strip():raise ProofError('Expected actual executed compiler/module task')
    m=re.fullmatch(r'(?:(\d+)h\s*)?(?:(\d+)m\s*)?([\d,]+(?:\.\d+)?)s',rows[0][0])
    if not m:raise ProofError('Invalid Gradle duration')
    return round((decimal.Decimal(int(m[1] or 0)*3600+int(m[2] or 0)*60)+decimal.Decimal(m[3].replace(',','')))*1000)

def classes(path):
    result={};total=0
    for p in path.rglob('*.class'):
        if p.is_symlink() or p.stat().st_size>16*1024**2:raise ProofError('Unexpected class output')
        total+=p.stat().st_size
        if len(result)>25000 or total>128*1024**2:raise ProofError('Class output inventory out of bounds')
        with p.open('rb') as binary:result[p.relative_to(path).as_posix()]=hashlib.file_digest(binary,'sha256').hexdigest()
    if not result:raise ProofError('Missing actual class output')
    return result,total

def failure_kind(log):
    markers=('Unresolved reference','Conflicting declarations','Duplicate class','Could not resolve','No matching variant','Configuration cache problems','Unknown Kotlin JVM target','Expected one pinned Material icon source archive','Upstream icon source archive digest changed','Selected icon source digest changed','OutOfMemoryError','EXPECT_ACTUAL_IR_MISMATCH','Could not find method','Cannot query','Cannot cast','Could not create task','Plugin [id:', 'Unexpected artifact')
    return [m for m in markers if m in log]

def compile(root,enabled):
    profiles=root/'build/reports/profile';before=set(profiles.glob('profile-*.html'))
    command=['./gradlew',':composeApp:clean',*([':materialIconsSubset:clean'] if enabled else []),':composeApp:compileAndroidMain','-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore','-Pnuvio.icon.subset='+('on' if enabled else 'off'),'--no-build-cache','--configuration-cache','--configure-on-demand','--max-workers=2','--console=plain','--profile','--stacktrace','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC','-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    start=time.monotonic()
    with tempfile.TemporaryFile() as log:
        r=subprocess.run(command,cwd=root,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=900)
        if log.tell()>64*1024**2:raise ProofError('Compiler diagnostic exceeds bound')
        log.seek(0);text=log.read().decode('utf-8',errors='replace')
        print(json.dumps({'stage':'actual_icon_module_compile','enabled':enabled,'gradle_exit':r.returncode,'failure_kind':failure_kind(text),'wall_ms':round((time.monotonic()-start)*1000)},sort_keys=True),flush=True)
        if r.returncode:raise ProofError('Actual icon module compiler qualification failed')
    new=set(profiles.glob('profile-*.html'))-before
    if len(new)!=1:raise ProofError('Missing exact new Gradle profile')
    profile=new.pop().read_text()
    c,b=classes(root/'composeApp/build/classes/kotlin/android/main')
    metrics={'stage':'actual_icon_module_cost','enabled':enabled,'consumer_classes':len(c),'consumer_class_bytes':b,'app_kotlin_ms':duration(profile,':composeApp:compileAndroidMain'),'wall_ms':round((time.monotonic()-start)*1000)}
    if enabled:
        module,mb=classes(root/'materialIconsSubset/build/classes/kotlin/android/main');sources=list((root/'materialIconsSubset/build/generated/nuvio/materialIcons').rglob('*.kt'))
        if len(sources)!=144:raise ProofError('Unexpected exact selected icon source inventory')
        metrics.update({'icon_source_files':len(sources),'icon_module_classes':len(module),'icon_module_class_bytes':mb,'icon_module_kotlin_ms':duration(profile,':materialIconsSubset:compileAndroidMain'),'icon_extract_ms':duration(profile,':materialIconsSubset:extractSelectedMaterialIcons')})
    print(json.dumps(metrics,sort_keys=True),flush=True)
    return c,metrics

def execute(root):
    props=root/'local.properties'
    if os.environ.get('GITHUB_ACTIONS')!='true' or props.exists() or props.is_symlink() or any(name in os.environ for name in ('NUVIO_LOCAL_PROPERTIES_BASE64','LOCAL_PROPERTIES_BASE64')):raise ProofError('Expected isolated synthetic hosted checkout')
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        candidate,mc=compile(root,True);base,mb=compile(root,False)
        exact=candidate==base
        print(json.dumps({'consumer_class_bytes_exact':exact,'consumer_class_count':len(base),'changed_class_count':sum(candidate.get(k)!=base.get(k) for k in set(candidate)|set(base)), 'app_kotlin_delta_ms':mc['app_kotlin_ms']-mb['app_kotlin_ms'],'combined_kotlin_and_extract_delta_ms':mc['app_kotlin_ms']+mc['icon_module_kotlin_ms']+mc['icon_extract_ms']-mb['app_kotlin_ms'],'wall_delta_ms':mc['wall_ms']-mb['wall_ms'],'candidate_first':True,'order_confounded_timings':True,'production_change':False},sort_keys=True),flush=True)
        if not exact:raise ProofError('Actual app consumer bytecode differs')
    finally:props.unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def test_exact_actual_task_duration(self):
        row='<td>:materialIconsSubset:compileAndroidMain</td><td class="numeric">22.430s</td><td></td>'
        self.assertEqual(duration(row,':materialIconsSubset:compileAndroidMain'),22430)
        with self.assertRaises(ProofError):duration(row.replace('<td></td>','<td>FROM-CACHE</td>'),':materialIconsSubset:compileAndroidMain')
    def test_source_reference_failure_classification(self):
        self.assertEqual(failure_kind('e: Unresolved reference: icon'),['Unresolved reference'])
if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);mode=parser.add_mutually_exclusive_group(required=True);mode.add_argument('--run',action='store_true');mode.add_argument('--self-test',action='store_true');args=parser.parse_args()
    if args.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2])
        except (ProofError,subprocess.SubprocessError,OSError) as exc:parser.exit(1,'Icon module qualification failed: '+(str(exc) if isinstance(exc,ProofError) else 'command failed')+'\n')
