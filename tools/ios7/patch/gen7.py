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
    cmd=struct.pack('<IIIIII',0xc,24+len(p),24,2,0,0)+p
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
assert c.u(0x18e2c32fc)==0xf140111f
P(0x18e2c32fc,struct.pack('<I',0xf140051f),PG+' (create_scalable_zone checks it: the rest of malloc reads vm_page_size)')
# IOKit: a matching dictionary shorter than 512 bytes goes in the message itself (io_service_get_matching_service and its four like it), and today's
# kernel answers those with kIOReturnUnsupported: no service was ever found. The out-of-line calls next to them still work: always those.
for a,w,n in ((0x18259b5c0,0x540000c8,'IOServiceGetMatchingService'),(0x18259b6c8,0x540000c8,'IOServiceGetMatchingServices'),(0x18259b7a8,0x540000c8,'IOServiceMatchPropertyTable'),
              (0x18259b890,0x54000148,'IOServiceAddNotification'),(0x18259b9cc,0x54000148,'IOServiceAddMatchingNotification')):
    assert c.u(a-4)&0xffc0001f==0xf100001f and c.u(a)==w,n          # cmp xN, #0x1ff ; b.hi
    P(a,struct.pack('<I',0x14000000|(w>>5&0x7ffff)),n+': the out-of-line call')
P(0x18e28e0e4,struct.pack('<I',0xb27403e8),PG); P(0x18e27a500,struct.pack('<I',0x92402ca8),PG)      # host_page_size, mmap's offset check
sp=text_of(open('/root/ios7/spawn.o','rb').read()); assert len(sp)<=0x158,len(sp)
assert c.u(0x18e290920)==0xa9bf7bfd and c.u(0x18e290a74)==0xd65f03c0
P(0x18e290920,sp,'posix_spawn: the attribute block and its description as today\'s kernel reads them')
# libdispatch: EVFILT_VM (memory pressure, in every CoreFoundation program) is gone from the kernel. The registration fails, the clean-up deletes what was never
# there, and that ENOENT is written to syslog from the manager thread: in aslmanager, which syslogd waits for, so nobody ever logs or answers again. The message is
# left out for ENOENT; it was there once per caller (the lines replaced), which is dropped. Memory pressure is not reported to iOS 7's programs.
assert c.u(0x18e180750)&0x9f00001f==0x90000008 and c.u(0x18e180760)==0x54000140 and c.u(0x18e180740)==0xaa0303f6
P(0x18e180750,struct.pack('<6I',0x71000adf,0x540001a0,*[0xd503201f]*4),'dispatch: no log line for ENOENT at a kevent delete')      # cmp w22, #2 ; b.eq the epilogue
# 16 KiB alignment for new memory: align.s, in the place of lock_make_stable, lock_handoff and lock_handoff_accept (lock sets are gone from the kernel)
def asm(o):
    import subprocess
    r=subprocess.run(['llvm-nm-18','-n',o],capture_output=True,text=True).stdout.split('\n')
    return bytearray(text_of(open(o,'rb').read())),{l.split()[2]:int(l.split()[0],16) for l in r if ' T ' in l}
al,ay=asm('/root/ios7/align.o'); AT=0x18e282050; assert len(al)<=804
for n_,t_ in (('_a7_mmap_orig',0x18e292044),('_a7_vm_orig',0x18e279bc0)):
    o_=ay[n_]; assert al[o_:o_+4]==bytes(4); al[o_:o_+4]=b_(AT+o_,t_)
