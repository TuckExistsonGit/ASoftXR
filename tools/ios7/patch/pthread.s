.text
.globl _wqstart, _wqcall, _addthreads
_wqstart:            // replaces tbnz w20,#18 + the assertion behind it: x5 = -1 is the kernel's "this thread ends now"
  cmn w5, #1
  b.ne . + 0x34      // 0x18e31157c -> 0x18e3115b0
  mov x0, x19
  mov x1, #0
  .long 0            // bl _pthread_exit, filled in by gen
_wqcall:             // priority the kernel's QoS (2..5) -> iOS 7's queue index (3..0); 9 words
  and w0, w20, #7
  mov w1, #5
  sub w0, w1, w0
  ubfx w1, w20, #16, #1
  .long 0            // adrp x8 as it was
  ldr x8, [x8, #0x390]
  stp x8, x0, [x19, #0x28]
  mov x2, #0
  blr x8
_addthreads:         // index 0..3 -> pthread_priority_t of IN, legacy, UT, BG; options bit 0 -> overcommit; 4 words
  mov w9, #0x1000
  lsr w8, w9, w8
  orr w3, w8, w1, lsl #31
  nop
