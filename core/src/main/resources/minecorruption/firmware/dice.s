; dice.s -- challenge and response. The lock shows a random number and wants
; the matching answer, as four hex digits. The rule is in the code.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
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

        mov   r10, r14              ; the answer the lock expects
        xor   #0x5a5a, r14
        add   #0x0111, r14
        cmp   r14, r15
        jnz   no
        mov   #yes, r15
        call  #puts
        mov.b #10, &CON_TX
        mov.b #15, &RS_OUT_BACK
        bis   #0x10, sr
no:     mov   #nope, r15
        call  #puts
        mov.b #10, &CON_TX
        jmp   again

; print r15 as four hex digits
puthex: mov   #4, r13
ph1:    mov   r15, r14
        swpb  r14
        rra   r14
        rra   r14
        rra   r14
        rra   r14
        and   #0xf, r14             ; the top digit
        mov.b digits(r14), &CON_TX
        rla   r15
        rla   r15
        rla   r15
        rla   r15                   ; move the next digit to the top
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
        sub.b #0x30, r14            ; '0'
        cmp.b #10, r14
        jlo   gh2
        sub.b #0x27, r14            ; 'a' becomes 10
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
ask:    .asciz "Challenge: "
nope:   .asciz "Wrong answer."
yes:    .asciz "Correct. Signal on."

        .org  0xfffe
        .word start
