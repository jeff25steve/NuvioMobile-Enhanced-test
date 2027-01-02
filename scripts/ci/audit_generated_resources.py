#!/usr/bin/env python3
"""Compare separately generated, same-input Compose 1.13.0 source and data.

Only known Res public API visibility can change. Every other source byte,
including order, content-hash annotation, ResourceItem qualifiers, path, offset
and size, remains exact. Never normalize collector/internal implementation
visibility, whitespace, path, literals or source page ordering.

This is generated-output evidence, not proof of compiler, packaging or runtime.
"""
import argparse, hashlib, json, os, re, stat
from pathlib import Path

PACKAGE = 'nuvio.composeapp.generated.resources'
PACKAGE_PATH = PACKAGE.replace('.', '/')
MAX_ENTRY = 16 * 1024 * 1024
MAX_TOTAL = 256 * 1024 * 1024
MAX_FILES = 20000
FAMILIES = r'(?:string|drawable|font|plurals|array)'
COLLECTORS = r'(?:Drawable|Font|PluralString|StringArray|String)'
KEY = r'(?:[A-Za-z_][A-Za-z0-9_]*|`[^`\r\n]+`)'
# Restrict each permitted visibility change to the expected generated file role.
ACCESSOR = re.compile(r'^internal (?=val Res\.' + FAMILIES + r'\.' + KEY + r':)')
COLLECTOR = re.compile(r'^internal (?=(?:actual |expect )?val Res\.all' + COLLECTORS + r'Resources:)')
RES = re.compile(r'^internal (?=object Res\s*\{)')
RES_NESTED = re.compile(r'^(  )internal (?=object ' + FAMILIES + r'\b)')


def require(c, message):
    if not c: raise ValueError(message)


def inventory(root):
    require(root.is_dir() and not root.is_symlink(), 'invalid root directory')
    result = {}; total = 0
    for current, dirs, names in os.walk(root, followlinks=False):
        dirs.sort(); names.sort()
        for name in dirs:
            p = Path(current) / name
            require(not p.is_symlink() and p.is_dir(), 'unsafe generated directory')
        for name in names:
            p = Path(current) / name
            s = p.stat(follow_symlinks=False)
            require(stat.S_ISREG(s.st_mode), 'non-regular generated entry')
            total += s.st_size
            require(s.st_size <= MAX_ENTRY and total <= MAX_TOTAL and len(result) < MAX_FILES, 'generated inventory exceeds bound')
            rel = p.relative_to(root).as_posix()
            data = p.read_bytes()
            require(len(data) == s.st_size, 'generated entry changed during read')
            result[rel] = data
    require(result, 'empty generated inventory')
    return result


def role(name):
    parts = name.split('/')
    require(len(parts) >= 3 and name.endswith('.kt') and '/'.join(parts[1:-1]) == PACKAGE_PATH, 'unknown generated source path: '+name)
    if parts[0] == 'commonResClass' and parts[-1] == 'Res.kt': return 'res'
    if parts[0].endswith('ResourceCollectors') and parts[-1] in ('ActualResourceCollectors.kt','ExpectResourceCollectors.kt'): return 'collector'
    if parts[0].endswith('ResourceAccessors'): return 'accessor'
    raise ValueError('unknown generated source role: '+name)


def lex_line(line, state, depth):
    """Track multiline generated comments/strings; never rewrite their text.

    This is not a Kotlin parser. Unknown lexical layouts conservatively fail
    comparison rather than admitting visibility changes in literal content.
    Kotlin templates in normal strings are treated as part of the quoted text.
    """
    i=0
    while i<len(line):
        if state=='block':
            if line.startswith('/*',i): depth+=1;i+=2
            elif line.startswith('*/',i):
                depth-=1;i+=2
                if depth==0: state='code'
            else:i+=1
        elif state=='raw':
            if line.startswith('"""',i):state='code';i+=3
            else:i+=1
        elif state in ('string','char','backtick'):
            quote={'string':'"','char':"'",'backtick':'`'}[state]
            if state!='backtick' and line[i]=='\\':i+=2
            elif line[i]==quote:state='code';i+=1
            else:i+=1
        else:
            if line.startswith('//',i):break
            if line.startswith('/*',i):state='block';depth=1;i+=2
            elif line.startswith('"""',i):state='raw';i+=3
            elif line[i]=='"':state='string';i+=1
            elif line[i]=="'":state='char';i+=1
            elif line[i]=='`':state='backtick';i+=1
            else:i+=1
    require(state not in ('string','char','backtick'),'unexpected unterminated generated literal')
    return state,depth


