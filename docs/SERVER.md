# Running a Minecorruption server

This is for whoever runs the server. Players need nothing but the address: a client
without the mod can join and play; a client with the mod gets the full screens and can
write programs.

## What you need

- **Minecraft 26.4**, as a **Fabric** server (Fabric Loader 0.20.1 or newer), on **Java 25**.
- In the server's `mods` folder:
  - **Fabric API** for 26.4
  - **the Minecorruption jar**, from the project's GitHub releases page, or built with
    `./gradlew :mod:build` (it appears in `mod/build/libs/`). The emulator and Polymer, the library that lets clients without
    the mod join, are inside it; there is nothing else to install.

Players who want the full experience put the same two jars in their own `mods` folder.

## What players without the mod get

They can join, walk about, use every lock's terminal and the debugger, and stake a plot.
Unless they take the server's resource pack (below), the computer looks like a blast
furnace to them and a disk like a music disc. The terminal and debugger are plain dialog
windows either way. They cannot write programs: the in-game
editor needs the mod.

### The resource pack, for players without the mod

Without it, a player who does not have the mod sees stand-ins: the computer as a blast
furnace, the debugger as a compass, and so on. With it they see the real thing: the
computer drawn as a computer, with its screen and signal light, the mod's own item
pictures, and redstone as red wire.

The pack is inside the mod. On the running server:

    /minecorruption pack

writes `minecorruption-resource-pack.zip` into the server's folder and prints its SHA-1.
(Building from source, `./gradlew :mod:resourcePack` makes the same file in
`mod/build/libs/`.) Put the zip somewhere players can download it directly: a file on
your own web space, or an asset on a GitHub release. The address must return the zip
itself, not a page about it. Then in `server.properties`:

    resource-pack=https://example.com/minecorruption-resource-pack.zip
    resource-pack-sha1=<the SHA-1 that was printed>
    require-resource-pack=false

and restart the server. Each player is asked once whether to accept the pack.

- A player who accepts is shown the real look from then on. A player who declines, or
  whose download fails, keeps the stand-ins; nothing breaks either way.
- The server only treats a player as having the pack if the SHA-1 in `server.properties`
  is this pack's. After updating the mod, run `/minecorruption pack` again, upload the new
  file and update both lines. `/minecorruption pack` also says whether the server is
  offering the pack and how many players online have loaded it.
- With `require-resource-pack=true`, a player who declines cannot join. Leave it `false`
  unless you mean that.
- If you already offer a pack of your own, merge this one into it. The SHA-1 will then no
  longer match, so start the server with `-Dminecorruption.pack.always=true` to tell the mod
  that every player without the mod has the art.

How it works, in case something looks odd: for these players the server sends a computer
as a note block in one of twelve states that the plain game never tells apart from any
other note block, and the pack draws those twelve as the computer. Ordinary note blocks
look the same as always, with one exception: a note block under a player's head, tuned to
notes 1 to 12, will look like a computer to players with the pack. The plot stake is still
shown as an end rod.

## A recommended setup

For a server where people both play the challenges and build their own, survival mode
with a supply chest works better than creative. In creative, anyone could fly past a
challenge, traps would do nothing, and everything outside a plot could be griefed with
unlimited lava and TNT. In survival, traps have consequences, nobody can dig or pillar
their way through your plot, and the supply chest spares builders from gathering
materials. (Adventure mode is no good here: its players cannot place blocks, so they
could not build.)

In `server.properties`:

    gamemode=survival
    force-gamemode=true
    difficulty=peaceful
    spawn-protection=0

Peaceful keeps hostile mobs out of the challenge rooms and does away with hunger; traps,
falls and lava still hurt. Then, once, as an operator in the game:

    /gamerule keep_inventory true

so that dying to a trap costs a walk back, not someone's Programmer and disks. If you
would rather keep a harder difficulty, `/gamerule spawn_monsters false` keeps the mobs
away instead.

Commands stay with operators whatever the game mode: make yourself one from the server
console with `op <your name>`, and nobody else can run any of the commands in this guide.

Two things to design around:

- A visitor cannot build inside your plot, but can stack a tower just outside it and jump
  across. Leave a wide margin between a building and the edge of its plot, or have a
  computer confirm that someone has reached the goal rather than relying on where they
  stand.
- The supply chest is unlimited, so blocks are unlimited everywhere that is not a plot.

## Settings worth a look

In `server.properties`:

