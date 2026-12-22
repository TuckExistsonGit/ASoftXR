#!/usr/bin/env python3
"""rng7.py BINARY FROM TO [refs 0xADDR]: all instructions of a range of an iOS 7 program, named as call7.py does; with refs: who calls or refers to the address."""
import sys,runpy,struct
b,fr,to=sys.argv[1],int(sys.argv[2],16),int(sys.argv[3],16)
extra=[x for x in sys.argv[4:] if x.startswith("0x")]
import io,contextlib
sys.argv=["call7.py",b]+(extra or ["0x1"])+["-n","0","1"]
o=io.StringIO()
with contextlib.redirect_stdout(o): g=runpy.run_path("/mnt/d/ios7/tools/call7.py")
if extra: print(o.getvalue().split("\n")[0])
W,base,ref,name,M=(g[k] for k in ("W","base","ref","name","M"))
for i in range((fr-base)//4,(to-base)//4):
    for x in M.disasm(struct.pack("<I",W[i]),base+4*i): print("%x %-6s %s   %s"%(x.address,x.mnemonic,x.op_str,name(ref[i]) if i in ref else ""))
