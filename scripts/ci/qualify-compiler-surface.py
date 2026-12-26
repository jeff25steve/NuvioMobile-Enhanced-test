#!/usr/bin/env python3
"""Bounded read-only artifact surface inventory, not an automatic shrinker."""
import argparse
import collections
import hashlib
import io
import json
import os
import pathlib
import re
import subprocess
import tempfile
import unittest
import zipfile

SESSION=b'androidx/media3/session/'
OPENAPI=b'io/ktor/openapi/'
SESSION_CLASS='androidx/media3/session/BluetoothValidationActivity.class'
SESSION_AAR_SHA='bc7a495f10fb9964ffc76c50b3aea7e65af249d1b667af6713945a8dc181577e'
SESSION_CLASS_SHA='dcefbf1063d4fcb7380713625368ab0c32b35346fb89c002a1df4d4f804a4b9a'
MAX_ARTIFACT=256*1024**2
MAX_ENTRY=32*1024**2
MAX_NESTED=128*1024**2
MAX_CLASSES=250000
MAX_CLASS_BYTES=2*1024**3

class ProofError(RuntimeError):pass

def inventory(z):
    info=z.infolist();names=[i.filename for i in info]
    if len(names)!=len(set(names)) or any(n.startswith('/') or '..' in n.split('/') or '\\' in n for n in names):raise ProofError('Unexpected archive member')
    return {i.filename:i for i in info}

def scan_jar(z):
    entries=inventory(z);stats=collections.Counter();refs=collections.Counter()
    for name,i in entries.items():
        if not name.endswith('.class'):continue
        if i.file_size>MAX_ENTRY:raise ProofError('Class file exceeds scan bound')
        data=z.read(i);stats['class_count']+=1;stats['class_bytes']+=len(data)
        for prefix,label in ((SESSION,'session'),(OPENAPI,'openapi')):
            if not name.encode().startswith(prefix) and (prefix in data or prefix.replace(b'/',b'.') in data):refs[label]+=1
    return stats,refs

def scan_artifact(path):
    if not path.is_file() or path.is_symlink() or path.stat().st_size>MAX_ARTIFACT:raise ProofError('Invalid resolved artifact')
    stats=collections.Counter({'archive_bytes':path.stat().st_size});refs=collections.Counter()
    with zipfile.ZipFile(path) as a:
        names=inventory(a)
        if path.suffix=='.jar':
            c,r=scan_jar(a);stats.update(c);refs.update(r)
        elif path.suffix=='.aar':
            for name,i in names.items():
                if name=='classes.jar' or re.fullmatch(r'libs/[^/]+\.jar',name):
                    if i.file_size>MAX_NESTED:raise ProofError('Nested library exceeds scan bound')
                    with zipfile.ZipFile(io.BytesIO(a.read(i))) as j:c,r=scan_jar(j);stats.update(c);refs.update(r)
                elif not i.is_dir():
                    stats['non_class_archive_bytes']+=i.file_size
                    # Explicit manifest/other XML references, including runtime
                    # entrypoints that ordinary Kotlin import analysis misses.
                    if name.endswith('.xml') and i.file_size<=MAX_ENTRY:
                        data=a.read(i)
                        for prefix,label in ((SESSION,'session_xml'),(OPENAPI,'openapi_xml')):
                            if prefix in data or prefix.replace(b'/',b'.') in data:refs[label]+=1
        else:raise ProofError('Expected resolved JAR or AAR')
    return dict(stats),dict(refs)

