#!/usr/bin/env python3
"""YOI-146 潮汐码 real-image bench: tables (results.md) and contact sheets from out/index.csv + out/results.csv.

    python3 -I scripts/tidecode/real_report.py build/tidecode-real [--tag before]
"""
import argparse
import csv
import os
import statistics
from collections import defaultdict

from PIL import Image, ImageDraw, ImageFont

BINS = [0, 10, 12, 14, 16, 18, 20, 22, 24, 28, 32, 40, 56, 1000]


def load(root, results="results.csv"):
    idx = {r["path"]: r for r in csv.DictReader(open(os.path.join(root, "out", "index.csv")))}
    rows = []
    for r in csv.DictReader(open(os.path.join(root, "out", results))):
        row = dict(idx[r["path"]])
        row.update(r)
        coded = row["id"] != "-1"
        row["coded"] = coded
        row["ok"] = coded and row["read"] == row["id"]
        row["wrong"] = row["read"] != "" and row["read"] != row["id"]
        rows.append(row)
    return rows


def pct(a, b):
    return "–" if b == 0 else f"{100 * a / b:.0f}%"


def bin_of(h):
    for lo, hi in zip(BINS, BINS[1:]):
        if lo <= h < hi:
            return lo, hi
    return BINS[-2], BINS[-1]


def bin_label(lo, hi):
    return f"<{hi}" if lo == 0 else (f"≥{lo}" if hi == 1000 else f"{lo}–{hi - 1}")


def group(r):
    """Size-table groups: pipelines that degrade alike, whatever their size knob."""
    p = r["pipeline"]
    if p.startswith(("chat/", "sweep-chat/")):
        return "chat apps (re-encode / resize)"
    if p.startswith("shot/"):
        return "screenshots (viewer, chat bubble)"
    if "hard" in p:
        return "photo, hard (screen or print)"
    if p.startswith(("photo/", "sweep-photo/")):
        return "photo of a screen, mild"
    if "scan" in p:
        return "print, scanned 300 dpi"
    return "photo of a print, mild"


def tables(rows):
    out = []
    main = [r for r in rows if r["fits"].lower() == "true"]
    by_pipe = defaultdict(list)
    for r in main:
        by_pipe[r["pipeline"]].append(r)
    out.append("| Pipeline | Code height (median, min–max px) | Read OK | Wrong ID | Code-less images: false reads | Median ms |")
    out.append("|---|---|---|---|---|---|")
    for name, rs in by_pipe.items():
        coded = [r for r in rs if r["coded"]]
        none = [r for r in rs if not r["coded"]]
        hs = [float(r["codeH"]) for r in coded]
        ok = sum(r["ok"] for r in coded)
        wrong = sum(r["wrong"] for r in coded)
        fr = sum(r["wrong"] for r in none)
        ms = statistics.median(float(r["ms"]) for r in rs)
        out.append(f"| {name} | {statistics.median(hs):.0f} ({min(hs):.0f}–{max(hs):.0f}) | {ok}/{len(coded)} = {pct(ok, len(coded))} "
                   f"| {wrong} | {fr}/{len(none)} | {ms:.0f} |")
    out.append("")

    # by code height bin and family
    fams = list(dict.fromkeys(group(r) for r in main))
    out.append("**Read rate by code height in the decoded image** (pipelines that degrade alike pooled; n in brackets)")
    out.append("")
    present = sorted({bin_of(float(r["codeH"])) for r in main if r["coded"]})
    out.append("| Pipelines | " + " | ".join(bin_label(*b) for b in present) + " | min height ≥ 95% | min height 100% |")
    out.append("|---|" + "---|" * len(present) + "---|---|")
    for fam in fams:
        cells = []
        stats = {}
        for b in present:
            rs = [r for r in main if group(r) == fam and r["coded"] and bin_of(float(r["codeH"])) == b]
            ok = sum(r["ok"] for r in rs)
            stats[b] = (ok, len(rs))
            cells.append("" if not rs else f"{pct(ok, len(rs))} ({len(rs)})")
        out.append(f"| {fam} | " + " | ".join(cells) + f" | {min_height(stats, 0.95)} | {min_height(stats, 1.0)} |")
    out.append("")

    # by tone × theme
    out.append("**Read rate by card tone and theme** (chat + screenshot pipelines, code ≥ 18 px in the decoded image)")
    out.append("")
    tones = ["Soft", "Mist", "Paper", "Vivid", "Deep"]
    seeds = sorted({r["seed"] for r in main})
    out.append("| Palette / theme | " + " | ".join(tones) + " |")
    out.append("|---|" + "---|" * len(tones))
    for seed in seeds:
        for theme in ("light", "dark"):
            cells = []
            for tone in tones:
                rs = [r for r in main if r["family"] in ("chat", "shot") and r["coded"] and r["seed"] == seed
                      and r["theme"] == theme and r["tone"] == tone and float(r["codeH"]) >= 18]
                cells.append("" if not rs else f"{pct(sum(r['ok'] for r in rs), len(rs))} ({len(rs)})")
            if any(cells):
                out.append(f"| {seed} / {theme} | " + " | ".join(cells) + " |")
    out.append("")

    nofit = [r for r in rows if r["fits"].lower() != "true"]
    if nofit:
        coded = [r for r in nofit if r["coded"]]
        out.append(f"Codes that overlap the foot's sign (Note story, excluded above): {sum(r['ok'] for r in coded)}/{len(coded)} read, "
                   f"{sum(r['wrong'] for r in nofit)} wrong.")
        out.append("")
    allwrong = [r for r in rows if r["wrong"]]
    out.append(f"**Wrong IDs over everything: {len(allwrong)} in {len(rows)} decodes** "
               f"({sum(r['coded'] for r in rows)} with a code, {sum(not r['coded'] for r in rows)} without).")
    for r in allwrong[:20]:
        out.append(f"- {r['path']}: read {r['read']}, expected {r['id']}")
    return "\n".join(out)


