package minecorruption.mod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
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
                .then(Commands.literal("plots")
                        .then(Commands.literal("list").executes(context -> {
                            StringBuilder out = new StringBuilder("Plots here (limit " + Plots.limit(context.getSource().getServer()) + " each):");
                            java.util.List<Plots.Plot> plots = Plots.of(context.getSource().getLevel()).all();
                            for (Plots.Plot plot : plots) {
                                out.append("\n  ").append(plot.ownerName()).append(" at ").append(plot.stake().toShortString());
                            }
                            String text = plots.isEmpty() ? "No plots in this dimension." : out.toString();
                            context.getSource().sendSuccess(() -> Component.literal(text), false);
                            return plots.size();
                        }))
                        .then(Commands.literal("remove").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(context -> {
                            Plots.Plot plot = Plots.of(context.getSource().getLevel()).at(BlockPosArgument.getBlockPos(context, "pos"));
                            if (plot == null) {
                                context.getSource().sendFailure(Component.literal("There is no plot there."));
                                return 0;
                            }
                            // removing the stake releases the plot; if the stake is somehow gone, release it directly
                            if (!context.getSource().getLevel().destroyBlock(plot.stake(), false)) Plots.of(context.getSource().getLevel()).release(plot.stake());
                            Plots.of(context.getSource().getLevel()).release(plot.stake());
                            context.getSource().sendSuccess(() -> Component.literal("Removed " + plot.ownerName() + "'s plot."), true);
                            return 1;
                        })))
                        .then(Commands.literal("limit").then(Commands.argument("count", IntegerArgument.integer(0)).executes(context -> {
                            int count = IntegerArgument.getInteger(context, "count");
                            Plots.setLimit(context.getSource().getServer(), count);
                            context.getSource().sendSuccess(() -> Component.literal("Each player may now hold " + count + " plot(s)."), true);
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
