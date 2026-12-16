package minecorruption.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test void inputIsBoundedByLenAndTerminatedOnlyWhenShorter() {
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
        m.provideInput(ascii("abcdefgh"));
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        assertEquals('d', m.bus().read8(0x2003));
        assertEquals(0x77, m.bus().read8(0x2004));
        m.provideInput(ascii("xy"));
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertEquals(4, m.cpu().register(4));
        assertEquals(2, m.cpu().register(5));
        assertEquals('y', m.bus().read8(0x2001));
        assertEquals(0, m.bus().read8(0x2002));
        assertEquals('d', m.bus().read8(0x2003));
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

        d.exec("reset");
        d.exec("u check");
        d.exec("c");
        int unlock = d.machine().firmware().symbols().get("unlock");
        out = d.exec(String.format("in AAAAAAAAAAAAAAAA\\x%02x\\x%02x", unlock & 0xff, unlock >> 8));
        assertTrue(out.contains("[redstone back = 15]"), out);
        assertTrue(d.exec("read").contains("missing argument"));
    }
}
