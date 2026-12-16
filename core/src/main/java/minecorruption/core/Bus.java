package minecorruption.core;

import java.util.Arrays;

/** Byte-addressed memory with devices mapped over it. Endianness is the CPU's business. */
public final class Bus {
    /** Vetoes RAM writes and instruction fetches by throwing {@link CpuFault}. Device registers are exempt. */
    public interface Guard {
        void checkWrite(int address);

        void checkExecute(int address);
    }

    /** Told about every change, so that it can be undone. */
    interface Journal {
        void ramWrite(int address, int oldValue);

        void deviceWrite();
    }

    private record Mapping(int base, int end, Device device) {}

    private final byte[] ram;
    private final int mask;
    private Mapping[] mappings = new Mapping[0];
    private int ioLo = Integer.MAX_VALUE, ioHi = -1;
    private Guard guard;
    private Journal journal;

    public Bus(int addressBits) {
        ram = new byte[1 << addressBits];
        mask = ram.length - 1;
    }

    public void map(int base, Device device) {
        mappings = Arrays.copyOf(mappings, mappings.length + 1);
        mappings[mappings.length - 1] = new Mapping(base, base + device.size(), device);
        ioLo = Math.min(ioLo, base);
        ioHi = Math.max(ioHi, base + device.size() - 1);
    }

    public int size() {
        return ram.length;
    }

    public int read8(int addr) {
        addr &= mask;
        if (addr >= ioLo && addr <= ioHi) {
            for (Mapping m : mappings) {
                if (addr >= m.base && addr < m.end) return m.device.read(addr - m.base) & 0xFF;
            }
        }
        return ram[addr] & 0xFF;
    }

    public void write8(int addr, int value) {
        addr &= mask;
        if (addr >= ioLo && addr <= ioHi) {
            for (Mapping m : mappings) {
                if (addr >= m.base && addr < m.end) {
                    if (journal != null) journal.deviceWrite();
                    m.device.write(addr - m.base, value & 0xFF);
                    return;
                }
            }
        }
        if (guard != null) guard.checkWrite(addr);
        if (journal != null) journal.ramWrite(addr, ram[addr]);
        ram[addr] = (byte) value;
    }

    /** A write from outside the program (the debugger): reaches devices as usual, but ignores memory protection. */
    public void poke(int addr, int value) {
        Guard saved = guard;
        guard = null;
        try {
            write8(addr, value);
        } finally {
            guard = saved;
        }
    }

    void setJournal(Journal journal) {
        this.journal = journal;
    }

    public void setGuard(Guard guard) {
        this.guard = guard;
    }

    /** A CPU calls this with the address of each instruction before fetching it. */
    public void checkExecute(int addr) {
        if (guard != null) guard.checkExecute(addr & mask);
    }

    /** Backing RAM, for snapshots. Device registers are not in here. */
    public byte[] ram() {
        return ram;
    }

    /** Copies bytes straight into RAM, bypassing devices. Used to load firmware. */
    public void load(int addr, byte[] data) {
        for (int i = 0; i < data.length; i++) ram[(addr + i) & mask] = data[i];
    }

    public void clear() {
        Arrays.fill(ram, (byte) 0);
    }
}
