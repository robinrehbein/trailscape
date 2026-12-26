#!/usr/bin/env python3
"""Zeichnet die Laubatlanten der Godot-Darstellung (feine Blaetter, 1024 x 1024).

Aufteilung wie die 512er-Atlanten in `trees.glb` (bibliothek) und in den Kacheln
der Streckenpakete (kachel): Die Karten zeigen mit ihren UVs auf dieselben Felder,
Godot tauscht nur die Textur (`_foliage_atlas` in world_controller.gd).

    pip install pillow numpy
    python3 laubatlas.py ../../../app/src/main/assets/textures/foliage
"""
import math
import random
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

Q = 512   # Kantenlaenge eines Viertels im fertigen Atlas
S = 4     # Ueberabtastung


class Feld:
    """Ein Viertel des Atlas; Koordinaten 0..1, y nach unten."""

    def __init__(self, seed):
        self.im = Image.new("RGBA", (Q * S, Q * S), (0, 0, 0, 0))
        self.d = ImageDraw.Draw(self.im)
        self.r = random.Random(seed)

    def poly(self, pts, col):
        self.d.polygon([(x * Q * S, y * Q * S) for x, y in pts], fill=col)

    def line(self, pts, w0, w1, v):
        """Zweig, verjuengt von w0 nach w1."""
        n = len(pts) - 1
        for i in range(n):
            if not all(.03 < c < .985 or w0 > .012 for c in pts[i + 1]):
                break
            w = (w0 + (w1 - w0) * i / n) * Q * S
            g = int(v)
            self.d.line([tuple(c * Q * S for c in pts[i]), tuple(c * Q * S for c in pts[i + 1])],
                        fill=(g, int(g * .93), int(g * .84), 255), width=max(2, int(w)))

    def leaf(self, x, y, ln, ang, shade, wide=.46):
        r = self.r
        ca, sa = math.cos(ang), math.sin(ang)
        foreshorten = r.uniform(.45, 1.0)
        w = ln * wide * foreshorten
        prof = [(0, 0), (.18, .62), (.42, 1.0), (.68, .78), (.88, .34), (1, 0)]
        bend = r.uniform(-.12, .12) * ln
        def p(t, s):
            u, v = t * ln, s * w * .5 + bend * math.sin(t * math.pi)
            return x + ca * u - sa * v, y + sa * u + ca * v
        warm = r.uniform(-.05, .07)
        def col(k):
            v = max(0, min(1, shade * k))
            return (int(255 * min(1, v * (1 + warm))), int(255 * v), int(255 * v * (.93 - warm)), 255)
        a, b = r.choice([(1.0, .84), (.86, 1.0)])
        self.poly([p(t, s) for t, s in prof] + [p(1, 0), p(0, 0)], col(a))
        self.poly([p(t, -s) for t, s in prof] + [p(1, 0), p(0, 0)], col(b))

    def needle(self, x, y, ln, ang, shade, w=.0030):
        v = int(255 * min(1, shade))
        q = Q * S
        self.d.line([(x * q, y * q), ((x + math.cos(ang) * ln) * q, (y + math.sin(ang) * ln) * q)],
                    fill=(v, v, int(v * .93), 255), width=max(3, int(w * q)))

    def done(self):
        return self.im.resize((Q, Q), Image.Resampling.LANCZOS)


def zweig(f, x, y, ang, ln, depth, leaves, ll, shade, thick):
    """Verzweigter Laubzweig; sammelt Blaetter (z, x, y, laenge, winkel, helligkeit)."""
    r = f.r
    n = max(3, int(ln / .035))
    pts = [(x, y)]
    for i in range(n):
        ang += r.gauss(0, .10)
        x += math.cos(ang) * ln / n
        y += math.sin(ang) * ln / n
        pts.append((x, y))
        t = (i + 1) / n
        if depth > 0 and t > .18 and r.random() < .92:
            side = 1 if (i % 2) else -1
            zweig(f, x, y, ang + side * r.uniform(.55, 1.0), ln * r.uniform(.42, .60) * (1.15 - .5 * t), depth - 1, leaves, ll, shade, thick * .55)
        if depth <= 1:
            for side in (-1, 1):
                for _ in range(1):
                    a = ang + side * r.uniform(.4, 1.25)
                    leaves.append((r.random(), x + r.gauss(0, .006), y + r.gauss(0, .006), ll * r.uniform(.7, 1.2), a, shade))
    f.line(pts, thick, thick * .4, 120)


