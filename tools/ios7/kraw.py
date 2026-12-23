import sys,struct,mmap,capstone
f=open(sys.argv[1],"rb"); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); E=[]; p=32
for _ in range(struct.unpack_from("<I",d,16)[0]):
    c,z=struct.unpack_from("<II",d,p)
    if c==0x19: E.append(struct.unpack_from("<QQQQ",d,p+24))
    p+=z
off=lambda v: next((v-a+fo for a,_,fo,s in E if a<=v<a+s),None)
def st(v):
    o=off(v)
    if o is None: return ""
    b=d[o:o+100].split(b"\0")[0]
    return "\"%s\""%b.decode() if len(b)>2 and all(31<c<127 for c in b) else ""
md=capstone.Cs(capstone.CS_ARCH_ARM64,0); md.skipdata=True; r={}
for a,b in zip(sys.argv[2::2],sys.argv[3::2]):
    a,b=int(a,16),int(b,16)
    for x in md.disasm(d[off(a):off(b)],a):
        n=""; o=x.op_str.split(", ")
        if x.mnemonic=="adrp": r[o[0]]=int(o[1][1:],16)
        if x.mnemonic in("add","ldr") and "!" not in x.op_str and len(o)>2 and o[-1].strip("]").startswith("#") and o[1].strip("[") in r: v=r[o[1].strip("[")]+int(o[-1].strip("]#"),16); n=hex(v)+" "+st(v)
        print("%x: %08x %-6s %s  %s"%(x.address&0xfffffff,struct.unpack_from("<I",d,off(x.address))[0],x.mnemonic,x.op_str,n))
    print()
