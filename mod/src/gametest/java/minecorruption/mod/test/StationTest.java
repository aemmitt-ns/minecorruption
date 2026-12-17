package minecorruption.mod.test;

import minecorruption.core.Machine;
import minecorruption.core.RedstonePort;
import minecorruption.mod.ComputerBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Builds the relay station with its function and solves it in order, checking that
 * each computer's signal really does what the level depends on: door, cable, next computer.
 */
public class StationTest implements FabricClientGameTest {
    // the function is run from here; the building starts two blocks further south
    private static final int X = 40, Y = 200, Z = 0;
    private static final BlockPos GATE = at(2, 1, 8), LINK = at(2, 1, 16), VAULT = at(2, 1, 24), GUARD = at(2, 1, 32);

    private static BlockPos at(int x, int y, int z) {
        return new BlockPos(X + x, Y + y, Z + 2 + z);
    }

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Boolean.getBoolean("minecorruption.noClient")) return;     // only NoModTest runs in that mode
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            server.runCommand("time set noon");
            server.runCommand("fill 30 199 -12 50 199 44 minecraft:grass_block");
            server.runCommand("tp @p 40.5 200 -9.5 0 0");
            ctx.waitTicks(20);
            server.runCommand("execute as @p positioned " + X + " " + Y + " " + Z + " run function minecorruption:station");
            ctx.waitTicks(40);
            world.getConnection().waitForChunksRender();
            ctx.takeScreenshot("s1-station-outside");

            check(computer(server, GATE) != null && computer(server, LINK) != null && computer(server, VAULT) != null,
                    "the function should place three computers");
            check(!doorOpen(server, 8) && !doorOpen(server, 16) && !doorOpen(server, 24) && !doorOpen(server, 32), "all four doors should start shut");
            check(input(server, LINK) == 0, "the link receiver should start with no signal");
            String sign = server.computeOnServer(s -> String.valueOf(s.overworld().getBlockEntity(at(4, 2, 12))));
            check(sign.contains("Sign"), "the service note should be a sign, found " + sign);

            server.runCommand("tp @p 38.5 200 5.5 -35 5");
            ctx.waitTicks(20);
            ctx.takeScreenshot("s2-room1-gate");

            // 1: the gate. The password opens door 1; the relay power is a separate choice.
            type(server, GATE, "minecart");
            ctx.waitTicks(10);
            check(doorOpen(server, 8), "the gate's password should open door 1");
            check(input(server, LINK) == 0, "the password alone should not send anything down the cable");

            // full power is the obvious thing to try, and it is wrong: ten blocks of dust leave 5, not 3
            type(server, GATE, "f");
            ctx.waitTicks(10);
            check(input(server, LINK) == 5, "relay power f should arrive at the link receiver as 5, got " + input(server, LINK));
            type(server, LINK, "");
            ctx.waitTicks(10);
            check(state(server, LINK) == Machine.State.WAITING_INPUT && !doorOpen(server, 16), "the receiver should refuse signal 5");

            type(server, GATE, "d");
            ctx.waitTicks(10);
            check(input(server, LINK) == 3, "relay power d should arrive as 3, got " + input(server, LINK));
            server.runCommand("tp @p 38.5 200 12.5 -70 5");
            ctx.waitTicks(20);
            ctx.takeScreenshot("s3-room2-cable");

            // 2: the link receiver locks on, then wants the response to its challenge (kept in r10)
            type(server, LINK, "");
            ctx.waitTicks(10);
            int challenge = server.computeOnServer(s -> computer(s, LINK).machine().cpu().register(10));
            int response = (((challenge << 8) | (challenge >> 8)) + 0x1234) & 0xffff;
            type(server, LINK, String.format("%04x", response));
            ctx.waitTicks(10);
            check(doorOpen(server, 16), String.format("response %04x to challenge %04x should open door 2", response, challenge));

            // 3: the vault takes the password from the sign, opens door 3 and lights the lamp behind it
            type(server, VAULT, "minecart");
            ctx.waitTicks(10);
            check(!doorOpen(server, 24), "the vault must not accept the gate's password");
            type(server, VAULT, "amethyst");
            ctx.waitTicks(10);
            check(doorOpen(server, 24), "the vault's password should open door 3");
            check(server.computeOnServer(s -> s.overworld().getBlockState(at(2, 1, 25)).getValue(RedstoneLampBlock.LIT)),
                    "the vault should light the lamp behind it");
            server.runCommand("tp @p 39.5 200 20.5 -20 5");
            ctx.waitTicks(20);
            ctx.takeScreenshot("s4-room3-vault-open");

            // 4: the guard has no valid badge at all; too long an answer overwrites its authorisation word
            type(server, GUARD, "12345678");
            ctx.waitTicks(10);
            check(!doorOpen(server, 32), "an honest badge should not open door 4");
            type(server, GUARD, "AAAAAAAAOK");
            ctx.waitTicks(10);
            check(doorOpen(server, 32), "the overflow should open door 4");
            server.runCommand("tp @p 39.5 200 28.5 -20 5");
            ctx.waitTicks(20);
            ctx.takeScreenshot("s5-room4-guard-open");
            server.runCommand("tp @p 40.5 200 -9.5 0 0");
            ctx.waitTicks(20);
            ctx.takeScreenshot("s6-station-all-open");
        }
    }

    /** Answers a computer's prompt directly, as its terminal would. */
    private static void type(TestServerContext server, BlockPos pos, String line) {
        server.runOnServer(s -> {
            Machine m = computer(s, pos).machine();
            if (m.state() != Machine.State.WAITING_INPUT) throw new AssertionError("computer at " + pos + " is not waiting: " + m.state());
            m.provideInput(line.getBytes());
        });
    }

    private static ComputerBlockEntity computer(MinecraftServer server, BlockPos pos) {
        return server.overworld().getBlockEntity(pos) instanceof ComputerBlockEntity c ? c : null;
    }

    private static ComputerBlockEntity computer(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> computer(s, pos));
    }

    private static Machine.State state(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> computer(s, pos).machine().state());
    }

    /** Signal arriving at a computer's left side: where the cable comes in. */
    private static int input(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> computer(s, pos).machine().redstone().input(RedstonePort.LEFT));
    }

    private static boolean doorOpen(TestServerContext server, int z) {
        return server.computeOnServer(s -> s.overworld().getBlockState(at(1, 0, z)).getValue(DoorBlock.OPEN));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
