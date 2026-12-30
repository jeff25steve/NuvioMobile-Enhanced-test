#!/usr/bin/env python3
"""Synthetic Android ART first-access and all-key resource descriptor oracle."""
import argparse
import importlib.util
import json
import os
import pathlib
import re
import shutil
import statistics
import subprocess
import tempfile
import unittest

SPEC=importlib.util.spec_from_file_location('resource_oracle',pathlib.Path(__file__).with_name('qualify-resource-lazy-factory.py'))
ORACLE=importlib.util.module_from_spec(SPEC);SPEC.loader.exec_module(ORACLE)
APP='resourceArtProbe'
PACKAGE='com.nuvio.resourceart'
COMPONENT=PACKAGE+'/.ArtProbeInstrumentation'
VARIANTS=('original','encoded','shared')
METRICS=('resource_keys','resource_items','first_access_ns','first_access_alloc_bytes','all_keys_access_ns','all_keys_alloc_bytes')
class TrialError(RuntimeError):pass

PROBE='''@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)
package com.nuvio.resourceoracle

import android.os.Bundle
import android.os.Debug
import java.nio.ByteBuffer
import java.security.MessageDigest
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.Resource
import org.jetbrains.compose.resources.ResourceItem

/** Actual ART resource descriptor microbenchmark, not a full app startup. */
fun runArtResourceProbe(): Bundle {
    fun allocated(): Long = checkNotNull(Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull())
    val a0 = allocated()
    val t0 = System.nanoTime()
    val first = Res.string.action_back
    val firstNs = System.nanoTime() - t0
    val firstAlloc = allocated() - a0
    val a1 = allocated()
    val t1 = System.nanoTime()
    val resources = Res.allStringResources
    val allNs = System.nanoTime() - t1
    val allAlloc = allocated() - a1
    check(resources.size == 4786)
    check(resources["action_back"] === first)
    check(firstAlloc >= 0 && allAlloc >= 0)
    val md = MessageDigest.getInstance("SHA-256")
    fun add(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        md.update(ByteBuffer.allocate(4).putInt(bytes.size).array()); md.update(bytes)
    }
    fun field(owner: Class<*>, name: String) = owner.getDeclaredField(name).apply { isAccessible = true }
    val itemsField = field(Resource::class.java, "items")
    val idField = field(Resource::class.java, "id")
    val qualifierField = field(ResourceItem::class.java, "qualifiers")
    val pathField = field(ResourceItem::class.java, "path")
    val offsetField = field(ResourceItem::class.java, "offset")
    val sizeField = field(ResourceItem::class.java, "size")
    var itemCount = 0
    for ((key,resource) in resources.toSortedMap()) {
        add(key); add(idField.get(resource).toString()); add(resource.key)
        val items=itemsField.get(resource) as Set<*>
        add(items.size.toString());itemCount+=items.size
        for (item in items) {
            val qualifiers=qualifierField.get(item) as Set<*>
            add(qualifiers.size.toString())
            for (qualifier in qualifiers) { add(qualifier!!::class.java.name);add(qualifier.toString()) }
            add(pathField.get(item).toString());add(offsetField.get(item).toString());add(sizeField.get(item).toString())
        }
    }
    check(itemCount == 93637)
    val digest=md.digest().joinToString("") { "%02x".format(it) }
    return Bundle().apply {
        putString("descriptor_fingerprint",digest)
        putInt("resource_keys",resources.size)
        putInt("resource_items",itemCount)
        putLong("first_access_ns",firstNs)
        putLong("first_access_alloc_bytes",firstAlloc)
        putLong("all_keys_access_ns",allNs)
        putLong("all_keys_alloc_bytes",allAlloc)
    }
}
'''

INSTRUMENTATION='''package com.nuvio.resourceart

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import com.nuvio.resourceoracle.runArtResourceProbe

class ArtProbeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    override fun onStart() {
        try { finish(Activity.RESULT_OK,runArtResourceProbe()) }
        catch (failure: Throwable) { finish(Activity.RESULT_CANCELED,Bundle().apply { putString("failure_type",failure.javaClass.name) }) }
    }
}
'''