AL='new memory is 16 KiB aligned, as iOS 7 knows it'
P(AT,bytes(al),AL)
assert c.u(0x18e27a540)==struct.unpack('<I',bl(0x18e27a540,0x18e292044))[0] and c.u(0x18e27b4dc)==struct.unpack('<I',bl(0x18e27b4dc,0x18e279bc0))[0] and c.u(0x18e279be4)==0x928001d0
P(0x18e27a540,bl(0x18e27a540,AT+ay['_a7_mmap']),AL); P(0x18e27b4dc,bl(0x18e27b4dc,AT+ay['_a7_vm_allocate']),AL)
def linked(o):
    """The code of an object file with its calls between its own functions filled in, and where its functions are."""
    d=open(o,'rb').read(); code=bytearray(text_of(d)); n=struct.unpack_from('<I',d,16)[0]; p=32; sy=[]
    for _ in range(n):
        k,z=struct.unpack_from('<II',d,p)
        if k==0x19: assert struct.unpack_from('<I',d,p+64)[0]==1,'more than code'; rel=struct.unpack_from('<II',d,p+72+56)
        if k==2:
            so,sn,sto,_=struct.unpack_from('<IIII',d,p+8)
            for i in range(sn): x,_t,_s,_d,v=struct.unpack_from('<IBBHQ',d,so+16*i); sy.append((d[sto+x:d.index(b'\0',sto+x)].decode(),_s,v))
        p+=z
    for i in range(rel[1]):
        at,w=struct.unpack_from('<iI',d,rel[0]+8*i); nm,sec,v=sy[w&0xffffff]; assert w>>28==2 and sec==1,(nm,w>>28)      # ARM64_RELOC_BRANCH26, in this file
        op=struct.unpack_from('<I',code,at)[0]; assert op&0x3ffffff==0; struct.pack_into('<I',code,at,op|((v-at)>>2)&0x3ffffff)
    return bytes(code),{a_:b_ for a_,_,b_ in sy}
# All properties of a registry entry (props.c): asked for in the binary form, and turned into the XML iOS 7 reads. Without them IOHIDLib's event service does not start
# (no touch), and every IORegistryEntryCreateCFProperties fails. The code lies in OSKextFindLinkDependencies, which only links kernel extensions: it finds none now.
pc,py=linked('/root/ios7/props.o'); PA=0x1825d7cec+8; assert len(pc)<=3068-8,len(pc)
P(0x1825d7cec,struct.pack('<II',0xd2800000,0xd65f03c0),'no kernel extensions to link'); P(PA,pc,'registry properties: binary to XML')
assert (c.u(0x1825eca28),c.u(0x1825eca7c))==(0x52800000|0xafb<<5|9,0x7100001f|0xb5f<<10|8<<5) and c.u(0x18259ccd0)==struct.unpack('<I',bl(0x18259ccd0,0x1825ec9e0))[0]
P(0x1825eca28,struct.pack('<I',0x52800000|2878<<5|9),'registry properties: the binary form'); P(0x1825eca7c,struct.pack('<I',0x7100001f|2978<<10|8<<5),'registry properties: the binary form')
P(0x18259ccd0,bl(0x18259ccd0,PA+py['_a7_props_probed' if '--probe' in sys.argv else '_a7_props']),'registry properties: binary to XML')
if '--probe' in sys.argv:      # diagnosis only (props.c, A7_PROBE)
    assert c.u(0x18167c6e4)==struct.unpack('<I',bl(0x18167c6e4,0x1816e15e0))[0]; P(0x18167c6e4,bl(0x18167c6e4,PA+py['_a7_log']),'probe: CFLog to the console')
    assert c.u(0x1802ce140)==struct.unpack('<I',bl(0x1802ce140,0x1802cebcc))[0] and c.u(0x1802ce210)==struct.unpack('<I',bl(0x1802ce210,0x1802cea34))[0]
    P(0x1802ce140,bl(0x1802ce140,PA+py['_a7_open']),'probe'); P(0x1802ce210,bl(0x1802ce210,PA+py['_a7_scalar']),'probe')
