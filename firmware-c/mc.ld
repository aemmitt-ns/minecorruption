/* Memory layout for C firmware: data from 0x2000, the stack growing down from
   0x4400, code from 0x4400 up, and the reset vector at 0xfffe. */
OUTPUT_ARCH(msp430)
ENTRY(_start)

MEMORY {
    RAM (rw) : ORIGIN = 0x2000, LENGTH = 0x2000
    ROM (rx) : ORIGIN = 0x4400, LENGTH = 0xBB00
    VEC (r)  : ORIGIN = 0xFFFE, LENGTH = 2
}

SECTIONS {
    .text : {
        KEEP(*(.start))
        *(.text .text.* .lowtext .lowtext.* .lower.text .lower.text.* .either.text .either.text.* .upper.text .upper.text.*)
        *(.rodata .rodata.* .lower.rodata .lower.rodata.* .either.rodata .either.rodata.* .upper.rodata .upper.rodata.*)
        . = ALIGN(2);
    } > ROM

    .data : {
        *(.data .data.* .lower.data .lower.data.* .either.data .either.data.* .upper.data .upper.data.*)
        . = ALIGN(2);
    } > RAM

    .bss (NOLOAD) : {
        *(.bss .bss.* .lower.bss .lower.bss.* .either.bss .either.bss.* .upper.bss .upper.bss.*)
        *(COMMON)
    } > RAM

    .vectors : { SHORT(_start) } > VEC

    __stack = 0x4400;

    /DISCARD/ : { *(.comment) *(.MSP430.attributes) *(.debug*) }
}
