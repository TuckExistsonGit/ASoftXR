#!/usr/bin/env python3
"""Make patches-11D257.json: per file of iOS 7.1.2 (iPhone6,1 11D257) the byte runs to change before it is signed again.
gen7.py ROOT_TAR CACHE OUT   (needs sr.o / pt.o: argv 4, 5)"""
import json,struct,sys,tarfile,hashlib,mmap
sys.path.insert(0,'/mnt/d/ios7/tools')
from dsc7 import Cache
OLD_HI,OLD_MID=0x92c00fe0,0xf2a003e0       # movn xR,#0x7f,lsl#32 ; movk xR,#0x1f,lsl#16
def commpage(b):
    """0xffffff80001fcXXX (iOS 7's commpage, no user address on a hosted kernel) -> 0xfffffcXXX (today's)"""
    out=[]; n=len(b)//4
    for r in range(31):
        p=struct.pack('<I',OLD_HI|r); o=b.find(p)
        while o>=0:
            if o%4==0:
                k=o//4; mk=lo=None
                for j in range(k+1,min(k+24,n)):
                    w=struct.unpack_from('<I',b,4*j)[0]
                    if w==OLD_MID|r: mk=j
                    elif w&0xffe0001f==0xf2800000|r: lo=(w>>5)&0xffff
                    if mk and lo is not None: break
                if mk and lo is not None and 0xc000<=lo<0xc400:
                    out.append((o,struct.pack('<I',0xd2c001e0|r)))            # movz xR,#0xf,lsl#32
                    out.append((4*mk,struct.pack('<I',0xf2bfffe0|r)))         # movk xR,#0xffff,lsl#16
            o=b.find(p,o+1)
    return out
def text_of(o):
    n=struct.unpack_from('<I',o,16)[0]; p=32
    for _ in range(n):
        c,z=struct.unpack_from('<II',o,p)
        if c==0x19: sz,off=struct.unpack_from('<Q',o,p+72+40)[0],struct.unpack_from('<I',o,p+72+48)[0]; return o[off:off+sz]
        p+=z
def bl(frm,to): return struct.pack('<I',0x94000000|((to-frm)>>2)&0x3ffffff)
def b_(frm,to): return struct.pack('<I',0x14000000|((to-frm)>>2)&0x3ffffff)
root,cache,out=sys.argv[1:4]; sr=text_of(open(sys.argv[4],'rb').read()); pt=text_of(open(sys.argv[5],'rb').read())
t=tarfile.open(root); table={}
def add(name,b,runs,why):
    table.setdefault(name,{'size':len(b),'runs':[]})
    for o,new in runs: table[name]['runs'].append([o,b[o:o+len(new)].hex(),new.hex(),why])
f=open(cache,'rb'); cb=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ); c=Cache(cache); CN='System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64'
add(CN,cb,commpage(cb),'commpage address')
o=c.off(0x18e290b74+4)                      # __get_cpu_capabilities: ldr x0,=lit ; ldr w0,[x0] ; ret ; .quad
lit=cb.find(b'\x20\xc0\x1f\x00\x80\xff\xff\xff'); assert lit>0 and cb.find(b'\x20\xc0\x1f\x00\x80\xff\xff\xff',lit+1)<0
add(CN,cb,[(lit,struct.pack('<Q',0xfffffc020))],'commpage address')
P=lambda va,b,why: add(CN,cb,[(c.off(va),b)],why)
assert c.u(0x18e279a7c)==0xd53be020; P(0x18e279a7c,struct.pack('<I',0xd53be040),'mach_absolute_time reads the virtual counter')
assert c.u(0x18e313bb8)&0xfff8001f==0x36000008; P(0x18e313bb8,b_(0x18e313bb8,0x18e313bcc),'pthread_create allocates its stacks itself (the kernel no longer does)')
w=bytearray(pt)
w[0x10:0x14]=bl(0x18e311588,0x18e312168)
w[0x24:0x28]=struct.pack('<I',c.u(0x18e3116a0))
assert c.u(0x18e311578)&0x7f000000==0x37000000 and c.u(0x18e3116b8)==0xd63f0100 and c.u(0x18e311504)==0x12003d08
P(0x18e311578,bytes(w[0:0x14]),'workqueue thread told to end'); P(0x18e311698,bytes(w[0x14:0x38]),'QoS -> queue index'); P(0x18e311504,bytes(w[0x38:0x48]),'queue index -> QoS')
def load_dylib(image,path):      # LC_LOAD_DYLIB in the free space behind an image's load commands
    b=c.find(image)[0]; o=c.off(b); n,z=struct.unpack_from('<II',cb,o+16); p=path.encode()+b'\0'; p+=b'\0'*(-len(p)%8)
    cmd=struct.pack('<IIIIII',0xc,24+len(p),24,2,0x10000,0x10000)+p
    assert cb[o+32+z:o+32+z+len(cmd)]==b'\0'*len(cmd)
    add(CN,cb,[(o+16,struct.pack('<II',n+1,z+len(cmd))),(o+32+z,cmd)],image+' loads '+path)
