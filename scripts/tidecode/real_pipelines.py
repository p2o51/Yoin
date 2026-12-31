#!/usr/bin/env python3
"""YOI-146 潮汐码 real-image bench, step 2 of 3: put real share-card exports through real-world image pipelines.

Input:  <dir>/cards/manifest.csv + PNGs (app test TideCodeCardRenders: the real share export, code drawn by
        Android's Canvas on the foot row).
Output: <dir>/out/<pipeline>/<image>.(jpg|webp|png) and <dir>/out/index.csv (one row per degraded image: the file the
        decoder reads, the expected ID, the code's height and corners in that image).

Pipelines (docs/tidecode-prototype.md, "Real-image test"):
  chat    real JPEG / WebP re-encodes (libjpeg-turbo via Pillow, ffmpeg's mjpeg + swscale, libwebp) at the sizes and
          qualities common chat apps are reported to use, 1-3 generations
  shot    the card shown in a phone viewer or chat bubble, screenshotted (PNG), then sent through a chat app
  photo   photographing a phone screen showing the card: RGB-stripe subpixels sampled by a camera at an angle
          (perspective, lens blur, motion blur, glare, Bayer mosaic + demosaic, shot/read noise, white balance,
          tone curve, sharpening, JPEG)
  print   the card printed (CMYK halftone 150 lpi, or stochastic inkjet at 600 dpi) on off-white paper, then scanned
          or photographed
  sweep   size sweeps (chat: long edge 1280 → 280; photo: screen 85 % → 18 % of the frame) for the minimum size

Run with Python's -I flag:  python3 -I scripts/tidecode/real_pipelines.py build/tidecode-real [--jobs 4]
Only numpy, Pillow and the ffmpeg binary are needed. Deterministic (seeded per image and pipeline).
"""
import argparse
import csv
import io
import math
import os
import subprocess
import sys
import tempfile
import zlib
from concurrent.futures import ProcessPoolExecutor

import numpy as np
from PIL import Image, ImageDraw

# ── geometry ─────────────────────────────────────────────────────────────────────────────────────────────


def code_height(c):
    return (np.hypot(*(c[3] - c[0])) + np.hypot(*(c[2] - c[1]))) / 2


def apply_h(h, pts):
    p = np.c_[pts, np.ones(len(pts))] @ h.T
    return p[:, :2] / p[:, 2:3]


def homography(src, dst):
    a, b = [], []
    for (x, y), (u, v) in zip(src, dst):
        a.append([x, y, 1, 0, 0, 0, -x * u, -y * u])
        b.append(u)
        a.append([0, 0, 0, x, y, 1, -x * v, -y * v])
        b.append(v)
    h = np.linalg.solve(np.array(a, float), np.array(b, float))
    return np.append(h, 1).reshape(3, 3)


# ── basic ops: each takes (img, corners, rng) and returns (img, corners) ─────────────────────────────────

FILTERS = {"box": Image.BOX, "bilinear": Image.BILINEAR, "bicubic": Image.BICUBIC, "lanczos": Image.LANCZOS}


def resize_to(img, c, nw, nh, flt="bicubic"):
    sx, sy = nw / img.width, nh / img.height
    return img.resize((nw, nh), FILTERS[flt]), c * [sx, sy]


def long_edge(limit, flt="bicubic"):
    def op(img, c, rng):
        long = max(img.size)
        if long <= limit:
            return img, c
        f = limit / long
        return resize_to(img, c, round(img.width * f), round(img.height * f), flt)
    return op


def width_to(width, flt="bicubic"):
    def op(img, c, rng):
        if img.width <= width:
            return img, c
        return resize_to(img, c, width, round(img.height * width / img.width), flt)
    return op


def scale(f, flt="bicubic"):
    return lambda img, c, rng: resize_to(img, c, round(img.width * f), round(img.height * f), flt)


def jpeg(q, subsampling=2):
    def op(img, c, rng):
        buf = io.BytesIO()
        img.save(buf, "JPEG", quality=q, subsampling=subsampling)
        out = Image.open(io.BytesIO(buf.getvalue())).convert("RGB")
        out.info["bytes"] = buf.getvalue()
        out.info["ext"] = "jpg"
        return out, c
    return op


def webp(q):
    def op(img, c, rng):
        buf = io.BytesIO()
        img.save(buf, "WEBP", quality=q, method=4)
        out = Image.open(io.BytesIO(buf.getvalue())).convert("RGB")
        out.info["bytes"] = buf.getvalue()
        out.info["ext"] = "webp"
        return out, c
    return op


