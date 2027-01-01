"""geo.py — Borer (掘进采矿机) 3D models + resource pack writer + preview renderer.

Art conventions (all verified against vanilla BlockFaceUV / FaceBakery):
  front  48x48  art x = 47-MX (viewer at north looking south, image-left = east), art y = 47-MY
  rear   48x48  art x = MX    (viewer at south looking north, image-left = west)
  top    48x32  art x = MX, art y = MZ (map view: north up, east right)
  left   32x48  art x = MZ, art y = 47-MY (viewer at west, image-left = front/north)
  right  32x48  art x = 31-MZ, art y = 47-MY (viewer at east, image-left = rear/south)
  bottom 48x32  art x = MX, art y = MZ-16-mirrored -> tile rows: w=0 -> art y 16..31, w=1 -> art y 0..15
  core front 16x16 = control console drawn on the core block's south (+z) face.

Each face view is turned into a height field (art pixel -> depth, in px, along the face normal).
A block model is built from "facing-north" local coords (16^3 per block, origin = block min corner):
  - y' up, x' west->east, z' front->back  (north face = front of the machine)
  - art pixel (ax, ay) of a view maps to model P = O + e_x*(ax-ax0) + e_y*(ay-ay0) + n*depth
  - every emitted surface is a thin axis-aligned box carrying exactly one MC face so that
    per-face UVs (u = ax * 16 / tex_w, v = ay * 16 / tex_h) stay exact.
"""
import json
import math
import os
import sys
import time
import random

from PIL import Image

ART = os.path.dirname(os.path.abspath(__file__))
PACK = os.path.join(ART, "pack", "assets", "mineralindustry")
PREV = os.path.join(ART, "preview")
sys.path.insert(0, ART)
import tex2  # noqa: E402

EPS = 0.01
SHELL = 0.08  # thickness of the invisible back-skin of each thin face box


def rd(v):
    return round(float(v), 3)


def wrap(a):
    while a > math.pi:
        a -= 2 * math.pi
    while a < -math.pi:
        a += 2 * math.pi
    return a


def angdist(a, b):
    d = abs(a - b) % (2 * math.pi)
    return min(d, 2 * math.pi - d)


# ============================================================================
# view geometry: O, e_x (art +x), e_y (art +y / down on image), n (outward)
# ============================================================================
VIEW_GEOM = {
    "n": ((16.0, 16.0, 0.0), (-1.0, 0.0, 0.0), (0.0, -1.0, 0.0), (0.0, 0.0, -1.0)),
    "s": ((0.0, 16.0, 16.0), (1.0, 0.0, 0.0), (0.0, -1.0, 0.0), (0.0, 0.0, 1.0)),
    "w": ((0.0, 16.0, 0.0), (0.0, 0.0, 1.0), (0.0, -1.0, 0.0), (-1.0, 0.0, 0.0)),
    "e": ((16.0, 16.0, 16.0), (0.0, 0.0, -1.0), (0.0, -1.0, 0.0), (1.0, 0.0, 0.0)),
    "u": ((0.0, 16.0, 0.0), (1.0, 0.0, 0.0), (0.0, 0.0, 1.0), (0.0, 1.0, 0.0)),
    "d": ((0.0, 0.0, 16.0), (1.0, 0.0, 0.0), (0.0, 0.0, -1.0), (0.0, -1.0, 0.0)),
}

# UV sheet size (art px) per view — gives the "raw texture" UV scale (u = ax * 16 / W)
VIEW_UV = {
    "n": (48, 48),
    "s": (48, 48),
    "u": (48, 32),
    "d": (48, 32),
    "w": (32, 48),
    "e": (32, 48),
}

# view texture keys (model texture slot names)
VIEW_TEX = {
    "n": "front",
    "s": "rear",
    "u": "top",
    "d": "bottom",
    "w": "left",
    "e": "right",
}


# ============================================================================
# depth fields.  each returns (depth_px, tex_key_or_None).  tex None = view texture.
# depth is measured along the outward normal, relative to the hull plane (depth 0).
# negative = recessed into the hull.
# ============================================================================


def macro_front(ax, ay):
    """clean 3D macro relief of the front: conical cutterhead drum with 5 swept blades,
    ring gear, armour frame and clamp pads.  (texture keeps the fine detail)"""
    dx = ax + 0.5 - 24.0
    dy = ay + 0.5 - 24.0
    r = math.hypot(dx, dy)
    a = math.atan2(dy, dx)
    diag = math.pi / 4.0
    near_diag = min(angdist(a, diag), angdist(a, 3 * diag), angdist(a, 5 * diag), angdist(a, 7 * diag))
    if 23.0 <= r <= 29.0 and near_diag < 0.205:
        return 2.8
    if r > 29.2:
        return 0.0
    if r > 24.1:
        return 1.2
    if r > 20.4:
        if r > 23.1 or r < 20.8:
            return 2.2
        phase = ((a + math.pi) / (2 * math.pi) * 24.0) * 0.5
        fr = phase - int(phase)
        return 3.0 if (fr < 0.16 or fr > 0.86) else 2.5
    if r > 20.1:
        return 1.4
    if r <= 2.4:
        return 7.2 - 0.9 * r
    if r <= 4.3:
        return 5.3
    if r <= 5.5:
        return 6.0
    if r <= 6.9:
        return 5.0
    r0, r1 = 6.9, 20.4
    sweep = 0.98
    a_base = -math.pi / 2
    w_px = 1.65 + 0.082 * (r - r0)
    bd = 99.0
    for k in range(5):
        phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0)
        bd = min(bd, abs(wrap(a - phi)) * r)
    if bd <= w_px:
        return 3.4 + 0.8 * (1.0 - bd / w_px)
    if bd <= w_px + 1.1:
        return 2.2
    for k in range(5):
        phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0) + math.pi / 5
        dm = wrap(a - phi) * r
        for rp in (9.9, 13.0, 15.8):
            if math.hypot(r - rp, dm) < 1.35:
                return 2.6
    return 0.6


def depth_front(ax, ay):
    dx = ax + 0.5 - 24.0
    dy = ay + 0.5 - 24.0
    L1 = abs(dx) + abs(dy)
    if L1 > 41.0:
        return (-0.7, "trim")  # cut corner of the octagonal front plate
    r = math.hypot(dx, dy)
    a = math.atan2(dy, dx)
    # static clamp pads at the 4 diagonals (drawn above the frame in the art)
    diag = math.pi / 4.0
    near_diag = min(angdist(a, diag), angdist(a, 3 * diag), angdist(a, 5 * diag), angdist(a, 7 * diag))
    if 23.0 <= r <= 29.0 and near_diag < 0.205:
        if r > 28.25 or r < 23.55 or near_diag > 0.165:
            return (2.15, None)
        return (2.6, None)
    # outer frame plate
    if r > 23.35:
        if L1 > 39.45:
            return (0.95, None)
        if r < 24.05:
            return (0.30, None)
        for ang0 in (0.0, math.pi / 2, math.pi, -math.pi / 2):
            bx = math.cos(ang0) * 27.2
            by = math.sin(ang0) * 27.2
            if math.hypot(dx - bx, dy - by) < 1.9:
                return (1.05, None)
        return (0.62, None)
    # ring gear
    if r > 20.4:
        if r > 23.0 or r < 20.85:
            return (0.42, None)
        phase = ((a + math.pi) / (2 * math.pi) * 24.0) * 0.5  # 12 teeth
        fr = phase - int(phase)
        tooth = fr < 0.16 or fr > 0.86
        return ((1.0 if tooth else 0.62), None)
    if r > 20.1:
        return (0.35, None)
    # ---- rotating cutter disc (r <= 20.4): five swept blades, pick channels, hub, pilot tip
    r0, r1 = 6.9, 20.4
    sweep = 0.98
    a_base = -math.pi / 2
    best = None
    if r >= r0:
        for k in range(5):
            phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0)
            d = wrap(a - phi) * r
            w_px = 1.65 + 0.082 * (r - r0)
            if abs(d) <= w_px + 0.50:
                best = (d, w_px)
                break
    if best is not None:
        d, w_px = best
        inner = w_px - 0.50
        t = d / inner
        if abs(d) > inner:
            return (0.55, None)  # dark shoulder ridge
        steps = [(-0.74, 0.78), (-0.46, 0.92), (-0.16, 1.12), (0.14, 1.38), (0.40, 1.28), (0.66, 1.10)]
        dz = 0.96
        for th, val in steps:
            if t < th:
                dz = val
                break
        return (dz, None)
    # muck slots between blades
    for k in range(5):
        phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0) + math.pi / 5
        dm = wrap(a - phi) * r
        if 16.8 <= r <= 20.0 and abs(dm) < 4.5:
            hw = 1.55 + 0.14 * (r - 16.8)
            if abs(dm) < hw:
                if abs(dm) > hw - 0.22:
                    return (0.36, None)
                return (0.06, None)  # deep sweeping channel
            if abs(dm) < hw + 0.55:
                return (0.40, None)
    # carbide picks in the channels
    for k in range(5):
        phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0) + math.pi / 5
        dm = wrap(a - phi) * r
        for rp in (9.9, 13.0, 15.8):
            dpx = math.hypot(r - rp, dm)
            if dpx < 1.70:
                if dpx > 1.38:
                    return (0.46, None)
                if dpx > 0.98:
                    return (0.84, None)
                return (1.30, None)
    # hub collar 5.5..6.72
    if r > 5.5:
        if r > 6.72 or r < 5.68:
            return (0.48, None)
        return (1.62, None)
    # hazard ring on hub 4.25..5.5
    if r > 4.25:
        if r > 5.32:
            return (0.55, None)
        return (1.36, None)
    # inner hub plate 2.6..4.25
    if r > 2.6:
        if r > 4.0:
            return (0.50, None)
        return (2.05, None)
    # pilot tip cone
    if r > 2.38:
        return (0.60, None)
    return (rd(2.98 - 0.18 * r), None)


def sil_rear_ok(ax, ay):
    rx = ax + 0.5 - 24.0
    ry = ay + 0.5 - 24.0
    if ry < 0:
        return abs(rx) + (-ry) <= 43.0
    return abs(rx) + ry <= 45.0


