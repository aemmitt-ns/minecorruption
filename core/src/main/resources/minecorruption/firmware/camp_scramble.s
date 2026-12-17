; camp_scramble.s -- campaign lock 2. The password is kept scrambled; each letter
; is unscrambled only at the moment it is compared.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts
again:  mov   #ask, r15
        call  #puts
        mov   #BUF, r15
        mov   #0x20, r14
        call  #gets
        mov   #BUF, r15
        call  #check
        tst   r15
        jz    no
        mov.b #15, &RS_OUT_RIGHT
        mov   #yes, r15
        call  #puts
        bis   #0x10, sr
no:     mov   #nope, r15
        call  #puts
        jmp   again

; r15 -> what was typed. Returns r15 = 1 if it is the password, else 0.
check:  mov   #secret, r14
next:   mov.b @r14+, r13
        xor.b #0x3c, r13            ; unscramble one letter
        cmp.b @r15+, r13
        jnz   bad
        tst.b r13
        jnz   next
        mov   #1, r15
        ret
bad:    clr   r15
        ret

; print the text r15 points at
puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

; wait for a line: r15 = where to put it, r14 = most characters
gets:   mov   r15, &CON_BUF
        mov   r14, &CON_LEN
        mov.b #1, &CON_CTL
        mov   &CON_CNT, r13         ; the machine stores just what was typed,
        cmp   r13, r14              ; so mark the end with a 0, unless the
        jz    gdone                 ; buffer was filled right up
        add   r15, r13
        mov.b #0, 0(r13)
gdone:  ret

banner: .asciz "LOCK 2: SCRAMBLE\n"
ask:    .asciz "Password?\n"
nope:   .asciz "Wrong.\n"
yes:    .asciz "Correct.\n"
secret: .byte 0x5b, 0x50, 0x53, 0x4b, 0x4f, 0x48, 0x53, 0x52, 0x59, 0x3c

        .org  0xfffe
        .word start
