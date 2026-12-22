// iOS 7's posix_spawn on today's kernel. It handed the kernel its attribute block (0x58 bytes) and a description of 0x40 bytes; today's kernel reads
// a longer one of each, and what lay behind them on the heap and the stack was taken for persona sizes (ERANGE), QoS clamps and limits: a
// program started or did not by chance. Today's block has 8 more bytes before the jetsam fields as well. Both are made anew here, zero where iOS 7 has nothing.
typedef unsigned long u64; typedef unsigned int u32; typedef unsigned short u16;
int a7_posix_spawn(int *pid, const char *path, u64 **actions, u64 **attrp, char *const argv[], char *const envp[]) {
  u64 d[18], a[36]; u32 *n = (u32 *)a;
  for (int i = 0; i < 18; i++) { __asm__ volatile("" ::: "memory"); d[i] = 0; }
  for (int i = 0; i < 36; i++) { __asm__ volatile("" ::: "memory"); a[i] = 0; }
  if (attrp && *attrp) {
    u64 *o = *attrp; u32 *w = (u32 *)o;
    for (int i = 0; i < 7; i++) { __asm__ volatile("" ::: "memory"); a[i] = o[i]; }        // flags .. the CPU monitor: the same places
    n[0x40/4] = (u16)w[0x38/4]; n[0x44/4] = w[0x3c/4];                                      // jetsam flags, priority
    n[0x48/4] = n[0x4c/4] = w[0x40/4];                                                      // the one memory limit, for active and inactive
    a[0x70/8] = a[0x78/8] = ~0ul;                                                           // CPU subtypes: any
    d[0] = sizeof a; d[1] = (u64)a;
    u32 *p = (u32 *)o[0x48/8]; if (p) { d[4] = 8 + 0x18ul * p[1]; d[5] = (u64)p; }           // port actions
    p = (u32 *)o[0x50/8]; if (p) { d[6] = 8 + 0x90ul * p[1]; d[7] = (u64)p; }                // MAC policy extensions
  }
  if (actions && *actions) { u32 *p = (u32 *)*actions; if ((int)p[1] > 0) { d[2] = 8 + 0x410ul * p[1]; d[3] = (u64)p; } }
  register u64 x0 asm("x0") = (u64)pid, x1 asm("x1") = (u64)path, x2 asm("x2") = (u64)d, x3 asm("x3") = (u64)argv, x4 asm("x4") = (u64)envp, x16 asm("x16") = 244;
  __asm__ volatile("svc #0x80\n b.cs 1f\n mov x0, #0\n1:" : "+r"(x0), "+r"(x1), "+r"(x2), "+r"(x3), "+r"(x4), "+r"(x16) :: "cc", "memory", "x5", "x6", "x7", "x8", "x9", "x17");
  return (int)x0;
}
