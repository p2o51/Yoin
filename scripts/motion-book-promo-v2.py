#!/usr/bin/env python3
"""Motion book promo v2: joins the PromoV2Shots takes (3840x2160, real components) into the 4K 60 fps cut.

usage: scripts/motion-book-promo-v2.py <motion-book dir> <out.mp4> [frame,frame,… to save probes instead]

Writes <out>.mov (ProRes 422 HQ, the master) from full-resolution RGB, then <out> (H.264 High, 4:2:0) from the
master; chroma is subsampled once, at each encode's last step, with full-chroma Lanczos scaling (BT.709).

The opening — Material Symbols melting into Yoin Symbols, the last glyph melting into the album's shape — is
drawn here at 2x from the two icon sets (rendered to 2048 px masks: promo/icons2k) and lands exactly on the
first frame of the cover-on-shape shot. Every other frame is a recorded take, downscaled 2:1 with Lanczos.
"""
import functools
import json
import math
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

W, H, FPS = 3840, 2160, 60
ROOT = Path(sys.argv[1])
OUT = Path(sys.argv[2])
V2 = ROOT / "promo/v2"
ICONS = ROOT / "promo/icons2k"
ASSETS = ROOT / "promo/assets"

with open(ASSETS / "springs.csv") as f:
    rows = [line.strip().split(",") for line in f]
SPRING = {name: np.array([float(r[i]) for r in rows[1:]]) for i, name in enumerate(rows[0]) if i}


def sp(name, frame):
    ms = frame * 1000.0 / FPS
    a = SPRING[name]
    if ms <= 0:
        return 0.0
    if ms >= len(a) - 1:
        return float(a[-1])
    i = int(ms)
    return float(a[i] + (a[i + 1] - a[i]) * (ms - i))


# ── the opening, at 2x ────────────────────────────────────────────────────────────────────────────
S2 = 2
SHAPES = json.load(open(ASSETS / "shapes.json"))
BUN = next(i for i, s in enumerate(SHAPES) if s["from"] == "Bun")


@functools.lru_cache(maxsize=16)
def icon(name):
    im = Image.open(ICONS / f"{name}.svg.png").convert("L")
    return 1 - np.array(im, dtype=np.float32) / 255


@functools.lru_cache(maxsize=1)
def bun_mask(size=2048):
    """MaterialShapes.Bun filling a [size] square, as the cover's backdrop draws it (fillMaxSize of its box)."""
    s = np.array(SHAPES[BUN]["start"], dtype=float)
    u = np.linspace(0, 1, 24, endpoint=False)[:, None]
    pts = []
    for c in s:
        p0, p1, p2, p3 = c[0:2], c[2:4], c[4:6], c[6:8]
        pts.append(((1 - u) ** 3) * p0 + 3 * ((1 - u) ** 2) * u * p1 + 3 * (1 - u) * u * u * p2 + (u ** 3) * p3)
    pts = np.concatenate(pts) * size * 4
    m = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(m).polygon([tuple(p) for p in pts], fill=255)
    m = m.resize((size, size), Image.LANCZOS)
    return np.array(m, dtype=np.float32) / 255


