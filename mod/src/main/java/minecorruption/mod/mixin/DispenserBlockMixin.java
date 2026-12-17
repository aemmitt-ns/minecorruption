package minecorruption.mod.mixin;

import minecorruption.mod.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A dispenser pointing into a plot it is not in does nothing: no buckets, flint and steel or bone meal over the edge. */
@Mixin(DispenserBlock.class)
public abstract class DispenserBlockMixin {
    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void minecorruption$notAcrossPlotEdge(ServerLevel level, BlockState state, BlockPos pos, CallbackInfo info) {
        if (Protection.crosses(level, pos, pos.relative(state.getValue(DispenserBlock.FACING)))) info.cancel();
    }
}
