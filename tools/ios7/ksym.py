# ksym.py SYMBOL [max bytes] : disassemble a function of the shipped xnu.macho by its symbol, with the words and the callees' names
import subprocess,struct,mmap,re,sys,capstone,bisect
KM="/root/asoft-watch/stale16-out/jobctl/kit/kernel/xnu.macho"
S=sorted((int(l.split()[0],16),l.split()[-1],l.split()[1]) for l in subprocess.run(["llvm-nm-18",KM],capture_output=True,text=True).stdout.split("\n") if len(l.split())==3)
N={}; [N.setdefault(a,n) for a,n,_ in S]; ks=sorted(N)
f=open(KM,"rb"); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); p=32; E=[]
for _ in range(struct.unpack_from("<I",d,16)[0]):
    c,z=struct.unpack_from("<II",d,p)
    if c==0x19: E.append(struct.unpack_from("<QQQQ",d,p+24))
    p+=z
off=lambda v: next((v-x+fo for x,_,fo,s in E if x<=v<x+s),None)
H=[(a,n,t) for a,n,t in S if sys.argv[1] in n]; print([(hex(a),n,t) for a,n,t in H][:8])
a=H[0][0]; e=ks[bisect.bisect_right(ks,a)]; mx=int(sys.argv[2]) if len(sys.argv)>2 else 600
md=capstone.Cs(capstone.CS_ARCH_ARM64,0); md.skipdata=True; o=off(a)
for x in md.disasm(d[o:o+min(e-a,mx)],a):
    m=re.search(r"#(0x[0-9a-f]+)$",x.op_str); n=N.get(int(m[1],16),"") if m and x.mnemonic in("bl","b") else ""
    print("%06x %08x %s %s %s"%(x.address&0xffffff,struct.unpack_from("<I",d,off(x.address))[0],x.mnemonic,x.op_str.replace("0xfffffff0",""),n))
