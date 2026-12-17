package minecorruption.mod.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import minecorruption.core.DebugView;
import minecorruption.core.RedstonePort;
import minecorruption.mod.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * A translucent black terminal over the world. It knows nothing about machines:
 * the server sends text, and each line typed here is sent back.
 * With a debugger view it also draws panes of code, registers, memory and stack.
 */
public final class TerminalScreen extends GridScreen {
    private static final int MAX_BUFFER = 64_000;

    private final BlockPos pos;
    private final boolean debugger;
    private final StringBuilder buffer = new StringBuilder();
    private final StringBuilder input = new StringBuilder();
    private int cursor;                      // where in the input line the next character goes
    // Histories outlive the screen, so closing a terminal (or the lock rebooting) doesn't lose them.
    // Answers given in the debugger with "in" are also remembered for the real terminal: work
    // an input out on the copy, then walk up to the real lock and press Up, Enter.
    private static final int HISTORY_LIMIT = 200;
    private static final List<String> TERMINAL_HISTORY = new ArrayList<>(), DEBUGGER_HISTORY = new ArrayList<>();

    private final List<String> history;
    private int historyIndex;
    private int scroll;                      // lines scrolled back from the bottom
    private List<String> wrapped = List.of();
    private int wrappedCols = -1;
    private DebugView view, previous;        // debugger sessions only: what the panes show, and what they showed before
    private final List<Integer> codeAddresses = new ArrayList<>();   // address on each visible code row, -1 for a name
    private String lastCommand = "";
    private final String[][] buttons;
    private boolean panesHidden;             // F6: give the whole window to the console, for reading long output

    public TerminalScreen(BlockPos pos, boolean debugger, String title, String text) {
        super(Component.literal(title));
        this.pos = pos;
        this.debugger = debugger;
        buttons = debugger ? DEBUGGER_BUTTONS : TERMINAL_BUTTONS;
        history = debugger ? DEBUGGER_HISTORY : TERMINAL_HISTORY;
        historyIndex = history.size();
        buffer.append(text);
    }

    boolean isFor(BlockPos pos, boolean debugger) {
        return this.pos.equals(pos) && this.debugger == debugger;
    }

    /** What the debugger panes currently show, or null. */
    public DebugView view() {
        return view;
    }

    /** Whether the paned layout is in use (it needs a large enough window). */
    public boolean showsPanes() {
        return panes();
    }

    /** Screen position (in GUI units) of the middle of one of the bottom buttons, for tests that click on it. */
    public int[] buttonPosition(String label) {
        float scale = scale();
        for (int i = 0; i < buttons.length; i++) {
            if (buttons[i][0].equals(label)) {
                return new int[] {(int) ((left() + PAD + (buttonColumn(i) + buttonWidth() / 2) * CELL_W) * scale),
                        (int) ((top() + TITLE_H + PAD + (rows() - 1) * CELL_H + CELL_H / 2) * scale)};
            }
        }
        throw new IllegalArgumentException("no button " + label);
    }

    /** Screen position (in GUI units) of the middle of a visible code row, for tests that click on it. */
    public int[] codeRowPosition(int row) {
        float scale = scale();
        return new int[] {(int) ((left() + PAD + 10 * CELL_W) * scale),
                (int) ((top() + TITLE_H + PAD + (1 + row) * CELL_H + CELL_H / 2) * scale)};
    }

    /** Address shown on a visible code row, or -1 for a name or an empty row. */
    public int codeRowAddress(int row) {
        return row < codeAddresses.size() ? codeAddresses.get(row) : -1;
    }

    void setView(DebugView next) {
        previous = view;
        view = next;
        wrappedCols = -1;
    }

    void append(String text) {
        buffer.append(text);
        if (buffer.length() > MAX_BUFFER) buffer.delete(0, buffer.length() - MAX_BUFFER);
        wrappedCols = -1;
        scroll = 0;
    }

    // ---- layout -------------------------------------------------------------


