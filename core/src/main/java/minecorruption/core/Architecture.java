package minecorruption.core;

/**
 * One processor family. Adding an architecture means implementing this and
 * registering it in {@link Architectures}; the machine, devices, debugger and
 * (later) the Minecraft side do not change.
 */
public interface Architecture {
    String id();

    int addressBits();

    /** Where the standard device block goes: redstone at +0x00, console at +0x10. */
    int ioBase();

    Cpu createCpu(Bus bus);

    Disassembler disassembler();

    /** Assembles source text into firmware. Optional. */
    default Firmware assemble(String source) {
        throw new UnsupportedOperationException(id() + " has no assembler");
    }
}
