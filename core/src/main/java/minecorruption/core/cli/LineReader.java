package minecorruption.core.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads lines from the keyboard with editing and history: left and right, Home and End,
 * Backspace and Delete, and Up and Down for earlier lines. On a real terminal it switches
 * the terminal to hand over keys one at a time; when input is piped in, it just reads lines.
 */
final class LineReader implements AutoCloseable {
    private final InputStream in = System.in;
    private final BufferedReader piped;
    private final List<String> history = new ArrayList<>();
    private final boolean raw;

    LineReader() {
        raw = onTerminal() && stty("-icanon -echo min 1");
        piped = raw ? null : new BufferedReader(new InputStreamReader(in, StandardCharsets.ISO_8859_1));
        if (raw) Runtime.getRuntime().addShutdownHook(new Thread(() -> stty("sane")));
    }

    /** True if both the keyboard and the screen are a real terminal, not a pipe or a file. */
    private static boolean onTerminal() {
        try {
            return new ProcessBuilder("/bin/sh", "-c", "test -t 0 && test -t 1").inheritIO().start().waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    private static boolean stty(String settings) {
        try {
            return new ProcessBuilder("/bin/sh", "-c", "stty " + settings + " < /dev/tty").inheritIO().start().waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    @Override public void close() {
        if (raw) stty("sane");
    }

    /** Shows the prompt and returns the line typed, without its newline; null at the end of input. */
    String readLine(String prompt) throws IOException {
        System.out.print(prompt);
        System.out.flush();
        if (!raw) return piped.readLine();

        StringBuilder line = new StringBuilder();
        int cursor = 0, recalled = history.size();
        while (true) {
            int c = in.read();
            if (c < 0 || (c == 4 && line.length() == 0)) {      // end of input, or Ctrl-D on an empty line
                System.out.println();
                return null;
            }
            if (c == '\r' || c == '\n') {
                System.out.println();
                String text = line.toString();
                if (!text.isBlank() && (history.isEmpty() || !history.get(history.size() - 1).equals(text))) history.add(text);
                return text;
            }
            if (c == 3) {                                       // Ctrl-C
                System.out.println();
                close();
                System.exit(130);
            }
            if (c == 127 || c == 8) {                           // Backspace
                if (cursor > 0) line.deleteCharAt(--cursor);
            } else if (c == 1) {                                // Ctrl-A
                cursor = 0;
            } else if (c == 5) {                                // Ctrl-E
                cursor = line.length();
            } else if (c == 27) {                               // an escape sequence: arrows and friends
                int next = in.read();
                if (next != '[' && next != 'O') continue;
                int code = in.read();
                StringBuilder digits = new StringBuilder();
                while (code >= '0' && code <= '9') {
                    digits.append((char) code);
                    code = in.read();
                }
                switch (code) {
                    case 'A', 'B' -> {
                        recalled = Math.max(0, Math.min(history.size(), recalled + (code == 'A' ? -1 : 1)));
                        line.setLength(0);
                        if (recalled < history.size()) line.append(history.get(recalled));
                        cursor = line.length();
                    }
                    case 'C' -> cursor = Math.min(line.length(), cursor + 1);
                    case 'D' -> cursor = Math.max(0, cursor - 1);
                    case 'H' -> cursor = 0;
                    case 'F' -> cursor = line.length();
                    case '~' -> {
                        if (digits.toString().equals("3") && cursor < line.length()) line.deleteCharAt(cursor);     // Delete
                        else if (digits.toString().equals("1")) cursor = 0;
                        else if (digits.toString().equals("4")) cursor = line.length();
                    }
                    default -> {}
                }
            } else if (c >= 0x20 && c < 0x7F) {
                line.insert(cursor++, (char) c);
            }
            // redraw: back to the start of the line, the prompt and text, clear what is left, place the cursor
            System.out.print("\r" + prompt + line + "\u001b[K");
            if (cursor < line.length()) System.out.print("\u001b[" + (line.length() - cursor) + "D");
            System.out.flush();
        }
    }
}