def laubzweig(seed):
    f = Feld(seed); L = []
    zweig(f, .5, .975, -math.pi / 2, .80, 2, L, .050, 1.0, .013)
    # etwas Fuellung nahe der Achse, damit die Karte als Masse liest
    for _ in range(60):
        a = f.r.uniform(0, math.tau); q = math.sqrt(f.r.random())
        L.append((f.r.random() * .5, .5 + math.cos(a) * q * .30, .46 + math.sin(a) * q * .30, .048 * f.r.uniform(.7, 1.2), f.r.uniform(0, math.tau), 1.0))
    L = [l for l in L if .03 < l[1] < .94 and .03 < l[2] < .90]
    L.sort()
    for z, x, y, ln, a, s in L:
        f.leaf(x, y, ln, a, s * (.42 + .56 * z) * f.r.uniform(.88, 1.06))
    return f.done()


def nadelzweig(f, y0, half, ln_needle, fluffy):
    r = f.r
    x0, x1 = .02, .965
    if not fluffy:
        items = []
        n = 21
        for i in range(n):
            t = i / (n - 1)
            x = x0 + .05 + (x1 - x0 - .08) * t
            for side in (-1, 1):
                l = half * (1.0 - .62 * t) * r.uniform(.8, 1.12) * min(1, .45 + t * 4)
                items.append((x, side, l, r.uniform(.50, .72)))
        for x, side, l, a in items:
            ang = side * a
            m = max(6, int(l / .0042))
            for k in range(m):
                px = x + math.cos(ang) * l * k / m
                py = y0 + math.sin(ang) * l * k / m
                sh = .50 + .42 * k / m + r.uniform(-.10, .10)
                for s in (-1, 1):
                    f.needle(px, py, ln_needle * r.uniform(.7, 1.1), ang + s * r.uniform(.35, .75), sh)
        for k in range(230):
            px = x0 + (x1 - x0) * k / 230
            for s in (-1, 1):
                f.needle(px, y0, ln_needle, s * r.uniform(.4, .8), r.uniform(.5, .85))
        f.line([(x0, y0), (x1 - .05, y0)], .007, .003, 105)
    else:
        f.line([(x0 - .02, y0), (x1 - .1, y0)], .011, .006, 125)
        for k in range(1900):
            t = r.random() ** .85
            px = x0 + .10 + (x1 - x0 - .22) * t
            s = r.choice((-1, 1))
            f.needle(px, y0 + r.gauss(0, .006), half * r.uniform(.7, 1.05), s * r.uniform(.18, 1.0), .46 + .5 * r.random(), .0020)


def nadeln(seed):
    f = Feld(seed)
    nadelzweig(f, .25, .21, .026, False)
    nadelzweig(f, .75, .125, .0, True)
    return f.done()


def strauch(seed):
    f = Feld(seed); L = []
    for a, l in ((-2.35, .72), (-2.0, .62), (-1.62, .84), (-1.40, .78), (-1.05, .70), (-.78, .70), (-1.85, .5), (-1.25, .5)):
        zweig(f, .5 + f.r.gauss(0, .015), .975, a, l, 1, L, .046, 1.0, .010)
    for _ in range(260):
        q = f.r.random() ** .6
        L.append((f.r.random() * .5, .5 + f.r.gauss(0, .12 + .1 * q), .93 - q * .45, .045, f.r.uniform(0, math.tau), .9))
    L = [l for l in L if .03 < l[1] < .94 and .03 < l[2] < .94]
    L.sort()
    for z, x, y, ln, a, s in L:
        f.leaf(x, y, ln, a, s * (.42 + .56 * z) * f.r.uniform(.88, 1.06))
    return f.done()