    private List<String> lines() {
        int cols = cols();
        if (wrappedCols != cols) {
            List<String> out = new ArrayList<>();
            for (String line : buffer.toString().split("\n", -1)) {
                do {
                    out.add(line.length() > cols ? line.substring(0, cols) : line);
                    line = line.length() > cols ? line.substring(cols) : "";
                } while (!line.isEmpty());
            }
            if (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) out.remove(out.size() - 1);
            wrapped = out;
            wrappedCols = cols;
        }
        return wrapped;
    }

    // ---- drawing ------------------------------------------------------------

    @Override protected void draw(GuiGraphicsExtractor g) {
        int cols = cols(), rows = rows(), x0 = left(), y0 = top();
        int x1 = x0 + cols * CELL_W + 2 * PAD, y1 = y0 + rows * CELL_H + 2 * PAD + TITLE_H;
        boolean panes = panes();

        g.fill(x0, y0, x1, y1, BACKGROUND);
        g.fill(x0, y0, x1, y0 + TITLE_H, TITLE_BAR);
        g.outline(x0, y0, x1 - x0, y1 - y0, BORDER);
        g.text(font, title, x0 + PAD, y0 + 2, DIM, false);
        if (panes) {
            int statusX = x0 + PAD + font.width(title) + 12;
            g.text(font, view.status(), statusX, y0 + 2, view.status().startsWith("fault") ? ALERT : TEXT, false);
        }
        String hint = scroll > 0 ? "[scrolled: PgDn]" : panes ? "[F4 back  F5 run  F6 panes  F7 step  F8 over  F9 out]"
                : debugger && panesHidden ? "[F6 shows the panes]" : "[Esc to close]";
        g.text(font, hint, x1 - PAD - font.width(hint), y0 + 2, DIM, false);

        int gx = x0 + PAD, gy = y0 + TITLE_H + PAD;       // top-left of the character grid
        int consoleTop = panes ? drawPanes(g, gx, gy, cols, rows) : 0;

        // the last row is the input line; the rows above it show the end of the output
        List<String> lines = lines();
        int textRows = rows - consoleTop - 1 - buttonRows();
        int end = Math.max(0, lines.size() - scroll);
        int start = Math.max(0, end - textRows);
        int y = gy + consoleTop * CELL_H;
        for (int i = start; i < end; i++, y += CELL_H) row(g, lines.get(i), gx, y, TEXT);

        drawButtons(g, gx, gy + (rows - 1) * CELL_H);
        int inputY = gy + (rows - 1 - buttonRows()) * CELL_H;
        String prompt = "> " + input;
        int at = 2 + cursor;                                         // the cursor's place in the prompt line
        // which part of a long line to show: keep its end in view, but slide back if the cursor is before that
        int shown = Math.max(0, Math.min(prompt.length() - (cols - 1), at - 4));
        row(g, prompt.substring(shown), gx, inputY, INPUT);
        if (System.currentTimeMillis() / 500 % 2 == 0) {
            int cx = gx + (at - shown) * CELL_W;
            // a block at the end of the line; a thin bar inside it, so the character there stays readable
            g.fill(cx, inputY, cx + (cursor < input.length() ? 1 : CELL_W - 1), inputY + CELL_H - 1, INPUT);
        }
    }

    // ---- debugger panes -----------------------------------------------------

    private static final int SIDE_COLS = 22, MIN_PANE_COLS = 88, MIN_PANE_ROWS = 18;

    /** The faces carrying a signal, as "back 15 top 3", or "-" if none are. */
    private static String ports(int[] levels) {
        StringBuilder out = new StringBuilder();
        for (int f = 0; f < levels.length; f++) {
            if (levels[f] > 0) out.append(out.length() > 0 ? " " : "").append(RedstonePort.FACES.get(f)).append(' ').append(levels[f]);
        }
        return out.length() == 0 ? "-" : out.toString();
    }

    /** Panes need room; on a small window the debugger is a plain terminal, which still does everything. */
    private boolean panes() {
        return debugger && view != null && !panesHidden && cols() >= MIN_PANE_COLS && rows() >= MIN_PANE_ROWS;
    }

