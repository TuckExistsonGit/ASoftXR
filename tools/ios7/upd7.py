#!/usr/bin/env python3
"""Bring the set's os.img and trust cache up to the current patch table and slot files, in place (no new image).
upd7.py SETDIR SEEDDIR      state (the files as they are in the image now) in /root/ios7/cur, from SEEDDIR/root.tar the first time"""
import json,os,subprocess,sys,tarfile,hashlib
sys.path.insert(0,'/mnt/d/ios7/tools'); import resign7
sd,seed=sys.argv[1:3]; CUR='/root/ios7/cur'; os.makedirs(CUR,exist_ok=True)
T=json.load(open('/mnt/d/ios7/patch/patches-11D257.json'))['files']; H='/mnt/d/ios7/hosted'
CN='System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64'
key=lambda p:p.replace('/','_')
want=list(T)+[f'usr/lib/asoft7/slot{i}' for i in range(10)]
need=[p for p in want if not os.path.exists(f'{CUR}/{key(p)}')]
if need:
    with tarfile.open(seed+'/root.tar') as t:
        for m in t:
            if m.name in need: open(f'{CUR}/{key(m.name)}','wb').write(t.extractfile(m).read())
hp=f'{CUR}/cdhashes.txt'
if not os.path.exists(hp): open(hp,'w').write(open(seed+'/cdhashes.txt').read())
hashes=dict((l.split(' ',2)[2].strip(),l) for l in open(hp)); args=[]; done=[]
def orig(p):
    if p==CN: return open('/root/ios7/cache','rb').read()
    q='/root/ios7/orig_'+key(p)
    if not os.path.exists(q):
        with tarfile.open('/mnt/d/ios7/hosted/base.tar') as t: open(q,'wb').write(t.extractfile(p).read())
    return open(q,'rb').read()
for p in want:
    cur=f'{CUR}/{key(p)}'; old=open(cur,'rb').read()
    if p in T:
        d=resign7.apply_patches(orig(p),T[p]['runs']); new,hs=(resign7.resign_cache if p==CN else resign7.resign_macho)(d)
    else:
        s=f'{H}/slots/'+os.path.basename(p)
        if not os.path.exists(s): continue
        raw=open(s,'rb').read(); r=resign7.resign_macho(raw); new,hs=r if r else (raw,[]); 
        assert len(new)<=len(old),(p,len(new)); new+=b'\0'*(len(old)-len(new))
    if new!=old:
        assert len(new)<=len(old),p; new+=b'\0'*(len(old)-len(new))
        open(cur+'.new','wb').write(new); args+=[cur,cur+'.new']; done.append(cur); print('changed',p)
    if hs: hashes['/'+p]=f'{hs[0][0].hex()} {hs[0][1]} /{p}\n'
if args: subprocess.run([sys.executable,'/mnt/d/ios7/tools/imgput7.py',sd]+args,check=True)
for c in done: os.replace(c+'.new',c)
open(hp,'w').write(''.join(hashes.values()))
subprocess.run([sys.executable,'/mnt/d/ios7/tools/mktrust7.py',hp,sd+'/trust/static.trustcache'],check=True)
m=json.load(open(sd+'/manifest.json'))
for f in m['files']:
    q=sd+'/'+f['path']
    if f['path']!='os.img': b=open(q,'rb').read(); f['size'],f['sha256']=len(b),hashlib.sha256(b).hexdigest()
json.dump(m,open(sd+'/manifest.json','w'),indent=2)
