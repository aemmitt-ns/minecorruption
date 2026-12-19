# Writing levels in C

Everything for writing a lock's program in C on your own computer, trying it in the
emulator and debugger from the command line, and getting it into the game. This file is
about the tools; for the machine itself, its device registers and the full list of
library functions, see [docs/CHALLENGE_DEV.md](../docs/CHALLENGE_DEV.md).

You need two things:

- **TI's MSP430 compiler.** Get it from
  <https://www.ti.com/tool/MSP430-GCC-OPENSOURCE#downloads> and choose the **toolchain
  only** download for your system, not the full installer (the installer is a much larger
  package and is not needed). Unpack it and either name the folder `msp430-gcc` at the top
  of this project, or set `MSP430_GCC` to wherever you put it.
- **A JDK**, version 21 or newer, to run the emulator. If `java` is not found, set `JAVA_HOME`.

## The loop

    ./mc new mylock          # creates firmware-c/levels/mylock/ from the template
    ./mc run mylock          # use it as a player would
    ./mc debug mylock        # the same debugger as in the game
    ./mc test mylock         # check it against mylock.test

`./mc` rebuilds whatever it needs first. `./mc help` lists every command.

A level is a folder in `levels/` holding:

| File            | What it is                                                              |
|-----------------|-------------------------------------------------------------------------|
| `mylock.c`      | the program (more `.c` files in the folder are compiled in too)         |
| `mylock.hints`  | optional hints for the debugger's `hint` command, separated by `---` lines |
| `mylock.test`   | optional test scripts (any number of `*.test` files)                    |

Building puts `mylock.elf`, `.hex`, `.sym` and `.lst` (a full disassembly) in
`build/firmware-c/mylock/`.

## An example to read

`levels/gatehouse/` is a complete level of moderate size: a ticket gate with a command
prompt, a struct of state, a lookup table, hints, and two test scripts. `levels/quiz/` is
the smallest useful one.

## Running and debugging

    ./mc run mylock --secret swordfish --seed 7

`run` shows what the lock prints, a `>` prompt when it wants input, and a line whenever its
redstone changes. Type `\xNN` for a raw byte. `--secret` sets the security module's
password and `--seed` makes the random numbers repeat.

`debug` takes the same options and gives the in-game debugger's commands: `help` lists them,
and names from your program work as addresses (`b main`, `read gate`). Listings show the
line of C above the instructions it became:

            62: new_serial();
      441a:  b012 5a45       call #0x455a <new_serial>

That is for you only: the source lines stay in the build folder and are never shipped.
To see exactly what a player will see, add `--no-source`.

Both have line editing and history: arrow keys, Home, End, and Up for earlier lines.

`--disk FILE` puts a file in the drive as the disk: its bytes are the disk's contents, and
if the program writes to the disk the file is written back when the run ends.

## Test scripts

One step per line. Before each check the program is run until it stops or settles.

| Step              | Meaning                                                             |
|-------------------|---------------------------------------------------------------------|
| `expect TEXT`     | the program prints TEXT, somewhere after the last thing matched     |
| `absent TEXT`     | TEXT has not been printed since the last `expect`                   |
| `type TEXT`       | answer its prompt (`\xNN` for a byte; `type` alone is an empty line) |
| `signal FACE N`   | it emits redstone strength N from FACE                              |
| `input FACE N`    | a signal of strength N arrives at FACE                              |
| `state WHAT`      | `waiting`, `finished`, `fault` or `running`                         |
| `secret TEXT`     | set the security module's password                                  |
| `seed N`          | make its random numbers repeatable                                  |
| `reboot`          | restart it                                                          |
| `disk TEXT`       | put a disk holding TEXT in the drive (`\xNN` for a byte)            |
| `diskfile FILE`   | put a disk holding that file's bytes in the drive (FILE is beside the script) |
| `protect`         | write-protect the disk in the drive                                 |
| `eject`           | take the disk out                                                   |
| `ondisk TEXT`     | the disk in the drive has TEXT on it somewhere                      |
| `# ...`           | a comment                                                           |

Faces are `front back left right top bottom`. `./mc test` with no name runs every level's
scripts, and exits non-zero if any fail, so it can be used as a check before sharing levels.

## The library

`sdk/mc.h` is the whole reference and is short enough to read. In outline:

- **Terminal**: `mc_printf` (`%d %u %x %s %c`, with widths like `%04x`), `mc_puts`, `mc_putc`,
  `mc_put_dec`, `mc_put_hex`, `mc_parse_dec`, `mc_parse_hex`
- **Input**: `mc_read` stores exactly the bytes typed and nothing else; `mc_gets` is the same
  with a 0 added after them. The machine itself never adds one.
