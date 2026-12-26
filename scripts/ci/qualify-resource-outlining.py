#!/usr/bin/env python3
"""Synthetic generated-resource outlining trial; no production generator override."""
import argparse
import collections
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import time
import unittest

PACKAGE="nuvio.composeapp.generated.resources"
MODULE="resourceOracle"
SOURCE_ROOT="composeApp/build/generated/compose/resourceGenerator/kotlin"
MD=re.compile(r'(?m)^private const val MD: String = "(composeResources/[A-Za-z0-9_.-]+/)"\s*$')
QUAL=r'(?:LanguageQualifier|RegionQualifier|ScriptQualifier)\("[A-Za-z0-9_-]+"\)|(?:ThemeQualifier|DensityQualifier)\.[A-Z0-9_]+'
ITEM=re.compile(r'ResourceItem\(\s*setOf\(\s*(?P<qual>(?:(?:'+QUAL+r')\s*,?\s*)*)\)\s*,\s*"\$\{MD\}(?P<path>[A-Za-z0-9_./+-]+\.cvr)"\s*,\s*(?P<offset>-?\d+)\s*,\s*(?P<size>-?\d+)\s*\)')
CALL=re.compile(r'nuvioResourceItem\(([0-9]+), (-?\d+), (-?\d+)\)')
class TrialError(RuntimeError):pass

def grammar_diagnostic(name,text,matches):
    start_positions={m.start() for m in matches}
    unmatched=next((m.start() for m in re.finditer(r"\bResourceItem\s*\(",text) if m.start() not in start_positions),None)
    if unmatched is None:return
    excerpt=text[unmatched:unmatched+420]
    def literal(m):
        value=m.group()[1:-1]
        if value.startswith("${MD}"):
            return f"<MD-path length={len(value)} cvr={value.endswith('.cvr')} escaped={chr(92) in value}>"
        return f"<literal-length={len(value)}>"
    # Only public generator punctuation/identifiers and decimal widths;
    # never log actual string literal contents or values from resource files.
    excerpt=re.sub(r'"(?:\\.|[^"\\])*"',literal,excerpt)
    excerpt=re.sub(r"\b[0-9]{2,}\b",lambda m:f"<digits-{len(m.group())}>",excerpt)
    print(json.dumps({"generated_file":name,"matched_items":len(matches),
        "constructor_count":len(re.findall(r"\bResourceItem\s*\(",text)),"unmatched_shape":excerpt[:360]},sort_keys=True),flush=True)

