#!/usr/bin/env python3
"""Writes the function that builds the campaign hall.

Run from the repository root: python3 tools/gen_campaign.py
In the game: stand on flat ground facing south and run  /function minecorruption:campaign

A long hall runs south. Computers sit in its side walls, screens facing in. Each has an
iron door on its right-hand side (as you look at the screen) with a small nook behind it;
a level opens its door by switching on its RIGHT side. Seven locks each hide one letter of
the vault's password; three more computers are empty slots for levels of your own. The
vault is in the end wall, with a treasure room behind it.

    west wall (x=-4), screens facing east         east wall (x=4), screens facing west
      z=4   1 MEMORY                                z=4   6 SEQUENCE  (levers beside and above)
      z=10  2 SCRAMBLE                              z=10  slot A
      z=16  3 SUM                                   z=16  slot B
      z=22  4 COUNT     (button beside it)          z=20-27  dust and levers for lock 7
      z=28  5 DICE                                  z=28  7 SIGNAL
                                                    z=34  slot C
    end wall (z=39): the vault, at x=2, door at x=1
"""
from pathlib import Path

OUT = Path("mod/src/main/resources/data/minecorruption/function/campaign.mcfunction")
Z0 = 2          # the building starts this far south of whoever runs the function
HALL_END = 38   # last row of the hall; the vault wall is the next one
END = 44        # the outer south wall
PASSWORD = "pistons"

lines = []


def pos(x, y, z):
    return f"~{x} ~{y} ~{z + Z0}"


def fill(a, b, block):
    lines.append(f"fill {pos(*a)} {pos(*b)} {block}")


def put(p, block):
    lines.append(f"setblock {pos(*p)} {block}")


def note(text):
    lines.append("")
    lines.append(f"# {text}")


def sign(p, facing, text):
    rows = (text + [""] * 4)[:4]
    messages = ",".join('"' + r + '"' for r in rows)
    put(p, f"minecraft:oak_wall_sign[facing={facing}]{{front_text:{{messages:[{messages}]}}}}")


def station(side, z, title, firmware, behind_door):
    """A computer in a side wall, its door and nook, and its signs.

    side is -1 for the west wall, +1 for the east. behind_door is the text of the sign in the nook.
    """
    wall = 4 * side
    facing = "east" if side < 0 else "west"         # the way the screen faces: into the hall
    door_z = z - 1 if side < 0 else z + 1           # the computer's right-hand side
    put((wall, 1, z), f"minecorruption:computer[facing={facing}]")
    put((wall, 0, door_z), f"minecraft:iron_door[half=lower,facing={facing}]")
    put((wall, 1, door_z), f"minecraft:iron_door[half=upper,facing={facing}]")
    fill((wall + side, 0, door_z), (wall + side, 1, door_z), "minecraft:air")       # the nook
    sign((wall + side, 0, door_z), facing, behind_door)
    sign((wall - side, 3, z), facing, title)
    lines.append(f"minecorruption flash {pos(wall, 1, z)} minecorruption:{firmware}")


note("shell, hall, treasure room, floor and lights")
fill((-6, -1, 0), (6, 5, END), "minecraft:stone_bricks")
fill((-3, 0, 1), (3, 4, HALL_END), "minecraft:air")
fill((-3, 0, HALL_END + 2), (3, 4, END - 1), "minecraft:air")
fill((-3, -1, 1), (3, -1, END - 1), "minecraft:polished_andesite")
fill((-6, 5, 0), (6, 5, END), "minecraft:deepslate_tiles")
fill((0, 0, 1), (0, 0, HALL_END), "minecraft:red_carpet")
for z in range(3, HALL_END, 6):
    put((-2, 5, z), "minecraft:sea_lantern")
    put((2, 5, z), "minecraft:sea_lantern")
put((0, 5, END - 3), "minecraft:sea_lantern")

