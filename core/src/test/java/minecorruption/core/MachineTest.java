package minecorruption.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Devices, run control, mirroring, and the demo lock end to end. */
class MachineTest {
    static final Architecture ARCH = Architectures.get("msp430");
    static final int BIG = 1_000_000;

    /** Records everything a machine does to the outside world. */
    static final class Recorder implements Host {
        final StringBuilder text = new StringBuilder();
        final List<String> redstone = new ArrayList<>();

        @Override public void consoleOutput(int ch) { text.append((char) ch); }

        @Override public void redstoneChanged(int face, int level) {
            redstone.add(RedstonePort.FACES.get(face) + "=" + level);
        }
    }

    static Machine door() {
        try (InputStream s = MachineTest.class.getResourceAsStream("/minecorruption/firmware/door.s")) {
            return new Machine(ARCH, ARCH.assemble(new String(s.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    static int doorSignal(Machine m) {
        return m.redstone().output(RedstonePort.BACK);
    }

    @Test void redstoneInAndOut() {
        Machine m = new Machine(ARCH, ARCH.assemble("""
                .org 0x4400
                start: mov.b &RS_IN_LEFT, r4
                 mov.b r4, &RS_OUT_BACK
                 mov.b #0x1f, &RS_OUT_TOP      ; only 4 bits exist
                 mov.b &RS_OUT_TOP, r5
                 mov.b #9, &RS_IN_LEFT         ; inputs are read-only
                 mov.b &RS_IN_LEFT, r6
                 mov.b #0x1f, &RS_OUT_TOP      ; no change, no event
                 bis #0x10, sr
                .org 0xfffe
                .word start
                """));
        Recorder host = new Recorder();
        m.setHost(host);
        m.redstone().setInput(RedstonePort.LEFT, 7);
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertEquals(7, m.redstone().output(RedstonePort.BACK));
        assertEquals(15, m.redstone().output(RedstonePort.TOP));
        assertEquals(15, m.cpu().register(5));
        assertEquals(7, m.cpu().register(6));
        assertEquals(List.of("back=7", "top=15"), host.redstone);
    }

    @Test void wrongPasswordKeepsTheDoorShut() {
        Machine m = door();
        Recorder host = new Recorder();
        m.setHost(host);
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        assertEquals("Enter the password to continue.\n", host.text.toString());
        m.provideInput(ascii("password"));
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));    // it asks again
        assertTrue(host.text.toString().endsWith("Invalid password; try again.\nEnter the password to continue.\n"));
        assertEquals(0, doorSignal(m));
        assertTrue(host.redstone.isEmpty());
    }

    @Test void rightPasswordOpensTheDoor() {
        Machine m = door();
        Recorder host = new Recorder();
        m.setHost(host);
        m.run(BIG);
        m.provideInput(ascii("hunter2"));
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertTrue(host.text.toString().endsWith("Access granted.\n"));
        assertEquals(15, doorSignal(m));
        assertEquals(List.of("back=15"), host.redstone);
    }

    /** The lock reads 48 bytes into a 16-byte buffer: overwrite main's return address with unlock. */
    @Test void stackOverflowOpensTheDoorWithoutThePassword() {
        Machine m = door();
        Recorder host = new Recorder();
        m.setHost(host);
        m.run(BIG);
        int unlock = m.firmware().symbols().get("unlock");
        byte[] payload = new byte[18];
        java.util.Arrays.fill(payload, (byte) 'A');
        payload[16] = (byte) unlock;
        payload[17] = (byte) (unlock >> 8);
        m.provideInput(payload);
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertTrue(host.text.toString().contains("Invalid password"));
        assertTrue(host.text.toString().endsWith("Access granted.\n"));
        assertEquals(15, doorSignal(m));
    }

    /** The device stores precisely the bytes that arrived: no terminator, and nothing beyond them touched. */
    @Test void inputStoresExactlyWhatArrivedAndNothingElse() {
        Machine m = new Machine(ARCH, ARCH.assemble("""
                .org 0x4400
                start: mov #0x2000, &CON_BUF
                 mov #4, &CON_LEN
                 mov.b #1, &CON_CTL
                 mov &CON_CNT, r4
                 mov.b #1, &CON_CTL
                 mov &CON_CNT, r5
                 bis #0x10, sr
                .org 0xfffe
                .word start
                """));
        m.bus().write8(0x2004, 0x77);
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        m.provideInput(ascii("abcdefgh"));          // longer than LEN: cut to four bytes
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        assertEquals('d', m.bus().read8(0x2003));
        assertEquals(0x77, m.bus().read8(0x2004));  // nothing is written past LEN

        m.provideInput(ascii("xy"));                // shorter: the rest of the buffer is left as it was
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertEquals(4, m.cpu().register(4));
        assertEquals(2, m.cpu().register(5));
        assertEquals('y', m.bus().read8(0x2001));
        assertEquals('c', m.bus().read8(0x2002), "the device must not add a terminator");
        assertEquals('d', m.bus().read8(0x2003));
        assertEquals(0x77, m.bus().read8(0x2004));
    }

    /** A zero byte is ordinary input, and reaches memory like any other. */
    @Test void inputMayContainZeroBytes() {
        Machine m = new Machine(ARCH, ARCH.assemble("""
                .org 0x4400
                start: mov #0x2000, &CON_BUF
                 mov #8, &CON_LEN
                 mov.b #1, &CON_CTL
                 mov &CON_CNT, r4
                 bis #0x10, sr
                .org 0xfffe
                .word start
                """));
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        m.provideInput(new byte[] {'a', 0, 'b'});
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertEquals(3, m.cpu().register(4));
        assertEquals(0, m.bus().read8(0x2001));
        assertEquals('b', m.bus().read8(0x2002));
    }

    @Test void breakpointsStopAndResume() {
        Machine m = door();
        int check = m.firmware().symbols().get("check");
        m.breakpoints().add(check);
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        m.provideInput(ascii("hunter2"));
        assertEquals(Machine.Stop.BREAKPOINT, m.run(BIG));
        assertEquals(check, m.cpu().pc());
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertEquals(15, doorSignal(m));
    }

    @Test void debuggerStepsOverAndOutOfCalls() {
        Debugger d = new Debugger(door().mirror());
        Machine m = d.machine();
        int start = m.firmware().symbols().get("start");
        d.exec("s");                                   // mov #0x4400, sp
        assertEquals(start + 4, m.cpu().pc());         // at "call #main"
        assertTrue(d.exec("dis pc 1").contains("<main>"));

        d.exec("b puts");
        d.exec("c");                                   // inside puts, called from main
        assertEquals(m.firmware().symbols().get("puts"), m.cpu().pc());
        int returnTo = m.bus().read8(m.cpu().register(1)) | m.bus().read8(m.cpu().register(1) + 1) << 8;
        d.exec("u puts");
        d.exec("f");                                   // run puts to its end
        assertEquals(returnTo, m.cpu().pc());

        // the next call in main is gets: stepping over it stops at the prompt, inside the call
        d.exec("s 2");
        assertTrue(d.exec("dis pc 1").contains("<gets>"));
        int afterGets = m.cpu().pc() + 4;
        assertTrue(d.exec("n").contains("waiting for input"));
        d.exec("b " + Integer.toHexString(afterGets));
        d.exec("in hello");
        assertEquals(afterGets, m.cpu().pc());
        d.exec("s");                                   // mov sp, r15
        assertTrue(d.exec("dis pc 1").contains("<check>"));
        int afterCheck = m.cpu().pc() + 4;
        d.exec("n");                                   // check runs to completion
        assertEquals(afterCheck, m.cpu().pc());
        assertEquals(0, m.cpu().register(15));         // "hello" is not the password
    }

    @Test void debuggerViewDescribesTheMachine() {
        Debugger d = new Debugger(door().mirror());
        Machine m = d.machine();
        d.exec("b check");
        d.exec("c");
        d.exec("in hunter2");
        DebugView v = DebugView.decode(d.view(12, 4).encode());
        int check = m.firmware().symbols().get("check");
        assertEquals("at breakpoint", v.status());
        assertEquals(check, v.pc());
        assertEquals("sp", v.registerNames().get(1));
        assertEquals(m.cpu().register(1), v.registers()[1]);
        assertEquals(12, v.code().size());
        DebugView.Line at = v.code().stream().filter(l -> l.address() == check).findFirst().orElseThrow();
        assertEquals("check", at.label());
        assertTrue(at.breakpoint());
        assertTrue(at.text().contains("<secret>"), at.text());
        assertTrue(v.code().indexOf(at) <= 4);            // pc sits near the top third, with earlier code above it
        assertEquals(64, v.memory().length);
        assertEquals((m.cpu().register(1) & ~0xF) - 0x10, v.memoryBase());    // follows the stack

        // the code pane scrolls any distance, in either direction, and snaps back when the program moves
        int top = v.code().get(0).address();
        d.exec("scroll 3");
        assertEquals(v.code().get(3).address(), d.view(12, 4).code().get(0).address());
        d.exec("scroll -3");
        assertEquals(top, d.view(12, 4).code().get(0).address());
        d.exec("scroll -6");
        assertEquals(d.view(12, 4).code().get(6).address(), top);
        d.exec("scroll 5000");
        assertTrue(d.view(12, 4).code().get(0).address() > 0x6000);
        d.exec("scroll -5200");                      // back past the start of the program, into empty memory
        int far = d.view(12, 4).code().get(0).address();
        assertTrue(far < 0x4400 && far > 0x3000, Integer.toHexString(far));
        d.exec("code main");
        assertEquals("main", d.view(12, 4).code().get(0).label());
        d.exec("code");
        assertEquals(top, d.view(12, 4).code().get(0).address());
        d.exec("scroll 40");
        d.exec("s");
        assertTrue(d.view(12, 4).code().stream().anyMatch(l -> l.address() == m.cpu().pc()), "stepping should bring pc back into view");
        d.exec("b check");
        d.exec("r");
        d.exec("c");
        d.exec("in hunter2");

        d.exec("mem secret");
        v = d.view(12, 4);
        assertTrue(new String(v.memory(), java.nio.charset.StandardCharsets.ISO_8859_1).contains("hunter2")
                || v.memoryBase() == (m.firmware().symbols().get("secret") & ~0xF));
        d.exec("t check");
        assertFalse(d.view(12, 4).code().stream().anyMatch(DebugView.Line::breakpoint));
        d.exec("c");
        assertEquals("finished", d.view(4, 1).status());
        assertEquals(15, d.view(4, 1).redstoneOut()[RedstonePort.BACK]);
    }

    @Test void debuggerStepsBackwards() {
        Debugger d = new Debugger(door().mirror());
        Machine m = d.machine();
        assertTrue(d.exec("back").contains("nothing to undo"));
        byte[] atStart = m.snapshot();
        d.exec("s 3");                                  // set sp, call main (pushes a return address), sub sp
        assertEquals(3, m.undoable());
        d.exec("back");
        d.exec("back 2");
        assertArrayEquals(atStart, m.snapshot());

        // across a whole run, including input being delivered and a device being written
        d.exec("c");                                    // to the password prompt
        byte[] atPrompt = m.snapshot();
        int before = m.undoable();
        d.exec("in hunter2");                           // runs to the end: signal on, cpu off
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        assertEquals(Machine.State.HALTED, m.state());
        int ran = m.undoable() - before;
        assertTrue(ran > 50, "steps recorded: " + ran);
        d.exec("back 5");
        assertEquals(Machine.State.RUNNING, m.state());
        assertEquals(0, m.redstone().output(RedstonePort.BACK));       // the write to the redstone port is undone
        d.exec("back " + (ran - 5));
        assertEquals(Machine.State.WAITING_INPUT, m.state());           // even the typed input is taken back
        assertArrayEquals(atPrompt, m.snapshot());      // memory, registers and devices exactly as at the prompt

        // forwards again gives the same result
        d.exec("in hunter2");
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        // history has a limit, and says so
        d.exec("r");
        assertEquals(0, m.undoable());
        assertTrue(d.exec("back 3").contains("nothing to undo"));
    }

    @Test void watchpointsStopOnChanges() {
        Debugger d = new Debugger(door().mirror());
        Machine m = d.machine();
        d.exec("c");
        d.exec("b check");
        d.exec("in hello");                             // run as far as the password check
        d.exec("u check");
        assertTrue(d.exec("watch r13").contains("watching r13"));
        String out = d.exec("c");                       // check loads the first character into r13
        assertTrue(out.contains("r13 changed:") && out.contains("-> 0068"), out);
        assertTrue(d.exec("dis pc 1").contains("cmp.b"));
        d.exec("unwatch r13");

        // a memory word: the return address main will use, which the overflow overwrites
        d.exec("r");
        d.exec("c");
        int returnSlot = 0x43fe;
        d.exec("watch " + Integer.toHexString(returnSlot));
        out = d.exec("in AAAAAAAAAAAAAAAAzz");
        assertTrue(out.contains("43fe changed: 4408 -> 7a7a"), out);
        assertEquals(Machine.State.RUNNING, m.state());                 // stopped the moment the input landed on it
        assertTrue(d.exec("unwatch 1234").contains("not watching"));
        d.exec("unwatch");
        assertTrue(m.watches().isEmpty());
    }

    @Test void stackListingNamesReturnAddresses() {
        Debugger d = new Debugger(door().mirror());
        d.exec("b check");
        d.exec("c");
        d.exec("in hello");
        String out = d.exec("stack 4");
        assertTrue(out.lines().findFirst().orElseThrow().matches("> 43ec  [0-9a-f]{4}  main\\+[0-9a-f]+"), out);
        DebugView v = DebugView.decode(d.view(8, 2).encode());
        assertEquals(0x43ec, v.stackPointer());
        assertEquals(16, v.stack().size());
        assertTrue(v.stack().get(0).name().startsWith("main+"));
        assertEquals("", v.stack().get(1).name());                       // "he": part of what was typed, not an address
        assertTrue(v.stack().stream().noneMatch(e -> e.value() < 0x200 && !e.name().isEmpty()), "small numbers are not addresses: " + v.stack());
        assertTrue(v.stack().stream().anyMatch(e -> e.address() == 0x43fe && e.name().equals("again+4")), v.stack().toString());

        // the listing scrolls either way, and returns to the top of the stack when sp moves
        d.exec("stackscroll 3");
        assertEquals(0x43ec + 6, d.view(8, 2).stack().get(0).address());
        d.exec("stackscroll -5");
        assertEquals(0x43ec - 4, d.view(8, 2).stack().get(0).address());
        d.exec("f");                                                     // back in main: sp has moved
        assertEquals(0x43ee, d.machine().cpu().register(1));
        assertEquals(0x43ee, d.view(8, 2).stack().get(0).address());
    }

    @Test void inputEscapes() {
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                new byte[] {'a', 0x40, (byte) 0xff, '\\', '\n', 0, '\\', 'x', 'z'}, InputText.parse("a\\x40\\xff\\\\\\n\\0\\xz"));
    }

    @Test void budgetLimitsARun() {
        Machine m = new Machine(ARCH, ARCH.assemble(".org 0x4400\nstart: jmp start\n.org 0xfffe\n.word start"));
        assertEquals(Machine.Stop.BUDGET, m.run(1000));
        assertEquals(1000, m.steps());
    }

    @Test void mirrorCannotReachTheRealMachine() {
        Machine live = door();
        Recorder world = new Recorder();
        live.setHost(world);
        live.run(BIG);

        Machine mirror = live.mirror();
        // the cheat the mirror exists to contain: jump straight to unlock
        mirror.cpu().setRegister(0, mirror.firmware().symbols().get("unlock"));
        mirror.provideInput(ascii("x"));
        mirror.run(BIG);
        assertEquals(15, doorSignal(mirror));

        assertEquals(0, doorSignal(live));
        assertTrue(world.redstone.isEmpty());
        assertEquals(Machine.State.WAITING_INPUT, live.state());
        live.provideInput(ascii("x"));
        live.run(BIG);
        assertEquals(0, doorSignal(live));
    }

    @Test void snapshotRestoresMidRun() {
        Machine a = door();
        a.run(BIG);
        byte[] saved = a.snapshot();

        Machine b = door();
        b.restore(saved);
        assertEquals(Machine.State.WAITING_INPUT, b.state());
        assertEquals(a.cpu().pc(), b.cpu().pc());
        b.provideInput(ascii("hunter2"));
        assertEquals(Machine.Stop.HALTED, b.run(BIG));
        assertEquals(15, doorSignal(b));
    }

    @Test void resetClosesTheDoorAndStartsOver() {
        Machine m = door();
        Recorder host = new Recorder();
        m.setHost(host);
        m.run(BIG);
        m.provideInput(ascii("hunter2"));
        m.run(BIG);
        m.reset();
        assertEquals(0, doorSignal(m));
        assertEquals(List.of("back=15", "back=0"), host.redstone);
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        m.provideInput(ascii("nope"));
        m.run(BIG);
        assertEquals(0, doorSignal(m));
    }

    @Test void debuggerSession() {
        Debugger d = new Debugger(door().mirror());
        assertTrue(d.exec("b check").contains("breakpoint at"));
        String out = d.exec("c");
        assertTrue(out.contains("Enter the password"), out);
        assertTrue(out.contains("waiting for input (up to 30 bytes)"), out);
        out = d.exec("in hunter2");
        assertTrue(out.contains("breakpoint") && out.contains("check:"), out);
        assertTrue(d.exec("regs").startsWith("pc  "));
        assertTrue(d.exec("read secret 8").contains("hunter2"));
        assertTrue(d.exec("dis main 3").contains("call #0x"));
        assertFalse(d.exec("s 2").isEmpty());
        out = d.exec("c");
        assertTrue(out.contains("Access granted."), out);
        assertTrue(out.contains("[redstone back = 15]"), out);
        assertTrue(out.contains("cpu off"), out);
        assertTrue(d.exec("bogus").contains("unknown command"));
        // write: hex bytes or quoted text, anywhere, including a device register
        assertTrue(d.exec("write 2000 41 42 43").contains("wrote 3 bytes at 2000"));
        assertTrue(d.exec("read 2000 3").contains("ABC"));
        assertTrue(d.exec("write 2010 \"hi\\x21 there\"").contains("hi! there"));
        assertEquals('!', d.machine().bus().read8(0x2012));
        d.exec("write secret 6869");
        assertEquals('h', d.machine().bus().read8(d.machine().firmware().symbols().get("secret")));
        d.exec("write 2c 0a");                                    // the top face's output register
        assertEquals(10, d.machine().redstone().output(RedstonePort.TOP));
        assertTrue(d.exec("write 2000").contains("missing argument"));
        assertTrue(d.exec("write 2000 4").contains("bad number"));

        // calc: decimal unless 0x, C-style operators, names and registers, answer in several forms
        assertEquals("= 107   hex 0x6b   binary 01101011   text 'k'\n", d.exec("calc 0x41^0x2a"));
        assertEquals("= 14   hex 0xe   binary 00001110\n", d.exec("calc 2 + 3 * 4"));
        assertEquals("= 20   hex 0x14   binary 00010100\n", d.exec("calc (2+3)*4"));
        assertEquals("= 26729   hex 0x6869   text 'hi'\n", d.exec("calc 'h' << 8 | 'i'"));
        assertEquals("= -2   hex 0xfffe (as a 16-bit number)\n", d.exec("calc 3 - 5"));
        assertEquals("= 65280   hex 0xff00\n", d.exec("calc ~0xff & 0xffff"));
        assertEquals("= 4660   hex 0x1234\n", d.exec("= 0x3412 >> 8 | (0x3412 & 0xff) << 8"));
        assertEquals("= 100000   hex 0x186a0\n", d.exec("calc 1000 * 100"));
        assertTrue(d.exec("calc secret + 1").contains("hex 0x" + Integer.toHexString(d.machine().firmware().symbols().get("secret") + 1)));
        assertTrue(d.exec("calc sp").startsWith("= " + d.machine().cpu().register(1)));
        assertTrue(d.exec("calc 2a").contains("write hex numbers as 0x2a"));
        assertTrue(d.exec("calc 1/0").contains("division by zero"));
        assertTrue(d.exec("calc 1 +").contains("missing"));
        assertTrue(d.exec("calc (1").contains("missing )"));
        assertTrue(d.exec("calc bogus").contains("unknown name"));

        String guide = d.exec("help asm");
        assertTrue(guide.contains("@r15") && guide.contains("stack pointer"), guide);
        assertTrue(guide.lines().allMatch(l -> l.length() <= 78), "guide lines must fit a narrow terminal");
        assertTrue(d.exec("help").contains("help asm"));
        assertTrue(d.exec("help").lines().allMatch(l -> l.length() <= 78), "help lines must fit a narrow terminal");

        assertTrue(d.exec("r").contains("start:"));     // r is short for reset
        d.exec("u check");
        d.exec("c");
        int unlock = d.machine().firmware().symbols().get("unlock");
        out = d.exec(String.format("in AAAAAAAAAAAAAAAA\\x%02x\\x%02x", unlock & 0xff, unlock >> 8));
        assertTrue(out.contains("[redstone back = 15]"), out);
        assertTrue(d.exec("read").contains("missing argument"));
    }

    /** The stack sits just below the program, and what is pushed there can look like a long instruction. */
    @Test void stackBytesBelowTheProgramDoNotSwallowItsFirstInstruction() {
        Machine m = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble("""
                        .org  0x4400
                start:  mov   #0x4400, sp
                        push  #0x40b2           ; as code, the first word of a six-byte instruction
                        jmp   start
                        .org  0xfffe
                        .word start
                """));
        Debugger d = new Debugger(m);
        d.exec("s");
        d.exec("s");
        assertEquals(0x40b2, m.bus().read8(0x43fe) | m.bus().read8(0x43ff) << 8);
        String listing = d.exec("dis 43fe 3");
        assertTrue(listing.contains("start:") && listing.contains("4400:"), "the listing must still show start at 4400:\n" + listing);
        assertTrue(listing.contains(".word 0x40b2"), "the stack word should be shown as data:\n" + listing);
        DebugView view = d.view(8, 2);
        d.exec("code 43fe");
        view = d.view(8, 2);
        assertEquals(0x43fe, view.code().get(0).address());
        assertEquals(0x4400, view.code().get(1).address());
        assertEquals("start", view.code().get(1).label());
    }

    @Test void aFreshRunSharesNothingTheLiveRunHasDone() {
        Machine live = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble("""
                        .org  0x4400
                start:  mov   #0x4400, sp
                        mov   &RNG, &0x2000        ; something this run made up
                        mov   #0x1234, r9
                        mov   #0x3000, &CON_BUF
                        mov   #8, &CON_LEN
                        mov.b #1, &CON_CTL
                        jmp   start
                        .org  0xfffe
                        .word start
                """));
        live.rng().setSeed(5);
        live.redstone().setInput(RedstonePort.LEFT, 7);
        live.drive().insert(new Disk("note".getBytes()));
        live.run(100_000);
        assertEquals(Machine.State.WAITING_INPUT, live.state());
        int secret = live.bus().read8(0x2000) | live.bus().read8(0x2001) << 8;
        assertTrue(secret != 0);

        Machine fresh = live.fresh();
        assertEquals(Machine.State.RUNNING, fresh.state(), "a fresh run starts at power-on");
        assertEquals(0, fresh.steps());
        assertEquals(0, fresh.cpu().register(9));
        assertEquals(0, fresh.bus().read8(0x2000) | fresh.bus().read8(0x2001), "nothing the live run stored may come across");
        assertEquals(7, fresh.redstone().input(RedstonePort.LEFT), "the signals arriving now do");
        assertEquals('n', fresh.drive().disk().data()[0]);
        assertTrue(fresh.drive().disk() != live.drive().disk(), "the disk is a copy");

        Machine mirror = live.mirror();
        assertEquals(secret, mirror.bus().read8(0x2000) | mirror.bus().read8(0x2001) << 8, "a mirror, by contrast, has it all");
        assertEquals(0x1234, mirror.cpu().register(9));
    }

