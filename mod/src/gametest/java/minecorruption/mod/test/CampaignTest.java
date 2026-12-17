package minecorruption.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import minecorruption.core.Machine;
import minecorruption.mod.ComputerBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.DoorBlock;

/**
 * Builds the campaign hall with its function and opens every lock, using the real button,
 * levers and dust for the three locks that have no typing. Checks each lock opens its own
 * door and only that, that the slots stay shut, and that the vault takes the collected letters.
 */
public class CampaignTest implements FabricClientGameTest {
    private static final int X = 40, Y = 200, Z = 0;       // where the function is run from

    private static BlockPos at(int x, int y, int z) {
        return new BlockPos(X + x, Y + y, Z + 2 + z);
    }

    private static String cmd(int x, int y, int z) {
        BlockPos p = at(x, y, z);
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static final BlockPos MEMORY = at(-4, 1, 4), SCRAMBLE = at(-4, 1, 10), SUM = at(-4, 1, 16), COUNT = at(-4, 1, 22),
            DICE = at(-4, 1, 28), SEQUENCE = at(4, 1, 4), SIGNAL = at(4, 1, 28), VAULT = at(2, 1, 39);
    // each lock's door: on its right-hand side
    private static final BlockPos[] WEST_DOORS = {at(-4, 0, 3), at(-4, 0, 9), at(-4, 0, 15), at(-4, 0, 21), at(-4, 0, 27)};
    private static final BlockPos SEQUENCE_DOOR = at(4, 0, 5), SIGNAL_DOOR = at(4, 0, 29), VAULT_DOOR = at(1, 0, 39);
    private static final BlockPos[] SLOT_DOORS = {at(4, 0, 11), at(4, 0, 17), at(4, 0, 35)};

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Boolean.getBoolean("minecorruption.noClient")) return;     // only NoModTest runs in that mode
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            server.runCommand("time set noon");
            server.runCommand("fill 30 199 -12 50 199 50 minecraft:grass_block");
            server.runCommand("tp @p 40.5 200 -9.5 0 0");
            ctx.waitTicks(20);
            server.runCommand("execute as @p positioned " + X + " " + Y + " " + Z + " run function minecorruption:campaign");
            ctx.waitTicks(40);
            world.getConnection().waitForChunksRender();
            ctx.takeScreenshot("c1-campaign-outside");
            server.runCommand("tp @p 40.5 200 4.5 0 5");
            ctx.waitTicks(20);
            ctx.takeScreenshot("c2-campaign-hall");

            for (BlockPos door : WEST_DOORS) check(!open(server, door), "doors should start shut: " + door);
            check(!open(server, SEQUENCE_DOOR) && !open(server, SIGNAL_DOOR) && !open(server, VAULT_DOOR), "doors should start shut");
            String letter = server.computeOnServer(s -> String.valueOf(s.overworld().getBlockEntity(at(-5, 0, 3))));
            check(letter.contains("Sign"), "lock 1 should have a letter sign in its nook, found " + letter);

            // the three typed locks with fixed answers
            type(server, MEMORY, "cobblestone");
            type(server, SCRAMBLE, "glowstone");
            type(server, SUM, "torch");
            ctx.waitTicks(10);
            check(open(server, WEST_DOORS[0]) && open(server, WEST_DOORS[1]) && open(server, WEST_DOORS[2]), "locks 1 to 3 should open their doors");
            check(!open(server, WEST_DOORS[3]) && !open(server, WEST_DOORS[4]), "locks 4 and 5 should still be shut");

            // lock 4: five presses of the real button, then a pause
            BlockPos button = at(-3, 1, 23);
            server.runCommand("tp @p " + (X - 0.5) + " 200 " + (Z + 2 + 23.5) + " 90 0");
            ctx.waitTicks(20);
            for (int i = 0; i < 5; i++) {
                click(ctx, button);
                ctx.waitTicks(26);          // a stone button stays in for a second
            }
            check(!open(server, WEST_DOORS[3]), "lock 4 should not open until the presses have stopped for a while");
            ctx.waitTicks(120);
            check(open(server, WEST_DOORS[3]), "five presses and a pause should open lock 4: " + state(server, COUNT));

