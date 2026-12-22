#!/usr/bin/env python3
"""Replace the content of files inside the raw APFS os.img in place (same length, blocks found by content), then the 1 MiB chunk hashes.
imgput7.py SETDIR OLDFILE NEWFILE [OLDFILE NEWFILE ...]      NEWFILE may be shorter: the rest is zeros.
Needs the file's blocks to be plain extents (no compression, no encryption): what the builder boot writes."""
import hashlib,json,mmap,os,struct,sys
BS=4096; CH=1<<20
sd=sys.argv[1]; img=os.path.join(sd,'os.img'); fd=os.open(img,os.O_RDWR); size=os.fstat(fd).st_size
def data_ranges():
    p=0
    while p<size:
        try: a=os.lseek(fd,p,os.SEEK_DATA)
        except OSError: return
        b=os.lseek(fd,a,os.SEEK_HOLE); yield a,b; p=b
jobs=[]
for o,n in zip(sys.argv[2::2],sys.argv[3::2]):
    old,new=open(o,'rb').read(),open(n,'rb').read()
    assert len(new)<=len(old),(n,len(new),len(old)); new=new+b'\0'*(len(old)-len(new)); jobs.append((o,old,new))
R=list(data_ranges()); mm=mmap.mmap(fd,0); touched=set()
EX=os.path.join(sd,'..',os.path.basename(sd.rstrip('/'))+'.extents.json'); ext=json.load(open(EX)) if os.path.exists(EX) else {}
def find(block):
    for a,b in R:
        p=mm.find(block,a,b)
        while p>=0:
            if p%BS==0: yield p
            p=mm.find(block,p+1,b)
for name,old,new in jobs:
    i=0; runs=0; wrote=0
    padded=old+b'\0'*(-len(old)%BS); newp=new+b'\0'*(-len(new)%BS)
    known=ext.get(name); at=[]
    if known and all(mm[p:p+BS]==padded[j:j+BS] for j,p,k in known):      # where the file's blocks are, from the last time
        for j,p,k in known:
            for q in range(0,k,BS):
                if newp[j+q:j+q+BS]!=padded[j+q:j+q+BS]: mm[p+q:p+q+BS]=newp[j+q:j+q+BS]; touched.add((p+q)//CH); wrote+=BS
        i=len(padded); runs=len(known); at=known
    while i<len(padded):
        blk=padded[i:i+BS]; best=None
        for p in find(blk):
            k=BS
            while i+k<len(padded) and mm[p+k:p+k+(1<<16)]==padded[i+k:i+k+(1<<16)] and i+k+(1<<16)<=len(padded): k+=1<<16
            while i+k<len(padded) and mm[p+k:p+k+BS]==padded[i+k:i+k+BS]: k+=BS
            if best is None or k>best[1]: best=(p,k)
            if i+k>=len(padded): break
        assert best,f'{name}: block at {i:#x} not in the image'
        p,k=best; runs+=1; at.append((i,p,k))
        for j in range(0,k,BS):
            if newp[i+j:i+j+BS]!=padded[i+j:i+j+BS]: mm[p+j:p+j+BS]=newp[i+j:i+j+BS]; touched.add((p+j)//CH); wrote+=BS
        i+=k
    ext[name]=at
    print(f'{name}: {len(old)} bytes in {runs} runs, {wrote} changed')
mm.flush()
hp=os.path.join(sd,'os.img.hashes'); h=bytearray(open(hp,'rb').read()); hd=len(h)-32*(-(-size//CH))
for c in touched: h[hd+32*c:hd+32*c+32]=hashlib.sha256(mm[c*CH:(c+1)*CH]).digest()
open(hp,'wb').write(h); json.dump(ext,open(EX,'w')); print(len(touched),'chunks hashed again, header',hd)