def masse(f, cx, cy, rx, ry, n, ll, seed_lumps, dark=.30, wide=.5):
    """Laubmasse aus Ballen: jeder oben hell, unten und in den Luecken dunkel."""
    r = f.r
    lumps = []
    for i in range(seed_lumps):
        a = i * 2.39996 + r.random()
        q = math.sqrt((i + .4) / seed_lumps) * .74
        lumps.append((cx + math.cos(a) * q * rx, cy + math.sin(a) * q * ry, r.uniform(.30, .44)))
    L = []
    for i in range(n):
        lx, ly, lr = lumps[r.randrange(len(lumps))]
        a = r.uniform(0, math.tau); q = r.random() ** .55
        x = lx + math.cos(a) * q * lr * rx
        y = ly + math.sin(a) * q * lr * ry
        up = -(math.sin(a) * q)          # -1 unten .. 1 oben im Ballen
        z = .45 * (1 - q) + .35 * r.random() + .20 * (up * .5 + .5)
        sh = dark + (1 - dark) * min(1, max(0, .28 + .42 * up + .55 * z))
        L.append((z, x, y, ll * r.uniform(.7, 1.25), math.atan2(math.sin(a) * .7 - .3 * 0, math.cos(a)) + r.gauss(0, .9), sh))
    L.sort()
    for z, x, y, ln, a, s in L:
        f.leaf(x, y, ln, a, s, wide)


def ballen(seed):
    """Fuellkarte im Kroneninneren: Zweige nach allen Seiten, ausgefranster Rand, Luecken."""
    f = Feld(seed); L = []; r = f.r
    for i in range(30):
        a = i * 2.39996; q = math.sqrt((i + .5) / 30) * .27
        zweig(f, .5 + math.cos(a) * q, .5 + math.sin(a) * q, a + r.gauss(0, .5), r.uniform(.14, .23), 1, L, .046, 1.0, .006)
    L = [l for l in L if .03 < l[1] < .94 and .03 < l[2] < .94]
    L.sort()
    for z, x, y, ln, a, s in L:
        f.leaf(x, y, ln, a, s * (.36 + .62 * z) * (1.12 - .35 * y) * r.uniform(.85, 1.08))
    return f.done()


def kachel_ballen(seed):
    f = Feld(seed)
    f.line([(.5, .98), (.5, .6)], .014, .010, 85)
    masse(f, .5, .43, .42, .39, 4800, .029, 13, .30)
    return f.done()


def kachel_nadeln(seed):
    f = Feld(seed)
    nadelzweig(f, .25, .19, .019, False)
    r = f.r
    # Behang: dicht am Ast (oben), nach unten in Zweigspitzen aufgeloest
    for layer in range(3):
        for i in range(46):
            x = (i + r.random()) / 46
            l = r.uniform(.27, .46) * (1 - .12 * layer)
            y = .505
            ang = math.pi / 2 + r.gauss(0, .13)
            m = int(l / .0045)
            for k in range(m):
                t = k / m
                px = x + math.cos(ang) * l * t; py = y + math.sin(ang) * l * t
                w = .028 * (1 - t) + .008
                sh = .34 + .16 * layer + .36 * t + r.uniform(-.1, .1)
                for s in (-1, 1):
                    f.needle(px, py, w * r.uniform(.7, 1.2), ang + s * r.uniform(.3, .9), sh, .0026)
    # obere Haelfte des Behangs nicht ueber die Feldgrenze
    im = f.done(); a = np.array(im); a[int(.44 * Q):int(.5 * Q)] = 0
    return Image.fromarray(a)


