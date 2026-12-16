package minecorruption.core.msp430;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import minecorruption.core.Bus;
import minecorruption.core.Cpu;
import minecorruption.core.CpuFault;

/**
 * MSP430 core: 27 instructions, 7 addressing modes, constant generators.
 * No interrupts are modelled, so setting CPUOFF simply ends the program.
 * Word accesses ignore bit 0 of the address, as the hardware does; an odd PC is a fault.
 */
public final class Msp430Cpu implements Cpu {
    public static final int PC = 0, SP = 1, SR = 2, CG = 3;
    public static final int F_C = 0x0001, F_Z = 0x0002, F_N = 0x0004, F_CPUOFF = 0x0010, F_V = 0x0100;
    static final List<String> NAMES = List.of(
            "pc", "sp", "sr", "cg", "r4", "r5", "r6", "r7", "r8", "r9", "r10", "r11", "r12", "r13", "r14", "r15");

    private static final int LOC_REG = -1, LOC_NONE = -2;

    private final Bus bus;
    private final int[] r = new int[16];
    /** Where the most recently resolved operand lives: LOC_REG, LOC_NONE (a constant), or a memory address. */
    private int loc, locReg;

    public Msp430Cpu(Bus bus) {
        this.bus = bus;
    }

    @Override public void reset() {
        Arrays.fill(r, 0);
        r[PC] = rd16(0xFFFE);
    }

    @Override public boolean halted() { return (r[SR] & F_CPUOFF) != 0; }
    @Override public int pc() { return r[PC]; }
    @Override public List<String> registerNames() { return NAMES; }
    @Override public int registerBits() { return 16; }
    @Override public int register(int i) { return r[i]; }
    @Override public void setRegister(int i, int v) { r[i] = v & 0xFFFF; }

    @Override public String flags() {
        int sr = r[SR];
        return ((sr & F_V) != 0 ? "V" : "-") + ((sr & F_N) != 0 ? "N" : "-")
                + ((sr & F_Z) != 0 ? "Z" : "-") + ((sr & F_C) != 0 ? "C" : "-");
    }

    @Override public void save(DataOutput out) throws IOException {
        for (int v : r) out.writeShort(v);
    }

    @Override public void load(DataInput in) throws IOException {
        for (int i = 0; i < 16; i++) r[i] = in.readUnsignedShort();
    }

    // ---- memory -------------------------------------------------------------

    private int rd16(int a) {
        a &= 0xFFFE;
        return bus.read8(a) | bus.read8(a + 1) << 8;
    }

    private void wr16(int a, int v) {
        a &= 0xFFFE;
        bus.write8(a, v & 0xFF);
        bus.write8(a + 1, (v >> 8) & 0xFF);
    }

    private int rd(int a, boolean bw) { return bw ? bus.read8(a) : rd16(a); }

    private void wr(int a, int v, boolean bw) {
        if (bw) bus.write8(a, v & 0xFF);
        else wr16(a, v);
    }

    private int fetch() {
        int w = rd16(r[PC]);
        r[PC] = (r[PC] + 2) & 0xFFFF;
        return w;
    }

    // ---- operands -----------------------------------------------------------

    /** Address for x(Rn), with the special cases: x(PC) is PC-relative, x(SR) is absolute. */
    private int indexed(int reg) {
        int extAddr = r[PC];
        int x = fetch();
        int base = reg == PC ? extAddr : (reg == SR || reg == CG) ? 0 : r[reg];
        return (base + x) & 0xFFFF;
    }