def outline(sources):
    """Strictly factor repeated qualifier/path pairs, preserving all item values."""
    global_signatures=set();global_qualifiers=set();changes={};rewritten={};counts=collections.Counter();original_bytes=0;local_descriptors=0;local_qualifiers=0
    for name,text in sorted(sources.items()):
        signatures={};qualifiers={}
        if 'nuvioResourceItem' in text or 'nuvioResourceQualifier' in text:raise TrialError('Unexpected helper name collision')
        original_bytes+=len(text.encode());md=MD.findall(text)
        if len(md)!=1 or md[0]!=f'composeResources/{PACKAGE}/':raise TrialError('Unexpected resource prefix identity')
        original_matches=list(ITEM.finditer(text))
        # Every constructor in these generated String accessor files must be
        # recognized. Unsupported qualifiers/paths fail instead of being skipped.
        if not original_matches or len(original_matches)!=len(re.findall(r'\bResourceItem\s*\(',text)):
            grammar_diagnostic(name,text,original_matches)
            raise TrialError('Unexpected generated string constructor grammar')
        by_call=collections.defaultdict(list);cursor=0;out=[]
        for m in original_matches:
            items=tuple(re.findall(QUAL,m['qual']))
            canonical=','.join(items)
            if re.sub(r'[\s,]+','',m['qual'])!=re.sub(r'[\s,]+','',canonical):raise TrialError('Unrecognized qualifier tokens')
            path=md[0]+m['path']
            if any(part in ('','.','..') for part in path.split('/')):raise TrialError('Unsafe resource descriptor path')
            offset,size=int(m['offset']),int(m['size'])
            if not (0<=offset<=2**63-1 and 0<size<=2**63-1):raise TrialError('Unexpected value resource range')
            key=items,path
            global_signatures.add(key);global_qualifiers.add(items)
            if items not in qualifiers:qualifiers[items]=len(qualifiers)
            if key not in signatures:signatures[key]=len(signatures)
            index=signatures[key];call=f'nuvioResourceItem({index}, {offset}, {size})'
            out.extend((text[cursor:m.start()],call));cursor=m.end();by_call[call].append(m.group());counts[(name,index)]+=1
        out.append(text[cursor:]);new=''.join(out)
        # Inverse expansion must reproduce original generated source exactly,
        # including all IDs, annotations, offsets, ordering and non-item tokens.
        seen=collections.Counter()
        def inverse(m):
            call=m.group();n=seen[call];seen[call]+=1
            if call not in by_call or n>=len(by_call[call]):raise TrialError('Unexpected outline call')
            return by_call[call][n]
        if CALL.sub(inverse,new)!=text:raise TrialError('Generated source not exactly reconstructable')
        # Keep the outline inside the already-loaded accessor JVM file. A
        # private helper and a path switch avoid an additional global class and
        # eagerly resolving every path string at the first access. Qualifiers
        # remain immutable and private, shared only within their source file.
        helper=['private val nuvioResourceQualifiers: Array<Set<org.jetbrains.compose.resources.Qualifier>> = arrayOf(']
        for items in qualifiers:
            expr='setOf('+', '.join(items)+')' if items else 'emptySet()'
            helper.append('    '+expr+',')
        helper.append(')')
        helper.append('private fun nuvioResourcePath(index: Int): String = when (index) {')
        for index,(items,path) in enumerate(signatures):
            helper.append('    '+str(index)+' -> "'+path+'"')
        helper.append('    else -> error("Invalid generated resource descriptor index")')
        helper.append('}')
        helper.append('private val nuvioResourceQualifierIndices: IntArray = intArrayOf('+', '.join(str(qualifiers[items]) for items,path in signatures)+')')
        helper.append('private fun nuvioResourceItem(index: Int, offset: Long, size: Long): ResourceItem = ResourceItem(nuvioResourceQualifiers[nuvioResourceQualifierIndices[index]], nuvioResourcePath(index), offset, size)')
        rewritten[name]=new+'\n'+'\n'.join(helper)+'\n';changes[name]=len(original_matches)
        local_descriptors+=len(signatures);local_qualifiers+=len(qualifiers)
    if not global_signatures or not counts:raise TrialError('No matching actual generated resource items')
    helper_text=''  # No additional generated source file or class boundary.
    metrics={'string_accessor_files':len(sources),'item_calls':sum(changes.values()),'unique_qualifier_sets':len(global_qualifiers),
             'unique_qualifier_path_pairs':len(global_signatures),'local_descriptor_entries':local_descriptors,'local_qualifier_entries':local_qualifiers,'original_source_bytes':original_bytes,
             'outlined_source_bytes':sum(len(v.encode()) for v in rewritten.values()),
             'max_calls_per_descriptor':max(counts.values()),'inverse_source_exact':True,'helper_method_count':2*len(sources),'strategy':'file-local-path-switch'}
    return rewritten,helper_text,metrics


def sha_tree(base):
    files={};total=0
    for p in sorted(base.rglob('*')):
        if p.is_symlink():raise TrialError('Unsafe resource asset path')
        if p.is_file():
            total+=p.stat().st_size
            if total>1024**3 or len(files)>50000:raise TrialError('Resource inventory bound exceeded')
            with p.open('rb') as f:files[p.relative_to(base).as_posix()]=hashlib.file_digest(f,'sha256').hexdigest()
    return files


