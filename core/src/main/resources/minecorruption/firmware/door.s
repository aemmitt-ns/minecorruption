; door.s -- demo lock.
; Enter the password and the lock drives full redstone power out of its back face.

        .equ  DOOR, RS_OUT_BACK

        .org  0x4400
start:  mov   #0x4400, sp
again:  call  #main
        jmp   again                 ; wrong password: ask again

main:   sub   #0x10, sp             ; 16 bytes for the password
        mov   #prompt, r15
        call  #puts
        mov   sp, r15
        mov   #0x30, r14            ; ...but up to 48 are accepted
        call  #gets
        mov   sp, r15
        call  #check
        tst   r15
        jz    denied
        call  #unlock
        jmp   done
denied: mov   #wrong, r15
        call  #puts
done:   add   #0x10, sp
        ret

unlock: mov   #granted, r15
        call  #puts
        mov.b #15, &DOOR
        bis   #0x10, sr             ; CPUOFF: stay open until the machine is rebooted

; r15 -> candidate string. Returns r15 = 1 if it is the password, else 0.
check:  mov   #secret, r14
next:   mov.b @r15+, r13
        cmp.b @r14+, r13
        jnz   bad
        tst.b r13
        jnz   next
        mov   #1, r15
        ret
bad:    clr   r15
        ret

; r15 -> zero-terminated string to print, followed by a newline
puts:   mov.b @r15+, r14
        tst.b r14
        jz    eol
        mov.b r14, &CON_TX
        jmp   puts
eol:    mov.b #10, &CON_TX
        ret

; r15 -> buffer, r14 = maximum length. Blocks until the player types a line.
gets:   mov   r15, &CON_BUF
        mov   r14, &CON_LEN
        mov.b #1, &CON_CTL
        mov   &CON_CNT, r13         ; the machine stores just what was typed,
        cmp   r13, r14              ; so mark the end with a 0, unless the
        jz    gdone                 ; buffer was filled right up
        add   r15, r13
        mov.b #0, 0(r13)
gdone:  ret

prompt:  .asciz "Enter the password to continue."
wrong:   .asciz "Invalid password; try again."
granted: .asciz "Access granted."
secret:  .asciz "hunter2"

        .org  0xfffe
        .word start
