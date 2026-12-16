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
}
