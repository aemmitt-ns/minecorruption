; camp_sequence.s -- campaign lock 6. Two levers: one beside the computer (its
; left side) and one above it (its top). They must be moved in the right order.

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts

step0:  tst.b &RS_IN_TOP            ; start with the top lever off...
        jnz   step0
        tst.b &RS_IN_LEFT           ; ...and wait for the left one to go on
        jz    step0
step1:  tst.b &RS_IN_LEFT
        jz    step0                 ; left went off again: start over
        tst.b &RS_IN_TOP            ; wait for the top one to go on
        jz    step1
step2:  tst.b &RS_IN_TOP
        jz    step0                 ; top went off: start over
        tst.b &RS_IN_LEFT           ; wait for the left one to go off
        jnz   step2

        mov.b #15, &RS_OUT_RIGHT
        mov   #yes, r15
        call  #puts
        bis   #0x10, sr

; print the text r15 points at
puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

banner: .asciz "LOCK 6: SEQUENCE\nTwo levers. Order matters.\n"
yes:    .asciz "Correct.\n"

        .org  0xfffe
        .word start