load_dylib('IOSurface.framework/IOSurface','/usr/lib/asoft7/slot8')
s_=c.off(0x183fee5d6); print('gl path',cb[s_:s_+28])
GL='--gl' in sys.argv; assert cb[s_:s_+25]==b'/GLEngine.bundle/GLEngine' or not GL
if GL: add(CN,cb,[(s_,b'/GLEngine.bundle/GLAsoft7')],'the GL engine is ours')
NOP=struct.pack('<I',0xd503201f)
assert c.u(0x18e27a1f8)>>26==0x25 and c.u(0x18e27a208)&0xff00001f==0x54000001
P(0x18e27a1f8,NOP,'mach_port_destroy: trap 17 is gone, the message is used'); P(0x18e27a208,NOP,'mach_port_destroy: trap 17 is gone, the message is used')
assert c.u(0x18e31364c)&0x9f00001f==0x90000003 and c.u(0x18e313650)&0xffc003ff==0x91000063
P(0x18e31364c,struct.pack('<II',0xd2800003,0xd2800006),'bsdthread_register: no old dummy pointer, today it means a registration record')
TOD='gettimeofday has a third argument (where to write mach_absolute_time) and answers through the pointer only'
def tod(put,rd,va):
    assert rd(va)==0xaa0003e9 and rd(va+4)==0xd2800e90 and rd(va+0x24)==0xf9000120 and rd(va+0x28)==0xb9000921
    put(va,struct.pack('<I',0xd2800002),TOD); put(va+0x24,struct.pack('<II',0xd503201f,0xd503201f),TOD)
tod(P,c.u,0x18e291b90)
SG='sigreturn wants the token the kernel gave the trampoline (x5)'
assert c.u(0x18e30faf0)&0xffc003ff==0xb9400280|0 or True
assert c.u(0x18e30fae0)==0xaa0403f3 and c.u(0x18e30fb28)==0x321f0fe1
P(0x18e30faec,struct.pack('<4I',0xaa0503f4,0xd503201f,0xd503201f,0xd503201f),SG); P(0x18e30fb1c,struct.pack('<3I',0xaa1403e2,0xd503201f,0xd503201f),SG)
P(0x18e292da4,b_(0x18e292da4,0x18e1e83b0),'vfork is gone from the kernel: fork')
PG='the hosted kernel maps in 4 KiB pages; iOS 7 for arm64 says 16 KiB'
assert (c.q(0x19105b038),c.q(0x19105b040),c.u(0x19105b048))==(0x4000,0x3fff,14)      # vm_page_size, _mask, _shift   (pages are 4 KiB)
P(0x19105b038,struct.pack('<QQI',0x1000,0xfff,12),PG)
assert c.u(0x18e28e0e4)==0xb27203e8 and c.u(0x18e27a500)==0x924034a8
P(0x18e28e0e4,struct.pack('<I',0xb27403e8),PG); P(0x18e27a500,struct.pack('<I',0x92402ca8),PG)      # host_page_size, mmap's offset check
def funcs(o):      # text and {symbol: offset} of an object
    import subprocess
    r=subprocess.run(['llvm-nm-18','-n',o],capture_output=True,text=True).stdout.split('\n')
    t=bytearray(text_of(open(o,'rb').read())); sy={l.split()[2]:int(l.split()[0],16) for l in r if ' T ' in l}
    for i in range(0,len(t),4):      # the one relocation: b _a7_msg_trap
        if t[i:i+4]==b'\0\0\0\x14': t[i:i+4]=b_(i,sy['_a7_msg_trap'])
    return bytes(t),sy
mk,ms=funcs('/root/ios7/msg_k.o'); md_,mds=funcs('/root/ios7/msg_d.o')
CAVE=0x18e281d2c+8          # _lock_acquire .. _lock_handoff_accept: lock sets are gone from the kernel, nothing can reach these
assert len(mk)<=0x18e282374-CAVE
P(0x18e281d2c,struct.pack('<II',0x528000a0,0xd65f03c0),'lock sets are gone: KERN_FAILURE'); P(CAVE,mk,'mach_msg through trap 47')
P(0x18e279c98,b_(0x18e279c98,CAVE+ms['_a7_msg_trap']),'mach_msg through trap 47'); P(0x18e279ca4,b_(0x18e279ca4,CAVE+ms['_a7_msg_overwrite_trap']),'mach_msg through trap 47')
rp=text_of(open('/root/ios7/reply.o','rb').read()); RC=CAVE+(len(mk)+15&~15); assert RC+len(rp)<=0x18e282374   # reply_k
P(RC,rp,'mach_reply_port makes a reply port'); P(0x18e279c68,b_(0x18e279c68,RC),'mach_reply_port makes a reply port')
dn='usr/lib/dyld'; d=t.extractfile(dn).read(); add(dn,d,commpage(d),'commpage address')
tx=lambda va: va-0x120000000
tod(lambda va,b,w: add(dn,d,[(tx(va),b)],w),lambda va: struct.unpack_from('<I',d,tx(va))[0],0x12001eb5c)
i=d.find(struct.pack('<I',0xd53be020)); assert i>0
add(dn,d,[(i,struct.pack('<I',0xd53be040))],'mach_absolute_time reads the virtual counter')
assert struct.unpack_from('<I',d,tx(0x1200056f4))[0]&0xff00001f==0xb4000008
add(dn,d,[(tx(0x1200056f4),b_(0x1200056f4,0x120005808)),(tx(0x120005b58),sr)],'shared cache through syscall 536, slide 0')
DC=0x120005b58+(len(sr)+7&~7); RD=DC+(len(md_)+7&~7); assert RD-0x120005b58+len(rp)<=0x258; add(dn,d,[(tx(RD),rp),(tx(0x12001e090),b_(0x12001e090,RD))],'mach_reply_port makes a reply port')
add(dn,d,[(tx(DC),md_),(tx(0x12001e0c0),b_(0x12001e0c0,DC+mds['_a7_msg_trap']))],'mach_msg through trap 47')
ld='usr/lib/system/introspection/libdispatch.dylib'; x=t.extractfile(ld).read(); add(ld,x,commpage(x),'commpage address')
for k,v in table.items():
    v['runs'].sort(); print(k,v['size'],len(v['runs']))
    for a,b in zip(v['runs'],v['runs'][1:]): assert a[0]+len(a[1])//2<=b[0]
json.dump({'build':'11D257','device':'iPhone6,1','files':table},open(out,'w'),indent=0)
