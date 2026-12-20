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

A **Lock Computer** is a block running a real program on an emulated CPU. It prints to a
terminal, reads what you type, and reads and drives redstone on all six faces. A lock is
just a program that turns a signal on when you give it the right answer; the game is
working out what that answer is.

| You hold | Right-click a computer to |
|---|---|
| nothing | open its **terminal**: type a line, press Enter (`\xNN` types a raw byte) |
| **Debugger** | open a debugger on a private copy of it |
| **Programmer** | open the **editor** and write its program (your own computers only) |
| **Disk** | put the disk in its drive (sneak-click empty-handed to take it out) |

All of these, and the **Plot Stake**, are in the creative Redstone tab and can be crafted.

**Playing a lock.** Open the debugger, read the program, and try things: nothing you do
there reaches the real computer. It starts a fresh run of the same program, so it knows
nothing the real one has worked out or rolled at random, and it is never given the
computer's password. When an answer works on the copy, close it, open the real terminal
and press Up then Enter: your answer is waiting in the history.

**The debugger.** Code, registers, memory, the stack and redstone are shown in panes, with
whatever just changed highlighted.

| Key | Does | Key | Does |
|---|---|---|---|
| F7 | step one instruction | F5 | run |
| F8 | step over a call | F4 | step backwards |
| F9 | run to the end of the routine | F6 | hide or show the panes |

Click a line of code to set a breakpoint; the mouse wheel scrolls whichever pane it is
over; Enter alone repeats the last command. There are buttons for all of these under the
window. Type `help` for the full command list, `help asm` for a short guide to reading the
assembly, and `hint` if the level has hints.

**Writing a lock.** The editor has pages for the program (assembly), its hints, and the
computer's password; Install assembles it and starts it, and a mistake is reported with
its line. A new computer opens on a working starter program with the usual helpers
already written. Levels can also be [written in C](firmware-c/README.md) outside the game
and pasted in. Whoever places a computer owns it: only they (or an operator) can open the
editor on it, and so read its source. Break a computer and the item that drops still holds
its program.

**Disks** hold 4 KB that a program can read and write, so they carry data, or a whole
program, from one computer to another. A computer running the `boot` firmware runs
whatever program disk is put in it. Sneak and use a disk in the air to write-protect it;
rename it in an anvil to label it.

**Plots.** Plant a **Plot Stake** to claim the 32 by 32 blocks around it. Only you can build
there; visitors can still walk in and use doors, buttons, levers and computers. Holding a
stake shows the edges of nearby plots. Using the Programmer on your stake reboots every
computer in your plot.

**The block itself** shows what it is doing: a prompt on its screen while it waits for
input, a red cross if the program crashed, and a red light while any face is emitting a
signal. Faces are named from the screen: front, back, left and right as you look at it,
top and bottom. Everything about a computer is saved with the world.

For running a server (what to install, recipes, plots and what they protect against,
supply chests, adding levels, and the operator commands) see [docs/SERVER.md](docs/SERVER.md).
If you are writing challenges, [docs/CHALLENGE_DEV.md](docs/CHALLENGE_DEV.md) is the full
reference: the machine, every device register and what it means for a design, and the
assembly and C interfaces.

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

## Licence

MIT; see [LICENSE](LICENSE). The mod jar bundles [Polymer](https://github.com/Patbox/polymer),
which is under the LGPL-3.0.
