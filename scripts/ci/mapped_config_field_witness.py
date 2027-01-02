"""Supplemental research-only mapped constructor field-role witness.

Requires the existing bounded mapped_dex_witness primary proof. Static representative
proof only; no app execution, network, all-getter or secret disclosure claim.
"""
import re
import mapped_dex_witness as w

FIELDS = ("backendUrl", "publishableKey")
FIELD = re.compile(r"^\s+java\.lang\.String ([^\s(]+) -> ([^\s]+)$")
CTOR = re.compile(r'invoke-direct(?:/range)? \{([^}]*)\}, (L[^;]+;)-><init>\(([^)]*)\)V')
REG = r"[vp][0-9]{1,5}"

def mapped_fields(path, config):
    p = w.regular(path, w.MAX_MAP)
    owner = obf = None
    mapped = {}
    total = 0
    with p.open('rb') as f:
        while True:
            raw = f.readline(65537)
            if not raw: break
            total += len(raw); w.check(total <= w.MAX_MAP and len(raw) <= 65536)
            line = raw.decode('utf-8','strict').rstrip('\r\n')
            header = w.CLASS.fullmatch(line)
            if header:
                owner,obf = header.groups()
                continue
            field = FIELD.fullmatch(line)
            if not field or owner != w.CONFIG or obf != config:
                continue
            original,name = field.groups()
            if original.startswith(w.CONFIG+'.'): original = original[len(w.CONFIG)+1:]
            if original not in FIELDS: continue
            w.check(original not in mapped and re.fullmatch(r"[A-Za-z0-9_$-]+",name))
            mapped[original] = name
    w.check(set(mapped)==set(FIELDS) and len(set(mapped.values()))==2)
    return mapped

def constructor_signature(primary_code, klass, method, config):
    cfg = w.descriptor(config)
    matches = [m for line in w.method_lines(primary_code, klass, method, config)
               if (m:=CTOR.fullmatch(line)) and m[2]==cfg]
    w.check(len(matches)==1 and matches[0][3].startswith(w.STRING+w.STRING))
    return matches[0][3]

def constructor_lines(code, config, arguments):
    w.check(len(code)<=w.MAX_CODE)
    cfg = w.descriptor(config)
    headers = [l for l in code.splitlines() if l.startswith(".class ")]
    w.check(not headers or (len(headers)==1 and headers[0].split()[-1]==cfg))
    if not headers: w.check(sum(l.startswith(".method ") for l in code.splitlines())==1)
    target = "<init>("+arguments+")V"
    found=[];active=None
    for raw in code.splitlines():
        line=raw.strip()
        if line.startswith(".method "):
            w.check(active is None)
            if line.split()[-1]==target:
                w.check("constructor" in line.split() and "static" not in line.split())
                active=[]
            else: active=False
        elif line==".end method":
            if isinstance(active,list):found.append(active)
            active=None
        elif isinstance(active,list):
            active.append(line);w.check(len(active)<=2048)
    w.check(active is None and len(found)==1)
    return found[0]

def prove_constructor(code, config, arguments, fields):
    w.check(arguments.startswith(w.STRING+w.STRING) and set(fields)==set(FIELDS) and len(set(fields.values()))==2)
    body=constructor_lines(code,config,arguments);cfg=w.descriptor(config)
    width=w.argument_width(arguments)+1
    counts=[(m[1],int(m[2])) for line in body if (m:=re.fullmatch(r"\.(registers|locals) ([0-9]{1,5})",line))]
    w.check(len(counts)==1)
    total=counts[0][1]+(width if counts[0][0]=="locals" else 0)
    w.check(width<=total<=65535)
    start=total-width
    def reg(s):
        w.check(re.fullmatch(REG,s));i=int(s[1:])
        if s[0]=="p":w.check(i<width);i+=start
        w.check(i<total);return i
    # Physical register aliasing: p0 receiver and p1/p2 original argument positions.
    values={start:"this",start+1:"url",start+2:"key"}
    targets={fields["backendUrl"]:"url",fields["publishableKey"]:"key"}
    written=set(); initialized=False; returned=False
    for line in body:
        if not line or line.startswith("#") or line.startswith((".registers ",".locals ",".line ",".prologue",".local ",".end local",".restart local")):continue
        w.check(not returned)
        m=re.fullmatch(rf"move-object(?:/from16|/16)? ({REG}), ({REG})",line)
        if m:
            values[reg(m[1])]=values.get(reg(m[2]));continue
        m=re.fullmatch(rf"move(?:/from16|/16)? ({REG}), ({REG})",line)
        if m:
            # Primitive move cannot carry a proven object identity.
            w.check(values.get(reg(m[2])) is None);values[reg(m[1])]=None;continue
        m=re.fullmatch(rf"const(?:/4|/16|/high16|-wide(?:/16|/32|/high16)?)? ({REG}), -?(?:0x[0-9a-fA-F]+|[0-9]+)(?:L)?",line)
        if m:
            r=reg(m[1]);values[r]=None
            if line.startswith("const-wide"):w.check(r+1<total);values[r+1]=None
            continue
        m=CTOR.fullmatch(line)
        if m:
            regs=w.registers(m[1])
            # No unknown constructor side effects or delegation, only direct Object init.
            w.check(not initialized and m[2]=="Ljava/lang/Object;" and m[3]=="" and len(regs)==1 and values.get(reg(regs[0]))=="this")
            initialized=True;continue
        m=re.fullmatch(rf"(iput(?:-object|-boolean|-byte|-char|-short|-wide)?) ({REG}), ({REG}), (L[^;]+;)->([^:]+):(.+)",line)
        if m:
            op,src,dst,owner,name,typ=m.groups()
            w.check(initialized and owner==cfg and values.get(reg(dst))=="this")
            source=values.get(reg(src))
            if name in targets:
                w.check(op=="iput-object" and typ==w.STRING and name not in written and source==targets[name])
                written.add(name)
            else:
                # Other ordinary fields are permitted only on same receiver. Never
                # write a proved receiver/role under another field or type.
                w.check(source is None and name not in targets)
                if op=="iput-wide":w.check(reg(src)+1<total and values.get(reg(src)+1) is None)
            continue
        if line=="return-void":
            w.check(initialized and written==set(targets));returned=True;continue
        # Any branch, throw, field read, unknown invocation, try/catch or opcode HOLD.
        w.check(False)
    w.check(returned and initialized and written==set(targets))
    return True

def verify(apkanalyzer, apk, mapping, label, env):
    """Fixed boolean only; fail closed if mapping or direct constructor is not proven."""
    w.check(label in ("a","b"))
    config,candidates=w.mapping_candidates(mapping);fields=mapped_fields(mapping,config)
    passed=0
    for klass,name in candidates:
        try:
            code=w.bounded_code(apkanalyzer,apk,klass,name,config,env)
            if not w.prove_method(code,klass,name,config,label):continue
            args=constructor_signature(code,klass,name,config)
            ctor=w.bounded_method_code(apkanalyzer,apk,config,"<init>("+args+")V",env)
            if prove_constructor(ctor,config,args,fields):passed+=1
        except (ValueError,OSError,UnicodeError,w.subprocess.SubprocessError):continue
    w.check(passed==1)
    return True
