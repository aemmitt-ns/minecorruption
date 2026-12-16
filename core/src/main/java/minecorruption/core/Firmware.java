package minecorruption.core;

import java.util.List;
import java.util.Map;

/**
 * A program image: bytes to place in memory, plus optional symbol names for the
 * debugger and optional hints from whoever wrote the level.
 */
public record Firmware(List<Segment> segments, Map<String, Integer> symbols, List<String> hints) {
    public record Segment(int address, byte[] data) {}

    public Firmware(List<Segment> segments, Map<String, Integer> symbols) {
        this(segments, symbols, List.of());
    }

    public Firmware withSymbols(Map<String, Integer> symbols) {
        return new Firmware(segments, Map.copyOf(symbols), hints);
    }

    public Firmware withHints(List<String> hints) {
        return new Firmware(segments, symbols, List.copyOf(hints));
    }

    /**
     * Reads a hints file: plain text, one hint after another, separated by lines
     * containing only "---". The debugger's "hint" command gives them out one at a time.
     */
    public static List<String> parseHints(String text) {
        List<String> hints = new java.util.ArrayList<>();
        for (String part : text.split("(?m)^---\\s*$")) {
            String hint = part.strip();
            if (!hint.isEmpty()) hints.add(hint);
        }
        return hints;
    }

    /**
     * Reads a symbol list in the format {@code nm} prints: "address type name" per line.
     * Compiler-internal names (starting with a dot) are skipped.
     */
    public static Map<String, Integer> parseSymbols(String text) {
        Map<String, Integer> symbols = new java.util.LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length != 3 || parts[2].startsWith(".")) continue;
            try {
                symbols.put(parts[2], Integer.parseInt(parts[0], 16));
            } catch (NumberFormatException e) {
                // not a symbol line
            }
        }
        return symbols;
    }

    public static Firmware raw(int address, byte[] data) {
        return new Firmware(List.of(new Segment(address, data)), Map.of());
    }
}
