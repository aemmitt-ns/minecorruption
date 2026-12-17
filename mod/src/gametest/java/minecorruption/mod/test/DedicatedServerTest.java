package minecorruption.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import minecorruption.core.Machine;
import minecorruption.mod.ComputerBlockEntity;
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
        }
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
