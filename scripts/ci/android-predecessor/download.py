"""Download only the exact successful public donor; never forward token to storage or compiler."""
import datetime,hashlib,json,os,pathlib,re,stat,sys,time,urllib.error,urllib.parse,urllib.request,zipfile
sys.dont_write_bytecode=True
from source_admission import admit_control, require, REPO
from android_predecessor import PUBLISHED_DONOR,DONOR_BYTES,DONOR_CACHE_SHA,DONOR_RECEIPT,EVENT,RUN,ATTEMPT
API='https://api.github.com/repos/'+REPO+'/actions/'
WORKFLOW=477691490
REPOSITORY_ID=1400738910
DONOR_REF='research/full-public-stock-cache-20270102'
NAME='full-public-stock-cache-53285344156-1'
EXPIRY='2027-01-03T10:40:05Z'
MEMBERS={
 'proof.json':PUBLISHED_DONOR['proofSha256'], 'cache.json':DONOR_RECEIPT, 'cache.zip':DONOR_CACHE_SHA,
 'media/ui.aar':'95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab',
 **{'media/exo/androidx/media3/media3-exoplayer/1.11.1/'+n:h for n,h in {
 'media3-exoplayer-1.11.1.aar':'da399ad3d6fc3ea51f456aba9537807e27732c6ab69778e81d065ad52176b7c5',
 'media3-exoplayer-1.11.1.pom':'f540fd426f3ed2cf58792fad094052876817d764f88b2a072e530105dfe9d797',
 'media3-exoplayer-1.11.1.module':'9663cff9afce1d32a45ec3733c3bf2090252fff6f3a45a32bc26e9190a59c517',
 'media3-exoplayer-1.11.1-sources.jar':'201d1c5a9ad4956eb087a63b2bf52202b99205fc36c626220948affbc3f1d162'}.items()},
}
class NoRedirect(urllib.request.HTTPRedirectHandler):
 def redirect_request(self,*args,**kwargs):return None
OPENER=urllib.request.build_opener(NoRedirect())
def headers(token):return {'Authorization':'Bearer '+token,'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28','User-Agent':'Nuvio-public-android-predecessor'}
def fetch_metadata(path,token):
 with OPENER.open(urllib.request.Request(API+path,headers=headers(token)),timeout=30) as r:
  require(r.status==200,'GitHub metadata request unsuccessful');raw=r.read(1024**2+1);require(len(raw)<=1024**2,'GitHub metadata bound');return json.loads(raw)
def validate_metadata(run,artifact,now=None):
 require(run.get('id')==int(RUN) and run.get('run_attempt')==int(ATTEMPT) and run.get('workflow_id')==WORKFLOW and run.get('head_sha')==EVENT and run.get('head_branch')==DONOR_REF and run.get('event')=='push' and run.get('status')=='completed' and run.get('conclusion')=='success','Wrong or unsuccessful public donor run')
 require(run.get('repository',{}).get('id')==run.get('head_repository',{}).get('id')==REPOSITORY_ID,'Wrong donor repository')
 require(artifact.get('id')==PUBLISHED_DONOR['artifactId'] and artifact.get('name')==NAME and artifact.get('size_in_bytes')==DONOR_BYTES and artifact.get('digest')=='sha256:'+PUBLISHED_DONOR['artifactSha256'] and artifact.get('expired') is False and artifact.get('expires_at')==EXPIRY,'Wrong or expired public donor artifact')
 w=artifact.get('workflow_run',{});require(w.get('id')==int(RUN) and w.get('head_sha')==EVENT and w.get('head_branch')==DONOR_REF and w.get('repository_id')==w.get('head_repository_id')==REPOSITORY_ID,'Artifact is not from exact public donor run')
 deadline=datetime.datetime.fromisoformat(EXPIRY.replace('Z','+00:00'));now=now or datetime.datetime.now(datetime.timezone.utc);require(deadline-now>=datetime.timedelta(minutes=45),'Public donor expiry lease too close')
def storage_url(url):
 u=urllib.parse.urlsplit(url);host=(u.hostname or '').lower();require(u.scheme=='https' and u.username is None and u.password is None and not u.fragment and u.port in (None,443) and any(host.endswith(s) and len(host)>len(s) for s in ('.blob.core.windows.net','.actions.githubusercontent.com','.githubusercontent.com')),'Unexpected GitHub artifact storage redirect');return url
