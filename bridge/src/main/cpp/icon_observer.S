// Android arm64, Dart AOT. Observe the two unboxed Rect arguments only
// on the verified startPush call. The observer has no stack frame, runtime
// calls, allocations, or writes to the Dart heap. Pointers never escape.
.text
.hidden nbIconState
.hidden nbFrames
.p2align 4
.global nbObserveIcon
.hidden nbObserveIcon
.type nbObserveIcon,%function
nbObserveIcon:
    hint #34
    adrp x9, nbIconState
    add x9, x9, :lo12:nbIconState
    ldr x10,[x9,#8]
    cmp x30,x10
    b.ne .LmaybePop
    // Single writer on Flutter's UI isolate. If another invocation has
    // already reserved the slot, let it finish without waiting.
    ldaxr x11,[x9]
    tbnz x11,#0,.Lbusy
    add x12,x11,#1
    stxr w13,x12,[x9]
    cbnz w13,.Lorig
    dmb ishst
    isb
    mrs x10,cntvct_el0
    str x10,[x9,#32]
    mov x14,#1
    ldur x10,[x29,#-88]
    sub w12,w10,w22
    cmp w12,#48
    b.ne .Ldone
    mov x14,#2
    tbz x3,#0,.Ldone
    tbz x5,#0,.Ldone
    cmp w3,w22
    b.eq .Ldone
    cmp w5,w22
    b.eq .Ldone
    ldr x10,[x9,#24]
    ldur x12,[x3,#-1]
    ubfx x12,x12,#12,#20
    cmp x12,x10
    b.ne .Ldone
    ldur x13,[x5,#-1]
    ubfx x13,x13,#12,#20
    cmp x13,x10
    b.ne .Ldone
    // left,top,right,bottom in logical pixels. x3 is the icon, x5 the
    // actual fullscreen destination. Local rendering and SF both pass here.
    ldur x12,[x3,#7]
    ldur x13,[x3,#15]
    stp x12,x13,[x9,#48]
    ldur x12,[x3,#23]
    ldur x13,[x3,#31]
    stp x12,x13,[x9,#64]
    ldur x12,[x5,#7]
    ldur x13,[x5,#15]
    stp x12,x13,[x9,#80]
    ldur x12,[x5,#23]
    ldur x13,[x5,#31]
    stp x12,x13,[x9,#96]
    mov x14,#0
.Ldone:
    str x14,[x9,#40]
    add x11,x11,#2
    stlr x11,[x9]
    b .Lorig
.Lbusy:
    clrex
    b .Lorig
.LmaybePop:
    // The same entry is used by other animations. An open request only
    // becomes eligible when the original driver's POP call is observed.
    adrp x10,nbPose
    add x10,x10,:lo12:nbPose
    ldr x11,[x10,#8]
    cmp x30,x11
    b.ne .Lorig
    add x11,x10,#72
    ldar x12,[x11]
    cbz x12,.Lorig
    isb
    mrs x11,cntvct_el0
    cmp x11,x12
    b.hi .Lorig
    ldar x11,[x9]
    ldr x13,[x10,#80]
    cmp x11,x13
    b.ne .Lorig
    // CheckRectHelper has already resolved the current page (or drawer).
    // Sample the actual destination, never the stale launch rectangle.
    tbz x5,#0,.LpopConfirmed
    cmp w5,w22
    b.eq .LpopConfirmed
    ldr x13,[x9,#24]
    ldur x14,[x5,#-1]
    ubfx x14,x14,#12,#20
    cmp x13,x14
    b.ne .LpopConfirmed
    ldur x13,[x5,#7]
    ldur x14,[x5,#15]
    stp x13,x14,[x10,#256]
    ldur x13,[x5,#23]
    ldur x14,[x5,#31]
    stp x13,x14,[x10,#272]
.LpopConfirmed:
    add x11,x10,#88
    stlr x12,[x11]
.Lorig:
    ldr x16,[x9,#16]
    br x16
.size nbObserveIcon,.-nbObserveIcon
// Observe only this isolate's existing lifecycle calls. Never change
// framesEnabled, force a frame or interrupt delivery to the real scheduler.
.p2align 4
.global nbObserveFrames
.hidden nbObserveFrames
.type nbObserveFrames,%function
nbObserveFrames:
    hint #34
    adrp x9,nbFrames
    add x9,x9,:lo12:nbFrames
    sub w10,w2,w22
    ldr x11,[x9,#8]
    cmp x30,x11
    b.ne .LframesOff
    cmp w10,#32
    b.ne .LframesOrig
    mov x10,#2
    b .LframesSave
.LframesOff:
    ldr x11,[x9,#16]
    cmp x30,x11
    b.ne .LframesOrig
    cmp w10,#48
    b.ne .LframesOrig
    mov x10,#1
.LframesSave:
    // Same static and engine-id field as the scheduler's own diagnostic.
    // An uninitialized value, a different engine or a non-Smi is ignored.
    ldr x11,[x26,#0x78]
    cbz x11,.LframesOrig
    ldr x11,[x11,#0xa28]
    tbz x11,#0,.LframesOrig
    cmp w11,w22
    b.eq .LframesOrig
    ldr x12,[x27,#0x40]
    cmp w11,w12
    b.eq .LframesOrig
    ldur w12,[x11,#0x23]
    cbnz w12,.LframesOrig
    add x11,x9,#24
    stlr x10,[x11]
.LframesOrig:
    ldr x16,[x9]
    br x16
.size nbObserveFrames,.-nbObserveFrames
// Only change the unboxed start value in d0. The end value in d1,
// spring coefficients, icon, surface list and allocation stay with Home.
// No writes to a Rect, the Dart frame or the runtime heap.
.hidden nbPose
.p2align 4
.global nbStartValue
.hidden nbStartValue
.type nbStartValue,%function
nbStartValue:
    hint #34
    adrp x9,nbPose
    add x9,x9,:lo12:nbPose
    add x10,x9,#88
    ldar x11,[x10]
    cbz x11,.LscalarOrig
    ldr x10,[x9,#72]
    cmp x11,x10
    b.ne .LscalarOrig
    mov x12,#0
    add x10,x9,#16
.Lwhich:
    ldr x13,[x10,x12,lsl #3]
    cmp x13,x30
    b.eq .Lfound
    add x12,x12,#1
    cmp x12,#7
    b.lo .Lwhich
    b .LscalarOrig
.Lfound:
    str x3,[x9,#176]
    cmp x3,#2
    b.ne .LscalarOrig
    ldr x10,[x9,#96]
    mov x13,#1
    lsl x13,x13,x12
    add x14,x10,#1
    cmp x14,x13
    b.ne .LscalarOrig
    // Validate the complete source before changing the first axis. The
    // caller layout is part of the matcher, including both frame offsets.
    cbnz x12,.Laccept
    isb
    mrs x10,cntvct_el0
    cmp x10,x11
    b.hi .Lexpired
    adrp x10,nbIconState
    add x10,x10,:lo12:nbIconState
    ldar x14,[x10]
    ldr x10,[x9,#80]
    cmp x10,x14
    b.ne .Lreject
    sub x10,x29,#0x140
    ldp d16,d17,[x10]
    ldp d18,d19,[x9,#160]
    fsub d16,d16,d19
    fsub d17,d17,d18
    fabs d16,d16
    fabs d17,d17
    fmov d18,#4.0
    fcmp d16,d18
    b.hi .Lreject
    fcmp d17,d18
    b.hi .Lreject
.Laccept:
    ldr x10,[x9,#72]
    cmp x10,x11
    b.ne .LscalarOrig
    add x10,x9,#104
    ldr d0,[x10,x12,lsl #3]
    lsl x13,x13,#1
    sub x13,x13,#1
    add x10,x9,#96
    stlr x13,[x10]
    b .LscalarOrig
.Lexpired:
    mov x10,#2
    b .LbadPose
.Lreject:
    mov x10,#1
.LbadPose:
    str x10,[x9,#184]
    str xzr,[x9,#88]
.LscalarOrig:
    ldr x16,[x9]
    br x16
.size nbStartValue,.-nbStartValue
// A live preview is already scaled and blurred by Shell. Do not snap
// the same scene back to its starting values at finger-up. Leave the
// subsequent animTo(Home), the actual app spring and all other calls alone.
.hidden nbScene
.macro liveSetter name,offset,bit
.p2align 4
.global \name
.hidden \name
.type \name,%function
\name:
    hint #34
    adrp x9,nbScene
    add x9,x9,:lo12:nbScene
    add x9,x9,#\offset
    ldr x10,[x9,#8]
    cmp x10,x30
    b.ne .LscenePass\@
    adrp x10,nbPose
    add x10,x10,:lo12:nbPose
    add x11,x10,#72
    ldar x12,[x11]
    cbz x12,.LscenePass\@
    ldr x13,[x10,#248]
    tbz x13,#3,.LscenePass\@
    tbnz x13,#\bit,.LscenePass\@
    ldr x14,[x10,#200]
    cbz x14,.LscenePass\@
    isb
    mrs x14,cntvct_el0
    cmp x14,x12
    b.hi .LscenePass\@
    adrp x14,nbIconState
    add x14,x14,:lo12:nbIconState
    ldar x14,[x14]
    ldr x16,[x10,#80]
    cmp x14,x16
    b.ne .LscenePass\@
    ldar x14,[x11]
    cmp x12,x14
    b.ne .LscenePass\@
    orr x13,x13,#(1<<\bit)
    add x11,x10,#248
    stlr x13,[x11]
    mov x0,x22
    ret
.LscenePass\@:
    ldr x16,[x9]
    br x16
.size \name,.-\name
.endm
liveSetter nbShortcut,0,0
liveSetter nbBlur,16,1
liveSetter nbWallpaper,32,2
.section .note.GNU-stack,"",%progbits
