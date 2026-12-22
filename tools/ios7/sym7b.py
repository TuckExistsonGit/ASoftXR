import sys,bisect; sys.path.insert(0,"/mnt/d/ios7/tools")
from dsc7 import Cache
c=Cache("/root/ios7/cache"); im=sorted((a,n) for a,n in c.images); st=[a for a,_ in im]; sy={}
for x in sys.argv[1:]:
    v=int(x,16)
    if not 0x180000000<=v<0x18e34c000: print(x); continue
    a,n=im[bisect.bisect_right(st,v)-1]
    if a not in sy: s=sorted(c.syms(a)); sy[a]=(s,[y for y,_ in s])
    s,k=sy[a]; i=bisect.bisect_right(k,v-1)-1; print(x,n.split("/")[-1],s[i][1] if i>=0 else '?',hex(v-s[i][0]) if i>=0 else '')