| Setting | Suggestion | Why |
|---|---|---|
| `spawn-protection` | `0`, or build the levels outside it | inside spawn protection, only operators can press buttons, flip levers or use computers |
| `gamemode` | `survival` | see above; adventure stops visitors digging, but also stops anyone building |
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

### A supply chest at spawn

So that every arrival can pick up what they need, mark a chest near the spawn point as a
supply chest:

    /minecorruption supply add <pos>

Everyone who opens it from then on gets a fresh copy of what is in it and takes what they
like; the chest itself never empties. Marking an empty chest fills it with a starting
kit: computers, a debugger, a programmer, a plot stake and disks, then redstone parts
(dust, repeaters, comparators, levers, buttons, iron doors, lamps, pistons, observers)
and plain building blocks (smooth stone, stone bricks, planks, glass, torches, ladders,
signs). To hand out
something else, sneak while opening it (operators only), which opens the real chest, and
arrange it as you want. A double chest counts as one. Only operators can break a supply
chest, explosions leave it (and the block under it) alone wherever it is, and it stays
open to everyone even inside a plot.

    /minecorruption supply remove <pos>    make it an ordinary chest again
    /minecorruption supply list            where they are

Stakes can be taken freely, but a player can hold only as many plots as the limit below
allows (one, unless you change it): planting a second stake is refused and the stake is
handed back.

Operators can also `/give @s minecorruption:computer` (`debugger`, `programmer`, `disk`,
`plot_stake`), and find them in the creative Redstone tab.

## Plots

A player plants a **Plot Stake** to claim the 32 by 32 blocks around it, from the bottom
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

Each player may hold one plot by default. A plot keeps the size it was claimed at: plots
staked before the size became 32 by 32 are still 24 by 24 until their stake is broken and
planted again.

    /minecorruption plots list             the plots in this dimension
    /minecorruption plots limit <count>    how many each player may hold
    /minecorruption plots remove <pos>     remove the plot at a position
    /minecorruption plots reboot <pos>     reboot every computer in the plot at a position

A plot's owner can do the last of those without a command: use the Programmer on the
plot's stake.

### Locks that many people use

The world is shared: a door one player opens is open for everyone until something shuts
it, and a finished program leaves its last screen up for the next person. So on a public
server a lock should end by holding its signal for a few seconds, turning it off, and
rebooting itself, which also clears its screen. The starter program a new computer opens
with does this, the built-in `turnstile` firmware is a short example, and in C it is
`mc_pulse(face, 15, seconds)` followed by `mc_reboot()`.

## Computers

Whoever places a computer owns it. Only an
owner or an operator can open the editor on it, which also means only they can read its
program's source. Anyone can use its terminal, and anyone can debug it: the debugger
works on a private copy, so nothing done there affects the real computer. That copy is
normally a new run of the program from power-on, which knows nothing the real one has stored since it
started (a number it rolled, say). `debug <pos> live` makes debuggers copy that computer's
memory and registers as they stand instead; `fresh` puts it back.

A broken computer drops as an item with its program, password and settings inside, and
placing that item restores them; it keeps its owner wherever it is put down. A computer
that a command or function placed has no owner, and belongs to whoever owns the plot it
stands in. Removing one with `/setblock` or `/fill` drops nothing, so its program is gone:
break it by hand if you want to keep it.

A computer's drive takes one disk. Anyone can put a disk in or take it out unless the
drive is locked (the editor's Drive button, or the command below), so lock the drive
of any level that depends on its disk.

Operator commands (the same permission as `/setblock`):

    /minecorruption list                              the firmware the server knows
    /minecorruption flash <pos> <firmware>            install firmware on a computer
    /minecorruption secret <pos> <password>           set a computer's security-module password
    /minecorruption reboot <pos>                      restart a computer
    /minecorruption open <pos> <players>              open a computer's terminal for players
    /minecorruption disk blank                        give yourself a blank disk
    /minecorruption disk program <firmware>           give yourself a disk with that program on it
    /minecorruption debug <pos> fresh | live          what a debugger there starts from (fresh unless set)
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
datapack. [CHALLENGE_DEV.md](CHALLENGE_DEV.md) is the reference to point challenge authors at. That includes levels players write in C: they compile on their own
machine and paste the result into the editor (the C kit's README has the steps, and a link
to the compiler). The server never runs a compiler, and what they paste is only a program
for the emulated computer, so it can do no more than any other program there.

## Backups

Everything the mod stores is in the world save: each computer's program, memory, disk and
owner are in its block, and plots are in the world's data folder. Backing up the world
folder backs up all of it.
