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
| Lyrics | type = the original Focus list's (round 4): 25.6 sp GSF Rounded SemiBold / 22.4 sp GSF Normal, line height 1.5 (the prototype's 27 / 22 dp at 700 / 480, 1.24 is replaced); gap 13 dp, glyph pad 30 dp, R3 tones (0 / .05 / .09 / .30 by distance, joined linearly), scroll 0.75 s cubic ease-out, leaving line 0.9 s quadratic glide |
| Top exit | exitDur 2.2 s, exitDrift 88 dp, stir 2.75, stirSize 1.9, stirCover .55, zone 110 dp, pale ink (`ink` 浅) |
| Bottom entry | enDur 1.1 s, enDrift 74 dp, emerge +9 dp |
| Track change | trDur 1.3 s (swap at .45, ×.35 if another skip arrives), trLinger 8 s, trRaw .6, trWave 1.2, trPal .5 s, trSpin .35 |
| Palette | k-means 7 on a 40 × 40 sample in OKLab, inks ≥ 22° apart, light slots .81–.93, dark .33–.50, chroma .04–.10 / .05–.13, area shares, text roles off the primary hue |
| Field res | 0.35 px per dp at ≤ 20 Hz on the normal tier, stepping down to 0.25 / 10 Hz if frames miss vsync (the prototype's default ½ = 1 px per dp; its "¼" option = 0.5) |

## Pipeline and cost (perf pass, 2026-12-05)

First on-device run (Pixel Tablet, Tensor G2, overridden to 1080 × 2400 @ 420 dpi): it looked right, but frames ran at 43 fps with 43 % jank, a 53 ms p50 frame and a 23 ms p50 GPU time. Reading the code against that profile:

- **The GPU was the bottleneck.** On every frame of a glide (scroll, entry, exit) — every 120 Hz vsync — both passes redrew. The pool cost about 1.3 GFLOP per redraw (376 k px × ~19 3-D noises). The composite went through a RenderEffect, which means two full-screen offscreens plus the shader. The shader itself did grain and granulation as about 10 hashes on every pixel, ran the line loop on every pixel and computed noise across the whole cover.
- **Many "slow UI" frames were the UI thread waiting for a backed-up RenderThread.** On top of that the UI thread had real costs per frame: boxed HashMaps in line layout, about 80 uniform JNI calls, a new RenderEffect, and new software bitmaps (covers, atlases) uploaded on the RenderThread.

What changed (two rounds; the second after the device run on 58bda80a3: 59 fps, 2 % jank, but GPU p50 22 ms and pool renders of 29–47 ms wall):

| | Before | Now |
|---|---|---|
| Pool | 1 px per dp in an offscreen layer, redrawn with every composite frame | **0.35 px per dp, ≤ 20 Hz** on the normal tier, only when its inputs change. It is rendered **off the UI thread** by its own `HardwareRenderer` into an `ImageReader`. Its buffers are reused, nothing is allocated per frame and nobody waits for the GPU. Round 1 used `createBitmap(Picture, HARDWARE)`, which allocated a buffer and waited on the GPU queue every time, so the wall time was mostly waiting. The composite **cross-fades the last two textures**. |
| Composite | RenderEffect (2 full-screen offscreens + shader), every vsync | **one shader rect drawn straight into the frame**: **≤ 60 Hz while something glides** (scroll, entry and exit, a track change, the focus transition), **≤ 30 Hz while only the pool moves**, and never while nothing changes |
| Quality | fixed | **a ladder with a governor.** Rungs: pool .5 / .35 / .3 / .25 / .25 px per dp at 30 / 20 / 15 / 12 / 10 Hz; the last two drop granulation and the second blur level, and the last drops the quiet rate to 20 Hz. A session starts on its tier's rung: normal on the 2nd, low (power saver, low RAM) on the 4th, high (debug) on the 1st. It steps down if more than 8 % of frames miss their vsync over a 2 s window. |
| Paper grain + granulation | ~10 hashes per pixel | **two pre-baked tiles**, 2 reads |
| Cover | noise over the whole cover | noise only near the dissolving edges |
| Lyrics | 12-way line loop on every pixel | only inside the lines' band of rows |
| Uniforms | new maps and arrays every frame, every uniform sent | reused buffers; only changed uniforms go over JNI (3–6 per draw on device) |
| Textures | software bitmaps uploaded on the RenderThread | hardware bitmaps uploaded off the main thread; the atlas is a once-per-line background job (47–60 ms on device, off-thread) |

**Round 3** (device run on bb502f955):
- Results: 0.66 % jank, but GPU p50 22 ms with the pool at 144 × 288 at 20 Hz. So the composite pass was the heavy part, not the pool.
- Cause: the composite was one big shader — cover, the 12-way line loop and the wet blots, all inlined — run on every pixel.
- Fix: it is now three small passes, which is also how the prototype draws:
  - **base**, full screen: the pool's two textures, the two paper tiles and the reveal. About 4 texture reads per pixel.
  - **cover**, over the cover's rect only. Noise runs only near its dissolving edges.
  - **one draw per lyric line**, over its own quad only. A still line's quad is just its text, not its 30 dp padded box. A wet line keeps the padded quad, since its ink spreads. The field and grain are read only where a glyph or ink is.
- Each pass gets only the uniforms and children it declares. The WebGL renders of the split passes match the single-pass renders (mean difference ≤ 0.03 / 255).
- Expected: the full-screen work drops to the base pass's few reads. The heavy line work moves from about 2.3 M px (every pixel × 12 loop tests) to the pixels of the lines' text plus the one or two wet quads.

**Expected effect on the measured device (to be confirmed with the log):**
- The pool's per-render work drops to about half (0.35 vs 0.5 px per dp) at two-thirds the rate. It no longer stalls the RenderThread with a synchronous allocate-and-wait, which is what inflated both its wall time and the frames around it.
- The composite runs at half the rate between line changes.
- Target: GPU p90 ≤ 12 ms. If this device still misses vsyncs, the governor steps down within a couple of seconds and logs it (`FocusInk` tag, "quality level → n").

**Quality.** The tiers and the governor are described in the table above.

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

Device check on 58bda80a3 found three problems:
- Entering showed the app's old focus pose (a bigger rounded cover, enlarged lyrics), held it for about 0.6 s, then cut to the stage.
- Exiting was a near-cut.
- The cause: the stage only started when focus did, then had to load the cover, read the palette and render the first pool texture. Meanwhile the app's own focus spring, which settles in about ¼ s, ran the app's focus pose underneath.

The fix:

- **Ready at rest.** The stage is composed whenever the layout can show it, and its single frame loop never restarts. At rest it prepares the song (the cover and its palette, the lyric layout, the glyph atlas, one pool texture), then sleeps until focus moves or the song changes. Once prepared it sets `armed`, and the layout hands its own lyric list over on the very first frame of focus, before the app's focus pose can show. Round 3: in the previous build the loop was relaunched when focus started, which let about 100 ms of the app's own pose through.
- **The chrome follows the stage.** The top bar, the rating column and the Queue / Write pills step away on whichever is further in, the app's focus or the stage's, so on exit they don't pop back while the stage is still full-bleed. With the stage armed, the pills simply fade instead of dissolving into dots over the pool.
- **Its own progress.** The stage runs on its own progress `e` (`FocusInkHandoff`). It follows the *direction* of the app's focus spring on a slower, critically damped spring (ω = 6.5 rad/s since round 5b, settling in about 0.75 s; it was 8 rad/s / 0.6 s). It is velocity-continuous, so a reversal mid-way turns round from where it is, and exiting is entering in reverse.
- **Latched endpoints.** The stage takes the app cover's rect while the app is at rest, and the app list's top while it is in focus. The app's in-between poses never drive what is drawn.
- **Hand-over** (`focusHandover`):
  - From the first frame of entering, the stage draws and owns the cover, so the app's cover is hidden.
  - Round 5 (Rebecca's review): the app's list fades out over the stage's e 0 → .35 while the ink lyrics fade in over .20 → .65, so the two overlap and the lyric area is never empty. Until round 5 the list left by app focus .1 and the ink only arrived at .35, which left a frame or two with no lyrics. The trade-off: for the first ~.35 of e the fading list is on its way to its enlarged focus pose.
  - On exit both stay with the stage until `e` is back at 0.
  - If the first pool texture isn't there yet (for example, focus tapped right after a song change), the stage still draws the cover from frame 1. The pool and the ink lyrics bleed in over 0.3 s once the texture lands; nothing waits.
- **Tests.** `FocusInkHandoffTest` runs the app's spring against the hand-off frame by frame. It checks that the stage draws from the first frame on exactly the app cover's resting rect and is fully opaque there. It checks that the app's focus cover never shows, that the list and the ink lyrics overlap (never both near zero), that exit holds the stage until the cover has shrunk back onto that rect, and that mid-way reversals and reduced motion behave. It is a JVM test: Robolectric runs no AGSL, so the pixels themselves are checked by the WebGL renders.

| e (stage progress) | What happens |
|---|---|
| 0 | The app's resting player. |
| first frame > 0 | The stage draws the cover exactly on the app cover's resting rect (a 16 dp card). The app's cover and list step aside. |
| 0 → 1 | **The cover is the shared element.** It grows from that rect to its focus rect (full-bleed on a phone). It stays a card until it meets the screen edges (corners square off between e .6 and .98). |
| .04 → .88 | **The pool bleeds out of the cover**, revealed by distance from the cover's rect with an inky, wobbling front. The wobble and feather grow from zero. Outside the front the app's resting room still shows. On exit the ink drains back into the cover. |
| .2 → .85 | **The cover's edge melts** into the pool: dissolve, tendrils and flow, and the status-bar scrim. |
| 0 → .35 | **The app's lyric list fades out** (overlapping the ink, below). |
| .20 → .65 | **The ink lyrics come in** at the focus list's top, in the focus column. |
| ≥ .995 | The pool covers the screen. The background stops drawing the room under it, and the edge dots move to an overlay above it. |

The app's controls and title keep their own focus motion. On a predictive-back preview the stage and the dots shrink in place with the rest of the stage (`backPreviewTransform`).

Frame strips (stage progress e = 0, .15, .3, .45, .6, .75, .9, 1): `focus-v15-android/side-by-side/transition-enter-strip.jpg` and `…-exit-strip.jpg`.

## Lyric type and line motion (round 4)

**Type.** The owner asked to switch to 「我们原本那个 focus 里面的那个字体」. The ink lyrics now use exactly the app's original Focus lyric list type, instead of the prototype's GSF 700 / 480 at 27 / 22 dp with line height 1.24, which read heavy:
- **Current line:** `bodyLarge` × `FocusLyricScale` (25.6 sp) in `GoogleSansFlexRounded` SemiBold (`wght` 600, `ROND` 100).
- **Other lines:** `bodyMedium` × 1.6 (22.4 sp) in `GoogleSansFlex` Normal.
- **Rows:** the current line's line height (24 / 16 = 1.5); tracking 0.

The faces are resolved through Compose's font resolver from the app's own font families. CJK therefore comes from the same system-CJK fallback, at the same weight, as the old list. The sizes are sp, so they follow the font scale. `FocusInkLineContinuityTest` pins the sizes to the app's `Typography`. One difference from the old list: a line keeps one wrap (laid out at the current line's size) in both roles.

**Line motion** (「位移的时候，起点和终点中间的动画老是对不上」). The positions and the scale were already continuous: one 0.75 s ease for both, with the old pose at the change and the new pose when settled. What didn't match was what each line was drawn from:
1. **Two renders that disagreed.** A line is cross-faded between two renders — the current style at the current size and the rest style at the rest size. In Latin the two weights have different advances, so glyphs sat at different x in the two renders and the hand-over read as a slide or double image. Now both renders place every grapheme on the same origins, the mean of the two styles' advances. Each is within about 1.5 % of its own spacing; CJK is exact. They also share baselines, taken from the current style's metrics. Joined scripts (Arabic, Indic, Thai) are drawn whole.
2. **Stretched slots.** Each slot's texture rect included rounding slack (`ceil` + 2 px), which stretched the two renders differently, a 1–2 px vertical mismatch. Rects are now exactly the content box.
3. **Tone steps.** R3's tone jumped (.05 → .09 → .30) as a line crossed a distance step mid-move. It now runs linearly between the same settled values.
4. **Pixel snapping.** Lines snapped to whole device pixels every frame, so moving lines stepped by a pixel. Only lines at rest snap now.

`FocusInkLineContinuityTest` checks all of this:
- It steps a real-timestamp song (uneven lines, two-row wraps) at 120 Hz through several changes.
- Every line's box stays within its ease's own velocity bound in every frame, scale and tone never step, and the frames either side of a change are identical.
- Settled lines sit on whole pixels, two-row lines keep their rows, and both renders map every point of a line to the same place.

Before/after stills: `focus-v15-android/type-before-after/`.

## Round 5 (device check of 554548bdc, Rebecca's review)

**Glyph overlap ("Letters" → "Let ẗers").** Cause: GoogleSansFlex has ligatures in `liga` (t_t, f_i, f_l, f_f, f_f_i, f_t, t_f …, more in `dlig`). The atlas draws the current line's sharp mask one grapheme at a time, at origins from `Paint.getTextWidths`; for a ligature that puts the whole advance on the first char and 0 on the rest. So the first `t` was drawn alone, then the second `t` landed where the `e` starts. Fix: the atlas shapes and measures with `'liga' 0, 'clig' 0, 'dlig' 0, 'calt' 0` (`FocusAtlasFeatures`), both weights, so per-grapheme drawing matches the shaped row. A guard (`focusSharpOrigins`) falls back to drawing the row whole if any inked grapheme still gets no advance. Joined scripts keep their shaping and are drawn whole. `FocusInkGlyphTest` (Robolectric, native graphics, the app's own font files) covers "Letters", "office", "affluent", fi / fl / ffi / ffl / ft / tt, and Hangul / Japanese mixed with Latin: every inked grapheme has its own advance, origins match the shaped row within 0.75 px, and per-grapheme drawing matches the whole row in pixels. As a negative control it shows that with default features the second `t` gets 0 and the guard falls back.

