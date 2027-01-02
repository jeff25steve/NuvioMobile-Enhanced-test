#!/usr/bin/env python3
"""Read-only exact Stage A branch parent and immutable public checkpoint metadata."""
import argparse, datetime, hashlib, json, os, pathlib, re, subprocess, urllib.request
P=pathlib.Path
BASE='4cac5b0779d8f4dbbb94665b775c7c3fc4179326'
BASE_TREE='b83805e2b42fc096f49c1bd9cdc6dc9811d0d589'
RUN=53280846383
COMMIT='6e227058585aada05353d37dfbed7bdd627c27e2'
ARTIFACT=18459112803
SHA='0f23865829d9dd887c0c6375155b59c6b464d39378ad94b86e747dfa4ac3aac3'
EXPIRES='2027-01-03T09:58:46Z'
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/full-public-private-stock-20270102'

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
 rows=lock['exact_noncompiler_paths'];changed=git('diff','--name-only','--no-renames',BASE,actual).splitlines();check(changed==[r['path'] for r in rows] and len(rows)==6,'Protected source delta not exactly reattested')
 def leaf(rev,path):
  row=git('ls-tree',rev,'--',path)
  if not row:return None
  left,name=row.split('\t');mode,kind,oid=left.split();check(path==name and kind=='blob','Unexpected tree entry');return [mode,oid]
 for r in rows:check(leaf(BASE,r['path'])==r['pre'] and leaf(actual,r['path'])==r['post'],'Protected noncompiler blob drift')
 # The old research checkout is an immutable compiler-source donor. Its entire
 # source overlay must remain disjoint from the exact integration-only change.
 donor=COMMIT;check(git('rev-parse',donor+'^{tree}')=='bbec391496d7b4808a4a439e6feea7a0ac1d686c','Wrong prior donor tree')
 donorlock=json.loads(git('show',donor+':scripts/ci/public-full-research-lock.json'));check(donorlock['expected_base']==BASE and donorlock['expected_base_tree']==BASE_TREE and donorlock['expected_source_only_tree']=='eb75648749912337ded01328d934159ff4646a2a','Wrong prior source receipt')
 overlay=donorlock['source_overlay'];paths={r['path'] for r in overlay};check(len(paths)==26 and not paths.intersection(changed),'Protected source overlay overlap')
 for r in overlay:check(leaf(BASE,r['path'])==leaf(actual,r['path'])==r['pre'] and leaf(donor,r['path'])==r['post'],'Prior ABI pre/postimage drift')
 current=leaves(actual);check(tree_hash(current)==tree,'Protected tree reconstruction differs')
 for r in overlay:current[r['path']]=tuple(r['post'])
 check(tree_hash(current)==lock['expected_new_source_only_tree'],'Current prospective source-only overlay differs')
 research={'.github/workflows/research-full-public-compiler-cache.yml','scripts/ci/download_public_media.py','scripts/ci/full-public-compiler-cache.py','scripts/ci/media_admission.py','scripts/ci/public-full-research-lock.json','scripts/ci/public-full-source-admission.py','scripts/ci/public-gradle-cache-archive.py','scripts/gradle/full-public-compiler-cache.init.gradle','scripts/tests/test-full-public-compiler-cache.py'}
 check(set(git('diff','--name-only','--no-renames',BASE,donor).splitlines())==paths|research,'Prior donor changed beyond source overlay and research files')
 stage={'.github/workflows/research-full-public-private-stock.yml','scripts/ci/verify-stage-b-admission.py','scripts/ci/private-stock-lock.json','scripts/ci/private-stock-proof.py','scripts/gradle/private-stock-proof.init.gradle','scripts/tests/test-private-stock-proof.py','scripts/ci/stage_b_contract.py','scripts/ci/BackendWitness.java','scripts/tests/test_stage_b_contract.py'}
 check(set(git('diff','--name-only','--no-renames',actual,'HEAD').splitlines())==stage and all(leaf(actual,p) is None for p in stage),'Stage A branch contains unrelated changes')
 print('Exact current protected parent, six noncompiler postimages and 26 prior donor ABI pre/postimages admitted.')

def fetch(path,token):
 req=urllib.request.Request('https://api.github.com/repos/'+REPO+'/actions/'+path,headers={'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28'})
 class NoRedirect(urllib.request.HTTPRedirectHandler):
  def redirect_request(self,*args,**kwargs):return None
 with urllib.request.build_opener(NoRedirect()).open(req,timeout=20) as r:
  raw=r.read(1024**2+1);check(len(raw)<=1024**2,'Metadata too large');return json.loads(raw)

def artifact():
 token=os.environ.get('PUBLIC_ARTIFACT_READ_TOKEN','');check(token,'Missing read-only artifact token')
 run=fetch(f'runs/{RUN}',token);a=fetch(f'artifacts/{ARTIFACT}',token)
 check(run['id']==RUN and run['head_sha']==COMMIT and run['head_branch']=='research/full-public-compiler-cache-20270102' and run['event']=='push' and run['run_attempt']==1 and run['status']=='completed' and run['conclusion']=='success' and run['repository']['id']==run['head_repository']['id']==1400738910,'Wrong prior successful research run')
 check(a['id']==ARTIFACT and a['name']=='full-public-compiler-cache-53280846383-1' and a['size_in_bytes']==41436782 and a['digest']=='sha256:'+SHA and a['expired'] is False and a['expires_at']==EXPIRES,'Wrong or stale immutable public artifact')
 w=a['workflow_run'];check(w['id']==RUN and w['head_sha']==COMMIT and w['head_branch']=='research/full-public-compiler-cache-20270102' and w['repository_id']==w['head_repository_id']==1400738910,'Wrong public artifact source')
 check(datetime.datetime.fromisoformat(EXPIRES.replace('Z','+00:00'))-datetime.datetime.now(datetime.timezone.utc)>=datetime.timedelta(minutes=45),'Public checkpoint expiry too close')
 stage=fetch('runs/53282753085',token)
 check(stage['head_sha']=='b359edd5a4aa19856d2f148e9a40b4c6f5b5a1fa' and stage['run_attempt']==1 and stage['conclusion']=='success' and stage['event']=='push' and stage['status']=='completed','Stage A prior exact proof not successful')
 print('Exact prior public checkpoint metadata and expiry admitted; exact Stage A prior success admitted.')
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('mode',choices=('parent','artifact'));p.add_argument('--lock',type=P);a=p.parse_args();parent(json.loads(a.lock.read_text())) if a.mode=='parent' else artifact()
