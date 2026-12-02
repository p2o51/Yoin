#!/usr/bin/env python3
"""Motion book promo: a ~30 s 1920x1080 60 fps rough cut composited from the motion book's real takes.

usage: scripts/motion-book-promo.py <motion-book dir> <icons dir> <out.mp4>

<motion-book dir> holds the takes (<name>/<name>_frames/0001.png …, recorded by the motionbook tests at 4x),
promo/assets (PromoAssets: the Yoin mark, the shapes' morph cubics, YoinMotion's springs per ms) and
promo/fixtures (songs.json + covers). <icons dir> holds the opening's icon pairs rendered to 1024 px PNGs:
m_<name>.svg.png (Material Symbols, rounded) and y_<name>.svg.png (Yoin Symbols).
Every shot reads its timing off the real springs (springs.csv) and every shape morph lerps the real
matched cubics (shapes.json); the UI shots are the recorded frames, cropped and scaled, never redrawn.
"""
import csv
import functools
import json
import math
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H, FPS = 1920, 1080, 60
ROOT = Path(sys.argv[1])
ICONS = Path(sys.argv[2])
OUT = Path(sys.argv[3])
ASSETS = ROOT / "promo/assets"
FIX = ROOT / "promo/fixtures"
FONT = Path(__file__).resolve().parent.parent / "app/src/main/res/font/google_sans_flex_variable.ttf"
CJK = "/System/Library/Fonts/Hiragino Sans GB.ttc"

# Yoin's palette: the mark's three arms, the app's cream / lavender / lime, a night.
BLACK = (10, 10, 14)
CREAM = (247, 242, 234)
PINK = (255, 89, 205)
VIOLET = (145, 19, 255)
NAVY = (25, 35, 150)
DEEP = (9, 33, 99)
LIME = (205, 240, 120)
LAV = (228, 216, 255)
WHITE = (255, 255, 255)

# ── springs (PromoAssets.springs: YoinMotion specs, 0 → 1, per ms) ─────────────────────────────
with open(ASSETS / "springs.csv") as f:
    rows = list(csv.reader(f))
SPRING = {name: np.array([float(r[i]) for r in rows[1:]]) for i, name in enumerate(rows[0]) if i}


def spring(name, ms):
    """The spring's value [ms] after it starts (0 before, its rest past the table)."""
    a = SPRING[name]
    if ms <= 0:
        return 0.0
    if ms >= len(a) - 1:
        return float(a[-1])
    i = int(ms)
    return float(a[i] + (a[i + 1] - a[i]) * (ms - i))


def sp(name, frame):
    return spring(name, frame * 1000.0 / FPS)


# ── fonts ─────────────────────────────────────────────────────────────────────────────────────
@functools.lru_cache(maxsize=512)
def font(size, wght=400, wdth=100, rond=0, cjk=False):
    if cjk:
        return ImageFont.truetype(CJK, size, index=1 if wght >= 500 else 0)
    f = ImageFont.truetype(str(FONT), size)
    f.set_variation_by_axes([min(144, max(6, size / 3)), wdth, wght, 0, rond, 0])
    return f


def is_cjk(s):
    return any(ord(c) > 0x2E80 for c in s)


def text(img, s, cx, cy, size, color, wght=600, wdth=100, rond=100, anchor="mm", alpha=255):
    f = font(int(size), int(wght), int(wdth), int(rond), is_cjk(s))
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).text((cx, cy), s, font=f, fill=color + (int(alpha),), anchor=anchor)
    img.alpha_composite(layer)


# ── images ────────────────────────────────────────────────────────────────────────────────────
@functools.lru_cache(maxsize=96)
def load(path):
    return Image.open(path).convert("RGBA")


def take(name, n, variant=""):
    """Frame [n] (1-based) of a recorded take: <name>/<name><variant>_frames/NNNN.png."""
    d = ROOT / name / f"{name}{variant}_frames"
    files = sorted(d.glob("*.png"))
    n = max(1, min(n, len(files)))
    return load(str(d / f"{n:04d}.png"))


def field(color):
    return Image.new("RGBA", (W, H), color + (255,))


