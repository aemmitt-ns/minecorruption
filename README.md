# minecorruption

Microcorruption-style challenges inside Minecraft: a computer block running real
firmware on an emulated CPU, wired to redstone.

Two modules: `core/` is the machine (plain Java, no Minecraft code) and `mod/` is the
Fabric mod for Minecraft 26.4 built on it.

## Installing

Releases are on the project's [GitHub releases page](https://github.com/aemmitt-ns/minecorruption/releases).

- **To play with the full screens and write programs**: Minecraft 26.4 with
  [Fabric](https://fabricmc.net/use/installer/), and in your `mods` folder the
  Minecorruption jar from the release and [Fabric API](https://modrinth.com/mod/fabric-api)
  for 26.4.
- **To join a server without installing anything**: connect with plain Minecraft 26.4. You
  can use every computer's terminal and debugger; writing programs needs the mod.
- **To run a server**: see [docs/SERVER.md](docs/SERVER.md).

A release is made by pushing a tag: set `mod_version` in `gradle.properties`, commit, then
`git tag v<version>` and push the tag. GitHub builds the mod and the resource pack and
attaches both (`.github/workflows/release.yml`).

## Build, test, run

`java` is not on the PATH on this machine, so point `JAVA_HOME` at the Homebrew JDK 25 first:

    export JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home

    ./gradlew :core:test                 # emulator unit tests
    ./gradlew :mod:build                 # mod jar -> mod/build/libs/, and beside it a resource pack
                                         # that gives players without the mod the red-wire redstone
    ./gradlew :mod:runClient             # play with the mod in a development client
    ./gradlew :mod:runClientGameTest     # automated play-throughs (single-player, then a dedicated server);
                                         # add -PnoMod for the play-through of a client without the mod;
                                         # add -Ponly=EditorTest (or a list) to run just those;
                                         # screenshots in mod/build/run/clientGameTest/screenshots

    ./gradlew :core:installDist          # terminal debugger, no Minecraft needed
    core/build/install/minecorruption/bin/minecorruption [firmware.s | firmware.hex]

With no file it loads the demo lock, `core/src/main/resources/minecorruption/firmware/door.s`.
Type `help` at the prompt.

## In the game

- **Lock Computer** and **Plot Stake** blocks, **Debugger**, **Programmer** and **Disk** items, all in
  the creative Redstone tab and all craftable (recipes in [docs/SERVER.md](docs/SERVER.md)).
- Right-click the computer for its terminal. Type a line and press Enter; `\xNN` enters a raw byte.
  The Reboot button restarts the computer at any time, including while it is waiting for input.
- Right-click it holding the debugger for a debugger on a private copy of the machine.
  Nothing done there reaches the real block. The copy is a new run of the same program, started
  at power-on (`c` runs it, and `in <text>` runs it to its prompt and answers), so it knows nothing the real computer has worked out or drawn at
  random since it started. A computer's owner can switch that computer to hand over its
  present state instead (the editor's Debug button, or `/minecorruption debug <pos> live`),
  for when following the real run is the point.
  With enough room it shows panes: code around the current instruction, registers, memory,
  redstone and the stack (with return addresses named), and whatever changed on the last
  step highlighted. F4 steps backwards; `watch` stops the program when a register or memory
  word changes. F5 runs, F7
  steps, F8 steps over a call, F9 runs to the end of the routine (there is also a row of
  buttons along the bottom for these), Enter alone repeats the
  last command, and clicking a line of code toggles a breakpoint. The mouse wheel scrolls
  whichever pane it is over: code, memory, the stack or the console. On a small window it is a
  plain terminal with the same commands (`help` lists them). `help asm` is a short guide to
  reading MSP430 assembly; F6 hides the panes to give long output like that the whole window.
- The input line can be edited: Left, Right, Home and End move the cursor, and Backspace and
  Delete remove characters around it.
- Up and Down recall earlier lines, and the history survives closing the terminal (until you
  quit the game). Answers you try in the debugger with `in` or `inhex` are added to the real
  terminal's history, so once an input works on the copy it is Up, Enter at the real lock.
- Right-click a computer you placed holding the **Programmer** to write its program in the
  game. The editor has three pages (F6): the assembly source, the hints for the debugger's
  `hint` command, and the security module's password. F5 (or the Install button) assembles and installs; a mistake
  is reported with its line, and the cursor goes there. A new computer opens on a small
  working starter program. The program is saved with the block.
- **Disk**: every computer has a drive for one. Right-click a computer holding a disk to put
  it in (one already there comes out into your hand); sneak and right-click empty-handed, or
  press the terminal's Eject button, to take it out. A disk holds 4096 bytes: a program can
  read and write it, so it carries data, or a whole program, from one computer to another.
  Sneak and use a disk in the air to flick its write-protect tab; rename it in an anvil to
  label it. Breaking a computer drops its disk. The debugger's copy of a computer gets a
  copy of its disk, and `disk` in the debugger shows what is on it.
- The editor's **To disk** button assembles the program and writes it onto the disk in the
  drive instead of installing it. A computer running the `boot` firmware (the loader) runs
  whatever program disk is put in it. The **Drive** button locks the drive, which makes the disk in a computer yours
  alone to change, so a level's disk cannot be walked off with.
- Breaking a computer does not lose what is in it. If it holds a program of its own, a
  password, other firmware or a locked drive, the item that drops carries all of that (its
  tooltip says "Holds a program"), and placing it brings everything back with the program
  started afresh. This holds in creative mode too, where a block normally drops nothing.
  The item keeps its owner: someone else can carry it and set it down, but cannot open its
  program, and their game is never sent what is inside. The disk drops separately.
- The editor also takes a program compiled outside the game: paste it in as Intel HEX and
  Install. That is how players write levels in C; see [firmware-c/README.md](firmware-c/README.md).
- Whoever places a computer owns it. Only the owner, or an operator, can open the editor on
  it (and so read its source). Anyone can use its terminal or debug it.
- Using the **Programmer** on your own plot stake reboots every computer in the plot: all the
  locks shut and their screens cleared.
- **Supply chests**: an operator marks a chest with `/minecorruption supply add <pos>`, and
  everyone who opens it gets a fresh copy of its contents. For handing new arrivals their
  computer, debugger, programmer and stake.
- **Plot Stake**: plant one to claim the 32 by 32 blocks around it, bottom of the world to the
  top. In a plot only its owner and operators can break or place blocks, open containers or
  edit signs. Visitors can still walk in and use doors, buttons, levers and computers.
  Explosions do not damage plots, and pistons, flowing water and lava, fire and dispensers
  outside a plot cannot reach into it. Holding a stake shows nearby plot edges (yours green,
  others' orange) and, in white, what a stake planted where you stand would claim. Plots
  can't overlap; each player gets one unless an operator raises the limit; breaking your
  stake gives the plot up. A computer in your plot is yours to program.
- Every face reads and emits redstone. Faces are relative to the screen: front, back,
  left and right (as you look at the screen), top, bottom.
- The CPU runs 2,000 instructions per game tick. Machine state is saved with the world.
- Firmware comes from datapacks: `data/<namespace>/minecorruption/firmware/<arch>/<name>.s`
  (assembly) or `.hex` (Intel HEX) becomes `<namespace>:<name>`. New blocks run `minecorruption:tutorial`.
- A level can come with hints: a `<name>.hints` file beside the firmware, hints separated by lines
  of `---`. The debugger's `hint` command gives them out one at a time.
- The block shows what it is doing: its screen has a prompt while it waits for input and a red
  cross if the program crashed, and a red light on the front (and a soft glow) is on while any
  face emits a signal. It clicks when the signal changes, whatever that signal is wired to.
- `/minecorruption list`, `flash <pos> <firmware>`, `secret <pos> <password>`, `reboot <pos>`,
  `open <pos> <players>` (opens a computer's terminal for players, e.g. from a command block),
  `plots list`, `plots remove <pos>`, `plots limit <count>`
  (needs the same permission as `/setblock`).

To run a server for other people, see [docs/SERVER.md](docs/SERVER.md): what to install,
recipes, plots and what they protect against, and the operator commands.

### Trying it without the mod

A player whose client does not have the mod can still join a server that does, and use the
terminal and the debugger:

- The computer appears to them as a blast furnace (lit while it emits a signal), the plot
  stake as an end rod, the debugger as a compass and the programmer as a clock, each with
  its proper name.
- If the server offers the mod's resource pack and they accept it, they see the computer
  drawn as a computer, the mod's own item pictures and red-wire redstone instead. See
  [docs/SERVER.md](docs/SERVER.md).
- Right-clicking a computer opens a vanilla dialog window with the lock's output and a box to
  type in. Right-clicking with the debugger opens one with the code, registers and stack as
  text, a command box, and buttons for step, step over, step out, step back and run.
- Writing programs needs the mod: the programmer tells them so.

It is plainer and slower than the mod's own screens: every button press redraws the window.
The text is in the game's normal font, padded by the server to exact pixel widths so that
columns line up; a resource pack that changes the font's character widths would upset that. [Polymer](https://polymer.pb4.eu) (LGPL-3.0, bundled
in the mod jar) does the disguising.

Two checks cover this:

- `tools/try-unmodified-client.sh` starts a dedicated server with the mod and joins it from
  a client with no mods at all (the `plainclient` project), then drives a lock through the
  server's remote console. This is the proof that such a client can connect and stay connected.
- `./gradlew :mod:runClientGameTest -PnoMod` clicks through the dialogs and takes screenshots,
  using a client that only tells the server it has no mod. Add `-PwithPack` for the same
  with the player treated as having the resource pack.
- `tools/try-unmodified-client.sh --pack` does the real thing: a client with no mods at all
  joins a server that offers the pack over HTTP, and the server must see it loaded.

A client that does have the mod is sent the real blocks and items, never the stand-ins.

### Levels included

| Firmware   | What it teaches                                                        |
|------------|------------------------------------------------------------------------|
| `tutorial` | the whole loop, guided: `hint` in the debugger walks through finding the password |
| `door`     | finding a password in memory; what happens when input outruns its buffer |
| `switches` | reading code that reads redstone: set three levers, no typing          |
| `checksum` | arithmetic on input: any four characters with the right total          |
| `dice`     | challenge and response with random numbers and hex                     |
| `quiz`     | a times-table lock, written in C: what compiled code looks like          |
| `gatehouse` | a ticket gate, written in C: work out how a code is made from a serial number |
| `turnstile` | a lock for a public place: opens for three seconds, shuts, and starts itself over |
| `notes`    | a notepad that keeps its text on a disk: carry a note between computers |
| `boot`     | the loader: not a lock, it runs whatever program disk is in its drive  |
| `vault`    | a lock done properly: security module plus memory protection; the password is hidden in the world |

### The campaign: the vault wing

Stand on flat ground facing south and run `/function minecorruption:campaign`. It builds a
long hall with computers in its walls. Seven locks each hide one letter of the vault's
password behind an iron door, and the vault is in the end wall.

| Lock           | Firmware        | What it teaches                                            |
|----------------|-----------------|------------------------------------------------------------|
| 1 Memory       | `camp_memory`   | a password stored as plain text, read with the debugger    |
| 2 Scramble     | `camp_scramble` | a password that is only unscrambled as it is compared      |
| 3 Sum          | `camp_sum`      | no password at all: any five characters with the right total |
| 4 Count        | `camp_count`    | a button: press it the right number of times, then wait    |
| 5 Dice         | `camp_dice`     | a random challenge and a rule for the answer               |
| 6 Sequence     | `camp_sequence` | two levers that must be moved in the right order           |
| 7 Signal       | `camp_signal`   | a row of levers; only one delivers the exact strength wanted |
| The vault      | `camp_vault`    | the security module: the password is the seven letters     |

Every lock has hints (`hint` in the debugger).

**Slots A, B and C** are three more computers in the hall, each with its own door and nook,
running a placeholder. They are for levels of your own: flash one with
`/minecorruption flash <pos> <name>` or write it there with the Programmer. A level opens
the door beside its computer by switching on its **right** side (`RS_OUT_RIGHT`, or
`mc_redstone(MC_RIGHT, 15)` in C).

The building comes from `tools/gen_campaign.py`.

### Demo level: the relay station

Stand on flat ground facing south and run `/function minecorruption:station`. It builds a
four-room station with four computers, the first two chained by redstone:

1. **Gate** (`station_gate`): the password is scrambled in memory. The right one opens the
   door beside it; after that the computer is a relay that sends a signal of whatever
   strength you type down a cable to the next computer.
2. **Link receiver** (`station_link`): does nothing until the signal reaching it has one
   exact strength. The cable loses strength along the way, so full power is the wrong
   answer. Then it wants the response to a random challenge.
3. **Vault** (`station_vault`): its password is in a security module, not in memory, so the
   debugger can't find it. It is written down somewhere in the building.

4. **Guard** (`station_guard`): its badge list has been wiped, so no badge is right. It keeps
   8 bytes for the answer and accepts 16; the overflow lands on the word it checks next.

Each has hints (`hint` in the debugger). The building comes from `tools/gen_station.py`.

### Writing firmware in C

`./mc` is a small kit for writing levels in C outside the game: `./mc new NAME` starts one,
and `./mc run`, `./mc debug` and `./mc test` try it in the emulator from the command line.
`./mc ship` and `./mc pack` get it into the mod or a datapack. See
[firmware-c/README.md](firmware-c/README.md).

## The machine (MSP430)

64 KB of RAM, execution starts at the address stored at `0xfffe`. Setting CPUOFF
(`bis #0x10, sr`) ends the program. All I/O is memory-mapped:

| Address       | Name       | Meaning                                                  |
|---------------|------------|----------------------------------------------------------|
| `0x20`-`0x25` | `RS_IN_*`  | redstone arriving at front, back, left, right, top, bottom (0-15, read-only) |
| `0x28`-`0x2d` | `RS_OUT_*` | redstone emitted from the same six faces (0-15)          |
| `0x30`        | `CON_TX`   | write a byte to print it                                 |
| `0x32`        | `CON_BUF`  | word: where input should be stored                       |
| `0x34`        | `CON_LEN`  | word: maximum bytes to accept                            |
| `0x36`        | `CON_CTL`  | write 1 to ask the player for a line (CPU waits)         |
| `0x38`        | `CON_CNT`  | word: bytes stored by the last request                   |

| `0x40`        | `RNG`      | word: a fresh random number on every read                |
| `0x50`        | `HSM_BUF`  | word: address of a zero-terminated password attempt      |
| `0x52`        | `HSM_CTL`  | write 1 to check the attempt; 2 to check and, if right, drive `HSM_FACE` to 15; 3 to copy the password into memory at `HSM_BUF` |
| `0x53`        | `HSM_STATUS` | 1 if the last check matched                            |
| `0x54`        | `HSM_FACE` | which face `HSM_CTL`=2 opens (0-5)                       |
| `0x56`-`0x57` | `HSM_LEN`  | the most bytes `HSM_CTL`=3 may store                     |
| `0x58`-`0x59` | `HSM_CNT`  | how many bytes the last `HSM_CTL`=3 stored               |
| `0x60`        | `MPU_PAGE` | which 256-byte page `MPU_PERM` refers to                 |
| `0x61`        | `MPU_PERM` | that page's permissions: bit 0 writable, bit 1 executable |
| `0x62`        | `MPU_CTL`  | bit 0 enforce permissions, bit 1 lock them until reset   |
| `0x70`        | `DISK_STATUS` | bit 0 a disk is in the drive, bit 1 it is write-protected |
| `0x72`-`0x73` | `DISK_POS` | position on the disk; moves on by the bytes transferred  |
| `0x74`-`0x75` | `DISK_BUF` | address in memory                                        |
| `0x76`-`0x77` | `DISK_LEN` | how many bytes are wanted                                |
| `0x78`        | `DISK_CTL` | write 1 to read from the disk, 2 to write to it          |
| `0x7a`-`0x7b` | `DISK_CNT` | how many bytes the last order moved                      |
| `0x7c`-`0x7d` | `DISK_SIZE` | size of the disk in bytes (4096), 0 with no disk        |
| `0x80`-`0x81` | `TIMER_TICKS` | how many game ticks (20 a second) the next sleep lasts |
| `0x82`        | `TIMER_CTL` | write 1 to sleep for `TIMER_TICKS` ticks; 2 to reboot   |
| `0x84`-`0x85` | `TIMER_NOW` | ticks since power-on                                    |

Input stores exactly the bytes the player typed, at most `CON_LEN` of them, and touches
nothing else: marking the end with a 0 is the program's own business, at `CON_BUF + CON_CNT`.

The disk drive works the same way, in both directions: an order moves exactly the bytes
asked for (fewer at the end of the disk; none with no disk, or when writing to a
write-protected one) and finishes at once. The disk is not part of the machine, so a reboot
leaves it alone. A program disk, as the loader understands it, starts with `MC`, then three
16-bit numbers (where the program goes in memory, how long it is, where to start), then the
program's bytes; anything that fits in the 4088 bytes left can go on one.
`/minecorruption disk blank|program <firmware>` gives an operator a disk, and
`/minecorruption drive <pos> lock|unlock|empty|blank|program <firmware>` sets up a drive
from a command or a function.

The timer is how a lock serves more than one person. A sleeping program runs no
instructions and costs the server nothing; when the time is up it carries on. A reboot
restarts the program from power-on and clears the terminal, so the next visitor meets the
lock as the first did. The usual ending is: signal on, sleep a few seconds, signal off,
reboot (`mc_pulse` then `mc_reboot` in C; the starter program and `turnstile` do it in
assembly). A debugger's copy has nobody keeping time, so it steps straight over a sleep
and stops at a reboot.

The security module's password is set per block with `/minecorruption secret` and is never in
the machine's memory, unless the program asks for it: writing 3 to `HSM_CTL` copies the
password into memory, exactly its bytes and at most `HSM_LEN` of them. That is for a
computer that hands a password to whoever solves it, to be typed at another computer
somewhere else, so rooms can depend on each other without a redstone line between them. A debugger's copy gets neither the password nor the random generator's
state, so it can't be used to read one or predict the other; and unless the computer is set
to `debug live`, it is a new run that has none of the real one's memory either.

A face powers whatever is against it, and powers a solid block against it the way a lever
or repeater would: dust, doors and lamps touching that block respond. So a computer standing
on a floor block reaches things under the floor through its bottom face.
A face that drives redstone dust reads its own signal back on that face's input.
The assembler predefines all of these names, and `FACE_FRONT`, `FACE_BACK`, `FACE_LEFT`,
`FACE_RIGHT`, `FACE_TOP` and `FACE_BOTTOM` for the face numbers 0 to 5, for code that takes
a face as a value (`mov.b r14, RS_OUT(r15)`).

## Layout

- `Machine` - CPU + memory + devices, run control, snapshots, `mirror()` for the debugger
- `Architecture` / `Cpu` / `Disassembler` - what a new processor has to implement
- `RedstonePort`, `Console` - the devices; `Host` is how they reach the world
- `Debugger` - text commands in, text out; the in-game terminal will sit on this
- `msp430/` - CPU, disassembler, assembler

In `mod/`: `ComputerBlock` / `ComputerBlockEntity` (the live machine and its redstone),
`DebugSessions` (per-player mirrors), `Net` (the terminal protocol), `FirmwareRegistry`
(datapack loading), and `client/TerminalScreen`. Textures are generated by `tools/gen_textures.py`.
