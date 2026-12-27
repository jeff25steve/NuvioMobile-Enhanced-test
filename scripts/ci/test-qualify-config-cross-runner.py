#!/usr/bin/env python3
import importlib.util
import hashlib
import gzip
import tarfile
from contextlib import redirect_stdout
import io
import json
import shutil
import tempfile
import pathlib
import unittest

spec=importlib.util.spec_from_file_location('proof',pathlib.Path(__file__).with_name('qualify-config-cross-runner.py'))
proof=importlib.util.module_from_spec(spec);spec.loader.exec_module(proof)

class Tests(unittest.TestCase):
    def test_exact_consumer_cache_and_fresh_config(self):
        key='ab'*16
        log=f"Build cache key for task '{proof.APP}' is {key}\nNUVIO_CONFIG_RESEARCH_OUTCOME={proof.APP}:FROM-CACHE\nNUVIO_CONFIG_RESEARCH_OUTCOME={proof.CONFIG}:SUCCESS\n"
        self.assertEqual(proof.task_key(log,True),key)
        for bad in (log.replace('FROM-CACHE','SUCCESS'),log.replace(f'{proof.CONFIG}:SUCCESS',f'{proof.CONFIG}:FROM-CACHE'),log+f'NUVIO_CONFIG_RESEARCH_OUTCOME={proof.APP}:FROM-CACHE\n',log+f"Build cache key for task '{proof.APP}' is {'cd'*16}\n"):
            with self.assertRaises(proof.TrialError):proof.task_key(bad,True)
        self.assertEqual(proof.task_key(log.replace('FROM-CACHE','SUCCESS'),False),key)
    def test_clean_oracle_requires_actual_app_and_config_compilation(self):
        log=f'NUVIO_CONFIG_RESEARCH_OUTCOME={proof.APP}:SUCCESS\nNUVIO_CONFIG_RESEARCH_OUTCOME={proof.CONFIG}:SUCCESS\n'
        proof.verify_clean_outcomes(log)
        for bad in (log.replace(f'{proof.APP}:SUCCESS',f'{proof.APP}:FROM-CACHE'),log.replace(f'{proof.CONFIG}:SUCCESS',f'{proof.CONFIG}:UP-TO-DATE'),log+log,log+f"Build cache key for task '{proof.APP}' is {'ab'*16}\n"):
            with self.assertRaises(proof.TrialError):proof.verify_clean_outcomes(bad)
    def test_package_comparison_rejects_all_semantic_or_signing_differences(self):
        exact={'classes':{'a':'abc'},'config':{'b':'def'},'payload':{'classes.dex':['abc',8],'assets/dexopt/baseline.prof':['xyz',0]},'mapping':'sha','facts':{'signer':'sig','manifest_sha256':'m'}}
        self.assertTrue(proof.package_equal(exact,exact.copy()))
        for key in exact:
            self.assertFalse(proof.package_equal(exact,dict(exact,**{key:'changed'})))
        self.assertFalse(proof.package_equal(exact,{k:v for k,v in exact.items() if k!='mapping'}))
    def test_fresh_host_gate_reports_only_source_backed_new_failures(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d)
            script=root/'scripts/tests/check-host-test-baseline.py'
            script.parent.mkdir(parents=True)
            shutil.copyfile(pathlib.Path(__file__).resolve().parents[2]/'scripts/tests/check-host-test-baseline.py',script)
            (script.parent/'known-host-test-failures.txt').write_text('# test-count: 3\n# skip-count: 0\nKnownTest#known\n')
            source=root/'composeApp/src/androidHostTest/kotlin/StaticFailureTest.kt'
            source.parent.mkdir(parents=True)
            source.write_text('class StaticFailureTest { fun staticFailure() {} fun `descriptive case name`() {} }\n')
            results=root/'results';results.mkdir()
            (results/'TEST-synthetic.xml').write_text(
                '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="raw-secret-needle"/></testcase>'
                '<testcase classname="sample.StaticFailureTest" name="staticFailure"><failure message="raw-secret-needle"/></testcase>'
                '<testcase classname="sample.StaticFailureTest" name="descriptive case name"><failure message="raw-secret-needle"/></testcase>'
                '<testcase classname="sample.DynamicTest" name="raw-secret-needle"><failure message="raw-secret-needle"/></testcase></testsuite>')
            log=root/'host.log'
            log.write_text(f'> Task {proof.HOST} FAILED\nNUVIO_HOST_TASK_OUTCOME=FAILED\nThere were failing tests.\nBUILD FAILED\n')
            out=io.StringIO()
            with redirect_stdout(out):
                with self.assertRaises(proof.TrialError):
                    proof.verify_host_baseline(root,results,log,1)
            evidence=json.loads(out.getvalue().splitlines()[-1])
            self.assertFalse(evidence['passed'])
            self.assertEqual(evidence['new_failure_count'],3)
            self.assertEqual(evidence['source_backed_failures'],['StaticFailureTest#descriptive case name','StaticFailureTest#staticFailure'])
            self.assertEqual(len(evidence['unidentified_failure_sha256']),1)
            self.assertNotIn('raw-secret-needle',out.getvalue())
            self.assertNotIn('DynamicTest',out.getvalue())
            clean=(results/'TEST-synthetic.xml')
            clean.write_text('<testsuite><testcase classname="sample.KnownTest" name="known"><failure/></testcase>'
                '<testcase classname="sample.PassTest" name="ok"/><testcase classname="sample.PassTest" name="alsoOk"/></testsuite>')
            with redirect_stdout(io.StringIO()):
                proof.verify_host_baseline(root,results,log,1)
                # A nonzero Gradle exit must not be accepted unless it is the validated host-only failure.
                with self.assertRaises(proof.TrialError):
                    proof.verify_host_baseline(root,results,log,2)
                log.write_text('NUVIO_HOST_TASK_OUTCOME=FROM-CACHE\nBUILD SUCCESSFUL\n')
                with self.assertRaises(proof.TrialError):
                    proof.verify_host_baseline(root,results,log,0)
    def test_structural_archive_matches_actual_output_inventories(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);app=root/'app';cache=root/'cache';app.mkdir();cache.mkdir()
            (app/'classes').mkdir();(app/'classes/App.class').write_bytes(b'class')
            (cache/'state').write_bytes(b'cache')
            key='ab'*16
            metadata=(
                '#Generated origin information\n#Sun Dec 27 02:21:36 GMT 2026\n'
                f'buildCacheKey={key}\nbuildInvocationId=a7c3uq4scna4tenf5e5vcecmsy\n'
                'creationTime=1798338096612\nexecutionTime=4\n'
                'gradleVersion=9.9.4\nidentity=\\:composeApp\\:compileAndroidMain\n'
                'type=org.gradle.api.internal.tasks.execution.TaskExecution\n').encode()
            valid=[('METADATA',metadata),('tree-destinationDirectory',None),
                   ('tree-destinationDirectory/classes',None),('tree-destinationDirectory/classes/App.class',b'class'),
                   ('tree-taskBuildCacheableOutputDirectory',None),('tree-taskBuildCacheableOutputDirectory/state',b'cache')]
            archive=root/'entry'
            def write(entries):
                with tarfile.open(archive,'w:gz') as f:
                    for name,data in entries:
                        member=tarfile.TarInfo(name)
                        if data is None: member.type=tarfile.DIRTYPE;f.addfile(member)
                        else: member.size=len(data);f.addfile(member,io.BytesIO(data))
            expected={'classes/App.class':hashlib.sha256(b'class').hexdigest()}
            write(valid)
            result=proof.audit_compiler_archive(archive,key,app,cache,expected)
            self.assertEqual(result['app_files'],1)
            self.assertEqual(result['cache_files'],1)
            # The exact observed Gradle 9.9.4 encoded KGP 2.5.0 output root.
            cache_root='tree-taskBuildCacheableOutputDirectory'
            encoded=cache_root+'%24kotlin_gradle_plugin_common'
            actual=[(name.replace(cache_root,encoded),data) for name,data in valid]
            write(actual)
            self.assertEqual(proof.audit_compiler_archive(archive,key,app,cache,expected)['cache_files'],1)
            for other in (cache_root+'$kotlin_gradle_plugin_common',cache_root+'%24unknown',cache_root+'%2524kotlin_gradle_plugin_common'):
                write([(name.replace(cache_root,other),data) for name,data in valid])
                with self.assertRaises(proof.TrialError):
                    proof.audit_compiler_archive(archive,key,app,cache,expected)
            write(actual+[(cache_root,None)])
            with self.assertRaises(proof.TrialError):
                proof.audit_compiler_archive(archive,key,app,cache,expected)
            # Gradle emits a single trailing slash for long PAX directories.
            long_name='a'*110
            (app/long_name).mkdir()
            with tarfile.open(archive,'w:gz') as f:
                for name,data in actual+[('tree-destinationDirectory/'+long_name,None)]:
                    member=tarfile.TarInfo(name)
                    if data is None:
                        member.type=tarfile.DIRTYPE
                        if name.endswith(long_name):member.pax_headers={'path':name+'/'}
                        f.addfile(member)
                    else:
                        member.size=len(data);f.addfile(member,io.BytesIO(data))
            self.assertEqual(proof.audit_compiler_archive(archive,key,app,cache,expected)['app_files'],1)
            (app/long_name).rmdir()
            for malformed in (
                valid+[('tree-destinationDirectory/unexpected',None)],
                valid+[('tree-other/input',b'not allowed')],
                valid+[valid[3]],valid[:-1],
                valid[:-1]+[(valid[-1][0],b'changed')],
                valid+[(valid[-1][0]+'/../bad',b'path')],
                [(valid[0][0],metadata+b'unexpected=secret\n')]+valid[1:],
                [(valid[0][0],metadata.replace(key.encode(),b'c'*32))]+valid[1:],
                [(valid[0][0],metadata+b'identity=duplicate\n')]+valid[1:],
            ):
                write(malformed)
                with self.assertRaises(proof.TrialError):
                    proof.audit_compiler_archive(archive,key,app,cache,expected)
            write(valid)
            with self.assertRaises(proof.TrialError):
                proof.audit_compiler_archive(archive,key,app,cache,{'other':'hash'})
            with gzip.open(archive,'ab') as extra: extra.write(b'nonpadding')
            with self.assertRaises(proof.TrialError):
                proof.audit_compiler_archive(archive,key,app,cache,expected)
            write(valid)
            with tarfile.open(archive,'w:gz') as f:
                link=tarfile.TarInfo('tree-destinationDirectory/classes/App.class')
                link.type=tarfile.SYMTYPE;link.linkname='elsewhere';f.addfile(link)
            with self.assertRaises(proof.TrialError):
                proof.audit_compiler_archive(archive,key,app,cache,expected)
    def test_fingerprint_order_independent_and_sensitive(self):
        self.assertEqual(proof.fingerprint({'b':'2','a':'1'}),proof.fingerprint({'a':'1','b':'2'}))
        self.assertNotEqual(proof.fingerprint({'a':'1'}),proof.fingerprint({'a':'2'}))

if __name__=='__main__':unittest.main()
