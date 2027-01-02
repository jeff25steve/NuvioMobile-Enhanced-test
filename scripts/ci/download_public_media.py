"""Hosted pilot adapter. The token stays in this process, never the compiler environment."""
import argparse,json,os,pathlib,re,urllib.error,urllib.parse,urllib.request,shutil,tempfile
from media_admission import validate_metadata,materialize_public,require,CAP_ZIP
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
def main():
 p=argparse.ArgumentParser();p.add_argument('--lock',required=True,type=pathlib.Path);p.add_argument('--temp',required=True,type=pathlib.Path);a=p.parse_args();token=os.environ.get('PUBLIC_ARTIFACT_READ_TOKEN','');require(token and os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')=='refs/heads/research/full-public-compiler-cache-20270102' and os.environ.get('GITHUB_EVENT_NAME')=='push','Unauthorized public research transport')
 lock=json.loads(a.lock.read_text());require(lock['attempt']==1 and lock['repository_id']==1400738910 and lock['workflow_id']==418653248,'Wrong research lock');root=a.temp.absolute();require(root==pathlib.Path(os.environ['RUNNER_TEMP']).absolute() and root==root.resolve() and root.is_dir(),'Wrong research temporary directory');run=fetch_metadata(f'runs/{lock["run"]}',token)
 with tempfile.TemporaryDirectory(prefix='public-media-raw-',dir=root) as d:
  d=pathlib.Path(d)
  for kind in ('ui','exo'):
   a=lock['artifacts'][kind];metadata=fetch_metadata(f'artifacts/{a["id"]}',token);validate_metadata(lock,run,metadata,kind);download(a['id'],d/f'{kind}.zip',token,a['bytes'])
  out=root/'full-public-validated-inputs';materialize_public(out,d/'ui.zip',d/'exo.zip',lock,UI,EXO)
  ui=root/'full-public-media3-ui.aar';exo=root/'full-public-official-exoplayer';require(not os.path.lexists(ui) and not os.path.lexists(exo),'Existing compiler media staging inputs')
  shutil.move(out/'media/ui.aar',ui);shutil.move(out/'media/exo',exo)
 print('Exact public Media3 input artifacts validated; no private data admitted.')
if __name__=='__main__':main()
