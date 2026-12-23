#!/usr/bin/env python3
"""drec7.py DATA.IMG WORD...: names in an APFS store that hold one of the words, with the newest inode data found (raw scan of the allocated parts of the file)."""
import sys,os,re,plistlib
f=os.open(sys.argv[1],os.O_RDONLY); end=os.fstat(f).st_size; names={}; pl=[]
pat=re.compile(rb"[ -~]{0,80}(?:"+b"|".join(re.escape(w.encode()) for w in sys.argv[2:])+rb")[ -~]{0,60}")
at=0
while True:
    try: a=os.lseek(f,at,os.SEEK_DATA)
    except OSError: break
    b=os.lseek(f,a,os.SEEK_HOLE); at=b
    p=a
    while p<b:
        d=os.pread(f,min(1<<20,b-p),p)
        for m in pat.finditer(d): names.setdefault(m.group().decode(),[]).append(p+m.start())
        for m in re.finditer(rb"bplist00",d):
            if (p+m.start())%4096==0: pl.append((p+m.start(),d[m.start():m.start()+65536]))
        p+=len(d)
print(*[f"{n!r} x{len(v)}" for n,v in sorted(names.items())][:60],sep="\n")
seen=set()
for o,d in pl:
    for n in range(40,min(len(d),20000)):
        if d[n-32:n-26]==b"\0"*6 and d[n-1]!=0 or n==len(d):
            try: x=plistlib.loads(d[:n])
            except Exception: continue
            s=str(x)[:230]
            if s not in seen: seen.add(s); print(hex(o),n,s)
            break
