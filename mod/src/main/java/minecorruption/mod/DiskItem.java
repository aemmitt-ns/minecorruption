package minecorruption.mod;

import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.utils.PolymerClientDecoded;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import minecorruption.core.Disk;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;

/**
 * A disk, as an item. Its bytes and write-protect tab are kept in the item's custom
 * data; its label is the item's name, so an anvil can relabel it. A client without
 * the mod sees a music disc, with the same description as lore.
 */
public final class DiskItem extends Item implements PolymerItem, PolymerClientDecoded {
    private static final String BYTES = "minecorruption_disk", PROTECTED = "minecorruption_protected";

    public DiskItem(Properties properties) {
        super(properties);
    }

    /** What is on a disk item. An item never written to is a blank disk. */
    public static Disk read(ItemStack stack) {
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = custom == null ? new CompoundTag() : custom.copyTag();
        byte[] bytes = tag.getByteArray(BYTES).orElse(new byte[0]);
        Disk disk = new Disk(bytes.length > Disk.SIZE ? Arrays.copyOf(bytes, Disk.SIZE) : bytes);
        Component name = stack.get(DataComponents.CUSTOM_NAME);
        return disk.label(name == null ? "" : name.getString()).writeProtected(tag.getBooleanOr(PROTECTED, false));
    }

    public static ItemStack stack(Disk disk) {
        ItemStack stack = new ItemStack(ModContent.DISK);
        write(stack, disk);
        return stack;
    }

    public static void write(ItemStack stack, Disk disk) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putByteArray(BYTES, Arrays.copyOf(disk.data(), disk.used()));
            tag.putBoolean(PROTECTED, disk.writeProtected());
        });
        if (disk.label().isEmpty()) stack.remove(DataComponents.CUSTOM_NAME);
        else stack.set(DataComponents.CUSTOM_NAME, Component.literal(disk.label()));
    }

    /** Sneak and use a disk in the air to flick its write-protect tab. */
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) {
            ItemStack stack = player.getItemInHand(hand);
            Disk disk = read(stack);
            disk.writeProtected(!disk.writeProtected());
            write(stack, disk);
            sp.sendOverlayMessage(Component.literal(disk.writeProtected() ? "Disk write-protected." : "Disk can be written to again."));
        }
        return InteractionResult.SUCCESS;
    }

    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return ModClients.hasMod(context) ? this : Items.MUSIC_DISC_13; }
    @Override public boolean canSyncRawToClient(PacketContext context) { return ModClients.hasMod(context); }

    @Override public net.minecraft.resources.Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return ModItem.model(stack, Items.MUSIC_DISC_13, context);
    }

    /** A client with the mod is sent the disk itself, and writes the tooltip below from it. */
    @Override public ItemStack getPolymerItemStack(ItemStack stack, TooltipFlag tooltip, PacketContext context, HolderLookup.Provider lookup) {
        return ModClients.hasMod(context) ? stack : PolymerItem.super.getPolymerItemStack(stack, tooltip, context, lookup);
    }

    @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
            java.util.function.Consumer<Component> lines, TooltipFlag flag) {
        describe(read(stack)).forEach(lines);
    }

    private static List<Component> describe(Disk disk) {
        List<Component> lines = new ArrayList<>();
        lines.add(line(disk.used() == 0 ? "Blank" : disk.used() + " of " + Disk.SIZE + " bytes used"));
        if (disk.writeProtected()) lines.add(line("Write-protected"));
        return lines;
    }

    @Override public void modifyBasePolymerItemStack(ItemStack out, ItemStack original, PacketContext context, HolderLookup.Provider lookup) {
        out.set(DataComponents.ITEM_NAME, Component.literal("Disk"));
        out.remove(DataComponents.JUKEBOX_PLAYABLE);        // it stands in for a music disc, but it is not one
        out.remove(DataComponents.CUSTOM_DATA);             // the client has no use for the contents
        out.set(DataComponents.LORE, new ItemLore(describe(read(original))));
    }

    private static Component line(String text) {
        return Component.literal(text).withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY));
    }
}
