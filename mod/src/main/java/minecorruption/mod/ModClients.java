package minecorruption.mod;

import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * Tells clients that have the mod from clients that do not. A client with the mod
 * says it can receive our messages; one without gets vanilla stand-ins for the block
 * and items, and vanilla dialog windows for the terminal and debugger.
 */
public final class ModClients {
    private ModClients() {}

    public static boolean hasMod(ServerPlayer player) {
        return ServerPlayNetworking.canSend(player, Net.Open.TYPE);
    }

    /** For code that is building a packet and knows only the connection it is going down. */
    public static boolean hasMod(PacketContext context) {
        if (context == null) return false;
        Connection connection = context.orElse(PacketContext.CONNECTION, null);
        PacketListener listener = connection == null ? null : connection.getPacketListener();
        if (listener instanceof ServerGamePacketListenerImpl game) return ServerPlayNetworking.canSend(game, Net.Open.TYPE);
        if (listener instanceof ServerConfigurationPacketListenerImpl configuration) return ServerConfigurationNetworking.canSend(configuration, Net.Open.TYPE);
        return false;
    }
}
