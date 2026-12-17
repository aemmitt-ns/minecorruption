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
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.resources.Identifier;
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
    /** Unifont, which every client has built in and in which all plain characters are the same width. */
    private static final Style MONO = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.withDefaultNamespace("uniform")));
    private static final int COLS = 74, BODY_WIDTH = 460, TERMINAL_LINES = 12, OUTPUT_LINES = 3, CODE_LINES = 5, STACK_WORDS = 3;
    private static final int TEXT = 0x9EF7A6, DIM = 0x5FB36A, BRIGHT = 0xFFFFFF, CHANGED = 0xFFE066, NAME = 0x7FD6FF, EDGE = 0x2E5A36;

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
            line(body, "-".repeat(COLS), DIM);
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
            inputLabel = "Type here";
        }
        String title = s.debugger ? s.title + "  (" + s.previous.status() + ")" : s.title;
        CommonDialogData common = new CommonDialogData(Component.literal(title), Optional.empty(),
                false,      // Esc would close it without telling the server; the Close button does it properly
                false, DialogAction.WAIT_FOR_RESPONSE,
                List.of(new PlainMessage(body, BODY_WIDTH)),
                List.of(new Input("line", new TextInput(300, Component.literal(inputLabel), true, "", 256, Optional.empty()))));
        Dialog dialog = new MultiActionDialog(common, buttons, Optional.of(button("Close", "mcclose")), s.debugger ? 6 : 1);
        player.openDialog(Holder.direct(dialog));
    }

    private static ActionButton button(String label, String command) {
        // a command with $(line) in it has the text box's contents put in; one without is sent as it is
        Action action = command.contains("$(")
                ? new CommandTemplate(ParsedTemplate.CODEC.parse(JavaOps.INSTANCE, command).getOrThrow())
                : new StaticAction(new ClickEvent.RunCommand(command));
        return new ActionButton(new CommonButtonData(Component.literal(label), label.length() > 6 ? 110 : 60), Optional.of(action));
    }

    /**
     * Adds one line. Dialogs centre every line of a message, which would wreck columns, so each
     * line is padded to the same width and closed with a faint edge that keeps the padding in place.
     */
    private static void line(MutableComponent body, String text, int color) {
        String shown = clip(text);
        body.append(Component.literal(shown + " ".repeat(COLS - shown.length())).withStyle(MONO.withColor(color)));
        body.append(Component.literal(" |\n").withStyle(MONO.withColor(EDGE)));
    }

    private static String clip(String s) {
        return s.length() > COLS ? s.substring(0, COLS) : s;
    }

    /** The last {@code count} lines of some text, long lines wrapped. */
    private static List<String> tail(String text, int count) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            do {
                lines.add(line.length() > COLS ? line.substring(0, COLS) : line);
                line = line.length() > COLS ? line.substring(COLS) : "";
            } while (!line.isEmpty());
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
        return lines.subList(Math.max(0, lines.size() - count), lines.size());
    }

    /** The debugger's panes as lines of text: code, registers, stack and memory. */
    private static void debuggerBody(MutableComponent body, DebugView view, DebugView previous) {
        int shown = 0;
        for (DebugView.Line code : view.code()) {
            if (shown >= CODE_LINES) break;
            if (!code.label().isEmpty()) {
                line(body, code.label() + ":", NAME);
                if (++shown >= CODE_LINES) break;
            }
            boolean here = code.address() == view.pc();
            String marker = (code.breakpoint() ? "o" : " ") + (here ? ">" : " ");
            line(body, String.format("%s %04x: %-14s %s", marker, code.address(), code.bytes(), code.text()), here ? BRIGHT : TEXT);
            shown++;
        }

        // registers, eight to a row; ones that changed since the last look are picked out
        int n = view.registers().length;
        for (int row = 0; row * 8 < n; row++) {
            MutableComponent out = Component.empty();
            int used = 0;
            for (int i = row * 8; i < Math.min(n, row * 8 + 8); i++) {
                boolean changed = previous != null && previous.registers().length == n && previous.registers()[i] != view.registers()[i];
                String cell = String.format("%-3s %0" + view.registerDigits() + "x ", view.registerNames().get(i), view.registers()[i]);
                used += cell.length();
                out.append(Component.literal(cell).withStyle(MONO.withColor(changed ? CHANGED : TEXT)));
            }
            out.append(Component.literal(" ".repeat(Math.max(0, COLS - used))).withStyle(MONO.withColor(DIM)));
            out.append(Component.literal(" |\n").withStyle(MONO.withColor(EDGE)));
            body.append(out);
        }

        StringBuilder signals = new StringBuilder("flags " + view.flags() + "   redstone out:");
        boolean any = false;
        for (int f = 0; f < 6; f++) {
            if (view.redstoneOut()[f] > 0) {
                signals.append(' ').append(minecorruption.core.RedstonePort.FACES.get(f)).append(' ').append(view.redstoneOut()[f]);
                any = true;
            }
        }
        line(body, any ? signals.toString() : signals + " -", any ? BRIGHT : DIM);

        // the top of the stack on one line: there is not the height for a list
        StringBuilder stack = new StringBuilder("stack >");
        for (int i = 0; i < STACK_WORDS && i < view.stack().size(); i++) {
            DebugView.StackEntry e = view.stack().get(i);
            stack.append(i == 0 ? String.format("%04x: ", e.address()) : "  ").append(String.format("%04x", e.value()));
            if (!e.name().isEmpty()) stack.append(" (").append(e.name()).append(')');
        }
        line(body, stack.toString(), NAME);
        // memory is left to the read command: the text box and buttons have to fit on screen too
    }
}
