#!/usr/bin/env python3
"""Synthetic-only class structure oracle: no bytecode, constants or descriptors are emitted."""
import argparse
import collections
import json
import os
import pathlib
import re
import struct
import subprocess
import tempfile
import time
import unittest

RESOURCE_PREFIX='nuvio/composeapp/generated/resources/'
APP_PREFIX='com/nuvio/'

class StructureError(RuntimeError):pass
class Reader:
    def __init__(self,data):self.data=data;self.pos=0
    def take(self,n):
        if n<0 or self.pos+n>len(self.data):raise StructureError('Truncated class structure')
        result=self.data[self.pos:self.pos+n];self.pos+=n;return result
    def skip(self,n):self.take(n)
    def u1(self):return self.take(1)[0]
    def u2(self):return struct.unpack('>H',self.take(2))[0]
    def u4(self):return struct.unpack('>I',self.take(4))[0]
    def done(self):
        if self.pos!=len(self.data):raise StructureError('Unexpected trailing class structure')


def methods(data):
    r=Reader(data)
    if r.u4()!=0xcafebabe:raise StructureError('Invalid class magic')
    r.skip(4);count=r.u2();utf={};classes={};i=1
    while i<count:
        tag=r.u1()
        if tag==1:utf[i]=r.take(r.u2())
        elif tag in (3,4):r.skip(4)
        elif tag in (5,6):r.skip(8);i+=1
        elif tag==7:classes[i]=r.u2()
        elif tag in (8,16,19,20):r.skip(2)
        elif tag in (9,10,11,12,17,18):r.skip(4)
        elif tag==15:r.skip(3)
        else:raise StructureError('Unsupported constant-pool tag')
        i+=1
    def name(index):
        try:return utf[index].decode('ascii')
        except (KeyError,UnicodeError):return '<unreported>'
    r.skip(2);owner=name(classes.get(r.u2(),-1));r.skip(2);r.skip(2*r.u2())
    if not re.fullmatch(r'[A-Za-z0-9_/$.-]+',owner):owner='<unreported>'
    def attributes(reader,n):
        for _ in range(n):reader.skip(2);reader.skip(reader.u4())
    for _ in range(r.u2()):r.skip(6);attributes(r,r.u2())
    result=[]
    for _ in range(r.u2()):
        r.skip(2);member=name(r.u2());r.skip(2)
        if not re.fullmatch(r'[A-Za-z0-9_$<>.-]+',member):member='<unreported>'
        found=False
        for _ in range(r.u2()):
            attr=name(r.u2());length=r.u4()
            if attr!='Code':r.skip(length);continue
            if found:raise StructureError('Duplicate Code attribute')
            found=True;c=Reader(r.take(length));stack=c.u2();locals_=c.u2();size=c.u4()
            if not 0<size<65536:raise StructureError('Invalid JVM method code length')
            # Skip code bytes and all operands. Only structural sizes are kept.
            c.skip(size);handlers=c.u2();c.skip(8*handlers);attributes(c,c.u2());c.done()
            result.append({'owner':owner,'method':member,'code_bytes':size,'max_locals':locals_,'max_stack':stack,'handler_entries':handlers})
    attributes(r,r.u2());r.done();return owner,result