    @Test void inRunsAProgramUpToItsPromptBeforeAnswering() {
        Machine m = DeviceAndLevelTest.level("door");
        Debugger d = new Debugger(m);
        assertEquals(Machine.State.RUNNING, m.state());
        String out = d.exec("in hunter2");
        assertTrue(out.contains("[redstone back = 15]"), out);

        m.reset();
        d.exec("b check");
        d.exec("b puts");                               // on the way to the prompt
        out = d.exec("in hunter2");
        assertTrue(out.contains("nothing was given"), out);
        assertEquals(Machine.State.RUNNING, m.state());
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
    }

    @Test void asmShowsAnInstructionsBytesOrPutsItInMemory() {
        Machine m = DeviceAndLevelTest.level("door");
        Debugger d = new Debugger(m);
        int before = m.bus().read8(0x4400);
        String shown = d.exec("asm mov #0x1234, r15");
        assertTrue(shown.startsWith("3f40 3412"), shown);
        assertEquals(before, m.bus().read8(0x4400), "showing must not change memory");
        assertTrue(d.exec("asm add r4, r5").startsWith("0554"), "a mnemonic that is also a hex number is still an instruction");

        String stored = d.exec("asm 5000 mov #0x1234, r15");
        assertTrue(stored.contains("mov #0x1234, r15") && stored.contains("wrote 4 bytes at 5000") && stored.contains("5004"), stored);
        assertEquals(0x3f, m.bus().read8(0x5000));
        assertEquals(0x40, m.bus().read8(0x5001));

        // names from the program work, and a jump is relative to where it is put
        int check = m.firmware().symbols().get("check");
        d.exec("asm 5004 call #check");
        assertEquals(check, m.bus().read8(0x5006) | m.bus().read8(0x5007) << 8);
        d.exec("asm 5010 jmp 0x5010");
        assertEquals(0xff, m.bus().read8(0x5010));
        assertEquals(0x3f, m.bus().read8(0x5011));
        assertTrue(d.exec("dis 5010 1").contains("jmp"));

        String refused = d.exec("asm frobnicate r1");
        assertTrue(refused.startsWith("error:") && refused.contains("frobnicate"), "nonsense should be refused, and say why: " + refused);
        assertTrue(d.exec("asm 5000 mov #1").startsWith("error:"), "so should half an instruction");
        assertEquals(0x3f, m.bus().read8(0x5000), "and a refused instruction must leave memory alone");
        assertTrue(d.exec("asm").contains("missing argument"));
    }

