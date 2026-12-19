package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * Hardware security module: checks a password against a secret that exists nowhere in the machine's memory.
 * <pre>
 *   +0x0  BUF     16-bit address of a zero-terminated candidate password
 *   +0x2  CTL     write 1: check the candidate
 *                 write 2: check it and, if right, drive redstone face FACE to 15 directly
 *                 write 3: copy the secret itself into memory at BUF, at most LEN bytes of it
 *   +0x3  STATUS  1 if the last check matched, else 0 (read-only)
 *   +0x4  FACE    which redstone face CTL=2 opens (0-5)
 *   +0x6  LEN     16-bit: the most bytes CTL=3 may store
 *   +0x8  CNT     16-bit: how many bytes the last CTL=3 stored (read-only)
 * </pre>
 * The secret is set by whoever owns the block. It is not saved in snapshots, so a
 * debugger's copy has no secret: its module rejects everything, and gives out nothing.
 * <p>
 * Giving the secret out (CTL=3) is for a computer whose job is to hand a password to
 * whoever earns it, to be used at another computer somewhere else. It stores exactly the
 * secret's bytes, like a read: no 0 is added. A program that never writes 3 keeps its
 * secret out of memory as before, though anything able to run its own code on that
 * machine could of course write 3 itself.
 */
public final class Hsm implements Device {
    public static final int SIZE = 0x10, BUF = 0x0, CTL = 0x2, STATUS = 0x3, FACE = 0x4, LEN = 0x6, CNT = 0x8;
    public static final int CHECK = 1, OPEN = 2, REVEAL = 3;

    private final Bus bus;
    private final RedstonePort redstone;
    private byte[] secret = new byte[0];
    private int buf, status, face, len, cnt;

    Hsm(Bus bus, RedstonePort redstone) {
        this.bus = bus;
        this.redstone = redstone;
    }

    /** An empty secret means "not configured": nothing matches. */
    public void setSecret(byte[] secret) { this.secret = secret.clone(); }

    public boolean hasSecret() { return secret.length > 0; }

    @Override public int size() { return SIZE; }

    @Override public int read(int offset) {
        return switch (offset) {
            case BUF -> buf & 0xFF;
            case BUF + 1 -> buf >> 8;
            case STATUS -> status;
            case FACE -> face;
            case LEN -> len & 0xFF;
            case LEN + 1 -> len >> 8;
            case CNT -> cnt & 0xFF;
            case CNT + 1 -> cnt >> 8;
            default -> 0;
        };
    }

    @Override public void write(int offset, int value) {
        switch (offset) {
            case BUF -> buf = (buf & 0xFF00) | value;
            case BUF + 1 -> buf = (buf & 0x00FF) | (value << 8);
            case FACE -> face = value;
            case LEN -> len = (len & 0xFF00) | value;
            case LEN + 1 -> len = (len & 0x00FF) | (value << 8);
            case CTL -> {
                if (value == REVEAL) {
                    int n = Math.min(len, secret.length);
                    cnt = 0;
                    for (int i = 0; i < n; i++) bus.write8(buf + i, secret[i]);     // may fault on a protected page
                    cnt = n;
                    return;
                }
                if (value != CHECK && value != OPEN) return;
                status = matches() ? 1 : 0;
                if (status == 1 && value == OPEN && face < 6) redstone.write(RedstonePort.OUT + face, 15);
            }
            default -> {}
        }
    }

    private boolean matches() {
        if (secret.length == 0) return false;
        for (int i = 0; i < secret.length; i++) {
            if (bus.read8(buf + i) != (secret[i] & 0xFF)) return false;
        }
        return bus.read8(buf + secret.length) == 0;
    }

    /** The secret is configuration, not machine state: a reset keeps it. */
    @Override public void reset() { buf = status = face = len = cnt = 0; }

    @Override public void save(DataOutput out) throws IOException {
        out.writeShort(buf);
        out.writeByte(status);
        out.writeByte(face);
        out.writeShort(len);
        out.writeShort(cnt);
    }

    void saveLegacy(DataOutput out) throws IOException {
        out.writeShort(buf);
        out.writeByte(status);
        out.writeByte(face);
    }

    /** As saved before the module could give its secret out: no LEN or CNT. */
    void loadLegacy(DataInput in) throws IOException {
        buf = in.readUnsignedShort();
        status = in.readUnsignedByte();
        face = in.readUnsignedByte();
        len = cnt = 0;
    }

    @Override public void load(DataInput in) throws IOException {
        buf = in.readUnsignedShort();
        status = in.readUnsignedByte();
        face = in.readUnsignedByte();
        len = in.readUnsignedShort();
        cnt = in.readUnsignedShort();
    }
}
