package minecorruption.core;

import java.util.List;
import java.util.Map;

/** A program image: bytes to place in memory, plus optional symbol names for the debugger. */
public record Firmware(List<Segment> segments, Map<String, Integer> symbols) {
    public record Segment(int address, byte[] data) {}

    public Firmware withSymbols(Map<String, Integer> symbols) {
        return new Firmware(segments, Map.copyOf(symbols));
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
