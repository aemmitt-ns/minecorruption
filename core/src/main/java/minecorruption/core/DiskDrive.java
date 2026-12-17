package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * The disk drive. It works the way the terminal's input does, and the way read and
 * write do in C: say where on the disk, where in memory and how many bytes, then give
 * the order. Multi-byte registers are little-endian.
 * <pre>
 *   +0x0  STATUS  bit 0: a disk is in the drive; bit 1: it is write-protected (read-only)
 *   +0x2  POS     16-bit position on the disk; moves on by the bytes transferred
 *   +0x4  BUF     16-bit address in memory
 *   +0x6  LEN     16-bit number of bytes wanted
 *   +0x8  CTL     write 1: read LEN bytes from the disk at POS into memory at BUF
 *                 write 2: write LEN bytes of memory at BUF onto the disk at POS
 *   +0xa  CNT     16-bit number of bytes the last order actually moved (read-only)
 *   +0xc  SIZE    16-bit size of the disk in bytes, 0 with no disk (read-only)
 * </pre>
 * An order finishes at once. It moves fewer bytes than asked if it runs off the end of
 * the disk, and none at all with no disk in the drive or, for a write, with a
 * write-protected one. Nothing but those bytes is touched.
 * <p>
 * The disk is not part of the machine: it is not in a snapshot and is not wiped by a reset.
 */
public final class DiskDrive implements Device {
    public static final int SIZE = 0x10, STATUS = 0x0, POS = 0x2, BUF = 0x4, LEN = 0x6, CTL = 0x8, CNT = 0xA, DISK_SIZE = 0xC;
    public static final int READ = 1, WRITE = 2, PRESENT = 1, PROTECTED = 2;

    private final Bus bus;
    Host host = Host.NONE;
    private Disk disk;
    private int pos, buf, len, cnt;

    DiskDrive(Bus bus) {
        this.bus = bus;
    }

    /** Puts a disk in the drive, in place of any that was there. Null empties it. */
    public void insert(Disk disk) { this.disk = disk; }

    /** Takes the disk out and returns it, or null if the drive was empty. */
    public Disk eject() {
        Disk was = disk;
        disk = null;
        return was;
    }

    public Disk disk() { return disk; }

    @Override public int size() { return SIZE; }

    @Override public int read(int offset) {
        int size = disk == null ? 0 : Disk.SIZE;
        return switch (offset) {
            case STATUS -> disk == null ? 0 : PRESENT | (disk.writeProtected() ? PROTECTED : 0);
            case POS -> pos & 0xFF;
            case POS + 1 -> pos >> 8;
            case BUF -> buf & 0xFF;
            case BUF + 1 -> buf >> 8;
            case LEN -> len & 0xFF;
            case LEN + 1 -> len >> 8;
            case CNT -> cnt & 0xFF;
            case CNT + 1 -> cnt >> 8;
            case DISK_SIZE -> size & 0xFF;
            case DISK_SIZE + 1 -> size >> 8;
            default -> 0;
        };
    }

    @Override public void write(int offset, int value) {
        switch (offset) {
            case POS -> pos = (pos & 0xFF00) | value;
            case POS + 1 -> pos = (pos & 0x00FF) | (value << 8);
            case BUF -> buf = (buf & 0xFF00) | value;
            case BUF + 1 -> buf = (buf & 0x00FF) | (value << 8);
            case LEN -> len = (len & 0xFF00) | value;
            case LEN + 1 -> len = (len & 0x00FF) | (value << 8);
            case CTL -> {
                if (value == READ) transfer(false);
                else if (value == WRITE) transfer(true);
            }
            default -> {}
        }
    }

    private void transfer(boolean toDisk) {
        cnt = 0;
        if (disk == null || (toDisk && disk.writeProtected()) || pos >= Disk.SIZE) return;
        int n = Math.min(len, Disk.SIZE - pos);
        byte[] data = disk.data();
        for (int i = 0; i < n; i++) {
            if (toDisk) data[pos + i] = (byte) bus.read8(buf + i);
            else bus.write8(buf + i, data[pos + i]);        // may fault on a protected page, part-way through
        }
        pos += n;
        cnt = n;
        if (toDisk && n > 0) host.diskWritten();
    }

    @Override public void reset() { pos = buf = len = cnt = 0; }

    @Override public void save(DataOutput out) throws IOException {
        out.writeShort(pos);
        out.writeShort(buf);
        out.writeShort(len);
        out.writeShort(cnt);
    }

    @Override public void load(DataInput in) throws IOException {
        pos = in.readUnsignedShort();
        buf = in.readUnsignedShort();
        len = in.readUnsignedShort();
        cnt = in.readUnsignedShort();
    }
}
