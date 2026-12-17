package minecorruption.mod.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A translucent black window over the world whose contents are characters on a fixed
 * grid, so that columns line up. Shared by the terminal, the debugger and the editor.
 */
abstract class GridScreen extends Screen {
    protected static final int CELL_W = 6, CELL_H = 10, PAD = 6, TITLE_H = 12;
    protected static final int MARGIN_TOP = 14, MARGIN_BOTTOM = 46;    // the bottom margin holds the buttons and keeps the window clear of the hotbar
    protected static final int WANTED_COLS = 90, SIDE_MARGIN = 16, MAX_COLS = 132;
    protected static final int BACKGROUND = 0xD8000000, TITLE_BAR = 0xE0102010, BORDER = 0xFF2E8B3A;
    protected static final int TEXT = 0xFF9EF7A6, DIM = 0xFF4F9E58, INPUT = 0xFFFFFFFF;
    protected static final int CHANGED = 0xFFFFE066, ALERT = 0xFFFF5C5C, NAME = 0xFF7FD6FF, CURRENT_LINE = 0xFF14401C;
    protected static final int BUTTON = 0xF00A2A10;        // nearly solid: buttons sit over the world, not the window

    protected GridScreen(Component title) {
        super(title);
    }

    // ---- layout -------------------------------------------------------------

    /**
     * How much to shrink the window's contents so that at least WANTED_COLS columns fit.
     * Only whole-pixel sizes are used (k/guiScale), so the font stays sharp, and it never
     * goes below half the normal GUI size, so it stays readable.
     */
    protected float scale() {
        int gui = Math.max(1, minecraft.getWindow().getGuiScale());
        int smallest = (gui + 1) / 2, chosen = smallest;
        for (int k = gui; k > smallest; k--) {
            if (colsAt((float) k / gui) >= WANTED_COLS) {
                chosen = k;
                break;
            }
        }
        return (float) chosen / gui;
    }

    private int colsAt(float scale) { return (int) ((width - SIDE_MARGIN) / scale - 2 * PAD) / CELL_W; }

    // everything below is in the window's own (shrunk) units: screen units divided by scale()
    protected int cols() { return Math.max(20, Math.min(MAX_COLS, colsAt(scale()))); }
    protected int rows() {
        return Math.max(4, ((int) ((height - MARGIN_TOP - MARGIN_BOTTOM) / scale()) - 2 * PAD - TITLE_H) / CELL_H);
    }
    protected int left() { return ((int) (width / scale()) - (cols() * CELL_W + 2 * PAD)) / 2; }
    protected int top() { return (int) (MARGIN_TOP / scale()); }

    // ---- drawing ------------------------------------------------------------

