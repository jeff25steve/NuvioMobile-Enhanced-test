#!/usr/bin/env python3
import hashlib
import importlib.util
import io
from pathlib import Path
import tarfile
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('dag', Path(__file__).with_name('qualify-full-compiler-dag.py'))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)


class FullDagTests(unittest.TestCase):
    @staticmethod
    def sha(data): return hashlib.sha256(data).hexdigest()

    def archive(self, path, entries):
        with tarfile.open(path, 'w:gz') as archive:
            for name, value in entries:
                info = tarfile.TarInfo(name)
                if value is None:
                    info.type = tarfile.DIRTYPE
                    archive.addfile(info)
                else:
                    info.size = len(value)
                    archive.addfile(info, io.BytesIO(value))

    def test_exact_archive_inventory_and_unknown_roots(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)/'entry'; app={'com/App.class':self.sha(b'classes')}; cache={'lookups.bin':self.sha(b'lookup')}
            valid=[('METADATA',b'origin'),('tree-destinationDirectory',None),
                   ('tree-destinationDirectory/com',None),('tree-destinationDirectory/com/App.class',b'classes'),
                   ('tree-taskBuildCacheableOutputDirectory',None),('tree-taskBuildCacheableOutputDirectory/lookups.bin',b'lookup')]
            self.archive(p,valid)
            self.assertEqual(m.audit_archive(p,app,cache)['app_files'],1)
            for entries in (valid+[('tree-other/secret',b'other')],valid+[('tree-destinationDirectory/com/App.class',b'classes')],
                            valid+[('tree-taskBuildCacheableOutputDirectory/../escape',b'bad')],
                            valid[:-1],valid[:-1]+[('tree-taskBuildCacheableOutputDirectory/lookups.bin',b'changed')]):
                self.archive(p,entries)
                with self.assertRaises(m.TrialError):m.audit_archive(p,app,cache)

    def test_exact_full_task_terminal_and_cache_key(self):
        app=m.APP; config=m.CONFIG; key='a'*32
        log=f"Build cache key for task '{app}' is {key}\nNUVIO_FULL_DAG_TASK={app}:SUCCESS:20:30\nNUVIO_FULL_DAG_TASK={config}:SUCCESS:10:19\n"
        self.assertEqual(m.task_evidence(log,'prime')['key'],key)
        self.assertEqual(m.task_evidence(log.replace(f'{app}:SUCCESS',f'{app}:FROM-CACHE'),'restore')['end_ms'],30)
        for bad in (log+log,log.replace(f'{app}:SUCCESS',f'{app}:UP-TO-DATE'),log.replace(':20:30',':30:20')):
            with self.assertRaises(m.TrialError):m.task_evidence(bad,'prime')
        clean='\n'.join(log.splitlines()[1:])
        self.assertEqual(m.task_evidence(clean,'clean')['key'],None)
        with self.assertRaises(m.TrialError):m.task_evidence(log,'clean')

    def test_gate_requires_exact_completed_host_and_baseline(self):
        job={'name':m.HOST_NAME,'run_id':2,'run_attempt':1,'head_sha':'a'*40,'status':'completed','conclusion':'success',
             'started_at':'2026-12-27T00:00:00Z','completed_at':'2026-12-27T00:05:00Z',
             'steps':[{'name':m.BASELINE_STEP,'status':'completed','conclusion':'success'}]}
        p={'total_count':1,'jobs':[job]}
        gate=m.admit_host(p,2,1,'a'*40)
        self.assertGreater(gate['host_end_ms'],gate['host_start_ms'])
        self.assertIsNone(m.admit_host({'total_count':1,'jobs':[dict(job,status='in_progress')]},2,1,'a'*40))
        for bad in (dict(job,run_attempt=2),dict(job,head_sha='b'*40),dict(job,conclusion='failure'),dict(job,steps=[])):
            with self.assertRaises(m.TrialError):m.admit_host({'total_count':1,'jobs':[bad]},2,1,'a'*40)
        with self.assertRaises(m.TrialError):m.admit_host({'total_count':2,'jobs':[job,job]},2,1,'a'*40)

    def test_oracle_overlap_is_bounded_and_not_full_build_claim(self):
        result=m.overlap({'start_ms':100,'end_ms':300},{'host_start_ms':50,'host_end_ms':250})
        self.assertEqual(result,{'compiler_ms':200,'overlap_ms':150,'post_host_ms':50})
        self.assertEqual(m.overlap({'start_ms':100,'end_ms':300},{'host_start_ms':400,'host_end_ms':500})['overlap_ms'],0)

    def test_workflow_native_consumer_dependency_and_post_gate_upload(self):
        root=Path(__file__).resolve().parents[2]
        text=(root/'.github/workflows/qualify-full-compiler-dag.yml').read_text()
        prime=text.split('\n  producer:',1)[1].split('\n  consumer:',1)[0]
        self.assertNotIn('needs:',prime.split('steps:',1)[0])
        self.assertLess(prime.index('id: prime'),prime.index('id: gate'))
        self.assertLess(prime.index('id: gate'),prime.index('actions/upload-artifact@v7'))
        self.assertIn("steps.gate.outputs.host_verified == 'true'",prime)
        self.assertIn('needs: [host-tests, producer]',text.split('\n  consumer:',1)[1])
        self.assertNotIn('secrets: inherit',text)
        self.assertNotIn('actions/cache/save',text)
        self.assertNotIn('assembleFull',text)


if __name__=='__main__':unittest.main()
