package minecorruption.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import minecorruption.core.Machine;
import minecorruption.core.RedstonePort;
import minecorruption.mod.ComputerBlockEntity;
import minecorruption.mod.client.EditorScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

/** Writes a program in the in-game editor, installs it, and checks it runs and survives a reload. */
public class EditorTest implements FabricClientGameTest {
    private static final BlockPos COMPUTER = new BlockPos(0, 200, 3);

    private static final String PROGRAM = """
            ; a lock that wants the word "open"
                    .org  0x4400
            start:  mov   #0x4400, sp
            again:  mov   #0x2000, &CON_BUF
                    mov   #0x10, &CON_LEN
                    mov.b #1, &CON_CTL
                    cmp   #0x706f, &0x2000      ; "op"
                    jnz   again
                    cmp   #0x6e65, &0x2002      ; "en"
                    jnz   again
            mine:   mov.b #9, &RS_OUT_TOP
                    bis   #0x10, sr
                    .org  0xfffe
                    .word start
            """;

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Tests.skip(this)) return;
        TestInput input = ctx.getInput();
        TestSingleplayerContext world = ctx.worldBuilder().create();
        TestServerContext server = world.getServer();
        server.runCommand("fill -4 199 -3 4 199 7 minecraft:smooth_stone");
        server.runCommand("tp @p 0.5 200 0.5 0 10");
        server.runCommand("setblock 0 200 3 minecorruption:computer[facing=north]");
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:programmer");
        server.runCommand("time set noon");
        ctx.waitTicks(40);
        world.getConnection().waitForChunksRender();
        server.runOnServer(s -> computer(s).claim(s.getPlayerList().getPlayers().get(0).getUUID()));

        input.resizeWindow(1280, 720);
        input.lookAt(COMPUTER);
        ctx.waitTicks(5);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(EditorScreen.class);
        ctx.waitTicks(5);
        check(text(ctx, 0).contains("checkpw:") && text(ctx, 0).contains("read:") && text(ctx, 0).contains("gets:"), "a new computer's editor should open on the starter program, helpers included");
        ctx.takeScreenshot("e1-editor-template");

        // typing goes in at the cursor
        input.typeChars("; hello");
        input.pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(2);
        check(text(ctx, 0).startsWith("; hello\n; My lock."), "typed text should be inserted at the top: " + text(ctx, 0).substring(0, 30));

        // a mistake: the server says which line, and the cursor goes there
        ctx.runOnClient(c -> editor(c).setText(0, PROGRAM.replace("jnz   again\n    mine", "jumpz again\n    mine").replace("jnz   again\nmine", "jumpz again\nmine")));
        input.pressKey(InputConstants.KEY_F5);
        ctx.waitTicks(15);
        check(ctx.computeOnClient(c -> editor(c).statusIsError()), "a bad instruction should be reported: " + status(ctx));
        check(status(ctx).contains("line 10") && status(ctx).contains("jumpz"), "the error should name the line and the problem: " + status(ctx));
        check(ctx.computeOnClient(c -> editor(c).cursorLine()) == 10, "the cursor should move to the bad line");
        ctx.takeScreenshot("e2-editor-error");
        check(server.computeOnServer(s -> computer(s).title()).equals("minecorruption:tutorial"), "a failed assembly must leave the computer as it was");

        // the fixed program, with hints, installs and runs
        ctx.runOnClient(c -> {
            editor(c).setText(0, PROGRAM);
            editor(c).setText(1, "It wants a word.\n---\nThe word is open.");
        });
        // this time with the buttons: a look at the Hints page, then Install
        click(ctx, input, "Hints");
        check(ctx.computeOnClient(c -> editor(c).page()) == 1, "the Hints button should show the hints page");
        ctx.takeScreenshot("e3-editor-buttons");
        click(ctx, input, "Source");
        check(ctx.computeOnClient(c -> editor(c).page()) == 0, "the Source button should go back to the source");
        click(ctx, input, "Install");
        ctx.waitTicks(15);
        check(!ctx.computeOnClient(c -> editor(c).statusIsError()) && status(ctx).startsWith("Assembled"), "the program should install: " + status(ctx));
        click(ctx, input, "Close");
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> c.gui.screen() == null), "Close should close the editor once nothing is unsaved");
        check(server.computeOnServer(s -> computer(s).title()).equals("custom program"), "the computer should now run the custom program");
        check(server.computeOnServer(s -> computer(s).machine().firmware().hints().size()) == 2, "the hints page should become the level's hints");
        check(server.computeOnServer(s -> computer(s).machine().firmware().symbols().containsKey("mine")), "names from the source should reach the debugger");
        server.runOnServer(s -> computer(s).machine().provideInput("nope".getBytes()));
        ctx.waitTicks(10);
        check(top(server) == 0, "a wrong word should do nothing");
        server.runOnServer(s -> computer(s).machine().provideInput("open".getBytes()));
        ctx.waitTicks(10);
        check(top(server) == 9, "the right word should put signal 9 on the top face, got " + top(server));

        // reopening the editor shows what was installed
        input.lookAt(COMPUTER);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(EditorScreen.class);
        ctx.waitTicks(5);
        check(text(ctx, 0).contains("wants the word") && text(ctx, 1).contains("The word is open."), "the editor should reopen on the installed program and hints");
        input.pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);

        // plots are saved with the world too
        server.runOnServer(s -> minecorruption.mod.Plots.of(s.overworld()).claim(s, new java.util.UUID(3, 3), "Tester", new BlockPos(200, 64, 200), true));

        // and it is saved with the world
        world.close();
        world = world.getWorldSave().open();
        server = world.getServer();
        ctx.waitTicks(40);
        check(server.computeOnServer(s -> computer(s).title()).equals("custom program"), "the custom program should survive a reload");
        check(server.computeOnServer(s -> computer(s).machine().state()) == Machine.State.HALTED && top(server) == 9,
                "its machine state should survive too");
        var saved = server.computeOnServer(s -> minecorruption.mod.Plots.of(s.overworld()).at(new BlockPos(205, 0, 195)));
        check(saved != null && saved.ownerName().equals("Tester"), "the claimed plot should survive a reload: " + saved);
        input.resizeWindow(854, 480);
        world.close();
    }

    private static EditorScreen editor(net.minecraft.client.Minecraft client) {
        return (EditorScreen) client.gui.screen();
    }

    private static void click(ClientGameTestContext ctx, TestInput input, String button) {
        int[] at = ctx.computeOnClient(c -> editor(c).buttonPosition(button));
        int gui = ctx.computeOnClient(c -> c.getWindow().getGuiScale());
        input.setCursorPos(at[0] * gui, at[1] * gui);
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(2);
    }

    private static String text(ClientGameTestContext ctx, int page) {
        return ctx.computeOnClient(c -> editor(c).text(page));
    }

    private static String status(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> editor(c).status());
    }

    private static ComputerBlockEntity computer(MinecraftServer server) {
        return (ComputerBlockEntity) server.overworld().getBlockEntity(COMPUTER);
    }

    private static int top(TestServerContext server) {
        return server.computeOnServer(s -> computer(s).machine().redstone().output(RedstonePort.TOP));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
