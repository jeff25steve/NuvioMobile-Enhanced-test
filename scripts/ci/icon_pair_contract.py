"""Paired clean Full icon-subset research invariants, not production eligibility."""
import hashlib,json,pathlib,re,stat,uuid,zipfile
P=pathlib.Path
OFF_GRAPH=[":androidApp:assembleFullBenchmarkRelease",":androidApp:buildCMakeRelWithDebInfo[arm64-v8a]",":androidApp:buildRust",":androidApp:buildUsenetarm64v8a",":androidApp:buildUsenetarmeabiv7a",":androidApp:buildUsenetx86",":androidApp:buildUsenetx8664",":androidApp:checkFullBenchmarkReleaseAarMetadata",":androidApp:checkFullBenchmarkReleaseDuplicateClasses",":androidApp:collectFullBenchmarkReleaseDependencies",":androidApp:compileFullBenchmarkReleaseArtProfile",":androidApp:compileFullBenchmarkReleaseJavaWithJavac",":androidApp:compileFullBenchmarkReleaseKotlin",":androidApp:compileFullBenchmarkReleaseNavigationResources",":androidApp:compressFullBenchmarkReleaseAssets",":androidApp:compressFullBenchmarkReleaseJavaRes",":androidApp:configureCMakeRelWithDebInfo[arm64-v8a]",":androidApp:convertShrunkResourcesToBinaryFullBenchmarkRelease",":androidApp:createFullBenchmarkReleaseApkListingFileRedirect",":androidApp:createFullBenchmarkReleaseCompatibleScreenManifests",":androidApp:expandFullBenchmarkReleaseArtProfileWildcards",":androidApp:expandFullBenchmarkReleaseL8ArtProfileWildcards",":androidApp:extractDeepLinksFullBenchmarkRelease",":androidApp:extractFullBenchmarkReleaseNativeSymbolTables",":androidApp:extractFullBenchmarkReleaseVersionControlInfo",":androidApp:extractProguardFiles",":androidApp:generateFullBenchmarkReleaseAssets",":androidApp:generateFullBenchmarkReleaseRFile",":androidApp:generateFullBenchmarkReleaseResources",":androidApp:generatePackageAppVersionBackend",":androidApp:generateSentryBuildTimeOptionsFullBenchmarkRelease",":androidApp:generateSentryProguardUuidFullBenchmarkRelease",":androidApp:injectSentryDebugMetaPropertiesIntoAssetsFullBenchmarkRelease",":androidApp:javaPreCompileFullBenchmarkRelease",":androidApp:l8DexDesugarLibFullBenchmarkRelease",":androidApp:mapFullBenchmarkReleaseSourceSetPaths",":androidApp:mergeFullBenchmarkReleaseArtProfile",":androidApp:mergeFullBenchmarkReleaseAssets",":androidApp:mergeFullBenchmarkReleaseComposeMapping",":androidApp:mergeFullBenchmarkReleaseGeneratedProguardFiles",":androidApp:mergeFullBenchmarkReleaseJavaResource",":androidApp:mergeFullBenchmarkReleaseJniLibFolders",":androidApp:mergeFullBenchmarkReleaseNativeDebugMetadata",":androidApp:mergeFullBenchmarkReleaseNativeLibs",":androidApp:mergeFullBenchmarkReleaseResources",":androidApp:mergeFullBenchmarkReleaseStartupProfile",":androidApp:minifyFullBenchmarkReleaseWithR8",":androidApp:optimizeFullBenchmarkReleaseResources",":androidApp:packageFullBenchmarkRelease",":androidApp:packageFullBenchmarkReleaseResources",":androidApp:parseFullBenchmarkReleaseLocalResources",":androidApp:parseSentryManifestMetadataFullBenchmarkRelease",":androidApp:preBuild",":androidApp:preFullBenchmarkReleaseBuild",":androidApp:prePlaystoreNonMinifiedReleaseBuild",":androidApp:processFullBenchmarkReleaseMainManifest",":androidApp:processFullBenchmarkReleaseManifest",":androidApp:processFullBenchmarkReleaseManifestForPackage",":androidApp:processFullBenchmarkReleaseNavigationResources",":androidApp:processFullBenchmarkReleaseResources",":androidApp:produceFullBenchmarkReleaseComposeMapping",":androidApp:reportFullBenchmarkReleaseComposeMappingErrors",":androidApp:resolveSentryClassAvailabilityFullBenchmarkRelease",":androidApp:sdkFullBenchmarkReleaseDependencyData",":androidApp:stripFullBenchmarkReleaseDebugSymbols",":androidApp:transformFullBenchmarkReleaseClassesWithAsm",":androidApp:uploadSentryProguardMappingsFullBenchmarkRelease",":androidApp:validateSigningFullBenchmarkRelease",":androidApp:writeFullBenchmarkReleaseAppMetadata",":androidApp:writeFullBenchmarkReleaseSigningConfigVersions",":baselineProfile:assembleFullBenchmarkRelease",":baselineProfile:checkFullBenchmarkReleaseAarMetadata",":baselineProfile:checkFullBenchmarkReleaseDuplicateClasses",":baselineProfile:checkTestedAppObfuscationFullBenchmarkRelease",":baselineProfile:compileFullBenchmarkReleaseJavaWithJavac",":baselineProfile:compileFullBenchmarkReleaseKotlin",":baselineProfile:compileFullBenchmarkReleaseNavigationResources",":baselineProfile:compressFullBenchmarkReleaseAssets",":baselineProfile:compressFullBenchmarkReleaseJavaRes",":baselineProfile:createFullBenchmarkReleaseApkListingFileRedirect",":baselineProfile:desugarFullBenchmarkReleaseFileDependencies",":baselineProfile:dexBuilderFullBenchmarkRelease",":baselineProfile:generateFullBenchmarkReleaseAssets",":baselineProfile:generateFullBenchmarkReleaseGlobalSynthetics",":baselineProfile:generateFullBenchmarkReleaseRFile",":baselineProfile:generateFullBenchmarkReleaseResources",":baselineProfile:javaPreCompileFullBenchmarkRelease",":baselineProfile:mapFullBenchmarkReleaseSourceSetPaths",":baselineProfile:mergeExtDexFullBenchmarkRelease",":baselineProfile:mergeFullBenchmarkReleaseAssets",":baselineProfile:mergeFullBenchmarkReleaseJavaResource",":baselineProfile:mergeFullBenchmarkReleaseJniLibFolders",":baselineProfile:mergeFullBenchmarkReleaseManifest",":baselineProfile:mergeFullBenchmarkReleaseNativeLibs",":baselineProfile:mergeFullBenchmarkReleaseResources",":baselineProfile:mergeLibDexFullBenchmarkRelease",":baselineProfile:mergeProjectDexFullBenchmarkRelease",":baselineProfile:packageFullBenchmarkRelease",":baselineProfile:packageFullBenchmarkReleaseResources",":baselineProfile:parseFullBenchmarkReleaseLocalResources",":baselineProfile:preBuild",":baselineProfile:preFullBenchmarkReleaseBuild",":baselineProfile:processFullBenchmarkReleaseManifest",":baselineProfile:processFullBenchmarkReleaseNavigationResources",":baselineProfile:processFullBenchmarkReleaseResources",":baselineProfile:stripFullBenchmarkReleaseDebugSymbols",":baselineProfile:validateSigningFullBenchmarkRelease",":baselineProfile:writeFullBenchmarkReleaseSigningConfigVersions",":composeApp:androidPreBuild",":composeApp:bundleAndroidMainClassesToCompileJar",":composeApp:bundleAndroidMainClassesToRuntimeJar",":composeApp:checkKotlinGradlePluginConfigurationErrors",":composeApp:compileAndroidMain",":composeApp:compileAndroidMainLibraryResources",":composeApp:compressAndroidMainJavaRes",":composeApp:convertXmlValueResourcesForAndroidMain",":composeApp:convertXmlValueResourcesForCommonMain",":composeApp:copyAndroidMainComposeResourcesToAndroidAssets",":composeApp:copyAndroidMainJniLibsProjectOnly",":composeApp:copyNonXmlValueResourcesForAndroidMain",":composeApp:copyNonXmlValueResourcesForCommonMain",":composeApp:downloadAudioSyncRuntime",":composeApp:exportAndroidMainConsumerProguardFiles",":composeApp:generateActualResourceCollectorsForAndroidMain",":composeApp:generateAndroidMainAssets",":composeApp:generateAndroidMainEmptyResourceFiles",":composeApp:generateAndroidMainRFile",":composeApp:generateAppVersionAbiStub",":composeApp:generateComposeResClass",":composeApp:generateExpectResourceCollectorsForCommonMain",":composeApp:generateResourceAccessorsForAndroidMain",":composeApp:generateResourceAccessorsForCommonMain",":composeApp:generateRuntimeConfigs",":composeApp:kmpPartiallyResolvedDependenciesChecker",":composeApp:mapAndroidMainSourceSetPaths",":composeApp:mergeAndroidMainAssets",":composeApp:mergeAndroidMainGeneratedProguardFiles",":composeApp:mergeAndroidMainJniLibFolders",":composeApp:mergeAndroidMainNativeLibs",":composeApp:packageAndroidMainResources",":composeApp:parseAndroidMainLocalResources",":composeApp:preAndroidMainBuild",":composeApp:prepareAndroidMainArtProfile",":composeApp:prepareComposeResourcesTaskForAndroidMain",":composeApp:prepareComposeResourcesTaskForCommonMain",":composeApp:processAndroidMainManifest",":composeApp:writeAndroidMainAarMetadata"]
MODULE=':materialIconsSubset:'
MODULE_TASKS={'extractSelectedMaterialIcons','compileAndroidMain','kmpPartiallyResolvedDependenciesChecker',
 'checkKotlinCompilerVersion','checkKotlinGradlePluginConfigurationErrors','androidPreBuild','preAndroidMainBuild',
 'generateAndroidMainEmptyResourceFiles','packageAndroidMainResources','parseAndroidMainLocalResources',
 'generateAndroidMainRFile','mergeAndroidMainJniLibFolders','mergeAndroidMainNativeLibs','copyAndroidMainJniLibsProjectOnly',
 'processAndroidMainManifest','writeAndroidMainAarMetadata','mapAndroidMainSourceSetPaths',
 'compileAndroidMainLibraryResources','generateAndroidMainAssets','mergeAndroidMainAssets',
 'mergeAndroidMainGeneratedProguardFiles','exportAndroidMainConsumerProguardFiles',
 'bundleAndroidMainClassesToRuntimeJar','bundleAndroidMainClassesToCompileJar','compressAndroidMainJavaRes',
 'prepareAndroidMainArtProfile'}
