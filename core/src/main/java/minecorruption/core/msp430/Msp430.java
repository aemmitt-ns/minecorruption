package minecorruption.core.msp430;

import minecorruption.core.Architecture;
import minecorruption.core.Bus;
import minecorruption.core.Cpu;
import minecorruption.core.Disassembler;
import minecorruption.core.Firmware;

/** The original 16-bit MSP430 (no CPUX extensions), with devices in the 8-bit peripheral page. */
public final class Msp430 implements Architecture {
    private final Disassembler disassembler = new Msp430Disassembler();

    @Override public String id() { return "msp430"; }
    @Override public int addressBits() { return 16; }
    @Override public int ioBase() { return 0x0020; }
    @Override public Cpu createCpu(Bus bus) { return new Msp430Cpu(bus); }
    @Override public Disassembler disassembler() { return disassembler; }
    @Override public Firmware assemble(String source) { return new Msp430Assembler(ioBase()).assemble(source); }

    @Override public String assemblyGuide() { return GUIDE; }

    private static final String GUIDE = """
            READING MSP430 ASSEMBLY

            Registers: 16 of them, each holding a 16-bit number.
              pc       the address of the next instruction
              sp       the stack pointer: the top of the stack, which grows downward
              sr       the flags: Z zero, C carry, N negative, V overflow
              r4-r15   for the program's own use
                       (compiled C passes arguments in r12-r15, result in r12)

            An instruction reads SOURCE, DESTINATION:
              mov r15, r14     copy r15 into r14
              add #2, r14      r14 = r14 + 2
            A ".b" on the end means one byte, not a 16-bit word: mov.b, cmp.b

            Ways to write an operand:
              r15        the register itself
              #0x1234    the number 0x1234
              @r15       the memory that r15 points at
              @r15+      the same, and then r15 moves on to the next item
              4(r15)     the memory 4 bytes past where r15 points
              &0x0030    the memory at address 0x0030

            Common instructions:
              mov a, b   b = a                  cmp a, b   compare b with a
              add a, b   b = b + a              tst x      compare x with 0
              sub a, b   b = b - a              clr x      x = 0
              inc x      x = x + 1              dec x      x = x - 1
              and a, b   keep only shared bits  xor a, b   flip the bits set in a
              bis a, b   set the bits in a      bic a, b   clear the bits in a
              push x     put x on the stack     pop x      take the top of the stack
              call #f    remember where we are (on the stack), then jump to f
              ret        go back to the address on top of the stack

            Jumps act on the flags left by the last cmp, tst or arithmetic.
            After "cmp a, b":
              jz  / jnz   jump if b equals a / if it does not    (also jeq / jne)
              jc  / jnc   jump if b >= a / if b < a, as unsigned numbers
              jge / jl    jump if b >= a / if b < a, as signed numbers
              jmp         always jump

            Good to know:
              A 16-bit number is stored low byte first: 0x4400 is the bytes 00 44.
              "call" trusts the stack: "ret" goes wherever the top of it says.
            """;
}
