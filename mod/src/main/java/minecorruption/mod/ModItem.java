package minecorruption.mod;

import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.utils.PolymerClientDecoded;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * Our items, as seen by a client without the mod: a vanilla item standing in for each,
 * carrying the proper name. A client with the mod turns it back into the real item.
 */
public final class ModItem {
    private ModItem() {}

    /** A plain item. */
    public static final class Simple extends Item implements PolymerItem, PolymerClientDecoded {
        private final Item standIn;
        private final String name;

        public Simple(Properties properties, Item standIn, String name) {
            super(properties);
            this.standIn = standIn;
            this.name = name;
        }

        @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return standIn; }
        @Override public boolean canSyncRawToClient(PacketContext context) { return ModClients.hasMod(context); }

        @Override public void modifyBasePolymerItemStack(ItemStack out, ItemStack original, PacketContext context, HolderLookup.Provider lookup) {
            out.set(DataComponents.ITEM_NAME, Component.literal(name));
        }
    }

    /** An item that places one of our blocks. */
    public static final class ForBlock extends BlockItem implements PolymerItem, PolymerClientDecoded {
        private final Item standIn;
        private final String name;

        public ForBlock(Block block, Properties properties, Item standIn, String name) {
            super(block, properties);
            this.standIn = standIn;
            this.name = name;
        }

        @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return standIn; }
        @Override public boolean canSyncRawToClient(PacketContext context) { return ModClients.hasMod(context); }

        @Override public void modifyBasePolymerItemStack(ItemStack out, ItemStack original, PacketContext context, HolderLookup.Provider lookup) {
            out.set(DataComponents.ITEM_NAME, Component.literal(name));
        }
    }
}