def session_root(path):
    if hashlib.sha256(path.read_bytes()).hexdigest()!=SESSION_AAR_SHA:raise ProofError('Unexpected Media3 session AAR version or bytes')
    with zipfile.ZipFile(path) as a:
        inv=inventory(a);manifest=a.read('AndroidManifest.xml')
        if not all(token in manifest for token in (b'androidx.media3.session.BluetoothValidationActivity',b'android.permission.BLUETOOTH_PRIVILEGED',b'/internal/audio/media/',b'android:exported="true"')):raise ProofError('Unexpected platform Bluetooth compatibility root')
        with zipfile.ZipFile(io.BytesIO(a.read('classes.jar'))) as z:
            entries=inventory(z);data=z.read(SESSION_CLASS)
            if hashlib.sha256(data).hexdigest()!=SESSION_CLASS_SHA:raise ProofError('Unexpected Bluetooth validation class')
            refs={m.decode()+'.class' for m in re.findall(rb'androidx/media3/session/[A-Za-z0-9_/$]+',data)}
            if refs!={SESSION_CLASS}:raise ProofError('Bluetooth compatibility root now has internal class dependencies')
            classes=[x for x in entries if x.endswith('.class')]
            return {'session_classes':len(classes),'session_class_bytes':sum(entries[x].file_size for x in classes),'manifest_root_class_count':1,'manifest_root_class_bytes':len(data),'manifest_root_self_contained':True,'noncode_aar_members':len(inv)-1,'bluetooth_permission_retained_required':True}

def source_references(root):
    result=collections.Counter();paths=subprocess.check_output(['git','ls-files','-z','composeApp/src','androidApp/src','baselineProfile/src'],cwd=root).split(b'\0')
    for raw in paths:
        if not raw.endswith((b'.kt',b'.java',b'.xml')):continue
        p=root/os.fsdecode(raw)
        if not p.is_file() or p.is_symlink():raise ProofError('Missing tracked app source')
        if p.stat().st_size>MAX_ENTRY:raise ProofError('Tracked source exceeds scan bound')
        content=p.read_bytes()
        for prefix,label in ((SESSION,'session'),(OPENAPI,'openapi')):
            if prefix in content or prefix.replace(b'/',b'.') in content:result[label]+=1
    return dict(result)

def distinct_rows(rows):
    seen=set();distinct=[];repeated=0
    for row in rows:
        if not isinstance(row,dict) or set(row)!={'coordinate','path'}:raise ProofError('Malformed Gradle artifact inventory')
        coordinate=row['coordinate'];path=pathlib.Path(row['path'])
        if not isinstance(coordinate,str) or not path.is_absolute():raise ProofError('Expected absolute resolved artifact path')
        key=(coordinate,str(path))
        if key in seen:repeated+=1;continue
        seen.add(key);distinct.append(row)
    return distinct,repeated

