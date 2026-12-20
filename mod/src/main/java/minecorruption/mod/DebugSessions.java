package minecorruption.mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import minecorruption.core.Debugger;
import minecorruption.core.Machine;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * One debugger per player, each on its own copy of a machine. Nothing here can
 * reach the block the copy was taken from: a mirror has no connection to the world.
 */
public final class DebugSessions {
    /** Cap on one command's work, so a looping program can't stall the server. */
    private static final int STEPS_PER_COMMAND = 1_000_000;

    private record Session(BlockPos pos, Debugger debugger) {}

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private DebugSessions() {}

    static void open(ServerPlayer player, ComputerBlockEntity computer) {
        Machine live = computer.machine();
        if (live == null) {
            player.sendSystemMessage(Component.literal("This computer has no firmware to debug."));
            return;
        }
        // Usually a new run of the same program: nothing the real computer has worked out or drawn at
        // random comes along. A computer can be set to hand over its present state instead.
        boolean asItStands = computer.debugLive();
        Debugger debugger = new Debugger(asItStands ? live.mirror() : live.fresh());
        debugger.setRunBudget(STEPS_PER_COMMAND);
        BlockPos pos = computer.getBlockPos();
        SESSIONS.put(player.getUUID(), new Session(pos, debugger));
        String banner = (asItStands
                ? "mirroring device to debugger for local analysis... done.\n"
                        + "this is a copy of the device as it stands: nothing you do here reaches the real one.\n"
                : "starting a copy of this device's program for local analysis... done.\n"
                        + "this is a new run, from power-on: it shares nothing with the real device, and nothing you do here reaches it.\n"
                        + "c runs it; s steps through it.\n")
                + "type help for commands.\n\n" + debugger.describe();
        if (!ModClients.hasMod(player)) {
            // no panes without the mod: say how to get the same picture as text
            banner = banner.replace("type help for commands.", "type help for commands, and context to see the code, registers and stack.");
            VanillaUi.openDebugger(player, pos, "debugger: " + computer.title(), banner, debugger);
            return;
        }
        Net.open(player, pos, true, "debugger: " + computer.title(), banner);
        sendView(player, pos, debugger);
    }

    /** As much as the largest layout shows. Scrolling a pane asks the server for a different window. */
    private static void sendView(ServerPlayer player, BlockPos pos, Debugger debugger) {
        ServerPlayNetworking.send(player, new Net.View(pos, debugger.view(32, 12).encode()));
    }

    static void input(ServerPlayer player, BlockPos pos, String line) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !session.pos.equals(pos)) return;
        if (!ModClients.hasMod(player)) {
            if (VanillaUi.isPaging(line)) VanillaUi.page(player, pos, line);
            else VanillaUi.debuggerOutput(player, pos, line, session.debugger.exec(line));
            return;
        }
        if (line.startsWith("@")) {
            session.debugger.exec(line.substring(1));       // from the screen itself (scrolling a pane): no echo
        } else {
            Net.output(player, pos, true, "> " + line + "\n" + session.debugger.exec(line));
        }
        sendView(player, pos, session.debugger);
    }

    static void close(ServerPlayer player) {
        SESSIONS.remove(player.getUUID());
    }
}
