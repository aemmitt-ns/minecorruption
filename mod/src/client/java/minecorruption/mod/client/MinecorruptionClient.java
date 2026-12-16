package minecorruption.mod.client;

import minecorruption.core.DebugView;
import minecorruption.mod.Net;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class MinecorruptionClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Net.Open.TYPE, (payload, context) ->
                context.client().gui.setScreen(new TerminalScreen(payload.pos(), payload.debugger(), payload.title(), payload.text())));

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
