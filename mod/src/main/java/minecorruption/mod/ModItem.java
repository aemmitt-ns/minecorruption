package minecorruption.mod;

import eu.pb4.polymer.common.api.PolymerCommonUtils;
import eu.pb4.polymer.core.api.item.PolymerItem;
import java.util.List;
import java.util.function.Consumer;
import eu.pb4.polymer.core.api.utils.PolymerClientDecoded;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;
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

        /**
         * A player with the resource pack is sent something that places nothing. Their game would
         * otherwise put the stand-in block down itself the moment they click, and show that (a
         * furnace) until the server's answer arrived; the pack draws the item properly whatever it is.
         * Without the pack the stand-in block is what they will see placed, so guessing it is right.
         */
        @Override public Item getPolymerItem(ItemStack stack, PacketContext context) {
            return ModClients.hasMod(context) ? this : PackClients.hasPack(context) ? net.minecraft.world.item.Items.PAPER : standIn;
        }
        @Override public boolean canSyncRawToClient(PacketContext context) { return ModClients.hasMod(context); }

        /** Our own picture for a player who took the resource pack; otherwise the stand-in's, since they have no other. */
        @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
            return ModItem.model(stack, standIn, context);
        }

        /** A client with the mod is sent the item itself; anything else it would draw, and place, would be the stand-in. */
        @Override public ItemStack getPolymerItemStack(ItemStack stack, TooltipFlag tooltip, PacketContext context, HolderLookup.Provider lookup) {
            if (!ModClients.hasMod(context)) return PolymerItem.super.getPolymerItemStack(stack, tooltip, context, lookup);
            if (!stack.has(DataComponents.BLOCK_ENTITY_DATA) || mayRead(stack, context)) return stack;
            // someone carrying another player's computer: their client gets the item, not what is inside it
            ItemStack shown = stack.copy();
            shown.remove(DataComponents.BLOCK_ENTITY_DATA);
            shown.set(DataComponents.LORE, new ItemLore(List.of(CARRIES)));
            return shown;
        }

        @Override public void modifyBasePolymerItemStack(ItemStack out, ItemStack original, PacketContext context, HolderLookup.Provider lookup) {
            out.set(DataComponents.ITEM_NAME, Component.literal(name));
            if (original.has(DataComponents.BLOCK_ENTITY_DATA)) {
                out.remove(DataComponents.BLOCK_ENTITY_DATA);       // a block entity this client has never heard of
                out.set(DataComponents.LORE, new ItemLore(List.of(CARRIES)));
            }
        }

        /** The block's contents travel in the item (see ComputerBlockEntity.asItem); say so. */
        @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
            if (stack.has(DataComponents.BLOCK_ENTITY_DATA)) lines.accept(CARRIES);
        }

        private static final Component CARRIES = Component.literal("Holds a program").withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY));

        /** Only the owner of what is inside, or an operator, is sent it: the source is theirs to read and nobody else's. */
        private static boolean mayRead(ItemStack stack, PacketContext context) {
            ServerPlayer player = PolymerCommonUtils.getPlayer(context);
            if (player == null) return false;
            if (player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) return true;
            return player.getUUID().toString().equals(stack.get(DataComponents.BLOCK_ENTITY_DATA).getUnsafe().getStringOr("owner", ""));
        }
    }
}
