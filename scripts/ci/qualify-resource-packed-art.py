#!/usr/bin/env python3
"""Actual ART comparison of variable and fixed-width resource descriptor rows."""
import argparse
import importlib.util
import hashlib
import json
import os
import pathlib
import re
import shutil
import statistics
import subprocess
import tempfile
import unittest
import zipfile

SPEC=importlib.util.spec_from_file_location('resource_oracle',pathlib.Path(__file__).with_name('qualify-resource-lazy-factory.py'))
ORACLE=importlib.util.module_from_spec(SPEC);SPEC.loader.exec_module(ORACLE)
APP='resourceArtProbe'
PACKAGE='com.nuvio.resourceart'
COMPONENT=PACKAGE+'/.ArtProbeInstrumentation'
VARIANTS=('original','wide','arrayset')
METRICS=('resource_keys','resource_items','first_access_ns','first_access_alloc_bytes','representative_keys','representative_hash','representative_access_ns','representative_access_alloc_bytes','holdout_keys','holdout_hash','holdout_access_ns','holdout_access_alloc_bytes','all_keys_access_ns','all_keys_alloc_bytes','first_access_cpu_ns','representative_access_cpu_ns','holdout_access_cpu_ns','all_keys_access_cpu_ns','selection_copy_ns','selection_copy_cpu_ns','selection_copy_alloc_bytes')
class TrialError(RuntimeError):pass

# Per-file fixed-width row representation. 64 consecutive ASCII digits 63..126
# make each digit a direct subtraction rather than a range/continuation loop.
# Kotlin ordinary string literals only need a backslash escape in this alphabet.
def kotlin_literal(value):return value.replace(chr(92),chr(92)*2)

def pack_rows(rows,bits):
    if len(bits)!=3 or any(not 1<=b<=31 for b in bits) or sum(bits)>60:raise TrialError('Unsupported descriptor bit budget')
    width=(sum(bits)+5)//6;out=[]
    for row in rows:
        if len(row)!=3 or any(not 0<=v<(1<<b) for v,b in zip(row,bits)) or row[2]<=0:raise TrialError('Descriptor field exceeds exact width')
        packed=row[0]|(row[1]<<bits[0])|(row[2]<<(bits[0]+bits[1]))
        out.extend(chr(63+((packed>>shift)&63)) for shift in range((width-1)*6,-1,-6))
    return ''.join(out)

def unpack_rows(encoded,bits):
    if len(bits)!=3 or any(not 1<=b<=31 for b in bits) or sum(bits)>60:raise TrialError('Unsupported descriptor bit budget')
    width=(sum(bits)+5)//6
    if len(encoded)%width:raise TrialError('Truncated packed descriptor row')
    rows=[]
    for at in range(0,len(encoded),width):
        value=0
        for ch in encoded[at:at+width]:
            digit=ord(ch)-63
            if not 0<=digit<=63:raise TrialError('Invalid packed descriptor digit')
            value=(value<<6)|digit
        if value>>sum(bits):raise TrialError('Noncanonical high padding bits')
        row=(value&((1<<bits[0])-1),(value>>bits[0])&((1<<bits[1])-1),(value>>(bits[0]+bits[1]))&((1<<bits[2])-1))
        if row[2]<=0:raise TrialError('Invalid packed resource size')
        rows.append(row)
    return rows

def wide_literal(value):
    return ''.join(f'\\u{ord(ch):04x}' for ch in value)

def pack_rows_wide(rows,bits):
    if len(bits)!=3 or any(not 1<=b<=31 for b in bits) or sum(bits)>60:raise TrialError('Unsupported wide descriptor bit budget')
    width=(sum(bits)+14)//15;out=[]
    for row in rows:
        if len(row)!=3 or any(not 0<=v<(1<<b) for v,b in zip(row,bits)) or row[2]<=0:raise TrialError('Wide descriptor field exceeds exact width')
        packed=row[0]|(row[1]<<bits[0])|(row[2]<<(bits[0]+bits[1]))
        out.extend(chr(1+((packed>>shift)&32767)) for shift in range((width-1)*15,-1,-15))
    return ''.join(out)

def unpack_rows_wide(encoded,bits):
    if len(bits)!=3 or any(not 1<=b<=31 for b in bits) or sum(bits)>60:raise TrialError('Unsupported wide descriptor bit budget')
    width=(sum(bits)+14)//15
    if len(encoded)%width:raise TrialError('Truncated wide descriptor row')
    result=[]
    for i in range(0,len(encoded),width):
        value=0
        for ch in encoded[i:i+width]:
            digit=ord(ch)-1
            if not 0<=digit<=32767:raise TrialError('Invalid wide descriptor digit')
            value=(value<<15)|digit
        if value>>sum(bits):raise TrialError('Noncanonical high padding bits')
        row=(value&((1<<bits[0])-1),(value>>bits[0])&((1<<bits[1])-1),(value>>(bits[0]+bits[1]))&((1<<bits[2])-1))
        if row[2]<=0:raise TrialError('Invalid wide resource size')
        result.append(row)
    return result

PACKED_CALL=re.compile(r'nuvioPackedResourceItems\("(?:[^"\\]|\\\\)*", [0-9]+\)')
WIDE_CALL=re.compile(r'nuvioPackedResourceItems\("(?:\\u[0-9a-f]{4})+", [0-9]+\)')

