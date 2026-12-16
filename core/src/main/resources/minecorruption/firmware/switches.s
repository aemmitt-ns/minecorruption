; switches.s -- no typing. The signal out of the back face follows three redstone inputs.
; Read the code to work out which switches must be on and which off.

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #hello, r15
        call  #puts
loop:   tst.b &RS_IN_LEFT
        jz    shut                  ; left must be on
        tst.b &RS_IN_RIGHT
        jnz   shut                  ; right must be off
        tst.b &RS_IN_TOP
        jz    shut                  ; top must be on
        mov.b #15, &RS_OUT_BACK
        jmp   loop
shut:   mov.b #0, &RS_OUT_BACK
        jmp   loop

puts:   mov.b @r15+, r14
        tst.b r14
        jz    eol
        mov.b r14, &CON_TX
        jmp   puts
eol:    mov.b #10, &CON_TX
        ret

hello:  .asciz "Three switches. Set them correctly."

        .org  0xfffe
        .word start
