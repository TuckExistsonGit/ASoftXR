# kfun.py KC ADDR [maxinsn] : one function, calls and branches, adrp+add targets shown with their string
import sys,struct,mmap,capstone,re
f=open(sys.argv[1],'rb'); d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); E=[]; p=32
for _ in range(struct.unpack_from('<I',d,16)[0]):
    c,z=struct.unpack_from('<II',d,p)
    if c==0x19: E.append(struct.unpack_from('<QQQQ',d,p+24))
    p+=z
off=lambda v: next((v-a+fo for a,_,fo,s in E if a<=v<a+s),None)
def st(v):
    o=off(v)
    if o is None: return ''
    b=d[o:o+110].split(b'\0')[0]
    return ' "%s"'%b.decode() if len(b)>2 and all(31<c<127 for c in b) else ''
v=int(sys.argv[2],16); n=int(sys.argv[3]) if len(sys.argv)>3 else 900; o=off(v); md=capstone.Cs(capstone.CS_ARCH_ARM64,0); md.skipdata=True; pg={}
sh=lambda s: s.replace('0xfffffe000','')
for i in md.disasm(d[o:o+4*n],v):
    w=struct.unpack_from('<I',d,off(i.address))[0]; ops=i.op_str; x=''
    if i.mnemonic=='adrp': r,t=ops.split(', #'); pg[r]=int(t,16); continue
    if i.mnemonic in('nop','hint') or (i.mnemonic=='stp' and 'q0' in ops): continue
    if i.address>v+8 and w in (0xd503237f,): print('--- next function'); break
    m=re.match(r'(\w+), (\w+), #(0x[0-9a-f]+|\d+)$',ops)
    if i.mnemonic=='add' and m and m[2] in pg: t=pg[m[2]]+int(m[3],0); x=' = '+hex(t)[-7:]+st(t)
    m=re.search(r'\[(\w+), #(0x[0-9a-f]+)\]',ops)
    if i.mnemonic.startswith('ldr') and m and m[1] in pg: x=' = @'+hex(pg[m[1]]+int(m[2],16))[-7:]
    print('%x %s %s%s'%(i.address&0xfffffff,i.mnemonic,sh(ops),x))
