// iOS 7's mach_msg_trap / mach_msg_overwrite_trap on a kernel without traps 31 and 32: mach_msg2_trap (47).
// mach_msg2 wants to be told what the destination is: a kernel object (MIG calls to the kernel) or a message queue. Kernel MIG calls are made
// by the stubs inside libsystem_kernel (all callers of mach_msg there but the server loops) and by IOKit's stubs (ids 2800..2999); the caller is
// the return address in the frame of mach_msg, which calls this. In dyld (DYLD) every message goes to the kernel.
typedef unsigned long u64; typedef unsigned int u32;
#define SEND 1u
#define RCV 2u
#define MQ (4ul<<32)
#define KOBJ (2ul<<32)
static inline __attribute__((always_inline)) int msg2(void *m, u64 o, u64 bits_ssz, u64 ports, u64 id, u64 dsc_rname, u64 rsz_prio, u64 timeout) {
  register u64 x0 asm("x0")=(u64)m, x1 asm("x1")=o, x2 asm("x2")=bits_ssz, x3 asm("x3")=ports, x4 asm("x4")=id, x5 asm("x5")=dsc_rname, x6 asm("x6")=rsz_prio, x7 asm("x7")=timeout;
  register long x16 asm("x16")=-47;
  asm volatile("svc #0x80" : "+r"(x0),"+r"(x1),"+r"(x2),"+r"(x3),"+r"(x4),"+r"(x5),"+r"(x6),"+r"(x7) : "r"(x16) : "cc","memory","x17","x8","x9","x10","x11","x12","x13","x14","x15");
  return (int)x0;
}
int a7_msg_trap(u32 *m, u32 opt, u32 ssz, u32 rsz, u32 rname, u32 timeout, u32 notify, u32 *rmsg) {
  u64 o=opt|MQ, bits=0, ports=0, id=0, dsc=0;
  if (opt & SEND) {
    bits=m[0]|(u64)ssz<<32; ports=m[2]|(u64)m[3]<<32; id=(u64)m[5]<<32; if ((int)m[0]<0) dsc=m[6];
#ifdef DYLD
    o=opt|KOBJ;
#else
    u64 lr=((u64*)__builtin_frame_address(1))[1];
    u32 mid=m[5];
    if ((lr-0x18e279000ul < 0x1b200ul && lr-0x18e28e26cul >= 0x88cul /* the mach_msg_server functions */ && mid-200u < 5400u)
        || (lr-0x18259851cul < 0x59f2cul /* IOKit */ && mid-2800u < 200u)) o=opt|KOBJ;
#endif
  }
  return msg2(m, o, bits, ports, id, dsc|(u64)rname<<32, rsz|(u64)notify<<32, timeout);
}
#ifndef DYLD
int a7_msg_overwrite_trap(u32 *m, u32 opt, u32 ssz, u32 rsz, u32 rname, u32 timeout, u32 notify, u32 *rmsg) {
  if (rmsg && (opt & RCV)) {      // another buffer for the reply: send, then receive there
    if (opt & SEND) { int r=msg2(m, (opt&~RCV)|MQ, m[0]|(u64)ssz<<32, m[2]|(u64)m[3]<<32, (u64)m[5]<<32, (int)m[0]<0?m[6]:0, (u64)notify<<32, timeout); if (r) return r; }
    return msg2(rmsg, (opt&~SEND)|MQ, 0, 0, 0, (u64)rname<<32, rsz, timeout);
  }
  return a7_msg_trap(m, opt, ssz, rsz, rname, timeout, notify, 0);
}
#endif
