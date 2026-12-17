; station_gate.s -- relay station, computer 1 of 3.
; The right password switches on the signal out of its right side. After that it
; is a relay: it sends a signal of whatever strength you choose out of its left
; side, down the cable to the next computer.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts
ask:    mov   #askpw, r15
        call  #puts
        mov   #BUF, r15
        mov   #0x20, r14
        call  #gets
        mov   #BUF, r15
        call  #check
        tst   r15
        jnz   open
        mov   #denied, r15
        call  #puts
        jmp   ask

open:   mov.b #15, &RS_OUT_RIGHT
        mov   #granted, r15
        call  #puts
relay:  mov   #askrl, r15
        call  #puts
        mov   #BUF, r15
        mov   #2, r14
        call  #gets
        mov.b &BUF, r15
        call  #hexval
        cmp   #16, r15
        jz    oops
        mov.b r15, &RS_OUT_LEFT     ; signal strength 0-15
        mov   #isset, r15
        call  #puts
        jmp   relay
oops:   mov   #usage, r15
        call  #puts
        jmp   relay

; r15 -> what was typed. Returns r15 = 1 if it is the password, else 0.
; The password is kept scrambled; each letter is unscrambled just before it is compared.
check:  mov   #secret, r14
c1:     mov.b @r14+, r13
        xor.b #0x2a, r13
        cmp.b @r15+, r13
        jnz   cbad
        tst.b r13
        jnz   c1
        mov   #1, r15
        ret
cbad:   clr   r15
        ret

; r15 = a character. Returns its value as a hex digit (0-15), or 16 if it is not one.
hexval: sub.b #0x30, r15            ; '0'
        cmp.b #10, r15
        jlo   hok
        sub.b #0x31, r15            ; 'a' is now 0
        cmp.b #6, r15
        jhs   hbad
        add.b #10, r15
hok:    ret
hbad:   mov   #16, r15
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

banner:  .asciz "RELAY STATION - GATE\n"
askpw:   .asciz "Password?\n"
denied:  .asciz "Access denied.\n"
granted: .asciz "Access granted. Relay online.\n"
askrl:   .asciz "Relay power, one digit 0-f?\n"
isset:   .asciz "Relay set.\n"
usage:   .asciz "One digit: 0 to 9, or a to f.\n"
secret:  .byte 0x47, 0x43, 0x44, 0x4f, 0x49, 0x4b, 0x58, 0x5e, 0x2a

        .org  0xfffe
        .word start
