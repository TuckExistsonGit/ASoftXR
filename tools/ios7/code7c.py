#!/usr/bin/env python3
"""code7c.py CACHE IMAGE FROM TO: a range of a cache image, calls, selectors, strings and CFStrings named."""
import io,contextlib,sys,re
a=sys.argv[:]; sys.argv=["dis7.py",a[1],a[2]]; g={}
with contextlib.redirect_stdout(io.StringIO()): exec(open("/mnt/d/ios7/tools/dis7.py").read(),g)
c,stub,desc,md=(g[k] for k in ("c","stub","desc","md"))
def cf(v):
    try:
        d=c.rd(c.q(v+16),110).split(b"\0")[0]; return "CF\"%s\""%d.decode() if len(d)>2 and all(31<x<127 for x in d) else ""
    except Exception: return ""
r={}
for x in md.disasm(c.rd(int(a[3],16),int(a[4],16)-int(a[3],16)),int(a[3],16)):
    o=x.op_str; n=""; m=re.match(r"(\w+), #(0x[0-9a-f]+)$",o)
    if x.mnemonic=="adrp" and m: r[m.group(1)]=int(m.group(2),16)
    m=re.match(r"(\w+), (\w+), #(0x[0-9a-f]+|0)$",o)
    if x.mnemonic=="add" and m and m.group(2) in r: v=r[m.group(2)]+int(m.group(3),16); n=desc(v) or cf(v) or hex(v)
    m=re.match(r"(\w+), \[(\w+), #(0x[0-9a-f]+)\]$",o)
    if x.mnemonic=="ldr" and m and m.group(2) in r: v=r[m.group(2)]+int(m.group(3),16); n=desc(v) or hex(v)
    if x.mnemonic in("bl","b") and o.startswith("#"): v=int(o[1:],16); n=stub(v) or desc(v)
    if n or x.mnemonic in("cbz","cbnz","tbz","tbnz","ret","cmp","brk","blr","movz","orr") or x.mnemonic.startswith("b."): print("%x %-5s %-28s %s"%(x.address,x.mnemonic,o,n))
