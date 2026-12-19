package minecorruption.mod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Supply chests: containers an operator has marked so that they never run out. A player who
 * opens one gets a fresh copy of what is in it to take from; the chest itself is not touched.
 * It is how a server hands every arrival a computer, a debugger, a programmer and a stake.
 * <p>
 * What the chest holds is up to whoever filled it. To change that, an operator sneaks while
 * opening it, which opens the real chest.
 */
public final class Supplies extends SavedData {
    private static final Codec<Supplies> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.listOf().fieldOf("chests").forGetter(s -> List.copyOf(s.chests))).apply(i, Supplies::new));
    private static final SavedDataType<Supplies> TYPE = new SavedDataType<>(Minecorruption.id("supplies"), Supplies::new, CODEC, null);

    private final Set<BlockPos> chests = new LinkedHashSet<>();

    private Supplies() {}

    private Supplies(List<BlockPos> chests) {
        this.chests.addAll(chests);
    }

    public static Supplies of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public Set<BlockPos> all() {
        return chests;
    }

    public boolean contains(BlockPos pos) {
        return chests.contains(pos);
    }

    /**
     * What an operator gets in an empty chest they mark: the mod's own things, then enough redstone
     * parts and plain building blocks to make a challenge without going mining. One chest's worth.
     */
    static List<ItemStack> starterKit() {
        List<ItemStack> kit = new ArrayList<>(List.of(new ItemStack(ModContent.COMPUTER_ITEM, 8), new ItemStack(ModContent.DEBUGGER),
                new ItemStack(ModContent.PROGRAMMER), new ItemStack(ModContent.PLOT_STAKE_ITEM), new ItemStack(ModContent.DISK), new ItemStack(ModContent.DISK)));
        Object[][] vanilla = {
                {Items.REDSTONE, 64}, {Items.REPEATER, 16}, {Items.COMPARATOR, 8}, {Items.REDSTONE_TORCH, 16}, {Items.REDSTONE_BLOCK, 8},
                {Items.LEVER, 8}, {Items.STONE_BUTTON, 8}, {Items.STONE_PRESSURE_PLATE, 8}, {Items.IRON_DOOR, 4}, {Items.IRON_TRAPDOOR, 4},
                {Items.REDSTONE_LAMP, 16}, {Items.PISTON, 8}, {Items.STICKY_PISTON, 8}, {Items.OBSERVER, 8},
                {Items.SMOOTH_STONE, 64}, {Items.STONE_BRICKS, 64}, {Items.OAK_PLANKS, 64}, {Items.GLASS, 64},
                {Items.TORCH, 32}, {Items.LADDER, 32}, {Items.OAK_SIGN, 8}};
        for (Object[] entry : vanilla) kit.add(new ItemStack((net.minecraft.world.item.Item) entry[0], (Integer) entry[1]));
        return kit;         // 27 stacks: exactly a single chest
    }

    /** The container at a position (both halves of a double chest as one), or null. */
    static Container containerAt(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock chest) return ChestBlock.getContainer(chest, state, level, pos, true);
        return level.getBlockEntity(pos) instanceof Container container ? container : null;
    }

    /** Marks the container at a position (and the other half, if it is a double chest). Null on success, else why not. */
    String add(ServerLevel level, BlockPos pos) {
        Container container = containerAt(level, pos);
        if (container == null) return "There is no chest or other container at that position.";
        if (container.getContainerSize() != 27 && container.getContainerSize() != 54) return "Only chests, barrels and the like (27 or 54 slots) can be supply chests.";
        if (container.isEmpty()) {
            List<ItemStack> kit = starterKit();
            for (int slot = 0; slot < kit.size(); slot++) container.setItem(slot, kit.get(slot).copy());
        }
        chests.add(pos.immutable());
        BlockPos other = otherHalf(level, pos);
        if (other != null) chests.add(other);
        setDirty();
        return null;
    }

    boolean remove(ServerLevel level, BlockPos pos) {
        BlockPos other = otherHalf(level, pos);
        boolean was = chests.remove(pos) | (other != null && chests.remove(other));
        if (was) setDirty();
        return was;
    }

    private static BlockPos otherHalf(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
        return pos.relative(ChestBlock.getConnectedDirection(state));
    }

    /** Registered before plot protection, so that a supply chest in someone's plot is still open to all. */
    static void init() {
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) ->
                !(world instanceof ServerLevel level) || !of(level).contains(pos)
                        || player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));     // only an operator may break one
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !(world instanceof ServerLevel level)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            Supplies supplies = of(level);
            if (!supplies.contains(pos)) return InteractionResult.PASS;
            Container real = containerAt(level, pos);
            if (real == null) {                         // the chest has gone: forget it
                supplies.chests.remove(pos);
                supplies.setDirty();
                return InteractionResult.PASS;
            }
            boolean operator = sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
            if (sp.isSecondaryUseActive()) {
                // sneaking: an operator gets the real chest, to change what it hands out; anyone else, nothing
                return operator ? InteractionResult.PASS : InteractionResult.FAIL;
            }
            SimpleContainer copy = new SimpleContainer(real.getContainerSize());
            for (int slot = 0; slot < real.getContainerSize(); slot++) copy.setItem(slot, real.getItem(slot).copy());
            boolean big = real.getContainerSize() == 54;
            sp.openMenu(new SimpleMenuProvider((id, inventory, p) -> big ? ChestMenu.sixRows(id, inventory, copy) : ChestMenu.threeRows(id, inventory, copy),
                    Component.literal("Supplies: take what you need")));
            return InteractionResult.SUCCESS;
        });
    }
}
