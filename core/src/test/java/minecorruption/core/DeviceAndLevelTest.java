package minecorruption.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The random, security-module and memory-protection devices, and the puzzle levels that use them. */
class DeviceAndLevelTest {
    static final Architecture ARCH = Architectures.get("msp430");
    static final int BIG = 1_000_000;

    static Machine asm(String body) {
        return new Machine(ARCH, ARCH.assemble(".org 0x4400\nstart: mov #0x4000, sp\n" + body + "\n.org 0xfffe\n.word start\n"));
    }

    static Machine level(String name) {
        try (InputStream s = DeviceAndLevelTest.class.getResourceAsStream("/minecorruption/firmware/" + name + ".s")) {
            return new Machine(ARCH, ARCH.assemble(new String(s.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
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

    static int door(Machine m) {
        return m.redstone().output(RedstonePort.BACK);
    }

    static String resource(String file) {
        try (InputStream s = DeviceAndLevelTest.class.getResourceAsStream("/minecorruption/firmware/" + file)) {
            return new String(s.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** A level compiled from C by msp430-elf-gcc (tools/build-c-firmware.sh). */
    static Machine compiled(String name) {
        Firmware fw = IntelHex.parse(resource(name + ".hex")).withSymbols(Firmware.parseSymbols(resource(name + ".sym")));
        return new Machine(ARCH, fw);
    }

    // ---- compiled C ---------------------------------------------------------

    /** Real compiler output: multiplication, division, the C calling convention, stack frames. */
    @Test void quizCompiledFromCRunsCorrectly() {
        for (long seed = 1; seed <= 20; seed++) {
            Machine m = compiled("quiz");
            m.rng().setSeed(seed);
            StringBuilder text = listen(m);
            assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG), () -> m.faultMessage());
            java.util.regex.Matcher q = java.util.regex.Pattern.compile("What is (\\d+) x (\\d+)\\?\n").matcher(text);
            assertTrue(q.matches(), text.toString());
            int a = Integer.parseInt(q.group(1)), b = Integer.parseInt(q.group(2));
            assertTrue(a >= 2 && a <= 12 && b >= 2 && b <= 12, text.toString());

            type(m, String.valueOf(a * b + 1));
            assertEquals(0, door(m));
            assertTrue(text.toString().contains("Not quite."));
            String second = text.substring(text.lastIndexOf("What is"));
            q = java.util.regex.Pattern.compile("What is (\\d+) x (\\d+)\\?\n").matcher(second);
            assertTrue(q.matches(), second);
            type(m, String.valueOf(Integer.parseInt(q.group(1)) * Integer.parseInt(q.group(2))));
            assertEquals(15, door(m), text.toString());
            assertEquals(Machine.State.HALTED, m.state());
        }
    }

    @Test void compiledFirmwareBringsItsSymbols() {
        Machine m = compiled("quiz");
        assertEquals(0x4400, m.firmware().symbols().get("_start"));
        assertTrue(m.firmware().symbols().containsKey("main"));
        assertTrue(new Debugger(m.mirror()).exec("dis main 1").contains("main:"));
    }

    /**
     * Every instruction the compiler emitted must survive disassembly and reassembly
     * byte for byte: a check of both tools against encodings neither of them produced.
     * Done one routine at a time, since text and other data sit between some of them.
     */
    @Test void compiledCodeRoundTripsThroughDisassemblerAndAssembler() {
        Machine m = compiled("quiz");
        // "address type name" per line; t and T are code, anything else marks where a routine ends
        java.util.TreeMap<Integer, Boolean> isCode = new java.util.TreeMap<>();
        for (String line : resource("quiz.sym").split("\\R")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length == 3) isCode.merge(Integer.parseInt(parts[0], 16), parts[1].equalsIgnoreCase("t"), Boolean::logicalOr);
        }
        int routines = 0;
        for (var entry : isCode.entrySet()) {
            Integer end = isCode.higherKey(entry.getKey());
            if (!entry.getValue() || end == null) continue;
            int start = entry.getKey();
            StringBuilder source = new StringBuilder(String.format(".org 0x%04x\n", start));
            int a = start;
            while (a < end) {
                Disassembler.Insn insn = ARCH.disassembler().decode(m.bus(), a);
                source.append(insn.text()).append('\n');
                a += insn.length();
            }
            byte[] again = ARCH.assemble(source.toString()).segments().get(0).data();
            for (int i = 0; i < Math.min(again.length, end - start); i++) {
                int at = start + i;
                assertEquals((byte) m.bus().read8(at), again[i], () -> String.format("first difference at %04x", at));
            }
            routines++;
        }
        assertTrue(routines >= 6, "routines checked: " + routines);
    }

    /** What makes compiled levels readable: the level's own code first, then library code, which is all marked. */
    @Test void compiledLevelPutsItsOwnCodeFirstAndMarksTheLibrary() {
        java.util.Map<String, Integer> symbols = compiled("quiz").firmware().symbols();
        int main = symbols.get("main");
        assertEquals(0x4400, symbols.get("_start"));
        for (var entry : symbols.entrySet()) {
            if (entry.getKey().equals("main")) continue;
            assertTrue(entry.getKey().startsWith("_"), "library and helper names should start with an underscore: " + entry.getKey());
            if (!entry.getKey().equals("_start")) assertTrue(entry.getValue() > main, entry.getKey() + " should come after main");
        }
        assertTrue(new Debugger(compiled("quiz").mirror()).exec("dis main 12").contains("<_mc_random_below>"),
                "calls should name the routine they call");
    }

    // ---- the tutorial -------------------------------------------------------

    /** Follows the tutorial's hints literally, as a newcomer would, and ends with the door open. */
    @Test void tutorialHintsLeadToThePassword() {
        Firmware fw = ARCH.assemble(resource("tutorial.s")).withHints(Firmware.parseHints(resource("tutorial.hints")));
        assertEquals(5, fw.hints().size());
        Debugger d = new Debugger(new Machine(ARCH, fw).fresh());       // as it is when the debugger opens: at power-on
        assertTrue(d.exec("hint").startsWith("hint 1 of 5:"));
        d.exec("b check");
        assertTrue(d.exec("hint").contains("in hello"));
        assertTrue(d.exec("in hello").contains("check:"));
        assertTrue(d.exec("hint").contains("F7"));
        d.exec("s");
        assertEquals(d.machine().firmware().symbols().get("secret"), d.machine().cpu().register(14));
        assertTrue(d.exec("hint").contains("read r14"));
        String dump = d.exec("read r14");
        String firstRow = dump.lines().findFirst().orElseThrow();          // "addr:  hex bytes...  text"
        String shown = firstRow.substring(firstRow.length() - 16);
        String password = shown.substring(0, shown.indexOf('.'));           // the text ends at the 0 byte
        assertEquals("lapis-lazuli", password);
        assertTrue(d.exec("hint").contains("reset"));
        d.exec("reset");
        d.exec("u check");
        d.exec("c");
        assertTrue(d.exec("in " + password).contains("[redstone back = 15]"));
        assertTrue(d.exec("hint").contains("no more hints"));
        assertTrue(d.exec("hint 1").startsWith("hint 1 of 5:"));

        assertTrue(new Debugger(level("door").mirror()).exec("hint").contains("no hints"));
    }

    // ---- the relay station ---------------------------------------------------

    static Machine withHints(String name) {
        return new Machine(ARCH, ARCH.assemble(resource(name + ".s")).withHints(Firmware.parseHints(resource(name + ".hints"))));
    }

    @Test void stationGateUnscramblesItsPasswordThenActsAsARelay() {
        Machine m = withHints("station_gate");
        assertEquals(4, m.firmware().hints().size());
        // the way the hints describe: the stored bytes xor 0x2a, up to the byte that becomes 0
        int secret = m.firmware().symbols().get("secret");
        StringBuilder password = new StringBuilder();
        for (int a = secret; (m.bus().read8(a) ^ 0x2a) != 0; a++) password.append((char) (m.bus().read8(a) ^ 0x2a));
        assertEquals("minecart", password.toString());

        StringBuilder text = listen(m);
        m.run(BIG);
        type(m, "minecar");
        assertEquals(0, m.redstone().output(RedstonePort.RIGHT));
        type(m, "minecarts");
        assertEquals(0, m.redstone().output(RedstonePort.RIGHT));
        type(m, password.toString());
        assertEquals(15, m.redstone().output(RedstonePort.RIGHT));
        assertEquals(0, m.redstone().output(RedstonePort.LEFT));

        type(m, "d");
        assertEquals(13, m.redstone().output(RedstonePort.LEFT));
        type(m, "7");
        assertEquals(7, m.redstone().output(RedstonePort.LEFT));
        for (String bad : new String[] {"g", "", ":", "A", " "}) {
            type(m, bad);
            assertEquals(7, m.redstone().output(RedstonePort.LEFT), "input \"" + bad + "\" must leave the relay alone");
        }
        type(m, "0");
        assertEquals(0, m.redstone().output(RedstonePort.LEFT));
        assertEquals(15, m.redstone().output(RedstonePort.RIGHT));
        assertEquals(Machine.State.WAITING_INPUT, m.state());
        assertTrue(text.toString().contains("One digit"));
    }

    @Test void stationLinkNeedsTheExactSignalThenTheRightResponse() {
        Machine m = withHints("station_link");
        StringBuilder text = listen(m);
        m.run(BIG);
        assertTrue(text.toString().contains("Signal level: 0\nNo lock."), text.toString());
        m.redstone().setInput(RedstonePort.LEFT, 5);        // what full power gives after ten blocks of dust
        type(m, "");
        assertTrue(text.toString().contains("Signal level: 5\nNo lock."), text.toString());
        m.redstone().setInput(RedstonePort.LEFT, 3);
        type(m, "");
        assertTrue(text.toString().contains("Signal locked."), text.toString());

        type(m, "0000");
        if (m.redstone().output(RedstonePort.RIGHT) == 0) {
            String shown = text.toString().trim();
            int challenge = Integer.parseInt(shown.substring(shown.length() - 4), 16);
            int swapped = (challenge << 8 | challenge >> 8) & 0xffff;
            type(m, String.format("%04x", (swapped + 0x1234) & 0xffff));
        }
        assertEquals(15, m.redstone().output(RedstonePort.RIGHT));
        assertEquals(Machine.State.HALTED, m.state());

        // a debugger copy can be handed a signal to experiment with
        Debugger d = new Debugger(withHints("station_link").mirror());
        d.exec("c");
        d.exec("rsin left 3");
        assertTrue(d.exec("in").contains("Signal locked."));
    }

    static String starter() {
        try (InputStream s = DeviceAndLevelTest.class.getResourceAsStream("/minecorruption/starter.s")) {
            return new String(s.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test void theStarterProgramWorksAsItComes() {
        Machine m = new Machine(ARCH, ARCH.assemble(starter()));
        StringBuilder text = listen(m);
        m.run(BIG);
        type(m, "opens");
        type(m, "ope");
        type(m, "");
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
        type(m, "open");
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        assertEquals("Password?\nWrong.\nPassword?\nWrong.\nPassword?\nWrong.\nPassword?\nCorrect.\n", text.toString());
        // it holds the signal for three seconds, then shuts and asks to start over
        assertTrue(m.sleeping());
        for (int tick = 0; tick < 59; tick++) m.tick();
        m.run(BIG);
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        m.tick();
        m.run(BIG);
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
        assertTrue(m.rebootRequested());
        m.reset();
        m.run(BIG);
        assertEquals(Machine.State.WAITING_INPUT, m.state(), "and after the restart it is asking again");
    }

    @Test void theStartersGetsMarksTheEndAndWritesNothingMore() {
        Machine m = new Machine(ARCH, ARCH.assemble(starter()));
        m.run(BIG);
        for (int i = 0; i < 8; i++) m.bus().write8(0x2000 + i, 0x55);
        type(m, "abc");
        assertEquals('c', m.bus().read8(0x2002));
        assertEquals(0, m.bus().read8(0x2003), "gets marks the end");
        assertEquals(0x55, m.bus().read8(0x2004), "and nothing else is written after the typed bytes");
    }

    @Test void theStartersPulseHelperWorksOnAnyFaceForAnyTime() {
        Machine m = new Machine(ARCH, ARCH.assemble(starter().replace("start:  mov   #0x4400, sp\n",
                "start:  mov   #0x4400, sp\n        mov   #FACE_BOTTOM, r15\n        mov   #9, r14\n        mov   #7, r13\n        call  #pulse\n        mov   #0x5a5a, r9\n")));
        m.run(BIG);
        assertEquals(9, m.redstone().output(RedstonePort.BOTTOM));
        for (int face = 0; face < 5; face++) assertEquals(0, m.redstone().output(face), "only the bottom face should be on");
        for (int tick = 0; tick < 139; tick++) m.tick();
        m.run(BIG);
        assertEquals(9, m.redstone().output(RedstonePort.BOTTOM), "seven seconds is 140 ticks");
        assertEquals(0, m.cpu().register(9));
        m.tick();
        m.run(BIG);
        assertEquals(0, m.redstone().output(RedstonePort.BOTTOM));
        assertEquals(0x5a5a, m.cpu().register(9), "and pulse returns to its caller");
    }

    @Test void theStartersReadpwHelperFetchesThePassword() {
        Machine m = new Machine(ARCH, ARCH.assemble(starter().replace("start:  mov   #0x4400, sp\n",
                "start:  mov   #0x4400, sp\n        mov   #0x3000, r15\n        mov   #16, r14\n        call  #readpw\n        mov   r15, r9\n")));
        m.hsm().setSecret("lapis".getBytes(StandardCharsets.ISO_8859_1));
        m.run(BIG);
        assertEquals(5, m.cpu().register(9));
        assertEquals("lapis", new String(m.bus().ram(), 0x3000, 5, StandardCharsets.ISO_8859_1));
    }

    /** The change the starter's own comment describes: check against the Password page instead. */
    @Test void theStarterProgramsPasswordHelperAsksTheSecurityModule() {
        String swapped = starter().replace("        mov   #word, r14\n        call  #streq\n", "        call  #checkpw\n");
        assertNotEquals(starter(), swapped);
        Machine m = new Machine(ARCH, ARCH.assemble(swapped));
        m.run(BIG);
        type(m, "open");                               // no password set: nothing matches
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
        m.hsm().setSecret("lapis".getBytes(StandardCharsets.ISO_8859_1));
        type(m, "open");
        type(m, "lapi");
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
        type(m, "lapis");
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
    }

    @Test void theTurnstileOpensBrieflyThenStartsOver() {
        Machine m = withHints("turnstile");
        StringBuilder text = listen(m);
        m.run(BIG);
        type(m, "nope");
        assertTrue(text.toString().endsWith("No.\n") && m.sleeping());
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
        for (int tick = 0; tick < 20; tick++) m.tick();
        m.run(BIG);
        assertTrue(m.rebootRequested());
        m.reset();
        m.run(BIG);
        type(m, "open");
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        for (int tick = 0; tick < 60; tick++) m.tick();
        m.run(BIG);
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
        assertTrue(m.rebootRequested());
    }

    // ---- the security module giving its secret out -------------------------------

    static final String REVEAL = "mov #0x3000, &HSM_BUF\nmov #%d, &HSM_LEN\nmov.b #3, &HSM_CTL\nmov &HSM_CNT, r10\nbis #0x10, sr";

    @Test void theModuleCopiesItsSecretIntoMemoryWhenAsked() {
        Machine m = asm(String.format(REVEAL, 32));
        m.hsm().setSecret("emerald".getBytes(StandardCharsets.ISO_8859_1));
        for (int i = 0; i < 16; i++) m.bus().write8(0x3000 + i, 0x55);
        m.run(BIG);
        assertEquals(7, m.cpu().register(10));
        assertEquals("emerald", new String(m.bus().ram(), 0x3000, 7, StandardCharsets.ISO_8859_1));
        assertEquals(0x55, m.bus().read8(0x3007), "exactly the secret's bytes: nothing is added after them");
    }

    @Test void itGivesOutNoMoreThanTheProgramHasRoomFor() {
        Machine m = asm(String.format(REVEAL, 3));
        m.hsm().setSecret("emerald".getBytes(StandardCharsets.ISO_8859_1));
        m.bus().write8(0x3003, 0x55);
        m.run(BIG);
        assertEquals(3, m.cpu().register(10));
        assertEquals("eme", new String(m.bus().ram(), 0x3000, 3, StandardCharsets.ISO_8859_1));
        assertEquals(0x55, m.bus().read8(0x3003));
    }

    @Test void aDebuggersCopyIsGivenNothing() {
        Machine m = asm(String.format(REVEAL, 32));
        m.hsm().setSecret("emerald".getBytes(StandardCharsets.ISO_8859_1));
        for (Machine copy : new Machine[] {m.fresh(), m.mirror()}) {
            copy.bus().write8(0x3000, 0x55);
            copy.run(BIG);
            assertEquals(0, copy.cpu().register(10), "a copy has no secret to give");
            assertEquals(0x55, copy.bus().read8(0x3000));
        }
        Machine none = asm(String.format(REVEAL, 32));     // and neither has a computer with no password set
        none.run(BIG);
        assertEquals(0, none.cpu().register(10));
    }

    @Test void checkingStillWorksAsBefore() {
        Machine m = asm("mov #word, &HSM_BUF\nmov.b #1, &HSM_CTL\nmov.b &HSM_STATUS, r10\nbis #0x10, sr\nword: .asciz \"emerald\"");
        m.hsm().setSecret("emerald".getBytes(StandardCharsets.ISO_8859_1));
        m.run(BIG);
        assertEquals(1, m.cpu().register(10));
    }

    @Test void stationVaultOpensBothSidesForTheModulePassword() {
        Machine m = withHints("station_vault");
        m.hsm().setSecret("amethyst".getBytes(StandardCharsets.ISO_8859_1));
        m.run(BIG);
        type(m, "minecart");
        assertEquals(0, m.redstone().output(RedstonePort.RIGHT));
        type(m, "amethyst");
        assertEquals(15, m.redstone().output(RedstonePort.RIGHT));
        assertEquals(15, m.redstone().output(RedstonePort.BACK));
        assertTrue(m.mpu().enabled());
    }

    @Test void stationGuardIsOpenedByOverflowingItsBadgeBuffer() {
        Machine m = withHints("station_guard");
        assertEquals(4, m.firmware().hints().size());
        StringBuilder text = listen(m);
        m.run(BIG);
        type(m, "12345678");                           // fits: an honest badge is simply not on the list
        assertTrue(text.toString().endsWith("Badge not recognised.\nBadge number?\n"), text.toString());
        type(m, "AAAAAAAAAAAA");                        // spills into the authorisation word, with the wrong value
        assertTrue(text.toString().endsWith("Authorisation word damaged. Try again.\nBadge number?\n"), text.toString());
        assertEquals(0, m.redstone().output(RedstonePort.RIGHT));
        type(m, "AAAAAAAAKO");                          // right letters, wrong order: low byte comes first
        assertEquals(0, m.redstone().output(RedstonePort.RIGHT));
        type(m, "0123456789abcdef");                    // the most it accepts does no harm beyond the word
        assertEquals(Machine.State.WAITING_INPUT, m.state());
        type(m, "AAAAAAAAOK");
        assertEquals(15, m.redstone().output(RedstonePort.RIGHT));
        assertEquals(Machine.State.HALTED, m.state());
        assertTrue(text.toString().endsWith("Authorised.\n"));
    }

    // ---- devices ------------------------------------------------------------

    @Test void randomWordsAreRepeatableOnlyWithASeed() {
        String program = "mov &RNG, r4\n mov &RNG, r5\n bis #0x10, sr";
        Machine a = asm(program), b = asm(program);
        a.rng().setSeed(7);
        b.rng().setSeed(7);
        a.run(BIG);
        b.run(BIG);
        assertEquals(a.cpu().register(4), b.cpu().register(4));
        assertEquals(a.cpu().register(5), b.cpu().register(5));
        assertNotEquals(a.cpu().register(4), a.cpu().register(5));
    }

    @Test void securityModuleChecksWithoutRevealingTheSecret() {
        String program = """
                 mov #guess, &HSM_BUF
                 mov.b #1, &HSM_CTL
                 mov.b &HSM_STATUS, r4
                 mov.b #3, &HSM_FACE
                 mov.b #2, &HSM_CTL
                 bis #0x10, sr
                guess: .asciz "opensesame"
                """;
        Machine m = asm(program);
        m.hsm().setSecret("opensesame".getBytes(StandardCharsets.ISO_8859_1));
        m.run(BIG);
        assertEquals(1, m.cpu().register(4));
        assertEquals(15, m.redstone().output(RedstonePort.RIGHT));

        m = asm(program);
        m.hsm().setSecret("opensesam".getBytes(StandardCharsets.ISO_8859_1));     // a prefix is not a match
        m.run(BIG);
        assertEquals(0, m.cpu().register(4));
        assertEquals(0, m.redstone().output(RedstonePort.RIGHT));

        m = asm(program);                                                         // never configured
        m.run(BIG);
        assertEquals(0, m.cpu().register(4));
    }

    @Test void mirrorDoesNotInheritTheSecret() {
        Machine live = level("vault");
        live.hsm().setSecret("swordfish".getBytes(StandardCharsets.ISO_8859_1));
        live.run(BIG);
        Machine mirror = live.mirror();
        assertFalse(mirror.hsm().hasSecret());
        type(mirror, "swordfish");
        assertEquals(0, door(mirror));
        assertEquals(Machine.State.WAITING_INPUT, mirror.state());
    }

    @Test void protectionStopsWritesToCode() {
        Machine m = asm("""
                 mov.b #0x44, &MPU_PAGE
                 mov.b #2, &MPU_PERM        ; this page: executable, not writable
                 mov.b #1, &MPU_CTL
                 mov #0x1234, &0x2000       ; ordinary memory is still writable
                here: mov #0x4303, &start   ; writing over code is not
                 bis #0x10, sr
                """);
        assertEquals(Machine.Stop.FAULTED, m.run(BIG));
        assertEquals("write to read-only page 44", m.faultMessage());
        assertEquals(m.firmware().symbols().get("here"), m.cpu().pc());
        assertEquals(0x34, m.bus().read8(0x2000));
    }

    @Test void protectionStopsRunningData() {
        Machine m = asm("""
                 mov #0x4303, &0x2000       ; a nop, written into data
                 mov.b #0x20, &MPU_PAGE
                 mov.b #1, &MPU_PERM        ; that page: writable, not executable
                 mov.b #1, &MPU_CTL
                 br #0x2000
                """);
        assertEquals(Machine.Stop.FAULTED, m.run(BIG));
        assertEquals("execute from non-executable page 20", m.faultMessage());
        assertEquals(0x2000, m.cpu().pc());
    }

    @Test void lockedProtectionCannotBeSwitchedOff() {
        Machine m = asm("""
                 mov.b #0x20, &MPU_PAGE
                 mov.b #0, &MPU_PERM
                 mov.b #3, &MPU_CTL         ; enforce and lock
                 mov.b #0, &MPU_CTL         ; ignored
                 mov.b #3, &MPU_PERM        ; ignored
                 mov #1, &0x2000
                 bis #0x10, sr
                """);
        assertEquals(Machine.Stop.FAULTED, m.run(BIG));
        assertTrue(m.mpu().enabled());
        m.reset();
        assertFalse(m.mpu().enabled());
    }

    @Test void inputIntoAProtectedPageFaults() {
        Machine m = asm("""
                 mov.b #0x20, &MPU_PAGE
                 mov.b #0, &MPU_PERM
                 mov.b #1, &MPU_CTL
                 mov #0x2000, &CON_BUF
                 mov #8, &CON_LEN
                 mov.b #1, &CON_CTL
                 bis #0x10, sr
                """);
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        m.provideInput(new byte[] {'h', 'i'});
        assertEquals(Machine.State.FAULTED, m.state());
    }

    @Test void debuggerWritesIgnoreProtection() {
        Debugger d = new Debugger(level("vault").mirror());
        d.exec("c");                                              // protection is now on and locked
        assertTrue(d.machine().mpu().enabled());
        assertTrue(d.exec("write start 0343").contains("wrote 2 bytes"));    // over read-only code
        assertEquals(0x03, d.machine().bus().read8(0x4400));
        assertEquals(Machine.State.WAITING_INPUT, d.machine().state());
    }

    @Test void protectionSurvivesASnapshot() {
        Machine a = level("vault");
        a.run(BIG);
        Machine b = level("vault");
        b.restore(a.snapshot());
        assertTrue(b.mpu().enabled());
        assertEquals(Mpu.EXECUTE, b.mpu().permissions(0x44));
        assertEquals(Mpu.WRITE, b.mpu().permissions(0x20));
    }

    // ---- levels -------------------------------------------------------------

    @Test void switchesLevelFollowsItsInputs() {
        Machine m = level("switches");
        m.run(10_000);
        assertEquals(0, door(m));
        m.redstone().setInput(RedstonePort.LEFT, 15);
        m.redstone().setInput(RedstonePort.TOP, 3);
        m.run(10_000);
        assertEquals(15, door(m));
        m.redstone().setInput(RedstonePort.RIGHT, 1);
        m.run(10_000);
        assertEquals(0, door(m));
    }

    @Test void checksumLevelAcceptsAnyCodeWithTheRightTotal() {
        Machine m = level("checksum");
        StringBuilder text = listen(m);
        m.run(BIG);
        type(m, "abcd");
        assertEquals(0, door(m));
        type(m, "codes");            // right idea, wrong length
        assertEquals(0, door(m));
        type(m, "bpde");             // not the "obvious" answer, same total
        assertEquals(15, door(m));
        assertTrue(text.toString().endsWith("Correct. Signal on.\n"));

        m.reset();
        m.run(BIG);
        type(m, "code");
        assertEquals(15, door(m));
    }

    @Test void diceLevelWantsTheAnswerToItsChallenge() {
        Machine m = level("dice");
        StringBuilder text = listen(m);
        m.run(BIG);
        type(m, "0000");
        boolean luckyGuess = door(m) == 15;
        if (!luckyGuess) {
            String shown = text.toString().trim();
            int challenge = Integer.parseInt(shown.substring(shown.length() - 4), 16);
            type(m, String.format("%04x", ((challenge ^ 0x5a5a) + 0x0111) & 0xffff));
        }
        assertEquals(15, door(m));
        assertEquals(Machine.State.HALTED, m.state());
    }

    @Test void diceChallengePrintsAsFourHexDigits() {
        Machine m = level("dice");
        StringBuilder text = listen(m);
        m.run(BIG);
        assertTrue(text.toString().matches("Challenge: [0-9a-f]{4}\n"), text.toString());
    }

    @Test void vaultOpensOnlyForTheConfiguredPassword() {
        Machine m = level("vault");
        m.hsm().setSecret("swordfish".getBytes(StandardCharsets.ISO_8859_1));
        StringBuilder text = listen(m);
        assertEquals(Machine.Stop.WAITING_INPUT, m.run(BIG));
        type(m, "password");
        assertEquals(0, door(m));
        assertTrue(text.toString().contains("Access denied."));
        type(m, "swordfish");
        assertEquals(15, door(m));
        assertEquals(Machine.State.HALTED, m.state());
    }
}
