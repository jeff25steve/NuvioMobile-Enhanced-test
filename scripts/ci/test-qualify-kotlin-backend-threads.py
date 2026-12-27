#!/usr/bin/env python3
import importlib.util
import pathlib
import tempfile
import unittest
spec=importlib.util.spec_from_file_location('q',pathlib.Path(__file__).with_name('qualify-kotlin-backend-threads.py'))
q=importlib.util.module_from_spec(spec);spec.loader.exec_module(q)

class Tests(unittest.TestCase):
    def test_exact_arm_configuration(self):
        a=q.command(1,'/tmp/marker')
        b=q.command(4,'/tmp/marker')
        self.assertEqual(a,b)
        self.assertIn('--no-build-cache',a)
        self.assertIn('--no-configuration-cache',a)
        self.assertIn('--max-workers=2',a)
        self.assertIn('-Pkotlin.daemon.useFallbackStrategy=false',a)
        with self.assertRaises(ValueError):q.command(0,'/tmp/marker')

    def test_exact_task_and_compiler_flag(self):
        log='NUVIO_BACKEND_FLAG=4\nNUVIO_BACKEND :composeApp:compileAndroidMain 100 900 EXECUTED\n'
        self.assertEqual(q.interval(log,4),800)
        for bad in (log.replace('4','1'),log.replace('EXECUTED','SKIPPED'),log+log,log.replace('900','99')):
            with self.assertRaises(ValueError):q.interval(bad,4)

    def test_comparison_requires_exact_class_and_metadata_inventory(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d)
            (root/'A.class').write_bytes(b'a')
            (root/'META-INF').mkdir();(root/'META-INF/app.kotlin_module').write_bytes(b'm')
            x=q.classes(root,min_classes=1)
            self.assertEqual(len(x),2)
            (root/'A.class').write_bytes(b'b');self.assertNotEqual(x,q.classes(root,min_classes=1))
            (root/'A.class').unlink();(root/'A.class').symlink_to(root/'META-INF/app.kotlin_module')
            with self.assertRaises(ValueError):q.classes(root,min_classes=1)

if __name__=='__main__':unittest.main()
