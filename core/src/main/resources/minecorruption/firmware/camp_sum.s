; camp_sum.s -- campaign lock 3. No password is stored at all: any five
; characters whose values add up to the right total will do.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts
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

judge:  cmp   #5, r11
        jnz   no
        cmp   #0x220, r12
        jnz   no
        mov.b #15, &RS_OUT_RIGHT
        mov   #yes, r15
        call  #puts
        bis   #0x10, sr
no:     mov   #nope, r15
        call  #puts
        jmp   again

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

banner: .asciz "LOCK 3: SUM\n"
ask:    .asciz "Enter the five-character code.\n"
nope:   .asciz "That does not add up.\n"
yes:    .asciz "Correct.\n"

        .org  0xfffe
        .word start
