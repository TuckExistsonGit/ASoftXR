// IORegistryEntryCreateCFProperties on today's kernel. iOS 7 asks for all properties of an entry as XML (io_registry_entry_get_properties, 2811); the kernel's answer
// to that is kIOReturnUnsupported since. It gives them in its binary form (io_registry_entry_get_properties_bin, 2878), whose message is the same but for its number:
// gen7.py changes that number in iOS 7's stub and puts a7_props between the stub and IOCFUnserialize: binary (libkern/c++/OSSerializeBinary.cpp) to the XML iOS 7 reads.
// No strings and no calls by name: the code is copied into the shared cache (slide 0), the functions it needs are given by address.
typedef unsigned char u8; typedef unsigned int u32; typedef unsigned long u64;
enum { DICT = 1, ARRAY = 2, SET = 3, NUMBER = 4, SYMBOL = 8, STRING = 9, DATA = 10, BOOLEAN = 11, OBJECT = 12 };
#define W4(a, b, c, d) ((u64)(a) | (u64)(b) << 8 | (u64)(c) << 16 | (u64)(d) << 24)
#define W8(a, b, c, d, e, f, g, h) (W4(a, b, c, d) | W4(e, f, g, h) << 32)

typedef struct open_ { u32 at; const struct open_ *up; } open_;                // the collections around the place that is written
typedef struct { const u8 *in; u32 len, ntag; u32 *tag; u8 *out; u32 n; int bad; } job;      // out 0: only counted

static u32 rd(const job *j, u32 at) { return *(const u32 *)(j->in + at); }
__attribute__((noinline)) static void ch(job *j, u8 c) { if (j->out) j->out[j->n] = c; j->n++; }
__attribute__((noinline)) static void text(job *j, u64 w) { for (; w; w >>= 8) ch(j, (u8)w); }
__attribute__((noinline)) static void tag(job *j, u64 name, int close) { ch(j, '<'); if (close) ch(j, '/'); text(j, name); ch(j, '>'); }

// The size of the object at `at` without its children; 0 = not one, or beyond the end.
__attribute__((noinline)) static u32 extent(const job *j, u32 at)
{
  if (at > j->len || j->len - at < 4) return 0;
  u32 w = rd(j, at), type = w >> 24 & 0x7f, n = w & 0xffffff, size;
  if ((type >= DICT && type <= SET) || type == BOOLEAN || type == OBJECT) size = 4;
  else if (type == NUMBER) size = 12;
  else if (type >= SYMBOL && type <= DATA) size = 4 + ((n + 3) & ~3u);
  else return 0;
  return size <= j->len - at ? size : 0;
}

// The place of the object an object word stands for.
static u32 resolve(const job *j, u32 at)
{
  u32 w = rd(j, at);
  if ((w >> 24 & 0x7f) != OBJECT) return at;
  return (w & 0xffffff) < j->ntag ? j->tag[w & 0xffffff] : 0;
}

static u8 b64(u32 v) { v &= 63; return (u8)(v < 26 ? 'A' + v : v < 52 ? 'a' + v - 26 : v < 62 ? '0' + v - 52 : v == 62 ? '+' : '/'); }

static void escaped(job *j, u32 at, u32 n)
{
  for (u32 i = 0; i < n && j->in[at + i]; i++) {
    u8 c = j->in[at + i];
    if (c == '<') text(j, W4('&', 'l', 't', ';'));
    else if (c == '>') text(j, W4('&', 'g', 't', ';'));
    else if (c == '&') text(j, W8('&', 'a', 'm', 'p', ';', 0, 0, 0));
    else ch(j, c);
  }
}

