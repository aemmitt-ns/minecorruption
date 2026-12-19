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

        // a program compiled elsewhere is pasted in as hex, with its names and hints in the same text
        input.lookAt(COMPUTER);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(EditorScreen.class);
        ctx.waitTicks(5);
        String compiled = hex(PROGRAM) + ";sym 00004400 T begin\n;sym 00002000 B answer\n;hint It came as hex.\n;hint ---\n;hint Names came with it.\n";
        ctx.runOnClient(c -> {
            editor(c).setText(0, compiled);
            editor(c).setText(1, "");
        });
        click(ctx, input, "Install");
        ctx.waitTicks(15);
        check(!ctx.computeOnClient(c -> editor(c).statusIsError()) && status(ctx).startsWith("Installed a compiled program") && status(ctx).contains("2 names"),
                "a pasted compiled program should install: " + status(ctx));
        check(server.computeOnServer(s -> computer(s).machine().firmware().symbols().get("begin")) == 0x4400, "its names should reach the debugger");
        check(server.computeOnServer(s -> computer(s).machine().firmware().hints()).equals(java.util.List.of("It came as hex.", "Names came with it.")),
                "and its hints, when the Hints page is left empty");
        server.runOnServer(s -> computer(s).machine().provideInput("open".getBytes()));
        ctx.waitTicks(10);
        check(top(server) == 9, "and it should run like the same program assembled here");
        ctx.runOnClient(c -> editor(c).setText(0, ":this is not hex\n"));
        click(ctx, input, "Install");
        ctx.waitTicks(15);
        check(ctx.computeOnClient(c -> editor(c).statusIsError()) && status(ctx).contains("compiled program"), "bad hex should be refused, and say so: " + status(ctx));
        check(top(server) == 9, "leaving the computer as it was");
        // back to the assembly, for what follows
        ctx.runOnClient(c -> {
            editor(c).setText(0, PROGRAM);
            editor(c).setText(1, "It wants a word.\n---\nThe word is open.");
        });
        click(ctx, input, "Install");
        ctx.waitTicks(15);
        click(ctx, input, "Close");
        ctx.waitTicks(5);
        server.runOnServer(s -> computer(s).machine().provideInput("open".getBytes()));
        ctx.waitTicks(10);

        // reopening the editor shows what was installed
        input.lookAt(COMPUTER);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(EditorScreen.class);
        ctx.waitTicks(5);
        check(text(ctx, 0).contains("wants the word") && text(ctx, 1).contains("The word is open."), "the editor should reopen on the installed program and hints");
        input.pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);

        // breaking the computer must not throw the program away: the item that drops carries it
        server.runOnServer(s -> s.overworld().destroyBlock(COMPUTER, true, s.getPlayerList().getPlayers().get(0)));
        ctx.waitTicks(5);
        check(server.computeOnServer(s -> s.overworld().getBlockState(COMPUTER).isAir()), "the computer should be gone");
        String carried = server.computeOnServer(s -> {
            for (var entity : s.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(COMPUTER).inflate(3))) {
                if (!entity.getItem().is(minecorruption.mod.ModContent.COMPUTER_ITEM)) continue;
                var data = entity.getItem().get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
                s.getPlayerList().getPlayers().get(0).setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, entity.getItem().copy());
                entity.discard();
                return data == null ? "an empty computer" : data.getUnsafe().getStringOr("source", "(no source)");
            }
            return "nothing";
        });
        check(carried.contains("wants the word"), "the dropped computer should carry its program, but it carried: " + carried.substring(0, Math.min(60, carried.length())));
        ctx.waitTicks(5);
        String tip = ctx.computeOnClient(c -> {
            StringBuilder all = new StringBuilder();
            for (var line : c.player.getMainHandItem().getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(c.level), c.player, net.minecraft.world.item.TooltipFlag.NORMAL)) all.append(line.getString()).append(" / ");
            return all.toString();
        });
        check(tip.contains("Holds a program"), "the item should say it holds a program: " + tip);
        // its owner's client is sent what is inside; anyone else's is not
        check(server.computeOnServer(s -> {
            var player = s.getPlayerList().getPlayers().get(0);
            return minecorruption.mod.ModClients.asSeenBy(player, player.getMainHandItem()).has(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
        }), "the owner should be sent the program inside their own computer");
        check(!server.computeOnServer(s -> {
            var player = s.getPlayerList().getPlayers().get(0);
            var theirs = player.getMainHandItem().copy();
            var tag = theirs.get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA).copyTagWithoutId();
            tag.putString("owner", new java.util.UUID(9, 9).toString());
            theirs.set(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA,
                    net.minecraft.world.item.component.TypedEntityData.of(minecorruption.mod.ModContent.COMPUTER_ENTITY, tag));
            return minecorruption.mod.ModClients.asSeenBy(player, theirs).has(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
        }), "someone carrying another player's computer must not be sent the program inside it");

        // putting it down again brings everything back, and the program starts afresh
        server.runOnServer(s -> {
            var player = s.getPlayerList().getPlayers().get(0);
            var stack = player.getMainHandItem();
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(COMPUTER.below()).add(0, 0.5, 0),
                    net.minecraft.core.Direction.UP, COMPUTER.below(), false);
            ((net.minecraft.world.item.BlockItem) stack.getItem()).place(new net.minecraft.world.item.context.BlockPlaceContext(
                    player, net.minecraft.world.InteractionHand.MAIN_HAND, stack, hit));
        });
        ctx.waitTicks(10);
        check(server.computeOnServer(s -> computer(s).title()).equals("custom program"), "the placed computer should be running the program it carried");
        check(server.computeOnServer(s -> computer(s).machine().firmware().hints().size()) == 2, "with its hints");
        check(server.computeOnServer(s -> computer(s).owner().equals(s.getPlayerList().getPlayers().get(0).getUUID())), "and its owner");
        check(top(server) == 0 && server.computeOnServer(s -> computer(s).machine().state()) == Machine.State.WAITING_INPUT, "started afresh, not where it left off");
        server.runOnServer(s -> computer(s).machine().provideInput("open".getBytes()));
        ctx.waitTicks(10);
        check(top(server) == 9, "and working as before");

        // in creative mode breaking drops nothing, except a computer with something in it
        server.runCommand("setblock 3 200 3 minecorruption:computer[facing=north]");
        server.runCommand("setblock 3 200 5 minecorruption:computer[facing=north]");
        server.runCommand("minecorruption flash 3 200 5 minecorruption:door");
        server.runCommand("gamemode creative @p");
        server.runCommand("kill @e[type=item]");
        ctx.waitTicks(5);
        server.runOnServer(s -> {
            s.getPlayerList().getPlayers().get(0).gameMode.destroyBlock(new BlockPos(3, 200, 3));
            s.getPlayerList().getPlayers().get(0).gameMode.destroyBlock(new BlockPos(3, 200, 5));
        });
        ctx.waitTicks(5);
        String drops = server.computeOnServer(s -> {
            StringBuilder all = new StringBuilder();
            for (var entity : s.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(new BlockPos(3, 200, 4)).inflate(4))) {
                var data = entity.getItem().get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
                all.append(data == null ? "plain" : data.getUnsafe().getStringOr("firmware", "?")).append(";");
            }
            return all.toString();
        });
        check(drops.equals("minecorruption:door;"), "in creative, only the computer with something in it should drop, and carry it: " + drops);
        server.runCommand("kill @e[type=item]");
        server.runCommand("gamemode survival @p");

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

    /** A program as Intel HEX, the way a compiler's tools would write it out. */
    private static String hex(String assembly) {
        StringBuilder out = new StringBuilder();
        for (var segment : minecorruption.core.Architectures.get("msp430").assemble(assembly).segments()) {
            for (int at = 0; at < segment.data().length; at += 16) {
                int n = Math.min(16, segment.data().length - at), address = segment.address() + at, sum = n + (address >> 8) + (address & 0xFF);
                StringBuilder record = new StringBuilder(String.format(":%02X%04X00", n, address));
                for (int i = 0; i < n; i++) {
                    record.append(String.format("%02X", segment.data()[at + i] & 0xFF));
                    sum += segment.data()[at + i] & 0xFF;
                }
                out.append(record).append(String.format("%02X", -sum & 0xFF)).append('\n');
            }
        }
        return out + ":00000001FF\n";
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
