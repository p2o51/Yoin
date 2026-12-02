#!/usr/bin/env bash
# Motion book: turn a 60 fps PNG sequence with alpha (app/src/test/java/com/gpo/yoin/motionbook) into
#   <name>_alpha.mov      ProRes 4444 with alpha (for the editor)
#   <name>_on_white.mp4   H.264 preview over white (CRF 10)
#   <name>_on_dark.mp4    H.264 preview over #121212 (CRF 10)
#   <name>_on_white.mov   HEVC preview over white (10-bit, near-lossless, tagged hvc1 for QuickTime)
#   <name>_on_dark.mov    HEVC preview over #121212
#   <name>_contact.png    ~8 frames across the moving part, over a checkerboard, frame numbers under each
#
# usage: scripts/motion-book-encode.sh <frames_dir> <out_dir> <name> [contact_first-contact_last]
# The contact sheet spans the frames that change unless a 1-based range is given (a component with an
# idle loop, e.g. the playing pill's progress, changes on every frame).
set -euo pipefail
FRAMES=${1:?frames dir}
OUT=${2:?out dir}
NAME=${3:?name}
FFMPEG=${FFMPEG:-ffmpeg}
FPS=60
mkdir -p "$OUT"

"$FFMPEG" -loglevel error -y -framerate $FPS -i "$FRAMES/%04d.png" \
  -c:v prores_ks -profile:v 4 -pix_fmt yuva444p10le -alpha_bits 16 -vendor apl0 \
  "$OUT/${NAME}_alpha.mov"

SIZE=$(ffprobe -v error -select_streams v:0 -show_entries stream=width,height -of csv=s=x:p=0 "$FRAMES/0001.png")
for bg in white:white dark:0x121212; do
  label=${bg%%:*}
  color=${bg#*:}
  "$FFMPEG" -loglevel error -y -framerate $FPS -i "$FRAMES/%04d.png" \
    -filter_complex "color=c=$color:s=$SIZE:r=$FPS[bg];[bg][0:v]overlay=shortest=1:format=auto,setsar=1,format=yuv420p" \
    -c:v libx264 -crf 10 -preset slow -r $FPS -movflags +faststart \
    "$OUT/${NAME}_on_${label}.mp4"
  "$FFMPEG" -loglevel error -y -framerate $FPS -i "$FRAMES/%04d.png" \
    -filter_complex "color=c=$color:s=$SIZE:r=$FPS[bg];[bg][0:v]overlay=shortest=1:format=auto,setsar=1,format=yuv420p10le" \
    -c:v libx265 -crf 8 -preset slow -tag:v hvc1 -x265-params log-level=error -r $FPS -movflags +faststart \
    "$OUT/${NAME}_on_${label}.mov"
done

python3 - "$FRAMES" "$OUT/${NAME}_contact.png" "${4:-}" <<'PY'
import hashlib, os, sys
from PIL import Image, ImageDraw

frames_dir, out, span = sys.argv[1], sys.argv[2], sys.argv[3]
files = sorted(f for f in os.listdir(frames_dir) if f.endswith('.png'))
if span:
    first, last = (int(v) - 1 for v in span.split('-'))
else:
    digests = [hashlib.md5(open(os.path.join(frames_dir, f), 'rb').read()).hexdigest() for f in files]
    changed = [i for i in range(1, len(files)) if digests[i] != digests[i - 1]]
    first, last = (changed[0] - 1, changed[-1]) if changed else (0, len(files) - 1)
count = min(8, last - first + 1)
picks = sorted({round(first + k * (last - first) / (count - 1)) for k in range(count)}) if count > 1 else [first]
images = [Image.open(os.path.join(frames_dir, files[i])).convert('RGBA') for i in picks]
w, h = images[0].size
wide = w >= h
gap, label = 24, 44
cols, rows = (1, len(images)) if wide else (len(images), 1)
sheet = Image.new('RGBA', (cols * w + (cols + 1) * gap, rows * (h + label) + (rows + 1) * gap), (255, 255, 255, 255))
checker = Image.new('RGBA', (w, h))
draw_c = ImageDraw.Draw(checker)
cell = 24
for y in range(0, h, cell):
    for x in range(0, w, cell):
        draw_c.rectangle([x, y, x + cell - 1, y + cell - 1], fill=(214, 214, 214, 255) if (x // cell + y // cell) % 2 else (244, 244, 244, 255))
draw = ImageDraw.Draw(sheet)
for k, (i, im) in enumerate(zip(picks, images)):
    c, r = (0, k) if wide else (k, 0)
    x = gap + c * (w + gap)
    y = gap + r * (h + label + gap)
    tile = checker.copy()
    tile.alpha_composite(im)
    sheet.paste(tile, (x, y))
    draw.text((x, y + h + 8), f"frame {i + 1}  ·  {i * 1000 / 60:.0f} ms", fill=(40, 40, 40, 255), font_size=28)
sheet.convert('RGB').save(out)
print(f"contact sheet: frames {[p + 1 for p in picks]} of {len(files)}")
PY
