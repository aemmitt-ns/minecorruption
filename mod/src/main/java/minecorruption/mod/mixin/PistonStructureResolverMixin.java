package minecorruption.mod.mixin;

import java.util.List;
import minecorruption.mod.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps pistons from reaching across a plot's edge: a move is refused, as if something
 * immovable were in the way, when any block it would push, pull or break, or the place
 * such a block would end up, is in a plot the piston itself is not in.
 */
@Mixin(PistonStructureResolver.class)
public abstract class PistonStructureResolverMixin {
    @Shadow @Final private Level level;
    @Shadow @Final private BlockPos pistonPos;
    @Shadow @Final private boolean extending;
    @Shadow @Final private Direction pushDirection;
    @Shadow @Final private Direction pistonDirection;
    @Shadow @Final private List<BlockPos> toPush;
    @Shadow @Final private List<BlockPos> toDestroy;

    @Inject(method = "resolve", at = @At("RETURN"), cancellable = true)
    private void minecorruption$keepToOwnPlot(CallbackInfoReturnable<Boolean> info) {
        if (!info.getReturnValue() || !Protection.anyPlots(level)) return;
        boolean crosses = extending && Protection.crosses(level, pistonPos, pistonPos.relative(pistonDirection));   // where the head goes
        for (int i = 0; !crosses && i < toPush.size(); i++) {
            BlockPos from = toPush.get(i);
            crosses = Protection.crosses(level, pistonPos, from) || Protection.crosses(level, pistonPos, from.relative(pushDirection));
        }
        for (int i = 0; !crosses && i < toDestroy.size(); i++) crosses = Protection.crosses(level, pistonPos, toDestroy.get(i));
        if (crosses) info.setReturnValue(false);
    }
}
