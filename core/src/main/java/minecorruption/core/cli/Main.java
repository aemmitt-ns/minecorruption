package minecorruption.core.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import minecorruption.core.Architecture;
import minecorruption.core.Architectures;
import minecorruption.core.Debugger;
import minecorruption.core.Firmware;
import minecorruption.core.IntelHex;
import minecorruption.core.Machine;

/**
 * Terminal front end for the debugger, for trying firmware without Minecraft.
 * Usage: minecorruption [--arch msp430] [firmware.s | firmware.hex]   (no file: the built-in demo lock)
 */
public final class Main {
    public static void main(String[] args) throws IOException {
        String archId = "msp430", file = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--arch") && i + 1 < args.length) archId = args[++i];
            else file = args[i];
        }
        Architecture arch = Architectures.get(archId);

        Firmware fw;
        if (file == null) {
            fw = arch.assemble(resource("/minecorruption/firmware/door.s"));
        } else {
            String text = Files.readString(Path.of(file), StandardCharsets.ISO_8859_1);
            fw = file.endsWith(".hex") ? IntelHex.parse(text) : arch.assemble(text);
        }

        Debugger dbg = new Debugger(new Machine(arch, fw));
        System.out.println("minecorruption debugger (" + arch.id() + "). 'help' for commands, 'q' to quit.");
        System.out.print(dbg.describe());
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.ISO_8859_1));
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
