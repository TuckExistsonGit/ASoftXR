# peekthr.py RUN PROC... : the threads of the named processes in a live PC run: id, and every kernel text address in the thread structure (continuation...) by name
import sys,re,struct,bisect
sys.argv,names=[sys.argv[0],sys.argv[1]],sys.argv[2:]
src=open('/mnt/d/ios7/tools/peek7.py').read(); src=src[:src.index("# proc+0x18 is proc_ro")]
exec(src)
T=sorted((v,k) for k,v in sym.items()); tv=[v for v,_ in T]
def kn_(v):
    v=v&0x7fffffffff
    for s,(a,z,_,_) in A.items():
        if s!='__TEXT_EXEC': continue
        lo=(B[s][0]+SL)&M
        if lo<=v<lo+z:
            u=v-lo+a; i=bisect.bisect_right(tv,u)-1; return T[i][1]+'+%#x'%(u-T[i][0])
for p,m,i,ro in rows:
    if not any(x in names for x in m): continue
    task=p+0x7c0; seen=set(); found=[]
    todo=[P(q(task+o)) for o in range(0,0x200,8)]
    for t in todo:
        if not ok(t) or t in seen: continue
        seen.add(t); b=rd(t,0xb00)
        if not b: continue
        if any(P(struct.unpack_from('<Q',b,o)[0])==task for o in range(0,0xb00-8,8)) and t not in(p,task):
            found.append(t)
            for o in range(0,0x800,8):
                x=P(struct.unpack_from('<Q',b,o)[0])
                if ok(x) and len(todo)<4000 and x not in seen: todo.append(x)
    print('==',m[-1],'task',hex(task),'thread-like',len(found))
    for t in found[:14]:
        b=rd(t,0xb00); r=[]
        for o in range(0,0xb00,8):
            v=struct.unpack_from('<Q',b,o)[0]; s=kn_(v) if v>>32 else None
            if s: r.append('%x=%s'%(o,s))
        ids=['%x:%x'%(o,struct.unpack_from('<Q',b,o)[0]) for o in range(0,0xb00,8) if 0x100<=struct.unpack_from('<Q',b,o)[0]<0x260]
        if r: print(hex(t),ids[:8],r[:8])
