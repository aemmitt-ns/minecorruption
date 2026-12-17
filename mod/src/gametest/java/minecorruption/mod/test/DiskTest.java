package minecorruption.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.charset.StandardCharsets;
import minecorruption.core.Disk;
import minecorruption.core.Machine;
import minecorruption.mod.ComputerBlockEntity;
import minecorruption.mod.DiskItem;
import minecorruption.mod.ModContent;
import minecorruption.mod.client.EditorScreen;
import minecorruption.mod.client.TerminalScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

/**
 * Disks: a note written at one computer is carried by hand to another; a program written in
 * the editor goes onto a disk and is run by the loader; and a disk in a drive is saved with the world.
 */
public class DiskTest implements FabricClientGameTest {
    private static final BlockPos NOTEPAD = new BlockPos(0, 200, 3), LOADER = new BlockPos(2, 200, 3);

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Tests.skip(this)) return;
        TestInput input = ctx.getInput();
        TestSingleplayerContext world = ctx.worldBuilder().create();
        TestServerContext server = world.getServer();
        server.runCommand("fill -4 199 -3 6 199 7 minecraft:smooth_stone");
        server.runCommand("tp @p 0.5 200 0.5 0 10");
        server.runCommand("setblock 0 200 3 minecorruption:computer[facing=north]");
        server.runCommand("setblock 2 200 3 minecorruption:computer[facing=north]");
        server.runCommand("minecorruption flash 0 200 3 minecorruption:notes");
        server.runCommand("minecorruption flash 2 200 3 minecorruption:boot");
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:disk");
        server.runCommand("time set noon");
        ctx.waitTicks(40);
        world.getConnection().waitForChunksRender();
        input.resizeWindow(1280, 720);

        // a client with the mod holds a real disk, described on its tooltip
        String held = tooltip(ctx);
        check(held.startsWith("Disk") && held.contains("Blank"), "a new disk should be named and say it is blank: " + held);
        ctx.takeScreenshot("d1-disk-in-hand");

        // into the notepad's drive
        check(log(server, NOTEPAD).contains("No disk in the drive"), "the notepad should ask for a disk: " + log(server, NOTEPAD));
        use(ctx, input, NOTEPAD);
        check(server.computeOnServer(s -> computer(s, NOTEPAD).disk() != null), "using a disk on a computer should put it in the drive");
        check(hand(server).isEmpty(), "and take it out of the hand");

        // write a note through the real terminal
        use(ctx, input, NOTEPAD);
        ctx.waitForScreen(TerminalScreen.class);
        input.pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(10);
        input.typeChars("meet at the mine");
        input.pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(10);
        check(log(server, NOTEPAD).contains("Saved."), "the note should be saved to the disk: " + log(server, NOTEPAD));
        ctx.takeScreenshot("d2-notepad");

        // the terminal's Eject button hands the disk back
        int gui = ctx.computeOnClient(c -> c.getWindow().getGuiScale());
        int[] eject = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).buttonPosition("Eject disk"));
        input.setCursorPos(eject[0] * gui, eject[1] * gui);
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(5);
        input.pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);
        check(server.computeOnServer(s -> computer(s, NOTEPAD).disk() == null), "Eject should empty the drive");
        String note = server.computeOnServer(s -> new String(DiskItem.read(player(s).getMainHandItem()).data(), 0, 16, StandardCharsets.ISO_8859_1));
        check(note.equals("meet at the mine"), "the disk in hand should carry the note, has: " + note);
        held = tooltip(ctx);
        check(held.contains("16 of 4096"), "the tooltip should say how full the disk is: " + held);

        // sneak and use it in the air: the write-protect tab
        input.lookAt(new BlockPos(0, 230, 0));
        ctx.waitTicks(2);
        input.holdKey(options -> options.keyShift);
        ctx.waitTicks(3);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(3);
        check(server.computeOnServer(s -> DiskItem.read(player(s).getMainHandItem()).writeProtected()), "sneak-use should write-protect the disk");
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(3);
        check(!server.computeOnServer(s -> DiskItem.read(player(s).getMainHandItem()).writeProtected()), "and again should undo it");
        input.releaseKey(options -> options.keyShift);
        ctx.waitTicks(3);

        // back in, then out again by sneaking with an empty hand
        use(ctx, input, NOTEPAD);
        check(hand(server).isEmpty(), "the disk should go back in");
        input.holdKey(options -> options.keyShift);
        ctx.waitTicks(3);
        use(ctx, input, NOTEPAD);
        input.releaseKey(options -> options.keyShift);
        ctx.waitTicks(3);
        check(hand(server).is(ModContent.DISK) && ctx.computeOnClient(c -> c.gui.screen() == null),
                "sneaking and using the computer empty-handed should take the disk out, and not open the terminal");

        // the editor writes its program onto the disk in the drive
        server.runOnServer(s -> computer(s, NOTEPAD).claim(player(s).getUUID()));
        use(ctx, input, NOTEPAD);
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:programmer");
        ctx.waitTicks(3);
        use(ctx, input, NOTEPAD);
        ctx.waitForScreen(EditorScreen.class);
        ctx.waitTicks(5);
        click(ctx, input, "To disk");
        ctx.waitTicks(15);
        String status = ctx.computeOnClient(c -> ((EditorScreen) c.gui.screen()).status());
        check(status.startsWith("Wrote"), "To disk should write the program: " + status);
        ctx.takeScreenshot("d3-editor-to-disk");
        check(server.computeOnServer(s -> computer(s, NOTEPAD).title()).equals("minecorruption:notes"), "writing a disk must not reprogram the computer itself");
        click(ctx, input, "Close");
        ctx.waitTicks(5);
        Disk written = server.computeOnServer(s -> computer(s, NOTEPAD).disk().copy());
        check(written.data()[0] == 'M' && written.data()[1] == 'C', "the disk should now be a program disk");

        // carry it to the loader, which runs it
        server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
        ctx.waitTicks(3);
        input.holdKey(options -> options.keyShift);
        ctx.waitTicks(3);
        use(ctx, input, NOTEPAD);
        input.releaseKey(options -> options.keyShift);
        ctx.waitTicks(3);
        check(log(server, LOADER).contains("Put a program disk in the drive."), "the loader should be waiting: " + log(server, LOADER));
        use(ctx, input, LOADER);
        ctx.waitTicks(10);
        // (the editor opened on the notepad's own program, so that is what went onto the disk)
        check(log(server, LOADER).contains("Running the disk.") && log(server, LOADER).contains("NOTEPAD"),
                "the loader should run the program from the disk: " + log(server, LOADER));
        check(server.computeOnServer(s -> computer(s, LOADER).title()).equals("minecorruption:boot"), "the loader itself is still what is installed");
        ctx.takeScreenshot("d4-loader-ran-disk");

        // an operator can put disks in drives directly, and lock a drive
        server.runCommand("minecorruption drive 0 200 3 program minecorruption:door");
        server.runCommand("minecorruption drive 0 200 3 lock");
        check(server.computeOnServer(s -> computer(s, NOTEPAD).disk().label()).equals("door"), "the command should put a labelled program disk in the drive");

        // a disk in a drive is saved with the world
        world.close();
        world = world.getWorldSave().open();
        server = world.getServer();
        ctx.waitTicks(40);
        check(server.computeOnServer(s -> computer(s, LOADER).disk()).equals(written), "the loader's disk should survive a reload");
        check(server.computeOnServer(s -> computer(s, NOTEPAD).disk().label()).equals("door"), "and so should the other, label and all");
        check(server.computeOnServer(s -> computer(s, LOADER).machine().state()) == Machine.State.WAITING_INPUT, "with the machine as it was");

        // breaking a computer drops its disk
        server.runCommand("setblock 2 200 3 minecraft:air destroy");
        ctx.waitTicks(10);
        int dropped = server.computeOnServer(s -> s.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(LOADER).inflate(3), e -> e.getItem().is(ModContent.DISK)).size());
        check(dropped == 1, "a broken computer should drop its disk, found " + dropped);
        input.resizeWindow(854, 480);
        world.close();
    }

    /** Every line of the held item's tooltip, as the player would read it. */
    private static String tooltip(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> {
            StringBuilder all = new StringBuilder();
            for (net.minecraft.network.chat.Component line : c.player.getMainHandItem().getTooltipLines(
                    net.minecraft.world.item.Item.TooltipContext.of(c.level), c.player, net.minecraft.world.item.TooltipFlag.NORMAL)) {
                all.append(line.getString()).append(" / ");
            }
            return all.toString();
        });
    }

    private static void use(ClientGameTestContext ctx, TestInput input, BlockPos pos) {
        input.lookAt(pos);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(5);
    }

    private static void click(ClientGameTestContext ctx, TestInput input, String button) {
        int[] at = ctx.computeOnClient(c -> ((EditorScreen) c.gui.screen()).buttonPosition(button));
        int gui = ctx.computeOnClient(c -> c.getWindow().getGuiScale());
        input.setCursorPos(at[0] * gui, at[1] * gui);
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(2);
    }

    private static net.minecraft.server.level.ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0);
    }

    private static ItemStack hand(TestServerContext server) {
        return server.computeOnServer(s -> player(s).getMainHandItem().copy());
    }

    private static String log(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> computer(s, pos).terminalText());
    }

    private static ComputerBlockEntity computer(MinecraftServer server, BlockPos pos) {
        return (ComputerBlockEntity) server.overworld().getBlockEntity(pos);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
