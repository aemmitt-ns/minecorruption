package minecorruption.mod.client;

import minecorruption.core.DebugView;
import minecorruption.mod.Net;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class MinecorruptionClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        // For testing what a player without the mod sees: with this set, the client offers the
        // server none of the mod's messages, so the server treats it as an unmodified one.
        if (Boolean.getBoolean("minecorruption.noClient")) return;

        ClientPlayNetworking.registerGlobalReceiver(Net.Open.TYPE, (payload, context) ->
                context.client().gui.setScreen(new TerminalScreen(payload.pos(), payload.debugger(), payload.title(), payload.text())));

        ClientPlayNetworking.registerGlobalReceiver(Net.OpenEditor.TYPE, (payload, context) ->
                context.client().gui.setScreen(new EditorScreen(payload.pos(), payload.title(), payload.source(), payload.hints(), payload.secret())));

        ClientPlayNetworking.registerGlobalReceiver(Net.EditorResult.TYPE, (payload, context) -> {
            if (context.client().gui.screen() instanceof EditorScreen editor && editor.isFor(payload.pos())) {
                editor.result(payload.ok(), payload.line(), payload.message());
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(Net.View.TYPE, (payload, context) -> {
            if (context.client().gui.screen() instanceof TerminalScreen terminal && terminal.isFor(payload.pos(), true)) {
                terminal.setView(DebugView.decode(payload.data()));
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(Net.Output.TYPE, (payload, context) -> {
            if (context.client().gui.screen() instanceof TerminalScreen terminal && terminal.isFor(payload.pos(), payload.debugger())) {
                terminal.append(payload.text());
            }
        });
    }
}