def summarize(base):
    if not base.is_dir() or base.is_symlink():raise StructureError('Missing actual compiler output')
    groups=collections.defaultdict(list);classes=collections.Counter();bytes_=0
    for p in sorted(base.rglob('*.class')):
        if p.is_symlink() or p.stat().st_size>64*1024**2:raise StructureError('Unexpected compiler input identity')
        bytes_+=p.stat().st_size
        if sum(classes.values())>=100000 or bytes_>2*1024**3:raise StructureError('Compiler inventory exceeds bounds')
        owner,items=methods(p.read_bytes())
        if owner.startswith(RESOURCE_PREFIX):kind='generated_resources'
        elif owner.startswith(APP_PREFIX):kind='app'
        else:kind='other'
        classes[kind]+=1;groups[kind].extend(items)
    if sum(classes.values())<1000:raise StructureError('Incomplete real compiler class inventory')
    out={}
    for kind,values in groups.items():
        values.sort(key=lambda x:x['code_bytes'],reverse=True)
        total=sum(v['code_bytes'] for v in values);top_count=max(1,(len(values)+99)//100)
        # Size and size*max_locals are structural prioritization proxies, not
        # measured R8 method costs. A separate actual paired experiment is required.
        summary={'classes':classes[kind],'methods':len(values),'code_bytes':total,
                 'top_1pct_code_bytes':sum(v['code_bytes'] for v in values[:top_count]),
                 'max_code_bytes':values[0]['code_bytes'] if values else 0,
                 'total_handler_entries':sum(v['handler_entries'] for v in values)}
        if kind in ('app','generated_resources'):
            summary['top_code']=values[:15]
            summary['top_size_locals_proxy']=sorted(values,key=lambda v:v['code_bytes']*max(1,v['max_locals']),reverse=True)[:15]
        out[kind]=summary
    return {'groups':out,'total_classes':sum(classes.values()),'total_classfile_bytes':bytes_,'proxy_not_r8_elapsed':True}


def execute(root):
    if os.environ.get('GITHUB_ACTIONS')!='true' or (root/'local.properties').exists() or (root/'local.properties').is_symlink():raise StructureError('Expected isolated synthetic hosted checkout')
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        cmd=['./gradlew',':composeApp:compileAndroidMain','-Pnuvio.android.distribution=playstore',
             '-Pnuvio.ios.distribution=appstore','--no-build-cache','--configuration-cache','--configure-on-demand',
             '--max-workers=2','--console=plain','--profile',
             '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
             '-Dorg.gradle.vfs.watch=false','-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
        start=time.monotonic()
        with tempfile.TemporaryFile() as log:
            run=subprocess.run(cmd,cwd=root,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=1400)
            if log.tell()>64*1024**2:raise StructureError('Compiler evidence exceeds bound')
            log.seek(0);text=log.read().decode('utf-8',errors='replace')
            print(json.dumps({'gradle_exit':run.returncode,'compiler_invocation_ms':round((time.monotonic()-start)*1000),
                              'ir_mismatch':'EXPECT_ACTUAL_IR_MISMATCH' in text,'oom':'OutOfMemoryError' in text},sort_keys=True),flush=True)
            if run.returncode:raise StructureError('Actual synthetic compiler execution failed')
        print(json.dumps(summarize(root/'composeApp/build/classes/kotlin/android/main'),sort_keys=True),flush=True)
    finally:(root/'local.properties').unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def test_real_java_fixture_structure_without_constants(self):
        with tempfile.TemporaryDirectory() as d:
            base=pathlib.Path(d);source=base/'Probe.java'
            source.write_text('public class Probe { static final long LONG=123456789012345L; static final double DOUBLE=1.234567890123; static String value(int x) { try { return x>0?"secret-fixture-not-emitted":"b"; } catch(Exception e) { return "c"; } } static Runnable lambda(){return () -> {}; } }')
            subprocess.run(['java','--module','jdk.compiler/com.sun.tools.javac.Main',str(source)],check=True,capture_output=True)
            data=(base/'Probe.class').read_bytes();owner,entries=methods(data)
            self.assertEqual(owner,'Probe');v=next(x for x in entries if x['method']=='value')
            self.assertGreater(v['code_bytes'],0);self.assertGreater(v['handler_entries'],0)
            self.assertNotIn('secret-fixture-not-emitted',json.dumps(entries))
            with self.assertRaises(StructureError):methods(data[:-1])
    def test_malformed_magic_rejected(self):
        with self.assertRaises(StructureError):methods(b'garbage')

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);mode=p.add_mutually_exclusive_group(required=True)
    mode.add_argument('--run',action='store_true');mode.add_argument('--self-test',action='store_true');a=p.parse_args()
    if a.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2])
        except (StructureError,OSError,subprocess.SubprocessError,ValueError) as e:p.exit(1,'Source structure qualification failed: '+(str(e) if isinstance(e,StructureError) else 'command failed')+'\n')
