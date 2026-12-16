package minecorruption.core;

public interface Disassembler {
    record Insn(int address, int length, String text) {}

    /** Decodes the instruction at {@code address}. Never throws: undecodable data comes back as a data directive. */
    Insn decode(Bus bus, int address);

    /** True for an instruction that calls a subroutine: what "step over" runs through. */
    default boolean isCall(Insn insn) { return insn.text().startsWith("call"); }

    /** True for an instruction that returns from a subroutine: where "finish" stops. */
    default boolean isReturn(Insn insn) { return insn.text().startsWith("ret"); }
}