- **Redstone**: `mc_redstone(face, level)`, `mc_redstone_in(face)`
- **Random numbers**: `mc_random`, `mc_random_below`
- **Security module**: `mc_check_password`, `mc_open_with_password`, `mc_read_password`
- **Memory protection**: `mc_protect_pages`, `mc_protect_on`
- **Time**: `mc_sleep`, `mc_ticks`, `mc_pulse` (a signal for so many seconds), `mc_reboot`
- **Disk drive**: `mc_disk_present`, `mc_disk_protected`, `mc_disk_read`, `mc_disk_write`
- **Strings and memory**: `strlen`, `strcmp`, `strncmp`, `strcpy`, `strncpy`, `strcat`, `strchr`,
  `memcpy`, `memmove`, `memset`, `memcmp`
- **Heap**: `malloc`, `free`: 16 KB from `0x8000`, a 2-byte size header before each block
- **Stopping**: `mc_halt`, or return from `main`

There is no C standard library beyond that, so no files or `printf` family apart from `mc_printf`. Multiplication and division
work. `int` is 16 bits.

Memory: your variables start at `0x2000`, the stack grows down from `0x4400`, code
starts at `0x4400`, and the heap is `0x8000` to `0xc000`. `sdk/mc.ld` sets this and `sdk/crt0.S` is the three instructions that
run before `main`.

## What the player sees

A player meets your level as disassembly, so the build is arranged to be read:

- **Your code comes first.** After the three startup instructions at `0x4400` comes `main`,
  then your other functions in the order you wrote them, then your text. Library code
  follows all of that.
- **Library names start with an underscore.** `mc_puts` is `_mc_puts` in the debugger, and
  the compiler's own helpers start with `_` too. Anything without one is yours.
- **No optimisation.** Each line of C becomes a few plain instructions, every call names
  the routine it calls, and local variables live on the stack in the order you declared
  them, where the memory and stack panes can show them.

That last point costs size and speed, which rarely matters here. To change it for one
level, put a comment in its `.c` file; these options are added after the defaults:

    // mc-cflags: -Os

Optimised code is noticeably harder to follow: the compiler keeps routine addresses in
registers and calls through them, moves variables into registers, and merges or reorders
steps, so the disassembly stops matching the C line for line.

`build/firmware-c/<name>/<name>.lst` shows the disassembly with your C source interleaved,
which is the quickest way to see what a player will be looking at.

## Getting a level into the game

### As a player: paste it into the editor

This needs no access to the server, only a computer in the game that is yours.

    ./mc copy mylock

builds the level and puts it on your clipboard. In the game, hold the Programmer and
right-click your computer to open the editor, paste (replacing whatever is on the Source
page), and press Install. The status line answers "Installed a compiled program" with its
size and how many names came with it.

What is pasted is the level as one piece of text: the compiled program as Intel HEX,
followed by the names for the debugger and your hints, on lines starting with a
semicolon. `./mc build` writes exactly that to `build/firmware-c/mylock/mylock.hex`, so
you can also open that file and copy it yourself. Your C source is not in it, and never
leaves your machine: anyone debugging the level sees the assembly and the names, as they
would for any other.

A computer holds up to 64,000 characters of this, which is a program of roughly 20 KB.
If you type anything on the editor's Hints page it replaces the hints that came with the
program; leave the page empty to use those.

### As the server's operator

Two ways:

- **Into the mod**: `./mc ship mylock` copies the built level into the mod's resources. After
  the next mod build it is `minecorruption:mylock`.
- **As a datapack**, with no rebuild: `./mc pack mylock` (or `./mc pack` for all levels)
  makes `build/datapack/minecorruption-levels/`. Copy that folder into a world's `datapacks`
  folder, run `/reload`, and the level is `custom:mylock`. Use `--namespace NAME` first to
  choose a different prefix.

Either way, put it on a computer with `/minecorruption flash <pos> <name>`.

`./mc unship mylock` takes a shipped level back out of the mod. Your source in
`firmware-c/levels/mylock/` is untouched, so `./mc ship mylock` puts it back. After the next
mod build, a computer in a world that was running it has no firmware until you flash
something else onto it.

A level can also travel on a disk instead of being installed. Once it is in the game by
either route, `/minecorruption disk program <name>` hands you a disk with it on, and any
computer running the loader (`/minecorruption flash <pos> minecorruption:boot`) runs it when
the disk goes in. Outside the game, `./mc disk mylock` writes the same disk as a file and
`./mc boot FILE` runs the loader with it, to check it fits (4088 bytes) and starts.