def packed_decoder(bits,wide=False):
    digit_bits=15 if wide else 6
    offset=1 if wide else 63
    width=(sum(bits)+digit_bits-1)//digit_bits
    digits=[]
    for i in range(width):
        term=f'(encoded[position{f" + {i}" if i else ""}].code - {offset}).toLong()'
        shift=(width-i-1)*digit_bits
        digits.append(f'({term} shl {shift})' if shift else term)
    expression=' or\n            '.join(digits)
    return f'''private fun nuvioPackedResourceItems(encoded: String, count: Int): Set<ResourceItem> {{
    if (encoded.length != count * {width}) error("Invalid generated packed descriptor length")
    val result = LinkedHashSet<ResourceItem>(count * 4 / 3 + 1)
    var position = 0
    repeat(count) {{
        val row = {expression}
        position += {width}
        val index = (row and {(1<<bits[0])-1}L).toInt()
        val offset = (row ushr {bits[0]}) and {(1<<bits[1])-1}L
        val size = (row ushr {bits[0]+bits[1]}) and {(1<<bits[2])-1}L
        result.add(ResourceItem(nuvioResourceQualifiers[nuvioResourceQualifierIndices[index]], nuvioResourcePath(index), offset, size))
    }}
    if (position != encoded.length || result.size != count) error("Invalid generated packed descriptor list")
    return result
}}'''

def pack_outline(sources,wide=False):
    rewritten={};widths={};total_rows=0;total_groups=0;old_chars=0;new_chars=0
    for name,text in sorted(sources.items()):
        matches=list(ORACLE.ENCODED_CALL.finditer(text))
        if not matches:rewritten[name]=text;continue
        if text.count(ORACLE.KOTLIN_DECODER)!=1 or 'nuvioPackedResourceItems' in text:raise TrialError('Unexpected encoded decoder shape')
        rows_by_call={};allrows=[]
        for m in matches:
            count=int(m[2]);values=ORACLE.decode_unsigned(m[1]);rows=list(zip(values[::3],values[1::3],values[2::3]))
            if len(values)!=count*3 or count<3:raise TrialError('Invalid actual encoded group')
            rows_by_call[m.group()]=rows;allrows.extend(rows);old_chars+=len(m[1])
        bits=tuple(max(1,max(row[i] for row in allrows).bit_length()) for i in range(3));width=(sum(bits)+5)//6
        if sum(bits)>60:raise TrialError('Actual packed field width too large; reject before compile')
        widths[str(bits)]=widths.get(str(bits),0)+1
        inverse={}
        def replace(m):
            nonlocal total_rows,total_groups,new_chars
            rows=rows_by_call[m.group()];packed=pack_rows_wide(rows,bits) if wide else pack_rows(rows,bits)
            if (unpack_rows_wide(packed,bits) if wide else unpack_rows(packed,bits))!=rows:raise TrialError('Packed row oracle mismatch')
            literal=wide_literal(packed) if wide else kotlin_literal(packed)
            call=f'nuvioPackedResourceItems("{literal}", {len(rows)})'
            if call in inverse and inverse[call]!=m.group():raise TrialError('Noncanonical duplicate packed row')
            inverse[call]=m.group();total_rows+=len(rows);total_groups+=1;new_chars+=len(packed)
            return call
        transformed=ORACLE.ENCODED_CALL.sub(replace,text)
        if (WIDE_CALL if wide else PACKED_CALL).sub(lambda m:inverse[m.group()],transformed)!=text:raise TrialError('Exact inverse encoded source failed')
        rewritten[name]=transformed.replace(ORACLE.KOTLIN_DECODER,packed_decoder(bits,wide),1)
    if total_groups<1:raise TrialError('No actual packed groups')
    return rewritten,{'packed_groups':total_groups,'packed_items':total_rows,'per_file_bit_budgets':widths,'encoded_digit_count':old_chars,'packed_digit_count':new_chars,'encoded_source_bytes':sum(len(v.encode()) for v in sources.values()),'packed_source_bytes':sum(len(v.encode()) for v in rewritten.values()),'exact_encoded_source_inverse':True}

# Compose resources 1.13.0 Resource is immutable; its internal resolver calls
# items.toList() and filters by qualifiers. The generator already proves unique
# ordered descriptors. Reject even reordered qualifier-set duplicates before
# exchanging hash insertion for contiguous storage. Never activate in product
# from a descriptor-only benchmark.
ARRAY_SET_SOURCE = pathlib.Path('commonMain/kotlin/nuvio/composeapp/generated/resources/NuvioResourceItemSet.kt')
ARRAY_SET = '''@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)
package nuvio.composeapp.generated.resources

import org.jetbrains.compose.resources.ResourceItem

internal class NuvioResourceItemSet(private val entries: Array<ResourceItem>) : AbstractSet<ResourceItem>() {
    override val size: Int get() = entries.size
    override fun iterator(): Iterator<ResourceItem> = entries.iterator()
    override fun contains(element: ResourceItem): Boolean = entries.contains(element)
}
'''