def depth_rear(ax, ay):
    if not sil_rear_ok(ax, ay):
        return (-0.7, "trim")
    # base armour plate with a soft gradient (kept flat: base 0.15)
    d = 0.15
    # tile seams / bevels every 16px
    lx, ly = ax % 16, ay % 16
    if lx == 15 or ly == 15:
        d = 0.05
    elif lx == 0 or ly == 0:
        d = 0.28
    # vertical side ribs
    if 8 <= ay <= 42 and ax in (1, 2, 45, 46):
        d = 0.62 if ax in (1, 2) else 0.52
    # top hazard bars
    if 3 <= ax <= 15 and 2 <= ay <= 7 and 3 <= ax <= 15:
        if ay in (2, 6):
            d = 0.42
        elif ay == 7:
            d = 0.30
        elif 4 <= ax <= 14 and 3 <= ay <= 5:
            d = 0.74
    if 32 <= ax <= 44 and 2 <= ay <= 7:
        if ay in (2, 6):
            d = 0.42
        elif ay == 7:
            d = 0.30
        elif 33 <= ax <= 43 and 3 <= ay <= 5:
            d = 0.74
    # stack socket top-centre (24, 2.4)
    r = math.hypot(ax + 0.5 - 24.0, ay + 0.5 - 2.4)
    if ay <= 11 and 12 <= ax <= 35 and r < 5.5:
        if r < 2.2:
            d = 0.08
        elif r < 4.05:
            d = 1.48
        elif r < 5.1:
            d = 1.78
        else:
            d = 0.55
    # maintenance hatch (tile 0..15, 16..31)
    ox, oy = 0, 16
    lx, ly = ax - ox, ay - oy
    if 2 <= lx <= 12 and 2 <= ly <= 12:
        if lx in (2, 12) or ly in (2, 12):
            d = 0.88
        else:
            d = 0.70
            if lx in (3, 11) or ly in (3, 11):
                d = 0.80 if (lx == 3 or ly == 3) else 0.62
            if lx in (4, 10) and ly in (4, 10):
                d = 0.95  # rivets
            if lx in (5, 6, 7, 8, 9) and ly in (6, 8):
                d = 0.48  # slot shadow
            if lx in (5, 6, 7, 8, 9) and ly in (7, 9):
                d = 0.58
    if 3 <= lx <= 12 and ly == 12:
        d = 0.85
    if 4 <= lx <= 11 and ly in (13, 14):
        d = 0.82
    # vent grille (tile 32..47, 16..31)
    ox, oy = 32, 16
    lx, ly = ax - ox, ay - oy
    if 2 <= lx <= 13 and 2 <= ly <= 13:
        if lx in (2, 13) or ly in (2, 13):
            d = 0.88
        else:
            if lx in (3, 12) and ly in (3, 12):
                d = 0.95  # rivets
            elif ly in (4, 6, 8, 10, 12):
                d = 0.72
            else:
                d = 0.06
    # gear cover (tile 0..15, 32..47)
    cx, cy = 8.0, 40.0
    r = math.hypot(ax + 0.5 - cx, ay + 0.5 - cy)
    if 32 <= ay <= 47 and ax <= 16 and r <= 6.6:
        if r < 1.9:
            d = 1.32
        elif r < 2.25:
            d = 0.55
        elif r < 4.7:
            d = 1.02
            if r > 4.45:
                d = 0.55
            if abs(abs(ax + 0.5 - cx) - abs(ay + 0.5 - cy)) < 0.55:
                d = 1.08
        elif r < 5.2:
            d = 0.55
        elif r < 6.05:
            ang = math.atan2(ay + 0.5 - cy, ax + 0.5 - cx)
            tooth = int((ang + math.pi) / (2 * math.pi) * 10 + 0.5) % 2
            d = 0.92 if tooth == 0 else 0.78
            if r > 5.9:
                d = 0.55
        else:
            d = 0.55
    # tow hitch (tile 16..31, 32..47)
    ox, oy = 16, 32
    lx, ly = ax - ox, ay - oy
    if 2 <= lx <= 13 and 2 <= ly <= 11:
        d = 0.80 if (lx in (2, 13) or ly in (2, 11)) else 0.65
        if lx == 3 or ly == 3:
            d = 0.74
    r = math.hypot(ax + 0.5 - (ox + 7.5), ay + 0.5 - (oy + 6.0))
    if ox + 2 <= ax <= ox + 13 and oy + 2 <= ay <= oy + 11 and r < 4.05:
        if r < 1.9:
            d = 0.05
        elif r < 2.5:
            d = 1.28
        elif r < 2.9:
            d = 0.58
        elif r < 3.75:
            d = 1.06
        else:
            d = 0.60
    if 4 <= lx <= 11 and ly in (12, 13):
        d = 0.84
    # copper fuel tank (tile 32..47, 32..47)
    ox, oy = 32, 32
    lx, ly = ax - ox, ay - oy
    if oy + 2 <= ay <= oy + 12 and ox + 2 <= ax <= ox + 13:
        if ly in (2, 12) or lx in (2, 13):
            d = 0.82
        elif lx in (4, 12) and ly in (3, 11):
            d = 0.82
        elif 4 <= lx <= 11 and 3 <= ly <= 11:
            d = 1.24
            if lx in (6, 7, 11):
                d = 1.42
            if 8 <= lx <= 10 and 6 <= ly <= 8:
                d = 1.31
    if lx in (8, 9) and ly in (0, 1):
        d = 1.56
    return (d, None)


def depth_top(ax, ay):
    d = 0.12
    # global seams (hood at x=15/16, deck at x=15/16) and the front/rear bevel rows
    if ax in (15,):
        d = 0.05
    if ax in (16,):
        d = 0.30
    if ay in (15,):
        d = 0.05
    if ay in (16,):
        d = 0.30
    # front lip
    if ay == 0:
        d = 0.32
    elif ay == 1:
        d = 0.42
    elif ay == 2:
        d = 0.36
    # rear bumper
    if ay == 31:
        d = 0.38
    elif ay == 30:
        d = 0.45
    elif ay == 29:
        d = 0.35

    if ay <= 15:
        # ---- front layer (hood over cutterhead)
        # corner chamfers
        if ax + ay <= 3 or (47 - ax) + ay <= 3:
            d = 0.30
        # central spine x21..26, y3..14
        if 21 <= ax <= 26 and 3 <= ay <= 14:
            if ax in (21, 26):
                d = 0.55
            elif ax in (22, 25):
                d = 1.00
            else:
                d = 1.08
        # side ribs x3..5 / x42..44, y3..13
        for x0 in (3, 42):
            if x0 <= ax <= x0 + 2 and 3 <= ay <= 13:
                d = 0.45 if ax == x0 else (1.02 if ax == x0 + 1 else 0.90)
        # copper pipes x9..10 / x38..39, y4..14
        for px in (9, 38):
            if px - 1 <= ax <= px + 2 and 4 <= ay <= 14:
                if ax in (px - 1, px + 2):
                    d = 0.62
                else:
                    d = 1.18
                if ay in (6, 12):
                    d = 1.32
        # hazard bars x7..16 / 31..40 rows 4..5, ink rows 3 & 6
        for (x0, x1) in ((7, 16), (31, 40)):
            if x0 <= ax <= x1 and ay in (4, 5):
                d = 0.42
        if 6 <= ax <= 17 or 30 <= ax <= 41:
            if ay == 3:
                d = 0.22
            if ay == 6:
                d = 0.22
    else:
        # ---- rear layer (engine deck)
        # back corner chamfer hints
        if ax + (31 - ay) <= 3 or (47 - ax) + (31 - ay) <= 3:
            d = 0.30
        # hazard chevrons x4..14 / 33..43, y17..18, ink rows 16 & 19
        for (x0, x1) in ((4, 14), (33, 43)):
            if x0 <= ax <= x1 and ay in (17, 18):
                d = 0.44
        if 3 <= ax <= 15 or 32 <= ax <= 44:
            if ay in (16, 19):
                d = 0.30
        # copper pipes y20..24, x3..17 and x30..44, clamp columns
        for (px0, px1) in ((3, 17), (30, 44)):
            if px0 <= ax <= px1 and 20 <= ay <= 24:
                if ay in (20, 24):
                    d = 0.60
                else:
                    d = 1.22 if ay == 22 else 1.16
                for cx in (px0 + 3, px1 - 4):
                    if ax in (cx, cx + 1):
                        d = 1.38 if 20 < ay < 24 else 0.60
        # vent grilles x4..13 / x34..43, y25..28
        for (gx0, gx1) in ((4, 13), (34, 43)):
            if gx0 <= ax <= gx1 and 25 <= ay <= 28:
                if ax in (gx0, gx1) or ay in (25, 28):
                    d = 0.62
                elif ay == 26:
                    d = 0.82
                else:
                    d = 0.08
        # stack base ring at map centre (24, 24)
        r = math.hypot(ax + 0.5 - 24.0, ay + 0.5 - 24.0)
        if 15 <= ay <= 30 and 14 <= ax <= 33:
            if r < 2.0:
                d = 0.08
            elif r < 3.1:
                d = 0.42
            elif r < 4.0:
                d = 0.70
            elif r < 5.6:
                d = 1.46
            elif r < 6.4:
                d = 1.82
            elif r < 6.9:
                d = 0.65
        # flange bolts
        for a in range(0, 360, 45):
            bx = int(round(24.0 + math.cos(math.radians(a + 22.5)) * 5.95 - 0.5))
            by = int(round(24.0 + math.sin(math.radians(a + 22.5)) * 5.95 - 0.5))
            if ax == bx and ay == by:
                d = 1.95
        # deck corner bolts / hood bolts
        for (bx, by) in ((6, 20), (41, 20), (6, 27), (41, 27), (19, 3), (28, 3)):
            if bx <= ax <= bx + 1 and by <= ay <= by + 1:
                d = 1.05
    return (d, None)


def depth_left(ax, ay):
    d = 0.12
    # bevels
    if ay == 0:
        d = 0.32
    elif ay == 1:
        d = 0.42
    elif ay == 2:
        d = 0.34
    if ay == 46:
        d = 0.32
    elif ay == 47:
        d = 0.24
    # seams / chamfer
    if ax == 15:
        d = 0.05
    elif ax == 16:
        d = 0.32
    if ay in (15, 31):
        d = 0.06
    if ax == 0:
        d = 0.30
    elif ax == 1:
        d = 0.28

    if ax < 16:
        # front section: shroud flank
        if 3 <= ax <= 8 and 15 <= ay <= 32:
            d = 0.55 if (ax in (3, 8) or ay in (15, 32)) else 0.88
        # vertical armour ribs x9..13, y4..43
        if 9 <= ax <= 13 and 4 <= ay <= 43:
            if ax in (9, 10, 13):
                d = 0.56
            else:
                d = 1.06
            if ax == 11 and ay in (6, 7, 14, 15, 22, 23, 30, 31, 38, 39, 42, 43):
                d = 1.18
        # shoulder lugs (5..6, 5..6) and (5..6, 41..42)
        if ax in (5, 6) and ay in (5, 6):
            d = 1.24
        if ax in (5, 6) and ay in (41, 42):
            d = 1.24
        # warning decal x3..7, y6..9 (drawn over the lug row)
        if 3 <= ax <= 7 and 6 <= ay <= 9:
            d = 0.42
    else:
        # rear section: engine bay
        # vent grille x19..29, y7..23
        if 19 <= ax <= 29 and 7 <= ay <= 23:
            if ax in (19, 29) or ay in (7, 23):
                d = 0.62
            else:
                if ay in (9, 12, 15, 18, 21):
                    d = 0.84
                elif ay in (8, 10, 13, 16, 19, 22):
                    d = 0.08
                else:
                    d = 0.20
        # copper pipe x16..19, y14..44
        if 16 <= ax <= 19 and 14 <= ay <= 44:
            d = 0.62 if ax in (16, 19) else 1.18
            if ay in (18, 26, 34, 42):
                d = 1.38
        # red indicator lamp centre (24.5, 27.0)
        r = math.hypot(ax + 0.5 - 24.5, ay + 0.5 - 27.0)
        if 20 <= ax <= 28 and 23 <= ay <= 31 and r < 3.45:
            if r < 2.0:
                d = 1.26
            elif r < 2.35:
                d = 0.56
            elif r < 3.15:
                d = 0.96
            else:
                d = 0.56
        # top lifting lug x22..26, y2..5
        if 22 <= ax <= 26 and 2 <= ay <= 5:
            d = 0.95 if (ax in (22, 26) or ay == 5) else 1.12
            if (ax, ay) in ((23, 3), (25, 3)):
                d = 1.26
        # skirt hazard band
        if ay == 40 and 19 <= ax <= 30:
            d = 0.35
        if ay == 43 and 19 <= ax <= 30:
            d = 0.35
        if 20 <= ax <= 29 and ay in (41, 42):
            d = 0.55
        if ax in (19, 30) and ay in (41, 42):
            d = 0.35
    # rear edge shading
    if ax == 30:
        d = 0.28
    elif ax == 31:
        d = 0.30
    return (d, None)


