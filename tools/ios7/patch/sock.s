// connectx (447) of iOS 7: (s, source, its length, destination, its length, interface, association, connection id). Today's call of that number takes the
// addresses in one structure (sa_endpoints_t) and then flags, data to send with it and its length; its third argument was a length and is the association.
// libsystem_network opens every TCP connection with it (Safari, Mail, everything on CFNetwork): the source is NULL, and today's kernel says EINVAL to that.
.globl _a7_connectx
.p2align 2
_a7_connectx:
  sub sp, sp, #48
  mov w5, w5
  str x5, [sp]
  stp x1, x2, [sp, #8]
  stp x3, x4, [sp, #24]
  mov x1, sp
  mov x2, x6
  mov x3, #0
  mov x4, #0
  mov x5, #0
  mov x6, #0
  mov x16, #447
  svc #0x80
  add sp, sp, #48
  b.lo 1f
  .globl _a7_connectx_err
_a7_connectx_err:
  .long 0
1: ret
