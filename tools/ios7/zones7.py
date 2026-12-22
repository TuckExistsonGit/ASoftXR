"""tz7b.py ZONEINFO_DIR LIST INODE_DIR OUT: iOS 7's zones (2014c), hard links resolved by their history up to 2013; writes "zone substitute" lines."""
import sys, os, re, io, zoneinfo, datetime as D
root,lst,ino,out=sys.argv[1:]
U=D.timezone.utc
def tz(b): return zoneinfo.ZoneInfo.from_file(io.BytesIO(b))
def sig(z,ts): return tuple(int(t.astimezone(z).utcoffset().total_seconds()) for t in ts)
hist=[D.datetime(1970,1,3,tzinfo=U)+D.timedelta(days=9*k) for k in range(0,int(365.25*44/9))]
fut=[D.datetime(2026,12,1,1,tzinfo=U)+D.timedelta(days=3*k) for k in range(1216)]
names=set()
for l in open(lst,errors='replace'):
    m=re.search(r'zoneinfo\.default/(\S+)$',l)
    if m and ' D.... ' not in l and not m[1].startswith('+'): names.add(m[1])
have={}
for n in names:
    p=os.path.join(root,n)
    if os.path.isfile(p):
        b=open(p,'rb').read()
        if b[:4]==b'TZif': have[n]=b
pool=[]
for r,_,fs in os.walk(ino):
    for f in fs:
        b=open(os.path.join(r,f),'rb').read()
        if b[:4]==b'TZif': z=tz(b); pool.append((sig(z,hist),b))
print('names',len(names),'plain',len(have),'inodes',len(pool))
now=zoneinfo.available_timezones(); miss=[]
for n in sorted(names-set(have)):
    if n not in now: continue
    h=sig(zoneinfo.ZoneInfo(n),hist)
    best=min(pool,key=lambda p:sum(a!=b for a,b in zip(p[0],h)))
    d=sum(a!=b for a,b in zip(best[0],h))
    have[n]=best[1]
    if d: miss.append((n,d))
print('inexact history',miss)
oldsig={n:sig(tz(b),fut) for n,b in have.items()}
by={}
for n,s in oldsig.items(): by.setdefault(s,[]).append(n)
pref='Asia/Riyadh Asia/Dubai Asia/Karachi Asia/Calcutta Asia/Kolkata Asia/Dhaka Asia/Bangkok Asia/Singapore Asia/Tokyo Australia/Brisbane Pacific/Noumea Africa/Lagos Africa/Johannesburg Africa/Abidjan America/Bogota America/Phoenix America/Guatemala America/Puerto_Rico America/Los_Angeles America/New_York America/Chicago America/Argentina/Buenos_Aires Europe/Athens Europe/Berlin'.split()
rows=[];none=[]
for n in sorted(now):
    if n=='localtime': continue
    s=sig(zoneinfo.ZoneInfo(n),fut)
    if oldsig.get(n)==s: continue
    c=by.get(s,[]); c=[x for x in pref if x in c]+sorted(x for x in c if '/' in x and not x.startswith(('Etc','SystemV','US/')))+sorted(c)
    if c: rows.append((n,c[0]))
    else: none.append((n,'absent' if n not in oldsig else 'changed'))
open(out,'w',newline='\n').write(''.join('%s %s\n'%r for r in rows))
print(len(rows)); print('\n'.join('%s %s'%r for r in rows)); print('none',none)