    /** Resolves a source-style operand, returns its value and leaves its location in {@link #loc}. */
    private int operand(int reg, int as, boolean bw) {
        int v;
        switch (as) {
            case 0 -> {
                if (reg == CG) return constant(0);
                loc = LOC_REG;
                locReg = reg;
                v = r[reg];
            }
            case 1 -> {
                if (reg == CG) return constant(1);
                loc = indexed(reg);
                v = rd(loc, bw);
            }
            case 2 -> {
                if (reg == SR) return constant(4);
                if (reg == CG) return constant(2);
                loc = r[reg];
                v = rd(loc, bw);
            }
            default -> {
                if (reg == SR) return constant(8);
                if (reg == CG) return constant(bw ? 0xFF : 0xFFFF);
                loc = r[reg];
                v = rd(loc, bw);
                // PC and SP always move by a whole word so they stay aligned
                r[reg] = (r[reg] + (bw && reg != PC && reg != SP ? 1 : 2)) & 0xFFFF;
            }
        }
        return bw ? v & 0xFF : v;
    }

    private int constant(int v) {
        loc = LOC_NONE;
        return v;
    }

    private void store(int v, boolean bw) {
        if (loc == LOC_REG) r[locReg] = v & (bw ? 0xFF : 0xFFFF);   // byte ops clear the high byte
        else if (loc != LOC_NONE) wr(loc, v, bw);
    }

    // ---- flags --------------------------------------------------------------

    private boolean carry() { return (r[SR] & F_C) != 0; }

    private void flags(int res, boolean bw, boolean c, boolean v) {
        int sr = r[SR] & ~(F_C | F_Z | F_N | F_V);
        if (c) sr |= F_C;
        if ((res & (bw ? 0xFF : 0xFFFF)) == 0) sr |= F_Z;
        if ((res & (bw ? 0x80 : 0x8000)) != 0) sr |= F_N;
        if (v) sr |= F_V;
        r[SR] = sr;
    }

    /** a + b + c with full flags. Subtraction is addition of the complement, so it comes through here too. */
    private int add(int a, int b, int c, boolean bw) {
        int mask = bw ? 0xFF : 0xFFFF, sign = bw ? 0x80 : 0x8000;
        int sum = a + b + c, res = sum & mask;
        flags(res, bw, sum > mask, (~(a ^ b) & (a ^ res) & sign) != 0);
        return res;
    }

    private int dadd(int a, int b, boolean bw) {
        int c = carry() ? 1 : 0, res = 0;
        for (int shift = 0; shift < (bw ? 8 : 16); shift += 4) {
            int d = ((a >> shift) & 0xF) + ((b >> shift) & 0xF) + c;
            c = d >= 10 ? 1 : 0;
            if (c == 1) d -= 10;
            res |= (d & 0xF) << shift;
        }
        flags(res, bw, c == 1, (r[SR] & F_V) != 0);
        return res;
    }

    // ---- execution ----------------------------------------------------------

    @Override public void step() {
        int at = r[PC];
        if ((at & 1) != 0) throw new CpuFault("insn address unaligned");
        try {
            bus.checkExecute(at);
            int w = fetch();
            boolean ok = switch (w >>> 12) {
                case 0 -> false;
                case 1 -> singleOperand(w);
                case 2, 3 -> jump(w);
                default -> doubleOperand(w);
            };
            if (!ok) throw new CpuFault(String.format("illegal instruction %04x", w));
        } catch (CpuFault f) {
            r[PC] = at;         // leave pc on the instruction that faulted, for the debugger
            throw f;
        }
    }

    private boolean jump(int w) {
        int sr = r[SR];
        boolean c = (sr & F_C) != 0, z = (sr & F_Z) != 0, n = (sr & F_N) != 0, v = (sr & F_V) != 0;
        boolean take = switch ((w >> 10) & 7) {
            case 0 -> !z;
            case 1 -> z;
            case 2 -> !c;
            case 3 -> c;
            case 4 -> n;
            case 5 -> n == v;
            case 6 -> n != v;
            default -> true;
        };
        if (take) {
            int off = w & 0x3FF;
            if ((off & 0x200) != 0) off -= 0x400;
            r[PC] = (r[PC] + 2 * off) & 0xFFFF;
        }
        return true;
    }