def depth_right(ax, ay):
    d = 0.12
    if ay == 0:
        d = 0.32
    elif ay == 1:
        d = 0.42
    elif ay == 2:
        d = 0.34
    if ay == 46:
        d = 0.32
    elif ay == 47:
        d = 0.24
    if ax == 15:
        d = 0.05
    elif ax == 16:
        d = 0.32
    if ay in (15, 31):
        d = 0.06

    if ax < 16:
        # ---- rear section: inspection hatch + tank
        # hazard band rows 3..5, x2..13, ink rows 3 & 6 (x1..14)
        if 1 <= ax <= 14 and ay == 3:
            d = 0.28
        if 1 <= ax <= 14 and ay == 6:
            d = 0.28
        if 2 <= ax <= 13 and ay in (4, 5):
            d = 0.48
        # round inspection hatch centre (7.5, 20)
        r = math.hypot(ax + 0.5 - 7.5, ay + 0.5 - 20.0)
        if 11 <= ay <= 29 and ax <= 15 and r < 7.1:
            dx = ax + 0.5 - 7.5
            dy = ay + 0.5 - 20.0
            ang = math.atan2(dy, dx)
            if r < 1.55:
                d = 1.36
            elif r < 1.9:
                d = 0.56
            elif r < 6.1:
                d = 1.00
                if abs(dx) < 0.75 or abs(dy) < 0.75:
                    d = 1.08
                if r > 5.8:
                    d = 0.56
            elif r < 6.75:
                d = 1.12
                if r > 6.55:
                    d = 0.56
                for kb in range(6):
                    if angdist(ang, kb * math.pi / 3 + 0.3) * r < 0.75:
                        d = 1.26
            else:
                d = 0.56
        # copper tank x2..13, y31..41
        if 2 <= ax <= 13 and 31 <= ay <= 41:
            if ay in (31, 41):
                if 3 <= ax <= 12:
                    d = 0.82
            elif ax in (2, 13):
                d = 0.82
            elif (ax in (3, 12)) and ay in (32, 40):
                d = 0.82
            elif 3 <= ax <= 12 and 32 <= ay <= 40:
                d = 1.26
                if ax in (5, 10):
                    d = 1.42
                elif ax in (6, 9):
                    d = 1.36
                if 7 <= ax <= 8 and 35 <= ay <= 37:
                    d = 1.32
        # valve
        if ax in (7, 8) and ay in (29, 30):
            d = 1.46 if ay == 30 else 1.56
        # lower skirt hazard band
        if 1 <= ax <= 14 and ay in (42, 45):
            d = 0.30
        if 2 <= ax <= 13 and ay in (43, 44):
            d = 0.50
    else:
        # ---- front section: hydraulic ram + vents
        # hazard chevrons bottom
        if 16 <= ax <= 29 and ay in (41, 44):
            d = 0.30
        if 17 <= ax <= 28 and ay in (42, 43):
            d = 0.50
        # vent slots x24..27, y5..15
        if 24 <= ax <= 27 and 5 <= ay <= 15:
            if ay in (5, 15):
                d = 0.36
            elif ax == 25:
                d = -0.55
            elif ax == 26:
                d = -0.35
            elif ax == 24:
                d = 0.30
            else:
                d = 0.42
        # hydraulic cylinder barrel x22..30, y28..37
        if 22 <= ax <= 30 and 28 <= ay <= 37:
            if ay in (28, 37) or ax == 30:
                d = 0.90
            elif ax <= 29 and ay in (29, 30):
                d = 1.56
            elif ax <= 29 and ay in (31, 32, 33):
                d = 1.62
            elif ax <= 29 and ay in (34, 35):
                d = 1.56
            elif ax <= 29 and ay == 36:
                d = 0.90
        # end cap flange x21..23, y27..38
        if ax == 21 and 27 <= ay <= 38:
            d = 0.85
        if ax in (22, 23) and 27 <= ay <= 38:
            d = 0.85 if ay in (27, 38) else 1.72
        # piston rod x16..21, y30..35
        if ax in (16,) and 30 <= ay <= 35:
            d = 0.62
        if 17 <= ax <= 21 and ay in (30, 35):
            d = 0.70
        if 17 <= ax <= 21 and ay in (31, 34):
            d = 1.30
        if 17 <= ax <= 21 and ay in (32, 33):
            d = 1.42
        # copper hose x25..28, y16..28
        if 25 <= ax <= 28 and 16 <= ay <= 28:
            d = 0.62 if ax in (25, 28) else 1.20
            if ay in (18, 25):
                d = 1.38
        # front shroud bolts
        for (bx, by) in ((18, 8), (22, 8), (18, 20), (22, 20), (18, 36)):
            if ax == bx and ay == by:
                d = 0.58
    # front edge shading (drawn last in the art)
    if ax == 30:
        d = 0.28
    elif ax == 31:
        d = 0.32
    return (d, None)


def depth_bottom(ax, ay):
    d = 0.15
    # cross ribs along X
    for ry in (4, 9, 14, 19, 24, 29):
        if ay == ry and 1 <= ax <= 46:
            d = 0.58
        elif ay == ry + 1 and 1 <= ax <= 46:
            d = 0.30
    # seams
    if ax in (15, 16, 31, 32):
        d = 0.05
    # drive gear (rear layer, centre 24, 8)
    r = math.hypot(ax + 0.5 - 24.0, ay + 0.5 - 8.0)
    if 1 <= ay <= 15 and 15 <= ax <= 33 and r < 7.5:
        ang = math.atan2(ay + 0.5 - 8.0, ax + 0.5 - 24.0)
        tooth = (ang + math.pi) / (2 * math.pi) * 14.0
        fr = tooth - int(tooth)
        rr = 5.6 + (0.9 if fr < 0.5 else 0.0)
        if r < 2.0:
            d = 1.32
        elif r < 2.4:
            d = 0.58
        elif r < 5.3:
            d = 1.00
            if abs(ax + 0.5 - 24.0) < 0.7 or abs(ay + 0.5 - 8.0) < 0.7:
                d = 1.08
            if r > 5.0:
                d = 0.55
        elif r < rr:
            d = 0.86
        elif r < rr + 0.5:
            d = 0.46
    # rear edge hazard strips
    for (x0, x1) in ((3, 15), (32, 44)):
        if x0 <= ax <= x1 and ay in (1, 2):
            d = 0.46
    for (x0, x1) in ((2, 16), (31, 45)):
        if x0 <= ax <= x1:
            if ay == 0:
                d = 0.26
            elif ay == 3:
                d = 0.26
    # front layer: central rail channel with sleepers
    if 18 <= ax <= 29 and 16 <= ay <= 31:
        if ax in (18, 29):
            d = 0.55
        elif ax in (19, 20, 27, 28):
            d = 0.95 if ay % 5 < 3 else 0.76
        elif ax in (21, 26):
            d = 0.35
        else:
            if ay % 5 == 1:
                d = 0.20
            elif ay % 5 == 2:
                d = 0.26
            else:
                d = -0.28
    # front edge chamfer strip
    if ay == 30:
        d = 0.28
    elif ay == 31:
        d = 0.26
    # bolts
    for (bx, by) in ((6, 6), (41, 6), (6, 11), (41, 11), (6, 17), (41, 17), (6, 22), (41, 22), (6, 27), (41, 27), (16, 27), (32, 27)):
        if ax == bx and ay == by:
            d = 0.78
    return (d, None)


def depth_core(ax, ay):
    """16x16 control console on the core block's south face.  Everything is raised
    relative to the (undrawn) block plane; recessed parts simply get a small depth."""
    d = 0.30
    # frame
    if ax in (0, 15) or ay in (0, 15):
        d = 0.44
    if ax == 1 or ay == 1:
        d = 0.46
    # recessed display (x2..10, y2..8)
    if 2 <= ax <= 10 and 2 <= ay <= 8:
        if ax in (2, 10) or ay in (2, 8):
            d = 0.42
        else:
            d = 0.10
    # red alert LED
    if ax in (12, 13) and ay in (3, 4):
        d = 0.56
    for (x, y) in ((11, 2), (14, 2), (11, 5), (14, 5)):
        if ax == x and ay == y:
            d = 0.52
    # lever slot x11..14, y7..12
    if 11 <= ax <= 14 and 7 <= ay <= 12:
        if ax in (11, 14):
            d = 0.46
        else:
            d = 0.12
    # copper lever knob
    for (x, y, dz) in ((12, 8, 0.88), (13, 8, 0.88), (12, 9, 0.74), (13, 9, 0.74)):
        if ax == x and ay == y:
            d = dz
    if ax in (11, 14) and ay == 8:
        d = 0.46
    # buttons row y10
    if 3 <= ax <= 10 and ay == 10:
        d = 0.54
    if 3 <= ax <= 10 and ay == 11:
        d = 0.38
    # hazard strip y12..13, x2..10
    if 2 <= ax <= 10 and ay in (12, 13):
        d = 0.30
    # rivets (drawn over buttons / hazard)
    for (bx, by) in ((2, 10), (10, 10), (7, 3)):
        for (dx, dy, dz) in ((0, 0, 0.46), (1, 0, 0.44), (0, 1, 0.42)):
            if ax == bx + dx and ay == by + dy:
                d = dz
    # frame shading (drawn last)
    if ax == 14:
        d = 0.34
    if ay == 14:
        d = 0.34
    return (d, None)


C1, C2, C3, C4 = 6, 4, 4, 4


def _carved(mx, my, mz):
    """voxel-carve set: 45-degree vertical corner bevels, top/bottom rims, front/rear rim."""
    ex = min(mx, 47 - mx); ey = min(my, 47 - my); ez = min(mz, 31 - mz)
    if ex + ey < C1:
        return True
    if my > 47 - C2 and (ex < C2 or ez < C2):
        return True
    if my < C3 and (ex < C3 or ez < C3):
        return True
    if ez < C4 and (ex < C4 or ey < C4):
        return True
    return False


def _drum(mx, my):
    """cutterhead drum protrusion profile (front view only)."""
    dx, dy = mx + 0.5 - 24.0, my + 0.5 - 24.0
    r = math.hypot(dx, dy)
    if r <= 20.55:
        return 2.7 + 0.7 * (1.0 - r / 20.55)
    if r <= 24.1:
        return 1.9
    if r <= 29.6:
        return 0.7
    return 0.0


def shape(view, ax, ay, d):
    """returns (air, depth).  Voxel-carve silhouette per view + cutterhead drum."""
    if view == "n":
        mx, my = 47 - ax, 47 - ay
        for mz in range(0, 16):
            if not _carved(mx, my, mz):
                return False, d - mz
        return True, 0.0
    if view == "s":
        mx, my = ax, 47 - ay
        for mz in range(31, 15, -1):
            if not _carved(mx, my, mz):
                return False, d - (31 - mz)
        return True, 0.0
    if view == "u":
        mx, mz = ax, ay
        for my in range(47, -1, -1):
            if not _carved(mx, my, mz):
                return False, d + (my - 47)
        return True, 0.0
    if view == "d":
        mx, mz = ax, 31 - ay
        for my in range(0, 48):
            if not _carved(mx, my, mz):
                return False, d - my
        return True, 0.0
    if view == "w":
        mz, my = ax, 47 - ay
        for mx in range(0, 48):
            if not _carved(mx, my, mz):
                return False, d - mx
        return True, 0.0
    if view == "e":
        mz, my = 31 - ax, 47 - ay
        for mx in range(47, -1, -1):
            if not _carved(mx, my, mz):
                return False, d + (mx - 47)
        return True, 0.0
    return False, d