def download(raw,token):
 req=urllib.request.Request(API+f'artifacts/{PUBLISHED_DONOR["artifactId"]}/zip',headers=headers(token))
 try:
  with OPENER.open(req,timeout=30):raise ValueError('Expected GitHub temporary redirect')
 except urllib.error.HTTPError as e:
  require(e.code in (302,303,307),'Artifact redirect unavailable');destination=storage_url(e.headers.get('Location',''));e.close()
 # New request, no Authorization, cookie, caller headers or redirects.
 h=hashlib.sha256();n=0
 with OPENER.open(urllib.request.Request(destination),timeout=90) as r,raw.open('xb') as f:
  require(r.status==200,'Artifact download unsuccessful')
  while True:
   chunk=r.read(1024**2)
   if not chunk:break
   n+=len(chunk);require(n<=DONOR_BYTES,'Artifact transfer byte bound');h.update(chunk);f.write(chunk)
 require(n==DONOR_BYTES and h.hexdigest()==PUBLISHED_DONOR['artifactSha256'],'Raw public artifact bytes/SHA mismatch')
def extract(raw,transport,expected=MEMBERS):
 require(raw==raw.resolve(strict=True) and stat.S_ISREG(raw.lstat().st_mode) and raw.lstat().st_nlink==1 and not os.path.lexists(transport),'Invalid public transport inputs')
 with zipfile.ZipFile(raw) as z:
  rows=z.infolist();names=[x.filename for x in rows];require(len(names)==len(set(names))==len(expected) and set(names)==set(expected) and sum(x.file_size for x in rows)<=64*1024**2,'Unexpected public outer ZIP inventory/extent')
  transport.mkdir(mode=0o700)
  for x in rows:
   p=pathlib.PurePosixPath(x.filename);require(not p.is_absolute() and '..' not in p.parts and not x.is_dir() and stat.S_IFMT(x.external_attr>>16) in (0,stat.S_IFREG) and x.flag_bits&1==0 and x.compress_type in (zipfile.ZIP_STORED,zipfile.ZIP_DEFLATED) and 0<x.file_size<=64*1024**2,'Invalid public ZIP member')
   dest=transport.joinpath(*p.parts);dest.parent.mkdir(mode=0o700,parents=True,exist_ok=True)
   h=hashlib.sha256();n=0
   with z.open(x) as f,dest.open('xb') as out:
    while True:
     chunk=f.read(1024**2)
     if not chunk:break
     n+=len(chunk);require(n<=x.file_size,'Public ZIP member expansion bound');h.update(chunk);out.write(chunk)
   require(n==x.file_size and h.hexdigest()==expected[x.filename],'Public ZIP member bytes/SHA mismatch')
def main():
 os.umask(0o077);token=os.environ.pop('PUBLIC_ARTIFACT_READ_TOKEN','');require(bool(token),'Missing scoped artifact read authorization')
 control=admit_control();lock=json.loads((control/'scripts/ci/android-predecessor/donor-lock.json').read_text());require(lock==PUBLISHED_DONOR,'Donor lock drift')
 root=pathlib.Path(os.environ['RUNNER_TEMP']).absolute();require(root==root.resolve(strict=True),'Unexpected runner temporary root');root=root/'nuvio-public-android-predecessor';require(not os.path.lexists(root),'Prior research download exists');root.mkdir(mode=0o700)
 start=time.monotonic();run=fetch_metadata(f'runs/{RUN}',token);artifact=fetch_metadata(f'artifacts/{PUBLISHED_DONOR["artifactId"]}',token);validate_metadata(run,artifact)
 raw=root/'donor.zip';download(raw,token);del token;extract(raw,root/'transport')
 with (root/'transfer-ms').open('x') as out:out.write(str(round((time.monotonic()-start)*1000))+'\n')
 print('Exact successful public donor artifact downloaded and verified; no credential forwarded to storage.')
if __name__=='__main__':
 try:main()
 except Exception:
  # Never echo HTTP redirect URLs, temporary storage signatures, headers or tokens.
  print('Public donor download/admission rejected.',file=sys.stderr);raise SystemExit(1)
