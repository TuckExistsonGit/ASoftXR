import sys,json,struct,collections; sys.path.insert(0,'/mnt/d/ios7/tools')
from dsc7 import Cache
import capstone; from capstone.arm64 import *
c=Cache('/root/ios7/cache'); md=capstone.Cs(capstone.CS_ARCH_ARM64,0); md.detail=True
def track(code,va,onstr=None,onld=None):
    reg={}
    for x in md.disasm(code,va):
        o=x.operands
        if x.id==ARM64_INS_ADRP: reg[o[0].reg]=o[1].imm
        elif x.id==ARM64_INS_ADD and len(o)==3 and o[2].type==ARM64_OP_IMM and o[1].reg in reg: reg[o[0].reg]=reg[o[1].reg]+(o[2].imm<<o[2].shift.value)
        elif x.id==ARM64_INS_MOVZ: reg[o[0].reg]=o[1].imm
        elif x.id in(ARM64_INS_STR,) and onstr: onstr(x,reg)
        elif x.mnemonic.startswith('ldr') and o[0].type==ARM64_OP_REG: reg.pop(o[0].reg,None)
# 1. public names
b=c.find('OpenGLES.framework/OpenGLES')[0]; S=c.syms(b); ks=[v for v,_ in S]; pub={}; miss=[]
for i,(v,n) in enumerate(S):
    if not(n.startswith('_gl') and n[3].isupper()): continue
    end=ks[i+1] if i+1<len(ks) else v+160; L=list(md.disasm(c.rd(v,min(end-v,200)),v)); off=None
    src={}
    for x in L:
        o=x.operands
        if x.mnemonic in('br','blr'): off=src.get(o[0].reg); break
        if x.mnemonic=='ldr' and o[1].type==ARM64_OP_MEM: src[o[0].reg]=o[1].mem.disp
        elif x.id==ARM64_INS_ADD and o[2].type==ARM64_OP_IMM: src[o[0].reg]=o[2].imm<<o[2].shift.value
    if off is None or off<0x28: miss.append(n)
    else: pub.setdefault((off-0x28)//8,[]).append(n[1:])
# 2. engine functions
g=c.find('GLEngine.bundle/GLEngine')[0]; G=dict(); 
for v,n in c.syms(g):
    if 'redacted' not in n: G.setdefault(v,n)
gs=dict((n,v) for v,n in c.syms(g)); st=gs['_gliInitDispatchTable']; eng=collections.defaultdict(set)
def onstr(x,reg):
    o=x.operands
    if o[1].type==ARM64_OP_MEM and o[0].reg in reg and o[1].mem.disp<0x2060 and o[1].mem.index==0 and 0x183ef0000<=reg[o[0].reg]<0x183fe4000: eng[o[1].mem.disp//8].add(reg[o[0].reg])
track(c.rd(st,0x183eff08c-st),st,onstr)
json.dump({'pub':pub,'eng':{k:sorted(v) for k,v in eng.items()},'names':{str(k):v for k,v in G.items()}},open('/mnt/d/ios7/re/gltable.json','w'))
print('pub',len(pub),'missing',miss); print('engine',len(eng),'max',max(eng))
print({k:v for k,v in sorted(pub.items())[:12]})
only=[k for k in eng if k not in pub]; print('engine-only',len(only),[ (k,[G.get(a,hex(a)) for a in list(eng[k])[:2]]) for k in sorted(only)][:400])