def make_app(root):
    app=root/APP
    if app.exists() or app.is_symlink():raise TrialError('Unexpected existing ART probe module')
    app.mkdir();settings=root/'settings.gradle.kts';settings.write_text(settings.read_text()+'\ninclude(":resourceArtProbe")\n')
    (app/'build.gradle.kts').write_text('''plugins { alias(libs.plugins.androidApplication) }
android {
    namespace = "com.nuvio.resourceart"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()
    defaultConfig {
        applicationId = "com.nuvio.resourceart"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
dependencies { implementation(project(":resourceOracle")) }
''')
    # Reflection only for the isolated descriptor oracle; product keep rules are
    # not modified. Keep qualifier JVM type names stable for exact fingerprints.
    (app/'proguard-rules.pro').write_text('''-keepclassmembers class org.jetbrains.compose.resources.Resource { *** items; *** id; }
-keepclassmembers class org.jetbrains.compose.resources.ResourceItem { *** qualifiers; *** path; *** offset; *** size; }
-keepnames class org.jetbrains.compose.resources.**
''')
    m=app/'src/main/AndroidManifest.xml';m.parent.mkdir(parents=True,exist_ok=True);m.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="Nuvio resource ART probe" />
    <instrumentation android:name=".ArtProbeInstrumentation" android:targetPackage="com.nuvio.resourceart" android:functionalTest="true" />
