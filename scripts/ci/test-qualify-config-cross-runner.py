#!/usr/bin/env python3
import importlib.util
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
            (script.parent/'known-host-test-failures.txt').write_text('# test-count: 3\nKnownTest#known\n')
            source=root/'composeApp/src/androidHostTest/kotlin/StaticFailureTest.kt'
            source.parent.mkdir(parents=True)
            source.write_text('class StaticFailureTest { fun staticFailure() {} fun `descriptive case name`() {} }\n')
            results=root/'results';results.mkdir()
            (results/'TEST-synthetic.xml').write_text(
                '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="raw-secret-needle"/></testcase>'
                '<testcase classname="sample.StaticFailureTest" name="staticFailure"><failure message="raw-secret-needle"/></testcase>'
                '<testcase classname="sample.StaticFailureTest" name="descriptive case name"><failure message="raw-secret-needle"/></testcase>'
                '<testcase classname="sample.DynamicTest" name="raw-secret-needle"><error message="raw-secret-needle"/></testcase></testsuite>')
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
    def test_fingerprint_order_independent_and_sensitive(self):
        self.assertEqual(proof.fingerprint({'b':'2','a':'1'}),proof.fingerprint({'a':'1','b':'2'}))
        self.assertNotEqual(proof.fingerprint({'a':'1'}),proof.fingerprint({'a':'2'}))

if __name__=='__main__':unittest.main()