def min_height(stats, need):
    """Smallest bin edge from which every bin (with data) reads at ≥ need."""
    keys = sorted(stats)
    best = None
    for k in reversed(keys):
        ok, n = stats[k]
        if n == 0:
            continue
        if ok / n >= need - 1e-9:
            best = k[0]
        else:
            break
    return "–" if best is None else (f"{best} px" if best > 0 else "all")


# ── contact sheets ───────────────────────────────────────────────────────────────────────────────────────


def font(size):
    try:
        return ImageFont.load_default(size=size)
    except Exception:
        return ImageFont.load_default()


def crop_cell(root, r, cell_w=420, cell_h=150):
    img = Image.open(os.path.join(root, r["path"])).convert("RGB")
    c = [float(v) for v in r["corners"].split()] if r["corners"] else None
    if c is None:
        return None
    xs, ys = c[0::2], c[1::2]
    h = max(ys) - min(ys)
    w = max(xs) - min(xs)
    x0, x1 = min(xs) - 0.55 * w, max(xs) + 0.25 * w
    y0, y1 = min(ys) - 0.9 * h, max(ys) + 0.9 * h
    crop = img.crop((int(x0), int(y0), int(x1), int(y1)))
    f = min(cell_w / crop.width, (cell_h - 22) / crop.height)
    shown = crop.resize((max(1, int(crop.width * f)), max(1, int(crop.height * f))), Image.NEAREST if f > 1 else Image.LANCZOS)
    cell = Image.new("RGB", (cell_w, cell_h), (250, 250, 250))
    cell.paste(shown, (0, 22))
    d = ImageDraw.Draw(cell)
    if r["foundCorners"]:
        fc = [float(v) for v in r["foundCorners"].split()]
        pts = [((fc[2 * i] - int(x0)) * f, (fc[2 * i + 1] - int(y0)) * f + 22) for i in range(4)]
        d.polygon(pts, outline=(255, 0, 200))
    status = "OK" if r["ok"] else ("WRONG " + r["read"] if r["wrong"] else "no read")
    colour = (0, 130, 0) if r["ok"] else (200, 0, 0)
    d.text((4, 3), f"{r['tone']}/{r['theme']}/{r['seed']} code {float(r['codeH']):.0f}px: {status}", fill=colour, font=font(13))
    return cell