    // ---- the timer ---------------------------------------------------------------

    static final String PULSE = """
                    .org  0x4400
            start:  mov   #0x4400, sp
                    mov.b #15, &RS_OUT_BACK
                    mov   #60, &TIMER_TICKS
                    mov.b #1, &TIMER_CTL            ; three seconds
                    mov.b #0, &RS_OUT_BACK
                    mov   &TIMER_NOW, r9
                    mov.b #2, &TIMER_CTL            ; and start over
                    jmp   start
                    .org  0xfffe
                    .word start
            """;

    @Test void sleepingCostsNothingAndEndsWhenTheTicksHavePassed() {
        Machine m = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble(PULSE));
        assertEquals(Machine.Stop.SLEEPING, m.run(100_000));
        long steps = m.steps();
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        for (int tick = 0; tick < 59; tick++) {
            m.tick();
            assertEquals(Machine.Stop.SLEEPING, m.run(100_000), "still asleep at tick " + tick);
        }
        assertEquals(steps, m.steps(), "a sleeping machine runs no instructions");
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        m.tick();
        assertEquals(Machine.Stop.HALTED, m.run(100_000));
        assertEquals(0, m.redstone().output(RedstonePort.BACK), "after the sleep the program carries on");
        assertEquals(60, m.cpu().register(9), "and the clock has moved on by the ticks slept");
    }

    @Test void aProgramCanAskToBeRebooted() {
        Machine m = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble(PULSE));
        m.setInstantSleep(true);
        assertEquals(Machine.Stop.HALTED, m.run(100_000));
        assertTrue(m.rebootRequested());
        m.reset();
        assertTrue(!m.rebootRequested() && m.state() == Machine.State.RUNNING && m.steps() == 0);
    }

    @Test void aSleepingMachineSurvivesBeingSavedAndLoaded() {
        Machine m = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble(PULSE));
        m.run(100_000);
        for (int tick = 0; tick < 20; tick++) m.tick();
        Machine again = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble(PULSE));
        again.restore(m.snapshot());
        assertEquals(15, again.redstone().output(RedstonePort.BACK));
        for (int tick = 0; tick < 39; tick++) again.tick();
        assertTrue(again.sleeping(), "40 ticks were left to sleep");
        again.tick();
        assertEquals(Machine.Stop.HALTED, again.run(100_000));
        // and a state saved before there was a timer loads with it idle
        Machine old = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble(PULSE));
        old.restore(m.snapshotAs(4));
        assertTrue(!old.sleeping() && !old.rebootRequested());
    }

    @Test void aDebuggerStepsStraightOverASleepAndStopsAtAReboot() {
        Machine m = new Machine(DeviceAndLevelTest.ARCH, DeviceAndLevelTest.ARCH.assemble(PULSE));
        Debugger d = new Debugger(m.fresh());
        String out = d.exec("c");
        assertTrue(out.contains("[redstone back = 15]") && out.contains("[redstone back = 0]"), out);
        assertTrue(out.contains("skipped a sleep of 60 ticks"), out);
        assertTrue(out.contains("asked to reboot"), out);
        assertEquals("asked to reboot", d.view(4, 1).status());
        d.exec("reset");
        assertEquals(Machine.State.RUNNING, d.machine().state());
    }

    @Test void aHexFileCanCarryItsOwnNamesAndHints() {
        String hex = """
                :044400003140004403
                :02FFFE000044BD
                :00000001FF
                ; names for the debugger
                ;sym 00004400 T main
                ;sym 00004404 t .Loc.3
                ;sym 00002000 B counter
                ;hint Start at main.
                ;hint   It sets the stack pointer.
                ;hint ---
                ;hint Then nothing.
                :this line is after the end and is nobody's business
                """;
        Firmware fw = IntelHex.parse(hex);
        assertEquals(2, fw.segments().size());
        assertEquals(0x4400, fw.symbols().get("main"));
        assertEquals(0x2000, fw.symbols().get("counter"));
        assertTrue(!fw.symbols().containsKey(".Loc.3"), "compiler-internal names are left out, as from a .sym file");
        assertEquals(java.util.List.of("Start at main.\n  It sets the stack pointer.", "Then nothing."), fw.hints());
        Firmware plain = IntelHex.parse(":044400003140004403\n:02FFFE000044BD\n:00000001FF\n");
        assertTrue(plain.symbols().isEmpty() && plain.hints().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> IntelHex.parse("mov #1, r15\n"));
    }

    @Test void contextShowsCodeRegistersAndStackTogether() {
        Machine m = DeviceAndLevelTest.level("door");
        Debugger d = new Debugger(m);
        d.exec("b check");
        d.exec("in hello");
        String out = d.exec("context");
        assertTrue(out.contains("check:") && out.contains("* " + String.format("%04x", m.cpu().pc())), out);
        assertTrue(out.contains("pc ") && out.contains("r15") && out.contains("flags"), out);
        assertTrue(out.lines().anyMatch(l -> l.startsWith("> " + String.format("%04x", m.cpu().register(1)))), "the stack, with sp marked:\n" + out);
        assertEquals(out, d.exec("ctx"));
    }
}
