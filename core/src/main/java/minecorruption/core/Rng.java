package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.security.SecureRandom;
import java.util.Random;

/**
 * Random numbers: read the word at +0x0 for a fresh 16-bit value (the low byte draws it, the high byte completes it).
 * <p>
 * The generator's state is deliberately not part of a snapshot, so a debugger mirror
 * cannot be used to predict what the real machine will draw.
 */
public final class Rng implements Device {
    public static final int SIZE = 0x10, VALUE = 0x0;

    private Random random = new Random(new SecureRandom().nextLong());
    private int latch;

    @Override public int size() { return SIZE; }

    @Override public int read(int offset) {
        if (offset == VALUE) {
            latch = random.nextInt(0x10000);
            return latch & 0xFF;
        }
        return offset == VALUE + 1 ? latch >> 8 : 0;
    }

    @Override public void write(int offset, int value) {}

    /** Makes the sequence repeatable, for tests. */
    public void setSeed(long seed) { random = new Random(seed); }

    @Override public void reset() {}
    @Override public void save(DataOutput out) {}
    @Override public void load(DataInput in) {}
}
