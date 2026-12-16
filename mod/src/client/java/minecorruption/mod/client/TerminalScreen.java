package minecorruption.mod.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import minecorruption.mod.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * A translucent black terminal over the world. It knows nothing about machines:
 * the server sends text, and each line typed here is sent back.
 * Characters are drawn on a fixed grid so hex dumps and disassembly line up.
 */
public final class TerminalScreen extends Screen {
    private static final int CELL_W = 6, CELL_H = 10, PAD = 6, TITLE_H = 12;
    private static final int MARGIN_TOP = 14, MARGIN_BOTTOM = 46;    // the bottom margin keeps clear of the hotbar and hearts
    private static final int WANTED_COLS = 100, MAX_COLS = 132, MAX_BUFFER = 64_000;
    private static final int BACKGROUND = 0xD8000000, TITLE_BAR = 0xE0102010, BORDER = 0xFF2E8B3A;
    private static final int TEXT = 0xFF9EF7A6, DIM = 0xFF4F9E58, INPUT = 0xFFFFFFFF;

    private final BlockPos pos;
    private final boolean debugger;
    private final StringBuilder buffer = new StringBuilder();
    private final StringBuilder input = new StringBuilder();
    private final List<String> history = new ArrayList<>();
    private int historyIndex;
    private int scroll;                      // lines scrolled back from the bottom
    private List<String> wrapped = List.of();
    private int wrappedCols = -1;

    public TerminalScreen(BlockPos pos, boolean debugger, String title, String text) {
        super(Component.literal(title));
        this.pos = pos;
        this.debugger = debugger;
        buffer.append(text);
    }

    boolean isFor(BlockPos pos, boolean debugger) {
        return this.pos.equals(pos) && this.debugger == debugger;
    }

    void append(String text) {
        buffer.append(text);
        if (buffer.length() > MAX_BUFFER) buffer.delete(0, buffer.length() - MAX_BUFFER);
        wrappedCols = -1;
        scroll = 0;
    }

    // ---- layout -------------------------------------------------------------

    /**
     * How much to shrink the terminal's contents so that at least WANTED_COLS columns fit.
     * Only whole-pixel sizes are used (k/guiScale), so the font stays sharp, and it never
     * goes below half the normal GUI size, so it stays readable.
     */
    private float scale() {
        int gui = Math.max(1, minecraft.getWindow().getGuiScale());
        int smallest = (gui + 1) / 2;
        for (int k = gui; k > smallest; k--) {
            if (colsAt((float) k / gui) >= WANTED_COLS) return (float) k / gui;
        }
        return (float) smallest / gui;
    }

    private int colsAt(float scale) { return (int) ((width - 40) / scale - 2 * PAD) / CELL_W; }

    // everything below is in the terminal's own (shrunk) units: screen units divided by scale()
    private int cols() { return Math.max(20, Math.min(MAX_COLS, colsAt(scale()))); }
    private int rows() {
        return Math.max(4, ((int) ((height - MARGIN_TOP - MARGIN_BOTTOM) / scale()) - 2 * PAD - TITLE_H) / CELL_H);
    }
    private int left() { return ((int) (width / scale()) - (cols() * CELL_W + 2 * PAD)) / 2; }
    private int top() { return (int) (MARGIN_TOP / scale()); }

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

