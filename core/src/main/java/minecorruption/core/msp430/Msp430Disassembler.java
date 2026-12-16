package minecorruption.core.msp430;

import minecorruption.core.Bus;
import minecorruption.core.Disassembler;

/** Disassembles in the lowercase "mov #0x4400, sp" style, using the usual emulated mnemonics (ret, pop, clr, ...). */
public final class Msp430Disassembler implements Disassembler {
    private static final String[] DOUBLE = {
            "mov", "add", "addc", "subc", "sub", "cmp", "dadd", "bit", "bic", "bis", "xor", "and"};
    private static final String[] SINGLE = {"rrc", "swpb", "rra", "sxt", "push", "call", "reti"};
    private static final String[] JUMP = {"jnz", "jz", "jnc", "jc", "jn", "jge", "jl", "jmp"};

    /** Reads successive words starting at an address. */
    private static final class Cursor {
        final Bus bus;
        int pos;

        Cursor(Bus bus, int pos) {
            this.bus = bus;
            this.pos = pos;
        }

        int word() {
            int w = bus.read8(pos) | bus.read8(pos + 1) << 8;
            pos += 2;
            return w;
        }
    }

    /** A decoded operand. {@code constant} is non-null when it came from a constant generator. */
    private record Operand(String text, Integer constant) {}

    @Override public Insn decode(Bus bus, int address) {
        Cursor c = new Cursor(bus, address);
        int w = c.word();
        String text = switch (w >>> 12) {
            case 0 -> null;
            case 1 -> single(w, c);
            case 2, 3 -> jump(w, c);
            default -> dbl(w, c);
        };
        if (text == null) return new Insn(address, 2, String.format(".word 0x%04x", w));
        return new Insn(address, c.pos - address, text);
    }

    private static String reg(int n) { return Msp430Cpu.NAMES.get(n); }

    private static Operand konst(int v) {
        return new Operand(v < 0 ? "#-0x" + Integer.toHexString(-v) : "#0x" + Integer.toHexString(v), v);
    }

    private static String indexed(int reg, Cursor c) {
        if (reg == Msp430Cpu.PC) {
            int ext = c.pos;
            return String.format("0x%04x", (ext + c.word()) & 0xFFFF);
        }
        int x = c.word();
        if (reg == Msp430Cpu.SR) return String.format("&0x%04x", x);
        return (x >= 0x8000 ? "-0x" + Integer.toHexString(0x10000 - x) : "0x" + Integer.toHexString(x))
                + "(" + reg(reg) + ")";
    }

    private static Operand source(int reg, int as, boolean bw, Cursor c) {
        switch (as) {
            case 0:
                return reg == Msp430Cpu.CG ? konst(0) : new Operand(reg(reg), null);
            case 1:
                return reg == Msp430Cpu.CG ? konst(1) : new Operand(indexed(reg, c), null);
            case 2:
                if (reg == Msp430Cpu.SR) return konst(4);
                if (reg == Msp430Cpu.CG) return konst(2);
                return new Operand("@" + reg(reg), null);
            default:
                if (reg == Msp430Cpu.SR) return konst(8);
                if (reg == Msp430Cpu.CG) return konst(-1);
                if (reg == Msp430Cpu.PC) {
                    int imm = c.word();
                    // A byte instruction only uses the low byte, but show whatever the word really holds
                    return new Operand("#0x" + Integer.toHexString(imm), null);
                }
                return new Operand("@" + reg(reg) + "+", null);
        }
    }

    private static String jump(int w, Cursor c) {
        int off = w & 0x3FF;
        if ((off & 0x200) != 0) off -= 0x400;
        return String.format("%s #0x%04x", JUMP[(w >> 10) & 7], (c.pos + 2 * off) & 0xFFFF);
    }

    private static String single(int w, Cursor c) {
        if ((w & 0x0C00) != 0) return null;
        int opc = (w >> 7) & 7, as = (w >> 4) & 3, reg = w & 0xF;
        boolean bw = (w & 0x40) != 0;
        if (opc == 7 || (bw && (opc == 1 || opc == 3 || opc >= 5))) return null;
        if (opc == 6) return "reti";
        return SINGLE[opc] + (bw ? ".b " : " ") + source(reg, as, bw, c).text;
    }

    private static String dbl(int w, Cursor c) {
        int op = w >>> 12, sreg = (w >> 8) & 0xF, as = (w >> 4) & 3, dreg = w & 0xF;
        boolean bw = (w & 0x40) != 0, indexedDst = (w & 0x80) != 0;
        Operand s = source(sreg, as, bw, c);
        String d = indexedDst ? indexed(dreg, c) : reg(dreg);
        String sfx = bw ? ".b " : " ";
        boolean toReg = !indexedDst;
        int k = s.constant == null ? Integer.MIN_VALUE : s.constant;
        boolean popSrc = as == 3 && sreg == Msp430Cpu.SP;

        String alias = null;
        switch (DOUBLE[op - 4]) {
            case "mov" -> {
                if (toReg && dreg == Msp430Cpu.PC && !bw) return popSrc ? "ret" : "br " + s.text;
                if (popSrc) alias = "pop";
                else if (k == 0 && toReg && dreg == Msp430Cpu.CG && !bw) return "nop";
                else if (k == 0) alias = "clr";
            }
            case "cmp" -> { if (k == 0) alias = "tst"; }
            case "add" -> {
                if (k == 1) alias = "inc";
                else if (k == 2) alias = "incd";
                else if (as == 0 && toReg && sreg == dreg && sreg != Msp430Cpu.CG) alias = "rla";
            }
            case "addc" -> {
                if (k == 0) alias = "adc";
                else if (as == 0 && toReg && sreg == dreg && sreg != Msp430Cpu.CG) alias = "rlc";
            }
            case "sub" -> {
                if (k == 1) alias = "dec";
                else if (k == 2) alias = "decd";
            }
            case "subc" -> { if (k == 0) alias = "sbc"; }
            case "dadd" -> { if (k == 0) alias = "dadc"; }
            case "xor" -> { if (k == -1) alias = "inv"; }
            case "bic", "bis" -> {
                if (toReg && dreg == Msp430Cpu.SR && !bw) {
                    boolean set = op == 0xD;
                    switch (k) {
                        case 1: return set ? "setc" : "clrc";
                        case 2: return set ? "setz" : "clrz";
                        case 4: return set ? "setn" : "clrn";
                        case 8: return set ? "eint" : "dint";
                        default:
                    }
                }
            }
            default -> {}
        }
        if (alias != null) return alias + sfx + d;
        return DOUBLE[op - 4] + sfx + s.text + ", " + d;
    }
}
