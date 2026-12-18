package minecorruption.mod;

import eu.pb4.polymer.core.api.block.PolymerBlock;
import eu.pb4.polymer.core.api.utils.PolymerClientDecoded;
import java.util.Locale;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The computer. Click it to use its terminal; click it holding a debugger to analyse a copy,
 * or holding a programmer (if it is yours) to write its program.
 * Every face both reads and emits redstone, under the firmware's control.
 */
public final class ComputerBlock extends Block implements EntityBlock, PolymerBlock, PolymerClientDecoded {
    /** The way the screen faces. */
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

    /** What the screen shows. */
    public enum Screen implements StringRepresentable {
        IDLE, PROMPT, FAULT;

        @Override public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Screen> SCREEN = EnumProperty.create("screen", Screen.class);
    /** True while any face is emitting a redstone signal: lights the indicator and makes the block glow. */
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    public ComputerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(SCREEN, Screen.IDLE).setValue(POWERED, false));
    }

    /**
     * What each kind of client is sent. One with the mod: the real block, untouched. One without
     * the mod that took the server's resource pack: a note block in a state the game never
     * otherwise distinguishes, which the pack draws as this computer (see {@link #packState}).
     * Anyone else: a blast furnace facing the same way, lit while the computer is emitting a
     * signal. All three are something you click.
     */
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        if (ModClients.hasMod(context)) return state;
        if (PackClients.hasPack(context)) return packState(state);
        return Blocks.BLAST_FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, state.getValue(FACING))
                .setValue(AbstractFurnaceBlock.LIT, state.getValue(POWERED));
    }

    /** The instrument a note block takes on under a player's head: the rarest there is, and here the mark of a computer. */
    public static final NoteBlockInstrument PACK_INSTRUMENT = NoteBlockInstrument.CUSTOM_HEAD;

    /**
     * The note block state that stands for a computer state, for players with the resource pack.
     * All note blocks look alike in the plain game, so the pack can redraw a few of their 1350
     * states without changing any real note block: those with the custom-head instrument and
     * notes 1 to 12, one for each way a computer can face and what its screen shows; "powered"
     * is the computer's signal light. tools/gen_textures.py writes the pack's side of this.
     */
    public static BlockState packState(BlockState state) {
        int note = 1 + state.getValue(FACING).get2DDataValue() * Screen.values().length + state.getValue(SCREEN).ordinal();
        return Blocks.NOTE_BLOCK.defaultBlockState().setValue(NoteBlock.INSTRUMENT, PACK_INSTRUMENT)
                .setValue(NoteBlock.NOTE, note).setValue(NoteBlock.POWERED, state.getValue(POWERED));
    }

    @Override public boolean canSyncRawToClient(PacketContext context) {
        return ModClients.hasMod(context);
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SCREEN, POWERED);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /** Whoever places a computer owns it: only they (or an operator) can reprogram it or read its source. */
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof ComputerBlockEntity computer) {
            // one that was picked up with its program in it comes back with its owner too
            if (computer.owner() == null) computer.claim(player.getUUID());
        }
    }

    /** A computer that holds anything drops as an item with all of it inside, whatever broke it. */
    @Override protected java.util.List<ItemStack> getDrops(BlockState state, net.minecraft.world.level.storage.loot.LootParams.Builder params) {
        if (params.getOptionalParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY) instanceof ComputerBlockEntity computer
                && computer.hasContents()) {
            return java.util.List.of(computer.asItem());
        }
        return super.getDrops(state, params);
    }

    /** Breaking a block in creative mode drops nothing, which would throw a program away: drop this one anyway. */
    @Override public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.preventsBlockDrops() && level.getBlockEntity(pos) instanceof ComputerBlockEntity computer && computer.hasContents()) {
            popResource(level, pos, computer.asItem());
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ComputerBlockEntity(pos, state);
    }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != ModContent.COMPUTER_ENTITY) return null;
        return (l, pos, s, entity) -> ((ComputerBlockEntity) entity).serverTick();
    }

    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        boolean debugger = stack.is(ModContent.DEBUGGER), programmer = stack.is(ModContent.PROGRAMMER), disk = stack.is(ModContent.DISK);
        if (!debugger && !programmer && !disk) return InteractionResult.TRY_WITH_EMPTY_HAND;
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof ComputerBlockEntity computer) {
            if (disk) computer.insertDisk(sp, hand);
            else if (debugger) DebugSessions.open(sp, computer);
            else computer.openEditor(sp);
        }
        return InteractionResult.SUCCESS;
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof ComputerBlockEntity computer) {
            if (sp.isShiftKeyDown()) computer.ejectDisk(sp);       // sneaking, empty-handed: take the disk out
            else computer.openTerminal(sp);
        }
        return InteractionResult.SUCCESS;
    }

    // ---- redstone -----------------------------------------------------------

    @Override protected boolean isSignalSource(BlockState state) {
        return true;
    }

    /** {@code direction} points from the asking neighbour towards us, so the face involved is the opposite one. */
    @Override protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return level.getBlockEntity(pos) instanceof ComputerBlockEntity computer ? computer.output(direction.getOpposite()) : 0;
    }

    /**
     * The same signal, as strong power: a solid block against a face is powered by it, the way
     * a block is by a lever on it or a repeater pointing into it. Without this a computer
     * standing on a floor could never reach anything through the floor.
     */
    @Override protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return getSignal(state, level, pos, direction);
    }

    /** A face powers the block against it, so when a computer goes, what touched those blocks has to look again. */
    @Override protected void affectNeighborsAfterRemoval(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        for (Direction side : Direction.values()) level.updateNeighborsAt(pos.relative(side), this, null);
    }

    @Override protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean movedByPiston) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof ComputerBlockEntity computer) computer.refreshInputs();
        // A client drawing this as a note block re-guesses the note block's instrument whenever
        // the block above or below changes. Say again what it should look like.
        if (level instanceof net.minecraft.server.level.ServerLevel server) server.getChunkSource().blockChanged(pos);
    }

    /** World direction of one of the machine's faces (see RedstonePort), for a block facing {@code facing}. */
    static Direction faceDirection(Direction facing, int face) {
        return switch (face) {
            case 0 -> facing;                          // front
            case 1 -> facing.getOpposite();            // back
            case 2 -> facing.getClockWise();           // left, as seen by someone looking at the screen
            case 3 -> facing.getCounterClockWise();    // right
            case 4 -> Direction.UP;
            default -> Direction.DOWN;
        };
    }
}
