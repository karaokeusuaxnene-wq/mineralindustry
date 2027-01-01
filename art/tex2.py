# -*- coding: utf-8 -*-
"""Remaining pixel-art textures: machine shell views, trims, items, GUI."""
import math
import random

from PIL import Image

import gen_art as G
from gen_art import C, mix, mul, angdist


def clamp01(v):
    return 0.0 if v < 0 else (1.0 if v > 1 else v)


def h2(x, y):
    n = (x * 374761393 + y * 668265263 + 0x9E3779B9) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFF) / 255.0


class Img2:
    def __init__(self, w, h):
        self.w = w
        self.h = h
        self.a = [[None] * w for _ in range(h)]

    def set(self, x, y, c):
        if c is not None and 0 <= x < self.w and 0 <= y < self.h:
            self.a[y][x] = c

    def get(self, x, y):
        if 0 <= x < self.w and 0 <= y < self.h:
            return self.a[y][x]
        return None

    def rect(self, x0, y0, x1, y1, c):
        for y in range(max(0, y0), min(self.h - 1, y1) + 1):
            for x in range(max(0, x0), min(self.w - 1, x1) + 1):
                self.a[y][x] = c

    def to_image(self):
        im = Image.new("RGBA", (self.w, self.h), (0, 0, 0, 0))
        px = im.load()
        for y in range(self.h):
            for x in range(self.w):
                c = self.a[y][x]
                if c is not None:
                    px[x, y] = (c[0], c[1], c[2], 255)
        return im


