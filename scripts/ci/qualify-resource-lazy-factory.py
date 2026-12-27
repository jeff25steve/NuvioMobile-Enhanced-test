#!/usr/bin/env python3
"""Compare shared Lazy resource factories with encoded descriptor baseline, no production override."""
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

# Static descriptor integers are encoded in a six-bit alphabet: five payload
# bits and one continuation bit. Decode directly from String without a ByteArray.
ALPHABET="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
MAX_INT=2**31-1
ENCODED_CALL=re.compile(r'nuvioResourceItems\("([A-Za-z0-9_-]+)", ([0-9]+)\)')
def encode_unsigned(values):
    out=[]
    for value in values:
        if not isinstance(value,int) or not 0<=value<=MAX_INT:raise TrialError('Unexpected descriptor integer range')
        while value>=32:
            out.append(ALPHABET[(value&31)|32]);value>>=5
        out.append(ALPHABET[value])
    return ''.join(out)

def decode_unsigned(encoded):
    out=[];value=shift=0
    for ch in encoded:
        if ch not in ALPHABET:raise TrialError('Malformed encoded descriptor digit')
        digit=ALPHABET.index(ch);payload=digit&31
        if shift>30 or (shift==30 and payload>1):raise TrialError('Encoded descriptor integer overflow')
        value|=payload<<shift
        if digit&32:shift+=5
        else:
            if shift and not payload:raise TrialError('Noncanonical descriptor integer')
            out.append(value);value=shift=0
    if shift:raise TrialError('Truncated encoded descriptor integer')
    return out

def grouped_items(text,matches):
    result=[]
    for m in matches:
        if result and re.fullmatch(r",\s*",text[result[-1][-1].end():m.start()]):result[-1].append(m)
        else:result.append([m])
    return result

