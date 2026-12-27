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
            key='aa'*16; p = Path(tmp)/key; app={'com/App.class':self.sha(b'classes')}; cache={'lookups.bin':self.sha(b'lookup')}
            metadata=(f'#Generated origin information\n#Sun Dec 27 02:21:36 GMT 2026\nbuildCacheKey={key}\n'
                      'buildInvocationId=a7c3uq4scna4tenf5e5vcecmsy\ncreationTime=1798338096612\nexecutionTime=4\n'
                      'gradleVersion=9.9.4\nidentity=\\:composeApp\\:compileAndroidMain\n'
                      'type=org.gradle.api.internal.tasks.execution.TaskExecution\n').encode()
            valid=[('METADATA',metadata),('tree-destinationDirectory',None),
                   ('tree-destinationDirectory/com',None),('tree-destinationDirectory/com/App.class',b'classes'),
                   ('tree-taskBuildCacheableOutputDirectory',None),('tree-taskBuildCacheableOutputDirectory/lookups.bin',b'lookup')]
            self.archive(p,valid)
            self.assertEqual(m.audit_archive(p,app,cache,{'','com'},{''})['app_files'],1)
            # Gradle's TarBuildCacheEntryPacker URI-encodes the internal KGP
            # output property's JVM-mangled '$' as '%24'. The exact observed
            # Kotlin 2.5.0 property is admissible, never a generic suffix.
            root='tree-taskBuildCacheableOutputDirectory'
            encoded=root+'%24kotlin_gradle_plugin_common'
            self.assertEqual(self.sha(encoded.encode()),'a66a9646ea69484be7fa118812791b6fcdac2a1a05b5dd4db36ad31ea5eb2a12')
            actual=[(name.replace(root,encoded),data) for name,data in valid]
            self.archive(p,actual)
            self.assertEqual(m.audit_archive(p,app,cache,{'','com'},{''})['cache_files'],1)
            for other in (root+'$kotlin_gradle_plugin_common',root+'%24unknown',root+'%2524kotlin_gradle_plugin_common',root+'%24kotlin_gradle_plugin_common/../escape'):
                self.archive(p,[(name.replace(root,other),data) for name,data in valid])
                with self.assertRaises(m.TrialError):m.audit_archive(p,app,cache,{'','com'},{''})
            self.archive(p,actual+[(root,None)])
            with self.assertRaises(m.TrialError):m.audit_archive(p,app,cache,{'','com'},{''})
            for entries in (valid+[('tree-other/secret',b'other')],valid+[('tree-destinationDirectory/unexpected',None)],valid+[('tree-destinationDirectory/com/App.class',b'classes')],
                            valid+[('tree-taskBuildCacheableOutputDirectory/../escape',b'bad')],
                            valid[:-1],valid[:-1]+[('tree-taskBuildCacheableOutputDirectory/lookups.bin',b'changed')],
                            [('METADATA',metadata.replace(key.encode(),b'b'*32))]+valid[1:],
                            [('METADATA',metadata+b'unknown=synthetic-secret\n')]+valid[1:]):
                self.archive(p,entries)
                with self.assertRaises(m.TrialError):m.audit_archive(p,app,cache,{'','com'},{''})

    def test_long_pax_directory_matches_only_canonical_live_output_path(self):
        with tempfile.TemporaryDirectory() as d:
            key='aa'*16;path=Path(d)/key;long_name='a'*110
            meta=(f'#Generated origin information\n#Sun Dec 27 02:21:36 GMT 2026\nbuildCacheKey={key}\n'
                  'buildInvocationId=a7c3uq4scna4tenf5e5vcecmsy\ncreationTime=1798338096612\nexecutionTime=4\n'
                  'gradleVersion=9.9.4\nidentity=\\:composeApp\\:compileAndroidMain\n'
                  'type=org.gradle.api.internal.tasks.execution.TaskExecution\n').encode()
            self.archive(path,[('METADATA',meta),('tree-destinationDirectory',None),
                ('tree-destinationDirectory/'+long_name,None),('tree-destinationDirectory/'+long_name+'/App.class',b'app'),
                ('tree-taskBuildCacheableOutputDirectory',None)])
            result=m.audit_archive(path,{long_name+'/App.class':self.sha(b'app')},{},{'',long_name},{''})
            self.assertEqual(result['app_files'],1)
            with self.assertRaises(m.TrialError):
                m.audit_archive(path,{long_name+'/App.class':self.sha(b'app')},{},{''},{''})

    def test_local_gradle_transform_entries_are_not_export_candidates(self):
        with tempfile.TemporaryDirectory() as d:
            cache=Path(d)/'isolated-cache';cache.mkdir()
            app='aa'*16; transform='bb'*16
            (cache/app).write_bytes(b'app entry')
            (cache/'gc.properties').touch()
            (cache/'isolated-cache.lock').touch()
            log=f'Build cache key for CopyProbe: sample.txt is {transform}\nStored cache entry for CopyProbe: sample.txt with cache key {transform}\n'
            stored=m.local_transform_store_keys(log)
            self.assertEqual(stored,{transform})
            meta=(f'#Generated origin information\n#Sun Dec 27 02:38:16 GMT 2026\nbuildCacheKey={transform}\n'
                  'buildInvocationId=aubpz3etznawdnrr6cje2yhtpi\ncreationTime=1798339096475\nexecutionTime=28\n'
                  'gradleVersion=9.9.4\nidentity=83717ee7753281701e61fa2117a54b8a\n'
                  'type=org.gradle.api.internal.artifacts.transform.ImmutableTransformExecution\n').encode()
            self.archive(cache/transform,[('METADATA',meta),('tree-outputDirectory',None),('tree-outputDirectory/out.bin',b'transform payload')])
            self.assertEqual(m.cache_entry(cache,app,stored),cache/app)
            with self.assertRaises(m.TrialError):m.cache_entry(cache,app,set())
            self.archive(cache/transform,[('METADATA',meta.replace(b'org.gradle.api.internal.artifacts.transform.ImmutableTransformExecution',b'org.gradle.api.internal.tasks.execution.TaskExecution'))])
            with self.assertRaises(m.TrialError):m.cache_entry(cache,app,stored)
            # Unrecognized non-task origin is quarantined: it is not an
            # export candidate and must not block exact app archive selection.
            self.archive(cache/transform,[('METADATA',meta.replace(b'ImmutableTransformExecution',b'UnrecognizedOrigin'))])
            self.assertEqual(m.cache_entry(cache,app,stored),cache/app)
            self.archive(cache/transform,[('METADATA',meta)])
            (cache/'unknown-raw-name').write_bytes(b'unknown')
            with self.assertRaises(m.TrialError) as e:m.cache_entry(cache,app,stored)
            self.assertNotIn('unknown-raw-name',str(e.exception))
            self.assertEqual(m.local_transform_store_keys(log+f"Stored cache entry for task ':other' with cache key {transform}\n"),set())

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