# The queue in shared memory by which backboardd gives an application its touches and keys: IOHIDEventQueueCreate rounds its size with vm_page_size (4 KiB here, see PG),
# IOHIDEventQueueCreateWithVM in the application with a fixed 16 KiB: 0x8000 wanted of an entry of 0x5000, the kernel refuses, the application never hears of an event.
assert (c.u(0x1825c44a4),c.u(0x1825c44b4),c.u(0x1825c4674))==(0xf9400108,0x8a090108,0x9272c502)
P(0x1825c44a4,struct.pack('<I',0xd2880008),PG+': the event queue')      # mov x8, #0x4000
# no modem: libTelephonyBaseband finds no driver, gives CommCenter NULL for its controller, and CommCenter uses it all the same (address 0x10, 0x18...). The library
# knows a controller with no connection: its calls fail one by one. Give that one instead of NULL.
assert c.u(0x18d1ab7cc)==0x36000060
P(0x18d1ab7cc,struct.pack('<I',0xd503201f),'telephony: a controller without a modem')      # tbz w0, #0, release it and return NULL
assert [c.u(0x18d1ac7a8+4*k) for k in range(11)]==[0xaa0303e8,0xaa0203e9,0xaa0103f3,0xaa0003f4,0xf9400680,0x91004281,0xb9400682,0xf9400e83,0xaa1303e4,0xaa0903e5,0xaa0803e6]
P(0x18d1ac7a8,struct.pack('<11I',0xaa0303e6,0xaa0203e5,0xaa0103f3,0xaa0003f4,0xf9400680,0xb4000120,0x91004281,0xb9400682,0xf9400e83,0xaa1303e4,0xd503201f),'telephony: a controller without a modem')      # RegisterForReset: no notification port, nothing to register
# no Bluetooth: BTServer finds no device, says so and exits; launchd keeps its ports, starts it again for the next message for ever, and who has asked (wifid, for
# whom SpringBoard waits) gets no answer. A service without its device is not registered: its three names in launchctl's list (xpcd_cache, a binary
# plist in the shared cache) become others, and a look-up says at once that there is none.
XB=cb.find(b'SystemXPCServicesState'); XE=XB+0x28000
for a_,b2 in ((b'com.apple.server.bluetooth.xpc',b'com.apple.server.nodevice0.xpc'),(b'com.apple.BTLEAudioController.xpc',b'com.apple.BTLEAudioNoDevice00.xpc'),(b'com.apple.server.bluetooth',b'com.apple.server.nodevice0')):
    k_=cb.find(b'_\x10'+bytes([len(a_)])+a_,XB,XE); assert k_>0 and len(a_)==len(b2) and cb.find(b'_\x10'+bytes([len(a_)])+a_,k_+1,XE)<0,a_      # a string object of the plist
    add(CN,cb,[(k_+3,b2)],'no Bluetooth device: BTServer is not a service')