def normalize_public(name, data):
    text = data.decode('utf-8', 'strict')
    require(f'package {PACKAGE}\n' in text or f'package {PACKAGE}\r\n' in text, 'unexpected resource package: '+name)
    kind = role(name); count=0; lines=[];state='code';depth=0
    for original in text.split('\n'):
        line=original
        if state=='code':
            if kind == 'accessor': line=ACCESSOR.sub('public ',line,count=1)
            elif kind == 'collector': line=COLLECTOR.sub('public ',line,count=1)
            else:
                line=RES.sub('public ',line,count=1)
                line=RES_NESTED.sub(r'\1public ',line,count=1)
        state,depth=lex_line(original,state,depth)
        count += line != original
        lines.append(line)
    require(state=='code','unterminated generated multiline token')
    return '\n'.join(lines).encode('utf-8'),count


def compare(base,candidate,complete_android=True):
    require(set(base)==set(candidate), 'generated file inventory differs: missing='+str(sorted(set(base)-set(candidate)))+' extra='+str(sorted(set(candidate)-set(base))))
    counts={'res':0,'collector':0,'accessor':0}; changed={}; source_bytes=0
    for name in sorted(base):
        kind=role(name);counts[kind]+=1
        expected,n=normalize_public(name,base[name]); source_bytes+=len(base[name]);actual=candidate[name]
        if expected != actual:
            # Report only line number, not content (resource strings unnecessary).
            bl=expected.splitlines(keepends=True);cl=actual.splitlines(keepends=True)
            index=next((i+1 for i,(l,r) in enumerate(zip(bl,cl)) if l!=r), min(len(bl),len(cl))+1)
            raise ValueError(f'generated semantic bytes differ: {name}:{index}')
        if n:changed[name]=n
    require(counts['res']==1 and counts['accessor']>0 and counts['collector']>0, 'missing generated root roles')
    if complete_android:
        require(any(k.startswith('commonMainResourceAccessors/') for k in base) and any(k.startswith('commonMainResourceCollectors/') for k in base) and any(k.startswith('androidMainResourceCollectors/') for k in base), 'missing required common/Android output roles')
    require(any(role(k)=='res' and v for k,v in changed.items()) and any(role(k)=='accessor' and v for k,v in changed.items()), 'no actual Res/accessor visibility migration observed')
    return {'files':len(base),'source_bytes_baseline':source_bytes,'roles':counts,'visibility_changes':sum(changed.values()),'visibility_changes_by_file':changed}


def compare_layout(base,candidate):
    require(set(base)==set(candidate), 'outlined layout source file inventory differs')
    changed=0
    for name in sorted(base):
        routed='commonMainResourceAccessors/'+name
        require(role(routed)=='accessor','unexpected outlined file')
        expected,n=normalize_public(routed,base[name]);changed+=n
        require(expected==candidate[name], 'outlined source bytes differ: '+name)
    require(changed>0,'no outlined accessor visibility migration observed')
    return {'files':len(base),'visibility_changes':changed,'baseline_bytes':sum(map(len,base.values()))}


def prepared_compare(base,candidate):
    require(set(base)==set(candidate),'prepared resource file inventory differs')
    changed=[k for k in sorted(base) if base[k]!=candidate[k]]
    require(not changed,'prepared resource payload differs: '+str(changed))
    h=hashlib.sha256()
    for k,data in sorted(base.items()): h.update(k.encode());h.update(b'\0');h.update(hashlib.sha256(data).digest())
    return {'files':len(base),'bytes':sum(map(len,base.values())),'digest':h.hexdigest()}


def main():
    p=argparse.ArgumentParser();p.add_argument('baseline_kotlin',type=Path);p.add_argument('candidate_kotlin',type=Path);p.add_argument('--baseline-prepared',type=Path);p.add_argument('--candidate-prepared',type=Path);p.add_argument('--baseline-layout',type=Path);p.add_argument('--candidate-layout',type=Path);a=p.parse_args()
    require((a.baseline_prepared is None)==(a.candidate_prepared is None),'supply both prepared roots')
    require((a.baseline_layout is None)==(a.candidate_layout is None),'supply both outlined roots')
    report=compare(inventory(a.baseline_kotlin),inventory(a.candidate_kotlin))
    if a.baseline_prepared: report['prepared']=prepared_compare(inventory(a.baseline_prepared),inventory(a.candidate_prepared))
    if a.baseline_layout: report['outlined']=compare_layout(inventory(a.baseline_layout),inventory(a.candidate_layout))
    print(json.dumps(report,sort_keys=True)); print('generated output parity only; compiler/APK/runtime proof remains required')

if __name__=='__main__':main()
