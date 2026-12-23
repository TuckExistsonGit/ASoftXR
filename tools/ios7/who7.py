import sys,bisect; sys.path.insert(0,'/mnt/d/ios7/tools')
from dsc7 import Cache
c=Cache('/root/ios7/cache'); im=sorted((a,n) for a,n in c.images); st=[a for a,_ in im]
for x in sys.argv[1:]:
    v=int(x,16); k=bisect.bisect_right(st,v)-1; a,n=im[k]; s=[(p,q) for p,q in c.syms(a) if p<=v]
    b=[q for p,q in s if s and p==s[-1][0]]; print(x,n.split('/')[-1],[q for q in b if 'redact' not in q] or b,'+%#x'%(v-s[-1][0]) if s else '')