DEPTH = {
    "n": depth_front,
    "s": depth_rear,
    "u": depth_top,
    "d": depth_bottom,
    "w": depth_left,
    "e": depth_right,
}

# ============================================================================
# machine-space view frames.  machine coords: x 0..48 (west->east), y 0..48
# (bottom->top), z 0..32 (front->back).  art (ax, ay) -> P = O + ex*ax + ey*ay + n*depth
# ============================================================================
MACHINE_VIEW = {
    "n": ((48.0, 48.0, 0.0), (-1.0, 0.0, 0.0), (0.0, -1.0, 0.0), (0.0, 0.0, -1.0)),
    "s": ((0.0, 48.0, 32.0), (1.0, 0.0, 0.0), (0.0, -1.0, 0.0), (0.0, 0.0, 1.0)),
    "w": ((0.0, 48.0, 0.0), (0.0, 0.0, 1.0), (0.0, -1.0, 0.0), (-1.0, 0.0, 0.0)),
    "e": ((48.0, 48.0, 32.0), (0.0, 0.0, -1.0), (0.0, -1.0, 0.0), (1.0, 0.0, 0.0)),
    "u": ((0.0, 48.0, 0.0), (1.0, 0.0, 0.0), (0.0, 0.0, 1.0), (0.0, 1.0, 0.0)),
    "d": ((0.0, 0.0, 32.0), (1.0, 0.0, 0.0), (0.0, 0.0, -1.0), (0.0, -1.0, 0.0)),
}

NORMAL = {
    "north": (0.0, 0.0, -1.0),
    "south": (0.0, 0.0, 1.0),
    "west": (-1.0, 0.0, 0.0),
    "east": (1.0, 0.0, 0.0),
    "up": (0.0, 1.0, 0.0),
    "down": (0.0, -1.0, 0.0),
}

MODEL_TEX = {
    "front": "mineralindustry:block/borer_cutterhead",
    "rear": "mineralindustry:block/borer_rear",
    "top": "mineralindustry:block/borer_top",
    "bottom": "mineralindustry:block/borer_bottom",
    "left": "mineralindustry:block/borer_left",
    "right": "mineralindustry:block/borer_right",
    "trim": "mineralindustry:block/borer_trim",
    "core_front": "mineralindustry:block/borer_core_front",
    "core_side": "mineralindustry:block/borer_core_side",
    "core_top": "mineralindustry:block/borer_core_top",
    "stack_side": "mineralindustry:block/borer_stack_side",
    "roadbed": "mineralindustry:block/borer_roadbed",
}

_DEPTH_CACHE = {}
_CORE_CACHE = None


def depth_map(view):
    if view not in _DEPTH_CACHE:
        W, H = VIEW_UV[view]
        f = DEPTH[view]
        m = [[None] * W for _ in range(H)]
        for ay in range(H):
            for ax in range(W):
                d, tex = f(ax, ay)
                if view == "n":
                    d = macro_front(ax, ay)
                else:
                    d = max(-1.5, min(2.5, round(d * 2.0) / 2.0))
                air, d = shape(view, ax, ay, d)
                if air:
                    m[ay][ax] = None
                else:
                    m[ay][ax] = (round(d, 2), tex or "")
        _DEPTH_CACHE[view] = m
    return _DEPTH_CACHE[view]


def core_depth_map():
    global _CORE_CACHE
    if _CORE_CACHE is None:
        _CORE_CACHE = [[None] * 16 for _ in range(16)]
        for ay in range(16):
            for ax in range(16):
                d, tex = depth_core(ax, ay)
                _CORE_CACHE[ay][ax] = (round(d, 2), tex or "")
    return _CORE_CACHE


def _face_name_from_n(n):
    x, y, z = n
    if x > 0.5:
        return "east"
    if x < -0.5:
        return "west"
    if y > 0.5:
        return "up"
    if y < -0.5:
        return "down"
    if z > 0.5:
        return "south"
    return "north"


def _aabb(ps):
    xs = [p[0] for p in ps]
    ys = [p[1] for p in ps]
    zs = [p[2] for p in ps]
    return (min(xs), max(xs), min(ys), max(ys), min(zs), max(zs))


def _role(fn, p, bb):
    """role of a corner (tl/bl/br/tr) for a face, per vanilla EnumFaceDirection."""
    xmin, xmax, ymin, ymax, zmin, zmax = bb
    x, y, z = p
    hi = lambda v, m: abs(v - m) < 1e-4
    lo = lambda v, m: abs(v - m) < 1e-4
    ymax_ = hi(y, ymax)
    if fn == "north":
        if ymax_:
            return "tl" if hi(x, xmax) else "tr"
        return "bl" if hi(x, xmax) else "br"
    if fn == "south":
        if ymax_:
            return "tl" if lo(x, xmin) else "tr"
        return "bl" if lo(x, xmin) else "br"
    if fn == "west":
        if ymax_:
            return "tl" if lo(z, zmin) else "tr"
        return "bl" if lo(z, zmin) else "br"
    if fn == "east":
        if ymax_:
            return "tl" if hi(z, zmax) else "tr"
        return "bl" if hi(z, zmax) else "br"
    if fn == "up":
        if lo(z, zmin):
            return "tl" if lo(x, xmin) else "tr"
        return "bl" if lo(x, xmin) else "br"
    # down
    if hi(z, zmax):
        return "tl" if lo(x, xmin) else "tr"
    return "bl" if lo(x, xmin) else "br"


def order_quad(N, corners):
    """corners: [(pos, (u, v)), ...] (any order). returns list in MC face order
    [TL, BL, BR, TR] (pos, (u, v))."""
    fn = _face_name_from_n(N)
    bb = _aabb([c[0] for c in corners])
    out = [None, None, None, None]
    idx = {"tl": 0, "bl": 1, "br": 2, "tr": 3}
    for pos, uv in corners:
        out[idx[_role(fn, pos, bb)]] = (pos, uv)
    if any(o is None for o in out):
        raise RuntimeError("quad role assignment failed: %s %s" % (fn, corners))
    return out


def make_quad(N, corners):
    oq = order_quad(N, corners)
    return {"p": [o[0] for o in oq], "uv": [o[1] for o in oq], "n": tuple(N),
            "face": _face_name_from_n(N), "tex": None}


def _vp(frame, ax, ay, d):
    O, ex, ey, n = frame
    return (O[0] + ex[0] * ax + ey[0] * ay + n[0] * d,
            O[1] + ex[1] * ax + ey[1] * ay + n[1] * d,
            O[2] + ex[2] * ax + ey[2] * ay + n[2] * d)


def _local(p, B):
    return (p[0] - B[0], p[1] - B[1], p[2] - B[2])


def emit_face(view, ax0, ay0, B, dmap, W, H, out, frame=None):
    """Emit the relief of one 16x16 tile of a view as caps + walls (in local block coords)."""
    if frame is None:
        frame = MACHINE_VIEW[view]
    O, ex, ey, n = frame
    EPS2 = 0.02
    vtex = VIEW_TEX[view]

    def D(gx, gy):
        if gx < 0 or gy < 0 or gx >= W or gy >= H:
            return None
        return dmap[gy][gx]

    def pos(ax, ay, d):
        return _local(_vp(frame, ax, ay, d), B)

    tile = [[dmap[ay0 + iy][ax0 + ix] for ix in range(16)] for iy in range(16)]

    # ---- 1) caps: greedy rectangles over equal (depth, tex)
    used = [[False] * 16 for _ in range(16)]
    for iy in range(16):
        for ix in range(16):
            if used[iy][ix] or tile[iy][ix] is None:
                continue
            d, tex = tile[iy][ix]
            w = 0
            while ix + w < 16 and not used[iy][ix + w] and tile[iy][ix + w] == (d, tex):
                w += 1
            h = 1
            while iy + h < 16:
                ok = True
                for k in range(w):
                    if used[iy + h][ix + k] or tile[iy + h][ix + k] != (d, tex):
                        ok = False
                        break
                if not ok:
                    break
                h += 1
            for yy in range(iy, iy + h):
                for xx in range(ix, ix + w):
                    used[yy][xx] = True
            xa, ya = ax0 + ix, ay0 + iy
            xb, yb = xa + w, ya + h
            if tex == "trim":
                uvs = [(0.0, 0.0), (0.0, 16.0), (16.0, 16.0), (16.0, 0.0)]
            else:
                uvs = [(xa * 16.0 / W, ya * 16.0 / H), (xa * 16.0 / W, yb * 16.0 / H),
                       (xb * 16.0 / W, yb * 16.0 / H), (xb * 16.0 / W, ya * 16.0 / H)]
            art = [(xa, ya), (xa, yb), (xb, yb), (xb, ya)]
            corners = [(pos(ax_, ay_, d), uv) for (ax_, ay_), uv in zip(art, uvs)]
            q = make_quad(n, corners)
            q["tex"] = tex or vtex
            out.append(q)

    # ---- 2) walls (stripe = the cell's own edge pixel, uniform across depth)
    def wall(art_pts, nvec, tex, uvs):
        corners = [(pos(ax_, ay_, d_), uv) for (ax_, ay_, d_), uv in zip(art_pts, uvs)]
        q = make_quad(nvec, corners)
        q["tex"] = tex or vtex
        out.append(q)

    n_left = (-ex[0], -ex[1], -ex[2])
    n_right = (ex[0], ex[1], ex[2])
    n_top = (-ey[0], -ey[1], -ey[2])
    n_bot = (ey[0], ey[1], ey[2])

    def emit_v(edge_x, cx, ya, yb, dn, d, nvec, tex):
        u = (cx + 0.5) * 16.0 / W
        va, vb = ya * 16.0 / H, yb * 16.0 / H
        wall([(edge_x, ya, d), (edge_x, yb, d), (edge_x, yb, dn), (edge_x, ya, dn)], nvec, tex,
             [(u, va), (u, vb), (u, vb), (u, va)])

    def emit_h(edge_y, cy, xa, xb, dn, d, nvec, tex):
        v = (cy + 0.5) * 16.0 / H
        ua, ub = xa * 16.0 / W, xb * 16.0 / W
        wall([(xa, edge_y, d), (xb, edge_y, d), (xb, edge_y, dn), (xa, edge_y, dn)], nvec, tex,
             [(ua, v), (ub, v), (ub, v), (ua, v)])

    def run_ok(run, dn, d, tex, iy):
        return run and abs(run[2] - dn) < 1e-6 and run[3] == d and run[4] == tex and run[1] == iy

    # left walls: neighbour at gx-1, plane at art x = gx
    for ix in range(16):
        gx = ax0 + ix
        run = None
        for iy in range(16):
            gy = ay0 + iy
            if tile[iy][ix] is None:
                continue
            d, tex = tile[iy][ix]
            nb = D(gx - 1, gy)
            if nb is None or nb[0] >= d - EPS2:
                if run:
                    emit_v(gx, gx, ay0 + run[0], ay0 + run[1], run[2], run[3], n_left, run[4])
                    run = None
                continue
            dn = nb[0]
            if run_ok(run, dn, d, tex, iy):
                run = (run[0], iy + 1, dn, d, tex)
            else:
                if run:
                    emit_v(gx, gx, ay0 + run[0], ay0 + run[1], run[2], run[3], n_left, run[4])
                run = (iy, iy + 1, dn, d, tex)
        if run:
            emit_v(gx, gx, ay0 + run[0], ay0 + run[1], run[2], run[3], n_left, run[4])

    # right walls: neighbour at gx+1, plane at art x = gx+1
    for ix in range(16):
        gx = ax0 + ix
        run = None
        for iy in range(16):
            gy = ay0 + iy
            if tile[iy][ix] is None:
                continue
            d, tex = tile[iy][ix]
            nb = D(gx + 1, gy)
            if nb is None or nb[0] >= d - EPS2:
                if run:
                    emit_v(gx + 1, gx, ay0 + run[0], ay0 + run[1], run[2], run[3], n_right, run[4])
                    run = None
                continue
            dn = nb[0]
            if run_ok(run, dn, d, tex, iy):
                run = (run[0], iy + 1, dn, d, tex)
            else:
                if run:
                    emit_v(gx + 1, gx, ay0 + run[0], ay0 + run[1], run[2], run[3], n_right, run[4])
                run = (iy, iy + 1, dn, d, tex)
        if run:
            emit_v(gx + 1, gx, ay0 + run[0], ay0 + run[1], run[2], run[3], n_right, run[4])

    # top walls: neighbour at gy-1, plane at art y = gy
    for iy in range(16):
        gy = ay0 + iy
        run = None
        for ix in range(16):
            gx = ax0 + ix
            if tile[iy][ix] is None:
                continue
            d, tex = tile[iy][ix]
            nb = D(gx, gy - 1)
            if nb is None or nb[0] >= d - EPS2:
                if run:
                    emit_h(gy, gy, ax0 + run[0], ax0 + run[1], run[2], run[3], n_top, run[4])
                    run = None
                continue
            dn = nb[0]
            if run_ok(run, dn, d, tex, ix):
                run = (run[0], ix + 1, dn, d, tex)
            else:
                if run:
                    emit_h(gy, gy, ax0 + run[0], ax0 + run[1], run[2], run[3], n_top, run[4])
                run = (ix, ix + 1, dn, d, tex)
        if run:
            emit_h(gy, gy, ax0 + run[0], ax0 + run[1], run[2], run[3], n_top, run[4])

    # bottom walls: neighbour at gy+1, plane at art y = gy+1
    for iy in range(16):
        gy = ay0 + iy
        run = None
        for ix in range(16):
            gx = ax0 + ix
            if tile[iy][ix] is None:
                continue
            d, tex = tile[iy][ix]
            nb = D(gx, gy + 1)
            if nb is None or nb[0] >= d - EPS2:
                if run:
                    emit_h(gy + 1, gy, ax0 + run[0], ax0 + run[1], run[2], run[3], n_bot, run[4])
                    run = None
                continue
            dn = nb[0]
            if run_ok(run, dn, d, tex, ix):
                run = (run[0], ix + 1, dn, d, tex)
            else:
                if run:
                    emit_h(gy + 1, gy, ax0 + run[0], ax0 + run[1], run[2], run[3], n_bot, run[4])
                run = (ix, ix + 1, dn, d, tex)
        if run:
            emit_h(gy + 1, gy, ax0 + run[0], ax0 + run[1], run[2], run[3], n_bot, run[4])


