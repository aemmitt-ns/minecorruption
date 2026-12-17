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
print("wrote textures, models and blockstates under", ASSETS)
