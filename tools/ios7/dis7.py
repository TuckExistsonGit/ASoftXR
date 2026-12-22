#!/usr/bin/env python3
"""dis7.py CACHE IMAGE FUNC...   disassemble functions of the iOS 7 cache, branch targets, adrp+add/ldr addresses, selrefs and strings named"""
import sys,bisect,re,struct
sys.path.insert(0,'/mnt/d/ios7/tools')
from dsc7 import Cache
import capstone
from capstone.arm64 import *
c=Cache(sys.argv[1]); b=c.find(sys.argv[2])[0]; S=c.syms(b); D={}
for v,n in S: D.setdefault(n,v)
ks=sorted(set(v for v,_ in S)); nm={}
for v,n in S: nm.setdefault(v,n)
AN={}
def glob(va):
    if va in nm: return nm[va]
    if not AN:
        starts=sorted(c.images); 
        AN['s']=[x[0] for x in starts]; AN['i']=starts
    k=bisect.bisect_right(AN['s'],va)-1
    if k<0: return ''
    im=AN['i'][k]
    if im[0] not in AN: AN[im[0]]=dict(c.syms(im[0]))
    return im[1].split('/')[-1]+':'+AN[im[0]].get(va,'?') if va in AN[im[0]] else ''
def stub(va):
    # adrp x16; ldr x16,[x16,#o]; br x16
    try: w=struct.unpack('<III',c.rd(va,12))
    except Exception: return ''
    if w[0]&0x9f00001f==0x90000010 and w[1]&0xffc003ff==0xf9400210 and w[2]==0xd61f0200:
        imm=((w[0]>>29)&3)|(((w[0]>>5)&0x7ffff)<<2); imm=imm-(1<<21) if imm>>20 else imm
        p=(va&~0xfff)+(imm<<12)+((w[1]>>10)&0xfff)*8
        return '->'+glob(c.q(p))
    return ''
md=capstone.Cs(capstone.CS_ARCH_ARM64,capstone.CS_MODE_LITTLE_ENDIAN); md.detail=True
def desc(va):
    g=glob(va)
    if g: return g
    try:
        s=c.rd(va,60)
        if s is None: return ''
        t=s.split(b'\0')[0]
        if len(t)>2 and all(32<=x<127 for x in t): return '"'+t.decode()+'"'
        q=struct.unpack('<Q',s[:8])[0]
        g=glob(q) if c.off(q) else ''
        if g: return '*'+g
        if c.off(q):
            t=c.rd(q,80).split(b'\0')[0]
            if len(t)>2 and all(32<=x<127 for x in t): return '*"'+t.decode()+'"'
    except Exception: pass
    return ''
def dis(name):
    va=int(name,16) if name.startswith('0x') else D.get(name) 
    if va is None: print('no',name,[n for n in D if name.strip('_') in n][:12]); return
    k=bisect.bisect_right(ks,va); end=ks[k] if k<len(ks) else va+0x400
    print('\n%s: %#x..%#x'%(name,va,end)); reg={}
    for i in md.disasm(c.rd(va,min(end-va,0x3000)),va):
        x=''
        o=i.operands
        if i.id==ARM64_INS_ADRP: reg[o[0].reg]=o[1].imm
        elif i.id==ARM64_INS_ADD and len(o)==3 and o[2].type==ARM64_OP_IMM and o[1].reg in reg:
            a=reg[o[1].reg]+(o[2].imm<<o[2].shift.value if o[2].shift.type else o[2].imm); x='%#x %s'%(a,desc(a)); reg[o[0].reg]=a
        elif i.mnemonic.startswith(('ldr','str')) and len(o)>1 and o[1].type==ARM64_OP_MEM and o[1].mem.base in reg:
            a=reg[o[1].mem.base]+o[1].mem.disp; x='[%#x] %s'%(a,desc(a))
            if i.mnemonic[0]=='l': reg.pop(o[0].reg,None)
        elif i.mnemonic in('bl','b'): x=nm.get(o[0].imm) or stub(o[0].imm) or glob(o[0].imm) or ('.' if va<=o[0].imm<end else '')
        elif i.id==ARM64_INS_ADR: x=desc(o[1].imm)
        print('%x %-7s %s%s'%(i.address&0xffffffff,i.mnemonic,i.op_str,('   ; '+x) if x and x!='.' else ''))
for f in sys.argv[3:]: dis(f)
