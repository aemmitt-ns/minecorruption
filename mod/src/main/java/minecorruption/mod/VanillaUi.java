package minecorruption.mod;

import com.mojang.serialization.JavaOps;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import minecorruption.core.DebugView;
import minecorruption.core.Debugger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.NoticeDialog;
import net.minecraft.server.dialog.action.Action;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.dialog.action.ParsedTemplate;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.server.level.ServerPlayer;

/**
 * The terminal and debugger for players who do not have the mod, built from the dialog
 * windows every client has. Each press of a button runs a small command on the server,
 * which answers by showing the dialog again with new contents. It is slower and plainer
 * than the mod's own screens, and there is no program editor, but it is enough to try
 * a lock and take it apart.
 */
public final class VanillaUi {
    private static final int LINE_PX = 330, BODY_WIDTH = 350, TERMINAL_LINES = 12, OUTPUT_LINES = 3, CODE_LINES = 5, STACK_WORDS = 3;
    private static final int TEXT = 0xD6FFD9, DIM = 0xA6CFAA, BRIGHT = 0xFFFFFF, CHANGED = 0xFFE066, NAME = 0x8FE3FF, EDGE = 0x3A4A3C;

    private static final class Session {
        final boolean debugger;
        final BlockPos pos;
        final String title;
        final StringBuilder text = new StringBuilder();     // terminal: everything printed; debugger: the last command's output
        Debugger target;
        DebugView previous;

        Session(boolean debugger, BlockPos pos, String title) {
            this.debugger = debugger;
            this.pos = pos;
            this.title = title;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private VanillaUi() {}

    // ---- what the rest of the mod calls ------------------------------------------

    static void openTerminal(ServerPlayer player, BlockPos pos, String title, String text) {
        Session s = new Session(false, pos, title);
        s.text.append(text);
        SESSIONS.put(player.getUUID(), s);
        show(player, s);
    }

    static void terminalOutput(ServerPlayer player, BlockPos pos, String text) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null || s.debugger || !s.pos.equals(pos)) return;
        s.text.append(text);
        show(player, s);
    }

    static void openDebugger(ServerPlayer player, BlockPos pos, String title, String text, Debugger debugger) {
        Session s = new Session(true, pos, title);
        s.target = debugger;
        s.text.append(text);
        SESSIONS.put(player.getUUID(), s);
        show(player, s);
    }

