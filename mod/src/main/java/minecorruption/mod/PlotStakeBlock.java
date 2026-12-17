package minecorruption.mod;

import eu.pb4.polymer.core.api.block.PolymerBlock;
import eu.pb4.polymer.core.api.utils.PolymerClientDecoded;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Planting a stake claims the plot around it for whoever planted it; removing the
 * stake gives the plot up. Inside a plot only its owner and operators can change blocks.
 */
public final class PlotStakeBlock extends Block implements PolymerBlock, PolymerClientDecoded {
    private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 16, 11);

    public PlotStakeBlock(Properties properties) {
        super(properties);
    }

    /** What a client without the mod is shown: an upright end rod, the nearest vanilla thing to a post. One with the mod gets the real block. */
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        if (ModClients.hasMod(context)) return state;
        return Blocks.END_ROD.defaultBlockState();
    }

    @Override public boolean canSyncRawToClient(PacketContext context) {
        return ModClients.hasMod(context);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (!(level instanceof ServerLevel serverLevel) || !(placer instanceof ServerPlayer player)) return;
        boolean operator = player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
        String problem = Plots.of(serverLevel).claim(serverLevel.getServer(), player.getUUID(), player.getPlainTextName(), pos, operator);
        if (problem == null) {
            player.sendSystemMessage(Component.literal("Plot claimed: " + 2 * Plots.REACH + " by " + 2 * Plots.REACH
                    + " blocks around this stake. Only you can build here. Break the stake to give it up."));
        } else {
            player.sendSystemMessage(Component.literal(problem));
            level.destroyBlock(pos, !player.isCreative());      // hand the stake back
        }
    }

    /** However the stake goes, the plot goes with it. */
    @Override protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        Plots.of(level).release(pos);
    }
}
