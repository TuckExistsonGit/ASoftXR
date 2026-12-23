# macops.py KC XNU HOOK : which MAC policies in the kernelcache implement HOOK, and where (chained fixups decoded: low 30 bits = offset from the base)
import sys,struct,mmap,re
f=open(sys.argv[1],'rb'); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ)
h=open(sys.argv[2]+'/security/mac_policy.h').read()
b=h[h.index('struct mac_policy_ops {'):]; b=b[:b.index('\n};')]
names=re.findall(r'^\s*mpo_\w+\s*\*?\s*(mpo_\w+);',b,re.M); idx=names.index('mpo_'+sys.argv[3])
n=struct.unpack_from('<I',d,16)[0]; p=32; E=[]
for _ in range(n):
    c,z=struct.unpack_from('<II',d,p)
    if c==0x19: a,vs,fo,s=struct.unpack_from('<QQQQ',d,p+24); E.append((d[p+8:p+24].rstrip(b'\0').decode(),a,fo,s))
    p+=z
base=min(a for _,a,_,s in E if s)
va=lambda o: next((a+o-fo for _,a,fo,s in E if fo<=o<fo+s),None)
off=lambda v: next((v-a+fo for _,a,fo,s in E if a<=v<a+s),None)
ptr=lambda o: (lambda q: base+(q&0x3fffffff) if q else 0)(struct.unpack_from('<Q',d,o)[0])
print('hooks',len(names),'index',idx,'base',hex(base))
for full in (b'Seatbelt sandbox policy\0',b'Apple Mobile File Integrity\0'):
    o=d.find(full)
    while o>=0:
        v=va(o)
        if v:
            low=(v-base)&0x3fffffff
            for nm,a,fo,s in E:
                if 'DATA' not in nm: continue
                q=d.find(struct.pack('<I',low),fo,fo+s)
                while q>=0:
                    if q%8==0 and struct.unpack_from('<Q',d,q)[0]&0x3fffffff==low:
                        ops=ptr(q+24); oo=off(ops)
                        if oo and d[oo:oo+8]!=b'\xff'*8:
                            e=ptr(oo+8*idx); print(full[:-1].decode(),'conf',hex(va(q-8)),'ops',hex(ops),sys.argv[3],hex(e))
                    q=d.find(struct.pack('<I',low),q+4,fo+s)
        o=d.find(full,o+1)
