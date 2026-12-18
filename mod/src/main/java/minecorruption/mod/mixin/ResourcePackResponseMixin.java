package minecorruption.mod.mixin;

import minecorruption.mod.PackClients;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes which players loaded the server's resource pack, so that they can be shown the mod's own art. */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ResourcePackResponseMixin {
    @Shadow @Final protected MinecraftServer server;
    @Shadow @Final protected Connection connection;

    @Inject(method = "handleResourcePackResponse", at = @At("HEAD"))
    private void minecorruption$notePack(ServerboundResourcePackPacket packet, CallbackInfo info) {
        PackClients.reported(server, connection, packet.id(), packet.action());
    }
}