    private int codeRows() { return Math.max(8, Math.min(20, rows() * 45 / 100)); }
    private int memoryRows() { return Math.max(6, Math.min(8, rows() / 4)); }

    /**
     * Draws code and registers side by side, then memory and redstone, and returns the
     * grid row where the console starts.
     */
    private int drawPanes(GuiGraphicsExtractor g, int gx, int gy, int cols, int rows) {
        int codeRows = codeRows(), memRows = memoryRows();
        int sideX = gx + (cols - SIDE_COLS) * CELL_W;
        int codeCols = cols - SIDE_COLS - 2;

        // code: names get a line of their own, and the listing is positioned to keep pc in sight
        List<String> text = new ArrayList<>();
        List<Integer> addresses = new ArrayList<>();
        int pcRow = 0;
        for (DebugView.Line line : view.code()) {
            if (!line.label().isEmpty()) {
                text.add(line.label() + ":");
                addresses.add(-1);
            }
            if (line.address() == view.pc()) pcRow = text.size();
            text.add(String.format("  %04x: %-14s %s", line.address(), line.bytes(), line.text()));
            addresses.add(line.address());
        }
        int first = 0;       // the server decides where the listing starts, so it can be scrolled without limit
        row(g, "code", gx, gy, DIM);
        codeAddresses.clear();
        for (int r = 0; r < codeRows && first + r < text.size(); r++) {
            int y = gy + (1 + r) * CELL_H, address = addresses.get(first + r);
            codeAddresses.add(address);
            String s = text.get(first + r);
            if (s.length() > codeCols) s = s.substring(0, codeCols);
            if (address == -1) {
                row(g, s, gx, y, NAME);
                continue;
            }
            boolean here = address == view.pc();
            if (here) g.fill(gx - 2, y, gx + codeCols * CELL_W, y + CELL_H, CURRENT_LINE);
            row(g, s, gx, y, here ? INPUT : TEXT);
            boolean breakpoint = view.code().stream().anyMatch(l -> l.address() == address && l.breakpoint());
            if (breakpoint) row(g, "o", gx, y, ALERT);
            if (here) row(g, ">", gx + (breakpoint ? CELL_W : 0), y, INPUT);
        }

        // registers, two to a row; ones that changed since the last view stand out
        row(g, "registers", sideX, gy, DIM);
        int n = view.registers().length, digits = view.registerDigits();
        for (int i = 0; i < n; i++) {
            boolean changed = previous != null && previous.registers().length == n && previous.registers()[i] != view.registers()[i];
            String s = String.format("%-3s %0" + digits + "x", view.registerNames().get(i), view.registers()[i]);
            row(g, s, sideX + (i % 2) * 11 * CELL_W, gy + (1 + i / 2) * CELL_H, changed ? CHANGED : TEXT);
        }
        row(g, "flags " + view.flags(), sideX, gy + (1 + (n + 1) / 2) * CELL_H, TEXT);

        // memory, with the bytes the stack pointer points at marked
        int memTop = 2 + codeRows;       // a blank row separates the code from the memory heading
        int base = view.memoryBase(), stack = view.registers().length > 1 ? view.registers()[1] : -1;
        boolean comparable = previous != null && previous.memoryBase() == base && previous.memory().length == view.memory().length;
        row(g, String.format("memory at %04x   (mem <addr> to move, mem to follow sp)", base), gx, gy + memTop * CELL_H, DIM);
        for (int r = 0; r < memRows && (r + 1) * 16 <= view.memory().length; r++) {
            int y = gy + (memTop + 1 + r) * CELL_H;
            row(g, String.format("%04x:", (base + r * 16) & 0xFFFF), gx, y, DIM);
            StringBuilder ascii = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                int index = r * 16 + i, address = base + index, value = view.memory()[index] & 0xFF;
                int color = comparable && previous.memory()[index] != view.memory()[index] ? CHANGED
                        : address == stack || address == stack + 1 ? NAME : TEXT;
                // pairs of bytes, with a wider gap in the middle
                int col = 6 + i * 2 + i / 2 + (i >= 8 ? 1 : 0);
                row(g, String.format("%02x", value), gx + col * CELL_W, y, color);
                ascii.append(value >= 0x20 && value < 0x7F ? (char) value : '.');
            }
            row(g, ascii.toString(), gx + 48 * CELL_W, y, DIM);
        }

