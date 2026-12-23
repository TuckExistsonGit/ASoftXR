#!/usr/bin/env python3
"""field7.py: how iOS 7's IOHIDEventGetIntegerValue reads the digitizer (type 11) and keyboard (type 3) fields: the instructions of each field's branch."""
import sys,struct; sys.path.insert(0,"/mnt/d/ios7/tools")
from dsc7 import Cache
import capstone
c=Cache("/root/ios7/cache"); md=capstone.Cs(capstone.CS_ARCH_ARM64,0)
s=lambda v: struct.unpack("<i",c.rd(v,4))[0]
def ins(v,n): return list(md.disasm(c.rd(v,4*n),v))
for t in (3,11):
    top=0x1825b56ac+s(0x1825b56ac+4*t); I=ins(top,12); print("type",t,hex(top))
    tab=None; n=0; pg=0
    for x in I:
        o=x.op_str
        if x.mnemonic=="cmp" and "#" in o: n=int(o.split("#")[1],0)
        if x.mnemonic=="adrp": pg=int(o.split("#")[1],0)
        if x.mnemonic=="add" and "#" in o: tab=pg+int(o.split("#")[1],0)
        if x.mnemonic=="br": break
    print(" fields",n+1,"table",hex(tab) if tab else None)
    if not tab: continue
    for f in range(n+1):
        v=tab+s(tab+4*f); out=[]
        for x in ins(v,6):
            out.append(x.mnemonic+" "+x.op_str)
            if x.mnemonic in("b","ret"): break
        print("  %#x: %s"%(f," ; ".join(out)))
