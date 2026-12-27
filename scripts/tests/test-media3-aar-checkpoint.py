#!/usr/bin/env python3
"""Fail-closed contracts for same-PR verified Media3 source checkpoints."""
import copy
import csv
import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
import io
import zipfile

ROOT=Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('checkpoint',ROOT/'scripts/ci/media3-aar-checkpoint.py')
checkpoint=importlib.util.module_from_spec(spec);spec.loader.exec_module(checkpoint)

class CheckpointTests(unittest.TestCase):
    def setUp(self):
        self.current={'run_id':200,'repo_id':99,'pr':12,'branch':'dot/example','workflow_id':75}
        self.run={'id':199,'run_attempt':1,'workflow_id':75,'event':'pull_request','status':'completed',
                  'conclusion':'cancelled','head_sha':'a'*40,'head_branch':'dot/example',
                  'head_repository':{'id':99},'pull_requests':[{'number':12,'head':{'repo':{'id':99}},
                       'base':{'ref':'main-build-testing','repo':{'id':99}}}]}
        self.jobs=[{'name':checkpoint.NATIVE_JOB,'steps':[{'name':step,'conclusion':'success'} for step in checkpoint.FRESH_STEPS]},
                   {'name':checkpoint.HOST_JOB,'conclusion':'success'}]
        self.artifact={'id':42,'name':checkpoint.artifact_name(199,1),'expired':False,'size_in_bytes':1000,
                       'digest':'sha256:'+'1'*64,'workflow_run':{'id':199,'head_sha':'a'*40,'head_repository_id':99,'repository_id':99}}

    def test_only_exact_same_pr_completed_native_stage_can_supply_checkpoint(self):
        self.assertTrue(checkpoint.eligible_run(self.current,self.run))
        for name,value in [('event','push'),('status','in_progress'),('head_branch','other'),('workflow_id',76),('id',200),
                           ('head_repository',{'id':100}),('pull_requests',[])]:
            changed=copy.deepcopy(self.run);changed[name]=value
            self.assertFalse(checkpoint.eligible_run(self.current,changed),name)
        self.assertTrue(checkpoint.eligible_jobs(self.jobs))
        for step in checkpoint.FRESH_STEPS:
            changed=copy.deepcopy(self.jobs)
            next(x for x in changed[0]['steps'] if x['name']==step)['conclusion']='skipped'
            self.assertFalse(checkpoint.eligible_jobs(changed))
        changed=copy.deepcopy(self.jobs);changed[1]['conclusion']='cancelled'
        self.assertFalse(checkpoint.eligible_jobs(changed))
        self.assertTrue(checkpoint.eligible_artifact(self.current,self.run,self.artifact))
        for name,value in [('expired',True),('digest','bad'),('name',checkpoint.artifact_name(199,2)),
                           ('workflow_run',{'id':200,'head_sha':'a'*40,'head_repository_id':99,'repository_id':99})]:
            changed=copy.deepcopy(self.artifact);changed[name]=value
            self.assertFalse(checkpoint.eligible_artifact(self.current,self.run,changed),name)

    def fake_family(self,folder):
        """Generate synthetically small files with the real reviewed specification and exact hashes."""
        native=folder/'native-build';native.mkdir()
        source=(ROOT/'tools/media3/manifest/1.11.1.json').read_bytes()
        (folder/'build-spec.json').write_bytes(source)
        result=json.loads(source);result['ffmpeg']['native_build']['status']='built'
        rows=[];sums=[]
        for item in result['artifacts']:
            name=item['file']
            data=('synthetic '+name).encode()
            (folder/name).write_bytes(data)
            item['target_sha256']=hashlib.sha256(data).hexdigest()
            item['target_git_blob_sha1']=hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()
            item['native_abis']=sorted(checkpoint.NATIVE_ABIS) if 'decoder-' in name else []
            sums.append(f"{item['target_sha256']}  ./{name}\n")
            rows.append([name,item['target_sha256'],item['target_git_blob_sha1'],','.join(item['native_abis']) or 'none'])
        (folder/'SHA256SUMS').write_text(''.join(sorted(sums, key=lambda line: line.split('./')[1])))
        with (folder/'manifest.tsv').open('w',newline='') as f:
            writer=csv.writer(f,delimiter='\t');writer.writerow(['artifact','sha256','git_blob_sha1','native_abis']);writer.writerows(rows)
        result['build_result']={'status':'built','source_commit':result['source']['commit'],'toolchain':result['toolchain'],
                                'source_patch_files':result['source_patch_files'],'native_reports':sorted(checkpoint.NATIVE_REPORTS),
                                'artifact_report':'manifest.tsv','checks':list(checkpoint.NATIVE_CHECKS)}
        (folder/'build-result.json').write_text(json.dumps(result))
        for item in checkpoint.NATIVE_REPORTS:
            (folder/item).write_text('synthetic checked report')
        (folder/'source-patch-provenance.txt').write_text('synthetic checked report')

    def test_exact_family_verifier_rejects_tampered_byte_unknown_inventory_or_contract(self):
        with tempfile.TemporaryDirectory() as d:
            folder=Path(d)
            self.fake_family(folder)
            checkpoint.verify_family(ROOT,folder)
            p=folder/'lib-decoder-av1-release.aar';original=p.read_bytes()
            p.write_bytes(b'wrong')
            with self.assertRaises(checkpoint.ReuseRejected):checkpoint.verify_family(ROOT,folder)
            p.write_bytes(original)
            (folder/'extra.so').write_bytes(b'not allowed')
            with self.assertRaises(checkpoint.ReuseRejected):checkpoint.verify_family(ROOT,folder)
            (folder/'extra.so').unlink()
            p=folder/'build-result.json';original=p.read_text();data=json.loads(original)
            data['build_result']['checks'].pop();p.write_text(json.dumps(data))
            with self.assertRaises(checkpoint.ReuseRejected):checkpoint.verify_family(ROOT,folder)

    def test_artifact_extraction_rejects_traversal_and_duplicate_members(self):
        for names in [("../escape",), ("/absolute",), ("same", "same")]:
            raw=io.BytesIO()
            with zipfile.ZipFile(raw,"w") as archive:
                for name in names:
                    archive.writestr(name,"data")
            with tempfile.TemporaryDirectory() as d:
                with self.assertRaises((checkpoint.ReuseRejected, FileExistsError)):
                    checkpoint.extract(raw.getvalue(),Path(d))

    def test_app_and_host_validation_are_not_conditioned_on_checkpoint(self):
        workflow=(ROOT/".github/workflows/build-media3-custom-aars.yml").read_text()
        for name in ("Checkout pinned custom Media3 source", "Build and verify the seven-AAR family"):
            self.assertIn(f"name: {name}\n        if: steps.native-checkpoint.outputs.reused != 'true'",workflow)
        for name in ("Install the patched Media3 UI AAR into the app's local Maven repository",
                     "Copy rebuilt decoder AARs into the app's local dependency directory",
                     "Build Full Debug APK against the FFmpeg 9.1 decoder AAR",
                     "Build Play Store Debug APK against the FFmpeg 9.1 decoder AAR"):
            self.assertIn(f"name: {name}\n        shell:",workflow)
        self.assertIn("name: Run Android host regression suite on the FFmpeg candidate",workflow)

if __name__=='__main__':unittest.main()