def verify_set_uniqueness(sources):
    groups=0
    for name,text in sources.items():
        matches=list(ORACLE.ITEM.finditer(text))
        if not matches or len(matches)!=len(re.findall(r'\bResourceItem\s*\(',text)):
            raise TrialError('Unexpected resource constructor grammar for Set proof')
        for group in ORACLE.grouped_items(text,matches):
            # ResourceItem is a data class; its qualifiers are themselves a Set.
            # Sorting by qualifier token is unnecessary; frozenset matches order-independent equality.
            rows=[(frozenset(re.findall(ORACLE.QUAL,m['qual'])),m['path'],int(m['offset']),int(m['size'])) for m in group]
            if len(set(rows))!=len(rows):
                raise TrialError('Duplicate semantic ResourceItem in generated Set')
            groups+=1
    if not groups:raise TrialError('Missing generated Set proof')
    return groups


def array_sets(sources):
    result={};count=0
    for name,text in sources.items():
        marker='private fun nuvioPackedResourceItems('
        if marker not in text:result[name]=text;continue
        if text.count(marker)!=1 or 'NuvioResourceItemSet' in text:raise TrialError('Ambiguous packed Set decoder')
        start=text.index(marker)
        decoder=text[start:]
        # Operate only on the exact generated shape, including width and
        # the known ResourceItem constructor. Leave literal data untouched.
        opening='    val result = LinkedHashSet<ResourceItem>(count * 4 / 3 + 1)\n    var position = 0\n    repeat(count) {\n'
        trailing='    }\n    if (position != encoded.length || result.size != count) error("Invalid generated packed descriptor list")\n    return result'
        insertion='        result.add(ResourceItem(nuvioResourceQualifiers[nuvioResourceQualifierIndices[index]], nuvioResourcePath(index), offset, size))'
        strides=list(re.finditer(r'(?m)^        position \+= ([1-4])\n',decoder))
        if len(strides)!=1 or any(decoder.count(x)!=1 for x in (opening,trailing,insertion)):
            raise TrialError('Unexpected packed Set decoder shape')
        width=strides[0][1]
        replacement='    return NuvioResourceItemSet(Array(count) { rowIndex ->\n        val position = rowIndex * '+width+'\n'
        compact=decoder.replace(opening,replacement,1).replace(strides[0][0],'',1).replace(insertion,'        ResourceItem(nuvioResourceQualifiers[nuvioResourceQualifierIndices[index]], nuvioResourcePath(index), offset, size)',1).replace(trailing,'    })',1)
        if 'LinkedHashSet<ResourceItem>' in compact or 'result.add(' in compact:raise TrialError('Packed Set rewrite retained hash insertion')
        result[name]=text[:start]+compact;count+=1
    if not count:raise TrialError('No packed Set decoders')
    return result,count


def index_paths(sources):
    # The generated when enumerates contiguous literal paths. Replace the
    # compiler-visible control-flow graph with one immutable private array.
    # Preserve the exact string/order and explicit invalid-index failure.
    result={};entries=0
    start='private fun nuvioResourcePath(index: Int): String = when (index) {\n'
    end='    else -> error("Invalid generated resource descriptor index")\n}'
    for name,text in sources.items():
        if start not in text:
            if 'nuvioPackedResourceItems(' in text:raise TrialError('Missing expected generated path switch')
            result[name]=text;continue
        if text.count(start)!=1 or text.count(end)!=1 or 'nuvioResourcePaths' in text:raise TrialError('Ambiguous generated path switch')
        first=text.index(start)+len(start);last=text.index(end,first)
        rows=text[first:last].splitlines()
        literals=[]
        for i,row in enumerate(rows):
            m=re.fullmatch(r'    ([0-9]+) -> ("[^"\\\r\n]+")',row)
            if not m or int(m[1])!=i:raise TrialError('Noncontiguous or unknown generated path switch')
            literals.append(m[2])
        if not literals or len(literals)>512:raise TrialError('Generated path lookup outside bounds')
        # Reconstruct the switch from the new index/literal inventory exactly.
        if ''.join(f'    {i} -> {literal}\n' for i,literal in enumerate(literals))!=text[first:last]:
            raise TrialError('Generated path switch inverse differs')
        replacement='private val nuvioResourcePaths: Array<String> = arrayOf(\n'+''.join('    '+literal+',\n' for literal in literals)+')\nprivate fun nuvioResourcePath(index: Int): String = nuvioResourcePaths.getOrNull(index) ?: error("Invalid generated resource descriptor index")'
        result[name]=text[:first-len(start)]+replacement+text[last+len(end):]
        entries+=len(literals)
    if not entries:raise TrialError('No path lookup entries')
    return result,entries

def defer_tables(sources):
    result={};object_names=set()
    for name,text in sources.items():
        table='private val nuvioResourceQualifiers:'
        if table not in text:
            result[name]=text;continue
        decoder='private fun nuvioPackedResourceItems('
        if text.count(table)!=1 or text.count(decoder)!=1 or 'NuvioPackedResourceTables' in text:
            raise TrialError('Unexpected table deferral source shape')
        start=text.index(table);end=text.index(decoder)
        if end<=start:raise TrialError('Unexpected table ordering')
        original=text[start:end].rstrip()
        object_name='NuvioPackedResourceTables'+hashlib.sha256(name.encode()).hexdigest()[:16]
        if object_name in object_names:raise TrialError('Deferred table class name collision')
        object_names.add(object_name)
        members=original.replace('private val ','val ').replace('private fun ','fun ')
        names=('nuvioResourceQualifiers','nuvioResourceQualifierIndices','nuvioResourcePath')
        for name_ in names:
            if len(re.findall(r'\b'+name_+r'\b',members))!=1:
                raise TrialError('Unexpected table member reference')
        body=text[end:]
        for name_ in names:
            if len(re.findall(r'\b'+name_+r'\b',body))!=1:raise TrialError('Unexpected packed table usage')
            body=re.sub(r'\b'+name_+r'\b',object_name+'.'+name_,body)
        nested='private object '+object_name+' {\n'+'\n'.join('    '+line for line in members.splitlines())+'\n}\n'
        result[name]=text[:start]+nested+body
    return result

