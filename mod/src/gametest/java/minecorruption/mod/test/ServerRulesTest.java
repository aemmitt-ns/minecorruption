package minecorruption.mod.test;

import java.util.UUID;
import minecorruption.mod.ComputerBlockEntity;
import minecorruption.mod.Minecorruption;
import minecorruption.mod.Plots;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Blocks;

/**
 * The things a public server leans on: the world's own machinery cannot reach into a plot
 * from outside it, the items can be crafted, and a datapack reload leaves running computers be.
 */
public class ServerRulesTest implements FabricClientGameTest {
    private static final BlockPos STAKE = new BlockPos(100, 200, 100);
    private static final int Y = 200, EDGE = STAKE.getX() + Plots.REACH - 1;     // the plot's last column to the east; EDGE + 1 is outside

    @Override public void runTest(ClientGameTestContext ctx) {
        if (Tests.skip(this)) return;
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            server.runCommand("gamemode creative @p");          // the floor is laid after the area loads: no harm in the fall
            server.runCommand("tp @p 114.5 203 100.5 90 30");
            ctx.waitTicks(40);
            world.getConnection().waitForChunksRender();
            server.runCommand("fill 96 199 84 124 199 150 minecraft:smooth_stone");
            server.runCommand("fill 96 200 84 124 206 150 minecraft:air");
            server.runCommand("tp @p 114.5 201 100.5 90 30");
            ctx.waitTicks(5);
            check(block(server, 107, 104).equals("minecraft:air") && server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(107, 199, 104)).is(Blocks.SMOOTH_STONE)),
                    "the test's floor was not laid");
            String refused = server.computeOnServer(s -> Plots.of(s.overworld()).claim(s, new UUID(7, 7), "Neighbour", STAKE, true));
            check(refused == null, "the plot should be claimed: " + refused);
            check(server.computeOnServer(s -> Plots.of(s.overworld()).at(new BlockPos(EDGE, Y, 100)) != null
                    && Plots.of(s.overworld()).at(new BlockPos(EDGE + 1, Y, 100)) == null), "the test has the plot's edge in the wrong place");

            // a piston outside, pushing a block towards the plot: refused. The same thing away from any plot: works.
            piston(server, 99);
            piston(server, 140);
            ctx.waitTicks(20);
            check(block(server, EDGE, 99).equals("minecraft:air") && block(server, EDGE + 1, 99).equals("minecraft:stone"),
                    "a piston must not push a block into a plot: " + block(server, EDGE, 99) + " / " + block(server, EDGE + 1, 99));
            check(block(server, EDGE, 140).equals("minecraft:stone"), "away from plots a piston should push as usual, found " + block(server, EDGE, 140));

            // a sticky piston outside, pulling a block out of the plot: refused
            server.runCommand("setblock " + EDGE + " " + Y + " 96 minecraft:gold_block");
            server.runCommand("setblock " + (EDGE + 2) + " " + Y + " 96 minecraft:sticky_piston[facing=west]");
            server.runCommand("setblock " + (EDGE + 3) + " " + Y + " 96 minecraft:redstone_block");
            ctx.waitTicks(10);
            server.runCommand("setblock " + (EDGE + 3) + " " + Y + " 96 minecraft:air");
            ctx.waitTicks(20);
            check(block(server, EDGE, 96).equals("minecraft:gold_block"), "a sticky piston must not pull a block out of a plot, found " + block(server, EDGE, 96));

            // a dispenser outside, pointing in, with a bucket of water
            server.runCommand("setblock " + (EDGE + 1) + " " + Y + " 90 minecraft:dispenser[facing=west]{Items:[{Slot:0b,id:\"minecraft:water_bucket\",count:1}]}");
            server.runCommand("setblock " + (EDGE + 1) + " " + (Y + 1) + " 90 minecraft:redstone_block");
            ctx.waitTicks(20);
            check(block(server, EDGE, 90).equals("minecraft:air"), "a dispenser must not empty a bucket into a plot, found " + block(server, EDGE, 90));

            // water poured just outside spreads away from the plot, not into it
            server.runCommand("setblock " + (EDGE + 1) + " " + Y + " 110 minecraft:water");
            ctx.waitTicks(60);
            check(block(server, EDGE + 2, 110).equals("minecraft:water"), "water should spread over open ground, found " + block(server, EDGE + 2, 110));
            check(block(server, EDGE, 110).equals("minecraft:air"), "water must not flow into a plot, found " + block(server, EDGE, 110));
            ctx.takeScreenshot("r1-plot-edge");

            // water poured inside flows about inside, and out
            server.runCommand("setblock " + (EDGE - 4) + " " + Y + " 104 minecraft:water");
            ctx.waitTicks(60);
            check(block(server, EDGE - 2, 104).equals("minecraft:water"), "inside a plot water should flow as usual, found " + block(server, EDGE - 2, 104));

            // fire set beside wood in a plot does not take hold of it
            server.runCommand("gamerule fire_spread_radius_around_player -1");
            server.runCommand("fill " + (EDGE - 9) + " " + Y + " 92 " + (EDGE - 7) + " " + (Y + 2) + " 94 minecraft:oak_planks");
            server.runCommand("fill " + (EDGE + 6) + " " + Y + " 130 " + (EDGE + 8) + " " + (Y + 2) + " 132 minecraft:oak_planks");
            server.runCommand("gamerule random_tick_speed 300");
            for (int i = 0; i < 3; i++) {
                server.runCommand("fill " + (EDGE - 9) + " " + (Y + 3) + " 92 " + (EDGE - 7) + " " + (Y + 3) + " 94 minecraft:fire");
                server.runCommand("fill " + (EDGE + 6) + " " + (Y + 3) + " 130 " + (EDGE + 8) + " " + (Y + 3) + " 132 minecraft:fire");
                ctx.waitTicks(100);
            }
            server.runCommand("gamerule random_tick_speed 3");
            int inside = planks(server, EDGE - 9, 92), outside = planks(server, EDGE + 6, 130);
            check(inside == 27, "wood in a plot must not burn: " + inside + " of 27 planks left");
            check(outside < 27, "the same pile outside a plot should have burned (it is the control): " + outside + " of 27 left");

            // the items can be crafted
            for (String item : new String[] {"computer", "debugger", "programmer", "disk", "plot_stake"}) {
                check(server.computeOnServer(s -> s.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, Minecorruption.id(item))).isPresent()),
                        "there should be a recipe for " + item);
            }

            // a lock that opens for a moment, shuts, and starts itself over with a clear screen
            server.runCommand("fill 122 199 96 136 199 106 minecraft:smooth_stone");
            server.runCommand("setblock 128 200 102 minecorruption:computer[facing=north]");
            server.runCommand("setblock 128 200 103 minecraft:redstone_lamp");
            server.runCommand("minecorruption flash 128 200 102 minecorruption:turnstile");
            server.runCommand("tp @p 128.5 200 99.5 0 20");
            ctx.waitTicks(20);
            BlockPos turnstile = new BlockPos(128, 200, 102), lamp = new BlockPos(128, 200, 103);
            check(screen(server, turnstile).contains("Word?"), "the turnstile should be asking: " + screen(server, turnstile));
            server.runOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(turnstile)).machine().provideInput("open".getBytes()));
            ctx.waitTicks(20);
            check(lit(server, lamp) && screen(server, turnstile).contains("Go through."), "the right word should open it: " + screen(server, turnstile));
            ctx.waitTicks(30);
            check(lit(server, lamp), "and it should still be open a couple of seconds later");
            ctx.waitTicks(30);
            check(!lit(server, lamp), "then shut by itself");
            String restarted = screen(server, turnstile);
            check(restarted.contains("Word?") && !restarted.contains("Go through."), "and start over with a clear screen: " + restarted);

            // the plot's owner uses the Programmer on the stake to restart every computer in the plot
            server.runOnServer(s -> {
                var player = s.getPlayerList().getPlayers().get(0);
                check(Plots.of(s.overworld()).claim(s, player.getUUID(), "Tester", new BlockPos(132, 200, 100), true) == null, "the test plot should be claimed");
            });
            server.runCommand("setblock 132 200 100 minecorruption:plot_stake");
            server.runCommand("setblock 126 200 102 minecorruption:computer[facing=north]");
            server.runCommand("minecorruption flash 126 200 102 minecorruption:door");
            ctx.waitTicks(10);
            BlockPos door = new BlockPos(126, 200, 102);
            server.runOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(door)).machine().provideInput("hunter2".getBytes()));
            ctx.waitTicks(10);
            check(server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(door)).machine().state()) == minecorruption.core.Machine.State.HALTED,
                    "the door lock should be open and finished");
            server.runCommand("item replace entity @p weapon.mainhand with minecorruption:programmer");
            ctx.waitTicks(5);
            ctx.getInput().lookAt(new BlockPos(132, 200, 100));
            ctx.waitTicks(2);
            ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(10);
            check(server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(door)).machine().state()) == minecorruption.core.Machine.State.WAITING_INPUT,
                    "using the Programmer on the stake should reboot the plot's computers");
            check(server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(door)).machine().redstone().output(minecorruption.core.RedstonePort.BACK)) == 0,
                    "and shut what they had opened");
            server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");

            // a supply chest, in someone else's plot: everyone who opens it gets a full copy, and it never empties
            BlockPos chest = new BlockPos(110, 200, 100);
            server.runCommand("setblock 110 200 100 minecraft:chest[facing=east]");
            server.runCommand("minecorruption supply add 110 200 100");
            server.runCommand("tp @p 112.5 200 100.5 90 20");
            ctx.waitTicks(10);
            for (int visit = 0; visit < 2; visit++) {
                ctx.getInput().lookAt(chest);
                ctx.waitTicks(2);
                ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
                ctx.waitTicks(10);
                String got = server.computeOnServer(s -> {
                    var player = s.getPlayerList().getPlayers().get(0);
                    if (!(player.containerMenu instanceof net.minecraft.world.inventory.ChestMenu menu)) return "no chest window (" + player.containerMenu.getClass().getSimpleName() + ")";
                    StringBuilder all = new StringBuilder();
                    for (int slot = 0; slot < 27; slot++) {
                        var stack = menu.getContainer().getItem(slot);
                        if (!stack.isEmpty()) all.append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath()).append('x').append(stack.getCount()).append(' ');
                    }
                    menu.getContainer().clearContent();         // take the lot
                    return all.toString();
                });
                check(got.startsWith("computerx8 debuggerx1 programmerx1 plot_stakex1 diskx1 diskx1 redstonex64 ") && got.contains("iron_doorx4") && got.endsWith("oak_signx8 ")
                        && got.trim().split(" ").length == 27, "visit " + visit + ": a supply chest should hand out the full kit, gave: " + got);
                if (visit == 0) ctx.takeScreenshot("r2-supply-chest");
                ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
                ctx.waitTicks(5);
            }
            check(server.computeOnServer(s -> ((net.minecraft.world.Container) s.overworld().getBlockEntity(chest)).getItem(0).getCount()) == 8,
                    "and the chest itself should be untouched");
            // however many stakes someone takes, they can hold one plot
            String second = server.computeOnServer(s -> Plots.of(s.overworld()).claim(s, s.getPlayerList().getPlayers().get(0).getUUID(), "Tester", new BlockPos(300, 200, 300), false));
            check(second != null && second.contains("already have a plot"), "a second plot should be refused: " + second);
            // a supply chest outside every plot cannot be blown up, nor the block it stands on
            server.runCommand("forceload add 392 392 408 408");
            ctx.waitTicks(20);
            server.runCommand("fill 398 199 398 402 199 402 minecraft:dirt");
            server.runCommand("setblock 400 200 400 minecraft:chest");
            server.runCommand("minecorruption supply add 400 200 400");
            server.runCommand("summon minecraft:tnt 401.5 200.2 400.5 {fuse:1s}");
            ctx.waitTicks(40);
            check(server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(400, 200, 400)).toString()).contains("chest")
                    && server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(400, 199, 400)).toString()).contains("dirt"),
                    "an explosion must not destroy a supply chest or what it stands on");
            check(server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(401, 199, 400)).toString()).contains("air"),
                    "though it should still damage the ground beside it");
            server.runCommand("minecorruption supply remove 400 200 400");
            server.runCommand("minecorruption supply remove 110 200 100");
            check(server.computeOnServer(s -> minecorruption.mod.Supplies.of(s.overworld()).all().isEmpty()), "removing it should make it an ordinary chest again");

            // reloading datapacks does not disturb a computer whose firmware has not changed
            server.runCommand("setblock 114 200 104 minecorruption:computer[facing=north]");
            server.runCommand("minecorruption flash 114 200 104 minecorruption:notes");
            ctx.waitTicks(10);
            BlockPos computer = new BlockPos(114, 200, 104);
            long before = server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(computer)).machine().steps());
            check(before > 0, "the computer should have run");
            server.runCommand("reload");
            ctx.waitTicks(60);
            long after = server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(computer)).machine().steps());
            String text = server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(computer)).terminalText());
            check(after == before && text.contains("NOTEPAD"), "a reload with nothing changed should leave the computer as it was: " + before + " -> " + after);
        }
    }

    private static void piston(TestServerContext server, int z) {
        server.runCommand("setblock " + (EDGE + 1) + " " + Y + " " + z + " minecraft:stone");
        server.runCommand("setblock " + (EDGE + 2) + " " + Y + " " + z + " minecraft:piston[facing=west]");
        server.runCommand("setblock " + (EDGE + 3) + " " + Y + " " + z + " minecraft:redstone_block");
    }

    private static String block(TestServerContext server, int x, int z) {
        return server.computeOnServer(s -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                s.overworld().getBlockState(new BlockPos(x, Y, z)).getBlock()).toString());
    }

    private static int planks(TestServerContext server, int x0, int z0) {
        return server.computeOnServer(s -> {
            int n = 0;
            for (BlockPos pos : BlockPos.betweenClosed(x0, Y, z0, x0 + 2, Y + 2, z0 + 2)) if (s.overworld().getBlockState(pos).is(Blocks.OAK_PLANKS)) n++;
            return n;
        });
    }

    private static String screen(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> ((ComputerBlockEntity) s.overworld().getBlockEntity(pos)).terminalText());
    }

    private static boolean lit(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> s.overworld().getBlockState(pos).getValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