**Lyrics over the transport (square 673 × 800, and the phone).** The geometry was right: in a Robolectric probe the reported transport top equalled the PAUSE row's top exactly. The cause is the prototype's admission rule: a line shows once its top rises above the PAUSE row + 9 dp, and nothing bounds its bottom. On the prototype's phone that is fine, because its transport isn't drawn over the lyrics, but the app's transport is opaque. Fix: one mechanism for phone and square: the ink lyrics fade out above the transport while it shows. They are gone 16 dp above the PAUSE row's top and fade over the 40 dp above that (`uLyrCut`, scaled by `controlsShown`). When the controls hide at ease, the cut releases and the lyrics run on as before. `FocusInkTransportClearanceTest` composes the real screen at 673 × 800 and 411 × 914 with a stage host. It takes the reported positions and runs the stage's own line layout over a song with wrapping lines. No ink may show within 16 dp of the PAUSE row, and two lines must stay shown when settled. Without the cut it fails. On the square window this leaves about 116 dp of clear window (the phone has 157 dp), so the current line plus the one just sung; a 3-row current line's last row reaches into the fade.

**Controls auto-hide, split.** Entering Focus hides the controls after 0.9 s (with the entry), instead of 4 s. A tap inside Focus that brings them back keeps the full 4 s, reset by every touch or scrub (`rememberFocusEntryIdle`; both scaled by the accessibility timeout).