def blur(a, r):
    if r < 0.5:
        return a
    return np.array(Image.fromarray((a * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(r)), dtype=np.float32) / 255


def goo(a, b, t):
    """Glyph [a] melting into glyph [b] (t 0..1): the two masks blurred, blended and re-thresholded."""
    t = min(1.0, max(0.0, t))
    w = math.sin(math.pi * t)
    if w < 1e-3:
        return a if t < 0.5 else b
    r = 4 + 64 * w
    m = (1 - t) * blur(a, r) + t * blur(b, r)
    k = 6 + 34 * (1 - w)
    thr = 0.5 - 0.2 * w
    return np.clip((m - thr) * k + 0.5, 0, 1)


def paint(canvas, mask, color, cx, cy, size):
    im = Image.fromarray((np.clip(mask, 0, 1) * 255).astype(np.uint8)).resize((int(size), int(size)), Image.LANCZOS)
    layer = Image.new("RGBA", im.size, color + (255,))
    layer.putalpha(im)
    canvas.alpha_composite(layer, (int(cx - size / 2), int(cy - size / 2)))


CREAM = (247, 242, 234)
PINK = (255, 89, 205)
LIME = (205, 240, 120)
NAVY = (25, 35, 150)
DEEP = (9, 33, 99)
WHITE = (255, 255, 255)
PAIRS = [("home", "home", CREAM, NAVY), ("search", "search", PINK, WHITE), ("library_music", "library", LIME, DEEP), ("play_arrow", "play_arrow", NAVY, CREAM)]


@functools.lru_cache(maxsize=1)
def s01_colours():
    """The cover-on-shape shot's first frame: its field and the Bun's colour."""
    im = Image.open(V2 / "s01" / "0001.png").convert("RGB")
    field = im.getpixel((40, 40))
    shape = im.getpixel((im.width // 2 - int(im.width * 0.07), im.height // 2))
    return field, shape


def opening(f):
    """0–179: four Material → Yoin pairs (40 frames each), then the Yoin play glyph melts into the album's Bun."""
    cw, ch = W, H
    pair, k = divmod(f, 40)
    if pair < 4:
        m, y, bg, fg = PAIRS[pair]
        c = Image.new("RGBA", (cw, ch), bg + (255,))
        t = sp("expressive_fast_spatial", k - 16)
        enter = sp("expressive_default_spatial", k + 8)
        size = 1180 * S2 / 2 * (0.84 + 0.16 * enter) * (1 + 0.05 * math.sin(math.pi * min(1, max(0, t))))
        paint(c, goo(icon(f"m_{m}"), icon(f"y_{y}"), t), fg, cw / 2, ch / 2, size)
        return c
    # 160–179: into the shape. The Bun lands at the size and place it has in s01's first frame (380 dp of 540).
    field, shape = s01_colours()
    k = f - 160
    t = min(1.0, sp("expressive_default_spatial", k + 2) / 0.98)
    bg = tuple(int(NAVY[i] + (field[i] - NAVY[i]) * min(1, k / 8)) for i in range(3))
    fg = tuple(int(CREAM[i] + (shape[i] - CREAM[i]) * min(1, t)) for i in range(3))
    c = Image.new("RGBA", (cw, ch), bg + (255,))
    bun_size = 380 / 540 * ch
    icon_size = 1180 * S2 / 2
    if k >= 19:
        paint(c, bun_mask(), shape, cw / 2, ch / 2, bun_size)
        return c
    size = icon_size + (bun_size - icon_size) * min(1, t)
    a = np.array(Image.fromarray((icon("y_play_arrow") * 255).astype(np.uint8)), dtype=np.float32) / 255
    paint(c, goo(a, bun_mask(), t), fg, cw / 2, ch / 2, size)
    return c


# ── the takes ─────────────────────────────────────────────────────────────────────────────────────
# Each take, the frame it enters on (1-based) and how many frames the cut keeps.
TAKES = [("s01", 1, 180), ("s02", 1, 165), ("s03", 1, 140), ("s04", 1, 150), ("s05", 1, 255), ("s06", 1, 130),
         ("s07", 9, 120), ("s08", 1, 120), ("s08b", 1, 140), ("s09", 1, 170), ("s10", 1, 120), ("s11", 1, 120),
         ("s12", 1, 135)]

TIMELINE = [("opening", 1, 180)] + TAKES
TOTAL = sum(n for _, _, n in TIMELINE)


def frame(n):
    for name, first, length in TIMELINE:
        if n < length:
            if name == "opening":
                im = opening(n)
            else:
                im = Image.open(V2 / name / f"{first + n:04d}.png")
            im = im.convert("RGB")
            return im if im.size == (W, H) else im.resize((W, H), Image.LANCZOS)
        n -= length
    raise IndexError(n)


def main():
    if len(sys.argv) > 3:
        for n in (int(v) for v in sys.argv[3].split(",")):
            frame(n).save(OUT.parent / f"probe_{n:04d}.png")
        return
    OUT.parent.mkdir(parents=True, exist_ok=True)
    master = OUT.with_suffix(".mov")
    to_yuv = "scale=out_color_matrix=bt709:out_range=tv:flags=lanczos+accurate_rnd+full_chroma_int"
    tags = ["-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709"]
    ff = subprocess.Popen(
        ["ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS),
         "-i", "-", "-vf", f"{to_yuv},format=yuv422p10le", "-c:v", "prores_ks", "-profile:v", "3", "-vendor", "apl0",
         *tags, str(master)],
        stdin=subprocess.PIPE,
    )
    for n in range(TOTAL):
        ff.stdin.write(frame(n).tobytes())
        if n % 300 == 0:
            print(f"frame {n}/{TOTAL}", flush=True)
    ff.stdin.close()
    ff.wait()
    # The delivery file from the master: 4:2:0 only here, at the last step.
    subprocess.run(
        ["ffmpeg", "-loglevel", "error", "-y", "-i", str(master), "-vf", f"{to_yuv},format=yuv420p",
         "-c:v", "libx264", "-preset", "slow", "-crf", "4", "-tune", "animation", "-profile:v", "high", "-level:v", "5.2", *tags,
         "-movflags", "+faststart", str(OUT)],
        check=True,
    )
    starts, at = {}, 0
    for name, _, length in TIMELINE:
        starts[name] = at
        at += length
    print(f"wrote {OUT}: {TOTAL} frames, {TOTAL / FPS:.2f} s; shot starts: {starts}")


if __name__ == "__main__":
    main()
