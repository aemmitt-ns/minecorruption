; station_link.s -- relay station, computer 2 of 3.
; It does nothing until the signal arriving at its left side has exactly the
; right strength. Then it asks a challenge, and a correct response switches on
; the signal out of its right side.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts
wait:   mov.b &RS_IN_LEFT, r10
        mov   #level, r15
        call  #puts
        mov.b digits(r10), &CON_TX
        mov.b #10, &CON_TX
        cmp.b #3, r10               ; the one strength it will lock on to
        jz    locked
        mov   #nolock, r15
        call  #puts
        mov   #BUF, r15
        mov   #1, r14
        call  #gets
        jmp   wait

locked: mov   #gotit, r15
        call  #puts
again:  mov   &RNG, r10             ; a fresh challenge every time
        mov   #ask, r15
        call  #puts
        mov   r10, r15
        call  #puthex
        mov.b #10, &CON_TX
        mov   #BUF, r15
        mov   #5, r14
        call  #gets
        mov   #BUF, r15
        call  #gethex               ; r15 = the number typed

        mov   r10, r14              ; the response it expects
        swpb  r14
        add   #0x1234, r14
        cmp   r14, r15
        jnz   wrong
        mov.b #15, &RS_OUT_RIGHT
        mov   #done, r15
        call  #puts
        bis   #0x10, sr
wrong:  mov   #nope, r15
        call  #puts
        jmp   again

; print r15 as four hex digits
puthex: mov   #4, r13
ph1:    mov   r15, r14
        swpb  r14
        rra   r14
        rra   r14
        rra   r14
        rra   r14
        and   #0xf, r14
        mov.b digits(r14), &CON_TX
        rla   r15
        rla   r15
        rla   r15
        rla   r15
        dec   r13
        jnz   ph1
        ret

; r15 -> hex digits (0-9, a-f). Returns their value in r15.
gethex: mov   r15, r13
        clr   r15
gh1:    mov.b @r13+, r14
        tst.b r14
        jz    gh3
        rla   r15
        rla   r15
        rla   r15
        rla   r15
        sub.b #0x30, r14
        cmp.b #10, r14
        jlo   gh2
        sub.b #0x27, r14
gh2:    and   #0xf, r14
        add   r14, r15
        jmp   gh1
gh3:    ret

puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

gets:   mov   r15, &CON_BUF
        mov   r14, &CON_LEN
        mov.b #1, &CON_CTL
        mov   &CON_CNT, r13         ; the machine stores just what was typed,
        cmp   r13, r14              ; so mark the end with a 0, unless the
        jz    gdone                 ; buffer was filled right up
        add   r15, r13
        mov.b #0, 0(r13)
gdone:  ret

digits: .ascii "0123456789abcdef"
banner: .asciz "RELAY STATION - LINK RECEIVER\n"
level:  .asciz "Signal level: "
nolock: .asciz "No lock. Set the relay at the gate, then press Enter here.\n"
gotit:  .asciz "Signal locked.\n"
ask:    .asciz "Challenge: "
nope:   .asciz "Wrong response.\n"
done:   .asciz "Link established.\n"

        .org  0xfffe
        .word start
