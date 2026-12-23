// mach_reply_port as today's libsystem makes MIG's reply port: mach_port_construct with MPO_REPLY_PORT. A port of trap 26 is a plain port, and the
// kernel kills a platform process that uses one as the reply port of a kernel or service message.
unsigned a7_reply_port(void) {
  volatile struct { unsigned flags, qlimit; unsigned long r[2]; } o; volatile unsigned name=0;
  o.flags=0x1000; o.qlimit=0; o.r[0]=0; o.r[1]=0;
  register long x16 asm("x16")=-28; register unsigned long x0 asm("x0");
  asm volatile("svc #0x80" : "=r"(x0) : "r"(x16) : "x1","x2","x3","x4","x5","x6","x7","x8","x9","x10","x11","x12","x13","x14","x15","x17","cc","memory");
  register unsigned long x1 asm("x1")=(unsigned long)&o, x2 asm("x2")=0, x3 asm("x3")=(unsigned long)&name; x16=-24;
  asm volatile("svc #0x80" : "+r"(x0),"+r"(x1),"+r"(x2),"+r"(x3) : "r"(x16) : "x4","x5","x6","x7","x8","x9","x10","x11","x12","x13","x14","x15","x17","cc","memory");
  return x0 ? 0 : name;
}
