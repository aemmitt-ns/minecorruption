package minecorruption.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import minecorruption.core.Machine;
import minecorruption.core.RedstonePort;
import minecorruption.mod.ComputerBlock;
import minecorruption.mod.ComputerBlockEntity;
import minecorruption.mod.FirmwareRegistry;
import minecorruption.mod.Minecorruption;
import minecorruption.mod.client.TerminalScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.RedstoneLampBlock;

/**
 * Plays through the demo lock in a real client: wrong password, right password, the
 * debugger, the stack overflow, and a save/reload. Screenshots land in the run directory.
 */
public class TerminalClientTest implements FabricClientGameTest {
    private static final BlockPos COMPUTER = new BlockPos(0, 200, 3);
    private static final BlockPos LAMP = new BlockPos(0, 200, 5);

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Tests.skip(this)) return;
        TestInput input = ctx.getInput();
        TestSingleplayerContext world = ctx.worldBuilder().create();
        TestServerContext server = world.getServer();

        server.runCommand("fill -4 199 -3 4 199 7 minecraft:smooth_stone");
        server.runCommand("tp @p 0.5 200 0.5 0 10");
        server.runCommand("setblock 0 200 3 minecorruption:computer[facing=north]");
        server.runCommand("minecorruption flash 0 200 3 minecorruption:door");
        // a repeater takes the signal from the computer's back into a lamp, which lights its neighbours
        server.runCommand("setblock 0 200 4 minecraft:repeater[facing=north]");
        server.runCommand("setblock 0 200 5 minecraft:redstone_lamp");
        server.runCommand("setblock 1 200 5 minecraft:redstone_lamp");
        server.runCommand("setblock -1 200 5 minecraft:redstone_lamp");
        server.runCommand("setblock 0 201 5 minecraft:redstone_lamp");
        server.runCommand("time set noon");
        ctx.waitTicks(40);
        world.getConnection().waitForChunksRender();
        check(signal(server) == 0, "the signal should start off");
        // a client with the mod must see the real block and items, not the stand-ins shown to clients without it
        String seen = ctx.computeOnClient(c -> c.level.getBlockState(COMPUTER).toString());
        check(seen.contains("minecorruption:computer"), "this client has the mod and should see the real computer, saw " + seen);
        // ...and go on seeing it when the server sends the block again, as it does when something is built beside it
        for (int round = 0; round < 6; round++) {
            boolean together = round % 2 == 1;      // alone, or along with a neighbour as one combined update
            server.runOnServer(s -> {
                if (!together) {
                    s.getPlayerList().broadcastAll(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(COMPUTER, s.overworld().getBlockState(COMPUTER)));
                    return;
                }
                var section = net.minecraft.core.SectionPos.of(COMPUTER);
                var changed = new it.unimi.dsi.fastutil.shorts.ShortOpenHashSet();
                changed.add(net.minecraft.core.SectionPos.sectionRelativePos(COMPUTER));
                changed.add(net.minecraft.core.SectionPos.sectionRelativePos(COMPUTER.above(3)));
                var chunk = s.overworld().getChunkAt(COMPUTER);
                s.getPlayerList().broadcastAll(new net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket(
                        section, changed, chunk.getSection(chunk.getSectionIndex(COMPUTER.getY()))));
            });
            for (int tick = 0; tick < 4; tick++) {
                ctx.waitTicks(1);
                String again = ctx.computeOnClient(c -> c.level.getBlockState(COMPUTER).toString());
                check(again.contains("minecorruption:computer"), "a re-sent computer must not turn into its stand-in, even briefly: round " + round + " tick " + tick + " saw " + again);
            }
        }
        check(look(server, COMPUTER).equals("prompt/false"), "a waiting computer should show its prompt, unlit: " + look(server, COMPUTER));

        // placing one by hand: the client draws its own guess at once, before the server answers,
        // and that guess must be a computer too, not the stand-in
        BlockPos spot = new BlockPos(3, 199, 2);
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:computer");
        ctx.waitTicks(5);
        String holding = ctx.computeOnClient(c -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(c.player.getMainHandItem().getItem()).toString());
        check(holding.equals("minecorruption:computer"), "a client with the mod should hold the real item, not its stand-in: " + holding);
        input.lookAt(spot);
        ctx.waitTicks(2);
        // where the block will go: against whichever face of the floor block the crosshair is on
        BlockPos target = ctx.computeOnClient(c -> {
            net.minecraft.world.phys.BlockHitResult hit = (net.minecraft.world.phys.BlockHitResult) c.hitResult;
            return hit.getBlockPos().relative(hit.getDirection());
        });
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        boolean guessed = false;
        for (int tick = 0; tick < 6; tick++) {
            String placed = ctx.computeOnClient(c -> c.level.getBlockState(target).toString());
            check(!placed.contains("furnace"), "a computer being placed must never look like its stand-in (tick " + tick + "): " + placed);
            guessed |= placed.contains("minecorruption:computer");
            ctx.waitTicks(1);
        }
        check(guessed && server.computeOnServer(s -> s.overworld().getBlockState(target).is(minecorruption.mod.ModContent.COMPUTER)),
                "the computer should have been placed at " + target);
        server.runCommand("setblock " + target.getX() + " " + target.getY() + " " + target.getZ() + " minecraft:air");
        server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
        ctx.waitTicks(3);
        ctx.takeScreenshot("1-world-locked");

        // the block's own terminal
        input.lookAt(COMPUTER);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(TerminalScreen.class);
        ctx.waitTicks(10);
        check(textInputEnabled(ctx), "the terminal must switch keyboard text input on, or real typing never arrives");
        ctx.takeScreenshot("2-terminal-prompt");

        type(ctx, "letmein");
        check(signal(server) == 0, "wrong password must not open the door");

        // the input line can be edited in the middle: arrows, Home, End, Backspace and Delete
        input.typeChars("hnter2");
        for (int i = 0; i < 5; i++) input.pressKey(InputConstants.KEY_LEFT);
        input.typeChars("u");                           // hunter2
        input.pressKey(InputConstants.KEY_HOME);
        input.typeChars("xx");                          // xxhunter2
        input.pressKey(InputConstants.KEY_BACKSPACE);   // xhunter2
        input.pressKey(InputConstants.KEY_LEFT);
        input.pressKey(InputConstants.KEY_DELETE);      // hunter2
        input.pressKey(InputConstants.KEY_END);
        input.typeChars("!");
        input.pressKey(InputConstants.KEY_BACKSPACE);
        ctx.waitTicks(2);
        check("hunter2".equals(typed(ctx)), "editing in the middle of the line should give hunter2, got: " + typed(ctx));
        for (int i = 0; i < 7; i++) input.pressKey(InputConstants.KEY_BACKSPACE);
        ctx.waitTicks(2);
        check(typed(ctx).isEmpty(), "the line should be empty again, got: " + typed(ctx));

        // the Reboot button restarts a computer even while it is waiting for input
        long stepsBefore = server.computeOnServer(s -> computer(s, COMPUTER).machine().steps());
        int[] reboot = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).buttonPosition("Reboot"));
        int scale = ctx.computeOnClient(c -> c.getWindow().getGuiScale());
        input.setCursorPos(reboot[0] * scale, reboot[1] * scale);
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(15);
        long stepsAfter = server.computeOnServer(s -> computer(s, COMPUTER).machine().steps());
        Machine.State restarted = server.computeOnServer(s -> computer(s, COMPUTER).machine().state());
        check(stepsAfter < stepsBefore && restarted == Machine.State.WAITING_INPUT,
                "Reboot should start the program again from the top (steps " + stepsBefore + " -> " + stepsAfter + ", " + restarted + ")");
        check(ctx.computeOnClient(c -> c.gui.screen() instanceof TerminalScreen), "the terminal should stay open across a reboot");
        ctx.takeScreenshot("2a-terminal-rebooted");
        type(ctx, "letmein");
        type(ctx, "hunter2");
        check(signal(server) == 15, "right password should open the door, signal=" + signal(server));
        ctx.takeScreenshot("3-terminal-granted");
        input.pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(10);
        check(!textInputEnabled(ctx), "text input should be switched off again when the terminal closes");
        check(lampLit(server), "lamp behind the computer should be lit");
        check(look(server, COMPUTER).equals("idle/true"), "a finished computer emitting a signal should be idle and lit: " + look(server, COMPUTER));
        ctx.takeScreenshot("4-world-open");

        // The lock has been opened and its program has finished. A debugger starts a new run of the
        // program all the same, at its first prompt; set to copy the computer as it stands, it shows it finished.
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:debugger");
        ctx.waitTicks(5);
        check(debuggerStatus(ctx, input).equals("waiting for input"), "a debugger should start a new run, not pick up the finished one");
        server.runCommand("minecorruption debug 0 200 3 live");
        String asItStands = debuggerStatus(ctx, input);
        check(asItStands.equals("finished"), "set to live, a debugger should copy the computer as it stands: " + asItStands);
        server.runCommand("minecorruption debug 0 200 3 fresh");
        check(debuggerStatus(ctx, input).equals("waiting for input"), "and set back, start a new run again");
        check(signal(server) == 15, "none of which touches the real computer");
        server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
        ctx.waitTicks(3);

        // reboot, then look at it in the debugger; the debugger must not open the door
        server.runCommand("minecorruption reboot 0 200 3");
        ctx.waitTicks(10);
        check(signal(server) == 0, "reboot should close the door");
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:debugger");
        ctx.waitTicks(5);
        // a client with the mod holds the real item, under its own name and model
        String held = ctx.computeOnClient(c -> c.player.getMainHandItem().getHoverName().getString() + " / "
                + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(c.player.getMainHandItem().getItem()) + " / model "
                + c.player.getMainHandItem().get(net.minecraft.core.component.DataComponents.ITEM_MODEL));
        check(held.startsWith("Debugger / minecorruption:debugger") && held.endsWith("minecorruption:debugger"), "the debugger should be the real item, named, with its own model: " + held);
        input.lookAt(COMPUTER);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(TerminalScreen.class);
        // a bigger window: the text shrinks to fit more columns, and the debugger shows its panes
        input.resizeWindow(1280, 720);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).showsPanes()), "the debugger should show panes at 1280x720");
        type(ctx, "b check");
        type(ctx, "in abc");                       // runs to the breakpoint
        int atCheck = pc(ctx);
        input.pressKey(InputConstants.KEY_F7);     // step
        ctx.waitTicks(10);
        input.pressKey(InputConstants.KEY_RETURN); // Enter alone repeats it
        ctx.waitTicks(10);
        check(pc(ctx) == atCheck + 6, String.format("two steps from check (%04x) should reach %04x, at %04x", atCheck, atCheck + 6, pc(ctx)));
        input.pressKey(InputConstants.KEY_F4);     // and one step back
        ctx.waitTicks(10);
        check(pc(ctx) == atCheck + 4, String.format("stepping back should return to %04x, at %04x", atCheck + 4, pc(ctx)));
        input.pressKey(InputConstants.KEY_F7);
        ctx.waitTicks(10);
        check(ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).view().stack().get(0).name().startsWith("main+")),
                "the top of the stack inside check should be named as a return address into main");

        // the buttons along the bottom do the same as the keys
        int gui0 = ctx.computeOnClient(c -> c.getWindow().getGuiScale());
        int before = pc(ctx);
        int[] back = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).buttonPosition("Back"));
        input.setCursorPos(back[0] * gui0, back[1] * gui0);
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(10);
        check(pc(ctx) != before, String.format("the Back button should undo a step (pc still %04x)", pc(ctx)));
        int[] step = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).buttonPosition("Step"));
        input.setCursorPos(step[0] * gui0, step[1] * gui0);
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(10);
        check(pc(ctx) == before, String.format("the Step button should step forward again to %04x, at %04x", before, pc(ctx)));

        // click a line of code to put a breakpoint on it
        int row = ctx.computeOnClient(c -> {
            TerminalScreen t = (TerminalScreen) c.gui.screen();
            for (int r = 0; r < 20; r++) if (t.codeRowAddress(r) > t.view().pc()) return r;
            return -1;
        });
        int clicked = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).codeRowAddress(row));
        int[] at = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).codeRowPosition(row));
        int gui = ctx.computeOnClient(c -> c.getWindow().getGuiScale());
        input.setCursorPos(at[0] * gui, at[1] * gui);
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(10);
        check(ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).view().code().stream()
                .anyMatch(l -> l.address() == clicked && l.breakpoint())), String.format("clicking the line at %04x should set a breakpoint", clicked));
        ctx.takeScreenshot("5a-debugger-panes");

        // the wheel scrolls the pane under the mouse: code, then memory
        int topBefore = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).codeRowAddress(1));
        input.scroll(-1);
        ctx.waitTicks(5);
        int topAfter = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).codeRowAddress(1));
        check(topAfter != topBefore, String.format("scrolling over the code pane should move it (still %04x)", topAfter));
        int[] mem = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).codeRowPosition(14));
        int memBefore = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).view().memoryBase());
        input.setCursorPos(mem[0] * gui, mem[1] * gui);
        input.scroll(-1);
        ctx.waitTicks(10);
        int memAfter = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).view().memoryBase());
        check(memAfter == memBefore + 0x30, String.format("scrolling over the memory pane should move it from %04x to %04x, at %04x", memBefore, memBefore + 0x30, memAfter));
        type(ctx, "mem");
        type(ctx, "t " + Integer.toHexString(clicked));
        type(ctx, "t check");
        type(ctx, "c");                            // "abc" is wrong: back to the prompt
        type(ctx, "help asm");
        input.pressKey(InputConstants.KEY_F6);     // hide the panes to read it
        ctx.waitTicks(5);
        check(!ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).showsPanes()), "F6 should hide the panes");
        ctx.takeScreenshot("5b-debugger-help-asm");
        input.pressKey(InputConstants.KEY_F6);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).showsPanes()), "F6 again should bring the panes back");
        input.resizeWindow(854, 480);
        ctx.waitTicks(5);
        type(ctx, "dis main 4");
        type(ctx, "let pc = unlock");       // the cheat the mirror exists to contain
        type(ctx, "in x");
        type(ctx, "io");
        ctx.takeScreenshot("5-debugger");
        type(ctx, "inhex 41 42 43");                // nothing is waiting for it, but it is remembered
        Machine.State live = server.computeOnServer(s -> computer(s, COMPUTER).machine().state());
        check(live == Machine.State.WAITING_INPUT, "the real machine should be untouched by the debugger, state=" + live);
        check(signal(server) == 0, "the debugger works on a copy: the real door must stay shut");
        input.pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);

        // the real exploit, on the real terminal: overflow the buffer into main's return address
        server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
        ctx.waitTicks(5);
        int unlock = server.computeOnServer(s -> FirmwareRegistry.get(Minecorruption.id("door")).firmware().symbols().get("unlock"));
        input.lookAt(COMPUTER);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(TerminalScreen.class);
        // answers tried in the debugger are waiting in the real terminal's history, newest first
        input.pressKey(InputConstants.KEY_UP);
        ctx.waitTicks(2);
        check("\\x41\\x42\\x43".equals(typed(ctx)), "Up should recall the debugger's inhex answer, got: " + typed(ctx));
        input.pressKey(InputConstants.KEY_UP);
        ctx.waitTicks(2);
        check("x".equals(typed(ctx)), "a second Up should recall the debugger's earlier answer, got: " + typed(ctx));
        input.pressKey(InputConstants.KEY_RETURN);      // a wrong password; the lock asks again
        ctx.waitTicks(15);
        type(ctx, String.format("AAAAAAAAAAAAAAAA\\x%02x\\x%02x", unlock & 0xff, unlock >> 8));
        check(signal(server) == 15, "overflow should open the door, signal=" + signal(server));
        ctx.takeScreenshot("6-terminal-exploited");
        input.pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);

        // a second computer: redstone dust behind it, then a lamp; and a vault with a security module
        server.runCommand("setblock 3 200 3 minecorruption:computer[facing=north]");
        ctx.waitTicks(5);
        // a freshly placed computer runs the tutorial, which comes with hints for the debugger
        int hints = server.computeOnServer(s -> computer(s, new BlockPos(3, 200, 3)).machine().firmware().hints().size());
        check(hints == 5, "a new computer should run the tutorial with its 5 hints, found " + hints);
        server.runCommand("minecorruption flash 3 200 3 minecorruption:door");
        server.runCommand("setblock 3 200 4 minecraft:redstone_wire");
        server.runCommand("setblock 3 200 5 minecraft:redstone_lamp");
        server.runCommand("setblock -3 200 3 minecorruption:computer[facing=north]");
        server.runCommand("setblock -3 200 4 minecraft:redstone_lamp");
        server.runCommand("minecorruption flash -3 200 3 minecorruption:vault");
        server.runCommand("minecorruption secret -3 200 3 swordfish");
        ctx.waitTicks(10);
        BlockPos dusty = new BlockPos(3, 200, 3), vault = new BlockPos(-3, 200, 3);
        server.runOnServer(s -> computer(s, dusty).machine().provideInput("hunter2".getBytes()));
        server.runOnServer(s -> computer(s, vault).machine().provideInput("swordfish".getBytes()));
        ctx.waitTicks(10);
        int wire = server.computeOnServer(s -> s.overworld().getBlockState(dusty.south()).getValue(BlockStateProperties.POWER));
        boolean dustLamp = server.computeOnServer(s -> s.overworld().getBlockState(dusty.south(2)).getValue(RedstoneLampBlock.LIT));
        int readback = server.computeOnServer(s -> computer(s, dusty).machine().redstone().input(RedstonePort.BACK));
        Minecorruption.LOG.info("dust behind an open lock: power={} lamp lit={} computer reads back {}", wire, dustLamp, readback);
        check(wire == 15, "dust behind the computer should be fully powered, got " + wire);
        check(dustLamp, "a lamp at the end of that dust should be lit");
        check(server.computeOnServer(s -> s.overworld().getBlockState(vault.south()).getValue(RedstoneLampBlock.LIT)),
                "the vault should open for the password set with /minecorruption secret");
        input.lookAt(0f, 20f);
        ctx.waitTicks(5);
        ctx.takeScreenshot("7-three-computers");

        // firmware compiled from C arrives as Intel HEX with a symbol file beside it
        server.runCommand("minecorruption flash 3 200 3 minecorruption:quiz");
        ctx.waitTicks(10);
        Machine.State quiz = server.computeOnServer(s -> computer(s, dusty).machine().state());
        boolean named = server.computeOnServer(s -> computer(s, dusty).machine().firmware().symbols().containsKey("main"));
        check(quiz == Machine.State.WAITING_INPUT && named, "compiled quiz level: state=" + quiz + " symbols loaded=" + named);

        // a crash shows on the block: overflow the door level's buffer with a bad return address
        server.runCommand("minecorruption flash 3 200 3 minecorruption:door");
        ctx.waitTicks(10);
        server.runOnServer(s -> computer(s, dusty).machine().provideInput("AAAAAAAAAAAAAAAAAA".getBytes()));
        ctx.waitTicks(10);
        check(look(server, dusty).equals("fault/false"), "a crashed computer should show the fault screen: " + look(server, dusty));
        ctx.takeScreenshot("7a-block-states");

        // leave the world and come back: the machine and its output are restored from disk
        world.close();
        world = world.getWorldSave().open();
        server = world.getServer();
        ctx.waitTicks(40);
        check(signal(server) == 15, "door should still be open after reloading the world, signal=" + signal(server));
        Machine.State state = server.computeOnServer(s -> computer(s, COMPUTER).machine().state());
        check(state == Machine.State.HALTED, "machine state after reload: " + state);
        world.close();
    }

    /** Types a line into the open terminal and gives the machine time to react. */
    private static void type(ClientGameTestContext ctx, String line) {
        ctx.getInput().typeChars(line);
        ctx.getInput().pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(15);
    }

    /** What the computer emits from its back: it faces north, and a neighbour to the south asks looking north. */
    private static int signal(TestServerContext server) {
        return server.computeOnServer(s -> s.overworld().getSignal(COMPUTER, Direction.NORTH));
    }

    private static boolean lampLit(TestServerContext server) {
        return server.computeOnServer(s -> s.overworld().getBlockState(LAMP).getValue(RedstoneLampBlock.LIT));
    }

    /** The test's own typing bypasses the keyboard, so check the switch real keystrokes depend on. */
    private static boolean textInputEnabled(ClientGameTestContext ctx) {
        return ctx.computeOnClient(client -> {
            try {
                java.lang.reflect.Field manager = client.getClass().getDeclaredField("textInputManager");
                manager.setAccessible(true);
                Object m = manager.get(client);
                java.lang.reflect.Field enabled = m.getClass().getDeclaredField("textInputEnabled");
                enabled.setAccessible(true);
                return enabled.getBoolean(m);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static String typed(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).typed());
    }

    private static int pc(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).view().pc());
    }

    /** The block's visible state, as "screen/powered". */
    private static String look(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> {
            var state = s.overworld().getBlockState(pos);
            return state.getValue(ComputerBlock.SCREEN).getSerializedName() + "/" + state.getValue(ComputerBlock.POWERED);
        });
    }

    private static ComputerBlockEntity computer(MinecraftServer server, BlockPos pos) {
        return (ComputerBlockEntity) server.overworld().getBlockEntity(pos);
    }

    /** Opens a debugger on the computer, reads its status line, and closes it again. */
    private static String debuggerStatus(ClientGameTestContext ctx, TestInput input) {
        input.lookAt(COMPUTER);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(TerminalScreen.class);
        ctx.waitTicks(10);
        String status = ctx.computeOnClient(c -> ((TerminalScreen) c.gui.screen()).view().status());
        input.pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);
        return status;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