    /** The world stays visible behind the window: no blur, no dimming. */
    @Override public void extractBackground(GuiGraphicsExtractor g) {}

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        float scale = scale();
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        draw(g);
        g.pose().popMatrix();
    }

    /** Draws the window, in its own units. */
    protected abstract void draw(GuiGraphicsExtractor g);

    /** The window's background, border and title bar, with a hint at the right of the bar. */
    protected void frame(GuiGraphicsExtractor g, String hint) {
        int x0 = left(), y0 = top();
        int x1 = x0 + cols() * CELL_W + 2 * PAD, y1 = y0 + rows() * CELL_H + 2 * PAD + TITLE_H;
        g.fill(x0, y0, x1, y1, BACKGROUND);
        g.fill(x0, y0, x1, y0 + TITLE_H, TITLE_BAR);
        g.outline(x0, y0, x1 - x0, y1 - y0, BORDER);
        g.text(font, title, x0 + PAD, y0 + 2, DIM, false);
        g.text(font, hint, x1 - PAD - font.width(hint), y0 + 2, DIM, false);
    }

    /** Draws text one character per cell, starting at (x, y). */
    protected void row(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') continue;
            String ch = String.valueOf(c);
            // Centre narrow glyphs in their cell. A few (like @) are a pixel wider than the cell:
            // let those hang over the left edge, where there is usually a space, so they
            // don't touch the character that follows.
            int spare = CELL_W - font.width(ch);
            g.text(font, ch, x + i * CELL_W + (spare >= 0 ? spare / 2 : spare), y + 1, color, false);
        }
    }

    protected static String clip(String s, int width) {
        return s.length() > width ? s.substring(0, width) : s;
    }

    // ---- the row of buttons under the window ---------------------------------

    private static final int BUTTON_GAP = 2, FEW_BUTTONS = 2, FEW_BUTTON_WIDTH = 12, BUTTON_DROP = 3;
    private int mouseX = -1, mouseY = -1;        // in the window's own units, for highlighting what is under the pointer

    /** The labels of the buttons under the window, left to right. None by default. */
    protected String[] buttonLabels() { return new String[0]; }

    protected void pressButton(int index) {}

    /** Whether a button should stay lit when the pointer is elsewhere (the page being shown, say). */
    protected boolean buttonLit(int index) { return false; }

    /** Buttons are all the same width and together span the window; just one or two sit at the left instead. */
    private int buttonWidth() {
        int n = buttonLabels().length;
        return n <= FEW_BUTTONS ? FEW_BUTTON_WIDTH : (cols() - (n - 1) * BUTTON_GAP) / n;
    }

    /** Column where a button starts. Columns left over after dividing evenly are shared out as extra gap. */
    private int buttonColumn(int index) {
        int n = buttonLabels().length;
        if (n <= FEW_BUTTONS) return index * (FEW_BUTTON_WIDTH + BUTTON_GAP);
        int spare = cols() - n * buttonWidth() - (n - 1) * BUTTON_GAP;
        return index * (buttonWidth() + BUTTON_GAP) + spare * index / (n - 1);
    }

    /** Top of the button row, in the window's own units: just under the frame. */
    private int buttonTop() {
        return top() + TITLE_H + 2 * PAD + rows() * CELL_H + BUTTON_DROP;
    }

    /** The button at a point in the window's own units, or -1. */
    private int buttonAt(int x, int y) {
        x -= left() + PAD;
        if (y < buttonTop() - 1 || y >= buttonTop() + CELL_H || x < 0) return -1;
        int col = x / CELL_W, n = buttonLabels().length;
        for (int i = 0; i < n; i++) {
            if (col >= buttonColumn(i) && col < buttonColumn(i) + buttonWidth()) return i;
        }
        return -1;
    }

    protected void drawButtons(GuiGraphicsExtractor g) {
        String[] labels = buttonLabels();
        int over = buttonAt(mouseX, mouseY), width = buttonWidth(), y = buttonTop();
        for (int i = 0; i < labels.length; i++) {
            int x = left() + PAD + buttonColumn(i) * CELL_W, w = width * CELL_W;
            String label = clip(labels[i], width);
            boolean lit = i == over || buttonLit(i);
            g.fill(x, y - 1, x + w, y + CELL_H, lit ? BORDER : BUTTON);
            g.outline(x, y - 1, w, CELL_H + 1, BORDER);
            row(g, label, x + (width - label.length()) * CELL_W / 2, y, lit ? INPUT : TEXT);     // centred
        }
    }

    /** Presses the button under a left click, if there is one. */
    protected boolean clickButton(MouseButtonEvent event) {
        if (!event.isLeftMouse()) return false;
        float scale = scale();
        int button = buttonAt((int) (event.x() / scale), (int) (event.y() / scale));
        if (button >= 0) pressButton(button);
        return button >= 0;
    }

    /** Screen position (in GUI units) of the middle of a button, for tests that click on it. */
    public int[] buttonPosition(String label) {
        float scale = scale();
        String[] labels = buttonLabels();
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(label)) {
                return new int[] {(int) ((left() + PAD + (buttonColumn(i) + buttonWidth() / 2) * CELL_W) * scale),
                        (int) ((buttonTop() + CELL_H / 2) * scale)};
            }
        }
        throw new IllegalArgumentException("no button " + label);
    }

    @Override public void mouseMoved(double x, double y) {
        float scale = scale();
        mouseX = (int) (x / scale);
        mouseY = (int) (y / scale);
    }

    // ---- input --------------------------------------------------------------

    /**
     * Typed characters only arrive while the game has text input switched on, which it
     * normally does for a focused text box. These screens have none, so they ask for themselves.
     */
    @Override protected void init() {
        minecraft.onTextInputFocusChange(this, true);
    }

    @Override public void removed() {
        minecraft.onTextInputFocusChange(this, false);
        super.removed();
    }

    @Override public boolean isPauseScreen() {
        return false;
    }
}
