# -*- coding: utf-8 -*-
"""Procedural pixel-art + relief-model generator for mineralindustry:borer_controller.

Run:  python gen_art.py            (writes pack assets + preview images)
      python gen_art.py --art-only (only textures)
      python gen_art.py --models-only
"""
import math
import os
import sys
import json

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
PACK = os.path.join(HERE, "pack", "assets", "mineralindustry")
TEX_BLOCK = os.path.join(PACK, "textures", "block")
TEX_ITEM = os.path.join(PACK, "textures", "item")
TEX_GUI = os.path.join(PACK, "textures", "gui", "container")
MODELS = os.path.join(PACK, "models", "block")
ITEMMODELS = os.path.join(PACK, "models", "item")
BLOCKSTATES = os.path.join(PACK, "blockstates")
ITEMS = os.path.join(PACK, "items")
PREVIEW = os.path.join(HERE, "preview")
WIP = os.path.join(HERE, "_wip")

for _d in (TEX_BLOCK, TEX_ITEM, TEX_GUI, MODELS, ITEMMODELS, BLOCKSTATES, ITEMS, PREVIEW, WIP):
    os.makedirs(_d, exist_ok=True)


# ----------------------------------------------------------------------------
# palette
# ----------------------------------------------------------------------------
def rgb(h):
    return (int(h[1:3], 16), int(h[3:5], 16), int(h[5:7], 16))


PAL = {
    # dark outline / deep iron
    "ink": "#0c0f14", "iron0": "#12161c", "iron1": "#1a2029", "iron2": "#232b36",
    "steel1": "#2a3340", "steel2": "#354152", "steel3": "#435267", "steel4": "#54667e",
    "steel5": "#6b819c", "steel6": "#8aa1ba", "steel7": "#aec3d8", "steel8": "#d4e2ee",
    "steel9": "#f2f8fc",
    # gunmetal (casing)
    "gun0": "#141840", "gun0b": "#151a22", "gun1": "#1d232e", "gun2": "#29313f",
    "gun3": "#374355", "gun4": "#485a72", "gun5": "#5d7694",
    # hazard yellow
    "y0": "#6b4413", "y1": "#9c621c", "y2": "#cf9326", "y3": "#f0b93a", "y4": "#ffdc7a",
    # black rubber / caution black
    "bk0": "#101116", "bk1": "#1b1d24", "bk2": "#2a2d36",
    # copper / brass / gold
    "c0": "#4a2a1c", "c1": "#7a4529", "c2": "#b0673a", "c3": "#e0914f", "c4": "#ffc38a",
    "g0": "#6e4f16", "g1": "#a87c22", "g2": "#e0b23a", "g3": "#ffe58a",
    # tungsten carbide
    "t0": "#16131a", "t1": "#231e29", "t2": "#352e3d", "t3": "#4e4559", "t4": "#6b6078",
    # hot / glow
    "o0": "#5a1f14", "o1": "#a4341c", "o2": "#e2552a", "o3": "#ff8a3d", "o4": "#ffd08a",
    # red indicator
    "r0": "#5a1a1e", "r1": "#9c2b34", "r2": "#e04a52", "r3": "#ff9aa0",
    # green indicator
    "n0": "#17452e", "n1": "#2a7a4c", "n2": "#4dbb78", "n3": "#a6f0c0",
    # cyan crystal
    "cy0": "#0f3b46", "cy1": "#1c6b7e", "cy2": "#39b6c9", "cy3": "#9ff3ff",
    # white
    "w0": "#d8dee6", "w1": "#f3f6fa",
}


def C(name):
    return rgb(PAL[name])


def mul(c, f):
    return (max(0, min(255, int(c[0] * f))), max(0, min(255, int(c[1] * f))), max(0, min(255, int(c[2] * f))))


def mix(a, b, t):
    return (int(a[0] + (b[0] - a[0]) * t), int(a[1] + (b[1] - a[1]) * t), int(a[2] + (b[2] - a[2]) * t))


def wrap(a):
    while a > math.pi:
        a -= 2 * math.pi
    while a < -math.pi:
        a += 2 * math.pi
    return a


def angdist(a, b):
    return abs(wrap(a - b))


def bolt(dx, dy, radius=1.6):
    """tiny 3x3-ish rivet colour around offset (dx,dy); returns name or None"""
    d = math.hypot(dx, dy)
    if d > radius + 0.6:
        return None
    if d > radius:
        return "ink"
    # highlight upper-left, shade lower-right
    q = dx + dy
    if q < -0.7:
        return "steel8"
    if q < 0.1:
        return "steel6"
    if q > 0.9:
        return "steel2"
    return "steel4"


