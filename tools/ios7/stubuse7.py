import io,contextlib,sys,struct
sys.argv=["dis7.py","/root/ios7/cache",sys.argv[1]]; g={}
with contextlib.redirect_stdout(io.StringIO()): exec(open("/mnt/d/ios7/tools/dis7.py").read(),g)
c,b,stub=g["c"],g["b"],g["stub"]
s=[x for x in c.sects(b) if "__text" in str(x)][0]; n=[x for x in s if isinstance(x,int)]
va=next(x for x in n if x>0x180000000); sz=next(x for x in n if 0x100<x<0x4000000); W=struct.unpack("<%dI"%(sz//4),c.rd(va,sz//4*4)); T={}
for i,w in enumerate(W):
    if w>>26==0x25:
        im=w&0x3ffffff; im-=(1<<26) if im>>25 else 0; T.setdefault(va+4*(i+im),[]).append(va+4*i)
for t,u in T.items():
    if t>va+sz-0x10 or t<va or len(u):
        try: k=stub(t)
        except Exception: continue
        if k and "sandbox_check" in k: print(k,[hex(x) for x in u])
