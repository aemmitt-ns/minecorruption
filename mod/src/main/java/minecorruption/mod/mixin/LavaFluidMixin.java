package minecorruption.mod.mixin;

import minecorruption.mod.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lava sets nothing alight inside a plot: to it, nothing there is flammable. */
@Mixin(LavaFluid.class)
public abstract class LavaFluidMixin {
    @Inject(method = {"isFlammable", "hasFlammableNeighbours"}, at = @At("HEAD"), cancellable = true)
    private void minecorruption$nothingBurnsInPlots(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> info) {
        if (level instanceof Level real && Protection.inPlot(real, pos)) info.setReturnValue(false);
    }
}