# ----------------------------------------------------------------------------
# FRONT cutterhead  (48x48, 12 frames of 6 degrees = 72-degree loop, 5-fold art)
# ----------------------------------------------------------------------------
CW, CH = 48, 48
FRAMES = 12
FRONT_SEGS = 5.0


def front_art_pixel(x, y, frame=0):
    dx = x + 0.5 - 24.0
    dy = y + 0.5 - 24.0
    L1 = abs(dx) + abs(dy)
    if L1 > 41.0:
        return None
    r = math.hypot(dx, dy)
    a = math.atan2(dy, dx)
    ang = frame * (2.0 * math.pi / 60.0)  # 6 deg / frame
    ar = a - ang  # pattern coordinate (disc rotates +a = clockwise on screen)

    # ---------- static: clamps (drawn later), ring, frame ----------
    # four diagonal clamp pads
    diag = math.pi / 4.0
    near_diag = min(angdist(a, diag), angdist(a, 3 * diag), angdist(a, 5 * diag), angdist(a, 7 * diag))
    if 23.0 <= r <= 29.0 and near_diag < 0.205:
        edge = (r > 28.25) or (r < 23.55) or near_diag > 0.165
        if edge:
            return C("ink")
        # hazard stripes, direction differs per quadrant
        if dx * dy > 0:
            p = int((x + y) // 3) % 2
        else:
            p = int((x - y + 240) // 3) % 2
        if p == 0:
            col = C("y3") if (dx + dy) < 10 else C("y2")
            if r > 27.6:
                col = C("y4")
            return col
        else:
            col = C("bk1")
            if (dx + dy) < -6:
                col = C("bk2")
            return col

    if r > 23.35:
        # ---------------- outer frame plate ----------------
        if L1 > 40.35:
            return C("ink")
        if L1 > 39.45 and (dx + dy) < 0:
            return C("steel7")
        if L1 > 39.45:
            return C("steel1")
        # seam groove right outside the ring
        if r < 24.05:
            return C("iron0") if r < 23.75 else C("steel2")
        # base plate with directional tone
        t = -(dx + dy) / 46.0  # -0.9..0.9
        tone = 0.5 + 0.55 * t
        col = mix(C("steel2"), C("steel5"), max(0.0, min(1.0, tone)))
        # panel seam: ring of small slots at r 26.1 (excluding bolts)
        # 8 radial webs at n*45+22.5 deg
        webs = min(angdist(a, math.pi / 8), angdist(a, 3 * math.pi / 8), angdist(a, 5 * math.pi / 8), angdist(a, 7 * math.pi / 8))
        if webs < 0.045 and 24.2 < r < 39.0:
            col = C("steel2") if (dx + dy) > 0 else C("steel7")
        # cardinal rivets at r=27.2
        for ang0 in (0.0, math.pi / 2, math.pi, -math.pi / 2):
            bx = math.cos(ang0) * 27.2
            by = math.sin(ang0) * 27.2
            b = bolt(dx - bx, dy - by, 1.9)
            if b:
                return C(b)
        return col

    if r > 20.4:
        # ---------------- ring gear ----------------
        if r > 23.0:
            return C("ink")
        if r < 20.85:
            return C("ink")
        if r > 22.82 and (dx + dy) < 4:
            return C("steel7")
        if r > 22.7 and (dx + dy) >= 4:
            return C("steel3")
        phase = (a + math.pi) / (2 * math.pi) * 24.0
        phase = phase * 0.5  # 12 teeth, 3px each
        idx = int(phase) % 2
        frac = phase - int(phase)
        if frac < 0.16 or frac > 0.86:
            return C("iron0")
        if idx == 0:
            col = C("steel6") if (dx + dy) < 6 else C("steel5")
            if frac < 0.36 and (dx + dy) < 4:
                col = C("steel7")
        else:
            col = C("steel4") if (dx + dy) < 6 else C("steel3")
        for ang0 in (0.0, math.pi / 2, math.pi, -math.pi / 2):
            bx = math.cos(ang0) * 21.9
            by = math.sin(ang0) * 21.9
            b = bolt(dx - bx, dy - by, 1.55)
            if b:
                return C(b)
        return col

    # ---------------- rotating disc (r <= 20.4) ----------------
    if r > 20.1:
        return C("ink")
    if r < 0.01:
        return C("o3")

    # base channel groove pattern (concentric lathe marks)
    q = (r * 1.15) % 2.4
    if q < 0.55:
        col = C("steel2")
    elif q < 1.05:
        col = C("steel3")
    elif q < 1.85:
        col = C("steel4")
    else:
        col = C("steel3")
    # rotating 'brush' light: one soft bright sector on disc body
    brush = math.cos(ar - 2.35)
    if brush > 0.55:
        col = mix(col, C("steel6"), 0.30)
    elif brush < -0.6:
        col = mix(col, C("iron1"), 0.32)

    r0, r1 = 6.9, 20.4
    sweep = 0.98
    a_base = -math.pi / 2

    # ---- blades (5 arms, clockwise spiral) ----
    best_blade = None
    if r >= r0:
        for k in range(5):
            phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0)
            d = wrap(ar - phi) * r  # px across blade
            w_px = 1.65 + 0.082 * (r - r0)
            if abs(d) <= w_px + 0.50:
                best_blade = (d, w_px)
                break
    if best_blade is not None:
        d, w_px = best_blade
        inner = w_px - 0.50
        t = d / inner
        if abs(d) > inner:
            # shoulder outline / shadow
            return C("ink")
        if t < -0.74:
            col = C("steel9")
        elif t < -0.46:
            col = C("steel8")
        elif t < -0.16:
            col = C("steel7")
        elif t < 0.14:
            col = C("steel6")
        elif t < 0.40:
            col = C("steel5")
        elif t < 0.66:
            col = C("steel4")
        else:
            col = C("steel3")
        # blade root darkening
        if r < 8.0:
            col = mul(col, 0.80)
        # segmentation seams along r
        seg = (r - 8.0) % 3.35
        if seg < 0.58:
            col = C("iron0") if t > 0.3 else C("steel3")
            if seg < 0.24 and -0.75 < t < -0.30:
                col = C("steel9")
        elif seg < 1.0 and -0.9 < t < -0.42:
            col = C("steel9") if seg < 0.86 else C("steel8")
        # a row of small dark relief dots near leading edge (cooling holes)
        if (r - 8.0) % 3.35 > 1.25 and (r - 8.0) % 3.35 < 1.95 and -0.62 < t < -0.28:
            col = C("steel4")
        return _light_disc(col, dx, dy, r)

    # ---- muck slots between blades ----
    for k in range(5):
        phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0) + math.pi / 5
        dm = wrap(ar - phi) * r
        if 16.8 <= r <= 20.0 and abs(dm) < 4.5:
            hw = 1.55 + 0.14 * (r - 16.8)
            if abs(dm) < hw:
                if dm > hw - 0.55:
                    return C("o3") if (r > 19.25 and dm > hw - 0.35) else C("o2")
                if dm < -hw + 0.55:
                    return C("steel4") if abs(dm) < hw - 0.25 else C("ink")
                if abs(dm) > hw - 0.22:
                    return C("ink")
                if r > 19.45:
                    return C("o1")
                if r > 18.9:
                    return C("o0")
                return C("bk0")
            if 16.5 <= r <= 20.3 and hw <= abs(dm) < hw + 0.55:
                return C("ink")

    # ---- picks (carbide teeth) in channels ----
    for k in range(5):
        phi = a_base + k * 2 * math.pi / 5 + sweep * (r - r0) / (r1 - r0) + math.pi / 5
        dm = wrap(ar - phi) * r
        for rp in (9.9, 13.0, 15.8):
            dpx = math.hypot(r - rp, dm)
            if dpx < 1.70:
                if dpx > 1.38:
                    return C("ink")
                if dpx > 0.98:
                    # copper seat
                    return C("c1") if (r - rp + dm) > 0 else C("c2")
                # gold carbide cap
                if dpx < 0.72 and (r - rp + dm) < -0.15:
                    return C("g3")
                if dpx < 0.98:
                    return C("g2") if (r - rp) < 0.25 else C("g1")
                return C("g1")

    # ---- hub collar r 5.5..6.9 ----
    if r > 5.5:
        if r > 6.72 or r < 5.68:
            return C("ink")
        l = -(dx + dy) / (r * 1.4142)
        if l > 0.55:
            col = C("steel8")
        elif l > 0.15:
            col = C("steel7")
        elif l > -0.35:
            col = C("steel6")
        elif l > -0.7:
            col = C("steel5")
        else:
            col = C("steel4")
        # 8 bolts on collar
        for kb in range(8):
            ab = kb * math.pi / 4 + math.pi / 8
            if angdist(ar, ab) * r < 0.62 and 5.95 < r < 6.45:
                return C("steel8") if l > -0.1 else C("steel5")
        return col

    # ---- hazard ring on hub r 4.25..5.5 ----
    if r > 4.25:
        if r > 5.32:
            return C("ink")
        idx = int((ar + math.pi) / (2 * math.pi) * 12.0) % 2
        if idx == 0:
            col = C("y3") if (dx + dy) < 0 else C("y2")
            if r > 4.95 and (dx + dy) < 0:
                col = C("y4")
        else:
            col = C("bk1") if (dx + dy) < 2 else C("bk2")
        return col

    # ---- inner hub plate r 2.6..4.25 ----
    if r > 2.6:
        if r > 4.0:
            return C("ink")
        col = C("steel4") if (dx + dy) > -2 else C("steel5")
        if 3.10 < r < 3.38:
            col = C("iron1") if (dx + dy) < 4 else C("steel3")
        # three rotating markers
        for k in range(3):
            if angdist(ar, a_base + k * 2 * math.pi / 3) * r < 0.55 and 3.45 < r < 3.9:
                col = C("steel7") if (dx + dy) < 0 else C("steel5")
        return col

    # ---- pilot tip r < 2.6 (tungsten 3-lobe) ----
    if r > 2.38:
        return C("ink")
    col = C("t2") if (dx + dy) > 0 else C("t3")
    for k in range(3):
        psi = a_base + k * 2 * math.pi / 3 + 1.45 * (r / 2.6)
        dl = wrap(ar - psi)
        hw = 0.36 + 0.26 * (r / 2.6)
        if abs(dl) < hw:
            if dl < -hw * 0.35:
                col = C("g3")
            elif dl < hw * 0.25:
                col = C("g2")
            else:
                col = C("g1")
            break
    if r < 1.05:
        col = C("o4") if r < 0.62 else C("o3")
    elif r < 1.55 and (dx + dy) < 0:
        col = mix(col, C("g3"), 0.35)
    return col