        // redstone: one line each for signals going out and coming in, naming only the faces in use
        int sideRow = 2 + (n + 1) / 2;
        boolean outChanged = previous != null && !java.util.Arrays.equals(previous.redstoneOut(), view.redstoneOut());
        row(g, clip("rs out " + ports(view.redstoneOut()), SIDE_COLS), sideX, gy + sideRow * CELL_H,
                outChanged ? CHANGED : java.util.Arrays.stream(view.redstoneOut()).anyMatch(v -> v > 0) ? INPUT : TEXT);
        row(g, clip("rs in  " + ports(view.redstoneIn()), SIDE_COLS), sideX, gy + (sideRow + 1) * CELL_H, TEXT);

        // the stack, top first, down to where the console starts
        int stackTop = sideRow + 3, stackRows = memTop + 1 + memRows - stackTop - 1;
        row(g, "stack", sideX, gy + stackTop * CELL_H, DIM);
        for (int i = 0; i < stackRows && i < view.stack().size(); i++) {
            DebugView.StackEntry e = view.stack().get(i);
            boolean changed = previous != null && previous.stack().stream()
                    .anyMatch(old -> old.address() == e.address() && old.value() != e.value());
            String s = String.format("%s%04x  %04x %s", e.address() == (view.stackPointer() & ~1) ? ">" : " ", e.address(), e.value(), e.name());
            row(g, clip(s, SIDE_COLS), sideX, gy + (stackTop + 1 + i) * CELL_H, changed ? CHANGED : e.name().isEmpty() ? TEXT : NAME);
        }

