# kstr.py KC TEXT : the whole string TEXT is in, its address, and where code or data points at it
import sys,struct,mmap,array
f=open(sys.argv[1],'rb'); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); p=32; E=[]
for _ in range(struct.unpack_from('<I',d,16)[0]):
    c,z=struct.unpack_from('<II',d,p)
    if c==0x19: a,vs,fo,s=struct.unpack_from('<QQQQ',d,p+24); E.append((d[p+8:p+24].rstrip(b'\0').decode(),a,fo,s))
    p+=z
base=min(a for _,a,_,s in E if s); H=set(); o=d.find(sys.argv[2].encode())
while o>=0:
    b=d.rfind(b'\0',0,o)+1; v=next((a+b-fo for _,a,fo,s in E if fo<=b<fo+s),None)
    if v and v not in H: H.add(v); print(hex(v),repr(d[b:d.find(b'\0',o)][:200]))
    o=d.find(sys.argv[2].encode(),o+1)
for nm,a,fo,s in E:
    s=s//8*8; w=array.array('I'); w.frombytes(d[fo:fo+s])
    if 'EXEC' in nm:
        want={}
        for h in H: want.setdefault((h-base)>>12,[]).append(h&0xfff)
        pc0=(a-base)>>2
        for k,x in enumerate(w):
            if x&0x9f000000!=0x90000000: continue
            im=((x>>29)&3)|(((x>>5)&0x7ffff)<<2)
            if im>>20: im-=1<<21
            lo=want.get(((pc0+k)>>10)+im)
            if lo:
                for q in range(k+1,min(k+8,len(w))):
                    y=w[q]
                    if y&0xffc00000==0x91000000 and (y>>5)&31==x&31 and (y>>10)&0xfff in lo: print('code',hex(a+4*q),'->',hex((y>>10)&0xfff))
    elif 'DATA' in nm:
        lo={(h-base)&0x3fffffff:h for h in H}
        for k in range(0,len(w),2):
            if w[k]&0x3fffffff in lo and w[k+1]: print('data',hex(a+4*k),'->',hex(lo[w[k]&0x3fffffff]))