def outline(sources,direct_keys=None):
    """Encode each complete generated resource descriptor list, not each item call."""
    direct_keys=set(direct_keys or ());direct_seen=set();direct_groups=0
    global_signatures=set();global_qualifiers=set();rewritten={};original_bytes=0;total_items=0;total_groups=0;encoded_groups=0;local_descriptors=0
    for name,text in sorted(sources.items()):
        if 'nuvioResourceItems' in text or 'nuvioResourceQualifier' in text:raise TrialError('Unexpected helper name collision')
        original_bytes+=len(text.encode());md=MD.findall(text)
        if len(md)!=1 or md[0]!=f'composeResources/{PACKAGE}/':raise TrialError('Unexpected resource prefix identity')
        matches=list(ITEM.finditer(text))
        if not matches or len(matches)!=len(re.findall(r'\bResourceItem\s*\(',text)):
            grammar_diagnostic(name,text,matches);raise TrialError('Unexpected generated string constructor grammar')
        signatures={};qualifiers={};inverse_values=collections.defaultdict(list);cursor=0;out=[]
        groups=grouped_items(text,matches);total_groups+=len(groups);total_items+=len(matches)
        for group in groups:
            left=re.search(r'setOf\(\s*$',text[cursor:group[0].start()])
            right=re.match(r'\s*,?\s*\)',text[group[-1].end():])
            if not left or not right:raise TrialError('Unexpected complete resource descriptor set grammar')
            begin=cursor+left.start();end=group[-1].end()+right.end()
            direct=False
            if direct_keys:
                keymatch=re.search(r'StringResource\s*\(\s*"string:([A-Za-z0-9_]+)"\s*,\s*"([A-Za-z0-9_]+)"\s*,\s*$',text[cursor:begin])
                if not keymatch or keymatch[1]!=keymatch[2]:raise TrialError('Unknown selective resource key grammar')
                key=keymatch[1]
                if key in direct_keys:
                    if key in direct_seen:raise TrialError('Duplicate selected resource key')
                    direct_seen.add(key);direct=True;direct_groups+=1
            rows=[];values=[]
            for m in group:
                items=tuple(re.findall(QUAL,m['qual']));canonical=','.join(items)
                if re.sub(r'[\s,]+','',m['qual'])!=re.sub(r'[\s,]+','',canonical):raise TrialError('Unrecognized qualifier tokens')
                path=md[0]+m['path']
                if any(part in ('','.','..') for part in path.split('/')):raise TrialError('Unsafe resource descriptor path')
                offset,size=int(m['offset']),int(m['size'])
                if not (0<=offset<=MAX_INT and 0<size<=MAX_INT):raise TrialError('Unexpected encoded value resource range')
                key=items,path;global_signatures.add(key);global_qualifiers.add(items)
                if items not in qualifiers:qualifiers[items]=len(qualifiers)
                if key not in signatures:signatures[key]=len(signatures)
                row=(signatures[key],offset,size);rows.append(row);values.extend(row)
            if len(set(rows))!=len(rows):raise TrialError('Unexpected duplicate resource descriptor')
            # Preserve the original small-list fast path.
            if len(group)<=2 or direct:
                out.append(text[cursor:end]);cursor=end;continue
            encoded=encode_unsigned(values)
            if decode_unsigned(encoded)!=values:raise TrialError('Encoded integer roundtrip failed')
            call=f'nuvioResourceItems("{encoded}", {len(group)})';encoded_groups+=1
            out.extend((text[cursor:begin],call));cursor=end;inverse_values[call].append(text[begin:end])
        out.append(text[cursor:]);new=''.join(out);seen=collections.Counter()
        def inverse(m):
            call=m.group();n=seen[call];seen[call]+=1
            if call not in inverse_values or n>=len(inverse_values[call]):raise TrialError('Unexpected encoded outline call')
            return inverse_values[call][n]
        if ENCODED_CALL.sub(inverse,new)!=text:raise TrialError('Encoded generated source not exactly reconstructable')
        if inverse_values:
            helper=['private val nuvioResourceQualifiers: Array<Set<org.jetbrains.compose.resources.Qualifier>> = arrayOf(']
            for items in qualifiers:
                expr='setOf('+', '.join(items)+')' if items else 'emptySet()'
                helper.append('    '+expr+',')
            helper.append(')')
            helper.append('private fun nuvioResourcePath(index: Int): String = when (index) {')
            for index,(items,path) in enumerate(signatures):helper.append('    '+str(index)+' -> "'+path+'"')
            helper.append('    else -> error("Invalid generated resource descriptor index")')
            helper.append('}')
            helper.append('private val nuvioResourceQualifierIndices: IntArray = intArrayOf('+', '.join(str(qualifiers[items]) for items,path in signatures)+')')
            helper.append(KOTLIN_DECODER)
            rewritten[name]=new+'\n'+'\n'.join(helper)+'\n';local_descriptors+=len(signatures)
        else:rewritten[name]=new
    if direct_seen!=direct_keys:raise TrialError('Selected direct descriptor key missing')
    if total_items<1 or encoded_groups<1:raise TrialError('No matching actual generated descriptor groups')
    metrics={'string_accessor_files':len(sources),'item_calls':total_items,'resource_groups':total_groups,'encoded_groups':encoded_groups,'direct_groups':direct_groups,
             'unique_qualifier_sets':len(global_qualifiers),'unique_qualifier_path_pairs':len(global_signatures),'local_descriptor_entries':local_descriptors,
             'original_source_bytes':original_bytes,'outlined_source_bytes':sum(len(v.encode()) for v in rewritten.values()),
             'inverse_source_exact':True,'strategy':'file-local-encoded-resource-rows'}
    return rewritten,'',metrics

