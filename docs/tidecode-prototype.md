# 潮汐码 recognition prototype (YOI-146, step 1)

2026-12-19 · prototype only: shared Kotlin encoder + decoder + a synthetic degradation bench. No card UI, no server, no app wiring.
Code: `shared/src/commonMain/kotlin/com/gpo/yoin/shared/tidecode/`.

## Summary

- **The 40-bit ID fits.** It needs 75 binary dots plus the two rings and a lead dot. The PDF's 46 ternary slots can't hold 40 bits with real error correction.
- **It reads reliably once the code is ≥ 18 px tall in the image being decoded.** At 16 px it reads 88–100% of the time; at ≤ 14 px it never reads.
- **The PDF's share chain reads 100%.** That chain is a 1000 px card (code 44 px) → 1080 px phone screenshot → re-shared at 50%, which leaves the code ≈ 24 px tall.
- **No wrong ID was ever accepted:** 0 in ~4,300 degraded decodes, 400 code-less cards and 200 decoys.
- The code is ~11% wider than in the PDF: **196 × 44** (design units = px on the PDF's 1000 px card), against 172–176 × 44.
- Not proven: real camera photos, printed cards, real share apps' recompression, decode speed on a phone.

## Scheme: what changed from the PDF and why

| | PDF (Gemini) | Prototype | Why |
|---|---|---|---|
| Slots | 46, ternary (none / small / large) | **75, binary** (dot / no dot); every dot the same size (6.2) | Blur, JPEG and downscaling destroy dot size first. A 4.2 vs 7.2 px difference is about 1.5 px after a 50% re-share. Dot presence survives. |
| Capacity | "71.7 bits, 40 ID + 31 RS, survives 3–4 missing dots" | **40 ID bits + 35 parity bits** | The PDF's 31 bits of RS over bytes corrects about 1–2 symbols, not 3–4 dots. |
| Error correction | RS, unspecified | **Reed–Solomon RS(15, 8) over GF(32)**: 5 neighbouring slots = one 5-bit symbol, minimum distance 8 | GF(32) matches one symbol to one small cluster of dots, so local damage hits few symbols. |
| Wrong-read protection | CRC "校验位", unspecified | The decoder accepts only **2·errors + erasures ≤ 4** (at most 2 errors, or 4 low-confidence symbols erased). That holds 3 of the 7 parity symbols back as the check. | Holding parity back costs the same bits as a separate CRC, rejects just as well, and leaves the strictness adjustable. |
| Whitening | – | A fixed 75-bit mask is XORed in, so any ID inks about half the slots (2–3 per symbol) | No blank or all-dot codes. |
| Locator | Wordmark box (left) + 2 rings (right) | **2 rings ◎ (right) + an always-printed lead dot (left)**. The wordmark is not used. | Fonts render differently per platform. The rings are outer 17, stroke 3.0, centre dot 3.0 — a larger gap than the PDF's ◎, so they still show at 24 px. |
| Layout | Poisson scatter or 3 ripple streamlines | A jittered hex lattice: 5 rows 8.2 apart, pitch 9.6, a slow vertical ripple, a fan-shaped start (closest to 余韵涟漪) | The densest arrangement that keeps the dots apart (min centre distance 8.4). With half the slots empty it still looks irregular. |
| Size | 172–176 × 44 | **196 × 44** | 75 slots need the room. A 32-bit ID would drop 10 slots (≈ 25 units narrower), if 51 ever wants a shorter strip. |

Images: `/Users/gpo/Developer/yoi146/out/tidecode_design.png` (anatomy) and `/Users/gpo/Developer/yoi146/out/tidecode_degraded.png` (degraded examples, each with the box where it was read).

### Decoder steps (`TideReader`)

1. Adaptive threshold (two window sizes) → ink blobs, the paper holes they enclose, and darkness peaks (dots that blur together keep one peak each).
2. Ring candidates = roundish holes inside a blob. Letter counters and the mark also pass; later steps throw them out.
3. Each ring pair with the right size and spacing gives a similarity transform. The fit then **grows leftwards from the rings** (match the nearby slots to dots → refit affine → homography → reach further), which follows tilt and perspective.
4. Gates before RS: the lead dot sits where the fit puts it; the whole code is inside the image; at least 12 dots sit on slots.
5. Each slot centre is sampled, and dot vs paper is decided by one global split, then refined against nearby slots' dot and paper levels (handles gradients and busy covers).
6. RS decode: errors only; then the 2, then the 4 least-confident symbols erased.

Both polarities (dark-on-light and light-on-dark) are tried, as are any rotation and position. Mirrored images (a front camera) are not handled.

## Results

Synthetic bench (`TideCodeHarnessTest`, JVM, Java2D card render, ImageIO JPEG with 4:2:0 chroma). Each row used 100 random IDs (size sweep: 50). Single thread, ~3 min.

| Condition | Code height decoded | Read OK | Wrong ID accepted |
|---|---|---|---|
| Clean, 1000 px card | 44 px | 100% | 0 |
| Gaussian blur σ 1.0 / 1.5 / 2.0 | 44 px | 100% / 100% / 100% | 0 |
| Gaussian blur σ 3.0 (past the limit) | 44 px | 0% | 0 |
| JPEG q75 / q50 / q30 / q15 | 44 px | 100% each | 0 |
| **Share chain**: ×1.08 screenshot J90 → 50% (area) J75 | 23.8 px | **100%** | 0 |
| Share chain, careless: 50% bilinear (no prefilter) J60 | 23.8 px | 100% | 0 |
| Share chain, then re-shared at 50% again | 11.9 px | 0% | 0 |
| Share chain on a light-on-dark / busy cover / dot-grid card | 23.8 px | 100% / 100% / 100% | 0 |
| Light-on-dark card / busy cover background, clean | 44 px | 100% / 100% | 0 |
| Rotate 5° / 15° / 180° | 44 px | 100% each | 0 |
| Tilt: keystone 15% + rotate 4° + blur 0.8 + J85 | 44 px | 100% | 0 |
| Tilt: keystone 30% + rotate 8° + J85 | 44 px | 100% | 0 |
| Noise σ 8 / σ 16 (+J85) | 44 px | 100% / 100% | 0 |
| Low contrast ×0.4 / dark (−70) / washed out (+70) / gamma 2.2 | 44 px | 100% each | 0 |
| "Camera-like": tilt 10%, rot 6°, blur 1.2, noise 6, tone, J80 | 44 px | 100% | 0 |
| Damage: paper-coloured scratch across the strip | 44 px | 68% | 0 |
| Damage: glare patch over a quarter of the strip | 44 px | 91% | 0 |
| Damage: ink blot over a few slots | 44 px | 100% | 0 |
| Damage: scratch, then the share chain | 23.8 px | 82% | 0 |

**Minimum size** (plain card shrunk to the given code height; 50 IDs each):

| Code height in decoded image | 12 px | 14 px | 16 px | 18 px | 20–40 px |
|---|---|---|---|---|---|
| Area shrink + J80 | 0% | 0% | 88% | 100% | 100% |
| Blur 0.6 + bilinear shrink + J60 | 0% | 0% | 100% | 100% | 100% |

Below 16 px the rings' hole closes up and nothing reads. Nothing ever reads wrong, either.

**False reads**
- Cards with no code (all four backgrounds, clean and through the share chain): **0 reads in 400**.
- Decoys with real rings and a real lead dot but random slot dots, the worst case for the check: **0 reads in 200**.
- The RS check alone, fed random 75-bit words through all three decode attempts, passes **6 in 100,000** (≈ 6 × 10⁻⁵). That is the rate for a garbage candidate that has already passed the ring, lead-dot and dot-alignment gates, and passing those is rare (0 in the 600 images above).
- In the app, two more things cut the risk further: the camera can require the same ID in 2 frames, and a wrong 40-bit ID almost never exists on the server (1 M snapshots fill ~10⁻⁶ of the ID space).

**What the bench says**
- Where the code is located, the dot reads are nearly perfect (RS fixes ~0 symbols in every non-damage condition). Failures are all-or-nothing localisation failures at small sizes or heavy blur. RS earns its keep against physical damage (1–2 symbols fixed on average).
- **Weak spot:** a line along a row of dots (a scratch, a fold) cuts many symbols at once, because each symbol is a vertical band of 5 slots. If printed cards matter, options are RS(16, 8) (t = 3, 80 slots) or a symbol layout that mixes rows and columns.
- Decode time on the JVM (MacBook) is 2–13 ms for a 1000 × 260 image, up to ~45 ms when damage forces erasure attempts.

### What the sizes mean

- On the PDF's card (1000 px wide, code 44 px = 4.4% of the width), one 50% re-share of a full-width phone screenshot is fine (24 px). **Two re-shares are not** (12 px).
- The app's real card is 360 dp wide, with a 22 dp foot row (mark + "Yoin"). If the code matches the foot row's height, it is **6.1%** of the card width. That gives ≈ 33 px after one re-share and ≈ 16 px (marginal) after two.
- Rule of thumb: the code must be ≥ 18 px tall, i.e. ≥ ~80 px wide (196/44 × 18), in whatever image the decoder sees. In a 1280 px wide camera frame that is ~6% of the frame width.

## Not proven yet

- **Real camera photos:** focus, motion blur, screen moiré, auto-exposure, glare on glossy prints, rolling shutter. The "camera-like" row is synthetic.
- **Real share apps:** WeChat, Instagram, LINE and X each have their own resizers and JPEG settings (and some re-encode to WebP/HEIF). Only ImageIO JPEG 4:2:0 and my own resizers were simulated.
- **Printed cards:** ink spread, paper texture, matte vs gloss. At 300 dpi a 4 mm code is ~47 px tall, enough on paper, but the camera distance it allows is unknown.
- **The scan pipeline on a device:** CameraX frames (the Y plane can go straight in as `TideGray`), cropping and downscaling a 1080p frame, decode time on a phone (likely 10× the desktop numbers without a region of interest), and multi-frame confirmation.
- **The real card:** the real mark and fonts, the 10 layouts, real cover colours, and the 1440 px export.
- **Looks:** 51 hasn't seen it. The rings, the lead dot and the lattice were chosen for reliability. Cosmetic dot-size variation could come back if the smallest dot stays ≥ ~5.8 units.
- No version field. The mask and RS constants define "v1"; a future version should change the mask so old decoders fail cleanly.

## Recommended next step

Still no server and no card UI. Run a **real-image check**:

1. Render ~20 codes onto real card exports.
2. Share them through WeChat, Instagram and LINE, take screenshots, and also photograph the screens and a few prints with the Pixel Tablet and a phone.
3. Drop the images in a folder and add a JVM test that decodes the folder and reports read / no-read / wrong.

If that holds, step 2 is the card UI (code height = foot-row height, ~6% of the card width), and step 3 the snapshot server.

## Run it

```
# smoke tests (always on; a few seconds)
./gradlew :shared:jvmTest --tests 'com.gpo.yoin.shared.tidecode.*'
# full bench → results.md, tidecode_degraded.png, tidecode_design.png (default 60 IDs/row, ~2 min)
./gradlew :shared:jvmTest --tests '*TideCodeHarnessTest*' -Pyoin.tidecodeReport=$PWD/build/tidecode [-Pyoin.tidecodeTrials=100]
```