def _light_disc(col, dx, dy, r):
    lf = 1.0 - 0.13 * (dx + dy) / 34.0
    if r > 19.3:
        lf *= 0.84 + 0.16 * (20.1 - r) / 0.8
    return mul(col, lf)


def front_frame(frame):
    img = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
    px = img.load()
    for y in range(CH):
        for x in range(CW):
            c = front_art_pixel(x, y, frame)
            if c is not None:
                px[x, y] = c + (255,)
    return img


def cutterhead_sheet():
    sheet = Image.new("RGBA", (CW, CH * FRAMES), (0, 0, 0, 0))
    for f in range(FRAMES):
        sheet.paste(front_frame(f), (0, f * CH))
    return sheet


# ----------------------------------------------------------------------------
# dev preview
# ----------------------------------------------------------------------------
def dev_preview():
    sheet = cutterhead_sheet()
    sheet.save(os.path.join(WIP, "cutterhead_sheet.png"))
    f0 = front_frame(0)
    f0.resize((CW * 10, CH * 10), Image.NEAREST).save(os.path.join(WIP, "front_f0_x10.png"))
    f3 = front_frame(3)
    f3.resize((CW * 10, CH * 10), Image.NEAREST).save(os.path.join(WIP, "front_f3_x10.png"))
    # contact sheet: 12 frames at 4x
    cs = Image.new("RGBA", (CW * 4 * 4, CH * 4 * 3), (30, 30, 34, 255))
    for f in range(FRAMES):
        fr = front_frame(f).resize((CW * 4, CH * 4), Image.NEAREST)
        cs.alpha_composite(fr, ((f % 4) * CW * 4, (f // 4) * CH * 4))
    cs.save(os.path.join(WIP, "front_frames_x4.png"))
    f0.crop((12, 12, 36, 36)).resize((480, 480), Image.NEAREST).save(os.path.join(WIP, "front_hub_x20.png"))
    f0.resize((192, 192), Image.NEAREST).save(os.path.join(WIP, "front_f0_x4.png"))


if __name__ == "__main__":
    if "--dev-front" in sys.argv:
        dev_preview()
        print("dev front preview written")