def ffmpeg_jpeg(limit, qv, flags="bicubic"):
    """ffmpeg: swscale resize (long edge ≤ limit) + its own mjpeg encoder at -q:v [qv] (4:2:0)."""
    def op(img, c, rng):
        long = max(img.size)
        f = min(1.0, limit / long)
        nw, nh = round(img.width * f) // 2 * 2, round(img.height * f) // 2 * 2
        with tempfile.TemporaryDirectory() as t:
            src, dst = os.path.join(t, "in.png"), os.path.join(t, "out.jpg")
            img.save(src)
            subprocess.run(
                ["ffmpeg", "-v", "error", "-y", "-i", src, "-vf", f"scale={nw}:{nh}:flags={flags}",
                 "-pix_fmt", "yuvj420p", "-q:v", str(qv), dst], check=True)
            data = open(dst, "rb").read()
        out = Image.open(io.BytesIO(data)).convert("RGB")
        out.info["bytes"] = data
        out.info["ext"] = "jpg"
        return out, c * [nw / img.width, nh / img.height]
    return op


def max_area(pixels, flt="bilinear"):
    """At most [pixels] in all, the shape kept (LINE's rule: 1280² at its standard quality)."""
    def op(img, c, rng):
        f = min(1.0, math.sqrt(pixels / (img.width * img.height)))
        return (img, c) if f == 1 else resize_to(img, c, round(img.width * f), round(img.height * f), flt)
    return op


def wechat_size(img, c, rng):
    """WeChat's rule: the long edge at most 1280, or, on a picture longer than 2:1, the short edge at most 800."""
    long, short = max(img.size), min(img.size)
    f = min(1.0, 1280 / long if long / short <= 2 else 800 / short)
    return (img, c) if f == 1 else resize_to(img, c, round(img.width * f), round(img.height * f), "bilinear")


def jpeg_under(kb, start=80, floor=20):
    """JPEG at the best quality that stays under [kb] kilobytes, else [floor]."""
    def op(img, c, rng):
        for q in range(start, floor - 1, -5):
            out, c2 = jpeg(q)(img, c, rng)
            if len(out.info["bytes"]) <= kb * 1024:
                break
        return out, c2
    return op


