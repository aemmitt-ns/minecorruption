; notes.s -- a notepad that keeps its text on a disk instead of in memory.
; Write a note at one computer, carry the disk to another, and read it there.

        .equ  BUF, 0x2000
        .equ  MAX, 0x40             ; the longest note

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #banner, r15
        call  #puts
again:  bit.b #1, &DISK_STATUS
        jnz   show
        mov   #nodisk, r15          ; no disk: ask for one, and wait for Enter
        call  #puts
        mov   #BUF, r15
        mov   #MAX, r14
        call  #read
        jmp   again

show:   mov   #0, &DISK_POS         ; read the note from the start of the disk
        mov   #BUF, &DISK_BUF
        mov   #MAX, &DISK_LEN
        mov.b #1, &DISK_CTL
        mov   &DISK_CNT, r13
        mov.b #0, BUF(r13)          ; the drive stores only what it read: mark the end
        mov   #ondisk, r15
        call  #puts
        mov   #BUF, r15
        call  #puts

        mov   #ask, r15
        call  #puts
        mov   #BUF, r15
        mov   #MAX, r14
        call  #read
        tst   r15
        jz    again                 ; just Enter: leave the disk as it is
        mov.b #0, BUF(r15)
        inc   r15                   ; save the note and the 0 that ends it
        mov   #0, &DISK_POS
        mov   #BUF, &DISK_BUF
        mov   r15, &DISK_LEN
        mov.b #2, &DISK_CTL
        tst   &DISK_CNT
        jz    locked
        mov   #saved, r15
        call  #puts
        jmp   again
locked: mov   #cant, r15
        call  #puts
        jmp   again

; print the text r15 points at
puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

; wait for a line: r15 = where to put it, r14 = most characters. Afterwards r15 = how many arrived.
read:   mov   r15, &CON_BUF
        mov   r14, &CON_LEN
        mov.b #1, &CON_CTL
        mov   &CON_CNT, r15
        ret

banner: .asciz "NOTEPAD\n"
nodisk: .asciz "No disk in the drive. Put one in and press Enter.\n"
ondisk: .asciz "On the disk: "
ask:    .asciz "\nNew note (or just Enter): "
saved:  .asciz "Saved.\n"
cant:   .asciz "This disk is write-protected.\n"

        .org  0xfffe
        .word start
