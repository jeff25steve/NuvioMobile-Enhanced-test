#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

spec=importlib.util.spec_from_file_location('proof',pathlib.Path(__file__).with_name('qualify-icon-production-apk.py'))
proof=importlib.util.module_from_spec(spec);spec.loader.exec_module(proof)

class Tests(unittest.TestCase):
    def test_graph_changes_only_extended_component(self):
        full={'androidx.compose.material:material-icons-extended-android:1.7.6','org.jetbrains.compose.material:material-icons-extended:1.7.3','androidx.compose.material:material-icons-core-android:1.7.6','other:lib:1'}
        selected={x for x in full if 'icons-extended' not in x}
        self.assertTrue(proof.graph_exact(full,selected))
        self.assertFalse(proof.graph_exact(full,selected-{'other:lib:1'}|{'other:lib:0'}))
        self.assertFalse(proof.graph_exact(full,full))
        self.assertFalse(proof.graph_exact(full,selected|{'extra:lib:1'}))
    def test_explicit_mode_and_unchanged_oracle_command(self):
        original=['./gradlew',':androidApp:assembleFullBenchmarkRelease','--no-build-cache']
        self.assertEqual(proof.with_mode(original,True),original+['-Pnuvio.icon.subset=on'])
        self.assertEqual(proof.with_mode(original,False),original+['-Pnuvio.icon.subset=off'])
        with self.assertRaises(proof.TrialError):proof.with_mode(original+['-Pnuvio.icon.subset=on'],False)
    def test_payload_gate_is_strict(self):
        exact={'consumer_classes_exact':True,'consumer_metadata_exact':True,'native_exact':True,'manifest_signer_exact':True,'noncode_exact':True,'dex_exact':True,'icon_references_exact':True,'external_graph_exact':True,'module_reused':True}
        self.assertTrue(proof.all_gates(exact))
        self.assertFalse(proof.all_gates(dict(exact,dex_exact=False)))
        self.assertFalse(proof.all_gates({k:v for k,v in exact.items() if k!='noncode_exact'}))

if __name__=='__main__':unittest.main()