def report(root,rows):
    if not isinstance(rows,list) or not 1<=len(rows)<=500:raise ProofError('Unexpected resolved graph inventory')
    rows,repeats=distinct_rows(rows)
    artifacts=[];session=None;totals=collections.Counter();inbound=collections.Counter();source=source_references(root);unknown=0
    for row in rows:
        if not isinstance(row,dict) or set(row)!={'coordinate','path'}:raise ProofError('Malformed Gradle artifact inventory')
        coord=row['coordinate'];p=pathlib.Path(row['path'])
        if not re.fullmatch(r'[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+',coord):raise ProofError('Unexpected module coordinate')
        if p.suffix not in ('.jar','.aar'):unknown+=1;continue
        stats,refs=scan_artifact(p);totals.update(stats);artifacts.append({'component':coord,**stats,'references':refs})
        if 'material-icons-extended' in coord:
            with p.open('rb') as binary:digest=hashlib.file_digest(binary,'sha256').hexdigest()
            print(json.dumps({'stage':'resolved_material_icon_identity','component':coord,'artifact_type':p.suffix,'sha256':digest,**stats},sort_keys=True),flush=True)
        if coord=='androidx.media3:media3-session:1.11.1':
            if session is not None:raise ProofError('Multiple actual session artifacts')
            session=session_root(p)
            refs={k:v for k,v in refs.items() if not k.startswith('session')}
        inbound.update(refs)
        if totals['class_count']>MAX_CLASSES or totals['class_bytes']>MAX_CLASS_BYTES:raise ProofError('Resolved class surface exceeds aggregate bound')
    # File dependencies are not Gradle ModuleComponentIdentifier artifacts.
    # Conservatively include every checked-in app AAR even if a fixed variant
    # does not consume it; this can only increase the potential reference count.
    for p in sorted((root/'composeApp/libs').glob('*.aar')):
        c,r=scan_artifact(p);inbound.update(r);totals.update(c);artifacts.append({'component':'local:'+p.name,**c,'references':r})
        if totals['class_count']>MAX_CLASSES or totals['class_bytes']>MAX_CLASS_BYTES:raise ProofError('Local class surface exceeds aggregate bound')
    if session is None:raise ProofError('Expected exact actual session dependency not resolved')
    print(json.dumps({'stage':'resolved_store_external_and_local_upper_bound','artifact_count':len(artifacts),'exact_repeated_artifact_rows':repeats,'unsupported_artifact_count':unknown,**totals,'app_source_reference_files':source,'inbound_reference_classes_and_xml':dict(inbound)},sort_keys=True),flush=True)
    for x in sorted(artifacts,key=lambda x:x.get('class_bytes',0),reverse=True)[:25]:print(json.dumps({'stage':'largest_compiler_visible_artifacts',**x},sort_keys=True),flush=True)
    for x in artifacts:
        if x['references']:print(json.dumps({'stage':'explicit_session_or_schema_reference_evidence','component':x['component'],'references':x['references']},sort_keys=True),flush=True)
    print(json.dumps({'stage':'session_entrypoint_oracle',**session,'external_class_refs':inbound['session'],'external_xml_refs':inbound['session_xml'],'app_source_reference_files':source.get('session',0),'unknown_artifacts':unknown,'static_candidate_only':True,'production_change':False},sort_keys=True),flush=True)


