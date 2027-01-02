"""Research-only admission contract; never authorizes production reuse."""
import pathlib, json, zipfile, stat, hashlib
P=pathlib.Path
PAIR=(":androidApp:assembleFullBenchmarkRelease",":baselineProfile:assembleFullBenchmarkRelease")
COMPILE=":composeApp:compileAndroidMain"
R8=":androidApp:minifyFullBenchmarkReleaseWithR8"
BACKEND=":androidApp:generatePackageRuntimeConfigBackend"
CLASS="com/nuvio/app/core/build/abi/RuntimeConfigBackend.class"
GRAPH=[":androidApp:assembleFullBenchmarkRelease",":androidApp:buildCMakeRelWithDebInfo[arm64-v8a]",":androidApp:buildRust",":androidApp:buildUsenetarm64v8a",":androidApp:buildUsenetarmeabiv7a",":androidApp:buildUsenetx86",":androidApp:buildUsenetx8664",":androidApp:checkFullBenchmarkReleaseAarMetadata",":androidApp:checkFullBenchmarkReleaseDuplicateClasses",":androidApp:collectFullBenchmarkReleaseDependencies",":androidApp:compileFullBenchmarkReleaseArtProfile",":androidApp:compileFullBenchmarkReleaseJavaWithJavac",":androidApp:compileFullBenchmarkReleaseKotlin",":androidApp:compileFullBenchmarkReleaseNavigationResources",":androidApp:compressFullBenchmarkReleaseAssets",":androidApp:compressFullBenchmarkReleaseJavaRes",":androidApp:configureCMakeRelWithDebInfo[arm64-v8a]",":androidApp:convertShrunkResourcesToBinaryFullBenchmarkRelease",":androidApp:createFullBenchmarkReleaseApkListingFileRedirect",":androidApp:createFullBenchmarkReleaseCompatibleScreenManifests",":androidApp:expandFullBenchmarkReleaseArtProfileWildcards",":androidApp:expandFullBenchmarkReleaseL8ArtProfileWildcards",":androidApp:extractDeepLinksFullBenchmarkRelease",":androidApp:extractFullBenchmarkReleaseNativeSymbolTables",":androidApp:extractFullBenchmarkReleaseVersionControlInfo",":androidApp:extractProguardFiles",":androidApp:generateFullBenchmarkReleaseAssets",":androidApp:generateFullBenchmarkReleaseRFile",":androidApp:generateFullBenchmarkReleaseResources",":androidApp:generatePackageAppVersionBackend",":androidApp:generatePackageRuntimeConfigBackend",":androidApp:generateSentryBuildTimeOptionsFullBenchmarkRelease",":androidApp:generateSentryProguardUuidFullBenchmarkRelease",":androidApp:injectSentryDebugMetaPropertiesIntoAssetsFullBenchmarkRelease",":androidApp:javaPreCompileFullBenchmarkRelease",":androidApp:l8DexDesugarLibFullBenchmarkRelease",":androidApp:mapFullBenchmarkReleaseSourceSetPaths",":androidApp:mergeFullBenchmarkReleaseArtProfile",":androidApp:mergeFullBenchmarkReleaseAssets",":androidApp:mergeFullBenchmarkReleaseComposeMapping",":androidApp:mergeFullBenchmarkReleaseGeneratedProguardFiles",":androidApp:mergeFullBenchmarkReleaseJavaResource",":androidApp:mergeFullBenchmarkReleaseJniLibFolders",":androidApp:mergeFullBenchmarkReleaseNativeDebugMetadata",":androidApp:mergeFullBenchmarkReleaseNativeLibs",":androidApp:mergeFullBenchmarkReleaseResources",":androidApp:mergeFullBenchmarkReleaseStartupProfile",":androidApp:minifyFullBenchmarkReleaseWithR8",":androidApp:optimizeFullBenchmarkReleaseResources",":androidApp:packageFullBenchmarkRelease",":androidApp:packageFullBenchmarkReleaseResources",":androidApp:parseFullBenchmarkReleaseLocalResources",":androidApp:parseSentryManifestMetadataFullBenchmarkRelease",":androidApp:preBuild",":androidApp:preFullBenchmarkReleaseBuild",":androidApp:prePlaystoreNonMinifiedReleaseBuild",":androidApp:processFullBenchmarkReleaseMainManifest",":androidApp:processFullBenchmarkReleaseManifest",":androidApp:processFullBenchmarkReleaseManifestForPackage",":androidApp:processFullBenchmarkReleaseNavigationResources",":androidApp:processFullBenchmarkReleaseResources",":androidApp:produceFullBenchmarkReleaseComposeMapping",":androidApp:reportFullBenchmarkReleaseComposeMappingErrors",":androidApp:resolveSentryClassAvailabilityFullBenchmarkRelease",":androidApp:sdkFullBenchmarkReleaseDependencyData",":androidApp:stripFullBenchmarkReleaseDebugSymbols",":androidApp:transformFullBenchmarkReleaseClassesWithAsm",":androidApp:uploadSentryProguardMappingsFullBenchmarkRelease",":androidApp:validateSigningFullBenchmarkRelease",":androidApp:writeFullBenchmarkReleaseAppMetadata",":androidApp:writeFullBenchmarkReleaseSigningConfigVersions",":baselineProfile:assembleFullBenchmarkRelease",":baselineProfile:checkFullBenchmarkReleaseAarMetadata",":baselineProfile:checkFullBenchmarkReleaseDuplicateClasses",":baselineProfile:checkTestedAppObfuscationFullBenchmarkRelease",":baselineProfile:compileFullBenchmarkReleaseJavaWithJavac",":baselineProfile:compileFullBenchmarkReleaseKotlin",":baselineProfile:compileFullBenchmarkReleaseNavigationResources",":baselineProfile:compressFullBenchmarkReleaseAssets",":baselineProfile:compressFullBenchmarkReleaseJavaRes",":baselineProfile:createFullBenchmarkReleaseApkListingFileRedirect",":baselineProfile:desugarFullBenchmarkReleaseFileDependencies",":baselineProfile:dexBuilderFullBenchmarkRelease",":baselineProfile:generateFullBenchmarkReleaseAssets",":baselineProfile:generateFullBenchmarkReleaseGlobalSynthetics",":baselineProfile:generateFullBenchmarkReleaseRFile",":baselineProfile:generateFullBenchmarkReleaseResources",":baselineProfile:javaPreCompileFullBenchmarkRelease",":baselineProfile:mapFullBenchmarkReleaseSourceSetPaths",":baselineProfile:mergeExtDexFullBenchmarkRelease",":baselineProfile:mergeFullBenchmarkReleaseAssets",":baselineProfile:mergeFullBenchmarkReleaseJavaResource",":baselineProfile:mergeFullBenchmarkReleaseJniLibFolders",":baselineProfile:mergeFullBenchmarkReleaseManifest",":baselineProfile:mergeFullBenchmarkReleaseNativeLibs",":baselineProfile:mergeFullBenchmarkReleaseResources",":baselineProfile:mergeLibDexFullBenchmarkRelease",":baselineProfile:mergeProjectDexFullBenchmarkRelease",":baselineProfile:packageFullBenchmarkRelease",":baselineProfile:packageFullBenchmarkReleaseResources",":baselineProfile:parseFullBenchmarkReleaseLocalResources",":baselineProfile:preBuild",":baselineProfile:preFullBenchmarkReleaseBuild",":baselineProfile:processFullBenchmarkReleaseManifest",":baselineProfile:processFullBenchmarkReleaseNavigationResources",":baselineProfile:processFullBenchmarkReleaseResources",":baselineProfile:stripFullBenchmarkReleaseDebugSymbols",":baselineProfile:validateSigningFullBenchmarkRelease",":baselineProfile:writeFullBenchmarkReleaseSigningConfigVersions",":composeApp:androidPreBuild",":composeApp:bundleAndroidMainClassesToCompileJar",":composeApp:bundleAndroidMainClassesToRuntimeJar",":composeApp:checkKotlinGradlePluginConfigurationErrors",":composeApp:compileAndroidMain",":composeApp:compileAndroidMainLibraryResources",":composeApp:compressAndroidMainJavaRes",":composeApp:convertXmlValueResourcesForAndroidMain",":composeApp:convertXmlValueResourcesForCommonMain",":composeApp:copyAndroidMainComposeResourcesToAndroidAssets",":composeApp:copyAndroidMainJniLibsProjectOnly",":composeApp:copyNonXmlValueResourcesForAndroidMain",":composeApp:copyNonXmlValueResourcesForCommonMain",":composeApp:downloadAudioSyncRuntime",":composeApp:exportAndroidMainConsumerProguardFiles",":composeApp:generateActualResourceCollectorsForAndroidMain",":composeApp:generateAndroidMainAssets",":composeApp:generateAndroidMainEmptyResourceFiles",":composeApp:generateAndroidMainRFile",":composeApp:generateAppVersionAbiStub",":composeApp:generateComposeResClass",":composeApp:generateExpectResourceCollectorsForCommonMain",":composeApp:generateResourceAccessorsForAndroidMain",":composeApp:generateResourceAccessorsForCommonMain",":composeApp:generateRuntimeConfigAbiStub",":composeApp:kmpPartiallyResolvedDependenciesChecker",":composeApp:mapAndroidMainSourceSetPaths",":composeApp:mergeAndroidMainAssets",":composeApp:mergeAndroidMainGeneratedProguardFiles",":composeApp:mergeAndroidMainJniLibFolders",":composeApp:mergeAndroidMainNativeLibs",":composeApp:packageAndroidMainResources",":composeApp:parseAndroidMainLocalResources",":composeApp:preAndroidMainBuild",":composeApp:prepareAndroidMainArtProfile",":composeApp:prepareComposeResourcesTaskForAndroidMain",":composeApp:prepareComposeResourcesTaskForCommonMain",":composeApp:processAndroidMainManifest",":composeApp:writeAndroidMainAarMetadata"]
def check(ok):
 if not ok: raise ValueError("Synthetic package proof contract rejected")
