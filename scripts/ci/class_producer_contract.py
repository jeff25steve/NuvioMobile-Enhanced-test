#!/usr/bin/env python3
"""Dry-only exact class-producer graph research. Never schedule optimizer/native/sign/package/host tasks."""
import argparse, importlib.util, json, os, pathlib, re, shutil, signal, subprocess, sys, time
sys.dont_write_bytecode=True
P=pathlib.Path
ROOT=P(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('dry_backend',ROOT/'scripts/ci/private-stock-package-dry.py');d=importlib.util.module_from_spec(spec);spec.loader.exec_module(d)
FULL=d.p.contract.GRAPH
TASK=':androidApp:assembleResearchClassClosureFullBenchmarkRelease'
DIRECT=sorted([':androidApp:generatePackageAppVersionBackend',':androidApp:generatePackageRuntimeConfigBackend',':androidApp:transformFullBenchmarkReleaseClassesWithAsm',':composeApp:downloadAudioSyncRuntime'])
PUBLIC_COMPILE={':composeApp:'+x for x in ('kmpPartiallyResolvedDependenciesChecker','checkKotlinGradlePluginConfigurationErrors','downloadAudioSyncRuntime','convertXmlValueResourcesForAndroidMain','copyNonXmlValueResourcesForAndroidMain','prepareComposeResourcesTaskForAndroidMain','generateResourceAccessorsForAndroidMain','convertXmlValueResourcesForCommonMain','copyNonXmlValueResourcesForCommonMain','prepareComposeResourcesTaskForCommonMain','generateResourceAccessorsForCommonMain','generateActualResourceCollectorsForAndroidMain','androidPreBuild','preAndroidMainBuild','generateAndroidMainEmptyResourceFiles','copyAndroidMainComposeResourcesToAndroidAssets','packageAndroidMainResources','parseAndroidMainLocalResources','generateAndroidMainRFile','generateAppVersionAbiStub','generateComposeResClass','generateExpectResourceCollectorsForCommonMain','generateRuntimeConfigAbiStub','compileAndroidMain')}
REQUIRED=sorted(PUBLIC_COMPILE|set(DIRECT)|{TASK})
# Known prior graph classes/resource/manifest producers only. Android resource packaging is not APK packaging.
ALLOWED=sorted(set(REQUIRED)|{':composeApp:'+x for x in ('bundleAndroidMainClassesToCompileJar','bundleAndroidMainClassesToRuntimeJar','compileAndroidMainLibraryResources','compressAndroidMainJavaRes','generateAndroidMainAssets','mapAndroidMainSourceSetPaths','mergeAndroidMainAssets','processAndroidMainManifest','writeAndroidMainAarMetadata')}|{':androidApp:'+x for x in ('checkFullBenchmarkReleaseAarMetadata','checkFullBenchmarkReleaseDuplicateClasses','compileFullBenchmarkReleaseKotlin','compileFullBenchmarkReleaseJavaWithJavac','compileFullBenchmarkReleaseNavigationResources','createFullBenchmarkReleaseCompatibleScreenManifests','extractDeepLinksFullBenchmarkRelease','generateFullBenchmarkReleaseRFile','generateFullBenchmarkReleaseResources','generateSentryBuildTimeOptionsFullBenchmarkRelease','resolveSentryClassAvailabilityFullBenchmarkRelease','javaPreCompileFullBenchmarkRelease','mapFullBenchmarkReleaseSourceSetPaths','packageFullBenchmarkReleaseResources','parseFullBenchmarkReleaseLocalResources','preBuild','preFullBenchmarkReleaseBuild','prePlaystoreNonMinifiedReleaseBuild','processFullBenchmarkReleaseMainManifest','processFullBenchmarkReleaseManifest','processFullBenchmarkReleaseManifestForPackage','processFullBenchmarkReleaseNavigationResources','processFullBenchmarkReleaseResources','produceFullBenchmarkReleaseComposeMapping','mergeFullBenchmarkReleaseComposeMapping','reportFullBenchmarkReleaseComposeMappingErrors')})
assert set(ALLOWED)-{TASK}<=set(FULL) and len(PUBLIC_COMPILE)==24 and len(DIRECT)==4
CODES={'invocation','context','source','registration','provider_type','provider_dependencies','direct_delta','audio_runtime_pin','sentry_policy','graph_inventory','graph_delta','compiler_inputs','execution_forbidden'}
STAGES=['invocation','settings','registered','provider','policy','graph','compiler_inputs']
MAX_LOG=16*1024**2

def need(ok):
 if not ok:raise ValueError('Class-producer dry graph rejected; raw logs withheld')
def indices(lines,prefix,bound):
 hits=[l.removeprefix(prefix) for l in lines if l.startswith(prefix)];need(len(hits)<=1)
 if not hits:return None
 v=hits[0];need(re.fullmatch(r'(?:[0-9]{1,3}(?:,[0-9]{1,3})*)?',v) is not None)
 items=list(map(int,v.split(','))) if v else [];need(items==sorted(set(items)) and len(items)<=bound and all(0<=i<bound for i in items));return items

def diagnostic(text,returncode):
 lines=text.splitlines();need(len(lines)<=250000)
 stages=[l.removeprefix('NUVIO_CLASS_DRY_STAGE=') for l in lines if l.startswith('NUVIO_CLASS_DRY_STAGE=')];need(stages==STAGES[:len(stages)])
 rejects=[l.removeprefix('NUVIO_CLASS_DRY_REJECT=') for l in lines if l.startswith('NUVIO_CLASS_DRY_REJECT=')];need(len(rejects)<=1 and set(rejects)<=CODES)
 actual=indices(lines,'NUVIO_CLASS_DRY_ACTUAL=',len(FULL));direct=indices(lines,'NUVIO_CLASS_DRY_DIRECT=',len(FULL));missing=indices(lines,'NUVIO_CLASS_DRY_MISSING=',len(FULL));extra=indices(lines,'NUVIO_CLASS_DRY_EXTRA_KNOWN=',len(FULL));unknown=[m[1] for l in lines if (m:=re.fullmatch(r'NUVIO_CLASS_DRY_EXTRA_UNKNOWN=([0-9a-f]{64})',l))];need(len(unknown)<=32 and len(set(unknown))==len(unknown))
 tasks=[FULL[i] for i in (actual or [])];deps=[FULL[i] for i in (direct or [])]
 report={'stage':stages[-1] if stages else 'before_invocation','code':rejects[0] if rejects else ('none' if returncode==0 else 'configuration_or_process_failure'),'class_tasks':tasks,'direct_provider_tasks':deps,'missing_required':[FULL[i] for i in (missing or [])],'extra_known':[FULL[i] for i in (extra or [])],'extra_unknown_hashes':unknown,'actual_class_execution':False}
 if returncode==0:
  need(not rejects and stages==STAGES and direct is not None and deps==DIRECT and actual is not None and missing==[] and extra==[] and not unknown)
  all_tasks=tasks+[TASK];need(set(REQUIRED)<=set(all_tasks)<=set(ALLOWED) and len(all_tasks)==len(set(all_tasks)))
  skipped=[l[:-8] for l in lines if l.startswith(':') and l.endswith(' SKIPPED')];need(sorted(skipped)==sorted(all_tasks));d.actual_task_ledger(lines)
 return report

def main():
 args=argparse.ArgumentParser();args.add_argument('--root',type=P,required=True);args.add_argument('--scratch',type=P,required=True);a=args.parse_args();os.umask(0o077)
 root=a.root.resolve(strict=True);scratch=a.scratch.resolve(strict=True);need(scratch==P(os.environ['RUNNER_TEMP']).resolve()/'nuvio-stock-package-dry')
 driver=d.p.private.load_driver(root);d.p.private.admit_source(root,driver);transport=driver.canonical(scratch/'transport');driver.install_media(root,transport);shutil.rmtree(transport);need(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport))
 env,_=driver.tool_environment(root,scratch)
 runner_bin=P('/home/runner/.cargo/bin');rustup=P('/home/runner/.rustup');cargo=scratch/'cargo';cargo.mkdir(mode=0o700);(cargo/'bin').mkdir(mode=0o700)
 need((runner_bin/'cargo').is_file() and (runner_bin/'rustup').is_file() and (runner_bin/'rustc').is_file() and rustup.is_dir());env.update(CARGO_HOME=str(cargo),RUSTUP_HOME=str(rustup),PATH=str(cargo/'bin')+':'+str(runner_bin)+':'+env['PATH'])
 sdk=P(env['ANDROID_HOME']);need((sdk/'ndk/28.2.13676358/source.properties').is_file() and (sdk/'cmake/3.22.1/bin/cmake').is_file())
 d.create_fixture(root,'a')
 try:
  guard=ROOT/'scripts/gradle/class-producer-dry.init.gradle';contract=json.dumps({'full':FULL,'direct':DIRECT,'required':REQUIRED,'allowed':ALLOWED},separators=(',',':'))
  argv=[str(root/'gradlew'),*d.p.private.aligned_private_flags(driver.FLAGS),'--dry-run','--project-cache-dir',str(scratch/'project'),'-I',str(guard),f'-Dnuvio.package.root={root}',f'-Dnuvio.package.project={scratch/"project"}',f'-Dnuvio.classProducer.contract={contract}',TASK]
  log=scratch/'class-producer-dry.log';started=time.monotonic()
  with log.open('xb') as out:
   proc=subprocess.Popen(argv,cwd=root,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
   def cancel(_signum,_frame):raise KeyboardInterrupt('Class producer dry cancelled')
   signal.signal(signal.SIGTERM,cancel);signal.signal(signal.SIGINT,cancel)
   try:
    while proc.poll() is None:need(time.monotonic()-started<=600 and log.stat().st_size<=MAX_LOG);time.sleep(.25)
   finally:
    if proc.poll() is None:
     os.killpg(proc.pid,signal.SIGTERM)
     try:proc.wait(15)
     except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
  need(log.stat().st_size<=MAX_LOG);result=diagnostic(driver.regular(log,MAX_LOG).read_text(encoding='utf-8'),proc.returncode)
  print('SYNTHETIC CLASS PRODUCER DRY DIAGNOSTIC '+json.dumps(result,sort_keys=True,separators=(',',':')),flush=True)
  d.verify_fixture(root,'a');need(not os.path.lexists(scratch/'cache') and not os.path.lexists(transport) and not (P(env['ANDROID_USER_HOME'])/'debug.keystore').exists() and not (root/'composeApp/build/classes/kotlin/android/main').exists() and not (root/'androidApp/build/generated/runtime-config-abi-v1/package/backend.jar').exists() and not list((root/'androidApp/build/outputs').rglob('*.apk')))
  need(proc.returncode==0);print('SYNTHETIC CLASS PRODUCER DRY GRAPH PASS: no app task execution. Independent actual class-producer qualification required.',flush=True)
 finally:(root/'local.properties').unlink(missing_ok=True)
if __name__=='__main__':main()