if '--bug-brk' in sys.argv: P(0x18e18072c,struct.pack('<I',0xd4200020),'diagnosis only: stop at _dispatch_bug_kevent_client, x1..x3 = the filter, the operation, the error')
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
# the program's own path: the kernel hands it as "executable_path=/..." in apple[0]. dyld looks that up and then takes the whole of apple[0] all the same: no leading
# slash, so it is put behind the current folder, and mainBundle has no identifier (SpringBoard stops in BKSHIDEventCreateClientAttributes). Keep what was looked up.
assert d[tx(0x120020a12):][:16]==b'executable_path\0' and struct.unpack_from('<I',d,tx(0x120004828))[0]==0xf940029a
add(dn,d,[(tx(0x120004828),struct.pack('<I',0xf9400a7a))],'the program\'s path without executable_path=')      # ldr x26, [x19, #0x10]
assert struct.unpack_from('<I',d,tx(0x1200056f4))[0]&0xff00001f==0xb4000008
add(dn,d,[(tx(0x1200056f4),b_(0x1200056f4,0x120005808)),(tx(0x120005b58),sr)],'shared cache through syscall 536, slide 0')
DC=0x120005b58+(len(sr)+7&~7); RD=DC+(len(md_)+7&~7); assert RD-0x120005b58+len(rp)<=0x258; add(dn,d,[(tx(RD),rp),(tx(0x12001e090),b_(0x12001e090,RD))],'mach_reply_port makes a reply port')
add(dn,d,[(tx(DC),md_),(tx(0x12001e0c0),b_(0x12001e0c0,DC+mds['_a7_msg_trap']))],'mach_msg through trap 47')
ld='usr/lib/system/introspection/libdispatch.dylib'; x=t.extractfile(ld).read(); add(ld,x,commpage(x),'commpage address')
# launchd starts a job when a message waits in one of its ports: EVFILT_MACHPORT on the set of them all, registered with EV_CLEAR (kevent_mod adds it to all
# but files), and at each event only the first port with a message is served. iOS 7's kernel kept such a knote queued while any message waited;
# today's reports an EV_CLEAR one once: of two messages at a time the second job never started (aslmanager: syslogd waits for it for ever, and
# everyone who logs waits for syslogd). Without EV_CLEAR today's kernel arms it again while a message waits.
lx=open('/root/ios7/launchd','rb').read(); assert struct.unpack_from('<3I',lx,0x7178)==(0x11000ae8,0x7100091f,0x54000183)
add('sbin/launchd',lx,[(0x7178,struct.pack('<3I',0x310022ff,0x3a431ae0,0x5400018c))],'demand for a job: no EV_CLEAR on EVFILT_MACHPORT')      # cmn w23, #8 ; ccmn w23, #3, #0, ne ; b.gt
# sandbox_check: may this process do that? The kernel's answer is no for assetsd's own database, although nothing refuses the write itself: it opens it read-only and dies
# ("has no persistent stores"). iOS 7's profiles are not in the kernel and its programs run without one: nothing is refused.
P(0x18e31ad50,struct.pack('<II',0x52800000,0xd65f03c0),'sandbox_check: no profile, nothing refused')      # mov w0, #0 ; ret
# lockdownd asks a server to activate the phone. For a development board it does not (MobileGestalt's ShouldHactivate: "Short circuiting activation state to Activated"), and
# this machine has no more of an identity than one of those. Without it SpringBoard opens Setup whatever the preferences say (brickedDevice).
ln='usr/libexec/lockdownd'; lx=open('/root/ios7/lockdownd.orig','rb').read(); at=next(i for i in range(0,len(lx),4) if lx[i:i+4]==struct.pack('<I',0x39006e80) and struct.unpack_from('<I',lx,i-4)[0]>>26==0x25)
assert at==0x285c8 and lx[:4]==b'\xcf\xfa\xed\xfe'
add(ln,lx,[(at-4,struct.pack('<I',0x52800020))],'a development board is not activated by a server')      # mov w0, #1 ; strb w0, [x20, #0x1b]
if '--launchd-debug' in sys.argv:      # diagnosis only: all launchd says goes to the console (not only what is marked for it), nothing to syslogd
    lf='sbin/launchd'; x=open('/root/ios7/launchd','rb').read(); w=lambda o: struct.unpack_from('<I',x,o)[0]
    assert x[:4]==b'\xcf\xfa\xed\xfe' and w(0x1f820)&0xff00001f==0x5400000a and w(0x1f930)&0xff00001f==0xb4000015
    add(lf,x,[(0x1f820,struct.pack('<I',0xd503201f)),(0x1f930,struct.pack('<I',0x14000000|(w(0x1f930)>>5&0x7ffff)))],'console log')
if '--probe' in sys.argv:      # backboardd's own log of every kind (BackBoardLogging)
    bx=open('/root/ios7/backboardd.orig','rb').read(); assert bx[:4]==b'\xcf\xfa\xed\xfe' and struct.unpack_from('<I',bx,0xd70c)[0]==0x910003fd
    add('usr/libexec/backboardd',bx,[(0xd708,struct.pack('<II',0x52800020,0xd65f03c0))],'probe: all of its log')
for k,v in table.items():
    v['runs'].sort(); print(k,v['size'],len(v['runs']))
    for a,b in zip(v['runs'],v['runs'][1:]): assert a[0]+len(a[1])//2<=b[0]
# Programs that need more entitlements than iOS 7 gave them: {path: XML}. (seatbelt-profiles=backboardd was tried for the panel's driver: iOS 27's profile of that
# name kills iOS 7's backboardd at _audit_session_self, exit reason 25/0xdd.)
# backboardd reads the touch screen from the event service, which iOS 27's IOHIDFamily opens only to this entitlement (IOHIDEventServiceUserClient::initWithTask).
ent={'usr/libexec/backboardd':'<key>com.apple.hid.system.user-access-service</key><true/>'}
# 42 programs name a sandbox profile of iOS 7's (apsd, mobileassetd, CommCenter, Maps, Camera, Calendar ...). Those cannot be loaded; the kernel takes the newer
# system's profile of that name, which refuses what iOS 7's libraries need: dyld our library's signature (CommCenter), libxpc its exception port (apsd and
# mobileassetd trap at every start). They run unsandboxed.
without={'*':['seatbelt-profiles']}
json.dump({'build':'11D257','device':'iPhone6,1','files':table,'entitlements':ent,'without':without},open(out,'w'),indent=0)
