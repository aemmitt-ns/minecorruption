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

    public enum Stop { BUDGET, BREAKPOINT, WATCHPOINT, WAITING_INPUT, HALTED, FAULTED, SLEEPING }

    /** Something to stop on when it changes: a register, or {@code length} bytes of memory. */
    public record Watch(boolean register, int target, int length) {}

    private static final int MAGIC = 0x4D434F52, VERSION = 5;   // "MCOR"

    private final Architecture arch;
    private final Firmware firmware;
    private final Bus bus;
    private final Cpu cpu;
    private final RedstonePort redstone = new RedstonePort();
    private final Console console = new Console();
    private final Rng rng = new Rng();
    private final Hsm hsm;
    private final Mpu mpu;
    private final DiskDrive drive;
    private final Timer timer = new Timer();
    private final Set<Integer> breakpoints = new TreeSet<>();
    private State state;
    private String faultMessage;
    private boolean resumingFromBreakpoint;
    private long steps;
    private History history;                              // only debugger copies keep one
    private final java.util.List<Watch> watches = new java.util.ArrayList<>();
    private long[] watched = new long[0];                 // each watch's value when last looked at
    private String watchMessage;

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
        drive = new DiskDrive(bus);
        bus.map(arch.ioBase() + 0x50, drive);
        bus.map(arch.ioBase() + 0x60, timer);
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
        drive.reset();
        timer.reset();
        cpu.reset();
        state = State.RUNNING;
        faultMessage = null;
        resumingFromBreakpoint = false;
        steps = 0;
        if (history != null) history.clear();
    }

    // ---- stepping backwards --------------------------------------------------

    /** Starts remembering steps so they can be undone. Costs a little on every step, so only debugger copies do it. */
    public void enableHistory() {
        if (history == null) {
            history = new History(this);
            bus.setJournal(history);
        }
    }

    /** How many steps can be undone right now. */
    public int undoable() {
        return history == null ? 0 : history.depth();
    }

    /**
     * Undoes the most recent step (or delivery of input). Registers, memory and device
     * state go back; text already printed and random numbers already drawn do not.
     */
    public boolean stepBack() {
        if (history == null || !history.undo()) return false;
        resumingFromBreakpoint = false;
        return true;
    }

    void rewind(State state, String faultMessage, long steps) {
        this.state = state;
        this.faultMessage = faultMessage;
        this.steps = steps;
    }

    // ---- watchpoints ---------------------------------------------------------

    public java.util.List<Watch> watches() {
        return watches;
    }

    /** Why the last run stopped at a watchpoint: what changed, from what, to what. */
    public String watchMessage() {
        return watchMessage;
    }

    private long watchedValue(Watch w) {
        if (w.register()) return cpu.register(w.target());
        long v = 0;
        for (int i = w.length() - 1; i >= 0; i--) v = v << 8 | (bus.ram()[(w.target() + i) & (bus.size() - 1)] & 0xFF);
        return v;
    }

    /** Notes every watch's current value, so that only changes from now on count. */
    public void syncWatches() {
        watched = new long[watches.size()];
        for (int i = 0; i < watched.length; i++) watched[i] = watchedValue(watches.get(i));
    }

    /** True if a watched value has changed since it was last looked at; {@link #watchMessage()} says which. */
    public boolean watchTriggered() {
        if (watched.length != watches.size()) syncWatches();
        boolean hit = false;
        for (int i = 0; i < watched.length; i++) {
            Watch w = watches.get(i);
            long now = watchedValue(w);
            if (now == watched[i]) continue;
            if (!hit) {
                String name = w.register() ? cpu.registerNames().get(w.target()) : String.format("%04x", w.target());
                int digits = w.register() ? (cpu.registerBits() + 3) / 4 : w.length() * 2;
                watchMessage = String.format("%s changed: %0" + digits + "x -> %0" + digits + "x", name, watched[i], now);
            }
            watched[i] = now;
            hit = true;
        }
        return hit;
    }

    public void setHost(Host host) {
        redstone.host = host;
        console.host = host;
        drive.host = host;
    }

    /** Runs up to {@code budget} instructions, stopping early at a breakpoint or when the machine can't go on. */
    public Stop run(int budget) {
        if (!watches.isEmpty()) syncWatches();
        while (true) {
            switch (state) {
                case WAITING_INPUT -> { return Stop.WAITING_INPUT; }
                case HALTED -> { return Stop.HALTED; }
                case FAULTED -> { return Stop.FAULTED; }
                default -> {}
            }
            if (timer.sleeping()) return Stop.SLEEPING;
            if (budget-- <= 0) return Stop.BUDGET;
            if (!resumingFromBreakpoint && breakpoints.contains(cpu.pc())) {
                resumingFromBreakpoint = true;
                return Stop.BREAKPOINT;
            }
            step();
            if (!watches.isEmpty() && watchTriggered()) return Stop.WATCHPOINT;
        }
    }

    /** Executes one instruction, ignoring breakpoints. Does nothing unless the machine is running. */
    public void step() {
        if (state != State.RUNNING || timer.sleeping()) return;
        resumingFromBreakpoint = false;
        if (history != null) history.begin();
        try {
            cpu.step();
            steps++;
            if (cpu.halted() || timer.rebootRequested()) state = State.HALTED;     // a reboot is for the host to carry out
            else if (console.waiting()) state = State.WAITING_INPUT;
        } catch (CpuFault f) {
            state = State.FAULTED;
            faultMessage = f.getMessage();
        }
        if (history != null) history.end();
    }

    /** Answers a pending console read. See {@link Console} for exactly what gets written. */
    public void provideInput(byte[] data) {
        if (state != State.WAITING_INPUT) throw new IllegalStateException("machine is not waiting for input");
        int max = console.maxLength(), addr = console.bufferAddress();
        int n = Math.min(max, data.length);
        if (history != null) {
            if (n > History.WRITES) history.clear();          // too much to remember: undo stops here
            history.begin();
            history.deviceWrite();
        }
        console.complete(n);
        state = State.RUNNING;
        try {
            // exactly the bytes that arrived: marking the end is the program's business, not the device's
            for (int i = 0; i < n; i++) bus.write8(addr + i, data[i]);
        } catch (CpuFault f) {          // the buffer reached into a write-protected page
            state = State.FAULTED;
            faultMessage = f.getMessage();
        }
        if (history != null) history.end();
    }

    /** Complete machine state, for saving with the block and for {@link #mirror()}. Breakpoints and the disk in the drive are not included. */
    public byte[] snapshot() {
        return snapshotAs(VERSION);
    }

    /** The snapshot as an earlier version of the mod would have written it, to check that those still load. */
    byte[] snapshotAs(int version) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(bus.size() + 256);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(MAGIC);
            out.writeInt(version);
            out.writeUTF(arch.id());
            out.writeByte(state.ordinal());
            out.writeUTF(faultMessage == null ? "" : faultMessage);
            out.writeLong(steps);
            cpu.save(out);
            redstone.save(out);
            console.save(out);
            if (version >= 4) hsm.save(out);
            else hsm.saveLegacy(out);
            mpu.save(out);
            if (version >= 3) drive.save(out);
            if (version >= 5) timer.save(out);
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
            if (version < 2 || version > VERSION) throw new IllegalArgumentException("unsupported snapshot version " + version);
            String id = in.readUTF();
            if (!id.equals(arch.id())) throw new IllegalArgumentException("snapshot is for " + id + ", not " + arch.id());
            state = State.values()[in.readByte()];
            String fault = in.readUTF();
            faultMessage = fault.isEmpty() ? null : fault;
            steps = in.readLong();
            cpu.load(in);
            redstone.load(in);
            console.load(in);
            if (version >= 4) hsm.load(in);         // version 4 added the registers for giving the secret out
            else hsm.loadLegacy(in);
            mpu.load(in);
            if (version >= 3) drive.load(in);       // version 2 is from before there was a drive
            else drive.reset();
            if (version >= 5) timer.load(in);       // version 5 added the timer
            else timer.reset();
            in.readFully(bus.ram());
            resumingFromBreakpoint = false;
            if (history != null) history.clear();
        } catch (IOException e) {
            throw new IllegalArgumentException("truncated snapshot", e);
        }
    }

    /**
     * An independent copy in the same state, attached to no host. This is what the
     * debugger works on: nothing done to the copy can reach the real block. The copy
     * does not get the security module's secret or the random generator's state. It does
     * get a copy of the disk in the drive, so a program that uses one can be followed.
     */
    public Machine mirror() {
        Machine copy = new Machine(arch, firmware);
        copy.timer.setInstant(true);        // nobody keeps time for a copy
        copy.restore(snapshot());
        if (drive.disk() != null) copy.drive.insert(drive.disk().copy());
        return copy;
    }

    /**
     * A new run of the same program, attached to no host: as if a second computer with the same
     * firmware had just been switched on beside this one. Nothing of this machine's memory,
     * registers or progress goes with it, so whatever this run has worked out or drawn at random
     * stays private to it. It does get the redstone signals arriving now and a copy of the disk
     * in the drive, since a program may need either to run at all.
     */
    public Machine fresh() {
        Machine copy = new Machine(arch, firmware);
        copy.timer.setInstant(true);
        for (int face = 0; face < RedstonePort.FACES.size(); face++) copy.redstone.setInput(face, redstone.input(face));
        if (drive.disk() != null) copy.drive.insert(drive.disk().copy());
        return copy;
    }

    // ---- time ---------------------------------------------------------------------

    /** One game tick has passed. Whoever runs the machine calls this twenty times a second. */
    public void tick() {
        timer.tick();
    }

    /** True while the program has asked to wait: it runs no instructions until enough ticks have passed. */
    public boolean sleeping() {
        return timer.sleeping();
    }

    /**
     * For a machine nobody keeps time for (a debugger's copy, a test): a sleep is over the
     * moment it starts, and only the clock moves on.
     */
    public void setInstantSleep(boolean instant) {
        timer.setInstant(instant);
    }

    /** Ticks of sleep skipped so far under {@link #setInstantSleep}. */
    public long sleepSkipped() {
        return timer.skipped();
    }

    /**
     * True once the program has asked to be restarted. The machine has stopped; it is for
     * whoever runs it to call {@link #reset()}, along with whatever else a restart means there.
     */
    public boolean rebootRequested() {
        return timer.rebootRequested();
    }

    public Timer timer() { return timer; }

    public Architecture architecture() { return arch; }
    public Firmware firmware() { return firmware; }
    public Bus bus() { return bus; }
    public Cpu cpu() { return cpu; }
    public RedstonePort redstone() { return redstone; }
    public Console console() { return console; }
    public Rng rng() { return rng; }
    public Hsm hsm() { return hsm; }
    public Mpu mpu() { return mpu; }
    public DiskDrive drive() { return drive; }
    public Set<Integer> breakpoints() { return breakpoints; }
    public State state() { return state; }
    public String faultMessage() { return faultMessage; }
    public long steps() { return steps; }
}