def place(canvas, img, cx, cy, scale, rot=0.0, alpha=1.0):
    w, h = max(1, int(img.width * scale)), max(1, int(img.height * scale))
    im = img.resize((w, h), Image.LANCZOS if scale < 1 else Image.BICUBIC)
    if rot:
        im = im.rotate(rot, resample=Image.BICUBIC, expand=True)
    if alpha < 1:
        a = im.getchannel("A").point(lambda v: int(v * alpha))
        im.putalpha(a)
    x, y = int(cx - im.width / 2), int(cy - im.height / 2)
    canvas.alpha_composite(im, (max(0, x), max(0, y)), (max(0, -x), max(0, -y)))


def crop_fill(img, box):
    """[box] of [img] scaled to cover the whole 1920x1080 frame."""
    c = img.crop(box)
    s = max(W / c.width, H / c.height)
    c = c.resize((int(c.width * s + 0.5), int(c.height * s + 0.5)), Image.LANCZOS if s < 1 else Image.BICUBIC)
    x, y = (c.width - W) // 2, (c.height - H) // 2
    return c.crop((x, y, x + W, y + H))


def rounded(img, radius):
    m = Image.new("L", img.size, 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, img.width - 1, img.height - 1), radius, fill=255)
    out = img.copy()
    out.putalpha(Image.fromarray(np.minimum(np.array(img.getchannel("A")), np.array(m))))
    return out


# ── shapes (PromoAssets.shapes: Morph(start, end) cubics, matched; a lerp IS the morph) ─────────
SHAPES = json.load(open(ASSETS / "shapes.json"))


def shape_points(pair, t, cx, cy, size, rot=0.0, steps=14):
    s = np.array(SHAPES[pair]["start"], dtype=float)
    e = np.array(SHAPES[pair]["end"], dtype=float)
    c = s + (e - s) * t  # (n, 8)
    u = np.linspace(0, 1, steps, endpoint=False)[:, None]
    p0, p1, p2, p3 = c[:, 0:2], c[:, 2:4], c[:, 4:6], c[:, 6:8]
    pts = []
    for i in range(len(c)):
        b = ((1 - u) ** 3) * p0[i] + 3 * ((1 - u) ** 2) * u * p1[i] + 3 * (1 - u) * u * u * p2[i] + (u ** 3) * p3[i]
        pts.append(b)
    pts = np.concatenate(pts) - 0.5
    a = math.radians(rot)
    r = np.array([[math.cos(a), -math.sin(a)], [math.sin(a), math.cos(a)]])
    pts = pts @ r.T * size + np.array([cx, cy])
    return pts


def draw_poly(canvas, pts, color, ss=3):
    x0, y0 = np.floor(pts.min(0)).astype(int) - 2
    x1, y1 = np.ceil(pts.max(0)).astype(int) + 2
    w, h = x1 - x0, y1 - y0
    if w <= 0 or h <= 0:
        return
    m = Image.new("L", (w * ss, h * ss), 0)
    ImageDraw.Draw(m).polygon([((x - x0) * ss, (y - y0) * ss) for x, y in pts], fill=255)
    m = m.resize((w, h), Image.LANCZOS)
    layer = Image.new("RGBA", (w, h), color + (255,))
    layer.putalpha(m)
    canvas.alpha_composite(layer, (int(x0), int(y0))) if x0 >= 0 and y0 >= 0 else paste_clipped(canvas, layer, x0, y0)


def paste_clipped(canvas, layer, x, y):
    sx, sy = max(0, -x), max(0, -y)
    dx, dy = max(0, x), max(0, y)
    w = min(layer.width - sx, W - dx)
    h = min(layer.height - sy, H - dy)
    if w > 0 and h > 0:
        canvas.alpha_composite(layer.crop((sx, sy, sx + w, sy + h)), (dx, dy))


def shape_mask(pair, t, size=1024, scale=0.86):
    m = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw_poly(m, shape_points(pair, t, size / 2, size / 2, size * scale), (0, 0, 0))
    return np.array(m.getchannel("A"), dtype=np.float32) / 255


# ── icons (Material Symbols → Yoin Symbols): a gooey morph of the two glyphs' masks ───────────
@functools.lru_cache(maxsize=32)
def icon(name):
    im = Image.open(ICONS / f"{name}.svg.png").convert("L").resize((1024, 1024), Image.LANCZOS)
    return 1 - np.array(im, dtype=np.float32) / 255


