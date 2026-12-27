#!/usr/bin/env python3
import importlib.util
import pathlib
import os
import json
import subprocess
import tempfile
import zipfile
import unittest

spec=importlib.util.spec_from_file_location('proof',pathlib.Path(__file__).with_name('qualify-icon-production-apk.py'))
proof=importlib.util.module_from_spec(spec);spec.loader.exec_module(proof)

class Tests(unittest.TestCase):
    @unittest.skipUnless(os.environ.get('NUVIO_GRAPH_TEST_GRADLE'), 'requires an actual Gradle executable')
    def test_graph_task_selects_early_with_configuration_on_demand(self):
        init=pathlib.Path(__file__).resolve().parents[1]/'gradle/qualify-icon-production-graph.init.gradle'
        gradle=str(pathlib.Path(os.environ['NUVIO_GRAPH_TEST_GRADLE']).resolve())
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d)
            (root/'androidApp').mkdir();(root/'other').mkdir()
            (root/'settings.gradle').write_text("rootProject.name='fixture'; include ':androidApp', ':other'\n")
            for p in (root/'build.gradle',root/'other/build.gradle'):p.touch()
            repo=root/'repository/example/artifact/1.0';repo.mkdir(parents=True)
            (repo/'artifact-1.0.pom').write_text('<project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>artifact</artifactId><version>1.0</version></project>')
            with zipfile.ZipFile(repo/'artifact-1.0.jar','w'):pass
            (root/'androidApp/build.gradle').write_text("repositories { maven { url = uri('../repository') } }; configurations { fullBenchmarkReleaseRuntimeClasspath }; dependencies { fullBenchmarkReleaseRuntimeClasspath 'example:artifact:1.0' }")
            out=root/'graph.json';env=dict(os.environ,NUVIO_ICON_GRAPH_DISTRIBUTION='full',NUVIO_ICON_GRAPH_OUTPUT=str(out))
            result=subprocess.run([gradle,':androidApp:nuvioQualifyIconRuntimeGraph','--init-script',str(init),
                '--configure-on-demand','--no-configuration-cache','--offline','--console=plain','--max-workers=2'],
                cwd=root,env=env,capture_output=True,text=True,timeout=180)
            self.assertEqual(result.returncode,0,result.stdout+'\n'+result.stderr)
            self.assertEqual(json.loads(out.read_text()),['example:artifact:1.0'])
    def test_qualification_requires_exact_clean_tracked_checkout(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d)
            def git(*args):
                return subprocess.check_output(['git',*args],cwd=root,text=True).strip()
            git('init','-q')
            (root/'input').write_text('known')
            git('add','input')
            git('-c','user.name=Fixture','-c','user.email=fixture@example.invalid','commit','-qm','fixture')
            sha=git('rev-parse','HEAD')
            proof.verify_checkout(root,sha)
            with self.assertRaises(proof.TrialError):proof.verify_checkout(root,'0'*40)
            with self.assertRaises(proof.TrialError):proof.verify_checkout(root,'')
            (root/'untracked').write_text('not a tracked build input')
            proof.verify_checkout(root,sha)
            (root/'input').write_text('changed')
            with self.assertRaises(proof.TrialError):proof.verify_checkout(root,sha)
    def test_balanced_screen_configuration_and_exact_consumer_inventory(self):
        self.assertEqual(proof.screen_order('original'),(False,True))
        self.assertEqual(proof.screen_order('candidate'),(True,False))
        with self.assertRaises(proof.TrialError):proof.screen_order('unknown')
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);(root/'A.class').write_bytes(b'a')
            (root/'META-INF').mkdir();(root/'META-INF/app.kotlin_module').write_bytes(b'm')
            a=proof.consumer_fingerprint(root,min_classes=1)
            (root/'A.class').write_bytes(b'b');self.assertNotEqual(proof.consumer_fingerprint(root,min_classes=1),a)
            (root/'META-INF/app.kotlin_module').unlink()
            with self.assertRaises(proof.TrialError):proof.consumer_fingerprint(root,min_classes=1)
    def test_original_public_androidx_marker_bytes_preserved_conditionally(self):
        root=pathlib.Path(__file__).resolve().parents[2]
        marker=root/'materialIconsSubset/androidPackagingResources'/proof.ICON_VERSION_MARKER
        self.assertEqual(proof.digest_file(marker),proof.ICON_VERSION_SHA)
        build=(root/'androidApp/build.gradle.kts').read_text()
        self.assertIn('if (providers.gradleProperty("nuvio.icon.subset").orElse("on").get() == "on") {\n            resources.directories.add("../materialIconsSubset/androidPackagingResources")',build)
        self.assertEqual(proof.metadata_diagnostics({proof.ICON_VERSION_MARKER:proof.ICON_VERSION_SHA},{}),
            {'original_marker_exact':True,'candidate_marker_exact':False,'other_meta_inf_difference_count':0})
    def test_graph_changes_only_extended_component(self):
        parent='androidx.compose.material:material-icons-extended:1.7.6'
        full={'androidx.compose.material:material-icons-extended-android:1.7.6','org.jetbrains.compose.material:material-icons-extended:1.7.3',parent,'androidx.compose.material:material-icons-core-android:1.7.6','other:lib:1'}
        selected={x for x in full if 'icons-extended' not in x}
        self.assertTrue(proof.graph_exact(full,selected))
        self.assertFalse(proof.graph_exact(full-{parent},selected))
        self.assertFalse(proof.graph_exact(full-{parent}|{parent.replace('1.7.6','1.7.8')},selected))
        self.assertFalse(proof.graph_exact(full,selected|{parent}))
        self.assertFalse(proof.graph_exact(full,selected-{'other:lib:1'}|{'other:lib:0'}))
        self.assertFalse(proof.graph_exact(full,full))
        self.assertFalse(proof.graph_exact(full,selected|{'extra:lib:1'}))
    def test_explicit_mode_and_unchanged_oracle_command(self):
        original=['./gradlew',':androidApp:assembleFullBenchmarkRelease','--no-build-cache']
        self.assertEqual(proof.with_mode(original,True),original+['-Pnuvio.icon.subset=on'])
        self.assertEqual(proof.with_mode(original,False),original+['-Pnuvio.icon.subset=off'])
        with self.assertRaises(proof.TrialError):proof.with_mode(original+['-Pnuvio.icon.subset=on'],False)
    def test_baseline_profile_identity_includes_bytes_compression_and_metadata(self):
        with tempfile.TemporaryDirectory() as d:
            apk=pathlib.Path(d)/'app.apk'
            def write(profile,metadata=None,compression=zipfile.ZIP_STORED):
                with zipfile.ZipFile(apk,'w') as archive:
                    if profile is not None:archive.writestr('assets/dexopt/baseline.prof',profile,compress_type=compression)
                    if metadata is not None:archive.writestr('assets/dexopt/baseline.profm',metadata,compress_type=compression)
            write(b'profile',b'metadata');identity=proof.profile_identity(apk)
            write(b'profile',b'metadata');self.assertEqual(proof.profile_identity(apk),identity)
            for args in ((b'other',b'metadata'),(b'profile',None),(b'profile',b'changed'),(b'profile',b'metadata',zipfile.ZIP_DEFLATED)):
                write(*args);self.assertNotEqual(proof.profile_identity(apk),identity)
            for bad in (None,b''):
                write(bad)
                with self.assertRaises(proof.TrialError):proof.profile_identity(apk)
    def test_payload_gate_is_strict(self):
        exact={'consumer_classes_exact':True,'consumer_metadata_exact':True,'native_exact':True,'manifest_signer_exact':True,'noncode_exact':True,'dex_exact':True,'icon_references_exact':True,'external_graph_exact':True,'module_reused':True,'baseline_profile_exact':True}
        self.assertTrue(proof.all_gates(exact))
        self.assertFalse(proof.all_gates(dict(exact,dex_exact=False)))
        self.assertFalse(proof.all_gates(dict(exact,baseline_profile_exact=False)))
        self.assertFalse(proof.all_gates({k:v for k,v in exact.items() if k!='noncode_exact'}))

if __name__=='__main__':unittest.main()
