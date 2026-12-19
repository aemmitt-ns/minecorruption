package minecorruption.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Holds docs/CHALLENGE_DEV.md to what the machine actually does. */
class ChallengeDevDocTest {
    static final Architecture ARCH = DeviceAndLevelTest.ARCH;
    static final int BIG = DeviceAndLevelTest.BIG;

    static String doc() throws IOException {
        return Files.readString(Path.of("../docs/CHALLENGE_DEV.md"));
    }

    @Test void everyRegisterInTheTablesIsWhereTheAssemblerSaysItIs() throws IOException {
        Matcher row = Pattern.compile("(?m)^\\| `0x([0-9a-f]{2})` \\| `([A-Z_]+)` \\|").matcher(doc());
        int rows = 0;
        while (row.find()) {
            Firmware fw = ARCH.assemble(".org 0x4400\n.word " + row.group(2) + "\n");
            byte[] word = fw.segments().get(0).data();
            assertEquals(Integer.parseInt(row.group(1), 16), (word[0] & 0xFF) | (word[1] & 0xFF) << 8, row.group(2));
            rows++;
        }
        assertEquals(37, rows, "the register tables should list every register");
        // and the names the text mentions outside the tables
        for (String name : new String[] {"RS_IN", "RS_OUT", "FACE_FRONT", "FACE_BOTTOM"}) ARCH.assemble(".org 0x4400\n.word " + name + "\n");
    }

    @Test void aWordWriteToAnOutputAlsoWritesTheNextFace() {
        Machine m = DeviceAndLevelTest.asm("mov.b #9, &RS_OUT_BACK\nmov #0x000f, &RS_OUT_FRONT\nbis #0x10, sr");
        m.run(BIG);
        assertEquals(15, m.redstone().output(RedstonePort.FRONT));
        assertEquals(0, m.redstone().output(RedstonePort.BACK), "the word's high byte went to the back face");
    }

    @Test void anOutputKeepsOnlyItsLowFourBitsAndInputsCannotBeWritten() {
        Machine m = DeviceAndLevelTest.asm("mov.b #0x1f, &RS_OUT_TOP\nmov.b #0x10, &RS_OUT_LEFT\nmov.b #7, &RS_IN_RIGHT\nbis #0x10, sr");
        m.run(BIG);
        assertEquals(15, m.redstone().output(RedstonePort.TOP));
        assertEquals(0, m.redstone().output(RedstonePort.LEFT));
        assertEquals(0, m.redstone().input(RedstonePort.RIGHT));
    }

    @Test void lockedMemoryProtectionStopsMemoryWritesButNotTheRegisters() {
        String everyPageReadOnlyButCode = """
                        clr   r4
                next:   mov.b r4, &MPU_PAGE
                        mov.b #0, &MPU_PERM
                        inc   r4
                        cmp   #0x100, r4
                        jnz   next
                        mov.b #0x44, &MPU_PAGE
                        mov.b #2, &MPU_PERM
                        mov.b #3, &MPU_CTL
                        mov.b #2, &MPU_CTL              ; locked: this does not switch it off
                        mov.b #12, &RS_OUT_BACK         ; a register, in page 0, which is "read-only"
                        mov.b #1, &0x2000               ; memory
                        mov.b #5, &RS_OUT_TOP
                        bis   #0x10, sr
                """;
        Machine m = DeviceAndLevelTest.asm(everyPageReadOnlyButCode);
        m.run(BIG);
        assertEquals(12, m.redstone().output(RedstonePort.BACK), "the registers are never protected");
        assertEquals(Machine.State.FAULTED, m.state());
        assertTrue(m.faultMessage().contains("read-only page 20"), m.faultMessage());
        assertEquals(0, m.redstone().output(RedstonePort.TOP));
        assertEquals(0, m.bus().read8(0x2000));
    }

    @Test void theFaultsAreTheOnesListed() {
        Machine odd = DeviceAndLevelTest.asm("mov #0x4501, pc");
        odd.run(BIG);
        assertEquals(Machine.State.FAULTED, odd.state());
        Machine illegal = DeviceAndLevelTest.asm(".word 0x0000");
        illegal.run(BIG);
        assertEquals(Machine.State.FAULTED, illegal.state());
        assertTrue(illegal.faultMessage().contains("illegal instruction"), illegal.faultMessage());
    }

    @Test void theConstantGeneratorCannotBeWritten() {
        Machine m = DeviceAndLevelTest.asm("mov #0x1234, r3\nmov r3, r9\nbis #0x10, sr");
        m.run(BIG);
        assertEquals(0, m.cpu().register(9));
    }

    @Test void aWordAccessIgnoresTheLowestAddressBit() {
        Machine m = DeviceAndLevelTest.asm("mov #0xbeef, &0x2000\nmov &0x2001, r9\nmov.b &0x2001, r10\nbis #0x10, sr");
        m.run(BIG);
        assertEquals(0xbeef, m.cpu().register(9));
        assertEquals(0xbe, m.cpu().register(10));
    }

    @Test void aResetWipesMemoryAndRegistersButNotTheDiskOrThePassword() {
        Machine m = DeviceAndLevelTest.asm("mov.b #15, &RS_OUT_BACK\nmov #0x1234, &0x2000\nmov #60, &TIMER_TICKS\nbis #0x10, sr");
        m.hsm().setSecret("lapis".getBytes());
        m.drive().insert(new Disk("keep".getBytes()));
        m.run(BIG);
        m.reset();
        assertEquals(0, m.redstone().output(RedstonePort.BACK));
        assertEquals(0, m.bus().read8(0x2000) | m.bus().read8(0x2001));
        assertEquals(0, m.bus().read8(0x80));
        assertTrue(m.hsm().hasSecret() && m.drive().disk() != null);
    }
}