def blur(a, r):
    if r < 0.5:
        return a
    return np.array(Image.fromarray((a * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(r)), dtype=np.float32) / 255


def goo(a, b, t):
    """Mask of glyph [a] melting into glyph [b] at t (0..1): blurred blend, re-thresholded."""
    t = min(1.0, max(0.0, t))
    r = 2 + 34 * math.sin(math.pi * t)
    m = (1 - t) * blur(a, r) + t * blur(b, r)
    k = 6 + 30 * (1 - math.sin(math.pi * t))
    thr = 0.5 - 0.22 * math.sin(math.pi * t)
    return np.clip((m - thr) * k + 0.5, 0, 1)


def paint_mask(canvas, mask, color, cx, cy, size):
    im = Image.fromarray((mask * 255).astype(np.uint8)).resize((int(size), int(size)), Image.LANCZOS)
    layer = Image.new("RGBA", im.size, color + (255,))
    layer.putalpha(im)
    paste_clipped(canvas, layer, int(cx - size / 2), int(cy - size / 2))


# ── songs ─────────────────────────────────────────────────────────────────────────────────────
SONGS = json.load(open(FIX / "songs.json"))


def hexrgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


@functools.lru_cache(maxsize=16)
def cover(key):
    s = next(s for s in SONGS if s["key"] == key)
    return Image.open(FIX / s["cover"]).convert("RGBA")


def fit_size(s, size, max_w, wght=900, wdth=125):
    while size > 40 and font(int(size), wght, wdth, 100, is_cjk(s)).getlength(s) > max_w:
        size *= 0.92
    return int(size)


def display_title(s):
    t = s["title"]
    # A long bilingual title shows its first half ("悲しみがとまらない I CAN'T …" → "悲しみがとまらない").
    if len(t) > 16 and " " in t and is_cjk(t.split(" ")[0]):
        return t.split(" ")[0]
    return t


def lum(c):
    return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]


# ── shots ─────────────────────────────────────────────────────────────────────────────────────
ICON_PAIRS = [("home", "home"), ("search", "search"), ("library_music", "library"), ("play_arrow", "play_arrow")]
ICON_COLOURS = [(CREAM, NAVY), (PINK, WHITE), (LIME, DEEP), (NAVY, CREAM)]


def shot_icons(f):
    pair, k = divmod(f, 45)
    if pair < 4:
        bg, fg = ICON_COLOURS[pair]
        c = field(bg)
        m, y = ICON_PAIRS[pair]
        a, b = icon(f"m_{m}"), icon(f"y_{y}")
        t = sp("expressive_fast_spatial", k - 18)
        enter = sp("expressive_default_spatial", k + 6)
        mask = goo(a, b, t)
        size = 620 * (0.82 + 0.18 * enter) * (1 + 0.06 * math.sin(math.pi * min(1, max(0, t))))
        paint_mask(c, mask, fg, W / 2, H / 2, size)
        label = "Material Symbols" if t < 0.5 else "Yoin Symbols"
        text(c, label, W / 2, H - 90, 30, fg, wght=500, rond=0, alpha=170)
        return c
    return None


def shot_play_to_seal(f):
    """The Yoin play glyph melting into the rating seal (Cookie9Sided) — 30 frames."""
    c = field(VIOLET)
    t = sp("expressive_default_spatial", f - 2)
    mask = goo(icon("y_play_arrow"), shape_mask(0, 0.0), t)
    paint_mask(c, mask, CREAM, W / 2, H / 2, 620 + 140 * min(1, t))
    if t > 0.7:
        text(c, "8.4", W / 2, H / 2 + 8, 150, VIOLET, wght=700, alpha=255 * min(1, (t - 0.7) / 0.3))
    return c


SHAPE_COLOURS = [(VIOLET, CREAM), (LIME, NAVY), (PINK, LIME), (NAVY, PINK), (CREAM, VIOLET), (LAV, BLACK)]


