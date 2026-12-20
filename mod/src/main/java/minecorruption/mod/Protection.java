package minecorruption.mod;

import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Enforces plots. Inside someone else's plot a player can look, walk, and use the things
 * a visitor is meant to use (doors, buttons, levers, computers), but cannot break, place
 * or open anything. Explosions do not damage plots at all, and pistons, flowing water and
 * lava, fire and dispensers outside a plot cannot reach into it.
 */
public final class Protection {
    private static final int BORDER_INTERVAL = 10, BORDER_RANGE = 48;

    private Protection() {}

    static void init() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            if (mayChange(player, pos)) return true;
            refuse(player, pos);
            return false;
        });

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;     // the server decides
            BlockPos clicked = hit.getBlockPos(), beside = clicked.relative(hit.getDirection());
            boolean clickedOk = mayChange(player, clicked), besideOk = mayChange(player, beside);
            if (clickedOk && besideOk) return InteractionResult.PASS;
            // a visitor may use what is there to be used, with nothing that could be placed by sneaking
            if (!clickedOk && !player.isSecondaryUseActive() && visitorsMayUse(level.getBlockState(clicked))) return InteractionResult.PASS;
            if (clickedOk && player.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
            refuse(player, clickedOk ? beside : clicked);
            // the client has already guessed the result: put its picture of the world and its hand right
            sp.connection.send(new ClientboundBlockUpdatePacket(level, clicked));
            sp.connection.send(new ClientboundBlockUpdatePacket(level, beside));
            sp.inventoryMenu.sendAllDataToRemote();
            return InteractionResult.FAIL;
        });

        ServerTickEvents.END_SERVER_TICK.register(Protection::showBorders);
    }

    /** Whether a player may break or place a block here. */
    public static boolean mayChange(Player player, BlockPos pos) {
        if (!(player.level() instanceof ServerLevel level)) return true;
        Plots.Plot plot = Plots.of(level).at(pos);
        return plot == null || plot.owner().equals(player.getUUID()) || player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    // ---- the world's own machinery: pistons, fluids, fire, dispensers (see the mixins) ----

    /** Whether there is any plot in this dimension at all: the quick way out for the checks below. */
    public static boolean anyPlots(net.minecraft.world.level.Level level) {
        return level instanceof ServerLevel server && !Plots.of(server).all().isEmpty();
    }

    public static boolean inPlot(net.minecraft.world.level.Level level, BlockPos pos) {
        return level instanceof ServerLevel server && Plots.of(server).at(pos) != null;
    }

    /**
     * True if something at {@code from} acting on {@code to} would be reaching into a plot from
     * outside it: {@code to} is in a plot and {@code from} is not in that same plot. Acting within
     * one plot, or from a plot out into unclaimed land, is not crossing.
     */
    public static boolean crosses(net.minecraft.world.level.Level level, BlockPos from, BlockPos to) {
        if (!(level instanceof ServerLevel server)) return false;
        Plots plots = Plots.of(server);
        if (plots.all().isEmpty()) return false;
        Plots.Plot target = plots.at(to);
        return target != null && !target.equals(plots.at(from));
    }

    private static boolean visitorsMayUse(BlockState state) {
        return state.is(ModContent.COMPUTER) || state.is(Blocks.LEVER) || state.is(BlockTags.BUTTONS)
                || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.FENCE_GATES);
    }

    private static void refuse(Player player, BlockPos pos) {
        if (!(player instanceof ServerPlayer sp) || !(player.level() instanceof ServerLevel level)) return;
        Plots.Plot plot = Plots.of(level).at(pos);
        if (plot != null) sp.sendSystemMessage(Component.literal("This is " + plot.ownerName() + "'s plot."), true);
    }

    /** Called for every explosion: blocks inside any plot, and supply chests wherever they are, are taken off its list. */
    public static void shield(ServerLevel level, List<BlockPos> blocks) {
        Plots plots = Plots.of(level);
        Supplies supplies = Supplies.of(level);
        if (plots.all().isEmpty() && supplies.all().isEmpty()) return;
        try {
            // the block under a supply chest too, so that it is not left hanging over a crater
            blocks.removeIf(pos -> plots.at(pos) != null || supplies.contains(pos) || supplies.contains(pos.above()));
        } catch (UnsupportedOperationException e) {
            Minecorruption.LOG.warn("Could not shield plots from an explosion: its block list cannot be changed");
        }
    }

    /** While a player holds a stake, nearby plot edges are drawn, plus the plot a stake planted here would claim. */
    private static void showBorders(MinecraftServer server) {
        if (server.getTickCount() % BORDER_INTERVAL != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isHolding(ModContent.PLOT_STAKE_ITEM) || !(player.level() instanceof ServerLevel level)) continue;
            BlockPos here = player.blockPosition();
            double y = player.getY() + 0.4;
            boolean inside = false;
            for (Plots.Plot plot : Plots.of(level).all()) {
                if (plot.contains(here)) inside = true;
                if (Math.abs(plot.stake().getX() - here.getX()) > BORDER_RANGE || Math.abs(plot.stake().getZ() - here.getZ()) > BORDER_RANGE) continue;
                outline(level, player, plot.owner().equals(player.getUUID()) ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.WAX_ON,
                        plot.minX(), plot.minZ(), plot.maxX() + 1, plot.maxZ() + 1, y);
            }
            if (!inside) {
                outline(level, player, ParticleTypes.END_ROD, here.getX() - Plots.REACH, here.getZ() - Plots.REACH,
                        here.getX() + Plots.REACH, here.getZ() + Plots.REACH, y);
            }
        }
    }

    private static void outline(ServerLevel level, ServerPlayer player, ParticleOptions particle, int x0, int z0, int x1, int z1, double y) {
        for (int x = x0; x <= x1; x++) {
            level.sendParticles(player, particle, false, false, x, y, z0, 1, 0, 0, 0, 0);
            level.sendParticles(player, particle, false, false, x, y, z1, 1, 0, 0, 0, 0);
        }
        for (int z = z0 + 1; z < z1; z++) {
            level.sendParticles(player, particle, false, false, x0, y, z, 1, 0, 0, 0, 0);
            level.sendParticles(player, particle, false, false, x1, y, z, 1, 0, 0, 0, 0);
        }
    }
}
