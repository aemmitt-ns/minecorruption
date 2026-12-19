package minecorruption.mod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The plots claimed in one dimension, saved with the world. A plot is a square
 * around a stake, the full height of the world, that only its owner (and operators) may change.
 */
public final class Plots extends SavedData {
    /** Blocks from the stake to the plot's edge on the low side; the plot is twice this across. */
    public static final int REACH = 16;
    public static final int DEFAULT_LIMIT = 1;

    public record Plot(UUID owner, String ownerName, BlockPos stake, int minX, int minZ, int maxX, int maxZ) {
        static final Codec<Plot> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Plot::owner),
                Codec.STRING.fieldOf("owner_name").forGetter(Plot::ownerName),
                BlockPos.CODEC.fieldOf("stake").forGetter(Plot::stake),
                Codec.INT.fieldOf("min_x").forGetter(Plot::minX),
                Codec.INT.fieldOf("min_z").forGetter(Plot::minZ),
                Codec.INT.fieldOf("max_x").forGetter(Plot::maxX),
                Codec.INT.fieldOf("max_z").forGetter(Plot::maxZ)).apply(i, Plot::new));

        static Plot around(UUID owner, String ownerName, BlockPos stake) {
            return new Plot(owner, ownerName, stake.immutable(), stake.getX() - REACH, stake.getZ() - REACH,
                    stake.getX() + REACH - 1, stake.getZ() + REACH - 1);
        }

        public boolean contains(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ;
        }

        boolean overlaps(Plot other) {
            return minX <= other.maxX && maxX >= other.minX && minZ <= other.maxZ && maxZ >= other.minZ;
        }
    }

    private static final Codec<Plots> CODEC = RecordCodecBuilder.create(i -> i.group(
            Plot.CODEC.listOf().fieldOf("plots").forGetter(p -> p.plots),
            Codec.INT.optionalFieldOf("limit", DEFAULT_LIMIT).forGetter(p -> p.limit)).apply(i, Plots::new));

    private static final SavedDataType<Plots> TYPE = new SavedDataType<>(Minecorruption.id("plots"), Plots::new, CODEC, null);

    private final List<Plot> plots;
    private int limit;          // plots per player; only the overworld's copy of this is used

    private Plots() {
        this(List.of(), DEFAULT_LIMIT);
    }

    private Plots(List<Plot> plots, int limit) {
        this.plots = new ArrayList<>(plots);
        this.limit = limit;
    }

    public static Plots of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public List<Plot> all() {
        return plots;
    }

    /** The plot containing a position, or null. */
    public Plot at(BlockPos pos) {
        for (Plot plot : plots) if (plot.contains(pos)) return plot;
        return null;
    }

    /** How many plots a player may hold, across all dimensions. */
    public static int limit(MinecraftServer server) {
        return of(server.overworld()).limit;
    }

    public static void setLimit(MinecraftServer server, int limit) {
        Plots overworld = of(server.overworld());
        overworld.limit = limit;
        overworld.setDirty();
    }

    public static int count(MinecraftServer server, UUID owner) {
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (Plot plot : of(level).plots) if (plot.owner().equals(owner)) n++;
        }
        return n;
    }

    /**
     * Claims the plot around a stake. Returns null on success, or the reason it could not be claimed.
     * {@code unlimited} is for operators, who are not held to the per-player limit.
     */
    public String claim(MinecraftServer server, UUID owner, String ownerName, BlockPos stake, boolean unlimited) {
        Plot wanted = Plot.around(owner, ownerName, stake);
        for (Plot plot : plots) {
            if (plot.overlaps(wanted)) return "Too close to " + (plot.owner().equals(owner) ? "your other" : plot.ownerName() + "'s") + " plot.";
        }
        int limit = limit(server);
        if (!unlimited && count(server, owner) >= limit) {
            return limit == 1 ? "You already have a plot. Break its stake to move it." : "You already have " + limit + " plots.";
        }
        plots.add(wanted);
        setDirty();
        return null;
    }

    /** Releases the plot whose stake is at this position, if there is one. */
    public Plot release(BlockPos stake) {
        for (Plot plot : plots) {
            if (plot.stake().equals(stake)) {
                plots.remove(plot);
                setDirty();
                return plot;
            }
        }
        return null;
    }
}
