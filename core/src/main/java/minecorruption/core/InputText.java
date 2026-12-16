package minecorruption.core;

import java.io.ByteArrayOutputStream;

/**
 * Turns a typed line into the bytes handed to the program. Plain characters are
 * themselves; {@code \xNN} gives any byte, so an exploit can contain addresses and
 * other things that can't be typed. Also {@code \n \r \t \0 \\}.
 */
public final class InputText {
    private InputText() {}

    public static byte[] parse(String line) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(line.length());
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c != '\\' || i + 1 >= line.length()) {
                out.write(c);
                continue;
            }
            char e = line.charAt(++i);
            switch (e) {
                case 'n' -> out.write('\n');
                case 'r' -> out.write('\r');
                case 't' -> out.write('\t');
                case '0' -> out.write(0);
                case 'x' -> {
                    int hi = i + 1 < line.length() ? Character.digit(line.charAt(i + 1), 16) : -1;
                    int lo = i + 2 < line.length() ? Character.digit(line.charAt(i + 2), 16) : -1;
                    if (hi < 0 || lo < 0) {         // not a valid escape: keep it literally
                        out.write('\\');
                        out.write('x');
                    } else {
                        out.write(hi << 4 | lo);
                        i += 2;
                    }
                }
                default -> out.write(e);
            }
        }
        return out.toByteArray();
    }
}
