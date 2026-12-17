; Startup code: set up the stack, run main, and switch the CPU off when it returns.
; Memory starts zeroed and initialised data is loaded straight into place, so
; there is nothing to copy or clear.
        .section .start, "ax", @progbits
        .global _start
_start: mov     #__stack, r1
        call    #main
        bis     #0x10, r2           ; CPUOFF
        nop
