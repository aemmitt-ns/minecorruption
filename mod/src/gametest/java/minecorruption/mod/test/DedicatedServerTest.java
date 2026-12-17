package minecorruption.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import minecorruption.core.Machine;
import minecorruption.mod.ComputerBlockEntity;
import minecorruption.mod.Plots;
import minecorruption.mod.client.TerminalScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.RedstoneLampBlock;

/**
 * The same lock, but on a dedicated server with the client joining over the network
 * as an ordinary (non-operator) player. Built well away from spawn, because spawn
 * protection stops ordinary players from using blocks there.
 */
public class DedicatedServerTest implements FabricClientGameTest {
    private static final BlockPos COMPUTER = new BlockPos(1000, 200, 3);
    private static final BlockPos LAMP = COMPUTER.south();

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Boolean.getBoolean("minecorruption.noClient")) return;     // only NoModTest runs in that mode
        TestInput input = ctx.getInput();
        try (TestDedicatedServerContext server = ctx.worldBuilder().createServer();
                TestDedicatedServerConnection connection = server.connect()) {
            server.runCommand("forceload add 992 -16 1015 15");
            ctx.waitTicks(20);
            server.runCommand("fill 996 199 -3 1004 199 7 minecraft:smooth_stone");
            server.runCommand("setblock 1000 200 3 minecorruption:computer[facing=north]");
            server.runCommand("minecorruption flash 1000 200 3 minecorruption:door");
            server.runCommand("setblock 1000 200 4 minecraft:redstone_lamp");
            server.runCommand("tp @p 1000.5 200 0.5 0 10");
            server.runCommand("time set noon");
            ctx.waitTicks(40);
            connection.waitForChunksRender();

            String seen = ctx.computeOnClient(c -> c.level.getBlockState(COMPUTER).toString());
            check(seen.contains("minecorruption:computer"), "a client with the mod should see the real computer over the network too, saw " + seen);
            input.lookAt(COMPUTER);
            ctx.waitTicks(2);
            input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitForScreen(TerminalScreen.class);
            type(ctx, "letmein");
            check(!lampLit(server), "wrong password must not open the door");
            type(ctx, "hunter2");
            check(lampLit(server), "right password should light the lamp");
            ctx.takeScreenshot("8-dedicated-server-terminal");
            input.pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitTicks(5);

            // ordinary players must not be able to run the map-maker commands
            int before = signal(server);
            ctx.runOnClient(client -> client.player.connection.sendCommand("minecorruption reboot 1000 200 3"));
            ctx.waitTicks(10);
            check(signal(server) == before && before == 15, "a non-operator rebooted the lock: signal " + before + " -> " + signal(server));

            // nor open the editor on a computer that is not theirs
            server.runCommand("item replace entity @p weapon.mainhand with minecorruption:programmer");
            ctx.waitTicks(10);
            input.lookAt(COMPUTER);
            ctx.waitTicks(2);
            input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(15);
            check(ctx.computeOnClient(c -> c.gui.screen() == null), "the editor must not open for someone who does not own the computer");

            // the debugger, over the network
            server.runCommand("minecorruption reboot 1000 200 3");
            server.runCommand("item replace entity @p weapon.mainhand with minecorruption:debugger");
            ctx.waitTicks(10);
            input.lookAt(COMPUTER);
            ctx.waitTicks(2);
            input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitForScreen(TerminalScreen.class);
            type(ctx, "let pc = unlock");
            type(ctx, "in x");
            ctx.takeScreenshot("9-dedicated-server-debugger");
            Machine.State live = server.computeOnServer(s ->
                    ((ComputerBlockEntity) s.overworld().getBlockEntity(COMPUTER)).machine().state());
            check(live == Machine.State.WAITING_INPUT && signal(server) == 0,
                    "the debugger reached the real machine: state=" + live + " signal=" + signal(server));
            input.pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitTicks(5);

            plots(ctx, server, input);
        }
    }

    /** Someone else's plot: an ordinary player can use it but not change it; their own plot is theirs. */
    private static void plots(ClientGameTestContext ctx, TestDedicatedServerContext server, TestInput input) {
        java.util.UUID builder = new java.util.UUID(7, 7);
        BlockPos stake = new BlockPos(1040, 200, 0), torch = new BlockPos(1040, 200, 3), lever = new BlockPos(1041, 200, 3);
        server.runCommand("forceload add 1024 -16 1100 31");
        ctx.waitTicks(20);
        server.runCommand("fill 1030 199 -14 1090 199 20 minecraft:smooth_stone");
        server.runCommand("setblock 1040 200 3 minecraft:redstone_torch");
        server.runCommand("setblock 1041 200 3 minecraft:lever[face=floor,facing=north]");
        server.runCommand("setblock 1040 199 11 minecraft:dirt");            // the last block inside the plot
        server.runCommand("setblock 1040 199 12 minecraft:dirt");            // the first block outside it
        server.runCommand("setblock 1040 200 16 minecraft:redstone_torch");  // well outside
        String refused = server.computeOnServer(s -> Plots.of(s.overworld()).claim(s, builder, "Builder", stake, true));
        check(refused == null, "claiming a plot for the test should work: " + refused);

        server.runCommand("item replace entity @p weapon.mainhand with minecraft:stone 8");
        server.runCommand("tp @p 1040.5 200 1.5 0 30");
        ctx.waitTicks(30);

        input.lookAt(torch);
        ctx.waitTicks(2);
        input.holdMouseFor(InputConstants.MOUSE_BUTTON_LEFT, 10);
        ctx.waitTicks(10);
        check(block(server, torch).contains("redstone_torch"), "a visitor must not be able to break blocks in a plot: " + block(server, torch));

        input.lookAt(new BlockPos(1039, 199, 3));
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(10);
        check(block(server, new BlockPos(1039, 200, 3)).contains("air"), "a visitor must not be able to place blocks in a plot: " + block(server, new BlockPos(1039, 200, 3)));

        input.lookAt(lever);
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(10);
        check(block(server, lever).contains("powered=true"), "a visitor should still be able to pull a lever: " + block(server, lever));
        check(block(server, lever.north()).contains("air") && block(server, lever.above()).contains("air"), "pulling the lever must not place the held block");

        // an explosion on the border damages only what is outside
        server.runCommand("summon minecraft:tnt 1040.5 200.2 12.0 {fuse:1s}");
        ctx.waitTicks(30);
        check(block(server, new BlockPos(1040, 199, 12)).contains("air"), "the explosion should have destroyed the block outside the plot");
        check(block(server, new BlockPos(1040, 199, 11)).contains("dirt"), "the explosion must not damage the plot: " + block(server, new BlockPos(1040, 199, 11)));

        // outside any plot, the same player can break things as usual
        server.runCommand("tp @p 1040.5 200 14.5 0 30");
        ctx.waitTicks(20);
        input.lookAt(new BlockPos(1040, 200, 16));
        ctx.waitTicks(2);
        input.holdMouseFor(InputConstants.MOUSE_BUTTON_LEFT, 10);
        ctx.waitTicks(10);
        check(block(server, new BlockPos(1040, 200, 16)).contains("air"), "outside a plot, breaking should work: " + block(server, new BlockPos(1040, 200, 16)));

        // planting a stake by hand claims a plot, where its owner can build and break
        BlockPos mine = new BlockPos(1080, 200, 0);
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:plot_stake");
        server.runCommand("tp @p 1080.5 200 -1.5 0 40");
        ctx.waitTicks(30);
        input.lookAt(mine.below());
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(10);
        check(block(server, mine).contains("plot_stake"), "the stake should be planted: " + block(server, mine));
        int owned = server.computeOnServer(s -> Plots.count(s, s.getPlayerList().getPlayers().get(0).getUUID()));
        check(owned == 1, "planting a stake should claim one plot, found " + owned);
        ctx.takeScreenshot("p1-plot-stake");

        // a second stake is over the limit of one: it is handed back and nothing is claimed
        server.runCommand("item replace entity @p weapon.mainhand with minecorruption:plot_stake");
        server.runCommand("tp @p 1060.5 200 -1.5 0 40");       // clear of both plots
        ctx.waitTicks(30);
        input.lookAt(new BlockPos(1060, 199, 0));
        ctx.waitTicks(2);
        input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(10);
        check(!block(server, new BlockPos(1060, 200, 0)).contains("plot_stake"), "a stake over the limit should not stay planted");
        check(server.computeOnServer(s -> Plots.of(s.overworld()).all().size()) == 2, "no third plot should exist");

        // in their own plot they can break a block
        server.runCommand("setblock 1080 200 3 minecraft:redstone_torch");
        server.runCommand("tp @p 1080.5 200 1.5 0 30");
        ctx.waitTicks(30);
        input.lookAt(new BlockPos(1080, 200, 3));
        ctx.waitTicks(2);
        input.holdMouseFor(InputConstants.MOUSE_BUTTON_LEFT, 10);
        ctx.waitTicks(10);
        check(block(server, new BlockPos(1080, 200, 3)).contains("air"), "an owner should be able to break blocks in their plot");

        // breaking the stake gives the plot up
        input.lookAt(mine);
        ctx.waitTicks(2);
        input.holdMouseFor(InputConstants.MOUSE_BUTTON_LEFT, 40);
        ctx.waitTicks(10);
        check(block(server, mine).contains("air"), "the owner should be able to break their stake: " + block(server, mine));
        check(server.computeOnServer(s -> Plots.of(s.overworld()).all().size()) == 1, "breaking the stake should release the plot");
    }

    private static String block(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> s.overworld().getBlockState(pos).toString());
    }

    private static void type(ClientGameTestContext ctx, String line) {
        ctx.getInput().typeChars(line);
        ctx.getInput().pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(20);
    }

    private static int signal(TestServerContext server) {
        return server.computeOnServer(s -> s.overworld().getSignal(COMPUTER, Direction.NORTH));
    }

    private static boolean lampLit(TestServerContext server) {
        return server.computeOnServer(s -> s.overworld().getBlockState(LAMP).getValue(RedstoneLampBlock.LIT));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
