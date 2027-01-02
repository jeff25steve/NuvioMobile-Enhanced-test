#!/usr/bin/env python3
"""Read-only exact Stage A branch parent and immutable public checkpoint metadata."""
import argparse, datetime, hashlib, json, os, pathlib, re, subprocess, urllib.request
P=pathlib.Path
BASE='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
BASE_TREE='5299bfe541abe41c99779e9d6f7d9fa228283c02'
RUN=53285344156
COMMIT='b88722c77662ab698087f796814165048d3a25d5'
ARTIFACT=18461296317
SHA='5d4ace0d1d61d874d31de71d2d122320525dd485fc2eb1669d6d1d1b35a1a088'
EXPIRES='2027-01-03T10:40:05Z'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/full-stock-package-class-producer-dry-20270102'

def check(ok,msg):
 if not ok: raise ValueError(msg)

def git(*args):return subprocess.check_output(['git',*args],text=True).strip()

def leaves(rev):
 raw=subprocess.check_output(['git','ls-tree','-r','-z',rev]);check(len(raw)<8*1024**2,'Tree inventory bound')
 result={}
 for row in raw.split(b'\0'):
  if not row:continue
  left,path=row.split(b'\t',1);mode,kind,oid=left.decode('ascii').split();name=path.decode('utf-8');check(name not in result and re.fullmatch(r'[0-9a-f]{40}',oid),'Invalid tree entry');result[name]=(mode,oid)
 return result

def tree_hash(entries):
 nodes={}
 for path,value in entries.items():
  parts=path.split('/');check(all(p not in ('','.','..') for p in parts),'Invalid tree path');node=nodes
  for part in parts[:-1]:node=node.setdefault(part,{});check(isinstance(node,dict),'Conflicting tree path')
  check(parts[-1] not in node,'Duplicate tree path');node[parts[-1]]=value
 def digest(node):
  rows=[]
  for name,value in node.items():
   if isinstance(value,dict):mode,sha='40000',digest(value);key=name.encode()+b'/'
   else:mode,sha=value;key=name.encode()
   rows.append((key,mode.encode()+b' '+name.encode()+b'\0'+bytes.fromhex(sha)))
  body=b''.join(row for _,row in sorted(rows));return hashlib.sha1(f'tree {len(body)}\0'.encode()+body).hexdigest()
 return digest(nodes)

