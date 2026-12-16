package minecorruption.core;

import java.util.List;
import java.util.Map;

/** A program image: bytes to place in memory, plus optional symbol names for the debugger. */
public record Firmware(List<Segment> segments, Map<String, Integer> symbols) {
    public record Segment(int address, byte[] data) {}

    public static Firmware raw(int address, byte[] data) {
        return new Firmware(List.of(new Segment(address, data)), Map.of());
    }
}
