#!/usr/bin/env python3
"""nx7.py IMAGE: the container superblock (block 0 and the newest checkpoint) and the space manager's fields of an APFS image."""
import struct,sys
f=open(sys.argv[1],"rb"); B=4096
def blk(n): f.seek(n*B); return f.read(B)
u=lambda b,o,s="Q": struct.unpack_from("<"+s,b,o)[0]
def nx(b,w):
    print(f"{w}: xid {u(b,16)} oid {u(b,8)} blocks {u(b,40)} feat {u(b,48):#x} ro {u(b,56):#x} incompat {u(b,64):#x} next_oid {u(b,88)} next_xid {u(b,96)} desc {u(b,104,'I')}@{u(b,112)} data {u(b,108,'I')}@{u(b,120)} descnext {u(b,128,'I')} datanext {u(b,132,'I')} descidx {u(b,136,'I')}+{u(b,140,'I')} dataidx {u(b,144,'I')}+{u(b,148,'I')} sm {u(b,152)} omap {u(b,160)} reap {u(b,168)} maxfs {u(b,180,'I')} fs0 {u(b,184)} flags {u(b,1264):#x} info {u(b,1312):#x},{u(b,1320):#x} keylocker {u(b,1296)}+{u(b,1304)}")
z=blk(0); nx(z,"block 0"); best=None
for i in range(u(z,104,"I")):
    b=blk(u(z,112)+i)
    if b[32:36]==b"NXSB" and (best is None or u(b,16)>u(best,16)): best=b
nx(best,"newest"); z=best
sm=None
for i in range(u(z,104,"I")):
    b=blk(u(z,112)+i)
    if u(b,24,"I")&0xffff==0xc and u(b,16)==u(z,16):
        for k in range(u(b,36,"I")):
            e=40+40*k; print("  eph type %#x sub %#x size %d oid %d at %d"%(u(b,e,"I"),u(b,e+4,"I"),u(b,e+8,"I"),u(b,e+24),u(b,e+32)))
            if u(b,e,"I")&0xffff==5: sm=u(b,e+32)
s=blk(sm); print("spaceman:",*[f"{o}:{u(s,o,'I'):#x}" for o in range(32,344,4) if u(s,o,'I')])