def shot_shapes(f):
    """Cookie9 → Cookie12 → Clover4 → Sunny → Gem → Bun → Ghostish, 30 frames each, on the real cubics."""
    i, k = divmod(f, 30)
    if i >= 6:
        # The last shape (black) swallows the frame.
        c = field(SHAPE_COLOURS[5][0])
        g = sp("expressive_default_spatial", f - 180)
        draw_poly(c, shape_points(5, 1.0, W / 2, H / 2, 760 * (1 + 4.5 * g), rot=(f - 180) * 0.6 + 180 * 0.5), BLACK)
        return c
    bg, fg = SHAPE_COLOURS[i]
    c = field(bg)
    p = sp("expressive_fast_spatial", k - 3)
    rot = f * 0.5
    draw_poly(c, shape_points(i, p, W / 2, H / 2, 760 * (1 + 0.05 * math.sin(math.pi * min(1, p)))), fg)
    if i == 0 and k < 14:
        text(c, "8.4", W / 2, H / 2 + 8, 150, bg, wght=700, alpha=255 * (1 - k / 14))
    name = SHAPES[i]["to"] if p > 0.5 else SHAPES[i]["from"]
    text(c, name, W / 2, H - 80, 28, fg, wght=500, rond=0, alpha=150)
    return c


def curve(draw, name, x0, y0, w, h, upto_ms, span_ms, color, width=6):
    pts = []
    for ms in range(0, int(min(upto_ms, span_ms)) + 1, 4):
        v = spring(name, ms)
        pts.append((x0 + w * ms / span_ms, y0 + h - h * v))
    if len(pts) > 1:
        draw.line(pts, fill=color, width=width, joint="curve")
        x, y = pts[-1]
        r = width * 2.4
        draw.ellipse((x - r, y - r, x + r, y + r), fill=color)


def shot_springs(f):
    """YoinMotion's springs drawn in real time on black, then "motion" riding them — 180 frames."""
    c = field(BLACK)
    d = ImageDraw.Draw(c)
    if f < 90:
        x0, y0, w, h = 610, 250, 700, 520
        d.rectangle((x0, y0, x0 + w, y0 + h), outline=(90, 90, 100), width=2)
        for gx in (0.25, 0.5, 0.75):
            d.line((x0 + w * gx, y0 + h, x0 + w * gx, y0 + h + 10), fill=(90, 90, 100), width=2)
        text(c, "YoinMotion · Expressive · defaultSpatialSpec", x0, y0 - 40, 26, (170, 170, 180), wght=400, rond=0, anchor="lm")
        ms = max(0, f - 8) * 1000 / FPS
        curve(d, "expressive_default_spatial", x0, y0, w, h, ms, 900, PINK)
        # The same spring moving a seal on the right.
        v = spring("expressive_default_spatial", ms)
        draw_poly(c, shape_points(0, 0.0, x0 + w + 220, y0 + h - h * v, 120, rot=v * 90), PINK)
        text(c, f"{int(min(ms, 900))} ms", x0 + w, y0 + h + 40, 24, (170, 170, 180), wght=400, rond=0, anchor="rm")
        return c
    g = f - 90
    x0, y0, w, h = 120, 210, 1680, 620
    ms = g * 1000 / FPS * 1.1
    for name, col in (("expressive_fast_spatial", LIME), ("expressive_default_spatial", PINK), ("expressive_slow_spatial", VIOLET)):
        curve(d, name, x0, y0, w, h, ms, 1300, col, width=7)
    word = "motion"
    f700 = font(190, 700, 100, 100)
    widths = [f700.getlength(ch) for ch in word]
    left = 1180 - sum(widths) / 2
    for i, ch in enumerate(word):
        p = sp("expressive_default_spatial", g - 10 - i * 5)
        if p <= 0:
            continue
        x = left + sum(widths[:i]) + widths[i] / 2
        y = 640 - 130 * spring("expressive_default_spatial", (x - x0) / w * 1300) + (1 - p) * 220
        text(c, ch, x, y, 190, WHITE, wght=300 + 500 * min(1, p), alpha=255 * min(1, p * 1.5))
    return c


def shot_take_on(bg, name, n, cx, cy, scale, variant="", rot=0.0, box=None):
    c = field(bg)
    im = take(name, n, variant)
    if box:
        im = im.crop(box)
    place(c, im, cx, cy, scale, rot)
    return c


def shot_navtap(f):
    z = 1.0 + 0.10 * f / 100
    return shot_take_on(VIOLET, "navtap", 26 + f, W / 2, H / 2, 1.18 * z)


def shot_navmorph(f):
    return shot_take_on(LIME, "navbar", 26 + f, W / 2, H / 2, 1.25)


def shot_rating(f):
    c = field(PINK)
    im = take("rating", 34 + f)
    place(c, im, W / 2 - 330, H / 2, 0.80)
    text(c, "rate", W / 2 + 260, H / 2, 260, CREAM, wght=300 + 6 * min(f, 100), rond=100)
    return c