**Dark covers.** The exit soak's pale pigment was lu + .3 (grey smoke over a black cover). Over near-black (`dimU`, lu < .06 → .32), the lift goes to .05 (dark theme) or lu + .1 (light theme), and the tide-line rim dries sooner (from ex .30 instead of .54). Over a mid-grey pool the soak is unchanged; it is the prototype's look.

**The app's texts over bright ink.** Round 5 darkened the pool under the title block and the transport. On a device it showed as a visible rectangle, which the owner read as a UI panel, so it is gone (round 5b, below).

**Square cover sides.** Superseded by round 5b: the near-square window now puts the cover top-left, and every dissolving edge is reworked.

**Landscape.** The multi-line list stays. Beyond the third line, lines keep fading into the pool by distance (tone .30 → .78 over four more lines). The window's top edge fades (gone 64 dp above its top, over 56 dp), and its bottom edge uses the same cut. In Focus at ease the status bar hides with the controls, taking the tablet's app handle (the white bar at the top centre) with it. The frame pads by the bars' stable insets (`systemBarsIgnoringVisibility`), so nothing moves.

Before/after renders (old shaders vs new, same uniforms): `focus-v15-android/round5/`.

## Round 5b (owner feedback on da3b70baf, and the Focus aesthetic)

**The aesthetic (owner, 51).** Focus is ink dyed into tracing paper (硫酸纸), and non-waterproof ink that has got wet. The cover is soaked; the whole UI is viscous, sticky and damp (the lyric scroll is slower); you are so focused you can hear small water sounds. It is a feeling to convey, not a set of rules. Art and beauty come first, and readability is secondary. Choices that follow from it:
- no scrims or boxes behind text — at most a faint, wet halo;
- edges bleed like wet ink, never a straight gradient or a line;
- heavier damping and slower easing.

**Title and time stamps.** (Round 6 replaced the halo described here; see below.) There is no shape behind them any more. The pool-side guard is removed (shader, uniforms, reported rects). Instead, the app's title, artist and time stamps carry a faint halo hugging the glyphs, in the pool's paper tone: deep in the dark theme, near-white in the light one. It is a Compose `Shadow` (blur 8 dp on the title, 5 dp on the small lines, 55 % alpha) and fades in with the stage (`rememberFocusTextHalo`). Over a pool that already contrasts it is invisible. No WCAG target is enforced; the owner put art first.

**The cover's edges: ink in water.** The dissolving edges (bottom on the phone; right and bottom on the near-square and two-column layouts) were rebuilt:
- **A moving edge.** The boundary is domain-warped by three octaves of noise, each riding the last (≈150 / 58 / 21 dp, up to ±60 dp). It drifts on the pool's clock, so the edge moves slowly.
- **No end to the cover.** The fade runs from one dissolve-depth inside the cover to half a depth past its rect. Past the rect the cover's blurred edge colours carry on as dye (the cover pass now covers `uCovX`, the rect grown past those edges). The cover blurs toward its edge, so the pool reads as the cover continuing rather than a mask over it.
- **Wet paper.** Fine tendrils ride the warp, and a faint, broken tide mark sits where the front dried. The margin stays slightly translucent to the pool.
- **No lines.** The pass fades out 40 dp before its reach whatever the noise did, and alpha is continuous across the rect's edge. A hairline seam there read as a drawn line in the first render.

At rest the cover is still exactly the app's rounded card. During the transition the profile takes over with the melt. The previous straight "slab" sides and the bottom line came from a linear gradient across a fixed-width band, clamped hard at the rect.

**Layouts (owner).**
- **Near-square and portrait-tablet windows:** the cover sits top-left, with the album's spine (书脊, the app's `NowPlayingSpine`: one fact at a time, two lines if they fit) on the pool to its right. The ink lyrics run below, so a few fewer lines show. This applies wherever the window is wider than the capped cover by at least the spine's room (48 + 2 × 20 dp); otherwise the cover stays centred.
- **Two columns:** cover | spine | lyrics. The cover gives the spine its room (side ≤ lyric column − 24 − 88 dp). The title stays bottom-left.
- The spine is the app's own composable, placed where the stage puts it (`FocusInkHost.spine`). It fades in over the stage's last 40 %.

**Readability holds off the phone.** The pool's lightness zone and its calm band behind the lines are measured from the cover's rect. In two columns that read as a straight dark band down the cover's right edge, which is what the owner saw. Off the phone they now apply at 20 % (`uReadK`); the phone keeps the prototype's.

**Viscous motion.** The lyric scroll eases over 1.1 s (prototype 0.75), the leaving line glides over 1.3 s (0.9), and the stage's hand-off spring is ω 6.5 (8). Everything still runs at the display's rate.

**Not verified on a device:** the look of the new edges, the spine in focus, the halo, and the cost of the cover pass. The cover pass now covers a larger area and reads about six more noise samples near the edges.

Renders (round 5 vs round 5b; same frames; St. Vincent cover cropped from the device screenshot, and the lime cover; phone, 673 × 800 and 1280 × 800; t 1 s and 10 s; light and dark): `focus-v15-android/round5b/*-pair.jpg`. The spine is drawn into the renders as an approximation, because the harness runs only the shaders. The title halo comparison (PIL emulation of the Compose shadow) is `title-halo-stvincent-phone.jpg`.

## Round 6 (device check of 51ca9ea6f on the Pixel Tablet)

- **Landscape: a dark column right of the picture.** Two things kept the black cover's ground as a column:
  - The cover's right edge dissolved over too narrow a margin for a 600 dp cover.
  - The pool's own spill of the cover's edge colours ran parallel to that edge at a fixed distance.

  In two columns the dissolve is now deeper: sides 1.8× and bottom 1.35× the edge shape's depth. The edge warp grows with the cover (×1–1.5 from 420 dp). The pool's spill front wobbles 2.4× as far and reaches 0.7× as far (`uBleedK`). The square's look is unchanged.
