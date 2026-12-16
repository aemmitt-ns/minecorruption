package minecorruption.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Instruction encodings, CPU semantics and the disassembler. */
class Msp430Test {
    static final Architecture ARCH = Architectures.get("msp430");
    static final int C = 1, Z = 2, N = 4, V = 0x100, FLAGS = C | Z | N | V;

    /** Assembles a body at 0x4400 (stack at 0x4000), runs it until it halts. */
    static Machine run(String body) {
        Machine m = new Machine(ARCH, ARCH.assemble(
                ".org 0x4400\nstart: mov #0x4000, sp\n" + body + "\n bis #0x10, sr\n.org 0xfffe\n.word start\n"));
        assertEquals(Machine.Stop.HALTED, m.run(100_000), () -> "fault: " + m.faultMessage());
        return m;
    }

    static int reg(Machine m, String name) {
        return m.cpu().register(m.cpu().registerNames().indexOf(name));
    }

    static int flags(Machine m) {
        return reg(m, "sr") & FLAGS;
    }

    static int word(Machine m, int a) {
        return m.bus().read8(a) | m.bus().read8(a + 1) << 8;
    }

    static String bytes(String line) {
        Firmware fw = ARCH.assemble(".org 0x4400\n" + line + "\n");
        return HexFormat.of().formatHex(fw.segments().get(0).data());
    }

    // Reference encodings as real MSP430 toolchains produce them (bytes in memory order).
    @Test void encodingsMatchRealToolchains() {
        assertEquals("31400044", bytes("mov #0x4400, sp"));
        assertEquals("b0125845", bytes("call #0x4558"));
        assertEquals("3041", bytes("ret"));
        assertEquals("0f43", bytes("clr r15"));
        assertEquals("0f93", bytes("tst r15"));
        assertEquals("0b12", bytes("push r11"));
        assertEquals("3b41", bytes("pop r11"));
        assertEquals("31501000", bytes("add #0x10, sp"));
        assertEquals("6e4f", bytes("mov.b @r15, r14"));
        assertEquals("32d01000", bytes("bis #0x10, sr"));
        assertEquals("8f11", bytes("sxt r15"));
        assertEquals("8f10", bytes("swpb r15"));
        assertEquals("7f92", bytes("cmp.b #8, r15"));
        assertEquals("1f53", bytes("inc r15"));
        assertEquals("0343", bytes("nop"));
        assertEquals("ff3f", bytes("l: jmp l"));
        assertEquals("824f5c01", bytes("mov r15, &0x015c"));
        assertEquals("1e410200", bytes("mov 0x2(sp), r14"));
        assertEquals("3f40feff", bytes("mov #-2, r15"));
        assertEquals("3f43", bytes("mov #-1, r15"));
    }

    @Test void addSetsOverflowAndCarry() {
        Machine m = run("mov #0x7fff, r4\n add #1, r4");
        assertEquals(0x8000, reg(m, "r4"));
        assertEquals(N | V, flags(m));

        m = run("mov #0xffff, r4\n add #1, r4");
        assertEquals(0, reg(m, "r4"));
        assertEquals(C | Z, flags(m));
    }

    @Test void subUsesCarryAsNotBorrow() {
        Machine m = run("mov #5, r4\n sub #3, r4");
        assertEquals(2, reg(m, "r4"));
        assertEquals(C, flags(m));

        m = run("mov #3, r4\n sub #5, r4");
        assertEquals(0xfffe, reg(m, "r4"));
        assertEquals(N, flags(m));
    }

    @Test void conditionalJumps() {
        Machine m = run("""
                 mov #-2, r4
                 cmp #1, r4          ; -2 < 1 signed
                 jl a
                 mov #0xbad, r10
                a: mov #0x8000, r4
                 cmp #1, r4          ; -32768 < 1, and the subtraction overflows
                 jl b
                 mov #0xbad, r11
                b: mov #1, r4
                 cmp #-2, r4         ; 1 >= -2 signed
                 jge c
                 mov #0xbad, r12
                c: mov #0xfffe, r4
                 cmp #1, r4          ; 0xfffe >= 1 unsigned
                 jhs d
                 mov #0xbad, r13
                d: mov #1, r4
                 cmp #2, r4          ; 1 < 2 unsigned
                 jlo e
                 mov #0xbad, r14
                e: cmp #1, r4
                 jeq f
                 mov #0xbad, r15
                f: tst r4
                 jn g                ; not negative: falls through
                 mov #0x600d, r9
                g:
                """);
        for (String r : List.of("r10", "r11", "r12", "r13", "r14", "r15")) assertEquals(0, reg(m, r), r);
        assertEquals(0x600d, reg(m, "r9"));
    }

