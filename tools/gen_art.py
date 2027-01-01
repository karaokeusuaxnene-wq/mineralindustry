#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Idempotent pixel-art asset generator for the Minecraft mod 'mineralindustry'.

Only the Python standard library and Pillow are used.  Running the script writes
every texture into ``src/main/resources/assets/mineralindustry/textures`` and
rebuilds the enlarged preview sheets under ``build/previews``.  All art is
deterministic (hand-authored sprite grids + deterministic procedural helpers),
so two consecutive runs produce byte-identical files.

Usage:
    python tools/gen_art.py                 # generate all required + optional assets + previews
    python tools/gen_art.py --no-previews   # generate textures only
    python tools/gen_art.py --only ores     # regenerate one section (dev convenience)
"""

import math
import os
import random
import sys
import hashlib
from PIL import Image, ImageDraw, ImageFont

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PROJECT_DIR = os.path.dirname(SCRIPT_DIR)
RES_DIR = os.path.join(PROJECT_DIR, "src", "main", "resources", "assets", "mineralindustry")
TEX_DIR = os.path.join(RES_DIR, "textures")
TEX_BLOCK = os.path.join(TEX_DIR, "block")
TEX_ITEM = os.path.join(TEX_DIR, "item")
TEX_GUI = os.path.join(TEX_DIR, "gui", "container")
PREVIEWS_DIR = os.path.join(PROJECT_DIR, "build", "previews")

# ---------------------------------------------------------------------------
# Tiny pixel-art toolkit (zero anti-aliasing, RGBA only)
# ---------------------------------------------------------------------------


def rgba(value, a=255):
    """'#RRGGBB' (or '#RRGGBBAA') / tuple -> RGBA tuple."""
    if isinstance(value, tuple):
        return value if len(value) == 4 else (value[0], value[1], value[2], a)
    h = value.lstrip("#")
    if len(h) == 8:
        return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), int(h[6:8], 16))
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def with_alpha(color, a):
    c = rgba(color)
    return (c[0], c[1], c[2], a)


def mix(a, b, t):
    """Linear blend of two RGBA colours (t in 0..1)."""
    a = rgba(a)
    b = rgba(b)
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(4))


def shade(color, factor):
    """Multiply RGB channels (keep alpha)."""
    c = rgba(color)
    return (
        max(0, min(255, int(round(c[0] * factor)))),
        max(0, min(255, int(round(c[1] * factor)))),
        max(0, min(255, int(round(c[2] * factor)))),
        c[3],
    )


def new_canvas(w=16, h=16, fill=(0, 0, 0, 0)):
    return Image.new("RGBA", (w, h), fill)


def put(img, x, y, color):
    if 0 <= x < img.width and 0 <= y < img.height:
        img.putpixel((x, y), rgba(color))


def get(img, x, y):
    if 0 <= x < img.width and 0 <= y < img.height:
        return img.getpixel((x, y))
    return (0, 0, 0, 0)


def rect(img, x0, y0, x1, y1, color):
    c = rgba(color)
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            put(img, x, y, c)


def hline(img, x0, x1, y, color):
    rect(img, x0, y, x1, y, color)


def vline(img, x, y0, y1, color):
    rect(img, x, y0, x, y1, color)


def frame(img, x0, y0, x1, y1, color):
    hline(img, x0, x1, y0, color)
    hline(img, x0, x1, y1, color)
    vline(img, x0, y0, y1, color)
    vline(img, x1, y0, y1, color)


def stamp(img, rows, cmap, x0=0, y0=0, max_w=64):
    """Paint a character-grid sprite onto ``img`` at (x0, y0).

    '.' and ' ' are transparent.  Rows shorter than the widest row are padded
    with transparency (only trailing dots may be omitted).
    """
    for dy, row in enumerate(rows):
        if len(row) > max_w:
            raise ValueError("sprite row %d too long (%d > %d): %r" % (dy, len(row), max_w, row))
        for dx, ch in enumerate(row):
            if ch in (".", " "):
                continue
            if ch not in cmap:
                raise KeyError("unknown sprite char %r in row %r" % (ch, row))
            put(img, x0 + dx, y0 + dy, cmap[ch])


def sprite(rows, cmap, w=16, h=16, bg=None):
    img = new_canvas(w, h) if bg is None else new_canvas(w, h, rgba(bg))
    stamp(img, rows, cmap, 0, 0)
    return img


def stamp_sym(img, rows, cmap, x0=0, y0=0):
    """Stamp a grid that is horizontally mirrored around x=8 (rows are 8 wide)."""
    for dy, row in enumerate(rows):
        for dx, ch in enumerate(row):
            if ch in (".", " "):
                continue
            put(img, x0 + dx, y0 + dy, cmap[ch])
            put(img, 15 - (x0 + dx), y0 + dy, cmap[ch])


def noise01(x, y, salt=0):
    """Deterministic hash-based pseudo random in [0, 1) (no global RNG state)."""
    n = (x * 374761393 + y * 668265263 + salt * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n = n ^ (n >> 16)
    return n / 4294967296.0


# ---------------------------------------------------------------------------
# Preview helpers
# ---------------------------------------------------------------------------

BG_DARK = (24, 27, 33, 255)
BG_CELL = (44, 48, 57, 255)
BG_CELL2 = (36, 40, 47, 255)
INK = (226, 231, 239, 255)
INK_DIM = (158, 166, 178, 255)
ACCENT = (255, 176, 112, 255)

_FONT_CACHE = {}


def get_font(size=13, cjk=False):
    key = (size, cjk)
    if key in _FONT_CACHE:
        return _FONT_CACHE[key]
    candidates = []
    if cjk:
        candidates += ["C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simhei.ttf", "C:/Windows/Fonts/msyhbd.ttc"]
    candidates += ["C:/Windows/Fonts/segoeui.ttf", "C:/Windows/Fonts/arial.ttf", "DejaVuSans.ttf"]
    font = None
    for path in candidates:
        try:
            if os.path.exists(path):
                font = ImageFont.truetype(path, size)
                break
        except Exception:
            continue
    if font is None:
        font = ImageFont.load_default()
    _FONT_CACHE[key] = font
    return font


def draw_checker(canvas, x, y, w, h, cell=8):
    for dy in range(h):
        for dx in range(w):
            c = BG_CELL if ((dx // cell + dy // cell) & 1) == 0 else BG_CELL2
            canvas.putpixel((x + dx, y + dy), c + (255,) if len(c) == 3 else c)


def paste_scaled(canvas, img, x, y, scale, checker=False):
    scaled = img.resize((img.width * scale, img.height * scale), Image.Resampling.NEAREST)
    if checker:
        draw_checker(canvas, x, y, scaled.width, scaled.height, cell=max(4, scale * 2))
    canvas.paste(scaled, (x, y), scaled)
    return scaled


def grid_preview(entries, out_path, title, scale=8, cols=6, cell_w=None, cell_h=None, subtitle="", tile2x2=False):
    """Contact sheet: enlarged nearest-neighbour sprites with labels.

    entries: list of (label, PIL image).  tile2x2 repeats the sprite 2x2 first.
    """
    font = get_font(13, cjk=True)
    small = get_font(11, cjk=True)
    title_font = get_font(17, cjk=True)
    if tile2x2:
        processed = []
        for label, im in entries:
            t = new_canvas(im.width * 2, im.height * 2)
            for ty in range(2):
                for tx in range(2):
                    t.paste(im, (tx * im.width, ty * im.height))
            processed.append((label, t))
        entries = processed
    max_w = max(im.width for _, im in entries) if entries else 16
    max_h = max(im.height for _, im in entries) if entries else 16
    cell_w = cell_w or max(150, 16 * scale + 34)
    cell_h = cell_h or (max_h * scale + 40)
    pad = 22
    header_h = 46
    rows = int(math.ceil(len(entries) / float(cols)))
    w = pad * 2 + cols * cell_w
    h = header_h + pad + rows * cell_h + pad + (18 if subtitle else 0)
    canvas = Image.new("RGBA", (w, h), BG_DARK)
    draw = ImageDraw.Draw(canvas)
    draw.text((pad, 12), title, fill=INK, font=title_font)
    if subtitle:
        draw.text((pad, 36), subtitle, fill=INK_DIM, font=small)
    for idx, (label, im) in enumerate(entries):
        r = idx // cols
        c = idx % cols
        cx = pad + c * cell_w
        cy = header_h + pad + r * cell_h
        sw, sh = im.width * scale, im.height * scale
        px = cx + (cell_w - sw) // 2
        py = cy + 2
        paste_scaled(canvas, im, px, py, scale, checker=True)
        draw.rectangle([px - 1, py - 1, px + sw, py + sh], outline=(80, 87, 100, 255))
        bbox = draw.textbbox((0, 0), label, font=small)
        tw = bbox[2] - bbox[0]
        tx = cx + max(2, (cell_w - tw) // 2)
        draw.text((tx, py + sh + 7), label, fill=INK, font=small)
    ensure_dir(os.path.dirname(out_path))
    canvas.save(out_path)
    return canvas


def ensure_dir(path):
    os.makedirs(path, exist_ok=True)


# ===========================================================================
# SECTION A - 17 ore vein blocks
# ===========================================================================

STONE_MAP = {
    "a": "#6F7073",  # base
    "b": "#7B7D81",  # light fleck
    "c": "#64666A",  # dark fleck
    "d": "#56585C",  # deep crack
    "e": "#8B8D91",  # highlight
}

# Shared stone bed used by every ore (hand-drawn, low-contrast, seamless-ish).
STONE = [
    "aabaaacaaabaaaca",
    "abbaacaaaaabaaaa",
    "aaaacaaabaaaaacb",
    "caaaaaaaacbaaaaa",
    "aacbaacaaaacaaaa",
    "aaaaaaaabaaaabaa",
    "baacaaacaaaacaaa",
    "aaaaacaaaaaabaaa",
    "acaaabaaacaaaaca",
    "aaacaaabaaabaaaa",
    "abaaaacaaaacaaab",
    "caaabaaaacaaabaa",
    "aaacaaabaaaaaaca",
    "aabaaaaacaaabaaa",
    "acaaacaaaaaacbaa",
    "baaaaacaaacaaaaa",
]


def stone_bed():
    return sprite(STONE, STONE_MAP)


def apply_stamps(img, cmap, stamps):
    for x, y, rows in stamps:
        stamp(img, rows, cmap, x, y)


# --- Iron family -----------------------------------------------------------

IRON_POOR = {
    "l": "#8F6E5E",
    "m": "#7A5A4E",
    "d": "#5A4239",
}
IRON_POOR_STAMPS = [
    (2, 2, ["lm", "md"]),
    (8, 4, ["lm", "md"]),
    (13, 7, ["lm", "md"]),
    (4, 8, ["lm", "md"]),
    (9, 11, ["lm", "md"]),
    (2, 12, ["lm", "md"]),
    (6, 13, ["d"]),
    (14, 3, ["d"]),
]

IRON_LIMONITE = {
    "D": "#5A3F1E",
    "b": "#86622E",
    "m": "#B58A4A",
    "l": "#D2A860",
    "h": "#E8C47A",
}
IRON_LIMONITE_STAMPS = [
    (2, 1, [
        "..bmmmlm..",
        ".bmmllmmh.",
        ".bmmmlmmb.",
        ".DmmmbmmD.",
        "..DmmDmD..",
    ]),
    (6, 5, [
        "..bmmmlm..",
        ".bmmllmmh.",
        ".bmmbmmmD.",
        ".DmmmmD...",
        "..DDD.....",
    ]),
    (1, 10, [
        ".bmmmlm..",
        "bmmllmmh.",
        "DmmmbmmD.",
        ".DmmDmmD.",
        "..DD.DD..",
    ]),
]

IRON_HEMATITE = {
    "D": "#4A1C16",
    "d": "#6B2A20",
    "m": "#8E3B2E",
    "l": "#B24A38",
    "h": "#C4573F",
    "w": "#F09070",
}
IRON_HEMATITE_STAMPS = [
    (1, 1, [
        ".DDDDDDD...",
        "DlllllmmD..",
        "DlhlllmmhD.",
        "DlllllmmhD.",
        "DllllmmmmD.",
        "DmmmllmmdD.",
        ".DmmmmmddD.",
        "..DmddddD..",
        "...DDDDD...",
    ]),
    (12, 2, [
        "DDDD.",
        "DlmD.",
        "DmdD.",
        ".DD..",
    ]),
    (8, 8, [
        ".DDDDDD.",
        "DlllmmmD",
        "DlhllmhD",
        "DlllmmhD",
        "DmmmmmdD",
        ".Dmmddd.",
        "..DDDD..",
    ]),
    (1, 10, [
        ".DDDD.",
        "DlhlmD",
        "DllmmD",
        "DmmmdD",
        ".DDDD.",
    ]),
]

MAGNETITE_BG_MAP = {"k": "#181B24", "d": "#23252E", "m": "#2C303D", "D": "#1D2029"}
MAGNETITE_BG = [
    "ddmmddkkddmmddkk",
    "dmmddkddmmddkddm",
    "mmddkkdmmddkddmm",
    "mddkkdmmddkkddmm",
    "ddkkdmmddkkddmmd",
    "dkkdmmddkkdmmddd",
    "kkdmmddkkdmmddkd",
    "kdmmddkkdmmddkkd",
    "dmmddkkdmmddkkdm",
    "mmddkkdmmddkkdmm",
    "mddkkdmmddkkdmmd",
    "ddkkdmmddkkdmmdd",
    "dkkdmmddkkdmmddd",
    "kkdmmddkkdmmddkd",
    "kdmmddkkdmmddkkd",
    "dmmddkkdmmddkkdm",
]
MAGNETITE = {
    "o": "#0D0F16",
    "d": "#2A3448",
    "l": "#3E4F6A",
    "L": "#5E7698",
    "h": "#7C95B8",
    "w": "#C6D8F0",
}
MAGNETITE_STAMPS = [
    (0, 2, [
        "...hLo...",
        "..oLhL...",
        "..oLllLo.",
        ".oLhllLLo",
        ".oLhlllLLo",
        ".oLlLLLldo",
        ".odlLLlldo",
        "..odllldo.",
        "...odLdo..",
        "....ooo...",
    ]),
    (8, 0, [
        "....hL..",
        "...oLhL.",
        "..oLllLo",
        "..oLlLLo",
        "...oLlLo",
        "....oLdo",
        ".....oo.",
    ]),
    (6, 8, [
        "...hLo...",
        "..oLlLo..",
        ".oLhlLLo.",
        ".oLllLLLo",
        ".odlLLLLo",
        "..odlLLdo",
        "...odLdo.",
        "....ooo..",
    ]),
    (4, 4, ["w"]),
    (11, 2, ["w"]),
    (9, 10, ["w"]),
]

# --- Copper family ---------------------------------------------------------

MALACHITE = {
    "B": "#3A2718",
    "b": "#6B4630",
    "c": "#8A5A3C",
    "g": "#1F4A3C",
    "d": "#276B54",
    "m": "#2F8F6B",
    "l": "#59B98C",
    "h": "#86D4A8",
    "w": "#B8F0CC",
}
MALACHITE_STAMPS = [
    (12, 3, [".bcc.", "bccbb", ".bb.."]),
    (1, 11, [".bc.", "bccb", ".bb."]),
    (12, 12, [".bcb.", "bccbb", ".bb.."]),
    (1, 2, [
        ".gdmmmdg..",
        "gdmlllmmdg",
        "dmlhhlmlmd",
        "dmlhllmlmd",
        "dmmllmlmmd",
        "gdmmlmmmdg",
        ".gdmmmmdg.",
        "..gddggd..",
    ]),
    (7, 9, [
        ".gdmmdg.",
        "gdmllmdg",
        "dmlhlmlm",
        "dmmllmlm",
        "gdmmmmdg",
        ".gdmmddg",
        "..ggddg.",
    ]),
    (4, 4, ["w"]),
    (10, 11, ["w"]),
]

CHALCOPYRITE = {
    "B": "#33200F",
    "b": "#6B4630",
    "d": "#5E3A22",
    "m": "#8A5A3C",
    "l": "#B0703F",
    "o": "#4A3510",
    "y": "#8A6A22",
    "Y": "#C9A43C",
    "L": "#E6C85C",
    "H": "#FFF0A0",
}
CHALCOPYRITE_STAMPS = [
    (1, 1, [".bmmb.", "bmmlmb", "bmmlmb", ".bmmb."]),
    (9, 7, [".bmmb.", "bmmlmb", "bmmlmb", ".bmmb."]),
    (2, 10, [".bmmb.", "bmmlmb", "bmmlmb", ".bmmb."]),
    (3, 2, [".LL.", "LHLY", "LYYy", ".yy."]),
    (8, 1, ["LHY", "YYy", ".y."]),
    (12, 3, ["LY", "Yy"]),
    (6, 6, ["LHY", "YYy", ".y."]),
    (10, 6, [".LL.", "LHLY", "LYYy", ".yy."]),
    (2, 8, ["LHY", "YYy", ".y."]),
    (13, 10, ["LY", "Yy"]),
    (5, 11, [".LL.", "LHLY", "LYYy", ".yy."]),
    (10, 12, ["LHY", "YYy", ".y."]),
    (1, 13, ["LY", "Yy"]),
    (8, 10, ["H"]),
    (14, 6, ["H"]),
    (1, 6, ["Y"]),
]

CHALCOCITE_BG_MAP = {"k": "#151A22", "d": "#1C232D", "m": "#242E3A", "D": "#2A3542"}
CHALCOCITE_BG = [
    "ddmmddkkddmmddkk",
    "dmmddkddmmddkddm",
    "mmddkkdmmddkddmm",
    "mddkkdmmddkkddmm",
    "ddkkdmmddkkddmmd",
    "dkkdmmddkkdmmddd",
    "kkdmmddkkdmmddkd",
    "kdmmddkkdmmddkkd",
    "dmmddkkdmmddkkdm",
    "mmddkkdmmddkkdmm",
    "mddkkdmmddkkdmmd",
    "ddkkdmmddkkdmmdd",
    "dkkdmmddkkdmmddd",
    "kkdmmddkkdmmddkd",
    "kdmmddkkdmmddkkd",
    "dmmddkkdmmddkkdm",
]
CHALCOCITE = {
    "o": "#0C1016",
    "D": "#26303C",
    "b": "#3A4A5C",
    "p": "#4E3C5C",
    "P": "#66506C",
    "m": "#7A4F36",
    "l": "#9E6642",
    "h": "#C08860",
}
CHALCOCITE_STAMPS = [
    # angular dark blue-black chunks: copper sheen on the lit upper-left rim,
    # iridescent purple sheen on the lower-right facet
    (1, 1, [
        "..mllmmD..",
        ".mllDbbbD.",
        "mlDbbbbbbD",
        "mlDbbbbpDD",
        "mmDbbbpPD.",
        ".mDDpPPDD.",
        "..oDDDDD..",
    ]),
    (11, 2, [
        ".mlmD",
        "mlDbD",
        "mDbbD",
        ".mDpD",
        "..oD.",
    ]),
    (0, 10, [
        ".mllmD.",
        "mlDbbD.",
        "mmDbpD.",
        ".mDpD..",
        "..oD...",
    ]),
    (7, 8, [
        "..mllmmD.",
        ".mllDbbbD",
        "mlDbbbbbbD",
        "mmDbbbpPD",
        ".mDpPPDD.",
        "..oDDDD..",
    ]),
    (4, 2, ["h"]),
    (13, 3, ["h"]),
    (2, 11, ["h"]),
    (10, 9, ["h"]),
    (8, 13, ["P"]),
    (14, 11, ["P"]),
    (2, 14, ["P"]),
]

CUPRITE = {
    "D": "#4A1E14",
    "d": "#7A2E1E",
    "m": "#9E3F2A",
    "l": "#C4583A",
    "o": "#E0703C",
    "h": "#FFA05A",
    "w": "#FFD09A",
}
CUPRITE_STAMPS = [
    (2, 1, [
        ".dmmd.",
        "dmlmmd",
        "dmmmd.",
        ".dmd..",
    ]),
    (9, 2, [
        ".dmmd.",
        "dmlmmd",
        "dmmmd.",
        ".dmd..",
    ]),
    (1, 8, [
        ".dmmd..",
        "dmmlmd.",
        "dmmmmd.",
        ".dmmd..",
    ]),
    (8, 9, [
        ".dmmd.",
        "dmlmmd",
        "dmmmd.",
        ".dmd..",
    ]),
    (3, 3, [".l.", "lhw", ".o."]),
    (10, 3, [".l.", "lhw", ".o."]),
    (6, 6, [".lh.", "lhwo", "owwo", ".oo."]),
    (12, 7, [".l.", "lhw", ".o."]),
    (2, 9, [".l.", "lhw", ".o."]),
    (8, 11, [".lh.", "lhwo", "owwo", ".oo."]),
    (13, 12, [".l.", "lhw", ".o."]),
    (4, 12, [".l.", "lhw", ".o."]),
    (0, 4, ["o"]),
    (15, 5, ["h"]),
    (6, 14, ["h"]),
]

# --- Gold family -----------------------------------------------------------

PLACER_BG_MAP = {"a": "#9A8C74", "b": "#A89A80", "c": "#8A7D67", "d": "#7E725E", "e": "#B0A288"}
PLACER_BG = [
    "abaaacabaabaaaca",
    "baaabaaacabaaaba",
    "aacabaaabaaaacab",
    "abaabcaabaaabaaa",
    "caaabaaacabaabaa",
    "aabaaabaaaacaaab",
    "baaacabaabaaabaa",
    "aabaaabaaabaaaca",
    "acabaabaaacaabaa",
    "baaacaaabaaabaaa",
    "aabaaabcaabaaaba",
    "caabaaabaaacaaab",
    "abaaacaaabaaabca",
    "baaabaaaacabaaba",
    "aacabaaabaaaabaa",
    "abaabaaacaabaaac",
]
PLACER = {
    "o": "#B8902E",
    "y": "#E8C24A",
    "Y": "#FFE27A",
    "w": "#FFF6C0",
}
PLACER_STAMPS = [
    (3, 3, ["Yy", "yo"]),
    (10, 2, ["yY", "yo"]),
    (6, 7, ["Yy", "yo"]),
    (13, 9, ["yY", "yo"]),
    (2, 11, ["Yy", "yo"]),
    (9, 12, ["yY", "yo"]),
    (12, 13, ["Yy", "yo"]),
    (7, 4, ["y"]),
    (4, 9, ["y"]),
    (11, 7, ["w"]),
    (3, 12, ["w"]),
]

ELECTRUM = {
    "D": "#4E5764",
    "d": "#7C8694",
    "m": "#A6ADB8",
    "l": "#C9CBD1",
    "h": "#EEF1F6",
    "g": "#C9B26A",
    "G": "#E9D48A",
    "H": "#FFF4C8",
}
ELECTRUM_STAMPS = [
    (0, 0, [
        "................",
        "..DDDDD.........",
        ".DmllmmD........",
        "DlmhllmmD.......",
        "DmllmmhmmD......",
        ".DmmlmmmhmD.....",
        "..DdgGGmmlmmD...",
        "...DgGGmmllmmD..",
        "....DdgGmmlhmmD.",
        ".....DDmmlllhmD.",
        "......DmmgGGgmD.",
        "......DgGGGggD..",
        ".......DDDDD....",
        "................",
        "................",
        "................",
    ]),
    (11, 3, [
        ".DDD.",
        "DmlhD",
        "DmgGD",
        ".DDD.",
    ]),
    (1, 10, [
        ".DDDD.",
        "DmlhD.",
        "DmggD.",
        ".DDD..",
    ]),
    (4, 2, ["h"]),
    (9, 6, ["h"]),
    (12, 9, ["h"]),
    (3, 12, ["H"]),
    (13, 5, ["H"]),
]

CALAVERITE_BG_MAP = {"a": "#6E757E", "b": "#7C848D", "c": "#5F666F", "d": "#565C66", "e": "#8A929B"}
CALAVERITE_BG = [
    "aabaaacaaabaaaca",
    "abbaacaaaaabaaaa",
    "aaaacaaabaaaaacb",
    "caaaaaaaacbaaaaa",
    "aacbaacaaaacaaaa",
    "aaaaaaaabaaaabaa",
    "baacaaacaaaacaaa",
    "aaaaacaaaaaabaaa",
    "acaaabaaacaaaaca",
    "aaacaaabaaabaaaa",
    "abaaaacaaaacaaab",
    "caaabaaaacaaabaa",
    "aaacaaabaaaaaaca",
    "aabaaaaacaaabaaa",
    "acaaacaaaaaacbaa",
    "baaaaacaaacaaaaa",
]
CALAVERITE = {
    "o": "#3E444C",
    "s": "#B8C2CE",
    "S": "#DCE4EE",
    "w": "#7A5C1C",
    "y": "#E2B63C",
    "Y": "#FFE27A",
    "h": "#FFF6C0",
}
CALAVERITE_STAMPS = [
    # small gold knots where the telluride wires swell
    (4, 1, ["Yy", "yY"]),
    (8, 5, [".Yy.", "YhYy", ".yY."]),
    (12, 9, ["Yy", "yY"]),
    (7, 11, ["Yy", "yY"]),
    (2, 6, ["Yy", "yY"]),
    (9, 13, ["YhY", "yYy"]),
    # quartz / silver glints in the grey matrix
    (5, 1, ["s"]),
    (13, 8, ["S"]),
    (1, 10, ["s"]),
    (6, 14, ["s"]),
    (15, 5, ["s"]),
]
# gold telluride wires: [(waypoints, shadow_offset)]
CALAVERITE_WIRES = [
    [(2, 1), (5, 1), (5, 3), (8, 3), (8, 6), (11, 6), (11, 9), (14, 9), (14, 12)],
    [(0, 6), (3, 6), (3, 8), (6, 8), (6, 11), (9, 11), (9, 14)],
    [(11, 2), (14, 2), (14, 4), (12, 4), (12, 5)],
    [(1, 14), (1, 12), (3, 12), (3, 13), (5, 13)],
]

NATIVE_BG_MAP = {"a": "#575450", "b": "#63605B", "c": "#4C4945", "d": "#423F3C", "e": "#726E67"}
NATIVE_BG = [
    "aabaaacaaabaaaca",
    "abbaacaaaaabaaaa",
    "aaaacaaabaaaaacb",
    "caaaaaaaacbaaaaa",
    "aacbaacaaaacaaaa",
    "aaaaaaaabaaaabaa",
    "baacaaacaaaacaaa",
    "aaaaacaaaaaabaaa",
    "acaaabaaacaaaaca",
    "aaacaaabaaabaaaa",
    "abaaaacaaaacaaab",
    "caaabaaaacaaabaa",
    "aaacaaabaaaaaaca",
    "aabaaaaacaaabaaa",
    "acaaacaaaaaacbaa",
    "baaaaacaaacaaaaa",
]
NATIVE = {
    "D": "#5A4310",
    "d": "#B0841E",
    "m": "#F5CE45",
    "l": "#FFE27A",
    "h": "#FFF0A8",
    "w": "#FFFBE0",
}
NATIVE_STAMPS = [
    (1, 2, [
        ".DmmlmhD..",
        "DmlllhmmD.",
        "DmllhmmmmD",
        "DmllmmmmdD",
        "DmmmmmmddD",
        ".DmmmmdddD",
        "..DmmdddD.",
        "...DDDDD..",
    ]),
    (8, 9, [
        ".DmmlD..",
        "DmllhmD.",
        "DmllmmdD",
        "Dmmmmddd",
        ".DmmddD.",
        "..DDDD..",
    ]),
    (12, 3, [
        ".DmD",
        "Dmlm",
        "Dmmd",
        ".DD.",
    ]),
    (5, 8, [
        ".DmmD",
        "DmlmD",
        ".DdD.",
    ]),
    (4, 3, ["w"]),
    (5, 4, ["w"]),
    (11, 10, ["w"]),
    (10, 11, ["h"]),
    (14, 4, ["h"]),
]

# --- Coal family -----------------------------------------------------------

LIGNITE = {
    "k": "#1B1613",
    "d": "#2A221D",
    "m": "#3A3029",
    "l": "#493D33",
    "b": "#58483A",
}
LIGNITE_STAMPS = [
    (1, 2, [
        ".ddmmmmmmd.",
        "dmbbbbbmmmd",
        "dmmkmmkmmmd",
        "dmmbbbbmmd.",
        "dmmkmmmkmmd",
        ".dmmbbmmmd.",
        "..ddmmmmd..",
    ]),
    (2, 11, [
        ".dmmd.",
        "dmbmmd",
        "dmmkmd",
        ".dddd.",
    ]),
    (8, 9, [
        ".dmmmmd.",
        "dmbbmmmd",
        "dmmkmmmd",
        "dmmbbmmd",
        ".dmmmmd.",
        "..dddd..",
    ]),
    (5, 3, ["b"]),
    (10, 5, ["b"]),
    (10, 11, ["b"]),
]

BITUMINOUS = {
    "k": "#0F0F11",
    "d": "#1E1E20",
    "m": "#2A2C30",
    "l": "#404248",
    "h": "#6B7078",
    "e": "#8A9098",
}
BITUMINOUS_STAMPS = [
    (1, 1, [
        "..ddmmmmd..",
        ".dmmllllmd.",
        "dmmlllhllmd",
        "dmlllhllmmd",
        "dmllllmmmdd",
        "dmmmllmmdd.",
        ".dmmmmmdd..",
        "..dddddd...",
    ]),
    (7, 9, [
        ".ddmmmd.",
        "dmmlllmd",
        "dmmlllmm",
        "dmmmlmmd",
        ".dmmmdd.",
        "..dddd..",
    ]),
    (4, 3, ["e"]),
    (5, 4, ["h"]),
    (10, 4, ["h"]),
    (9, 10, ["e"]),
    (8, 11, ["h"]),
    (11, 11, ["h"]),
]

ANTHRACITE = {
    "k": "#0A0A0C",
    "d": "#141416",
    "m": "#1E2024",
    "l": "#2A2C32",
    "s": "#5A5F6A",
    "S": "#8A92A4",
    "w": "#DCE4F2",
}
ANTHRACITE_STAMPS = [
    (0, 1, [
        "..ddmmmmdd.",
        ".dmmllsllmd",
        "dmmllmmmlmd",
        "dmmsmmmlsmd",
        "dmmmlmmlmmd",
        "dmmmlmmmmsd",
        ".dmmmsmmd..",
        "..ddmmdd...",
    ]),
    (8, 7, [
        ".ddmmmd.",
        "dmmllsmd",
        "dmsmlmmd",
        "dmmmlmmd",
        "dmmmlsmmd",
        ".dmmmsd.",
        "..ddmd..",
        "...dd...",
    ]),
    (1, 10, [
        ".ddmd.",
        "dmmllm",
        "dmmsmm",
        ".dmmm.",
        "..dd..",
    ]),
    (11, 12, [
        ".dmmd.",
        "dmlsmd",
        "dmmsmd",
        ".dddd.",
    ]),
    # glassy sparkle glints (crosses are painted after stamps in build_ore)
    (10, 3, ["s"]),
    (7, 2, ["s"]),
    (14, 7, ["s"]),
    (9, 12, ["s"]),
    (6, 11, ["S"]),
    (12, 5, ["S"]),
]
ANTHRACITE_SPARKLE = [
    # (cx, cy): horizontal/vertical arms 'S', centre 'w'
    (5, 3), (12, 10), (3, 12), (9, 14),
]

COKING = {
    "k": "#0D0D0F",
    "d": "#18181B",
    "m": "#232327",
    "l": "#303136",
    "g": "#6E7178",
    "G": "#8A8D92",
    "W": "#B0B3B8",
    "s": "#D4D7DC",
    "h": "#9AA0A8",
}
COKING_STAMPS = [
    (0, 0, [
        "................",
        "..dddddddddd....",
        ".dmmmmmmmmmmmdd.",
        ".dmmllmmmmllmmmd",
        ".dmmmGGGGGGmmmmd",
        ".dmmGGWWWWGGgmmd",
        ".dmmgGGGGGGgmmd.",
        "..dmmmmmmmmmmmd.",
        ".dmmmmllmmmmmmd.",
        "..dmmgGGGGgmmmd.",
        ".dmmGGWWWWGGmmd.",
        ".dmmgGGGGGGgmmd.",
        ".dmmmmmmmmmmmmd.",
        ".dmllmmmmmllmmd.",
        "..ddddddddddd...",
        "................",
    ]),
]

PYRITE_BG_MAP = {"k": "#111013", "d": "#1B1A1E", "m": "#252329", "D": "#161519"}
PYRITE_BG = [
    "mddkddmddkddmddk",
    "ddkdmddkddmddkdm",
    "dkdmddkddmddkddm",
    "kdmddkddmddkddmd",
    "dmddkddmddkddmdd",
    "mddkddmddkddmddk",
    "ddkdmddkddmddkdm",
    "dkdmddkddmddkddm",
    "kdmddkddmddkddmd",
    "dmddkddmddkddmdd",
    "mddkddmddkddmddk",
    "ddkdmddkddmddkdm",
    "dkdmddkddmddkddm",
    "kdmddkddmddkddmd",
    "dmddkddmddkddmdd",
    "mddkddmddkddmddk",
]
PYRITE = {
    "o": "#3A2E0E",
    "g": "#8A6A1E",
    "y": "#B08C2C",
    "Y": "#D9B63E",
    "L": "#F0D45A",
    "H": "#FFF2A8",
    "w": "#FFFCE0",
}
PYRITE_STAMPS = [
    (1, 1, [
        ".LHHY.",
        "LHHYYg",
        "HYYYyg",
        "YYyggo",
        ".yggo.",
    ]),
    (9, 1, [
        ".LHY.",
        "LHYyg",
        "YYygo",
        ".ygo.",
    ]),
    (12, 5, [
        "LHY",
        "Yyg",
        ".go",
    ]),
    (6, 5, [
        "LHY",
        "Yyg",
        ".go",
    ]),
    (2, 8, [
        ".LHY.",
        "LHYyg",
        "YYygo",
        ".ygo.",
    ]),
    (8, 8, [
        ".LHHY.",
        "LHHYYg",
        "HYYYyg",
        "YYyggo",
        ".yggo.",
    ]),
    (12, 11, [
        "LHY",
        "Yyg",
        ".go",
    ]),
    (3, 12, [
        "LHY",
        "Yyg",
        ".go",
    ]),
    (6, 13, ["HY", "yg"]),
    (0, 8, ["HY", "yg"]),
    (14, 4, ["HY", "yg"]),
    (3, 1, ["w"]),
    (11, 9, ["w"]),
    (2, 9, ["H"]),
]

ORE_DEFS = [
    # (name, label_cn, base_kind, stamps, cmap, bg)
    ("iron_ore_poor", "贫铁矿 iron_ore_poor", "stone", IRON_POOR_STAMPS, IRON_POOR, None),
    ("iron_ore_limonite", "褐铁矿 iron_ore_limonite", "stone", IRON_LIMONITE_STAMPS, IRON_LIMONITE, None),
    ("iron_ore_hematite", "赤铁矿 iron_ore_hematite", "stone", IRON_HEMATITE_STAMPS, IRON_HEMATITE, None),
    ("iron_ore_magnetite", "磁铁矿 iron_ore_magnetite", "bg", MAGNETITE_STAMPS, MAGNETITE, (MAGNETITE_BG, MAGNETITE_BG_MAP)),
    ("copper_ore_malachite", "孔雀石矿 copper_ore_malachite", "stone", MALACHITE_STAMPS, MALACHITE, None),
    ("copper_ore_chalcopyrite", "黄铜矿 copper_ore_chalcopyrite", "stone", CHALCOPYRITE_STAMPS, CHALCOPYRITE, None),
    ("copper_ore_chalcocite", "辉铜矿 copper_ore_chalcocite", "bg", CHALCOCITE_STAMPS, CHALCOCITE, (CHALCOCITE_BG, CHALCOCITE_BG_MAP)),
    ("copper_ore_cuprite", "赤铜矿 copper_ore_cuprite", "stone", CUPRITE_STAMPS, CUPRITE, None),
    ("gold_ore_placer", "砂金矿 gold_ore_placer", "bg", PLACER_STAMPS, PLACER, (PLACER_BG, PLACER_BG_MAP)),
    ("gold_ore_electrum", "银金矿 gold_ore_electrum", "stone", ELECTRUM_STAMPS, ELECTRUM, None),
    ("gold_ore_calaverite", "碲金矿 gold_ore_calaverite", "bg", CALAVERITE_STAMPS, CALAVERITE, (CALAVERITE_BG, CALAVERITE_BG_MAP)),
    ("gold_ore_native", "自然金矿 gold_ore_native", "bg", NATIVE_STAMPS, NATIVE, (NATIVE_BG, NATIVE_BG_MAP)),
    ("coal_ore_lignite", "褐煤 coal_ore_lignite", "stone", LIGNITE_STAMPS, LIGNITE, None),
    ("coal_ore_bituminous", "烟煤 coal_ore_bituminous", "stone", BITUMINOUS_STAMPS, BITUMINOUS, None),
    ("coal_ore_anthracite", "无烟煤 coal_ore_anthracite", "stone", ANTHRACITE_STAMPS, ANTHRACITE, None),
    ("coal_ore_coking", "焦煤 coal_ore_coking", "stone", COKING_STAMPS, COKING, None),
    ("pyrite_ore", "黄铁矿 pyrite_ore", "bg", PYRITE_STAMPS, PYRITE, (PYRITE_BG, PYRITE_BG_MAP)),
]


def polyline_cells(waypoints):
    cells = []
    for (x0, y0), (x1, y1) in zip(waypoints, waypoints[1:]):
        dx = 0 if x1 == x0 else (1 if x1 > x0 else -1)
        dy = 0 if y1 == y0 else (1 if y1 > y0 else -1)
        x, y = x0, y0
        cells.append((x, y))
        while (x, y) != (x1, y1):
            if x != x1:
                x += dx
            elif y != y1:
                y += dy
            cells.append((x, y))
    return cells


def build_ore(name, stamps, cmap, bg):
    """Build one ore texture; returns RGBA image."""
    if bg is not None:
        img = sprite(bg[0], bg[1])
    else:
        img = stone_bed()
    if name == "gold_ore_calaverite":
        for waypoints in CALAVERITE_WIRES:
            cells = polyline_cells(waypoints)
            for (x, y) in cells:
                put(img, x + 1, y + 1, CALAVERITE["w"])
            for i, (x, y) in enumerate(cells):
                put(img, x, y, CALAVERITE["Y"] if i % 4 == 0 else CALAVERITE["y"])
    for x, y, rows in stamps:
        stamp(img, rows, cmap, x, y)
    # special-case anthracite: cross sparkles centred on glassy points (after stamps)
    if name == "coal_ore_anthracite":
        for cx, cy in ANTHRACITE_SPARKLE:
            put(img, cx, cy, ANTHRACITE["w"])
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                put(img, cx + dx, cy + dy, ANTHRACITE["S"])
        for cx, cy in ((8, 2), (11, 4), (2, 12)):
            put(img, cx, cy, ANTHRACITE["s"])
    return img


def build_ores():
    out = {}
    for name, label, base_kind, stamps, cmap, bg in ORE_DEFS:
        out[name] = build_ore(name, stamps, cmap, bg)
    return out


# ===========================================================================
# SECTION B - 6 molten fluid textures + 3 buckets
# ===========================================================================

FLUIDS = {
    "molten_iron": {
        "base": "#FFB070", "light": "#FFCC96", "bright": "#FFE2C4",
        "hot": "#FFF4E0", "dark": "#D97B3C", "deep": "#B85E2C",
    },
    "molten_copper": {
        "base": "#FF8A3C", "light": "#FFA45C", "bright": "#FFC08A",
        "hot": "#FFE0BC", "dark": "#B4531E", "deep": "#8E3E14",
    },
    "molten_gold": {
        "base": "#FFD84A", "light": "#FFE470", "bright": "#FFF2A8",
        "hot": "#FFFBDA", "dark": "#C98F1E", "deep": "#A06E12",
    },
}


def fluid_tone(t, cols):
    if t > 0.86:
        return cols["hot"]
    if t > 0.68:
        return cols["bright"]
    if t > 0.50:
        return cols["light"]
    if t > 0.34:
        return cols["base"]
    if t > 0.20:
        return cols["dark"]
    return cols["deep"]


def make_fluid_still(cols):
    """Molten pool seen from above: a bright spiral swirl with cooled dark crust in the corners."""
    img = new_canvas(16, 16)
    for y in range(16):
        for x in range(16):
            dx = x - 7.5
            dy = y - 7.5
            r = math.hypot(dx, dy)
            ang = math.atan2(dy, dx)
            swirl = 0.5 + 0.5 * math.sin(ang * 2.0 - r * 1.15 + 0.55)
            swirl2 = 0.5 + 0.5 * math.sin(ang * 3.0 + r * 2.1 + 1.3)
            e = max(0.0, 1.0 - r / 10.4)
            b = 0.52 * swirl + 0.10 * swirl2 + 0.42 * e - 0.06
            if r > 7.6:
                crust = noise01(x, y, 11)
                if crust > 0.52:
                    b -= 0.28
                elif crust < 0.16:
                    b += 0.08
            put(img, x, y, fluid_tone(b, cols))
    # bright eye of the vortex
    for x, y, k in ((7, 7, "hot"), (8, 7, "bright"), (7, 8, "bright"), (8, 8, "hot")):
        put(img, x, y, cols[k])
    return img


def make_fluid_flow(cols):
    """Directional molten stream: horizontally flowing ribbons that tile left-right."""
    img = new_canvas(16, 16)
    tau = 2.0 * math.pi
    for y in range(16):
        for x in range(16):
            u = x / 16.0
            v = y / 16.0
            b = (
                0.50
                + 0.30 * math.sin(tau * (v * 2.0) + 1.0 * math.sin(tau * u + 0.4))
                + 0.17 * math.sin(tau * (v * 4.0) + 1.4 * math.sin(tau * u * 2.0 + 1.1) + 0.3)
                + 0.09 * math.sin(tau * (v * 1.0) + tau * u * 2.0 + 1.7)
            )
            put(img, x, y, fluid_tone(b, cols))
    return img


def build_fluids():
    out = {}
    for name, cols in FLUIDS.items():
        out[name + "_still"] = make_fluid_still(cols)
        out[name + "_flow"] = make_fluid_flow(cols)
    return out


BUCKET_PALS = {
    "molten_iron_bucket": {
        "l": "#FFD0A8", "m": "#FFB070", "s": "#D97B3C", "h": "#FFF0DC", "R": "#FFD9BC",
        "o": "#241F1B", "D": "#55585C", "M": "#7E8287", "L": "#A7ABAF", "H": "#D6D9DC", "W": "#F5F7F9",
    },
    "molten_copper_bucket": {
        "l": "#FFA45C", "m": "#FF8A3C", "s": "#B4531E", "h": "#FFD8B0", "R": "#FFB888",
        "o": "#241F1B", "D": "#55585C", "M": "#7E8287", "L": "#A7ABAF", "H": "#D6D9DC", "W": "#F5F7F9",
    },
    "molten_gold_bucket": {
        "l": "#FFE470", "m": "#FFD84A", "s": "#C98F1E", "h": "#FFFBDA", "R": "#FFE9A0",
        "o": "#241F1B", "D": "#55585C", "M": "#7E8287", "L": "#A7ABAF", "H": "#D6D9DC", "W": "#F5F7F9",
    },
}
BUCKET_ROWS = [
    "................",
    "....oooooooo....",
    "...oWWHHHHHHo...",
    "..oLhllmllmhMo..",
    "..oMhhmllmmhMo..",
    "..oMhllmmllmMo..",
    "..oRhhhhhhhhRo..",
    "..oRLLLLLLLLMo..",
    "..oHLLLLLLLMDo..",
    "..oMLLLLLLLMDo..",
    "..oMMLLLLMMMDo..",
    "...oMLLLMMMDo...",
    "...oMMLLMMMDo...",
    "....oMMMMMDo....",
    ".....oooooo.....",
    "................",
]


def build_buckets():
    out = {}
    for name, cmap in BUCKET_PALS.items():
        out[name] = sprite(BUCKET_ROWS, cmap)
    return out


# ===========================================================================
# SECTION C - Arc furnace (14 textures)
# ===========================================================================

COMMON_IRON = {
    "o": "#14161A", "i": "#22262A", "d": "#262A2E", "D": "#353A40",
    "M": "#565C64", "L": "#6E747C", "H": "#8A9098", "h": "#B9BEC5", "J": "#7A8088", "I": "#44494F",
}
COMMON_COPPER = {"c": "#5A3418", "C": "#8A4E24", "K": "#C87F3F", "k": "#E7B45A", "w": "#FFE0A8"}
COMMON_REFRACTORY = {"r": "#221915", "R": "#4A3A33", "S": "#5C473B", "T": "#6E5444", "d": "#352823"}
COMMON_REFRACTORY_DARK = {"r": "#1A1310", "R": "#362A24", "S": "#45342C", "T": "#523E33", "d": "#271E1A"}


def merge(*dicts):
    out = {}
    for d in dicts:
        out.update(d)
    return out


def checked(rows, w=16, h=16):
    assert len(rows) == h, "grid has %d rows (expected %d)" % (len(rows), h)
    for r in rows:
        assert len(r) == w, "grid row %r has %d chars (expected %d)" % (r, len(r), w)
    return rows


# ---- brick wall -----------------------------------------------------------
BRICK_A = ["TSSRRRd", "SSRRRRR", "dRRRRRd"]
BRICK_B = ["TSSRRRd", "SSRRRRR", "dRRRRRd"]
_MORTAR = "r" * 16


def _brick_rows():
    return [
        _MORTAR,
        "r" + BRICK_A[0] + "r" + BRICK_A[0],
        "r" + BRICK_A[1] + "r" + BRICK_A[1],
        "r" + BRICK_A[2] + "r" + BRICK_A[2],
        _MORTAR,
        BRICK_B[0] + "r" + BRICK_B[0] + "r",
        BRICK_B[1] + "r" + BRICK_B[1] + "r",
        BRICK_B[2] + "r" + BRICK_B[2] + "r",
    ]


BRICK_BAND_1 = "oJJJhJJJJJJhJJJo"
BRICK_BAND_2 = "iIIIIIIIIIIIIIIi"


def make_arc_base_side():
    rows = _brick_rows()
    grid = rows[0:7] + [BRICK_BAND_1, BRICK_BAND_2] + [
        _MORTAR,
        rows[1], rows[2], rows[3],
        _MORTAR,
        rows[5], rows[6],
    ]
    cmap = merge(COMMON_REFRACTORY, COMMON_IRON)
    return sprite(checked(grid), cmap)


def make_arc_base_bottom():
    rows = _brick_rows()
    grid = [_MORTAR, rows[1], rows[2], rows[3], _MORTAR, rows[5], rows[6], rows[7],
            _MORTAR, rows[1], rows[2], rows[3], _MORTAR, rows[5], rows[6], rows[7]]
    img = sprite(checked(grid), COMMON_REFRACTORY_DARK)
    for rx, ry in ((2, 2), (13, 2), (2, 13), (13, 13)):
        put(img, rx, ry, "#8A9098")
    return img


ARC_BASE_TOP_ROWS = [
    "iiiiiiiiiiiiiiii",
    "iSSRRRRRRRRRRddi",
    "iSRRRrRRRRrRRRdi",
    "iRRRrRRSSRRrRRdi",
    "iRRRRRSSSSRRRRdi",
    "iRrRRSSccSSRRddi",
    "iRRRRSccccSRRddi",
    "iRRRRSccCgCSRRdi",
    "iRRRRSccgCcSRRdi",
    "iRRRRSccccSRRddi",
    "iRrRRSSccSSRRddi",
    "iRRRRRSSSSRRRRdi",
    "iRRRrRRSSRRrRRdi",
    "iSRRRrRRRRrRRRdi",
    "iSRRRRRRRRRRRddi",
    "iiiiiiiiiiiiiiii",
]
ARC_BASE_TOP_CMAP = {
    "i": "#1A1C1F", "R": "#33261F", "S": "#4A3A33", "d": "#241B17", "r": "#17110F",
    "c": "#5A3A22", "C": "#8A4E24", "g": "#D0692E",
}


def make_arc_base_top():
    return sprite(checked(ARC_BASE_TOP_ROWS), ARC_BASE_TOP_CMAP)


def make_arc_wall():
    """Translucent glass window in an opaque iron/copper frame."""
    img = new_canvas(16, 16, (0, 0, 0, 0))
    glass = rgba("#CFE8FF", 52)
    glass_band = rgba("#CFE8FF", 104)
    glass_hi = rgba("#EAF6FF", 178)
    glass_deep = rgba("#9CC4EE", 96)
    for y in range(2, 14):
        for x in range(2, 14):
            s = x + y
            col = glass
            if 10 <= s <= 18:
                col = glass_band
            if s in (11, 12):
                col = glass_hi
            if s == 19 and 4 <= x <= 11:
                col = rgba("#DCEFFF", 130)
            if s == 20 and 3 <= x <= 8:
                col = glass_deep
            put(img, x, y, col)
    # short bright glints near the upper-left corner
    for x, y in ((4, 4), (4, 5), (5, 4), (6, 3)):
        put(img, x, y, rgba("#FFFFFF", 150))
    for x, y in ((12, 9), (11, 10), (10, 11)):
        put(img, x, y, rgba("#EAF6FF", 110))
    # opaque frame: outer dark ring + inner bevel
    iron_o, iron_d, iron_l, iron_h = rgba("#1A1D21"), rgba("#2E3237"), rgba("#6E747C"), rgba("#9AA0A8")
    cop_c, cop_k, cop_w = rgba("#8A4E24"), rgba("#C87F3F"), rgba("#E7B45A")
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                put(img, x, y, iron_o)
            elif x in (1, 14) or y in (1, 14):
                if x in (1, 14) and y in (1, 14):
                    put(img, x, y, cop_k if (x == 1 and y == 1) else cop_c)
                elif y == 1 or x == 1:
                    put(img, x, y, iron_h if (x < 8 and y == 1) or (y < 8 and x == 1) else iron_l)
                else:
                    put(img, x, y, iron_d if (x > 7 or y > 7) else iron_l)
    # copper corner brackets on the outer ring
    for x, y in ((0, 0), (1, 0), (0, 1), (15, 15), (14, 15), (15, 14)):
        put(img, x, y, cop_k if (x, y) in ((1, 0), (0, 1), (14, 15), (15, 14)) else cop_c)
    put(img, 2, 1, cop_w)
    put(img, 1, 2, cop_w)
    put(img, 13, 14, cop_w)
    put(img, 14, 13, cop_w)
    return img


ARC_FRONT_CMAP = {
    "o": "#0F1114", "M": "#5A6068", "L": "#6E747C", "H": "#8A9098", "h": "#C0C6CE",
    "K": "#C87F3F", "k": "#E7B45A", "C": "#8A4E24", "c": "#5A3418",
    "p": "#B8AE9C", "P": "#E4DCCB",
    "x": "#140F0E", "y": "#1E1512",
    "G": "#2E3036", "X": "#4A4D54",
    "b": "#8FB8E8", "B": "#CFE8FF", "W": "#EAF6FF", "w": "#FFFFFF",
    "1": "#7A2E12", "2": "#C85A20", "3": "#FF8A3C", "4": "#FFC06A", "5": "#FFE8C0", "6": "#FFF8E8",
}
ARC_FRONT_ROWS = [
    "oooooooooooooooo",
    "oMHHLLLLLLLLHMMo",
    "oMLkkKKKKKKkkMLo",
    "oMLCCccccccCCMLo",
    "oLpPKKKKKKKKPpMo",
    "oLxxGXxGXxGXxxMo",
    "oLxxGXxGXxGXxxMo",
    "oLxbBWbBWbBWbxMo",
    "oLxbWwBbWwBbWxMo",
    "oLxbWwBWwBWwbxMo",
    "oLxxbBwBwBwbxxMo",
    "oLx1234323421xMo",
    "oL123454345431Mo",
    "oL122333332221Mo",
    "oMkkKKKKKKKKkkMo",
    "oooooooooooooooo",
]


def make_arc_front():
    img = sprite(checked(ARC_FRONT_ROWS), ARC_FRONT_CMAP)
    # sparkle glints on the framing
    for x, y, ch in ((3, 1, "h"), (11, 1, "h"), (3, 4, "w"), (11, 4, "w")):
        put(img, x, y, ARC_FRONT_CMAP[ch])
    return img


ARC_SIDE_CMAP = merge(COMMON_IRON, COMMON_COPPER)


def make_arc_side():
    img = sprite(checked(PLATE_ROWS), ARC_SIDE_CMAP)
    # three winding coils mounted on the casing
    coil = [".kkKKKKKKkk.", "kKKKKKKKKKKk", "cCCCCCCCCCCc"]
    for y0 in (2, 6, 10):
        for dy, row in enumerate(coil):
            for dx, ch in enumerate(row):
                if ch != ".":
                    put(img, 2 + dx, y0 + dy, ARC_SIDE_CMAP[ch])
        put(img, 4, y0, "#FFE0A8")
    # rivets on the exposed plate bands
    for rx, ry in ((4, 5), (11, 5), (4, 9), (11, 9), (4, 13), (11, 13)):
        put(img, rx, ry, ARC_SIDE_CMAP["h"])
    return img


ARC_TOP_CMAP = {
    "o": "#14161A", "d": "#22262A", "D": "#353A40", "M": "#565C64", "L": "#7A8088", "H": "#A0A6AE",
    "P": "#E4DCCB", "p": "#C4BAA6", "q": "#948874",
    "C": "#8A4E24", "K": "#C87F3F", "k": "#E7B45A",
    "G": "#2E3036", "X": "#4A4D54", "g": "#1C1C1E",
}


def make_arc_top():
    img = new_canvas(16, 16)
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            d = math.hypot(dx, dy)
            lit = dx + dy
            if d > 8.6:
                ch = "o"
            elif d > 7.4:
                ch = "L" if lit < -3 else ("D" if lit > 6 else "M")
                if lit < -5.5:
                    ch = "H"
            elif d > 5.6:
                ch = "k" if lit < -3 else ("C" if lit > 4 else "K")
            elif d > 3.6:
                ch = "P" if lit < -1 else ("q" if lit > 4 else "p")
                if abs(dx) < 0.6 or abs(dy) < 0.6:
                    ch = "q" if lit > 0 else "p"
            elif d > 1.1:
                ch = "X" if lit < -1.5 else ("g" if lit > 2.5 else "G")
            else:
                ch = "g"
            put(img, x, y, ARC_TOP_CMAP[ch])
    return img


ARC_INPUT_FRONT_ROWS = [
    "oooooooooooooooo",
    "oMHHLLLLLLLLHMMo",
    "oMLLLLLLLLLLLLMo",
    "oMLkkKKKKKKkkLMo",
    "oLxxMDxxxxMDxxMo",
    "oLxxMDxxxxMDxxMo",
    "oLxxMDxxxxMDxxMo",
    "oLxxMDxxxxMHxxMo",
    "oLxxMDxxxxMDxxMo",
    "oLxxMDxxxxMDxxMo",
    "oLxxMHxxxxMDxxMo",
    "oLxxMDxxxxMDxxMo",
    "oLxxMDxxxxMDxxMo",
    "oLxyMDyyxxMDyxMo",
    "oMkkKKKKKKKKkkMo",
    "oooooooooooooooo",
]


def make_arc_input_front():
    return sprite(checked(ARC_INPUT_FRONT_ROWS), merge(ARC_FRONT_CMAP, COMMON_IRON, COMMON_COPPER))


PANEL_ROWS = [
    "oooooooooooooooo",
    "oMHHLLLLLLLLLLMo",
    "oMLMMMMMMMMMMLMo",
    "oMLddddddddddDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLdDDDDDDDDMDMo",
    "oMLMMMMMMMMMMDMo",
    "oMLMMMMMMMMMMDMo",
    "oooooooooooooooo",
]
PLATE_ROWS = [
    "oooooooooooooooo",
    "oMHHLLLLLLLLLLMo",
    "oMLMMMMMMMMMMLMo",
] + ["oMLDDDDDDDDDDDMo"] * 11 + [
    "oMLLLLLLLLLLLLLo",
    "oooooooooooooooo",
]
# note: row above must be 16 wide; fixed below
PLATE_ROWS[14] = "oMLLLLLLLLLLLLMo"


def make_arc_input_side():
    img = sprite(checked(PANEL_ROWS), ARC_SIDE_CMAP)
    for rx, ry in ((2, 2), (13, 2), (2, 13), (13, 13)):
        put(img, rx, ry, ARC_SIDE_CMAP["h"])
    return img


ARC_GLOW_CMAP = {
    "1": "#7A2E12", "2": "#C85A20", "3": "#FF8A3C", "4": "#FFC06A", "5": "#FFE8C0", "6": "#FFF8E8",
}


def make_arc_output_front():
    cmap = merge(ARC_SIDE_CMAP, ARC_GLOW_CMAP)
    img = sprite(checked(PANEL_ROWS), cmap)
    # copper valve handwheel above the spout
    cx, cy = 7.5, 4.6
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - cx, y - cy)
            lit = (x - cx) + (y - cy)
            if 2.1 <= d <= 3.5:
                put(img, x, y, cmap["k"] if lit < -1 else (cmap["K"] if lit < 2.2 else cmap["C"]))
    for x in range(4, 12):
        if x not in (7, 8):
            put(img, x, 5, cmap["C"])
    for y in range(2, 8):
        put(img, 7, y, cmap["C"])
    for x, y, ch in ((7, 4, "k"), (8, 4, "K"), (7, 5, "K"), (8, 5, "C")):
        put(img, x, y, cmap[ch])
    # glowing copper spout
    spout = [
        "kKKKKKKC",
        "C122221K",
        "C134431K",
        "C245542C",
        "C355553C",
        "kKKKKKKC",
    ]
    stamp(img, spout, cmap, 4, 8)
    return img


def make_arc_output_side():
    cmap = merge(ARC_SIDE_CMAP, ARC_GLOW_CMAP)
    img = sprite(checked(PANEL_ROWS), cmap)
    # horizontal copper pipe with two flange rings and a glowing mouth on the right
    for x in range(2, 12):
        if x in (4, 5, 9, 10):
            continue
        put(img, x, 7, cmap["k"] if x < 11 else cmap["K"])
        put(img, x, 8, cmap["K"])
        put(img, x, 9, cmap["C"])
    for fx in (4, 5, 9, 10):
        v = 6 if fx in (4, 9) else 10
        for y in range(v, v + 5):
            put(img, fx, y, cmap["K"] if y < v + 3 else cmap["C"])
    put(img, 4, 6, cmap["k"])
    put(img, 9, 6, cmap["k"])
    for y in range(6, 11):
        put(img, 12, y, cmap["c"])
    put(img, 13, 7, cmap["C"])
    put(img, 13, 8, cmap["2"])
    put(img, 13, 9, cmap["C"])
    # warm drips below flanges
    for x, y in ((5, 11), (10, 11)):
        put(img, x, y, cmap["1"])
    return img


ARC_POWER_CMAP = merge(ARC_SIDE_CMAP, {"r": "#6E1A1A", "R": "#B02525", "G": "#E53935", "g": "#FF6B5A", "P": "#E4DCCB", "p": "#C4BAA6", "q": "#948874"})


def make_arc_power_front():
    cmap = ARC_POWER_CMAP
    img = sprite(checked(PLATE_ROWS), cmap)
    # copper bus bar
    stamp(img, ["kkKKKKKKKK", "CCCCCCCCCC"], cmap, 3, 3)
    # two porcelain insulator stacks
    stack = ["kKC", "Ppq", "Ppq", "Ppq", "KCC"]
    stamp(img, stack, cmap, 3, 5)
    stamp(img, stack, cmap, 10, 5)
    # redstone indicator lamp
    lamp = [".rGGr.", "rGggGr", "rGggGr", ".rGGr."]
    stamp(img, lamp, cmap, 5, 10)
    # short copper links from the insulators down to the lamp
    for x, y in ((4, 10), (4, 11), (11, 10), (11, 11)):
        put(img, x, y, cmap["K"])
    for rx, ry in ((2, 2), (13, 2), (2, 13), (13, 13)):
        put(img, rx, ry, cmap["h"])
    return img


def make_arc_power_side():
    cmap = ARC_POWER_CMAP
    img = sprite(checked(PLATE_ROWS), cmap)
    # insulated redstone cables
    for y in range(3, 14):
        put(img, 4, y, cmap["G"])
        put(img, 5, y, cmap["r"])
    for y in range(3, 9):
        put(img, 10, y, cmap["G"])
        put(img, 11, y, cmap["r"])
    for y in range(8, 10):
        put(img, 11, y, cmap["G"])
        put(img, 12, y, cmap["r"])
    for y in range(10, 14):
        put(img, 12, y, cmap["G"])
        put(img, 13, y, cmap["r"])
    # copper terminals + iron clamps
    for x, y, ch in ((4, 3, "k"), (10, 3, "k"), (4, 13, "C"), (12, 13, "C")):
        put(img, x, y, cmap[ch])
    for cx0, cy in ((3, 6), (9, 6), (2, 11)):
        for dx, ch in enumerate(("D", "H", "H", "D", "D")):
            put(img, cx0 + dx, cy, cmap[ch])
            put(img, cx0 + dx, cy + 1, cmap["D" if ch == "H" else "d"])
    for rx, ry in ((2, 2), (13, 2), (2, 13), (13, 13)):
        put(img, rx, ry, cmap["h"])
    return img


ELECTRODE_CMAP = {
    "o": "#101114", "g": "#1C1C1E", "G": "#2E3036", "X": "#3E4148", "x": "#4E525A",
    "b": "#0E0E10", "B": "#24262B",
    "c": "#5A3418", "C": "#8A4E24", "K": "#C85A3C", "k": "#E87A4A", "w": "#FFA878",
}
_GRAPHITE = "oGXxxXXGGXXxxXGo"
ELECTRODE_ROWS = ([_GRAPHITE] * 6) + [
    "oCkkKKKKKKKKKKCo",
    "oCkKKKKKKKKKKKCo",
    "oCkKKKKKKKKKKKCo",
    "ocCCCCCCCCCCCCco",
] + ([_GRAPHITE] * 6)


def make_electrode():
    img = sprite(checked(ELECTRODE_ROWS), ELECTRODE_CMAP)
    # ablation / burn smudges near both ends
    burns = [(5, 1), (6, 1), (6, 2), (10, 2), (11, 3), (12, 3),
             (4, 10), (5, 11), (5, 12), (9, 13), (10, 12), (11, 12), (12, 13)]
    for x, y in burns:
        put(img, x, y, ELECTRODE_CMAP["b"])
    for x, y in ((7, 1), (11, 2), (6, 11), (11, 13)):
        put(img, x, y, ELECTRODE_CMAP["B"])
    return img


def build_arc_furnace():
    return {
        "arc_furnace_base_side": make_arc_base_side(),
        "arc_furnace_base_top": make_arc_base_top(),
        "arc_furnace_base_bottom": make_arc_base_bottom(),
        "arc_furnace_wall": make_arc_wall(),
        "arc_furnace_arc_front": make_arc_front(),
        "arc_furnace_arc_side": make_arc_side(),
        "arc_furnace_arc_top": make_arc_top(),
        "arc_furnace_input_front": make_arc_input_front(),
        "arc_furnace_input_side": make_arc_input_side(),
        "arc_furnace_output_front": make_arc_output_front(),
        "arc_furnace_output_side": make_arc_output_side(),
        "arc_furnace_power_front": make_arc_power_front(),
        "arc_furnace_power_side": make_arc_power_side(),
        "arc_furnace_electrode": make_electrode(),
    }


# ===========================================================================
# SECTION D - Press + heat pipe (16 textures)
# ===========================================================================

DARK_PLATE_ROWS = [
    "oooooooooooooooo",
    "oMHHLLLLLLLLLLMo",
    "oMLMMMMMMMMMMLMo",
] + ["oMLddddddddddDMo"] * 11 + [
    "oMLLLLLLLLLLLLMo",
    "oooooooooooooooo",
]

PRESS_CMAP = merge(ARC_SIDE_CMAP, {
    "x": "#1A1C20", "s": "#8A9098", "S": "#B6BDC5", "T": "#DDE2E8", "U": "#F2F5F8", "v": "#5A6068",
    "r": "#6E1A1A", "R": "#B02525", "G": "#E53935", "g": "#FF6B5A",
    "y": "#B08C2C", "Y": "#D9B63E", "Z": "#FFF2A8",
})


def draw_bolt(img, x, y, cmap):
    for dy, row in enumerate(("hH", "MD")):
        for dx, ch in enumerate(row):
            put(img, x + dx, y + dy, cmap[ch])


def make_press_casing_side():
    cmap = PRESS_CMAP
    rows = checked([
        "oooooooooooooooo",
        "oMHHLLLLLLLLHMMo",
        "oMLMMMMMMMMMMLMo",
        "oMLDDDDDDDDDDDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLLLLLLLLLLLLMo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cmap)
    for rx, ry in ((4, 3), (11, 3), (4, 7), (8, 7), (11, 7), (4, 12), (11, 12)):
        put(img, rx, ry, cmap["h"])
    for x, y, ch in ((3, 2, "k"), (4, 2, "K"), (11, 2, "k"), (12, 2, "K"),
                     (3, 13, "k"), (4, 13, "K"), (11, 13, "k"), (12, 13, "K")):
        put(img, x, y, cmap[ch])
    return img


def make_press_casing_top():
    cmap = PRESS_CMAP
    img = sprite(checked(PLATE_ROWS), cmap)
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            r = math.hypot(dx, dy)
            lit = dx + dy
            if 5.4 <= r <= 6.4:
                put(img, x, y, cmap["d"] if lit < 0 else cmap["L"])
            elif 3.4 <= r <= 4.5:
                put(img, x, y, cmap["h"] if lit < -3 else (cmap["H"] if lit < 0 else cmap["D"]))
            elif r < 1.9:
                put(img, x, y, cmap["H"] if lit < -0.5 else (cmap["M"] if lit < 1.5 else cmap["D"]))
            elif r < 2.3:
                put(img, x, y, cmap["d"])
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        put(img, x, y, cmap["K"])
        put(img, x + (1 if x < 8 else -1), y, cmap["k"])
    return img


def make_press_casing_bottom():
    cmap = PRESS_CMAP
    img = sprite(checked(DARK_PLATE_ROWS), cmap)
    for x, y in ((3, 3), (11, 3), (3, 11), (11, 11)):
        draw_bolt(img, x, y, cmap)
    for x, y in ((7, 5), (8, 5), (7, 10), (8, 10)):
        put(img, x, y, cmap["h"])
    return img


def make_press_power_front():
    cmap = PRESS_CMAP
    img = sprite(checked(PLATE_ROWS), cmap)

    def silver(t):
        if t < -0.50:
            return "U"
        if t < -0.18:
            return "T"
        if t < 0.15:
            return "S"
        if t < 0.50:
            return "s"
        return "v"

    # polished silver ram face (smooth gradient dome)
    cx, cy = 7.5, 5.6
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            t = max(-1.0, min(1.0, (dx + dy) / (r + 1.6)))
            if 4.5 < r <= 5.0:
                ch = "v"
            elif 3.9 < r <= 4.5:
                ch = "T" if t < -0.45 else ("S" if t < -0.05 else ("s" if t < 0.35 else "v"))
            elif 3.4 < r <= 3.9:
                ch = "v"
            elif 1.6 < r <= 3.4:
                ch = silver(t)
            elif 1.1 < r <= 1.6:
                ch = "v"
            elif r <= 1.1:
                ch = "U" if t < -0.2 else ("T" if t < 0.3 else "S")
            else:
                continue
            put(img, x, y, cmap[ch])
    for x, y in ((5, 3), (6, 2), (4, 4), (5, 7)):
        put(img, x, y, cmap["U"])
    # brass cog inspection window (lower left)
    gx, gy = 4.6, 11.4
    for y in range(16):
        for x in range(16):
            dx, dy = x - gx, y - gy
            r = math.hypot(dx, dy)
            lit = dx + dy
            ang = math.atan2(dy, dx)
            if 2.85 < r <= 3.35:
                put(img, x, y, cmap["M"] if lit < 0 else cmap["d"])
            elif r <= 2.85:
                tooth = abs(math.sin(ang * 3.0 + 0.5)) > 0.80
                if r > 2.0:
                    if tooth and r <= 2.85:
                        put(img, x, y, cmap["k" if lit < -0.8 else ("K" if lit < 1.0 else "C")])
                    else:
                        put(img, x, y, cmap["x"])
                elif r > 0.72:
                    put(img, x, y, cmap["K" if lit < 2.2 else ("C" if lit < 3.6 else "c")])
                else:
                    put(img, x, y, cmap["k" if lit < 0 else "x"])
    # red indicator lamp (lower right)
    for dy, row in enumerate(("rGr", "GgG", "rGr")):
        for dx, ch in enumerate(row):
            put(img, 10 + dx, 10 + dy, cmap[ch])
    for x, y in ((9, 11), (11, 9), (13, 11), (11, 13)):
        put(img, x, y, cmap["r"])
    return img


def make_press_power_side():
    cmap = PRESS_CMAP
    img = sprite(checked(PLATE_ROWS), cmap)
    # hydraulic cylinder on the left
    for y in range(4, 12):
        put(img, 2, y, cmap["d"])
        put(img, 3, y, cmap["L"])
        put(img, 4, y, cmap["H"])
        put(img, 5, y, cmap["M"])
        put(img, 6, y, cmap["D"])
    for y, (a, b, c, d, e) in ((2, ("d", "H", "H", "L", "D")), (3, ("d", "M", "L", "M", "D")),
                               (12, ("d", "H", "L", "M", "D")), (13, ("d", "M", "M", "D", "D"))):
        for dx, ch in enumerate((a, b, c, d, e)):
            put(img, 2 + dx, y, cmap[ch])
    # copper pipe running to the right
    for x in range(7, 13):
        put(img, x, 7, cmap["k"] if x < 12 else cmap["K"])
        put(img, x, 8, cmap["C"])
    for y in range(6, 10):
        put(img, 10, y, cmap["K"] if y < 8 else cmap["C"])
        put(img, 11, y, cmap["C"])
    put(img, 10, 6, cmap["k"])
    for rx, ry in ((13, 3), (13, 12), (13, 8)):
        put(img, rx, ry, cmap["h"])
    return img


def make_press_power_top():
    cmap = PRESS_CMAP
    img = sprite(checked(PLATE_ROWS), cmap)
    cx, cy = 7.5, 7.5
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            lit = dx + dy
            if 5.4 < r <= 6.4:
                put(img, x, y, cmap["h"] if lit < -3 else (cmap["H"] if lit < 0 else cmap["D"]))
            elif 4.6 < r <= 5.4:
                put(img, x, y, cmap["d"])
            elif 1.2 < r <= 4.6:
                ang = math.atan2(dy, dx)
                bar = abs(math.sin(ang * 4.0)) > 0.62
                if r > 4.0:
                    put(img, x, y, cmap["o"])
                elif bar:
                    put(img, x, y, cmap["M"] if lit < 1.0 else cmap["D"])
                else:
                    put(img, x, y, cmap["x"] if lit < 2 else "#101114")
            elif r <= 1.2:
                put(img, x, y, cmap["M"] if lit < 0 else cmap["D"])
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        put(img, x, y, cmap["H"])
    return img


def make_press_launder_side():
    cmap = merge(PRESS_CMAP, ARC_GLOW_CMAP, {"y2": "#22150F"})
    cmap["y"] = "#22150F"
    img = sprite(checked(PLATE_ROWS), cmap)
    # trough channel
    for y in range(7, 14):
        for x in range(6, 10):
            if y <= 8:
                ch = "x"
            elif y == 9:
                ch = "y"
            elif y == 10:
                ch = "1"
            elif y == 11:
                ch = "2"
            elif y == 12:
                ch = "3"
            else:
                ch = "2"
            put(img, x, y, cmap[ch])
    # copper lips and shadow edges
    for y in range(7, 14):
        put(img, 4, y, cmap["c"])
        put(img, 11, y, cmap["c"])
        put(img, 5, y, cmap["k"] if y <= 8 else (cmap["K"] if y <= 11 else cmap["C"]))
        put(img, 10, y, cmap["K"] if y <= 11 else cmap["C"])
    # brass collar ring above the trough
    cx, cy = 7.5, 4.2
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            lit = dx + dy
            if 2.2 < r <= 3.3:
                put(img, x, y, cmap["k"] if lit < -1 else (cmap["K"] if lit < 2 else cmap["C"]))
            elif r <= 2.2:
                put(img, x, y, cmap["x"])
    for rx, ry in ((3, 5), (12, 5), (3, 11), (12, 11)):
        put(img, rx, ry, cmap["h"])
    return img


PRESS_LAUNDER_TOP_ROWS = [
    "oooooooooooooooo",
    "oMHHLLLLLLLLLLMo",
    "oMLMMMMMMMMMMLMo",
    "oLkkKKKKKKKKkkMo",
    "oLKKKKKKKKKKKKMo",
    "oLcCCCCCCCCCCcMo",
    "oLx1233443321xMo",
    "oLx1234544321xMo",
    "oLx1233443321xMo",
    "oLxx12333321xxMo",
    "oLkKKKKKKKKKKkMo",
    "oLKCCCCCCCCCCCMo",
    "oMLMMMMMMMMMMDMo",
    "oMLDDDDDDDDDDDMo",
    "oMLLLLLLLLLLLLMo",
    "oooooooooooooooo",
]


def make_press_launder_top():
    return sprite(checked(PRESS_LAUNDER_TOP_ROWS), merge(PRESS_CMAP, ARC_GLOW_CMAP))


def make_press_launder_bottom():
    cmap = PRESS_CMAP
    img = sprite(checked(DARK_PLATE_ROWS), cmap)
    cx, cy = 7.5, 7.5
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            lit = dx + dy
            if 5.2 < r <= 6.6:
                put(img, x, y, cmap["k"] if lit < -2 else (cmap["K"] if lit < 1.5 else cmap["C"]))
            elif r <= 5.2:
                put(img, x, y, cmap["L"] if lit < -2 else (cmap["M"] if lit < 1.5 else cmap["D"]))
            if r <= 1.5:
                put(img, x, y, cmap["k"] if lit < 0 else cmap["C"])
    for x, y in ((4, 4), (10, 4), (4, 10), (10, 10)):
        draw_bolt(img, x, y, cmap)
    return img


PRESS_WATER_FRONT_ROWS = [
    "oooooooooooooooo",
    "oMHHLLLLLLLLHMMo",
    "oMLkkKKKKKKkkLMo",
    "oMLDddddddddDDMo",
    "oMLDdeEeeEedDDMo",
    "oMLDdeEeeeEdDDMo",
    "oMLDdeEeeEedDDMo",
    "oMLDd45ww54dDDMo",
    "oMLDd345543dDDMo",
    "oMLDd234432dDDMo",
    "oMLDd123321dDDMo",
    "oMLDd112211dDDMo",
    "oMLDd011110dDDMo",
    "oMLDd000000dDDMo",
    "oMkkKKKKKKKKkkMo",
    "oooooooooooooooo",
]


def make_press_water_front():
    cmap = merge(PRESS_CMAP, {
        "e": "#22303E", "E": "#324A5E", "v": "#5A7E9E",
        "0": "#0E2A4A", "1": "#17457A", "2": "#2266AC", "3": "#3B8FE0", "4": "#6FB6F2", "5": "#B8E0FF", "w": "#E8F6FF",
    })
    img = sprite(checked(PRESS_WATER_FRONT_ROWS), cmap)
    for x, y in ((6, 5), (5, 6), (8, 4)):
        put(img, x, y, cmap["v"])
    return img


def make_press_water_side():
    cmap = merge(PRESS_CMAP, {"s": "#2A3A40", "S": "#4A6A76"})
    barrel = "oDMLLHHHLLMMDDdo"
    hoop_a = "oCkkKKKKKKKKKKCo"
    hoop_b = "ocCCCCCCCCCCCCco"
    rows = ["oooooooooooooooo", barrel, barrel, hoop_a, hoop_b, barrel, barrel,
            hoop_a, hoop_b, barrel, barrel, hoop_a, hoop_b, barrel, barrel, "oooooooooooooooo"]
    img = sprite(checked(rows), cmap)
    # damp water stains / drips under the hoops
    for x, y, ch in ((4, 13, "s"), (4, 14, "s"), (5, 14, "s"), (9, 13, "s"), (10, 13, "s"),
                     (10, 14, "s"), (11, 14, "s"), (9, 9, "s"), (10, 9, "S"), (4, 9, "s"), (4, 10, "S")):
        put(img, x, y, cmap[ch])
    return img


def make_press_water_top():
    cmap = merge(PRESS_CMAP, {
        "0": "#0E2A4A", "1": "#17457A", "2": "#2266AC", "3": "#3B8FE0", "4": "#6FB6F2", "5": "#B8E0FF", "w": "#E8F6FF",
    })
    img = sprite(checked(PLATE_ROWS), cmap)
    cx, cy = 7.5, 7.7
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            lit = dx + dy
            if 5.2 < r <= 6.2:
                put(img, x, y, cmap["k"] if lit < -2 else (cmap["K"] if lit < 1.5 else cmap["C"]))
            elif 4.8 < r <= 5.2:
                put(img, x, y, cmap["d"])
            elif r <= 4.8:
                if r > 4.2:
                    ch = "2"
                elif 2.2 < r < 2.8:
                    ch = "5" if lit < 0 else ("4" if lit < 2 else "3")
                elif lit < -2.5:
                    ch = "5"
                elif lit < -0.5:
                    ch = "4"
                elif lit < 2.0:
                    ch = "3"
                elif lit < 4.2:
                    ch = "2"
                else:
                    ch = "1"
                put(img, x, y, cmap[ch])
    for x, y, ch in ((5, 6, "w"), (6, 5, "w"), (9, 7, "5"), (8, 9, "4"), (11, 8, "w")):
        put(img, x, y, cmap[ch])
    # inlet nozzle at the top
    for x, y, ch in ((7, 0, "K"), (8, 0, "C"), (7, 1, "k"), (8, 1, "K"), (7, 2, "k"), (8, 2, "C")):
        put(img, x, y, cmap[ch])
    for x, y in ((3, 2), (12, 2), (3, 13), (12, 13)):
        put(img, x, y, cmap["H"])
    return img


def make_press_mold_front():
    cmap = PRESS_CMAP
    rows = checked([
        "oooooooooooooooo",
        "oMHHLLLLLLLLLLMo",
        "oMLMMMMMMMMMMLMo",
        "oMLddddddddddDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLDddddddddDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDMMMMMMMMDDMo",
        "oMLddddddddddDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLLLLLLLLLLLLMo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cmap)
    # copper clamp plates flanking the socket
    for y in range(6, 11):
        put(img, 3, y, cmap["k"] if y == 6 else (cmap["K"] if y < 10 else cmap["C"]))
        put(img, 12, y, cmap["k"] if y == 6 else (cmap["K"] if y < 10 else cmap["C"]))
    for x, y in ((3, 6), (12, 6), (3, 10), (12, 10)):
        put(img, x, y, cmap["K"])
    return img


def make_press_mold_side():
    cmap = PRESS_CMAP
    rows = checked([
        "oooooooooooooooo",
        "oMHHLLLLLLLLLLMo",
        "oMLMMMMMMMMMMLMo",
        "oMLddddddddddDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLddddddddddDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLLLLLLLLLLLLMo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cmap)
    for rx, ry in ((4, 6), (11, 6), (4, 11), (11, 11)):
        put(img, rx, ry, cmap["h"])
    for x, y, ch in ((3, 2, "k"), (12, 2, "k"), (3, 13, "k"), (12, 13, "k")):
        put(img, x, y, cmap[ch])
    return img


def make_press_mold_top():
    cmap = PRESS_CMAP
    rows = checked([
        "oooooooooooooooo",
        "oMHHLLLLLLLLLLMo",
        "oMLMMMMMMMMMMLMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDddddddddDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDdxxxxxxMDDMo",
        "oMLDMMMMMMMMDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLLLLLLLLLLLLMo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cmap)
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        put(img, x, y, cmap["k"])
    for rx, ry in ((4, 2), (11, 2), (4, 13), (11, 13)):
        put(img, rx, ry, cmap["h"])
    return img


HOT_PIPE_CMAP = {
    "o": "#16181B", "d": "#22252A", "D": "#2E3238", "M": "#3B3F46", "L": "#4A4E55", "H": "#5A6068",
    "g": "#FF8A3C", "h": "#FFC06A", "w": "#FFE8C0", "e": "#D95A1E", "b": "#3A2418",
}
PIPE_ROW = "oDDMMLLMMMLLMMDo"


def make_hot_pipe():
    cmap = HOT_PIPE_CMAP
    img = sprite(checked([PIPE_ROW] * 16), cmap)
    # two glowing hot seams/cracks winding across the pipe body
    for base_y, phase in ((4.0, 0.4), (11.0, 2.6)):
        for x in range(16):
            off = int(round(0.9 * math.sin(2 * math.pi * x / 8.0 + phase)))
            y = int(base_y) + off
            put(img, x, y, cmap["w"] if x % 4 == 0 else cmap["h"])
            put(img, x, y - 1, cmap["g"] if (x + 1) % 3 else cmap["e"])
            put(img, x, y + 1, cmap["e"])
            if x % 3 == 0:
                put(img, x, y + 2, cmap["b"])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13), (7, 8), (8, 8)):
        put(img, x, y, cmap["H"])
    return img


def build_press():
    return {
        "press_casing_side": make_press_casing_side(),
        "press_casing_top": make_press_casing_top(),
        "press_casing_bottom": make_press_casing_bottom(),
        "press_power_front": make_press_power_front(),
        "press_power_side": make_press_power_side(),
        "press_power_top": make_press_power_top(),
        "press_launder_side": make_press_launder_side(),
        "press_launder_top": make_press_launder_top(),
        "press_launder_bottom": make_press_launder_bottom(),
        "press_water_front": make_press_water_front(),
        "press_water_side": make_press_water_side(),
        "press_water_top": make_press_water_top(),
        "press_mold_front": make_press_mold_front(),
        "press_mold_side": make_press_mold_side(),
        "press_mold_top": make_press_mold_top(),
        "hot_pipe": make_hot_pipe(),
    }


# ===========================================================================
# SECTION E - Items: press products (9), molds (6), borer blocks + drills + hammer
# ===========================================================================

ITEM_METALS = {
    "iron": {"o": "#16181B", "s": "#2A2D33", "d": "#3E434B", "m": "#59606A", "b": "#7C848E",
             "l": "#A9B0B8", "h": "#D0D5DB", "w": "#F2F4F6"},
    "copper": {"o": "#2A1408", "s": "#4A2410", "d": "#6E3A1C", "m": "#9E5A2E", "b": "#C87A3C",
               "l": "#E09A56", "h": "#F5C078", "w": "#FFE6C0"},
    "gold": {"o": "#3A2608", "s": "#6A4A10", "d": "#8A6216", "m": "#B98A1E", "b": "#E0B23C",
             "l": "#F5CE45", "h": "#FFE47A", "w": "#FFF6C8"},
}


def paint_outline(img, mask, cm, ch="o"):
    for (x, y) in list(mask):
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, ny = x + dx, y + dy
            if (nx, ny) not in mask and 0 <= nx < 16 and 0 <= ny < 16:
                put(img, nx, ny, cm[ch])


def make_plate(metal):
    cm = ITEM_METALS[metal]
    img = new_canvas()
    HW, HH, TH = 6.0, 5.0, 2.0
    cx, cy = 7.5, 6.0
    top, side = set(), set()
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            if abs(dx) / HW + abs(dy) / HH <= 1.0:
                top.add((x, y))
            elif abs(dx) <= HW:
                yb = cy + HH * (1.0 - abs(dx) / HW)
                if yb < y <= yb + TH:
                    side.add((x, y))
    for (x, y) in top:
        t = ((x - cx) + (y - cy)) / 6.6
        if t < -0.66:
            ch = "w"
        elif t < -0.42:
            ch = "h"
        elif t < -0.14:
            ch = "l"
        elif t < 0.16:
            ch = "b"
        elif t < 0.46:
            ch = "m"
        else:
            ch = "d"
        put(img, x, y, cm[ch])
    for (x, y) in side:
        t = ((x - cx) + (y - cy)) / 6.6
        ch = "m" if t < -0.12 else ("d" if t < 0.28 else "s")
        put(img, x, y, cm[ch])
    for (x, y) in side:  # bottom row of the rim catches a thin highlight
        if (x, y + 1) not in side and (x, y + 1) not in top:
            put(img, x, y, cm["d" if x < 7.5 else "s"])
    paint_outline(img, top | side, cm)
    return img


def make_rod(metal):
    cm = ITEM_METALS[metal]
    img = new_canvas()
    cx, cy = 7.5, 7.5
    s2 = math.sqrt(2.0)
    mask = {}
    for y in range(16):
        for x in range(16):
            u = ((x - cx) - (y - cy)) / s2
            v = ((x - cx) + (y - cy)) / s2
            if (u / 6.6) ** 2 + (v / 1.75) ** 2 <= 1.0:
                mask[(x, y)] = (u, v)
    for (x, y), (u, v) in mask.items():
        if v < -1.25:
            ch = "m"
        elif v < -0.62:
            ch = "h"
        elif v < -0.05:
            ch = "l"
        elif v < 0.50:
            ch = "b"
        elif v < 1.05:
            ch = "m"
        else:
            ch = "d"
        if u > 5.6 or u < -6.0:
            ch = {"w": "h", "h": "l", "l": "b", "b": "m", "m": "d", "d": "s"}.get(ch, ch)
        put(img, x, y, cm[ch])
    # bright glint on the upper-right cap
    for (x, y), (u, v) in mask.items():
        if 4.4 < u < 5.6 and -1.3 < v < -0.5:
            put(img, x, y, cm["w"])
    paint_outline(img, set(mask), cm)
    return img


def make_gear(metal):
    cm = ITEM_METALS[metal]
    img = new_canvas()
    cx, cy = 7.5, 7.5
    mask = set()
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            ang = math.atan2(dy, dx)
            sector = ((ang + math.pi / 8) / (math.pi / 4)) % 1.0
            tooth = abs(sector - 0.5) < 0.32
            # radii chosen so the 1px outline lands inside 1..14 (1px transparent margin all round)
            R = 5.75 if tooth else 4.35
            if r <= R:
                mask.add((x, y))
    hole = {(x, y) for (x, y) in mask if math.hypot(x - cx, y - cy) < 1.05}
    body = mask - hole
    for (x, y) in body:
        dx, dy = x - cx, y - cy
        r = math.hypot(dx, dy)
        g = (dx + dy) / (2 * r + 0.001)
        if r < 2.0:
            ch = "w" if g < -0.28 else ("h" if g < 0.08 else ("l" if g < 0.38 else "m"))
        elif r > 4.6:
            ch = "l" if g < -0.32 else ("b" if g < 0.05 else ("m" if g < 0.4 else "d"))
        else:
            ch = "h" if g < -0.42 else ("l" if g < -0.12 else ("b" if g < 0.16 else ("m" if g < 0.45 else "d")))
        put(img, x, y, cm[ch])
    for (x, y) in hole:
        put(img, x, y, cm["o"])
    paint_outline(img, mask, cm)
    return img


STEEL_CMAP = {"o": "#1B1D21", "h": "#C9CFD6", "l": "#A9B0B8", "b": "#7E848C", "m": "#5E646C",
              "d": "#4A4E55", "s": "#34383E", "r": "#E8ECF0", "R": "#33373D", "x": "#22262B",
              "y": "#2A2E34", "w": "#3A3E45"}
STEEL_BASE_ROWS = [
    "................",
    "................",
    ".oooooooooooooo.",
    ".ohhhhhhhhhhhho.",
    ".olbbbbbbbbbbmo.",
    ".olbbbbbbbbbbmo.",
    ".olbbbbbbbbbbmo.",
    ".olbbbbbbbbbbmo.",
    ".olbbbbbbbbbbmo.",
    ".olbbbbbbbbbbmo.",
    ".olbbbbbbbbbbmo.",
    ".omdddddddddddo.",
    ".oddddddddddddo.",
    ".oooooooooooooo.",
    "................",
    "................",
]


def paint_cavity(img, cm, cavity, x0=3, y0=4):
    for dy, row in enumerate(cavity):
        for dx, ch in enumerate(row):
            if ch == ".":
                continue
            put(img, x0 + dx, y0 + dy, cm[ch])


def make_mold(kind):
    cm = STEEL_CMAP
    rows = checked(STEEL_BASE_ROWS)
    img = sprite(rows, cm)
    for rx, ry in ((3, 4), (12, 4), (3, 9), (12, 9)):
        put(img, rx, ry, cm["r"])
        put(img, rx, ry + 1, cm["R"])
    if kind == "base":
        return img
    cavity = {
        "ingot": ["..........", ".oooooooo.", "oxxxxxxxxo", "oxxxxxxxxo", ".oxxxxxxo.", "..oxxxxo..", ".........."],
        "block": [".oooooooo.", "oxxxxxxxxo", "oxxxxxxxxo", "oxxxxxxxxo", "oxxxxxxxxo", "oxxxxxxxxo", ".oooooooo."],
        "plate": ["..........", "..........", ".oooooooo.", "oxxxxxxxxo", "oxxxxxxxxo", ".oooooooo.", ".........."],
        "rod": ["..........", ".oooooooo.", "oxxxxxxxxo", "..........", ".oooooooo.", "oxxxxxxxxo", ".........."],
        "gear": [".........."] * 7,
    }[kind]
    paint_cavity(img, cm, cavity)
    if kind == "gear":
        cx, cy = 7.5, 7.4
        mask = set()
        for y in range(4, 11):
            for x in range(4, 12):
                dx, dy = x - cx, y - cy
                r = math.hypot(dx, dy)
                ang = math.atan2(dy, dx)
                sector = ((ang + math.pi / 8) / (math.pi / 4)) % 1.0
                tooth = abs(sector - 0.5) < 0.33
                R = 3.6 if tooth else 2.7
                if r <= R and 4 <= x <= 11:
                    mask.add((x, y))
        for (x, y) in mask:
            put(img, x, y, cm["x"])
        for (x, y) in mask:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if (nx, ny) not in mask and 3 <= nx <= 12 and 4 <= ny <= 10:
                    put(img, nx, ny, cm["o"])
        for y in range(4, 11):
            for x in range(4, 12):
                if math.hypot(x - cx, y - cy) < 1.0:
                    put(img, x, y, cm["y"])
    return img


def build_products():
    out = {}
    for metal in ("iron", "copper", "gold"):
        out[f"{metal}_plate"] = make_plate(metal)
        out[f"{metal}_rod"] = make_rod(metal)
        out[f"{metal}_gear"] = make_gear(metal)
    return out


def build_molds():
    return {f"mold_{k}": make_mold(k) for k in ("base", "ingot", "block", "plate", "rod", "gear")}


BORER_CMAP = merge(PRESS_CMAP, {
    "Y": "#F5D45A", "y": "#E0B23C", "z": "#8A6A1E", "k": "#2A2A30", "K": "#161618", "h": "#B9BEC5", "H": "#8A9098",
    "1": "#7CFFB2", "2": "#2FA56A", "3": "#FFE07A", "4": "#C9A43C", "5": "#FF7A6A", "6": "#B03028",
    "a": "#D0453A", "A": "#8A2A22", "b": "#4A86C8", "B": "#2E5A8A",
    "t": "#1E4A4A", "T": "#3E8A82", "e": "#0E2626", "W": "#D8F4F0",
    "b": "#7C848E", "l": "#A9B0B8", "m": "#59606A", "n": "#E8ECF0", "N": "#B6BDC5",
})


def make_borer_casing_side():
    cm = BORER_CMAP
    rows = checked([
        "oooooooooooooooo",
        "oMHHLLLLLLLLLLMo",
        "oMLMMMMMMMMMMLMo",
        "oMLDDDDDDDDDDDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLddddddddddDMo",
        "oMKkkkkkkkkkkkMo",
        "oMKkkkkkkkkkkkMo",
        "oMLDDDDDDDDDDDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLLLLLLLLLLLLMo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cm)
    for y in (9, 10):
        for x in range(1, 15):
            yel = ((x + y) // 2) % 2 == 0
            if y == 9:
                ch = "Y" if yel else "k"
            else:
                ch = "y" if yel else "K"
            put(img, x, y, cm[ch])
    for rx, ry in ((4, 3), (11, 3), (4, 6), (8, 6), (11, 6), (4, 7), (11, 7), (4, 11), (11, 11), (4, 12), (11, 12)):
        put(img, rx, ry, cm["h"])
    return img


def make_borer_casing_top():
    cm = BORER_CMAP
    rows = checked([
        "oooooooooooooooo",
        "oMHHLLLLLLLLHMMo",
        "oMLMMMMMMMMMMLMo",
        "oMLDDDDDDDDDDDMo",
        "oMLdxxxxxxxxdDMo",
        "oMLMHHHHHHHHMDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLdxxxxxxxxdDMo",
        "oMLMHHHHHHHHMDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLdxxxxxxxxdDMo",
        "oMLMHHHHHHHHMDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLMMMMMMMMMMDMo",
        "oMLLLLLLLLLLLLMo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cm)
    for rx, ry in ((4, 2), (11, 2), (4, 13), (11, 13)):
        put(img, rx, ry, cm["h"])
    return img


def make_borer_casing_bottom():
    cm = BORER_CMAP
    rows = checked([
        "oooooooooooooooo",
        "oMLLLLLLLLLLLLLo",
        "oMLddddddddddDMo",
        "oMLxxxxxxxxxxDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLxxxxxxxxxxDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLxxxxxxxxxxDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLDDDDDDDDDDDMo",
        "oMLxxxxxxxxxxDMo",
        "oMLHHHHHHHHHHDMo",
        "oMLLLLLLLLLLLLMo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cm)
    for rx, ry in ((3, 4), (12, 4), (3, 7), (12, 7), (3, 10), (12, 10), (3, 13), (12, 13)):
        put(img, rx, ry, cm["h"])
    return img


def make_borer_casing_front():
    cm = merge(BORER_CMAP, {
        "n": "#E8ECF0", "N": "#B6BDC5", "g2": "#FF7A3A", "e2": "#D95A1E", "b2": "#6FA8DC", "B2": "#3E6FA8",
    })
    rows = checked([
        "oooooooooooooooo",
        "oHHLLLLLLLLLLHHo",
        "oLLDDDDDDDDDDLLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLDDDDDDDDDDDDLo",
        "oLLDDDDDDDDDDLLo",
        "oHHLLLLLLLLLLHHo",
        "oooooooooooooooo",
    ])
    img = sprite(rows, cm)
    cm = merge(cm, {"r2": "#A8401E", "u2": "#2C4E7A", "y2": "#FFD98A", "v2": "#8A3A1A"})
    # 2x2 drill-head gear array: two silver heads, one heat-tinted, one cool blue steel
    centers = [(4.5, 4.5), (11.5, 4.5), (4.5, 11.5), (11.5, 11.5)]
    for idx, (cx, cy) in enumerate(centers):
        hot = idx == 3
        blue = idx == 2
        for y in range(16):
            for x in range(16):
                dx, dy = x - cx, y - cy
                r = math.hypot(dx, dy)
                if r > 3.55:
                    continue
                ang = math.atan2(dy, dx)
                tooth = abs(math.sin(ang * 4.0 + 0.6)) > 0.32
                lit = dx + dy
                if r > 2.85:
                    if not tooth:
                        put(img, x, y, cm["o"])
                        continue
                    if hot:
                        ch = "y2" if lit < -1.6 else ("g2" if lit < 0.2 else "e2")
                    elif blue:
                        ch = "n" if lit < -1.6 else ("b2" if lit < 0.2 else "B2")
                    else:
                        ch = "h" if lit < -1.6 else ("l" if lit < 0.2 else "b")
                    put(img, x, y, cm[ch])
                elif r > 2.55:
                    put(img, x, y, cm["r2" if hot else ("u2" if blue else "o")])
                elif r > 1.25:
                    if hot:
                        ch = "g2" if lit < -0.8 else ("e2" if lit < 1.2 else "r2")
                    elif blue:
                        ch = "b2" if lit < -0.8 else ("B2" if lit < 1.2 else "u2")
                    else:
                        ch = "n" if lit < -1.2 else ("h" if lit < 0.4 else ("l" if lit < 1.8 else "b"))
                    put(img, x, y, cm[ch])
                elif r > 0.62:
                    put(img, x, y, cm["o"])
                else:
                    continue
    return img


def make_borer_core_front():
    cm = BORER_CMAP
    img = sprite(checked(DARK_PLATE_ROWS), cm)
    # copper frame around the control panel
    for x in range(3, 13):
        put(img, x, 3, cm["k" if x < 6 else "K"])
        put(img, x, 13, cm["K" if x < 10 else "C"])
    for y in range(4, 13):
        put(img, 3, y, cm["k" if y < 6 else "K"])
        put(img, 12, y, cm["K" if y < 10 else "C"])
    for y in range(4, 13):
        for x in range(4, 12):
            put(img, x, y, cm["x"])
    # round observation window with teal glass
    cx, cy = 7.5, 6.6
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            lit = dx + dy
            if 3.0 < r <= 3.7:
                put(img, x, y, cm["k" if lit < -0.8 else ("K" if lit < 2.0 else "C")])
            elif r <= 3.0:
                if r > 2.4:
                    put(img, x, y, cm["e"])
                elif lit < -1.8:
                    put(img, x, y, cm["T"])
                elif lit < -0.2:
                    put(img, x, y, cm["t"])
                elif lit < 2.0:
                    put(img, x, y, cm["t"] if r > 1.0 else cm["T"])
                else:
                    put(img, x, y, cm["e"])
    for x, y in ((6, 5), (7, 4), (5, 6)):
        put(img, x, y, cm["W"])
    for x, y in ((8, 8), (9, 7)):
        put(img, x, y, cm["T"])
    # three small status lamps (green / amber / red)
    for (lx, ly, hi, lo) in ((5, 10, "1", "2"), (8, 10, "3", "4"), (10, 10, "5", "6")):
        for yy in range(ly - 1, ly + 3):
            for xx in range(lx - 1, lx + 3):
                if 4 <= xx <= 11 and 4 <= yy <= 12:
                    put(img, xx, yy, cm["o"])
        put(img, lx, ly, cm[hi])
        put(img, lx + 1, ly, cm[hi])
        put(img, lx, ly + 1, cm[lo])
        put(img, lx + 1, ly + 1, cm[lo])
    return img


def make_borer_core_side():
    cm = BORER_CMAP
    img = sprite(checked(DARK_PLATE_ROWS), cm)
    # vent slits (upper left)
    for vy in (3, 5):
        for x in range(4, 9):
            put(img, x, vy, cm["x"])
            put(img, x, vy + 1, cm["H"])
        put(img, 3, vy, cm["d"])
        put(img, 9, vy, cm["d"])
    # copper pipe (right side)
    for y in range(2, 14):
        put(img, 10, y, cm["k" if y < 4 else ("K" if y < 11 else "C")])
        put(img, 11, y, cm["K" if y < 4 else ("C" if y > 9 else "K")])
        put(img, 12, y, cm["d"])
    for x in (9, 10, 11, 12):
        put(img, x, 6, cm["k" if x < 12 else "K"])
        put(img, x, 7, cm["K" if x < 12 else "C"])
        put(img, x, 11, cm["K" if x < 12 else "C"])
        put(img, x, 12, cm["C"])
    put(img, 9, 6, cm["K"])
    # ribbon cables (lower left)
    for i, (hi, lo) in enumerate((("a", "A"), ("y", "Y"), ("b", "B"))):
        for x in range(3, 9):
            put(img, x, 9 + i, cm[hi if 5 <= x <= 7 else lo])
    for y in range(8, 12):
        put(img, 9, y, cm["d"])
    put(img, 9, 8, cm["H"])
    for rx, ry in ((3, 2), (13, 2), (3, 13), (13, 13)):
        put(img, rx, ry, cm["h"])
    return img


def make_borer_core_top():
    cm = merge(BORER_CMAP, {"z": "#FFF0B0", "Z": "#A86A1E"})
    img = sprite(checked(PLATE_ROWS), cm)
    cx, cy = 7.5, 7.5
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            r = math.hypot(dx, dy)
            lit = dx + dy
            if 4.4 < r <= 5.2:
                put(img, x, y, cm["d"])
            elif 3.5 < r <= 4.4:
                put(img, x, y, cm["k" if lit < -1.2 else ("K" if lit < 1.5 else "C")])
            elif r <= 3.5:
                if lit < -2.2:
                    ch = "z"
                elif lit < -0.4:
                    ch = "3"
                elif lit < 1.8:
                    ch = "4"
                else:
                    ch = "Z"
                put(img, x, y, cm[ch])
    for x, y in ((6, 6), (7, 5), (5, 8)):
        put(img, x, y, cm["w"])
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        put(img, x, y, cm["h"])
    return img


def make_roadbed():
    rng = random.Random(20261231)
    pal = ["#5A5F66", "#666C74", "#4E535A", "#727880", "#5E646C", "#80868E", "#555A62"]
    img = Image.new("RGBA", (16, 16), rgba("#3A3E44"))
    px = img.load()

    def darken(c, f):
        return (max(0, int(c[0] * f)), max(0, int(c[1] * f)), max(0, int(c[2] * f)), 255)

    stones = []
    for _ in range(22):
        stones.append((rng.uniform(0, 16), rng.uniform(0, 16), rng.uniform(1.3, 2.6), rng.choice(pal)))
    for y in range(16):
        for x in range(16):
            best = None
            for (cx, cy, rad, col) in stones:
                for ox in (-16, 0, 16):
                    for oy in (-16, 0, 16):
                        dx, dy = x - (cx + ox), y - (cy + oy)
                        d2 = (dx / rad) ** 2 + (dy / rad) ** 2
                        if d2 <= 1.0 and (best is None or d2 < best[0]):
                            best = (d2, dx, dy, col)
            if best is None:
                px[x, y] = rgba("#3A3E44")
            else:
                d2, dx, dy, col = best
                c = rgba(col)
                lit = -(dx + dy)
                if lit > 0.9 * rad * 0.75:
                    c = tuple(min(255, int(v * 1.28)) for v in c[:3]) + (255,)
                elif lit < -0.9 * rad * 0.75:
                    c = darken(c, 0.62)
                elif d2 > 0.72:
                    c = darken(c, 0.78)
                px[x, y] = c
    # pressed horizontal compaction bands
    for y in range(16):
        factor = 0.70 if y % 4 == 0 else (0.86 if y % 4 == 1 else 1.06)
        for x in range(16):
            c = px[x, y]
            px[x, y] = (min(255, int(c[0] * factor)), min(255, int(c[1] * factor)), min(255, int(c[2] * factor)), 255)
    return img


def make_drill(tungsten=False):
    """Diagonal auger drill bit: pointed tip bottom-left, hex shank top-right.
    Steel = bright silver flute; tungsten = charcoal body with brass/gold flute."""
    img = new_canvas()
    if tungsten:
        cm = {"o": "#101214", "d": "#1C1F23", "m": "#262A2F", "b": "#31363C", "l": "#3E444C", "h": "#525860",
              "y": "#E7B45A", "Y": "#FFD98A", "Z": "#A8782E", "w": "#FFF2C4", "k": "#121417"}
        levels = ["d", "m", "b", "l", "h", "h"]
    else:
        cm = {"o": "#121416", "d": "#3E434B", "m": "#59606A", "b": "#7C848E", "l": "#9AA1AA", "h": "#C0C6CD",
              "y": "#E8ECF0", "Y": "#FFFFFF", "Z": "#8A9098", "w": "#F6F8FA", "k": "#121416"}
        levels = ["d", "m", "b", "l", "h", "w"]
    cx = cy = 7.5
    s2 = math.sqrt(2.0)
    mask = {}
    U0, U1 = -6.0, 5.8
    for y in range(16):
        for x in range(16):
            u = ((x - cx) - (y - cy)) / s2
            v = ((x - cx) + (y - cy)) / s2
            if u < U0 or u > U1:
                continue
            if u < -4.5:
                R = 0.35 + (u - U0) * 1.55          # sharp tip
            elif u < -3.0:
                R = 1.35 + (u + 4.5) * 0.85          # shoulder flare
            elif u <= 2.9:
                R = 2.45                             # cutting body
            elif u <= 3.35:
                R = 2.45 - (u - 2.9) * 1.6           # collar step
            else:
                R = 1.72                             # hex shank
            if abs(v) <= R:
                mask[(x, y)] = (u, v, R)
    for (x, y), (u, v, R) in mask.items():
        t = v / max(R, 0.4)                         # +1 = bottom-right shadow side
        ch = None
        if u > 3.35:
            # ---- shank: flat facets, lit on the upper-left facet
            if u > 5.05:
                ch = "h" if t < 0.2 else ("l" if t < 0.9 else "b")
            elif t < -0.35:
                ch = "h" if not tungsten else "l"
            elif t < 0.45:
                ch = "l" if not tungsten else "b"
            else:
                ch = "m" if not tungsten else "m"
            if tungsten and 3.35 < u < 4.05:
                ch = "y" if t < 0 else "Z"          # brass collar
        elif u > 2.9:
            ch = "d"                                 # collar shadow groove
        else:
            theta = 2 * math.pi * (u / 3.3) + 0.55 * v
            f = math.sin(theta)                      # helical flute
            idx = 2.5 - t * 1.9 + 0.9 * (f > 0.30) - 1.1 * (f < -0.40)
            if u < -4.5:
                idx -= 0.6                           # tip sits in half shadow
            idx = int(max(0, min(5, round(idx))))
            ch = levels[idx]
            if tungsten:
                # brass plating rides the raised flute; groove stays black
                if -4.9 < u < 2.9 and f > 0.30 and t < 0.55:
                    if t < -0.25:
                        ch = "Y"
                    elif f > 0.72 or t < 0.15:
                        ch = "y"
                    else:
                        ch = "Z"
                elif -5.6 < u < -4.3 and f > -0.35 and t < 0.45:
                    ch = "y" if t > -0.2 else "Y"
            else:
                # steel: polished cutting edge catches the light
                if -5.4 < u < -3.4 and f > 0.15 and t < 0.35:
                    ch = "w" if t < -0.1 else "h"
                elif -3.4 < u < 2.9 and f > 0.55 and t < 0.05:
                    ch = "w"
        put(img, x, y, cm[ch])
    paint_outline(img, set(mask), cm)
    return img


def make_prospector():
    """Prospector's hammer: diagonal wooden haft (bottom-left) with an iron
    cross-peen head at the top-right, studded with copper ore flecks."""
    cm = {"o": "#14110E", "h": "#E4E9EE", "l": "#C0C6CD", "b": "#9AA1AA", "m": "#7C848E", "d": "#5E656E",
          "s": "#434A53", "p": "#F2A25C", "q": "#FFD08A", "P": "#B5532E", "R": "#E8873C",
          "W": "#F2C684", "w": "#E0AC68", "u": "#B87A42", "U": "#7A4A22", "k": "#3E2210",
          "br": "#FFD98A", "bg": "#D9A24A"}
    img = new_canvas()
    # centre/size chosen so mask + 1px outline stay inside x,y in 1..14 (1px transparent margin)
    cxh, cyh = 9.5, 5.7
    s2 = math.sqrt(2.0)
    mask = {}
    # ---- head: superellipse along SE(+s)/NW(-s), NE(+t) is the lit top face
    for y in range(16):
        for x in range(16):
            dx, dy = x - cxh, y - cyh
            s = (dx + dy) / s2
            t = (dx - dy) / s2
            if (abs(s) / 4.55) ** 3 + (abs(t) / 2.05) ** 3 <= 1.0:
                mask[(x, y)] = ("head", s, t)
    # ---- haft: from the head centre toward bottom-left
    for y in range(16):
        for x in range(16):
            dx, dy = x - cxh, y - cyh
            h = (-dx + dy) / s2
            w = (dx + dy) / s2
            if 0.9 < h < 10.4 and (x, y) not in mask:
                if abs(w) <= 1.28:
                    mask[(x, y)] = ("haft", h, w)
    for (x, y), (kind, a, b) in mask.items():
        if kind == "head":
            s, t = a, b
            # t>0 is the top (north-east) face, brightest
            if t > 1.25:
                ch = "h"
            elif t > 0.35:
                ch = "l"
            elif t > -0.55:
                ch = "b"
            elif t > -1.35:
                ch = "m"
            else:
                ch = "d"
            # NW end = flat striking face, SE end = tapered peen
            if s < -3.55:
                ch = {"h": "l", "l": "b", "b": "m", "m": "d", "d": "s"}[ch]
                if -4.1 < s < -3.55 and t > 0.0:
                    ch = "l" if t > 0.8 else "b"
            elif s > 3.25:
                ch = {"h": "l", "l": "b", "b": "m", "m": "d", "d": "s"}[ch]
                if s > 3.85 and t > 0.1:
                    ch = "m"
            # bevel line separating face from body
            if -3.55 <= s < -3.15 and t < 1.3:
                ch = "s"
            put(img, x, y, cm[ch])
        else:
            h, w = a, b
            if 1.25 <= h <= 2.65:
                # brass ferrule clamping the haft into the head
                ch = "bg" if w < -0.3 else ("br" if w < 0.1 else "zb")
                if ch == "zb":
                    ch = "P"
            elif h > 8.6:
                ch = "k" if w > -0.2 else "U"       # leather-wrapped grip
            else:
                if w < -0.55:
                    ch = "W"
                elif w < 0.05:
                    ch = "w"
                elif w < 0.7:
                    ch = "u"
                else:
                    ch = "U"
            put(img, x, y, cm[ch])
    # copper ore flecks embedded in the iron head
    for s0, t0, ch in ((-2.4, 1.1, "q"), (-2.6, 0.4, "p"), (-1.7, 1.4, "p"), (-1.5, 0.6, "P"),
                       (-0.7, 0.9, "R"), (1.6, 1.1, "p"), (2.2, 0.4, "q"), (2.4, 0.2, "P"),
                       (-3.9, 0.8, "p")):
        px = int(round(cxh + (s0 + t0) / s2))
        py = int(round(cyh + (s0 - t0) / s2))
        if img.getpixel((px, py))[3] > 0:
            put(img, px, py, cm[ch])
    paint_outline(img, set(mask), cm)
    return img


def build_borer():
    return {
        "borer_casing_side": make_borer_casing_side(),
        "borer_casing_top": make_borer_casing_top(),
        "borer_casing_bottom": make_borer_casing_bottom(),
        "borer_casing_front": make_borer_casing_front(),
        "borer_core_front": make_borer_core_front(),
        "borer_core_side": make_borer_core_side(),
        "borer_core_top": make_borer_core_top(),
        "roadbed": make_roadbed(),
        "borer_drill_steel": make_drill(False),
        "borer_drill_tungsten": make_drill(True),
    }


# ============================================================================
# SECTION F — GUI panels (176x166 / 176x166 / 176x196), overlay arrows & flames
# ============================================================================
# Layout contract (all coordinates = pixel coordinates in the PNG, top-left = 0,0):
#   * item slots   : 18x18 vanilla recessed slot, menu coordinate (sx, sy) ->
#                    occupies pixels (sx-1 .. sx+16, sy-1 .. sy+16); item icon at (sx, sy).
#   * bar wells    : outer 1px frame inclusive [x0..x1] x [y0..y1] (11 wide, 57 tall);
#                    fillable interior = [x0+1..x1-1] x [y0+1..y1-1] (9 x 55).
#   * arrow base   : 30x16 (arc_furnace, press) at (112,38) / (80,38);
#                    22x12 (borer) at (68,22); overlay PNG has the same size at the same (x,y).
#   * flame overlay: arc_furnace_flame 14x14 drawn at (55,32) -> 12px wide flame at (56,32);
#                    borer_flame 10x12 drawn at (46,38).
# ============================================================================

GUI_BG = (198, 198, 198, 255)
GUI_WHITE = (255, 255, 255, 255)
GUI_DARK = (85, 85, 85, 255)
GUI_BLACK = (0, 0, 0, 255)
GUI_OUTER = (26, 27, 31, 255)
SLOT_FILL = (139, 139, 139, 255)
SLOT_DARK = (55, 55, 55, 255)
WELL_FRAME_DARK = (48, 48, 52, 255)
WELL_FRAME_LIGHT = (238, 238, 238, 255)
WELL_RIM = (14, 14, 18, 255)
WELL_FILL = (28, 28, 33, 255)
TICK_COL = (120, 120, 124, 255)


def gui_panel(w, h):
    """Opaque vanilla-style 176xH bevelled panel (industry baseline) on an opaque dark canvas."""
    img = Image.new("RGBA", (w, h), GUI_OUTER)
    bg, white, dark, black, out = GUI_BG, GUI_WHITE, GUI_DARK, GUI_BLACK, GUI_OUTER
    rect(img, 1, 1, w - 2, h - 2, bg)
    rect(img, 2, 0, w - 4, 0, black)
    rect(img, 3, h - 1, w - 3, h - 1, black)
    rect(img, 0, 2, 0, h - 4, black)
    rect(img, w - 1, 3, w - 1, h - 3, black)
    rect(img, 2, 1, w - 4, 1, white)
    rect(img, 1, 2, w - 4, 2, white)
    rect(img, 1, 2, 1, h - 4, white)
    rect(img, 2, 2, 2, h - 4, white)
    put(img, 3, 3, white)
    rect(img, 3, h - 3, w - 3, h - 3, dark)
    rect(img, 3, h - 2, w - 3, h - 2, dark)
    rect(img, w - 3, 3, w - 3, h - 3, dark)
    rect(img, w - 2, 3, w - 2, h - 3, dark)
    put(img, w - 4, h - 4, dark)
    put(img, 0, 0, out)
    put(img, 1, 0, out)
    put(img, 0, 1, out)
    put(img, 1, 1, black)
    put(img, w - 3, 0, out)
    put(img, w - 2, 0, out)
    put(img, w - 1, 0, out)
    put(img, w - 3, 1, black)
    put(img, w - 2, 1, out)
    put(img, w - 1, 1, out)
    put(img, w - 3, 2, bg)
    put(img, w - 2, 2, black)
    put(img, w - 1, 2, out)
    put(img, 0, h - 3, out)
    put(img, 1, h - 3, black)
    put(img, 2, h - 3, bg)
    put(img, 0, h - 2, out)
    put(img, 1, h - 2, out)
    put(img, 2, h - 2, black)
    put(img, 0, h - 1, out)
    put(img, 1, h - 1, out)
    put(img, 2, h - 1, out)
    put(img, w - 1, h - 2, out)
    put(img, w - 2, h - 2, black)
    put(img, w - 2, h - 1, out)
    put(img, w - 1, h - 1, out)
    return img


def gui_slot(img, sx, sy):
    """18x18 vanilla item slot at menu coordinate (sx, sy) -> pixels (sx-1..sx+16, sy-1..sy+16)."""
    x0, y0 = sx - 1, sy - 1
    rect(img, x0, y0, x0 + 17, y0 + 17, SLOT_FILL)
    rect(img, x0, y0, x0 + 16, y0, SLOT_DARK)
    rect(img, x0, y0, x0, y0 + 16, SLOT_DARK)
    rect(img, x0 + 1, y0 + 17, x0 + 17, y0 + 17, GUI_WHITE)
    rect(img, x0 + 17, y0 + 1, x0 + 17, y0 + 17, GUI_WHITE)


def gui_player_inventory(img, inv_y=84, hotbar_y=142):
    for row in range(3):
        for col in range(9):
            gui_slot(img, 8 + 18 * col, inv_y + 18 * row)
    for col in range(9):
        gui_slot(img, 8 + 18 * col, hotbar_y)


def gui_well(img, x0, y0, x1, y1):
    """Recessed vertical bar well; [x0..x1]x[y0..y1] inclusive = 1px frame + interior."""
    rect(img, x0, y0, x1, y0, WELL_FRAME_DARK)
    rect(img, x0, y0, x0, y1, WELL_FRAME_DARK)
    rect(img, x0, y1, x1, y1, WELL_FRAME_LIGHT)
    rect(img, x1, y0, x1, y1, WELL_FRAME_LIGHT)
    put(img, x0, y1, (170, 170, 172, 255))
    put(img, x1, y0, (170, 170, 172, 255))
    rect(img, x0 + 1, y0 + 1, x1 - 1, y1 - 1, WELL_FILL)
    rect(img, x0 + 1, y0 + 1, x1 - 1, y0 + 1, WELL_RIM)
    rect(img, x0 + 1, y0 + 1, x0 + 1, y1 - 1, WELL_RIM)


def gui_divider(img, x0, x1, y):
    rect(img, x0, y, x1, y, (158, 158, 160, 255))
    rect(img, x0, y + 1, x1, y + 1, (238, 238, 238, 255))


def gui_ticks(img, x, ys, col=TICK_COL, length=2):
    for y in ys:
        for i in range(length):
            put(img, x + i, y, col)


def gui_rivet(img, x, y):
    put(img, x, y, (182, 186, 192, 255))
    put(img, x + 1, y, (142, 146, 152, 255))
    put(img, x, y + 1, (142, 146, 152, 255))
    put(img, x + 1, y + 1, (88, 92, 98, 255))


# ---- tiny pictogram sprites (no letters/numbers anywhere) -------------------
DROP_ROWS = [
    "...oo..",
    "..oOOo.",
    "..oOYo.",
    ".oOYYOo",
    ".oOYWOo",
    ".oOYYOo",
    "..oOOo.",
    "...oo..",
]
DROP_CMAP_MOLTEN = {"o": "#8A4A1A", "O": "#F08A2A", "Y": "#FFD24A", "W": "#FFF6D0"}
DROP_CMAP_WATER = {"o": "#1F4E7A", "O": "#3B8FE0", "Y": "#9FD0FA", "W": "#EAF6FF"}
DROP_CMAP_BRASS = {"o": "#6B4A10", "O": "#D9A24A", "Y": "#FFD98A", "W": "#FFF2C4"}
BOLT_ROWS = [
    "...LL..",
    "..LwYL.",
    "..LwYL.",
    ".LwYL..",
    "LwwyLL.",
    ".LyywL.",
    "..LywL.",
    "..LwL..",
    "...L...",
]
BOLT_CMAP = {"L": "#6B5210", "w": "#FFF2A0", "Y": "#FFD24A", "y": "#FFE36A"}
INGOT_ROWS = [
    "...ooo...",
    "..oHHHo..",
    ".oHLLLMo.",
    ".oLLMMMo.",
    "oLLMMMMdo",
    "oMMMMdddo",
    ".ooooooo.",
]
INGOT_CMAP = {"o": "#3A3A40", "H": "#E4E9EE", "L": "#C0C6CD", "M": "#9AA1AA", "d": "#6F7780"}
CHEVRON_ROWS = [
    "..pp",
    ".pPp",
    "pPp.",
    "pPp.",
    ".pPp",
    "..pp",
]
CHEVRON_CMAP = {"p": "#F2C878", "P": "#C98F3A"}


def gui_dial(img, cx, cy, r=9, dark_face=False):
    """Round copper-bezelled gauge, centred on pixel (cx, cy)."""
    for y in range(cy - r - 1, cy + r + 2):
        for x in range(cx - r - 1, cx + r + 2):
            dx, dy = x - cx, y - cy
            d = math.hypot(dx, dy)
            if d > r + 0.35:
                continue
            lit = dx + dy
            if d > r - 2.1:
                if lit < -r * 0.55:
                    c = (242, 200, 120, 255)
                elif lit < 0:
                    c = (224, 160, 80, 255)
                elif lit < r * 0.55:
                    c = (201, 143, 58, 255)
                else:
                    c = (138, 84, 36, 255)
            elif d > r - 3.0:
                c = (58, 42, 26, 255) if not dark_face else (20, 22, 26, 255)
            else:
                if dark_face:
                    c = (52, 58, 66, 255) if lit < r * 0.2 else (38, 42, 48, 255)
                else:
                    c = (244, 236, 216, 255) if lit < 0 else (226, 214, 188, 255)
            put(img, x, y, c)


def gui_dial_ticks(img, cx, cy, r_in, dark_face=False):
    col = (150, 156, 164, 255) if dark_face else (90, 82, 64, 255)
    for k in range(8):
        ang = math.radians(k * 45.0)
        px = cx + int(round(r_in * math.cos(ang)))
        py = cy - int(round(r_in * math.sin(ang)))
        put(img, px, py, col)


def gui_gear_glyph(img, cx, cy, r=4.6, main=(231, 180, 90, 255), light=(255, 224, 160, 255),
                   dark=(138, 90, 32, 255), hole=(24, 22, 20, 255)):
    for y in range(cy - 7, cy + 8):
        for x in range(cx - 7, cx + 8):
            dx, dy = x - cx, y - cy
            d = math.hypot(dx, dy)
            ang = math.atan2(dy, dx)
            tooth = abs(math.sin(ang * 4.0 + 0.45)) > 0.42
            R = r + 1.3 if tooth else r
            if d > R or d < 0.9:
                continue
            if d < 1.9:
                c = light if dx + dy < 0 else main
            elif dx + dy < -1.2:
                c = light
            elif dx + dy > 1.6:
                c = dark
            else:
                c = main
            put(img, x, y, c)


def gui_pipe_v(img, x0, y0, x1, y1, w=4, cols=("#5A3418", "#E8A25C", "#C97A3C", "#8A4A1A")):
    """Vertical copper pipe: x0..x1 inclusive span, w px thick starting at x0."""
    for y in range(y0, y1 + 1):
        for i in range(w):
            put(img, x0 + i, y, cols[min(i, len(cols) - 1)])


# ---- progress arrow shapes & overlays ---------------------------------------
def _arrow_shape(w, h, shaft_top, shaft_bottom, head_x):
    """dict x -> (top, bottom) inclusive rows of a right-pointing arrow filling the w x h box."""
    cy = (h - 1) / 2.0
    half = (h - 1) / 2.0
    shape = {}
    for x in range(w):
        if x < head_x:
            shape[x] = (shaft_top, shaft_bottom)
        else:
            t = (x - head_x) / float(max(1, w - 1 - head_x))
            hh = half * (1.0 - 0.93 * t)
            top = int(math.floor(cy - hh + 0.5))
            bottom = int(math.floor(cy + hh + 0.5))
            shape[x] = (max(0, min(h - 1, top)), max(0, min(h - 1, bottom)))
    if w - 1 in shape:
        shape[w - 1] = (int(math.floor(cy)), int(math.ceil(cy)))
    return shape


ARROW_SPECS = {
    "arc": (30, 16, 4, 11, 13),
    "press": (30, 16, 4, 11, 13),
    "borer": (22, 12, 3, 8, 10),
}


def draw_arrow_slot(img, x0, y0, key):
    """Recessed gray arrow base silhouette filling the w x h box at (x0, y0)."""
    w, h, st, sb, hx = ARROW_SPECS[key]
    shape = _arrow_shape(w, h, st, sb, hx)
    cells = set((x, y) for x, (t, b) in shape.items() for y in range(t, b + 1))
    for (x, y) in cells:
        edge = any((x + dx, y + dy) not in cells for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        if edge:
            c = (62, 62, 66, 255)
        else:
            shadow = (x - 1, y) not in cells or (x, y - 1) not in cells
            light = (x + 1, y) not in cells or (x, y + 1) not in cells
            if shadow:
                c = (88, 88, 92, 255)
            elif light:
                c = (146, 146, 150, 255)
            else:
                c = (118, 118, 122, 255)
        put(img, x0 + x, y0 + y, c)


def make_arrow_overlay(key):
    """Transparent PNG with the coloured progress arrow (same box as the base slot)."""
    w, h, st, sb, hx = ARROW_SPECS[key]
    img = new_canvas(w, h)
    shape = _arrow_shape(w, h, st, sb, hx)
    cells = set((x, y) for x, (t, b) in shape.items() for y in range(t, b + 1))
    for (x, y) in cells:
        p = x / float(w - 1)
        if p < 0.5:
            col = mix("#D8701E", "#FF9A2E", p / 0.5)
        else:
            col = mix("#FF9A2E", "#FFE36A", (p - 0.5) / 0.5)
        t, b = shape[x]
        rel = (y - t) / float(max(1, b - t))
        if rel < 0.2:
            col = mix(col, "#FFF6CC", 0.62)
        elif rel > 0.82:
            col = mix(col, "#A8481A", 0.55)
        elif rel > 0.62:
            col = mix(col, "#C25C1C", 0.28)
        edge = any((x + dx, y + dy) not in cells for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        if edge:
            col = (128, 58, 16, 255)
        put(img, x, y, col)
    return img


FLAME_CMAP = {"r": "#D9481E", "o": "#FF8A3C", "y": "#FFD24A", "w": "#FFF6D0", "d": "#A8321A"}

ARC_FLAME_ROWS = [
    "..............",
    ".....o........",
    "....oyo.......",
    "....oyyo...o..",
    "...royyoor.o..",
    "...royyyooro..",
    "..rroyyyyoro..",
    "..rooyywyoor..",
    ".rrooyywyoor..",
    ".rooyywwyyoo..",
    ".rooyywwyyoo..",
    ".rooyywwyyyr..",
    ".rrooyywwyyr..",
    "..rrooyyyoor..",
]
BORER_FLAME_ROWS = [
    "....o.....",
    "...oyo....",
    "...oyyo..o",
    "..royyooro",
    "..royywooo",
    ".rroyywyyo",
    ".rooyywwyo",
    ".rooyywwyo",
    ".rooyywwyr",
    ".rroyywyyr",
    "..rrooyyor",
    "..rroyyoor",
]


def make_flame_overlay(rows):
    h = len(rows)
    w = len(rows[0])
    img = new_canvas(w, h)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                put(img, x, y, FLAME_CMAP[ch])
    return img


# ---- decorative plates ------------------------------------------------------
def gui_vent_plate(img, x0, y0, x1, y1, slats=5):
    """Riveted dark steel cooling-vent plate."""
    rect(img, x0, y0, x1, y1, (54, 56, 60, 255))
    rect(img, x0 + 1, y0 + 1, x1 - 1, y1 - 1, (86, 90, 96, 255))
    rect(img, x0 + 1, y0 + 1, x1 - 1, y0 + 1, (118, 122, 128, 255))
    rect(img, x0 + 1, y0 + 1, x0 + 1, y1 - 1, (118, 122, 128, 255))
    rect(img, x0 + 1, y1 - 1, x1 - 1, y1 - 1, (66, 68, 72, 255))
    rect(img, x1 - 1, y0 + 1, x1 - 1, y1 - 1, (66, 68, 72, 255))
    gui_rivet(img, x0 + 3, y0 + 3)
    gui_rivet(img, x1 - 4, y0 + 3)
    gui_rivet(img, x0 + 3, y1 - 4)
    gui_rivet(img, x1 - 4, y1 - 4)
    # vertical slats
    inner_x0, inner_x1 = x0 + 5, x1 - 5
    inner_y0, inner_y1 = y0 + 5, y1 - 5
    span = inner_x1 - inner_x0 + 1
    step = 4
    for k in range(slats):
        sx = inner_x0 + k * step
        if sx + 1 > inner_x1:
            break
        rect(img, sx, inner_y0, sx + 1, inner_y1, (30, 32, 36, 255))
        rect(img, sx, inner_y0, sx, inner_y0, (18, 18, 22, 255))
        put(img, sx + 2, inner_y0, (104, 108, 114, 255))


def gui_gauge_face(img, cx, cy, kind):
    """Draw the needle / bolt / gear inside an already drawn dial."""
    if kind == "bolt":
        stamp(img, BOLT_ROWS, BOLT_CMAP, x0=cx - 3, y0=cy - 4)
    elif kind == "gear":
        gui_gear_glyph(img, cx, cy, r=4.4)
    else:
        # pressure needle pointing up-right + pivot
        px, py = cx, cy
        for i in range(1, 6):
            nx = cx + int(round(0.62 * i))
            ny = cy - int(round(0.78 * i))
            put(img, nx, ny, (192, 57, 43, 255) if i < 5 else (120, 30, 24, 255))
            if i <= 2:
                put(img, nx + 1, ny, (224, 90, 70, 255))
        put(img, cx, cy, (58, 42, 26, 255))
        put(img, cx + 1, cy, (58, 42, 26, 255))
        put(img, cx, cy + 1, (58, 42, 26, 255))
        put(img, cx + 1, cy + 1, (58, 42, 26, 255))
        put(img, cx, cy - 1, (242, 200, 120, 255))


# ---- GUI builders ------------------------------------------------------------
def make_gui_arc():
    img = gui_panel(176, 166)
    # Title row y=6..15 stays clean for the menu title text at (8,6) (any length up to
    # the ingot icon at x=121).  Bar pictograms sit beside the well tops, below y=17:
    # molten drop just left of the liquid bar, bolt just right of the EU bar, ingot
    # (output hint) above the progress arrow.
    stamp(img, DROP_ROWS, DROP_CMAP_MOLTEN, x0=69, y0=20)
    stamp(img, BOLT_ROWS, BOLT_CMAP, x0=110, y0=18)
    stamp(img, INGOT_ROWS, INGOT_CMAP, x0=121, y0=8)
    # fuel slot (56,53); flame overlay goes to (55,32)/(56,32) 12x14
    gui_slot(img, 56, 53)
    # small burner bar beneath the flame overlay
    rect(img, 56, 46, 67, 47, (112, 112, 116, 255))
    rect(img, 57, 45, 66, 45, (150, 150, 154, 255))
    rect(img, 56, 48, 67, 48, (74, 74, 78, 255))
    put(img, 56, 46, (150, 150, 154, 255))
    put(img, 67, 46, (78, 78, 82, 255))
    # liquid bar, EU bar, progress arrow base
    gui_well(img, 80, 17, 90, 73)
    gui_well(img, 96, 17, 106, 73)
    draw_arrow_slot(img, 112, 38, "arc")
    # scale ticks beside the two bars
    ticks = [18, 27, 36, 45, 54, 63, 72]
    gui_ticks(img, 76, ticks)
    gui_ticks(img, 108, ticks)
    # right column: cooling vent, copper feed pipe, arc-voltage dial
    gui_vent_plate(img, 148, 19, 168, 38, slats=4)
    gui_pipe_v(img, 157, 39, 159, 46, w=3, cols=("#6B3A18", "#E8A25C", "#B86A30"))
    gui_dial(img, 158, 56, r=10, dark_face=True)
    gui_dial_ticks(img, 158, 56, 6.2, dark_face=True)
    gui_gauge_face(img, 158, 56, "bolt")
    # player inventory + hotbar
    gui_player_inventory(img, 84, 142)
    gui_divider(img, 8, 168, 77)
    return img


def make_gui_press():
    img = gui_panel(176, 166)
    # left column: hydraulic copper pipe with flanges and a valve wheel
    gui_pipe_v(img, 12, 17, 15, 73, w=4)
    for fy in (19, 42, 65):
        rect(img, 9, fy, 18, fy + 3, (58, 36, 18, 255))
        rect(img, 10, fy + 1, 17, fy + 2, (201, 143, 58, 255))
        rect(img, 10, fy + 1, 17, fy + 1, (242, 200, 120, 255))
        put(img, 11, fy + 2, (138, 84, 36, 255))
        put(img, 16, fy + 2, (138, 84, 36, 255))
    # valve wheel: copper ring with 4 spokes, centred (14, 32)
    for dy in range(-6, 7):
        for dx in range(-6, 7):
            d = math.hypot(dx, dy)
            if 4.4 <= d <= 5.9:
                put(img, 14 + dx, 32 + dy, (242, 200, 120, 255) if dx + dy < 0 else ((201, 143, 58, 255) if dx + dy < 3 else (138, 84, 36, 255)))
            elif d <= 4.4 and (dx == 0 or dy == 0 or abs(dx) == abs(dy)):
                put(img, 14 + dx, 32 + dy, (201, 143, 58, 255))
    put(img, 14, 32, (58, 36, 18, 255))
    put(img, 13, 31, (242, 200, 120, 255))
    # three bar wells: molten metal / water / EU
    gui_well(img, 26, 17, 36, 73)
    gui_well(img, 44, 17, 54, 73)
    gui_well(img, 62, 17, 72, 73)
    draw_arrow_slot(img, 80, 38, "press")
    gui_ticks(img, 38, [18, 27, 36, 45, 54, 63, 72])
    gui_ticks(img, 56, [18, 27, 36, 45, 54, 63, 72])
    gui_ticks(img, 74, [18, 27, 36, 45, 54, 63, 72])
    # mold display cell (118,17) framed with brass corner clamps, output slot (118,45)
    gui_slot(img, 118, 17)
    gui_slot(img, 118, 45)
    for (bx, by) in ((116, 15), (117, 15), (116, 16), (135, 15), (136, 15), (136, 16),
                     (116, 34), (117, 34), (116, 35), (136, 34), (136, 35), (135, 35)):
        put(img, bx, by, (201, 143, 58, 255))
    put(img, 117, 15, (242, 200, 120, 255))
    put(img, 116, 16, (242, 200, 120, 255))
    put(img, 136, 16, (242, 200, 120, 255))
    # right column: hydraulic pressure gauge + riveted brass nameplate
    gui_dial(img, 154, 30, r=10, dark_face=False)
    gui_dial_ticks(img, 154, 30, 6.2, dark_face=False)
    gui_gauge_face(img, 154, 30, "needle")
    rect(img, 140, 43, 168, 49, (58, 36, 18, 255))
    rect(img, 141, 44, 167, 48, (201, 143, 58, 255))
    rect(img, 141, 44, 167, 44, (242, 200, 120, 255))
    rect(img, 141, 48, 167, 48, (138, 84, 36, 255))
    for rx in (144, 151, 154, 157, 164):
        put(img, rx, 46, (90, 54, 22, 255))
        put(img, rx + 1, 46, (242, 200, 120, 255))
    gui_rivet(img, 142, 45)
    gui_rivet(img, 165, 45)
    # player inventory + hotbar
    gui_player_inventory(img, 84, 142)
    gui_divider(img, 8, 168, 77)
    return img


def make_gui_borer():
    img = gui_panel(176, 196)
    # top row: drill slot (20,18), fuel slot (44,18), arrow base (68,22) 22x12,
    # rail slot (96,18), roadbed slot (120,18)
    gui_slot(img, 20, 18)
    gui_slot(img, 44, 18)
    draw_arrow_slot(img, 68, 22, "borer")
    gui_slot(img, 96, 18)
    gui_slot(img, 120, 18)
    # tiny brass chevrons above the arrow (machine routing motif)
    for k in range(3):
        stamp(img, CHEVRON_ROWS, CHEVRON_CMAP, x0=72 + k * 5, y0=9)
    # right emblem dial: brass gear in a copper-bezelled dark housing
    gui_dial(img, 157, 27, r=9, dark_face=True)
    gui_dial_ticks(img, 157, 27, 5.4, dark_face=True)
    gui_gauge_face(img, 157, 27, "gear")
    # storage 3x9 at y = 48 / 66 / 84, player inventory 112 / 130 / 148, hotbar 170
    for row in range(3):
        for col in range(9):
            gui_slot(img, 8 + 18 * col, 48 + 18 * row)
    gui_player_inventory(img, 112, 170)
    gui_divider(img, 8, 168, 105)
    return img


def build_overlays():
    return {
        "arc_furnace_arrow": make_arrow_overlay("arc"),
        "arc_furnace_flame": make_flame_overlay(ARC_FLAME_ROWS),
        "press_arrow": make_arrow_overlay("press"),
        "borer_arrow": make_arrow_overlay("borer"),
        "borer_flame": make_flame_overlay(BORER_FLAME_ROWS),
    }


def build_guis():
    return {
        "arc_furnace": make_gui_arc(),
        "press": make_gui_press(),
        "borer": make_gui_borer(),
    }


# ===========================================================================
# SECTION G — Section table, writers, preview sheets, main()
# ===========================================================================


def section_images(key):
    """Return {name: RGBA image} for one asset section (names == PNG basenames)."""
    if key == "ores":
        return build_ores()
    if key == "fluids":
        return build_fluids()
    if key == "buckets":
        return build_buckets()
    if key == "arc":
        return build_arc_furnace()
    if key == "press":
        return build_press()
    if key == "products":
        return build_products()
    if key == "molds":
        return build_molds()
    if key == "borer":
        return dict((k, v) for k, v in build_borer().items() if not k.startswith("borer_drill"))
    if key == "borer_items":
        b = build_borer()
        return {
            "borer_drill_steel": b["borer_drill_steel"],
            "borer_drill_tungsten": b["borer_drill_tungsten"],
            "prospector": make_prospector(),
        }
    if key == "gui":
        return build_guis()
    if key == "overlays":
        return build_overlays()
    raise KeyError("unknown section: %s" % key)


# Ordered manifest: (section key, human title, output folder, required?)
#   folder: "block" | "item" | "gui" (textures/gui/container)
#   17 + 6 + 3 + 14 + 16 + 9 + 6 + 8 + 3 + 3 = 85 required PNGs, + 5 optional overlays.
SECTION_SPEC = [
    ("ores", "矿脉方块（17 张）", "block", True),
    ("fluids", "熔融金属流体（6 张）", "block", True),
    ("buckets", "熔融金属桶（3 张）", "item", True),
    ("arc", "电弧冶炼炉方块（14 张）", "block", True),
    ("press", "冲压机 + 高温管道（16 张）", "block", True),
    ("products", "冲压产物：板/棒/齿轮（9 张）", "item", True),
    ("molds", "模具（6 张）", "item", True),
    ("borer", "掘进采矿机方块（8 张）", "block", True),
    ("borer_items", "钻头 + 勘探锤（3 张）", "item", True),
    ("gui", "容器 GUI（3 张）", "gui", True),
    ("overlays", "可选 GUI overlay（5 张）", "overlay", False),
]

FOLDER_DIR = {
    "block": TEX_BLOCK,
    "item": TEX_ITEM,
    "gui": TEX_GUI,
    "overlay": TEX_GUI,
}


def target_path(folder, name):
    return os.path.join(FOLDER_DIR[folder], name + ".png")


def write_png(img, path):
    """Atomic-ish deterministic PNG write (no timestamps/Pillow metadata in file)."""
    ensure_dir(os.path.dirname(path))
    tmp = path + ".tmp"
    img.save(tmp, format="PNG")
    os.replace(tmp, path)
    return path


def _entries(section_keys, limit=None):
    out = []
    for key in section_keys:
        for name, img in section_images(key).items():
            out.append((name, img))
    return out[:limit] if limit else out


def gui_with_overlays(name, gui, ov):
    """Preview-only demo of how the GUI code stacks the optional overlays."""
    img = gui.copy()
    if name == "arc_furnace":
        img.alpha_composite(ov["arc_furnace_flame"], (55, 32))
        img.alpha_composite(ov["arc_furnace_arrow"], (112, 38))
    elif name == "press":
        img.alpha_composite(ov["press_arrow"], (80, 38))
    elif name == "borer":
        img.alpha_composite(ov["borer_flame"], (46, 38))
        img.alpha_composite(ov["borer_arrow"], (68, 22))
    return img


def build_preview_sheets():
    """Write all enlarged contact sheets into build/previews. Returns list of paths."""
    ensure_dir(PREVIEWS_DIR)
    ov = build_overlays()
    guis = build_guis()
    written = []

    def sheet(fname, title, subtitle, entries, scale=8, cols=6, cell_w=None, cell_h=None, tile2x2=False):
        path = os.path.join(PREVIEWS_DIR, fname)
        grid_preview(entries, path, title, scale=scale, cols=cols, cell_w=cell_w, cell_h=cell_h,
                     subtitle=subtitle, tile2x2=tile2x2)
        written.append(path)

    def sub(scale, extra="checkerboard = transparency"):
        return "%dx nearest-neighbour upscale, %s" % (scale, extra)

    sheet("preview_01_ores.png", "矿脉方块 17 张 · ores", sub(10), _entries(["ores"]), scale=10, cols=6)
    sheet("preview_02_fluids_buckets.png", "熔融金属流体 6 张 + 桶 3 张",
          sub(8), _entries(["fluids", "buckets"]), scale=8, cols=6)
    sheet("preview_03_arc_furnace.png", "电弧冶炼炉方块 14 张",
          sub(8), _entries(["arc"]), scale=8, cols=5)
    sheet("preview_04_press_hotpipe.png", "冲压机 + 高温管道 16 张",
          sub(8), _entries(["press"]), scale=8, cols=6)
    sheet("preview_05_products_molds.png", "冲压产物 9 张 + 模具 6 张",
          sub(8), _entries(["products", "molds"]), scale=8, cols=6)
    sheet("preview_06_borer_drills_prospector.png", "掘进机方块 8 张 + 钻头 2 张 + 勘探锤 1 张",
          sub(8), _entries(["borer", "borer_items"]), scale=8, cols=6)
    sheet("preview_07_guis.png", "容器 GUI 3 张 · 原尺寸 176x166 / 176x166 / 176x196（4x）",
          "4x nearest-neighbour upscale; no text baked into textures; slots/wells at contract coordinates",
          list(guis.items()), scale=4, cols=1, cell_w=772)
    full = [(("arc_furnace + overlays" if k == "arc_furnace" else k + " + overlays"),
             gui_with_overlays(k, v, ov)) for k, v in guis.items()]
    sheet("preview_08_guis_with_overlays.png", "GUI + 可选 overlay 叠加示意（4x，仅预览用）",
          "4x nearest-neighbour upscale; flame/arrow/burner painted by the menu code, NOT baked into the base GUI textures",
          full, scale=4, cols=1, cell_w=772)
    sheet("preview_09_overlays.png", "可选 overlay 5 张（8x）",
          sub(8) + " · arc_furnace_arrow 30x16 · arc_furnace_flame 14x14 · press_arrow 30x16 · borer_arrow 22x12 · borer_flame 10x12",
          _entries(["overlays"]), scale=8, cols=5, cell_w=200, cell_h=176)
    sheet("preview_10_tiling_2x2.png", "方块贴图 2x2 平铺检查（5x）",
          sub(5, "2x2 tiling of cube_all textures / wall / electrode / pipe / fluids"),
          _entries(["ores", "fluids", "arc", "press", "borer"]), scale=5, cols=7, cell_w=196, cell_h=200,
          tile2x2=True)
    return written


def generate(write_previews=True, only=None, verbose=True):
    """Generate every required asset (+ optional overlays). Returns (written, previews)."""
    written = []
    total_required = 0
    total_optional = 0
    for key, title, folder, required in SECTION_SPEC:
        if only and key not in only:
            continue
        images = section_images(key)
        for name, img in images.items():
            written.append(write_png(img, target_path(folder, name)))
            if required:
                total_required += 1
            else:
                total_optional += 1
    previews = build_preview_sheets() if write_previews else []
    if verbose:
        print("mineralindustry art: wrote %d required + %d optional PNG" % (total_required, total_optional))
        if previews:
            print("previews: %d sheets -> %s" % (len(previews), PREVIEWS_DIR))
    return written, previews


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    write_previews = "--no-previews" not in argv
    only = None
    if "--only" in argv:
        idx = argv.index("--only")
        if idx + 1 >= len(argv):
            sys.exit("--only needs a comma separated section list (see --list)")
        only = [s.strip() for s in argv[idx + 1].split(",") if s.strip()]
        known = set(k for k, _, _, _ in SECTION_SPEC)
        bad = [s for s in only if s not in known]
        if bad:
            sys.exit("unknown section(s): %s (known: %s)" % (", ".join(bad), ", ".join(k for k, _, _, _ in SECTION_SPEC)))
    if "--list" in argv:
        for key, title, folder, required in SECTION_SPEC:
            names = list(section_images(key).keys())
            print("[%s] %s -> textures/%s (%d)" % (key, title, folder, len(names)))
            for n in names:
                print("    %s.png" % n)
        return 0
    generate(write_previews=write_previews, only=only)
    return 0


if __name__ == "__main__":
    sys.exit(main())
