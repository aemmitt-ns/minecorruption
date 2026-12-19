package minecorruption.core.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import minecorruption.core.Architecture;
import minecorruption.core.Disk;
import minecorruption.core.Firmware;
import minecorruption.core.Host;
import minecorruption.core.InputText;
import minecorruption.core.Machine;
import minecorruption.core.RedstonePort;

/**
 * Runs a level against a script that says what it should do. One step per line:
 * <pre>
 *   # a comment
 *   expect TEXT        the program prints TEXT (searched for after the last thing matched)
 *   absent TEXT        TEXT has not been printed since the last expect
 *   type TEXT          answer its prompt; \xNN gives any byte; "type" alone sends an empty line
 *   signal FACE N      the redstone it emits from FACE (front back left right top bottom) is N
 *   input FACE N       a redstone signal of strength N arrives at FACE
 *   state WHAT         waiting, finished, fault or running
 *   secret TEXT        set the security module's password
 *   seed N             make its random numbers repeatable
 *   reboot             restart it
 *   disk TEXT          put a disk holding TEXT in the drive (\xNN gives any byte)
 *   diskfile FILE      put a disk holding that file's bytes in the drive (FILE is beside the script)
 *   protect            write-protect the disk in the drive
 *   eject              take the disk out
 *   ondisk TEXT        the disk in the drive has TEXT on it somewhere
 * </pre>
 * Before each check the program is run until it stops or has clearly settled.
 */
final class ScriptTest {
    private static final int SETTLE_STEPS = 2_000_000;

    private ScriptTest() {}

    static boolean run(Architecture arch, Firmware firmware, Path script, PrintStream out) throws IOException {
        Machine m = new Machine(arch, firmware);
        m.setInstantSleep(true);
        StringBuilder printed = new StringBuilder();
        m.setHost(new Host() {
            @Override public void consoleOutput(int ch) { printed.append((char) ch); }
            @Override public void redstoneChanged(int face, int level) {}
        });
        int matched = 0;        // how far into the output earlier expects have got
        List<String> lines = Files.readAllLines(script, StandardCharsets.UTF_8);
        for (int number = 1; number <= lines.size(); number++) {
            String line = lines.get(number - 1).strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int space = line.indexOf(' ');
            String verb = (space < 0 ? line : line.substring(0, space)).toLowerCase(Locale.ROOT);
            String rest = space < 0 ? "" : line.substring(space + 1).strip();
            String problem = null;
            try {
                switch (verb) {
                    case "expect" -> {
                        settle(m);
                        int at = printed.indexOf(rest, matched);
                        if (at < 0) problem = "expected \"" + rest + "\" but since the last match it printed:\n" + indent(printed.substring(matched));
                        else matched = at + rest.length();
                    }
                    case "absent" -> {
                        settle(m);
                        if (printed.indexOf(rest, matched) >= 0) problem = "\"" + rest + "\" was printed, and should not have been";
                    }
                    case "type" -> {
                        settle(m);
                        if (m.state() != Machine.State.WAITING_INPUT) problem = "cannot type: the program is " + describe(m) + ", not waiting for input";
                        else m.provideInput(InputText.parse(rest));
                    }
                    case "signal", "input" -> {
                        String[] parts = rest.split("\\s+");
                        int face = RedstonePort.FACES.indexOf(parts[0].toLowerCase(Locale.ROOT)), level = Integer.parseInt(parts[1]);
                        if (face < 0) {
                            problem = "no face called " + parts[0];
                        } else if (verb.equals("input")) {
                            m.redstone().setInput(face, level);
                        } else {
                            settle(m);
                            if (m.redstone().output(face) != level) problem = "signal on " + parts[0] + " is " + m.redstone().output(face) + ", expected " + level;
                        }
                    }
                    case "state" -> {
                        settle(m);
                        if (!describe(m).startsWith(rest.toLowerCase(Locale.ROOT))) problem = "the program is " + describe(m) + ", expected " + rest;
                    }
                    case "secret" -> m.hsm().setSecret(rest.getBytes(StandardCharsets.ISO_8859_1));
                    case "seed" -> m.rng().setSeed(Long.parseLong(rest));
                    case "disk" -> m.drive().insert(new Disk(InputText.parse(rest)));
                    case "diskfile" -> m.drive().insert(new Disk(Files.readAllBytes(script.resolveSibling(rest))));
                    case "protect" -> m.drive().disk().writeProtected(true);
                    case "eject" -> m.drive().eject();
                    case "ondisk" -> {
                        settle(m);
                        Disk disk = m.drive().disk();
                        String all = disk == null ? "" : new String(disk.data(), StandardCharsets.ISO_8859_1);
                        String want = new String(InputText.parse(rest), StandardCharsets.ISO_8859_1);
                        if (disk == null) problem = "the drive is empty";
                        else if (!all.contains(want)) problem = "\"" + rest + "\" is not on the disk";
                    }
                    case "reboot" -> {
                        m.reset();
                        printed.setLength(0);
                        matched = 0;
                    }
                    default -> problem = "unknown step \"" + verb + "\"";
                }
            } catch (RuntimeException e) {
                problem = "could not understand this step (" + e + ")";
            }
            if (problem != null) {
                out.println("FAIL " + script + ":" + number + ": " + line);
                out.println("     " + problem);
                return false;
            }
        }
        out.println("pass " + script);
        return true;
    }

    /**
     * Runs the program until it stops or has clearly settled. Sleeps take no time here, and a
     * program that reboots itself is restarted, as the game would do, up to a point.
     */
    private static void settle(Machine m) {
        for (int restarts = 0; ; restarts++) {
            m.run(SETTLE_STEPS);
            if (!m.rebootRequested() || restarts >= 8) return;
            m.reset();
        }
    }

    private static String describe(Machine m) {
        return switch (m.state()) {
            case WAITING_INPUT -> "waiting";
            case HALTED -> "finished";
            case FAULTED -> "fault (" + m.faultMessage() + ")";
            default -> "running";
        };
    }

    private static String indent(String text) {
        return text.isEmpty() ? "       (nothing)" : "       " + text.strip().replace("\n", "\n       ");
    }
}
