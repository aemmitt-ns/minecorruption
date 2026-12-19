package minecorruption.core.cli;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import minecorruption.core.Architecture;
import minecorruption.core.Architectures;
import minecorruption.core.Debugger;
import minecorruption.core.Disk;
import minecorruption.core.Firmware;
import minecorruption.core.FirmwareFiles;
import minecorruption.core.Host;
import minecorruption.core.InputText;
import minecorruption.core.Machine;
import minecorruption.core.RedstonePort;

/**
 * The machine on the command line, without Minecraft.
 * <pre>
 *   run   FIRMWARE            use it as a player would: its terminal, and what its redstone does
 *   debug FIRMWARE            the debugger
 *   test  FIRMWARE SCRIPT...  check it against test scripts (see ScriptTest)
 *   mkdisk FIRMWARE FILE      write it out as a disk that the loader firmware can run
 * </pre>
 * FIRMWARE is a .s or .hex file. Options: --secret TEXT (the security module's password),
 * --seed N (make random numbers repeatable), --no-source (in debug, hide the C source lines,
 * to see exactly what a player sees), --disk FILE (a file to use as the disk in the
 * drive; it is written back if the program changes it), --arch NAME. With no arguments: debug the demo lock.
 */
public final class Main {
    public static void main(String[] args) throws IOException {
        String mode = "debug", archId = "msp430", secret = null;
        Long seed = null;
        Path diskFile = null;
        boolean showSource = true;
        List<String> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--arch" -> archId = args[++i];
                case "--secret" -> secret = args[++i];
                case "--seed" -> seed = Long.parseLong(args[++i]);
                case "--disk" -> diskFile = Path.of(args[++i]);
                case "--no-source" -> showSource = false;
                case "run", "debug", "test", "mkdisk" -> {
                    if (files.isEmpty()) mode = args[i];
                    else files.add(args[i]);
                }
                default -> files.add(args[i]);
            }
        }
        Architecture arch = Architectures.get(archId);
        Firmware firmware = files.isEmpty() ? arch.assemble(resource("/minecorruption/firmware/door.s"))
                : FirmwareFiles.load(arch, Path.of(files.get(0)));

        if (mode.equals("mkdisk")) {       // FIRMWARE OUT: the program as a disk the loader can run
            if (files.size() != 2) throw new IllegalArgumentException("mkdisk needs a program and a file to write");
            Disk made = Disk.program(firmware, arch.addressBits());
            Files.write(Path.of(files.get(1)), java.util.Arrays.copyOf(made.data(), made.used()));
            System.out.println("wrote " + files.get(1) + " (" + made.used() + " of " + Disk.SIZE + " bytes)");
            return;
        }
        if (mode.equals("test")) {
            int failures = 0;
            for (String script : files.subList(1, files.size())) {
                if (!ScriptTest.run(arch, firmware, Path.of(script), System.out)) failures++;
            }
            if (files.size() < 2) System.out.println("no test scripts given");
            System.exit(failures == 0 ? 0 : 1);
        }

        Machine machine = new Machine(arch, firmware);
        if (secret != null) machine.hsm().setSecret(secret.getBytes(StandardCharsets.ISO_8859_1));
        if (seed != null) machine.rng().setSeed(seed);
        Disk disk = null;
        byte[] diskBefore = null;
        if (diskFile != null) {       // a file standing in for a disk: read now, and written back if the program changes it
            diskBefore = java.nio.file.Files.exists(diskFile) ? java.nio.file.Files.readAllBytes(diskFile) : new byte[0];
            disk = new Disk(diskBefore).label(diskFile.getFileName().toString());
            machine.drive().insert(disk);
        }
        try (LineReader in = new LineReader()) {
            if (mode.equals("run")) terminal(machine, in);
            else debugger(machine, in, files.isEmpty() || !showSource ? Map.of() : sourceLines(Path.of(files.get(0))));
        }
        if (disk != null) {
            byte[] after = java.util.Arrays.copyOf(disk.data(), Math.max(disk.used(), Math.min(diskBefore.length, Disk.SIZE)));
            if (!java.util.Arrays.equals(after, diskBefore)) {
                java.nio.file.Files.write(diskFile, after);
                System.out.println("[disk written back to " + diskFile + "]");
            }
        }
    }

    /** The lock as a player meets it: what it prints, a prompt when it wants input, and its redstone. */
    private static void terminal(Machine machine, LineReader in) throws IOException {
        boolean[] midLine = {false};        // whether the program has left the cursor part-way along a line
        machine.setHost(new Host() {
            @Override public void consoleOutput(int ch) {
                System.out.print(ch == '\n' || (ch >= 0x20 && ch < 0x7F) ? (char) ch : '.');
                midLine[0] = ch != '\n';
            }

            @Override public void redstoneChanged(int face, int level) {
                System.out.println((midLine[0] ? "\n" : "") + "[redstone " + RedstonePort.FACES.get(face) + " = " + level + "]");
                midLine[0] = false;
            }
        });
        while (true) {
            Machine.Stop stop = machine.run(5_000_000);
            System.out.flush();
            switch (stop) {
                case WAITING_INPUT -> {
                    // a program that printed its own prompt ("gate> ") gets no second one
                    String line = in.readLine(midLine[0] ? "" : "> ");
                    if (line == null) return;
                    midLine[0] = false;
                    machine.provideInput(InputText.parse(line));
                }
                case SLEEPING -> {        // keep time as the game would: twenty ticks a second
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        return;
                    }
                    machine.tick();
                }
                case HALTED -> {
                    if (machine.rebootRequested()) {      // the program restarted itself: a clear screen in the game
                        System.out.println((midLine[0] ? "\n" : "") + "[rebooted]");
                        midLine[0] = false;
                        machine.reset();
                        continue;
                    }
                    System.out.println((midLine[0] ? "\n" : "") + "[program finished]");
                    return;
                }
                case FAULTED -> {
                    System.out.println((midLine[0] ? "\n" : "") + "[fault: " + machine.faultMessage() + "]");
                    return;
                }
                default -> {}       // still computing: keep going
            }
        }
    }

    private static void debugger(Machine machine, LineReader in, Map<Integer, String> sourceLines) throws IOException {
        Debugger dbg = new Debugger(machine);
        dbg.setSourceLines(sourceLines);
        System.out.println("minecorruption debugger (" + machine.architecture().id() + "). 'help' for commands, 'q' to quit.");
        System.out.print(dbg.describe());
        while (true) {
            String line = in.readLine("> ");
            if (line == null || line.trim().equals("q") || line.trim().equals("quit")) break;
            System.out.print(dbg.exec(line));
        }
    }

    /** A .src file beside the firmware, if there is one: "address TAB source line" per line, from ./mc build. */
    private static Map<Integer, String> sourceLines(Path firmware) throws IOException {
        String name = firmware.getFileName().toString();
        Path file = firmware.resolveSibling(name.substring(0, name.lastIndexOf('.')) + ".src");
        Map<Integer, String> lines = new HashMap<>();
        if (!Files.exists(file)) return lines;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            int tab = line.indexOf('\t');
            if (tab > 0) lines.put(Integer.parseInt(line.substring(0, tab), 16), line.substring(tab + 1));
        }
        return lines;
    }

    private static String resource(String name) throws IOException {
        try (InputStream s = Main.class.getResourceAsStream(name)) {
            return new String(s.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
