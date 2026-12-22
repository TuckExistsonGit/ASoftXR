# IOConnectCall* sites of a cached image: function, call kind, selector and the sizes set just before
import sys,re,subprocess
sys.path.insert(0,'/mnt/d/ios7/tools')
sys.argv=['x','/root/ios7/cache']+sys.argv[1:]
import io,contextlib
with contextlib.redirect_stdout(io.StringIO()):
    src=open('/mnt/d/ios7/tools/dis7.py').read(); exec(compile(src.replace('for f in sys.argv[3:]: dis(f)',''),'d','exec'))
base=c.find(sys.argv[2])[0]; se=[x for x in c.sects(base) if x[1]=='__text'][0]
L=list(md.disasm(c.rd(se[2],se[3]),se[2])); names={}
for i,x in enumerate(L):
    if x.mnemonic in('bl','b') and x.operands:
        t=x.operands[0].imm
        if t not in names: names[t]=stub(t) or glob(t)
        s=names[t]
        if 'IOConnect' in s and ('Call' in s or 'Map' in s or 'Notif' in s or 'Trap' in s) or 'IOServiceOpen' in s:
            k=bisect.bisect_right(ks,x.address)-1; fn=[n for v,n in S if v==ks[k] and 'redacted' not in n]
            r={}
            for y in L[max(0,i-26):i]:
                if y.mnemonic in('bl','blr'): r={}
                m=re.match(r'([wx])(\d+), (?:[wx]zr, )?#(\w+)$',y.op_str)
                if y.mnemonic in('movz','orr','mov') and m: r[int(m[2])]=int(m[3],0)
                elif y.mnemonic in('movz',) : pass
                else:
                    m=re.match(r'[wx](\d+),',y.op_str)
                    if m and not y.mnemonic.startswith('st'): r.pop(int(m[1]),None)
            print(f"{(fn or ['?'])[0]:44s} {s.split(':')[-1][10:]:18s} sel {r.get(1)}  "+' '.join(f'x{a}={r[a]:#x}' for a in sorted(r) if a in(2,3,4,5,6,7)))
