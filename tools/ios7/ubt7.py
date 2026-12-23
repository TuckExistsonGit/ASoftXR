# ubt7.py LOG PROC : the last thread report of PROC with names (shared cache at slide 0; other addresses as they are)
import re,sys,bisect; sys.path.insert(0,'/mnt/d/ios7/tools')
from dsc7 import Cache
c=Cache('/root/ios7/cache'); im=sorted((a,n) for a,n in c.images); st=[a for a,_ in im]; memo={}; sy={}
def nm(x):
    v=int(x,16)
    if not 0x180000000<=v<0x18e34c000: return x
    if v in memo: return memo[v]
    a,n=im[bisect.bisect_right(st,v)-1]
    if a not in sy:
        d={}
        for p,q in c.syms(a):
            if 'redact' not in q or p not in d: d[p]=q
        sy[a]=(sorted(d),d)
    k,d=sy[a]; i=bisect.bisect_right(k,v-1)-1; memo[v]=f"{n.split('/')[-1]}:{d[k[i]]}+{v-k[i]:#x}" if i>=0 else x; return memo[v]
L=[l for l in open(sys.argv[1],errors='replace') if 'ubt' in l and sys.argv[2] in l or 'oneios-ubt' in l]
for l in L[-int(sys.argv[3]) if len(sys.argv)>3 else -60:]:
    print(re.sub(r'0x1[0-9a-f]{8}\b',lambda m:nm(m[0]),l.split('guest',1)[-1].strip())[:1500])