    @Test void byteOperationsClearTheHighByteOfARegister() {
        Machine m = run("mov #0x1234, r4\n mov.b r4, r5\n add.b #0xf0, r4");
        assertEquals(0x34, reg(m, "r5"));
        assertEquals(0x24, reg(m, "r4"));
        assertEquals(C, flags(m));
    }

    @Test void addressingModes() {
        Machine m = run("""
                 mov #0x2000, r4
                 mov #0x1122, 0(r4)
                 mov #0x3344, 2(r4)
                 mov @r4+, r5        ; word: r4 += 2
                 mov.b @r4+, r6      ; byte: r4 += 1
                 mov.b @r4, r7
                 mov.b -3(r4), r9
                 mov &0x2000, r8
                 mov r8, &0x2004
                 add #1, &0x2004
                 mov data, r10       ; PC-relative source
                 mov #0x55aa, cell   ; PC-relative destination
                 mov cell, r11
                 mov #data, r12
                 mov 2(r12), r13
                 mov @r12, @r4       ; r4 = 0x2003: word write lands on 0x2002
                 bis #0x10, sr
                data: .word 0xbeef
                cell: .word 0
                """);
        assertEquals(0x1122, reg(m, "r5"));
        assertEquals(0x44, reg(m, "r6"));
        assertEquals(0x33, reg(m, "r7"));
        assertEquals(0x22, reg(m, "r9"));
        assertEquals(0x2003, reg(m, "r4"));
        assertEquals(0x1122, reg(m, "r8"));
        assertEquals(0x1123, word(m, 0x2004));
        assertEquals(0xbeef, reg(m, "r10"));
        assertEquals(0x55aa, reg(m, "r11"));
        assertEquals(0x55aa, reg(m, "r13"));
        assertEquals(0xbeef, word(m, 0x2002));
    }

    @Test void stackAndCalls() {
        Machine m = run("""
                 mov #0x1234, r4
                 push r4
                 push #0x5678
                 pop r5
                 pop r6
                 call #fn
                after: mov sp, r9
                 push sp
                 pop r10
                 bis #0x10, sr
                fn: mov #7, r7
                 mov 0(sp), r8
                 ret
                """);
        assertEquals(0x5678, reg(m, "r5"));
        assertEquals(0x1234, reg(m, "r6"));
        assertEquals(7, reg(m, "r7"));
        assertEquals(m.firmware().symbols().get("after"), reg(m, "r8"));
        assertEquals(0x4000, reg(m, "r9"));
        assertEquals(0x3ffe, reg(m, "r10"));
        assertEquals(0x4000, reg(m, "sp"));
    }

    @Test void shiftsAndExtensions() {
        Machine m = run("""
                 mov #0x8003, r4
                 rra r4              ; arithmetic: sign kept
                 clrc
                 mov #3, r5
                 rrc r5              ; 1, carry out
                 mov r5, r10
                 rrc r5              ; carry comes back in at the top
                 mov #0x1234, r6
                 swpb r6
                 mov #0x0080, r7
                 sxt r7
                 mov #0x0182, r8
                 rra.b r8
                 mov #0x4001, r9
                 rla r9
                """);
        assertEquals(0xc001, reg(m, "r4"));
        assertEquals(1, reg(m, "r10"));
        assertEquals(0x8000, reg(m, "r5"));
        assertEquals(0x3412, reg(m, "r6"));
        assertEquals(0xff80, reg(m, "r7"));
        assertEquals(0x00c1, reg(m, "r8"));
        assertEquals(0x8002, reg(m, "r9"));
    }

    @Test void decimalAdd() {
        Machine m = run("clrc\n mov #0x0199, r4\n dadd #1, r4\n mov #0x9999, r5\n dadd #1, r5");
        assertEquals(0x0200, reg(m, "r4"));
        assertEquals(0, reg(m, "r5"));
        assertEquals(C | Z, flags(m) & (C | Z));
    }

