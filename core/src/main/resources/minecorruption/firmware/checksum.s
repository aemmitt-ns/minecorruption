; checksum.s -- there is no stored password. Any four characters whose
; values add up to the right total will do. Work out the total, then find some.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
again:  mov   #ask, r15
        call  #puts
        mov   #BUF, r15
        mov   #9, r14
        call  #gets

        mov   #BUF, r13
        clr   r12                   ; running total
        clr   r11                   ; how many characters
count:  mov.b @r13+, r14
        tst.b r14
        jz    judge
        add   r14, r12
        inc   r11
        jmp   count

judge:  cmp   #4, r11
        jnz   no
        cmp   #0x19b, r12
        jnz   no
        mov   #yes, r15
        call  #puts
        mov.b #15, &RS_OUT_BACK
        bis   #0x10, sr
no:     mov   #nope, r15
        call  #puts
        jmp   again

puts:   mov.b @r15+, r14
        tst.b r14
        jz    eol
        mov.b r14, &CON_TX
        jmp   puts
eol:    mov.b #10, &CON_TX
        ret

gets:   mov   r15, &CON_BUF
        mov   r14, &CON_LEN
        mov.b #1, &CON_CTL
        mov   &CON_CNT, r13         ; the machine stores just what was typed,
        cmp   r13, r14              ; so mark the end with a 0, unless the
        jz    gdone                 ; buffer was filled right up
        add   r15, r13
        mov.b #0, 0(r13)
gdone:  ret

ask:    .asciz "Enter the four-character code."
nope:   .asciz "That does not add up."
yes:    .asciz "Correct. Signal on."

        .org  0xfffe
        .word start
