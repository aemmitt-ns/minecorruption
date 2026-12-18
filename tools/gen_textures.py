#!/usr/bin/env python3
"""Generates the mod's 16x16 textures. Run from the repository root: python3 tools/gen_textures.py"""
import struct
import zlib
from pathlib import Path

OUT = Path("mod/src/main/resources/assets/minecorruption/textures")


def png(path, rows):
    raw = b"".join(b"\x00" + b"".join(bytes(p) for p in row) for row in rows)

    def chunk(kind, data):
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body))

    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0))
                     + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def art(picture, palette):
    assert len(picture) == 16 and all(len(line) == 16 for line in picture), "textures are 16x16"
    return [[palette[c] for c in line] for line in picture]


CASE = {
    "#": (38, 40, 46, 255),    # casing
    "+": (58, 61, 70, 255),    # highlight
    "-": (24, 25, 30, 255),    # shadow / vent
    "k": (6, 10, 8, 255),      # screen
    "g": (70, 235, 110, 255),  # phosphor
    "d": (30, 120, 55, 255),   # dim phosphor
    "r": (220, 60, 50, 255),   # power light
    "o": (200, 160, 60, 255),  # brass
    ".": (0, 0, 0, 0),
}

CASE.update({
    "R": (255, 70, 50, 255),   # signal light, on
    "x": (70, 22, 20, 255),    # signal light, off
    "e": (235, 80, 70, 255),   # fault text
    "f": (120, 35, 32, 255),   # dim fault text
})

# What the screen shows (10 wide, 9 tall), one picture per state.
SCREENS = {
    "idle": [
        "kkkkkkkkkk",
        "kddddkddkk",
        "kkkkkkkkkk",
        "kdddkkkkkk",
        "kkkkkkkkkk",
        "kddkddddkk",
        "kkkkkkkkkk",
        "kkkkkkkkkk",
        "kkkkkkkkkk",
    ],
    "prompt": [
        "kkkkkkkkkk",
        "kddddkddkk",
        "kkkkkkkkkk",
        "kdddkkkkkk",
        "kkkkkkkkkk",
        "kgkkkkkkkk",
        "kkgkgggkkk",
        "kgkkkkkkkk",
        "kkkkkkkkkk",
    ],
    "fault": [
        "kkkkkkkkkk",
        "kekkkkkkek",
        "kkekkkkekk",
        "kkkekkekkk",
        "kkkkeekkkk",
        "kkkekkekkk",
        "kkekkkkekk",
        "kekkkkkkek",
        "kkkkkkkkkk",
    ],
}

# The front: bezel, screen, and at the bottom a signal light that is red while the block emits redstone.
for screen, picture in SCREENS.items():
    for powered, light in (("off", "x"), ("on", "R")):
        rows = ["++++++++++++++++", "+##############-", "+#------------#-"]
        rows += ["+#-" + line + "-#-" for line in picture]
        rows += ["+#------------#-", "+#" + light + light + "#########g#-", "+##############-", "----------------"]
        png(OUT / f"block/computer_front_{screen}_{powered}.png", art(rows, CASE))

png(OUT / "block/computer_side.png", art([
    "++++++++++++++++",
    "+##############-",
    "+##############-",
    "+##----------##-",
    "+##++++++++++##-",
    "+##----------##-",
    "+##++++++++++##-",
    "+##----------##-",
    "+##++++++++++##-",
    "+##----------##-",
    "+##++++++++++##-",
    "+##############-",
    "+##############-",
    "+#o##########o#-",
    "+##############-",
    "----------------",
], CASE))

png(OUT / "block/computer_top.png", art([
    "++++++++++++++++",
    "+##############-",
    "+#o##########o#-",
    "+##############-",
    "+###--------###-",
    "+###-++++++-###-",
    "+###-+####+-###-",
    "+###-+####+-###-",
    "+###-+####+-###-",
    "+###-+####+-###-",
    "+###-++++++-###-",
    "+###--------###-",
    "+##############-",
    "+#o##########o#-",
    "+##############-",
    "----------------",
], CASE))

# the debugger: a probe on a small circuit board
png(OUT / "item/debugger.png", art([
    "................",
    "............oo..",
    "...........o++o.",
    "..........o++o..",
    ".........-++o...",
    "........-##-....",
    ".......-##-.....",
    "..dddd-##-......",
    ".dgggg##-.......",
    ".dgkkgg-........",
    ".dgkgkgd........",
    ".dgkkkgd..r.....",
    ".dggggdd.r......",
    "..ddddd.r.......",
    ".......r........",
    "................",
], CASE))

# One model per look, and a blockstate file choosing between them.
import json

