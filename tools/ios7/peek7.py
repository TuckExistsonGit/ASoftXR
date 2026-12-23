# peek7.py RUN : the live kernel of a PC run, read through /proc/PID/mem: each process, its credential label, and the strings the label leads to
import sys,re,struct,subprocess
run='/mnt/ios7-run/'+sys.argv[1]; pid=int(open(run+'/session/xnuhost.pid').read()); log=open(run+'/xnuhost.log',errors='replace').read()
W='/root/asoft-watch/stale16-out/jobctl/'; KM=W+'kit/kernel/xnu.macho'; KC=W+'work/kernel.kc'
nm=subprocess.run(['llvm-nm-18',KM],capture_output=True,text=True).stdout
sym={l.split()[-1]:int(l.split()[0],16) for l in nm.splitlines() if len(l.split())==3}
def segs(d,o):
    n=struct.unpack_from('<I',d,o+16)[0]; p=o+32; r={}; e={}
    for _ in range(n):
        c,z=struct.unpack_from('<II',d,p)
        if c==0x19: a=struct.unpack_from('<QQQQ',d,p+24); r[d[p+8:p+24].rstrip(b'\0').decode()]=a
        if c==0x80000035: va,fo,s=struct.unpack_from('<QQI',d,p+8); e[d[p+s:d.find(b'\0',p+s)].decode()]=fo
        p+=z
    return r,e
import mmap
k=mmap.mmap(open(KM,'rb').fileno(),0,access=mmap.ACCESS_READ) if 0 else open(KM,'rb').read()
f=open(KC,'rb'); c=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ)
_,ent=segs(c,0); kn=[x for x in ent if 'kernel' in x and 'xnu' in x or x=='com.apple.kernel'][0]
A,_=segs(k,0); B,_=segs(c,ent[kn]); SL=int(re.search(r'slide (0x[0-9a-f]+)',log)[1],16); M=(1<<64)-1
def live(name):
    v=sym[name]
    for s,(a,z,_,_) in A.items():
        if a<=v<a+z and s in B: return (v-a+B[s][0]+SL)&M
mem=open(f'/proc/{pid}/mem','rb',0)
def rd(a,n):
    try: mem.seek(a); return mem.read(n)
    except Exception: return None
def q(a):
    b=rd(a,8); return struct.unpack('<Q',b)[0] if b and len(b)==8 else 0
P=lambda v: v&0x7fffffffff
ok=lambda v: 0x2000004000<=P(v)<0x4000000000 and rd(P(v),8) is not None
def text(a):
    b=rd(a,48)
    if not b: return None
    s=b.split(b'\0')[0]
    return s.decode() if len(s)>3 and all(32<x<127 for x in s) else None
print('kernel entry',kn,'allproc',hex(live('_allproc')),'check start',hex(live('__start') if '__start' in sym else live('_start')))

p=P(q(live('_allproc'))); n=0; seen={}
rows=[]
while ok(p) and n<200:
    b=rd(p,0x900); n+=1
    m=[x.decode() for x in re.findall(rb'[A-Za-z][A-Za-z0-9_.]{2,31}(?=\0)',b)]
    pids=[i for i in range(0,0x100,4) if struct.unpack_from('<I',b,i)[0]<400]
    ro=[P(struct.unpack_from('<Q',b,i)[0]) for i in range(8,0x60,8)]
    rows.append((p,m[:3],struct.unpack_from('<I',b,0x60)[0],ro)); p=P(q(p))
print('processes',len(rows))
for r in rows[:4]: print(hex(r[0]),r[1],r[2],[hex(x) for x in r[3]])
# proc+0x18 is proc_ro; its credential is the pointer whose +0x18 is the process's uid and whose +0x78 is a label
procs={r[0] for r in rows}
def strs(v,depth,tag,out,seen):
    v=P(v)
    if not ok(v) or v in seen or v in procs or len(out)>14: return
    seen.add(v); t=text(v)
    if t: out.append(tag+'='+t); return
    if depth:
        for z in range(28): strs(q(v+8*z),depth-1,tag+'.%x'%(8*z),out,seen)
want=('SpringBoard','backboardd','locationd','lockdownd','BTServer','mediaserverd','ptpd','vmd','atc','passd','routined')
for p,m,i,ro in rows:
    if not any(x in want for x in m): continue
    r=P(q(p+0x18)); uid=struct.unpack('<I',rd(p+0x28,4))[0]
    for o in range(0x10,0xa0,8):
        u=P(q(r+o))
        if u in procs or not ok(u) or not ok(q(u+0x78)): continue
        l=P(q(u+0x78)); print('==',m[-1],'uid',uid,'cred ro+%#x'%o,'label',[hex(q(l+8*j)) for j in range(6)])
        for j in range(6):
            v=P(q(l+8*j))
            if ok(v) and v not in procs:
                out=[]; strs(v,3,'%d'%j,out,set()); print('   slot',j,[hex(q(v+8*z)) for z in range(11)],out)
        break
