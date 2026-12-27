#!/usr/bin/env python3
import importlib.util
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
    def test_fingerprint_order_independent_and_sensitive(self):
        self.assertEqual(proof.fingerprint({'b':'2','a':'1'}),proof.fingerprint({'a':'1','b':'2'}))
        self.assertNotEqual(proof.fingerprint({'a':'1'}),proof.fingerprint({'a':'2'}))

if __name__=='__main__':unittest.main()
