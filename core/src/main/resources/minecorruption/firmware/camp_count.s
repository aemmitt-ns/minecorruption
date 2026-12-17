; camp_count.s -- campaign lock 4. No typing: there is a button beside the
; computer, wired to its left side. Press it the right number of times, then wait.

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts
reset:  clr   r10                   ; presses so far
        clr   r11                   ; 1 while the button is held down
        clr   r12                   ; how long since the last press
loop:   tst.b &RS_IN_LEFT
        jz    up
        tst   r11
        jnz   loop                  ; still the same press
        mov   #1, r11               ; a new press
        inc   r10
        clr   r12
        mov.b #'*', &CON_TX
        jmp   loop
up:     clr   r11
        tst   r10
        jz    loop                  ; nothing pressed yet: keep waiting
        inc   r12
        cmp   #12000, r12           ; about three seconds with no press
        jlo   loop
        mov.b #10, &CON_TX
        cmp   #5, r10
        jnz   wrong
        mov.b #15, &RS_OUT_RIGHT
        mov   #yes, r15
        call  #puts
        bis   #0x10, sr
wrong:  mov   #nope, r15
        call  #puts
        jmp   reset

; print the text r15 points at
puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

banner: .asciz "LOCK 4: COUNT\nPress the button. Then wait.\n"
nope:   .asciz "Wrong count. Start again.\n"
yes:    .asciz "Correct.\n"

        .org  0xfffe
        .word start
