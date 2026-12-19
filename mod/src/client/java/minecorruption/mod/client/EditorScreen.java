package minecorruption.mod.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import minecorruption.mod.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * The program editor: three pages (the assembly source, the level's hints, and the
 * security module's password) and one key, or button, to assemble and install. The server does
 * the assembling and answers with a result, which is shown on the bottom line.
 */
public final class EditorScreen extends GridScreen {
    private static final String[] PAGES = {"Source", "Hints", "Password"};
    private static final int GUTTER = 5, TAB_STOP = 8;

    /** One page of text with its own cursor and scroll position. */
    private static final class Doc {
        final List<StringBuilder> lines = new ArrayList<>();
        final boolean singleLine;
        int row, col, top, shift;       // cursor; first visible line; first visible column

        Doc(String text, boolean singleLine) {
            this.singleLine = singleLine;
            set(text);
        }

        void set(String text) {
            lines.clear();
            for (String line : text.replace("\r", "").replace("\t", "        ").split("\n", -1)) lines.add(new StringBuilder(line));
            if (lines.size() > 1 && lines.get(lines.size() - 1).length() == 0) lines.remove(lines.size() - 1);
            row = col = top = shift = 0;
        }

        String text() {
            StringBuilder out = new StringBuilder();
            for (StringBuilder line : lines) out.append(line).append(singleLine ? "" : "\n");
            return out.toString();
        }

        StringBuilder line() {
            return lines.get(row);
        }

        void clamp() {
            row = Math.max(0, Math.min(row, lines.size() - 1));
            col = Math.max(0, Math.min(col, line().length()));
        }
    }

    private final BlockPos pos;
    private final Doc[] docs;
    private int page;
    private boolean modified, closeArmed, installing;
    private String status = "Install (F5) assembles the program and puts it on the computer.";
    private boolean statusIsError;

    public EditorScreen(BlockPos pos, String title, String source, String hints, String secret) {
        super(Component.literal("editor: " + title));
        this.pos = pos;
        docs = new Doc[] {new Doc(source, false), new Doc(hints, false), new Doc(secret, true)};
    }

    boolean isFor(BlockPos pos) {
        return this.pos.equals(pos);
    }

    /** The server's answer to F5. A failed assembly puts the cursor on the line at fault. */
    void result(boolean ok, int line, String message) {
        status = message;
        statusIsError = !ok;
        if (ok) {
            if (installing) modified = false;       // "To disk", "Drive" and "Debug" also answer here, and install nothing
        } else if (line > 0) {
            page = 0;
            docs[0].row = line - 1;
            docs[0].col = 0;
            docs[0].clamp();
        }
        installing = false;
    }

    // for tests
    public void setText(int page, String text) { docs[page].set(text); modified = true; }
    public String text(int page) { return docs[page].text(); }
    public String status() { return status; }
    public boolean statusIsError() { return statusIsError; }
    public int cursorLine() { return docs[page].row + 1; }
    public int page() { return page; }

    // ---- drawing ------------------------------------------------------------

    private int textRows() { return rows() - 2; }               // a row of tabs above, a status row below
    private int textCols() { return cols() - GUTTER; }

    @Override protected void draw(GuiGraphicsExtractor g) {
        frame(g, "[F5 install  F6 page  Esc close]");
        int gx = left() + PAD, gy = top() + TITLE_H + PAD, cols = cols();
        Doc doc = docs[page];
        scrollToCursor(doc);

        // tabs, with the cursor position at the right
        int x = gx;
        for (int i = 0; i < PAGES.length; i++) {
            String tab = i == page ? "[" + PAGES[i] + "]" : " " + PAGES[i] + " ";
            row(g, tab, x, gy, i == page ? INPUT : DIM);
            x += (tab.length() + 1) * CELL_W;
        }
        String where = (modified ? "modified   " : "") + "line " + (doc.row + 1) + ", column " + (doc.col + 1);
        row(g, where, gx + (cols - where.length()) * CELL_W, gy, modified ? CHANGED : DIM);

        // the text, with line numbers
        int rows = textRows(), width = textCols();
        for (int r = 0; r < rows && doc.top + r < doc.lines.size(); r++) {
            int index = doc.top + r, y = gy + (1 + r) * CELL_H;
            if (index == doc.row) g.fill(gx - 2, y, gx + cols * CELL_W, y + CELL_H, CURRENT_LINE);
            if (!doc.singleLine) row(g, String.format("%4d", index + 1), gx, y, DIM);
            StringBuilder line = doc.lines.get(index);
            if (line.length() > doc.shift) {
                String shown = line.substring(doc.shift, Math.min(line.length(), doc.shift + width));
                int comment = commentStart(line) - doc.shift;
                if (page != 0 || comment >= shown.length()) {
                    row(g, shown, gx + GUTTER * CELL_W, y, TEXT);
                } else {                                         // comments are dimmed
                    int split = Math.max(0, comment);
                    row(g, shown.substring(0, split), gx + GUTTER * CELL_W, y, TEXT);
                    row(g, shown.substring(split), gx + (GUTTER + split) * CELL_W, y, DIM);
                }
            }
        }
        if (System.currentTimeMillis() / 500 % 2 == 0) {
            int cx = gx + (GUTTER + doc.col - doc.shift) * CELL_W, cy = gy + (1 + doc.row - doc.top) * CELL_H;
            g.fill(cx, cy, cx + 1, cy + CELL_H - 1, INPUT);
        }

        String hint = page == 1 ? "Hints for the debugger's hint command. Separate them with a line of ---"
                : page == 2 ? "What the security module checks against (HSM registers). Leave empty if unused." : "";
        String bottom = closeArmed ? "Changes not installed. Close again to discard them, or Install (F5) to keep them." : !hint.isEmpty() && !statusIsError ? hint : status;
        row(g, clip(bottom, cols), gx, gy + (rows() - 1) * CELL_H, statusIsError || closeArmed ? ALERT : DIM);
        drawButtons(g);
    }

    // ---- the row of buttons under the window ---------------------------------

    private static final String[] BUTTONS = {"Install", "To disk", "Source", "Hints", "Password", "Drive", "Debug", "Close"};
    private static final int FIRST_PAGE_BUTTON = 2, PAGES_END = 5, LOCK_BUTTON = 5, DEBUG_BUTTON = 6;
    @Override protected String[] buttonLabels() { return BUTTONS; }

    /** The page being shown stays lit. */
    @Override protected boolean buttonLit(int index) { return index < PAGES_END && index - FIRST_PAGE_BUTTON == page; }

    @Override protected void pressButton(int index) {
        if (index == 0) {
            install();
        } else if (index == 1) {                     // the program, as a disk for a loader to run
            closeArmed = false;
            status = "Assembling...";
            statusIsError = false;
            ClientPlayNetworking.send(new Net.WriteDisk(pos, docs[0].text()));
        } else if (index == LOCK_BUTTON) {            // locks or unlocks the drive; the answer says which
            ClientPlayNetworking.send(new Net.DriveLock(pos));
        } else if (index == DEBUG_BUTTON) {           // what a debugger starts from: a new run, or this one as it stands
            ClientPlayNetworking.send(new Net.DebugMode(pos));
        } else if (index == BUTTONS.length - 1) {
            close();
        } else {
            page = index - FIRST_PAGE_BUTTON;
        }
    }

    private void install() {
        installing = true;
        closeArmed = false;
        status = "Assembling...";
        statusIsError = false;
        ClientPlayNetworking.send(new Net.SaveProgram(pos, docs[0].text(), docs[1].text(), docs[2].text()));
    }

    /** Unsaved changes get a second chance: the first try only warns. */
    private void close() {
        if (modified && !closeArmed) closeArmed = true;
        else onClose();
    }

    /** Where a line's comment begins (a ; outside quotes), or its length if it has none. */
    private static int commentStart(CharSequence line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ';') {
                return i;
            }
        }
        return line.length();
    }

    private void scrollToCursor(Doc doc) {
        doc.clamp();
        int rows = textRows(), width = textCols();
        if (doc.row < doc.top) doc.top = doc.row;
        if (doc.row >= doc.top + rows) doc.top = doc.row - rows + 1;
        if (doc.col < doc.shift) doc.shift = Math.max(0, doc.col - 8);
        if (doc.col >= doc.shift + width) doc.shift = doc.col - width + 1;
    }

    // ---- editing ------------------------------------------------------------

    private void touched() {
        modified = true;
        closeArmed = false;
        if (!statusIsError) status = "";
    }

    private void insert(String text) {
        Doc doc = docs[page];
        for (char c : text.replace("\r", "").replace("\t", "        ").toCharArray()) {
            if (c == '\n') {
                if (!doc.singleLine) newline(doc, false);
            } else if (c >= 0x20 && c < 0x7F) {
                doc.line().insert(doc.col++, c);
            }
        }
        touched();
    }

    private void newline(Doc doc, boolean indent) {
        StringBuilder line = doc.line();
        String rest = line.substring(doc.col);
        line.setLength(doc.col);
        int spaces = 0;
        if (indent) while (spaces < line.length() && line.charAt(spaces) == ' ') spaces++;
        doc.lines.add(++doc.row, new StringBuilder(" ".repeat(spaces)).append(rest));
        doc.col = spaces;
    }

    @Override public boolean charTyped(CharacterEvent event) {
        int c = event.codepoint();
        if (c >= 0x20 && c < 0x7F) insert(String.valueOf((char) c));
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        Doc doc = docs[page];
        int page_ = Math.max(1, textRows() - 1);
        switch (event.key()) {
            case InputConstants.KEY_ESCAPE -> {
                close();
                return true;
            }
            case InputConstants.KEY_F5 -> install();
            case InputConstants.KEY_F6 -> page = (page + 1) % PAGES.length;
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (!doc.singleLine) {
                    newline(doc, true);
                    touched();
                }
            }
            case InputConstants.KEY_BACKSPACE -> {
                if (doc.col > 0) {
                    doc.line().deleteCharAt(--doc.col);
                } else if (doc.row > 0) {
                    StringBuilder gone = doc.lines.remove(doc.row--);
                    doc.col = doc.line().length();
                    doc.line().append(gone);
                }
                touched();
            }
            case InputConstants.KEY_DELETE -> {
                if (doc.col < doc.line().length()) doc.line().deleteCharAt(doc.col);
                else if (doc.row + 1 < doc.lines.size()) doc.line().append(doc.lines.remove(doc.row + 1));
                touched();
            }
            case InputConstants.KEY_TAB -> insert(" ".repeat(TAB_STOP - doc.col % TAB_STOP));
            case InputConstants.KEY_LEFT -> {
                if (doc.col > 0) doc.col--;
                else if (doc.row > 0) { doc.row--; doc.col = doc.line().length(); }
            }
            case InputConstants.KEY_RIGHT -> {
                if (doc.col < doc.line().length()) doc.col++;
                else if (doc.row + 1 < doc.lines.size()) { doc.row++; doc.col = 0; }
            }
            case InputConstants.KEY_UP -> doc.row--;
            case InputConstants.KEY_DOWN -> doc.row++;
            case InputConstants.KEY_PAGEUP -> doc.row -= page_;
            case InputConstants.KEY_PAGEDOWN -> doc.row += page_;
            case InputConstants.KEY_HOME -> doc.col = 0;
            case InputConstants.KEY_END -> doc.col = doc.line().length();
            default -> {
                if (event.isPaste()) insert(minecraft.keyboardHandler.getClipboard());
                else if (event.isCopy()) minecraft.keyboardHandler.setClipboard(doc.text());     // the whole page
                else return super.keyPressed(event);
            }
        }
        doc.clamp();
        return true;
    }

    /** Clicking a button presses it; a click in the text puts the cursor there. */
    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (clickButton(event)) return true;
        float scale = scale();
        int x = (int) (event.x() / scale) - left() - PAD, y = (int) (event.y() / scale) - top() - TITLE_H - PAD;
        int r = Math.floorDiv(y, CELL_H) - 1, c = Math.floorDiv(x, CELL_W) - GUTTER;
        if (event.isLeftMouse() && r >= 0 && r < textRows()) {
            Doc doc = docs[page];
            doc.row = doc.top + r;
            doc.clamp();
            doc.col = Math.max(0, c + doc.shift);
            doc.clamp();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        Doc doc = docs[page];
        doc.top = Math.max(0, Math.min(doc.top - (int) Math.signum(dy) * 3, Math.max(0, doc.lines.size() - textRows())));
        // keep the cursor on screen so the view does not jump back
        doc.row = Math.max(doc.top, Math.min(doc.row, doc.top + textRows() - 1));
        doc.clamp();
        return true;
    }

    @Override public boolean shouldCloseOnEsc() {
        return false;       // Esc is handled above, so unsaved changes get a second chance
    }
}