def graph_admitted(paths):
 check(type(paths) is list and all(type(p) is str for p in paths) and len(paths)==len(set(paths)) and sorted(paths)==GRAPH)
 return True
def proof_admitted(receipt):
 check(set(receipt)=={"graph","compile","runtime_backend","r8","closure","sentry_upload","same_compiler_bytes"})
 check(graph_admitted(receipt["graph"]) and receipt["compile"]=="UP-TO-DATE" and receipt["runtime_backend"]=="EXECUTED" and receipt["r8"]=="EXECUTED" and receipt["closure"]=="EXACT_ONE_BACKEND" and receipt["sentry_upload"] is False and receipt["same_compiler_bytes"] is True)
 return True
def regular(p,cap):
 p=P(p).absolute();check(p==p.resolve(strict=True))
 s=p.lstat();check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and 0<s.st_size<=cap)
 return p
def jar_member(p,exact=False):
 p=regular(p,512*1024**2)
 with zipfile.ZipFile(p) as z:
  infos=z.infolist();check(0<len(infos)<=200000)
  hits=[x for x in infos if x.filename==CLASS]
  check(len(hits)<=1 and (not exact or len(infos)==len(hits)==1))
  if not hits:return None
  x=hits[0];check(not x.is_dir() and stat.S_IFMT(x.external_attr>>16) in (0,stat.S_IFREG) and not x.flag_bits&1 and x.compress_type in (zipfile.ZIP_STORED,zipfile.ZIP_DEFLATED) and 8<=x.file_size<=64*1024 and 0<x.compress_size<=1024**2)
  raw=z.read(x)
  check(len(raw)==x.file_size and raw[:4]==b"\xca\xfe\xba\xbe")
  return hashlib.sha256(raw).hexdigest()
def program_closure(paths,backend):
 expected=jar_member(backend,True);check(expected is not None and 0<len(paths)<=4096)
 count=0
 for root in paths:
  root=P(root).absolute();check(root==root.resolve(strict=True))
  if root.is_dir():
   p=root/CLASS
   if not p.exists() and not p.is_symlink():continue
   raw=regular(p,64*1024).read_bytes();check(len(raw)>=8 and raw[:4]==b"\xca\xfe\xba\xbe")
   got=hashlib.sha256(raw).hexdigest()
  else:got=jar_member(root)
  if got is None:continue
  check(got==expected);count+=1
 check(count==1)
 return True

def _cli():
 import sys
 check(sys.argv[1:]==["closure"])
 raw=sys.stdin.buffer.read(2*1024**2+1);check(len(raw)<=2*1024**2)
 x=json.loads(raw);check(set(x)=={"roots","backend"} and type(x["roots"]) is list and type(x["backend"]) is str and all(type(p) is str and len(p)<=4096 for p in x["roots"]))
 check(program_closure(x["roots"],x["backend"]))
 print("PACKAGE_PROGRAM_CLOSURE_PASS")
if __name__=="__main__":_cli()
