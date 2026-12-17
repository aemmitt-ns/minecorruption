package minecorruption.mod.mixin;

import minecorruption.mod.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Inside a plot, fire neither spreads nor burns anything away, wherever it started. A
 * fire someone lights there still burns where it was lit and goes out in the usual way.
 */
@Mixin(FireBlock.class)
public abstract class FireBlockMixin {
    @Inject(method = "getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I", at = @At("HEAD"), cancellable = true)
    private void minecorruption$noSpreadIntoPlots(LevelReader level, BlockPos pos, CallbackInfoReturnable<Integer> info) {
        if (level instanceof Level real && Protection.inPlot(real, pos)) info.setReturnValue(0);
    }

    @Inject(method = "checkBurnOut", at = @At("HEAD"), cancellable = true)
    private void minecorruption$noBurningInPlots(Level level, BlockPos pos, int chance, RandomSource random, int age, CallbackInfo info) {
        if (Protection.inPlot(level, pos)) info.cancel();
    }
}