# ============================================================================
# flat quads / boxes / model quads
# ============================================================================
FACES6 = ["north", "south", "west", "east", "up", "down"]


def face_corners(fn, box=(0.0, 16.0, 0.0, 16.0, 0.0, 16.0)):
    """corners in MC face order [TL, BL, BR, TR]."""
    x0, x1, y0, y1, z0, z1 = box
    if fn == "north":
        return [(x1, y1, z0), (x1, y0, z0), (x0, y0, z0), (x0, y1, z0)]
    if fn == "south":
        return [(x0, y1, z1), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1)]
    if fn == "west":
        return [(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)]
    if fn == "east":
        return [(x1, y1, z1), (x1, y0, z1), (x1, y0, z0), (x1, y1, z0)]
    if fn == "up":
        return [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)]
    return [(x0, y0, z1), (x0, y0, z0), (x1, y0, z0), (x1, y0, z1)]


def flat_quad(fn, tex, uv=(0.0, 0.0, 16.0, 16.0), box=(0.0, 16.0, 0.0, 16.0, 0.0, 16.0)):
    u1, v1, u2, v2 = uv
    return {"p": face_corners(fn, box), "uv": [(u1, v1), (u1, v2), (u2, v2), (u2, v1)],
            "n": NORMAL[fn], "face": fn, "tex": tex}


def box_quads(box, tex, uv=(0.0, 0.0, 16.0, 16.0), faces=FACES6):
    return [flat_quad(fn, tex, uv, box) for fn in faces]


def part_cr_w(part):
    if part <= 8:
        r, c = divmod(part, 3)
        return c, r, 0
    idx = part - 9
    if idx >= 4:
        idx += 1
    r, c = divmod(idx, 3)
    return c, r, 1


def face_tile(fn, c, r, w):
    if fn == "north":
        return ("n", 16 * (2 - c), 16 * r) if w == 0 else None
    if fn == "south":
        return ("s", 16 * c, 16 * r) if w == 1 else None
    if fn == "west":
        return ("w", 16 * w, 16 * r) if c == 0 else None
    if fn == "east":
        return ("e", 16 * (1 - w), 16 * r) if c == 2 else None
    if fn == "up":
        return ("u", 16 * c, 16 * w) if r == 0 else None
    return ("d", 16 * c, 16 * (1 - w)) if r == 2 else None


def stack_quads():
    """exhaust stack on the rear-top-centre casing block (local coords)."""
    out = []
    # pipe body 7x7, from block top (y=16) up to y=27.6
    out += box_quads((4.5, 11.5, 16.0, 27.6, 4.5, 11.5), "stack_side",
                     faces=["north", "south", "west", "east"])
    # base flange (soot-dark rows of the stack sheet)
    out += box_quads((3.5, 12.5, 16.0, 18.8, 3.5, 12.5), "stack_side",
                     uv=(0.0, 9.0, 16.0, 16.0), faces=["north", "south", "west", "east"])
    out.append(flat_quad("up", "trim", uv=(0.0, 0.0, 4.0, 4.0), box=(3.5, 12.5, 18.8, 18.81, 3.5, 12.5)))
    # upper collar
    out += box_quads((3.6, 12.4, 25.6, 27.9, 3.6, 12.4), "stack_side",
                     uv=(0.0, 0.0, 16.0, 16.0), faces=["north", "south", "west", "east"])
    out.append(flat_quad("up", "trim", uv=(0.0, 0.0, 4.0, 4.0), box=(3.6, 12.4, 27.9, 27.91, 3.6, 12.4)))
    # soot-dark mouth
    out.append(flat_quad("up", "stack_side", uv=(0.0, 12.0, 16.0, 16.0),
                         box=(5.2, 10.8, 27.91, 27.92, 5.2, 10.8)))
    return out


def casing_quads(part):
    c, r, w = part_cr_w(part)
    B = (16.0 * c, 32.0 - 16.0 * r, 16.0 * w)
    out = []
    for fn in FACES6:
        t = face_tile(fn, c, r, w)
        if t is None:
            out.append(flat_quad(fn, "trim"))
            continue
        view, ax0, ay0 = t
        W, H = VIEW_UV[view]
        emit_face(view, ax0, ay0, B, depth_map(view), W, H, out)
    if part == 10:
        out.extend(stack_quads())
    return out


CORE_FRAME = ((0.0, 16.0, 16.0), (1.0, 0.0, 0.0), (0.0, -1.0, 0.0), (0.0, 0.0, 1.0))


def core_quads():
    out = []
    emit_face("s", 0, 0, (0.0, 0.0, 0.0), core_depth_map(), 16, 16, out, frame=CORE_FRAME)
    out.append(flat_quad("north", "trim"))
    out.append(flat_quad("west", "core_side"))
    out.append(flat_quad("east", "core_side"))
    out.append(flat_quad("up", "core_top"))
    out.append(flat_quad("down", "trim"))
    return out


# ============================================================================
# model JSON
# ============================================================================
def quad_element(q):
    ps = q["p"]
    n = q["n"]
    xs = [p[0] for p in ps]
    ys = [p[1] for p in ps]
    zs = [p[2] for p in ps]
    x0, x1 = min(xs), max(xs)
    y0, y1 = min(ys), max(ys)
    z0, z1 = min(zs), max(zs)
    if n[0] > 0.5:
        x0 -= SHELL
    elif n[0] < -0.5:
        x1 += SHELL
    elif n[1] > 0.5:
        y0 -= SHELL
    elif n[1] < -0.5:
        y1 += SHELL
    elif n[2] > 0.5:
        z0 -= SHELL
    else:
        z1 += SHELL
    us = [uv[0] for uv in q["uv"]]
    vs = [uv[1] for uv in q["uv"]]
    u1, u2 = min(us), max(us)
    v1, v2 = min(vs), max(vs)
    fr = {"uv": [rd(u1), rd(v1), rd(u2), rd(v2)], "texture": "#" + q["tex"]}
    return {"from": [rd(x0), rd(y0), rd(z0)], "to": [rd(x1), rd(y1), rd(z1)],
            "faces": {q["face"]: fr}}


def model_json(quads):
    return {"ambientocclusion": False,
            "textures": {k: v for k, v in MODEL_TEX.items()},
            "elements": [quad_element(q) for q in quads]}


BLOCK_DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625, 0.625, 0.625]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25, 0.25, 0.25]},
    "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5, 0.5, 0.5]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375, 0.375, 0.375]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]},
    "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]},
    "thirdperson_lefthand": {"rotation": [75, 225, 0], "translation": [0, 2.5, 0], "scale": [0.375, 0.375, 0.375]},
}


def _wjson(path, obj, pretty=False):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        if pretty:
            json.dump(obj, f, ensure_ascii=False, indent=1)
        else:
            json.dump(obj, f, ensure_ascii=False, separators=(",", ":"))


FACE_Y = {"north": 0, "east": 90, "south": 180, "west": 270}
BLOCK_TEX_FILES = [
    "borer_cutterhead.png", "borer_rear.png", "borer_top.png", "borer_left.png",
    "borer_right.png", "borer_bottom.png", "borer_trim.png", "borer_stack_side.png",
    "borer_core_side.png", "borer_core_top.png", "borer_core_front.png", "borer_roadbed.png",
]
ITEM_TEX_FILES = ["borer_drill_steel.png", "borer_drill_tungsten.png"]
GUI_TEX_FILES = ["borer.png", "borer_arrow_empty.png", "borer_arrow_full.png",
                 "borer_flame_empty.png", "borer_flame_full.png"]
ITEM_FILES = ["borer_casing", "borer_core", "roadbed", "borer_drill_steel", "borer_drill_tungsten"]


