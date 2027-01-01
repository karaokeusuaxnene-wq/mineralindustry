#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Self-check for the 'mineralindustry' art deliverables (pure stdlib + Pillow).

The checker is independent of gen_art.py's internals: it reads the PNG files under
src/main/resources/assets/mineralindustry/textures and validates the contract that
README_assets.md documents:

  * inventory: the 85 required PNGs (+ 5 optional overlays) exist, no strays, no
    duplicate images;
  * dimensions: 16x16 textures, 176x166 / 176x166 / 176x196 GUIs, overlay sizes;
  * alpha rules: opaque block textures, semi-transparent furnace wall, crisp
    transparent-background item icons with a 1px transparent margin (no big cubes);
  * GUI coordinates: every slot box at its menu coordinate, bar wells at their
    exact pixel bounds, progress-arrow base grooves, overlay silhouettes, and
    text-free zones (title / status) that must stay plain panel grey;
  * deliverables: preview sheets and README_assets.md covering every file.

Usage:
    python tools/check_art.py                  # static checks
    python tools/check_art.py --idempotence    # + regenerate and compare sha256
    python tools/check_art.py --verbose        # list every passed check too

Exit code 0 = all checks passed.
"""

import hashlib
import math
import os
import sys

from PIL import Image

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PROJECT_DIR = os.path.dirname(SCRIPT_DIR)
TEX_ROOT = os.path.join(PROJECT_DIR, "src", "main", "resources", "assets", "mineralindustry", "textures")
DIRS = {
    "block": os.path.join(TEX_ROOT, "block"),
    "item": os.path.join(TEX_ROOT, "item"),
    "gui": os.path.join(TEX_ROOT, "gui", "container"),
}
PREVIEWS_DIR = os.path.join(PROJECT_DIR, "build", "previews")
README_PATH = os.path.join(PROJECT_DIR, "README_assets.md")

# ---------------------------------------------------------------------------
# Manifest (names == PNG basenames, lowercase + underscores)
# ---------------------------------------------------------------------------
ORE_NAMES = [
    "iron_ore_poor", "iron_ore_limonite", "iron_ore_hematite", "iron_ore_magnetite",
    "copper_ore_malachite", "copper_ore_chalcopyrite", "copper_ore_chalcocite", "copper_ore_cuprite",
    "gold_ore_placer", "gold_ore_electrum", "gold_ore_calaverite", "gold_ore_native",
    "coal_ore_lignite", "coal_ore_bituminous", "coal_ore_anthracite", "coal_ore_coking",
    "pyrite_ore",
]
FLUID_NAMES = [
    "molten_iron_still", "molten_iron_flow",
    "molten_copper_still", "molten_copper_flow",
    "molten_gold_still", "molten_gold_flow",
]
BUCKET_NAMES = ["molten_iron_bucket", "molten_copper_bucket", "molten_gold_bucket"]
ARC_NAMES = [
    "arc_furnace_base_side", "arc_furnace_base_top", "arc_furnace_base_bottom", "arc_furnace_wall",
    "arc_furnace_arc_front", "arc_furnace_arc_side", "arc_furnace_arc_top",
    "arc_furnace_input_front", "arc_furnace_input_side",
    "arc_furnace_output_front", "arc_furnace_output_side",
    "arc_furnace_power_front", "arc_furnace_power_side", "arc_furnace_electrode",
]
PRESS_NAMES = [
    "press_casing_side", "press_casing_top", "press_casing_bottom",
    "press_power_front", "press_power_side", "press_power_top",
    "press_launder_side", "press_launder_top", "press_launder_bottom",
    "press_water_front", "press_water_side", "press_water_top",
    "press_mold_front", "press_mold_side", "press_mold_top", "hot_pipe",
]
PRODUCT_NAMES = [
    "iron_plate", "iron_rod", "iron_gear",
    "copper_plate", "copper_rod", "copper_gear",
    "gold_plate", "gold_rod", "gold_gear",
]
MOLD_NAMES = ["mold_base", "mold_ingot", "mold_block", "mold_plate", "mold_rod", "mold_gear"]
BORER_BLOCK_NAMES = [
    "borer_casing_side", "borer_casing_top", "borer_casing_bottom", "borer_casing_front",
    "borer_core_front", "borer_core_side", "borer_core_top", "roadbed",
]
BORER_ITEM_NAMES = ["borer_drill_steel", "borer_drill_tungsten", "prospector"]
GUI_NAMES = ["arc_furnace", "press", "borer"]
GUI_SIZES = {"arc_furnace": (176, 166), "press": (176, 166), "borer": (176, 196)}
OPTIONAL_NAMES = ["arc_furnace_arrow", "arc_furnace_flame", "press_arrow", "borer_arrow", "borer_flame"]
OPTIONAL_SIZES = {
    "arc_furnace_arrow": (30, 16), "arc_furnace_flame": (14, 14), "press_arrow": (30, 16),
    "borer_arrow": (22, 12), "borer_flame": (10, 12),
}

GROUPS = [
    ("ores", "block", ORE_NAMES),
    ("fluids", "block", FLUID_NAMES),
    ("buckets", "item", BUCKET_NAMES),
    ("arc", "block", ARC_NAMES),
    ("press", "block", PRESS_NAMES),
    ("products", "item", PRODUCT_NAMES),
    ("molds", "item", MOLD_NAMES),
    ("borer", "block", BORER_BLOCK_NAMES),
    ("borer_items", "item", BORER_ITEM_NAMES),
]
REQUIRED = [(folder, name) for _, folder, names in GROUPS for name in names] + [("gui", n) for n in GUI_NAMES]
# 17 + 6 + 3 + 14 + 16 + 9 + 6 + 8 + 3 + 3 = 85
assert len(REQUIRED) == 85, len(REQUIRED)

# ---------------------------------------------------------------------------
# GUI contract constants (see README_assets.md)
# ---------------------------------------------------------------------------
BG = (198, 198, 198, 255)
SLOT_FILL = (139, 139, 139, 255)
SLOT_DARK = (55, 55, 55, 255)
WHITE = (255, 255, 255, 255)
WELL_FRAME_DARK = (48, 48, 52, 255)
WELL_FRAME_LIGHT = (238, 238, 238, 255)
WELL_RIM = (14, 14, 18, 255)
WELL_FILL = (28, 28, 33, 255)
WELL_CORNER = (170, 170, 172, 255)
ARROW_SHADES = {
    (62, 62, 66, 255), (88, 88, 92, 255), (118, 118, 122, 255), (146, 146, 150, 255),
}

# progress-arrow geometry: (w, h, shaft_top, shaft_bottom, head_x)
ARROW_PARAMS = {
    "arc": (30, 16, 4, 11, 13),
    "press": (30, 16, 4, 11, 13),
    "borer": (22, 12, 3, 8, 10),
}


def inv_slots(inv_y, hotbar_y):
    slots = [(8 + 18 * c, inv_y + 18 * r) for r in range(3) for c in range(9)]
    slots += [(8 + 18 * c, hotbar_y) for c in range(9)]
    return slots


GUI_SPECS = {
    "arc_furnace": {
        "size": (176, 166),
        "slots": [(56, 53)] + inv_slots(84, 142),
        "wells": [(80, 17, 90, 73), (96, 17, 106, 73)],
        "arrow": ("arc", 112, 38),
        "clean": [
            # title band (menu title text is drawn at (8,6) by code)
            (8, 6, 119, 15),
            # left free area
            (8, 18, 54, 76),
            # flame overlay reservation between fuel slot and wells
            (56, 32, 67, 44),
        ],
        "guard": [],
    },
    "press": {
        "size": (176, 166),
        "slots": [(118, 17), (118, 45)] + inv_slots(84, 142),
        "wells": [(26, 17, 36, 73), (44, 17, 54, 73), (62, 17, 72, 73)],
        "arrow": ("press", 80, 38),
        "clean": [
            (8, 6, 168, 14),          # title band (brass title underline occupies y=15..16)
            (80, 54, 116, 57),        # gap under the progress arrow above the status line
            (135, 54, 167, 57),       # same gap, right of the output slot box
            (80, 58, 116, 67),        # status text zone left of the output slot
            (117, 62, 134, 67),       # status zone under the output slot box (slot ends at y=61)
            (135, 58, 167, 67),       # status text zone right of the output slot
        ],
        "guard": [],
    },
    "borer": {
        "size": (176, 196),
        "slots": [(20, 18), (44, 18), (96, 18), (120, 18)]
        + [(8 + 18 * c, 48 + 18 * r) for r in range(3) for c in range(9)]
        + inv_slots(112, 170),
        "wells": [],
        "arrow": ("borer", 68, 22),
        "clean": [
            (8, 6, 69, 15),           # title band (decorative chevrons start at x=72)
            (8, 36, 140, 37),         # gap row between top slots and status line
            (8, 38, 167, 46),         # status text band incl. flame overlay reservation
        ],
        "guard": [],
    },
}


def arrow_shape(w, h, shaft_top, shaft_bottom, head_x):
    """dict x -> (top, bottom) inclusive rows, right-pointing arrow inside w x h."""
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
    shape[w - 1] = (int(math.floor(cy)), int(math.ceil(cy)))
    return shape


def arrow_cells(key):
    w, h, st, sb, hx = ARROW_PARAMS[key]
    shape = arrow_shape(w, h, st, sb, hx)
    return set((x, y) for x, (t, b) in shape.items() for y in range(t, b + 1))


# ---------------------------------------------------------------------------
# Tiny reporting framework
# ---------------------------------------------------------------------------


class Checker:
    def __init__(self, verbose=False):
        self.verbose = verbose
        self.sections = []
        self.cur = None

    def section(self, title):
        self.cur = {"title": title, "checks": 0, "fails": [], "notes": []}
        self.sections.append(self.cur)

    def ok(self, cond, label, detail=""):
        self.cur["checks"] += 1
        if not cond:
            self.cur["fails"].append(label + ((" :: " + str(detail)) if detail else ""))
        elif self.verbose:
            print("    ok  " + label)
        return bool(cond)

    def note(self, text):
        self.cur["notes"].append(text)
        if self.verbose:
            print("    --  " + text)

    def fail(self, label, detail=""):
        self.ok(False, label, detail)

    def report(self):
        total_checks = 0
        total_fails = 0
        print("=" * 78)
        print("mineralindustry art self-check")
        print("=" * 78)
        for sec in self.sections:
            n = sec["checks"]
            f = len(sec["fails"])
            total_checks += n
            total_fails += f
            status = "PASS" if f == 0 else "FAIL"
            print("[%s] %-58s %4d checks, %d failed" % (status, sec["title"], n, f))
            for note in sec["notes"]:
                print("        note: " + note)
            for msg in sec["fails"][:40]:
                print("        FAIL: " + msg)
            if len(sec["fails"]) > 40:
                print("        ... %d more failures" % (len(sec["fails"]) - 40))
        print("-" * 78)
        print("TOTAL: %d checks, %d failed -> %s" % (total_checks, total_fails, "ALL PASS" if total_fails == 0 else "FAILURES"))
        return total_fails


def load(path):
    im = Image.open(path)
    im.load()
    return im


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


# ---------------------------------------------------------------------------
# Checks
# ---------------------------------------------------------------------------


def check_inventory(c):
    c.section("1. Inventory / naming / readability")
    all_expected = {}
    for folder, name in REQUIRED:
        all_expected[(folder, name)] = True
    for name in OPTIONAL_NAMES:
        all_expected[("gui", name)] = False
    for folder in ("block", "item", "gui"):
        d = DIRS[folder]
        if not c.ok(os.path.isdir(d), "directory exists: textures/" + folder, d):
            continue
        present = sorted(f for f in os.listdir(d) if f.lower().endswith(".png"))
        present_names = set(f[:-4] for f in present)
        for (fo, name), required in all_expected.items():
            if fo != folder:
                continue
            path = os.path.join(d, name + ".png")
            if not c.ok(os.path.isfile(path), "exists %s/%s.png" % (folder, name)):
                continue
            try:
                im = load(path)
                c.ok(True, "readable %s.png" % name)
            except Exception as exc:  # pragma: no cover - defensive
                c.fail("readable %s.png" % name, repr(exc))
        allowed = set(n for (fo, n) in all_expected if fo == folder)
        strays = sorted(present_names - allowed)
        c.ok(not strays, "no stray PNGs in textures/%s" % folder, strays)
        # every expected basename must be lowercase + underscores
        bad_case = [n for n in present_names if n != n.lower() or " " in n or "-" in n]
        c.ok(not bad_case, "lowercase_underscore names in textures/%s" % folder, bad_case)
    # counts per group
    counts = [
        ("ores", 17), ("fluids", 6), ("buckets", 3), ("arc", 14), ("press", 16),
        ("products", 9), ("molds", 6), ("borer", 8), ("borer_items", 3), ("gui", 3),
    ]
    c.ok(len(REQUIRED) == 85, "required manifest has 85 entries", len(REQUIRED))
    present_required = sum(1 for folder, name in REQUIRED if os.path.isfile(os.path.join(DIRS[folder], name + ".png")))
    c.ok(present_required == 85, "85 required PNGs present", present_required)
    present_opt = sum(1 for n in OPTIONAL_NAMES if os.path.isfile(os.path.join(DIRS["gui"], n + ".png")))
    c.note("required present: %d/85   optional overlays present: %d/%d" % (present_required, present_opt, len(OPTIONAL_NAMES)))
    return counts


def check_dimensions_and_alpha(c):
    c.section("2. Dimensions / format / alpha rules")
    hashes = {}
    for folder, name in REQUIRED:
        path = os.path.join(DIRS[folder], name + ".png")
        if not os.path.isfile(path):
            continue
        im = load(path)
        hashes[name] = sha256_file(path)
        if folder == "gui":
            exp = GUI_SIZES[name]
            c.ok(im.size == exp, "%s size %s" % (name, exp), im.size)
            c.ok(im.mode == "RGBA", "%s is RGBA" % name, im.mode)
            continue
        c.ok(im.size == (16, 16), "%s is 16x16" % name, im.size)
        c.ok(im.mode == "RGBA", "%s is RGBA" % name, im.mode)
        px = im.convert("RGBA").load()
        alphas = set(px[x, y][3] for y in range(16) for x in range(16))
        if folder == "block":
            if name == "arc_furnace_wall":
                ring = [px[x, y][3] for x in range(16) for y in (0, 15)] + [px[x, y][3] for y in range(16) for x in (0, 15)]
                c.ok(min(ring) == 255, "arc_furnace_wall frame ring fully opaque")
                semi = sum(1 for y in range(16) for x in range(16) if px[x, y][3] < 255)
                c.ok(semi >= 100, "arc_furnace_wall has translucent glass (alpha<255)", semi)
                c.ok(any(px[x, y][3] < 160 for y in range(16) for x in range(16)), "arc_furnace_wall glass is clearly see-through (alpha<160)")
            else:
                c.ok(alphas == {255}, "block %s fully opaque" % name, sorted(alphas))
        else:
            c.ok(alphas <= {0, 255}, "item %s has crisp alpha (no AA)" % name, sorted(alphas))
            ring = max([px[x, 0][3] for x in range(16)] + [px[x, 15][3] for x in range(16)]
                       + [px[0, y][3] for y in range(16)] + [px[15, y][3] for y in range(16)])
            c.ok(ring == 0, "item %s keeps 1px transparent margin (border alpha 0)" % name, ring)
            op = [(x, y) for y in range(16) for x in range(16) if px[x, y][3] > 0]
            xs = [p[0] for p in op]
            ys = [p[1] for p in op]
            c.ok(len(op) >= 40, "item %s has substantial artwork (>=40 opaque px)" % name, len(op))
            c.ok(len(op) <= int(256 * 0.70), "item %s is not a big filled square (<=70%% canvas)" % name, len(op))
            c.ok((min(xs), min(ys), max(xs), max(ys)) != (0, 0, 15, 15), "item %s bbox not pinned to canvas edges" % name)
        # palette richness sanity: hand-pixelled surfaces use several shades
        colors = set(px[x, y] for y in range(16) for x in range(16))
        c.ok(len(colors) >= 6, "%s shade richness (>=6 distinct RGBA values)" % name, len(colors))
    # no duplicated artwork across the 85 required files
    by_hash = {}
    for name, h in hashes.items():
        by_hash.setdefault(h, []).append(name)
    dups = [v for v in by_hash.values() if len(v) > 1]
    c.ok(not dups, "all 85 required PNGs are distinct images (no copy-paste)", dups)
    # optional overlays
    for name in OPTIONAL_NAMES:
        path = os.path.join(DIRS["gui"], name + ".png")
        if not c.ok(os.path.isfile(path), "optional overlay exists: %s.png" % name):
            continue
        im = load(path)
        c.ok(im.size == OPTIONAL_SIZES[name], "overlay %s size %s" % (name, OPTIONAL_SIZES[name]), im.size)
        px = im.load()
        alphas = set(px[x, y][3] for y in range(im.height) for x in range(im.width))
        c.ok(alphas <= {0, 255}, "overlay %s alpha is crisp {0,255}" % name, sorted(alphas))


def _slot_error(px, sx, sy):
    x0, y0 = sx - 1, sy - 1
    for dy in range(18):
        for dx in range(18):
            x, y = x0 + dx, y0 + dy
            if (dy == 0 and dx <= 16) or (dx == 0 and dy <= 16):
                exp = SLOT_DARK
            elif (dy == 17 and dx >= 1) or (dx == 17 and dy >= 1):
                exp = WHITE
            else:
                exp = SLOT_FILL
            got = px[x, y]
            if got != exp:
                return "slot(%d,%d) px(%d,%d)=%s expected %s" % (sx, sy, x, y, got, exp)
    return None


def _well_errors(px, x0, y0, x1, y1):
    errs = []
    for x in range(x0, x1 + 1):
        exp = WELL_CORNER if x == x1 else WELL_FRAME_DARK
        if px[x, y0] != exp:
            errs.append("top frame (%d,%d)=%s expected %s" % (x, y0, px[x, y0], exp))
            break
    for y in range(y0, y1 + 1):
        exp = WELL_CORNER if y == y1 else WELL_FRAME_DARK
        if px[x0, y] != exp:
            errs.append("left frame (%d,%d)=%s expected %s" % (x0, y, px[x0, y], exp))
            break
    for x in range(x0, x1 + 1):
        exp = WELL_CORNER if x == x0 else WELL_FRAME_LIGHT
        if px[x, y1] != exp:
            errs.append("bottom frame (%d,%d)=%s expected %s" % (x, y1, px[x, y1], exp))
            break
    for y in range(y0, y1 + 1):
        exp = WELL_CORNER if y == y0 else WELL_FRAME_LIGHT
        if px[x1, y] != exp:
            errs.append("right frame (%d,%d)=%s expected %s" % (x1, y, px[x1, y], exp))
            break
    for y in range(y0 + 1, y1):
        for x in range(x0 + 1, x1):
            exp = WELL_RIM if (x == x0 + 1 or y == y0 + 1) else WELL_FILL
            if px[x, y] != exp:
                errs.append("interior (%d,%d)=%s expected %s" % (x, y, px[x, y], exp))
                return errs
    # the well must be exactly this wide/tall: neighbours outside are panel grey
    for (x, y) in ((x0 - 1, y0 + 10), (x1 + 1, y0 + 10), (x0 + 5, y0 - 1), (x0 + 5, y1 + 1)):
        if px[x, y] != BG:
            errs.append("outside-well pixel (%d,%d)=%s is not panel grey -> well bounds wrong" % (x, y, px[x, y]))
    return errs


def check_gui(c):
    c.section("3. GUI panels: slots / wells / arrow grooves / text-free zones")
    for name in GUI_NAMES:
        path = os.path.join(DIRS["gui"], name + ".png")
        if not os.path.isfile(path):
            c.fail("missing GUI %s" % name)
            continue
        im = load(path)
        spec = GUI_SPECS[name]
        w, h = spec["size"]
        px = im.convert("RGBA").load()
        c.ok(im.size == (w, h), "%s.png size %dx%d" % (name, w, h), im.size)
        c.ok(im.mode == "RGBA", "%s.png RGBA" % name)
        opaque = all(px[x, y][3] == 255 for y in range(h) for x in range(w))
        c.ok(opaque, "%s.png fully opaque (no transparent pixels)" % name)
        bg_count = sum(1 for y in range(h) for x in range(w) if px[x, y] == BG)
        c.ok(bg_count >= int(w * h * 0.25), "%s.png uses vanilla panel grey (198,198,198) as base" % name, "%d/%d px" % (bg_count, w * h))
        distinct = len(set(px[x, y] for y in range(h) for x in range(w)))
        c.ok(distinct >= 18, "%s.png has painterly detail (>=18 distinct colours)" % name, distinct)
        c.note("%s: %dx%d, %d distinct colours, %d panel-grey px" % (name, w, h, distinct, bg_count))

        # --- every slot box at its menu coordinate -------------------------
        slot_bad = 0
        for (sx, sy) in spec["slots"]:
            err = _slot_error(px, sx, sy)
            if err:
                slot_bad += 1
                if slot_bad <= 3:
                    c.fail("%s %s" % (name, err))
        c.ok(slot_bad == 0, "%s: all %d item slots drawn at exact menu coordinates" % (name, len(spec["slots"])), slot_bad)

        # --- bar wells ------------------------------------------------------
        well_bad = 0
        for (x0, y0, x1, y1) in spec["wells"]:
            errs = _well_errors(px, x0, y0, x1, y1)
            if errs:
                well_bad += 1
                for e in errs[:3]:
                    c.fail("%s well (%d,%d)-(%d,%d): %s" % (name, x0, y0, x1, y1, e))
        c.ok(well_bad == 0, "%s: %d bar wells match x0..x1 / y0..y1 bounds exactly" % (name, len(spec["wells"])), well_bad)

        # --- progress arrow base groove --------------------------------------
        key, ax0, ay0 = spec["arrow"]
        aw, ah, _, _, _ = ARROW_PARAMS[key]
        cells = arrow_cells(key)
        bad = []
        for y in range(ah):
            for x in range(aw):
                got = px[ax0 + x, ay0 + y]
                if (x, y) in cells:
                    if got not in ARROW_SHADES:
                        bad.append("inside(%d,%d)=%s" % (ax0 + x, ay0 + y, got))
                else:
                    if got != BG:
                        bad.append("outside(%d,%d)=%s" % (ax0 + x, ay0 + y, got))
                if len(bad) >= 4:
                    break
            if len(bad) >= 4:
                break
        c.ok(not bad, "%s: arrow base groove %dx%d at (%d,%d) is recessed grey arrow on clean panel" % (name, aw, ah, ax0, ay0), bad)
        c.note("%s: arrow base groove px x=%d..%d, y=%d..%d (%dx%d)" % (name, ax0, ax0 + aw - 1, ay0, ay0 + ah - 1, aw, ah))

        # --- text-free zones ---------------------------------------------------
        for (x0, y0, x1, y1) in spec["clean"]:
            dirt = [(x, y, px[x, y]) for y in range(y0, y1 + 1) for x in range(x0, x1 + 1) if px[x, y] != BG]
            c.ok(not dirt, "%s: text-free zone (%d,%d)-(%d,%d) is plain panel grey" % (name, x0, y0, x1, y1), dirt[:3])


def check_overlay_shapes(c):
    c.section("4. Optional overlays: silhouettes match the base grooves / flame reserves")
    bg_counts = {"arc_furnace_arrow": 258, "press_arrow": 258, "borer_arrow": 144}
    for name in OPTIONAL_NAMES:
        path = os.path.join(DIRS["gui"], name + ".png")
        if not os.path.isfile(path):
            c.fail("missing overlay %s" % name)
            continue
        im = load(path)
        px = im.load()
        w, h = im.size
        opaque = set((x, y) for y in range(h) for x in range(w) if px[x, y][3] > 0)
        if name in bg_counts:
            key = {"arc_furnace_arrow": "arc", "press_arrow": "press", "borer_arrow": "borer"}[name]
            cells = arrow_cells(key)
            c.ok(opaque == cells, "%s opaque silhouette == base groove silhouette (%d px)" % (name, len(cells)),
                 "overlay=%d base=%d diff=%s" % (len(opaque), len(cells), sorted(opaque ^ cells)[:4]))
            c.ok(len(opaque) == bg_counts[name], "%s opaque px count" % name, len(opaque))
            # 1px darker outline: outer ring of the silhouette uses the outline colour family
            c.ok(len(set(px[x, y] for (x, y) in opaque)) >= 4, "%s uses layered highlight/shadow colours" % name,
                 len(set(px[x, y] for (x, y) in opaque)))
        elif name == "arc_furnace_flame":
            c.ok(100 <= len(opaque) <= 125, "arc_furnace_flame opaque px count in 100..125", len(opaque))
            cols = set(x for x, _ in opaque)
            c.ok(0 not in cols and 13 not in cols, "arc_furnace_flame cols 0 and 13 stay transparent (visible 12 px wide)", sorted(cols))
            c.ok((w, h) == (14, 14), "arc_furnace_flame is 14x14", (w, h))
            c.note("arc_furnace_flame: draw at (55,32) overlay origin -> visible flame at (56,32) 12x14")
        elif name == "borer_flame":
            c.ok(75 <= len(opaque) <= 100, "borer_flame opaque px count in 75..100", len(opaque))
            c.ok((w, h) == (10, 12), "borer_flame is 10x12", (w, h))
            c.note("borer_flame: draw at (46,38); bottom rows y=47..49 overlap the top border of storage slot c=2 row 0 (see README)")


def check_readme_and_previews(c):
    c.section("5. Deliverables: README manifest / preview sheets / no temp files")
    if c.ok(os.path.isfile(README_PATH), "README_assets.md exists", README_PATH):
        text = open(README_PATH, encoding="utf-8").read()
        missing = [n for n in [n for _, n in REQUIRED] + OPTIONAL_NAMES if (n + ".png") not in text]
        c.ok(not missing, "README_assets.md lists every asset file (85 + 5 overlays)", missing[:6])
        c.ok("坐标" in text or "coordinate" in text.lower(), "README_assets.md documents the GUI coordinate contract")
    expected_previews = [
        "preview_01_ores.png", "preview_02_fluids_buckets.png", "preview_03_arc_furnace.png",
        "preview_04_press_hotpipe.png", "preview_05_products_molds.png",
        "preview_06_borer_drills_prospector.png", "preview_07_guis.png",
        "preview_08_guis_with_overlays.png", "preview_09_overlays.png", "preview_10_tiling_2x2.png",
    ]
    for p in expected_previews:
        path = os.path.join(PREVIEWS_DIR, p)
        ok = os.path.isfile(path) and os.path.getsize(path) > 2000
        c.ok(ok, "preview sheet exists: " + p)
    if os.path.isdir(PREVIEWS_DIR):
        wip = sorted(f for f in os.listdir(PREVIEWS_DIR) if f.startswith("_wip"))
        c.ok(not wip, "no work-in-progress files left in build/previews", wip)
    tools_dir = os.path.join(PROJECT_DIR, "tools")
    leftovers = sorted(f for f in os.listdir(tools_dir) if f.startswith("_")) if os.path.isdir(tools_dir) else []
    c.ok(not leftovers, "no temporary helper files left in tools/", leftovers)


def check_idempotence(c):
    c.section("6. Idempotence (two generator runs produce byte-identical PNGs)")
    before = {}
    for folder in ("block", "item", "gui"):
        d = DIRS[folder]
        for f in sorted(os.listdir(d)):
            if f.endswith(".png"):
                before[os.path.join(folder, f)] = sha256_file(os.path.join(d, f))
    sys.path.insert(0, SCRIPT_DIR)
    sys.dont_write_bytecode = True  # keep tools/ free of __pycache__
    import gen_art  # local import so static checks never depend on the generator
    gen_art.generate(write_previews=False, verbose=False)
    changed = []
    for rel, h in before.items():
        folder, f = rel.split(os.sep, 1) if os.sep in rel else rel.split("/", 1)
        now = sha256_file(os.path.join(DIRS[folder], f))
        if now != h:
            changed.append(f)
    c.ok(len(before) == 90, "90 PNG files hashed before regeneration", len(before))
    c.ok(not changed, "re-running gen_art.py left every PNG byte-identical", changed[:5])
    c.note("idempotence: sha256 of %d files unchanged across a second run" % len(before))


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    verbose = "--verbose" in argv or "-v" in argv
    c = Checker(verbose=verbose)
    check_inventory(c)
    check_dimensions_and_alpha(c)
    check_gui(c)
    check_overlay_shapes(c)
    check_readme_and_previews(c)
    if "--idempotence" in argv:
        check_idempotence(c)
    fails = c.report()
    return 0 if fails == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