ASSETS = OUT.parent
variants = {}
for screen in SCREENS:
    for powered in ("off", "on"):
        name = f"computer_{screen}_{powered}"
        (ASSETS / "models/block" / f"{name}.json").write_text(json.dumps({
            "parent": "minecraft:block/orientable",
            "textures": {
                "top": "minecorruption:block/computer_top",
                "front": f"minecorruption:block/computer_front_{screen}_{powered}",
                "side": "minecorruption:block/computer_side",
            },
        }, indent=2) + "\n")
        for facing, turn in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
            variant = {"model": f"minecorruption:block/{name}"}
            if turn:
                variant["y"] = turn
            variants[f"facing={facing},powered={'true' if powered == 'on' else 'false'},screen={screen}"] = variant
(ASSETS / "blockstates/computer.json").write_text(json.dumps({"variants": variants}, indent=2) + "\n")

# the programmer: a small handheld with a screen and keys
png(OUT / "item/programmer.png", art([
    "................",
    "..############..",
    ".#++++++++++++#.",
    ".#+kkkkkkkkkk+#.",
    ".#+kgkgggkkkk+#.",
    ".#+kkkkkkkkkk+#.",
    ".#+kdddkddkkk+#.",
    ".#+kkkkkkkkkk+#.",
    ".#++++++++++++#.",
    ".#-o-o-o-o-o-##.",
    ".#o-o-o-o-o-o##.",
    ".#-o-o-o-o-o-##.",
    ".#############-.",
    "..------------..",
    "................",
    "................",
], CASE))
(ASSETS / "models/item/programmer.json").write_text(json.dumps({
    "parent": "minecraft:item/generated", "textures": {"layer0": "minecorruption:item/programmer"}}, indent=2) + "\n")
(ASSETS / "items/programmer.json").write_text(json.dumps({
    "model": {"type": "minecraft:model", "model": "minecorruption:item/programmer"}}) + "\n")

# the disk: a floppy, with a metal shutter and a paper label
CASE.update({"m": (170, 176, 186, 255), "M": (120, 126, 138, 255), "l": (232, 228, 212, 255), "i": (120, 130, 150, 255)})
png(OUT / "item/disk.png", art([
    "................",
    ".#############..",
    ".#+#mmmmmMm#+##.",
    ".#+#mmmmmMm#++#.",
    ".#+#mmmmmMm#++#.",
    ".#+#mmmmmmm#++#.",
    ".#++#######+++#.",
    ".#++++++++++++#.",
    ".#+llllllllll+#.",
    ".#+liiiiiiill+#.",
    ".#+llllllllll+#.",
    ".#+liiiiillll+#.",
    ".#+llllllllll+#.",
    ".#+llllllllll+#.",
    ".##############.",
    "................",
], CASE))
(ASSETS / "models/item/disk.json").write_text(json.dumps({
    "parent": "minecraft:item/generated", "textures": {"layer0": "minecorruption:item/disk"}}, indent=2) + "\n")
(ASSETS / "items/disk.json").write_text(json.dumps({
    "model": {"type": "minecraft:model", "model": "minecorruption:item/disk"}}) + "\n")