def write_pack(tex, log=print):
    """write textures / models / blockstates / items into the resource pack."""
    B = os.path.join(PACK, "textures", "block")
    I = os.path.join(PACK, "textures", "item")
    G = os.path.join(PACK, "textures", "gui", "container")
    MB = os.path.join(PACK, "models", "block")
    MI = os.path.join(PACK, "models", "item")
    BS = os.path.join(PACK, "blockstates")
    IT = os.path.join(PACK, "items")
    for d in (B, I, G, MB, MI, BS, IT):
        os.makedirs(d, exist_ok=True)

    # ---- textures
    for name in BLOCK_TEX_FILES:
        tex[name].save(os.path.join(B, name))
    for name in ITEM_TEX_FILES:
        tex[name].save(os.path.join(I, name))
    for name in GUI_TEX_FILES:
        tex[name].save(os.path.join(G, name))
    with open(os.path.join(B, "borer_cutterhead.png.mcmeta"), "w", encoding="ascii", newline="\n") as f:
        f.write('{"animation":{"frametime":2}}\n')

    # ---- block models
    models = {}
    parts = {}
    for p in range(17):
        qs = casing_quads(p)
        parts[p] = qs
        models["borer_casing_%d" % p] = model_json(qs)
        _wjson(os.path.join(MB, "borer_casing_%d.json" % p), models["borer_casing_%d" % p])
    core_q = core_quads()
    parts["core"] = core_q
    _wjson(os.path.join(MB, "borer_core.json"), model_json(core_q))
    _wjson(os.path.join(MB, "roadbed.json"),
           {"parent": "minecraft:block/cube_all", "textures": {"all": "mineralindustry:block/borer_roadbed"}})

    # ---- blockstates
    variants = {}
    for facing in ("north", "east", "south", "west"):
        for p in range(17):
            variants["facing=%s,part=%d" % (facing, p)] = {
                "model": "mineralindustry:block/borer_casing_%d" % p, "y": FACE_Y[facing]}
    _wjson(os.path.join(BS, "borer_casing.json"), {"variants": variants}, pretty=False)
    _wjson(os.path.join(BS, "borer_core.json"), {"variants": {
        "facing=%s" % f: {"model": "mineralindustry:block/borer_core", "y": FACE_Y[f]}
        for f in ("north", "east", "south", "west")}})
    _wjson(os.path.join(BS, "roadbed.json"), {"variants": {"": {"model": "mineralindustry:block/roadbed"}}})

    # ---- item models + 1.21.4+ item definitions
    for nm, parent in (("borer_casing", "mineralindustry:block/borer_casing_0"),
                       ("borer_core", "mineralindustry:block/borer_core"),
                       ("roadbed", "mineralindustry:block/roadbed")):
        _wjson(os.path.join(MI, nm + ".json"), {"parent": parent, "display": BLOCK_DISPLAY})
    for nm in ("borer_drill_steel", "borer_drill_tungsten"):
        _wjson(os.path.join(MI, nm + ".json"),
               {"parent": "minecraft:item/handheld", "textures": {"layer0": "mineralindustry:item/" + nm}})
    for nm in ITEM_FILES:
        _wjson(os.path.join(IT, nm + ".json"),
               {"model": {"type": "minecraft:model", "model": "mineralindustry:item/" + nm}})

    # ---- stats
    ne = sum(len(models[k]["elements"]) for k in models) + len(core_q)
    log("pack: 17 casing models + core + roadbed, %d elements total, textures=%d" % (ne, len(tex)))
    for p in range(17):
        ncap = sum(1 for q in parts[p] if q["tex"] != "trim" or q["face"] in FACES6)
        log("  part %2d (c=%d r=%d w=%d): %d elements" % ((p,) + part_cr_w(p) + (len(parts[p]),)))
    return parts, models


# ============================================================================
# preview renderer (numpy z-buffer, orthographic)
# ============================================================================
import numpy as np  # noqa: E402
from PIL import ImageDraw, ImageFont, ImageFilter  # noqa: E402

SHADE = {"up": 1.0, "north": 0.84, "south": 0.90, "east": 0.74, "west": 0.66, "down": 0.52}
_PART_Q = {}
_CORE_Q = None
_TEXARR = None


def get_part_quads(p):
    if p not in _PART_Q:
        _PART_Q[p] = casing_quads(p)
    return _PART_Q[p]


def get_core_quads():
    global _CORE_Q
    if _CORE_Q is None:
        _CORE_Q = core_quads()
    return _CORE_Q


def offset_quads(quads, off):
    ox, oy, oz = off
    out = []
    for q in quads:
        nq = dict(q)
        nq["p"] = [(p[0] + ox, p[1] + oy, p[2] + oz) for p in q["p"]]
        out.append(nq)
    return out


def assembled_scene(with_core=True):
    quads = []
    for p in range(17):
        c, r, w = part_cr_w(p)
        quads += offset_quads(get_part_quads(p), (16.0 * c, 32.0 - 16.0 * r, 16.0 * w))
    if with_core:
        quads += offset_quads(get_core_quads(), (16.0, 16.0, 16.0))
    return quads


def roadbed_scene(nx=3, nz=3):
    cube = []
    for fn in FACES6:
        cube.append(flat_quad(fn, "roadbed"))
    quads = []
    for ix in range(nx):
        for iz in range(nz):
            quads += offset_quads(cube, (16.0 * ix, 0.0, 16.0 * iz))
    return quads


def tex_arrays(tex):
    global _TEXARR
    if _TEXARR is None:
        arr = {}
        for k, name in (("rear", "borer_rear.png"), ("top", "borer_top.png"),
                        ("bottom", "borer_bottom.png"), ("left", "borer_left.png"),
                        ("right", "borer_right.png"), ("trim", "borer_trim.png"),
                        ("core_front", "borer_core_front.png"), ("core_side", "borer_core_side.png"),
                        ("core_top", "borer_core_top.png"), ("stack_side", "borer_stack_side.png"),
                        ("roadbed", "borer_roadbed.png")):
            arr[k] = np.asarray(tex[name].convert("RGB"), dtype=np.float32)
        ch = tex["borer_cutterhead.png"].convert("RGB")
        arr["front"] = np.asarray(ch.crop((0, 0, 48, 48)), dtype=np.float32)
        _TEXARR = arr
    return _TEXARR


def _proj_frame(az, el):
    if el >= 89.5:
        return (0.0, -1.0, 0.0), (1.0, 0.0, 0.0), (0.0, 0.0, -1.0)
    if el <= -89.5:
        return (0.0, 1.0, 0.0), (1.0, 0.0, 0.0), (0.0, 0.0, 1.0)
    a, e = math.radians(az), math.radians(el)
    F = (math.sin(a) * math.cos(e), -math.sin(e), math.cos(a) * math.cos(e))
    R = (F[1] * 0.0 - F[2] * 1.0, F[2] * 0.0 - F[0] * 0.0, F[0] * 1.0 - F[1] * 0.0)
    rl = math.sqrt(sum(c * c for c in R))
    R = (R[0] / rl, R[1] / rl, R[2] / rl)
    U = (R[1] * F[2] - R[2] * F[1], R[2] * F[0] - R[0] * F[2], R[0] * F[1] - R[1] * F[0])
    return F, R, U


def _tri(zbuf, cbuf, hit, x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, tex, shade):
    H, W = zbuf.shape
    area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
    if abs(area) < 1e-9:
        return
    if area < 0:
        x1, y1, z1, u1, v1, x2, y2, z2, u2, v2 = x2, y2, z2, u2, v2, x1, y1, z1, u1, v1
        area = -area
    bx0 = max(int(math.floor(min(x0, x1, x2))), 0)
    bx1 = min(int(math.ceil(max(x0, x1, x2))) + 1, W)
    by0 = max(int(math.floor(min(y0, y1, y2))), 0)
    by1 = min(int(math.ceil(max(y0, y1, y2))) + 1, H)
    if bx0 >= bx1 or by0 >= by1:
        return
    xs = np.arange(bx0, bx1, dtype=np.float64) + 0.5
    ys = np.arange(by0, by1, dtype=np.float64) + 0.5
    X, Y = np.meshgrid(xs, ys)
    w0 = (x1 - X) * (y2 - Y) - (x2 - X) * (y1 - Y)
    w1 = (x2 - X) * (y0 - Y) - (x0 - X) * (y2 - Y)
    w2 = (x0 - X) * (y1 - Y) - (x1 - X) * (y0 - Y)
    mask = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
    if not mask.any():
        return
    w0 /= area
    w1 /= area
    w2 /= area
    Z = w0 * z0 + w1 * z1 + w2 * z2
    sub_z = zbuf[by0:by1, bx0:bx1]
    m = mask & (Z < sub_z)
    if not m.any():
        return
    U = w0 * u0 + w1 * u1 + w2 * u2
    V = w0 * v0 + w1 * v1 + w2 * v2
    th, tw = tex.shape[0], tex.shape[1]
    tx = np.clip((U[m] * (tw / 16.0)).astype(np.int32), 0, tw - 1)
    ty = np.clip((V[m] * (th / 16.0)).astype(np.int32), 0, th - 1)
    col = tex[ty, tx] * shade
    sub_z[m] = Z[m]
    cbuf[by0:by1, bx0:bx1][m] = col
    hit[by0:by1, bx0:bx1][m] = True


def render_3d(quads, arr, size=(900, 760), az=32.0, el=24.0, center=(24.0, 24.0, 20.0),
              margin=34, ss=2, zoom=1.0, bg=None, shadow=None, labels=None):
    """returns PIL RGB image at `size`.  bg: PIL RGB image of (size) or None -> light gradient.
    shadow: (rx, rz, gy) ellipse on the ground (y = gy) for a soft blob shadow."""
    W, H = int(size[0] * ss), int(size[1] * ss)
    F, R, U = _proj_frame(az, el)
    Fv = np.array(F)
    Rv = np.array(R)
    Uv = np.array(U)
    P = np.array([q["p"] for q in quads], dtype=np.float64)
    d = P - np.array(center, dtype=np.float64)
    sx = d @ Rv
    sy = d @ Uv
    sz = d @ Fv
    xr = sx.max() - sx.min()
    yr = sy.max() - sy.min()
    s = min((W - 2 * margin * ss) / max(xr, 1e-6), (H - 2 * margin * ss) / max(yr, 1e-6)) * zoom
    mx = (sx.max() + sx.min()) * 0.5
    my = (sy.max() + sy.min()) * 0.5
    px = (sx - mx) * s + W * 0.5
    py = -(sy - my) * s + H * 0.5

    # background
    if bg is None:
        top = np.array([236.0, 240.0, 245.0])
        bot = np.array([206.0, 214.0, 224.0])
        t = np.linspace(0.0, 1.0, H)[:, None, None]
        bgu = (top * (1 - t) + bot * t) * np.ones((1, 1, 3))
    else:
        bgu = np.asarray(bg.resize((W, H), Image.LANCZOS), dtype=np.float32)

    def proj(pt):
        q = np.array(pt, dtype=np.float64) - np.array(center, dtype=np.float64)
        return ((q @ Rv - mx) * s + W * 0.5, -(q @ Uv - my) * s + H * 0.5)

    if shadow is not None:
        rx, rz, gy = shadow
        ov = np.zeros((H, W, 3), dtype=np.float32)
        for k, (shr, alpha) in enumerate(((1.0, 0.22), (0.82, 0.16), (0.62, 0.12), (0.4, 0.10))):
            pts = []
            for i in range(32):
                a = 2 * math.pi * i / 32
                pts.append(proj((24.0 + rx * shr * math.cos(a), gy, 16.0 + rz * shr * math.sin(a))))
            m = Image.new("L", (W, H), 0)
            ImageDraw.Draw(m).polygon(pts, fill=255)
            mm = np.asarray(m, dtype=np.float32)[..., None] / 255.0 * alpha
            bgu = bgu * (1 - mm)

    zbuf = np.full((H, W), 1e12, dtype=np.float32)
    cbuf = np.zeros((H, W, 3), dtype=np.float32)
    hit = np.zeros((H, W), dtype=bool)
    for i in range(len(quads)):
        q = quads[i]
        n3 = q["n"]
        if n3[0] * F[0] + n3[1] * F[1] + n3[2] * F[2] >= -1e-6:
            continue
        xs = px[i]
        ys = py[i]
        zs = sz[i]
        if xs.max() < 0 or xs.min() >= W or ys.max() < 0 or ys.min() >= H:
            continue
        tex = arr.get(q["tex"])
        if tex is None:
            continue
        sh = SHADE[q["face"]]
        uv = q["uv"]
        _tri(zbuf, cbuf, hit, xs[0], ys[0], zs[0], uv[0][0], uv[0][1],
             xs[1], ys[1], zs[1], uv[1][0], uv[1][1],
             xs[2], ys[2], zs[2], uv[2][0], uv[2][1], tex, sh)
        _tri(zbuf, cbuf, hit, xs[0], ys[0], zs[0], uv[0][0], uv[0][1],
             xs[2], ys[2], zs[2], uv[2][0], uv[2][1],
             xs[3], ys[3], zs[3], uv[3][0], uv[3][1], tex, sh)
    out = np.where(hit[..., None], cbuf, bgu)
    out = np.clip(out, 0, 255).astype(np.uint8)
    img = Image.fromarray(out, "RGB").resize(size, Image.LANCZOS)
    return img


