# Running a Minecorruption server

This is for whoever runs the server. Players need nothing but the address: a client
without the mod can join and play; a client with the mod gets the full screens and can
write programs.

## What you need

- **Minecraft 26.4**, as a **Fabric** server (Fabric Loader 0.20.1 or newer), on **Java 25**.
- In the server's `mods` folder:
  - **Fabric API** for 26.4
  - **the Minecorruption jar**, built with `./gradlew :mod:build` (it appears in
    `mod/build/libs/`). The emulator and Polymer, the library that lets clients without
    the mod join, are inside it; there is nothing else to install.

Players who want the full experience put the same two jars in their own `mods` folder.

## What players without the mod get

They can join, walk about, use every lock's terminal and the debugger, and stake a plot.
The computer looks like a blast furnace to them, a disk like a music disc, and the
terminal and debugger are plain dialog windows. They cannot write programs: the in-game
editor needs the mod.

### The wire look, for players without the mod

Players with the mod see redstone dust drawn as red wire. To give everyone else the same
look, offer them the resource pack that the build makes alongside the mod:

    ./gradlew :mod:resourcePack

writes `mod/build/libs/minecorruption-resource-pack.zip` and prints its SHA-1. Put the
zip somewhere players can download it directly (a file on your own web space, or an asset
on a GitHub release: the address must return the zip itself, not a page about it), then
in `server.properties`:

    resource-pack=https://example.com/minecorruption-resource-pack.zip
    resource-pack-sha1=<the SHA-1 the build printed>
    require-resource-pack=false

Each player is asked once whether to accept it. With `require-resource-pack=true` a
player who declines cannot join, so leave it `false` unless you mean that. Rebuild and
update both lines whenever the pack changes; the SHA-1 is how clients know to fetch it
again. Players who have the mod already have these textures and lose nothing by accepting.

The pack only restyles redstone dust. It does not make the computer or the other items
look like the mod's own: without the mod those stay the furnace, compass, clock and so on.

## Settings worth a look

In `server.properties`:

| Setting | Suggestion | Why |
|---|---|---|
| `spawn-protection` | `0`, or build the levels outside it | inside spawn protection, only operators can press buttons, flip levers or use computers |
| `gamemode` | `survival` or `adventure` | plots protect builds either way; adventure also stops digging everywhere else |
| `enforce-secure-profile` | your choice | nothing in the mod depends on it |

A player's programs run on the server: 2000 instructions per computer per tick while a
program is running, and none while it waits for input or has finished. Nothing a
program does can reach outside its own computer and the redstone around it.

## Getting the items

All five can be crafted (any of these can be changed or removed with a datapack, like
vanilla recipes):

| Item | Recipe |
|---|---|
| Lock Computer | iron ingots around a glass pane, comparator and redstone, with redstone at the bottom middle: `III` / `GCR` / `IRI` |
| Debugger | an amethyst shard over redstone, with iron ingots left, right and below: ` A ` / `IRI` / ` I ` |
| Programmer | iron ingots down both sides; glass pane, redstone, stone button down the middle |
| Disk (makes 2) | an iron ingot, paper and redstone, anywhere in the grid |
| Plot Stake | gold nugget over red dye over a stick |

Operators can also `/give @s minecorruption:computer` (`debugger`, `programmer`, `disk`,
`plot_stake`), and find them in the creative Redstone tab.

## Plots

A player plants a **Plot Stake** to claim the 24 by 24 blocks around it, from the bottom
of the world to the top. Breaking the stake gives the plot up.

Inside someone else's plot a visitor can walk, look, and use what is there to be used:
computers, buttons, levers, doors, trapdoors and gates. They cannot break, place or open
anything else. From outside a plot, none of these can reach in:

- explosions (the blocks are untouched; players and mobs can still be hurt)
- pistons, pushing in or pulling out
- flowing water and lava
- fire: inside a plot it does not spread or burn anything, wherever it started
- dispensers pointed over the edge

Not covered: mobs that move blocks (endermen), minecarts and other entities crossing the
edge, and plants growing across it. Operators can always build anywhere.

Each player may hold one plot by default.

    /minecorruption plots list             the plots in this dimension
    /minecorruption plots limit <count>    how many each player may hold
    /minecorruption plots remove <pos>     remove the plot at a position

## Computers

Whoever places a computer owns it; so does the owner of the plot it stands in. Only an
owner or an operator can open the editor on it, which also means only they can read its
program's source. Anyone can use its terminal, and anyone can debug it: the debugger
works on a private copy, so nothing done there affects the real computer.

A computer's drive takes one disk. Anyone can put a disk in or take it out unless the
drive is locked (the editor's Lock drive button, or the command below), so lock the drive
of any level that depends on its disk.

Operator commands (the same permission as `/setblock`):

    /minecorruption list                              the firmware the server knows
    /minecorruption flash <pos> <firmware>            install firmware on a computer
    /minecorruption secret <pos> <password>           set a computer's security-module password
    /minecorruption reboot <pos>                      restart a computer
    /minecorruption open <pos> <players>              open a computer's terminal for players
    /minecorruption disk blank                        give yourself a blank disk
    /minecorruption disk program <firmware>           give yourself a disk with that program on it
    /minecorruption drive <pos> lock | unlock         whether only owners may change the disk
    /minecorruption drive <pos> empty | blank         take the disk out, or put a blank one in
    /minecorruption drive <pos> program <firmware>    put a program disk in

## Ready-made levels

Two sets of levels build themselves where you stand:

    /function minecorruption:campaign      the vault wing: nine locks, with slots for your own
    /function minecorruption:station       the relay station: four rooms

Stand on clear, flat ground with plenty of room around you, and try it in a spare corner first to see how much space each takes.
Stake a plot over the result (as an operator you are not held to the limit) so that
visitors cannot take it apart.

## Adding your own levels

Levels are firmware files in a datapack: `data/<namespace>/minecorruption/firmware/msp430/<name>.s`
(assembly) or `.hex`, with an optional `.hints` file beside it. Put the datapack in the
world's `datapacks` folder and run `/reload`; the level is then `<namespace>:<name>` for
`/minecorruption flash`. `./mc pack` builds such a datapack from C levels (see
`firmware-c/README.md`).

After a `/reload`, computers whose firmware changed restart on the new version. The rest
carry on exactly where they were.

Levels written in the in-game editor are stored in the computer block itself and need no
datapack.

## Backups

Everything the mod stores is in the world save: each computer's program, memory, disk and
owner are in its block, and plots are in the world's data folder. Backing up the world
folder backs up all of it.