// Writes the object at `at`; the place after it in the input.
static u32 object(job *j, u32 at, const open_ *up, int depth)
{
  u32 size = extent(j, at), real = size ? resolve(j, at) : 0, next = at + size;
  if (!size || !real || depth > 40 || j->bad) { j->bad = 1; return j->len; }
  u32 w = rd(j, real), type = w >> 24 & 0x7f, n = w & 0xffffff, p = real + 4;
  u64 name;
  if (type >= DICT && type <= SET) {
    name = type == DICT ? W4('d', 'i', 'c', 't') : type == ARRAY ? W8('a', 'r', 'r', 'a', 'y', 0, 0, 0) : W4('s', 'e', 't', 0);
    open_ me = { real, up };
    tag(j, name, 0);
    for (u32 i = 0; i < n && !j->bad; i++) {
      u32 key = p;
      if (type == DICT) {
        u32 k = extent(j, p);
        if (!k) { j->bad = 1; break; }
        p += k;
      }
      if (!extent(j, p)) { j->bad = 1; break; }
      // a property that may not be read: the kernel puts the dictionary itself in its place
      u32 value = resolve(j, p);
      const open_ *o = &me;
      while (o && o->at != value) o = o->up;
      if (o) { p += 4; continue; }
      if (type == DICT) {
        u32 k = resolve(j, key), t = k ? rd(j, k) >> 24 & 0x7f : 0;
        if (t != SYMBOL && t != STRING) { j->bad = 1; break; }
        tag(j, W4('k', 'e', 'y', 0), 0);
        escaped(j, k + 4, rd(j, k) & 0xffffff);
        tag(j, W4('k', 'e', 'y', 0), 1);
      }
      p = object(j, p, &me, depth + 1);
    }
    tag(j, name, 1);
    return next == real + 4 ? p : next;      // a reference: what it stands for lies elsewhere
  }
  if (type == BOOLEAN) {
    tag(j, n ? W8('t', 'r', 'u', 'e', '/', 0, 0, 0) : W8('f', 'a', 'l', 's', 'e', '/', 0, 0), 0);
  } else if (type == NUMBER) {
    u64 v = (u64)rd(j, p) | (u64)rd(j, p + 4) << 32;
    ch(j, '<'); text(j, W8('i', 'n', 't', 'e', 'g', 'e', 'r', ' ')); text(j, W8('s', 'i', 'z', 'e', '=', '"', 0, 0));
    if (n >= 100) ch(j, (u8)('0' + n / 100 % 10));
    if (n >= 10) ch(j, (u8)('0' + n / 10 % 10));
    ch(j, (u8)('0' + n % 10));
    text(j, W8('"', '>', '0', 'x', 0, 0, 0, 0));
    int s = 60;
    while (s && !(v >> s)) s -= 4;
    for (; s >= 0; s -= 4) { u8 d = v >> s & 15; ch(j, (u8)(d < 10 ? '0' + d : 'a' + d - 10)); }
    tag(j, W8('i', 'n', 't', 'e', 'g', 'e', 'r', 0), 1);
  } else if (type == DATA) {
    name = W4('d', 'a', 't', 'a');
    tag(j, name, 0);
    for (u32 i = 0; i < n; i += 3) {
      u32 left = n - i, v = (u32)j->in[p + i] << 16 | (left > 1 ? (u32)j->in[p + i + 1] << 8 : 0) | (left > 2 ? j->in[p + i + 2] : 0);
      ch(j, b64(v >> 18)); ch(j, b64(v >> 12)); ch(j, left > 1 ? b64(v >> 6) : '='); ch(j, left > 2 ? b64(v) : '=');
    }
    tag(j, name, 1);
  } else {
    name = W8('s', 't', 'r', 'i', 'n', 'g', 0, 0);
    tag(j, name, 0); escaped(j, p, n); tag(j, name, 1);
  }
  return next;
}

// tags: room for len / 4 numbers. The length of the XML with its NUL, 0 = not the binary form.
__attribute__((noinline)) static u32 convert(const u8 *in, u32 len, u32 *tags, u8 *out)
{
  job j = { in, len, 0, tags, out, 0, 0 };
  if (len < 8 || *(const u32 *)in != 0xd3) return 0;
  for (u32 at = 4, k; at < len && (k = extent(&j, at)); at += k)
    if ((rd(&j, at) >> 24 & 0x7f) != OBJECT) tags[j.ntag++] = at;
  object(&j, 4, 0, 0);
  ch(&j, 0);
  return j.bad ? 0 : j.n;
}