KOTLIN_DECODER='''private fun nuvioReadResourceNumber(encoded: String, start: Int): Long {
    var position = start
    var value = 0
    var shift = 0
    while (position < encoded.length && shift <= 30) {
        val ch = encoded[position++]
        val digit = when (ch) {
            in 'A'..'Z' -> ch - 'A'
            in 'a'..'z' -> ch - 'a' + 26
            in '0'..'9' -> ch - '0' + 52
            '-' -> 62
            '_' -> 63
            else -> error("Invalid generated resource descriptor digit")
        }
        val payload = digit and 31
        if (shift == 30 && payload > 1) error("Generated resource descriptor overflow")
        value = value or (payload shl shift)
        if ((digit and 32) == 0) {
            if (shift != 0 && payload == 0) error("Noncanonical generated resource descriptor")
            return (position.toLong() shl 32) or value.toLong()
        }
        shift += 5
    }
    error("Truncated generated resource descriptor")
}
private fun nuvioResourceItems(encoded: String, count: Int): Set<ResourceItem> {
    val result = LinkedHashSet<ResourceItem>(count * 4 / 3 + 1)
    var position = 0
    repeat(count) {
        val indexResult = nuvioReadResourceNumber(encoded, position)
        val index = indexResult.toInt()
        position = (indexResult ushr 32).toInt()
        val offsetResult = nuvioReadResourceNumber(encoded, position)
        val offset = offsetResult.toInt().toLong()
        position = (offsetResult ushr 32).toInt()
        val sizeResult = nuvioReadResourceNumber(encoded, position)
        val size = sizeResult.toInt().toLong()
        position = (sizeResult ushr 32).toInt()
        result.add(ResourceItem(nuvioResourceQualifiers[nuvioResourceQualifierIndices[index]], nuvioResourcePath(index), offset, size))
    }
    if (position != encoded.length || result.size != count) error("Invalid generated resource descriptor list")
    return result
}'''


