package minecorruption.core;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Text command interpreter over a {@link Machine}: a line in, text out. Any front end
 * (the terminal CLI now, the in-game screen later) only has to move strings around.
 * <p>
 * It attaches its own {@link Host}, so give it a {@link Machine#mirror()} rather than a live machine.
 * Numbers are hexadecimal, as in Microcorruption; symbol names from the firmware work anywhere an address does.
 */
public final class Debugger {
    private static final String HELP = """
            c                    continue
            s [n]                step n instructions (default 1)
            n                    step, but run a called routine to its end
            f                    finish: run until the current routine returns
            back [n]             undo the last n steps (default 1)
            b <addr>             set a breakpoint
            u <addr>             remove a breakpoint
            t <addr>             toggle a breakpoint
            bl                   list breakpoints
            watch <addr|reg>     stop when a register or memory word changes
            unwatch [addr|reg]   remove a watch (none: remove them all)
            context, ctx         code, registers and stack together
            regs                 show registers
            stack [n]            show the top n words of the stack (default 8)
            let <reg> = <value>  set a register
            let <addr> = <byte>  set a byte of memory
            read <addr> [n]      hex dump n bytes (default 40)
            write <addr> <bytes> store hex bytes (41 42 43) or "text" at an address
            asm <instruction>    show the bytes an instruction assembles to
            asm <addr> <instr>   assemble an instruction into memory at an address
            mem [addr]           point the memory pane at an address (none: follow sp)
            code [addr]          point the code pane at an address (none: follow pc)
            dis [addr] [n]       disassemble n instructions (default 10, from pc)
            in <text>            answer an input prompt (\\xNN for a raw byte);
                                 a program still running is run up to its prompt first
            inhex <hex bytes>    answer an input prompt with raw bytes
            io                   show the redstone ports and the disk drive
            disk [offset]        hex dump what is on the disk in the drive
            rsin <face> <0-f>    pretend a redstone signal arrives at a face
            reset, r             power-cycle the machine
            calc <sum>           a calculator, e.g.  calc 0x41 ^ 0x2a
                                 decimal unless 0x; + - * / % & | ^ ~ << >> ( )
            hint [n]             the next hint for this level, or hint number n
            help asm             a short guide to reading the assembly
            numbers are hex; program names and registers work as addresses
            """;

    private final Machine m;
    private final Disassembler disasm;
    private final TreeMap<Integer, String> labels = new TreeMap<>();
    private final int addrDigits;
    private final StringBuilder out = new StringBuilder();
    private int runBudget = 5_000_000;
    private Map<Integer, String> sourceLines = Map.of();
    private int nextHint;
    private Integer codeTop;             // null: the code listing follows the program counter
    private int codeTopPc = -1;          // where pc was when the listing was last moved by hand
    private int stackShift;              // words the stack listing is scrolled away from the stack pointer
    private int stackShiftSp = -1;       // where sp was when it was scrolled
    private Integer memoryBase;          // null: the memory pane follows the stack pointer

    public Debugger(Machine machine) {
        m = machine;
        disasm = m.architecture().disassembler();
        addrDigits = (m.architecture().addressBits() + 3) / 4;
        for (Map.Entry<String, Integer> e : m.firmware().symbols().entrySet()) labels.put(e.getValue(), e.getKey());
        m.enableHistory();
        m.setInstantSleep(true);            // a debugger keeps no time: a sleep is stepped straight over
        m.setHost(new Host() {
            @Override public void consoleOutput(int ch) {
                out.append(ch == '\n' || (ch >= 0x20 && ch < 0x7F) ? (char) ch : '.');
            }

            @Override public void redstoneChanged(int face, int level) {
                line("[redstone " + RedstonePort.FACES.get(face) + " = " + level + "]");
            }
        });
    }

    public Machine machine() { return m; }

    /**
     * For a level's author: the line of source each instruction came from, by address. Listings
     * then show the source above the instructions it produced. Players are never given this.
     */
    public void setSourceLines(Map<Integer, String> lines) { sourceLines = lines; }

    /** Most instructions one command may execute, so a looping program cannot hang whoever is hosting the session. */
    public void setRunBudget(int steps) { runBudget = steps; }

    /** Runs one command and returns everything it printed, including program output. */
    public String exec(String commandLine) {
        out.setLength(0);
        String trimmed = commandLine.trim();
        String[] t = trimmed.split("\\s+");
        try {
            switch (t[0].toLowerCase(Locale.ROOT)) {
                case "" -> {}
                case "c", "continue" -> resume();
                case "s", "step" -> {
                    int n = t.length > 1 ? Integer.parseInt(t[1]) : 1;
                    m.syncWatches();
                    for (int i = 0; i < n && m.state() == Machine.State.RUNNING; i++) {
                        m.step();
                        if (m.watchTriggered()) {
                            line(m.watchMessage());
                            break;
                        }
                    }
                    status();
                }
                case "back", "bk" -> {
                    int n = t.length > 1 ? Integer.parseInt(t[1]) : 1, done = 0;
                    while (done < n && m.stepBack()) done++;
                    if (done < n) line(done == 0 ? "nothing to undo" : "went back " + done + ": that is as far as the history goes");
                    status();
                }
                case "watch" -> {
                    Machine.Watch w = watchFor(t[1]);
                    if (!m.watches().contains(w)) m.watches().add(w);
                    m.syncWatches();
                    line("watching " + t[1]);
                }
                case "unwatch" -> {
                    if (t.length == 1) m.watches().clear();
                    else if (!m.watches().remove(watchFor(t[1]))) line("not watching that");
                    m.syncWatches();
                }
                case "stack" -> {
                    for (DebugView.StackEntry e : stack(t.length > 1 ? Integer.parseInt(t[1]) : 8, 0)) {
                        line(String.format("%s%s  %04x  %s", e.address() == m.cpu().register(1) ? "> " : "  ", addr(e.address()), e.value(), e.name()));
                    }
                }
                case "n", "next" -> { stepOver(); status(); }
                case "f", "finish" -> { finish(); status(); }
                case "t", "toggle" -> {
                    int a = value(t[1]);
                    if (!m.breakpoints().remove(a)) m.breakpoints().add(a);
                    line((m.breakpoints().contains(a) ? "breakpoint at " : "removed breakpoint at ") + addr(a));
                }
                case "mem" -> memoryBase = t.length > 1 ? value(t[1]) & ~0xF : null;
                case "code" -> pinCode(t.length > 1 ? value(t[1]) : null);
                case "scroll" -> pinCode(moved(listingTop(), Integer.parseInt(t[1])));
                case "stackscroll" -> {
                    stackShift += Integer.parseInt(t[1]);
                    stackShiftSp = m.cpu().register(1);
                }
                case "b", "break" -> { m.breakpoints().add(value(t[1])); line("breakpoint at " + addr(value(t[1]))); }
                case "u", "unbreak" -> line(m.breakpoints().remove(value(t[1])) ? "removed" : "no breakpoint there");
                case "bl" -> {
                    if (m.breakpoints().isEmpty()) line("no breakpoints");
                    for (int b : m.breakpoints()) line(addr(b) + where(b));
                }
                case "context", "ctx" -> context();
                case "regs" -> regs();
                case "let" -> let(trimmed.substring(3).replace("=", " ").trim().split("\\s+"));
                case "read" -> dump(value(t[1]), t.length > 2 ? value(t[2]) : 0x40);
                case "write" -> {
                    int a = value(t[1]);
                    String rest = trimmed.substring(trimmed.indexOf(t[1], 5) + t[1].length()).trim();
                    byte[] data = rest.length() >= 2 && rest.startsWith("\"") && rest.endsWith("\"")
                            ? InputText.parse(rest.substring(1, rest.length() - 1)) : hex(rest);
                    if (data.length == 0) throw new ArrayIndexOutOfBoundsException();
                    for (int i = 0; i < data.length; i++) m.bus().poke(a + i, data[i]);
                    line("wrote " + data.length + " byte" + (data.length == 1 ? "" : "s") + " at " + addr(a));
                    dump(a, Math.min(data.length, 0x40));
                }
                case "asm" -> assemble(trimmed.substring(3).trim());
                case "dis", "d" -> {
                    int a = t.length > 1 ? value(t[1]) : m.cpu().pc();
                    for (int i = 0, n = t.length > 2 ? value(t[2]) : 10; i < n; i++) a += insn(a);
                }
                case "in" -> input(InputText.parse(trimmed.length() > 2 ? trimmed.substring(3) : ""));
                case "inhex" -> input(hex(trimmed.substring(5)));
                case "io" -> io();
                case "disk" -> {
                    Disk disk = m.drive().disk();
                    if (disk == null) {
                        line("the drive is empty");
                    } else {
                        int from = t.length > 1 ? Math.min(value(t[1]) & ~0xF, Disk.SIZE - 0x10) : 0;
                        diskLine(disk);
                        dump(disk.data(), from, Math.min(0x80, Disk.SIZE - from));
                    }
                }
                case "rsin" -> {
                    int face = RedstonePort.FACES.indexOf(t[1].toLowerCase(Locale.ROOT));
                    if (face < 0) throw new IllegalArgumentException("faces: " + String.join(" ", RedstonePort.FACES));
                    m.redstone().setInput(face, value(t[2]));
                    io();
                }
                case "reset", "r" -> { m.reset(); status(); }
                case "calc", "=" -> line(Calc.describe(Calc.evaluate(trimmed.substring(t[0].length()), name -> {
                    Integer symbol = m.firmware().symbols().get(name);
                    if (symbol != null) return symbol;
                    int register = m.cpu().registerNames().indexOf(name.toLowerCase(Locale.ROOT));
                    return register >= 0 ? m.cpu().register(register) : null;
                })));
                case "hint", "hints" -> {
                    List<String> hints = m.firmware().hints();
                    if (t.length > 1) nextHint = Integer.parseInt(t[1]) - 1;
                    if (hints.isEmpty()) {
                        line("this level has no hints. help asm explains the assembly.");
                    } else if (nextHint < 0 || nextHint >= hints.size()) {
                        line("no more hints: there are " + hints.size() + ". hint 1 starts again.");
                        nextHint = hints.size();
                    } else {
                        line("hint " + (nextHint + 1) + " of " + hints.size() + ":");
                        line(hints.get(nextHint++));
                    }
                }
                case "help", "?" -> {
                    if (t.length > 1 && t[1].equalsIgnoreCase("asm")) {
                        String guide = m.architecture().assemblyGuide();
                        out.append(guide.isEmpty() ? "no guide for " + m.architecture().id() + "\n" : guide);
                    } else {
                        out.append(HELP);
                    }
                }
                default -> line("unknown command; try help");
            }
        } catch (RuntimeException e) {
            line("error: " + (e instanceof ArrayIndexOutOfBoundsException ? "missing argument"
                    : e instanceof NumberFormatException ? "bad number" : e.getMessage()));
        }
        return out.toString();
    }

    /** One-line description of why the machine is stopped, then the instruction it is at. */
    public String describe() {
        out.setLength(0);
        status();
        return out.toString();
    }

    private void status() {
        switch (m.state()) {
            case WAITING_INPUT -> line("waiting for input (up to " + Integer.toHexString(m.console().maxLength())
                    + " bytes): in <text> or inhex <bytes>");
            case HALTED -> line(m.rebootRequested() ? "the program asked to reboot: reset runs it again" : "cpu off: program finished");
            case FAULTED -> line("fault: " + m.faultMessage());
            default -> { if (m.breakpoints().contains(m.cpu().pc())) line("breakpoint"); }
        }
        insn(m.cpu().pc());
    }

    /**
     * "asm mov #1, r15" shows what that assembles to, as if it stood at the program counter.
     * "asm 4460 mov #1, r15" puts it in memory at 4460 instead. Names from the program work in
     * either, and a jump is worked out from where the instruction stands.
     */
    private void assemble(String text) {
        if (text.isEmpty()) throw new ArrayIndexOutOfBoundsException();
        int at = m.cpu().pc();
        byte[] code;
        boolean store = false;
        try {
            code = assembled(text, at);                 // the whole thing is an instruction
        } catch (RuntimeException whole) {
            String[] parts = text.split("\\s+", 2);       // or it starts with where to put one
            if (parts.length < 2) throw new IllegalArgumentException(reason(whole));
            try {
                at = value(parts[0]) & (m.bus().size() - 1);
            } catch (RuntimeException notAnAddress) {
                throw new IllegalArgumentException(reason(whole));
            }
            try {
                code = assembled(parts[1], at);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(reason(e));
            }
            store = true;
        }
        if (store) {
            for (int i = 0; i < code.length; i++) m.bus().poke(at + i, code[i]);
            insn(at);
            line("wrote " + code.length + " bytes at " + addr(at) + "; the next instruction would go at " + addr(at + code.length));
        } else {
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < code.length; i++) hex.append(String.format("%02x", code[i] & 0xFF)).append(i % 2 == 1 && i + 1 < code.length ? " " : "");
            line(hex + "    (" + code.length + " bytes, as at " + addr(at) + ";  asm <addr> " + text + "  stores it)");
        }
    }

    /** One instruction assembled to stand at an address, with the program's own names to hand. */
    private byte[] assembled(String instruction, int at) {
        StringBuilder names = new StringBuilder();
        for (Map.Entry<String, Integer> symbol : m.firmware().symbols().entrySet()) {
            if (symbol.getKey().matches("[A-Za-z_][A-Za-z0-9_]*")) names.append(".equ ").append(symbol.getKey()).append(", ").append(symbol.getValue()).append('\n');
        }
        String body = ".org 0x" + Integer.toHexString(at) + "\n " + instruction + "\n";
        Firmware built;
        try {
            built = m.architecture().assemble(names + body);
        } catch (RuntimeException withNames) {
            built = m.architecture().assemble(body);        // a name the assembler cannot take: do without them
        }
        for (Firmware.Segment segment : built.segments()) {
            if (segment.address() == at && segment.data().length > 0) return segment.data();
        }
        throw new IllegalArgumentException("that is not an instruction");
    }

    private static String reason(RuntimeException e) {
        String message = String.valueOf(e.getMessage()).lines().findFirst().orElse("could not assemble that");
        return message.replaceFirst("^line \\d+: ", "");
    }

    private void input(byte[] data) {
        // A program that has not reached its prompt yet is run up to it first, so that "in" means
        // "give it this when it asks". If something else stops it on the way, nothing is given.
        if (m.state() == Machine.State.RUNNING) {
            Machine.Stop stop = m.run(runBudget);
            if (stop != Machine.Stop.WAITING_INPUT) {
                report(stop);
                line(stop == Machine.Stop.BUDGET ? "it has not asked for input yet, so nothing was given"
                        : "stopped before it asked for input, so nothing was given");
                status();
                return;
            }
        }
        m.syncWatches();
        m.provideInput(data);
        if (m.watchTriggered()) {           // the input itself landed on something being watched
            line(m.watchMessage());
            status();
            return;
        }
        resume();
    }

    private void resume() {
        report(m.run(runBudget));
        status();
    }

    private long sleptSeen;

    /** A copy has nobody keeping time for it, so its sleeps are skipped. Say when that has happened. */
    private void noteSleep() {
        long slept = m.sleepSkipped();
        if (slept != sleptSeen) line("(skipped a sleep of " + (slept - sleptSeen) + " ticks: nothing keeps time here)");
        sleptSeen = slept;
    }

    private void report(Machine.Stop stop) {
        noteSleep();
        if (stop == Machine.Stop.BUDGET) line("still running (step limit reached): c to continue");
        else if (stop == Machine.Stop.WATCHPOINT) line(m.watchMessage());
    }

    /** A register name watches that register; anything else is an address, watched as a 16-bit word. */
    private Machine.Watch watchFor(String what) {
        int register = m.cpu().registerNames().indexOf(what.toLowerCase(Locale.ROOT));
        return register >= 0 ? new Machine.Watch(true, register, 0) : new Machine.Watch(false, value(what), 2);
    }

    /** The top {@code count} words of the stack, each named if it points into the program. */
    private List<DebugView.StackEntry> stack(int count, int shift) {
        List<DebugView.StackEntry> entries = new java.util.ArrayList<>();
        int sp = (m.cpu().register(1) & ~1) + 2 * shift, mask = m.bus().size() - 1;
        // only values that point into the program get a name: constants and device addresses are not places in it
        Integer first = labels.ceilingKey(m.architecture().ioBase() + 0x100);
        int low = first == null ? 0 : first, high = first == null ? -1 : labels.lastKey();
        for (int i = 0; i < count; i++) {
            int a = (sp + 2 * i) & mask;
            int value = m.bus().ram()[a] & 0xFF | (m.bus().ram()[(a + 1) & mask] & 0xFF) << 8;
            String name = value >= low && value <= high ? where(value).replace(" <", "").replace(">", "").replace("+0x", "+") : "";
            entries.add(new DebugView.StackEntry(a, value, name));
        }
        return entries;
    }

    private static final int FINISH_LIMIT = 200_000;

    /** Like a step, except that a call runs until it comes back. */
    private void stepOver() {
        if (m.state() != Machine.State.RUNNING) return;
        int pc = m.cpu().pc();
        Disassembler.Insn insn = disasm.decode(m.bus(), pc);
        if (!disasm.isCall(insn)) {
            m.step();
            return;
        }
        int after = pc + insn.length();
        boolean mine = m.breakpoints().add(after);
        m.step();
        report(m.run(runBudget));
        if (mine) m.breakpoints().remove(after);
    }

    /** Runs until the routine the machine is in returns, or a breakpoint is reached. */
    private void finish() {
        int depth = 0;
        m.syncWatches();
        for (int steps = 0; m.state() == Machine.State.RUNNING; steps++) {
            if (steps == FINISH_LIMIT) {
                line("no return yet (step limit reached)");
                return;
            }
            Disassembler.Insn insn = disasm.decode(m.bus(), m.cpu().pc());
            m.step();
            if (m.watchTriggered()) {
                line(m.watchMessage());
                return;
            }
            if (disasm.isCall(insn)) depth++;
            else if (disasm.isReturn(insn) && depth-- == 0) return;
            if (m.breakpoints().contains(m.cpu().pc())) return;
        }
    }

    /** A snapshot for a debugger screen: {@code codeLines} of disassembly and {@code memoryRows} rows of 16 bytes. */
    public DebugView view(int codeLines, int memoryRows) {
        Cpu cpu = m.cpu();
        int pc = cpu.pc();
        int[] registers = new int[cpu.registerNames().size()];
        for (int i = 0; i < registers.length; i++) registers[i] = cpu.register(i);

        List<DebugView.Line> code = new java.util.ArrayList<>();
        if (pc != codeTopPc) codeTop = null;        // the program moved: go back to following it
        if (registers.length > 1 && registers[1] != stackShiftSp) stackShift = 0;     // and likewise the stack
        int a = listingTop();
        for (int i = 0; i < codeLines; i++) {
            Disassembler.Insn insn = listed(a);
            String label = labels.get(a);
            code.add(new DebugView.Line(a, label == null ? "" : label, rawBytes(a, insn.length()),
                    named(insn.text()), m.breakpoints().contains(a)));
            a = (a + insn.length()) & (m.bus().size() - 1);
        }

        int stack = registers.length > 1 ? registers[1] : 0;
        int base = (memoryBase != null ? memoryBase : (stack & ~0xF) - 0x10) & (m.bus().size() - 1);
        byte[] memory = new byte[memoryRows * 16];
        for (int i = 0; i < memory.length; i++) memory[i] = (byte) m.bus().read8(base + i);

        int[] rsIn = new int[6], rsOut = new int[6];
        for (int f = 0; f < 6; f++) {
            rsIn[f] = m.redstone().input(f);
            rsOut[f] = m.redstone().output(f);
        }
        String status = switch (m.state()) {
            case WAITING_INPUT -> "waiting for input";
            case HALTED -> m.rebootRequested() ? "asked to reboot" : "finished";
            case FAULTED -> "fault: " + m.faultMessage();
            default -> m.breakpoints().contains(pc) ? "at breakpoint" : "stopped";
        };
        return new DebugView(status, pc, cpu.registerNames(), registers, (cpu.registerBits() + 3) / 4, cpu.flags(),
                code, base, memory, rsIn, rsOut, stack, stack(16, stackShift));
    }

    private static final int CONTEXT_LINES = 4;

    /** First address of the code listing: wherever it was put by hand, else a few lines above pc. */
    private int listingTop() {
        return codeTop != null ? codeTop : codeStart(m.cpu().pc(), CONTEXT_LINES);
    }

    private void pinCode(Integer address) {
        codeTop = address == null ? null : address & (m.bus().size() - 1);
        codeTopPc = m.cpu().pc();
    }

    /** The address {@code lines} instructions after (or, if negative, before) {@code from}. No limit either way. */
    private int moved(int from, int lines) {
        int a = from;
        for (int i = 0; i < lines; i++) a += listed(a).length();
        for (int i = 0; i > lines; i--) a = before(a);
        return a;
    }

    /**
     * The instruction just before {@code address}. Instructions vary in length, so this
     * walks forward from the nearest earlier name; with none to go by it steps back one word.
     */
    private int before(int address) {
        Map.Entry<Integer, String> known = labels.lowerEntry(address);
        if (known != null && address - known.getKey() < 4096) {
            int a = known.getKey(), previous = a;
            while (a < address) {
                previous = a;
                a += listed(a).length();
            }
            if (a == address) return previous;
        }
        return address - 2;
    }

    /**
     * Where a code listing should start so that pc sits about {@code before} lines down.
     * Instructions vary in length, so the only safe way to find earlier ones is to walk
     * forward from a known boundary: the nearest name at or before pc.
     */
    private int codeStart(int pc, int before) {
        Map.Entry<Integer, String> known = labels.floorEntry(pc);
        if (known == null) return pc;
        List<Integer> seen = new java.util.ArrayList<>();
        int a = known.getKey();
        while (a < pc && seen.size() < 2000) {
            seen.add(a);
            a += listed(a).length();
        }
        if (a != pc || seen.isEmpty()) return pc;
        return seen.get(Math.max(0, seen.size() - before));
    }

    /**
     * What a listing shows at an address. Usually the instruction there, but bytes that are
     * not code (the stack sits just below the program) can decode as a long instruction that
     * runs on past a place where an instruction is known to begin: a name, or the program
     * counter. Such bytes are shown as data, one word at a time, so the listing falls back
     * into step at that place instead of swallowing it.
     */
    private Disassembler.Insn listed(int a) {
        Disassembler.Insn insn = disasm.decode(m.bus(), a);
        int end = a + insn.length(), pc = m.cpu().pc(), boundary = end;
        Integer name = labels.higherKey(a);
        if (name != null && name < boundary) boundary = name;
        if (pc > a && pc < boundary) boundary = pc;
        if (boundary == end) return insn;
        int length = Math.min(2, boundary - a);
        int value = length == 2 ? m.bus().read8(a) | m.bus().read8(a + 1) << 8 : m.bus().read8(a);
        return new Disassembler.Insn(a, length, String.format(length == 2 ? ".word 0x%04x" : ".byte 0x%02x", value));
    }

    private String rawBytes(int a, int length) {
        StringBuilder raw = new StringBuilder();
        for (int k = 0; k < length; k++) {
            raw.append(String.format("%02x", m.bus().read8(a + k)));
            if (k % 2 == 1 && k + 1 < length) raw.append(' ');
        }
        return raw.toString();
    }

    private static final java.util.regex.Pattern ADDRESS = java.util.regex.Pattern.compile("0x([0-9a-f]{4,})");

    /** Adds the name of the first address in an instruction that has one: "call #0x4474" becomes "call #0x4474 <main>". */
    private String named(String text) {
        java.util.regex.Matcher match = ADDRESS.matcher(text);
        while (match.find()) {
            String name = labels.get(Integer.parseInt(match.group(1), 16));
            if (name != null) return text + " <" + name + ">";
        }
        return text;
    }

    /** Where things stand, in one go: a few instructions either side of the program counter, the registers, and the top of the stack. */
    private void context() {
        int a = codeStart(m.cpu().pc(), 3);
        for (int i = 0; i < 8; i++) a += insn(a);
        line("");
        regs();
        line("flags " + m.cpu().flags());
        line("");
        for (DebugView.StackEntry e : stack(5, 0)) {
            line(String.format("%s%s  %04x  %s", e.address() == m.cpu().register(1) ? "> " : "  ", addr(e.address()), e.value(), e.name()));
        }
        status();
    }

    private void regs() {
        Cpu cpu = m.cpu();
        List<String> names = cpu.registerNames();
        int digits = (cpu.registerBits() + 3) / 4;
        for (int i = 0; i < names.size(); i++) {
            out.append(String.format("%-3s %0" + digits + "x%s", names.get(i), cpu.register(i),
                    i % 4 == 3 || i == names.size() - 1 ? "\n" : "   "));
        }
        if (!cpu.flags().isEmpty()) line("flags " + cpu.flags());
    }

    private void let(String[] t) {
        int reg = m.cpu().registerNames().indexOf(t[0].toLowerCase(Locale.ROOT));
        if (reg >= 0) m.cpu().setRegister(reg, value(t[1]));
        else m.bus().poke(value(t[0]), value(t[1]));
    }

    private void dump(int a, int n) {
        for (int row = 0; row < n; row += 16) {
            StringBuilder hex = new StringBuilder(), text = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                if (row + i < n) {
                    int b = m.bus().read8(a + row + i);
                    hex.append(String.format("%02x", b));
                    text.append(b >= 0x20 && b < 0x7F ? (char) b : '.');
                } else {
                    hex.append("  ");
                }
                if (i % 2 == 1) hex.append(' ');
            }
            line(addr(a + row) + ":  " + hex + " " + text);
        }
    }

    /** Prints one disassembled instruction and returns its length. */
    private int insn(int a) {
        String label = labels.get(a);
        if (label != null) line(label + ":");
        String source = sourceLines.get(a);
        if (source != null) line("        " + source);
        Disassembler.Insn i = listed(a);
        line(String.format("%s%s:  %-15s %s", a == m.cpu().pc() ? "* " : "  ", addr(a), rawBytes(a, i.length()), named(i.text())));
        return i.length();
    }

    private void io() {
        RedstonePort p = m.redstone();
        for (int f = 0; f < 6; f++) {
            line(String.format("%-6s in %2d   out %2d", RedstonePort.FACES.get(f), p.input(f), p.output(f)));
        }
        if (m.drive().disk() == null) line("disk   none");
        else diskLine(m.drive().disk());
    }

    private void diskLine(Disk disk) {
        line("disk   " + (disk.label().isEmpty() ? "(no label)" : "\"" + disk.label() + "\"") + ", " + disk.used() + " of " + Disk.SIZE
                + " bytes used" + (disk.writeProtected() ? ", write-protected" : ""));
    }

    /** A hex dump of part of an array, in the same layout as memory. */
    private void dump(byte[] data, int from, int n) {
        for (int row = 0; row < n; row += 16) {
            StringBuilder hex = new StringBuilder(), text = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                int b = data[from + row + i] & 0xFF;
                hex.append(String.format("%02x", b));
                text.append(b >= 0x20 && b < 0x7F ? (char) b : '.');
                if (i % 2 == 1) hex.append(' ');
            }
            line(String.format("%04x", from + row) + ":  " + hex + " " + text);
        }
    }

    private String where(int a) {
        Map.Entry<Integer, String> e = labels.floorEntry(a);
        if (e == null) return "";
        return a == e.getKey() ? " <" + e.getValue() + ">" : " <" + e.getValue() + "+0x" + Integer.toHexString(a - e.getKey()) + ">";
    }

    private String addr(int a) {
        return String.format("%0" + addrDigits + "x", a & (m.bus().size() - 1));
    }

    private int value(String t) {
        Integer symbol = m.firmware().symbols().get(t);
        if (symbol != null) return symbol;
        int register = m.cpu().registerNames().indexOf(t.toLowerCase(Locale.ROOT));
        if (register >= 0) return m.cpu().register(register);
        String s = t.toLowerCase(Locale.ROOT);
        return Integer.parseInt(s.startsWith("0x") ? s.substring(2) : s, 16);
    }

    private static byte[] hex(String s) {
        String h = s.replaceAll("\\s+", "");
        if (h.length() % 2 != 0) throw new NumberFormatException();
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    private void line(String s) {
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
        out.append(s).append('\n');
    }
}
