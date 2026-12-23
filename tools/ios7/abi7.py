"""iOS 7 syscalls / mach traps against the hosted xnu's tables. abi7.py SVC.txt XNU_SRC"""
import re,sys
svc=[l.rstrip().split(' ',1) for l in open(sys.argv[1])]
S=sys.argv[2]; tab={}; stack=[]
for l in open(S+'/bsd/kern/syscalls.master'):
    m=re.match(r'^(\d+)\s+\S+\s+\S+\s+(.*)',l)
    if m: tab.setdefault(int(m[1]),[]).append(m[2])
traps=re.findall(r'/\* (\d+) \*/\s+MACH_TRAP\((\w+)',open(S+'/osfmk/kern/syscall_sw.c').read())
tr={int(a):b for a,b in traps}
print('== unix syscalls whose slot today is nosys/enosys or another name')
for n,names in svc:
    n=int(n)
    if 0<n<9999:
        d=tab.get(n,['<none>']); s=' | '.join(d)
        base=[re.sub(r'^_+','',x.split(':')[1]) for x in names.split()]
        ok=any(re.search(r'\b(sys_)?'+re.escape(b.replace('$NOCANCEL','_nocancel').split('$')[0])+r'\b',s) for b in base)
        if not ok or 'nosys' in s: print(n,names,'=>',s[:170])
print('== mach traps')
for n,names in svc:
    n=int(n)
    if n<0:
        t=tr.get(-n,'<none>'); b=[re.sub(r'^_+','',x.split(':')[1]) for x in names.split()]
        if not any(x==t or x in t or t.replace('_trap','') in x for x in b): print(n,names,'=>',t)
