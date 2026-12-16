package minecorruption.mod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * /minecorruption list | flash &lt;pos&gt; &lt;firmware&gt; | secret &lt;pos&gt; &lt;password&gt; | reboot &lt;pos&gt;.
 * For whoever builds the map: needs the same permission level as /setblock.
 */
final class ModCommands {
    private ModCommands() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("minecorruption")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .then(Commands.literal("list").executes(context -> {
                    context.getSource().sendSuccess(() -> Component.literal("Firmware: " + FirmwareRegistry.ids()), false);
                    return FirmwareRegistry.ids().size();
                }))
                .then(Commands.literal("flash")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.argument("firmware", IdentifierArgument.id())
                                        .suggests(SuggestionProviders.serverOnly((server, context, builder) -> {
                                            FirmwareRegistry.ids().forEach(id -> builder.suggest(id.toString()));
                                            return builder.buildFuture();
                                        }))
                                        .executes(ModCommands::flash))))
                .then(Commands.literal("secret")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.argument("password", StringArgument.greedyString()).executes(context -> {
                                    ComputerBlockEntity computer = computerAt(context);
                                    if (computer == null) return 0;
                                    computer.setSecret(StringArgument.getString(context, "password"));
                                    context.getSource().sendSuccess(() -> Component.literal("Security module password set."), false);
                                    return 1;
                                }))))
                .then(Commands.literal("reboot")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(context -> {
                            ComputerBlockEntity computer = computerAt(context);
                            if (computer == null) return 0;
                            computer.reboot();
                            context.getSource().sendSuccess(() -> Component.literal("Rebooted."), true);
                            return 1;
                        }))));
    }

    private static int flash(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ComputerBlockEntity computer = computerAt(context);
        if (computer == null) return 0;
        Identifier id = IdentifierArgument.getId(context, "firmware");
        if (FirmwareRegistry.get(id) == null) {
            context.getSource().sendFailure(Component.literal("No firmware named " + id + ". Try /minecorruption list."));
            return 0;
        }
        computer.flash(id);
        context.getSource().sendSuccess(() -> Component.literal("Flashed " + id + "."), true);
        return 1;
    }

    private static ComputerBlockEntity computerAt(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
        if (context.getSource().getLevel().getBlockEntity(pos) instanceof ComputerBlockEntity computer) return computer;
        context.getSource().sendFailure(Component.literal("There is no computer at that position."));
        return null;
    }
}
