# Focus v15 on Android

The owner's finished prototype `yoin-focus-v15.html` (2026-12-05, 「现在这个效果特别好」) is the spec. This is the phone port: the cover full-bleed at the top, its bottom running into a slowly turning pool of its own inks, the lyrics riding the pool's left side, gathering out of the ink behind the PAUSE row and bleeding back into it in place when they leave at the top. On a track change the old cover sinks while the new one rises, and the old colours linger in pockets of the pool.

Code: `app/src/main/java/com/gpo/yoin/ui/nowplaying/focusink/`.

| File | What |
|---|---|
| `FocusInkShaders.kt` | The two AGSL passes (pool, composite). |
| `FocusInkStage.kt` | The composable, frame loop, track change wiring, the API < 33 fallback. |
| `FocusInkUniforms.kt` | Every uniform of both passes for one frame, as plain floats. Pure Kotlin. |
| `FocusInkMotion.kt` | Line timing, exit / entry, stirs, the track change, seeds. Pure Kotlin. |
| `FocusInkPalette.kt` / `FocusInkColor.kt` | The cover's inks and text roles in OKLab. Pure Kotlin. |
| `FocusInkText.kt` / `FocusInkAtlas.kt` | Lyric wrap and the glyph atlas. |
| `FocusInkParams.kt` | Every prototype knob at the value the file ships with. |

## What the owner changed between v4 and v15

