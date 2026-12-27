#!/usr/bin/env python3
import hashlib
import importlib.util
from pathlib import Path
import struct
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('q', Path(__file__).with_name('qualify-settings-search-ablation.py'))
q = importlib.util.module_from_spec(spec)
spec.loader.exec_module(q)


def class_fixture(source, method='settingsSearchEntries', code=b'\xb1'):
    def utf(s):
        b=s.encode();return b'\x01'+struct.pack('>H',len(b))+b
    entries=[utf('C'),b'\x07\x00\x01',utf('java/lang/Object'),b'\x07\x00\x03',utf(method),utf('()V'),utf('Code'),utf('SourceFile'),utf(source)]
    body=struct.pack('>HHI',0,0,len(code))+code+struct.pack('>HH',0,0)
    return b'\xca\xfe\xba\xbe'+struct.pack('>HHH',0,61,len(entries)+1)+b''.join(entries)+struct.pack('>HHHHH',0x21,2,4,0,0)+struct.pack('>H',1)+struct.pack('>HHHHHI',0x0009,5,6,1,7,len(body))+body+struct.pack('>HHIH',1,8,2,9)


class Tests(unittest.TestCase):
    def test_exact_source_body_ablation_only(self):
        raw=q.SOURCE.read_bytes(); candidate,start,end=q.ablate(raw)
        self.assertEqual(len(raw),len(candidate))
        self.assertEqual(raw[:start],candidate[:start]);self.assertEqual(raw[end:],candidate[end:])
        self.assertEqual([i for i,b in enumerate(raw) if b==10],[i for i,b in enumerate(candidate) if b==10])
        self.assertEqual(candidate[start:end].strip(),b'return emptyList()')
        self.assertGreater(end-start,120000)
        with self.assertRaises(ValueError):q.ablate(raw+b'\n')

    def test_classfile_source_and_real_method_code(self):
        b=class_fixture('SettingsSearch.kt',code=b'\x00\xb1')
        self.assertEqual(q.class_morphology(b),('SettingsSearch.kt',2,2))
        self.assertEqual(q.class_morphology(class_fixture('Other.kt','other')),('Other.kt',1,0))
        with self.assertRaises(ValueError):q.class_morphology(b[:-1])
        with self.assertRaises(ValueError):q.class_morphology(b'bad')

    def test_output_scope_is_fail_closed(self):
        base={'com/nuvio/app/features/settings/SettingsSearchKt.class':('a',100,True,80,40),
              'com/nuvio/app/features/settings/OtherKt.class':('b',50,False,20,0),
              'META-INF/app.kotlin_module':('c',10,False,0,0)}
        candidate=dict(base);candidate[next(iter(base))]=('d',40,True,20,5)
        self.assertEqual(q.compare(base,candidate)['unrelated_exact_files'],2)
        for path,value in [('META-INF/app.kotlin_module',('x',10,False,0,0)),('com/nuvio/app/features/settings/OtherKt.class',('x',50,False,20,0)),('unrelated.class',('z',3,True,2,0))]:
            bad=dict(candidate);bad[path]=value
            with self.assertRaises(ValueError):q.compare(base,bad)
        with self.assertRaises(ValueError):q.compare(base,base)
        with tempfile.TemporaryDirectory() as d:
            r=Path(d); (r/'META-INF').mkdir();(r/'META-INF/app.kotlin_module').write_bytes(b'm');(r/'A.class').write_bytes(class_fixture('Other.kt'))
            self.assertEqual(len(q.inventory(r,min_classes=1)),2)
            (r/'A.class').unlink();(r/'A.class').symlink_to(r/'META-INF/app.kotlin_module')
            with self.assertRaises(ValueError):q.inventory(r,min_classes=1)

    def test_fresh_arm_fixed_command_and_unique_timing(self):
        command=q.command();self.assertIn('--no-daemon',command);self.assertIn('--no-build-cache',command);self.assertIn('--no-configuration-cache',command)
        self.assertIn('-Pkotlin.compiler.execution.strategy=in-process',command)
        log='NUVIO_SETTINGS_PROCESS=1234 IN_PROCESS\nNUVIO_SETTINGS_TASK :composeApp:compileAndroidMain 100 900 EXECUTED\n'
        self.assertEqual(q.interval(log),(800,1234))
        for bad in [log+log,log.replace('EXECUTED','SKIPPED'),log.replace('IN_PROCESS','DAEMON'),log.replace('900','99')]:
            with self.assertRaises(ValueError):q.interval(bad)

if __name__=='__main__':unittest.main()