REMOVED={'org.jetbrains.compose.material:material-icons-extended:1.7.3','androidx.compose.material:material-icons-extended:1.7.6','androidx.compose.material:material-icons-extended-android:1.7.6'}
VERSION='META-INF/androidx.compose.material_material-icons-extended.version'
VERSION_BYTES=b'1.7.6\n'
SENTRY='assets/sentry-debug-meta.properties'
DEX=re.compile(r'classes(?:[2-9][0-9]*|1[0-9]+)?\.dex\Z')
MAP_HASH=re.compile(rb'# pg_map_hash: SHA-256 ([0-9a-f]{64})\r?\n\Z')
SENTRY_FORMAT=re.compile(rb'# Generated by sentry-android-gradle-plugin\nio\.sentry\.ProguardUuids=([0-9a-f-]{36})\nio\.sentry\.build-tool=gradle\n\Z')
def check(ok):
 if not ok:raise ValueError('Icon pair invariant rejected')
def graphs(off,on):
 check(type(off) is list and type(on) is list and len(off)==len(set(off)) and len(on)==len(set(on)))
 a,b=set(off),set(on);check(a==set(OFF_GRAPH) and a<=b)
 extra=b-a;check(0<len(extra)<=32 and all(p.startswith(MODULE) and p[len(MODULE):] in MODULE_TASKS for p in extra))
 check({MODULE+'compileAndroidMain',MODULE+'extractSelectedMaterialIcons'}<=extra)
 return True
