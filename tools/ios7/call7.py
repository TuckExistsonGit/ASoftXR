#!/usr/bin/env python3
"""call7.py BINARY SYMBOL|0xADDR|"text"... [-n BEFORE AFTER]: where an iOS 7 arm64 program calls an import, or refers to an address, a C string or the CFString of
a text; the code around each place with calls, strings and Objective-C selectors named."""
import sys,struct,capstone
a=sys.argv[1:]; B,A=30,30
if "-n" in a: i=a.index("-n"); B,A=int(a[i+1]),int(a[i+2]); del a[i:i+3]
d=open(a[0],"rb").read(); n=struct.unpack_from("<I",d,16)[0]; p=32; S=[]; sec=[]; bind={}
for _ in range(n):
    c,z=struct.unpack_from("<II",d,p)
    if c==0x19:
        S.append(struct.unpack_from("<QQQQ",d,p+24))
        for k in range(struct.unpack_from("<I",d,p+64)[0]):
            q=p+72+80*k; sec.append((d[q:q+16].rstrip(b"\0").decode(),)+struct.unpack_from("<QQI",d,q+32)+struct.unpack_from("<II",d,q+68))
    if c==2: so,sn,sto,_=struct.unpack_from("<IIII",d,p+8)
    if c==0xb: iso,isn=struct.unpack_from("<II",d,p+56)
    p+=z
off=lambda v: next((v-x+fo for x,_,fo,s in S if x<=v<x+s),None); vof=lambda o: next((x+o-fo for x,_,fo,s in S if fo<=o<fo+s),None)
q8=lambda v: struct.unpack_from("<Q",d,off(v))[0] if off(v) is not None else 0
def cstr(v):
    o=off(v)
    if o is None: return None
    b=d[o:o+120].split(b"\0")[0]
    return b.decode() if len(b)>1 and all(31<x<127 for x in b) else None
sym=lambda i: (lambda x: d[sto+x:d.find(b"\0",sto+x)].decode("latin1"))(struct.unpack_from("<I",d,so+16*i)[0])
ST={}; GOT={}
for nm,v,sz,fo,r1,r2 in sec:
    if nm=="__stubs":
        for k in range(sz//r2): ST[v+k*r2]=sym(struct.unpack_from("<I",d,iso+4*(r1+k))[0])
    if nm in("__got","__la_symbol_ptr","__nl_symbol_ptr"):
        for k in range(sz//8):
            i=struct.unpack_from("<I",d,iso+4*(r1+k))[0]
            if not i&0xc0000000: GOT[v+8*k]=sym(i)
def name(v):
    if v in ST: return ST[v]
    if v in GOT: return "&"+GOT[v]
    s=cstr(v)
    if s: return '"%s"'%s
    t=q8(v); s=cstr(t) if t else None                 # a selector reference
    if s: return "@"+s
    s=cstr(q8(v+16)) if off(v+16) is not None else None # a CFString
    return 'CF"%s"'%s if s else ""
T=[x for x in sec if x[0]=="__text"][0]; W=struct.unpack_from("<%dI"%(T[2]//4),d,T[3]); base=T[1]
def adr(i):
    w=W[i]; im=((w>>29)&3)|(((w>>5)&0x7ffff)<<2); im-=(1<<21) if im>>20 else 0; return ((base+4*i)&~0xfff)+(im<<12)
want=set()
for w in a[1:]:
    if w.startswith("0x"): want.add(int(w,16)); continue
    want|={k for k,v in ST.items() if v==w}|{k for k,v in GOT.items() if v==w}
    o=d.find(w.encode()+b"\0")
    while o>=0:
        if d[o-1]==0:
            v=vof(o); want.add(v); pk=struct.pack("<Q",v); r=d.find(pk)
            while r>=0:
                want.add(vof(r)-16); want.add(vof(r)); r=d.find(pk,r+1)
        o=d.find(w.encode()+b"\0",o+1)
hit=[]; ref={}
for i,w in enumerate(W):
    if w>>26 in(0x25,5):
        im=w&0x3ffffff; im-=(1<<26) if im>>25 else 0; ref[i]=base+4*(i+im)
    elif w&0x9f000000==0x90000000:
        r=w&31; pg=adr(i)
        for j in range(i+1,min(i+8,len(W))):
            x=W[j]
            if (x>>5)&31!=r: continue
            if x>>22==0x244: ref[j]=pg+((x>>10)&0xfff); break
            if x>>22==0x3e5: ref[j]=pg+((x>>10)&0xfff)*8; break
            if x>>22==0xe5: ref[j]=pg+((x>>10)&0xfff); break
    elif w&0x9f000000==0x10000000:
        im=((w>>29)&3)|(((w>>5)&0x7ffff)<<2); im-=(1<<21) if im>>20 else 0; ref[i]=base+4*i+im
hit=[i for i,v in ref.items() if v in want]
M=capstone.Cs(capstone.CS_ARCH_ARM64,capstone.CS_MODE_ARM)
print("wanted",[hex(x) for x in sorted(want)][:12],"places",[hex(base+4*i) for i in hit])
for h in hit:
    print("---",hex(base+4*h))
    for i in range(max(0,h-B),min(len(W),h+A)):
        for x in M.disasm(struct.pack("<I",W[i]),base+4*i):
            m=x.mnemonic
            if i in ref or m in("cbz","cbnz","tbz","tbnz","ret","cmp","tst","csel","cset") or m.startswith("b."):
                print("%s%x %-7s%s   %s"%(">" if i==h else " ",x.address,m,x.op_str,name(ref[i]) if i in ref else ""))
