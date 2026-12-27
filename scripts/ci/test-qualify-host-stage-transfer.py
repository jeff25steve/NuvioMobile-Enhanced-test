#!/usr/bin/env python3
import importlib.util
import pathlib
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('transfer', pathlib.Path(__file__).with_name('qualify-host-stage-transfer.py'))
transfer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(transfer)

class TransferTests(unittest.TestCase):
    def test_unique_exact_compiler_key_and_actual_restore(self):
        key = 'ab' * 16
        line = f"Build cache key for task ':composeApp:compileAndroidMain' is {key}"
        log = line + '\n> Task :composeApp:compileAndroidMain\n> Task :composeApp:compileAndroidMain FROM-CACHE\nNUVIO_QUALIFICATION_COMPILER_OUTCOME=FROM-CACHE\n'
        self.assertEqual(transfer.compiler_key(log, True), key)
        for bad in (line, log + line.replace(key, 'cd' * 16), log.replace('NUVIO_QUALIFICATION_COMPILER_OUTCOME=FROM-CACHE','NUVIO_QUALIFICATION_COMPILER_OUTCOME=UP-TO-DATE'), log+'NUVIO_QUALIFICATION_COMPILER_OUTCOME=FROM-CACHE\n'):
            with self.assertRaises(transfer.TrialError): transfer.compiler_key(bad, True)
        self.assertEqual(transfer.compiler_key(line+'\n> Task :composeApp:compileAndroidMain\nNUVIO_QUALIFICATION_COMPILER_OUTCOME=SUCCESS\n', False), key)
        with self.assertRaises(transfer.TrialError): transfer.compiler_key(log, False)

    def test_compiler_observations_show_progress_and_terminal_state(self):
        key='ab'*16
        log=f"Build cache key for task ':composeApp:compileAndroidMain' is {key}\n> Task :composeApp:compileAndroidMain UP-TO-DATE\nNUVIO_QUALIFICATION_COMPILER_OUTCOME=UP-TO-DATE\n"
        self.assertEqual(transfer.compiler_observations(log),{'keys':[key],'progress':['UP-TO-DATE'],'terminal':['UP-TO-DATE']})

    def test_public_media3_transport_checksum_and_blob(self):
        import hashlib
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);script=root/'tools/media3/prepare-patched-ui-for-app-build.sh'
            script.parent.mkdir(parents=True)
            p=root/'media3.aar';data=b'public pinned AAR';p.write_bytes(data)
            sha=hashlib.sha256(data).hexdigest()
            blob=hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()
            script.write_text(f'EXPECTED_UI_SHA256="{sha}"\nEXPECTED_UI_GIT_BLOB="{blob}"\n')
            self.assertEqual(transfer.verify_media3(root,p),sha)
            p.write_bytes(b'wrong')
            with self.assertRaises(transfer.TrialError): transfer.verify_media3(root,p)
            script.write_text(script.read_text()+f'EXPECTED_UI_SHA256="{sha}"\n')
            with self.assertRaises(transfer.TrialError): transfer.verify_media3(root,p)

    def test_entry_rejects_wrong_and_extra_files(self):
        with tempfile.TemporaryDirectory() as d:
            path = pathlib.Path(d); key='ab'*16
            (path/key).write_bytes(b'x' * 1000001)
            entry=transfer.entry(path,key,True)
            self.assertEqual(entry['bytes'],1000001)
            (path/'extra').write_text('bad')
            with self.assertRaises(transfer.TrialError): transfer.entry(path,key,True)
            self.assertEqual(transfer.entry(path,key,False),entry)
            with self.assertRaises(transfer.TrialError): transfer.entry(path,'cd'*16,False)

    def test_expected_transport_identity_is_strict(self):
        good = {'name':'ab'*16,'sha256':'cd'*32,'bytes':1000001,'output_sha256':'ef'*32,'output_files':12000}
        self.assertEqual(transfer.validate_identity(good),good)
        for field,bad in [('name','../x'),('sha256','a'),('bytes',0),('output_sha256','bad'),('output_files',10)]:
            with self.assertRaises(transfer.TrialError): transfer.validate_identity(dict(good,**{field:bad}))

if __name__=='__main__': unittest.main()
