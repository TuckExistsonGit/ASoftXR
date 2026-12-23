/* runs rtc.s as gen7.py links it: test_rtc PATCHES.json's bytes for timed, at the program's own offsets, with sysctl's two stubs answered here (arm64, static) */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <sys/mman.h>
static const char *line; static int refuse;
static int nametomib(const char *n, int *mib, size_t *c) { if (strcmp(n, "kern.bootargs") || *c < 2) return -1; mib[0] = 1; mib[1] = 1234; *c = 2; return refuse == 1 ? -1 : 0; }
static int ctl(int *mib, unsigned c, char *b, size_t *n, void *w, size_t wl) { if (refuse == 2 || c != 2 || mib[0] != 1 || mib[1] != 1234 || *n != 1024 || w || wl) return -1; memset(b, 'x', 1024); strcpy(b, line); *n = strlen(line) + 1; return 0; }
int main(int argc, char **argv) {
    unsigned char *m = mmap(0, 0x40000, PROT_READ | PROT_WRITE | PROT_EXEC, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    for (int i = 1; i + 1 < argc; i += 2) { unsigned at = strtoul(argv[i], 0, 10); for (const char *h = argv[i + 1]; *h; h += 2) { unsigned v; sscanf(h, "%2x", &v); m[at++] = v; } }
    void *f[2] = { (void *)ctl, (void *)nametomib }; unsigned at[2] = { 0x244cc, 0x244d8 };
    unsigned j[4] = { 0x58000050, 0xd61f0200 };         /* ldr x16, #8 ; br x16: 16 bytes, so the first jumps on */
    unsigned b = 0x14000000 | (0x30000 - 0x244cc) / 4; memcpy(m + at[0], &b, 4); memcpy(m + 0x30000, j, 8); memcpy(m + 0x30008, &f[0], 8);
    memcpy(m + at[1], j, 8); memcpy(m + at[1] + 8, &f[1], 8); __builtin___clear_cache((char *)m, (char *)m + 0x40000);
    double (*rtc)(void) = (double (*)(void))(m + 0x2d30); unsigned long c, hz; int bad = 0;
    __asm__ volatile("mrs %0, cntvct_el0\n mrs %1, cntfrq_el0" : "=r"(c), "=r"(hz));
    static char l[1024]; memset(l, 'a', 900); snprintf(l + 900, 100, " asoft-boot-utc=%lu", (unsigned long)time(0) - c / hz);
    line = l; double d = rtc() - (double)time(0); printf("off by %.0f s\n", d); bad |= d < -2 || d > 2;
    line = "asoft-boot-utc=1797174115 hidq=1"; d = rtc() - 1797174115.0 - (double)(c / hz); bad |= d < 0 || d > 2;
    line = "-v debug=0x14e"; bad |= rtc() != -1; line = ""; bad |= rtc() != -1; line = l; refuse = 1; bad |= rtc() != -1; refuse = 2; bad |= rtc() != -1;
    puts(bad ? "FAILED" : "ok"); return bad;
}
