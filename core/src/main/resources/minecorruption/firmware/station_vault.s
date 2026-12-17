; station_vault.s -- relay station, computer 3 of 3.
; No password is stored here: the security module holds it and checks the
; attempt. The debugger cannot find it. It is written down somewhere in the station.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        clr   r4
prot:   mov.b r4, &MPU_PAGE         ; every page: data only
        mov.b #1, &MPU_PERM
        inc   r4
        cmp   #0x100, r4
        jnz   prot
        mov.b #0x44, &MPU_PAGE      ; except the pages this program is in: code only
        mov.b #2, &MPU_PERM
        mov.b #0x45, &MPU_PAGE
        mov.b #2, &MPU_PERM
        mov.b #3, &MPU_CTL          ; enforce, and lock the settings

        mov   #banner, r15
        call  #puts
again:  mov   #ask, r15
        call  #puts
        mov   #BUF, r15
        mov   #0x20, r14
        call  #gets
        mov   #BUF, &HSM_BUF
        mov.b #3, &HSM_FACE         ; the right side
        mov.b #2, &HSM_CTL          ; check, and switch that side on if right
        tst.b &HSM_STATUS
        jz    no
        mov.b #15, &RS_OUT_BACK     ; and the back as well
        mov   #yes, r15
        call  #puts
        bis   #0x10, sr
no:     mov   #nope, r15
        call  #puts
        jmp   again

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

banner: .asciz "RELAY STATION - VAULT\n"
ask:    .asciz "Password?\n"
nope:   .asciz "Access denied.\n"
yes:    .asciz "Access granted.\n"

        .org  0xfffe
        .word start