def parent(lock):
 check(os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')==REF and os.environ.get('GITHUB_EVENT_NAME')=='push','Wrong research event')
 actual=lock['expected_main'];tree=lock['expected_main_tree'];check(re.fullmatch(r'[0-9a-f]{40}',actual) and re.fullmatch(r'[0-9a-f]{40}',tree),'Unresolved expected main; HOLD')
 check(git('rev-parse','HEAD')==os.environ.get('GITHUB_SHA'),'Wrong research checkout')
 parents=[row[7:] for row in git('cat-file','-p','HEAD').split('\n\n',1)[0].splitlines() if row.startswith('parent ')]
 check(parents==[actual] and git('rev-parse',actual+'^{tree}')==tree,'Wrong research parent')
 check(git('rev-parse',BASE+'^{tree}')==BASE_TREE,'Wrong original protected base')
 check(git('ls-remote','--exit-code','origin','refs/heads/main-build-testing').split()[0]==actual,'Protected main advanced; HOLD')
 check(actual==BASE and tree==BASE_TREE,'Current stock source base differs')
 donor=COMMIT;check(git('rev-parse',donor+'^{tree}')=='0cccd3539c8329dbc1e0900dd611fc39f14f5c3b','Wrong prior stock donor tree')
 donor_parents=[row[7:] for row in git('cat-file','-p',donor).split('\n\n',1)[0].splitlines() if row.startswith('parent ')]
 check(donor_parents==[actual],'Donor is not sole protected child')
 donorlock=json.loads(git('show',donor+':scripts/ci/public-full-research-lock.json'))
 check(donorlock['expected_base']==actual and donorlock['expected_base_tree']==tree and donorlock['expected_source_only_tree']==lock['expected_new_source_only_tree'],'Wrong stock source receipt')
 overlay=donorlock['source_overlay'];paths={r['path'] for r in overlay};check(len(overlay)==len(paths)==26,'Wrong stock ABI overlay inventory')
 base_leaves=leaves(actual);current=dict(base_leaves);check(tree_hash(current)==tree,'Protected tree reconstruction differs')
 for r in overlay:
  pre=None if r['pre'] is None else tuple(r['pre'])
  check(current.get(r['path'])==pre,'Stock ABI preimage drift')
  current[r['path']]=tuple(r['post'])
 check(tree_hash(current)==lock['expected_new_source_only_tree'],'Current prospective source-only overlay differs')
 research={'.github/workflows/research-full-public-stock-cache.yml','scripts/ci/download_public_media.py','scripts/ci/full-public-compiler-cache.py','scripts/ci/media_admission.py','scripts/ci/public-full-research-lock.json','scripts/ci/public-gradle-cache-archive.py','scripts/ci/public-full-source-admission.py','scripts/gradle/full-public-compiler-cache.init.gradle','scripts/tests/test-full-public-compiler-cache.py','scripts/ci/stock_invalidation.py','scripts/tests/test_stock_invalidation.py'}
 donor_leaves=leaves(donor);check(tree_hash(donor_leaves)=='0cccd3539c8329dbc1e0900dd611fc39f14f5c3b','Stock donor tree reconstruction differs')
 check({k:v for k,v in donor_leaves.items() if k not in research}==current and all(p not in base_leaves for p in research),'Donor changed beyond exact source and research')
 transition='c1c6f14cf9387db0b6fe5c6583fc185c392f666c';check(git('rev-parse',transition+'^{tree}')=='02678bc92571bcaf19fce4302fd239f5f73edce9','Wrong successful transition source tree')
 # git() strips terminal whitespace, so use raw bytes for the exact fixture contract.
 fixture=subprocess.check_output(['git','show',transition+':scripts/ci/stage_b_contract.py'])
 check(hashlib.sha256(fixture).hexdigest()=='64877d3311efe189e2a1185a19c6a13533edcbd7b7b72215a44b16c851874d8d' and hashlib.sha256(P('scripts/ci/stage_b_contract.py').read_bytes()).hexdigest()=='64877d3311efe189e2a1185a19c6a13533edcbd7b7b72215a44b16c851874d8d','Exact transition fixture differs')
 check(git('rev-parse','fee7c05cc89947698eb95f64d2b8c89e6e779ca7^{tree}')=='81d8e75f76d692cabfbea45c3a33eec9ed248a98','Wrong historical cold HOLD source tree')
 dry2='7ba7f7e1f18a2ee1c447993df62b20dff6e8ac09';check(git('rev-parse',dry2+'^{tree}')=='ea72905b5f8ae0a391e6536e27a7b151a201afc7' and subprocess.check_output(['git','show',dry2+':scripts/ci/package_contract.py'])==P('scripts/ci/package_contract.py').read_bytes(),'Actual successful dry exact task graph differs')
 probe='b1562208076257e58cd67501a87de0e918a7e3ec';check(git('rev-parse',probe+'^{tree}')=='70955c45a0bdc9ba6adc12463aee9dcab21fc5eb' and subprocess.check_output(['git','show',probe+':scripts/ci/package_contract.py'])==P('scripts/ci/package_contract.py').read_bytes(),'Actual provider diagnostic graph source differs')
 # Independent package question, not cold history approval. Both prior
 # negative and exact successful historical transition remain explicit.
 stage={'.github/workflows/research-stock-package-semantics.yml','scripts/ci/verify-stock-package-admission.py','scripts/ci/private-stock-lock.json','scripts/ci/private-stock-proof.py','scripts/ci/private-stock-package.py','scripts/ci/stage_b_contract.py','scripts/ci/stock_invalidation.py','scripts/ci/BackendWitness.java','scripts/ci/package_contract.py','scripts/ci/apk_payload_contract.py','scripts/ci/profile_semantics.py','scripts/ci/mapped_dex_witness.py','scripts/ci/mapped_config_field_witness.py','scripts/gradle/private-stock-proof.init.gradle','scripts/gradle/private-stock-package.init.gradle','scripts/tests/test_stage_b_contract.py','scripts/tests/test_stock_invalidation.py','scripts/tests/test_package_contract.py','scripts/tests/test_apk_payload_contract.py','scripts/tests/test_mapped_dex_witness.py','scripts/tests/test_mapped_config_field_witness.py','scripts/tests/test-stock-package-driver.py','scripts/tests/test_profile_semantics.py','scripts/ci/private-stock-package-dry.py','scripts/ci/download_public_media.py','scripts/ci/media_admission.py','scripts/ci/package-dry-media-lock.json','scripts/tests/test-stock-package-dry.py','scripts/ci/closure_diagnostic.py','scripts/gradle/package-backend-only.init.gradle','scripts/tests/test-closure-diagnostic.py','scripts/ci/class_producer_contract.py','scripts/gradle/class-producer-dry.init.gradle','scripts/tests/test-class-producer-dry.py'}
 head_leaves=leaves('HEAD')
 check({k:v for k,v in head_leaves.items() if k not in stage}==base_leaves and all(p not in base_leaves and head_leaves.get(p,(None,))[0]=='100644' for p in stage),'Current stock private research contains unrelated paths')
 print('Exact current protected parent and all26 stock donor ABI pre/postimages admitted.')

def fetch(path,token):
 req=urllib.request.Request('https://api.github.com/repos/'+REPO+'/actions/'+path,headers={'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28'})
 class NoRedirect(urllib.request.HTTPRedirectHandler):
  def redirect_request(self,*args,**kwargs):return None
 with urllib.request.build_opener(NoRedirect()).open(req,timeout=20) as r:
  raw=r.read(1024**2+1);check(len(raw)<=1024**2,'Metadata too large');return json.loads(raw)

def artifact():
 token=os.environ.get('PUBLIC_ARTIFACT_READ_TOKEN','');check(token,'Missing read-only artifact token')
 run=fetch(f'runs/{RUN}',token);a=fetch(f'artifacts/{ARTIFACT}',token)
 check(run['id']==RUN and run['head_sha']==COMMIT and run['head_branch']=='research/full-public-stock-cache-20270102' and run['event']=='push' and run['run_attempt']==1 and run['status']=='completed' and run['conclusion']=='success' and run['repository']['id']==run['head_repository']['id']==1400738910,'Wrong prior successful research run')
 check(a['id']==ARTIFACT and a['name']=='full-public-stock-cache-53285344156-1' and a['size_in_bytes']==49027568 and a['digest']=='sha256:'+SHA and a['expired'] is False and a['expires_at']==EXPIRES,'Wrong or stale immutable public artifact')
 w=a['workflow_run'];check(w['id']==RUN and w['head_sha']==COMMIT and w['head_branch']=='research/full-public-stock-cache-20270102' and w['repository_id']==w['head_repository_id']==1400738910,'Wrong public artifact source')
 check(datetime.datetime.fromisoformat(EXPIRES.replace('Z','+00:00'))-datetime.datetime.now(datetime.timezone.utc)>=datetime.timedelta(minutes=45),'Public checkpoint expiry too close')
 transition=fetch('runs/53286608487',token)
 check(transition['id']==53286608487 and transition['head_sha']=='c1c6f14cf9387db0b6fe5c6583fc185c392f666c' and transition['head_branch']=='research/full-current-stock-private-20270102' and transition['event']=='push' and transition['run_attempt']==1 and transition['status']=='completed' and transition['conclusion']=='failure' and transition['repository']['id']==transition['head_repository']['id']==1400738910,'Wrong historical current-stock transition run')
 job=fetch('jobs/165021451074',token)
 check(job['id']==165021451074 and job['run_id']==53286608487 and job['run_attempt']==1 and job['head_sha']==transition['head_sha'] and job['name']=='compare (transition)' and job['status']=='completed' and job['conclusion']=='success','Exact historical successful transition job unavailable')
 steps=job['steps'];check(len(steps)==14 and all(s['status']=='completed' and s['conclusion']=='success' for s in steps) and len([s for s in steps if s['number']==10 and s['name']=='Prove synthetic private compile without private build cache'])==1,'Historical exact transition proof step not successful')
 cold=fetch('runs/53288028520',token)
 check(cold['id']==53288028520 and cold['head_sha']=='fee7c05cc89947698eb95f64d2b8c89e6e779ca7' and cold['head_branch']=='research/full-stock-cold-history-20270102' and cold['event']=='push' and cold['run_attempt']==1 and cold['status']=='completed' and cold['conclusion']=='failure' and cold['repository']['id']==cold['head_repository']['id']==1400738910,'Cold history HOLD evidence missing')
 coldjob=fetch('jobs/165026022116',token)
 check(coldjob['id']==165026022116 and coldjob['run_id']==53288028520 and coldjob['run_attempt']==1 and coldjob['head_sha']==cold['head_sha'] and coldjob['name']=='cold' and coldjob['status']=='completed' and coldjob['conclusion']=='failure','Historical cold diagnostic job mismatch')
 failed=fetch('runs/53293134860',token);check(failed['id']==53293134860 and failed['head_sha']=='084b6239565cc24a4c5cc4c0c30d1df3e6efe8ce' and failed['head_branch']=='research/full-stock-package-semantics-20270102' and failed['event']=='push' and failed['run_attempt']==1 and failed['status']=='completed' and failed['conclusion']=='failure' and failed['repository']['id']==failed['head_repository']['id']==1400738910,'Historical package failure evidence missing')
 failedjob=fetch('jobs/165041951974',token);check(failedjob['id']==165041951974 and failedjob['run_id']==53293134860 and failedjob['run_attempt']==1 and failedjob['head_sha']==failed['head_sha'] and failedjob['name']=='synthetic-package' and failedjob['status']=='completed' and failedjob['conclusion']=='failure','Historical package job mismatch')
 dry=fetch('runs/53294531924',token);check(dry['id']==53294531924 and dry['head_sha']=='500bf9e6a5875af46767eb05e8d171e92f26e642' and dry['head_branch']=='research/full-stock-package-dry-20270102' and dry['event']=='push' and dry['run_attempt']==1 and dry['status']=='completed' and dry['conclusion']=='failure' and dry['repository']['id']==dry['head_repository']['id']==1400738910,'Historical graph diagnostic failure evidence missing')
 dryjob=fetch('jobs/165046285917',token);check(dryjob['id']==165046285917 and dryjob['run_id']==53294531924 and dryjob['run_attempt']==1 and dryjob['head_sha']==dry['head_sha'] and dryjob['name']=='dry-package' and dryjob['status']=='completed' and dryjob['conclusion']=='failure','Historical diagnostic job mismatch')
 dry2=fetch('runs/53295215263',token);check(dry2['id']==53295215263 and dry2['head_sha']=='7ba7f7e1f18a2ee1c447993df62b20dff6e8ac09' and dry2['head_branch']=='research/full-stock-package-dry-v2-20270102' and dry2['event']=='push' and dry2['run_attempt']==1 and dry2['status']=='completed' and dry2['conclusion']=='success' and dry2['repository']['id']==dry2['head_repository']['id']==1400738910,'Exact successful dry graph unavailable')
 dry2job=fetch('jobs/165048458163',token);check(dry2job['id']==165048458163 and dry2job['run_id']==53295215263 and dry2job['run_attempt']==1 and dry2job['head_sha']==dry2['head_sha'] and dry2job['name']=='dry-package' and dry2job['conclusion']=='success' and all(s['conclusion']=='success' for s in dry2job['steps']),'Exact dry graph job mismatch')
 live=fetch('runs/53296136186',token);check(live['id']==53296136186 and live['head_sha']=='d290aa1454beb03e55839783a09d896a484dfbd6' and live['head_branch']=='research/full-stock-package-semantics-v2-20270102' and live['event']=='push' and live['run_attempt']==1 and live['status']=='completed' and live['conclusion']=='failure' and live['repository']['id']==live['head_repository']['id']==1400738910,'Actual live v2 closure HOLD evidence missing')
 livejob=fetch('jobs/165051365913',token);check(livejob['id']==165051365913 and livejob['run_id']==53296136186 and livejob['run_attempt']==1 and livejob['head_sha']==live['head_sha'] and livejob['name']=='synthetic-package' and livejob['status']=='completed' and livejob['conclusion']=='failure','Actual live closure HOLD job mismatch')
 probe=fetch('runs/53297772289',token);check(probe['id']==53297772289 and probe['head_sha']=='b1562208076257e58cd67501a87de0e918a7e3ec' and probe['head_branch']=='research/full-stock-package-closure-probe-20270102' and probe['event']=='push' and probe['run_attempt']==1 and probe['status']=='completed' and probe['conclusion']=='failure' and probe['repository']['id']==probe['head_repository']['id']==1400738910,'Actual backend/provider dependency probe evidence missing')
 probejob=fetch('jobs/165056537700',token);check(probejob['id']==165056537700 and probejob['run_id']==53297772289 and probejob['run_attempt']==1 and probejob['head_sha']==probe['head_sha'] and probejob['name']=='closure-probe' and probejob['status']=='completed' and probejob['conclusion']=='failure','Actual provider dependency probe job mismatch')
 check(len([s for s in probejob['steps'] if s['name']=='Generate synthetic backend only and inspect dry R8 providers' and s['status']=='completed' and s['conclusion']=='failure'])==1,'Exact provider probe diagnostic step mismatch')
 print('Exact historical donor, successful private transition, cold HOLD and failed package job admitted; dry graph only.')
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('mode',choices=('parent','artifact'));p.add_argument('--lock',type=P);a=p.parse_args();parent(json.loads(a.lock.read_text())) if a.mode=='parent' else artifact()
