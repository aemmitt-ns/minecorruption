package minecorruption.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The campaign's levels: each is solved the way its hints describe, and refuses the obvious wrong answers. */
class CampaignTest {
    static final Architecture ARCH = Architectures.get("msp430");
    static final int BIG = 1_000_000, RIGHT = RedstonePort.RIGHT, LEFT = RedstonePort.LEFT, TOP = RedstonePort.TOP;

    static String resource(String file) {
        try (InputStream s = CampaignTest.class.getResourceAsStream("/minecorruption/firmware/" + file)) {
            return new String(s.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    static Machine level(String name) {
        return new Machine(ARCH, ARCH.assemble(resource(name + ".s")));
    }

    static StringBuilder listen(Machine m) {
        StringBuilder text = new StringBuilder();
        m.setHost(new Host() {
            @Override public void consoleOutput(int ch) { text.append((char) ch); }
            @Override public void redstoneChanged(int face, int level) {}
        });
        return text;
    }

    static void type(Machine m, String line) {
        m.provideInput(line.getBytes(StandardCharsets.ISO_8859_1));
        m.run(BIG);
    }

    static int signal(Machine m) {
        return m.redstone().output(RIGHT);
    }

    @Test void everyLevelHasHintsThatFitANarrowTerminal() {
        for (String name : List.of("camp_memory", "camp_scramble", "camp_sum", "camp_count", "camp_dice", "camp_sequence", "camp_signal", "camp_vault")) {
            List<String> hints = Firmware.parseHints(resource(name + ".hints"));
            assertTrue(hints.size() >= 2, name);
            for (String hint : hints) assertTrue(hint.lines().allMatch(l -> l.length() <= 76), name + ": " + hint);
        }
    }

    @Test void memory() {
        Machine m = level("camp_memory");
        m.run(BIG);
        type(m, "cobble");
        assertEquals(0, signal(m));
        type(m, "cobblestones");
        assertEquals(0, signal(m));
        // as the hints say: the password is readable where check looks for it
        int secret = m.firmware().symbols().get("secret");
        StringBuilder found = new StringBuilder();
        for (int a = secret; m.bus().read8(a) != 0; a++) found.append((char) m.bus().read8(a));
        type(m, found.toString());
        assertEquals(15, signal(m));
        assertEquals(Machine.State.HALTED, m.state());
    }

    @Test void scramble() {
        Machine m = level("camp_scramble");
        m.run(BIG);
        int secret = m.firmware().symbols().get("secret");
        StringBuilder stored = new StringBuilder(), decoded = new StringBuilder();
        for (int a = secret; (m.bus().read8(a) ^ 0x3c) != 0; a++) {
            stored.append((char) m.bus().read8(a));
            decoded.append((char) (m.bus().read8(a) ^ 0x3c));
        }
        type(m, stored.toString());             // what memory shows is not the password
        assertEquals(0, signal(m));
        assertEquals("glowstone", decoded.toString());
        type(m, decoded.toString());
        assertEquals(15, signal(m));
    }

    @Test void sum() {
        Machine m = level("camp_sum");
        m.run(BIG);
        type(m, "torches");     // right idea, wrong length
        assertEquals(0, signal(m));
        type(m, "aaaaa");
        assertEquals(0, signal(m));
        type(m, "uncrh");       // not the "obvious" word, same total
        assertEquals(15, signal(m));
        m.reset();
        m.run(BIG);
        type(m, "torch");
        assertEquals(15, signal(m));
    }

    /** One press of the button: the signal on the left side goes on for a while, then off. */
    static void press(Machine m) {
        m.redstone().setInput(LEFT, 15);
        m.run(3000);
        m.redstone().setInput(LEFT, 0);
        m.run(3000);
    }

    @Test void count() {
        Machine m = level("camp_count");
        StringBuilder text = listen(m);
        m.run(BIG);                         // waiting with nothing pressed does nothing
        assertEquals(Machine.State.RUNNING, m.state());
        for (int i = 0; i < 3; i++) press(m);
        m.run(BIG);                         // long enough for it to give up waiting
        assertEquals(0, signal(m));
        assertTrue(text.toString().endsWith("***\nWrong count. Start again.\n"), text.toString());
        for (int i = 0; i < 6; i++) press(m);
        m.run(BIG);
        assertEquals(0, signal(m));
        for (int i = 0; i < 5; i++) press(m);
        assertEquals(0, signal(m));         // not judged until the presses stop
        m.run(BIG);
        assertEquals(15, signal(m));
        assertEquals(Machine.State.HALTED, m.state());
    }

    @Test void countTreatsAHeldButtonAsOnePress() {
        Machine m = level("camp_count");
        m.run(1000);
        for (int i = 0; i < 4; i++) press(m);
        m.redstone().setInput(LEFT, 15);
        m.run(200_000);                     // held down for a long time
        m.redstone().setInput(LEFT, 0);
        m.run(BIG);
        assertEquals(15, signal(m));
    }

    @Test void dice() {
        Machine m = level("camp_dice");
        StringBuilder text = listen(m);
        m.run(BIG);
        type(m, "0000");
        if (signal(m) == 0) {
            String shown = text.toString().trim();
            int challenge = Integer.parseInt(shown.substring(shown.length() - 4), 16);
            type(m, String.format("%04x", challenge * 3 & 0xffff));
        }
        assertEquals(15, signal(m));
    }

    static void levers(Machine m, boolean left, boolean top) {
        m.redstone().setInput(LEFT, left ? 15 : 0);
        m.redstone().setInput(TOP, top ? 15 : 0);
        m.run(5000);
    }

    @Test void sequence() {
        Machine m = level("camp_sequence");
        m.run(5000);
        levers(m, true, false);
        levers(m, true, true);
        assertEquals(0, signal(m));
        levers(m, false, true);
        assertEquals(15, signal(m));
        assertEquals(Machine.State.HALTED, m.state());
    }

    @Test void sequenceRejectsOtherOrders() {
        Machine m = level("camp_sequence");
        m.run(5000);
        levers(m, false, true);     // top first
        levers(m, true, true);
        levers(m, false, true);
        assertEquals(0, signal(m));
        levers(m, false, false);
        levers(m, true, false);     // left on, then off again before the top
        levers(m, false, false);
        levers(m, false, true);
        assertEquals(0, signal(m));
        levers(m, false, false);
        levers(m, true, false);     // left, top, then the top off first
        levers(m, true, true);
        levers(m, true, false);
        levers(m, false, false);
        assertEquals(0, signal(m));
        assertFalse(m.state() == Machine.State.HALTED);
    }

    @Test void signalWantsOneExactStrength() {
        Machine m = level("camp_signal");
        for (int strength = 0; strength <= 15; strength++) {
            m.redstone().setInput(LEFT, strength);
            m.run(2000);
            assertEquals(strength == 10 ? 15 : 0, signal(m), "strength " + strength);
        }
    }

    @Test void slotDoesNothing() {
        Machine m = level("camp_slot");
        StringBuilder text = listen(m);
        assertEquals(Machine.Stop.HALTED, m.run(BIG));
        assertEquals(0, signal(m));
        assertTrue(text.toString().startsWith("EMPTY SLOT"));
    }

    @Test void vaultOpensForTheLettersBehindTheDoors() {
        Machine m = level("camp_vault");
        m.hsm().setSecret("pistons".getBytes(StandardCharsets.ISO_8859_1));
        m.run(BIG);
        type(m, "piston");
        assertEquals(0, signal(m));
        type(m, "pistons");
        assertEquals(15, signal(m));
        Machine copy = level("camp_vault").mirror();     // a debugger copy has no secret to find
        copy.run(BIG);
        type(copy, "pistons");
        assertEquals(0, signal(copy));
    }
}