def kachel_baeume(seed):
    f = Feld(seed); r = f.r
    # Laubbaum: Stamm bei u = .25, Krone .10 .. .66
    f.line([(.25, 1.0), (.25, .5)], .020, .012, 75)
    for k in range(9):
        a = -math.pi / 2 + r.uniform(-.8, .8)
        f.line([(.25, .62 - .03 * k), (.25 + math.cos(a) * .14, .62 - .03 * k + math.sin(a) * .14)], .008, .003, 75)
    masse(f, .25, .385, .205, .285, 9500, .0145, 19, .24, .6)
    # Fichte: Stamm bei u = .75, Krone .02 .. .87
    f.line([(.75, 1.0), (.75, .03)], .016, .004, 80)
    for i in range(30):
        t = i / 29
        y = .045 + .80 * t ** .93
        w = .012 + .185 * t
        for _ in range(int(90 + 620 * t)):
            u = r.uniform(-1, 1)
            x = .75 + u * w * r.uniform(.85, 1.08)
            yy = y + abs(u) * .030 * (.4 + t) + r.uniform(-.006, .012)
            sh = .30 + .42 * abs(u) + .22 * r.random() - .10 * (yy - y) / .03
            f.needle(x, yy, .016 * r.uniform(.6, 1.2), math.pi / 2 + u * -.9 + r.gauss(0, .35), sh, .0030)
    return f.done()


def kachel_gras(seed):
    f = Feld(seed); r = f.r
    B = sorted((r.random(), r.random()) for _ in range(150))
    for z, x in B:
        h = r.uniform(.16, .44); lean = r.gauss(0, .07); w = r.uniform(.004, .008)
        x = .04 + .92 * x
        sh = .40 + .55 * z
        for k in range(8):
            t0, t1 = k / 8, (k + 1) / 8
            p = lambda t: (x + lean * t * t, .497 - h * t)
            (ax, ay), (bx, by) = p(t0), p(t1)
            w0, w1 = w * (1 - t0 ** 2), w * (1 - t1 ** 2)
            v = int(255 * min(1, sh * (.45 + .6 * (t0 + .1))))
            f.poly([(ax - w0, ay), (ax + w0, ay), (bx + w1, by), (bx - w1, by)], (v, v, int(v * .88), 255))
    masse(f, .25, .745, .21, .20, 2700, .023, 9, .30)
    # Farn: Wedel aus einem Punkt
    for a in (-2.95, -2.6, -2.25, -1.95, -1.65, -1.35, -1.05, -.72, -.4, -.15):
        l = r.uniform(.20, .27); x, y = .745, .985
        n = 26; aa = a
        for k in range(n):
            t = k / n
            aa += .018 * (1 if math.cos(a) > 0 else -1)
            x += math.cos(aa) * l / n; y += math.sin(aa) * l / n
            for s in (-1, 1):
                f.leaf(x, y, .050 * math.sin(math.pi * min(1, .15 + t * .9)) + .004, aa + s * 1.15, .55 + .4 * t, .30)
    im = f.done(); a = np.array(im); a[:, -2:] = 0; a[:, :2] = 0
    return Image.fromarray(a)


def weich(a, rad):
    k = np.exp(-.5 * (np.arange(-2 * rad, 2 * rad + 1) / rad) ** 2); k /= k.sum()
    for ax in (0, 1):
        n = a.shape[ax]
        a = np.apply_along_axis(lambda v: np.convolve(v, k)[2 * rad:2 * rad + n], ax, a)
    return a