    @Test void logic() {
        Machine m = run("mov #0xff00, r4\n and #0x0ff0, r4");
        assertEquals(0x0f00, reg(m, "r4"));
        assertEquals(C, flags(m));

        m = run("mov #0x8001, r5\n xor #0x8000, r5");
        assertEquals(1, reg(m, "r5"));
        assertEquals(C | V, flags(m));

        m = run("mov #1, r5\n bit #0x10, r5");
        assertEquals(Z, flags(m));

        m = run("mov #0xffff, r6\n bic #0x00f0, r6\n bis #0x1000, r7\n inv r8");
        assertEquals(0xff0f, reg(m, "r6"));
        assertEquals(0x1000, reg(m, "r7"));
        assertEquals(0xffff, reg(m, "r8"));
    }

    @Test void multiWordArithmetic() {
        Machine m = run("mov #0xffff, r4\n mov #1, r5\n add #1, r4\n adc r5");
        assertEquals(0, reg(m, "r4"));
        assertEquals(2, reg(m, "r5"));

        m = run("clr r4\n mov #2, r5\n sub #1, r4\n sbc r5");
        assertEquals(0xffff, reg(m, "r4"));
        assertEquals(1, reg(m, "r5"));
    }

    @Test void loop() {
        Machine m = run("mov #10, r4\n clr r5\nagain: add r4, r5\n dec r4\n jnz again");
        assertEquals(55, reg(m, "r5"));
    }

    @Test void constantGeneratorRegisterIgnoresWrites() {
        Machine m = run("mov #0x1234, cg\n mov cg, r4\n add #5, r4");
        assertEquals(5, reg(m, "r4"));
    }

    @Test void illegalInstructionFaultsWithoutMovingPc() {
        Machine m = new Machine(ARCH, ARCH.assemble(".org 0x4400\nstart: nop\nhere: .word 0x0000\n.org 0xfffe\n.word start"));
        assertEquals(Machine.Stop.FAULTED, m.run(100));
        assertEquals(m.firmware().symbols().get("here"), m.cpu().pc());
        assertTrue(m.faultMessage().contains("illegal"));
    }

    @Test void oddPcFaults() {
        Machine m = new Machine(ARCH, ARCH.assemble(".org 0x4400\nstart: br #0x4501\n.org 0xfffe\n.word start"));
        assertEquals(Machine.Stop.FAULTED, m.run(100));
        assertEquals("insn address unaligned", m.faultMessage());
    }

    @Test void disassemblyRoundTrips() {
        List<String> lines = List.of(
                "mov #0x4400, sp", "call #0x4558", "mov.b @r15+, r14", "mov r15, &0x0032", "mov 0x2(sp), r14",
                "mov -0x2(r4), r5", "cmp.b #0x8, r15", "push #0x1234", "push.b r5", "jnz #0x4400", "jmp #0x4500",
                "jl #0x4420", "ret", "nop", "clr r15", "clr.b 0x3(r4)", "tst.b r13", "inc r4", "incd r4", "dec r4",
                "decd sp", "inv r8", "rla r5", "rlc r5", "adc r6", "sbc r6", "setc", "clrc", "pop r11",
                "br #0x4400", "br r15", "sxt r7", "swpb r6", "rra.b r8", "rrc @r4", "reti", "add #-0x1, r6",
                "and #0xff, r5", "xor.b @r14, 0x4(r15)", "mov 0x4400, r5", "mov r5, 0x4402", "bis #0x10, sr",
                "sub r4, r5", "subc #0x4, r5", "dadd r4, r5", "bit #0x2, &0x0020", "bic #0x100, sr", "call r12",
                "mov sp, r4");
        Firmware fw = ARCH.assemble(".org 0x4400\n" + String.join("\n", lines));
        Machine m = new Machine(ARCH, fw);
        List<String> got = new ArrayList<>();
        int end = 0x4400 + fw.segments().get(0).data().length;
        for (int a = 0x4400; a < end; ) {
            Disassembler.Insn i = ARCH.disassembler().decode(m.bus(), a);
            got.add(i.text());
            a += i.length();
        }
        assertEquals(lines, got);
    }

    @Test void intelHex() {
        Firmware fw = IntelHex.parse(":044400003140004403\n:02FFFE000044BD\n:00000001FF\n");
        assertEquals(2, fw.segments().size());
        assertEquals(0x4400, fw.segments().get(0).address());
        assertArrayEquals(new byte[] {0x31, 0x40, 0x00, 0x44}, fw.segments().get(0).data());
        Machine m = new Machine(ARCH, fw);
        assertEquals(0x4400, m.cpu().pc());
        m.step();
        assertEquals(0x4400, reg(m, "sp"));
    }
}
