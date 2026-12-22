# brk7.py RUN PC : the breakpoint stops at PC with x0..x3 read as strings of the shared cache
import sys,re; sys.path.insert(0,"/mnt/d/ios7/tools")
from dsc7 import Cache
c=Cache("/root/ios7/cache"); S={}
s=lambda v: (c.rd(int(v,16),60) or b"").split(b"\0")[0].decode("latin1") if 0x180000000<=int(v,16)<0x18e34c000 or 0x18e34c000<=int(v,16)<0x192000000 else v
for l in open("/mnt/ios7-run/%s/xnuhost.log"%sys.argv[1],errors="replace"):
    m=re.search(r"asoft-brk: (\S+)\[.*pc "+sys.argv[2]+r" lr (\S+) .*x0-x3 (\S+) (\S+) (\S+) (\S+)",l)
    if m: S.setdefault((s(m[3]),s(m[4]),s(m[5]),m[6],m[2]),[]).append(m[1])
for k,v in S.items(): print(k,len(v),v[:12])
