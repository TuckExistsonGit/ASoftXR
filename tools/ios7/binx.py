# binx.py BINARY STRING [before after] : code of an iOS 7 program around the uses of a string (adrp+add), calls named by stub, strings shown
import sys,struct,re,capstone,subprocess
d=open(sys.argv[1],'rb').read(); want=sys.argv[2].encode(); B=int(sys.argv[3]) if len(sys.argv)>3 else 40; A=int(sys.argv[4]) if len(sys.argv)>4 else 40
n=struct.unpack_from('<I',d,16)[0]; p=32; S=[]; sec=[]
for _ in range(n):
    c,z=struct.unpack_from('<II',d,p)
    if c==0x19:
        va,vs,fo,fs=struct.unpack_from('<QQQQ',d,p+24); S.append((va,vs,fo,fs)); ns=struct.unpack_from('<I',d,p+64)[0]
        for k in range(ns):
            q=p+72+80*k; sec.append((d[q:q+16].rstrip(b'\0').decode(),)+struct.unpack_from('<QQI',d,q+32)+struct.unpack_from('<II',d,q+68))
    if c==2: so,sn,sto,_=struct.unpack_from('<IIII',d,p+8)
    if c==0xb: iso,isn=struct.unpack_from('<II',d,p+56)
    p+=z
off=lambda v: next((v-a+fo for a,_,fo,s in S if a<=v<a+s),None); va=lambda o: next((a+o-fo for a,_,fo,s in S if fo<=o<fo+s),None)
def symn(i): x=struct.unpack_from('<I',d,so+16*i)[0]; return d[sto+x:d.find(b'\0',sto+x)].decode('latin1')
ST={}
for nm,a,sz,fo,r1,r2 in sec:
    if nm=='__stubs':
        for k in range(sz//r2): ST[a+k*r2]=symn(struct.unpack_from('<I',d,iso+4*(r1+k))[0])
def s_at(v):
    o=off(v)
    if o is None: return ''
    b=d[o:o+100].split(b'\0')[0]; return ' "%s"'%b.decode() if len(b)>2 and all(31<x<127 for x in b) else ''
T=[x for x in sec if x[0]=='__text'][0]; W=struct.unpack_from('<%dI'%(T[2]//4),d,T[3]); hits=[]
sv=[]; o=d.find(want)
while o>=0: b=d.rfind(b'\0',0,o)+1; sv.append(va(b)); o=d.find(want,o+1)
for i,w in enumerate(W):
    if w&0x9f000000==0x90000000:
        im=((w>>29)&3)|(((w>>5)&0x7ffff)<<2); im-=(1<<21) if im>>20 else 0; pg=((T[1]+4*i)&~0xfff)+(im<<12)
        for j in range(i+1,min(i+6,len(W))):
            y=W[j]
            if y&0xffc00000==0x91000000 and (y>>5)&31==w&31 and pg+((y>>10)&0xfff) in sv: hits.append(j)
print('string at',[hex(x) for x in sv if x],'uses',[hex(T[1]+4*h) for h in hits]); md=capstone.Cs(capstone.CS_ARCH_ARM64,0); md.skipdata=True; pgs={}
def dis(a,k):
    for x in md.disasm(d[off(a):off(a)+4*k],a):
        t=x.op_str; e=''
        m=re.match(r'(\w+), #(0x[0-9a-f]+)$',t)
        if x.mnemonic=='adrp' and m: pgs[m[1]]=int(m[2],16); continue
        m=re.match(r'(\w+), (\w+), #(0x[0-9a-f]+|\d+)$',t)
        if x.mnemonic=='add' and m and m[2] in pgs: e=s_at(pgs[m[2]]+int(m[3],0)) or ' =%x'%(pgs[m[2]]+int(m[3],0))
        if x.mnemonic in('bl','b') and t.startswith('#'): e=' '+ST.get(int(t[1:],16),'')
        print('%x %s %s%s'%(x.address&0xffffffff,x.mnemonic,t,e))
if __name__=='__main__':
    for h in hits[:3]: print('---'); dis(T[1]+4*(h-B),A+B)
