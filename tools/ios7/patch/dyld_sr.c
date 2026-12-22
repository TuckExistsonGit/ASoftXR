// iOS 7's dyld`dyld::_shared_region_map_and_slide_np on the 24A446 kernel: syscall 438 is gone, 536 (shared_region_map_and_slide_2_np) does its work.
// The slide is always 0 (patch7 turns dyld's pickSlide branch off), so there is no slide info; the code signature mapping of the old call is
// attached with F_ADDFILESIGS and not mapped (as dyld of iOS 8 and later does).
typedef unsigned long u64; typedef unsigned int u32;
struct sfm { u64 addr, size, off; u32 maxp, initp; };
struct sfm2 { u64 addr, size, off, slide_size, slide_start; u32 maxp, initp; };
static inline __attribute__((always_inline)) long sc(long n, long a, long b, long c, long d) {
  register long x16 asm("x16")=n, x0 asm("x0")=a, x1 asm("x1")=b, x2 asm("x2")=c, x3 asm("x3")=d;
  asm volatile("svc #0x80\n b.lo 1f\n movn x0,#0\n1:" : "+r"(x0),"+r"(x1) : "r"(x16),"r"(x2),"r"(x3) : "cc","memory","x17","x8","x9","x10","x11","x12","x13","x14","x15");
  return x0;
}
int map_sr(int fd, u32 count, const struct sfm *m, int csig, int slide, void *info, u32 infosize) {
  volatile struct sfm2 o[4]; u32 n=0;
  if (csig != -1) { volatile u64 fs[3]; fs[0]=0; fs[1]=m[csig].off; fs[2]=m[csig].size; sc(92, fd, 61, (long)fs, 0); }
  for (u32 i=0;i<count && n<4;i++) {
    if ((int)i==csig) continue;
    o[n].addr=m[i].addr; o[n].size=m[i].size; o[n].off=m[i].off; o[n].slide_size=0; o[n].slide_start=0; o[n].maxp=m[i].maxp; o[n].initp=m[i].initp; n++;
  }
  volatile struct { int fd; u32 n, slide; } f; f.fd=fd; f.n=n; f.slide=0;
  if (sc(536, 1, (long)&f, n, (long)o)) return -1;
  // the process has only a no-access placeholder until shared_region_check_np puts the region's map there (vm_shared_region_insert_submap)
  volatile u64 at; return (int)sc(294, (long)&at, 0, 0, 0);
}