def _label(img, xy, text, font, fill=(40, 48, 60), anchor="la"):
    d = ImageDraw.Draw(img)
    d.text(xy, text, font=font, fill=fill, anchor=anchor)


def _font(size, bold=False):
    for p in (r"C:\Windows\Fonts\msyhbd.ttc" if bold else r"C:\Windows\Fonts\msyh.ttc",
              r"C:\Windows\Fonts\simhei.ttf", r"C:\Windows\Fonts\simsun.ttc"):
        try:
            return ImageFont.truetype(p, size)
        except Exception:
            continue
    return ImageFont.load_default()


# ============================================================================
# Part 3B: previews, README, main
# ============================================================================
PREVIEW = os.path.join(ART, "preview")
BG = (236, 240, 246)


def build_showcase(tex, log=print):
    arr = tex_arrays(tex)
    qs = assembled_scene(True)
    tile = (800, 720)
    bg1 = Image.new("RGB", tile, BG)
    f3 = render_3d(qs, arr, size=tile, az=32, el=22, center=(24, 24, 19), bg=bg1,
                   shadow=(31, 20, -0.05))
    r3 = render_3d(qs, arr, size=tile, az=212, el=24, center=(24, 24, 19), bg=bg1,
                   shadow=(31, 20, -0.05))
    W, H = 1700, 930
    sc = Image.new("RGB", (W, H), BG)
    sc.paste(f3, (36, 110))
    sc.paste(r3, (864, 110))
    d = ImageDraw.Draw(sc)
    d.text((W / 2, 22), "转盘钻头 Borer — 组合体预览（3×3×2 多方块）", font=_font(36, True),
           fill=(22, 30, 42), anchor="ma")
    d.text((W / 2, 72), "正面 = 旋转转盘钻头（12 帧动画 · 5 叶螺旋刀翼 + 齿圈 + 夹爪垫）；机身四角 45° 切角、四周倒角",
           font=_font(17), fill=(74, 86, 102), anchor="ma")
    d.text((436, 852), "前侧 3/4", font=_font(24, True), fill=(28, 38, 52), anchor="ma")
    d.text((1264, 852), "后侧 3/4（背面控制核心 + 烟囱）", font=_font(24, True), fill=(28, 38, 52), anchor="ma")
    sc.save(os.path.join(PREVIEW, "showcase.png"))
    log("showcase.png")


