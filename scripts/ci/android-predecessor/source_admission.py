"""Read-only exact protected parent and isolated one-push research capsule admission."""
import os,re,subprocess
from pathlib import Path
REPO='jeff25steve/NuvioMobile-Enhanced-test'
REF='refs/heads/research/android-public-predecessor-leaf-20270102'
BASE='5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5'
BASE_TREE='5299bfe541abe41c99779e9d6f7d9fa228283c02'
PATHS={
 '.github/workflows/research-public-android-predecessor.yml',
 'scripts/ci/android-predecessor/android_predecessor.py',
 'scripts/ci/android-predecessor/donor-lock.json',
 'scripts/ci/android-predecessor/download.py',
 'scripts/ci/android-predecessor/source_admission.py',
 'scripts/tests/test-public-android-predecessor.py',
}
HEX=re.compile('[0-9a-f]{40}\\Z')
def require(ok,message):
 if not ok:raise ValueError(message)
def git(root,*args):
 env={k:os.environ[k] for k in ('PATH','HOME','LANG','LC_ALL') if k in os.environ}
 env.update(GIT_CONFIG_NOSYSTEM='1',GIT_CONFIG_GLOBAL='/dev/null',GIT_TERMINAL_PROMPT='0')
 return subprocess.check_output(['git','-c','core.fsmonitor=false','-c','core.hooksPath=/dev/null','-c','http.extraHeader=','-C',str(root),*args],env=env,stderr=subprocess.DEVNULL,timeout=40)
def leaves(root,ref):
 raw=git(root,'ls-tree','-r','-z',ref);require(0<len(raw)<8*1024**2,'Tracked tree inventory bound');out={}
 for row in raw.split(b'\0'):
  if not row:continue
  left,path=row.split(b'\t',1);mode,kind,digest=left.decode('ascii').split(' ');path=path.decode('utf-8','strict')
  require(path not in out and HEX.fullmatch(digest) and kind in ('blob','commit'),'Invalid tracked tree leaf');out[path]=(mode,digest)
 require(0<len(out)<20000,'Tracked leaf count bound');return out
def check_delta(old,new):
 require(not (PATHS & set(old)) and all(new.get(p,(None,))[0]=='100644' for p in PATHS),'Capsule additions must be new regular files')
 require({k:v for k,v in new.items() if k not in PATHS}==old,'Unexpected protected source change')
def admit_control(root=None):
 require(os.environ.get('GITHUB_REPOSITORY')==REPO and os.environ.get('GITHUB_REF')==REF and os.environ.get('GITHUB_EVENT_NAME')=='push' and os.environ.get('GITHUB_RUN_ATTEMPT')=='1','Isolated first-attempt research push only')
 event=os.environ.get('GITHUB_SHA','');require(HEX.fullmatch(event),'Missing exact event identity')
 workspace=Path(os.environ['GITHUB_WORKSPACE']).absolute();require(workspace==workspace.resolve(),'Noncanonical workspace')
 root=Path(root or workspace/'control').absolute();require(root==workspace/'control' and root==root.resolve(strict=True),'Unexpected control checkout')
 require(git(root,'rev-parse','HEAD').decode().strip()==event and git(root,'rev-parse',BASE+'^{tree}').decode().strip()==BASE_TREE,'Control event or protected parent tree mismatch')
 parents=[x[7:] for x in git(root,'cat-file','-p',event).decode().split('\n\n',1)[0].splitlines() if x.startswith('parent ')]
 require(parents==[BASE],'Capsule not sole exact protected child')
 require(not git(root,'status','--porcelain=v1','-z','--untracked-files=all') and not os.path.lexists(root/'local.properties'),'Control source or local properties changed')
 check_delta(leaves(root,BASE),leaves(root,event))
 require(git(root,'remote','get-url','origin').decode().strip() in ('https://github.com/'+REPO,'https://github.com/'+REPO+'.git'),'Unexpected public repository origin')
 live=git(root,'ls-remote','--exit-code','origin','refs/heads/main-build-testing').decode().splitlines()
 require(live==[BASE+'\trefs/heads/main-build-testing'],'Protected parent moved; reattest rather than proceed')
 return root
if __name__=='__main__':
 admit_control();print('Exact protected parent and six-path research capsule admitted.')
