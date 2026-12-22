import sys,struct,mmap,capstone
f=open(sys.argv[1],'rb'); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); E=[]; p=32
for _ in range(struct.unpack_from('<I',d,16)[0]):
    c,z=struct.unpack_from('<II',d,p)
    if c==0x19: E.append(struct.unpack_from('<QQQQ',d,p+24))
    p+=z
v,n=int(sys.argv[2],16),int(sys.argv[3]); o=next(v-a+fo for a,_,fo,s in E if a<=v<a+s)
md=capstone.Cs(capstone.CS_ARCH_ARM64,0); md.skipdata=True
for i in md.disasm(d[o:o+4*n],v): print('%x %s %s'%(i.address&0xfffff,i.mnemonic,i.op_str.replace('0xfffffe000','')))
