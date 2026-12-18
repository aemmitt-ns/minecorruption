package minecorruption.mod;

import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.utils.PolymerClientDecoded;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/**
 * Our items, as seen by a client without the mod: a vanilla item standing in for each,
 * carrying the proper name. A client with the mod is sent the real item.
 */
public final class ModItem {
    private ModItem() {}

    static Identifier model(ItemStack stack, Item standIn, PacketContext context) {
        return (PackClients.hasPack(context) ? stack.getItem() : standIn).components().get(DataComponents.ITEM_MODEL);
    }

    /** A plain item. */
    public static final class Simple extends Item implements PolymerItem, PolymerClientDecoded {
        private final Item standIn;
        private final String name;

        public Simple(Properties properties, Item standIn, String name) {
            super(properties);
            this.standIn = standIn;
            this.name = name;
        }

        @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return ModClients.hasMod(context) ? this : standIn; }
        @Override public boolean canSyncRawToClient(PacketContext context) { return ModClients.hasMod(context); }

        /** Our own picture for a player who took the resource pack; otherwise the stand-in's, since they have no other. */
        @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
            return ModItem.model(stack, standIn, context);
        }

        /** A client with the mod is sent the item itself; anything else it would draw, and place, would be the stand-in. */
        @Override public ItemStack getPolymerItemStack(ItemStack stack, TooltipFlag tooltip, PacketContext context, HolderLookup.Provider lookup) {
            return ModClients.hasMod(context) ? stack : PolymerItem.super.getPolymerItemStack(stack, tooltip, context, lookup);
        }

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

        @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return ModClients.hasMod(context) ? this : standIn; }
        @Override public boolean canSyncRawToClient(PacketContext context) { return ModClients.hasMod(context); }

        /** Our own picture for a player who took the resource pack; otherwise the stand-in's, since they have no other. */
        @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
            return ModItem.model(stack, standIn, context);
        }

        /** A client with the mod is sent the item itself; anything else it would draw, and place, would be the stand-in. */
        @Override public ItemStack getPolymerItemStack(ItemStack stack, TooltipFlag tooltip, PacketContext context, HolderLookup.Provider lookup) {
            return ModClients.hasMod(context) ? stack : PolymerItem.super.getPolymerItemStack(stack, tooltip, context, lookup);
        }

        @Override public void modifyBasePolymerItemStack(ItemStack out, ItemStack original, PacketContext context, HolderLookup.Provider lookup) {
            out.set(DataComponents.ITEM_NAME, Component.literal(name));
        }
    }
}
