; station_guard.s -- relay station, computer 4.
; It checks a badge number against a list, but the list has been wiped, so no
; badge is ever right. It makes room for 8 characters and accepts 16.

        .org  0x4400
start:  mov   #0x43f0, sp
        sub   #10, sp               ; 8 bytes for the badge, then a 2-byte authorisation word
        mov   #banner, r15
        call  #puts
again:  clr   8(sp)                 ; not authorised
        mov   #ask, r15
        call  #puts
        mov   sp, r15
        mov   #0x10, r14            ; ...but up to 16 characters are accepted
        call  #gets
        mov   sp, r15
        call  #lookup
        tst   r15
        jz    judge
        mov   #0x4b4f, 8(sp)        ; badge found: mark as authorised
judge:  cmp   #0x4b4f, 8(sp)
        jz    open
        tst   8(sp)
        jz    denied
        mov   #damage, r15
        call  #puts
        jmp   again
denied: mov   #nope, r15
        call  #puts
        jmp   again

open:   mov.b #15, &RS_OUT_RIGHT
        mov   #yes, r15
        call  #puts
        bis   #0x10, sr

; r15 -> badge number. Returns r15 = 1 if it is on the list. The list is empty.
lookup: clr   r15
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

banner: .asciz "RELAY STATION - GUARD\nBadge list: 0 entries.\n"
ask:    .asciz "Badge number?\n"
nope:   .asciz "Badge not recognised.\n"
damage: .asciz "Authorisation word damaged. Try again.\n"
yes:    .asciz "Authorised.\n"

        .org  0xfffe
        .word start