# the plot stake: a striped surveyor's post with a cap
CASE.update({"w": (236, 236, 230, 255), "s": (200, 52, 44, 255), "c": (70, 60, 52, 255), "t": (232, 196, 80, 255)})
png(OUT / "block/plot_stake.png", art(
    ["tttttttttttttttt", "cccccccccccccccc"] + ["ssssssssssssssss" if (r // 2) % 2 == 0 else "wwwwwwwwwwwwwwww" for r in range(14)], CASE))
sides = {face: {"uv": [5, 2, 11, 16], "texture": "#post"} for face in ("north", "south", "east", "west")}
cap_sides = {face: {"uv": [4, 0, 12, 2], "texture": "#post"} for face in ("north", "south", "east", "west")}
(ASSETS / "models/block/plot_stake.json").write_text(json.dumps({
    "parent": "minecraft:block/block",
    "textures": {"post": "minecorruption:block/plot_stake", "particle": "minecorruption:block/plot_stake"},
    "elements": [
        {"from": [5, 0, 5], "to": [11, 14, 11], "faces": dict(sides, down={"uv": [5, 2, 11, 8], "texture": "#post"})},
        {"from": [4, 14, 4], "to": [12, 16, 12], "faces": dict(cap_sides, up={"uv": [4, 0, 12, 1], "texture": "#post"},
                                                                 down={"uv": [4, 1, 12, 2], "texture": "#post"})},
    ],
}, indent=2) + "\n")
(ASSETS / "blockstates/plot_stake.json").write_text(json.dumps({"variants": {"": {"model": "minecorruption:block/plot_stake"}}}, indent=2) + "\n")
(ASSETS / "items/plot_stake.json").write_text(json.dumps({"model": {"type": "minecraft:model", "model": "minecorruption:block/plot_stake"}}) + "\n")
# Redstone dust, redrawn as an insulated wire: a bright core between darker edges, with a
# square joint where wires meet or turn. These replace the game's own textures (for players
# with the mod), so they are greys: the game tints them red, brighter the stronger the signal.
WIRE = {".": (0, 0, 0, 0), "e": (95, 95, 95, 255), "c": (255, 255, 255, 255), "s": (190, 190, 190, 255), "j": (140, 140, 140, 255)}
VANILLA = ASSETS.parent / "minecraft/textures/block"
# The game builds a junction out of overlapping flat pieces at the same height: a half-tile strip
# for each arm, plus the dot. Where two arms cross they disagree about the pixels in the middle,
# and pieces at one height that disagree flicker. Arms only ever cross where the game also draws
# the dot, so the dot is lifted a hair above them and made solid over the whole crossing: it is
# what you see there, and the arms can stay a plain unbroken wire for straight runs.
line = art(["......ecse......"] * 16, WIRE)
png(VANILLA / "redstone_dust_line0.png", line)
png(VANILLA / "redstone_dust_line1.png", line)
png(VANILLA / "redstone_dust_dot.png", art([
    "................",
    "................",
    "................",
    "................",
    "................",
    ".....eeeeee.....",
    ".....ejjjje.....",
    ".....ejcsje.....",
    ".....ejssje.....",
    ".....ejjjje.....",
    ".....eeeeee.....",
    "................",
    "................",
    "................",
    "................",
    "................",
], WIRE))
DOT_HEIGHT = 0.5        # the arms are at 0.25
flat = lambda texture, tinted: {"from": [0, DOT_HEIGHT, 0], "to": [16, DOT_HEIGHT, 16], "shade_direction_override": "up", "faces": {
    "up": dict({"uv": [0, 0, 16, 16], "texture": texture}, **({"tintindex": 0} if tinted else {})),
    "down": dict({"uv": [0, 16, 16, 0], "texture": texture}, **({"tintindex": 0} if tinted else {}))}}
(VANILLA.parent.parent / "models/block").mkdir(parents=True, exist_ok=True)
(VANILLA.parent.parent / "models/block/redstone_dust_dot.json").write_text(json.dumps({
    "ambientocclusion": False,
    "textures": {"particle": "block/redstone_dust_dot",
                 "line": {"sprite": "block/redstone_dust_dot", "force_translucent": True},
                 "overlay": {"sprite": "block/redstone_dust_overlay", "force_translucent": True}},
    "elements": [flat("#line", True), flat("#overlay", False)]}, indent=2) + "\n")
for name in ("line0", "line1", "dot"):
    (VANILLA / f"redstone_dust_{name}.png.mcmeta").write_text('{"texture": {"mipmap_strategy": "mean"}}\n')

# For players without the mod who take the resource pack, the server sends a computer as a
# note block in a state the plain game never tells apart from any other: the custom-head
# instrument with notes 1 to 12 (ComputerBlock.packState). Here the pack draws those states
# as the computer, and every other note block state as the ordinary note block.
PACK = ASSETS.parent.parent.parent.parent / "resourcepack/assets/minecraft/blockstates"
PACK.mkdir(parents=True, exist_ok=True)
INSTRUMENTS = ["harp", "basedrum", "snare", "hat", "bass", "flute", "bell", "guitar", "chime", "xylophone", "iron_xylophone",
               "cow_bell", "didgeridoo", "bit", "banjo", "pling", "trumpet", "trumpet_exposed", "trumpet_oxidized",
               "trumpet_weathered", "zombie", "skeleton", "creeper", "dragon", "wither_skeleton", "piglin"]     # all but custom_head
parts = [{"when": {"OR": [{"instrument": "|".join(INSTRUMENTS)},
                          {"instrument": "custom_head", "note": "|".join(str(n) for n in [0] + list(range(13, 25)))}]},
          "apply": {"model": "minecraft:block/note_block"}}]
# the order Direction.get2DDataValue() gives, with the turn each needs from a model that faces north
for index, (facing, turn) in enumerate((("south", 180), ("west", 270), ("north", 0), ("east", 90))):
    for s_index, screen in enumerate(("idle", "prompt", "fault")):
        for powered in ("off", "on"):
            apply = {"model": f"minecorruption:block/computer_{screen}_{powered}"}
            if turn:
                apply["y"] = turn
            parts.append({"when": {"instrument": "custom_head", "note": str(1 + index * 3 + s_index),
                                   "powered": "true" if powered == "on" else "false"}, "apply": apply})
(PACK / "note_block.json").write_text(json.dumps({"multipart": parts}, indent=1) + "\n")

print("wrote textures, models and blockstates under", ASSETS)
