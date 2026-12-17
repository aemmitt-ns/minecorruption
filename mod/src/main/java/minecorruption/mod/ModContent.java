package minecorruption.mod;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Everything the mod adds to the game's registries. */
public final class ModContent {
    private static final ResourceKey<Block> COMPUTER_KEY = ResourceKey.create(Registries.BLOCK, Minecorruption.id("computer"));
    private static final ResourceKey<Item> COMPUTER_ITEM_KEY = ResourceKey.create(Registries.ITEM, Minecorruption.id("computer"));
    private static final ResourceKey<Item> DEBUGGER_KEY = ResourceKey.create(Registries.ITEM, Minecorruption.id("debugger"));

    public static final Block COMPUTER = Registry.register(BuiltInRegistries.BLOCK, COMPUTER_KEY,
            new ComputerBlock(BlockBehaviour.Properties.of().strength(3.5f)
                    .lightLevel(state -> state.getValue(ComputerBlock.POWERED) ? 7 : 0)
                    // Not a conductor: a signal arriving at one face must reach the firmware and nothing
                    // else. An ordinary solid block would pass it on to whatever touches its other faces.
                    .isRedstoneConductor((state, level, pos) -> false).setId(COMPUTER_KEY)));

    public static final Item COMPUTER_ITEM = Registry.register(BuiltInRegistries.ITEM, COMPUTER_ITEM_KEY,
            new ModItem.ForBlock(COMPUTER, new Item.Properties().setId(COMPUTER_ITEM_KEY).useBlockDescriptionPrefix(), Items.BLAST_FURNACE, "Lock Computer"));

    /** Held while clicking a computer to open a debugger on a private copy of it. */
    public static final Item DEBUGGER = Registry.register(BuiltInRegistries.ITEM, DEBUGGER_KEY,
            new ModItem.Simple(new Item.Properties().setId(DEBUGGER_KEY).stacksTo(1), Items.RECOVERY_COMPASS, "Debugger"));

    private static final ResourceKey<Item> PROGRAMMER_KEY = ResourceKey.create(Registries.ITEM, Minecorruption.id("programmer"));

    /** Held while clicking a computer you own to open its program in the editor. */
    public static final Item PROGRAMMER = Registry.register(BuiltInRegistries.ITEM, PROGRAMMER_KEY,
            new ModItem.Simple(new Item.Properties().setId(PROGRAMMER_KEY).stacksTo(1), Items.CLOCK, "Programmer"));

    private static final ResourceKey<Item> DISK_KEY = ResourceKey.create(Registries.ITEM, Minecorruption.id("disk"));

    /** Goes in a computer's drive: carries a program or data from one computer to another. */
    public static final Item DISK = Registry.register(BuiltInRegistries.ITEM, DISK_KEY,
            new DiskItem(new Item.Properties().setId(DISK_KEY).stacksTo(1)));

    private static final ResourceKey<Block> PLOT_STAKE_KEY = ResourceKey.create(Registries.BLOCK, Minecorruption.id("plot_stake"));
    private static final ResourceKey<Item> PLOT_STAKE_ITEM_KEY = ResourceKey.create(Registries.ITEM, Minecorruption.id("plot_stake"));

    /** Planted in the ground to claim the plot around it. */
    public static final Block PLOT_STAKE = Registry.register(BuiltInRegistries.BLOCK, PLOT_STAKE_KEY,
            new PlotStakeBlock(BlockBehaviour.Properties.of().strength(1.0f).noOcclusion().setId(PLOT_STAKE_KEY)));

    public static final Item PLOT_STAKE_ITEM = Registry.register(BuiltInRegistries.ITEM, PLOT_STAKE_ITEM_KEY,
            new ModItem.ForBlock(PLOT_STAKE, new Item.Properties().setId(PLOT_STAKE_ITEM_KEY).useBlockDescriptionPrefix(), Items.END_ROD, "Plot Stake"));

    public static final BlockEntityType<ComputerBlockEntity> COMPUTER_ENTITY = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE, Minecorruption.id("computer"),
            FabricBlockEntityTypeBuilder.create(ComputerBlockEntity::new, COMPUTER).build());

    private ModContent() {}

    static void init() {
        // a client without the mod has no use for our block entity's data, and would not know its type
        PolymerBlockUtils.registerBlockEntity(COMPUTER_ENTITY);
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.REDSTONE_BLOCKS).register(output -> {
            output.accept(COMPUTER_ITEM);
            output.accept(DEBUGGER);
            output.accept(PROGRAMMER);
            output.accept(DISK);
            output.accept(PLOT_STAKE_ITEM);
        });
    }
}
