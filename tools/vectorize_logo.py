#!/usr/bin/env python3
"""Vectorise le lion DINIZ (silhouette noire) et génère ses déclinaisons SVG et PNG.

Entrée  : design/logo/lion_source.png (silhouette noire sur fond clair ou transparent)
Sorties : design/logo/svg/lion_<variante>.svg, design/logo/png/lion_<variante>.png,
          design/logo/planche_degrades.png

Usage : python3 tools/vectorize_logo.py
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "design/logo/lion_source.png"
OUT = ROOT / "design/logo"
S = 8                 # sur-échantillonnage pour un tracé lisse
VIEW = 1000           # viewBox carré du SVG
PAD = 0.06            # marge autour de la silhouette

# Déclinaisons : (nom, [couleurs du dégradé de haut-gauche vers bas-droite])
VARIANTS = [
    ("encre", ["#0A0A0B"]),
    ("ivoire", ["#F4F4F5"]),
    ("amethyste", ["#2E1F7A", "#7C5CFA", "#CDBEFF"]),
    ("aube", ["#3B2A9E", "#9B5FD6", "#E58FB8"]),
    ("electrique", ["#4B2FD0", "#7C5CFA", "#3FA9F5"]),
    ("argent", ["#5E5E66", "#A1A1AA", "#F4F4F5"]),
]


def load_ink():
    im = Image.open(SRC).convert("RGBA")
    bg = Image.new("RGBA", im.size, (255, 255, 255, 255))
    g = Image.alpha_composite(bg, im).convert("L")
    w, h = g.size
    g = g.resize((w * S, h * S), Image.LANCZOS).filter(ImageFilter.GaussianBlur(S * 0.5))
    return 1.0 - np.asarray(g, float) / 255.0


def contours(f, level=0.5):
    """Marching squares : contours fermés, sous-pixel."""
    f = np.pad(f, 1)
    a, b, c, d = f[:-1, :-1], f[:-1, 1:], f[1:, 1:], f[1:, :-1]
    idx = (a > level) * 1 + (b > level) * 2 + (c > level) * 4 + (d > level) * 8
    center = (a + b + c + d) / 4 > level

    def pt(e, i, j):
        if e == 0:
            v0, v1 = f[i, j], f[i, j + 1]; return (j + (level - v0) / (v1 - v0), i)
        if e == 1:
            v0, v1 = f[i, j + 1], f[i + 1, j + 1]; return (j + 1, i + (level - v0) / (v1 - v0))
        if e == 2:
            v0, v1 = f[i + 1, j], f[i + 1, j + 1]; return (j + (level - v0) / (v1 - v0), i + 1)
        v0, v1 = f[i, j], f[i + 1, j]; return (j, i + (level - v0) / (v1 - v0))

    def key(e, i, j):
        return ("h", i, j) if e == 0 else ("v", i, j + 1) if e == 1 else ("h", i + 1, j) if e == 2 else ("v", i, j)

    table = {1: [(3, 0)], 2: [(0, 1)], 3: [(3, 1)], 4: [(1, 2)], 6: [(0, 2)], 7: [(3, 2)],
             8: [(2, 3)], 9: [(2, 0)], 11: [(2, 1)], 12: [(1, 3)], 13: [(1, 0)], 14: [(0, 3)]}
    nxt, pos = {}, {}
    for i, j in zip(*np.nonzero((idx > 0) & (idx < 15))):
        k = idx[i, j]
        if k == 5:
            segs = [(3, 2), (1, 0)] if center[i, j] else [(3, 0), (1, 2)]
        elif k == 10:
            segs = [(0, 1), (2, 3)] if center[i, j] else [(2, 1), (0, 3)]
        else:
            segs = table[k]
        for e0, e1 in segs:
            k0, k1 = key(e0, i, j), key(e1, i, j)
            pos[k0], pos[k1] = pt(e0, i, j), pt(e1, i, j)
            nxt[k0] = k1
    loops, seen = [], set()
    for start in nxt:
        if start in seen:
            continue
        loop, k = [], start
        while k not in seen and k in nxt:
            seen.add(k); loop.append(pos[k]); k = nxt[k]
        if len(loop) > 8:
            loops.append(np.array(loop) - 1)
    return loops


def simplify(p, eps):
    def dp(pts):
        keep = np.zeros(len(pts), bool); keep[[0, -1]] = True
        stack = [(0, len(pts) - 1)]
        while stack:
            s, e = stack.pop()
            if e <= s + 1:
                continue
            seg = pts[e] - pts[s]
            L = np.hypot(*seg) or 1e-9
            dist = np.abs(seg[0] * (pts[s + 1:e, 1] - pts[s, 1]) - seg[1] * (pts[s + 1:e, 0] - pts[s, 0])) / L
            k = int(np.argmax(dist))
            if dist[k] > eps:
                m = s + 1 + k; keep[m] = True; stack += [(s, m), (m, e)]
        return pts[keep]
    h = len(p) // 2
    return np.vstack([dp(p[:h + 1])[:-1], dp(p[h:])[:-1]])


def area(p):
    x, y = p[:, 0], p[:, 1]
    return 0.5 * abs(np.dot(x, np.roll(y, -1)) - np.dot(y, np.roll(x, -1)))


def path_d(p):
    mid = (p + np.roll(p, -1, 0)) / 2
    s = f"M{mid[-1][0]:.1f},{mid[-1][1]:.1f}"
    for k in range(len(p)):
        s += f"Q{p[k][0]:.1f},{p[k][1]:.1f} {mid[k][0]:.1f},{mid[k][1]:.1f}"
    return s + "Z"


def normalize(loops):
    allp = np.vstack(loops)
    lo, hi = allp.min(0), allp.max(0)
    size = (hi - lo).max() * (1 + 2 * PAD)
    off = lo - ((size - (hi - lo)) / 2)
    return [(l - off) / size * VIEW for l in loops]


def svg(loops, name, colors):
    d = " ".join(path_d(l) for l in loops)
    if len(colors) == 1:
        fill, defs = colors[0], ""
    else:
        stops = "".join(f'<stop offset="{i / (len(colors) - 1):.2f}" stop-color="{c}"/>' for i, c in enumerate(colors))
        defs = f'<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">{stops}</linearGradient></defs>'
        fill = "url(#g)"
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {VIEW} {VIEW}" role="img" aria-label="DINIZ">'
            f'<title>DINIZ · lion {name}</title>{defs}<path fill="{fill}" fill-rule="evenodd" d="{d}"/></svg>\n')


def hex_rgb(h):
    h = h.lstrip("#"); return np.array([int(h[i:i + 2], 16) for i in (0, 2, 4)], float)


def raster(loops, colors, n):
    acc = np.zeros((n, n), bool)
    for l in loops:
        m = Image.new("1", (n, n), 0)
        ImageDraw.Draw(m).polygon([(x * n / VIEW, y * n / VIEW) for x, y in l], fill=1)
        acc ^= np.asarray(m)
    yy, xx = np.mgrid[0:n, 0:n]
    t = (xx + yy) / (2 * (n - 1))
    cs = [hex_rgb(c) for c in colors]
    if len(cs) == 1:
        rgb = np.broadcast_to(cs[0], (n, n, 3))
    else:
        seg = np.clip(t * (len(cs) - 1), 0, len(cs) - 1 - 1e-9)
        i = seg.astype(int); f = (seg - i)[..., None]
        stack = np.array(cs)
        rgb = stack[i] * (1 - f) + stack[i + 1] * f
    img = np.zeros((n, n, 4), np.uint8)
    img[..., :3] = rgb
    img[..., 3] = acc * 255
    return Image.fromarray(img)


def main():
    loops = [simplify(l / S, 0.25) for l in contours(load_ink())]
    loops = normalize([l for l in loops if len(l) >= 4 and area(l) > 20])
    (OUT / "svg").mkdir(parents=True, exist_ok=True)
    (OUT / "png").mkdir(parents=True, exist_ok=True)
    tiles = []
    for name, colors in VARIANTS:
        (OUT / "svg" / f"lion_{name}.svg").write_text(svg(loops, name, colors), encoding="utf-8")
        im = raster(loops, colors, 1024)
        im.save(OUT / "png" / f"lion_{name}.png")
        tiles.append((name, im.resize((260, 260), Image.LANCZOS)))
    board = Image.new("RGB", (len(tiles) * 300 + 20, 640), (10, 10, 11))
    ImageDraw.Draw(board).rectangle((0, 320, board.width, 640), fill=(250, 250, 249))
    for k, (name, im) in enumerate(tiles):
        board.paste(im, (20 + k * 300, 30), im)
        board.paste(im, (20 + k * 300, 350), im)
    board.save(OUT / "planche_degrades.png")
    print(f"{len(loops)} contours ; {len(VARIANTS)} déclinaisons écrites dans design/logo/")


if __name__ == "__main__":
    main()
