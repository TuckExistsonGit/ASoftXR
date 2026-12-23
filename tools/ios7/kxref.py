# functions of a kernelcache that use a string: kxref.py KC STRING [line-number to look for near a call]
import sys,struct,mmap,array,capstone
f=open(sys.argv[1],'rb'); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); want=sys.argv[2].encode()
def segs(o):
    n=struct.unpack_from('<I',d,o+16)[0]; p=o+32; r=[]; sub=[]
    for _ in range(n):
        c,z=struct.unpack_from('<II',d,p)
        if c==0x19: r.append((d[p+8:p+24].rstrip(b'\0').decode(),)+struct.unpack_from('<QQQQ',d,p+24))
        if c==0x80000035: va,fo,s=struct.unpack_from('<QQI',d,p+8); sub.append((d[p+s:d.find(b'\0',p+s)].decode(),va,fo))
        p+=z
    return r,sub
top,sub=segs(0); E=[(n,a,fo,s) for n,a,vs,fo,s in top]
def va(o): return next((a+o-fo for n,a,fo,s in E if fo<=o<fo+s),None)
def off(v): return next((v-a+fo for n,a,fo,s in E if a<=v<a+s),None)
hits=[]; o=d.find(want+b'\0')
while o>=0: hits.append(va(o)); o=d.find(want+b'\0',o+1)
print('string at',[hex(x) for x in hits if x])
md=capstone.Cs(capstone.CS_ARCH_ARM64,0); md.skipdata=True
for n,a,fo,s in E:
    if 'EXEC' not in n: continue
    w=array.array('I'); w.frombytes(d[fo:fo+s//4*4]); H=[h for h in hits if h]
    for k,x in enumerate(w):
        if x&0x9f000000!=0x90000000: continue
        im=((x>>29)&3)|(((x>>5)&0x7ffff)<<2); im-=(1<<21) if im>>20 else 0; pg=((a+4*k)&~0xfff)+(im<<12)
        for h in H:
            if pg==h&~0xfff:
                for j in range(k+1,min(k+6,len(w))):
                    if w[j]&0xffc00000==0x91000000 and (w[j]>>5)&31==x&31 and (w[j]>>10)&0xfff==h&0xfff: print('xref',hex(a+4*j))
if len(sys.argv)>4:
    print("--"); v,n=int(sys.argv[3],16),int(sys.argv[4])
    for i in md.disasm(d[off(v):off(v)+4*n],v): print('%x %s %s'%(i.address&0xffffffff,i.mnemonic,i.op_str))
