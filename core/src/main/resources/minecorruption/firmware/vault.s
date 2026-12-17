; vault.s -- a lock built properly. The password is not in this program at all:
; the security module holds it, checks the attempt, and switches the redstone signal on itself.
; Memory protection is switched on first, so code cannot be changed and data
; cannot be run. The only way in is the real password, hidden somewhere in the world.

        .equ  BUF, 0x2000

        .org  0x4400
start:  mov   #0x4400, sp
        clr   r4
prot:   mov.b r4, &MPU_PAGE         ; every page: data only (writable, not executable)
        mov.b #1, &MPU_PERM
        inc   r4
        cmp   #0x100, r4
        jnz   prot
        mov.b #0x44, &MPU_PAGE      ; except the two pages this program lives in:
        mov.b #2, &MPU_PERM         ; executable, not writable
        mov.b #0x45, &MPU_PAGE
        mov.b #2, &MPU_PERM
        mov.b #3, &MPU_CTL          ; enforce, and lock the settings

again:  mov   #ask, r15
        call  #puts
        mov   #BUF, r15
        mov   #0x20, r14
        call  #gets
        mov   #BUF, &HSM_BUF
        mov.b #1, &HSM_FACE         ; the back face
        mov.b #2, &HSM_CTL          ; check, and open if right
        tst.b &HSM_STATUS
        jz    no
        mov   #yes, r15
        call  #puts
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

ask:    .asciz "Vault. Enter the password."
nope:   .asciz "Access denied."
yes:    .asciz "Access granted."

        .org  0xfffe
        .word start
