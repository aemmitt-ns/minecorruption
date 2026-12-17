package minecorruption.core.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import minecorruption.core.Architecture;
import minecorruption.core.Architectures;
import minecorruption.core.Debugger;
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
 * </pre>
 * FIRMWARE is a .s or .hex file. Options: --secret TEXT (the security module's password),
 * --seed N (make random numbers repeatable), --arch NAME. With no arguments: debug the demo lock.
 */
public final class Main {
    public static void main(String[] args) throws IOException {
        String mode = "debug", archId = "msp430", secret = null;
        Long seed = null;
        List<String> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--arch" -> archId = args[++i];
                case "--secret" -> secret = args[++i];
                case "--seed" -> seed = Long.parseLong(args[++i]);
                case "run", "debug", "test" -> {
                    if (files.isEmpty()) mode = args[i];
                    else files.add(args[i]);
                }
                default -> files.add(args[i]);
            }
        }
        Architecture arch = Architectures.get(archId);
        Firmware firmware = files.isEmpty() ? arch.assemble(resource("/minecorruption/firmware/door.s"))
                : FirmwareFiles.load(arch, Path.of(files.get(0)));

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
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.ISO_8859_1));
        if (mode.equals("run")) terminal(machine, in);
        else debugger(machine, in);
    }

    /** The lock as a player meets it: what it prints, a prompt when it wants input, and its redstone. */
    private static void terminal(Machine machine, BufferedReader in) throws IOException {
        machine.setHost(new Host() {
            @Override public void consoleOutput(int ch) {
                System.out.print(ch == '\n' || (ch >= 0x20 && ch < 0x7F) ? (char) ch : '.');
            }

            @Override public void redstoneChanged(int face, int level) {
                System.out.println("[redstone " + RedstonePort.FACES.get(face) + " = " + level + "]");
            }
        });
        while (true) {
            Machine.Stop stop = machine.run(5_000_000);
            System.out.flush();
            switch (stop) {
                case WAITING_INPUT -> {
                    System.out.print("> ");
                    System.out.flush();
                    String line = in.readLine();
                    if (line == null) return;
                    machine.provideInput(InputText.parse(line));
                }
                case HALTED -> {
                    System.out.println("[program finished]");
                    return;
                }
                case FAULTED -> {
                    System.out.println("[fault: " + machine.faultMessage() + "]");
                    return;
                }
                default -> {}       // still computing: keep going
            }
        }
    }

    private static void debugger(Machine machine, BufferedReader in) throws IOException {
        Debugger dbg = new Debugger(machine);
        System.out.println("minecorruption debugger (" + machine.architecture().id() + "). 'help' for commands, 'q' to quit.");
        System.out.print(dbg.describe());
        while (true) {
            System.out.print("> ");
            System.out.flush();
            String line = in.readLine();
            if (line == null || line.trim().equals("q") || line.trim().equals("quit")) break;
            System.out.print(dbg.exec(line));
        }
    }

    private static String resource(String name) throws IOException {
        try (InputStream s = Main.class.getResourceAsStream(name)) {
            return new String(s.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