            // lock 5: the challenge is in r10; the answer is three times it
            int challenge = server.computeOnServer(s -> computer(s, DICE).machine().cpu().register(10));
            type(server, DICE, String.format("%04x", challenge * 3 & 0xffff));
            ctx.waitTicks(10);
            check(open(server, WEST_DOORS[4]), "three times the challenge should open lock 5");

            // lock 6: left lever on, top lever on, left lever off, by clicking the real levers
            BlockPos left = at(3, 1, 3), top = at(3, 2, 4);
            server.runCommand("tp @p " + (X + 1.5) + " 200 " + (Z + 2 + 3.5) + " -90 0");
            ctx.waitTicks(20);
            click(ctx, top);                // a wrong start: top first
            click(ctx, left);
            check(!open(server, SEQUENCE_DOOR), "the levers in the wrong order should not open lock 6");
            click(ctx, top);
            click(ctx, left);               // both off again
            click(ctx, left);
            click(ctx, top);
            check(!open(server, SEQUENCE_DOOR), "lock 6 should wait for the last move");
            click(ctx, left);
            check(open(server, SEQUENCE_DOOR), "left on, top on, left off should open lock 6: " + state(server, SEQUENCE));

            // lock 7: only the lever whose signal arrives as 10 will do
            server.runCommand("setblock " + cmd(4, 2, 26) + " minecraft:lever[face=wall,facing=west,powered=true]");    // the nearest: too strong
            ctx.waitTicks(10);
            int near = server.computeOnServer(s -> computer(s, SIGNAL).machine().redstone().input(2));
            check(near == 14 && !open(server, SIGNAL_DOOR), "the nearest lever should arrive as 14 and be refused, got " + near);
            server.runCommand("setblock " + cmd(4, 2, 26) + " minecraft:lever[face=wall,facing=west,powered=false]");
            server.runCommand("setblock " + cmd(4, 2, 22) + " minecraft:lever[face=wall,facing=west,powered=true]");
            ctx.waitTicks(10);
            int right = server.computeOnServer(s -> computer(s, SIGNAL).machine().redstone().input(2));
            check(right == 10 && open(server, SIGNAL_DOOR), "the third lever should arrive as 10 and open lock 7, got " + right);
            server.runCommand("tp @p 40.5 200 24.5 -60 10");
            ctx.waitTicks(20);
            ctx.takeScreenshot("c3-campaign-signal");

            // the slots do nothing until someone puts a level in them
            for (BlockPos door : SLOT_DOORS) check(!open(server, door), "an empty slot's door should stay shut: " + door);

            // the vault takes the seven letters
            type(server, VAULT, "pistons");
            ctx.waitTicks(10);
            check(open(server, VAULT_DOOR), "the vault should open for the letters behind the doors");
            server.runCommand("tp @p 40.5 200 36.5 0 5");
            ctx.waitTicks(20);
            ctx.takeScreenshot("c4-campaign-vault-open");
        }
    }

    /** Right-clicks a block as the player, and gives the world a moment to react. */
    private static void click(ClientGameTestContext ctx, BlockPos pos) {
        ctx.getInput().lookAt(pos);
        ctx.waitTicks(2);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(6);
    }

    private static void type(TestServerContext server, BlockPos pos, String line) {
        server.runOnServer(s -> {
            Machine m = computer(s, pos).machine();
            if (m.state() != Machine.State.WAITING_INPUT) throw new AssertionError("computer at " + pos + " is not waiting: " + m.state());
            m.provideInput(line.getBytes());
        });
    }

    private static ComputerBlockEntity computer(MinecraftServer server, BlockPos pos) {
        return (ComputerBlockEntity) server.overworld().getBlockEntity(pos);
    }

    private static String state(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> String.valueOf(computer(s, pos).machine().state()));
    }

    private static boolean open(TestServerContext server, BlockPos door) {
        return server.computeOnServer(s -> s.overworld().getBlockState(door).getValue(DoorBlock.OPEN));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
