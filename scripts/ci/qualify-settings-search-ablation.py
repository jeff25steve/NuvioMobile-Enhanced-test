#!/usr/bin/env python3
"""Disposable, nonsemantic upper-bound screen of actual cold SettingsSearch compiler work."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile
import time

SOURCE = Path('composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/SettingsSearch.kt')
SOURCE_SHA = 'a27dd001ed6946d66730c76e4b4e28097e8ce7815d64b7c2167562db1a85cb23'
OUTPUT = Path('composeApp/build/classes/kotlin/android/main')
TASK = ':composeApp:compileAndroidMain'
PREFIX = 'com/nuvio/app/features/settings/'
BRANCH = 'refs/heads/dot/ci-qualify-settings-search-ablation'


def ablate(raw):
    if hashlib.sha256(raw).hexdigest() != SOURCE_SHA:
        raise ValueError('Pinned SettingsSearch source differs')
    signature = b'\n): List<SettingsSearchEntry> {\n'
    anchor = b'\n}\n\nprivate data class SettingsSearchEntryIdentity('
    declaration = raw.index(b'@Composable\ninternal fun settingsSearchEntries(')
    if raw.count(anchor) != 1:
        raise ValueError('Ablation end anchor is not unique')
    start = raw.index(signature, declaration) + len(signature)
    end = raw.index(anchor, start)
    body = raw[start:end]
    if not body.endswith(b'    return deduplicateSettingsSearchEntries(entries)'):
        raise ValueError('Unexpected original method body')
    replacement = bytearray()
    # Maintain every byte position and newline outside and inside the method.
    replacement.extend(10 if x == 10 else 32 for x in body)
    statement = b'    return emptyList()'
    if body.find(b'\n') < len(statement):
        raise ValueError('First body line cannot contain the probe statement')
    replacement[:len(statement)] = statement
    candidate = raw[:start] + replacement + raw[end:]
    if len(candidate) != len(raw) or any((a == 10) != (b == 10) for a,b in zip(raw,candidate)):
        raise ValueError('Probe moved source locations')
    return bytes(candidate),start,end


class Reader:
    def __init__(self,data): self.data=data;self.pos=0
    def take(self,n):
        if n<0 or self.pos+n>len(self.data):raise ValueError('Truncated classfile')
        start=self.pos;self.pos+=n;return self.data[start:self.pos]
    def u1(self):return self.take(1)[0]
    def u2(self):return struct.unpack('>H',self.take(2))[0]
    def u4(self):return struct.unpack('>I',self.take(4))[0]


def class_morphology(data):
    """Return SourceFile and method Code byte totals, never constant strings or payload."""
    r=Reader(data)
    if r.take(4)!=b'\xca\xfe\xba\xbe':raise ValueError('Invalid classfile')
    r.take(4);count=r.u2();utf={};i=1
    while i<count:
        tag=r.u1()
        if tag==1:utf[i]=r.take(r.u2()).decode('utf-8',errors='replace')
        elif tag in (3,4):r.take(4)
        elif tag in (5,6):r.take(8);i+=1
        elif tag in (7,8,16,19,20):r.take(2)
        elif tag in (9,10,11,12,17,18):r.take(4)
        elif tag==15:r.take(3)
        else:raise ValueError('Unknown constant pool tag')
        i+=1
    def attr():
        name=utf.get(r.u2());length=r.u4();return name,r.take(length)
    r.take(6);r.take(2*r.u2())
    for _ in range(r.u2()):
        r.take(6)
        for _ in range(r.u2()):attr()
    total=target=0
    for _ in range(r.u2()):
        r.take(2);method=utf.get(r.u2());r.take(2)
        for _ in range(r.u2()):
            name,payload=attr()
            if name=='Code':
                cr=Reader(payload);cr.take(4);n=cr.u4();cr.take(n)
                total+=n
                if method and method.startswith('settingsSearchEntries'):target+=n
    source=None
    for _ in range(r.u2()):
        name,payload=attr()
        if name=='SourceFile':
            if len(payload)!=2 or source is not None:raise ValueError('Invalid SourceFile attribute')
            source=utf.get(struct.unpack('>H',payload)[0])
    if r.pos!=len(data):raise ValueError('Trailing classfile data')
    return source,total,target


def inventory(root,min_classes=10000):
    if root.is_symlink() or not root.is_dir():raise ValueError('Missing actual class output')
    files={}
    for p in root.rglob('*'):
        if p.is_symlink():raise ValueError('Unexpected output link')
        if not p.is_file():continue
        rel=p.relative_to(root).as_posix();size=p.stat().st_size
        if size>16*1024**2:raise ValueError('Oversized compiler output')
        data=p.read_bytes();sha=hashlib.sha256(data).hexdigest()
        owned=False;code=target=0
        if rel.startswith(PREFIX) and rel.endswith('.class'):
            source,code,target=class_morphology(data);owned=source=='SettingsSearch.kt'
            if not owned:code=target=0
        files[rel]=(sha,size,owned,code,target)
    if sum(k.endswith('.class') for k in files)<min_classes or sum(k.endswith('.kotlin_module') for k in files)!=1:
        raise ValueError('Incomplete real compiler class/metadata inventory')
    return files


def compare(base,candidate):
    changed=0
    for path in base.keys()|candidate.keys():
        a,b=base.get(path),candidate.get(path)
        if a==b:continue
        if not path.startswith(PREFIX) or not path.endswith('.class') or any(row is not None and not row[2] for row in (a,b)):
            raise ValueError('Unexpected unrelated compiler output change')
        changed+=1
    if not changed:raise ValueError('Ablation did not alter owned compiler bytecode')
    def stats(x):
        rows=[v for v in x.values() if v[2]]
        return {'owned_classes':len(rows),'owned_class_bytes':sum(r[1] for r in rows),
                'owned_code_bytes':sum(r[3] for r in rows),'target_method_code_bytes':sum(r[4] for r in rows)}
    a,b=stats(base),stats(candidate)
    if not 0<b['target_method_code_bytes']<a['target_method_code_bytes']:
        raise ValueError('Target method code did not shrink')
    return {'changed_owned_files':changed,'unrelated_exact_files':sum(1 for v in base.values() if not v[2]),'original':a,'ablated':b}


def command():
    return ['./gradlew',':composeApp:clean',TASK,'-Pnuvio.android.distribution=playstore',
            '-Pnuvio.ios.distribution=appstore','--no-build-cache','--no-daemon','--no-configuration-cache',
            '--configure-on-demand','--init-script','scripts/gradle/qualify-settings-search-ablation.init.gradle',
            '--console=plain','--max-workers=2','-Dorg.gradle.vfs.watch=false','-Pkotlin.incremental=false',
            '-Pkotlin.compiler.execution.strategy=in-process','-Pkotlin.daemon.useFallbackStrategy=false',
            '-Dorg.gradle.jvmargs=-Xmx10g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']


def interval(log):
    ids=re.findall(r'(?m)^NUVIO_SETTINGS_PROCESS=(\d+) (\w+)$',log)
    rows=re.findall(r'(?m)^NUVIO_SETTINGS_TASK '+re.escape(TASK)+r' (\d+) (\d+) (\w+)$',log)
    if len(ids)!=1 or ids[0][1]!='IN_PROCESS' or len(rows)!=1:raise ValueError('Expected exactly one actual in-process compiler')
    start,end,status=rows[0]
    if status!='EXECUTED' or int(start)>=int(end):raise ValueError('Expected fresh executed compiler task')
    return int(end)-int(start),int(ids[0][0])


def compile_arm(label,source):
    SOURCE.write_bytes(source)
    start=time.monotonic()
    with tempfile.TemporaryFile() as out:
        proc=subprocess.run(command(),stdout=out,stderr=subprocess.STDOUT,timeout=1200)
        if out.tell()>64*1024**2:raise ValueError('Compiler evidence exceeds bound')
        out.seek(0);log=out.read().decode(errors='replace')
    if proc.returncode:
        print(json.dumps({'stage':label,'gradle_exit':proc.returncode,'failure_markers':[x for x in ('Unresolved reference','OutOfMemoryError','Could not resolve','Compilation error','Backend Internal error','EXPECT_ACTUAL_IR_MISMATCH') if x in log]}),flush=True)
        raise ValueError('Actual compiler execution failed')
    duration,pid=interval(log);files=inventory(OUTPUT)
    print(json.dumps({'stage':label,'compile_task_ms':duration,'command_wall_ms':round((time.monotonic()-start)*1000),'output_files':len(files)},sort_keys=True),flush=True)
    return duration,pid,files


def main(first):
    if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_EVENT_NAME')!='push' or os.environ.get('GITHUB_REF')!=BRANCH:
        raise ValueError('Expected exact isolated qualification push')
    if Path('local.properties').exists() or Path('local.properties').is_symlink():raise ValueError('Unexpected runtime config')
    original=SOURCE.read_bytes();ablated,start,end=ablate(original)
    print(json.dumps({'stage':'pinned_body_probe','original_method_body_bytes':end-start,'original_body_stringResource_calls':original[start:end].count(b'stringResource('),'research_only':True}),flush=True)
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],check=True)
    try:
        arms={'original':original,'ablated':ablated};results={}
        for label in (first,'ablated' if first=='original' else 'original'):
            results[label]=compile_arm(label,arms[label])
        a,b=results['original'],results['ablated']
        if a[1]==b[1]:raise ValueError('Single-use Gradle process reused')
        proof=compare(a[2],b[2]);proof.update({'stage':'cold_body_ablation_bound','first':first,'original_ms':a[0],'ablated_ms':b[0],'removed_body_ms':a[0]-b[0],'production_change':False,'runtime_equivalent':False,'r8_measured':False})
        print(json.dumps(proof,sort_keys=True),flush=True)
    finally:
        SOURCE.write_bytes(original)
        Path('local.properties').unlink(missing_ok=True)
        # Never leave a deliberately nonsemantic class tree available to
        # a later step even on this disposable read-only-cache runner.
        if OUTPUT.is_dir() and not OUTPUT.is_symlink():
            shutil.rmtree(OUTPUT)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('first',choices=('original','ablated'))
    try:main(p.parse_args().first)
    except (ValueError,OSError,subprocess.SubprocessError) as e:p.exit(1,'SettingsSearch ablation failed: '+(str(e) if isinstance(e,ValueError) else 'command failed')+'\n')
