#!/usr/bin/env python3
"""Exact host gate and cold-source classifier contract."""
import importlib.util
import pathlib
import tempfile
from unittest.mock import patch
import unittest
ROOT=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('admission',ROOT/'scripts/ci/benchmark-host-admission.py')
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)

class AdmissionTests(unittest.TestCase):
    def jobs(self, marker='success', baseline=None, status='in_progress', conclusion=None, attempt=1, head='a'*40):
        def step(name,result):return {'name':name,'status':'completed' if result else 'pending','conclusion':result}
        return {'total_count':1,'jobs':[{'name':m.HOST_NAME,'run_id':42,'run_attempt':attempt,'head_sha':head,
            'status':status,'conclusion':conclusion,'steps':[step(m.COMPILE_STEP,marker),step(m.BASELINE_STEP,baseline)]}]}
    def test_only_real_cold_step_releases_start(self):
        self.assertEqual(m.admit(self.jobs(),42,1,'a'*40,'start'),'cold_marker')
        self.assertEqual(m.admit(self.jobs(marker='skipped'),42,1,'a'*40,'start'),'pending')
        self.assertEqual(m.admit(self.jobs(),42,1,'a'*40,'final'),'pending')
    def test_exact_fresh_complete_host_required_before_publish(self):
        self.assertEqual(m.admit(self.jobs(status='completed',conclusion='success',baseline='success'),42,1,'a'*40,'final'),'host_success')
        for p in (self.jobs(status='completed',conclusion='failure',baseline='success'),self.jobs(status='completed',conclusion='success',baseline=None),self.jobs(marker='failure'),self.jobs(baseline='failure'),self.jobs(attempt=2),self.jobs(head='b'*40)):
            with self.assertRaises(m.AdmissionError):m.admit(p,42,1,'a'*40,'final')
    def test_unknown_inventory_and_duplicate_fail(self):
        p=self.jobs();p['jobs'].append(p['jobs'][0]);p['total_count']=2
        for x in (p,{'jobs':[],'total_count':1},None):
            with self.assertRaises(m.AdmissionError):m.admit(x,42,1,'a'*40,'start')
    @staticmethod
    def record(path,status=b'M',old=b'100644',new=b'100644'):
        a=(b'0' if old==b'000000' else b'a')*40;b=(b'0' if new==b'000000' else b'b')*40
        return b':'+old+b' '+new+b' '+a+b' '+b+b' '+status+b'\0'+path+b'\0'
    def test_source_only_eligibility(self):
        main=self.record(b'composeApp/src/commonMain/kotlin/Main.kt')
        android=self.record(b'composeApp/src/androidMain/kotlin/Main.android.kt')
        self.assertTrue(m.source_only(main))
        self.assertTrue(m.source_only(android+self.record(b'composeApp/src/commonTest/kotlin/Test.kt',b'A',b'000000')))
        self.assertTrue(m.source_only(main+self.record(b'docs/engineering/probe/image.png')+self.record(b'composeApp/src/androidFull/kotlin/Foo.kt')))
        for raw in (b'',self.record(b'composeApp/src/androidHostTest/kotlin/Test.kt'),self.record(b'composeApp/src/iosMain/kotlin/Main.kt'),self.record(b'composeApp/build.gradle.kts'),main+self.record(b'.gradle/foo'),self.record(b'composeApp/src/commonMain/kotlin/../Main.kt'),main[:-1],main+main,self.record(b'composeApp/src/commonMain/kotlin/A.kt',old=b'120000'),main+self.record(b'docs/engineering/../probe.md')):
            self.assertFalse(m.source_only(raw))
    def test_only_exact_first_parent_integration_push_can_qualify(self):
        env={'BEFORE':'b'*40,'GITHUB_SHA':'a'*40,'GITHUB_EVENT_NAME':'push','GITHUB_REF':'refs/heads/main-build-testing','PUSH_FORCED':'false','GITHUB_RUN_ATTEMPT':'1'}
        git_values=[b'a'*40,b'b'*40,self.record(b'composeApp/src/commonMain/kotlin/Main.kt')]
        with patch.dict(m.os.environ,env,clear=True),patch.object(m,'git',side_effect=git_values):
            self.assertTrue(m.eligible_source_push())
        for k,v in (('GITHUB_RUN_ATTEMPT','2'),('PUSH_FORCED','true'),('GITHUB_EVENT_NAME','pull_request'),('GITHUB_REF','refs/heads/another')):
            with patch.dict(m.os.environ,{**env,k:v},clear=True),patch.object(m,'git',side_effect=AssertionError('unexpected git call')):
                self.assertFalse(m.eligible_source_push())
        with patch.dict(m.os.environ,env,clear=True),patch.object(m,'git',side_effect=[b'a'*40,b'c'*40]):
            self.assertFalse(m.eligible_source_push())
    def test_compiler_finish_proof_must_be_unique_and_executed(self):
        prefix='NUVIO_COMPILER_OUTCOME=:composeApp:compileAndroidMain='
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'evidence.log'
            for state in ('EXECUTED','FROM-CACHE','UP-TO-DATE'):
                p.write_text(prefix+state+'\n');self.assertEqual(m.compiler_outcome(p),state=='EXECUTED')
            for text in ('',prefix+'FAILED\n',(prefix+'EXECUTED\n')*2):
                p.write_text(text)
                with self.assertRaises(m.AdmissionError):m.compiler_outcome(p)
    def test_workflow_native_final_gate_and_pre_upload_barrier(self):
        push=(ROOT/'.github/workflows/android-startup-profile-benchmark.yml').read_text()
        host=(ROOT/'.github/workflows/android-host-regression.yml').read_text()
        self.assertIn('needs: [preflight, build, host-tests]',push)
        self.assertLess(push.index('Require exact fresh host success before build output upload'),push.index('Upload build outputs'))
        self.assertIn('Await exact host compiler or complete host gate',push)
        self.assertIn('if: steps.cold-compile.outputs.executed == \'true\'',host)
        self.assertIn('Enforce no new Android host regression failures',host)
        self.assertIn('scripts/gradle/host-test-outcome.init.gradle',host)
if __name__=='__main__':unittest.main()
