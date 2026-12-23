#!/usr/bin/env python3
"""ref7c.py CACHE IMAGE TEXT [BEFORE AFTER]: the code of a cache image around the uses of a C string or its CFString, named as dis7.py does."""
import sys,struct,io,contextlib,bisect
sys.path.insert(0,"/mnt/d/ios7/tools"); a=sys.argv[:]; sys.argv=["dis7.py",a[1],a[2]]
g={}
with contextlib.redirect_stdout(io.StringIO()): exec(open("/mnt/d/ios7/tools/dis7.py").read(),g)
c,b,desc,stub,md=(g[k] for k in ("c","b","desc","stub","md")); B,A=(int(a[4]),int(a[5])) if len(a)>5 else (60,30)
f=open(a[1],"rb").read(); vof=lambda o: next(m[0]+o-m[2] for m in c.maps if m[2]<=o<m[2]+m[1])
want=set(); t=a[3].encode()+b"\0"; o=f.find(t)
while o>=0:
    v=vof(o); want.add(v); pk=struct.pack("<Q",v); r=f.find(pk)
    while r>=0: want.add(vof(r)-16); r=f.find(pk,r+1)
    o=f.find(t,o+1)
s=[x for x in c.sects(b) if "__text" in str(x)][0]; print("section",s[:4],"wanted",[hex(x) for x in want])
nums=[x for x in s if isinstance(x,int)]; va=next(x for x in nums if x>0x180000000); sz=next(x for x in nums if 0x100<x<0x4000000)
W=struct.unpack("<%dI"%(sz//4),c.rd(va,sz//4*4)); ref={}
for i,w in enumerate(W):
    if w>>26 in (0x25,5): im=w&0x3ffffff; im-=(1<<26) if im>>25 else 0; ref[i]=va+4*(i+im)
    elif w&0x9f000000==0x90000000:
        im=((w>>29)&3)|(((w>>5)&0x7ffff)<<2); im-=(1<<21) if im>>20 else 0; pg=((va+4*i)&~0xfff)+(im<<12)
        for j in range(i+1,min(i+8,len(W))):
            x=W[j]
            if (x>>5)&31==w&31 and x>>22 in (0x244,0x3e5): ref[j]=pg+((x>>10)&0xfff)*(8 if x>>22==0x3e5 else 1); break
def nm(v):
    try:
        n=stub(v) or desc(v)
        if n and not n.startswith("<"): return n
        q=c.q(v); d=c.rd(q,60).split(b"\0")[0]
        if len(d)>2 and all(31<x<127 for x in d): return "@"+d.decode()
        d=c.rd(c.q(v+16),60).split(b"\0")[0]
        if len(d)>2 and all(31<x<127 for x in d): return 'CF"%s"'%d.decode()
    except Exception: pass
    return ""
for h in [i for i,v in ref.items() if v in want]:
    print("---",hex(va+4*h))
    for i in range(max(0,h-B),min(len(W),h+A)):
        for x in md.disasm(struct.pack("<I",W[i]),va+4*i):
            if i in ref or x.mnemonic in ("cbz","cbnz","tbz","tbnz","ret","cmp") or x.mnemonic.startswith("b."): print("%x %-5s %s   %s"%(x.address,x.mnemonic,x.op_str,nm(ref[i]) if i in ref else ""))
