# Modrinth listing

What to put in each field of the Modrinth project form. The body under "Description" is
written for Modrinth's page; paste it as it is.

## Fields

| Field | Value |
|---|---|
| Name | Minecorruption |
| URL slug | minecorruption |
| Summary | Computers that run real firmware on an emulated CPU, wired to redstone. Take them apart with a debugger to open the door. |
| Icon | `docs/modrinth/icon.png` |
| Project type | Mod |
| Categories | Technology, Game Mechanics, Adventure (pick up to three; Education if it is offered) |
| Client side | Optional |
| Server side | Required |
| Licence | MIT |
| Source | the GitHub repository |
| Issues | the repository's issues page |

## The version to upload

| Field | Value |
|---|---|
| File | `minecorruption-<version>.jar` from the GitHub release |
| Version number | the same as the tag, without the `v` |
| Release channel | Release |
| Loaders | Fabric |
| Game versions | 26.4 |
| Dependencies | Fabric API, required. (Polymer is inside the jar and needs no entry.) |
| Additional file | `minecorruption-resource-pack.zip`, marked as an optional resource pack, if the form allows it |

## Gallery

Good candidates in `docs/screenshots/`: `0001_2-terminal-prompt.png` (the terminal),
`0005_5a-debugger-panes.png` (the debugger), `0020_e1-editor-template.png` (the editor),
`0009_7-three-computers.png` (the block), `0013_p1-plot-stake.png` (plots).

## Description

**Minecorruption** puts small computers in your world. Each one runs a real program on an
emulated 16-bit processor, and its pins are the six faces of the block: it reads redstone
coming in and drives redstone going out. Wire one to an iron door and you have a lock that
opens only when its program says so.

Then hand someone a **Debugger**. They can stop the program, step through it one
instruction at a time, read its memory and registers, and work out what it wants. It is a
capture-the-flag puzzle you walk up to, in the spirit of Microcorruption, and a friendly way
to learn how computers actually work underneath.

### What is in it

- **Lock Computer**: a block with a screen and a keyboard. Right-click to use its terminal.
- **Debugger**: breakpoints, single-stepping, stepping *backwards*, memory and register
  views, a disassembler and a one-line assembler. It works on a private copy, so
  experimenting never disturbs the real lock.
- **Programmer**: write your own programs in assembly in the game, or paste in a build made
  from C on your own machine. Programs can carry hints for whoever debugs them.
- **Devices**: redstone in and out on every face, a console, a timer, a random number
  source, a memory protection unit, a floppy disk drive, and a security module that keeps a
  password where the debugger cannot read it.
- **Disks**: carry programs and data between computers.
- **Plots**: plant a stake to claim an area for your own challenges. Visitors can press the
  buttons and use the computers, but cannot break, place or blow up anything inside.

### Playing without the mod

A server running Minecorruption can be joined with plain Minecraft. Players without the mod
get the terminal and the debugger as ordinary dialog windows, and with the server's resource
pack the computers look as they should. Writing programs needs the mod.

### Requirements

- Minecraft 26.4 with Fabric
- Fabric API

### Making challenges

The repository has a guide to the machine, its devices and the C kit
(`docs/CHALLENGE_DEV.md`), and a guide to running a server (`docs/SERVER.md`).