#ifndef A7_TEST
#define SELF (**(u32 **)A7_TASK_SELF)
#define vm_allocate ((int (*)(u32, u64 *, u64, int))A7_VM_ALLOCATE)
#define vm_deallocate ((int (*)(u32, u64, u64))A7_VM_DEALLOCATE)
#define get_bin ((int (*)(u32, u64 *, u32 *))A7_GET)
// In place of io_registry_entry_get_properties in IORegistryEntryCreateCFProperties: the same arguments, the caller frees the text the same way.
__attribute__((visibility("default"))) int a7_props(u32 entry, u64 *text_out, u32 *count)
{
  u64 bin = 0, tags = 0, xml = 0;
  u32 len = 0, n;
  int kr = get_bin(entry, &bin, &len);
  if (kr) return kr;
  kr = (int)0xe00002bd;                      // kIOReturnNoMemory
  if (!vm_allocate(SELF, &tags, (u64)len + 4, 1)) {
    n = convert((const u8 *)bin, len, (u32 *)tags, 0);
    if (!n) kr = (int)0xe00002bc;            // kIOReturnError
    else if (!vm_allocate(SELF, &xml, n, 1)) {
      convert((const u8 *)bin, len, (u32 *)tags, (u8 *)xml);
      *text_out = xml;
      *count = n;
      kr = 0;
    }
    vm_deallocate(SELF, tags, (u64)len + 4);
  }
  vm_deallocate(SELF, bin, len);
  return kr;
}
#ifdef A7_PROBE
// Diagnosis: a result is told as the path of an open() that fails, which asoft-calltrace=PROGRAM shows: /a7/<what>/<result>.
__attribute__((noinline)) static void probe(u32 what, u32 value)
{
  u8 t[24]; u64 head = W4('/', 'a', '7', '/'); *(u32 *)t = (u32)head; t[4] = (u8)what; t[5] = '/';
  for (int i = 0; i < 8; i++) { u8 d = value >> (28 - 4 * i) & 15; t[6 + i] = (u8)(d < 10 ? '0' + d : 'a' + d - 10); }
  t[14] = 0;
  register u64 x0 __asm__("x0") = (u64)t; register u64 x1 __asm__("x1") = 0; register u64 x2 __asm__("x2") = 0; register u64 n __asm__("x16") = 5;
  __asm__ volatile("svc #0x80" : "+r"(x0), "+r"(x1) : "r"(x2), "r"(n) : "x3", "x4", "x5", "x6", "x7", "x8", "x17", "cc", "memory");
}
__attribute__((visibility("default"))) int a7_open(u32 service, u32 task, u32 type, u32 *c) { int kr = ((int (*)(u32, u32, u32, u32 *))0x1802cebcc)(service, task, type, c); probe('o', (u32)kr); return kr; }
__attribute__((visibility("default"))) int a7_scalar(u32 c, u32 sel, const u64 *in, u32 n, u64 *out, u32 *m) { int kr = ((int (*)(u32, u32, const u64 *, u32, u64 *, u32 *))0x1802cea34)(c, sel, in, n, out, m); probe('s', (u32)kr); return kr; }
static u64 sys3(u64 n, u64 a, u64 b, u64 c)
{
  register u64 x0 __asm__("x0") = a; register u64 x1 __asm__("x1") = b; register u64 x2 __asm__("x2") = c; register u64 x16 __asm__("x16") = n;
  __asm__ volatile("svc #0x80\n\tcsinv x0, x0, xzr, cc" : "+r"(x0), "+r"(x1), "+r"(x2) : "r"(x16) : "x3", "x4", "x5", "x6", "x7", "x8", "x17", "cc", "memory");
  return x0;
}
// In CFLog's place of asl_set(message, "Message", text): the text goes to the console too (xnuhost.log), as "a7log PID: text".
__attribute__((visibility("default"))) int a7_log(void *m, const char *key, const char *t)
{
  u8 b[480]; u32 n = 0; u64 pid = sys3(20, 0, 0, 0), w = W8('a', '7', 'l', 'o', 'g', ' ', 0, 0);
  volatile u64 path[2]; path[0] = W8('/', 'd', 'e', 'v', '/', 'c', 'o', 'n'); path[1] = W8('s', 'o', 'l', 'e', 0, 0, 0, 0);
  for (; w; w >>= 8) b[n++] = (u8)w;
  for (u32 d = 1000; d; d /= 10) if (pid >= d || d == 1) b[n++] = (u8)('0' + pid / d % 10);
  b[n++] = ':'; b[n++] = ' ';
  for (u32 i = 0; t && t[i] && n < sizeof b - 1; i++) b[n++] = t[i] == '\n' ? ' ' : (u8)t[i];
  b[n++] = '\n';
  u64 fd = sys3(5, (u64)path, 0x20005, 0);        // O_WRONLY | O_NONBLOCK | O_NOCTTY
  if (fd != ~0ull) { sys3(4, fd, (u64)b, n); sys3(6, fd, 0, 0); }
  return ((int (*)(void *, const char *, const char *))0x1816e15e0)(m, key, t);
}
__attribute__((visibility("default"))) int a7_props_probed(u32 e, u64 *t, u32 *n) { int kr = a7_props(e, t, n); probe('p', (u32)kr); return kr; }
#endif
#else
u32 a7_test(const u8 *in, u32 len, u32 *tags, u8 *out) { return convert(in, len, tags, out); }
#endif
