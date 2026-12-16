package minecorruption.core;

public interface Disassembler {
    record Insn(int address, int length, String text) {}

    /** Decodes the instruction at {@code address}. Never throws: undecodable data comes back as a data directive. */
    Insn decode(Bus bus, int address);
}
