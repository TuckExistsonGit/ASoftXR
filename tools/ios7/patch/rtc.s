// timed's hardware clock: the function at 0x100002d30 of iOS 7.1.2's /usr/libexec/timed, seconds as a double, -1 without one. It asks sysctl
// kern.monotonicclock, which the driver of the PMU publishes; there is none here. Every answer was -1: timed took that for "no time has passed since the
// last save" and set the clock back to the time it had saved. The engine names the UTC second at which the counter read 0 (boot argument
// asoft-boot-utc=); with the counter, which a new start of iOS does not reset, that is a clock nobody inside can move.
.text
.globl _a7_rtc
_a7_rtc:
    stp  x29, x30, [sp, #-16]!
    mov  x29, sp
    sub  sp, sp, #0x420
    mov  x9, #2                     // kern.bootargs has no fixed number: ask by name
    stp  xzr, x9, [sp]
Lname:
    .long 0x90000000, 0x91000000    // adrp x0, name ; add x0, x0, #name (gen7.py: in the place of "kern.monotonicclock")
    mov  x1, sp
    add  x2, sp, #8
Lmib:
    .long 0x94000001                // bl _sysctlnametomib's stub
    cbnz w0, 4f
    mov  x9, #1024
    str  x9, [sp, #8]
    mov  x0, sp
    mov  w1, #2
    add  x2, sp, #0x10
    add  x3, sp, #8
    mov  x4, #0
    mov  x5, #0
Lcall:
    .long 0x94000000                // bl _sysctl's stub
    cbnz w0, 4f
    add  x9, sp, #0x10
    movz x8, #0x6f6f                // "oot-utc="
    movk x8, #0x2d74, lsl #16
    movk x8, #0x7475, lsl #32
    movk x8, #0x3d63, lsl #48
1:  ldr  x10, [x9], #1
    tst  w10, #0xff
    b.eq 4f
    cmp  x10, x8
    b.ne 1b
    add  x9, x9, #7
    mov  x8, #0
    mov  x12, #10
2:  ldrb w10, [x9], #1
    sub  w10, w10, #48
    cmp  w10, #9
    b.hi 3f
    madd x8, x8, x12, x10
    b    2b
3:  isb
    mrs  x9, cntvct_el0
    mrs  x10, cntfrq_el0
    udiv x9, x9, x10
    add  x8, x8, x9
    ucvtf d0, x8
    b    5f
4:  fmov d0, #-1.0
5:  mov  sp, x29
    ldp  x29, x30, [sp], #16
    ret
