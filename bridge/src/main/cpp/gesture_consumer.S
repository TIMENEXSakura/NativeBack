// Enter only the launcher's local gesture consumer. The physical receiver
// has already finished its own event. No new dispatcher sequence or receiver
// is manufactured. See StockConsumer::verify for the exact frame contract.
.text
.p2align 4
.global nbConsumeGesture
.hidden nbConsumeGesture
.type nbConsumeGesture,%function
nbConsumeGesture:
    hint #34
    sub sp,sp,#0x160
    str d10,[sp,#0xe0]
    stp d9,d8,[sp,#0xf0]
    stp x29,x30,[sp,#0x100]
    stp x28,x27,[sp,#0x110]
    stp x26,x25,[sp,#0x120]
    stp x24,x23,[sp,#0x130]
    stp x22,x21,[sp,#0x140]
    stp x20,x19,[sp,#0x150]
    add x29,sp,#0x100
    mov x19,x0
    mov x21,x1
    mov w20,w2
    mov w24,w3
    sub x28,x29,#0x68
    // The destination overwrites x22 before any use, and x23 is dead.
    mov x22,xzr
    mov x23,xzr
    br x4
.size nbConsumeGesture,.-nbConsumeGesture
.section .note.GNU-stack,"",%progbits
