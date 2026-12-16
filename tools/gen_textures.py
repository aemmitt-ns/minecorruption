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

png(OUT / "block/computer_front.png", art([
    "++++++++++++++++",
    "+##############-",
    "+#------------#-",
    "+#-kkkkkkkkkk-#-",
    "+#-kgkkkkkkkk-#-",
    "+#-kkgkkkkkkk-#-",
    "+#-kgkkgggkkk-#-",
    "+#-kkkkkkkkkk-#-",
    "+#-kddddkddkk-#-",
    "+#-kkkkkkkkkk-#-",
    "+#-kdddkkkkkk-#-",
    "+#-kkkkkkkkkk-#-",
    "+#------------#-",
    "+##########r#g#-",
    "+##############-",
    "----------------",
], CASE))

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
print("wrote textures to", OUT)