def dependency_cut(off,on):
 # Keys are exact configuration roles; values contain versioned external components only.
 check(type(off) is dict and type(on) is dict and set(off)==set(on)=={'app-runtime','compose-compile'})
 removed=set()
 for key in off:
  a,b=off[key],on[key];check(type(a) is list and type(b) is list and len(a)==len(set(a)) and len(b)==len(set(b)) and 0<len(a)<=2048 and 0<len(b)<=2048)
  a,b=set(a),set(b);check(b<=a and a-b<=REMOVED);removed|=a-b
 check(removed==REMOVED)
 return True
def external_artifacts(off,on):
 # Actual resolved artifacts keyed by exact component + artifact identity and SHA256.
 check(type(off) is dict and type(on) is dict and set(off)==set(on)=={'app-runtime','compose-compile'})
 for role in off:
  a,b=off[role],on[role];check(type(a) is dict and type(b) is dict and 0<len(a)<=4096 and 0<len(b)<=4096)
  for m in (a,b):
   for k,v in m.items():
    check(type(k) is str and '|' in k and len(k)<=512 and type(v) is str and re.fullmatch('[a-f0-9]{64}',v))
  check(set(b)<=set(a) and all(a[k]==v for k,v in b.items()) and all(k.split('|',1)[0] in REMOVED for k in set(a)-set(b)))
 return True
def regular(p,cap):
 p=P(p).absolute();check(p==p.resolve(strict=True));s=p.lstat()
 check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and 0<s.st_size<=cap)
 return p
