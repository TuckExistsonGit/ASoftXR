#!/usr/bin/env python3
"""kref.py KC FROM TO ADDR...: code between FROM and TO that reads or writes a global (adrp + ldr/str/add), with the function's start (pacibsp) for each place."""
import sys,struct,mmap
f=open(sys.argv[1],"rb"); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); E=[]; p=32
for _ in range(struct.unpack_from("<I",d,16)[0]):
    c,z=struct.unpack_from("<II",d,p)
    if c==0x19: E.append(struct.unpack_from("<QQQQ",d,p+24))
    p+=z
a,b=int(sys.argv[2],16),int(sys.argv[3],16); fo=next(a-v+o for v,_,o,s in E if v<=a<v+s); W=struct.unpack("<%dI"%((b-a)//4),d[fo:fo+(b-a)//4*4])
want=[int(x,16) for x in sys.argv[4:]]; K={0x3e5:("ldr",8),0x3e4:("str",8),0x244:("add",1),0x2e5:("ldr w",4),0x2e4:("str w",4),0xe5:("ldrb",1),0xe4:("strb",1)}
for i,w in enumerate(W):
    if w&0x9f000000!=0x90000000: continue
    im=((w>>29)&3)|(((w>>5)&0x7ffff)<<2); im-=(1<<21) if im>>20 else 0; pg=((a+4*i)&~0xfff)+(im<<12)
    for t in want:
        if pg!=t&~0xfff: continue
        for j in range(i+1,min(i+12,len(W))):
            x=W[j]; k=K.get(x>>22)
            if (x>>5)&31==w&31 and k and ((x>>10)&0xfff)*k[1]==t&0xfff:
                s=j
                while s>0 and W[s]!=0xd503237f: s-=1
                print(hex(t),k[0],"at",hex(a+4*j),"in",hex(a+4*s)); break