        int consoleTop = memTop + 1 + memRows;
        g.fill(gx - 2, gy + consoleTop * CELL_H + 1, gx + cols * CELL_W + 2, gy + consoleTop * CELL_H + 2, BORDER);
        return consoleTop + 1;
    }

    // ---- input --------------------------------------------------------------

    @Override public boolean charTyped(CharacterEvent event) {
        int c = event.codepoint();
        if (c >= 0x20 && c < 0x7F) insert((char) c);
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        int page = Math.max(1, rows() - 2);
        switch (event.key()) {
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                String line = input.toString();
                input.setLength(0);
                cursor = 0;
                if (debugger && line.isEmpty()) line = lastCommand;      // Enter alone repeats, handy for stepping
                if (debugger) lastCommand = line;
                remember(history, line);
                if (debugger) rememberAnswer(line);
                historyIndex = history.size();
                scroll = 0;
                ClientPlayNetworking.send(new Net.Input(pos, debugger, line));
            }
            case InputConstants.KEY_BACKSPACE -> { if (cursor > 0) input.deleteCharAt(--cursor); }
            case InputConstants.KEY_DELETE -> { if (cursor < input.length()) input.deleteCharAt(cursor); }
            case InputConstants.KEY_LEFT -> cursor = Math.max(0, cursor - 1);
            case InputConstants.KEY_RIGHT -> cursor = Math.min(input.length(), cursor + 1);
            case InputConstants.KEY_HOME -> cursor = 0;
            case InputConstants.KEY_END -> cursor = input.length();
            case InputConstants.KEY_UP -> recall(historyIndex - 1);
            case InputConstants.KEY_DOWN -> recall(historyIndex + 1);
            case InputConstants.KEY_F4 -> command("back");
            case InputConstants.KEY_F5 -> command("c");
            case InputConstants.KEY_F6 -> { if (debugger) panesHidden = !panesHidden; }
            case InputConstants.KEY_F7 -> command("s");
            case InputConstants.KEY_F8 -> command("n");
            case InputConstants.KEY_F9 -> command("f");
            case InputConstants.KEY_PAGEUP -> scrollBy(page);
            case InputConstants.KEY_PAGEDOWN -> scrollBy(-page);
            default -> {
                if (event.isPaste()) {
                    for (char c : minecraft.keyboardHandler.getClipboard().toCharArray()) {
                        if (c >= 0x20 && c < 0x7F) insert(c);
                    }
                    return true;
                }
                return super.keyPressed(event);     // Esc
            }
        }
        return true;
    }

    // ---- the row of buttons along the bottom of the debugger ---------------------------

    /** Label, then what pressing it does: a debugger command, or one of the two special actions. */
    private static final String PANES = "", REBOOT = "!reboot";
    private static final String[][] DEBUGGER_BUTTONS = {
            {"Step", "s"}, {"Over", "n"}, {"Out", "f"}, {"Back", "back"}, {"Run", "c"}, {"Reset", "r"}, {"Hint", "hint"}, {"Panes", PANES}};
    /** The lock's own terminal has one: restart the computer, whatever it is in the middle of. */
    private static final String[][] TERMINAL_BUTTONS = {{"Reboot", REBOOT}};
    private static final int SINGLE_BUTTON_WIDTH = 12;
    private int mouseX = -1, mouseY = -1;        // in the window's own units, for highlighting what is under the pointer

    private int buttonRows() {
        return 2;        // the buttons, and a blank row above them
    }

    private static final int BUTTON_GAP = 2;

    /** Buttons are all the same width and together span the window. */
    private int buttonWidth() {
        if (buttons.length == 1) return SINGLE_BUTTON_WIDTH;
        return (cols() - (buttons.length - 1) * BUTTON_GAP) / buttons.length;
    }

    /** Column where a button starts. Columns left over after dividing evenly are shared out as extra gap. */
    private int buttonColumn(int index) {
        if (buttons.length == 1) return 0;
        int spare = cols() - buttons.length * buttonWidth() - (buttons.length - 1) * BUTTON_GAP;
        return index * (buttonWidth() + BUTTON_GAP) + spare * index / (buttons.length - 1);
    }

    /** The button at a point in grid pixels (relative to the grid's top-left), or -1. */
    private int buttonAt(int x, int y) {
        if (Math.floorDiv(y, CELL_H) != rows() - 1 || x < 0) return -1;
        int col = x / CELL_W;
        for (int i = 0; i < buttons.length; i++) {
            if (col >= buttonColumn(i) && col < buttonColumn(i) + buttonWidth()) return i;
        }
        return -1;
    }

    private void drawButtons(GuiGraphicsExtractor g, int gx, int y) {
        int over = buttonAt(mouseX, mouseY), width = buttonWidth();
        for (int i = 0; i < buttons.length; i++) {
            int x = gx + buttonColumn(i) * CELL_W, w = width * CELL_W;
            String label = clip(buttons[i][0], width);
            g.fill(x, y - 1, x + w, y + CELL_H, i == over ? BORDER : CURRENT_LINE);
            g.outline(x, y - 1, w, CELL_H + 1, BORDER);
            row(g, label, x + (width - label.length()) * CELL_W / 2, y, i == over ? INPUT : TEXT);     // centred
        }
    }

    private void pressButton(int index) {
        String action = buttons[index][1];
        if (action.equals(PANES)) panesHidden = !panesHidden;
        else if (action.equals(REBOOT)) ClientPlayNetworking.send(new Net.Reboot(pos));
        else command(action);
    }

    @Override public void mouseMoved(double x, double y) {
        float scale = scale();
        mouseX = (int) (x / scale) - left() - PAD;
        mouseY = (int) (y / scale) - top() - TITLE_H - PAD;
    }

    /** Sends a debugger command as if it had been typed. */
    private void command(String line) {
        if (!debugger) return;
        lastCommand = line;
        scroll = 0;
        ClientPlayNetworking.send(new Net.Input(pos, true, line));
    }

    /** Clicking a button presses it; clicking a line of code sets or clears a breakpoint on it. */
    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.isLeftMouse()) {
            float scale = scale();
            int button = buttonAt((int) (event.x() / scale) - left() - PAD, (int) (event.y() / scale) - top() - TITLE_H - PAD);
            if (button >= 0) {
                pressButton(button);
                return true;
            }
        }
        if (panes() && event.isLeftMouse()) {
            float scale = scale();
            int x = (int) (event.x() / scale) - left() - PAD, y = (int) (event.y() / scale) - top() - TITLE_H - PAD;
            int r = Math.floorDiv(y, CELL_H) - 1;
            if (x >= 0 && x < (cols() - SIDE_COLS - 2) * CELL_W && r >= 0 && r < codeAddresses.size() && codeAddresses.get(r) >= 0) {
                ClientPlayNetworking.send(new Net.Input(pos, true, "t " + Integer.toHexString(codeAddresses.get(r))));
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private static void remember(List<String> history, String line) {
        if (line.isEmpty()) return;
        history.remove(line);               // a repeated line moves to the end, once
        history.add(line);
        if (history.size() > HISTORY_LIMIT) history.remove(0);
    }

    /** Keeps the text of a debugger "in" or "inhex" command as something the real terminal can recall. */
    private static void rememberAnswer(String command) {
        if (command.startsWith("in ")) {
            remember(TERMINAL_HISTORY, command.substring(3));
        } else if (command.startsWith("inhex ")) {
            String hex = command.substring(6).replaceAll("\\s+", "");
            if (hex.length() % 2 != 0 || !hex.matches("[0-9a-fA-F]*")) return;
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < hex.length(); i += 2) text.append("\\x").append(hex, i, i + 2);
            remember(TERMINAL_HISTORY, text.toString());
        }
    }

    /** What is on the input line. */
    public String typed() {
        return input.toString();
    }

    /** Puts a character in at the cursor. */
    private void insert(char c) {
        if (input.length() < Net.MAX_LINE) input.insert(cursor++, c);
    }

    private void recall(int index) {
        if (index < 0 || index > history.size()) return;
        historyIndex = index;
        input.setLength(0);
        if (index < history.size()) input.append(history.get(index));
        cursor = input.length();
    }

    /** Rows of console output on screen: everything under the panes, less the input line. */
    private int consoleRows() {
        int taken = panes() ? 1 + codeRows() + 1 + 1 + memoryRows() + 1 : 0;
        return rows() - taken - 1 - buttonRows();
    }

    private void scrollBy(int lines) {
        scroll = Math.max(0, Math.min(scroll + lines, Math.max(0, lines().size() - consoleRows())));
    }

    /** The wheel scrolls whichever pane the mouse is over: code, memory, or the console. */
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        int notches = (int) Math.signum(dy) * 3;
        if (panes()) {
            float scale = scale();
            int gridX = (int) (x / scale) - left() - PAD, gridY = (int) (y / scale) - top() - TITLE_H - PAD;
            int row = Math.floorDiv(gridY, CELL_H), memTop = 2 + codeRows();
            boolean leftSide = gridX >= 0 && gridX < (cols() - SIDE_COLS - 2) * CELL_W;
            if (leftSide && row >= 0 && row < memTop) {
                ClientPlayNetworking.send(new Net.Input(pos, true, "@scroll " + -notches));
                return true;
            }
            if (!leftSide && row >= 4 + (view.registers().length + 1) / 2) {       // the stack, under the registers
                ClientPlayNetworking.send(new Net.Input(pos, true, "@stackscroll " + -notches));
                return true;
            }
            if (leftSide && row >= memTop && row <= memTop + memoryRows()) {
                // moving the memory window is the server's job; "@" asks it to do so without echoing anything
                int base = (view.memoryBase() - notches * 16) & 0xFFFF;
                ClientPlayNetworking.send(new Net.Input(pos, true, "@mem " + Integer.toHexString(base)));
                return true;
            }
        }
        scrollBy(notches);
        return true;
    }

    @Override public void onClose() {
        ClientPlayNetworking.send(new Net.Close(pos, debugger));
        super.onClose();
    }

}