def execute(root):
    props=root/'local.properties'
    if os.environ.get('GITHUB_ACTIONS')!='true' or props.exists() or props.is_symlink() or any(name in os.environ for name in ('NUVIO_LOCAL_PROPERTIES_BASE64','LOCAL_PROPERTIES_BASE64')):raise ProofError('Expected isolated synthetic hosted environment')
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        with tempfile.TemporaryDirectory() as d:
            output=pathlib.Path(d)/'artifact-inventory.json';env=os.environ.copy();env['NUVIO_SURFACE_INVENTORY_FILE']=str(output)
            cmd=['./gradlew',':androidApp:nuvioCompilerSurfaceInventory','-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore','--init-script','scripts/gradle/compiler-surface-inventory.init.gradle','--no-configuration-cache','--no-build-cache','--console=plain','--stacktrace','--max-workers=2','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
            with tempfile.TemporaryFile() as log:
                r=subprocess.run(cmd,cwd=root,env=env,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=420)
                if log.tell()>32*1024**2:raise ProofError('Dependency resolution diagnostic exceeded bound')
                log.seek(0);text=log.read().decode('utf-8',errors='replace')
                print(json.dumps({'stage':'actual_resolved_runtime_artifacts','gradle_exit':r.returncode,'dependency_failure':'Could not resolve' in text,'configuration_missing':'Configuration with name' in text},sort_keys=True),flush=True)
                if r.returncode:
                    # No raw Gradle log values, paths or stack traces published.
                    markers=('Could not create task','Could not find method','No signature of method','No such property','unknown property','No matching variant','No variants exist','SDK location not found','NDK','cargo-ndk','cargo','Could not initialize class','Could not compile initialization script','Could not resolve','not found','not allowed','Cannot change','Cannot query','unable to resolve class','Missing fresh temporary inventory path','Unexpected artifact component','Expected resolvable Store runtime graph','Could not determine the dependencies','Unsupported class file major version','OutOfMemoryError','Killed')
                    exceptions=sorted(set(re.findall(r'(?m)^Caused by: ([A-Za-z0-9_.$]+):',text)))[:12]
                    reason=[]
                    # Scope to the conventional Gradle failure summary in the
                    # synthetic run. Redact URLs, filesystem paths, credentials
                    # and long opaque values; retain only a bounded error shape.
                    lines=text.splitlines()
                    start=next((i for i,line in enumerate(lines) if line.strip()=='* What went wrong:'),None)
                    source=lines[start+1:start+5] if start is not None else [line for line in lines if line.lstrip().startswith(('Error:','FAILURE:','Unrecognized','Unknown command-line','Invalid','Exception','Task '))][-4:]
                    for line in source:
                        if not line.strip() or line.lstrip().startswith('* '):continue
                        line=re.sub(r'(?i)\b(?:https?://|file:)[^\s]+','<url>',line)
                        line=re.sub(r'(?i)(password|token|secret|authorization|dsn|api[_-]?key)\s*[:=]\s*[^\s]+',r'\1=<redacted>',line)
                        line=re.sub(r'(?<![A-Za-z0-9])(?:/[^\s:]+|[A-Za-z]:\\[^\s]+)','<path>',line)
                        line=re.sub(r'[A-Za-z0-9_+/=-]{48,}','<opaque>',line)
                        reason.append(line.strip()[:250])
                    print(json.dumps({'stage':'bounded_failure_classification','markers':[m for m in markers if m in text],'exception_types':exceptions,'sanitized_failure_summary':reason},sort_keys=True),flush=True)
                    raise ProofError('Actual artifact graph resolution failed')
            if not output.is_file() or output.stat().st_size>2*1024**2:raise ProofError('Missing or oversized local artifact graph')
            report(root,json.loads(output.read_text()))
    finally:props.unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def test_explicit_references_and_count(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'test.jar'
            with zipfile.ZipFile(p,'w') as z:
                z.writestr('a/A.class',b'io/ktor/openapi/Something');z.writestr('androidx/media3/session/B.class',b'androidx/media3/session/C');z.writestr('a/B.class',b'androidx.media3.session.BluetoothValidationActivity')
            stats,refs=scan_artifact(p);self.assertEqual(stats['class_count'],3);self.assertEqual(refs,{'openapi':1,'session':1})
    def test_nested_archive_and_xml(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'test.aar';buf=io.BytesIO()
            with zipfile.ZipFile(buf,'w') as j:j.writestr('a/A.class',b'androidx/media3/session/B')
            with zipfile.ZipFile(p,'w') as a:a.writestr('classes.jar',buf.getvalue());a.writestr('AndroidManifest.xml',b'androidx.media3.session.BluetoothValidationActivity')
            stats,refs=scan_artifact(p);self.assertEqual(stats['class_count'],1);self.assertEqual(refs,{'session':1,'session_xml':1})
    def test_exact_duplicate_resolved_paths_deduplicated(self):
        rows=[{'coordinate':'g:a:1','path':'/tmp/a.jar'},{'coordinate':'g:a:1','path':'/tmp/a.jar'},{'coordinate':'g:a:1','path':'/tmp/other.jar'}]
        distinct,repeats=distinct_rows(rows)
        self.assertEqual(len(distinct),2);self.assertEqual(repeats,1)
        with self.assertRaises(ProofError):distinct_rows([{'coordinate':'g:a:1','path':'relative.jar'}])
    def test_rejects_bad_archive_entries(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'test.jar'
            with zipfile.ZipFile(p,'w') as z:z.writestr('../outside.class',b'bad')
            with self.assertRaises(ProofError):scan_artifact(p)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);mode=parser.add_mutually_exclusive_group(required=True);mode.add_argument('--run',action='store_true');mode.add_argument('--self-test',action='store_true');args=parser.parse_args()
    if args.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2])
        except (ProofError,subprocess.SubprocessError,OSError,json.JSONDecodeError,zipfile.BadZipFile) as e:parser.exit(1,'Surface qualification failed: '+(str(e) if isinstance(e,ProofError) else 'command or archive failed')+'\n')
