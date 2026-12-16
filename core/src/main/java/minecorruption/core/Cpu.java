package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.List;

/** A processor core. Everything the debugger needs goes through this, so it stays arch-neutral. */
public interface Cpu {
    void reset();

    /** Executes one instruction. */
    void step() throws CpuFault;

    /** True once the program has stopped itself (for MSP430, CPUOFF set). */
    boolean halted();

    int pc();

    List<String> registerNames();

    int registerBits();

    int register(int index);

    void setRegister(int index, int value);

    /** Short human-readable flag summary for the register view. */
    default String flags() { return ""; }

    void save(DataOutput out) throws IOException;

    void load(DataInput in) throws IOException;
}
