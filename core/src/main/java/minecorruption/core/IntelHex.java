package minecorruption.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Reads Intel HEX, which is what {@code objcopy -O ihex} produces from a compiled ELF. */
public final class IntelHex {
    private IntelHex() {}

    public static Firmware parse(String text) {
        List<Firmware.Segment> segments = new ArrayList<>();
        int upper = 0, lineNo = 0;
        for (String raw : text.split("\\R")) {
            lineNo++;
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.charAt(0) != ':' || line.length() < 11 || line.length() % 2 == 0) {
                throw new IllegalArgumentException("line " + lineNo + ": not an Intel HEX record");
            }
            byte[] b = new byte[(line.length() - 1) / 2];
            int sum = 0;
            for (int i = 0; i < b.length; i++) {
                b[i] = (byte) Integer.parseInt(line.substring(1 + 2 * i, 3 + 2 * i), 16);
                sum += b[i];
            }
            int len = b[0] & 0xFF;
            if (b.length != len + 5) throw new IllegalArgumentException("line " + lineNo + ": bad length");
            if ((sum & 0xFF) != 0) throw new IllegalArgumentException("line " + lineNo + ": bad checksum");
            int addr = (b[1] & 0xFF) << 8 | (b[2] & 0xFF);
            byte[] data = Arrays.copyOfRange(b, 4, 4 + len);
            switch (b[3] & 0xFF) {
                case 0 -> segments.add(new Firmware.Segment(upper + addr, data));
                case 1 -> { return new Firmware(segments, Map.of()); }
                case 2 -> upper = ((data[0] & 0xFF) << 8 | (data[1] & 0xFF)) << 4;
                case 4 -> upper = ((data[0] & 0xFF) << 8 | (data[1] & 0xFF)) << 16;
                default -> {}   // start-address records: the reset vector decides where we start
            }
        }
        return new Firmware(segments, Map.of());
    }
}
