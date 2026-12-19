package minecorruption.mod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Minecorruption implements ModInitializer {
    public static final String MOD_ID = "minecorruption";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override public void onInitialize() {
        ModContent.init();
        Net.init();
        Supplies.init();        // before Protection: a supply chest is open to everyone, even in a plot
        Protection.init();
        ResourceLoader.get(PackType.SERVER_DATA).registerReloadListener(id("firmware"), new FirmwareRegistry());
        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> ModCommands.register(dispatcher));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            DebugSessions.close(handler.player);
            VanillaUi.forget(handler.player);
        });
    }
}