def mapping_uuid(path):
 p=regular(path,512*1024**2)
 with p.open('rb') as f:
  markers=[]
  for _ in range(20):
   line=f.readline(4097);check(len(line)<=4096)
   if not line.startswith(b'#'):break
   match=MAP_HASH.fullmatch(line)
   if line.startswith(b'# pg_map_hash:'):
    check(match is not None);markers.append((match[1],f.tell()))
  check(len(markers)==1)
  digest,offset=markers[0];f.seek(offset)
  body=hashlib.sha256();size=0
  while True:
   piece=f.read(1024**2)
   if not piece:break
   size+=len(piece);check(size<=512*1024**2);body.update(piece)
  check(size>0 and body.hexdigest().encode('ascii')==digest)
 return str(uuid.UUID(bytes=hashlib.md5(digest).digest(),version=3)).encode('ascii')
def inventory(apk,mapping=None):
 p=regular(apk,512*1024**2);rows={};total=0
 with zipfile.ZipFile(p) as z:
  infos=z.infolist();check(0<len(infos)<=20000)
  for i in infos:
   n=i.filename;check(0<len(n)<=512 and not n.startswith('/') and '\\' not in n and all(x not in ('','.','..') for x in n.split('/')) and n not in rows)
   check(not i.is_dir() and stat.S_IFMT(i.external_attr>>16) in (0,stat.S_IFREG) and not i.flag_bits&1 and i.compress_type in (zipfile.ZIP_STORED,zipfile.ZIP_DEFLATED) and 0<=i.file_size<=256*1024**2)
   total+=i.file_size;check(total<=1024**3)
   h=hashlib.sha256();read=0
   with z.open(i) as f:
    while True:
     part=f.read(1024**2)
     if not part:break
     h.update(part);read+=len(part);check(read<=i.file_size)
   check(read==i.file_size)
   rows[n]=[i.file_size,h.hexdigest(),i.compress_type,i.compress_size,i.CRC,i.flag_bits,i.external_attr]
   if n==SENTRY and mapping is not None:
    check(0<i.file_size<=4096);match=SENTRY_FORMAT.fullmatch(z.read(i));check(match is not None and match[1]==mapping_uuid(mapping))
   if n==VERSION:check(z.read(i)==VERSION_BYTES)
 if mapping is not None:check(SENTRY in rows and VERSION in rows)
 return rows
def compare_payload(off,on,off_mapping,on_mapping,off_test,on_test):
 a,b=inventory(off,off_mapping),inventory(on,on_mapping);x,y=inventory(off_test),inventory(on_test)
 check(x==y and set(a)==set(b) and 'AndroidManifest.xml' in a and 'classes.dex' in a and 'resources.arsc' in a)
 check('assets/dexopt/baseline.prof' in a and 0<a['assets/dexopt/baseline.prof'][0]<=1536*1024)
 check(any(k.startswith('lib/arm64-v8a/') and k.endswith('.so') for k in a))
 # Sole code-derived exception: exact independently mapped Sentry UUID each arm.
 # All other names, payload bytes, compression and entry metadata remain exact.
 check(all(a[k]==b[k] for k in a if k!=SENTRY))
 check(a[SENTRY][0]==b[SENTRY][0] and a[SENTRY][2]==b[SENTRY][2] and a[SENTRY][5:]==b[SENTRY][5:])
 return {'dex_equal':True,'native_equal':True,'profile_equal':True,'version_equal':True,'noncode_equal_except_mapping_uuid':True,'instrumentation_payload_equal':True,'entries':len(a),'dex_entries':sum(bool(DEX.fullmatch(k)) for k in a)}
def class_inventory(root):
 root=P(root).absolute();check(root==root.resolve(strict=True) and root.is_dir())
 rows={};total=0
 for p in root.rglob('*'):
  check(not p.is_symlink() and p==p.resolve(strict=True))
  if p.is_dir():continue
  name=p.relative_to(root).as_posix()
  check(name.endswith('.class') or name.endswith('.kotlin_module'))
  p=regular(p,8*1024**2);raw=p.read_bytes()
  check(not name.endswith('.class') or raw[:4]==b'\xca\xfe\xba\xbe')
  total+=len(raw);check(len(rows)<50000 and total<=512*1024**2)
  rows[name]=[len(raw),hashlib.sha256(raw).hexdigest()]
 check(rows)
 return rows
def compare_consumer_classes(off,on):
 check(set(off)==set(on)=={'compose','android'} and all(class_inventory(off[k])==class_inventory(on[k]) for k in off))
 return True
