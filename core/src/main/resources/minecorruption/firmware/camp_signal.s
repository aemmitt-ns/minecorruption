; camp_signal.s -- campaign lock 7. A row of levers feeds a line of redstone
; dust that ends at the computer's left side. Only one strength will do.

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts
loop:   cmp.b #10, &RS_IN_LEFT      ; the one strength it accepts
        jnz   shut
        mov.b #15, &RS_OUT_RIGHT
        jmp   loop
shut:   mov.b #0, &RS_OUT_RIGHT
        jmp   loop

; print the text r15 points at
puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

banner: .asciz "LOCK 7: SIGNAL\nFeed me the right strength.\n"

        .org  0xfffe
        .word start