    private boolean singleOperand(int w) {
        if ((w & 0x0C00) != 0) return false;
        int opc = (w >> 7) & 7, as = (w >> 4) & 3, reg = w & 0xF;
        boolean bw = (w & 0x40) != 0;
        if (opc == 7 || (bw && (opc == 1 || opc == 3 || opc >= 5))) return false;
        if (opc == 6) {                                   // RETI
            r[SR] = rd16(r[SP]);
            r[PC] = rd16(r[SP] + 2);
            r[SP] = (r[SP] + 4) & 0xFFFF;
            return true;
        }
        int v = operand(reg, as, bw);
        int sign = bw ? 0x80 : 0x8000;
        switch (opc) {
            case 0 -> {                                   // RRC
                int res = (v >> 1) | (carry() ? sign : 0);
                flags(res, bw, (v & 1) != 0, false);
                store(res, bw);
            }
            case 1 -> store((v << 8 | v >> 8) & 0xFFFF, false);   // SWPB
            case 2 -> {                                   // RRA
                int res = (v >> 1) | (v & sign);
                flags(res, bw, (v & 1) != 0, false);
                store(res, bw);
            }
            case 3 -> {                                   // SXT
                int res = (v & 0x80) != 0 ? v | 0xFF00 : v & 0x00FF;
                flags(res, false, res != 0, false);
                store(res, false);
            }
            case 4 -> {                                   // PUSH
                r[SP] = (r[SP] - 2) & 0xFFFF;
                if (as == 0 && reg == SP) v = r[SP];      // PUSH SP stores the already-decremented value
                wr(r[SP], v, bw);
            }
            default -> {                                  // CALL
                r[SP] = (r[SP] - 2) & 0xFFFF;
                wr16(r[SP], r[PC]);
                r[PC] = v;
            }
        }
        return true;
    }

    private boolean doubleOperand(int w) {
        int op = w >>> 12, sreg = (w >> 8) & 0xF, as = (w >> 4) & 3, dreg = w & 0xF;
        boolean bw = (w & 0x40) != 0, indexedDst = (w & 0x80) != 0;
        int mask = bw ? 0xFF : 0xFFFF, sign = bw ? 0x80 : 0x8000;

        int src = operand(sreg, as, bw);

        if (indexedDst) {
            loc = indexed(dreg);
        } else if (dreg == CG) {
            loc = LOC_NONE;
        } else {
            loc = LOC_REG;
            locReg = dreg;
        }
        int dst = 0;
        if (op != 4) {                                    // MOV never reads its destination
            dst = loc == LOC_REG ? r[dreg] & mask : loc == LOC_NONE ? 0 : rd(loc, bw);
        }

        switch (op) {
            case 0x4 -> store(src, bw);                                       // MOV
            case 0x5 -> store(add(dst, src, 0, bw), bw);                      // ADD
            case 0x6 -> store(add(dst, src, carry() ? 1 : 0, bw), bw);        // ADDC
            case 0x7 -> store(add(dst, ~src & mask, carry() ? 1 : 0, bw), bw); // SUBC
            case 0x8 -> store(add(dst, ~src & mask, 1, bw), bw);              // SUB
            case 0x9 -> add(dst, ~src & mask, 1, bw);                         // CMP
            case 0xA -> store(dadd(dst, src, bw), bw);                        // DADD
            case 0xB -> flags(dst & src, bw, (dst & src) != 0, false);        // BIT
            case 0xC -> store(dst & ~src, bw);                                // BIC
            case 0xD -> store(dst | src, bw);                                 // BIS
            case 0xE -> {                                                     // XOR
                int res = dst ^ src;
                flags(res, bw, res != 0, (dst & src & sign) != 0);
                store(res, bw);
            }
            default -> {                                                      // AND
                int res = dst & src;
                flags(res, bw, res != 0, false);
                store(res, bw);
            }
        }
        return true;
    }
}
