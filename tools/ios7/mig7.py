import sys,re,struct,bisect,os,glob; sys.path.insert(0,'/mnt/d/ios7/tools')
from dsc7 import Cache
S=sys.argv[1]; T={}
for f in glob.glob(S+'/osfmk/mach/*.defs')+glob.glob(S+'/osfmk/device/*.defs')+glob.glob(S+'/osfmk/default_pager/*.defs')+glob.glob(S+'/osfmk/UserNotification/*.defs')+glob.glob(S+'/osfmk/atm/*.defs'):
    t=re.sub(r'/\*.*?\*/','',open(f,errors='replace').read(),flags=re.S); t=re.sub(r'//.*','',t)
    m=re.search(r'subsystem\s+(?:#if.*?#endif[^\n]*\n)?\s*(?:KernelServer|KernelUser)?\s*(\w+)\s+(\d+)\s*;',t,re.S) or re.search(r'subsystem.*?(\w+)\s+(\d+)\s*;',t,re.S)
    if not m: continue
    n=int(m[2]); body=t[m.end():]; # preprocessor: keep both arms only when they are alternatives with a skip
    lines=[]; stack=[]
    out=[]; 
    for l in body.split('\n'):
        s=l.strip()
        if s.startswith('#if'): stack.append([True,s]); continue
        if s.startswith('#el'): stack[-1][0]=False; continue
        if s.startswith('#endif'): stack.pop(); continue
        if all(x[0] for x in stack): out.append(l)
    for r in re.finditer(r'\b(skip)\s*;|\b(?:routine|simpleroutine)\s+(?:PREFIX\(\s*)?(\w+)',"\n".join(out)):
        T.setdefault(n,[]).append(('skip' if r[1] else r[2])+'@'+os.path.basename(f)); n+=1
c=Cache('/root/ios7/cache'); bad=0; tot=0
for im in ('libsystem_kernel.dylib','IOKit.framework/IOKit','Versions/A/IOKit'):
    try: b=c.find(im)[0]
    except IndexError: continue
    sy=[(v,n) for v,n in c.syms(b) if 'redacted' not in n]; ks=[v for v,_ in sy]
    for se in c.sects(b):
        if se[1]!='__text': continue
        code=c.rd(se[2],se[3]); ws=struct.unpack('<%dI'%(len(code)//4),code); reg={}
        for i,w in enumerate(ws):
            if w&0xffe00000==0x52800000: reg[w&31]=(w>>5)&0xffff
            elif w&0xffe00000==0x72a00000 and (w&31) in reg: reg[w&31]|=((w>>5)&0xffff)<<16
            elif w&0xffc003e0==0xb90003e0 or w&0xffc00000==0x29000000 or w&0xffc003e0==0xb90003e0:
                r=w&31 if w&0xffc00000!=0x29000000 else (w>>10)&31
                v=reg.get(r)
                if v and 200<=v<8000:
                    k=bisect.bisect_right(ks,se[2]+4*i)-1; fn=sy[k][1]; d=T.get(v,['?none'])
                    k2=fn.strip('_').lower().replace('_kernelrpc_','').replace('_external','')
                    if not any(x.split('@')[0].lower().replace('_','') in k2.replace('_','') or k2.replace('_','') in x.split('@')[0].lower().replace('_','') for x in d) and v>=200:
                        print(v,fn,'=>',d); bad+=1
                    tot+=1
print(tot,'ids,',bad,'to look at')
