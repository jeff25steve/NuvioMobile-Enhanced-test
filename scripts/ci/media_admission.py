"""Pure verification of two exact public Media3 artifacts from a protected run.
No network, secrets, Gradle cache, or executable state is admitted here.
"""
import hashlib,pathlib,stat,zipfile,re,datetime
P=pathlib.Path
HEX=re.compile(r'[0-9a-f]{64}\Z')
CAP_ZIP=8*1024**2
CAP_MEMBER=8*1024**2
CAP_TOTAL=16*1024**2
GAV=P('androidx/media3/media3-exoplayer/1.11.1')
def require(ok,message):
 if not ok: raise ValueError(message)
def validate_metadata(lock,run,artifact,kind,now=None):
 a=lock['artifacts'][kind]
 require(type(run.get('id')) is int and run['id']==lock['run'] and run.get('run_attempt')==lock['attempt'] and run.get('head_sha')==lock['head'] and run.get('workflow_id')==lock['workflow_id'],'Wrong protected source run')
 require(run.get('head_branch')=='main-build-testing' and run.get('event')=='push' and run.get('status')=='completed' and run.get('conclusion')=='success','Source protected run did not succeed')
 require(run.get('repository',{}).get('id')==run.get('head_repository',{}).get('id')==lock['repository_id'],'Wrong source repository')
 require(artifact.get('id')==a['id'] and artifact.get('name')==a['name'] and artifact.get('size_in_bytes')==a['bytes'] and artifact.get('digest')=='sha256:'+a['sha256'] and artifact.get('expired') is False,'Wrong or expired public artifact')
 expiry=a.get('expires_at'); require(type(expiry) is str and artifact.get('expires_at')==expiry and re.fullmatch(r'\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z',expiry),'Wrong expiry lease')
 deadline=datetime.datetime.fromisoformat(expiry.replace('Z','+00:00')); now=now or datetime.datetime.now(datetime.timezone.utc)
 require(deadline-now>=datetime.timedelta(minutes=45),'Public media artifact expiry is too close; refresh exact lock')
 w=artifact.get('workflow_run',{});require(w.get('id')==lock['run'] and w.get('head_sha')==lock['head'] and w.get('head_branch')=='main-build-testing' and w.get('repository_id')==w.get('head_repository_id')==lock['repository_id'],'Artifact not from trusted run')
def validate_archive(path,lock,hashes):
 path=P(path).absolute();require(path==path.resolve() and path.is_file(),'Noncanonical archive');a=path.lstat();require(stat.S_ISREG(a.st_mode) and a.st_nlink==1 and type(lock['bytes']) is int and 0<a.st_size==lock['bytes']<=CAP_ZIP,'Archive size')
 require(HEX.fullmatch(lock['sha256']) and hashlib.sha256(path.read_bytes()).hexdigest()==lock['sha256'],'Archive digest')
 require(0<len(hashes)<=4 and all(P(n).name==n and HEX.fullmatch(h) for n,h in hashes.items()),'Expected public file contract')
 with zipfile.ZipFile(path) as z:
  infos=z.infolist();names=[i.filename for i in infos];require(len(names)==len(set(names))==len(hashes) and set(names)==set(hashes),'Unexpected ZIP inventory')
  require(sum(i.file_size for i in infos)<=CAP_TOTAL,'Expanded ZIP bound')
  result={}
  for i in infos:
   m=i.external_attr>>16;require(not i.is_dir() and (stat.S_IFMT(m) in (0,stat.S_IFREG)) and 0<i.file_size<=CAP_MEMBER and i.compress_type in (zipfile.ZIP_STORED,zipfile.ZIP_DEFLATED) and i.flag_bits&1==0,'Unexpected member type/size')
   with z.open(i) as stream:data=stream.read(CAP_MEMBER+1)
   require(len(data)==i.file_size and hashlib.sha256(data).hexdigest()==hashes[i.filename],'Public member digest')
   result[i.filename]=data
 return result
def materialize_public(transport,ui_zip,exo_zip,lock,ui_hashes,exo_hashes):
 transport=P(transport).absolute();require(transport==transport.resolve() and not transport.exists() and not transport.is_symlink(),'Transport already exists or linked')
 require(set(ui_hashes)=={'media3-ui-1.11.1.aar'} and len(exo_hashes)==4,'Only exact public media admitted')
 ui=validate_archive(ui_zip,lock['artifacts']['ui'],ui_hashes);exo=validate_archive(exo_zip,lock['artifacts']['exo'],exo_hashes)
 transport.mkdir(mode=0o700)
 ui_path=transport/'media/ui.aar';ui_path.parent.mkdir(mode=0o700)
 with ui_path.open('xb') as f:f.write(ui['media3-ui-1.11.1.aar'])
 out=transport/'media/exo'/GAV;out.mkdir(parents=True,mode=0o700)
 for name,data in exo.items():
  with (out/name).open('xb') as f:f.write(data)
 return transport