- **Lyrics missing below the current line (portrait tablet).** The ink lyrics' geometry was right: a Robolectric run at 800 × 1280 lays out the next lines inside the window. What went missing was their glyphs:
  - The atlas was rebuilt for every line change, only one line ahead of the frame.
  - A tablet's atlas takes a while to draw, so each rebuild landed after the lines it was for had started. Upcoming lines, which have no slot until then, weren't drawn.

  The atlas is now built 8 lines ahead and 2 behind (the bold one 3 ahead), so a rebuild is rare and lands early. It also records the range it really holds (a column taller than one texture stops early), and the same window is never asked for twice. Likely cause: on the device this has to be confirmed by `FocusInkPerf`'s atlas times. The transport cut was checked too: it follows `controlsShown` every frame and releases as soon as the controls start to hide (`FocusInkTransportClearanceTest` now also covers 800 × 1280).
- **Grainy text.**
  - The stippled lyric glyphs were the ink-adaptation switch: it read the field *with* the paper's grain, so near the switch single pixels flipped between the two inks. It now reads the grain-free field.
  - The halo was cut straight at the hero's bounds and sat over the grain, which read as a stippled, dirty outline.
  - So there is no halo: the title, artist and time stamps take the pool's own text tones (the palette's title / dim, made for this pool) as the stage comes in, and give them back as it leaves (`rememberFocusTextColor`).

Renders (round 5b vs round 6, the same frames): `focus-v15-android/round6/*-pair.jpg`.

## Round 6b: the big square cover (51's sketch)

51 boxed the cover they want on the 673 × 800 tablet window: from the top-left corner, about 82 % of the width. They said the lyrics can be cut to two lines. On windows at least 600 dp wide whose column is capped (near-square, portrait tablets):
- **The cover** is top-left at 86 % of the width, short of the spine's strip (48 + 2 × 20 dp): 579 dp on 673 × 800, 688 dp on 800 × 1280. Its right and bottom edges keep the wet-ink dissolve.
- **The spine** stands in the strip on the cover's right.
- **The lyrics are two lines:** the one just sung and the current one. With nothing waiting below, the next line gathers out of the pool as it becomes current, so the last-sung line soaks up into the cover's foot while the new one gathers under it. I chose these two over current + next because the current line then sits where the eye was, and both the bleed and the gather stay visible.
- **Where they sit:** just under the cover, or, where the title needs the room, on the cover's dissolving foot, as in 51's sketch (window top = min(cover + 8, title − 150 dp)). The title row follows.
- **While the controls show,** the two lines give way to them: they fade out above the PAUSE row, as on every layout. They come back as the controls hide.

Phones under 600 dp keep the centred half-height cover and all upcoming lines; landscape is unchanged.

Renders: `focus-v15-android/round6-square/square-controls-hidden.jpg` and `square-controls-shown.jpg`. The spine and the title are drawn in for the sketch.

## Round 6c: landscape — the title under the cover, ink that leaves the cover (51)

51: on the tablet, it should show under the cover and show more, with a touch of the water-soaked look; the smoke is nice, but its interaction with the background ink is weak, and you can still see a "region".

**The title (my reading of "it" — wrong, corrected in round 6e below).**
- In two columns, Focus draws its own title block (`FocusInkTitle`). It shows the song title larger (`displaySmall`), then artist · album · year.
- At ease it sits just under the cover. While the controls show, it sits in the app title's own place under them. It moves between the two in one viscous move that follows the controls (`FocusInkHost.titleLift`).
- The app's own title block fades out as the stage comes in.
- The type is "a touch wet": a faint, smooth bleed of the same ink behind each line — a blurred copy at 45 %, blur 1.6 dp, with room around it so nothing cuts it. There is no grain, no halo shape and no box.

**The region.** In two columns, the ink now leaves the cover, carried by the pool:
- **The pool's spill of the cover's colours** is broken into the flow's own streaks (the same fbm the pool moves with). Its front wobbles 3× as far, it reaches 1.4× as far, and the flow swirls its colours 2.4× as far (`uBleedK`). So the pool near the cover is made of the cover's ink, and it moves.
- **The cover's dissolving edge is torn by the pool.** It is pushed along the pool's lightness slopes, read from the pool texture at three points (`uFlowK`), up to 60 dp × the cover's scale. The front follows the pool's structures and moves with them, not only with the edge's own noise.
- **Cost:** the cover pass reads the pool texture three more times (×2 textures for the cross-fade) where the edge dissolves, and the cover pass covers a larger area. I couldn't measure this off a device; `FocusInkPerf` reports the composite's cost there. The pool shader gains one fbm2 term per pixel.

The square, phone and portrait layouts keep their round 6b look (wobble, reach and swirl 1×, no tear).

Renders: `focus-v15-android/round6c/landscape-flow.jpg` (St. Vincent, dark and light, t 1 / 10 / 20 s). The title block and the spine are drawn in for the sketch, emulating the wet bleed.

## Round 6d: a line giving way stays clean

On the square with the controls shown, the line clearing for them had a stippled, grainy edge. Its fade made the glyph translucent, and the paper's grain showed through its body. A line giving way, to the transport cut or to the two-column window's top edge, now dries instead (`giveWay`): its coverage thins from the edges in, the body stays opaque, and only the last stretch fades. The clearance is unchanged — nothing within 16 dp of the PAUSE row. Render: `focus-v15-android/round6d/cut-giveway.jpg`.

## Round 6e: About under the cover (51's correction)

51 meant the About content, not the title: "Don't put the album name there. On the tablet, About goes under the cover. The title and the artist stay where they were." Two columns now read, top to bottom down the left column: cover, About, title.
- **The title** is the app's own again, in its place at the bottom-left with the song title and artist only. Round 6c's Focus-drawn title block (title · artist · album · year) is gone.
- **About** (`FocusInkAbout`) shows the facts the spine reads (lyricist, composer, producer …, `rememberNowPlayingSpineItems`), set horizontally under the cover:
  - **Several at once,** as many lines as fit between the cover and the title, in the spine's label · value style (the label at 60 %).
  - **More than fit:** it turns a page every 9 s, the spine's pace, with a 0.9 s crossfade.
  - **Wet type:** a faint, smooth bleed of itself behind the letters (blurred copy at 45 %, 1.6 dp). No grain, no box.
  - **Controls:** it sits where the controls sit, so it shows as they step away at ease.
- **No spine strip** in two columns. The cover is back to the app cover's own size (no room kept for a strip).
- **Unchanged:** the cover-ink flow (round 6c), the lyric column, the square and phone layouts, and round 6d's give-way.

Render: `focus-v15-android/round6e/landscape-about.jpg` (St. Vincent, dark and light, t 1 / 10 / 20 s). The About lines and the title are drawn in for the sketch, with sample credits.

## Round 7: entering Focus — script A (压水 → 浸边 → 沉底 → 字聚)

The focus-entry prototype's script A is the reference (`artifacts/focus-entry/index.html`, `entPhases` / `entRect` / `entFronts`, the blit and cover shaders). 51: entering should feel like "the paper starting to sink to the bottom, starting to melt in".