    /** The world stays visible behind the terminal: no blur, no dimming. */
    @Override public void extractBackground(GuiGraphicsExtractor g) {}

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        float scale = scale();
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        draw(g);
        g.pose().popMatrix();
    }

    private void draw(GuiGraphicsExtractor g) {
        int cols = cols(), rows = rows(), x0 = left(), y0 = top();
        int x1 = x0 + cols * CELL_W + 2 * PAD, y1 = y0 + rows * CELL_H + 2 * PAD + TITLE_H;

        g.fill(x0, y0, x1, y1, BACKGROUND);
        g.fill(x0, y0, x1, y0 + TITLE_H, TITLE_BAR);
        g.outline(x0, y0, x1 - x0, y1 - y0, BORDER);
        g.text(font, title, x0 + PAD, y0 + 2, DIM, false);
        String hint = scroll > 0 ? "[scrolled: PgDn]" : "[Esc to close]";
        g.text(font, hint, x1 - PAD - font.width(hint), y0 + 2, DIM, false);

        // the last row is the input line; the rows above it show the end of the output
        List<String> lines = lines();
        int textRows = rows - 1;
        int end = Math.max(0, lines.size() - scroll);
        int start = Math.max(0, end - textRows);
        int y = y0 + TITLE_H + PAD;
        for (int i = start; i < end; i++, y += CELL_H) row(g, lines.get(i), x0 + PAD, y, TEXT);

        int inputY = y0 + TITLE_H + PAD + textRows * CELL_H;
        String prompt = "> " + input;
        int shown = Math.max(0, prompt.length() - (cols - 1));       // keep the cursor in view
        row(g, prompt.substring(shown), x0 + PAD, inputY, INPUT);
        if (System.currentTimeMillis() / 500 % 2 == 0) {
            int cx = x0 + PAD + (prompt.length() - shown) * CELL_W;
            g.fill(cx, inputY, cx + CELL_W - 1, inputY + CELL_H - 1, INPUT);
        }
    }

    private void row(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') continue;
            String ch = String.valueOf(c);
            g.text(font, ch, x + i * CELL_W + (CELL_W - font.width(ch)) / 2, y + 1, color, false);
        }
    }

    // ---- input --------------------------------------------------------------

    /**
     * Typed characters only arrive while the game has text input switched on, which it
     * normally does for a focused text box. This screen has none, so it asks for itself.
     */
    @Override protected void init() {
        minecraft.onTextInputFocusChange(this, true);
    }

    @Override public void removed() {
        minecraft.onTextInputFocusChange(this, false);
        super.removed();
    }

    @Override public boolean charTyped(CharacterEvent event) {
        int c = event.codepoint();
        if (c >= 0x20 && c < 0x7F && input.length() < Net.MAX_LINE) input.append((char) c);
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        int page = Math.max(1, rows() - 2);
        switch (event.key()) {
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                String line = input.toString();
                input.setLength(0);
                if (!line.isEmpty() && (history.isEmpty() || !history.get(history.size() - 1).equals(line))) history.add(line);
                historyIndex = history.size();
                scroll = 0;
                ClientPlayNetworking.send(new Net.Input(pos, debugger, line));
            }
            case InputConstants.KEY_BACKSPACE -> { if (input.length() > 0) input.setLength(input.length() - 1); }
            case InputConstants.KEY_UP -> recall(historyIndex - 1);
            case InputConstants.KEY_DOWN -> recall(historyIndex + 1);
            case InputConstants.KEY_PAGEUP -> scrollBy(page);
            case InputConstants.KEY_PAGEDOWN -> scrollBy(-page);
            default -> {
                if (event.isPaste()) {
                    for (char c : minecraft.keyboardHandler.getClipboard().toCharArray()) {
                        if (c >= 0x20 && c < 0x7F && input.length() < Net.MAX_LINE) input.append(c);
                    }
                    return true;
                }
                return super.keyPressed(event);     // Esc
            }
        }
        return true;
    }

    private void recall(int index) {
        if (index < 0 || index > history.size()) return;
        historyIndex = index;
        input.setLength(0);
        if (index < history.size()) input.append(history.get(index));
    }

    private void scrollBy(int lines) {
        scroll = Math.max(0, Math.min(scroll + lines, Math.max(0, lines().size() - (rows() - 1))));
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scrollBy((int) Math.signum(dy) * 3);
        return true;
    }

    @Override public void onClose() {
        ClientPlayNetworking.send(new Net.Close(pos, debugger));
        super.onClose();
    }

    @Override public boolean isPauseScreen() {
        return false;
    }
}
