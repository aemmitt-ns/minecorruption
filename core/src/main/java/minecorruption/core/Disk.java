package minecorruption.core;

import java.util.Arrays;

/**
 * A removable disk: a fixed block of bytes with a name on the label and a write-protect
 * tab. It is not part of any machine; a {@link DiskDrive} reads and writes whichever
 * disk is in it.
 * <p>
 * A disk can carry anything. One layout has a meaning to the built-in loader firmware
 * ({@code boot.s}), a program to load and run:
 * <pre>
 *   0  'M' 'C'      marks a program disk
 *   2  address      where the program goes in memory (16-bit, little-endian)
 *   4  length       how many bytes it is
 *   6  entry        where to start running it
 *   8  the program's bytes
 * </pre>
 */
public final class Disk {
    public static final int SIZE = 4096, MAX_LABEL = 32, HEADER = 8, MAX_PROGRAM = SIZE - HEADER;

    private final byte[] data = new byte[SIZE];
    private String label = "";
    private boolean writeProtected;

    public Disk() {}

    /** A disk holding these bytes from its start, the rest zero. */
    public Disk(byte[] content) {
        if (content.length > SIZE) throw new IllegalArgumentException("a disk holds " + SIZE + " bytes; this is " + content.length);
        System.arraycopy(content, 0, data, 0, content.length);
    }

    /** The disk's bytes themselves, not a copy. */
    public byte[] data() { return data; }

    public String label() { return label; }

    public Disk label(String label) {
        this.label = label.length() > MAX_LABEL ? label.substring(0, MAX_LABEL) : label;
        return this;
    }

    public boolean writeProtected() { return writeProtected; }

    public Disk writeProtected(boolean on) {
        writeProtected = on;
        return this;
    }

    /** How much of the disk is in use: up to and including its last non-zero byte. */
    public int used() {
        int n = SIZE;
        while (n > 0 && data[n - 1] == 0) n--;
        return n;
    }

    public Disk copy() {
        return new Disk(data).label(label).writeProtected(writeProtected);
    }

    @Override public boolean equals(Object o) {
        return o instanceof Disk d && Arrays.equals(data, d.data) && label.equals(d.label) && writeProtected == d.writeProtected;
    }

    @Override public int hashCode() {
        return Arrays.hashCode(data) * 31 + label.hashCode();
    }

    /**
     * A program disk for the loader, made from an ordinary program: everything it loads
     * into memory (apart from the reset vector, which says where it starts) packed
     * behind the header described above.
     */
    public static Disk program(Firmware firmware, int addressBits) {
        int vector = (1 << addressBits) - 2, lo = Integer.MAX_VALUE, hi = 0, entry = -1;
        for (Firmware.Segment s : firmware.segments()) {
            int end = s.address() + s.data().length;
            if (s.address() <= vector && end >= vector + 2) {       // the segment holding the reset vector
                int at = vector - s.address();
                entry = (s.data()[at] & 0xFF) | (s.data()[at + 1] & 0xFF) << 8;
                if (s.address() >= vector - 0x40) continue;         // just the vector table: not loaded from disk
            }
            lo = Math.min(lo, s.address());
            hi = Math.max(hi, end);
        }
        if (entry < 0) throw new IllegalArgumentException("the program has no reset vector, so nothing says where it starts");
        if (hi <= lo) throw new IllegalArgumentException("the program is empty");
        if (hi - lo > MAX_PROGRAM) {
            throw new IllegalArgumentException("the program spans " + (hi - lo) + " bytes; a disk has room for " + MAX_PROGRAM);
        }
        byte[] image = new byte[HEADER + hi - lo];
        image[0] = 'M';
        image[1] = 'C';
        put16(image, 2, lo);
        put16(image, 4, hi - lo);
        put16(image, 6, entry);
        for (Firmware.Segment s : firmware.segments()) {
            if (s.address() >= lo && s.address() + s.data().length <= hi) {
                System.arraycopy(s.data(), 0, image, HEADER + s.address() - lo, s.data().length);
            }
        }
        return new Disk(image);
    }

    private static void put16(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
    }
}
