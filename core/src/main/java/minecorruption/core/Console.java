package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * Text terminal. Multi-byte registers are little-endian.
 * <pre>
 *   +0x0  TX   write a byte to print it
 *   +0x2  BUF  16-bit address of the input buffer
 *   +0x4  LEN  16-bit maximum number of bytes to accept
 *   +0x6  CTL  write 1 to request a line; the CPU stops until the player answers
 *   +0x8  CNT  16-bit number of bytes the last request stored (read-only)
 * </pre>
 * Exactly the bytes the player typed are stored at BUF, at most LEN of them, and
 * nothing else is touched: no 0 is added to mark the end. A program that wants one
 * writes it itself, at BUF + CNT. So LEN bounds everything the device writes, and a
 * program can read raw bytes without the device changing what it asked for.
 */
public final class Console implements Device {
    public static final int SIZE = 0x10, TX = 0x0, BUF = 0x2, LEN = 0x4, CTL = 0x6, CNT = 0x8;

    Host host = Host.NONE;
    private int buf, len, cnt;
    private boolean waiting;

    @Override public int size() { return SIZE; }

    @Override public int read(int offset) {
        return switch (offset) {
            case BUF -> buf & 0xFF;
            case BUF + 1 -> buf >> 8;
            case LEN -> len & 0xFF;
            case LEN + 1 -> len >> 8;
            case CTL -> waiting ? 1 : 0;
            case CNT -> cnt & 0xFF;
            case CNT + 1 -> cnt >> 8;
            default -> 0;
        };
    }

    @Override public void write(int offset, int value) {
        switch (offset) {
            case TX -> host.consoleOutput(value);
            case BUF -> buf = (buf & 0xFF00) | value;
            case BUF + 1 -> buf = (buf & 0x00FF) | (value << 8);
            case LEN -> len = (len & 0xFF00) | value;
            case LEN + 1 -> len = (len & 0x00FF) | (value << 8);
            case CTL -> { if ((value & 1) != 0) waiting = true; }
            default -> {}
        }
    }

    public boolean waiting() { return waiting; }

    public int bufferAddress() { return buf; }

    public int maxLength() { return len; }

    void complete(int count) {
        cnt = count;
        waiting = false;
    }

    @Override public void reset() {
        buf = len = cnt = 0;
        waiting = false;
    }

    @Override public void save(DataOutput o) throws IOException {
        o.writeShort(buf);
        o.writeShort(len);
        o.writeShort(cnt);
        o.writeBoolean(waiting);
    }

    @Override public void load(DataInput i) throws IOException {
        buf = i.readUnsignedShort();
        len = i.readUnsignedShort();
        cnt = i.readUnsignedShort();
        waiting = i.readBoolean();
    }
}