PROBE='''@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)
package com.nuvio.resourceoracle

import android.os.Bundle
import android.os.Debug
import java.nio.ByteBuffer
import java.security.MessageDigest
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.Resource
import org.jetbrains.compose.resources.ResourceItem
import org.jetbrains.compose.resources.StringResource

/** Actual ART resource descriptor microbenchmark, not a full app startup. */
fun runArtResourceProbe(): Bundle {
    fun allocated(): Long = checkNotNull(Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull())
    val a0 = allocated()
    val c0 = Debug.threadCpuTimeNanos()
    val t0 = System.nanoTime()
    val first = Res.string.action_back
    val firstNs = System.nanoTime() - t0
    val firstCpu = Debug.threadCpuTimeNanos() - c0
    val firstAlloc = allocated() - a0
    // Representative direct getters found in the actual app shell and Home
    // source. This is a fixture, not measured app startup order or text loading.
    var representativeCount=0
    var representativeHash=0
    fun touch(resource: StringResource) {
        representativeCount++
        representativeHash=31*representativeHash+resource.key.hashCode()
    }
    val subsetAllocationStart=allocated()
    val subsetCpuStart=Debug.threadCpuTimeNanos()
    val subsetTimeStart=System.nanoTime()
__REPRESENTATIVE_GETTERS__
    val subsetNs=System.nanoTime()-subsetTimeStart
    val subsetCpu=Debug.threadCpuTimeNanos()-subsetCpuStart
    val subsetAllocation=allocated()-subsetAllocationStart
    check(representativeCount==64 && subsetAllocation>=0)
    var holdoutCount=0
    var holdoutHash=0
    fun touchHoldout(resource: StringResource) {
        holdoutCount++
        holdoutHash=31*holdoutHash+resource.key.hashCode()
    }
    val holdoutAllocationStart=allocated()
    val holdoutCpuStart=Debug.threadCpuTimeNanos()
    val holdoutTimeStart=System.nanoTime()
__HOLDOUT_GETTERS__
    val holdoutNs=System.nanoTime()-holdoutTimeStart
    val holdoutCpu=Debug.threadCpuTimeNanos()-holdoutCpuStart
    val holdoutAllocation=allocated()-holdoutAllocationStart
    check(holdoutCount==64 && holdoutAllocation>=0)
    val a1 = allocated()
    val c1 = Debug.threadCpuTimeNanos()
    val t1 = System.nanoTime()
    val resources = Res.allStringResources
    val allNs = System.nanoTime() - t1
    val allCpu = Debug.threadCpuTimeNanos() - c1
    val allAlloc = allocated() - a1
    check(resources.size == 4786)
    check(resources["action_back"] === first)
    check(firstAlloc >= 0 && allAlloc >= 0)
    check(firstCpu > 0 && subsetCpu > 0 && holdoutCpu > 0 && allCpu > 0)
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
    // Compose 1.13.0's resolver first calls items.toList(). Measure this
    // operation separately so lower getter cost cannot hide slower selection.
    val sets = resources.values.map { itemsField.get(it) as Set<*> }
    val copyAllocStart=allocated()
    val copyCpuStart=Debug.threadCpuTimeNanos()
    val copyTimeStart=System.nanoTime()
    var copiedItems=0
    for (items in sets) copiedItems+=items.toList().size
    val copyNs=System.nanoTime()-copyTimeStart
    val copyCpu=Debug.threadCpuTimeNanos()-copyCpuStart
    val copyAlloc=allocated()-copyAllocStart
    check(copiedItems==93637 && copyCpu>0 && copyAlloc>=0)
    var itemCount = 0
    for ((key,resource) in resources.toSortedMap()) {
        add(key); add(idField.get(resource).toString()); add(resource.key)
        val items=itemsField.get(resource) as Set<*>
        add(items.size.toString());itemCount+=items.size
        val conventional = LinkedHashSet(items)
        check(items == conventional && conventional == items && items.hashCode() == conventional.hashCode())
        check(items.toList() == conventional.toList() && items.containsAll(conventional))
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
        putInt("representative_keys",representativeCount)
        putLong("representative_hash",representativeHash.toUInt().toLong())
        putLong("representative_access_ns",subsetNs)
        putLong("representative_access_alloc_bytes",subsetAllocation)
        putInt("holdout_keys",holdoutCount)
        putLong("holdout_hash",holdoutHash.toUInt().toLong())
        putLong("holdout_access_ns",holdoutNs)
        putLong("holdout_access_alloc_bytes",holdoutAllocation)
        putLong("all_keys_access_ns",allNs)
        putLong("all_keys_alloc_bytes",allAlloc)
        putLong("first_access_cpu_ns",firstCpu)
        putLong("representative_access_cpu_ns",subsetCpu)
        putLong("holdout_access_cpu_ns",holdoutCpu)
        putLong("all_keys_access_cpu_ns",allCpu)
        putLong("selection_copy_ns",copyNs)
        putLong("selection_copy_cpu_ns",copyCpu)
        putLong("selection_copy_alloc_bytes",copyAlloc)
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


def select_getters(root):
    base=root/'composeApp/src/commonMain/kotlin/com/nuvio/app'
    hot_rels=('App.kt','AppGateOverlay.kt','MainAppContent.kt','RootTabHost.kt','MainTabsDestination.kt','features/home/HomeScreen.kt','features/library/LibraryScreen.kt')
    holdout_rels=('features/details/MetaDetailsScreen.kt','features/player/PlayerScreen.kt','features/search/SearchScreen.kt','features/player/PlayerControls.kt','features/player/PlayerControlActions.kt')
    def keys_for(rels,excluded):
        keys=[];seen=set(excluded)
        for rel in rels:
            p=base/rel
            if not p.is_file() or p.is_symlink():raise TrialError('Missing representative app source')
            for key in re.findall(r'\bRes\s*\.\s*string\s*\.\s*`?([A-Za-z0-9_]+)`?',p.read_text()):
                if key not in seen:seen.add(key);keys.append(key)
        return keys
    hot=keys_for(hot_rels,{'action_back'})
    direct=set(hot)|{'action_back'}
    holdout=keys_for(holdout_rels,direct)
    if not 64<=len(hot)<=300 or len(holdout)<64:raise TrialError('Unexpected independent getter fixture size')
    return direct,'\n'.join(f'    touch(Res.string.`{key}`)' for key in hot[:64]),'\n'.join(f'    touchHoldout(Res.string.`{key}`)' for key in holdout[:64])


def apk_identity(dest):
    names={variant+'.apk' for variant in VARIANTS}
    if not dest.is_dir() or dest.is_symlink() or {p.name for p in dest.iterdir()}!=names:
        raise TrialError('Unexpected synthetic APK transport inventory')
    result={}
    for name in sorted(names):
        path=dest/name
        if not path.is_file() or path.is_symlink() or not 1000<path.stat().st_size<64*1024**2:
            raise TrialError('Unexpected bounded synthetic APK')
        with path.open('rb') as binary:
            result[name]={'bytes':path.stat().st_size,'sha256':hashlib.file_digest(binary,'sha256').hexdigest()}
    return result

def verify_apk_identity(dest,expected):
    if not isinstance(expected,dict) or apk_identity(dest)!=expected:
        raise TrialError('Same-run synthetic APK identity differs')

def hosted_branch():
    return (os.environ.get('GITHUB_ACTIONS')=='true' and os.environ.get('GITHUB_EVENT_NAME')=='push'
            and os.environ.get('GITHUB_REF')=='refs/heads/dot/ci-qualify-packed-resource-art')

def compile_apks(root,dest):
    if not hosted_branch() or (root/'local.properties').exists() or (root/'local.properties').is_symlink() or any(name in os.environ for name in ('NUVIO_LOCAL_PROPERTIES_BASE64','LOCAL_PROPERTIES_BASE64')):raise TrialError('Expected isolated hosted synthetic checkout')
    settings=root/'settings.gradle.kts';original_settings=settings.read_bytes();created=[]
    if dest.exists() or dest.is_symlink():raise TrialError('Expected fresh isolated APK directory')
    dest.mkdir(parents=True)
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        files=ORACLE.generated(root)
        strings={str(p):v for p,v in files.items() if p.parts[0]=='commonMain' and re.fullmatch(r'String\d+\.commonMain\.kt',p.name)}
        encoded,helper,metrics=ORACLE.outline(strings)
        packed,proof=pack_outline(encoded)
        if helper or metrics['item_calls']!=93637 or proof['packed_groups']!=4539:raise TrialError('Actual descriptor workload changed')
        print(json.dumps({'stage':'fixed_width_static_oracle',**proof},sort_keys=True),flush=True)
        direct,representative,holdout=select_getters(root)
        selective,unused,selective_metrics=ORACLE.outline(strings,direct_keys=direct)
        hybrid,hybrid_proof=pack_outline(selective)
        hybrid=defer_tables(hybrid)
        if unused or selective_metrics['direct_groups']!=len(direct) or hybrid_proof['packed_groups']!=selective_metrics['encoded_groups']:
            raise TrialError('Unexpected selective descriptor inventory')
        print(json.dumps({'stage':'hybrid_static_oracle','direct_keys':len(direct),**hybrid_proof},sort_keys=True),flush=True)
        wide,wide_proof=pack_outline(selective,wide=True)
        groups=verify_set_uniqueness(strings)
        arrayset,decoder_count=array_sets(wide)
        wide=defer_tables(wide);arrayset=defer_tables(arrayset)
        if wide_proof['packed_groups']!=hybrid_proof['packed_groups']:raise TrialError('Wide candidate descriptor inventory differs')
        print(json.dumps({'stage':'wide_hybrid_static_oracle','direct_keys':len(direct),**wide_proof},sort_keys=True),flush=True)
        print(json.dumps({'stage':'array_set_static_oracle','semantic_unique_groups':groups,'array_decoders':decoder_count,'hash_insertions_eliminated':wide_proof['packed_items']},sort_keys=True),flush=True)
        variants={'original':files,'wide':{**files,**{pathlib.Path(p):v for p,v in wide.items()}},'arrayset':{**files,**{pathlib.Path(p):v for p,v in arrayset.items()},ARRAY_SET_SOURCE:ARRAY_SET}}
        mod=ORACLE.make_module(root);created.append(mod)
        app=make_app(root);created.append(app)
        for variant in ('arrayset','wide','original'):
            ORACLE.write_sources(mod,variants[variant]);probe=mod/'src/androidMain/kotlin/com/nuvio/resourceoracle/ArtProbe.kt';probe.parent.mkdir(parents=True,exist_ok=True);probe.write_text(PROBE.replace('__REPRESENTATIVE_GETTERS__',representative).replace('__HOLDOUT_GETTERS__',holdout))
            profile=ORACLE.run(root,'build_minified_art_'+variant,[f':{ORACLE.MODULE}:clean',f':{APP}:clean',f':{APP}:assembleRelease'])
            apks=list((app/'build/outputs/apk/release').glob('*.apk'))
            if len(apks)!=1 or apks[0].is_symlink() or apks[0].stat().st_size>64*1024**2:raise TrialError('Unexpected synthetic ART APK')
            shutil.copyfile(apks[0],dest/(variant+'.apk'))
            with zipfile.ZipFile(apks[0]) as z:dex_bytes=sum(e.file_size for e in z.infolist() if re.fullmatch(r'classes(?:[2-9]|[1-9]\d+)?\.dex',e.filename))
            classfiles=list((mod/'build/classes/kotlin/android/main').rglob('*.class'))
            if not classfiles or not dex_bytes:raise TrialError('Missing actual resource compiler or DEX output')
            print(json.dumps({'stage':'art_probe_apk','variant':variant,'bytes':apks[0].stat().st_size,'dex_bytes':dex_bytes,'resource_class_bytes':sum(p.stat().st_size for p in classfiles),'resource_compile_ms':ORACLE.profile_ms(profile,f':{ORACLE.MODULE}:compileAndroidMain'),'r8_task_ms':ORACLE.profile_ms(profile,f':{APP}:minifyReleaseWithR8')},sort_keys=True),flush=True)
        identity=apk_identity(dest)
        with open(os.environ['GITHUB_OUTPUT'],'a') as handle:handle.write('apk_identity='+json.dumps(identity,separators=(',',':'))+'\n')
        print(json.dumps({'stage':'synthetic_apk_transport_identity','identity':identity},sort_keys=True),flush=True)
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
    if results['resource_keys']!=4786 or results['resource_items']!=93637 or results['representative_keys']!=64 or results['holdout_keys']!=64:raise TrialError('Unexpected actual descriptor workload')
    if any(results[k]<=0 for k in METRICS if k.endswith('_ns')):raise TrialError('Invalid ART time measurement')
    return results


def adb(*args,timeout=120):
    result=subprocess.run(['adb','-s','emulator-5554',*args],capture_output=True,text=True,timeout=timeout,check=False)
    if result.returncode:raise TrialError('Isolated emulator command failed')
    return result.stdout


def run_apks(dest):
    if not hosted_branch():raise TrialError('Expected isolated hosted emulator')
    verify_apk_identity(dest,json.loads(os.environ['EXPECTED_APK_IDENTITY']))
    if adb('shell','getprop','sys.boot_completed').strip()!='1':raise TrialError('Android emulator not ready')
    sdk=adb('shell','getprop','ro.build.version.sdk').strip()
    if sdk!='35':raise TrialError('Unexpected fixed ART SDK')
    measurements={v:[] for v in VARIANTS};fingerprints=set();representative_hashes=set();holdout_hashes=set()
    orders=(('original','wide','arrayset'),('arrayset','original','wide'),('wide','arrayset','original'),('original','arrayset','wide'),('wide','original','arrayset'),('arrayset','wide','original'))
    orders=orders+tuple(reversed(orders))
    for index,order in enumerate(orders):
        for variant in order:
            apk=dest/(variant+'.apk')
            if not apk.is_file() or apk.is_symlink():raise TrialError('Missing isolated variant APK')
            if 'Success' not in adb('install','-r',str(apk)):raise TrialError('APK installation not confirmed')
            if 'Success' not in adb('shell','pm','clear',PACKAGE):raise TrialError('Fresh app state not confirmed')
            if 'Success' not in adb('shell','cmd','package','compile','--reset',PACKAGE):raise TrialError('ART compilation state reset not confirmed')
            adb('shell','am','force-stop',PACKAGE)
            result=parse_result(adb('shell','am','instrument','-w','-r',COMPONENT,timeout=180))
            fingerprints.add(result['descriptor_fingerprint']);representative_hashes.add(result['representative_hash']);holdout_hashes.add(result['holdout_hash']);measurements[variant].append(result)
            print(json.dumps({'stage':'art_resource_cold_process','round':index+1,'variant':variant,'sdk':sdk,**{k:v for k,v in result.items() if k!='descriptor_fingerprint'}},sort_keys=True),flush=True)
    if len(fingerprints)!=1 or len(representative_hashes)!=1 or len(holdout_hashes)!=1:raise TrialError('Actual ART ordered descriptor or representative getter fingerprints differ')
    for v,rows in measurements.items():
        summary={k:round(statistics.median(r[k] for r in rows)) for k in METRICS}
        print(json.dumps({'stage':'art_resource_median','variant':v,'trials':len(rows),'exact_runtime_descriptor_fingerprint':True,**summary,'physical_phone_claim':False,'full_app_startup_claim':False},sort_keys=True),flush=True)
        if v!='original':
            paired={k:round(statistics.median(row[k]/base[k] for row,base in zip(rows,measurements['original'])),4)
                for k in METRICS if k.endswith('_ns')}
            print(json.dumps({'stage':'art_resource_paired_ratio','variant':v,'rounds':len(rows),'candidate_over_original':paired},sort_keys=True),flush=True)

class Tests(unittest.TestCase):
    def test_fixed_packed_roundtrip_across_widths_and_escape(self):
        rows=[(0,0,1),(63,1048575,4095),(2,29,7),(17,512,44)]
        bits=(6,20,12)
        encoded=pack_rows(rows,bits)
        self.assertEqual(unpack_rows(encoded,bits),rows)
        self.assertEqual(len(encoded),4*7)
        self.assertEqual(kotlin_literal(chr(92)),chr(92)*2)
        for invalid in ('!'+encoded[1:],encoded[:-1],chr(126)*len(encoded)):
            with self.assertRaises(TrialError):unpack_rows(invalid,bits)
        with self.assertRaises(TrialError):pack_rows([(64,0,1)],bits)
    def test_wide_fixed_rows_and_no_surrogate_units(self):
        rows=[(0,0,1),(63,524287,2047),(4,127,99)]
        bits=(6,19,11)
        encoded=pack_rows_wide(rows,bits)
        self.assertEqual(len(encoded),9)
        self.assertTrue(all(1<=ord(ch)<=32768 for ch in encoded))
        self.assertEqual(unpack_rows_wide(encoded,bits),rows)
        self.assertEqual(wide_literal(chr(1)+chr(32768)),r'\u0001\u8000')
        for bad in (encoded[:-1],chr(0)+encoded[1:],chr(32768)*len(encoded)):
            with self.assertRaises(TrialError):unpack_rows_wide(bad,bits)
        source=ORACLE.Tests().fixture()
        encoded_sources,_,_=ORACLE.outline({'fake.kt':source})
        transformed,proof=pack_outline(encoded_sources,wide=True)
        self.assertTrue(proof['exact_encoded_source_inverse'])
        self.assertIn('.code - 1',transformed['fake.kt'])
        self.assertIn(r'\u',transformed['fake.kt'])

    def test_path_lookup_replaces_only_exact_contiguous_switch(self):
        fixture=ORACLE.Tests().fixture()
        encoded,_,_=ORACLE.outline({'fake.kt':fixture})
        packed,_=pack_outline(encoded,wide=True)
        changed,count=index_paths(packed)
        self.assertGreater(count,0)
        self.assertIn('private val nuvioResourcePaths: Array<String> = arrayOf(',changed['fake.kt'])
        self.assertIn('nuvioResourcePaths.getOrNull(index)',changed['fake.kt'])
        self.assertNotIn('when (index)',changed['fake.kt'])
        self.assertIn('private object NuvioPackedResourceTables',defer_tables(changed)['fake.kt'])
        bad=dict(packed);bad['fake.kt']=bad['fake.kt'].replace('    0 ->','    8 ->',1)
        with self.assertRaises(TrialError):index_paths(bad)
    def test_array_set_requires_semantic_uniqueness_and_replaces_exact_decoder(self):
        fixture=ORACLE.Tests().fixture()
        encoded,_,_=ORACLE.outline({'fake.kt':fixture})
        packed,_=pack_outline(encoded,wide=True)
        self.assertGreater(verify_set_uniqueness({'fake.kt':fixture}),0)
        compact,count=array_sets(packed)
        self.assertEqual(count,1)
        self.assertIn('return NuvioResourceItemSet(Array(count)',compact['fake.kt'])
        self.assertNotIn('LinkedHashSet<ResourceItem>',compact['fake.kt'])
        self.assertIn('internal class NuvioResourceItemSet',ARRAY_SET)
        match=ORACLE.ITEM.search(fixture)
        duplicate=fixture[:match.end()]+', '+match.group()+fixture[match.end():]
        with self.assertRaises(TrialError):verify_set_uniqueness({'fake.kt':duplicate})
        one=match.group().replace('LanguageQualifier("fr"),','LanguageQualifier("fr"), RegionQualifier("CA"),')
        reordered=one.replace('LanguageQualifier("fr"), RegionQualifier("CA"),','RegionQualifier("CA"), LanguageQualifier("fr"),')
        duplicate=fixture[:match.start()]+one+', '+reordered+fixture[match.end():]
        with self.assertRaises(TrialError):verify_set_uniqueness({'fake.kt':duplicate})
        changed=dict(packed);changed['fake.kt']=changed['fake.kt'].replace('result.add(', 'result.plus(')
        with self.assertRaises(TrialError):array_sets(changed)

    def test_array_set_helper_is_written_inside_the_kmp_kotlin_source_root(self):
        # ORACLE.write_sources receives paths relative to src/, not source-set roots.
        with tempfile.TemporaryDirectory() as d:
            mod=pathlib.Path(d)
            ORACLE.write_sources(mod,{ARRAY_SET_SOURCE:ARRAY_SET})
            root=mod/'src/commonMain/kotlin'
            self.assertEqual(list(root.rglob('NuvioResourceItemSet.kt')), [root/'nuvio/composeapp/generated/resources/NuvioResourceItemSet.kt'])
            self.assertEqual((mod/'src'/ARRAY_SET_SOURCE).read_text(),ARRAY_SET)

    def test_packed_outline_inverse_and_no_variable_decoder(self):
        source=ORACLE.Tests().fixture()
        encoded,_,_=ORACLE.outline({'fake.kt':source})
        transformed,proof=pack_outline(encoded)
        self.assertEqual(proof['packed_groups'],1)
        self.assertTrue(proof['exact_encoded_source_inverse'])
        self.assertNotIn('nuvioReadResourceNumber',transformed['fake.kt'])
        self.assertIn('nuvioPackedResourceItems',transformed['fake.kt'])
    def test_selective_direct_literal_and_deferred_tables(self):
        foo=ORACLE.Tests().fixture()
        bar=foo.split('\n',1)[1].replace('string:foo','string:bar').replace('"foo"','"bar"')
        source=foo+bar
        encoded,_,m=ORACLE.outline({'fake.kt':source},direct_keys={'foo'})
        self.assertEqual(m['direct_groups'],1)
        self.assertEqual(m['encoded_groups'],1)
        self.assertIn(foo.split('\n',1)[1],encoded['fake.kt'])
        packed,proof=pack_outline(encoded)
        result=defer_tables(packed)
        self.assertIn('private object NuvioPackedResourceTables',result['fake.kt'])
        self.assertRegex(result['fake.kt'],r'NuvioPackedResourceTables[0-9a-f]{16}\.nuvioResourceQualifiers')
        self.assertIn(foo.split('\n',1)[1],result['fake.kt'])
        self.assertEqual(proof['packed_groups'],1)
        with self.assertRaises(ORACLE.TrialError):ORACLE.outline({'fake.kt':source},direct_keys={'missing'})

    def test_private_table_classes_are_unique_per_generated_file(self):
        fixture=ORACLE.Tests().fixture()
        encoded,_,_=ORACLE.outline({'commonMain/String0.commonMain.kt':fixture,'commonMain/String1.commonMain.kt':fixture})
        packed,_=pack_outline(encoded)
        deferred=defer_tables(packed)
        classes=[re.search(r'private object (NuvioPackedResourceTables[A-Za-z0-9_]+)',text).group(1) for text in deferred.values()]
        self.assertEqual(len(set(classes)),2)
        for name,text in zip(classes,deferred.values()):
            self.assertIn(name+'.nuvioResourcePath',text)

    def test_transport_manifest_requires_exact_three_files_and_bytes(self):
        with tempfile.TemporaryDirectory() as d:
            base=pathlib.Path(d)
            for variant in VARIANTS:(base/(variant+'.apk')).write_bytes((variant*1000).encode())
            expected=apk_identity(base)
            self.assertEqual(len(expected),3)
            verify_apk_identity(base,expected)
            (base/'extra.apk').write_bytes(b'wrong')
            with self.assertRaises(TrialError):verify_apk_identity(base,expected)
            (base/'extra.apk').unlink()
            (base/'original.apk').write_bytes(b'x'*8000)
            with self.assertRaises(TrialError):verify_apk_identity(base,expected)

    def test_complete_actual_result_is_required(self):
        good='INSTRUMENTATION_CODE: -1\nINSTRUMENTATION_RESULT: descriptor_fingerprint='+'a'*64+'\n'+''.join('INSTRUMENTATION_RESULT: '+k+'='+str({'resource_keys':4786,'resource_items':93637,'representative_keys':64,'holdout_keys':64}.get(k,12))+'\n' for k in METRICS)
        self.assertEqual(parse_result(good)['resource_items'],93637)
        for invalid in (good.replace('-1','0'),good.replace('93637','1'),good+'INSTRUMENTATION_RESULT: first_access_ns=999\n',good+'INSTRUMENTATION_RESULT: failure_type=bad\n'):
            with self.assertRaises(TrialError):parse_result(invalid)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);mode=p.add_mutually_exclusive_group(required=True);mode.add_argument('--self-test',action='store_true');mode.add_argument('--build',action='store_true');mode.add_argument('--run',action='store_true');mode.add_argument('--verify',action='store_true');p.add_argument('--dest',type=pathlib.Path);a=p.parse_args()
    if a.self_test:unittest.main(argv=[__file__])
    else:
        try:
            if a.dest is None:raise TrialError('Expected isolated APK directory')
            if a.build:compile_apks(pathlib.Path(__file__).resolve().parents[2],a.dest)
            elif a.verify:
                if not hosted_branch():raise TrialError('Expected isolated hosted verification')
                verify_apk_identity(a.dest,json.loads(os.environ['EXPECTED_APK_IDENTITY']))
            else:run_apks(a.dest)
        except (TrialError,ORACLE.TrialError,OSError,subprocess.SubprocessError,ValueError) as e:p.exit(1,'ART qualification failed: '+(str(e) if isinstance(e,(TrialError,ORACLE.TrialError)) else 'command failed')+'\n')