</manifest>\n''')
    p=app/'src/main/kotlin/com/nuvio/resourceart/ArtProbeInstrumentation.kt';p.parent.mkdir(parents=True,exist_ok=True);p.write_text(INSTRUMENTATION)
    return app


def compile_apks(root,dest):
    if os.environ.get('GITHUB_ACTIONS')!='true' or (root/'local.properties').exists() or any(name in os.environ for name in ('NUVIO_LOCAL_PROPERTIES_BASE64','LOCAL_PROPERTIES_BASE64')):raise TrialError('Expected isolated hosted synthetic checkout')
    settings=root/'settings.gradle.kts';original_settings=settings.read_bytes();created=[]
    if dest.exists() or dest.is_symlink():raise TrialError('Expected fresh isolated APK directory')
    dest.mkdir(parents=True)
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        files=ORACLE.generated(root)
        strings={str(p):v for p,v in files.items() if p.parts[0]=='commonMain' and re.fullmatch(r'String\d+\.commonMain\.kt',p.name)}
        encoded,helper,metrics=ORACLE.outline(strings)
        shared,proof=ORACLE.shared_lazy_factory(encoded)
        if helper or metrics['item_calls']!=93637 or proof['shared_lazy_initializers']!=4539:raise TrialError('Actual descriptor workload changed')
        variants={'original':files,'encoded':{**files,**{pathlib.Path(p):v for p,v in encoded.items()}},'shared':{**files,**{pathlib.Path(p):v for p,v in shared.items()}}}
        mod=ORACLE.make_module(root);created.append(mod)
        app=make_app(root);created.append(app)
        for variant in VARIANTS:
            ORACLE.write_sources(mod,variants[variant]);probe=mod/'src/androidMain/kotlin/com/nuvio/resourceoracle/ArtProbe.kt';probe.parent.mkdir(parents=True,exist_ok=True);probe.write_text(PROBE)
            ORACLE.run(root,'build_minified_art_'+variant,[f':{ORACLE.MODULE}:clean',f':{APP}:clean',f':{APP}:assembleRelease'])
            apks=list((app/'build/outputs/apk/release').glob('*.apk'))
            if len(apks)!=1 or apks[0].is_symlink() or apks[0].stat().st_size>64*1024**2:raise TrialError('Unexpected synthetic ART APK')
            shutil.copyfile(apks[0],dest/(variant+'.apk'))
            print(json.dumps({'stage':'art_probe_apk','variant':variant,'bytes':apks[0].stat().st_size},sort_keys=True),flush=True)
    finally:
        settings.write_bytes(original_settings)
        for p in reversed(created):
            if p.is_dir() and not p.is_symlink():shutil.rmtree(p)
        (root/'local.properties').unlink(missing_ok=True)


def parse_result(text):
    if re.findall(r'(?m)^INSTRUMENTATION_CODE: (-?\d+)\s*$',text)!=['-1'] or 'failure_type=' in text:raise TrialError('Actual instrumentation did not succeed')
    results={}
    for key in ('descriptor_fingerprint',*METRICS):
        matches=re.findall(r'(?m)^INSTRUMENTATION_RESULT: '+re.escape(key)+r'=(\S+)\s*$',text)
        if len(matches)!=1:raise TrialError('Missing or ambiguous actual ART metric')
        value=matches[0]
        if key=='descriptor_fingerprint':
            if not re.fullmatch(r'[0-9a-f]{64}',value):raise TrialError('Malformed actual descriptor fingerprint')
            results[key]=value
        else:
            if not value.isdigit():raise TrialError('Invalid actual ART count')
            results[key]=int(value)
    if results['resource_keys']!=4786 or results['resource_items']!=93637:raise TrialError('Unexpected actual descriptor workload')
    return results


def adb(*args,timeout=120):
    result=subprocess.run(['adb','-s','emulator-5554',*args],capture_output=True,text=True,timeout=timeout,check=False)
    if result.returncode:raise TrialError('Isolated emulator command failed')
    return result.stdout


def run_apks(dest):
    if os.environ.get('GITHUB_ACTIONS')!='true':raise TrialError('Expected isolated hosted emulator')
    if adb('shell','getprop','sys.boot_completed').strip()!='1':raise TrialError('Android emulator not ready')
    sdk=adb('shell','getprop','ro.build.version.sdk').strip()
    if sdk!='35':raise TrialError('Unexpected fixed ART SDK')
    measurements={v:[] for v in VARIANTS};fingerprints=set()
    orders=(('original','encoded','shared'),('shared','original','encoded'),('encoded','shared','original'))
    for index,order in enumerate(orders):
        for variant in order:
            apk=dest/(variant+'.apk')
            if not apk.is_file() or apk.is_symlink():raise TrialError('Missing isolated variant APK')
            if 'Success' not in adb('install','-r',str(apk)):raise TrialError('APK installation not confirmed')
            if 'Success' not in adb('shell','pm','clear',PACKAGE):raise TrialError('Fresh app state not confirmed')
            if 'Success' not in adb('shell','cmd','package','compile','--reset',PACKAGE):raise TrialError('ART compilation state reset not confirmed')
            adb('shell','am','force-stop',PACKAGE)
            result=parse_result(adb('shell','am','instrument','-w','-r',COMPONENT,timeout=180))
            fingerprints.add(result['descriptor_fingerprint']);measurements[variant].append(result)
            print(json.dumps({'stage':'art_resource_cold_process','round':index+1,'variant':variant,'sdk':sdk,**{k:v for k,v in result.items() if k!='descriptor_fingerprint'}},sort_keys=True),flush=True)
    if len(fingerprints)!=1:raise TrialError('Actual ART ordered descriptor fingerprints differ')
    for v,rows in measurements.items():
        summary={k:round(statistics.median(r[k] for r in rows)) for k in METRICS}
        print(json.dumps({'stage':'art_resource_median','variant':v,'trials':len(rows),'exact_runtime_descriptor_fingerprint':True,**summary,'physical_phone_claim':False,'full_app_startup_claim':False},sort_keys=True),flush=True)

class Tests(unittest.TestCase):
    def test_complete_actual_result_is_required(self):
        good='INSTRUMENTATION_CODE: -1\nINSTRUMENTATION_RESULT: descriptor_fingerprint='+'a'*64+'\n'+''.join('INSTRUMENTATION_RESULT: '+k+'='+str({'resource_keys':4786,'resource_items':93637}.get(k,12))+'\n' for k in METRICS)
        self.assertEqual(parse_result(good)['resource_items'],93637)
        for invalid in (good.replace('-1','0'),good.replace('93637','1'),good+'INSTRUMENTATION_RESULT: first_access_ns=999\n',good+'INSTRUMENTATION_RESULT: failure_type=bad\n'):
            with self.assertRaises(TrialError):parse_result(invalid)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);mode=p.add_mutually_exclusive_group(required=True);mode.add_argument('--self-test',action='store_true');mode.add_argument('--build',action='store_true');mode.add_argument('--run',action='store_true');p.add_argument('--dest',type=pathlib.Path);a=p.parse_args()
    if a.self_test:unittest.main(argv=[__file__])
    else:
        try:
            if a.dest is None:raise TrialError('Expected isolated APK directory')
            if a.build:compile_apks(pathlib.Path(__file__).resolve().parents[2],a.dest)
            else:run_apks(a.dest)
        except (TrialError,ORACLE.TrialError,OSError,subprocess.SubprocessError) as e:p.exit(1,'ART qualification failed: '+(str(e) if isinstance(e,(TrialError,ORACLE.TrialError)) else 'command failed')+'\n')
