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
| Field res | 1 px per dp (the prototype's ½ on its 2× screen), capped at ~420 k px |

## Pipeline and cost

- **Pool:** a `RuntimeShader` drawn into an offscreen layer at 1 px per dp (412 × 915 ≈ 377 k px on the reference phone) and scaled up. Each pixel does about 19 3-D gradient noises, 4 value noises and 3 small texture reads. That is about 0.25 GFLOP per frame. It runs at about 30 fps when only the pool moves, and pauses with playback.
- **Composite:** a `RenderEffect` (AGSL) over that layer at screen resolution. Every pixel does 1 field read and about 8 hashes (grain and granulation). Inside the cover it adds about 6 value noises and 1–3 texture reads. Inside a lyric box it adds 1–3 atlas reads, plus about 10 value noises for a wet line. It runs every frame while something glides (scroll, entry, track change).
- **Glyphs:** an atlas holds only the lines on screen. Its masks are packed in one opaque bitmap: R is sharp, G is blurred by 1.6 dp and B by 5 dp. It is rebuilt off the main thread when the lyric line changes, about 5–10 MB at 2.6×. There is no real-time blur anywhere.
- **Estimate:** a few ms of GPU per frame on a Tensor-class GPU, plus one full-screen offscreen for the RenderEffect. **Not measured.** It needs `dumpsys gfxinfo` or AGI on a real phone.

## Deviations from the HTML, and why

- **Phone only.** Focus v15 shows only in the single column at phone width (< 600 dp), not on the enlarged column or the short window's compact focus. The prototype's tablet layouts were explorations. Those windows keep the earlier focus.
- **Transport and title stay the app's own.** That means M3 Expressive components, the theme's colours and focus-at-ease idling. The prototype recoloured its pills from its own palette; that is not ported.
- **Geometry is derived, not fixed.** The lyric window top is clamp(PAUSE row − 199 dp, cover bottom + 40, cover bottom + 83). On the 412 × 915 reference phone that gives exactly 495, and shorter phones keep about three lines. The text width is the screen width minus 56 dp. Text sizes follow the font scale (up to 1.3×).
- **Real timestamps.** Lines change on the song's own timestamps instead of the prototype's fixed 4.6 s. A leaving line's clock starts when the line two after it starts. Unsynced lyrics or no lyrics: the pool and cover still draw, with the app's lyric list over them. Translations are not drawn; the current focus doesn't show them either.
- **No mipmaps in AGSL.** The cover's sink blur mixes the full image with copies pre-shrunk to 128 and 32 px. The wet lines' blur levels mix the atlas's three masks (σ 0, 1.6 and 5 dp ≈ mip levels 0, 2.7 and 4.3).
- **Cover sample.** The cover is sampled bilinearly at each cell's centre, which is what the prototype's `drawImage` does. That gives palette parity: on identical pixels the palette matches the prototype exactly (`FocusInkPaletteTest`).
- **The pool flows only while music plays.** The prototype always runs. Pausing freezes the pool, as the earlier notes proposed, to save battery.
- **Entering focus.** The cover grows from the app cover's rect to full-bleed with the focus spring. The stage fades in over the first 35 % of that motion. The app's own cover and list stay in place for gestures and TalkBack, but are not drawn while the stage owns them. Tapping still works on the app cover's rect, which is smaller than the full-bleed cover.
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