- **The field became a pool that turns.** In v4 the field drifted in place. In v15 the whole pool turns clockwise around a pivot, once every 34 s. Each layer turns at its own speed: the two warps, the ink bands and the lightness. So the picture is carried round while it folds into itself, and it never resets (v6 「自然流动」, the default). A slow, bounded wobble lets some currents run ahead. The older flow-map version is still in the prototype as an option.
- **Paper texture.** The paper's tooth roughens the ink edges (`rough` .5). Pigment settles in the paper's valleys (granulation, `gran` .4). Both are static in screen space.
- **Accent ink (v12/v14).** The cover's primary colour flows through the pool in tongues at full depth: deep on light paper, bright on dark. A black-and-white cover gets black or white ink. It does not avoid the text. Instead, the part of a word that sits over deep ink turns paper-coloured (`adapt` 1).
- **满版 cover.** The cover starts at the screen's top edge. A scrim made from the cover's own colour keeps the status bar readable (72 dp, .55). Only the bottom edge runs into the pool. That edge has its own shape per track (`edgeVar` .8: undulation, tendrils, depth). It flows with the pool (`edgeFlow` .7) with tendrils (`edgeTen` .6) and a softer, wavier transition (`bleedSoft` 1.2). The cover's edge colours spill into the pool (`spill` 1), and the cover's own area stays nearly still.
- **The top exit.** In v4 a line sank into the cover over 7.5 s. In v15 it bleeds immediately, in place. It takes 2.2 s, drifts right with the current (88 dp), and stirs the pool as it dissolves (`stir` 2.75, size 1.9, pulling the cover's colours .55). It no longer climbs into the cover.
- **The bottom.** The default changed from a plain fade to 「从彩墨里汇聚」. A new line gathers out of loose ink behind the PAUSE row over 1.1 s, drifting in from the right (74 dp), and appears 9 dp below the PAUSE row's top.
- **The lyric window starts lower** (`winTop` 466 → 495 dp).
- **Track change (v7, v15).** It lasts 1.3 s, with both covers moving at once. The old cover shrinks, blurs through mip levels, wavers and takes the water's colour. The new one rises the same way, and a noise front decides which parts change first. The old words let go top-first, and the new ones gather. At 45 % the pool's inks change hands. They spread unevenly along the flow, and the old cover's own colours ride the current for up to 8 s (`trRaw` .6). The pool gets a damped spin (.35 rad) and a swell from the sinking cover (1.2).
- **Colour.** The dark pool is lighter (`darkL` .30 → .36). Ink chroma is 1.5. The calm band behind the current lines has organic edges. The v5 ink-collision options (acid companions, hard edges, fringes, tide-lines) exist but are off.
- **Tablet layouts (v8–v11)** (横/竖 A, B, C, D, with a fixed pixel budget for the field) were explored but are not part of this phone port.

## Ported parameters (all at the prototype's shipped defaults)

| Group | Values |
|---|---|
| Accent ink | acc .85, accArea .66, accEdge .14, accAvoid 0, adapt 1 |
| Natural flow | natRev 34 s, natDiff .6, natIrr .6, natMorph 1, pivot (290, 640) dp on 412 × 915, scaled to the screen |
| Paper | rough .5, gran .4 (× .24), grain .042 light / .055 dark |
| Pool | chroma 1.5 (+.1 dark), calm .45, bleedSoft 1.2, coverStill .9, stillLow 1, lmin .835, darkL .36, light mean .872 (+.06 mono), spill 1, the ink band edge .09, chroma caps .17 / .19, dark yellow→green and orange→red hue push |
| Cover edge | fB .30 × per-track depth, edgeFlow .7 (with flow 1.7 as its clock), edgeTen .6, edgeVar .8, edgeHard 0, pigment 0, scrim .55 over 72 dp (darken if the cover's top luminance < .42) |
| Lyrics | 27 / 22 dp (bold 700 / regular 480), line height 1.24, gap 13 dp, x 28 dp, glyph pad 30 dp, R3 tones (0 / .05 / .09 / .30 by distance), scroll 0.75 s cubic ease-out, leaving line 0.9 s quadratic glide |
| Top exit | exitDur 2.2 s, exitDrift 88 dp, stir 2.75, stirSize 1.9, stirCover .55, zone 110 dp, pale ink (`ink` 浅) |
| Bottom entry | enDur 1.1 s, enDrift 74 dp, emerge +9 dp |
| Track change | trDur 1.3 s (swap at .45, ×.35 if another skip arrives), trLinger 8 s, trRaw .6, trWave 1.2, trPal .5 s, trSpin .35 |
| Palette | k-means 7 on a 40 × 40 sample in OKLab, inks ≥ 22° apart, light slots .81–.93, dark .33–.50, chroma .04–.10 / .05–.13, area shares, text roles off the primary hue |
| Field res | 0.5 px per dp on the normal tier (the prototype's "¼" option; its default ½ = 1 px per dp), .75 high, .35 low |

## Pipeline and cost (perf pass, 2026-12-05)

First on-device run (Pixel Tablet, Tensor G2, overridden to 1080 × 2400 @ 420 dpi): it looked right, but frames ran at 43 fps with 43 % jank, a 53 ms p50 frame and a 23 ms p50 GPU time. Reading the code against that profile:

- **The GPU was the bottleneck.** On every frame of a glide (scroll, entry, exit) — every 120 Hz vsync — both passes redrew. The pool cost about 1.3 GFLOP per redraw (376 k px × ~19 3-D noises). The composite went through a RenderEffect, which means two full-screen offscreens plus the shader. The shader itself did grain and granulation as about 10 hashes on every pixel, ran the line loop on every pixel and computed noise across the whole cover.
- **Many "slow UI" frames were the UI thread waiting for a backed-up RenderThread.** On top of that the UI thread had real costs per frame: boxed HashMaps in line layout, about 80 uniform JNI calls, a new RenderEffect, and new software bitmaps (covers, atlases) uploaded on the RenderThread.

What changed:

| | Before | Now |
|---|---|---|
| Pool | 1 px per dp in an offscreen layer, redrawn with every composite frame | **0.5 px per dp** (normal tier; high .75, low .35), rendered **off the UI thread** into a small hardware texture (`Bitmap.createBitmap(Picture, …, HARDWARE)` on a "FocusInkPool" thread) at **≤ 30 Hz** (low tier 20), only when its inputs change; the composite **cross-fades the last two** so it reads as continuous motion (one period of latency, invisible at this speed) |
| Composite | RenderEffect: 2 full-screen offscreens + shader, every vsync | **one shader rect drawn straight into the frame**, **≤ 60 Hz**, and only when something changed (paused or still = no draws) |
| Paper grain + granulation | ~10 hashes per pixel | **two small pre-baked tiles** (128 px grain at 1:1, a 72 dp periodic granulation tile), 2 reads |
| Cover | noise over the whole cover | noise only near the dissolving edges; the rest is one texture read |
| Lyrics | 12-way line loop on every pixel | only inside the band of rows the lines touch |
| Wet blots | 2 blur reads | 2 reads (normal), 1 read (low tier) |
| Uniforms | new maps and arrays every frame, every uniform sent | reused buffers; **only changed uniforms** go over JNI |
| Line layout | boxed HashMaps per stack | float arrays, memoised |
| Textures | software bitmaps uploaded on the RenderThread at first draw | covers, tiles and glyph atlases copied to **hardware bitmaps off the main thread** (HWUI's uploader thread); the atlas is a once-per-line background job |

**Expected cost on the measured device (estimates, to be confirmed with the log below):**
- Pool: about 94 k px × the same shader ≈ 0.33 GFLOP, about 1 ms of GPU per render at ≤ 30 Hz. That averages to about 0.3–0.5 ms per displayed frame, on the RenderThread through HWUI and never on the UI thread.
- Composite: 2.6 M px. Most pixels cost a field read plus 2 tile reads. Only the dissolve band (about 0.3 M px), the lyric boxes and, during an exit or entry, the wet quads do more. Total about 1–2 ms of GPU per composite frame, at ≤ 60 Hz.
- UI thread: expected below 0.5 ms per frame for the step and draw recording, with no allocations of note per frame.

**Quality tiers.**
- Normal is the default.
- Low applies in power saver or on a low-RAM device: pool .35 px per dp at 20 Hz, no granulation, one blur level for the wet blots.
- High (pool .75 px per dp) is debug only.

**Measuring on a device** (all off by default):

```
adb shell setprop log.tag.FocusInkPerf DEBUG     # every 2 s: adb logcat -s FocusInkPerf
adb shell setprop log.tag.FocusInkLayer DEBUG    # A/B: the old layer route (pool layer + RenderEffect)
adb shell setprop log.tag.FocusInkHigh DEBUG     # tier high   (…FocusInkLow for low)
adb shell setprop log.tag.FocusInk120 DEBUG      # don't cap the composite at 60 Hz
```

Re-enter Focus after changing a flag. The FocusInkPerf line reports:
- the route, tier, pool size and screen size;
- vsyncs and composite draws per second;
- UI-thread CPU for the per-frame step and for recording the draw (average and maximum);
- uniform JNI calls per draw;
- pool renders per second and their wall time on the pool thread (this includes waiting for HWUI's GPU render);
- atlas builds.

Perfetto also shows the `FocusInk.step`, `FocusInk.pool` and `FocusInk.atlas` sections.

**Fallback.** If the pool texture can't be rendered, the stage logs it once and switches to the layer route by itself.

## Enter and exit

Focus's progress `e` drives everything. It is the app's own focus spring (`immersive × (1 − detail)`), so the choreography follows the spring, can be interrupted mid-way in either direction, and exiting is entering in reverse. It is built in `focusTransition` and `focusStageGeometry`.

| e | What happens |
|---|---|
| 0 | Exactly the app's resting cover, a 16 dp card. The stage owns the cover from the first frame, drawn on the same rect, so there is no cross-fade between two covers. |
| 0 → 1 | **The cover is the shared element.** It moves and grows from the app cover's rect to its focus rect (full-bleed on a phone). It stays a card while it grows; its corners square off between e .6 and .98, as it meets the screen edges. |
| .04 → .88 | **The pool bleeds out of the cover.** It is revealed by distance from the cover's rect, with an inky, wobbling front (54 dp wobble, 40 dp feather; both start from zero so nothing pokes out at rest) until it reaches the farthest corner. Outside the front, the app's resting room still shows. On exit the ink drains back into the cover the same way. |
| .2 → .85 | **The cover's edge melts** into the pool: the dissolve, the edge tendrils and flow, and the status-bar scrim all fade in by this amount. |
| .55 → 1 | **The lyrics hand off.** The app's list fades out while the ink lyrics fade in at the same top, which is the app list's own top, followed every frame. In the same left column, at the same text column width. The current line stays where it is. |
| along e | The controls and title keep the app's own focus motion on the same spring. |
| ≥ .995 | The pool covers the screen. The background stops drawing the room under it, and the edge dots move to an overlay above the pool. |

On a predictive-back preview, the stage (and the dots) shrink in place with the rest of the stage, the app's `backPreviewTransform`.

Frame strips: `focus-v15-android/side-by-side/transition-enter-strip.jpg` and `…-exit-strip.jpg` (e = 0, .15, .3, .45, .6, .75, .9, 1).

## The edge dots (波点)

The cue the owner meant is **EdgeDotBand**: Focus's ordered dot band around the screen edge (`EdgeDotBand.kt`, drawn by the Now Playing background). It bursts out from the cover's side when focus opens, a song change re-bursts it, and each new lyric line sends a soft swell from the lyrics. It is kept as a reminder and is now shorter: it recedes from 1.2 s and is gone at 3 s (was 2 s and 8 s), in every focus, not only v15. Over the v15 pool it is painted by `FocusBandOverlayLayer`, above the pool and under the content.

## Layouts

- **Phone (column, window at least 2× as tall as it is wide):** the prototype's phone. The cover is full-bleed on top.
- **Enlarged column, tablet portrait and near-square windows** (an unfolded Fold): the cover is capped at half the window's height and centred. Its left, right and bottom edges run into the pool, after the prototype's 竖 layout, which caps the cover at half the height so its sides dissolve too. The lyrics keep their room between the cover and the transport. The pattern grows with the screen (scale = short side / 470, from 1 to 1.9).
- **Two columns** (landscape, tablets; not the hinge posture): the cover sits top-left, sized to the app cover's extent but never under the lyric column, with its right and bottom edges running into the pool. The ink lyrics run in the app's right column and leave toward the cover. The pool turns the other way, after the prototype's 横 layouts. The app's controls and title keep their places.

Renders: `focus-v15-android/side-by-side/layout-dusk-dark-wide-1280x800-t11.2.jpg` and `layout-lime-light-square-690x840-t11.2.jpg`.

## Deviations from the HTML, and why

- **Where it shows:** the phone column, the enlarged column and the two-column layout (see Layouts). The short window's compact focus and the hinge posture keep the earlier focus.
- **Transport and title stay the app's own.** That means M3 Expressive components, the theme's colours and focus-at-ease idling. The prototype recoloured its pills from its own palette; that is not ported.
- **Geometry is derived, not fixed.** The lyric window top is clamp(PAUSE row − 199 dp, cover bottom + 40, cover bottom + 83). On the 412 × 915 reference phone that gives exactly 495, and shorter phones keep about three lines. The text width is the screen width minus 56 dp. Text sizes follow the font scale (up to 1.3×).
- **Real timestamps.** Lines change on the song's own timestamps instead of the prototype's fixed 4.6 s. A leaving line's clock starts when the line two after it starts. Unsynced lyrics or no lyrics: the pool and cover still draw, with the app's lyric list over them. Translations are not drawn; the current focus doesn't show them either.
- **No mipmaps in AGSL.** The cover's sink blur mixes the full image with copies pre-shrunk to 128 and 32 px. The wet lines' blur levels mix the atlas's three masks (σ 0, 1.6 and 5 dp ≈ mip levels 0, 2.7 and 4.3).
- **Cover sample.** The cover is sampled bilinearly at each cell's centre, which is what the prototype's `drawImage` does. That gives palette parity: on identical pixels the palette matches the prototype exactly (`FocusInkPaletteTest`).
- **The pool flows only while music plays.** The prototype always runs. Pausing freezes the pool, as the earlier notes proposed, to save battery.
- **Entering and leaving focus.** See "Enter and exit". The app's own cover and list stay in place for gestures and TalkBack, but are not drawn while the stage owns them. Tapping still works on the app cover's rect, which is smaller than the full-bleed cover.
- **Pool resolution.** The pool renders at 0.5 px per dp, the prototype's own "¼" field option, instead of its default ½. Renders at both resolutions differ only at grain level.
- **Lyric position.** The ink lyrics start at the app list's top in focus (14 dp below its slot top) rather than the prototype's fixed 495 dp, so the hand-off has no jump. On a 412 × 915 phone that is a few dp higher.
- **Status-bar icons** follow the cover's top luminance (light icons if < .42). The prototype recoloured its fake status bar.
- **A new track's cover must load first.** The track change starts once the new cover has loaded and been read. Until then the old cover and words stay, and the old song's clock holds. The prototype's slower 「自然播完」 change for a song that ends by itself is not ported: the app can't yet tell an auto-advance from a skip here.
- **`pow(x, 2.)` on possibly negative x** became `x * x`. Chrome squares it; Android GPUs don't have to.
- **Reduced motion.** With 'Remove animations' on, Focus shows one still frame (pool clock 14, lines settled, no exit or entry) and track changes are plain cuts.
- **API < 33, or a device whose AGSL rejects the shaders.** Focus falls back to a still gradient in the pool's colours behind the app's own cover and lyric list.

## How it was checked (and what wasn't)

- **JVM tests:** palette parity with the prototype on the same pixels, line timing, exit and entry, track change, wrap, and the uniform contract. The contract test checks that every key is declared in the AGSL with the right size; on device, `setFloatUniform` throws otherwise.
- **SkSL compile:** both shaders compile as Skia runtime effects (CanvasKit's SkSL compiler, the language AGSL is).
- **Reference renders:** `FocusInkRenderDumpTest` (opt-in: `FOCUS_INK_DUMP`, `FOCUS_INK_COVERS`) dumps one frame's real uniforms and an AWT glyph atlas. A small shim turns the AGSL in `FocusInkShaders.kt` into GLSL and runs it in headless WebGL next to the prototype at the same time and cover. Covered: still frames, top exit and track change, light and dark. The pool matches the prototype's own framebuffer almost pixel for pixel; the remaining differences are grain phase and font rasteriser.
- **Not verified:** the on-device look (real AGSL, RenderEffect and offscreen-layer behaviour, colour management), performance and battery, the enter and exit transition, track changes on real playback, TalkBack, and the API < 33 fallback. These need a phone.
