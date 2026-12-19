; turnstile.s -- a lock for a place many people pass through. The right word puts a
; signal out of the back for three seconds, long enough to walk through a door; then
; it shuts again and the computer starts over with a clear screen for whoever is next.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #ask, r15
        call  #puts
        mov   #BUF, &CON_BUF            ; wait for a line, and mark where it ends
        mov   #0x20, &CON_LEN
        mov.b #1, &CON_CTL
        mov   &CON_CNT, r13
        mov.b #0, BUF(r13)

        mov   #BUF, r15                 ; compare it with the word
        mov   #word, r14
same:   mov.b @r15+, r13
        cmp.b @r14+, r13
        jnz   wrong
        tst.b r13
        jnz   same

        mov   #yes, r15
        call  #puts
        mov.b #15, &RS_OUT_BACK         ; open
        mov   #60, &TIMER_TICKS         ; three seconds: twenty ticks to the second
        mov.b #1, &TIMER_CTL            ; sleep. Nothing runs until the time is up.
        mov.b #0, &RS_OUT_BACK          ; shut
        mov.b #2, &TIMER_CTL            ; and reboot: screen cleared, back to the top

wrong:  mov   #no, r15
        call  #puts
        mov   #20, &TIMER_TICKS         ; let them read it for a second,
        mov.b #1, &TIMER_CTL
        mov.b #2, &TIMER_CTL            ; then start over too

puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

ask:    .asciz "TURNSTILE\nWord?\n"
yes:    .asciz "Go through.\n"
no:     .asciz "No.\n"
word:   .asciz "open"

        .org  0xfffe
        .word start
