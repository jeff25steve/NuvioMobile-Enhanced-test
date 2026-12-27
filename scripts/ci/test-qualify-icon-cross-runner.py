#!/usr/bin/env python3
import importlib.util
import pathlib
import tempfile
import unittest

spec=importlib.util.spec_from_file_location('cache', pathlib.Path(__file__).with_name('qualify-icon-cross-runner.py'))
cache=importlib.util.module_from_spec(spec);spec.loader.exec_module(cache)

class Tests(unittest.TestCase):
    def test_exact_two_task_keys(self):
        keys=['a'*32,'b'*32]
        log='\n'.join(f"Build cache key for task '{t}' is {k}\n> Task {t} FROM-CACHE" for t,k in zip(cache.TASKS,keys))
        self.assertEqual(cache.task_keys(log,True),dict(zip(cache.TASKS,keys)))
        for bad in (log.replace('FROM-CACHE','UP-TO-DATE',1),log+f"\nBuild cache key for task '{cache.TASKS[0]}' is {'c'*32}",log.replace(keys[1],keys[0])):
            with self.assertRaises(cache.TrialError):cache.task_keys(bad,True)
        self.assertEqual(cache.task_keys(log.replace(' FROM-CACHE',''),False),dict(zip(cache.TASKS,keys)))

    def test_exact_archive_identity_and_no_extra_files(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);names=['a'*32,'b'*32]
            for name in names:(root/name).write_bytes(b'a'*2000)
            entries=cache.entries(root,names,True)
            self.assertEqual(len(entries),2)
            (root/'extra').write_text('extra')
            with self.assertRaises(cache.TrialError):cache.entries(root,names,True)
            self.assertEqual(cache.entries(root,names,False),entries)
            with self.assertRaises(cache.TrialError):cache.entries(root,['../x',names[1]],False)

if __name__=='__main__':unittest.main()