def run(root,stage,tasks):
    reports=root/'build/reports/profile';before=set(reports.glob('profile-*.html'))
    cmd=['./gradlew',*tasks,'-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore',
         '--no-build-cache','--configuration-cache','--configure-on-demand','--max-workers=2','--console=plain','--profile','--stacktrace',
         '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
         '-Dorg.gradle.vfs.watch=false','-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    start=time.monotonic()
    with tempfile.TemporaryFile() as out:
        process=subprocess.run(cmd,cwd=root,stdout=out,stderr=subprocess.STDOUT,check=False,timeout=1400)
        if out.tell()>64*1024**2:raise TrialError('Compiler evidence exceeds bound')
        out.seek(0);log=out.read().decode('utf-8',errors='replace')
        print(json.dumps({'stage':stage,'gradle_exit':process.returncode,'wall_ms':round((time.monotonic()-start)*1000),
             'ir_mismatch':'EXPECT_ACTUAL_IR_MISMATCH' in log,'oom':'OutOfMemoryError' in log,
             'unresolved_reference':'Unresolved reference' in log,'dependency_failure':'Could not resolve' in log},sort_keys=True),flush=True)
        if process.returncode:raise TrialError('Actual generated-resource experiment failed')
    after=set(reports.glob('profile-*.html'))-before
    if len(after)!=1:raise TrialError('Expected unique actual Gradle profile')
    return after.pop().read_text()


def profile_ms(text,task):
    rows=re.findall(re.escape(task)+r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>',text)
    if len(rows)!=1 or rows[0][1].strip():raise TrialError('Expected actual executed compiler task')
    m=re.fullmatch(r'(?:(\d+)h\s*)?(?:(\d+)m\s*)?([0-9.]+)s',rows[0][0])
    if not m:raise TrialError('Unexpected compiler profile duration')
    return round((int(m[1] or 0)*3600+int(m[2] or 0)*60+float(m[3]))*1000)


def generated(root):
    tasks=[":composeApp:"+name for name in ("generateResourceAccessorsForAndroidMain","generateResourceAccessorsForCommonMain",
        "generateActualResourceCollectorsForAndroidMain","generateComposeResClass","generateExpectResourceCollectorsForCommonMain","generateAndroidMainEmptyResourceFiles")]
    run(root,'actual_resource_generation',tasks)
    base=root/SOURCE_ROOT
    files={}
    for p in sorted(base.rglob('*.kt')):
        if p.is_symlink() or p.stat().st_size>8*1024**2:raise TrialError('Invalid generated source file')
        path=p.relative_to(base)
        if path.parts[0].startswith('common'):kind='commonMain'
        elif path.parts[0].startswith('android'):kind='androidMain'
        else:raise TrialError('Unexpected actual generated source set')
        target=pathlib.Path(kind)/'kotlin'/path.relative_to(path.parts[0])
        if target in files:raise TrialError('Unexpected duplicate generated path')
        files[target]=p.read_text()
    if len(files)<40:raise TrialError('Incomplete real generated source set')
    return files


def make_module(root):
    mod=root/MODULE
    if mod.exists() or mod.is_symlink():raise TrialError('Unexpected existing oracle module')
    mod.mkdir()
    (root/'settings.gradle.kts').write_text((root/'settings.gradle.kts').read_text()+'\ninclude(":resourceOracle")\n')
    (mod/'build.gradle.kts').write_text('''
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeCompiler)
}
kotlin {
    android {
        namespace = "com.nuvio.resourceoracle"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
        withHostTest { isIncludeAndroidResources = false }
    }
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        commonMain.dependencies {
            api(libs.compose.components.resources)
            implementation(libs.compose.runtime)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.kotlin.testJunit)
        }
    }
}
'''.lstrip())
    return mod


TEST='''@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)
package com.nuvio.resourceoracle

import java.io.File
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertTrue
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.Resource
import org.jetbrains.compose.resources.ResourceItem

class ResourceOutlineOracleTest {
    @Test fun exactResourceDescriptorFingerprint() {
        val allocation = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean
        if (allocation?.isThreadAllocatedMemorySupported == true && !allocation.isThreadAllocatedMemoryEnabled) allocation.isThreadAllocatedMemoryEnabled = true
        fun allocated(): Long = allocation?.getThreadAllocatedBytes(Thread.currentThread().id) ?: -1L
        val a0 = allocated()
        val t0 = System.nanoTime()
        val first = Res.string.action_back
        val firstMs = System.nanoTime() - t0
        val firstAllocation = if (a0 >= 0) allocated() - a0 else -1L
        val a1 = allocated()
        val t1 = System.nanoTime()
        val resources = Res.allStringResources
        val allMs = System.nanoTime() - t1
        val allAllocation = if (a1 >= 0) allocated() - a1 else -1L
        assertTrue(resources.size >= 4000)
        assertTrue(resources["action_back"] === first)
        val md = MessageDigest.getInstance("SHA-256")
        fun add(value: String) {
            val bytes=value.toByteArray(Charsets.UTF_8)
            md.update(ByteBuffer.allocate(4).putInt(bytes.size).array());md.update(bytes)
        }
        fun field(owner: Class<*>, name: String) = owner.getDeclaredField(name).apply { isAccessible = true }
        val itemsField=field(Resource::class.java,"items")
        val idField=field(Resource::class.java,"id")
        val qualifierField=field(ResourceItem::class.java,"qualifiers")
        val pathField=field(ResourceItem::class.java,"path")
        val offsetField=field(ResourceItem::class.java,"offset")
        val sizeField=field(ResourceItem::class.java,"size")
        var itemCount=0
        for ((key,resource) in resources.toSortedMap()) {
            add(key);add(idField.get(resource).toString());add(resource.key)
            val items=itemsField.get(resource) as Set<*>
            add(items.size.toString());itemCount+=items.size
            for (item in items) {
                val qualifiers=qualifierField.get(item) as Set<*>
                add(qualifiers.size.toString())
                for (qualifier in qualifiers) { add(qualifier!!::class.java.name);add(qualifier.toString()) }
                add(pathField.get(item).toString());add(offsetField.get(item).toString());add(sizeField.get(item).toString())
            }
        }
        val digest=md.digest().joinToString("") { "%02x".format(it) }
        val out=File("build/qualification-resource-fingerprint.txt")
        out.parentFile.mkdirs()
        out.writeText("$digest\\n${resources.size}\\n$itemCount\\n$firstMs\\n$firstAllocation\\n$allMs\\n$allAllocation\\n")
    }
}
'''


def write_sources(mod,files):
    src=mod/'src'
    if src.exists():shutil.rmtree(src)
    for relative,text in files.items():
        p=src/relative;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text)
    test=src/'androidHostTest/kotlin/com/nuvio/resourceoracle/ResourceOutlineOracleTest.kt'
    test.parent.mkdir(parents=True,exist_ok=True);test.write_text(TEST)


def compile_variant(root,mod,label,files):
    write_sources(mod,files)
    profile=run(root,label,[f':{MODULE}:clean',f':{MODULE}:testAndroidHostTest'])
    task=profile_ms(profile,f':{MODULE}:compileAndroidMain')
    result=mod/'build/qualification-resource-fingerprint.txt'
    if not result.is_file() or result.is_symlink() or result.stat().st_size>4096:raise TrialError('Missing actual fresh descriptor test output')
    lines=result.read_text().splitlines()
    if len(lines)!=7 or not re.fullmatch(r'[0-9a-f]{64}',lines[0]):raise TrialError('Malformed actual descriptor fingerprint')
    vals=[int(v) for v in lines[1:]]
    classes=mod/'build/classes/kotlin/android/main';classfiles=list(classes.rglob('*.class'))
    if not classfiles:raise TrialError('Missing actual compiler output')
    evidence={'stage':label,'resource_compile_task_ms':task,'resource_keys':vals[0],'resource_items':vals[1],
              'first_access_ns':vals[2],'first_access_alloc_bytes':vals[3], 'all_keys_access_ns':vals[4],
              'all_keys_alloc_bytes':vals[5],'class_files':len(classfiles),'classfile_bytes':sum(p.stat().st_size for p in classfiles)}
    print(json.dumps(evidence,sort_keys=True),flush=True)
    return (lines[0],vals[0],vals[1]),evidence


def execute(root):
    if os.environ.get('GITHUB_ACTIONS')!='true' or (root/'local.properties').exists() or (root/'local.properties').is_symlink():raise TrialError('Expected isolated synthetic hosted checkout')
    settings=root/'settings.gradle.kts';original_settings=settings.read_bytes();created=False
    if (root/MODULE).exists() or (root/MODULE).is_symlink():raise TrialError('Unexpected pre-existing oracle module')
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        files=generated(root)
        strings={str(p):v for p,v in files.items() if p.parts[0]=='commonMain' and re.fullmatch(r'String\d+\.commonMain\.kt',p.name)}
        if len(strings)<30:raise TrialError('Expected actual large generated string subsystem')
        rewritten,helper,metrics=outline(strings)
        print(json.dumps({'stage':'outline_static',**metrics},sort_keys=True),flush=True)
        if metrics['item_calls']<80000 or metrics['outlined_source_bytes']>=metrics['original_source_bytes']*.75:raise TrialError('Structural reduction insufficient to spend paired compiler runs')
        assets=root/'composeApp/build/generated/compose/resourceGenerator/preparedResources';before=sha_tree(assets)
        if len(before)<500:raise TrialError('Incomplete actual prepared resource assets')
        variant=dict(files);variant.update({pathlib.Path(p):v for p,v in rewritten.items()})
        if helper:variant[pathlib.Path('commonMain/kotlin')/PACKAGE.replace('.','/')/'NuvioResourceOutline.kt']=helper
        mod=make_module(root);created=True
        candidate,outlined=compile_variant(root,mod,'file_local_outlined_module_first',variant)
        baseline,base=compile_variant(root,mod,'original_accessor_module_second',files)
        if baseline!=candidate or before!=sha_tree(assets):raise TrialError('Actual runtime descriptors or prepared resource bytes differ')
        print(json.dumps({'exact_runtime_descriptor_fingerprint':True,'exact_prepared_assets':len(before),
            'resource_compile_ms_saved':base['resource_compile_task_ms']-outlined['resource_compile_task_ms'],
            'classfile_bytes_saved':base['classfile_bytes']-outlined['classfile_bytes'],
            'first_access_alloc_bytes_delta':outlined['first_access_alloc_bytes']-base['first_access_alloc_bytes'] if min(outlined['first_access_alloc_bytes'],base['first_access_alloc_bytes'])>=0 else None,
            'all_keys_alloc_bytes_delta':outlined['all_keys_alloc_bytes']-base['all_keys_alloc_bytes'] if min(outlined['all_keys_alloc_bytes'],base['all_keys_alloc_bytes'])>=0 else None,
            'order_confounded_time':True,'production_change':False},sort_keys=True),flush=True)
    finally:
        settings.write_bytes(original_settings)
        mod=root/MODULE
        if created and mod.is_dir() and not mod.is_symlink():shutil.rmtree(mod)
        (root/'local.properties').unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def fixture(self):
        return f'private const val MD: String = "composeResources/{PACKAGE}/"\nResourceItem(setOf(LanguageQualifier("fr"), ), "${{MD}}values-fr/strings.commonMain.cvr", 10, 3)\nResourceItem(setOf(LanguageQualifier("fr"), ), "${{MD}}values-fr/strings.commonMain.cvr", 15, 5)\nResourceItem(setOf(), "${{MD}}values/strings.commonMain.cvr", 8, 2)\n'
    def test_exact_inverse_and_shared_qualifier_paths(self):
        transformed,helper,metrics=outline({'a.kt':self.fixture(),'b.kt':self.fixture()})
        self.assertTrue(metrics['inverse_source_exact']);self.assertEqual(metrics['item_calls'],6)
        self.assertEqual(metrics['unique_qualifier_sets'],2);self.assertEqual(metrics['unique_qualifier_path_pairs'],2)
        self.assertIn('nuvioResourceItem(0, 10, 3)',transformed['a.kt']);self.assertIn('nuvioResourceItem(0, 15, 5)',transformed['a.kt'])
        self.assertIn('composeResources/nuvio.composeapp.generated.resources/values-fr/strings.commonMain.cvr',transformed['a.kt'])
        self.assertEqual(helper,'')
        self.assertEqual(transformed['a.kt'].count('LanguageQualifier("fr")'),1)
        self.assertEqual(transformed['b.kt'].count('LanguageQualifier("fr")'),1)
    def test_bcp47_script_qualifier_preserves_plus_path(self):
        fixture=self.fixture().replace('LanguageQualifier("fr"), )','LanguageQualifier("zh"), ScriptQualifier("Hans"), )').replace('values-fr/','values-b+zh+Hans/')
        transformed,helper,metrics=outline({'a.kt':fixture})
        self.assertTrue(metrics['inverse_source_exact'])
        self.assertIn('values-b+zh+Hans/strings.commonMain.cvr',transformed['a.kt'])
        self.assertIn('ScriptQualifier("Hans")',transformed['a.kt'])

    def test_unknown_grammar_and_path_fail_closed(self):
        for bad in (self.fixture().replace('LanguageQualifier','UnknownQualifier'),self.fixture().replace('values-fr/','../'),self.fixture().replace(', 10, 3',', -1, 3')):
            with self.assertRaises(TrialError):outline({'a.kt':bad})

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);mode=p.add_mutually_exclusive_group(required=True)
    mode.add_argument('--run',action='store_true');mode.add_argument('--self-test',action='store_true');a=p.parse_args()
    if a.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2])
        except (TrialError,OSError,ValueError,subprocess.SubprocessError) as e:p.exit(1,'Resource outlining trial failed: '+(str(e) if isinstance(e,TrialError) else 'command failed')+'\n')