def build_views(tex, log=print):
    arr = tex_arrays(tex)
    qs = assembled_scene(True)
    views = [
        ("正面 north（转盘钻头）", 0, 0), ("右侧 east（borer_right）", 90, 0), ("背面 south（控制核心）", 180, 0),
        ("左侧 west（borer_left）", 270, 0), ("顶面 up（烟囱 / 铜管）", 0, 90), ("底面 down（路基接触面）", 0, -90),
    ]
    tw, th = 560, 540
    cols, rows = 3, 2
    W = cols * tw + 20
    H = rows * th + 130
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    d.text((W / 2, 20), "转盘钻头 Borer — 六视图（正交投影）", font=_font(34, True), fill=(22, 30, 42), anchor="ma")
    for i, (lab, az, el) in enumerate(views):
        im = render_3d(qs, arr, size=(tw - 40, th - 70), az=az, el=el, center=(24, 24, 16),
                       bg=Image.new("RGB", (tw - 40, th - 70), BG), margin=26)
        cx = 10 + (i % cols) * tw
        cy = 84 + (i // cols) * th
        canvas.paste(im, (cx + 20, cy))
        d.text((cx + tw / 2, cy + th - 58), lab, font=_font(20, True), fill=(30, 40, 54), anchor="ma")
    canvas.save(os.path.join(PREVIEW, "preview_views.png"))
    log("preview_views.png")


def build_roadbed(tex, log=print):
    arr = tex_arrays(tex)
    rb = roadbed_scene(3, 3)
    tile = (900, 640)
    im = render_3d(rb, arr, size=tile, az=30, el=34, center=(24, 8, 24),
                   bg=Image.new("RGB", tile, BG))
    canvas = Image.new("RGB", (tile[0], tile[1] + 70), BG)
    canvas.paste(im, (0, 0))
    d = ImageDraw.Draw(canvas)
    d.text((tile[0] / 2, 10), "路基 roadbed — 3×3 拼接（16×16 无缝贴图）", font=_font(24, True),
           fill=(22, 30, 42), anchor="ma")
    canvas.save(os.path.join(PREVIEW, "preview_roadbed.png"))
    log("preview_roadbed.png")


def build_gui(tex, log=print):
    W, H = 1220, 720
    canvas = Image.new("RGB", (W, H), BG)
    g = tex["borer.png"].convert("RGBA").resize((512, 512), Image.NEAREST)
    comp = Image.alpha_composite(Image.new("RGBA", (512, 512), BG + (255,)), g).convert("RGB")
    canvas.paste(comp, (34, 92))
    d = ImageDraw.Draw(canvas)
    d.text((34, 22), "borer.png — GUI 背景 256×256（1:1 可用，此处放大 2×；右侧透明区为 sprite 预留）",
           font=_font(21, True), fill=(22, 30, 42))
    x0 = 600
    f = _font(17)
    rows = [
        ("arrow_empty / arrow_full（22×12，进度箭头）", ["borer_arrow_empty.png", "borer_arrow_full.png"], 7),
        ("flame_empty / flame_full（10×12，燃烧指示）", ["borer_flame_empty.png", "borer_flame_full.png"], 6),
        ("borer_drill_steel / borer_drill_tungsten（16×16 钻具）",
         ["borer_drill_steel.png", "borer_drill_tungsten.png"], 6),
        ("方块贴图源（直接用于方块模型）",
         ["borer_core_front.png", "borer_trim.png", "borer_stack_side.png"], 6),
    ]
    y = 92
    for label, names, sc in rows:
        d.text((x0, y), label, font=f, fill=(40, 52, 68))
        x = x0
        maxh = 0
        for nm in names:
            im = tex[nm]
            big = im.resize((im.size[0] * sc, im.size[1] * sc), Image.NEAREST)
            canvas.paste(big, (x, y + 30))
            d.rectangle([x - 1, y + 29, x + big.size[0], y + 30 + big.size[1]], outline=(150, 160, 175))
            x += big.size[0] + 26
            maxh = max(maxh, big.size[1])
        y += 30 + maxh + 34
    canvas.save(os.path.join(PREVIEW, "preview_gui.png"))
    log("preview_gui.png")


def build_textures_sheet(tex, log=print):
    names = ["borer_cutterhead.png", "borer_rear.png", "borer_top.png", "borer_bottom.png",
             "borer_left.png", "borer_right.png", "borer_trim.png", "borer_stack_side.png",
             "borer_core_front.png", "borer_core_side.png", "borer_core_top.png",
             "borer_roadbed.png", "borer_drill_steel.png", "borer_drill_tungsten.png",
             "borer.png", "borer_arrow_empty.png", "borer_arrow_full.png",
             "borer_flame_empty.png", "borer_flame_full.png"]
    W = 1480
    x = y = 26
    rowh = 0
    pos = []
    for nm in names:
        im = tex[nm]
        sc = 4 if max(im.size) <= 48 else 2
        im = im.resize((im.size[0] * sc, im.size[1] * sc), Image.NEAREST)
        if x + im.size[0] + 26 > W:
            x = 26
            y += rowh + 52
            rowh = 0
        pos.append((x, y, nm, im))
        x += im.size[0] + 30
        rowh = max(rowh, im.size[1])
    H = y + rowh + 56
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    f = _font(15)
    for x, y, nm, im in pos:
        canvas.paste(im, (x, y))
        d.rectangle([x - 1, y - 1, x + im.size[0], y + im.size[1]], outline=(150, 160, 175))
        d.text((x, y + im.size[1] + 6), nm, font=f, fill=(40, 50, 64))
    canvas.save(os.path.join(PREVIEW, "preview_textures.png"))
    log("preview_textures.png")


def build_palette(tex, log=print):
    cols = [
        ("机身钢蓝", ["#1b2735", "#232f40", "#2f3f55", "#41536b", "#566c88", "#7d93b1", "#a7bbd3"]),
        ("铜橙", ["#5b3214", "#8a4f1c", "#b96e25", "#de963c", "#f0b969", "#f7dba6"]),
        ("警示黄", ["#8a6a12", "#c79a1b", "#e9c03a", "#f4dc74"]),
        ("警示黑", ["#15181c", "#1e2329", "#2b323a"]),
        ("暗部 / 锈", ["#3a1a10", "#682a19", "#93361b", "#c04a1f"]),
        ("指示灯", ["#7a1a14", "#b62a1c", "#e0432c", "#ff7a55"]),
        ("面板 / 玻璃", ["#0d131c", "#14202e", "#1c3348", "#2a4a68"]),
        ("钢刃高光", ["#8ca6bd", "#c6d5e4", "#e9f1f9", "#ffffff"]),
    ]
    W, H = 1480, 470
    canvas = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(canvas)
    d.text((30, 18), "Borer 调色板（与 borer_* 贴图同源）", font=_font(26, True), fill=(22, 30, 42))
    x, y = 30, 84
    for name, cols_hex in cols:
        d.text((x, y), name, font=_font(18, True), fill=(36, 46, 60))
        cx = x
        for hx in cols_hex:
            d.rectangle([cx, y + 34, cx + 56, y + 90], fill=hx, outline=(120, 130, 146))
            cx += 60
        x += 60 * len(cols_hex) + 34
        if x > W - 380:
            x = 30
            y += 132
    canvas.save(os.path.join(PREVIEW, "palette.png"))
    log("palette.png")


README_TEXT = """# 转盘钻头 Borer — 美术资源交付说明

多方块机器 **转盘钻头（borer）** 的全部美术资源：贴图、3D 方块/物品模型、blockstate、物品定义、GUI 素材、预览图与生成脚本。

> 设计要点（回应「不要做成一个大方块，正面是转盘钻头」）：整机是 3×3×2 的装甲机身，
> **四角做 45° 立体切角、上/下/前/后边缘全部倒角**，正面是一整块**凸出机身的旋转转盘钻头**：
> 5 叶螺旋刀翼（12 帧动画）+ 内/外齿圈 + 夹爪垫 + 中心导尖；顶面是铜管甲板 + 烟囱，
> 背面是控制核心与检修板。不是平面贴图的方块。

## 1. 目录结构

```
art/
  tex2.py         贴图生成（逐块像素画，调色板/像素工具 + 19 张贴图）
  geo.py          3D 造型生成：深度图 → 模型 JSON → 资源包 → 渲染预览 → 本 README
  gen_art.py      旧版正面/背面设计草稿（参考用，保留）
  pack/           ★ 资源包（datapack/resourcepack 结构，可直接放进 1.21.x 资源包）
    assets/mineralindustry/
      blockstates/borer_casing.json  borer_core.json  roadbed.json
      models/block/borer_casing_0..16.json  borer_core.json  roadbed.json
      models/item/borer_casing.json  borer_core.json  roadbed.json
                  borer_drill_steel.json  borer_drill_tungsten.json
      items/borer_casing.json  borer_core.json  roadbed.json
            borer_drill_steel.json  borer_drill_tungsten.json      (1.21.4+ item definition)
      textures/block/  borer_cutterhead.png (+.mcmeta)  borer_rear.png
                        borer_top.png  borer_bottom.png  borer_left.png  borer_right.png
                        borer_trim.png  borer_stack_side.png
                        borer_core_front.png  borer_core_side.png  borer_core_top.png
                        borer_roadbed.png
      textures/item/   borer_drill_steel.png  borer_drill_tungsten.png
      textures/gui/container/  borer.png  borer_arrow_empty.png  borer_arrow_full.png
                               borer_flame_empty.png  borer_flame_full.png
  preview/        预览图（见 §6）
  _wip/           中间调试脚本与过程图（可删）
```

## 2. 重新生成

```powershell
cd mineralindustry\\art
python geo.py          # 贴图 → 模型 → pack/ → preview/ → README_assets.md
```

依赖：Python 3 + Pillow + numpy；GBK 控制台下中文日志可能乱码，重定向到文件看 `PYTHONIOENCODING=utf-8`。
全流程约 5 秒；渲染用自写 numpy 正交 z-buffer 光栅化（2× 超采样，最近邻采样贴图 + 面法线明暗 + 地面软阴影）。

## 3. 造型：怎么做到「不是大方块」

整机机空间：x 0..48（西→东）、y 0..48（下→上）、z 0..32（前→后），3×3×2 个 16³ 方块格。

| 部位 | 造型做法 |
|---|---|
| 机身剪影 | 体素雕刻（`geo._carved`）：四角沿整机深度做 **45° 立体切角 C1=6px**（前/后视图四角、顶/底视图四角、侧视图上下角同步收进去）；顶缘/底缘 C2=C3=4px、前缘/后缘 C4=4px 倒角 → 形成装甲倒角轮廓，不是完整立方体 |
| 正面转盘钻头 | `macro_front()`：中心圆盘 r≤20.4 **整体凸出机面 3.4~4.2px**（叶面随半径略收），5 条螺旋刀翼（sweep 0.98rad，翼脊凸、翼间深槽 0.6）、槽内硬质合金齿（3 圈×5 处小凸包）、内轮毂（±6.0）与外齿圈（r 20.4~24.1，12 齿，2.5~3.0）、机架环（r 24.1~29.2，+1.2）、4 个对角夹爪垫（+2.8）。正面最高点为中心导尖（+7.2）→ 侧看是一根凸出的转盘钻头 |
| 背面 | 后视贴图（检修板 / 格栅 / 铜管 / 红灯 / 警示条）做 0.5px 级浅浮雕；中央 (c=1,r=1,w=1) 格上叠装 **16×16 控制核心面**（屏幕、红 LED、铜拉杆、旋钮、按钮），核心高出后板 0.88px；顶后中央是烟囱（独立 16³ 格，`stack_quads` 叠在 part 10 上，伸出机顶） |
| 顶面 | 甲板浅浮雕（铜管、格栅、警示条）+ 四周低边缘；烟囱格子 16×16 |
| 左右侧面 | 左：护罩侧板/散热格栅/铜管/红灯/提耳/警示带；右：检修舱盖/油罐/液压杆/铜软管/散热槽 |
| 底面 | 横向肋条、接缝、中央轨道槽、后层驱动齿轮、前缘/后缘警示条（与路基贴合） |

动画：`borer_cutterhead.png` 为 48×576 竖向 12 帧（每帧 48×48），`.mcmeta` = `{"animation":{"frametime":2}}` → 每帧 2 tick，0.1s/帧，5 叶转盘每帧转 6°、10 帧回正（另 2 帧过渡）；第 0 帧即静帧。
正面贴图与 `macro_front` 同公式（r0=6.9, r1=20.4, sweep=0.98），所以转起来刀翼与浮雕始终对齐。

## 4. 资源约定

- **方块 `mineralindustry:borer_casing`**：`facing` ∈ north/east/south/west × `part` 0..16（17 个模型 `borer_casing_0..16`）。
  - part 编号：前层 w=0：`p = r*3 + c`（r=0 顶排..2 底排，c=0 正视左..2 右）→ 0..8；后层 w=1：`idx = r*3+c`，`p = 9 + idx - (1 if idx > 4 else 0)` → idx=4（即 r=1,c=1，背面中央）是**核心位**，由 `borer_core` 方块占位，后层其余 8 块为 part 9..16。
  - 模型内部坐标以**朝北（facing=north）**为基准，blockstate 用 `y` = 0/90/180/270 旋转；`borer_casing.json` 有 4×17=68 个 variant。
  - 每块模型面朝外露出、内部面剔除（同一整机各块之间无缝拼合，整机包围盒 48×48×32，正面钻头再前凸 ~7px、烟囱顶再高出 16px）。
- **方块 `mineralindustry:borer_core`**：`facing` 4 向；16³ 模型 = 背面控制面板（core_front，朝后）+ core_side/core_top + trim 底面；放置在后层中央格，与整机 `facing` 对齐。
- **方块 `mineralindustry:roadbed`**：`cube_all`，16×16 无缝路基贴图（3×3 拼接预览见 preview_roadbed.png）；实际机器为 3×3×2，机器贴地一层是 bottom 面，路基铺在机器下面。
- **物品**：`borer_casing`（block item，模型继承 `borer_casing_0`，即正面左下那块，自定义 display 旋转）、`borer_core`、`roadbed`、`borer_drill_steel`、`borer_drill_tungsten`（handheld）。1.21.4+ 的 `items/*.json` 使用 `minecraft:model` item definition。
- **GUI**：`borer.png` 256×256（左 176×196 为面板：深蓝钢框 + 标题槽 + 输入/输出/燃料槽 + 凹槽；右上进度箭头两帧 22×12、燃烧火苗两帧 10×12；右侧素材区）；槽位内底色/描边遵循 1.20 风格（凹槽内 24,24,28、上/左 50,50,54、下/右 235,235,235）。

## 5. 贴图清单（19）

| 文件 | 尺寸 | 用途 |
|---|---|---|
| borer_cutterhead.png (+mcmeta) | 48×576（12 帧 ×48×48） | 正面 3×3 旋转转盘钻头（动画） |
| borer_rear.png | 48×48 | 背面 3×3 |
| borer_top.png | 48×32 | 顶面 3 宽×2 深 |
| borer_bottom.png | 48×32 | 底面 3×2 |
| borer_left.png / borer_right.png | 32×48 | 西侧 / 东侧 |
| borer_trim.png | 16×16 | 切角/切面/核心底面 |
| borer_stack_side.png | 16×16 | 烟囱侧面 |
| borer_core_front.png | 16×16 | 控制核心面板（屏幕/红灯/拉杆/按钮） |
| borer_core_side.png / borer_core_top.png | 16×16 | 核心侧面 / 顶面 |
| borer_roadbed.png | 16×16 | 路基 |
| borer_drill_steel.png / borer_drill_tungsten.png | 16×16 | 钢钻头 / 钨钢钻头（物品） |
| borer.png | 256×256 | 机器 GUI |
| borer_arrow_empty/full.png | 22×12 | 进度箭头 |
| borer_flame_empty/full.png | 10×12 | 燃烧指示 |

## 6. 预览图（preview/）

| 文件 | 内容 |
|---|---|
| showcase.png | 组合体前/后 3/4 渲染（主预览） |
| preview_views.png | 六视图正交渲染（正/右/背/左/顶/底） |
| preview_roadbed.png | 路基 3×3 拼接 |
| preview_gui.png | GUI 背景 + 箭头/火苗/钻具图标 |
| preview_textures.png | 全部 19 张贴图一览 |
| palette.png | 调色板 |

## 7. 校验

- 模型：17 个 casing 模型 + core（+roadbed cube_all）；JSON 全部 `elements` 结构（每面 uv 均 0..16 归一化、rotation 未用，朝向统一按原版 `EnumFaceDirection` 面序 TL/BL/BR/TR）。
- 贴图：所有 PNG 尺寸与约定一致；`.mcmeta` 为帧动画（frametime=2）。
- 渲染自检：`assembled_scene()` 无孔洞、无明显错位（六视图 + 两张 3/4）；正面 5 叶螺旋 + 齿圈 + 夹爪垫可读，切角与倒角在 3/4 视角可见。
- 详细数值见 `python geo.py` 日志（元素数、各 part 元素数）。

## 8. 备注

- 用自定义方块模型做整机拼装：每个 part 的几何按整机连续面构造（面与面在整机坐标下对齐），所以 68 个 blockstate 变体的面看起来是一台连续机器而不是 18 个方块。
- 若后续改贴图，只需改 `tex2.py` 并重跑 `geo.py`（模型元素/UV 会随贴图尺寸约定自动适配 48×48、48×32、32×48、16×16）。
- 18 个方块格（17 casing + 1 core）中，`part` 4 号留给 core；`borer_casing_4.json` 仍会生成（备用/占位模型）。
"""


def main(argv=None):
    import time
    t0 = time.time()
    os.makedirs(PREVIEW, exist_ok=True)
    tex = tex2.build_all_textures()
    lines = []
    def log(msg):
        lines.append(msg)
    parts, models = write_pack(tex, log=log)
    ne = sum(len(m["elements"]) for m in models.values()) + len(parts["core"])
    log("total model elements: %d" % ne)
    build_showcase(tex, log=log)
    build_views(tex, log=log)
    build_roadbed(tex, log=log)
    build_gui(tex, log=log)
    build_textures_sheet(tex, log=log)
    build_palette(tex, log=log)
    with open(os.path.join(ART, "README_assets.md"), "w", encoding="utf-8", newline="\n") as f:
        f.write(README_TEXT)
    log("README_assets.md")
    log("done in %.1fs" % (time.time() - t0))
    for line in lines:
        try:
            print(line)
        except Exception:
            print(line.encode("ascii", "replace").decode("ascii"))


if __name__ == "__main__":
    main()
