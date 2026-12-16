package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;

/**
 * Memory protection over 256-byte pages. Until enabled it does nothing.
 * <pre>
 *   +0x0  PAGE  page number the next register refers to
 *   +0x1  PERM  that page's permissions: bit 0 writable, bit 1 executable
 *   +0x2  CTL   bit 0: enforce permissions; bit 1: lock (no changes until reset)
 * </pre>
 * A write to a non-writable page, or an instruction fetched from a non-executable
 * one, is a fault. Reads are never restricted, and device registers are not covered.
 */
public final class Mpu implements Device, Bus.Guard {
    public static final int SIZE = 0x10, PAGE = 0x0, PERM = 0x1, CTL = 0x2;
    public static final int WRITE = 1, EXECUTE = 2, ENABLE = 1, LOCK = 2;

    private final byte[] perms;
    private int page;
    private boolean enabled, locked;

    Mpu(int addressSpace) {
        perms = new byte[addressSpace >> 8];
        reset();
    }

    @Override public int size() { return SIZE; }

    @Override public int read(int offset) {
        return switch (offset) {
            case PAGE -> page;
            case PERM -> perms[page];
            case CTL -> (enabled ? ENABLE : 0) | (locked ? LOCK : 0);
            default -> 0;
        };
    }

    @Override public void write(int offset, int value) {
        if (locked) return;
        switch (offset) {
            case PAGE -> page = value % perms.length;
            case PERM -> perms[page] = (byte) (value & (WRITE | EXECUTE));
            case CTL -> {
                enabled = (value & ENABLE) != 0;
                locked = (value & LOCK) != 0;
            }
            default -> {}
        }
    }

    public boolean enabled() { return enabled; }

    public int permissions(int page) { return perms[page]; }

    @Override public void checkWrite(int address) {
        if (enabled && (perms[address >> 8] & WRITE) == 0) {
            throw new CpuFault(String.format("write to read-only page %02x", address >> 8));
        }
    }

    @Override public void checkExecute(int address) {
        if (enabled && (perms[address >> 8] & EXECUTE) == 0) {
            throw new CpuFault(String.format("execute from non-executable page %02x", address >> 8));
        }
    }

    @Override public void reset() {
        Arrays.fill(perms, (byte) (WRITE | EXECUTE));
        page = 0;
        enabled = locked = false;
    }

    @Override public void save(DataOutput out) throws IOException {
        out.write(perms);
        out.writeByte(page);
        out.writeBoolean(enabled);
        out.writeBoolean(locked);
    }

    @Override public void load(DataInput in) throws IOException {
        in.readFully(perms);
        page = in.readUnsignedByte();
        enabled = in.readBoolean();
        locked = in.readBoolean();
    }
}
