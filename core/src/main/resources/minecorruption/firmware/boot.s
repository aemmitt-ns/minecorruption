; boot.s -- the loader. It is not a lock: it runs whatever program is on the disk
; in the drive. A program disk starts with a short header:
;
;     'M' 'C'    marks a program disk
;     address    where the program goes in memory
;     length     how many bytes it is
;     entry      where to start running it
;
; followed by the program's bytes. The loader copies them into memory and jumps
; to the entry. It lives up at 0xf000, out of the way of where programs normally go.

        .equ  HDR, 0xeff0           ; the header is read to here

        .org  0xf000
start:  mov   #0x4400, sp
        mov   #insert, r15
        call  #puts
wait:   bit.b #1, &DISK_STATUS      ; wait until there is a disk in the drive
        jz    wait

        mov   #HDR, r12             ; read the 8-byte header from the start of the disk
        mov   #0, &DISK_POS
        mov   r12, &DISK_BUF
        mov   #8, &DISK_LEN
        mov.b #1, &DISK_CTL
        cmp   #0x434d, 0(r12)       ; "MC"?
        jnz   bad

        mov   2(r12), &DISK_BUF     ; read the program to where it belongs
        mov   4(r12), &DISK_LEN
        mov.b #1, &DISK_CTL
        cmp   4(r12), &DISK_CNT     ; did all of it arrive?
        jnz   bad
        mov   #running, r15
        call  #puts
        mov   6(r12), pc            ; and run it

bad:    mov   #notprog, r15
        call  #puts
out:    bit.b #1, &DISK_STATUS      ; wait for that disk to be taken out
        jnz   out
        jmp   start

puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

insert:  .asciz "LOADER\nPut a program disk in the drive.\n"
running: .asciz "Running the disk.\n\n"
notprog: .asciz "That is not a program disk. Take it out.\n"

        .org  0xfffe
        .word start