**What it replaced** (Rebecca's diagnosis):
- the hard rounded card scaled up and only melted late;
- a bright rectangular rim flashed in the first 0.2 s, then the screen burst bright (the old reach × 3 reveal);
- everything rode a critically damped spring (ω 6.5) that did 70 % of the change in the first 0.3 s;
- the lyrics cross-faded two dry layers.

**One reversible progress e.** It runs at the script's own pace: 1.65 s in, 0.8 s out (lighter, back to dry air, the same script backward), and a plain 0.35 s cross-fade with reduced motion. The progress itself eases in over 0.06 s and turns round smoothly (`FocusInkHandoff`). Every phase is a function of e (`focusEntry`), so a reversal mid-way has no seam. Times are the script's seconds (tau = e × 1.65):

| Phase | tau (s) | What happens |
|---|---|---|
| 0 | 0–.16 | Touching the water: the card yields 1.8 % inward and 3.5 dp down; it never scales up first. The app's chrome is gone by .30, its lyric list by .28. |
| 1 | .08–.45 | No bright rim. A darker translucent damp front spreads from the cover's edges, with a faint tide-line where the water stops; the room dampens first. The melt runs over e .05–.65, ahead of the geometry. The card's corners fray like wet paper: a soft feathered edge with a little fibre, not torn. |
| 2 | .18–1.05 | The cover sinks to its Focus place on a heavy S (quintic smootherstep, no fast start). A soak wave passes through the sheet (.20–.72): it blurs up to 2.5 levels at its edges, wavers about 0.01 of its size, and goes 14 % translucent. The colour ink comes up about .2 s behind the damp front. The part of the pool under Focus's cover surfaces only as the sheet sinks over it, so there is no rim around the smaller card. A slow vortex pulse (.22 rad) and one stir at the cover's dissolving edge (the idle third stir slot). |
| 3 | .30–1.65 | The lines condense out of the ink with the gather (entry 1 → 0, drifting), the current line first and the neighbours .105 s apart. A line surfaces only once the colour ink has reached it, so there are no smudges on the dry room. Lines already leaving come in late (.85–1.45). |
| — | .23–.65 | The edge dots rise about .15 s after the water line. |

**Rebecca's refinements** (on by default in the prototype):
1. **Adaptation band:** the lyric ink's switch is narrowed — light .42–.50, dark .49–.57 — so the text never sits at a muddy half-way grey.
2. **Leaving lines:** the crisp core goes a little sooner and the ink cloud later and more softly. In two columns the window's top edge gives way on the core only, while the cloud lets go softly.
3. **Tracing paper:** the fine grain is 13 % lighter, plus a ±2.3 % large, soft pulp mottling.
4. **Cover breathing:** a barely visible damp tide-line on the inner third of the dissolving edge, drifting about 1.5 dp and following the pool's lightness.

**Kept:** the layouts, About under the cover, the cover-ink flow, and the give-way under the transport (round 6d).

**Cost** (not measured; no device):
- **During the entry only:**
  - the damp and ink fronts are about nine value-noise lookups per pixel in the base pass, and again in each line's quad;
  - the card's fray is three per pixel of the cover pass;
  - the soak wave is four, plus the cover's blur copies.
- **Settled:** the pulp mottling is three noise lookups per pixel of the base pass. The breathing tide-line is one pool read, only where the line is, on the cover's dissolve ring.
- The pacing still caps the composite at 60 Hz while anything moves.

Renders (the shaders through the WebGL harness; the room under the stage is the palette's base, and the app's own chrome isn't drawn): `focus-v15-android/entry/strip-{phone,square}-{dark,light}.jpg`, St. Vincent at 0.1 s steps.

## Round 7b: the entry on the portrait tablet (device check of 38c59679b)

- **A horizon rising from the bottom.** The fronts were measured from the cover's rect alone. Far from it, the colour ink ran straight across the screen with a serrated, grass-like dark top (the fine 7–9 dp noise), and its far side read as a rounded panel inset from the screen. The fronts are now:
  - rounded toward a bloom from the cover (65 % distance from its centre);
  - wandering in broad lobes (≈150–170 dp, then 60 dp, a little 20 dp) that grow as they travel;
  - softly feathered (damp −70…+30 dp, ink −150…+60 dp).

  `focusEntryFronts` measures the corners the same way, so the fronts still reach them.
- **Rectangular notches at the front.** These were the lines' gather haze, showing their quads where the ink was only half there. A line now comes up only where the colour ink is full.
- **A frame with the dot band.** The edge dots rose at .23 s, around the still-dry margin. They now bloom with the water once the ink reaches the screen's edges (.95–1.45 s).
- **Seams at the card's edge.** Where the card melts into a dissolving side, its edge now widens with the melt (up to 70 dp), so the card meets the dissolve without a line.
- **A dark slab for too long.**
  - The card's wet-paper fray is stronger (fibre 7 / 26 dp, feather 22 dp in, 8 dp out).
  - Entering Focus now starts the controls' exit with the entry: the first idle count is 1 ms instead of 0.9 s, so they leave with the sinking cover; a tap brings them back for the full 4 s.

Renders: `focus-v15-android/entry/portrait-800x1280-dark-0.6-1.4.jpg` (0.1 s steps), and the phone and square strips re-rendered.

## Interactions (focus-interact)

The reference is the focus-interact prototype (`artifacts/focus-interact/index.html`): its impulses, `impUniforms`, `seekTo`, `ripple`, `push` and `tapAt`. Every interaction is a short-lived velocity field in the pool. Each pool frame, the pool as drawn last frame (`uPrev`, the previous texture of its own `ImageReader`) is carried along the field, turning with the pool's own rotation, then let go back into the pool's own flow, unevenly, in patches. That is the POOL shader's `impulses` (up to six, in `uImpA` / `uImpB` / `uImpC`). The pool still renders on its own thread, at its low resolution and its rate. The composite runs at ≤ 60 Hz only while something moves.

All the knobs are in one place, `FocusInteractParams`, at the prototype's defaults (51 hasn't tuned them):

| Knob | Default |
|---|---|
| Seek stir | 1 |
| Band | 1 (× 118 dp) |
| Relax | 1.6 s |
| Ripple swing / speed / wavelength / decay | 7 dp / 240 dp/s / 46 dp / 1 s |
| Ripple ink density | 0.55 |
| Sweep | 48 dp at 2.2 × the ripple's speed |
| Summon | 24 dp |
| Paused pool | 0.25 × over 1.2 s |

**Interactions:**
- **Lyric tap → seek and stir.**
  - Tapping an ink lyric line seeks to it (`FocusInkHost.hitLine`, the prototype's `lineAt` rule). Only synced lines are drawn, so only they answer.
  - The lines glide from where they were to their new places on the scroll's ease. Lines the seek pushes out of the window go with the lyrics, fading; new ones come in from the side the lyrics come from, gathering out of the ink (`focusSeekLines`).
  - **Timing:** the app's viscous scroll — 1.1 s + 0.07 s per extra line, ≤ 1.45 s. The prototype has 0.75 s + 0.07 s, ≤ 1.1 s.
  - **The ink:** between the tapped line's old place and the current slot it is dragged with them, strongest in a 118 dp band down the middle. An eddy turns clockwise going forward and counter-clockwise going back (≤ 2.6 rad, scaled by the jump), with a little churn. Then it relaxes over 1.6 s in patches.
  - **The current line:** tapping it gives a small local push instead.
  - **The song clock** jumps at once and ignores the player's stale positions until it gets there.
- **Summon.** A tap on the stage that brings the controls back parts the ink about 24 dp from the finger, and a little under the controls. The controls keep their own fade; no blur or rise is added.
- **Play / pause ripple.**
  - A ring spreads from the PAUSE / PLAY key (240 dp/s, 46 dp wavelength, 7 dp swing, decaying over 1 s), with ink-density modulation 0.55 applied on screen (BASE `applyDens`, never fed back into the pool's history).
  - Play pushes the ink outward; pause draws it in a little.
  - Paused, the pool slows to 0.25 × over about 1.2 s and comes back on play.
  - The lyrics' clock runs on until the current line's motion has settled, then holds.
- **Next / previous sweep.** A faster ring (2.2 ×) whose front carries the ink 48 dp right (left for previous). It starts with the track change itself, from the key that was tapped.
- **Reduced motion.** No ink moves; a seek is a cut with a 0.35 s fade-in.
- **Gestures.**
  - A lyric tap consumes only its lift, so the hidden app list doesn't act on it; downs and drags pass through, so dismiss, swipes and predictive back are untouched.
  - **Lyric taps and the controls:** a lyric tap also brings the controls back. That is the existing Focus rule (any touch wakes them) and is kept; the tap doesn't add the summon push.
- **Not ported:** the press "gather" while a key is held, and the layer route (the RenderEffect fallback draws no interactions).

**Cost** (estimated, no device):
- **The pool,** while an impulse is alive: per pool pixel, up to six impulse evaluations (the seek's is four 3D noise lookups, a ripple's or push's a few exps) and one history read. At 0.35 px/dp on a 412 × 915 phone that is about 46 k pixels, at ≤ 20 Hz.
- **The composite,** while a ripple or push is alive: a loop of up to six cheap ring / push terms per screen pixel. It is skipped entirely otherwise.
- **Paused:** the pool keeps rendering at its quiet rate, because it now flows at 0.25 × instead of freezing.

Renders (the shaders through the WebGL harness, which now runs the pool's history frame by frame): `focus-v15-android/interact/strip-{seek2,seek6,pause,next}-{lime-light,stvincent-dark}.jpg`.

## Round 7c: one clock, a continuous entry and exit, as many lines as fit

From Rebecca's review of #482 + #487, and 51: "进入 focus 和退出的时候应该要连贯一些"; "歌词只有两行了…空间不够的时候可以最少到 2-3 行".

**One clock**
- When the stage drives Focus (eligible and prepared), the app's own immersive progress is the stage's pose (`NowPlayingStageProgress.immersiveDriver` = `FocusInkHost.appPose`, the cover's own ease). The cover, the app's layout, the chrome, the controls, the tabs, the rating and the spine all move on one clock.
  - Before this, the app's spring finished in ~0.25 s while the stage ran 1.65 s / 0.8 s, so on exit the UI slammed back 0.55 s before the cover.
  - It also removes the 1–2 frame twitch of the app cover before the stage woke.
- The stage takes the raw request (Immersive, not expanded) as its target. It latches the rest cover only when it is at rest, and the focus lyric top only when it has arrived.

**The entry: 0.9 s, single eases, overlapping**

| Phase | e |
|---|---|
| Cover sinks | .08–.82 (one smoothstep; the quintic-over-smoothstep double S is gone) |
| Press | 0–.12 |
| Melt | .03–.55 |
| Damp | .03–.75 |
| Colour ink | .10–.92 |
| Soak wave | .10–.60 |
| App list leaves | .12–.50 |
| Ink lines condense | .18–.66, the neighbours .06 apart (they cross the list; no empty beat) |
| Chrome gone | by .33 |

**The exit: 0.5 s on its own curve**
- The cover moves from the first frame on an ease-out (geo = e³).
- The press, the fray and the soak wave never replay.
- The pool stays under the shrinking cover and drains with the front, so there is no rectangular hole.
- A reversal mid-way blends the two curves over 0.25 s.
- The lyrics cross the same way back.

**Other fixes**
- **Chrome:** it leaves within ~0.3 s and returns early in the exit (eased). The status bar (two columns, at ease) hides only past stage 0.7 and returns as the cover comes home.
- **Two-column cover:** computed from settled geometry (the focus pose's size at the resting corner), never from the app cover in motion.
- **The cover at rest:**
  - The paper's grain comes onto it with the melt, so it is the app's own clean print at e = 0.
  - Its edge has device-pixel antialiasing.
- **The ink under Focus's cover:** surfaces continuously with the sinking (geo .25–.95), not all at once at the end.
- **App list:** it leaves at its rest size, without scaling.
- **Line gating:** milder (ink .2–.75), so a line comes up as its colour ink arrives.
- **Text tones:** interpolate continuously with e (.25–.75), with no step and tween.
- **The edge dots:** they burst as their band opens (app pose .5, band e .42–.75), not unseen at the start.

**Line count**
- The big-cover layouts (square, portrait tablet) show as many lines as fit. Upcoming lines may run on to 40 dp above the title. With the controls hidden the lyrics fade there; while the controls show, the cut above the transport still gives way.
- On a short square window the cover never grows past the title minus 110 dp, so at least two lines always fit.
- Results:

  | Window | Controls hidden | Controls shown |
  |---|---|---|
  | 673 × 800 | 3 lines | 2 |
  | 800 × 1280 | 8 | 5 |
  | Phone | unchanged | unchanged |

Renders: `focus-v15-android/round7c/strip-{entry,exit}-{phone,square}-*.jpg` (0.05 s steps) and `line-counts.jpg`.

## Round 7d: the landscape lyrics, the line-end blob, the top smudge

- **Landscape: an empty column, then a pop.** The right column's place was reported from the app's layout while it moved; with the layout now on the stage's clock it moved through the whole entry. Every move above 2 dp re-laid the ink lines (new wraps, a new glyph atlas), and the lines only showed once the last atlas had been built, seconds later. Fixed in three ways:
  - The column is reported only where the layout is settled, at rest or in focus.
  - A same-song re-lay keeps drawing the old layout until the new glyphs are built, then swaps in one frame.
  - The colour ink front only delays a line a little: past e .25–.42 a line comes up wherever it is (`uLyrInk`; the Kotlin gate likewise), so the far column gathers within the entry, crossing the app list.
- **A blob at the end of a line** ("allo|wed" turning dark). The ink's light / dark switch was per pixel, so over a lightness slope in the pool it ran through a word. It is now decided once per line, from the pool under three points along its middle.
- **A dark torn smudge at the top of the two-column window.** A leaving line's ink cloud stayed at 30 % past the window's top edge and showed clipped by its quad. The cloud now goes to nothing there too, later and softer than the crisp core.

Renders: `focus-v15-android/round7d/strip-entry-wide-dark.jpg` (1280 × 800 at 0.05 s; the lines gather from 0.30 s to 0.75 s), `strip-exit-wide-dark.jpg`, `strip-entry-phone-dark.jpg`.

## The edge dots (波点)

The cue the owner meant is **EdgeDotBand**: Focus's ordered dot band around the screen edge (`EdgeDotBand.kt`, drawn by the Now Playing background). It bursts out from the cover's side when focus opens, a song change re-bursts it, and each new lyric line sends a soft swell from the lyrics. It is kept as a reminder and is now shorter: it recedes from 1.2 s and is gone at 3 s (was 2 s and 8 s), in every focus, not only v15. Over the v15 pool it is painted by `FocusBandOverlayLayer`, above the pool and under the content.

Round 5: over the v15 pool the dots were barely visible in the first seconds — they are drawn in the cover's own hues, which is what the pool is made of. Over the pool they now step well off its lightness (near-white on the dark pool, the hues deepened toward black on the light paper) at 0.9 alpha instead of 0.55 / 0.45. Not verified on a device.

## Layouts

- **Phone (column, window at least 2× as tall as it is wide):** the prototype's phone. The cover is full-bleed on top.
- **Enlarged column, tablet portrait, near-square and short windows** (an unfolded Fold, a 673 × 800 desktop window): the cover is capped at half the window's height and centred. This includes the short window's compact focus, where the resting player shows one lyric line. Round 3: the gate had left those windows on the old focus. `FocusInkStageLayoutTest` composes the real screen in focus at 411 × 914, 673 × 800, 800 × 1280 and 1280 × 800 and checks the stage is the focus. Under the old gate it fails for the three larger windows. Its left, right and bottom edges run into the pool, after the prototype's 竖 layout, which caps the cover at half the height so its sides dissolve too. The lyrics keep their room between the cover and the transport. The pattern grows with the screen (scale = short side / 470, from 1 to 1.9).
- **Two columns** (landscape, tablets; not the hinge posture): the cover sits top-left, sized to the app cover's extent but never under the lyric column, with its right and bottom edges running into the pool. The ink lyrics run in the app's right column and leave toward the cover. The pool turns the other way, after the prototype's 横 layouts. The app's controls and title keep their places.

Renders: `focus-v15-android/side-by-side/layout-dusk-dark-wide-1280x800-t11.2.jpg` and `layout-lime-light-square-690x840-t11.2.jpg`.

## Deviations from the HTML, and why

- **Where it shows:** every single column that offers focus (phone, enlarged, short windows) and the two-column layout (see Layouts). Only the hinge posture keeps the earlier focus.
- **Transport and title stay the app's own.** That means M3 Expressive components, the theme's colours and focus-at-ease idling. The prototype recoloured its pills from its own palette; that is not ported.
- **Geometry is derived, not fixed.** The lyric window top is clamp(PAUSE row − 199 dp, cover bottom + 40, cover bottom + 83). On the 412 × 915 reference phone that gives exactly 495, and shorter phones keep about three lines. The text width is the screen width minus 56 dp. Text sizes follow the font scale (up to 1.3×).
- **Real timestamps.** Lines change on the song's own timestamps instead of the prototype's fixed 4.6 s. A leaving line's clock starts when the line two after it starts. Unsynced lyrics or no lyrics: the pool and cover still draw, with the app's lyric list over them. Translations are not drawn; the current focus doesn't show them either.
- **No mipmaps in AGSL.** The cover's sink blur mixes the full image with copies pre-shrunk to 128 and 32 px. The wet lines' blur levels mix the atlas's three masks (σ 0, 1.6 and 5 dp ≈ mip levels 0, 2.7 and 4.3).
- **Cover sample.** The cover is sampled bilinearly at each cell's centre, which is what the prototype's `drawImage` does. That gives palette parity: on identical pixels the palette matches the prototype exactly (`FocusInkPaletteTest`).
- **The pool flows only while music plays.** The prototype always runs. Pausing freezes the pool, as the earlier notes proposed, to save battery.
- **Entering and leaving focus.** See "Enter and exit". The app's own cover and list stay in place for gestures and TalkBack, but are not drawn while the stage owns them. Tapping still works on the app cover's rect, which is smaller than the full-bleed cover.
- **Pool resolution.** The pool renders at 0.35 px per dp (normal tier), against the prototype's 1 px per dp default. The pool is low-frequency: renders at 1, 0.5 and 0.35 px per dp differ only at grain level. The finest term, the paper's tooth roughening the ink edges at 2.6–6.5 dp, softens a little.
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

## iOS

The iOS port (2026-12-06) matches Android's #482 + #487 (round 7d and the interactions). Code: `iosApp/Yoin/NowPlaying/FocusInk/`.

| File | What |
|---|---|
| `FocusInk.metal` | The four passes (pool, base, cover, line), ported line for line from `FocusInkShaders.kt`. |
| `FocusInkGPUTypes.swift` | The uniform blocks, mirrored field for field with the Metal structs (every field a float4). |
| `FocusInkParams.swift` … `FocusInkUniforms.swift` | The pure Kotlin ported unchanged: params, colour, palette, motion, text, interactions, tiles, geometry, uniforms. |
| `FocusInkAtlas.swift` | The glyph atlas with Core Text. |
| `FocusInkRenderer.swift` | Metal: the pipelines, the pool ring, the composite. |
| `FocusInkStage.swift` | The frame loop (the `MTKView`'s display link), the song's art and lyrics, the track change, the interactions. |
| `FocusInkHost.swift` | What the layouts report and get back, and `FocusInkClock`: the app's side on the stage's clock. |
| `FocusInkNowPlaying.swift` | The song for the stage (engine or mock), the tap layer, About under the two-column cover. |
| `FocusInkPerf.swift` | The frame budget log (`-focusInkPerf YES`). |

**Pipeline.**
- **The pool** renders into a small offscreen texture: 0.35 px per point at ≤ 20 Hz on the normal rung, with the same quality ladder and governor as Android. It renders only when its uniforms change, at rest too, so it is ready when focus is tapped.
- On iOS the pool is encoded into the same command buffer as the frame that asks for it. Metal encoding is cheap and never waits for the GPU, so it needs no thread of its own.
- **The history** for the interactions' advection is the previous texture of a ring of three. On a track change the next song's first texture still advects from the last one, so a ripple alive across the change carries the pool as it was rather than black.
- **The composite** draws three passes into a transparent `MTKView` under Now Playing's content: the base full screen, the cover over its reach, and one draw per lyric line over its own quad. It cross-fades the pool's two newest textures.
- **Pacing.** The composite redraws ≤ 60 Hz while something glides, at the rung's quiet rate (30 Hz) while only the pool moves, and not at all when nothing changes. At rest, once the song is prepared, the view pauses its display link.
- **Two guards keep the main thread free.** With two frames still on the GPU, a tick skips drawing. Where the compositor is slow to hand back drawables, the composite drops to every other vsync instead of blocking.

**What iOS does differently, and why:**
- **Textures** are sampled in normalised coordinates. `fieldAt` reads `fc / uScr`, and the atlas slots are normalised rects.
- **The cover's blur levels** come from real mipmaps (8-bit RGBA with a generated mip chain) instead of the 128 / 32 px copies. The AGSL's lod is offset by log2(width / 1024), so lod 3 and lod 5 land where Android's copies were.
- **The glyph atlas** is drawn with Core Text into R (sharp), G (blur 1.6 pt) and B (blur 5 pt), using Core Image's Gaussian. Ligatures and contextual alternates are off. Each grapheme of the sharp mask is drawn at the mean of the two styles' caret offsets (Android round 4/5). Joined scripts are drawn whole.
- **The type** is the iOS Focus mapping of Android's: Google Sans Flex Rounded SemiBold (the bundled variable font, `Tokens.type.roundedSemiBold`) for the current line and Google Sans Flex 400 for the rest, with the app's CJK cascade picked from the song's lines. The sizes are 25.6 / 22.4 pt × the Dynamic Type scale, at most 1.3×.
- **One clock.** The stage's progress is Android's `FocusInkHandoff` (0.9 s in, 0.5 s out, 0.35 s with Reduce Motion). The app's own pose, chrome (gone by e .33, back early leaving), lyric list (e .12–.50) and text tones are SwiftUI `CustomAnimation`s (`FocusInkPhaseAnimation`). They run the same e(t) — the handoff's own 0.06 s ease-in, solved in closed form — and the same phase curves, started in the transaction that sets the stage's target.
- **Layouts:**
  - **iPhone:** the phone layout. In focus the pills step away, and the pose's slack and the pills' slot go to the lyric window, so the transport sits on the hero as Android's does.
  - **The window's top** follows the prototype's rule, clamp(PAUSE row − 199, cover + 40, cover + 83), not the app list's top. iOS's focus pose puts its list about 60 pt lower than Android's, which left room for only one line above the transport.
  - **iPad portrait** (the enlarged column): the big cover top-left at 86 % of the width, the spine in its strip, as many lines as fit down to the title.
  - **iPad landscape** (two columns): the cover top-left, the lyrics in the right column, About under the cover. The title and the transport move to the left column's foot, as Android's title stays bottom-left. iOS's two-column focus pose grows the cover nearly to the title, so the stage's cover stops 106 pt above it (About's gap, three lines and a margin).
- **Controls auto-hide** in every layout Focus v15 draws: they leave with the entry, and a tap brings them back for 4 s. Taps are answered by a UIKit layer that is hit only on an ink line, the stage's cover, or anywhere while the controls are away. Everywhere else touches go through to the transport, drags and the page's dismiss.
- **The mock song** (no account: screenshots, the simulator) gets its lines 4.6 s apart, the prototype's fixed line length, and a playhead of its own. Its cover is the mock mesh rendered at 1024 px.
- **Status-bar icons:** light over a dark cover top (luminance < .42) in the light theme. In the dark theme they are light already.
- **After the first captures (review):**
  - The cover's breathing tide-line (focus-entry refinement 4) is 6 dissolve units wide at half the darkening. Android's 1.4 dp line read as a hairline crack over a smooth cover.
  - At the two-column window's top, a leaving line's soaking core also fades with the edge, on top of giving way. It used to end on a flat cut; Android round 7d fades the cloud the same way.
  - The two-column top bar leaves the tree once Focus v15 has faded it. Its glass keys left a faint ghost on the pool at opacity 0.
  - The stage reads the cover's original bytes from the app's disk cache, up to 1600 px, instead of the app's 640 px copy.
  - **The glyph atlas** is tied to the very lyrics object it was drawn for, not to equal layouts. In two columns, the rest pose's column (600 pt) and the focus pose's (494 pt) wrap short lines identically. The atlas drawn for 600 pt was kept and squeezed into 494 pt boxes, which made the glyphs about 18 % narrower (51: 「字体有点奇怪」). The lines are now also drawn at the width they were laid out for, until the re-lay lands.
  - **The card's straight edge** no longer shows through a melting side. The dissolve's profile takes over in the melt's first third rather than linearly, and the card's edge widens with it (to 110 pt). The hold-back of the pool under Focus's cover has a wider, wandering front (140 pt, ±90 pt).
  - **Layouts aligned to Android's final ones (review by 51 and Rebecca, 2026-12-07):**
    - *iPad landscape:* the app keeps its resting columns under Focus v15. Only the stage moves, so the lyric column stays where it was.
    - The stage's cover is 54 % of the window's height and stops 64 pt short of the lyric column. Android's reads at about 60 % on its tablet; iOS's focus pose had grown it past half the width.
    - The spill of the cover's colours into the pool is tighter than Android's two-column one: side feather 1.25 (Android 1.8), reach 0.95 (1.4), wobble 2 (3), swirl 1.6 (2.4). On the iPad's bigger cover, Android's values ran dark smoke into the first letters of the lyrics in the light theme.
    - The whole transport steps away at ease, the wave too, and gives back its height. The title settles bottom-left, and About shares the title's left edge.
    - The ink lines start at half the width (Android: 42 %, beside a smaller cover), up to 600 pt wide, and 16 % of the height down. Here iOS draws up to 16 lines ahead (Android: 12), and iOS draws up to 16 lines ahead (Android: 12) so the taller window fills.
    - *iPad portrait (the big cover):* the ink lines and the title move out of the centred column to Android's tablet margin (7.5 % of the width), at the full reading width. The cover is at most 54 % of the height on a portrait tablet at least 5:4 tall (Android's foot on its 10:16 tablet; the 3:4 iPad put it at 64 %). Near-square windows keep 51's big cover from round 6b. A leaving line fades out before the window's top, as two columns' lines do (round 7d), instead of tearing apart on the cover's foot.
    - *Single columns (phone and big cover):* the lines run on down to the title once the controls step away (Android round 7c's emerge line, carried to the phone). A line's top stops a rest row above the title's 40 pt clearance, and the cut ends 24 pt above the artist line.
    - *Phone type:* 22.4 / 19.6 pt (Android's × 0.875) in columns under 420 pt. At 25.6 pt Google Sans Flex wrapped most English lines in iOS's 354 pt column.
  - **The edge dots** (two columns) follow Android's #482 timing: they recede from 1.2 s and are gone at 3 s. The dot column seen at the left edge in the first portrait captures came from the demo cover's image itself, which had been cropped from a screenshot.

**QA aids (DEBUG):** `-focusInkScript entry|interact|track` acts Focus out on the mock song:
- `entry`: in and out three times;
- `interact`: a lyric tap forward and back, a summon, play / pause twice, a skip, out;
- `track`: two skips in focus.

`-focusInkPerf YES` logs the budget every 2 s (`category == "FocusInk"`). `-npCoverFile <path>` gives the mock song an image file as its cover. The captures use a photo cover with hard edges, as Android's do; nothing is bundled.

**Checked:**
- 2097 iOS unit tests pass, among them the ports of Android's palette golden, motion, interactions, transition, line continuity and uniforms tests. `FocusInkClockTests` checks that the app's animation runs the handoff's own e(t) and phase curves.
- Simulator runs on iPhone 17 Pro / Pro Max and iPad Pro 13", portrait and landscape, light and dark, with Reduce Motion: stills, videos and strips of the entry, exit, rest and interactions.

**Not checked:** the look and cost on a device. No physical device was used. On the simulator, the main thread spends 0.2–0.4 ms a frame on the iPhone; the iPad simulator's compositor hands back full-screen drawables at about 33 fps.
