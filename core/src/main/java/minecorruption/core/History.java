package minecorruption.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;

/**
 * Remembers enough about recent steps to undo them: the registers before each one,
 * every memory byte it overwrote, and the devices' state if it touched a device.
 * Fixed-size ring buffers, so recording costs nothing but a few array writes per step.
 * <p>
 * What cannot be undone: text already printed, random numbers already drawn, and
 * anything written onto a disk.
 */
final class History implements Bus.Journal {
    static final int STEPS = 8192, WRITES = 65536;

    private final Machine machine;
    private final int registerCount;
    private final int[] registers;                 // STEPS x registerCount
    private final byte[] states = new byte[STEPS];
    private final String[] faults = new String[STEPS];
    private final long[] writeStarts = new long[STEPS];
    private final long[] stepsBefore = new long[STEPS];
    private final byte[][] devices = new byte[STEPS][];   // device state before the step, or null if it left devices alone
    private final long[] writes = new long[WRITES];        // address << 8 | old value
    private long writeCount, lostBelow;
    private long stepCount;
    private int depth;
    private byte[] deviceState;                    // as of the end of the last recorded step
    private boolean deviceTouched;

    History(Machine machine) {
        this.machine = machine;
        registerCount = machine.cpu().registerNames().size();
        registers = new int[STEPS * registerCount];
        deviceState = captureDevices();
    }

    int depth() {
        return depth;
    }

    void clear() {
        depth = 0;
        deviceState = captureDevices();
        deviceTouched = false;
    }

    /** Call before anything that changes the machine: a step, or input being delivered. */
    void begin() {
        int i = (int) (stepCount % STEPS);
        Cpu cpu = machine.cpu();
        for (int r = 0; r < registerCount; r++) registers[i * registerCount + r] = cpu.register(r);
        states[i] = (byte) machine.state().ordinal();
        faults[i] = machine.faultMessage();
        writeStarts[i] = writeCount;
        stepsBefore[i] = machine.steps();
        devices[i] = null;
        deviceTouched = false;
    }

    /** Call after it. */
    void end() {
        int i = (int) (stepCount % STEPS);
        if (deviceTouched) {
            devices[i] = deviceState;
            deviceState = captureDevices();
        }
        stepCount++;
        depth = Math.min(depth + 1, STEPS);
    }

    @Override public void ramWrite(int address, int oldValue) {
        writes[(int) (writeCount++ % WRITES)] = (long) address << 8 | (oldValue & 0xFF);
        lostBelow = Math.max(lostBelow, writeCount - WRITES);
    }

    @Override public void deviceWrite() {
        deviceTouched = true;
    }

    /** Puts the machine back as it was before the most recent recorded step. False if there is nothing left to undo. */
    boolean undo() {
        if (depth == 0) return false;
        int i = (int) ((stepCount - 1) % STEPS);
        if (writeStarts[i] < lostBelow) {      // that step's memory changes have been overwritten in the ring
            depth = 0;
            return false;
        }
        byte[] ram = machine.bus().ram();
        while (writeCount > writeStarts[i]) {
            long w = writes[(int) (--writeCount % WRITES)];
            ram[(int) (w >>> 8)] = (byte) w;
        }
        Cpu cpu = machine.cpu();
        for (int r = 0; r < registerCount; r++) cpu.setRegister(r, registers[i * registerCount + r]);
        if (devices[i] != null) {
            deviceState = devices[i];
            restoreDevices(deviceState);
        }
        machine.rewind(Machine.State.values()[states[i]], faults[i], stepsBefore[i]);
        stepCount--;
        depth--;
        return true;
    }

    private byte[] captureDevices() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(320);
            DataOutputStream out = new DataOutputStream(bytes);
            machine.redstone().save(out);
            machine.console().save(out);
            machine.hsm().save(out);
            machine.mpu().save(out);
            machine.drive().save(out);
            machine.timer().save(out);
            byte[] now = bytes.toByteArray();
            return deviceState != null && Arrays.equals(now, deviceState) ? deviceState : now;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void restoreDevices(byte[] state) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(state));
            machine.redstone().load(in);
            machine.console().load(in);
            machine.hsm().load(in);
            machine.mpu().load(in);
            machine.drive().load(in);
            machine.timer().load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
