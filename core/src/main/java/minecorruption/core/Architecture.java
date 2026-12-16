package minecorruption.core;

/**
 * One processor family. Adding an architecture means implementing this and
 * registering it in {@link Architectures}; the machine, devices, debugger and
 * (later) the Minecraft side do not change.
 */
public interface Architecture {
    String id();

    int addressBits();

    /** Where the standard device block goes: redstone +0x00, console +0x10, random +0x20, security module +0x30, memory protection +0x40. */
    int ioBase();

    Cpu createCpu(Bus bus);

    Disassembler disassembler();

    /** Assembles source text into firmware. Optional. */
    default Firmware assemble(String source) {
        throw new UnsupportedOperationException(id() + " has no assembler");
    }
}
