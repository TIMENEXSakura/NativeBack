// Dart ARM64 leaf adapters. Only change primitive arguments on the verified
// app-drag path. Do not retain any handles, write heap objects, or animate.
.text
.hidden nbChoice
.hidden nbDrag
.macro dragEntry symbol
.p2align 4
.global \symbol
.hidden \symbol
.type \symbol,%function
\symbol:
    hint #34
    adrp x9,nbDrag
    add x9,x9,:lo12:nbDrag
    adrp x10,nbChoice
    add x10,x10,:lo12:nbChoice
    add x11,x10,#32
    ldar w11,[x11]
    cbz w11,.Lpass\symbol
    ldr x11,[x10,#24]
    isb
    mrs x12,cntvct_el0
    cmp x12,x11
    b.hi .Lpass\symbol
.endm
.macro dragLeave symbol,offset
.Lpass\symbol:
    ldr x16,[x9,#\offset]
    br x16
.size \symbol,.-\symbol
.endm
dragEntry nbCropQuery
    // The regular upward gesture keeps both top drop targets.
    ldr w10,[x9,#148]
    add w10,w10,#1
    str w10,[x9,#148]
    add x0,x22,#0x30
    ret
dragLeave nbCropQuery,8
dragEntry nbAppTarget
    ldr x10,[x9,#24]
    cmp x10,x30
    b.ne .LmatchAxisY
    // The center and the width are in the launcher's own coordinate
    // space (logical pixels or device pixels, depending on the driver).
    // Bias towards the finger using only newly exposed horizontal space.
    ldur d31,[x29,#-0x48]
    str d31,[x9,#112]
    str d0,[x9,#88]
    fmov d30,#0.5
    fmul d31,d31,d30
    fsub d31,d0,d31
    fcmp d31,#0.0
    b.le .LendAxisX
    ldr d30,[x9,#64]
    fmadd d0,d31,d30,d0
.LendAxisX:
    str d0,[x9,#96]
    b .LpassnbAppTarget
.LmatchAxisY:
    ldr x10,[x9,#32]
    cmp x10,x30
    b.ne .LpassnbAppTarget
    str d0,[x9,#128]
    ldur d31,[x29,#-0x40]
    str d31,[x9,#120]
    // Scale only upward translation. No alteration of the size, radii,
    // release velocity, animation duration, icon or default destination.
    ldr d30,[x9,#88]
    ldr d31,[x9,#56]
    fmul d30,d30,d31
    fcmp d30,d0
    b.le .LendAxisY
    fsub d31,d0,d30
    ldr d0,[x9,#72]
    fmadd d0,d31,d0,d30
.LendAxisY:
    // The vertical delta changes the Y target only. The native animation
    // keeps its original scale, springs, last drawn pose and destination.
    // d30 = logical display center, [120] = current logical app height.
    fadd d30,d30,d30
    ldr d31,[x9,#120]
    fsub d30,d30,d31
    fcmp d30,#0.0
    b.le .LstoreAxisY
    ldr d31,[x9,#160]
    fmadd d0,d30,d31,d0
.LstoreAxisY:
    str d0,[x9,#104]
    ldr w10,[x9,#144]
    add w10,w10,#1
    str w10,[x9,#144]
dragLeave nbAppTarget,0
dragEntry nbRadius
    ldr x10,[x9,#40]
    cmp x30,x10
    b.eq .Lprogress
    ldr x10,[x9,#48]
    cmp x30,x10
    b.ne .LpassnbRadius
    ldr w11,[x9,#156]
    add w11,w11,#1
    str w11,[x9,#156]
    b .Lradius
.Lprogress:
    ldr w11,[x9,#152]
    add w11,w11,#1
    str w11,[x9,#152]
.Lradius:
    fcmp d0,#0.0
    b.le .LpassnbRadius
    str d0,[x9,#136]
    ldr d31,[x9,#80]
    fmul d0,d0,d31
dragLeave nbRadius,16
.section .note.GNU-stack,"",%progbits