def sheet(root, rows, pipelines, path, per_row=4, title=""):
    cells_rows = []
    for name in pipelines:
        rs = [r for r in rows if r["pipeline"] == name and r["coded"] and r["fits"].lower() == "true"]
        if not rs:
            continue
        # light, dark, a tinted (Vivid) and the smallest code; misses first if any
        rs.sort(key=lambda r: float(r["codeH"]))
        pick = []
        for pred in (lambda r: not r["ok"], lambda r: r["tone"] == "Vivid", lambda r: r["theme"] == "dark",
                     lambda r: r["tone"] in ("Soft", "Mist"), lambda r: True):
            for r in rs:
                if pred(r) and r not in pick:
                    pick.append(r)
                    break
        cells_rows.append((name, [crop_cell(root, r) for r in pick[:per_row]]))
    if not cells_rows:
        return
    cw, ch, lw = 420, 150, 230
    out = Image.new("RGB", (lw + cw * per_row, 30 + ch * len(cells_rows)), "white")
    d = ImageDraw.Draw(out)
    d.text((6, 6), title, fill=(0, 0, 0), font=font(16))
    for i, (name, cells) in enumerate(cells_rows):
        y = 30 + ch * i
        rs = [r for r in rows if r["pipeline"] == name and r["coded"] and r["fits"].lower() == "true"]
        d.text((6, y + 40), name, fill=(0, 0, 0), font=font(13))
        d.text((6, y + 60), f"read {sum(r['ok'] for r in rs)}/{len(rs)}", fill=(0, 0, 0), font=font(13))
        for j, c in enumerate(cells):
            if c is not None:
                out.paste(c, (lw + cw * j, y))
    out.save(path)


def overview(root, rows, pipelines, path, per_row=3, w=300):
    """Whole decoded images (photo / print): what the reader is given."""
    sel = []
    for name in pipelines:
        rs = [r for r in rows if r["pipeline"] == name and r["coded"] and r["fits"].lower() == "true"]
        rs.sort(key=lambda r: (r["ok"], r["path"]))
        sel.append((name, rs[:1] + rs[len(rs) // 2: len(rs) // 2 + per_row - 1]))
    if not sel:  # a run of chat pipelines alone
        return
    hcell = int(w * 1.45)
    out = Image.new("RGB", (w * per_row, (hcell + 20) * len(sel)), "white")
    d = ImageDraw.Draw(out)
    for i, (name, rs) in enumerate(sel):
        for j, r in enumerate(rs):
            img = Image.open(os.path.join(root, r["path"])).convert("RGB")
            f = min(w / img.width, hcell / img.height)
            out.paste(img.resize((int(img.width * f), int(img.height * f)), Image.LANCZOS), (w * j, (hcell + 20) * i + 20))
            status = "OK" if r["ok"] else "no read"
            d.text((w * j + 4, (hcell + 20) * i + 3), f"{name} {float(r['codeH']):.0f}px {status}", fill=(0, 0, 0), font=font(12))
    out.save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("root")
    ap.add_argument("--results", default="results.csv")
    ap.add_argument("--tag", default="")
    a = ap.parse_args()
    rows = load(a.root, a.results)
    md = tables(rows)
    suffix = f"-{a.tag}" if a.tag else ""
    open(os.path.join(a.root, f"results{suffix}.md"), "w").write(md + "\n")
    print(md)
    pipes = list(dict.fromkeys(r["pipeline"] for r in rows))
    for fam in ("chat", "shot", "photo", "print", "sweep-chat", "sweep-photo"):
        names = [p for p in pipes if p.split("/")[0] == fam]
        sheet(a.root, rows, names, os.path.join(a.root, f"sheet-{fam}{suffix}.png"), title=f"{fam}: code crops (magenta = where the reader found it)")
    overview(a.root, rows, [p for p in pipes if p.startswith(("photo/", "print/"))], os.path.join(a.root, f"sheet-photo-print-whole{suffix}.png"))


if __name__ == "__main__":
    main()
