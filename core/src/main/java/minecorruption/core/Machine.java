package minecorruption.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Set;
import java.util.TreeSet;

/** A CPU, its memory and the standard devices, plus run control. */
public final class Machine {
    public enum State { RUNNING, WAITING_INPUT, HALTED, FAULTED }

    public enum Stop { BUDGET, BREAKPOINT, WAITING_INPUT, HALTED, FAULTED }

    private static final int MAGIC = 0x4D434F52, VERSION = 2;   // "MCOR"

    private final Architecture arch;
    private final Firmware firmware;
    private final Bus bus;
    private final Cpu cpu;
    private final RedstonePort redstone = new RedstonePort();
    private final Console console = new Console();
    private final Rng rng = new Rng();
    private final Hsm hsm;
    private final Mpu mpu;
    private final Set<Integer> breakpoints = new TreeSet<>();
    private State state;
    private String faultMessage;
    private boolean resumingFromBreakpoint;
    private long steps;

    public Machine(Architecture arch, Firmware firmware) {
        this.arch = arch;
        this.firmware = firmware;
        bus = new Bus(arch.addressBits());
        bus.map(arch.ioBase(), redstone);
        bus.map(arch.ioBase() + 0x10, console);
        bus.map(arch.ioBase() + 0x20, rng);
        hsm = new Hsm(bus, redstone);
        bus.map(arch.ioBase() + 0x30, hsm);
        mpu = new Mpu(bus.size());
        bus.map(arch.ioBase() + 0x40, mpu);
        bus.setGuard(mpu);
        cpu = arch.createCpu(bus);
        reset();
    }

    /** Power cycle: memory is wiped and the firmware reloaded, as if the block had just been placed. */
    public void reset() {
        bus.clear();
        for (Firmware.Segment s : firmware.segments()) bus.load(s.address(), s.data());
        redstone.reset();
        console.reset();
        hsm.reset();
        mpu.reset();
        cpu.reset();
        state = State.RUNNING;
        faultMessage = null;
        resumingFromBreakpoint = false;
        steps = 0;
    }

    public void setHost(Host host) {
        redstone.host = host;
        console.host = host;
    }

    /** Runs up to {@code budget} instructions, stopping early at a breakpoint or when the machine can't go on. */
    public Stop run(int budget) {
        while (true) {
            switch (state) {
                case WAITING_INPUT -> { return Stop.WAITING_INPUT; }
                case HALTED -> { return Stop.HALTED; }
                case FAULTED -> { return Stop.FAULTED; }
                default -> {}
            }
            if (budget-- <= 0) return Stop.BUDGET;
            if (!resumingFromBreakpoint && breakpoints.contains(cpu.pc())) {
                resumingFromBreakpoint = true;
                return Stop.BREAKPOINT;
            }
            step();
        }
    }

    /** Executes one instruction, ignoring breakpoints. Does nothing unless the machine is running. */
    public void step() {
        if (state != State.RUNNING) return;
        resumingFromBreakpoint = false;
        try {
            cpu.step();
            steps++;
        } catch (CpuFault f) {
            state = State.FAULTED;
            faultMessage = f.getMessage();
            return;
        }
        if (cpu.halted()) state = State.HALTED;
        else if (console.waiting()) state = State.WAITING_INPUT;
    }

    /** Answers a pending console read. See {@link Console} for exactly what gets written. */
    public void provideInput(byte[] data) {
        if (state != State.WAITING_INPUT) throw new IllegalStateException("machine is not waiting for input");
        int max = console.maxLength(), addr = console.bufferAddress();
        int n = Math.min(max, data.length);
        console.complete(n);
        state = State.RUNNING;
        try {
            for (int i = 0; i < n; i++) bus.write8(addr + i, data[i]);
            if (n < max) bus.write8(addr + n, 0);
        } catch (CpuFault f) {          // the buffer reached into a write-protected page
            state = State.FAULTED;
            faultMessage = f.getMessage();
        }
    }

    /** Complete machine state, for saving with the block and for {@link #mirror()}. Breakpoints are not included. */
    public byte[] snapshot() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(bus.size() + 256);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(arch.id());
            out.writeByte(state.ordinal());
            out.writeUTF(faultMessage == null ? "" : faultMessage);
            out.writeLong(steps);
            cpu.save(out);
            redstone.save(out);
            console.save(out);
            hsm.save(out);
            mpu.save(out);
            out.write(bus.ram());
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Loads a snapshot. Does not notify the host; the host should re-read outputs afterwards. */
    public void restore(byte[] snapshot) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(snapshot));
            if (in.readInt() != MAGIC) throw new IllegalArgumentException("not a machine snapshot");
            int version = in.readInt();
            if (version != VERSION) throw new IllegalArgumentException("unsupported snapshot version " + version);
            String id = in.readUTF();
            if (!id.equals(arch.id())) throw new IllegalArgumentException("snapshot is for " + id + ", not " + arch.id());
            state = State.values()[in.readByte()];
            String fault = in.readUTF();
            faultMessage = fault.isEmpty() ? null : fault;
            steps = in.readLong();
            cpu.load(in);
            redstone.load(in);
            console.load(in);
            hsm.load(in);
            mpu.load(in);
            in.readFully(bus.ram());
            resumingFromBreakpoint = false;
        } catch (IOException e) {
            throw new IllegalArgumentException("truncated snapshot", e);
        }
    }

    /**
     * An independent copy in the same state, attached to no host. This is what the
     * debugger works on: nothing done to the copy can reach the real block. The copy
     * does not get the security module's secret or the random generator's state.
     */
    public Machine mirror() {
        Machine copy = new Machine(arch, firmware);
        copy.restore(snapshot());
        return copy;
    }

    public Architecture architecture() { return arch; }
    public Firmware firmware() { return firmware; }
    public Bus bus() { return bus; }
    public Cpu cpu() { return cpu; }
    public RedstonePort redstone() { return redstone; }
    public Console console() { return console; }
    public Rng rng() { return rng; }
    public Hsm hsm() { return hsm; }
    public Mpu mpu() { return mpu; }
    public Set<Integer> breakpoints() { return breakpoints; }
    public State state() { return state; }
    public String faultMessage() { return faultMessage; }
    public long steps() { return steps; }
}