def shot_titles(f):
    i, k = divmod(f, 10)
    s = SONGS[i % len(SONGS)]
    bg = hexrgb(s["dominant"][0])
    fg = BLACK if lum(bg) > 140 else WHITE
    c = field(bg)
    p = sp("expressive_fast_spatial", k * 2)
    t = display_title(s)
    size = fit_size(t, 230, 1720, 900, 125)
    text(c, t, W / 2, H / 2, size, fg, wght=150 + 750 * min(1, p), wdth=75 + 50 * min(1, p))
    text(c, s["artist"], W / 2, H / 2 + size * 0.75, 34, fg, wght=500, rond=0, alpha=200)
    return c


def shot_crop(name, n, box, variant=""):
    return crop_fill(take(name, n, variant), box)


def shot_rooms(f):
    k, j = divmod(f, 20)
    n = 54 * k - 3 + j if k else 34 + j
    im = take("rooms", n, "_dark")
    edge = im.getpixel((8, im.height // 2))[:3]
    c = field(edge)
    sc = H / im.height * 0.94
    place(c, rounded(im, 120), W / 2, H / 2, sc)
    s = SONGS[k % len(SONGS)]
    text(c, display_title(s), 90, H - 110, 64, WHITE if lum(edge) < 140 else BLACK, wght=700, anchor="lm")
    text(c, s["artist"], 90, H - 60, 30, WHITE if lum(edge) < 140 else BLACK, wght=500, rond=0, anchor="lm", alpha=200)
    return c


def shot_full(name, n, bg, variant=""):
    c = field(bg)
    im = take(name, n, variant)
    place(c, rounded(im, 120) if im.getpixel((0, 0))[3] == 255 else im, W / 2, H / 2, H / im.height * 0.94)
    return c


def shot_share(f):
    n = 30 + f if f < 35 else 110 + (f - 35)
    c = field(CREAM)
    im = take("share", n)
    place(c, im.crop((0, 140, 1648, 3660)), W / 2, H / 2 + 40, 0.36)
    place(c, im.crop((0, 600, 1648, 2100)), W / 2 + 520, H / 2, 0.62)
    return c


def shot_bubble(f):
    n = 28 + f if f < 25 else 90 + (f - 25)
    return shot_take_on(LAV, "bubble", n, W / 2, H / 2, 1.16)


def shot_search(f):
    return shot_take_on(NAVY, "search", 28 + f, W / 2, H / 2, 1.3)


def whip(img, amount):
    """Horizontal motion blur of [amount] px (a box over x)."""
    if amount < 2:
        return img
    a = np.array(img.convert("RGB"), dtype=np.float32)
    k = int(amount)
    cs = np.cumsum(np.pad(a, ((0, 0), (k, 0), (0, 0)), mode="edge"), axis=1)
    out = (cs[:, k:, :] - cs[:, :-k, :]) / k
    return Image.fromarray(out.clip(0, 255).astype(np.uint8)).convert("RGBA")


MONTAGE_LEN = [4, 3, 4, 2, 3, 3, 2, 4, 3, 2, 3, 2, 2, 3, 2, 2, 3, 2, 2, 2]


def montage_cut(i, k):
    rng = np.random.default_rng(i * 7919 + 3)
    kind = i % 6
    s = SONGS[i % len(SONGS)]
    bg = hexrgb(s["dominant"][int(rng.integers(0, 4))])
    if kind == 0:
        c = field(bg)
        place(c, rounded(cover(s["key"]), 40), W / 2, H / 2, 880 / cover(s["key"]).height)
    elif kind == 1:
        c = shot_rooms(min(159, (i * 20) % 160))
    elif kind == 2:
        c = field(SHAPE_COLOURS[i % 6][0])
        draw_poly(c, shape_points(i % len(SHAPES), 1.0, W / 2, H / 2, 900, rot=i * 33), SHAPE_COLOURS[i % 6][1])
    elif kind == 3:
        c = field(BLACK)
        text(c, display_title(s), W / 2, H / 2, fit_size(display_title(s), 260, 1700), hexrgb(s["dominant"][3]) if lum(hexrgb(s["dominant"][3])) > 60 else PINK, wght=900, wdth=125)
    elif kind == 4:
        c = shot_crop("focus", 40 + i, (0, 150, 1648, 1077))
    else:
        c = field(bg)
        grid = [SONGS[(i + j) % len(SONGS)]["key"] for j in range(8)]
        for j, key in enumerate(grid):
            place(c, rounded(cover(key), 24), 240 + (j % 4) * 480, 300 + (j // 4) * 480, 420 / cover(key).height)
    z = 1.0 + 0.03 * k
    if z != 1.0:
        c = c.resize((int(W * z), int(H * z)), Image.BICUBIC).crop((int(W * (z - 1) / 2), int(H * (z - 1) / 2), int(W * (z - 1) / 2) + W, int(H * (z - 1) / 2) + H))
    return c


def shot_montage(f):
    t = 0
    for i, n in enumerate(MONTAGE_LEN * 6):
        if f < t + n:
            c = montage_cut(i, f - t)
            break
        t += n
    tail = f - 140
    if tail > 0:
        off = int(14 * tail * tail)
        c = whip(c, 6 + 5 * tail)
        shifted = Image.new("RGBA", (W, H), BLACK + (255,))
        shifted.alpha_composite(c.crop((0, 0, W - min(W - 1, off), H)), (min(W - 1, off), 0))
        c = shifted
    return c


@functools.lru_cache(maxsize=1)
def mark():
    m = Image.open(ASSETS / "mark.png").convert("RGBA")
    return m.crop(m.getbbox())


def shot_end(f):
    c = field(BLACK)
    p = sp("expressive_default_spatial", f - 6)
    q = sp("expressive_default_spatial", f - 26)
    m = mark()
    place(c, m, W / 2 - 330 * min(1.0, q), H / 2, 360 / m.height * max(0.01, p), rot=(1 - p) * 40)
    if q > 0:
        text(c, "Yoin", W / 2 - 100 + 60 * (1 - q), H / 2 + 6, 230, WHITE, wght=300 + 400 * min(1, q), anchor="lm", alpha=255 * min(1, q * 1.4))
    return c


# (start frame, length, shot(local frame))
TIMELINE = [
    (0, 180, shot_icons),
    (180, 30, shot_play_to_seal),
    (210, 200, shot_shapes),
    (410, 180, shot_springs),
    (590, 100, shot_navtap),
    (690, 60, shot_navmorph),
    (750, 80, shot_rating),
    (830, 80, shot_titles),
    (910, 60, lambda f: shot_crop("translation", 31 + f, (0, 860, 1648, 1787))),
    (970, 50, lambda f: shot_crop("advance", 26 + f, (0, 860, 1648, 1787), "_dark")),
    (1020, 160, shot_rooms),
    (1180, 70, lambda f: shot_crop("focus", 30 + f, (0, 150, 1648, 1077), "_dark")),
    (1250, 70, lambda f: shot_full("open_np", 30 + f, PINK)),
    (1320, 70, shot_share),
    (1390, 60, shot_bubble),
    (1450, 50, shot_search),
    (1500, 160, shot_montage),
    (1660, 140, shot_end),
]
TOTAL = TIMELINE[-1][0] + TIMELINE[-1][1]


def frame(n):
    for start, length, fn in TIMELINE:
        if start <= n < start + length:
            return fn(n - start)
    return field(BLACK)


def main():
    only = None
    if len(sys.argv) > 4:
        only = [int(v) for v in sys.argv[4].split(",")]
    if only:
        for n in only:
            frame(n).convert("RGB").save(OUT.parent / f"probe_{n:04d}.png")
        return
    OUT.parent.mkdir(parents=True, exist_ok=True)
    ff = subprocess.Popen(
        ["ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS),
         "-i", "-", "-c:v", "libx264", "-preset", "slow", "-crf", "12", "-pix_fmt", "yuv420p", "-profile:v", "high",
         "-movflags", "+faststart", str(OUT)],
        stdin=subprocess.PIPE,
    )
    for n in range(TOTAL):
        ff.stdin.write(frame(n).convert("RGB").tobytes())
        if n % 120 == 0:
            print(f"frame {n}/{TOTAL}", flush=True)
    ff.stdin.close()
    ff.wait()
    print(f"wrote {OUT} ({TOTAL} frames, {TOTAL / FPS:.2f} s)")


if __name__ == "__main__":
    main()
