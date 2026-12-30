// Flutter app gesture decisions. x15 is Dart SP, x22 null and x27 the
// current isolate's object pool. No Dart heap reference is saved. Only the
// verified gesture handler gets a choice. Both animations are stock.
.text
.hidden nbChoice
.macro choiceBegin name
.p2align 4
.global \name
.hidden \name
.type \name,%function
\name:
    hint #34
    adrp x9,nbChoice
    add x9,x9,:lo12:nbChoice
    add x10,x9,#32
    ldar w11,[x10]
    cbz w11,.Lpass\name
    ldr x12,[x9,#24]
    isb
    mrs x13,cntvct_el0
    cmp x13,x12
    b.hi .Lpass\name
.endm
.macro choicePass name, offset
.Lpass\name:
    ldr x16,[x9,#\offset]
    br x16
.size \name,.-\name
.endm
.hidden nbOverview
// One short-lived permission from the current physical swipe-up channel.
// No calls into C from Dart. x22 + 0x30 is the same false as in both getters.
.macro yieldHold offset, pass
    adrp x12,nbOverview
    add x12,x12,:lo12:nbOverview
    add x13,x12,#8
    ldar x14,[x13]
    cbz x14,\pass
    isb
    mrs x13,cntvct_el0
    cmp x13,x14
    b.hi \pass
    ldr w13,[x12,#\offset]
    add w13,w13,#1
    str w13,[x12,#\offset]
    add x0,x22,#0x30
    ret
.endm
// A side return can already have switched from App to Home before
// the last drag samples arrive. Cover that second predicate only while
// the verified side owner is active. A physical bottom DOWN clears it.
choiceBegin nbOverviewHomeHold
    adrp x12,nbOverview
    add x12,x12,:lo12:nbOverview
    ldr w13,[x12,#24]
    add w13,w13,#1
    str w13,[x12,#24]
    add x0,x22,#0x30
    ret
.LpassnbOverviewHomeHold:
    yieldHold 20,.LstockHomeHold
.LstockHomeHold:
    ldr x16,[x12]
    br x16
.size nbOverviewHomeHold,.-nbOverviewHomeHold
choiceBegin nbSideNoHold
    ldr w12,[x9,#36]
    add w12,w12,#1
    str w12,[x9,#36]
    add x0,x22,#0x30
    ret
.LpassnbSideNoHold:
    yieldHold 16,.LstockAppHold
.LstockAppHold:
    ldr x16,[x9,#8]
    br x16
.size nbSideNoHold,.-nbSideNoHold
choiceBegin nbSideTarget
    cmp w11,#2
    b.lo .LpassnbSideTarget
    ldr x12,[x9,#16]
    cmp x12,x30
    b.ne .LpassnbSideTarget
    // The same constants returned by forceGestureUpType and the straight
    // downward gesture. Validate the actual switch index before selecting.
    add x12,x27,#0x5c,lsl #12
    cmp w11,#2
    b.ne .LcancelTarget
    ldr x12,[x12,#0x450]
    tbz x12,#0,.LmissTarget
    ldur x13,[x12,#7]
    cmp x13,#1
    b.ne .LmissTarget
    ldr w13,[x9,#40]
    add w13,w13,#1
    str w13,[x9,#40]
    b .Lselected
.LcancelTarget:
    ldr x12,[x12,#0x468]
    tbz x12,#0,.LmissTarget
    ldur x13,[x12,#7]
    cbnz x13,.LmissTarget
    ldr w13,[x9,#44]
    add w13,w13,#1
    str w13,[x9,#44]
.Lselected:
    stlr wzr,[x10]
    mov x0,x12
    ret
.LmissTarget:
    ldr w12,[x9,#48]
    add w12,w12,#1
    str w12,[x9,#48]
    stlr wzr,[x10]
choicePass nbSideTarget,0
.section .note.GNU-stack,"",%progbits
