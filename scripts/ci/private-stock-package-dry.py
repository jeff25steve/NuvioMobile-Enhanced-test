#!/usr/bin/env python3
"""Bounded graph-only diagnostic for prior synthetic package failure. No compiler cache restore."""
import argparse, importlib.util, json, os, pathlib, re, shutil, signal, stat, subprocess, sys, time
sys.dont_write_bytecode=True
P=pathlib.Path
ROOT=P(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('package',ROOT/'scripts/ci/private-stock-package.py')
p=importlib.util.module_from_spec(spec);spec.loader.exec_module(p)
from stage_b_contract import create_fixture,verify_fixture
from stock_invalidation import MARKER, LIMIT, MAX_LINE, diagnose
CATEGORIES={'invocation','context','source','graph_inventory','graph_delta','compiler_task','compiler_reference_index','compiler_incremental','compiler_input_evaluation','r8_task','sentry_extension','sentry_authorization'}|{f'sentry_property_{i}' for i in range(7)}
STAGES=['invocation','settings','compiler','sentry']
MAX_LOG=16*1024**2

def need(ok):
 if not ok: raise ValueError('Synthetic package dry diagnostic failed; raw logs withheld')

def diagnostic(text,returncode,expected):
 """Fixed vocabulary, bounded expected public task indices and hash-only unknown tasks."""
 lines=text.splitlines();need(len(lines)<=250000 and len(expected)==148 and len(set(expected))==148)
 stages=[m[1] for l in lines if (m:=re.fullmatch(r'NUVIO_PACKAGE_DRY_STAGE=([a-z_]{1,32})',l))]
 need(stages==STAGES[:len(stages)])
 rejects=[l.removeprefix('NUVIO_PACKAGE_DRY_REJECT=') for l in lines if l.startswith('NUVIO_PACKAGE_DRY_REJECT=')]
 need(len(rejects)<=1 and all(x in CATEGORIES for x in rejects))
 graphs=[m.groups() for l in lines if (m:=re.fullmatch(r'NUVIO_PACKAGE_DRY_GRAPH=([0-9]{1,3}),([0-9]{1,3}),([0-9]{1,3})',l))]
 need(len(graphs)<=1)
 missing=[int(m[1]) for l in lines if (m:=re.fullmatch(r'NUVIO_PACKAGE_DRY_MISSING=([0-9]{1,3})',l))]
 extra=[m[1] for l in lines if (m:=re.fullmatch(r'NUVIO_PACKAGE_DRY_EXTRA=([0-9a-f]{64})',l))]
 need(len(missing)+len(extra)<=32 and len(set(missing))==len(missing) and len(set(extra))==len(extra) and all(0<=i<len(expected) for i in missing))
 # A configuration failure can precede every research marker. Never echo exception or source line.
 generic=[]
 for l in lines:
  if re.search(r'(?i)\bcargo[- ]ndk\b.*(?:not found|no such command|cannot run|could not start)',l):generic.append('cargo_ndk_missing')
  if re.search(r'(?i)\b(?:Could not resolve all|Could not resolve|Could not find)\b',l):generic.append('dependency_resolution')
  if re.search(r'(?i)\b(?:NDK|CMake|SDK)\b.*(?:not found|not installed|missing|license)',l):generic.append('sdk_native_configuration')
  if re.search(r'(?i)\b(?:OutOfMemoryError|Java heap space|GC overhead limit exceeded)\b',l):generic.append('memory')
 summary={'stage':stages[-1] if stages else 'before_invocation','code':rejects[0] if rejects else ('none' if returncode==0 else 'configuration_or_process_failure'),'graph':list(map(int,graphs[0])) if graphs else [],'missing':[expected[i] for i in missing],'extra_hashes':extra,'categories':sorted(set(generic))}
 if returncode==0:
  need(not rejects and stages==STAGES and summary['graph']==[148,0,0] and not missing and not extra and lines.count('NUVIO_PACKAGE_DRY_ADMITTED=148')==1)
  bracketed={':androidApp:buildCMakeRelWithDebInfo[arm64-v8a]',':androidApp:configureCMakeRelWithDebInfo[arm64-v8a]'}
  skipped=[l[:-8] for l in lines if l.endswith(' SKIPPED') and (re.fullmatch(r':[A-Za-z0-9_:-]{1,160}',l[:-8]) or l[:-8] in bracketed)]
  need(sorted(skipped)==expected and lines.count('BUILD SUCCESSFUL')<=1)
  # Dry Gradle may print BUILD SUCCESSFUL in a timed suffix; rely process exit + exact task ledger.
  need(not any(l.startswith('> Task '+x) for x in expected for l in lines))
 return summary

def invalidation_summary(lines):
 """Future actual package attempt: known compiler reason categories only; no retry here."""
 hits=[i for i,l in enumerate(lines) if l.rstrip('\r\n')==MARKER]
 if len(hits)!=1:return ('other_unclassified',)
 i=hits[0];return diagnose(lines[i:i+LIMIT+1])

def main():
 args=argparse.ArgumentParser();args.add_argument('--root',type=P,required=True);args.add_argument('--scratch',type=P,required=True);a=args.parse_args();os.umask(0o077)
 root=a.root.resolve(strict=True);scratch=a.scratch.resolve(strict=True)
 need(scratch==P(os.environ['RUNNER_TEMP']).resolve()/'nuvio-stock-package-dry')
 d=p.private.load_driver(root);p.private.admit_source(root,d)
 transport=d.canonical(scratch/'transport');d.install_media(root,transport);shutil.rmtree(transport)
 need(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport))
 env,_=d.tool_environment(root,scratch)
 # Dry mode does not execute Rust/native tasks or require their runtime cargo plugin.
 runner_bin=P('/home/runner/.cargo/bin');rustup=P('/home/runner/.rustup');cargo=scratch/'cargo';cargo.mkdir(mode=0o700);(cargo/'bin').mkdir(mode=0o700)
 need((runner_bin/'cargo').is_file() and (runner_bin/'rustup').is_file() and (runner_bin/'rustc').is_file() and rustup.is_dir())
 env.update(CARGO_HOME=str(cargo),RUSTUP_HOME=str(rustup),PATH=str(cargo/'bin')+':'+str(runner_bin)+':'+env['PATH'])
 sdk=P(env['ANDROID_HOME']);need((sdk/'ndk/28.2.13676358/source.properties').is_file() and (sdk/'cmake/3.22.1/bin/cmake').is_file())
 p.signer(root,scratch,env)
 create_fixture(root,'a')
 try:
  guard=ROOT/'scripts/gradle/private-stock-package.init.gradle'
  argv=[str(root/'gradlew'),*p.private.aligned_private_flags(d.FLAGS),'--dry-run','--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.package.root={root}',f'-Dnuvio.package.project={scratch/"project"}',f'-Dnuvio.package.graph={json.dumps(p.contract.GRAPH,separators=(",",":"))}',*p.contract.PAIR]
  log=scratch/'package-dry.log';start=time.monotonic()
  with log.open('xb') as out:
   proc=subprocess.Popen(argv,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
   def cancel(_signum,_frame):raise KeyboardInterrupt('Synthetic package dry cancelled')
   signal.signal(signal.SIGTERM,cancel);signal.signal(signal.SIGINT,cancel)
   try:
    while proc.poll() is None:
     need(time.monotonic()-start<=600 and log.stat().st_size<=MAX_LOG);time.sleep(.25)
   finally:
    if proc.poll() is None:
     os.killpg(proc.pid,signal.SIGTERM)
     try:proc.wait(15)
     except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
  need(log.stat().st_size<=MAX_LOG)
  summary=diagnostic(d.regular(log,MAX_LOG).read_text(encoding='utf-8'),proc.returncode,p.contract.GRAPH)
  print('SYNTHETIC PACKAGE DRY DIAGNOSTIC '+json.dumps(summary,separators=(',',':'),sort_keys=True),flush=True)
  verify_fixture(root,'a');need(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport))
  need(not (root/'composeApp/build/classes/kotlin/android/main').exists() and not (root/'androidApp/build/generated/runtime-config-abi-v1/package/backend.jar').exists() and not list((root/'androidApp/build/outputs').rglob('*.apk')) and not list((root/'baselineProfile/build/outputs').rglob('*.apk')))
  need(proc.returncode==0);print('SYNTHETIC PACKAGE DRY GRAPH PASS: 148 skipped tasks; no app compiler/native/R8/package execution; independent cold history remains HOLD.',flush=True)
 finally:(root/'local.properties').unlink(missing_ok=True)
if __name__=='__main__':main()
