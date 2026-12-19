# Writing challenges: the machine and its interfaces

Everything a challenge author can rely on: what the computer is, where everything lives
in memory, every device register and exactly what it does, and the helpers available in
assembly and in C. The registers matter as much as the helpers. They are ordinary
addresses, so what a program can be made to write, and where, decides what it can be made
to do; a good challenge is designed knowing that.

- [The computer](#the-computer)
- [Memory map](#memory-map)
- [Device registers](#device-registers)
- [What the registers mean for a design](#what-the-registers-mean-for-a-design)
- [What a player's debugger gets](#what-a-players-debugger-gets)
- [Assembly](#assembly)
- [C](#c)
- [Testing outside the game](#testing-outside-the-game)

## The computer

An emulated MSP430: a 16-bit CPU with 64 KB of memory and sixteen registers.

| Register | Role |
|---|---|
| `r0` / `pc` | program counter |
| `r1` / `sp` | stack pointer; the stack grows downwards |
| `r2` / `sr` | status: carry (bit 0), zero (1), negative (2), CPU off (4), overflow (8) |
| `r3` / `cg` | constant generator; reads as a constant, writes are discarded |
| `r4`-`r15` | general purpose. By the C convention `r12`-`r15` carry arguments and the result, `r11`-`r15` may be changed by a called function, and `r4`-`r10` are preserved by it |

Facts that shape challenges:

- **All of memory is readable, writable and executable** unless the program turns memory
  protection on. Code can be overwritten; data can be run.
- **Words are little-endian and live at even addresses.** A 16-bit read or write ignores
  the lowest address bit: reading a word "at" `0x2001` reads the word at `0x2000`. Byte
  accesses go anywhere.
- **Instructions must start at an even address.** Running from an odd one is a fault.
- **A fault stops the machine** with a message on the terminal: an illegal instruction, an
  odd program counter, or a memory-protection violation. Enter (or Reboot) restarts it.
- **Setting the CPU-off bit ends the program** (`bis #0x10, sr`). There are no interrupts.
- **A reset wipes memory** and reloads the program: all 64 KB go back to what the firmware
  loads, registers are cleared, and every device register goes back to zero. The disk in
  the drive and the computer's password are not part of the machine and survive.
- **Speed:** 2,000 instructions per game tick, twenty ticks a second, so 40,000 a second.
  While the program waits for input or sleeps it runs nothing.

## Memory map

| Addresses | What is there |
|---|---|
| `0x0000`-`0x001f` | plain memory |
| `0x0020`-`0x008f` | the device registers, below |
| `0x0090`-`0x1fff` | plain memory |
| `0x2000`-`0x3fff` | C programs: global and static variables. Assembly: by convention, buffers |
| up to `0x43ff` | the stack, growing down from `0x4400` |
| `0x4400`-... | the program's code and its constant data |
| `0x8000`-`0xbfff` | C programs: the heap (`malloc`) |
| `0xf000`-... | where the `boot` loader lives, when a computer runs it |
| `0xfffe`-`0xffff` | the reset vector: the address execution starts at |

Only the device registers and the reset vector are fixed by the machine. The rest is
convention: where the C kit's linker puts things and where the built-in levels put theirs.
An assembly program may lay itself out however it likes.

The stack sits directly below the code. A program whose stack grows far enough runs into
whatever is below it, and one that pops too much walks up into its own first instructions.

## Device registers

Sixteen bytes per device, starting at `0x20`. Multi-byte registers are little-endian.
Unused bytes in a device's range read as zero and ignore writes. The names are predefined
in the assembler and, as macros, in `mc.h`.

### Redstone: `0x20`

One byte per face. Faces are named from the point of view of someone looking at the
screen, and turn with the block.

| Address | Name | |
|---|---|---|
| `0x20` | `RS_IN_FRONT` | signal arriving at the front (the screen), 0-15. Read-only |
| `0x21` | `RS_IN_BACK` | ...at the back |
| `0x22` | `RS_IN_LEFT` | ...at the left |
| `0x23` | `RS_IN_RIGHT` | ...at the right |
| `0x24` | `RS_IN_TOP` | ...at the top |
| `0x25` | `RS_IN_BOTTOM` | ...at the bottom |
| `0x28` | `RS_OUT_FRONT` | signal emitted from the front, 0-15. Read and write |
| `0x29` | `RS_OUT_BACK` | ...from the back |
| `0x2a` | `RS_OUT_LEFT` | ...from the left |
| `0x2b` | `RS_OUT_RIGHT` | ...from the right |
| `0x2c` | `RS_OUT_TOP` | ...from the top |
| `0x2d` | `RS_OUT_BOTTOM` | ...from the bottom |

`RS_IN` and `RS_OUT` name the first of each row (`0x20` and `0x28`), for indexing by face
number: `RS_OUT(r15)`. The face numbers 0 to 5 are `FACE_FRONT` ... `FACE_BOTTOM`.

- A write keeps only the low four bits: writing `0x1f` emits 15, writing `0x10` emits 0.
- An output stays as written until something writes it again or the machine resets.
  Halting leaves it on.
- **Write outputs as bytes** (`mov.b`). A word write to `RS_OUT_FRONT` also writes its
  high byte to `RS_OUT_BACK`, the next address.
- An output powers whatever touches that face, and powers a solid block against it the
  way a repeater would.
- A face that emits into redstone dust reads its own signal back on that face's input.
  Use different faces for input and output.
- Inputs are sampled when a neighbouring block changes, so within one tick the program
  sees one steady value.

### Terminal: `0x30`

| Address | Name | |
|---|---|---|
| `0x30` | `CON_TX` | write a byte to print it. Printable ASCII and newline (`0x0a`) show as themselves; anything else shows as `.` |
| `0x32` | `CON_BUF` | 16-bit: where the next input goes |
| `0x34` | `CON_LEN` | 16-bit: the most bytes to accept |
| `0x36` | `CON_CTL` | write 1 to ask for a line. The CPU stops until the player answers. Reads 1 while waiting |
| `0x38` | `CON_CNT` | 16-bit: how many bytes the last answer stored. Read-only |

- **Exactly the bytes typed are stored, at most `CON_LEN` of them, and nothing else.** No
  0 is added. A program that wants its input terminated writes the 0 itself, at
  `CON_BUF + CON_CNT`.
- Input longer than `CON_LEN` is cut off at `CON_LEN`; the rest is discarded.
- Input may contain any byte, including zero. A player types `\xNN` for a raw byte.
- The bytes are written like any other write: with memory protection on, input aimed at a
  read-only page faults.
- The terminal keeps roughly the last 8,000 characters. A reboot clears it.

### Random numbers: `0x40`

| Address | Name | |
|---|---|---|
| `0x40` | `RNG` | read as a word: a fresh 16-bit value every time |

Read it as one word. Reading the low byte draws a new value; the high byte completes it.

### Security module: `0x50`

Holds one password, set by the computer's owner on the editor's Password page (or by an
operator with `/minecorruption secret`). It is kept outside the machine's memory.

| Address | Name | |
|---|---|---|
| `0x50` | `HSM_BUF` | 16-bit address of an attempt (a string ending in 0), or of where to copy the password to |
| `0x52` | `HSM_CTL` | write 1: check the attempt. Write 2: check it and, if it is right, set face `HSM_FACE` to 15. Write 3: copy the password to `HSM_BUF`, at most `HSM_LEN` bytes |
| `0x53` | `HSM_STATUS` | 1 if the last check matched, else 0. Read-only |
| `0x54` | `HSM_FACE` | which face a write of 2 turns on, 0-5 |
| `0x56` | `HSM_LEN` | 16-bit: the most bytes a write of 3 may store |
| `0x58` | `HSM_CNT` | 16-bit: how many bytes the last write of 3 stored. Read-only |

- A check compares the whole attempt: every byte of the password, then a 0.
- With no password set, nothing matches and a write of 3 stores nothing.
- A write of 2 turns the output on from inside the module. The program never holds a
  "yes" that it then acts on.
- A write of 3 stores exactly the password's bytes, with no 0 after them. It exists so
  that one computer can hand out the word that opens another.

### Memory protection: `0x60`

Off until switched on. Memory is 256 pages of 256 bytes; page `n` covers `n*256` to
`n*256 + 255`.

| Address | Name | |
|---|---|---|
| `0x60` | `MPU_PAGE` | which page `MPU_PERM` refers to |
| `0x61` | `MPU_PERM` | that page's permissions: bit 0 writable, bit 1 executable. Every page starts as 3 |
| `0x62` | `MPU_CTL` | bit 0: enforce. Bit 1: lock, so that nothing here can be changed until a reset |

- Once enforced, a write to a non-writable page, or an instruction fetched from a
  non-executable one, is a fault.
- **Reads are never restricted.**
- **The device registers are never protected**, whatever page 0 is set to.
- Until locked, the program (or anything running as the program) can change permissions
  again or switch enforcement off.

### Disk drive: `0x70`

A disk is 4,096 bytes that players carry between computers. Reading and writing work
like `read` and `write` in C.

| Address | Name | |
|---|---|---|
| `0x70` | `DISK_STATUS` | bit 0: a disk is in the drive. Bit 1: it is write-protected. Read-only |
| `0x72` | `DISK_POS` | 16-bit position on the disk; moves on by the bytes transferred |
| `0x74` | `DISK_BUF` | 16-bit address in memory |
| `0x76` | `DISK_LEN` | 16-bit: how many bytes are wanted |
| `0x78` | `DISK_CTL` | write 1: read `DISK_LEN` bytes from the disk into memory. Write 2: write them from memory to the disk |
| `0x7a` | `DISK_CNT` | 16-bit: how many bytes the last order moved. Read-only |
| `0x7c` | `DISK_SIZE` | 16-bit: 4096 with a disk in, 0 without. Read-only |

- An order finishes at once and moves exactly the bytes asked for: fewer at the end of
  the disk; none with no disk, or when writing to a write-protected one.
- Nothing is added to what is read.
- The disk is not wiped by a reset, and anyone may swap it unless the drive is locked
  (the editor's Drive button).
- A program disk, as the `boot` loader understands it: `M` `C`, then three words (where
  the program goes, how long it is, where to start), then the program's bytes.

### Timer: `0x80`

| Address | Name | |
|---|---|---|
| `0x80` | `TIMER_TICKS` | 16-bit: how many ticks the next sleep lasts (20 ticks to the second) |
| `0x82` | `TIMER_CTL` | write 1: sleep for `TIMER_TICKS` ticks, then carry on. Write 2: reboot |
| `0x84` | `TIMER_NOW` | 16-bit: ticks since power-on, wrapping at 65,536. Read-only |

- A sleeping program runs nothing and costs the server nothing.
- A reboot restarts the program from power-on and clears the terminal, so the next
  visitor meets the lock as the first did. Outputs go off.

## What the registers mean for a design

The registers are memory. Nothing distinguishes "the program turning its output on" from
"something writing 15 to address `0x29`". That cuts both ways for an author:

- **The signal is one byte.** Any path by which a player's input ends up written to
  `0x28`-`0x2d` opens the lock, whether or not the code that checks the answer ever runs.
  If a level is meant to be solved one particular way, ask what else in it writes to an
  address the player influences.
- **Memory protection does not cover the registers.** Marking pages read-only protects
  code and data from being changed; it does not stop a write to `RS_OUT`.
- **Halting does not shut the door.** A program that ends with its output on leaves it on
  for everyone, and leaves its last screen showing. On a shared server, end with a pulse
  and a reboot.
- **The password is out of reach only while the program leaves it there.** `HSM_CTL = 3`
  brings it into memory. Use it on a computer whose job is to give the password out, and
  remember that anything able to run its own code there can write 3 as well.
- **Input is exactly what was typed.** Whether a buffer ends in 0 is up to the program,
  and so is what happens when the input fills the buffer completely.
- **Unlocked protection can be undone.** If a level relies on memory protection, lock it
  (`MPU_CTL = 3`).
- **A disk is under the player's control** unless the drive is locked. A program that
  trusts what it reads from a disk is trusting the player.
- **Random numbers cannot be predicted from a debugger**, but a value the program has
  already drawn and stored is in memory like anything else. Whether a debugger can see it
  depends on the computer's debug setting, below.

None of this is a flaw to be worked around. These are the rules of the machine, and the
interesting challenges are the ones built on them deliberately.

## What a player's debugger gets

Anyone can open a debugger on any computer. It works on a copy; nothing done there
reaches the real one. What the copy contains is the author's business:

| | Fresh run (the default) | Live copy (`debug live`) |
|---|---|---|
| The program and its names | yes | yes |
| Memory and registers of the real run | no: it starts at power-on | yes, exactly as they stand |
| The password | no | no |
| The random generator's state | no | no |
| The disk in the drive | a copy | a copy |
| Redstone inputs | as they are now | as they are now |
| The source (assembly or C) | no | no |

- In a copy, a password check always fails and `HSM_CTL = 3` stores nothing.
- A copy keeps no time: a sleep is stepped straight over, and a reboot request stops it.
- The debugger can set registers, write memory and assemble instructions into its copy.
  That changes nothing real, but a player can use it to try anything.
- Names come from the program: labels in assembly, function and global names in C. Hints
  are whatever the author wrote. C source lines never reach the game.

Set the mode with the editor's Debug button or `/minecorruption debug <pos> fresh|live`.

## Assembly

Written in the in-game editor (hold the Programmer, right-click a computer you own) or in
a `.s` file. One instruction per line:

    label:  mnemonic[.b]  source, destination    ; comment

| Operand | Meaning |
|---|---|
| `r4` ... `r15`, `pc`, `sp`, `sr` | a register |
| `#42`, `#0x2a`, `#'A'`, `#name` | the value itself |
| `&0x2000`, `&name` | the memory at that address |
| `name` | the same, addressed relative to the program counter |
| `4(r12)`, `name(r12)` | the memory at a register plus an offset |
| `@r12` | the memory a register points at |
| `@r12+` | the same, then move the register on by 1 (byte) or 2 (word) |

`.b` makes an instruction work on a byte instead of a word. Values can be sums and
differences of numbers, characters and names: `#BUF+2`.

Instructions: `mov add addc sub subc cmp dadd bit bic bis xor and`, `rra rrc swpb sxt push
call reti`, the jumps `jmp jz jeq jnz jne jc jhs jnc jlo jn jge jl`, and the usual
shorthands `nop ret pop br clr inc incd dec decd tst inv rla rlc adc sbc dadc setc clrc
setz clrz setn clrn dint eint`. In the debugger, `help asm` is a short guide to reading
them.

| Directive | |
|---|---|
| `.org 0x4400` | continue at this address |
| `.equ NAME, value` | give a value a name |
| `.word a, b` / `.byte a, b` | 16-bit / 8-bit values |
| `.ascii "text"` / `.asciz "text"` | text; `.asciz` adds a 0. `\n` and the like work |
| `.space n` | leave n bytes |
| `.align` | move to an even address |

A program must say where it starts:

            .org  0xfffe
            .word start

### The starter program's helpers

A new computer's editor opens on a working lock with these already written. They use
`r13`-`r15` and leave other registers alone.

| Helper | Takes | Gives back |
|---|---|---|
| `puts` | `r15` = text ending in 0 | prints it |
| `read` | `r15` = where to store, `r14` = most bytes | `r15` = how many arrived. Nothing added |
| `gets` | the same | the same, and a 0 written after the text (so allow one more byte) |
| `streq` | `r15`, `r14` = two texts | `r15` = 1 if the same, else 0 |
| `checkpw` | `r15` = text | `r15` = 1 if it is the computer's password, else 0 |
| `readpw` | `r15` = where to store, `r14` = most bytes | `r15` = how many bytes of the password arrived |
| `sleep` | `r15` = ticks | returns when the time is up |
| `pulse` | `r15` = face, `r14` = strength, `r13` = seconds | signal on, wait, signal off |
| `reboot` | (reach it with `jmp`) | does not return |

They are ordinary code in the program, there to be read, changed or deleted.

## C

Written outside the game with the kit in `firmware-c/` (see its
[README](../firmware-c/README.md) for setup, building and getting a level into the game).
Include `mc.h`. `int` and pointers are 16 bits; there is no standard library beyond what
is listed here.

| | |
|---|---|
| **Terminal** | `mc_putc(c)`, `mc_puts(s)`, `mc_put_dec(n)`, `mc_put_hex(n)`, `mc_printf(format, ...)` with `%d %u %x %s %c %%` and widths |
| | `mc_read(buf, max)`: exactly what was typed, returns the count, adds nothing |
| | `mc_gets(buf, max)`: the same, then writes a 0 at `buf[count]`, so `buf` needs `max + 1` bytes |
| | `mc_parse_dec(s)`, `mc_parse_hex(s)` |
| **Redstone** | `mc_redstone(face, level)`, `mc_redstone_in(face)`; faces are `MC_FRONT`, `MC_BACK`, `MC_LEFT`, `MC_RIGHT`, `MC_TOP`, `MC_BOTTOM` |
| **Time** | `mc_sleep(ticks)`, `mc_ticks()`, `mc_pulse(face, level, seconds)`, `mc_reboot()`; `MC_TICKS_PER_SECOND` is 20 |
| **Random** | `mc_random()`, `mc_random_below(n)` |
| **Password** | `mc_check_password(attempt)`, `mc_open_with_password(attempt, face)`, `mc_read_password(buf, max)` |
| **Memory protection** | `mc_protect_pages(first, last, allow)` with `MC_WRITE`, `MC_EXECUTE`; `mc_protect_on(lock)` |
| **Disk** | `mc_disk_present()`, `mc_disk_protected()`, `mc_disk_read(pos, buf, len)`, `mc_disk_write(pos, buf, len)` |
| **Heap** | `malloc(size)`, `free(p)` |
| **Strings and memory** | `strlen strcmp strncmp strcpy strncpy strcat strchr memcpy memmove memset memcmp` |
| **Stopping** | `mc_halt()`, or return from `main` |

Every register is also a macro of the same name as in the tables above, so `RS_OUT_BACK =
15;` is the same as `mc_redstone(MC_BACK, 15)`. The library functions are thin wrappers
over the registers; `mc.h` documents each one.

What the compiled program looks like, which is what a player will be reading:

- **Layout.** Three startup instructions at `0x4400` (set the stack pointer, call `main`,
  halt), then `main`, then your other functions in the order you wrote them, then your
  text, then the library.
- **Names.** Your functions and globals keep their names. Library and compiler names
  start with an underscore: `mc_puts` shows as `_mc_puts`.
- **No optimisation**, so each line of C is a few plain instructions and every call names
  what it calls. A comment `// mc-cflags: -Os` in the source changes that for one level.
- **Locals are on the stack in the order they were declared**, at `sp` plus an offset,
  below the saved return address. Globals are from `0x2000` up.
- **A `char` array can land on an odd address.** Reading it through an `int *` then reads
  the word at the even address below. Make such buffers an even size, or build values
  from bytes.
- **Arguments** go in `r12`, `r13`, `r14`, `r15` in that order; the result comes back in
  `r12`.

The standard string functions behave as in standard C, including the lack of checking:
`strcpy` and `strcat` write as much as the source holds.

### The heap

`malloc` and `free` manage `0x8000` to `0xc000`. Each block is a 2-byte header followed by
its bytes:

    8000: [size | in use]  [ block's bytes ... ]
          [size | in use]  [ block's bytes ... ]      ...up to c000

- The header is the block's size, always even, with the lowest bit set while it is in use.
  The next block's header follows the block's last byte.
- `malloc` takes the first free block that is big enough and cuts off the rest as a new
  free block. The first block handed out is at `0x8002`.
- `free` only clears the in-use bit. Neighbouring free blocks are joined the next time
  `malloc` passes them.
- New blocks are not cleared: they hold whatever was there before.
- Nothing is checked. Freeing twice, freeing an address `malloc` did not give out, or
  writing past a block's end changes the headers, and the heap carries on from whatever
  they now say.

## Testing outside the game

    ./mc run NAME            use the level as a player would
    ./mc debug NAME          the same debugger as in the game
    ./mc test NAME           run the level's .test scripts
    ./mc debug NAME --no-source     exactly what a player sees

`--secret TEXT` sets the password, `--seed N` makes the random numbers repeat, and
`--disk FILE` puts a file in the drive. In these tools the debugger works on the machine
itself, not a copy, so it does have the password you gave it; in the game a player's
never does.

A `.test` script checks a level line by line (`expect`, `type`, `signal`, `input`,
`state`, `secret`, `disk` and so on). Write one that solves the level the way you mean it
to be solved, and one for each way you mean it not to be.
