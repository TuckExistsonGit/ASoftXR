// iOS 7 for arm64 has 16 KiB pages: every address mmap and vm_allocate gave it was a multiple of 0x4000, and code relies on it (QuartzCore's x-alloc
// finds a block's slab with `& ~0x3fff`). Today's kernel maps in 4 KiB pages. New memory "anywhere" is asked for through mach_vm_map's mask instead.
.text
.globl _a7_mmap, _a7_vm_allocate, _a7_mmap_orig, _a7_vm_orig
_a7_mmap:                       // x0 addr, x1 length, x2 prot, x3 flags, x4 fd, x5 offset
  cbnz x0, _a7_mmap_orig
  mov w9, #0x1042               // MAP_ANON | MAP_PRIVATE | MAP_NORESERVE, nothing else
  bics wzr, w3, w9
  b.ne _a7_mmap_orig
  tbz w3, #12, _a7_mmap_orig
  tbnz w2, #2, _a7_mmap_orig    // executable: as it was
  stp x29, x30, [sp, #-0x50]!
  mov x29, sp
  stp x0, x1, [sp, #0x10]
  stp x2, x3, [sp, #0x20]
  stp x4, x5, [sp, #0x30]
  str xzr, [sp, #0x40]
  and w9, w4, #0xff000000       // the fd of anonymous memory is a tag, or -1
  cmn w4, #1
  csel w9, wzr, w9, eq
  mov w5, w2
  orr w4, w9, #1
  mov x3, #0x3fff
  mov x2, x1
  add x1, sp, #0x40
  mov x9, #0xb080               // mach_task_self_, 0x19105b080
  movk x9, #0x9105, lsl #16
  movk x9, #0x1, lsl #32
  ldr w0, [x9]
  mov x16, #-15                 // _kernelrpc_mach_vm_map_trap
  svc #0x80
  cbnz w0, 1f
  ldr x0, [sp, #0x40]
  ldp x29, x30, [sp], #0x50
  ret
1:
  ldp x0, x1, [sp, #0x10]
  ldp x2, x3, [sp, #0x20]
  ldp x4, x5, [sp, #0x30]
  ldp x29, x30, [sp], #0x50
_a7_mmap_orig:
  .long 0                       // b ___mmap, filled in by gen
_a7_vm_allocate:                // x0 task, x1 address, x2 size, x3 flags
  tbz w3, #0, _a7_vm_orig       // a fixed address
  str xzr, [x1]
  mov w4, w3
  mov x3, #0x3fff
  mov w5, #3
  mov x16, #-15
  svc #0x80
  ret
_a7_vm_orig:
  .long 0                       // b __kernelrpc_mach_vm_allocate_trap
