package minecorruption.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class DiskTest {
    static final Architecture ARCH = DeviceAndLevelTest.ARCH;
    static final int BIG = DeviceAndLevelTest.BIG;

    static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    static int word(Machine m, int address) {
        return m.bus().read8(address) | m.bus().read8(address + 1) << 8;
    }

    static String order(int pos, int buf, int len, int what) {
        return "mov #" + pos + ", &DISK_POS\nmov #" + buf + ", &DISK_BUF\nmov #" + len + ", &DISK_LEN\nmov.b #" + what + ", &DISK_CTL\n";
    }

    @Test void readingCopiesExactlyTheBytesAskedForAndMovesOn() {
        Machine m = DeviceAndLevelTest.asm(order(2, 0x3000, 4, 1) + "mov.b #1, &DISK_CTL\nbis #0x10, sr");
        m.drive().insert(new Disk(bytes("abcdefghij")));
        for (int i = 0; i < 16; i++) m.bus().write8(0x3000 + i, 0x55);
        m.run(BIG);
        assertEquals("ghij", new String(m.bus().ram(), 0x3000, 4, StandardCharsets.ISO_8859_1), "the second read carries on from where the first stopped");
        assertEquals(0x55, m.bus().read8(0x3004), "nothing past the bytes asked for is touched");
        assertEquals(4, word(m, 0x70 + DiskDrive.CNT));
        assertEquals(10, word(m, 0x70 + DiskDrive.POS));
        assertEquals(Disk.SIZE, word(m, 0x70 + DiskDrive.DISK_SIZE));
        assertEquals(DiskDrive.PRESENT, m.bus().read8(0x70 + DiskDrive.STATUS));
    }

    @Test void readingStopsAtTheEndOfTheDisk() {
        Machine m = DeviceAndLevelTest.asm(order(Disk.SIZE - 3, 0x3000, 8, 1) + "bis #0x10, sr");
        Disk disk = new Disk();
        disk.data()[Disk.SIZE - 1] = 'z';
        m.drive().insert(disk);
        m.run(BIG);
        assertEquals(3, word(m, 0x70 + DiskDrive.CNT));
        assertEquals('z', m.bus().read8(0x3002));
    }

    @Test void anEmptyDriveMovesNothing() {
        Machine m = DeviceAndLevelTest.asm(order(0, 0x3000, 8, 1) + order(0, 0x3000, 8, 2) + "bis #0x10, sr");
        m.bus().write8(0x3000, 0x55);
        m.run(BIG);
        assertEquals(0, word(m, 0x70 + DiskDrive.CNT));
        assertEquals(0x55, m.bus().read8(0x3000));
        assertEquals(0, m.bus().read8(0x70 + DiskDrive.STATUS));
        assertEquals(0, word(m, 0x70 + DiskDrive.DISK_SIZE));
    }

    @Test void writingPutsMemoryOnTheDiskAndTellsTheHost() {
        Machine m = DeviceAndLevelTest.asm(order(5, 0x3000, 3, 2) + "bis #0x10, sr");
        int[] told = {0};
        m.setHost(new Host() {
            @Override public void consoleOutput(int ch) {}
            @Override public void redstoneChanged(int face, int level) {}
            @Override public void diskWritten() { told[0]++; }
        });
        Disk disk = new Disk();
        m.drive().insert(disk);
        for (int i = 0; i < 3; i++) m.bus().write8(0x3000 + i, "xyz".charAt(i));
        m.run(BIG);
        assertArrayEquals(bytes("xyz"), Arrays.copyOfRange(disk.data(), 5, 8));
        assertEquals(8, disk.used());
        assertEquals(1, told[0]);
    }

    @Test void aWriteProtectedDiskCanBeReadButNotWritten() {
        Machine m = DeviceAndLevelTest.asm(order(0, 0x3000, 3, 2) + "mov &DISK_CNT, r10\n" + order(0, 0x3100, 3, 1) + "bis #0x10, sr");
        Disk disk = new Disk(bytes("abc")).writeProtected(true);
        m.drive().insert(disk);
        m.run(BIG);
        assertEquals(0, m.cpu().register(10), "the write must move nothing");
        assertArrayEquals(bytes("abc"), Arrays.copyOf(disk.data(), 3));
        assertEquals('a', m.bus().read8(0x3100));
        assertEquals(DiskDrive.PRESENT | DiskDrive.PROTECTED, m.bus().read8(0x70 + DiskDrive.STATUS));
    }

    @Test void theDiskOutlivesAResetAndIsNotPartOfASnapshot() {
        Machine m = DeviceAndLevelTest.asm("bis #0x10, sr");
        Disk disk = new Disk(bytes("keep"));
        m.drive().insert(disk);
        byte[] snapshot = m.snapshot();
        m.reset();
        assertTrue(m.drive().disk() == disk);
        assertTrue(m.drive().eject() == disk);
        assertNull(m.drive().disk());
        m.restore(snapshot);
        assertNull(m.drive().disk(), "restoring a snapshot must not bring a disk back");
    }

    @Test void aDebuggerCopyGetsItsOwnCopyOfTheDisk() {
        Machine m = DeviceAndLevelTest.asm(order(0, 0x3000, 1, 2) + "bis #0x10, sr");
        Disk disk = new Disk(bytes("a")).label("mine");
        m.drive().insert(disk);
        Machine copy = m.mirror();
        copy.bus().write8(0x3000, 'Z');
        copy.run(BIG);
        assertEquals('Z', copy.drive().disk().data()[0]);
        assertEquals("mine", copy.drive().disk().label());
        assertEquals('a', disk.data()[0], "what the debugger's copy writes must not reach the real disk");
    }

    @Test void steppingBackUndoesAReadButNotAWrite() {
        Machine m = DeviceAndLevelTest.asm(order(0, 0x3000, 2, 1) + "bis #0x10, sr").mirror();
        m.enableHistory();
        m.drive().insert(new Disk(bytes("hi")));
        m.run(BIG);
        assertEquals('h', m.bus().read8(0x3000));
        assertTrue(m.stepBack() && m.stepBack());      // the halt, then the read
        assertEquals(0, m.bus().read8(0x3000));
        assertEquals(0, word(m, 0x70 + DiskDrive.POS));
    }

    @Test void theDebuggerShowsTheDisk() {
        Machine m = DeviceAndLevelTest.asm("bis #0x10, sr");
        Debugger d = new Debugger(m);
        assertTrue(d.exec("io").contains("disk   none"));
        assertTrue(d.exec("disk").contains("empty"));
        m.drive().insert(new Disk(bytes("hello disk")).label("greeting").writeProtected(true));
        String io = d.exec("io");
        assertTrue(io.contains("\"greeting\"") && io.contains("10 of 4096") && io.contains("write-protected"), io);
        assertTrue(d.exec("disk").contains("hello disk"));
    }

    @Test void anOldSavedStateFromBeforeTheDriveStillLoads() {
        Machine m = DeviceAndLevelTest.asm("mov #0x1234, r7\nbis #0x10, sr");
        m.run(BIG);
        byte[] now = m.snapshot();
        // rebuild it as version 2: the same, without the drive's four words
        int header = 4 + 4, ram = m.bus().size(), driveBytes = 8;
        byte[] old = new byte[now.length - driveBytes];
        System.arraycopy(now, 0, old, 0, now.length - ram - driveBytes);
        System.arraycopy(now, now.length - ram, old, old.length - ram, ram);
        old[header - 1] = 2;
        Machine again = DeviceAndLevelTest.asm("mov #0x1234, r7\nbis #0x10, sr");
        again.restore(old);
        assertEquals(0x1234, again.cpu().register(7));
        assertEquals(Machine.State.HALTED, again.state());
    }

    // ---- program disks and the loader -------------------------------------------

    static final String PROGRAM = """
                    .org  0x4400
            start:  mov   #0x4400, sp
                    mov   #text, r15
            next:   mov.b @r15+, r14
                    tst.b r14
                    jz    done
                    mov.b r14, &CON_TX
                    jmp   next
            done:   mov.b #7, &RS_OUT_TOP
                    bis   #0x10, sr
            text:   .asciz "from the disk"
                    .org  0xfffe
                    .word start
            """;

    @Test void aProgramDiskHasAHeaderThenTheProgram() {
        Firmware fw = ARCH.assemble(PROGRAM);
        Disk disk = Disk.program(fw, ARCH.addressBits());
        byte[] d = disk.data();
        assertEquals('M', d[0]);
        assertEquals('C', d[1]);
        assertEquals(0x4400, (d[2] & 0xFF) | (d[3] & 0xFF) << 8);
        assertEquals(0x4400, (d[6] & 0xFF) | (d[7] & 0xFF) << 8);
        byte[] code = fw.segments().get(0).data();
        assertEquals(code.length, (d[4] & 0xFF) | (d[5] & 0xFF) << 8);
        assertArrayEquals(code, Arrays.copyOfRange(d, 8, 8 + code.length));
    }

    @Test void aProgramTooBigForADiskIsRefused() {
        String big = ".org 0x4400\nstart: jmp start\n.org 0x6000\n.word 1\n.org 0xfffe\n.word start\n";
        assertThrows(IllegalArgumentException.class, () -> Disk.program(ARCH.assemble(big), ARCH.addressBits()));
    }

    @Test void theLoaderRunsAProgramDisk() {
        Machine m = DeviceAndLevelTest.level("boot");
        StringBuilder text = DeviceAndLevelTest.listen(m);
        m.run(BIG);
        assertEquals(Machine.State.RUNNING, m.state(), "with no disk it waits");
        assertTrue(text.toString().contains("Put a program disk in the drive."));
        m.drive().insert(Disk.program(ARCH.assemble(PROGRAM), ARCH.addressBits()));
        m.run(BIG);
        assertTrue(text.toString().endsWith("Running the disk.\n\nfrom the disk"), text.toString());
        assertEquals(7, m.redstone().output(RedstonePort.TOP));
        assertEquals(Machine.State.HALTED, m.state());
    }

    @Test void theLoaderTurnsAwayADiskThatIsNotAProgram() {
        Machine m = DeviceAndLevelTest.level("boot");
        StringBuilder text = DeviceAndLevelTest.listen(m);
        m.drive().insert(new Disk(bytes("just a note")));
        m.run(BIG);
        assertTrue(text.toString().contains("not a program disk"));
        int said = text.length();
        m.run(BIG);
        assertEquals(said, text.length(), "it should say so once, not over and over");
        m.drive().eject();
        m.run(BIG);
        m.drive().insert(Disk.program(ARCH.assemble(PROGRAM), ARCH.addressBits()));
        m.run(BIG);
        assertTrue(text.toString().endsWith("from the disk"), "after a swap it should load the good disk");
    }

    @Test void aProgramDiskClaimingToBeLongerThanItIsIsTurnedAway() {
        Machine m = DeviceAndLevelTest.level("boot");
        StringBuilder text = DeviceAndLevelTest.listen(m);
        m.drive().insert(new Disk(new byte[] {'M', 'C', 0x00, 0x44, (byte) 0xff, 0x7f, 0x00, 0x44}));
        m.run(BIG);
        assertTrue(text.toString().contains("not a program disk"));
    }

    // ---- the notepad ---------------------------------------------------------------

    @Test void theNotepadCarriesANoteFromOneComputerToAnother() {
        Machine first = DeviceAndLevelTest.level("notes");
        StringBuilder said = DeviceAndLevelTest.listen(first);
        first.run(BIG);
        assertTrue(said.toString().contains("No disk in the drive"));
        Disk disk = new Disk();
        first.drive().insert(disk);
        DeviceAndLevelTest.type(first, "");
        assertTrue(said.toString().endsWith("On the disk: \nNew note (or just Enter): "), said.toString());
        DeviceAndLevelTest.type(first, "meet at the mine");
        assertTrue(said.toString().contains("Saved."));
        assertEquals("meet at the mine".length(), disk.used());

        Machine second = DeviceAndLevelTest.level("notes");
        StringBuilder there = DeviceAndLevelTest.listen(second);
        second.drive().insert(first.drive().eject());
        second.run(BIG);
        assertTrue(there.toString().contains("On the disk: meet at the mine\n"), there.toString());

        disk.writeProtected(true);
        DeviceAndLevelTest.type(second, "changed");
        assertTrue(there.toString().contains("write-protected"));
        assertFalse(new String(disk.data(), StandardCharsets.ISO_8859_1).contains("changed"));
    }
}
