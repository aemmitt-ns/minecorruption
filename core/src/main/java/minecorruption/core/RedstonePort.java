package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.List;

/**
 * Redstone I/O, one byte per block face, relative to the way the block is facing.
 * <pre>
 *   +0x0..+0x5  IN[face]   read-only   signal 0-15 arriving at that face
 *   +0x8..+0xD  OUT[face]  read/write  signal 0-15 emitted from that face (low 4 bits kept)
 * </pre>
 */
public final class RedstonePort implements Device {
    public static final int FRONT = 0, BACK = 1, LEFT = 2, RIGHT = 3, TOP = 4, BOTTOM = 5;
    public static final List<String> FACES = List.of("front", "back", "left", "right", "top", "bottom");
    public static final int SIZE = 0x10, IN = 0x0, OUT = 0x8;

    Host host = Host.NONE;
    private final int[] in = new int[6];
    private final int[] out = new int[6];

    @Override public int size() { return SIZE; }

    @Override public int read(int offset) {
        if (offset >= IN && offset < IN + 6) return in[offset - IN];
        if (offset >= OUT && offset < OUT + 6) return out[offset - OUT];
        return 0;
    }

    @Override public void write(int offset, int value) {
        if (offset >= OUT && offset < OUT + 6) setOutput(offset - OUT, value & 0xF);
    }

    private void setOutput(int face, int level) {
        if (out[face] == level) return;
        out[face] = level;
        host.redstoneChanged(face, level);
    }

    /** Called by the host when the world's signal into a face changes. */
    public void setInput(int face, int level) {
        in[face] = level & 0xF;
    }

    public int input(int face) { return in[face]; }

    public int output(int face) { return out[face]; }

    /** Drops all outputs to 0. Inputs belong to the world and are left alone. */
    @Override public void reset() {
        for (int f = 0; f < 6; f++) setOutput(f, 0);
    }

    @Override public void save(DataOutput o) throws IOException {
        for (int v : in) o.writeByte(v);
        for (int v : out) o.writeByte(v);
    }

    @Override public void load(DataInput i) throws IOException {
        for (int f = 0; f < 6; f++) in[f] = i.readByte() & 0xF;
        for (int f = 0; f < 6; f++) out[f] = i.readByte() & 0xF;
    }
}
