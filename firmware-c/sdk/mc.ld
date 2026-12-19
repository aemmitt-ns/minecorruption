/* Memory layout for C firmware: data from 0x2000, the stack growing down from
   0x4400, code from 0x4400 up, the heap (malloc) from 0x8000 to 0xc000, and the
   reset vector at 0xfffe. */
OUTPUT_ARCH(msp430)
ENTRY(_start)

MEMORY {
    RAM (rw) : ORIGIN = 0x2000, LENGTH = 0x2000
    ROM (rx) : ORIGIN = 0x4400, LENGTH = 0xBB00
    VEC (r)  : ORIGIN = 0xFFFE, LENGTH = 2
}

SECTIONS {
    /* Order matters to whoever reads the disassembly: startup, then main, then the rest of
       the level's own code and its text, and only then the library and compiler helpers. */
    .text : {
        KEEP(*(.start))
        *(.text.main)
        *(EXCLUDE_FILE(*_mclib.o *libgcc.a: *libmul_none.a:) .text EXCLUDE_FILE(*_mclib.o *libgcc.a: *libmul_none.a:) .text.*)
        *(EXCLUDE_FILE(*_mclib.o *libgcc.a: *libmul_none.a:) .rodata EXCLUDE_FILE(*_mclib.o *libgcc.a: *libmul_none.a:) .rodata.*)
        . = ALIGN(2);
        __library = .;
        *(.text .text.* .lowtext .lowtext.* .lower.text .lower.text.* .either.text .either.text.* .upper.text .upper.text.*)
        *(.rodata .rodata.* .lower.rodata .lower.rodata.* .either.rodata .either.rodata.* .upper.rodata .upper.rodata.*)
        . = ALIGN(2);
    } > ROM
    ASSERT(. <= 0x8000, "the program is too big: its code runs into the heap at 0x8000")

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

    /* debugging information, kept in the .elf for the author's listing; none of it reaches the machine */
    .debug_aranges  0 : { *(.debug_aranges) }
    .debug_info     0 : { *(.debug_info .gnu.linkonce.wi.*) }
    .debug_abbrev   0 : { *(.debug_abbrev) }
    .debug_line     0 : { *(.debug_line .debug_line.* .debug_line_end) }
    .debug_frame    0 : { *(.debug_frame) }
    .debug_str      0 : { *(.debug_str) }
    .debug_loc      0 : { *(.debug_loc) }
    .debug_ranges   0 : { *(.debug_ranges) }

    /DISCARD/ : { *(.comment) *(.MSP430.attributes) }
}