def grasbueschel(seed):
    """512 x 128: dichtes Bueschel, unten geschlossen, oben in Spitzen aufgeloest."""
    W, H = 512, 128
    im = Image.new("RGBA", (W * S, H * S), (0, 0, 0, 0)); d = ImageDraw.Draw(im); r = random.Random(seed)
    halme = sorted((r.random(), r.random()) for _ in range(250))
    for z, u in halme:
        rand = min(1, 5 * min(u, 1 - u))          # zu den Seiten niedriger
        h = (.22 + .74 * r.random() ** 1.5) * (.35 + .65 * rand) * (1 - .25 * z)
        lean = r.gauss(0, .075); knick = r.uniform(1.6, 3.0); w = r.uniform(.0028, .0055)
        x = .03 + .94 * u
        basis = .52 + .48 * z
        warm = r.random()
        for k in range(10):
            t0, t1 = k / 10, (k + 1) / 10
            def q(t):
                return (x + lean * t ** knick, 1 - h * t * (1 - .12 * t * abs(lean) * 8))
            (ax, ay), (bx, by) = q(t0), q(t1)
            w0, w1 = w * (1 - t0 ** 1.7), w * (1 - t1 ** 1.7)
            v = basis * (.62 + .38 * min(1, (t0 * h + .05) / .55))
            c = (int(255 * min(1, v * (.92 + .22 * warm))), int(255 * min(1, v)), int(255 * v * (.92 - .25 * warm)), 255)
            d.polygon([((ax - w0) * W * S, ay * H * S), ((ax + w0) * W * S, ay * H * S), ((bx + w1) * W * S, by * H * S), ((bx - w1) * W * S, by * H * S)], fill=c)
    for _ in range(26):                             # Aehren
        x = r.uniform(.12, .88); h = r.uniform(.72, .97); lean = r.gauss(0, .03)
        d.line([(x * W * S, H * S), ((x + lean) * W * S, (1 - h) * H * S)], fill=(205, 190, 135, 255), width=3)
        for k in range(9):
            y = 1 - h + .016 * k; b = .0042 * math.sin(math.pi * (k + .7) / 9.5)
            cx = x + lean * (1 - .016 * k / h)
            d.ellipse([(cx - b) * W * S, (y - .014) * H * S, (cx + b) * W * S, (y + .014) * H * S], fill=(225, 205, 145, 255))
    a = np.array(ausbluten(im.resize((W, H), Image.Resampling.LANCZOS)))
    # Fuss ausduennen, sonst steht jede Karte mit gerader Kante auf dem Boden
    k = np.random.default_rng(seed).random((1, W)).repeat(4, 1)[:, :W]
    y = np.linspace(1, 0, H)[:, None]
    a[..., 3] = (a[..., 3] * np.clip((y - .10 * k) / .07, 0, 1)).astype(np.uint8)
    return Image.fromarray(a)


def ausbluten(im):
    """Farbe unter transparente Pixel ziehen: sonst dunkle Saeume in den Mip-Stufen."""
    a = np.array(im).astype(np.float32)
    rgb, al = a[..., :3], a[..., 3:] / 255
    acc, wt = rgb * al, al.copy()
    out, have = np.where(al > 0, rgb, 0), (al[..., 0] > .02)
    for rad in (2, 6, 20, 80):
        w = weich(wt[..., 0], rad)
        c = np.stack([weich(acc[..., i], rad) for i in range(3)], -1) / np.maximum(w, 1e-4)[..., None]
        new = ~have & (w > .004)
        out[new] = c[new]; have |= new
    out[~have] = rgb[al[..., 0] > .5].mean(0)
    return Image.fromarray(np.concatenate([out, a[..., 3:]], -1).clip(0, 255).astype(np.uint8), "RGBA")


def atlas(felder):
    o = Image.new("RGBA", (2 * Q, 2 * Q))
    for i, f in enumerate(felder):
        o.paste(f, (i % 2 * Q, i // 2 * Q))
    return ausbluten(o)


if __name__ == "__main__":
    ziel = Path(sys.argv[1])
    atlas([laubzweig(11), nadeln(12), strauch(13), ballen(14)]).save(ziel / "atlas_bibliothek.png", optimize=True)
    atlas([kachel_ballen(21), kachel_nadeln(22), kachel_baeume(23), kachel_gras(24)]).save(ziel / "atlas_kachel.png", optimize=True)
    grasbueschel(31).save(ziel / "gras.png", optimize=True)
