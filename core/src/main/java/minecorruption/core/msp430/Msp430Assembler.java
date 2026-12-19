package minecorruption.core.msp430;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import minecorruption.core.Console;
import minecorruption.core.DiskDrive;
import minecorruption.core.Firmware;
import minecorruption.core.Hsm;
import minecorruption.core.Mpu;
import minecorruption.core.RedstonePort;
import minecorruption.core.Timer;
import minecorruption.core.Rng;

/**
 * A small two-pass MSP430 assembler.
 * <p>
 * Syntax: {@code label: mnemonic[.b] src, dst ; comment}. Operands are {@code rN} (also pc, sp, sr, cg),
 * {@code x(rN)}, {@code &addr}, {@code @rN}, {@code @rN+}, {@code #imm}, or a bare address (PC-relative).
 * Expressions are numbers, 'c' characters and symbols joined by + and -.
 * Directives: .org .word .byte .ascii .asciz .space .align .equ
 * <p>
 * The device registers (RS_IN_*, RS_OUT_*, and the face numbers FACE_FRONT to FACE_BOTTOM; CON_*, RNG, HSM_*, MPU_*, DISK_*, TIMER_*) are predefined.
 */
public final class Msp430Assembler {
    public static final class AsmException extends RuntimeException {
        private final int line;

        public AsmException(String message) {
            this(0, message);
        }

        public AsmException(int line, String message) {
            super(message);
            this.line = line;
        }

        /** The source line the problem is on, counting from 1, or 0 if it is not about one line. */
        public int line() {
            return line;
        }
    }

