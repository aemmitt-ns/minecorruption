package minecorruption.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import minecorruption.core.Machine;
import minecorruption.mod.ComputerBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * What a player without the mod gets. Run with {@code ./gradlew :mod:runClientGameTest -PnoMod},
 * which makes the client offer the server none of the mod's messages. The server then shows it
 * vanilla stand-ins for the blocks and items, and vanilla dialogs for the terminal and debugger.
 * <p>
 * This client still has the mod's code loaded, so it is not proof that a truly unmodified
 * client can join; it tests everything the server does differently once it decides a client is one.
 */
public class NoModTest implements FabricClientGameTest {
    private static final BlockPos COMPUTER = new BlockPos(1000, 200, 3);

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Tests.skip(this)) return;
        TestInput input = ctx.getInput();
        input.resizeWindow(1600, 900);
        // The dialogs line text up by padding to exact pixel widths, which needs the default font's
        // character widths. This writes them out so the table in the mod can be checked against the game.
        String widths = ctx.computeOnClient(c -> {
            StringBuilder out = new StringBuilder();
            for (char ch = 0x20; ch < 0x7F; ch++) out.append((int) ch).append(' ').append(c.font.width(String.valueOf(ch))).append('\n');
            return out.toString();
        });
        try {
            java.nio.file.Files.writeString(java.nio.file.Path.of("font-widths.txt"), widths);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        try (TestDedicatedServerContext server = ctx.worldBuilder().createServer();
                TestDedicatedServerConnection connection = server.connect()) {
            server.runCommand("forceload add 992 -16 1015 15");
            ctx.waitTicks(20);
            server.runCommand("fill 996 199 -3 1004 199 7 minecraft:smooth_stone");
            server.runCommand("setblock 1000 200 3 minecorruption:computer[facing=north]");
            server.runCommand("setblock 1000 200 4 minecraft:redstone_lamp");
            server.runCommand("setblock 1002 200 3 minecorruption:plot_stake");
            server.runCommand("minecorruption flash 1000 200 3 minecorruption:door");
            server.runCommand("tp @p 1000.5 200 0.5 0 10");
            server.runCommand("time set noon");
            ctx.waitTicks(40);
            connection.waitForChunksRender();

            // (What the blocks look like cannot be judged here: this client has Polymer loaded, which
            // turns the vanilla stand-ins back into the real blocks. tools/try-unmodified-client.sh
            // uses a client with no mods at all.)
            ctx.takeScreenshot("n1-no-mod-world");

            // what this player is sent in place of the computer and its item, with and without the resource pack
            boolean pack = Boolean.getBoolean("minecorruption.pack.always");
            String block = server.computeOnServer(s -> minecorruption.mod.ModClients.asSeenBy(s.getPlayerList().getPlayers().get(0),
                    s.overworld().getBlockState(COMPUTER)).toString());
            String item = server.computeOnServer(s -> {
                net.minecraft.world.item.ItemStack sent = minecorruption.mod.ModClients.asSeenBy(s.getPlayerList().getPlayers().get(0),
                        new net.minecraft.world.item.ItemStack(minecorruption.mod.ModContent.COMPUTER_ITEM));
                return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(sent.getItem()) + " drawn as " + sent.get(net.minecraft.core.component.DataComponents.ITEM_MODEL)
                        + " named " + sent.getHoverName().getString();
            });
            if (pack) {
                check(block.contains("minecraft:note_block") && block.contains("instrument=custom_head") && block.contains("note=8"),
                        "with the pack, a north-facing computer at its prompt should be sent as its note block state: " + block);
                check(item.equals("minecraft:paper drawn as minecorruption:computer named Lock Computer"), "with the pack, the item should use the mod's picture and place nothing by itself: " + item);
            } else {
                check(block.contains("minecraft:blast_furnace"), "without the pack, the computer should be sent as a blast furnace: " + block);
                check(item.equals("minecraft:blast_furnace drawn as minecraft:blast_furnace named Lock Computer"), "without the pack, the item should use a picture the player has: " + item);
            }

            // the terminal is a vanilla dialog
            input.lookAt(COMPUTER);
            ctx.waitTicks(2);
            input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitFor(c -> c.gui.screen() != null);
            ctx.waitTicks(10);
            String screen = ctx.computeOnClient(c -> c.gui.screen().getClass().getName());
            check(screen.contains("dialog"), "right-clicking should open a vanilla dialog, got " + screen);
            ctx.takeScreenshot("n2-no-mod-terminal");

            submit(ctx, "letmein", "Send");
            long stepsBefore = server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(COMPUTER)).machine().steps());
            click(ctx, "Reboot");
            ctx.waitTicks(20);
            long stepsAfter = server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(COMPUTER)).machine().steps());
            check(stepsAfter < stepsBefore, "the dialog's Reboot button should restart the program (steps " + stepsBefore + " -> " + stepsAfter + ")");
            check(ctx.computeOnClient(c -> String.valueOf(c.gui.screen())).contains("dialog"), "the terminal dialog should be shown again after a reboot");
            check(signal(server) == 0, "a wrong password must not turn the signal on");
            submit(ctx, "hunter2", "Send");
            check(signal(server) == 15, "the right password, typed into the dialog, should turn the signal on: " + signal(server));
            ctx.takeScreenshot("n3-no-mod-terminal-granted");
            click(ctx, "Close");
            ctx.waitTicks(30);
            String after = ctx.computeOnClient(c -> String.valueOf(c.gui.screen()));
            check(after.equals("null"), "Close should close the dialog, but the screen is " + after);

            // the debugger is a dialog too, with buttons for the common moves
            server.runCommand("minecorruption reboot 1000 200 3");
            server.runCommand("item replace entity @p weapon.mainhand with minecorruption:debugger");
            ctx.waitTicks(10);
            String held = ctx.computeOnClient(c -> c.player.getMainHandItem().getHoverName().getString());
            check(held.equals("Debugger"), "the debugger should arrive with its name, saw " + held);
            input.lookAt(COMPUTER);
            ctx.waitTicks(2);
            input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitFor(c -> c.gui.screen() != null);
            ctx.waitTicks(10);
            ctx.takeScreenshot("n4-no-mod-debugger");
            // the debugger is a prompt with a log. Something long starts at its top, and scrolls.
            check(ctx.computeOnClient(c -> allText(c.gui.screen())).contains("context to see the code"), "the opening text should mention context");
            submit(ctx, "help", "Do it");
            ctx.takeScreenshot("n4b-no-mod-debugger-help");
            String first = ctx.computeOnClient(c -> allText(c.gui.screen()));
            check(first.contains("> help") && first.contains("continue") && first.contains("more below"), "help should start at its first line: " + first);
            click(ctx, "Down");
            ctx.waitTicks(20);
            String second = ctx.computeOnClient(c -> allText(c.gui.screen()));
            check(!second.equals(first) && !second.contains("> help"), "Down should scroll the log: " + second);
            click(ctx, "Up");
            ctx.waitTicks(20);
            check(ctx.computeOnClient(c -> allText(c.gui.screen())).contains("> help"), "and Up scroll it back");
            // "context" is the laid-out view: code, registers, signals, stack
            submit(ctx, "context", "Do it");
            ctx.takeScreenshot("n4c-no-mod-debugger-context");
            String laidOut = ctx.computeOnClient(c -> allText(c.gui.screen()));
            check(laidOut.contains("flags") && laidOut.contains("redstone out") && laidOut.contains("stack"), "context should lay the machine out: " + laidOut);

            // the keyboard alone: type, Tab to the first button, Enter
            int[] box = ctx.computeOnClient(c -> find(c.gui.screen(), w -> w instanceof EditBox));
            clickAt(ctx, box);
            ctx.waitTicks(2);
            input.typeChars("b check");
            input.pressKey(InputConstants.KEY_TAB);
            ctx.waitTicks(2);
            input.pressKey(InputConstants.KEY_RETURN);
            ctx.waitTicks(20);
            check(ctx.computeOnClient(c -> allText(c.gui.screen())).contains("breakpoint at"), "type, Tab, Enter should run the command: "
                    + ctx.computeOnClient(c -> allText(c.gui.screen())));
            submit(ctx, "in hello", "Do it");
            click(ctx, "Step");
            ctx.waitTicks(20);
            ctx.takeScreenshot("n5-no-mod-debugger-stepped");
            Machine.State live = server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(COMPUTER)).machine().state());
            check(live == Machine.State.WAITING_INPUT && signal(server) == 0, "the debugger dialog must not touch the real machine: " + live);
            click(ctx, "Close");
            ctx.waitTicks(30);
            check(ctx.computeOnClient(c -> c.gui.screen() == null), "Close should close the debugger dialog");

            // placing by hand still works when the item in hand is not a block to this player's game
            server.runCommand("item replace entity @p weapon.mainhand with minecorruption:computer");
            ctx.waitTicks(10);
            net.minecraft.core.BlockPos floor = new net.minecraft.core.BlockPos(1001, 199, 2);
            input.lookAt(floor);
            ctx.waitTicks(2);
            input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(20);
            String placed = server.computeOnServer(s -> s.overworld().getBlockState(floor.above()).toString());
            check(placed.contains("minecorruption:computer"), "right-clicking the floor with a computer in hand should place it, found " + placed);
            check(ctx.computeOnClient(c -> c.gui.screen() == null), "placing a computer should open nothing");
            ctx.takeScreenshot("n6-no-mod-placed");

            // the programmer explains itself and opens nothing
            server.runCommand("item replace entity @p weapon.mainhand with minecorruption:programmer");
            ctx.waitTicks(10);
            input.lookAt(COMPUTER);
            ctx.waitTicks(2);
            input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(15);
            check(ctx.computeOnClient(c -> c.gui.screen() == null), "the programmer should not open anything without the mod");
        }
        input.resizeWindow(854, 480);
    }

    /** Types into the dialog's text box and presses one of its buttons, as a player would with the mouse. */
    private static void submit(ClientGameTestContext ctx, String text, String button) {
        int[] box = ctx.computeOnClient(c -> find(c.gui.screen(), w -> w instanceof EditBox));
        check(box != null, "the dialog should have a text box");
        clickAt(ctx, box);
        ctx.waitTicks(2);
        ctx.getInput().typeChars(text);
        ctx.waitTicks(2);
        click(ctx, button);
        ctx.waitTicks(20);
    }

    private static boolean find(ClientGameTestContext ctx, String label) {
        return ctx.computeOnClient(c -> find(c.gui.screen(), w -> w.getMessage().getString().equals(label))) != null;
    }

    /** Everything the widgets of a screen say, for looking through. */
    private static String allText(GuiEventListener root) {
        StringBuilder all = new StringBuilder();
        if (root instanceof AbstractWidget w) all.append(w.getMessage().getString()).append('\n');
        if (root instanceof ContainerEventHandler container) for (GuiEventListener child : container.children()) all.append(allText(child));
        return all.toString();
    }

    private static void click(ClientGameTestContext ctx, String label) {
        int[] at = ctx.computeOnClient(c -> find(c.gui.screen(), w -> w.getMessage().getString().equals(label)));
        check(at != null, "the dialog should have a button labelled " + label);
        clickAt(ctx, at);
    }

    private static void clickAt(ClientGameTestContext ctx, int[] guiPosition) {
        int gui = ctx.computeOnClient(c -> c.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(guiPosition[0] * gui, guiPosition[1] * gui);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
    }

    /** The middle of the first widget, however deeply nested, that matches. */
    private static int[] find(GuiEventListener root, java.util.function.Predicate<AbstractWidget> wanted) {
        if (root instanceof AbstractWidget w && wanted.test(w)) return new int[] {w.getX() + w.getWidth() / 2, w.getY() + w.getHeight() / 2};
        if (root instanceof ContainerEventHandler container) {
            for (GuiEventListener child : container.children()) {
                int[] found = find(child, wanted);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int signal(TestServerContext server) {
        return server.computeOnServer(s -> s.overworld().getSignal(COMPUTER, Direction.NORTH));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
