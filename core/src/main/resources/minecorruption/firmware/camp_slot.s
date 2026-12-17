; camp_slot.s -- a placeholder for a level of your own. It does nothing.
; Replace it with:  /minecorruption flash <pos> <your level>   or the Programmer.
; To open the door beside the computer, your level should switch on its RIGHT side.

        .org  0x4400
start:  mov   #0x4400, sp
        mov   #text, r15
        call  #puts
        bis   #0x10, sr

; print the text r15 points at
puts:   mov.b @r15+, r14
        tst.b r14
        jz    pdone
        mov.b r14, &CON_TX
        jmp   puts
pdone:  ret

text:   .ascii "EMPTY SLOT\n"
        .ascii "No level has been installed here yet.\n"
        .asciz "A level opens the door beside it by switching on its right side.\n"

        .org  0xfffe
        .word start