    static void debuggerOutput(ServerPlayer player, BlockPos pos, String text) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null || !s.debugger || !s.pos.equals(pos)) return;
        s.text.setLength(0);
        s.text.append(text);
        show(player, s);
    }

    /** Where this player's open dialog is attached, or null. {@code debugger} picks which kind is meant. */
    static BlockPos target(ServerPlayer player, boolean debugger) {
        Session s = SESSIONS.get(player.getUUID());
        return s != null && s.debugger == debugger ? s.pos : null;
    }

    /** Shows the dialog again as it stands: the answer the client is waiting for after pressing a button. */
    static void refresh(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        if (s != null) show(player, s);
        else dismiss(player);
    }

    /** Closes the dialog and returns what it was, so the caller can tell the computer or debugger. */
    static Boolean close(ServerPlayer player) {
        Session s = SESSIONS.remove(player.getUUID());
        dismiss(player);
        return s == null ? null : s.debugger;
    }

    /**
     * Takes whatever dialog the client is showing off its screen. After pressing a button the
     * client shows a "waiting" screen, which a clear message alone does not remove: it has to be
     * replaced by a dialog first, and that dialog cleared.
     */
    private static void dismiss(ServerPlayer player) {
        CommonDialogData common = new CommonDialogData(Component.empty(), Optional.empty(), true, false, DialogAction.CLOSE, List.of(), List.of());
        player.openDialog(Holder.direct(new NoticeDialog(common, new ActionButton(new CommonButtonData(Component.literal("OK"), 60), Optional.empty()))));
        player.connection.send(ClientboundClearDialogPacket.INSTANCE);
    }

    static void forget(ServerPlayer player) {
        SESSIONS.remove(player.getUUID());
    }

    // ---- building the dialogs --------------------------------------------------------

    private static void show(ServerPlayer player, Session s) {
        MutableComponent body = Component.empty();
        List<ActionButton> buttons = new ArrayList<>();
        String inputLabel;
        if (s.debugger) {
            DebugView view = s.target.view(CODE_LINES, 1);
            debuggerBody(body, view, s.previous);
            s.previous = view;
            line(body, "-".repeat(LINE_PX / 6), DIM);
            for (String l : tail(s.text.toString(), OUTPUT_LINES)) line(body, l, TEXT);
            buttons.add(button("Step", "mcdbg s"));
            buttons.add(button("Over", "mcdbg n"));
            buttons.add(button("Out", "mcdbg f"));
            buttons.add(button("Back", "mcdbg back"));
            buttons.add(button("Run", "mcdbg c"));
            buttons.add(button("Do command", "mcdbg $(line)"));
            inputLabel = "Command (try: help, hint)";
        } else {
            for (String l : tail(s.text.toString(), TERMINAL_LINES)) line(body, l, TEXT);
            buttons.add(button("Send", "mcterm $(line)"));
            buttons.add(button("Reboot", "mcreboot"));
            inputLabel = "Type here";
        }
        String title = s.debugger ? s.title + "  (" + s.previous.status() + ")" : s.title;
        CommonDialogData common = new CommonDialogData(Component.literal(title), Optional.empty(),
                false,      // Esc would close it without telling the server; the Close button does it properly
                false, DialogAction.WAIT_FOR_RESPONSE,
                List.of(new PlainMessage(body, BODY_WIDTH)),
                List.of(new Input("line", new TextInput(300, Component.literal(inputLabel), true, "", 256, Optional.empty()))));
        Dialog dialog = new MultiActionDialog(common, buttons, Optional.of(button("Close", "mcclose")), s.debugger ? 6 : 2);
        player.openDialog(Holder.direct(dialog));
    }

    private static ActionButton button(String label, String command) {
        // a command with $(line) in it has the text box's contents put in; one without is sent as it is
        Action action = command.contains("$(")
                ? new CommandTemplate(ParsedTemplate.CODEC.parse(JavaOps.INSTANCE, command).getOrThrow())
                : new StaticAction(new ClickEvent.RunCommand(command));
        return new ActionButton(new CommonButtonData(Component.literal(label), label.length() > 6 ? 110 : 60), Optional.of(action));
    }

    // ---- text layout ------------------------------------------------------------------
    //
    // Dialogs draw text in the game's ordinary font, where characters differ in width, and
    // centre every line. To get a left edge and columns anyway, each line is padded to exactly
    // the same width in pixels, using ordinary spaces (4 pixels) and bold ones (5).

    /** Width in pixels of each printable character in the default font, measured from the game (see NoModTest). */
    private static int width(char c) {
        if ("!',.:;i|".indexOf(c) >= 0) return 2;
        if ("`l".indexOf(c) >= 0) return 3;
        if (" \"()*I[]t{}".indexOf(c) >= 0) return 4;
        if ("<>fk".indexOf(c) >= 0) return 5;
        if (c == '@' || c == '~') return 7;
        return 6;
    }

    private static int width(String s) {
        int px = 0;
        for (int i = 0; i < s.length(); i++) px += width(s.charAt(i));
        return px;
    }

    /** One line being laid out: text placed at pixel positions. */
    private static final class Row {
        private final MutableComponent out = Component.empty();
        private int px;

        /** Moves to a pixel position, if it can be reached: gaps of 1, 2, 3, 6, 7 and 11 cannot be made from 4s and 5s. */
        Row to(int target) {
            int gap = target - px;
            while (gap > 0 && !reachable(gap)) gap--;        // fall a pixel or two short; a later gap makes it up
            if (gap <= 0) return this;
            int bold = 0;
            while ((gap - 5 * bold) % 4 != 0) bold++;
            int plain = (gap - 5 * bold) / 4;
            if (plain > 0) out.append(Component.literal(" ".repeat(plain)));
            if (bold > 0) out.append(Component.literal(" ".repeat(bold)).withStyle(Style.EMPTY.withBold(true)));
            px += gap;
            return this;
        }

        private static boolean reachable(int gap) {
            for (int bold = 0; bold < 4 && 5 * bold <= gap; bold++) if ((gap - 5 * bold) % 4 == 0) return true;
            return false;
        }

        /** Adds text, cut short if it would leave no room to pad the line out. */
        Row text(String s, int color) {
            StringBuilder fits = new StringBuilder();
            for (int i = 0; i < s.length() && px + width(s.charAt(i)) <= LINE_PX - 12; i++) {
                fits.append(s.charAt(i));
                px += width(s.charAt(i));
            }
            out.append(Component.literal(fits.toString()).withColor(color));
            return this;
        }

        /** Finishes the line: padded to full width, with a faint mark so the padding is not trimmed away. */
        void end(MutableComponent body) {
            to(LINE_PX);
            body.append(out).append(Component.literal(".\n").withColor(EDGE));
        }
    }

    private static void line(MutableComponent body, String text, int color) {
        new Row().text(text, color).end(body);
    }

    /** The last {@code count} lines of some text, long lines wrapped to the line width. */
    private static List<String> tail(String text, int count) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            StringBuilder current = new StringBuilder();
            int px = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (px + width(c) > LINE_PX - 12) {
                    lines.add(current.toString());
                    current.setLength(0);
                    px = 0;
                }
                current.append(c);
                px += width(c);
            }
            lines.add(current.toString());
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isBlank()) lines.remove(lines.size() - 1);
        return lines.subList(Math.max(0, lines.size() - count), lines.size());
    }

    /**
     * The debugger's panes as a few lines of text: code, registers, signals and the top of the stack.
     * Memory is left to the read command: a dialog has to fit its text box and buttons on screen too.
     */
    private static void debuggerBody(MutableComponent body, DebugView view, DebugView previous) {
        int shown = 0;
        for (DebugView.Line code : view.code()) {
            if (shown >= CODE_LINES) break;
            if (!code.label().isEmpty()) {
                line(body, code.label() + ":", NAME);
                if (++shown >= CODE_LINES) break;
            }
            boolean here = code.address() == view.pc();
            Row row = new Row();
            if (code.breakpoint()) row.text("o", CHANGED);
            if (here) row.to(8).text(">", BRIGHT);
            row.to(20).text(String.format("%04x:", code.address()), here ? BRIGHT : DIM).to(60).text(code.text(), here ? BRIGHT : TEXT).end(body);
            shown++;
        }

        // registers, four to a row; ones that changed since the last look are picked out
        int n = view.registers().length;
        for (int first = 0; first < n; first += 4) {
            Row row = new Row();
            for (int i = first; i < Math.min(n, first + 4); i++) {
                boolean changed = previous != null && previous.registers().length == n && previous.registers()[i] != view.registers()[i];
                int column = (i - first) * 80;
                row.to(column).text(view.registerNames().get(i), DIM).to(column + 30)
                        .text(String.format("%0" + view.registerDigits() + "x", view.registers()[i]), changed ? CHANGED : TEXT);
            }
            row.end(body);
        }

        StringBuilder signals = new StringBuilder();
        for (int f = 0; f < 6; f++) {
            if (view.redstoneOut()[f] > 0) signals.append(' ').append(minecorruption.core.RedstonePort.FACES.get(f)).append(' ').append(view.redstoneOut()[f]);
        }
        new Row().text("flags " + view.flags(), DIM).to(80).text("redstone out:" + (signals.isEmpty() ? " none" : signals), signals.isEmpty() ? DIM : BRIGHT).end(body);

        // the top of the stack on one line: there is not the height for a list
        Row stack = new Row().text("stack", DIM).to(36);
        for (int i = 0; i < STACK_WORDS && i < view.stack().size(); i++) {
            DebugView.StackEntry e = view.stack().get(i);
            if (i == 0) stack.text(String.format("%04x:", e.address()), DIM).to(72);
            stack.text(String.format("%04x", e.value()), TEXT);
            if (!e.name().isEmpty()) stack.text(" " + e.name(), NAME);
            stack.text("   ", TEXT);
        }
        stack.end(body);
    }
}
