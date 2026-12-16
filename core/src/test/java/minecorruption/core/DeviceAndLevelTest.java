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
        assertTrue(text.toString().endsWith("Correct. Door open.\n"));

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
