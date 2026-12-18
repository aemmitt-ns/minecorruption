package minecorruption.mod;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.MinecraftServer;

/**
 * Which players without the mod have taken the server's resource pack, and so can be shown the
 * mod's own art: the real item pictures, and the computer drawn as a computer.
 * <p>
 * The pack travels inside the mod (see {@link #bytes()}); a server offers it to players by
 * hosting that file and naming it in server.properties. A player counts as having it once
 * their client reports loading the server's pack, and only if that pack is this one, which
 * is told by its SHA-1. Anyone else is shown plain vanilla stand-ins.
 */
public final class PackClients {
    public static final String FILE = "minecorruption-resource-pack.zip";

    /** For tests, and for a server that folds this pack into a larger one of its own: treat every player as having it. */
    private static final boolean ALWAYS = Boolean.getBoolean("minecorruption.pack.always");

    private static final Set<Connection> LOADED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static byte[] bytes;
    private static String sha1;

    private PackClients() {}

    /** The resource pack itself, as shipped in the mod. Null if this build has none. */
    public static synchronized byte[] bytes() {
        if (bytes == null) {
            try (InputStream in = PackClients.class.getResourceAsStream("/" + FILE)) {
                bytes = in == null ? new byte[0] : in.readAllBytes();
            } catch (java.io.IOException e) {
                bytes = new byte[0];
            }
        }
        return bytes.length == 0 ? null : bytes;
    }

    /** The pack's SHA-1 in hex: what goes in server.properties as resource-pack-sha1. */
    public static synchronized String sha1() {
        if (sha1 == null) {
            try {
                sha1 = bytes() == null ? "" : HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes()));
            } catch (java.security.NoSuchAlgorithmException e) {
                sha1 = "";
            }
        }
        return sha1;
    }

    /** Whether the pack this server offers its players is this mod's. */
    public static boolean offered(MinecraftServer server) {
        return !sha1().isEmpty() && server.getServerResourcePack().map(info -> info.hash().equalsIgnoreCase(sha1())).orElse(false);
    }

    /** Called when a client reports what became of a resource pack it was offered. */
    public static void reported(MinecraftServer server, Connection connection, UUID pack, ServerboundResourcePackPacket.Action action) {
        if (!offered(server) || !server.getServerResourcePack().map(info -> info.id().equals(pack)).orElse(false)) return;
        switch (action) {
            case SUCCESSFULLY_LOADED -> LOADED.add(connection);
            case ACCEPTED, DOWNLOADED -> {}                     // on its way: nothing is certain yet
            default -> LOADED.remove(connection);               // declined, failed or thrown away
        }
    }

    /** How many of the players online have it loaded. */
    public static int count(MinecraftServer server) {
        int n = 0;
        for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketContext context = ((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider) player.connection).getPacketContext();
            if (hasPack(context)) n++;
        }
        return n;
    }

    public static boolean hasPack(Connection connection) {
        return ALWAYS || (connection != null && LOADED.contains(connection));
    }

    /** For code that is building a packet and knows only the connection it is going down. */
    public static boolean hasPack(PacketContext context) {
        return ALWAYS || (context != null && hasPack(context.orElse(PacketContext.CONNECTION, null)));
    }
}
