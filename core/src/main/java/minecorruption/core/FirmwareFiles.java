package minecorruption.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads firmware from a file on disk: assembly ({@code .s}) or Intel HEX ({@code .hex}).
 * Files beside it with the same name are picked up too: {@code .sym} (names, from nm)
 * and {@code .hints} (hints for the debugger).
 */
public final class FirmwareFiles {
    private FirmwareFiles() {}

    public static Firmware load(Architecture arch, Path file) throws IOException {
        String name = file.getFileName().toString();
        String text = Files.readString(file, StandardCharsets.ISO_8859_1);
        Firmware firmware;
        if (name.endsWith(".hex")) {
            firmware = IntelHex.parse(text);
            Path symbols = sibling(file, ".sym");
            if (Files.exists(symbols)) firmware = firmware.withSymbols(Firmware.parseSymbols(Files.readString(symbols)));
        } else {
            firmware = arch.assemble(text);
        }
        Path hints = sibling(file, ".hints");
        if (Files.exists(hints)) firmware = firmware.withHints(Firmware.parseHints(Files.readString(hints)));
        return firmware;
    }

    private static Path sibling(Path file, String extension) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return file.resolveSibling((dot < 0 ? name : name.substring(0, dot)) + extension);
    }
}