def crop_foot(margin=None):
    """Someone keeps only the lower half of the card; with [margin], cuts that many code heights around the code."""
    def op(img, c, rng):
        if margin is None:
            return img.crop((0, img.height // 2, img.width, img.height)), c - [0, img.height // 2]
        m = margin * code_height(c)
        x0, y0 = max(0, int(c[:, 0].min() - m)), max(0, int(c[:, 1].min() - m))
        x1, y1 = min(img.width, int(c[:, 0].max() + m)), min(img.height, int(c[:, 1].max() + m))
        return img.crop((x0, y0, x1, y1)), c - [x0, y0]
    return op


def crop_to_code_context(margin_codes=3.0):
    """A re-shared crop: the region around the card's foot (someone crops the screenshot to the card)."""
    def op(img, c, rng):
        h = code_height(c)
        x0 = max(0, int(c[:, 0].min() - margin_codes * 4 * h))
        x1 = min(img.width, int(c[:, 0].max() + margin_codes * 4 * h))
        y0 = max(0, int(c[:, 1].min() - margin_codes * 6 * h))
        y1 = min(img.height, int(c[:, 1].max() + margin_codes * 2 * h))
        return img.crop((x0, y0, x1, y1)), c - [x0, y0]
    return op


# ── screenshots ──────────────────────────────────────────────────────────────────────────────────────────


def _chrome(draw, w, h, dark, rng):
    fg = (235, 235, 235) if dark else (30, 30, 30)
    # status bar: clock and icons
    draw.rectangle((40, 30, 150, 62), fill=fg)
    for k in range(3):
        draw.rectangle((w - 80 - 50 * k, 30, w - 50 - 50 * k, 62), fill=fg)


def viewer(screen_w=1080, screen_h=2400, top=150, bottom=220, bg=(0, 0, 0), flt="bilinear"):
    """A phone's full-screen image viewer: the image fitted between the bars, screenshotted (PNG, lossless)."""
    def op(img, c, rng):
        canvas = Image.new("RGB", (screen_w, screen_h), bg)
        d = ImageDraw.Draw(canvas)
        _chrome(d, screen_w, screen_h, True, rng)
        aw, ah = screen_w, screen_h - top - bottom
        f = min(aw / img.width, ah / img.height)
        nw, nh = round(img.width * f), round(img.height * f)
        shown, c2 = resize_to(img, c, nw, nh, flt)
        ox, oy = (screen_w - nw) // 2, top + (ah - nh) // 2
        canvas.paste(shown, (ox, oy))
        return canvas, c2 + [ox, oy]
    return op


def chat_bubble(width, screen_w=1080, screen_h=2400, flt="bilinear", dark=False):
    """A chat conversation with the image as a message thumbnail [width] px wide, screenshotted."""
    def op(img, c, rng):
        ground, bar, theirs, mine, ink = ((17, 17, 17), (25, 25, 25), (44, 44, 44), (62, 178, 117), (225, 225, 225)) if dark else (
            (237, 237, 237), (247, 247, 247), (255, 255, 255), (149, 236, 105), (60, 60, 60))
        canvas = Image.new("RGB", (screen_w, screen_h), ground)
        d = ImageDraw.Draw(canvas)
        _chrome(d, screen_w, screen_h, dark, rng)
        d.rectangle((0, 100, screen_w, 260), fill=bar)
        # a few text bubbles with text-like strokes
        y = 300
        for k in range(3):
            left = k % 2 == 0
            bw = 300 + int(rng.integers(0, 400))
            x0 = 170 if left else screen_w - 170 - bw
            d.rounded_rectangle((x0, y, x0 + bw, y + 120), 16, fill=theirs if left else mine)
            for ln in range(2):
                d.rectangle((x0 + 24, y + 28 + 40 * ln, x0 + bw - 40 - 60 * ln, y + 50 + 40 * ln), fill=ink)
            d.ellipse((30 if left else screen_w - 130, y, 130 if left else screen_w - 30, y + 100), fill=(120, 140, 190))
            y += 170
        f = width / img.width
        nh = round(img.height * f)
        max_h = screen_h - y - 300
        if nh > max_h:
            f = max_h / img.height
            nh = max_h
        nw = round(img.width * f)
        shown, c2 = resize_to(img, c, nw, nh, flt)
        ox, oy = screen_w - 170 - nw, y
        canvas.paste(shown, (ox, oy))
        d.rectangle((0, screen_h - 200, screen_w, screen_h), fill=bar)
        return canvas, c2 + [ox, oy]
    return op


# ── numpy helpers ────────────────────────────────────────────────────────────────────────────────────────


def to_lin(a):
    a = a / 255.0
    return np.where(a <= 0.04045, a / 12.92, ((a + 0.055) / 1.055) ** 2.4)


def to_srgb(a):
    a = np.clip(a, 0, 1)
    return np.where(a <= 0.0031308, a * 12.92, 1.055 * a ** (1 / 2.4) - 0.055) * 255


def gauss1d(a, sigma, axis):
    if sigma <= 0.05:
        return a
    r = max(1, int(math.ceil(3 * sigma)))
    k = np.exp(-np.arange(-r, r + 1) ** 2 / (2 * sigma * sigma))
    k /= k.sum()
    pad = [(0, 0)] * a.ndim
    pad[axis] = (r, r)
    p = np.pad(a, pad, mode="edge")
    out = np.zeros_like(a)
    n = a.shape[axis]
    for i, kv in enumerate(k):
        sl = [slice(None)] * a.ndim
        sl[axis] = slice(i, i + n)
        out += kv * p[tuple(sl)]
    return out


def gauss(a, sigma):
    return gauss1d(gauss1d(a, sigma, 0), sigma, 1)


def motion(a, length, angle):
    if length < 0.5:
        return a
    n = max(2, int(round(length * 2)))
    out = np.zeros_like(a)
    for i in range(n):
        t = (i / (n - 1) - 0.5) * length
        dx, dy = t * math.cos(angle), t * math.sin(angle)
        out += np.roll(np.roll(a, int(round(dy)), 0), int(round(dx)), 1)
    return out / n


def lowfreq_noise(rng, h, w, cells=6):
    g = rng.random((cells + 1, cells + 1))
    img = Image.fromarray((g * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)
    return np.asarray(img, float) / 255.0


# ── camera ───────────────────────────────────────────────────────────────────────────────────────────────


class Cam:
    """Camera / sensor settings for one shot."""

    def __init__(self, rng, frame=(1080, 1440), fraction=0.6, tilt=(8, 6), rot=4, offset=0.12,
                 lens=0.9, shake=0.0, noise=0.010, read=0.004, wb=(1.0, 1.0), gamma=1.0, glare=0.0,
                 sharpen=0.6, quality=90, exposure=1.0, vignette=0.25):
        self.rng = rng
        self.frame = frame
        self.fraction = fraction
        self.tilt = (rng.uniform(-tilt[0], tilt[0]), rng.uniform(-tilt[1], tilt[1]))
        self.rot = rng.uniform(-rot, rot)
        self.offset = (rng.uniform(-offset, offset), rng.uniform(-offset, offset))
        self.lens, self.shake, self.noise, self.read = lens, shake, noise, read
        self.wb = (wb[0] * rng.uniform(0.95, 1.05), wb[1] * rng.uniform(0.95, 1.05))
        self.gamma, self.glare, self.sharpen, self.quality = gamma, glare, sharpen, quality
        self.exposure, self.vignette = exposure, vignette

    def plane_to_frame(self, pw, ph, aim):
        """Homography from a plane (pw × ph px, the code's centre at [aim]) to the frame, by a pinhole model."""
        fw, fh = self.frame
        focal = fw / (2 * math.tan(math.radians(66) / 2))
        tx, ty = map(math.radians, self.tilt)
        rz = math.radians(self.rot)
        rx = np.array([[1, 0, 0], [0, math.cos(tx), -math.sin(tx)], [0, math.sin(tx), math.cos(tx)]])
        ry = np.array([[math.cos(ty), 0, math.sin(ty)], [0, 1, 0], [-math.sin(ty), 0, math.cos(ty)]])
        rzm = np.array([[math.cos(rz), -math.sin(rz), 0], [math.sin(rz), math.cos(rz), 0], [0, 0, 1]])
        r = rzm @ ry @ rx
        z = focal * pw / (self.fraction * fw)
        corners = np.array([[0, 0], [pw, 0], [pw, ph], [0, ph]], float)

        def project(p):
            q = np.c_[p - aim, np.zeros(len(p))] @ r.T + [0, 0, z]
            return np.c_[focal * q[:, 0] / q[:, 2], focal * q[:, 1] / q[:, 2]]
        dst = project(corners) + [fw / 2 + self.offset[0] * fw, fh / 2 + self.offset[1] * fh]
        return homography(corners, dst)

    def develop(self, lin, c):
        """Linear RGB irradiance (frame size) → what the phone's camera pipeline saves: a JPEG."""
        rng = self.rng
        fh, fw = lin.shape[:2]
        lin = gauss(lin, self.lens)
        if self.shake > 0:
            lin = motion(lin, self.shake, rng.uniform(0, math.pi))
        if self.glare > 0:
            gx, gy = rng.uniform(0.2, 0.8) * fw, rng.uniform(0.2, 0.8) * fh
            yy, xx = np.mgrid[0:fh, 0:fw]
            r2 = ((xx - gx) ** 2 + (yy - gy) ** 2) / (0.35 * fw) ** 2
            lin = lin + self.glare * np.exp(-r2)[..., None]
        yy, xx = np.mgrid[0:fh, 0:fw]
        rr = ((xx - fw / 2) ** 2 + (yy - fh / 2) ** 2) / ((fw / 2) ** 2 + (fh / 2) ** 2)
        lin = lin * (1 - self.vignette * rr)[..., None] * self.exposure
        # Bayer RGGB mosaic, noise, bilinear demosaic.
        mosaic = np.zeros((fh, fw))
        mosaic[0::2, 0::2] = lin[0::2, 0::2, 0]
        mosaic[0::2, 1::2] = lin[0::2, 1::2, 1]
        mosaic[1::2, 0::2] = lin[1::2, 0::2, 1]
        mosaic[1::2, 1::2] = lin[1::2, 1::2, 2]
        mosaic = mosaic + rng.normal(0, 1, mosaic.shape) * np.sqrt(self.noise * np.clip(mosaic, 0, None) + self.read ** 2)
        rgb = demosaic(mosaic)
        rgb[..., 0] *= self.wb[0]
        rgb[..., 2] *= self.wb[1]
        rgb = np.clip(rgb, 0, 1) ** self.gamma
        out = isp_denoise(to_srgb(rgb))
        if self.sharpen > 0:
            out = out + self.sharpen * (out - gauss(out, 1.4))
        img = Image.fromarray(np.clip(out, 0, 255).round().astype(np.uint8))
        return jpeg(self.quality)(img, c, rng)


def isp_denoise(rgb):
    """A phone ISP's noise reduction, roughly: chroma smoothed hard, luma lightly (in YCbCr, BT.601)."""
    y = 0.299 * rgb[..., 0] + 0.587 * rgb[..., 1] + 0.114 * rgb[..., 2]
    cb = rgb[..., 2] - y
    cr = rgb[..., 0] - y
    y = 0.5 * y + 0.5 * gauss(y, 0.7)
    cb = gauss(cb, 2.5)
    cr = gauss(cr, 2.5)
    r = y + cr
    b = y + cb
    g = (y - 0.299 * r - 0.114 * b) / 0.587
    return np.stack([r, g, b], axis=-1)


def demosaic(m):
    h, w = m.shape
    masks = np.zeros((3, h, w))
    masks[0, 0::2, 0::2] = 1
    masks[1, 0::2, 1::2] = 1
    masks[1, 1::2, 0::2] = 1
    masks[2, 1::2, 1::2] = 1
    out = np.zeros((h, w, 3))
    for ch in range(3):
        s = m * masks[ch]
        num = box3(s)
        den = box3(masks[ch])
        out[..., ch] = np.where(masks[ch] > 0, m, num / np.maximum(den, 1e-6))
    return out


def box3(a):
    p = np.pad(a, 1, mode="edge")
    wts = [(0, 0, 1), (0, 1, 2), (0, 2, 1), (1, 0, 2), (1, 1, 4), (1, 2, 2), (2, 0, 1), (2, 1, 2), (2, 2, 1)]
    h, w = a.shape
    return sum(wt * p[dy:dy + h, dx:dx + w] for dy, dx, wt in wts)


def photo_screen(cam_args, ss=2, screen_nits=1.0):
    """Photograph of a phone screen showing [img] (a screenshot-sized image) with RGB-stripe subpixels."""
    def op(img, c, rng):
        cam = Cam(rng, **cam_args)
        sw, sh = img.size
        aim = c.mean(axis=0)
        hmat = cam.plane_to_frame(sw, sh, aim)
        hinv = np.linalg.inv(hmat)
        fw, fh = cam.frame
        screen = to_lin(np.asarray(img, float)) * screen_nits
        acc = np.zeros((fh, fw, 3))
        ys, xs = np.mgrid[0:fh, 0:fw].astype(float)
        for sy in range(ss):
            for sx in range(ss):
                px = xs + (sx + 0.5) / ss
                py = ys + (sy + 0.5) / ss
                d = hinv[2, 0] * px + hinv[2, 1] * py + hinv[2, 2]
                u = (hinv[0, 0] * px + hinv[0, 1] * py + hinv[0, 2]) / d
                v = (hinv[1, 0] * px + hinv[1, 1] * py + hinv[1, 2]) / d
                inside = (u >= 0) & (v >= 0) & (u < sw) & (v < sh)
                ui = np.clip(u.astype(int), 0, sw - 1)
                vi = np.clip(v.astype(int), 0, sh - 1)
                sub = np.clip(((u - np.floor(u)) * 3).astype(int), 0, 2)
                lit = (v - np.floor(v)) < 0.82  # gaps between subpixel rows
                val = screen[vi, ui, :]
                sample = np.zeros((fh, fw, 3))
                for ch in range(3):
                    sample[..., ch] = np.where(lit & (sub == ch), val[..., ch] * 3 / 0.82, 0.0)
                # Off the screen: the phone's black bezel, then a desk.
                bez = (u >= -40) & (v >= -40) & (u < sw + 40) & (v < sh + 40) & ~inside
                desk = ~(inside | bez)
                sample[bez] = 0.01
                sample[desk] = [0.18, 0.14, 0.10]
                acc += sample
        lin = acc / (ss * ss)
        # Ambient light reflected by the glass: lifts the blacks a little.
        lin = lin * 0.9 + 0.015
        return cam.develop(lin, apply_h(hmat, c))
    return op


def photo_print(cam_args):
    """Photograph of a printed card ([img] = the print at 600 dpi, paper colour), under uneven room light."""
    def op(img, c, rng):
        cam = Cam(rng, **cam_args)
        pw, ph = img.size
        aim = c.mean(axis=0)
        hmat = cam.plane_to_frame(pw, ph, aim)
        fw, fh = cam.frame
        # Supersample 2× through Pillow's perspective transform (bilinear), then box down: some aliasing of
        # the halftone, like a real sensor.
        big = (fw * 2, fh * 2)
        s2 = np.diag([2.0, 2.0, 1.0]) @ hmat
        inv = np.linalg.inv(s2)
        inv = inv / inv[2, 2]
        warped = img.transform(big, Image.PERSPECTIVE, tuple(inv.flatten()[:8]), Image.BILINEAR,
                               fillcolor=(70, 60, 52))
        warped = warped.resize((fw, fh), Image.BOX)
        lin = to_lin(np.asarray(warped, float))
        light = 0.75 + 0.35 * lowfreq_noise(rng, fh, fw, 3)
        lin = lin * light[..., None]
        return cam.develop(lin, apply_h(hmat, c))
    return op


# ── print ────────────────────────────────────────────────────────────────────────────────────────────────

PAPER = np.array([0.94, 0.93, 0.89])
# Each ink's transmittance in R, G, B (a crude subtractive model).
INKS = {"c": [0.12, 0.62, 0.92], "m": [0.90, 0.18, 0.55], "y": [0.97, 0.90, 0.12], "k": [0.10, 0.10, 0.11]}


def print_card(width_mm=90, dpi=600, screen="offset", lpi=150):
    """The card printed [width_mm] wide: CMYK separation, halftone (offset AM 150 lpi) or stochastic (inkjet FM)."""
    def op(img, c, rng):
        nw = round(width_mm / 25.4 * dpi)
        img2, c2 = resize_to(img, c, nw, round(img.height * nw / img.width), "bicubic")
        a = np.asarray(img2, float) / 255.0
        k = 1 - a.max(axis=2)
        den = np.maximum(1 - k, 1e-6)
        cov = {"c": (1 - a[..., 0] - k) / den, "m": (1 - a[..., 1] - k) / den, "y": (1 - a[..., 2] - k) / den, "k": k}
        h, w = k.shape
        yy, xx = np.mgrid[0:h, 0:w].astype(float)
        refl = np.ones((h, w, 3)) * PAPER
        angles = {"c": 15, "m": 75, "y": 0, "k": 45}
        for name, cv in cov.items():
            cv = np.clip(cv, 0, 1)
            if screen == "offset":
                cell = dpi / lpi
                t = math.radians(angles[name])
                u = (xx * math.cos(t) + yy * math.sin(t)) / cell
                v = (-xx * math.sin(t) + yy * math.cos(t)) / cell
                spot = (np.cos(2 * math.pi * u) + np.cos(2 * math.pi * v)) / 4 + 0.5  # 0..1, dots at maxima
                ink = (1 - spot) < cv
            else:
                ink = rng.random((h, w)) < gauss(cv, 0.4)
            # Dot gain: ink spreads into the paper.
            cover = np.clip(gauss(ink.astype(float), 0.7) * 1.15, 0, 1)
            refl = refl * (1 - cover[..., None] * (1 - np.array(INKS[name])))
        tex = 1 + 0.035 * (lowfreq_noise(rng, h, w, 24) - 0.5) + rng.normal(0, 0.012, (h, w))
        refl = refl * tex[..., None]
        out = Image.fromarray(np.clip(to_srgb(refl), 0, 255).round().astype(np.uint8))
        return out, c2
    return op


def scan(dpi_from=600, dpi_to=300, quality=90):
    def op(img, c, rng):
        f = dpi_to / dpi_from
        img2, c2 = resize_to(img, c, round(img.width * f), round(img.height * f), "box")
        a = gauss(np.asarray(img2, float), 0.6)
        img3 = Image.fromarray(np.clip(a, 0, 255).round().astype(np.uint8))
        return jpeg(quality)(img3, c2, rng)
    return op


# ── pipelines ────────────────────────────────────────────────────────────────────────────────────────────

# Noise is per-pixel before the ISP's noise reduction (isp_denoise): σ ≈ √(noise·signal + read²) in linear light.
MILD = dict(fraction=0.6, tilt=(10, 8), rot=5, lens=0.9, shake=0.0, noise=0.004, read=0.002, wb=(1.08, 0.92),
            gamma=1.0, glare=0.0, sharpen=0.6, quality=90)
HARD = dict(fraction=0.45, tilt=(28, 20), rot=12, lens=1.5, shake=2.0, noise=0.012, read=0.005, wb=(1.25, 0.75),
            gamma=1.2, glare=0.25, sharpen=1.0, quality=80, exposure=0.75)


def pipelines():
    p = {}
    # chat apps (one send) — settings approximate each app's reported default behaviour, not the app itself
    p["chat/wechat-1280-q75"] = ("chat", [long_edge(1280), jpeg(75)])
    p["chat/telegram-1280-q87"] = ("chat", [long_edge(1280, "lanczos"), jpeg(87)])
    p["chat/whatsapp-1600-q70"] = ("chat", [long_edge(1600), jpeg(70)])
    p["chat/instagram-w1080-q80"] = ("chat", [width_to(1080), jpeg(80)])
    p["chat/line-1280-q80-ffmpeg"] = ("chat", [ffmpeg_jpeg(1280, 4)])
    p["chat/x-small-680-q85"] = ("chat", [long_edge(680), jpeg(85)])
    p["chat/webp-1080-q75"] = ("chat", [long_edge(1080), webp(75)])
    p["chat/datasaver-720-q60"] = ("chat", [long_edge(720, "bilinear"), jpeg(60)])
    p["chat/thumb-480-q70"] = ("chat", [long_edge(480), jpeg(70)])
    # several generations
    p["chat/wechat-x3"] = ("chat", [long_edge(1280), jpeg(75), jpeg(75), jpeg(75)])
    p["chat/telegram-wechat-line"] = ("chat", [long_edge(1280, "lanczos"), jpeg(87), long_edge(1280), jpeg(75),
                                               ffmpeg_jpeg(1080, 5)])
    p["chat/720-q70-x2-ffmpeg"] = ("chat", [ffmpeg_jpeg(720, 6), ffmpeg_jpeg(720, 6)])
    p["chat/webp75-then-jpeg75"] = ("chat", [long_edge(1080), webp(75), jpeg(75)])
    p["chat/q50-x3-shrinking"] = ("chat", [long_edge(1280), jpeg(50), long_edge(1080), jpeg(50), long_edge(960), jpeg(50)])
    # screenshots
    p["shot/viewer-png"] = ("shot", [viewer()])
    p["shot/viewer-wechat"] = ("shot", [viewer(), long_edge(1280), jpeg(75)])
    p["shot/viewer-iphone-telegram"] = ("shot", [viewer(1179, 2556, 180, 240, flt="bicubic"), long_edge(1280, "lanczos"), jpeg(87)])
    p["shot/viewer-crop-50pc-q75"] = ("shot", [viewer(), crop_to_code_context(), scale(0.5, "bilinear"), jpeg(75)])
    p["shot/viewer-wechat-x2"] = ("shot", [viewer(), long_edge(1280), jpeg(75), viewer(), long_edge(1280), jpeg(75)])
    p["shot/bubble540-wechat"] = ("shot", [chat_bubble(540), long_edge(1280), jpeg(75)])
    p["shot/bubble360-png"] = ("shot", [chat_bubble(360)])
    p["shot/bubble360-wechat"] = ("shot", [chat_bubble(360), long_edge(1280), jpeg(75)])
    # photos of a phone screen showing the card full-screen
    p["photo/screen-mild"] = ("photo", [viewer(), photo_screen(MILD)])
    p["photo/screen-hard"] = ("photo", [viewer(), photo_screen(HARD)])
    p["photo/screen-mild-wechat"] = ("photo", [viewer(), photo_screen(MILD), long_edge(1280), jpeg(75)])
    # prints
    p["print/offset-scan300"] = ("print", [print_card(), scan()])
    p["print/offset-photo-mild"] = ("print", [print_card(), photo_print(dict(MILD, fraction=0.55))])
    p["print/inkjet-photo-mild"] = ("print", [print_card(screen="fm"), photo_print(dict(MILD, fraction=0.55))])
    p["print/offset-photo-hard"] = ("print", [print_card(), photo_print(dict(HARD, fraction=0.45))])
    # what each app does by the published measurements (sources: docs/tidecode-prototype.md, "Chat apps by their measured rules")
    wechat, telegram, line = [wechat_size, jpeg(50)], [long_edge(1280, "bilinear"), jpeg(80)], [max_area(1280 * 1280), jpeg(70)]
    p["app/wechat"] = ("app", wechat)
    p["app/wechat-1920"] = ("app", [long_edge(1920, "bilinear"), jpeg(60)])
    p["app/telegram"] = ("app", telegram)
    p["app/telegram-800-preview"] = ("app", telegram + [long_edge(800), jpeg(80)])
    p["app/line-standard"] = ("app", line)
    p["app/line-high"] = ("app", [max_area(2048 * 2048), jpeg(75)])
    p["app/line-low"] = ("app", [max_area(960 * 960), jpeg(40)])
    p["app/imessage"] = ("app", [lambda img, c, rng: (img, c)])
    p["app/imessage-low"] = ("app", [long_edge(1280), jpeg_under(100)])
    p["app/mms"] = ("app", [long_edge(1600), jpeg_under(100, start=50)])
    p["app/whatsapp"] = ("app", [long_edge(1600), jpeg(55)])
    p["app/wechat-telegram-line"] = ("app", wechat + telegram + line)
    # cropped, before it is sent and after
    p["crop/half-wechat"] = ("app", [crop_foot()] + wechat)
    p["crop/telegram-half"] = ("app", telegram + [crop_foot(), jpeg(80)])
    p["crop/tight-wechat"] = ("app", [crop_foot(0.3)] + wechat)
    p["crop/line-tight-line"] = ("app", line + [crop_foot(0.3)] + line)
    # a screenshot of a chat with the card in it as a message, kept and sent on
    for app, sent in (("wechat", wechat), ("telegram", telegram), ("line", line)):
        for shade in ("light", "dark"):
            p[f"chatshot/{app}-{shade}"] = ("app", sent + [chat_bubble(560, dark=shade == "dark")])
            p[f"chatshot/{app}-{shade}-sent"] = ("app", sent + [chat_bubble(560, dark=shade == "dark")] + sent)
    # size sweeps
    for le in (1280, 1080, 900, 760, 640, 540, 460, 400, 340, 280):
        p[f"sweep-chat/{le}-q75"] = ("sweep-chat", [long_edge(le), jpeg(75)])
    for fr in (0.85, 0.6, 0.45, 0.34, 0.26, 0.18):
        p[f"sweep-photo/screen-{int(fr * 100)}pc"] = ("sweep-photo", [viewer(), photo_screen(dict(MILD, fraction=fr))])
    return p


# Which originals each family takes (the photo / print paths are slow: fewer images).
def wants(family, row, idx):
    if family in ("chat", "shot", "app", "sweep-chat"):
        return True
    if family in ("photo", "sweep-photo"):
        return row["id"] == "-1" and idx % 2 == 0 or row["id"] != "-1"
    if family == "print":
        return row["format"] == "Card" and (row["id"] == "-1" and idx % 2 == 0 or row["id"] != "-1")
    return True


def run_one(args):
    root, name, row = args
    family, ops = pipelines()[name]
    stem = row["file"][:-4]
    seed = zlib.crc32(f"{name}|{stem}".encode())
    rng = np.random.default_rng(seed)
    img = Image.open(os.path.join(root, "cards", row["file"])).convert("RGB")
    # A card without a code tracks where its code would sit (the photo still aims at the foot row).
    x, y, w, h = (float(row[k]) for k in ("codeX", "codeY", "codeW", "codeHeightPx"))
    c = np.array([[x, y], [x + w, y], [x + w, y + h], [x, y + h]], float)
    for op in ops:
        img, c = op(img, c, rng)
    out_dir = os.path.join(root, "out", name)
    os.makedirs(out_dir, exist_ok=True)
    ext = img.info.get("ext", "png")
    path = os.path.join(out_dir, f"{stem}.{ext}")
    if "bytes" in img.info:
        open(path, "wb").write(img.info["bytes"])
    else:
        img.save(path, optimize=False, compress_level=1)
    decode_path = path
    if ext == "webp":  # Java's ImageIO can't read WebP: the decoded pixels, losslessly
        decode_path = path[:-5] + ".decoded.png"
        img.save(decode_path, compress_level=1)
    rel = os.path.relpath(path, root)
    return {
        "path": rel, "decode": os.path.relpath(decode_path, root), "pipeline": name, "family": family,
        "src": row["file"], "case": row["case"], "layout": row["layout"], "format": row["format"],
        "tone": row["tone"], "theme": row["theme"], "seed": row["seed"], "lang": row["lang"], "id": row["id"],
        "fits": row["fits"], "srcCodeH": row["codeHeightPx"], "codeH": f"{code_height(c):.2f}" if row["id"] != "-1" else "",
        "w": img.width, "h": img.height,
        "corners": " ".join(f"{v:.1f}" for v in c.flatten()) if row["id"] != "-1" else "",
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("root")
    ap.add_argument("--jobs", type=int, default=4)
    ap.add_argument("--only", default="", help="comma-separated pipeline name prefixes")
    a = ap.parse_args()
    rows = list(csv.DictReader(open(os.path.join(a.root, "cards", "manifest.csv"))))
    # The code a code-less image stands in for: its case's 22 dp code (a card) or 28 dp one (a story's backdrop).
    big = {r["case"]: r for r in rows if r["file"].split("--")[1:2] in (["h22"], ["h28"])}
    for r in rows:
        if r["id"] == "-1":
            r.update({k: big[r["case"]][k] for k in ("codeX", "codeY", "codeW", "codeHeightPx")})
    names = list(pipelines())
    if a.only:
        names = [n for n in names if any(n.startswith(p) for p in a.only.split(","))]
    tasks = []
    for name in names:
        family = pipelines()[name][0]
        for i, r in enumerate(rows):
            if wants(family, r, i):
                tasks.append((a.root, name, r))
    print(f"{len(tasks)} images over {len(names)} pipelines", file=sys.stderr)
    out = []
    with ProcessPoolExecutor(a.jobs) as ex:
        for k, res in enumerate(ex.map(run_one, tasks, chunksize=4)):
            out.append(res)
            if k % 200 == 0:
                print(f"  {k}/{len(tasks)}", file=sys.stderr)
    index = os.path.join(a.root, "out", "index.csv")
    old = []
    if a.only and os.path.exists(index):
        done = {r["pipeline"] for r in out}
        old = [r for r in csv.DictReader(open(index)) if r["pipeline"] not in done]
    with open(index, "w", newline="") as f:
        wr = csv.DictWriter(f, fieldnames=list(out[0].keys()))
        wr.writeheader()
        wr.writerows(old + out)


if __name__ == "__main__":
    main()
