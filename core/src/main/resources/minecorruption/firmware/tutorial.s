; tutorial.s -- the training lock. It is meant to be opened by looking inside:
; the debugger's "hint" command walks through how.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #intro, r15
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
        mov   #yes, r15
        call  #puts
        mov.b #15, &RS_OUT_BACK
        bis   #0x10, sr
no:     mov   #nope, r15
        call  #puts
        jmp   again

; r15 -> what was typed. Returns r15 = 1 if it is the password, else 0.
check:  mov   #secret, r14
next:   mov.b @r15+, r13            ; one character of the guess...
        cmp.b @r14+, r13            ; ...against one character of the password
        jnz   bad
        tst.b r13
        jnz   next
        mov   #1, r15
        ret
bad:    clr   r15
        ret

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

intro:  .ascii "TRAINING LOCK\n"
        .ascii "You are not meant to guess this one.\n"
        .ascii "Hold a Debugger, right-click this computer, and type: hint\n\n"
        .byte 0
ask:    .asciz "Password?\n"
nope:   .asciz "That is not it.\n"
yes:    .asciz "Correct. Signal on.\n"
secret: .asciz "lapis-lazuli"

        .org  0xfffe
        .word start
