#!/usr/bin/env python3
"""Writes the function that builds the relay station demo level.

Run from the repository root: python3 tools/gen_station.py
In the game: stand on flat ground facing south and run  /function minecorruption:station

Layout, looking down, south at the bottom (x grows east, z grows south):

    z=0    outer wall, entrance at x=-1..0
    1-7    room 1   chest with a debugger
    8      wall     door at x=1, computer GATE at x=2, cable starts behind it at x=3
    9-15   room 2   glass along x=3 shows the cable running south at x=4
    16     wall     door at x=1, computer LINK at x=2, cable ends behind it
    17-23  room 3
    24     wall     door at x=1, computer VAULT at x=2
    25-31  room 4
    32     wall     door at x=1, computer GUARD at x=2
    33-35  alcove   the reward

Each computer sits in a dividing wall facing north, so its right side touches the
door beside it and (for the first two) its left side touches the cable.
"""
from pathlib import Path

OUT = Path("mod/src/main/resources/data/minecorruption/function/station.mcfunction")
Z0 = 2      # the building starts this far south of whoever runs the function
ROOMS = ((1, 7), (9, 15), (17, 23), (25, 31), (33, 35))
END = 36    # the outer south wall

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


note("shell, rooms and floor")
fill((-4, -1, 0), (5, 4, END), "minecraft:stone_bricks")
for z1, z2 in ROOMS:
    fill((-3, 0, z1), (2, 3, z2), "minecraft:air")
fill((-3, -1, 1), (2, -1, END - 1), "minecraft:polished_andesite")
fill((-4, 4, 0), (5, 4, END), "minecraft:deepslate_tiles")       # roof
for z1, z2 in ROOMS:
    fill((0, 0, z1), (1, 0, z2), "minecraft:red_carpet")       # a runner leading from door to door
    for x in (-2, 1):                                           # ceiling lights
        put((x, 4, z1 + 1), "minecraft:sea_lantern")
        put((x, 4, z2 - 1), "minecraft:sea_lantern")

note("outside: corner pillars, a framed entrance, windows, a parapet and a mast on the roof")
for x in (-4, 5):
    for z in (0, 8, 16, 24, 32, END):
        fill((x, -1, z), (x, 4, z), "minecraft:polished_deepslate")
fill((-2, 0, 0), (1, 3, 0), "minecraft:polished_deepslate")
fill((-1, 0, 0), (0, 2, 0), "minecraft:air")                    # the entrance itself
for z1, z2 in ((3, 5), (11, 13), (19, 21), (27, 29)):
    fill((-4, 1, z1), (-4, 2, z2), "minecraft:glass")           # west windows
for a, b in (((-4, 5, 0), (5, 5, 0)), ((-4, 5, END), (5, 5, END)), ((-4, 5, 0), (-4, 5, END)), ((5, 5, 0), (5, 5, END))):
    fill(a, b, "minecraft:stone_brick_slab")
fill((0, 5, 16), (0, 5, 16), "minecraft:polished_deepslate")
fill((0, 6, 16), (0, 10, 16), "minecraft:iron_bars")
put((0, 11, 16), "minecraft:lightning_rod")

note("the cable: redstone dust from behind the gate, along the east side, to behind the link receiver")
fill((4, 1, 8), (4, 2, 16), "minecraft:air")
put((3, 1, 8), "minecraft:air")
put((3, 1, 16), "minecraft:air")
fill((3, 1, 9), (3, 2, 15), "minecraft:glass")
fill((4, 1, 8), (4, 1, 16), "minecraft:redstone_wire")
put((3, 1, 8), "minecraft:redstone_wire")
put((3, 1, 16), "minecraft:redstone_wire")
sign((4, 2, 12), "west", ["service note", "vault password:", "amethyst"])

note("four doors, each beside the computer that controls it")
for z in (8, 16, 24, 32):
    put((1, 0, z), "minecraft:iron_door[half=lower,facing=south]")
    put((1, 1, z), "minecraft:iron_door[half=upper,facing=south]")
    put((2, 1, z), "minecorruption:computer[facing=north]")

note("the vault also lights a lamp behind it; the alcove holds the reward")
put((2, 1, 25), "minecraft:redstone_lamp")
put((-1, 0, END - 1), "minecraft:chest[facing=north]")
lines.append(f"item replace block {pos(-1, 0, END - 1)} container.12 with minecraft:diamond 8")
lines.append(f"item replace block {pos(-1, 0, END - 1)} container.13 with minecraft:cake 1")
lines.append(f"item replace block {pos(-1, 0, END - 1)} container.14 with minecraft:emerald 8")

note("a debugger for whoever walks in, and signs")
put((-3, 0, 1), "minecraft:chest[facing=east]")
lines.append(f"item replace block {pos(-3, 0, 1)} container.13 with minecorruption:debugger 1")
sign((-2, 1, -1), "north", ["RELAY STATION", "", "debugger in the", "chest inside"])
sign((0, 1, 7), "north", ["1: GATE", "", "in the debugger,", "type: hint"])
sign((0, 1, 15), "north", ["2: LINK", "", "needs a signal", "from the gate"])
sign((0, 1, 23), "north", ["3: VAULT"])
sign((0, 1, 31), "north", ["4: GUARD", "", "badge list", "was wiped"])

note("firmware")
lines.append(f"minecorruption flash {pos(2, 1, 8)} minecorruption:station_gate")
lines.append(f"minecorruption flash {pos(2, 1, 16)} minecorruption:station_link")
lines.append(f"minecorruption flash {pos(2, 1, 24)} minecorruption:station_vault")
lines.append(f"minecorruption secret {pos(2, 1, 24)} amethyst")
lines.append(f"minecorruption flash {pos(2, 1, 32)} minecorruption:station_guard")
lines.append('tellraw @s "Relay station built to the south. Take the debugger from the chest inside."')

header = [
    "# Builds the relay station demo level just south of whoever runs it.",
    "# Generated by tools/gen_station.py: edit that, not this.",
]
OUT.parent.mkdir(parents=True, exist_ok=True)
OUT.write_text("\n".join(header + lines) + "\n")
print(f"wrote {OUT} ({len(lines)} lines)")