def hazard_fill(im, x0, y0, x1, y1, slant=1, phase=0, bright=0.0):
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            p = ((x + slant * y + phase) // 3) % 2
            if p == 0:
                c = C("y3")
                if bright and y >= y0 + 1 and y <= y1 - 1 and bright > 0:
                    c = C("y4")
                if y >= y1:
                    c = C("y2")
            else:
                c = C("bk1") if y < y1 else C("bk0")
            im.set(x, y, c)


def rivet(im, x, y, big=False, light=1.0):
    """2x2 rivet: top-left pixel bright, bottom-right dark."""
    if big:
        for (ox, oy), t in (((-1, -1), "steel6"), ((0, -1), "steel8"), ((-1, 0), "steel8"), ((0, 0), "steel4"),
                            ((1, 0), "steel2"), ((0, 1), "steel2"), ((1, 1), "ink"), ((1, -1), "steel5"), ((-1, 1), "steel3")):
            im.set(x + ox, y + oy, mul(C(t), light))
    else:
        im.set(x, y, mul(C("steel8"), light))
        im.set(x + 1, y, mul(C("steel5"), light))
        im.set(x, y + 1, mul(C("steel4"), light))
        im.set(x + 1, y + 1, mul(C("steel2"), light))


# ============================================================================
# REAR 48x48  (view from behind; left = west; top = up)
# ============================================================================
def sil_rear(x, y):
    rx = x + 0.5 - 24.0
    ry = y + 0.5 - 24.0
    if ry < 0:
        return abs(rx) + (-ry) <= 43.0
    return abs(rx) + ry <= 45.0


def build_rear():
    W = H = 48
    im = Img2(W, H)
    # base armour plate gradient
    for y in range(H):
        for x in range(W):
            rx = x + 0.5 - 24.0
            ry = y + 0.5 - 24.0
            t = -(rx + ry) / 47.0
            n = h2(x, y)
            col = mix(C("gun1"), C("gun4"), clamp01(0.24 + 0.62 * t + 0.12 * (n - 0.5)))
            im.a[y][x] = col

    # tile seams / bevels at 16px grid (three 16px panels)
    for ty in range(3):
        for tx in range(3):
            x0, y0 = tx * 16, ty * 16
            for i in range(16):
                im.set(x0 + 15, y0 + i, mix(im.get(x0 + 15, y0 + i), C("ink"), 0.70))
                im.set(x0 + i, y0 + 15, mix(im.get(x0 + i, y0 + 15), C("ink"), 0.70))
                im.set(x0, y0 + i, mix(im.get(x0, y0 + i), C("steel5"), 0.30))
                im.set(x0 + i, y0, mix(im.get(x0 + i, y0), C("steel5"), 0.30))

    # vertical side ribs
    for y in range(8, 43):
        c1 = mix(C("steel4"), C("steel5"), clamp01(1.0 - (y - 8) / 34.0))
        im.set(1, y, c1)
        im.set(2, y, C("steel3") if y > 16 else C("steel2") if False else C("steel3"))
        im.set(45, y, C("steel2"))
        im.set(46, y, C("steel1"))
    for yy in (10, 17, 24, 31, 38):
        rivet(im, 1 + 0, yy, light=0.95)
        rivet(im, 45, yy, light=0.8)

    # ---------------- top hazard bars (left/right of stack socket)
    for (x0, x1) in ((4, 14), (33, 43)):
        hazard_fill(im, x0, 3, x1, 5, slant=1, phase=2)
        for x in range(x0 - 1, x1 + 2):
            im.set(x, 2, C("ink"))
            im.set(x, 6, C("ink"))
        for x in range(x0 - 1, x1 + 2):
            im.set(x, 7, C("steel1"))

    # ---------------- stack socket at top-centre (for the exhaust stack)
    for y in range(0, 12):
        for x in range(12, 36):
            dx = x + 0.5 - 24.0
            dy = y + 0.5 - 2.4
            r = math.hypot(dx, dy)
            if r < 2.2:
                c = C("bk0")
                if r < 1.2 and dy < 0.2:
                    c = C("o0")
                elif r > 1.8:
                    c = C("iron0")
            elif r < 4.05:
                l = clamp01(0.55 - dx / 8.0 - (dy + 3.0) / 14.0)
                c = mix(C("c1"), C("c4"), l)
                if r > 3.75:
                    c = C("ink")
                elif r < 2.6:
                    c = mix(C("c0"), c, 0.55)
            elif r < 5.1:
                l = clamp01(0.5 - dx / 7.0)
                c = mix(C("steel3"), C("steel6"), l)
                if r > 4.85:
                    c = C("ink")
            elif r < 5.5:
                c = C("ink")
            else:
                continue
            im.set(x, y, c)

    # ---------------- middle-left tile: maintenance hatch
    ox, oy = 0, 16
    for ly in range(2, 13):
        for lx in range(2, 13):
            if lx in (2, 12) or ly in (2, 12):
                im.set(ox + lx, oy + ly, C("ink"))
            else:
                tl = -((lx - 7) + (ly - 7)) / 12.0
                c = mix(C("steel2"), C("steel4"), clamp01(0.42 + 0.55 * tl))
                if lx == 3 or ly == 3:
                    c = C("steel5")
                if lx == 11 or ly == 11:
                    c = C("steel1")
                im.set(ox + lx, oy + ly, c)
    for (bx, by) in ((4, 4), (10, 4), (4, 10), (10, 10)):
        rivet(im, ox + bx, oy + by, big=False, light=1.0)
    for ly in (6, 8):
        for lx in range(5, 10):
            im.set(ox + lx, oy + ly, C("ink"))
            im.set(ox + lx, oy + ly + 1, C("steel2"))
    # warning bar under hatch
    hazard_fill(im, ox + 4, oy + 13, ox + 11, oy + 14, slant=1, phase=1)
    for x in range(ox + 3, ox + 13):
        im.set(x, oy + 12, C("ink"))
    # small bolts on corners of tile
    rivet(im, ox + 3, oy + 3, light=0.0) if False else None

    # ---------------- middle-right tile: vent grille
    ox, oy = 32, 16
    for ly in range(2, 14):
        for lx in range(2, 14):
            on_border = lx in (2, 13) or ly in (2, 13)
            if on_border:
                c = C("ink")
            else:
                c = C("iron0")
                # louvres: horizontal bars at ly = 4,6,8,10,12 (top row bright, next row dark)
                if ly in (4, 6, 8, 10, 12):
                    c = mix(C("steel4"), C("steel6"), clamp01(1.0 - (lx - 3) / 9.0))
                elif ly in (5, 7, 9, 11):
                    c = C("bk0")
                if ly == 3:
                    c = C("bk0")
            im.set(ox + lx, oy + ly, c)
    for (bx, by) in ((3, 3), (12, 3), (3, 12), (12, 12)):
        rivet(im, ox + bx, oy + by, light=1.0)
    # copper pipe stub running into the grille from the right rib
    for yy in range(0, 0):
        pass

    # ---------------- bottom-left tile: gear cover
    cx, cy = 8.0, 40.0
    for y in range(32, 48):
        for x in range(0, 17):
            r = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if r > 6.6:
                continue
            l = clamp01(0.5 - ((x + 0.5 - cx) + (y + 0.5 - cy)) / 12.0)
            if r < 1.9:
                c = C("g2") if l > 0.5 else C("g1")
                if r < 0.9 and l > 0.55:
                    c = C("g3")
            elif r < 2.25:
                c = C("ink")
            elif r < 4.7:
                c = mix(C("steel2"), C("steel4"), l)
                # cross ribs
                if abs(abs(x + 0.5 - cx) - abs(y + 0.5 - cy)) < 0.55:
                    c = mix(C("steel4"), C("steel6"), l)
                if r > 4.45:
                    c = C("ink")
            elif r < 5.2:
                c = C("ink")
            elif r < 6.05:
                # toothed ring look: 10 teeth
                ang = math.atan2(y + 0.5 - cy, x + 0.5 - cx)
                tooth = int((ang + math.pi) / (2 * math.pi) * 10 + 0.5) % 2
                c = mix(C("steel3"), C("steel6"), l) if tooth == 0 else mix(C("steel1"), C("steel3"), l)
                if r > 5.9:
                    c = C("ink")
            else:
                c = C("ink")
            im.set(x, y, c)

    # ---------------- bottom-centre tile: tow hitch
    ox, oy = 16, 32
    for ly in range(2, 12):
        for lx in range(2, 14):
            if lx in (2, 13) or ly in (2, 11):
                im.set(ox + lx, oy + ly, C("ink"))
            else:
                tl = -((lx - 7.5) + (ly - 6.5)) / 11.0
                c = mix(C("steel2"), C("steel4"), clamp01(0.42 + 0.55 * tl))
                if lx == 3 or ly == 3:
                    c = C("steel5")
                im.set(ox + lx, oy + ly, c)
    # tow ring
    cx, cy = ox + 7.5, oy + 6.0
    for y in range(oy + 2, oy + 12):
        for x in range(ox + 2, ox + 14):
            r = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            l = clamp01(0.5 - ((x + 0.5 - cx) + (y + 0.5 - cy)) / 7.0)
            if r < 1.9:
                c = C("bk0")
                if 1.2 < r < 1.9 and (y + 0.5 - cy) > 0:
                    c = C("steel1")
            elif r < 2.5:
                c = mix(C("steel4"), C("steel8"), l)
            elif r < 2.9:
                c = C("ink")
            elif r < 3.75:
                c = mix(C("steel3"), C("steel5"), l)
            elif r < 4.05:
                c = C("ink")
            else:
                continue
            im.set(x, y, c)
    # hazard bar below ring
    hazard_fill(im, ox + 4, oy + 12, ox + 11, oy + 13, slant=1, phase=1)

    # ---------------- bottom-right tile: copper fuel tank
    ox, oy = 32, 32
    # body
    for ly in range(3, 12):
        for lx in range(2, 14):
            if lx in (2, 13) or ly in (2, 12):
                im.set(ox + lx, oy + ly, C("ink"))
                continue
            if lx in (2, 3, 13):
                continue
            # rounded caps
            if lx == 4 and ly in (3, 11):
                im.set(ox + lx, oy + ly, C("ink"))
                continue
            if lx == 12 and ly in (3, 11):
                im.set(ox + lx, oy + ly, C("ink"))
                continue
            if lx < 4 or lx > 12:
                continue
            base = C("c2")
            if ly <= 4:
                base = C("c4") if (4 <= lx <= 9) else C("c3")
            elif ly <= 6:
                base = C("c3") if (5 <= lx <= 8) else C("c2")
            elif ly >= 10:
                base = C("c1")
            elif ly == 9:
                base = C("c2") if lx < 9 else C("c1")
            # steel hoop straps
            if lx in (6, 7, 11):
                base = C("steel4") if lx != 11 else C("steel2")
            # label plate
            if 8 <= lx <= 10 and 6 <= ly <= 8:
                base = C("y3") if ly == 6 else C("y2")
                if lx == 10 and ly == 8:
                    base = C("y1")
            im.set(ox + lx, oy + ly, base)
    # outline top / bottom
    for lx in range(4, 13):
        im.set(ox + lx, oy + 2, C("ink"))
        im.set(ox + lx, oy + 12, C("ink"))
    for lx in (3, 13):
        im.set(ox + lx, oy + 3, C("ink"))
        im.set(ox + lx, oy + 11, C("ink"))
    # valve on top of tank
    im.set(ox + 8, oy + 1, C("steel5"))
    im.set(ox + 9, oy + 1, C("steel3"))
    im.set(ox + 8, oy + 0, C("steel7"))
    im.set(ox + 9, oy + 0, C("steel4"))

    # small bolts on frame corners outside tiles
    for (bx, by) in ((6, 2), (41, 2), (6, 45 - 1)):
        pass

    # ---------------- silhouette + outline pass
    for y in range(H):
        for x in range(W):
            if not sil_rear(x, y):
                im.a[y][x] = None
                continue
            for (nx, ny) in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if not (0 <= nx < W and 0 <= ny < H) or not sil_rear(nx, ny):
                    im.a[y][x] = C("ink")
                    break
    # inner rim light (top / left) & shade (bottom / right)
    for y in range(H):
        for x in range(W):
            c = im.a[y][x]
            if c is None or c == C("ink"):
                continue
            up = not (y > 0 and sil_rear(x, y - 1))
            lf = not (x > 0 and sil_rear(x - 1, y))
            dn = not (y < H - 1 and sil_rear(x, y + 1))
            rt = not (x < W - 1 and sil_rear(x + 1, y))
            if up or lf:
                im.a[y][x] = mix(c, C("steel7"), 0.55 if up else 0.40)
            elif dn or rt:
                im.a[y][x] = mul(c, 0.74)
    return im.to_image()


# ============================================================================
# TOP 48x32  (map view: x = MX west->east; y = MZ front(0) -> rear(31))
# ============================================================================
def build_top():
    W, H = 48, 32
    im = Img2(W, H)
    for y in range(H):
        for x in range(W):
            rx = x + 0.5 - 24.0
            t = -(rx + (y + 0.5 - 16.0)) / 40.0
            n = h2(x, y)
            col = mix(C("gun1"), C("gun4"), clamp01(0.28 + 0.60 * t + 0.12 * (n - 0.5)))
            im.a[y][x] = col

    # ---------------- FRONT layer top (y 0..15): hood over cutterhead
    # front lip bevel
    for x in range(W):
        im.set(x, 0, C("ink"))
        im.set(x, 1, C("steel3"))
        im.set(x, 2, mix(C("steel2"), C("steel4"), clamp01(1.0 - abs(x - 24) / 30.0)))
    # hood seams
    for x in (15, 31):
        for y in range(0, 16):
            im.set(x, y, C("ink"))
            im.set(x + 1, y, C("steel4") if x + 1 < W else C("steel4"))
    for x in range(W):
        im.set(x, 15, C("ink"))
        im.set(x, 16, C("steel2"))
    # central spine x 21..26
    for y in range(3, 15):
        for x in range(21, 27):
            if x in (21, 26):
                im.set(x, y, C("ink"))
            elif x in (22, 25):
                im.set(x, y, C("steel3"))
            else:
                im.set(x, y, C("steel5") if y < 9 else C("steel4"))
    for yy in (4, 8, 13):
        pass
    for yy in (5, 10):
        rivet(im, 23, yy, light=1.0)
        rivet(im, 24, yy, light=0.85) if False else None
    # side ribs x 3..5 and 42..44
    for (x0, x1) in ((3, 5), (42, 44)):
        for y in range(3, 14):
            for x in range(x0, x1 + 1):
                if x == x0:
                    im.set(x, y, C("ink"))
                elif x == x1:
                    im.set(x, y, C("steel1"))
                else:
                    im.set(x, y, C("steel4") if y < 10 else C("steel3"))
        for yy in (5, 11):
            im.set(x0 + 1, yy, C("steel7"))
            im.set(x0 + 1, yy + 1, C("steel3"))
    # hydraulic pipes on hood (copper 2px lines at x 9..10 and 37..38)
    for (px, py0, py1) in ((9, 4, 14), (38, 4, 14)):
        for y in range(py0, py1 + 1):
            im.set(px - 1, y, C("ink"))
            im.set(px, y, C("c3") if y < 10 else C("c2"))
            im.set(px + 1, y, C("c1"))
            im.set(px + 2, y, C("ink"))
        for yy in (6, 12):
            for dx in (-1, 0, 1, 2):
                im.set(px + dx, yy, mix(C("steel3"), C("steel5"), 0.5) if dx in (0, 1) else C("ink"))
    # hazard bars across hood near the front
    hazard_fill(im, 7, 4, 16, 5, slant=-1, phase=1)
    hazard_fill(im, 31, 4, 40, 5, slant=-1, phase=1)
    for x in range(6, 18):
        im.set(x, 3, C("ink"))
        im.set(x, 6, C("ink"))
    for x in range(30, 42):
        im.set(x, 3, C("ink"))
        im.set(x, 6, C("ink"))
    # front corner chamfer hints (front layer front corners are chamfered)
    for y in range(0, 4):
        for x in range(0, 4):
            if x + y <= 3:
                im.set(x, y, C("steel1") if x + y < 2 else C("ink"))
                im.set(47 - x, y, C("steel1") if x + y < 2 else C("ink"))

    # ---------------- REAR layer top (y 16..31): engine deck
    # rear edge bumper
    for x in range(W):
        im.set(x, 31, C("ink"))
        im.set(x, 30, C("steel1"))
        im.set(x, 29, mix(C("steel2"), C("steel3"), 0.5))
    # back corners chamfer hint
    for y in range(0, 4):
        for x in range(0, 4):
            if x + y <= 3:
                im.set(x, 31 - y, C("steel1") if x + y < 2 else C("ink"))
                im.set(47 - x, 31 - y, C("steel1") if x + y < 2 else C("ink"))
    # deck seams
    for x in (15, 31):
        for y in range(16, 30):
            im.set(x, y, C("ink"))
            im.set(x + 1, y, C("steel4"))
    # hazard chevrons at rear deck edges beside stack
    hazard_fill(im, 4, 17, 14, 18, slant=1, phase=1)
    hazard_fill(im, 33, 17, 43, 18, slant=1, phase=1)
    for x in range(3, 16):
        im.set(x, 16, C("ink"))
        im.set(x, 19, C("ink"))
        im.set(47 - x, 16, C("ink"))
        im.set(47 - x, 19, C("ink"))
    # copper pipes across the deck
    for (px0, px1) in ((3, 17), (30, 44)):
        for x in range(px0, px1 + 1):
            # rounded pipe shading: rows 21 (top light), 22 (mid), 23 (shadow)
            for y, c in ((20, "ink"), (21, "c3"), (22, "c2"), (23, "c1"), (24, "ink")):
                im.set(x, y, C(c))
        for cx in (px0 + 3, px1 - 4):
            for y in range(20, 25):
                im.set(cx, y, C("steel5") if 20 < y < 24 else C("ink"))
            im.set(cx + 1, y, C("steel4") if 20 < y < 24 else C("ink"))
    # vent grilles on the rear deck: left x 4..14, y 25..29? (limited space) -> use y 25..28
    for (gx0, gx1) in ((4, 13), (34, 43)):
        for y in range(25, 29):
            for x in range(gx0, gx1 + 1):
                if x in (gx0, gx1) or y in (25, 28):
                    im.set(x, y, C("ink"))
                else:
                    if y == 26:
                        im.set(x, y, C("steel4") if x < (gx0 + gx1) / 2 else C("steel3"))
                    elif y == 27:
                        im.set(x, y, C("bk0"))
                    else:
                        im.set(x, y, C("iron1"))
    # stack base ring at map centre (24, 24)
    cx, cy = 24.0, 24.0
    for y in range(15, 31):
        for x in range(14, 34):
            r = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            dx = x + 0.5 - cx
            dy = y + 0.5 - cy
            l = clamp01(0.55 - (dx + dy) / 11.0)
            if r < 2.0:
                c = C("bk0")
                if r < 1.2:
                    c = C("o1") if (dx + dy) < 0.2 else C("o0")
            elif r < 3.1:
                c = C("iron0")
            elif r < 4.0:
                c = C("ink")
            elif r < 5.6:
                c = mix(C("c1"), C("c4"), l)
                if r > 5.3:
                    c = C("ink")
            elif r < 6.4:
                c = mix(C("steel3"), C("steel6"), l)
                if r > 6.15:
                    c = C("ink")
            elif r < 6.9:
                c = C("ink")
            else:
                continue
            im.set(x, y, c)
    # bolts around flange
    for a in range(0, 360, 45):
        bx = int(round(cx + math.cos(math.radians(a + 22.5)) * 5.95 - 0.5))
        by = int(round(cy + math.sin(math.radians(a + 22.5)) * 5.95 - 0.5))
        if abs(bx - cx) + abs(by - cy) > 0:
            im.set(bx, by, C("steel8"))
    # bolts on rear deck corners / front deck
    for (bx, by) in ((6, 20), (41, 20), (6, 27), (41, 27), (19, 3), (28, 3)):
        im.set(bx, by, C("steel7"))
        im.set(bx + 1, by, C("steel5"))
        im.set(bx, by + 1, C("steel4"))
        im.set(bx + 1, by + 1, C("steel2"))
    return im.to_image()


# ============================================================================
# LEFT (west) flank 32x48 : art x = MZ (0 front .. 31 rear), art y = up (top=48)
# ============================================================================
def build_left():
    W, H = 32, 48
    im = Img2(W, H)
    for y in range(H):
        for x in range(W):
            t = 0.55 - 0.45 * (y - 23.5) / 24.0 - 0.25 * (x - 15.5) / 16.0
            n = h2(x + 50, y + 7)
            col = mix(C("gun1"), C("gun4"), clamp01(0.22 + 0.62 * t + 0.12 * (n - 0.5)))
            im.a[y][x] = col
    # top bevel / bottom shadow
    for x in range(W):
        im.set(x, 0, C("ink"))
        im.set(x, 1, C("steel5"))
        im.set(x, 2, C("steel4") if x < 16 else C("steel3"))
        im.set(x, 46, C("steel2"))
        im.set(x, 47, C("ink"))
    # tile seams at x=15 and y=15,31
    for y in range(H):
        im.set(15, y, C("ink"))
        if y not in (0, 1, 46, 47):
            im.set(16, y, C("steel4"))
    for yy in (15, 31):
        for x in range(W):
            im.set(x, yy, mix(im.get(x, yy), C("ink"), 0.72))
    # ---------------- FRONT section (x 0..14): shroud flank
    # front chamfer
    for y in range(H):
        im.set(0, y, C("ink"))
        im.set(1, y, C("steel2"))
    # diagonal hazard jersey band x 3..8, y 15..32
    for y in range(15, 33):
        for x in range(3, 9):
            if x in (3, 8) or y in (15, 32):
                im.set(x, y, C("ink"))
            else:
                p = ((x + y) // 3) % 2
                im.set(x, y, C("y3") if p == 0 else C("bk1"))
    # vertical armor ribs
    for (rx, rc) in ((10, "steel4"), (11, "steel5"), (12, "steel3")):
        for y in range(4, 44):
            im.set(rx, y, C("ink") if rx == 10 else C(rc))
    for y in range(4, 44):
        im.set(9, y, C("ink"))
        im.set(13, y, C("ink"))
    for yy in (6, 14, 22, 30, 38, 42):
        rivet(im, 11, yy, light=1.0)
    # top & bottom shoulder lugs
    for (bx, by) in ((5, 5), (5, 41)):
        im.set(bx, by, C("steel6"))
        im.set(bx + 1, by, C("steel4"))
        im.set(bx, by + 1, C("steel3"))
        im.set(bx + 1, by + 1, C("steel1"))
    # small warning decal near front top
    for y in range(6, 10):
        for x in range(3, 8):
            if x in (3, 7) or y in (6, 9):
                im.set(x, y, C("ink"))
            else:
                im.set(x, y, C("y2") if y < 8 else C("y1"))
    im.set(5, 7, C("ink"))
    im.set(5, 8, C("ink"))
    # ---------------- REAR section (x 16..31): engine bay
    # vent grille x 20..29, y 8..22
    for y in range(7, 24):
        for x in range(19, 30):
            if x in (19, 29) or y in (7, 23):
                im.set(x, y, C("ink"))
            else:
                if y in (9, 12, 15, 18, 21):
                    im.set(x, y, C("steel5") if x < 25 else C("steel4"))
                elif y in (10, 13, 16, 19, 22):
                    im.set(x, y, C("bk0"))
                else:
                    im.set(x, y, C("iron0"))
    for (bx, by) in ((20, 8), (29, 8), (20, 22), (29, 22)):
        im.set(bx, by, C("steel7"))
    # copper pipe x 17..18 vertical from y 14..44
    for y in range(14, 45):
        im.set(16, y, C("ink"))
        im.set(17, y, C("c3") if y < 28 else C("c2"))
        im.set(18, y, C("c1"))
        im.set(19, y, C("ink"))
    for yy in (18, 26, 34, 42):
        for x in (16, 17, 18, 19):
            im.set(x, yy, mix(C("steel3"), C("steel5"), 0.5) if x in (17, 18) else C("ink"))
    # indicator lamp at (25, 27)
    cx, cy = 24.5, 27.0
    for y in range(23, 32):
        for x in range(20, 29):
            r = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if r < 2.0:
                c = C("r2")
                if (x + 0.5 - cx) < -0.2 and (y + 0.5 - cy) < -0.2:
                    c = C("r3")
                if r < 0.7:
                    c = C("r2")
                im.set(x, y, c)
            elif r < 2.35:
                im.set(x, y, C("ink"))
            elif r < 3.15:
                l = clamp01(0.5 - ((x + 0.5 - cx) + (y + 0.5 - cy)) / 7.0)
                im.set(x, y, mix(C("steel3"), C("steel6"), l))
            elif r < 3.45:
                im.set(x, y, C("ink"))
    # lifting lug top
    for y in range(2, 6):
        for x in range(22, 27):
            if x in (22, 26) or y == 5:
                im.set(x, y, C("ink"))
            else:
                im.set(x, y, C("steel4") if y < 4 else C("steel3"))
    rivet(im, 23, 3, light=1.0)
    rivet(im, 25, 3, light=0.8)
    # lower skirt hazard band y 42..43, x 21..29
    hazard_fill(im, 20, 41, 29, 42, slant=1, phase=2)
    for x in range(19, 31):
        im.set(x, 40, C("ink"))
        im.set(x, 43, C("ink"))
    # rear edge shading
    for y in range(H):
        im.set(30, y, C("steel2"))
        im.set(31, y, C("steel1"))
    return im.to_image()


# ============================================================================
# RIGHT (east) flank 32x48 : art x = 32-MZ (0 rear .. 31 front), art y = up
# ============================================================================
def build_right():
    W, H = 32, 48
    im = Img2(W, H)
    for y in range(H):
        for x in range(W):
            t = 0.55 - 0.45 * (y - 23.5) / 24.0 - 0.25 * (x - 15.5) / 16.0 * -1.0
            # light from top-left of this view: rear (x small) brighter
            n = h2(x + 90, y + 3)
            col = mix(C("gun1"), C("gun4"), clamp01(0.22 + 0.62 * t + 0.12 * (n - 0.5)))
            im.a[y][x] = col
    for x in range(W):
        im.set(x, 0, C("ink"))
        im.set(x, 1, C("steel5"))
        im.set(x, 2, C("steel4") if x < 16 else C("steel3"))
        im.set(x, 46, C("steel2"))
        im.set(x, 47, C("ink"))
    # seam between rear (x 0..15) and front (x 16..31)
    for y in range(H):
        im.set(15, y, C("ink"))
        if y not in (0, 1, 46, 47):
            im.set(16, y, C("steel4"))
    for yy in (15, 31):
        for x in range(W):
            im.set(x, yy, mix(im.get(x, yy), C("ink"), 0.72))
    # ---------------- REAR section (x 0..14): inspection hatch + tank
    # top hazard band rows 3..4 x 2..14
    hazard_fill(im, 2, 4, 13, 5, slant=-1, phase=2)
    for x in range(1, 15):
        im.set(x, 3, C("ink"))
        im.set(x, 6, C("ink"))
    # round inspection hatch centre (7.5, 20)
    cx, cy = 7.5, 20.0
    for y in range(11, 30):
        for x in range(0, 16):
            r = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if r > 7.35:
                continue
            l = clamp01(0.5 - ((x + 0.5 - cx) + (y + 0.5 - cy)) / 14.0)
            dx = x + 0.5 - cx
            dy = y + 0.5 - cy
            if r < 1.55:
                c = C("g2") if l > 0.45 else C("g1")
                if r < 0.7 and l > 0.5:
                    c = C("g3")
            elif r < 1.9:
                c = C("ink")
            elif r < 6.1:
                c = mix(C("steel2"), C("steel4"), l)
                # cross ribs
                if abs(dx) < 0.75 or abs(dy) < 0.75:
                    c = mix(C("steel4"), C("steel7"), l)
                if r > 5.8:
                    c = C("ink")
            elif r < 6.75:
                c = mix(C("steel3"), C("steel6"), l)
                if r > 6.55:
                    c = C("ink")
                # 6 bolts on ring
                ang = math.atan2(dy, dx)
                for kb in range(6):
                    if angdist(ang, kb * math.pi / 3 + 0.3) * r < 0.75:
                        c = C("steel8") if l > 0.35 else C("steel4")
            elif r < 7.1:
                c = C("ink")
            else:
                continue
            im.set(x, y, c)
    # copper tank x 2..13, y 32..40
    for y in range(32, 41):
        for x in range(2, 14):
            if y in (31, 41):
                continue
            if x in (2, 13):
                im.set(x, y, C("ink"))
                continue
            if (x == 3 or x == 12) and y in (32, 40):
                im.set(x, y, C("ink"))
                continue
            if x < 3 or x > 12:
                continue
            base = C("c2")
            if y == 32:
                base = C("c3")
            elif y == 33:
                base = C("c4") if x < 8 else C("c3")
            elif y == 39:
                base = C("c1")
            elif y == 40:
                base = C("c1")
            if x in (5, 10):
                base = C("steel4")
            if x in (6, 9):
                base = C("steel2")
            if 7 <= x <= 8 and 35 <= y <= 37:
                base = C("y3") if y == 35 else C("y2")
            im.set(x, y, base)
    for x in range(3, 13):
        im.set(x, 31, C("ink"))
        im.set(x, 41, C("ink"))
    # valve on tank
    im.set(7, 30, C("steel6"))
    im.set(8, 30, C("steel4"))
    im.set(7, 29, C("steel7"))
    im.set(8, 29, C("steel3"))
    # lower skirt hazard band y 43..44
    hazard_fill(im, 2, 43, 13, 44, slant=-1, phase=1)
    for x in range(1, 15):
        im.set(x, 42, C("ink"))
        im.set(x, 45, C("ink"))
    # ---------------- FRONT section (x 16..31): hydraulic ram + vents
    # hazard chevrons bottom
    hazard_fill(im, 17, 42, 28, 43, slant=-1, phase=0)
    for x in range(16, 30):
        im.set(x, 41, C("ink"))
        im.set(x, 44, C("ink"))
    # vertical vent slots near the front edge
    for (vx0, vx1) in ((25, 26),):
        for y in range(6, 14):
            for x in range(vx0, vx1 + 1):
                im.set(x, y, C("bk0") if x == vx0 else C("iron1"))
        for y in range(6, 15):
            im.set(vx0 - 1, y, C("steel5"))
            im.set(vx1 + 1, y, C("ink"))
        for y in (5, 15):
            for x in range(vx0 - 1, vx1 + 2):
                im.set(x, y, C("ink"))
    # hydraulic cylinder barrel x 22..30, y 29..36
    for y in range(28, 38):
        for x in range(22, 31):
            if y in (28, 37):
                im.set(x, y, C("ink"))
            elif x == 30:
                im.set(x, y, C("ink"))
            elif y in (29, 30):
                im.set(x, y, C("steel6") if y == 29 else C("steel5"))
            elif y in (31, 32, 33):
                im.set(x, y, C("steel4") if y == 31 else C("steel3"))
            elif y in (34, 35):
                im.set(x, y, C("steel2"))
            else:
                im.set(x, y, C("ink"))
    # end cap flange at x 22..23
    for y in range(27, 39):
        im.set(21, y, C("ink"))
        im.set(22, y, C("steel5") if y < 32 else C("steel3"))
        im.set(23, y, C("steel4") if y < 32 else C("steel2"))
    for y in (27, 38):
        for x in range(21, 24):
            im.set(x, y, C("ink"))
    # piston rod extending left from the barrel to the front shroud: x 17..21, y 31..34
    for y in range(31, 35):
        for x in range(17, 22):
            if y in (31, 34):
                im.set(x, y, C("steel6") if y == 31 else C("steel2"))
            else:
                im.set(x, y, C("steel7") if y == 32 else C("steel5"))
    for y in range(30, 36):
        im.set(16, y, C("ink"))
    for y in (30, 35):
        for x in range(17, 22):
            im.set(x, y, C("ink"))
    # copper hose from barrel top going up to deck: x 26..27, y 16..28
    for y in range(16, 29):
        im.set(25, y, C("ink"))
        im.set(26, y, C("c3") if y < 22 else C("c2"))
        im.set(27, y, C("c1"))
        im.set(28, y, C("ink"))
    for yy in (18, 25):
        for x in (25, 26, 27, 28):
            im.set(x, yy, mix(C("steel3"), C("steel5"), 0.5) if x in (26, 27) else C("ink"))
    # front edge chamfer shading
    for y in range(H):
        im.set(31, y, C("ink"))
        im.set(30, y, C("steel2") if y not in (0, 1, 46, 47) else C("ink"))
    # bolts on front shroud
    for (bx, by) in ((18, 8), (22, 8), (18, 20), (22, 20), (18, 36)):
        rivet(im, bx, by, big=False, light=0.95)
    return im.to_image()


# ============================================================================
# BOTTOM 48x32 : art x = MX, art y = 32-MZ (rows 0..15 rear layer, 16..31 front)
# ============================================================================
def build_bottom():
    W, H = 48, 32
    im = Img2(W, H)
    for y in range(H):
        for x in range(W):
            t = -(x + 0.5 - 24.0) / 46.0
            n = h2(x + 11, y + 29)
            col = mix(C("iron1"), C("steel2"), clamp01(0.35 + 0.45 * t + 0.15 * (n - 0.5)))
            im.a[y][x] = col
    # cross ribs along X
    for ry in (4, 9, 14, 19, 24, 29):
        for x in range(1, 47):
            im.set(x, ry, C("ink"))
            if ry + 1 < H:
                im.set(x, ry + 1, mix(C("steel3"), C("steel2"), 0.4))
    for x in (15, 16, 31, 32):
        for y in range(H):
            im.set(x, y, mix(im.get(x, y), C("ink"), 0.72))
    # rear layer: drive gear at (24, 8)
    cx, cy = 24.0, 8.0
    for y in range(1, 16):
        for x in range(15, 34):
            r = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            ang = math.atan2(y + 0.5 - cy, x + 0.5 - cx)
            tooth = (ang + math.pi) / (2 * math.pi) * 14.0
            fr = tooth - int(tooth)
            rr = 5.6 + (0.9 if fr < 0.5 else 0.0)
            if r < 2.0:
                c = C("g2")
                if (x + 0.5 - cx) < 0 and (y + 0.5 - cy) < 0:
                    c = C("g3")
            elif r < 2.4:
                c = C("ink")
            elif r < 5.3:
                c = C("steel3") if (x + y) < 31 else C("steel2")
                if r > 5.0:
                    c = C("ink")
                if abs(x + 0.5 - cx) < 0.7 or abs(y + 0.5 - cy) < 0.7:
                    c = C("steel4") if (x + y) < 32 else C("steel3")
            elif r < rr:
                c = C("steel4") if (x + y) < 33 else C("steel3")
            elif r < rr + 0.5:
                c = C("ink")
            else:
                continue
            im.set(x, y, c)
    # rear edge hazard strips
    hazard_fill(im, 3, 1, 15, 2, slant=1, phase=0)
    hazard_fill(im, 32, 1, 44, 2, slant=1, phase=0)
    for x in list(range(2, 17)) + list(range(31, 46)):
        im.set(x, 0, C("ink"))
        im.set(x, 3, C("ink"))
    # front layer: central rail channel with sleepers
    for y in range(16, 32):
        for x in range(18, 30):
            if x in (18, 29):
                im.set(x, y, C("ink"))
            elif x in (19, 20):
                im.set(x, y, C("steel4") if y % 5 < 3 else C("steel3"))
            elif x in (27, 28):
                im.set(x, y, C("steel4") if y % 5 < 3 else C("steel3"))
            elif x in (21, 26):
                im.set(x, y, C("ink"))
            else:
                # between rails: sleepers every 5 rows
                if y % 5 == 1:
                    im.set(x, y, C("steel2"))
                elif y % 5 == 2:
                    im.set(x, y, C("steel1"))
                else:
                    im.set(x, y, C("bk0"))
    # front edge chamfer strip
    for x in range(W):
        im.set(x, 31, C("ink"))
        im.set(x, 30, C("steel1"))
    # bolts
    for (bx, by) in ((6, 6), (41, 6), (6, 11), (41, 11), (6, 17), (41, 17), (6, 22), (41, 22), (6, 27), (41, 27), (16, 27), (32, 27)):
        rivet(im, bx, by, light=0.9)
    return im.to_image()


# ============================================================================
# TRIM 16x16 : generic dark service panel (chamfers / rebuilt walls)
# ============================================================================
def build_trim():
    im = Img2(16, 16)
    for y in range(16):
        for x in range(16):
            t = 0.62 - 0.5 * y / 15.0 - 0.18 * x / 15.0
            n = h2(x + 3, y + 77)
            c = mix(C("steel1"), C("steel4"), clamp01(0.25 + 0.6 * t + 0.12 * (n - 0.5)))
            im.set(x, y, c)
    for i in range(16):
        im.set(i, 0, C("ink"))
        im.set(i, 15, C("ink"))
        im.set(0, i, C("ink"))
        im.set(15, i, C("ink"))
        im.set(i, 1, C("steel5"))
        im.set(1, i, C("steel4"))
    # horizontal seams
    for yy in (5, 10):
        for x in range(1, 15):
            im.set(x, yy, C("ink"))
            im.set(x, yy + 1, C("steel3"))
    # rivets
    for (bx, by) in ((2, 2), (12, 2), (2, 12), (12, 12), (7, 7)):
        rivet(im, bx, by, light=0.95)
    return im.to_image()


# ============================================================================
# STACK SIDE 16x16 : exhaust stack wall (vertical bands)
# ============================================================================
def build_stack_side():
    im = Img2(16, 16)
    bands = [
        (0, "steel1"), (1, "iron1"), (2, "steel4"), (3, "steel5"), (4, "c2"), (5, "c3"),
        (6, "c1"), (7, "steel3"), (8, "steel2"), (9, "steel1"), (10, "c1"), (11, "c2"),
        (12, "steel2"), (13, "steel3"), (14, "steel1"), (15, "ink"),
    ]
    for y, name in bands:
        for x in range(16):
            l = 0.85 + 0.25 * (1 - x / 15.0) * (1 if y < 8 else 0.4)
            im.set(x, y, mul(C(name), l))
    for x in (3, 7, 11, 15):
        for y in (2, 3, 12):
            im.set(x, y, C("steel7") if y == 2 else C("steel4"))
    for x in (5, 13):
        for y in (4, 5):
            im.set(x, y, C("c4") if y == 4 else C("c2"))
    # soot streaks
    for (x, y) in ((2, 0), (2, 1), (6, 0), (6, 1), (9, 0), (13, 0), (13, 1), (4, 0), (10, 1)):
        im.set(x, y, C("iron0"))
    return im.to_image()


# ============================================================================
# CORE side / top (16x16)
# ============================================================================
def build_core_side():
    im = Img2(16, 16)
    for y in range(16):
        for x in range(16):
            t = 0.62 - 0.5 * y / 15.0 - 0.18 * x / 15.0
            im.set(x, y, mix(C("steel1"), C("steel4"), clamp01(0.25 + 0.6 * t)))
    for i in range(16):
        im.set(i, 0, C("ink"))
        im.set(i, 15, C("ink"))
        im.set(0, i, C("ink"))
        im.set(15, i, C("ink"))
        im.set(i, 14, C("steel1"))
        im.set(14, i, C("steel1"))
    # copper cable (left)
    for y in range(2, 14):
        im.set(2, y, C("ink"))
        im.set(3, y, C("c3") if y < 8 else C("c2"))
        im.set(4, y, C("c1"))
        im.set(5, y, C("ink"))
    for yy in (4, 11):
        for x in (2, 3, 4, 5):
            im.set(x, yy, mix(C("steel3"), C("steel5"), 0.5) if x in (3, 4) else C("ink"))
    # vent slots
    for y in (3, 6, 9):
        for x in range(7, 13):
            im.set(x, y, C("bk0"))
            im.set(x, y + 1, C("iron1"))
            if x == 7:
                im.set(x, y, C("steel4"))
        im.set(6, y, C("ink"))
        im.set(13, y, C("ink"))
        im.set(6, y + 1, C("ink"))
        im.set(13, y + 1, C("ink"))
    # LED
    im.set(8, 12, C("cy2"))
    im.set(9, 12, C("cy3"))
    im.set(8, 13, C("cy1"))
    im.set(9, 13, C("cy2"))
    rivet(im, 11, 12, light=0.9)
    rivet(im, 12, 7, light=0.9) if False else None
    return im.to_image()


def build_core_top():
    im = Img2(16, 16)
    for y in range(16):
        for x in range(16):
            t = 0.62 - 0.5 * y / 15.0 - 0.18 * x / 15.0
            im.set(x, y, mix(C("steel1"), C("steel4"), clamp01(0.25 + 0.6 * t)))
    for i in range(16):
        im.set(i, 0, C("ink"))
        im.set(i, 15, C("ink"))
        im.set(0, i, C("ink"))
        im.set(15, i, C("ink"))
        im.set(i, 1, C("steel5"))
        im.set(1, i, C("steel4"))
    hazard_fill(im, 3, 2, 12, 3, slant=1, phase=1)
    hazard_fill(im, 3, 12, 12, 13, slant=1, phase=1)
    # centre access cap
    cx, cy = 8.0, 8.0
    for y in range(2, 14):
        for x in range(2, 14):
            r = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if r < 3.6:
                l = clamp01(0.55 - ((x + 0.5 - cx) + (y + 0.5 - cy)) / 7.0)
                im.set(x, y, mix(C("steel3"), C("steel6"), l))
                if r > 3.25:
                    im.set(x, y, C("ink"))
            elif r < 3.95:
                im.set(x, y, C("ink"))
    for (bx, by) in ((5, 5), (10, 5), (5, 10), (10, 10)):
        im.set(bx, by, C("steel8"))
        im.set(bx + 1, by, C("steel5"))
        im.set(bx, by + 1, C("steel4"))
        im.set(bx + 1, by + 1, C("steel2"))
    return im.to_image()


def build_core_front():
    """16x16 control console shown on the rear face of the core block."""
    im = Img2(16, 16)
    for y in range(16):
        for x in range(16):
            t = 0.62 - 0.5 * y / 15.0 - 0.18 * x / 15.0
            im.set(x, y, mix(C("gun1"), C("gun4"), clamp01(0.28 + 0.62 * t)))
    for i in range(16):
        im.set(i, 0, C("ink"))
        im.set(i, 15, C("ink"))
        im.set(0, i, C("ink"))
        im.set(15, i, C("ink"))
        im.set(i, 1, C("steel5"))
        im.set(1, i, C("steel4"))
    # recessed display (x2..10, y2..8)
    for y in range(2, 9):
        for x in range(2, 11):
            if x in (2, 10) or y in (2, 8):
                im.set(x, y, C("ink"))
            else:
                im.set(x, y, C("bk0"))
    # dark glass gradient
    for y in range(3, 8):
        for x in range(3, 10):
            if (x + y) % 7 == 0:
                im.set(x, y, (20, 30, 38, 255))
    # status bars on screen
    bars = ((4, 1, "cy1"), (5, 3, "cy3"), (6, 2, "cy2"), (7, 4, "cy3"), (8, 2, "cy2"), (9, 3, "cy1"))
    for (bx, bh, cc) in bars:
        for k in range(bh):
            im.set(bx, 7 - k, C(cc))
    # green ready LED (top-left of screen)
    im.set(3, 3, C("g3"))
    im.set(4, 3, C("g2"))
    # big red alert LED top-right of the plate
    im.set(12, 3, C("r3"))
    im.set(13, 3, C("r2"))
    im.set(12, 4, C("r2"))
    im.set(13, 4, C("r1"))
    # holographic bracket around LEDs
    for (x, y) in ((11, 2), (14, 2), (11, 5), (14, 5)):
        im.set(x, y, C("steel5"))
    # lever slot x11..14, y7..13
    for y in range(7, 13):
        for x in range(11, 15):
            if x in (11, 14):
                im.set(x, y, C("ink"))
            elif x == 12:
                im.set(x, y, C("iron0"))
            else:
                im.set(x, y, C("bk0") if y < 10 else C("steel1"))
    # lever knob (copper) at (12, 8)
    im.set(12, 8, C("c4"))
    im.set(13, 8, C("c3"))
    im.set(12, 9, C("c2"))
    im.set(13, 9, C("c1"))
    im.set(11, 8, C("ink"))
    im.set(14, 8, C("ink"))
    # bottom row: buttons
    for (bx, bc) in ((3, "r2"), (5, "y2"), (7, "g2"), (9, "y2")):
        im.set(bx, 10, C(bc))
        im.set(bx + 1, 10, C(bc))
        im.set(bx, 11, C("ink"))
        im.set(bx + 1, 11, C("ink"))
    # hazard label strip along the bottom
    for x in range(2, 11):
        p = ((x + 12) // 2) % 2
        im.set(x, 12, C("y3") if p == 0 else C("bk1"))
        im.set(x, 13, C("y2") if p == 0 else C("bk0"))
    for x in range(2, 11):
        im.set(x, 11, C("ink"))
    # rivets
    for (bx, by) in ((2, 10), (10, 10), (7, 3)):
        im.set(bx, by, C("steel7"))
        im.set(bx + 1, by, C("steel5"))
        im.set(bx, by + 1, C("steel4"))
    # frame shading
    for i in range(16):
        im.set(i, 14, C("steel2"))
        im.set(14, i, C("steel1"))
    return im.to_image()


# ============================================================================
# ROADBED 16x16 : compacted crushed-stone ballast
# ============================================================================
def build_roadbed():
    rnd = random.Random(20261231)
    im = Img2(16, 16)
    im.rect(0, 0, 15, 15, C("iron1"))
    # base crevice colour noise
    for y in range(16):
        for x in range(16):
            im.set(x, y, mix(C("iron0"), C("iron1"), rnd.random()))
    stones = []
    for _ in range(26):
        stones.append((rnd.randint(1, 14), rnd.randint(1, 14), rnd.uniform(1.5, 2.9),
                       rnd.choice(["steel1", "steel2", "steel3", "steel3", "steel2", "c1", "steel4"])))
    for (sx, sy, sr, name) in stones:
        base = C(name)
        for y in range(max(0, int(sy - sr - 1)), min(16, int(sy + sr + 2))):
            for x in range(max(0, int(sx - sr - 1)), min(16, int(sx + sr + 2))):
                d = math.hypot(x + 0.5 - sx, y + 0.5 - sy)
                if d < sr:
                    # light from top-left
                    dy = (y + 0.5 - sy)
                    dx = (x + 0.5 - sx)
                    l = clamp01(0.55 - (dx + dy) / (sr * 2.2))
                    c = mix(mul(base, 0.55), mix(base, C("steel5"), 0.45), l)
                    if d < sr * 0.5:
                        c = mix(base, C("steel5") if l > 0.45 else C("steel3"), 0.25 + 0.25 * l)
                    im.set(x, y, c)
                elif d < sr + 0.75:
                    im.set(x, y, C("ink"))
    # rim shadow
    for i in range(16):
        im.set(i, 0, mix(im.get(i, 0), C("ink"), 0.35))
        im.set(i, 15, mix(im.get(i, 15), C("ink"), 0.45))
        im.set(0, i, mix(im.get(0, i), C("ink"), 0.35))
        im.set(15, i, mix(im.get(15, i), C("ink"), 0.35))
    return im.to_image()


# ============================================================================
# ITEM 16x16 drill bits
# ============================================================================
DRILL_STEEL_ART = [
    "................",
    "......bbbb......",
    ".....bSSSSb.....",
    ".....bYYYyb.....",
    ".....bSSSSb.....",
    "....bWSSSSsb....",
    "....bWSSSssb....",
    "....bWWSSssb....",
    "....bWWSsssb....",
    "....bWSsssdb....",
    "....bWsssddb....",
    ".....bSssdb.....",
    ".....bssddb.....",
    "......bSdb......",
    ".......bd.......",
    "................",
]

DRILL_TUNGSTEN_ART = [
    "................",
    "......bbbb......",
    ".....bTTTTb.....",
    ".....bGGGGb.....",
    ".....bTTTTb.....",
    "....bHTTTTtb....",
    "....bHTTTttb....",
    "....bHHTTttb....",
    "....bHHTtttb....",
    "....bHTttttb....",
    "....bHttttob....",
    ".....bTttoob....",
    ".....btttoob....",
    "......bToob.....",
    ".......bob......",
    "................",
]

DRILL_COLORS = {
    "b": C("ink"),
    "S": C("steel6"), "W": C("steel8"), "s": C("steel4"), "d": C("steel2"),
    "Y": C("y3"), "y": C("y1"),
    "T": C("t3"), "t": C("t1"), "H": C("t4"),
    "G": C("g3"), "g": C("g1"),
    "o": C("o3"), "O": C("o4"),
}


def drill_image(art):
    im = Img2(16, 16)
    for y, row in enumerate(art):
        for x, ch in enumerate(row):
            if ch in DRILL_COLORS:
                im.set(x, y, DRILL_COLORS[ch])
    return im.to_image()


# ============================================================================
# GUI borer.png  (256x256 canvas; panel 176x196 at 0,0; sprites in right strip)
# ============================================================================
GUI_W, GUI_H = 256, 256
PAN_W, PAN_H = 176, 196

# slot coordinates (menu coordinates) per DESIGN §6
GUI_SLOTS = {
    "drill": (20, 18), "fuel": (44, 18), "rail": (96, 18), "roadbed": (120, 18),
}
for _r in range(3):
    for _c in range(9):
        GUI_SLOTS[("out", _r, _c)] = (8 + 18 * _c, 48 + 18 * _r)
for _r in range(3):
    for _c in range(9):
        GUI_SLOTS[("inv", _r, _c)] = (8 + 18 * _c, 112 + 18 * _r)
for _c in range(9):
    GUI_SLOTS[("hot", _c)] = (8 + 18 * _c, 170)

ARROW = (68, 22, 22, 12)   # x,y,w,h
FLAME = (46, 38, 10, 12)


def _panel_pixel(x, y):
    """Background pixel for GUI panel (0<=x<176, 0<=y<196)."""
    base = (198, 198, 198)
    # brushed vertical grain
    g = int(round((h2(x, y // 3) - 0.5) * 6))
    c = (base[0] + g, base[1] + g, base[2] + g)
    # outer frame
    if x < 1 or y < 1 or x > PAN_W - 2 or y > PAN_H - 2:
        return (55, 55, 55)
    if x == 1 or y == 1:
        return (255, 255, 255)
    if x == PAN_W - 2 or y == PAN_H - 2:
        return (120, 120, 120)
    # title band
    if 3 <= y <= 14:
        if y == 3:
            return (224, 224, 224)
        if y == 14:
            return (170, 170, 170)
        return (208, 208, 208)
    if y == 15:
        return (150, 150, 150)
    if y == 16:
        return (232, 232, 232)
    # section grooves above inventory and hotbar
    if y in (105, 163):
        return (170, 170, 170)
    if y in (106, 164):
        return (236, 236, 236)
    # hazard strip at the very bottom of the panel
    if 190 <= y <= 192:
        if x <= 5 or x >= PAN_W - 6:
            return (120, 120, 120)
        if y in (190, 192):
            return (90, 90, 90) if y == 192 else (120, 120, 120)
        p = ((x + y) // 3) % 2
        return (240, 185, 58) if p == 0 else (38, 38, 42)
    return c


def build_gui():
    im = Image.new("RGBA", (GUI_W, GUI_H), (0, 0, 0, 0))
    px = im.load()
    # panel
    for y in range(PAN_H):
        for x in range(PAN_W):
            c = _panel_pixel(x, y)
            px[x, y] = c + (255,)
    # rounded transparent corners
    for (cx, cy) in ((0, 0), (PAN_W - 1, 0), (0, PAN_H - 1), (PAN_W - 1, PAN_H - 1)):
        px[cx, cy] = (0, 0, 0, 0)
    # corner rivets
    for (rx, ry) in ((4, 4), (PAN_W - 6, 4), (4, PAN_H - 6), (PAN_W - 6, PAN_H - 6)):
        px[rx, ry] = (250, 250, 250, 255)
        px[rx + 1, ry] = (206, 210, 214, 255)
        px[rx, ry + 1] = (150, 154, 160, 255)
        px[rx + 1, ry + 1] = (96, 98, 104, 255)
    # title-band corner badge (8x8): mini hazard marker
    bx, by = 161, 5
    for iy in range(8):
        for ix in range(8):
            if ix in (0, 7) or iy in (0, 7):
                px[bx + ix, by + iy] = (55, 55, 55, 255)
            else:
                p = ((ix + iy) // 2) % 2
                px[bx + ix, by + iy] = (240, 185, 58, 255) if p == 0 else (34, 34, 38, 255)
    # slot helper
    def slot(sx, sy):
        x0, y0 = sx - 1, sy - 1
        px[x0, y0] = (255, 255, 255, 255)
        px[x0 + 17, y0 + 17] = (55, 55, 55, 255)
        for i in range(18):
            px[x0 + i, y0] = (255, 255, 255, 255)
            px[x0, y0 + i] = (255, 255, 255, 255)
            px[x0 + i, y0 + 17] = (55, 55, 55, 255)
            px[x0 + 17, y0 + i] = (55, 55, 55, 255)
        for yy in range(y0 + 1, y0 + 17):
            for xx in range(x0 + 1, x0 + 17):
                px[xx, yy] = (139, 139, 139, 255)
        # subtle inner shading bottom/right
        for i in range(1, 17):
            px[x0 + i, y0 + 16] = (124, 124, 124, 255)
            px[x0 + 16, y0 + i] = (124, 124, 124, 255)
        # restore crisp borders
        for i in range(18):
            px[x0 + i, y0] = (255, 255, 255, 255)
            px[x0, y0 + i] = (255, 255, 255, 255)
            px[x0 + i, y0 + 17] = (55, 55, 55, 255)
            px[x0 + 17, y0 + i] = (55, 55, 55, 255)

    for k, v in GUI_SLOTS.items():
        slot(v[0], v[1])

    # recessed wells (gauge style): inner (24,24,28), border TL (50,50,54), BR (235,235,235)
    def well(x, y, w, h):
        for iy in range(h):
            for ix in range(w):
                c = (24, 24, 28, 255)
                if ix == 0 or iy == 0:
                    c = (50, 50, 54, 255)
                if ix == w - 1 or iy == h - 1:
                    c = (235, 235, 235, 255)
                if (ix == w - 1 and iy == 0) or (ix == 0 and iy == h - 1):
                    c = (150, 150, 150, 255)
                px[x + ix, y + iy] = c

    ax, ay, aw, ah = ARROW
    well(ax - 1, ay - 1, aw + 2, ah + 2)
    fx, fy, fw, fh = FLAME
    well(fx - 1, fy - 1, fw + 2, fh + 2)

    # faint empty glyphs inside wells (very dark, hidden by overlay when active)
    for ix in range(aw):
        for iy in range(ah):
            if _arrow_pixel(ix, iy, empty=True) is not None:
                px[ax + ix, ay + iy] = (60, 62, 72, 255)
    for ix in range(fw):
        for iy in range(fh):
            if _flame_pixel(ix, iy, empty=True) is not None:
                px[fx + ix, fy + iy] = (60, 62, 72, 255)

    # ---- right strip sprites (x >= 176)
    arrow_empty = _make_arrow(False)
    arrow_full = _make_arrow(True)
    flame_empty = _make_flame(False)
    flame_full = _make_flame(True)
    strip = [
        (176, 0, arrow_empty), (176, 14, arrow_full),
        (200, 0, flame_empty), (200, 14, flame_full),
    ]
    for sx, sy, spr in strip:
        im.alpha_composite(spr, (sx, sy))
    # small logo tile at (176, 40): 16x16 drill emblem
    logo = _make_logo()
    im.alpha_composite(logo, (176, 40))
    return im, arrow_empty, arrow_full, flame_empty, flame_full


def _arrow_inside(x, y):
    """22x12 right-pointing arrow: shaft cols 1..13 rows 4..7, head base col 13 rows 0..11, tip at col 20."""
    if 1 <= x <= 13 and 4 <= y <= 7:
        return True
    if 13 <= x <= 21 and 0 <= y <= 11:
        half = (21.5 - x) * 0.68
        return abs(y + 0.5 - 6.0) <= half
    return False


def _arrow_pixel(ix, iy, empty=False):
    """22x12 right-pointing arrow. return RGBA or None"""
    if not _arrow_inside(ix, iy):
        return None
    if empty:
        return (60, 62, 72, 255)
    if not (_arrow_inside(ix - 1, iy) and _arrow_inside(ix + 1, iy) and _arrow_inside(ix, iy - 1) and _arrow_inside(ix, iy + 1)):
        return (124, 74, 22, 255)
    if iy <= 4:
        return (255, 214, 130, 255)
    if iy >= 7:
        return (196, 120, 38, 255)
    return (232, 158, 56, 255)


def _flame_pixel(ix, iy, empty=False):
    """10x12 flame sprite."""
    rows = [
        "....oo....",
        "...oOOo...",
        "..oOOOo...",
        "..oOOoOo..",
        ".oOOooOOo.",
        ".oOoYYoOo.",
        "oOOoYYYoOo",
        "oOoYYYYoOo",
        "oOoYWWYoOo",
        ".oOYYWYYo.",
        "..oYYWYYo.",
        "...ooooo..",
    ]
    cols = {
        "o": (150, 56, 22, 255), "O": (232, 112, 42, 255), "Y": (255, 190, 72, 255),
        "W": (255, 242, 180, 255),
    }
    if not (0 <= iy < 12 and 0 <= ix < 10):
        return None
    ch = rows[iy][ix]
    if ch == ".":
        return None
    if empty:
        return (60, 62, 72, 255)
    return cols[ch]


def _make_arrow(full):
    im = Image.new("RGBA", (22, 12), (0, 0, 0, 0))
    px = im.load()
    for y in range(12):
        for x in range(22):
            c = _arrow_pixel(x, y, empty=not full)
            if c is not None:
                px[x, y] = c
    return im


def _make_flame(full):
    im = Image.new("RGBA", (10, 12), (0, 0, 0, 0))
    px = im.load()
    for y in range(12):
        for x in range(10):
            c = _flame_pixel(x, y, empty=not full)
            if c is not None:
                px[x, y] = c
    return im


def _make_logo():
    # 16x16: dark disc with yellow hazard ring & drill spiral hint
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    for y in range(16):
        for x in range(16):
            dx = x + 0.5 - 8
            dy = y + 0.5 - 8
            r = math.hypot(dx, dy)
            if r > 7.4:
                continue
            if r > 6.3:
                px[x, y] = (34, 38, 46, 255) if (x + y) % 2 else (240, 185, 58, 255)
            elif r > 5.3:
                px[x, y] = (55, 62, 74, 255)
            elif r > 1.9:
                ang = math.atan2(dy, dx) + r * 0.16
                v = (ang / (2 * math.pi)) * 5.0
                v = v - int(v)
                if v < 0.42:
                    px[x, y] = (176, 196, 214, 255) if (dx + dy) < 0 else (130, 150, 172, 255)
                else:
                    px[x, y] = (43, 51, 63, 255)
            else:
                px[x, y] = (240, 185, 58, 255) if r < 1.1 else (160, 110, 40, 255)
    return im


# ============================================================================
# registry
# ============================================================================
def build_all_textures():
    """returns dict name -> PIL image (plus .mcmeta strings handled by caller)"""
    out = {}
    front = G.cutterhead_sheet()  # 48 x 576
    out["borer_cutterhead.png"] = front
    out["borer_rear.png"] = build_rear()
    top = build_top()
    out["borer_top.png"] = top
    # core top = centre tile (16..32,16..32) of the machine top view: the stack socket ring
    # sits exactly on the core column so the assembled model lines up with the hull art.
    out["borer_core_top.png"] = top.crop((16, 16, 32, 32))
    out["borer_left.png"] = build_left()
    out["borer_right.png"] = build_right()
    out["borer_bottom.png"] = build_bottom()
    out["borer_trim.png"] = build_trim()
    out["borer_stack_side.png"] = build_stack_side()
    out["borer_core_side.png"] = build_core_side()
    out["borer_core_front.png"] = build_core_front()
    out["borer_roadbed.png"] = build_roadbed()
    out["borer_drill_steel.png"] = drill_image(DRILL_STEEL_ART)
    out["borer_drill_tungsten.png"] = drill_image(DRILL_TUNGSTEN_ART)
    gui, a0, a1, f0, f1 = build_gui()
    out["borer.png"] = gui
    out["borer_arrow_empty.png"] = a0
    out["borer_arrow_full.png"] = a1
    out["borer_flame_empty.png"] = f0
    out["borer_flame_full.png"] = f1
    return out