    private static final List<String> DOUBLE = List.of(
            "mov", "add", "addc", "subc", "sub", "cmp", "dadd", "bit", "bic", "bis", "xor", "and");
    private static final List<String> SINGLE = List.of("rrc", "swpb", "rra", "sxt", "push", "call");
    private static final Map<String, Integer> JUMPS = Map.ofEntries(
            Map.entry("jnz", 0), Map.entry("jne", 0), Map.entry("jz", 1), Map.entry("jeq", 1),
            Map.entry("jnc", 2), Map.entry("jlo", 2), Map.entry("jc", 3), Map.entry("jhs", 3),
            Map.entry("jn", 4), Map.entry("jge", 5), Map.entry("jl", 6), Map.entry("jmp", 7));
    /** Emulated instructions with no operand of their own: the full replacement. */
    private static final Map<String, String[]> FIXED = Map.ofEntries(
            Map.entry("ret", new String[] {"mov", "@sp+", "pc"}),
            Map.entry("nop", new String[] {"mov", "#0", "cg"}),
            Map.entry("clrc", new String[] {"bic", "#1", "sr"}), Map.entry("setc", new String[] {"bis", "#1", "sr"}),
            Map.entry("clrz", new String[] {"bic", "#2", "sr"}), Map.entry("setz", new String[] {"bis", "#2", "sr"}),
            Map.entry("clrn", new String[] {"bic", "#4", "sr"}), Map.entry("setn", new String[] {"bis", "#4", "sr"}),
            Map.entry("dint", new String[] {"bic", "#8", "sr"}), Map.entry("eint", new String[] {"bis", "#8", "sr"}));
    /** Emulated instructions taking a destination: real mnemonic and the source to put in front of it. */
    private static final Map<String, String[]> UNARY = Map.ofEntries(
            Map.entry("pop", new String[] {"mov", "@sp+"}), Map.entry("clr", new String[] {"mov", "#0"}),
            Map.entry("tst", new String[] {"cmp", "#0"}), Map.entry("inc", new String[] {"add", "#1"}),
            Map.entry("incd", new String[] {"add", "#2"}), Map.entry("dec", new String[] {"sub", "#1"}),
            Map.entry("decd", new String[] {"sub", "#2"}), Map.entry("inv", new String[] {"xor", "#-1"}),
            Map.entry("adc", new String[] {"addc", "#0"}), Map.entry("sbc", new String[] {"subc", "#0"}),
            Map.entry("dadc", new String[] {"dadd", "#0"}));
    private static final Pattern LABEL = Pattern.compile("^([A-Za-z_.$][\\w.$]*):\\s*(.*)$");
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z_.$][\\w.$]*");

    private record Value(int v, boolean literal) {}

    /** as/reg are the encoding fields; ext is the extension word if any; symbolic means ext is PC-relative. */
    private record Operand(int as, int reg, Value ext, boolean symbolic) {}

    private final Map<String, Integer> predefined = new LinkedHashMap<>();
    private final Map<String, Integer> symbols = new LinkedHashMap<>();
    private final byte[] image = new byte[0x10000];
    private final boolean[] used = new boolean[0x10000];
    private boolean finalPass;
    private int pc;

    public Msp430Assembler(int ioBase) {
        int rs = ioBase, con = ioBase + 0x10;
        predefined.put("RS_IN", rs + RedstonePort.IN);
        predefined.put("RS_OUT", rs + RedstonePort.OUT);
        for (int f = 0; f < 6; f++) {
            String face = RedstonePort.FACES.get(f).toUpperCase(Locale.ROOT);
            predefined.put("RS_IN_" + face, rs + RedstonePort.IN + f);
            predefined.put("RS_OUT_" + face, rs + RedstonePort.OUT + f);
            predefined.put("FACE_" + face, f);      // the face's number, for code that takes one: RS_OUT(r15)
        }
        predefined.put("CON_TX", con + Console.TX);
        predefined.put("CON_BUF", con + Console.BUF);
        predefined.put("CON_LEN", con + Console.LEN);
        predefined.put("CON_CTL", con + Console.CTL);
        predefined.put("CON_CNT", con + Console.CNT);
        predefined.put("RNG", ioBase + 0x20 + Rng.VALUE);
        int hsm = ioBase + 0x30, mpu = ioBase + 0x40;
        predefined.put("HSM_BUF", hsm + Hsm.BUF);
        predefined.put("HSM_CTL", hsm + Hsm.CTL);
        predefined.put("HSM_STATUS", hsm + Hsm.STATUS);
        predefined.put("HSM_FACE", hsm + Hsm.FACE);
        predefined.put("HSM_LEN", hsm + Hsm.LEN);
        predefined.put("HSM_CNT", hsm + Hsm.CNT);
        predefined.put("MPU_PAGE", mpu + Mpu.PAGE);
        predefined.put("MPU_PERM", mpu + Mpu.PERM);
        predefined.put("MPU_CTL", mpu + Mpu.CTL);
        int disk = ioBase + 0x50;
        predefined.put("DISK_STATUS", disk + DiskDrive.STATUS);
        predefined.put("DISK_POS", disk + DiskDrive.POS);
        predefined.put("DISK_BUF", disk + DiskDrive.BUF);
        predefined.put("DISK_LEN", disk + DiskDrive.LEN);
        predefined.put("DISK_CTL", disk + DiskDrive.CTL);
        predefined.put("DISK_CNT", disk + DiskDrive.CNT);
        predefined.put("DISK_SIZE", disk + DiskDrive.DISK_SIZE);
        int timer = ioBase + 0x60;
        predefined.put("TIMER_TICKS", timer + Timer.TICKS);
        predefined.put("TIMER_CTL", timer + Timer.CTL);
        predefined.put("TIMER_NOW", timer + Timer.NOW);
    }

    public Firmware assemble(String source) {
        String[] lines = source.split("\\R");
        for (int pass = 0; pass < 2; pass++) {
            finalPass = pass == 1;
            pc = 0;
            for (int i = 0; i < lines.length; i++) {
                try {
                    line(lines[i]);
                } catch (AsmException e) {
                    throw new AsmException(i + 1, "line " + (i + 1) + ": " + e.getMessage() + "\n    " + lines[i].trim());
                }
            }
        }
        List<Firmware.Segment> segments = new ArrayList<>();
        for (int a = 0; a < used.length; ) {
            if (!used[a]) {
                a++;
                continue;
            }
            int start = a;
            while (a < used.length && used[a]) a++;
            byte[] data = new byte[a - start];
            System.arraycopy(image, start, data, 0, data.length);
            segments.add(new Firmware.Segment(start, data));
        }
        return new Firmware(segments, Map.copyOf(symbols));
    }

    // ---- lines --------------------------------------------------------------

    private void line(String raw) {
        String s = stripComment(raw).trim();
        for (Matcher m = LABEL.matcher(s); m.matches(); m = LABEL.matcher(s)) {
            define(m.group(1), pc);
            s = m.group(2);
        }
        if (s.isEmpty()) return;
        String[] parts = s.split("\\s+", 2);
        String head = parts[0].toLowerCase(Locale.ROOT);
        String rest = parts.length > 1 ? parts[1].trim() : "";
        if (head.startsWith(".")) directive(head, rest);
        else instruction(head, splitOperands(rest));
    }

    private void define(String name, int value) {
        if (finalPass) return;
        if (symbols.containsKey(name) || predefined.containsKey(name)) throw new AsmException("duplicate symbol " + name);
        symbols.put(name, value);
    }

    private void directive(String name, String rest) {
        List<String> args = splitOperands(rest);
        switch (name) {
            case ".org" -> pc = known(one(args)) & 0xFFFF;
            case ".equ" -> {
                if (args.size() != 2) throw new AsmException(".equ needs a name and a value");
                define(args.get(0), known(args.get(1)));
            }
            case ".word" -> { for (String a : args) emit16(eval(a).v); }
            case ".byte" -> { for (String a : args) emit8(eval(a).v); }
            case ".ascii", ".asciz" -> {
                for (char ch : string(one(args)).toCharArray()) emit8(ch);
                if (name.equals(".asciz")) emit8(0);
            }
            case ".space" -> pc = (pc + known(one(args))) & 0xFFFF;
            case ".align" -> { if ((pc & 1) != 0) emit8(0); }
            default -> throw new AsmException("unknown directive " + name);
        }
    }

    private static String one(List<String> args) {
        if (args.size() != 1) throw new AsmException("expected one argument");
        return args.get(0);
    }

    // ---- instructions -------------------------------------------------------

    private void instruction(String head, List<String> ops) {
        boolean bw = false;
        String mn = head;
        if (mn.endsWith(".b")) {
            bw = true;
            mn = mn.substring(0, mn.length() - 2);
        } else if (mn.endsWith(".w")) {
            mn = mn.substring(0, mn.length() - 2);
        }

        // expand emulated instructions into the real ones
        if (FIXED.containsKey(mn)) {
            expect(ops, 0, mn);
            String[] f = FIXED.get(mn);
            mn = f[0];
            ops = List.of(f[1], f[2]);
        } else if (UNARY.containsKey(mn)) {
            expect(ops, 1, mn);
            String[] u = UNARY.get(mn);
            mn = u[0];
            ops = List.of(u[1], ops.get(0));
        } else if (mn.equals("br")) {
            expect(ops, 1, mn);
            mn = "mov";
            ops = List.of(ops.get(0), "pc");
        } else if (mn.equals("rla") || mn.equals("rlc")) {
            expect(ops, 1, mn);
            mn = mn.equals("rla") ? "add" : "addc";
            ops = List.of(ops.get(0), ops.get(0));
        }

        if ((pc & 1) != 0) throw new AsmException("instruction at odd address; use .align");
        int at = pc;
        if (JUMPS.containsKey(mn)) {
            expect(ops, 1, mn);
            String t = ops.get(0);
            int target = eval(t.startsWith("#") ? t.substring(1) : t).v & 0xFFFF;
            int off = target - (at + 2);
            if (finalPass && ((off & 1) != 0 || off < -1024 || off > 1022)) {
                throw new AsmException("jump target out of range");
            }
            emit16(0x2000 | JUMPS.get(mn) << 10 | ((off >> 1) & 0x3FF));
        } else if (mn.equals("reti")) {
            expect(ops, 0, mn);
            emit16(0x1300);
        } else if (SINGLE.contains(mn)) {
            expect(ops, 1, mn);
            int opc = SINGLE.indexOf(mn);
            if (bw && (opc == 1 || opc == 3 || opc == 5)) throw new AsmException(mn + " has no byte form");
            Operand o = source(ops.get(0), bw);
            emit16(0x1000 | opc << 7 | (bw ? 0x40 : 0) | o.as << 4 | o.reg);
            ext(o);
        } else if (DOUBLE.contains(mn)) {
            expect(ops, 2, mn);
            Operand s = source(ops.get(0), bw);
            Operand d = destination(ops.get(1));
            emit16((DOUBLE.indexOf(mn) + 4) << 12 | s.reg << 8 | d.as << 7 | (bw ? 0x40 : 0) | s.as << 4 | d.reg);
            ext(s);
            ext(d);
        } else {
            throw new AsmException("unknown instruction " + mn);
        }
    }

    private static void expect(List<String> ops, int n, String mn) {
        if (ops.size() != n) throw new AsmException(mn + " takes " + n + " operand" + (n == 1 ? "" : "s"));
    }

    /** Emits an operand's extension word; must be called with pc at that word, which symbolic mode is relative to. */
    private void ext(Operand o) {
        if (o.ext != null) emit16(o.symbolic ? o.ext.v - pc : o.ext.v);
    }

    private Operand source(String t, boolean bw) {
        t = t.trim();
        if (t.isEmpty()) throw new AsmException("missing operand");
        if (t.startsWith("#")) {
            Value v = eval(t.substring(1));
            // Constant generators apply only to plain numbers, so that an instruction's
            // size never depends on a symbol that isn't known until the second pass.
            if (v.literal) {
                switch (v.v) {
                    case 0: return new Operand(0, Msp430Cpu.CG, null, false);
                    case 1: return new Operand(1, Msp430Cpu.CG, null, false);
                    case 2: return new Operand(2, Msp430Cpu.CG, null, false);
                    case 4: return new Operand(2, Msp430Cpu.SR, null, false);
                    case 8: return new Operand(3, Msp430Cpu.SR, null, false);
                    default:
                }
                if (v.v == -1 || v.v == 0xFFFF || (bw && v.v == 0xFF)) return new Operand(3, Msp430Cpu.CG, null, false);
            }
            return new Operand(3, Msp430Cpu.PC, v, false);
        }
        if (t.startsWith("&")) return new Operand(1, Msp430Cpu.SR, eval(t.substring(1)), false);
        if (t.startsWith("@")) {
            boolean inc = t.endsWith("+");
            return new Operand(inc ? 3 : 2, register(t.substring(1, t.length() - (inc ? 1 : 0))), null, false);
        }
        if (t.endsWith(")") && t.contains("(")) {
            int i = t.lastIndexOf('(');
            String x = t.substring(0, i).trim();
            return new Operand(1, register(t.substring(i + 1, t.length() - 1)),
                    x.isEmpty() ? new Value(0, true) : eval(x), false);
        }
        int r = Msp430Cpu.NAMES.indexOf(regName(t));
        if (r >= 0) return new Operand(0, r, null, false);
        return new Operand(1, Msp430Cpu.PC, eval(t), true);
    }

    private Operand destination(String t) {
        if (t.trim().startsWith("#")) throw new AsmException("destination cannot be an immediate");
        Operand o = source(t, false);
        if (o.as == 3) throw new AsmException("destination cannot be @rN+");
        if (o.as == 2) return new Operand(1, o.reg, new Value(0, true), false);   // @rN as a destination is 0(rN)
        return o;
    }

    private static String regName(String t) {
        String n = t.trim().toLowerCase(Locale.ROOT);
        return switch (n) {
            case "r0" -> "pc";
            case "r1" -> "sp";
            case "r2" -> "sr";
            case "r3" -> "cg";
            default -> n;
        };
    }

    private static int register(String t) {
        int r = Msp430Cpu.NAMES.indexOf(regName(t));
        if (r < 0) throw new AsmException("not a register: " + t.trim());
        return r;
    }

    // ---- expressions --------------------------------------------------------

    private int known(String expr) {
        boolean saved = finalPass;
        finalPass = true;      // forward references are not allowed where layout depends on the value
        try {
            return eval(expr).v;
        } finally {
            finalPass = saved;
        }
    }

    private Value eval(String expr) {
        String e = expr.trim();
        if (e.isEmpty()) throw new AsmException("missing expression");
        int total = 0, i = 0;
        boolean literal = true;
        while (i < e.length()) {
            int sign = 1;
            while (i < e.length() && (e.charAt(i) == '+' || e.charAt(i) == '-' || e.charAt(i) == ' ')) {
                if (e.charAt(i) == '-') sign = -sign;
                i++;
            }
            int start = i;
            if (i < e.length() && e.charAt(i) == '\'') {
                i = Math.min(e.length(), i + 3);
            } else {
                while (i < e.length() && e.charAt(i) != '+' && e.charAt(i) != '-') i++;
            }
            String term = e.substring(start, i).trim();
            if (term.isEmpty()) throw new AsmException("bad expression: " + expr);
            Integer n = number(term);
            if (n == null) {
                literal = false;
                n = predefined.get(term);
                if (n == null) n = symbols.get(term);
                if (n == null) {
                    if (!SYMBOL.matcher(term).matches()) throw new AsmException("bad expression: " + expr);
                    if (finalPass) throw new AsmException("undefined symbol " + term);
                    n = 0;
                }
            }
            total += sign * n;
        }
        return new Value(total, literal);
    }

    private static Integer number(String t) {
        try {
            if (t.length() == 3 && t.charAt(0) == '\'' && t.charAt(2) == '\'') return (int) t.charAt(1);
            String l = t.toLowerCase(Locale.ROOT);
            if (l.startsWith("0x")) return Integer.parseInt(l.substring(2), 16);
            if (l.startsWith("0b")) return Integer.parseInt(l.substring(2), 2);
            if (Character.isDigit(l.charAt(0))) return Integer.parseInt(l);
            return null;
        } catch (NumberFormatException e) {
            throw new AsmException("bad number: " + t);
        }
    }

    // ---- text helpers -------------------------------------------------------

    private static String stripComment(String s) {
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (quote != 0) {
                if (ch == '\\') i++;
                else if (ch == quote) quote = 0;
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
            } else if (ch == ';') {
                return s.substring(0, i);
            }
        }
        return s;
    }

    private static List<String> splitOperands(String s) {
        List<String> out = new ArrayList<>();
        if (s.isBlank()) return out;
        char quote = 0;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (quote != 0) {
                if (ch == '\\') i++;
                else if (ch == quote) quote = 0;
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
            } else if (ch == ',') {
                out.add(s.substring(start, i).trim());
                start = i + 1;
            }
        }
        out.add(s.substring(start).trim());
        return out;
    }

    private static String string(String t) {
        if (t.length() < 2 || t.charAt(0) != '"' || t.charAt(t.length() - 1) != '"') {
            throw new AsmException("expected a quoted string");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < t.length() - 1; i++) {
            char ch = t.charAt(i);
            if (ch == '\\' && i + 1 < t.length() - 1) {
                char e = t.charAt(++i);
                sb.append(switch (e) {
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    case '0' -> '\0';
                    default -> e;
                });
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    // ---- output -------------------------------------------------------------

    private void emit8(int v) {
        if (finalPass) {
            if (used[pc]) throw new AsmException(String.format("address %04x assembled twice", pc));
            image[pc] = (byte) v;
            used[pc] = true;
        }
        pc = (pc + 1) & 0xFFFF;
    }

    private void emit16(int v) {
        emit8(v);
        emit8(v >> 8);
    }
}
