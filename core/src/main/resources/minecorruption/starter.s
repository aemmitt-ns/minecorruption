; My lock. Install (F5) assembles this and loads it into the computer.
; In the debugger, "help asm" explains the instructions.
;
; It asks for a word. The right one puts a signal on the back of the computer for three
; seconds, then it locks again and starts over, ready for whoever comes next.
; The helpers further down are yours to use: puts, read, gets, streq, checkpw, readpw,
; sleep, pulse and reboot.

        .equ  BUF, 0x2000           ; typed text is kept here
        .equ  MAX, 0x20             ; the most characters to accept

        .org  0x4400
start:  mov   #0x4400, sp
again:  mov   #ask, r15
        call  #puts
        mov   #BUF, r15
        mov   #MAX, r14
        call  #gets

        mov   #BUF, r15             ; is it the word stored below?
        mov   #word, r14
        call  #streq
        ; To keep the password out of the program altogether, set one on the
        ; Password page (F6) and use these two lines in place of the three above:
        ;       mov   #BUF, r15
        ;       call  #checkpw
        tst   r15
        jz    wrong

        mov   #yes, r15
        call  #puts
        mov   #FACE_BACK, r15       ; which face: FACE_FRONT, _BACK, _LEFT, _RIGHT, _TOP or _BOTTOM
        mov   #15, r14              ; how strong: 0 is off, 15 is full strength
        mov   #3, r13               ; for how many seconds
        call  #pulse                ; signal on, wait, signal off
        jmp   reboot                ; and start over with a clear screen, for the next person
                                    ; (to stop for good instead:  bis #0x10, sr)

wrong:  mov   #no, r15
        call  #puts
        jmp   again

ask:    .asciz "Password?\n"
yes:    .asciz "Correct.\n"
no:     .asciz "Wrong.\n"
word:   .asciz "open"

; ---- helpers ---------------------------------------------------------------
; They use r13, r14 and r15, and leave the other registers alone.

; puts: print the text r15 points at. The text must end with a 0 (.asciz adds one).
puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

; read: wait for a line to be typed.
;   r15 = where to put it, r14 = the most characters to accept
; Afterwards r15 = how many characters arrived. Only those are stored: nothing
; is added to mark the end, so do that yourself if you need it.
read:   mov   r15, &CON_BUF
        mov   r14, &CON_LEN
        mov.b #1, &CON_CTL
        mov   &CON_CNT, r15
        ret

; gets: like read, but also writes a 0 after the text to mark its end, which is
; what puts, streq and checkpw look for. The space at r15 must hold one more
; byte than r14. Afterwards r15 = how many characters arrived, not counting the 0.
gets:   mov   r15, r13
        call  #read
        add   r15, r13
        mov.b #0, 0(r13)
        ret

; streq: compare two texts, r15 and r14. Afterwards r15 = 1 if they are the same, else 0.
streq:  mov.b @r15+, r13
        cmp.b @r14+, r13
        jnz   sdiff
        tst.b r13
        jnz   streq
        mov   #1, r15
        ret
sdiff:  clr   r15
        ret

; checkpw: ask the security module whether the text at r15 is the password from
; the Password page. Afterwards r15 = 1 if it is, else 0. The password itself is
; never in this computer's memory. With no password set, nothing matches.
checkpw: mov  r15, &HSM_BUF
        mov.b #1, &HSM_CTL
        mov.b &HSM_STATUS, r15
        ret

; readpw: copy the password from the Password page into memory, to print it or pass
; it on: for a computer that hands over the word that opens something somewhere else.
;   r15 = where to put it, r14 = the most characters to accept
; Afterwards r15 = how many arrived (none in a debugger's copy, which has no password).
; As with read, nothing is added to mark the end.
readpw: mov   r15, &HSM_BUF
        mov   r14, &HSM_LEN
        mov.b #3, &HSM_CTL
        mov   &HSM_CNT, r15
        ret

; sleep: wait. r15 = how many ticks (20 to the second). The computer does nothing at all
; meanwhile, and carries on from here when the time is up.
sleep:  mov   r15, &TIMER_TICKS
        mov.b #1, &TIMER_CTL
        ret

; pulse: put a signal out of one face for a while, then turn it off again: a door that
; opens, lets someone through, and shuts behind them.
;   r15 = which face: FACE_FRONT, FACE_BACK, FACE_LEFT, FACE_RIGHT, FACE_TOP or FACE_BOTTOM
;         (the numbers 0 to 5, in that order)
;   r14 = how strong (1 to 15),  r13 = for how many seconds
pulse:  mov.b r14, RS_OUT(r15)      ; on
        add   r13, r13              ; seconds into ticks, 20 to the second: 4 times...
        add   r13, r13
        mov   r13, r14
        add   r13, r13              ; ...16 times...
        add   r13, r13
        add   r14, r13              ; ...and 16 + 4 is 20
        mov   r13, &TIMER_TICKS
        mov.b #1, &TIMER_CTL        ; wait
        mov.b #0, RS_OUT(r15)       ; off
        ret

; reboot: start the program over, as if the computer had just been switched on. Memory is
; wiped, every signal goes off and the screen is cleared. It does not come back, so reach
; it with jmp, not call.
reboot: mov.b #2, &TIMER_CTL

        .org  0xfffe
        .word start
