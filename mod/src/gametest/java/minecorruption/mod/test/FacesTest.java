package minecorruption.mod.test;

import minecorruption.core.RedstonePort;
import minecorruption.mod.ComputerBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.RedstoneLampBlock;

/**
 * Every face of the computer puts out its signal: to something right against the face, and
 * through a solid block against the face to whatever is on that block's far side.
 */
public class FacesTest implements FabricClientGameTest {
    private static final BlockPos COMPUTER = new BlockPos(0, 205, 3);
    // world direction of faces 0-5 (front back left right top bottom) for a computer facing north
    private static final Direction[] SIDES = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP, Direction.DOWN};

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Tests.skip(this)) return;
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            server.runCommand("gamemode creative @p");
            server.runCommand("tp @p 0.5 205 -3.5 0 0");
            ctx.waitTicks(40);
            world.getConnection().waitForChunksRender();
            set(server, COMPUTER, "minecorruption:computer[facing=north]");
            ctx.waitTicks(10);

            // a lamp right against each face
            for (Direction side : SIDES) set(server, COMPUTER.relative(side), "minecraft:redstone_lamp");
            ctx.waitTicks(5);
            for (int face = 0; face < 6; face++) {
                drive(server, face, 15);
                ctx.waitTicks(6);
                for (int other = 0; other < 6; other++) {
                    check(lit(server, COMPUTER.relative(SIDES[other])) == (other == face),
                            "with the " + RedstonePort.FACES.get(face) + " face on, the lamp against the " + RedstonePort.FACES.get(other)
                                    + " face should be " + (other == face ? "lit" : "dark"));
                }
                drive(server, face, 0);
                ctx.waitTicks(6);
                check(!lit(server, COMPUTER.relative(SIDES[face])), "the lamp against the " + RedstonePort.FACES.get(face) + " face should go out again");
            }
            ctx.takeScreenshot("f1-faces");

            // a solid block against each face, and the lamp on the far side of it
            for (Direction side : SIDES) {
                set(server, COMPUTER.relative(side), "minecraft:stone");
                set(server, COMPUTER.relative(side, 2), "minecraft:redstone_lamp");
            }
            ctx.waitTicks(5);
            for (int face = 0; face < 6; face++) {
                drive(server, face, 15);
                ctx.waitTicks(6);
                for (int other = 0; other < 6; other++) {
                    check(lit(server, COMPUTER.relative(SIDES[other], 2)) == (other == face),
                            "with the " + RedstonePort.FACES.get(face) + " face on, the lamp beyond the block against the "
                                    + RedstonePort.FACES.get(other) + " face should be " + (other == face ? "lit" : "dark"));
                }
                drive(server, face, 0);
                ctx.waitTicks(6);
            }

            // breaking a computer while a face is on lets go of what it was powering
            drive(server, 5, 15);
            ctx.waitTicks(6);
            check(lit(server, COMPUTER.relative(Direction.DOWN, 2)), "the lamp under the floor block should be lit");
            set(server, COMPUTER, "minecraft:air");
            ctx.waitTicks(6);
            check(!lit(server, COMPUTER.relative(Direction.DOWN, 2)), "breaking the computer should put out the lamp under the floor block");
            set(server, COMPUTER, "minecorruption:computer[facing=north]");
            ctx.waitTicks(10);

            // a look at the wiring: straight runs, corners, a crossing and a climb, half of it live
            server.runCommand("fill -6 209 10 6 209 20 minecraft:smooth_stone");
            server.runCommand("fill -5 210 12 5 210 12 minecraft:redstone_wire");
            server.runCommand("fill 0 210 12 0 210 18 minecraft:redstone_wire");
            server.runCommand("fill -5 210 16 0 210 16 minecraft:redstone_wire");
            server.runCommand("setblock -5 210 11 minecraft:redstone_block");
            server.runCommand("fill 2 210 15 5 210 15 minecraft:redstone_wire");
            server.runCommand("fill 5 210 16 5 210 18 minecraft:redstone_wire");
            server.runCommand("fill -3 210 14 -3 210 18 minecraft:redstone_wire");       // crosses the run along z=16
            server.runCommand("setblock 3 210 18 minecraft:stone");
            server.runCommand("setblock 3 211 18 minecraft:redstone_wire");
            server.runCommand("setblock 4 210 18 minecraft:redstone_wire");
            server.runCommand("setblock 0 214 8 minecraft:glass");
            server.runCommand("tp @p 0.5 215 8.9 0 48");
            ctx.getInput().resizeWindow(1280, 720);
            ctx.waitTicks(30);
            ctx.takeScreenshot("f2-wire");
            ctx.getInput().resizeWindow(854, 480);
            server.runCommand("tp @p 0.5 205 -3.5 0 0");
            ctx.waitTicks(10);

            // the resource pack built for players without the mod is one this version of the game accepts,
            // and with it switched on the note block states that stand for a computer are drawn as one
            String pack = ctx.computeOnClient(c -> {
                c.getResourcePackRepository().reload();
                var found = c.getResourcePackRepository().getPack("file/minecorruption-resource-pack.zip");
                return found == null ? "missing; the game sees " + c.getResourcePackRepository().getAvailableIds() : found.getCompatibility().name();
            });
            check(pack.equals("COMPATIBLE"), "the resource pack should be offered and compatible: " + pack);
            ctx.runOnClient(c -> {
                java.util.List<String> selected = new java.util.ArrayList<>(c.getResourcePackRepository().getSelectedIds());
                selected.add("file/minecorruption-resource-pack.zip");
                c.getResourcePackRepository().setSelected(selected);
                c.reloadResourcePacks();
            });
            ctx.waitTicks(100);
            server.runCommand("fill -6 220 10 6 220 16 minecraft:smooth_stone");
            server.runCommand("setblock -5 221 14 minecraft:note_block");
            for (int note = 1; note <= 12; note++) {
                int x = -4 + (note - 1) % 6 * 2, z = note <= 6 ? 14 : 12;
                server.runCommand("setblock " + x + " 221 " + z + " minecraft:note_block[instrument=custom_head,note=" + note + ",powered=" + (note % 2 == 0) + "]");
            }
            server.runCommand("setblock -5 221 12 minecraft:note_block[instrument=custom_head,note=13]");
            server.runCommand("item replace entity @p hotbar.0 with minecraft:blast_furnace[item_model=\"minecorruption:computer\"]");
            server.runCommand("item replace entity @p hotbar.1 with minecraft:recovery_compass[item_model=\"minecorruption:debugger\"]");
            server.runCommand("item replace entity @p hotbar.2 with minecraft:clock[item_model=\"minecorruption:programmer\"]");
            server.runCommand("item replace entity @p hotbar.3 with minecraft:music_disc_13[item_model=\"minecorruption:disk\"]");
            server.runCommand("item replace entity @p hotbar.4 with minecraft:end_rod[item_model=\"minecorruption:plot_stake\"]");
            server.runCommand("setblock 0 224 5 minecraft:glass");
            server.runCommand("tp @p 0.5 225 5.9 0 35");
            ctx.getInput().resizeWindow(1280, 720);
            ctx.waitTicks(30);
            ctx.takeScreenshot("f3-pack-note-blocks");
            ctx.getInput().resizeWindow(854, 480);
            server.runCommand("tp @p 0.5 205 -3.5 0 0");
            ctx.waitTicks(10);

            // a signal arriving at one face is read on that face alone
            set(server, COMPUTER.below(), "minecraft:redstone_block");
            ctx.waitTicks(6);
            for (int face = 0; face < 6; face++) {
                int f = face;
                int in = server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(COMPUTER)).machine().redstone().input(f));
                check((in > 0) == (face == 5), "a signal under the computer should be read on the bottom face only; " + RedstonePort.FACES.get(face) + " reads " + in);
            }
        }
    }

    private static void set(TestServerContext server, BlockPos pos, String block) {
        server.runCommand("setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + block);
    }

    private static void drive(TestServerContext server, int face, int level) {
        server.runOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(COMPUTER)).machine().redstone().write(RedstonePort.OUT + face, level));
    }

    private static boolean lit(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> s.overworld().getBlockState(pos).getValue(RedstoneLampBlock.LIT));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