# Preserve the generated @delegate:ResourceContentHash and the exact Lazy<T>
# contract. Share one statically typed closure body per accessor file instead
# of generating one independent lambda body per large string resource.
LAZY_PATTERN=re.compile(r'by\s+lazy\s*\{\s*(?:org\.jetbrains\.compose\.resources\.)?StringResource\s*\(\s*"string:([A-Za-z0-9_]+)"\s*,\s*"([A-Za-z0-9_]+)"\s*,\s*nuvioResourceItems\("([A-Za-z0-9_-]+)", ([0-9]+)\)\s*,?\s*\)\s*\}')
FACTORY_CALL=re.compile(r'by nuvioLazyStringResource\("string:[A-Za-z0-9_]+", "[A-Za-z0-9_]+", "[A-Za-z0-9_-]+", [0-9]+\)')
FACTORY='''private fun nuvioLazyStringResource(id: String, key: String, encoded: String, count: Int): Lazy<StringResource> =
    lazy { StringResource(id, key, nuvioResourceItems(encoded, count)) }
'''
def shared_lazy_factory(sources):
    rewritten={};total=0
    for name,text in sorted(sources.items()):
        if 'nuvioLazyStringResource' in text:raise TrialError('Unexpected lazy factory name collision')
        calls=ENCODED_CALL.findall(text);matches=list(LAZY_PATTERN.finditer(text))
        if len(calls)!=len(matches):
            target=next((m for m in ENCODED_CALL.finditer(text) if not any(x.start()<=m.start()<x.end() for x in matches)),None)
            if target:
                before=text[max(0,target.start()-260):target.start()];after=text[target.end():target.end()+70]
                shape=re.sub(r'"(?:\\.|[^"\\])*"',lambda m:f'<literal-{len(m.group())}>',before+'<encoded-call>'+after)
                shape=re.sub(r'\b\d+\b','<number>',shape)
                print(json.dumps({'stage':'lazy_shape','generated_file':name,'encoded_calls':len(calls),'matching_initializers':len(matches),'unmatched_shape':shape[:340]},sort_keys=True),flush=True)
            raise TrialError('Unexpected actual generated lazy property grammar')
        originals={}
        def replace(m):
            id,key,encoded,count=m.groups()
            if id!=key or int(count)<3:raise TrialError('Unexpected resource key or encoded count')
            result=f'by nuvioLazyStringResource("string:{id}", "{key}", "{encoded}", {count})'
            if result in originals:raise TrialError('Duplicate generated lazy property')
            originals[result]=m.group();return result
        new=LAZY_PATTERN.sub(replace,text)
        if FACTORY_CALL.sub(lambda m:originals[m.group()],new)!=text:raise TrialError('Lazy factory inverse exact-source check failed')
        if matches:new+='\n'+FACTORY
        rewritten[name]=new;total+=len(matches)
    if not total:raise TrialError('No matching actual lazy initializer bodies')
    return rewritten,{'shared_lazy_initializers':total,'delegate_source_inverse_exact':True,'encoded_source_bytes':sum(len(v.encode()) for v in sources.values()),'factory_source_bytes':sum(len(v.encode()) for v in rewritten.values())}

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
             'unresolved_reference':'Unresolved reference' in log,'dependency_failure':'Could not resolve' in log,
             'failure_kind':[marker for marker in ('Redeclaration','Conflicting declarations','Duplicate class','Cannot access','Backend Internal error','IllegalArgumentException','Compilation error','Cannot infer type','Argument type mismatch') if marker.lower() in log.lower()]},sort_keys=True),flush=True)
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
        if helper:raise TrialError('Expected file-local encoded descriptor helpers')
        variant=dict(files);variant.update({pathlib.Path(p):v for p,v in rewritten.items()})
        factory,proof=shared_lazy_factory(rewritten)
        print(json.dumps({'stage':'shared_lazy_factory_static',**proof},sort_keys=True),flush=True)
        if proof['shared_lazy_initializers']!=metrics['encoded_groups']:raise TrialError('Not all actual encoded resource closures are represented')
        candidate_files=dict(files);candidate_files.update({pathlib.Path(p):v for p,v in factory.items()})
        mod=make_module(root);created=True
        # Reverse actual prior execution order; fresh test JVM in each clean module.
        baseline,base=compile_variant(root,mod,'encoded_outline_first',variant)
        candidate,outlined=compile_variant(root,mod,'shared_lazy_factory_second',candidate_files)
        if baseline!=candidate or before!=sha_tree(assets):raise TrialError('Actual runtime descriptors or prepared resource bytes differ')
        print(json.dumps({'exact_runtime_descriptor_fingerprint':True,'exact_prepared_assets':len(before),
            'resource_compile_ms_saved':base['resource_compile_task_ms']-outlined['resource_compile_task_ms'],
            'classfile_bytes_saved':base['classfile_bytes']-outlined['classfile_bytes'],
            'first_access_alloc_bytes_delta':outlined['first_access_alloc_bytes']-base['first_access_alloc_bytes'] if min(outlined['first_access_alloc_bytes'],base['first_access_alloc_bytes'])>=0 else None,
            'all_keys_alloc_bytes_delta':outlined['all_keys_alloc_bytes']-base['all_keys_alloc_bytes'] if min(outlined['all_keys_alloc_bytes'],base['all_keys_alloc_bytes'])>=0 else None,
            'order_confounded_time':True,'encoded_baseline_first':True,'production_change':False},sort_keys=True),flush=True)
    finally:
        settings.write_bytes(original_settings)
        mod=root/MODULE
        if created and mod.is_dir() and not mod.is_symlink():shutil.rmtree(mod)
        (root/'local.properties').unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def fixture(self):
        return f'private const val MD: String = "composeResources/{PACKAGE}/"\nStringResource("string:foo", "foo", setOf(\nResourceItem(setOf(LanguageQualifier("fr"), ), "${{MD}}values-fr/strings.commonMain.cvr", 10, 3),\nResourceItem(setOf(LanguageQualifier("fr"), ), "${{MD}}values-fr/strings.commonMain.cvr", 15, 5),\nResourceItem(setOf(), "${{MD}}values/strings.commonMain.cvr", 8, 2),\n))\n'
    def test_exact_stream_roundtrip_and_group_outline(self):
        values=[0,1,31,32,63,64,1023,1024,MAX_INT]
        self.assertEqual(decode_unsigned(encode_unsigned(values)),values)
        for malformed in ('!',ALPHABET[32],ALPHABET[32]+ALPHABET[0],ALPHABET[63]*8):
            with self.assertRaises(TrialError):decode_unsigned(malformed)
        transformed,helper,metrics=outline({'a.kt':self.fixture(),'b.kt':self.fixture()})
        self.assertTrue(metrics['inverse_source_exact']);self.assertEqual(metrics['item_calls'],6)
        self.assertEqual(metrics['encoded_groups'],2);self.assertEqual(metrics['unique_qualifier_path_pairs'],2)
        match=ENCODED_CALL.search(transformed['a.kt']);self.assertEqual(decode_unsigned(match[1]),[0,10,3,0,15,5,1,8,2])
        self.assertEqual(helper,'')
    def test_shared_lazy_factory_preserves_delegate_and_exact_inverse(self):
        fixture='@delegate:ResourceContentHash(123)\ninternal val Res.string.foo: StringResource by lazy {\n'+self.fixture().split('\n',1)[1]+'}\n'
        fixture=f'private const val MD: String = "composeResources/{PACKAGE}/"\n'+fixture
        encoded,_,_=outline({'a.kt':fixture})
        rewritten,metrics=shared_lazy_factory(encoded)
        self.assertIn('@delegate:ResourceContentHash(123)',rewritten['a.kt'])
        self.assertIn('by nuvioLazyStringResource("string:foo", "foo",',rewritten['a.kt'])
        self.assertNotIn('by lazy {\nStringResource',rewritten['a.kt'])
        self.assertEqual(metrics['shared_lazy_initializers'],1)
        self.assertTrue(metrics['delegate_source_inverse_exact'])
        multi=encoded['a.kt'].replace('by lazy {','by\n    lazy {').replace('StringResource(','StringResource(\n  ',1)
        self.assertEqual(shared_lazy_factory({'a.kt':multi})[1]['shared_lazy_initializers'],1)
        with self.assertRaises(TrialError):shared_lazy_factory({'a.kt':encoded['a.kt'].replace('by lazy {','by lazy(LazyThreadSafetyMode.NONE) {')})
    def test_small_descriptor_group_keeps_original_fast_path(self):
        small='StringResource("string:small", "small", setOf(ResourceItem(setOf(), "${MD}values/strings.commonMain.cvr", 1, 2), ))\n'
        fixture=self.fixture()+small
        transformed,_,metrics=outline({'a.kt':fixture})
        self.assertIn(small,transformed['a.kt']);self.assertEqual(metrics['resource_groups'],2);self.assertEqual(metrics['encoded_groups'],1)

    def test_bcp47_script_qualifier_and_path_remain_exact(self):
        fixture=self.fixture().replace('LanguageQualifier("fr"), )','LanguageQualifier("zh"), ScriptQualifier("Hans"), )').replace('values-fr/','values-b+zh+Hans/')
        transformed,helper,metrics=outline({'a.kt':fixture})
        self.assertTrue(metrics['inverse_source_exact'])
        self.assertIn('values-b+zh+Hans/strings.commonMain.cvr',transformed['a.kt'])
        self.assertIn('ScriptQualifier("Hans")',transformed['a.kt'])
    def test_unknown_grammar_path_overflow_and_duplicates_rejected(self):
        for bad in (self.fixture().replace('LanguageQualifier','UnknownQualifier'),self.fixture().replace('values-fr/','../'),self.fixture().replace(', 10, 3',', -1, 3'),self.fixture().replace(', 10, 3',', 2147483648, 3'),self.fixture().replace(', 15, 5',', 10, 3')):
            with self.assertRaises(TrialError):outline({'a.kt':bad})

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);mode=p.add_mutually_exclusive_group(required=True)
    mode.add_argument('--run',action='store_true');mode.add_argument('--self-test',action='store_true');a=p.parse_args()
    if a.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2])
        except (TrialError,OSError,ValueError,subprocess.SubprocessError) as e:p.exit(1,'Resource outlining trial failed: '+(str(e) if isinstance(e,TrialError) else 'command failed')+'\n')
