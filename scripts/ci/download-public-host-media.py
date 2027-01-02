"""Hosted pilot adapter. The token stays in this process, never the compiler environment."""
import argparse,json,os,pathlib,re,urllib.error,urllib.parse,urllib.request,shutil,tempfile
from public_host_media_admission import validate_metadata,materialize_public,require,CAP_ZIP
REPO='jeff25steve/NuvioMobile-Enhanced-test'
URL='https://api.github.com/repos/'+REPO+'/actions/'
UI={'media3-ui-1.11.1.aar':'95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab'}
EXO={'media3-exoplayer-1.11.1-sources.jar':'201d1c5a9ad4956eb087a63b2bf52202b99205fc36c626220948affbc3f1d162','media3-exoplayer-1.11.1.aar':'da399ad3d6fc3ea51f456aba9537807e27732c6ab69778e81d065ad52176b7c5','media3-exoplayer-1.11.1.module':'9663cff9afce1d32a45ec3733c3bf2090252fff6f3a45a32bc26e9190a59c517','media3-exoplayer-1.11.1.pom':'f540fd426f3ed2cf58792fad094052876817d764f88b2a072e530105dfe9d797'}
class NoRedirect(urllib.request.HTTPRedirectHandler):
 def redirect_request(self,*args,**kwargs):return None
OPENER=urllib.request.build_opener(NoRedirect())
def headers(token):
 return {'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28','User-Agent':'Nuvio-public-compiler-research'}
def fetch_metadata(path,token):
 with OPENER.open(urllib.request.Request(URL+path,headers=headers(token)),timeout=30) as r:
  require(r.status==200,'Metadata request unsuccessful');raw=r.read(1024**2+1);require(len(raw)<=1024**2,'Metadata bound');return json.loads(raw)
def validate_storage_url(url):
 u=urllib.parse.urlsplit(url); host=(u.hostname or '').lower(); require(u.scheme=='https' and u.username is None and u.password is None and u.port in (None,443) and any(host.endswith(suffix) and len(host)>len(suffix) for suffix in ('.blob.core.windows.net','.actions.githubusercontent.com','.githubusercontent.com')),'Unexpected GitHub artifact storage redirect');return url
def download(artifact_id,target,token,expected_bytes):
 require(type(artifact_id) is int and artifact_id>0 and type(expected_bytes) is int and 0<expected_bytes<=CAP_ZIP,'Artifact identity/bound')
 req=urllib.request.Request(URL+f'artifacts/{artifact_id}/zip',headers=headers(token))
 try:
  with OPENER.open(req,timeout=30) as r:raise ValueError('Expected GitHub temporary redirect')
 except urllib.error.HTTPError as e:
  require(e.code in (302,303,307),'Artifact redirect unavailable');destination=validate_storage_url(e.headers.get('Location',''));e.close()
 # Deliberately create a NEW request, no Authorization, cookie, or caller headers.
 with OPENER.open(urllib.request.Request(destination),timeout=60) as r:
  require(r.status==200,'Artifact download unsuccessful');data=r.read(expected_bytes+1);require(len(data)==expected_bytes,'Artifact byte count')
 with target.open('xb') as f:f.write(data)
# Exact public artifacts of successful protected #993. No signing/private artifact.
LOCK={"run":53284286258,"attempt":1,"head":"5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5",
 "repository_id":1400738910,"workflow_id":418653248,"artifacts":{
 "ui":{"id":18460487049,"name":"nuvio-patched-media3-ui-1.11.1","bytes":316196,"sha256":"935d3ca06c444153f2abf57ab68e35d4a3cd42d315055089d81a9b50209a724c"},
 "exo":{"id":18460159312,"name":"nuvio-official-exoplayer-1.11.1","bytes":2871013,"sha256":"fee070102979dbfb1fab0bec7f0d74d2a5548de3258a6689fe50d74547dd7648"}}}
PRIOR_HOST={"run":53294160402,"job":165045106999,"head":"1025ae87917ae761f530a8e713b423439c38c4d7",
 "base":LOCK["head"],"hostStep":"success","baselineStep":"success","qualifierStep":"failure"}
def verify_prior_host(run,job):
 require(run.get('id')==PRIOR_HOST['run'] and run.get('run_attempt')==1 and run.get('head_sha')==PRIOR_HOST['head'] and
  run.get('head_branch')=='research/public-host-tooling-witness-20270102' and run.get('workflow_id')==477759010 and
  run.get('event')=='push' and run.get('status')=='completed' and run.get('conclusion')=='failure' and run.get('path')=='.github/workflows/research-public-host-tooling-witness.yml' and
  run.get('repository',{}).get('id')==run.get('head_repository',{}).get('id')==LOCK['repository_id'],'Wrong prior host research run')
 require(job.get('id')==PRIOR_HOST['job'] and job.get('run_id')==PRIOR_HOST['run'] and job.get('run_attempt')==1 and job.get('head_sha')==PRIOR_HOST['head'] and job.get('name')=='public-host' and job.get('status')=='completed' and job.get('conclusion')=='failure','Wrong prior host job')
 steps={x.get('number'):x for x in job.get('steps',[])}
 require(len(steps)==len(job.get('steps',[])),'Duplicate prior host step')
 expected={15:('Run existing fresh Android host regression suite exactly once via public Tooling API','success'),
           16:('Summarize and enforce existing fresh host evidence','success'),
           17:('Verify exact stock entry and real CLI key without duplicate compilation','failure')}
 for number,(name,conclusion) in expected.items():
  step=steps.get(number,{})
  require(step.get('name')==name and step.get('status')=='completed' and step.get('conclusion')==conclusion,'Prior host evidence mismatch')
 return PRIOR_HOST
def main():
 token=os.environ.get('PUBLIC_ARTIFACT_READ_TOKEN','')
 require(token and os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')=='refs/heads/research/public-host-tooling-compile-20270102' and os.environ.get('GITHUB_EVENT_NAME')=='push','Unauthorized public research transport')
 os.umask(0o077)
 root=pathlib.Path(os.environ['RUNNER_TEMP']).absolute()
 require(root==root.resolve() and root.is_dir(),'Wrong research temporary directory')
 run=fetch_metadata(f'runs/{LOCK["run"]}',token)
 require(run.get('path')=='.github/workflows/android-startup-profile-benchmark.yml','Unexpected source workflow')
 prior=verify_prior_host(fetch_metadata(f'runs/{PRIOR_HOST["run"]}',token),fetch_metadata(f'jobs/{PRIOR_HOST["job"]}',token))
 with tempfile.TemporaryDirectory(prefix='public-host-media-raw-',dir=root) as d:
  d=pathlib.Path(d)
  for kind in ('ui','exo'):
   a=LOCK['artifacts'][kind];metadata=fetch_metadata(f'artifacts/{a["id"]}',token)
   validate_metadata(LOCK,run,metadata,kind);download(a['id'],d/f'{kind}.zip',token,a['bytes'])
  out=materialize_public(root/'nuvio-public-host-media',d/'ui.zip',d/'exo.zip',LOCK,UI,EXO)
  with (out/'prior-host-evidence.json').open('x') as f:json.dump(prior,f,sort_keys=True,separators=(',',':'))
 print('Exact public #993 Media3 transport and separate prior host/baseline step evidence validated.')
if __name__=='__main__':
 try:main()
 except Exception:print('PUBLIC_HOST_MEDIA=UNAVAILABLE');raise SystemExit(2)
