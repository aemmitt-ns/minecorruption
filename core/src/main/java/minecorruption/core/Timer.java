package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * The timer: lets a program wait without spinning, tell how long it has been running, and
 * start itself over. Time is counted in game ticks, twenty to the second.
 * <pre>
 *   +0x0  TICKS  16-bit: how many ticks the next sleep lasts
 *   +0x2  CTL    write 1: sleep for TICKS ticks. The CPU stops, at no cost, and carries on
 *                         with the next instruction when the time is up.
 *                write 2: reboot. The machine restarts from power-on and its screen is cleared.
 *   +0x4  NOW    16-bit: ticks since power-on, wrapping round at 65536 (read-only)
 * </pre>
 * Whoever the machine is plugged into supplies the ticks ({@link Machine#tick()}). A machine
 * with nobody to do that, such as a debugger's copy, can be told to skip sleeps instead.
 */
public final class Timer implements Device {
    public static final int SIZE = 0x10, TICKS = 0x0, CTL = 0x2, NOW = 0x4;
    public static final int SLEEP = 1, REBOOT = 2;

    private int ticks, remaining, now;
    private boolean reboot, instant;
    private long skipped;

    @Override public int size() { return SIZE; }

    @Override public int read(int offset) {
        return switch (offset) {
            case TICKS -> ticks & 0xFF;
            case TICKS + 1 -> ticks >> 8;
            case NOW -> now & 0xFF;
            case NOW + 1 -> (now >> 8) & 0xFF;
            default -> 0;
        };
    }

    @Override public void write(int offset, int value) {
        switch (offset) {
            case TICKS -> ticks = (ticks & 0xFF00) | value;
            case TICKS + 1 -> ticks = (ticks & 0x00FF) | (value << 8);
            case CTL -> {
                if (value == REBOOT) {
                    reboot = true;
                } else if (value == SLEEP) {
                    if (instant) {              // nobody is keeping time: the wait is over as soon as it starts
                        now = (now + ticks) & 0xFFFF;
                        skipped += ticks;
                    } else {
                        remaining = ticks;
                    }
                }
            }
            default -> {}
        }
    }

    /** One game tick has passed. */
    void tick() {
        now = (now + 1) & 0xFFFF;
        if (remaining > 0) remaining--;
    }

    boolean sleeping() { return remaining > 0; }

    boolean rebootRequested() { return reboot; }

    void setInstant(boolean instant) {
        this.instant = instant;
        if (instant) remaining = 0;
    }

    /** Ticks of sleep skipped so far by a machine that skips them. */
    long skipped() { return skipped; }

    @Override public void reset() {
        ticks = remaining = now = 0;
        reboot = false;
    }

    @Override public void save(DataOutput out) throws IOException {
        out.writeShort(ticks);
        out.writeShort(remaining);
        out.writeShort(now);
        out.writeBoolean(reboot);
    }

    @Override public void load(DataInput in) throws IOException {
        ticks = in.readUnsignedShort();
        remaining = in.readUnsignedShort();
        if (instant) remaining = 0;
        now = in.readUnsignedShort();
        reboot = in.readBoolean();
    }
}
