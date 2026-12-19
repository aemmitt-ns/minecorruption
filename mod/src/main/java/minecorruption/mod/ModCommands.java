package minecorruption.mod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * /minecorruption list | flash &lt;pos&gt; &lt;firmware&gt; | secret &lt;pos&gt; &lt;password&gt; | reboot &lt;pos&gt;
 * | open &lt;pos&gt; &lt;players&gt; | disk blank|program &lt;firmware&gt; | drive &lt;pos&gt; lock|unlock|empty|blank|program &lt;firmware&gt; | debug &lt;pos&gt; fresh|live | supply add|remove &lt;pos&gt;, supply list | pack | plots ...
 * For whoever builds the map: needs the same permission level as /setblock.
 */
final class ModCommands {
    private ModCommands() {}

    private static final com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> FIRMWARE =
            SuggestionProviders.serverOnly((server, context, builder) -> {
                FirmwareRegistry.ids().forEach(id -> builder.suggest(id.toString()));
                return builder.buildFuture();
            });

    /**
     * The commands behind the buttons of the dialogs shown to players without the mod. Anyone
     * may run them; each acts only on the dialog that player has open, and does nothing otherwise.
     */
    private static void registerDialogCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("mcterm")
                .executes(context -> terminalLine(context.getSource().getPlayerOrException(), ""))
                .then(Commands.argument("line", StringArgument.greedyString())
                        .executes(context -> terminalLine(context.getSource().getPlayerOrException(), StringArgument.getString(context, "line")))));
        dispatcher.register(Commands.literal("mcdbg")
                .executes(context -> debuggerLine(context.getSource().getPlayerOrException(), ""))
                .then(Commands.argument("line", StringArgument.greedyString())
                        .executes(context -> debuggerLine(context.getSource().getPlayerOrException(), StringArgument.getString(context, "line")))));
        dispatcher.register(Commands.literal("mcreboot").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            BlockPos pos = VanillaUi.target(player, false);
            if (pos != null && player.level().isLoaded(pos) && player.level().getBlockEntity(pos) instanceof ComputerBlockEntity computer) {
                computer.requestReboot(player);     // which shows the terminal again, from the start
            }
            VanillaUi.refresh(player);
            return 1;
        }));
        dispatcher.register(Commands.literal("mcclose").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            BlockPos terminal = VanillaUi.target(player, false);
            Boolean wasDebugger = VanillaUi.close(player);
            if (wasDebugger == null) return 0;
            if (wasDebugger) DebugSessions.close(player);
            else if (terminal != null && player.level().getBlockEntity(terminal) instanceof ComputerBlockEntity computer) computer.closeTerminal(player);
            return 1;
        }));
    }

    private static int terminalLine(ServerPlayer player, String line) {
        BlockPos pos = VanillaUi.target(player, false);
        if (pos != null && player.level().isLoaded(pos) && player.level().getBlockEntity(pos) instanceof ComputerBlockEntity computer) {
            computer.terminalInput(player, line.length() > Net.MAX_LINE ? line.substring(0, Net.MAX_LINE) : line);
        }
        VanillaUi.refresh(player);      // the client is waiting for an answer, whatever happened
        return 1;
    }

    private static int debuggerLine(ServerPlayer player, String line) {
        BlockPos pos = VanillaUi.target(player, true);
        if (pos != null) DebugSessions.input(player, pos, line);
        else VanillaUi.refresh(player);
        return 1;
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        registerDialogCommands(dispatcher);
        dispatcher.register(Commands.literal("minecorruption")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .then(Commands.literal("list").executes(context -> {
                    context.getSource().sendSuccess(() -> Component.literal("Firmware: " + FirmwareRegistry.ids()), false);
                    return FirmwareRegistry.ids().size();
                }))
                .then(Commands.literal("flash")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.argument("firmware", IdentifierArgument.id())
                                        .suggests(FIRMWARE)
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
                .then(Commands.literal("disk")
                        .then(Commands.literal("blank").executes(context -> giveDisk(context, new minecorruption.core.Disk())))
                        .then(Commands.literal("program")
                                .then(Commands.argument("firmware", IdentifierArgument.id()).suggests(FIRMWARE).executes(context -> {
                                    minecorruption.core.Disk disk = programDisk(context);
                                    return disk == null ? 0 : giveDisk(context, disk);
                                }))))
                .then(Commands.literal("drive")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.literal("lock").executes(context -> driveLock(context, true)))
                                .then(Commands.literal("unlock").executes(context -> driveLock(context, false)))
                                .then(Commands.literal("empty").executes(context -> {
                                    ComputerBlockEntity computer = computerAt(context);
                                    if (computer == null) return 0;
                                    computer.setDisk(null);
                                    context.getSource().sendSuccess(() -> Component.literal("Drive emptied."), true);
                                    return 1;
                                }))
                                .then(Commands.literal("blank").executes(context -> {
                                    ComputerBlockEntity computer = computerAt(context);
                                    if (computer == null) return 0;
                                    computer.setDisk(new minecorruption.core.Disk());
                                    context.getSource().sendSuccess(() -> Component.literal("Blank disk put in the drive."), true);
                                    return 1;
                                }))
                                .then(Commands.literal("program")
                                        .then(Commands.argument("firmware", IdentifierArgument.id()).suggests(FIRMWARE).executes(context -> {
                                            ComputerBlockEntity computer = computerAt(context);
                                            minecorruption.core.Disk disk = computer == null ? null : programDisk(context);
                                            if (disk == null) return 0;
                                            computer.setDisk(disk);
                                            context.getSource().sendSuccess(() -> Component.literal("Program disk put in the drive."), true);
                                            return 1;
                                        })))))
                .then(Commands.literal("debug")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.literal("fresh").executes(context -> debugMode(context, false)))
                                .then(Commands.literal("live").executes(context -> debugMode(context, true)))))
                .then(Commands.literal("supply")
                        .then(Commands.literal("add").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(context -> {
                            BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
                            String problem = Supplies.of(context.getSource().getLevel()).add(context.getSource().getLevel(), pos);
                            if (problem != null) {
                                context.getSource().sendFailure(Component.literal(problem));
                                return 0;
                            }
                            context.getSource().sendSuccess(() -> Component.literal("That is now a supply chest: everyone who opens it gets a copy of what is in it. "
                                    + "Sneak while opening it to change what it holds."), true);
                            return 1;
                        })))
                        .then(Commands.literal("remove").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(context -> {
                            boolean was = Supplies.of(context.getSource().getLevel()).remove(context.getSource().getLevel(), BlockPosArgument.getBlockPos(context, "pos"));
                            if (!was) context.getSource().sendFailure(Component.literal("That is not a supply chest."));
                            else context.getSource().sendSuccess(() -> Component.literal("That is an ordinary chest again."), true);
                            return was ? 1 : 0;
                        })))
                        .then(Commands.literal("list").executes(context -> {
                            java.util.Set<BlockPos> all = Supplies.of(context.getSource().getLevel()).all();
                            StringBuilder out = new StringBuilder(all.isEmpty() ? "No supply chests in this dimension." : "Supply chests here:");
                            for (BlockPos pos : all) out.append("\n  ").append(pos.toShortString());
                            context.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
                            return all.size();
                        })))
                .then(Commands.literal("pack").executes(ModCommands::pack))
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
                        .then(Commands.literal("reboot").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(context -> {
                            Plots.Plot plot = Plots.of(context.getSource().getLevel()).at(BlockPosArgument.getBlockPos(context, "pos"));
                            if (plot == null) {
                                context.getSource().sendFailure(Component.literal("There is no plot there."));
                                return 0;
                            }
                            int count = PlotStakeBlock.rebootAll(context.getSource().getLevel(), plot);
                            context.getSource().sendSuccess(() -> Component.literal("Rebooted " + count + " computer(s) in " + plot.ownerName() + "'s plot."), true);
                            return count;
                        })))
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
                .then(Commands.literal("open")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.argument("players", EntityArgument.players()).executes(context -> {
                                    ComputerBlockEntity computer = computerAt(context);
                                    if (computer == null) return 0;
                                    java.util.Collection<ServerPlayer> players = EntityArgument.getPlayers(context, "players");
                                    for (ServerPlayer player : players) computer.openTerminal(player);
                                    return players.size();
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

    /** A program disk made from firmware named in the command, labelled with its name. */
    private static minecorruption.core.Disk programDisk(CommandContext<CommandSourceStack> context) {
        Identifier id = IdentifierArgument.getId(context, "firmware");
        FirmwareRegistry.Entry entry = FirmwareRegistry.get(id);
        if (entry == null) {
            context.getSource().sendFailure(Component.literal("No firmware named " + id + ". Try /minecorruption list."));
            return null;
        }
        try {
            return minecorruption.core.Disk.program(entry.firmware(), entry.arch().addressBits()).label(id.getPath());
        } catch (IllegalArgumentException e) {
            context.getSource().sendFailure(Component.literal(id + " cannot go on a disk: " + e.getMessage()));
            return null;
        }
    }

    private static int giveDisk(CommandContext<CommandSourceStack> context, minecorruption.core.Disk disk) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        net.minecraft.world.item.ItemStack stack = DiskItem.stack(disk);
        if (!player.addItem(stack)) net.minecraft.world.Containers.dropItemStack(player.level(), player.getX(), player.getY(), player.getZ(), stack);
        return 1;
    }

    private static int debugMode(CommandContext<CommandSourceStack> context, boolean live) throws CommandSyntaxException {
        ComputerBlockEntity computer = computerAt(context);
        if (computer == null) return 0;
        computer.setDebugLive(live);
        context.getSource().sendSuccess(() -> Component.literal(live ? "Debuggers on that computer copy it as it stands."
                : "Debuggers on that computer start a new run of its program."), true);
        return 1;
    }

    private static int driveLock(CommandContext<CommandSourceStack> context, boolean locked) throws CommandSyntaxException {
        ComputerBlockEntity computer = computerAt(context);
        if (computer == null) return 0;
        computer.setDriveLocked(locked);
        context.getSource().sendSuccess(() -> Component.literal(locked ? "Drive locked." : "Drive unlocked."), true);
        return 1;
    }

    /** Writes the resource pack for players without the mod into the server's folder, and says how to offer it. */
    private static int pack(CommandContext<CommandSourceStack> context) {
        byte[] bytes = PackClients.bytes();
        if (bytes == null) {
            context.getSource().sendFailure(Component.literal("This build of the mod has no resource pack in it."));
            return 0;
        }
        java.nio.file.Path file = context.getSource().getServer().getServerDirectory().resolve(PackClients.FILE);
        try {
            java.nio.file.Files.write(file, bytes);
        } catch (java.io.IOException e) {
            context.getSource().sendFailure(Component.literal("Could not write " + file + ": " + e.getMessage()));
            return 0;
        }
        boolean offered = PackClients.offered(context.getSource().getServer());
        context.getSource().sendSuccess(() -> Component.literal("Wrote " + file.toAbsolutePath().normalize() + "\n"
                + "Host that file where players can download it, then in server.properties set\n"
                + "  resource-pack=<its address>\n  resource-pack-sha1=" + PackClients.sha1() + "\n"
                + (offered ? "This server is offering this pack now; " + PackClients.count(context.getSource().getServer()) + " player(s) online have loaded it."
                        : "This server is not offering this pack at the moment.")), false);
        return 1;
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