note("entrance")
fill((-2, 0, 0), (1, 3, 0), "minecraft:polished_deepslate")
fill((-1, 0, 0), (0, 2, 0), "minecraft:air")
for x in (-6, 6):
    for z in (0, END):
        fill((x, -1, z), (x, 5, z), "minecraft:polished_deepslate")
sign((-2, 1, -1), "north", ["THE VAULT WING", "seven locks,", "seven letters,", "one vault"])
put((2, 0, 1), "minecraft:chest[facing=south]")
lines.append(f"item replace block {pos(2, 0, 1)} container.13 with minecorruption:debugger 1")
sign((3, 1, 2), "west", ["Debugger in", "the chest.", "In it, type:", "hint"])

note("the seven locks: each hides one letter of the vault password behind its door")
LOCKS = [
    (-1, 4, "1: MEMORY", "camp_memory"),
    (-1, 10, "2: SCRAMBLE", "camp_scramble"),
    (-1, 16, "3: SUM", "camp_sum"),
    (-1, 22, "4: COUNT", "camp_count"),
    (-1, 28, "5: DICE", "camp_dice"),
    (1, 4, "6: SEQUENCE", "camp_sequence"),
    (1, 28, "7: SIGNAL", "camp_signal"),
]
for number, (side, z, title, firmware) in enumerate(LOCKS, start=1):
    station(side, z, [title], firmware, ["vault letter", f"{number} of {len(LOCKS)}:", PASSWORD[number - 1].upper()])

note("lock 4: a button on the wall block to the computer's left")
put((-3, 1, 23), "minecraft:stone_button[face=wall,facing=east]")

note("lock 6: levers on the wall blocks to the computer's left and above it")
put((3, 1, 3), "minecraft:lever[face=wall,facing=west]")
put((3, 2, 4), "minecraft:lever[face=wall,facing=west]")

note("lock 7: a line of dust in a recess in the wall, ending at the computer's left, with levers above it")
# It stops at z=20: one block further and its end would power the wall beside slot B's door.
fill((4, 1, 20), (4, 2, 27), "minecraft:air")
fill((4, 1, 20), (4, 1, 27), "minecraft:redstone_wire")
for z in (20, 22, 24, 26):
    put((4, 2, z), "minecraft:lever[face=wall,facing=west]")

note("three empty slots for levels of your own")
for letter, z in (("A", 10), ("B", 16), ("C", 34)):
    station(1, z, [f"SLOT {letter}", "", "your level", "goes here"], "camp_slot", [f"slot {letter}", "", "put a prize", "in here"])

note("the vault, in the end wall, and the treasure room behind it")
vault = (2, 1, HALL_END + 1)
put(vault, "minecorruption:computer[facing=north]")
put((1, 0, HALL_END + 1), "minecraft:iron_door[half=lower,facing=south]")
put((1, 1, HALL_END + 1), "minecraft:iron_door[half=upper,facing=south]")
sign((2, 3, HALL_END), "north", ["THE VAULT", "", "seven letters,", "in order"])
lines.append(f"minecorruption flash {pos(*vault)} minecorruption:camp_vault")
lines.append(f"minecorruption secret {pos(*vault)} {PASSWORD}")
put((0, 0, END - 1), "minecraft:chest[facing=north]")
lines.append(f"item replace block {pos(0, 0, END - 1)} container.12 with minecraft:diamond 16")
lines.append(f"item replace block {pos(0, 0, END - 1)} container.13 with minecraft:cake 1")
lines.append(f"item replace block {pos(0, 0, END - 1)} container.14 with minecraft:emerald 16")
sign((0, 2, END - 1), "north", ["Well done.", "", "You read your", "way in."])

lines.append('tellraw @s "The vault wing is built to the south. Take the debugger from the chest inside."')

header = [
    "# Builds the campaign hall just south of whoever runs it.",
    "# Generated by tools/gen_campaign.py: edit that, not this.",
]
OUT.parent.mkdir(parents=True, exist_ok=True)
OUT.write_text("\n".join(header + lines) + "\n")
print(f"wrote {OUT} ({len(lines)} lines)")
