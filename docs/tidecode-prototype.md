# 潮汐码 recognition prototype (YOI-146, step 1)

2026-12-19 · prototype only: shared Kotlin encoder + decoder + a synthetic degradation bench. No card UI, no server, no app wiring.
2026-12-21 · step 2: the [real-image test](#real-image-test-2026-12-21) (real share-card exports through real codecs, screenshots, simulated screen photos and prints), and three reader fixes it called for.
2026-12-21 · **format v2** (51 picked option A): [the Yoin mark is the anchor](#v2-the-yoin-mark-is-the-anchor-2026-12-21); no rings, no lead dot. Cards print v2; the reader still reads v1.
2026-12-21 · the anchor (and the cards' mark) is the themed icon's **line drawing**, not a solid silhouette (51): [results](#the-line-drawing-as-the-anchor-2026-12-21).
2026-12-22 · the mark is **1.2× larger** (51), as tall as the dots; the code is 211.7 × 44: [results](#the-mark-12-larger-2026-12-22).
2026-12-31 · **live on Android** (YOI-246): a code names its song or album by Apple Music's public catalogue number, with no server: [what the ID means](#what-the-id-means-2026-12-31).
2027-01-01 · **on HarmonyOS** (YOI-246): cards print the code and a picture in the Inbox is read, with a Dart port of the reader: [the port](#on-harmonyos-2027-01-01).
2027-01-01 · **on the Mac and Windows app too**: [the desktop](#on-the-desktop-2027-01-01).
Code: `shared/src/commonMain/kotlin/com/gpo/yoin/shared/tidecode/`; the look-ups Android and the desktop share: `shared/src/jvmCommonMain/kotlin/com/gpo/yoin/shared/tidecode/`.

## What the ID means (2026-12-31)

**No server (51).** The 40 bits say what they open; nothing is registered when a card is shared, and a card works as long as Apple Music's catalogue has the song. Only Yoin has to read it (51), so a card carries no QR code and no line about it.

| Bits (highest first) | Meaning |
|---|---|
| 5 | Kind: 1 song, 2 album. 0 and 3–31 are reserved |
| 35 | The item's number in Apple Music's catalogue, 1 to 34,359,738,367 (numbers take 33 bits today) |

- `TideCodeContent` in `:shared` reads and writes it. A reserved kind or the number 0 is "no code Yoin knows" and is treated as no code at all, which also turns away 15 of 16 random misreads.
- Golden values for every platform: `shared/src/commonTest/resources/golden/tide-code-content.json` (each ID with its kind, number and 75 slots, and IDs that must be refused).

### Which number a card prints

- An Apple Music song, and the cards of an Apple Music album, have their number: no look-up. Another service's album cards have no code.
- Any other song is looked for in the public catalogue (`SongTideCodes`, `TideSongMatcher`): by ISRC, else by title and artist. Without the ISRC a song counts only with the same title, artist and version words (live, remix, sped up…) and a length at most 3 s off. A wrong song is worse than no code, so in doubt there is none. A file without a real artist, or with neither length nor ISRC, is not looked for.
- Only the title, the artist and the ISRC are sent; the length and the album are compared on the device. Settings › Smart assist › Magic links › Apple Music off: nothing is looked up, and a read code opens nothing.
- **One recording on several releases** (single, album, compilation) has several numbers. Fixed rule: the clean or explicit version that plays (explicit when the service doesn't say), then the album that plays, then the earliest release, then the lowest number.
- **Stores:** the listener's own first, then up to three more picked by the title's script.
- **It never holds the sheet up.** The image shows the mark until the number is there, then the code; an image being saved or shared, or just saved, stays as it is. Offline, refused or slower than 8 s: no code, and the card is the one from before codes. Answers, "none" too, are kept while the app runs; a look-up that didn't go through is tried again next time.
- Every layout prints it, as card and as story. The lyrics Poster has it at the end of the song's row, or under the song when the title needs that room; Vertical has it in place of the mark and "Yoin".

### What a read code does

- It is an Apple Music link of that song or album (`TideCodePages`): the same button, states and Inbox entry as a pasted link. A number belongs to one country's store, so the reader's own store is asked for its counterpart (`filter[equivalents]`), then us, jp, cn, tw, hk, kr and gb for the number itself. The entry has the title and the artist either way and is matched by them in the reader's accounts, so a song their country's Apple Music lacks still opens where they have it.
- **A picture with a code and a song's words: the code wins.** It names exactly one song, while the words are lyrics or a note about it; they aren't read. When the code can't be looked up or no store has it, the picture is kept as a picture and its words are read as before.
- One picture picked, pasted or shared to Yoin is read for a code. Several shared together stay pictures. A photo kept with 保存 is a picture too.

### Every layout with a real number (2026-12-31)

`YOIN_TIDECODE_SET=songs` renders two traditional songs with their own numbers on all ten layouts, card and story, light and dark, twice with the tones and five palettes taking turns: 80 images with a code. Through the 45 pipelines below: chat apps and screenshots 1,758 of 1,760 read (the two misses: stories in a 360 px chat bubble sent on, the code 12 px tall), **no wrong ID** and no code read off a card without one. It called for two changes:

- The Poster and Vertical cards draw a foot of their own and printed no code. They do now.
- The clipping's dot paper had its dots among the code's, and two of its cards failed in 15 of the 44 chat and screenshot runs. The paper is now blank behind the code (`CodeClearing`), and all of them read. Without a code every image is the same to the pixel as before.

### Chat apps by their measured rules (2026-12-31)

The same 80 images, and 20 cards without a code, through what each app is measured to do to a picture (`app/`, `crop/` and `chatshot/` in `real_pipelines.py`, 28 pipelines): **2,240 of 2,240 read, no wrong ID, and nothing read off the 560 without a code**. The smallest code was 18 px tall. These follow published measurements; nothing went through the apps themselves.

| App | Size | JPEG quality | Source |
|---|---|---|---|
| WeChat | long edge 1280, or short edge 800 beyond 2:1; also 1920 | 50; 60 | [size and quality](https://www.jianshu.com/p/5b77da571a5c), [a newer version's size](https://github.com/Curzibn/Luban) |
| Telegram | long edge 1280; its 800 px preview too | 80 | [`AndroidUtilities.getPhotoSize`](https://github.com/DrKLO/Telegram), [quality](https://watermarkstrip.com/does-telegram-remove-exif) |
| LINE | 1280² px in all; high 2048², low 960² | 70; 75, 40 (**our estimate**, LINE's isn't published) | [standard and high](https://en.kocpc.com.tw/archives/8833), [low](https://pc-etcetera.com/line-7/) |
| iMessage | as it is; low-quality mode and MMS | under 100 KB | [low-quality mode](https://www.idownloadblog.com/2016/09/15/ios-10-tidbit-messages-low-quality-100kb-size/), [MMS](https://phasm.app/blog/how-15-platforms-process-your-photos) |
| WhatsApp | long edge 1600 | 55 | [comparison](https://phasm.app/blog/how-15-platforms-process-your-photos) |

Also read: WeChat, then Telegram, then LINE; only the lower half of the card, or a tight cut around the code, before or after sending; a screenshot of a light or dark chat with the card in it, kept or sent on.

### On a Pixel Tablet (2026-12-31)

- **Pictures:** 336 of the images above through the Inbox's own reader (`InboxPictureCodes`): 280 of 280 codes read, none on the 56 without. Half took under 0.32 s and the slowest 0.91 s (R8 build); without a code, 0.63 s and 1.11 s.
- **Screenshots of the share sheet:** 60 of 60 read (six layouts, two songs, 800 dp and 1280 dp wide and a phone's width). Each also shows the layouts' thumbnails with the same code.
- **The loop:** a card, and a system screenshot of one, shared through Android's share sheet became the song in the Inbox. Without a network the screenshot is kept as a picture.
- **The number:** found about 0.9 s after the sheet opens. With 2 s and 4 s added to every connection the code came after 3.6 s and 5.4 s; with 12 s, or no network, the card stays the one without a code.
- **Viewfinder:** 1280×960 frames, 0.11 s each, nothing read in 119 frames without a code. A real code in front of the camera is still to be tried.

### The viewfinder reads all it shows (2027-01-02)

- **The frame:** it read the middle half of the viewfinder's height only, and a share card held up whole has its code at its foot. Of three frames the first still reads the middle half, the second all of it, the third looks for v1 codes in the middle half (`TideScanner(reticle = 1.0, middleToo = true)`); two reads still have to agree. All of it on every frame costs more and misses small codes in the middle: a frame's three likeliest marks are then spread over twice the picture.
- **The same 306 frames as iOS's below**, as 1280×960 camera images through the viewfinder's own reader on a Pixel Tablet (R8 build), six frames each:

  | | Whole card in the middle | Code in the middle, sharp | out of focus |
  |---|---|---|---|
  | Before | 29/64 | 96/128 | 88/96 |
  | All of it, every frame | 53/64 | 93/128 | 83/96 |
  | **In turns** | **53/64** | **96/128** | **88/96** |

  **No wrong ID**, nothing read off the 18 without a code. Read after (median / p90): a whole card 220 / 714 ms, a code in the middle 156 / 212 ms (before: 186 / 251).
- **Time a frame**, the barcode's 30 ms included (mean, before → now, the same pictures): 118 → 107 ms; on the two middle cores alone (Cortex-A78, as a mid-range phone's big ones) 121 → 111; on the four small ones 673 → 615. What pays for it: the frame is copied in one go and turned square by square, and the reader (`TideReader`, all platforms) does its blur, sums and sampling with less work and the same results (306 frames in three modes, equal to the corner).
- **With the real camera** (20 s at a time, three times each): 168 frames read before, 175 now; the window's own frames 3 ms, none late.
- **Not proven:** a real mid-range phone; a real card in front of the camera.

### Match test (2026-12-31)

128 public songs with the metadata Deezer and NetEase give them (Western, Chinese, Japanese and Korean; live, remix, sped-up, cover and karaoke traps), against the live catalogue from the jp, us and cn stores: **with the ISRC 76 of 76** found (the songs that have one); **by title and artist alone 109 of 128 (85%)**; **no wrong song**. Most of the 19 misses are covers and karaoke uploads that should be refused; the real ones are classical titles, "Live" against "Live Acoustic", and artists known by two unrelated names. A different edition of the same song can come up (the album mix for a single mix). Half the look-ups took under 0.3 s, 90% under 0.7 s.

## On the desktop (2027-01-01)

- **Cards:** the lyrics card, a song's About and Note and an album's About and Review, Card and Story: all the desktop shares. The same feet as Android's Classic, Receipt, Big type and album images. An album has a code only when it is an Apple Music album.
- **The number** is found by the same code as on Android (`SongTideCodes` over a `TideCatalog`), against the public catalogue with a developer token from Yoin's token service, on Windows as on a Mac. The desktop knows no ISRC, so a song counts by title, artist and length alone (85% of the match test below, no wrong song), and there is no switch to turn it off.
- **Inbox:** a picture dropped, picked or pasted alone is read at most 1600 px on its long side, as on Android, and is its song's or album's link. A picture that stays one (several at once, offline, or there before) is looked through once in the background: a song's code is looked up in the accounts in place of the picture's words, and its song put on the picture. An album's code on such a picture is not followed.
- **Read back** (`TideCodesTest`, `YOIN_TIDECODE_SET=all`): 96 of 96 exported images (five kinds, Card and Story, light and dark, every tone) and none off the same 96 without a code.
- **Live** (`TideCodesLiveTest`, only with `YOIN_TIDECODE_LIVE=1`): the token service and the public catalogue answer Java's HTTP client; one song found by its title and artist and the golden list's album by its number, three requests in all.

## On iOS (2027-01-01)

- **Shared, not ported:** `SongTideCodes`, `TideCodePages` and the reader are `:shared`'s own (the look-ups moved from `jvmCommonMain` to `commonMain`), through `IosTideCodes`, which turns every failure into "no code": a Kotlin exception Swift doesn't expect ends the app. `Data/TideCodes.swift` gives them the public catalogue (MusicKit's developer token), the region, the Magic links switch, and the ISRC Apple Music and Spotify know. Kotlin calls those closures from any thread, so they are `@Sendable`; one that belonged to the main actor would trap.
- **Images:** all ten layouts, Card and Story, with Android's feet (`Share/ShareBrand.swift`): the brand row on a story's backdrop, the posters' foot, the clipping's paper blank around the code. There are no album images on iOS yet, so no album's code is printed.
- **Inbox:** one picture picked, pasted or shared alone is read at most 1600 px on its long side and goes in as the link its code names; else it is the picture it was. A shared one is noted while it is read, so Yoin being closed over it loses nothing (the next start keeps it as it is, unread).
- **Read back:** 368 exports (ten layouts, Card and Story, light and dark, every tone): 184 of 184 codes, nothing off the 184 without one. Of those, 40 with and 40 without through the 50 app, chat, crop and screenshot pipelines (4,000 images): 1,990 of 2,000, **no wrong ID**, nothing read off the 2,000 without. The ten misses are the 360 px chat bubble sent on, the code about 12 px tall. The unit test reads a smaller set each run (`TideCodeTests`; `TIDE_CARDS_DIR` writes them all).
- **Speed** (Release, one thread's CPU time, iOS simulator on the Mac while it was busy): 274 ms median / 417 p90 with a code, 556 / 687 without. A Debug build takes seconds.
- **Not proven:** a real iPhone or iPad (its speed too), real chat apps, the live catalogue from iOS.

### The viewfinder (2027-01-02)

- **What it does:** as on Android, and as an album's barcode: a code is looked up and its song or album named on the shutter, which adds it; offline it is 重试; a number no store has changes nothing. A photo taken of a share card shows that song alone, its words are not read.
- **The frame:** up to then every n-th pixel of the whole camera frame was read (1440 px across became 720, 1260 stayed; which of them an iPhone gives isn't known yet, and 1260 read as well as now), and only its middle half. Now `InboxFrame` takes the part the viewfinder shows, all of its height, scaled down with every pixel counted to 1200 px across. The old v1 codes are looked for in the middle half alone (`TideScanner.V1_RETICLE`).
- **Near things:** the zoom starts where a phone fills 60% of the viewfinder from the nearest distance the camera can focus (Apple's AVCamBarcode does so for small codes): 1.35× for 15 cm, 1.8× for 20 cm. A phone with an ultra wide lens that focuses gets the camera that goes over to it by itself, unzoomed.
- **Simulated frames** (16 Android cards on a phone's screen, seen at an angle with moiré, blur and noise; 128 sharp, 96 a little out of focus; codes read, by how much of the viewfinder's width the phone fills):

  | Sharp | 90–62% | 52% | 44% | 37% | 31% | 26% | all | out of focus |
  |---|---|---|---|---|---|---|---|---|
  | iOS before, 1440 px frames | 48/48 | 14 | 6 | 2 | 0 | 0 | 70/128 | 73/96 |
  | Android (960 px, middle half) | 48/48 | 16 | 16 | 11 | 5 | 0 | 96/128 | 88/96 |
  | iOS now | 48/48 | 15 | 16 | 16 | 10 | 5 | 110/128 | 92/96 |

  **No wrong ID**, nothing read off the 18 without a code. With the whole card in the middle of the viewfinder, not its code (64 frames): before 18, Android 28, now 57, as the middle half often misses the code at a card's foot.
- **Speed** (Release, one thread's CPU time, iOS simulator on the Mac): 51 ms a frame with a code (p90 109), 94 without (p90 112), every third frame, which looks for v1, 83 (p90 132). A frame is read every 0.12 s at most, late ones are dropped. Android's size takes 33 and 56 ms there.
- **Not proven:** a real iPhone: the size of the frames it gives, focus, the change of lenses. The camera, its frame, nearest focus and zoom are logged (`inbox.camera`).

## On HarmonyOS (2027-01-01)

The Flutter app can't call `:shared`, so `harmony/lib/data/tidecode/` is a Dart port of the format, the matching and the reader. It is held to the same golden (`tide-code-content.json`).

- **The Android cards again** (`YOIN_TIDECODE_SET=songs`, 80 with a code and 80 without, 57 pipelines, 8,800 images), both readers over the same files:

  | Family | Kotlin | Dart |
  |---|---|---|
  | app, crop, chatshot | 2,240/2,240 | 2,240/2,240 |
  | chat | 1,120/1,120 | 1,120/1,120 |
  | shot | 638/640 | 639/640 |
  | photo | 232/240 | 236/240 |
  | print | 157/160 | 157/160 |
  | **all** | 4,387/4,400 | 4,392/4,400 |

  **No wrong ID** and nothing read off the 4,400 without a code, in either.
- **The 7 images they differ on** come from the luma, not the reader: the Kotlin bench rounds it, the port cuts it off as Android's `InboxPictureCodes` does, one grey level at most. Given the same grey values, 414 of the images (those 7, every miss of either and 400 others) came out the same in both: ID, corrected and erased symbols, corners.
- **HarmonyOS's own cards** (ten layouts, card and story, 20 with a code and 20 without, 50 pipelines without the photos and prints, 2,000 images): 998 of 1,000 read, no wrong ID, nothing read off the 1,000 without. The two misses are a 360 px chat bubble sent on, the code 12 px tall.
- **Not proven:** a real phone, tablet or PC, real chat apps, the live catalogue from HarmonyOS, the speed on a device.

```
cd harmony
flutter test test/data/tidecode/tide_real_image_test.dart --dart-define=YOIN_TIDECODE_REAL=/…/build/tidecode-real
```

## v2: the Yoin mark is the anchor (2026-12-21)

- **Layout** (`TideCode.encode(id)`, default `TideFormat.V2`): the mark (`TideMark.PATH`: ic_yoin_launcher_monochrome.xml's "E1b" line drawing, enlarged 1.7× about its box's centre) sits in a 52.8 × 52.8 box at x 0, centred on the code's height (y −4.4 to 48.4); its ink is x 0.5–52.4, y 1.3–42.8, as tall as the dots (y 1–43), so only the box's paper passes the code's top and bottom. The 75 slots are v1's moved right by 38.2, so the code is **211.7 × 44** (≈ 106 dp at the foot row's 22 dp, 135 dp at a story's 28 dp). Until 2026-12-22 the box was 44 × 44, the shift 29.5 and the code 203 × 44; the results below up to that date are for that layout. Same RS(15, 8), same 40-bit ID.
- **Format separation:** v2 XORs its own mask (`MASK_V2`, picked by `scripts/tidecode/pick_mask_v2.py`): the two masks differ by a word ≥ 6 symbols from every codeword, past either format's budget, so one format's dots never decode as the other's (`TideCodeTest`).
- **Finder** (`TideReader.markCandidates` → `readMark`): the mark searched on 5 × 4 cell means (integral image, normalised correlation) at every scale (× 1.12 steps) and at −24°, 0°, +24°, refined on a 10 × 8 grid; the best candidates per polarity (STILL 12, FRAME 3) go on. For each: the dots' direction (±48°), a hill climb of the mark's pose (x, y, scale, angle) on the point template (blurred by 0.8 × its step, about a pixel: an image of a thin line drawing is that soft), fits grown from three scales × five turns (0, ±4°, ±8°) about the pose and the three that match the most dots read, v1's grow-and-refit from the mark outwards and the same gates (inside, ≥ 12 dots on slots, gap ink ≤ 40%). Reads clean renders to **±60°** (the bar was ±20°; not upside down: v1 read any rotation).
- **Acceptance:** v2 accepts **2·errors + erasures ≤ 3** (≤ 1 error, or the 2 least sure symbols erased and no error); v1 now accepts **errors only (≤ 2)**. A random word passes v2 with p ≈ 1.4·10⁻⁸ (errors) / 3·10⁻⁸ (2 erased) per try; v1's dropped 4-erasure try passed one in ~33 000, and no v1 read on the bench ever used an erasure. Trying v2 with budget 4 when the mark matches strongly gained 2 of 90 photo32 reads; not kept.
- **Scanner** (`TideScanner`): reads the frame's middle band (half its height, the viewfinder's guide), FRAME options (codes ≥ 28 px, coarser search, 3 candidates), every 3rd frame v1 only (the viewfinders read all they show, Android in turns with the middle); a code counts once two of the last 4 frames agree.
- **Cards:** every share image draws the line-drawing mark as a path at its final transform (Android `drawYoinShareMark`, desktop `ShareMark`), not through painterResource: that drew it into a bitmap at the 22dp slot's size, which a 1.7× graphicsLayer and then the export (1080 / 1440 px) enlarged, so it came out soft; with a code ID the foot is the v2 code; a story's code and "From Yoin" sit on the backdrop under the card, in the backdrop's on-colour (`YoinShareCards.onBackdrop`, ≥ 3:1 on every tone, theme and palette tested).

### v2 results

Real-image bench (same 45 pipelines, 7,496 images each; whole-image decode). v1 cards carry codes at 22 / 16 / 12 dp; v2 cards carry the production code at 22 dp (3 IDs per case). Coded images, 22 dp only:

| Family | v1 cards, old reader (before) | v1 cards, new reader | **v2 cards, new reader** |
|---|---|---|---|
| chat | 560/560 = 100% | 560/560 = 100% | 1764/1764 = 100% |
| shot | 280/320 = 88% | 280/320 = 88% | 991/1008 = 98% |
| photo | 82/120 = 68% | 82/120 = 68% | 371/378 = 98% |
| print | 116/152 = 76% | 116/152 = 76% | 451/456 = 99% |
| sweep-chat | 378/400 = 94% | 378/400 = 94% | 1247/1260 = 99% |
| sweep-photo | 117/240 = 49% | 117/240 = 49% | 484/756 = 64% |
| **all** | 1533/1792 = 86% | 1533/1792 = 86% | 5308/5622 = 94% |

All sizes, v1 cards: 4025 of 5376 read by both readers (backward compatibility, image for image). **Wrong IDs: 0** in 3 × 7,496 decodes; **code-less images read: 0** of 1,874 per set. The biggest gains are where the rings used to blur shut: a hard screen photo at ~29 px (5% → 94%), a hard print photo (5% → 96%), a 360 px chat bubble (0% → 87%).

Phase-1 option bench (`build/tideicon/`, 3 cards × 30 IDs, the code at a set height; code-less: 3 + 81 production cards, 60 v2 decoys = the real mark + random dots, 15 v1 decoys): v2 reads chat16 90/90, shot18 90/90, photo40 90/90, photo32 11/90 (v1: 37/90; the story's code now sits on the coloured backdrop in light ink, 3/30 there against 29/30 on the old light card). 0 wrong in 1,206 decodes; 0 of 486 code-less or decoy images read.

Speed (JVM on the Mac, one thread, 1080 × 1440 simulated screen photos): a scanner frame (the middle band, FRAME) takes **17 ms median / 34 ms p90 with a code, 34 / 43 ms without**; its v1-only frame (every 3rd) 56–59 ms. A still image (whole, STILL) takes 210–300 ms. A recent phone should be ~2.5–4× slower: **~45–170 ms a v2 frame, ~140–240 ms a v1 frame**.

### The line drawing as the anchor (2026-12-21)

51: the mark is the themed icon's line drawing (ic_yoin_launcher_monochrome.xml, "E1b"); the solid silhouette 7ec888b80 put on the cards and in the code was wrong. The soft mark 51 saw on share images was not the drawing's fault: `ShareMark` drew `painterResource(ic_yoin_launcher_monochrome)` into a 22dp `Icon` and enlarged it with a 1.7× `graphicsLayer`, and the export then scaled the recording up again (to 1080 / 1440 px), so a bitmap cached at the slot's size was enlarged about 3.4× (desktop: the same with 1.5×). Now `TideMark.PATH` is the drawable's own path data (`ShareMarkSourceTest` keeps them identical) and Android / desktop draw it as a path at its final transform, even–odd, the glyph exactly where the 22dp × 1.7 icon put it (desktop's was 1.5×; it now matches Android, as the code's geometry must). The code's layout is unchanged (the drawing spans x 0.4–43.7 of the 44-unit box; the solid spanned 0–44).

Reader changes for a thin drawing (stroke ≈ 1.5 units, 0.5 px at a 16 px code): the pose's point template is blurred by 0.8 × its step (≈ 1 px), and the fit is grown from three scales × five turns (0, ±4°, ±8°) about the pose, the three fits that match the most dots going on to the gates and RS (the same number of RS tries as before). Tried and not kept: re-ranking the search's candidates on the point template (no gain), a slack in the final mark check (no gain), the search turned ±48° as well (clean renders then read to ±60° again, but 2 fewer of 618 hard images and +12% time).

Real-image bench (same 45 pipelines, 7,496 images, whole-image decode; v2 = the solid mark, line = the drawing; "reader unchanged" = 7ec888b80's reader on the line cards), coded images at 22 dp:

| Family | v1 cards, old reader | v2 solid | line, reader unchanged | **line, new reader** |
|---|---|---|---|---|
| chat | 560/560 = 100% | 1764/1764 = 100% | 1764/1764 = 100% | 1764/1764 = 100% |
| shot | 280/320 = 88% | 991/1008 = 98.3% | 966/1008 = 95.8% | 972/1008 = 96.4% |
| photo | 82/120 = 68% | 371/378 = 98.1% | 350/378 = 92.6% | 363/378 = 96.0% |
| print | 116/152 = 76% | 451/456 = 98.9% | 443/456 = 97.1% | 451/456 = 98.9% |
| sweep-chat | 378/400 = 94% | 1247/1260 = 99.0% | 1242/1260 = 98.6% | 1244/1260 = 98.7% |
| sweep-photo | 117/240 = 49% | 484/756 = 64.0% | 468/756 = 61.9% | 476/756 = 63.0% |
| **all** | 1533/1792 = 86% | 5308/5622 = 94.4% | 5233/5622 = 93.1% | 5270/5622 = 93.7% |

Where the line loses: a 360 px chat bubble screenshotted and re-sent (code ≈ 9–12 px: 87% → 71%), the hard screen photo (94% → 88%), a screen 34% of the frame (71% → 65%). Everything else is within a few images. **Wrong IDs: 0** in 7,496; **code-less images read: 0** of 1,874 (RS tries on them: mean 14.1, max 85; v2 12.3 / 96). v1 compatibility: the v1 set (7,496 images) reads image for image as before, 4025 of 5376 all sizes, 1533 of 1792 at 22 dp, 0 wrong. Median decode 179 ms (v2 150), p95 425 ms (353).

Phase-1 option bench (rebuilt with line cards and line decoys): chat16 90/90, shot18 90/90, photo40 90/90, photo32 10/90 (v2 11/90; the story's code on its backdrop 4/30, v2 3/30); 0 wrong in 1,206 decodes; 0 of 486 code-less or decoy images read. Clean synthetic renders read to ±40° (±50–60°: some; v2 read to ±60°).

**Story code at 28 dp (51, 2026-12-22):** the code on a story's backdrop is 28 dp tall (`StoryCodeHeight`); cards keep 22 dp, and so do poster stories and the mark alone. Screen-photo model, the light Soft story, 30 IDs, 22 dp and 28 dp compared at the same nine camera distances (named by the 22 dp code's height in the frame):

| 22 dp code's height | 16 px | 19 | 22 | 25 | 28 | 32 | 34 | 36 | 40 | all |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 dp | 0 | 21 | 18 | 30 | 30 | 4 | 5 | 27 | 30 | 165/270 = 61% |
| 28 dp | 9 | 30 | 24 | 30 | 30 | 11 | 8 | 29 | 30 | 201/270 = 74% |

0 wrong. The low photo32 number is a dip at one distance (32–34), not a size limit: both sizes read there far worse than from farther away, which looks like the model's screen moiré (not isolated). 28 dp mostly buys distance; it does not remove the dip.

Speed and the scanner (JVM on the Mac, one thread, the 1,512 simulated 1080 × 1440 screen-photo frames): a scanner frame (middle band, FRAME) reads **756 of 1,134** coded frames on its own (v2: 836) in **27 ms median / 43 ms p90**, 41 / 52 ms without a code (v2: 17 / 34, 34 / 43); a still (whole frame) 272 / 381 ms median with / without a code (v2: 208 / 293). FRAME with 5 candidates instead of 3 reads 775 (p90 57 ms), with the finer still-image stride 779 (median 47 ms); not changed.

### The mark 1.2× larger (2026-12-22)

51: the mark beside the code should be slightly larger. Only the mark's box grew (44 → 52.8 units, still centred on the dots' height, so it runs from y −4.4 to 48.4 with the ink at 1.3–42.8); the dots keep their size, pitch and pattern and move right by 8.7. The code is 211.7 × 44 (was 203 × 44): ≈ 106 dp wide on a card (22 dp), ≈ 135 dp on a story (28 dp). `ShareMark` alone (posters without a code) is drawn at the same size. Compared 1.12× (still shorter than the dots), 1.2× (exactly as tall: 41.5 units of ink against 42) and 1.3× (taller than the dots, 45). The format is changed in place, because no build prints a v2 code yet: Android build 53 has the drawing code, but nothing outside tests gives it an ID (`LocalShareTideCode`), and nothing calls the reader. A v2 code rendered before this change is not supported.

In the reader, the template window, the mark's centre, the region it samples, the dot field and the grow order follow the new geometry. No threshold, gate or RS budget changed. The window's right edge stops just short of the first dots; a proportional one touched them and lost some large clean codes.

Same 45 pipelines, IDs and cards, 7,496 images, whole-image decode. "Before" is measured again on main, with the story's code at 28 dp, so it is higher than the 22 dp table above.

| Family | before | **1.2×** |
|---|---|---|
| chat | 1764/1764 = 100% | 1764/1764 = 100% |
| shot | 978/1008 = 97.0% | 1000/1008 = 99.2% |
| photo | 362/378 = 95.8% | 370/378 = 97.9% |
| print | 451/456 = 98.9% | 451/456 = 98.9% |
| sweep-chat | 1256/1260 = 99.7% | 1260/1260 = 100% |
| sweep-photo | 478/756 = 63.2% | 490/756 = 64.8% |
| **all** | 5289/5622 = 94.1% | 5335/5622 = 94.9% |

**Wrong IDs: 0** in 7,496, before and after; **code-less images read: 0** of 1,874 (RS tries on them: mean 12.7, max 80; before 14.0 / 85). Most of the gain is where the line drawing had lost: the 360 px chat bubble screenshotted and re-sent (96 → 118 of 126) and the hard screen photo (110 → 118 of 126). One pipeline is lower, by one image: a screen 85% of the frame (125 → 124 of 126). The v1 set reads image for image as before (4025 of 5376, 0 wrong), and no v2 card reads as v1 or v1 card as v2.

Phase-1 option bench (story at 28 dp): chat16 90/90 and shot18 90/90 both; photo32 36 → 37 of 90; photo40 70 → 74 of 90; 0 wrong, 0 of 420 code-less or decoy images read. Story code at the nine camera distances above: 201 → 199 of 270, 0 wrong. That is no change: the dip at 32–34 is still there (11, 8 → 11, 6 of 30).

Clean synthetic renders still read at every angle to ±30°. Beyond that it is mixed (8 IDs an angle): 40° 8 → 7, 50° 5–6 → 3–6, 60° 0–5 → 5–8.

Speed on the 1,512 simulated screen-photo frames (JVM on the Mac, CPU time of one thread, because the machine was busy; not comparable with the wall times above): a scanner frame reads **803 of 1,134** (before 761) in 26 ms median / 41 ms p90, 42 / 54 ms without a code (before 31 / 45, 45 / 58); a still 219 / 371 ms median with / without a code (before 295 / 432).

(iOS printed no code then and drew the mark at the old size; it does both as Android since 2027-01-01, "On iOS".)

## Summary

- **The 40-bit ID fits.** It needs 75 binary dots plus the two rings and a lead dot. The PDF's 46 ternary slots can't hold 40 bits with real error correction.
- **It reads reliably once the code is ≥ 18 px tall in the image being decoded.** At 16 px it reads 88–100% of the time; at ≤ 14 px it never reads.
- **On real share cards (2026-12-21):** after three reader fixes, every chat-app re-encode and screenshot path reads 100% once the code is **≥ 16 px** (files) / **≥ 18 px** (screenshots), across all 5 tones × light/dark × 5 cover palettes. **Photos of a screen or a print need ≥ ~32 px** in a 1080 × 1440 frame. 0 wrong IDs in 7,496 decodes.
- **The PDF's share chain reads 100%.** That chain is a 1000 px card (code 44 px) → 1080 px phone screenshot → re-shared at 50%, which leaves the code ≈ 24 px tall.
- **No wrong ID was ever accepted:** 0 in ~4,300 degraded decodes, 400 code-less cards and 200 decoys.
- The code is ~11% wider than in the PDF: **196 × 44** (design units = px on the PDF's 1000 px card), against 172–176 × 44.
- Not proven: real camera photos (the photo path is simulated), real share apps themselves (their resize/quality settings were reproduced with real codecs), decode speed on a phone.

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
3. Each ring pair with the right size and spacing gives a similarity transform (the best 48 pairs are tried; 12 before the real-image test). The fit then **grows leftwards from the rings** (match the nearby slots to dots → refit affine → homography → reach further), which follows tilt and perspective.
4. Gates before RS: the lead dot sits where the fit puts it; the whole code is inside the image; at least 12 dots sit on slots.
5. Each slot centre is sampled, and dot vs paper is decided by one global split, then refined against nearby slots' dot and paper levels (handles gradients and busy covers). Then 116 **gap points** between the slots are sampled: if more than 40% look like ink, the candidate is text or texture, not a code (added 2026-12-21).
6. RS decode: errors only; then the 2, then the 4 least-confident symbols erased. (v2, 2026-12-21: v1 is errors only now; see the v2 section.)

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
- In the app, two more things cut the risk further: the camera can require the same ID in 2 frames, and a wrong ID mostly says nothing: 15 of 16 have a reserved kind ([what the ID means](#what-the-id-means-2026-12-31)).

**What the bench says**
- Where the code is located, the dot reads are nearly perfect (RS fixes ~0 symbols in every non-damage condition). Failures are all-or-nothing localisation failures at small sizes or heavy blur. RS earns its keep against physical damage (1–2 symbols fixed on average).
- **Weak spot:** a line along a row of dots (a scratch, a fold) cuts many symbols at once, because each symbol is a vertical band of 5 slots. If printed cards matter, options are RS(16, 8) (t = 3, 80 slots) or a symbol layout that mixes rows and columns.
- Decode time on the JVM (MacBook) is 2–13 ms for a 1000 × 260 image, up to ~45 ms when damage forces erasure attempts.

### What the sizes mean

- On the PDF's card (1000 px wide, code 44 px = 4.4% of the width), one 50% re-share of a full-width phone screenshot is fine (24 px). **Two re-shares are not** (12 px).
- The app's real card is 360 dp wide, with a 22 dp foot row (mark + "Yoin"). If the code matches the foot row's height, it is **6.1%** of the card width. That gives ≈ 33 px after one re-share and ≈ 16 px (marginal) after two.
- Rule of thumb: the code must be ≥ 18 px tall, i.e. ≥ ~80 px wide (196/44 × 18), in whatever image the decoder sees. In a 1280 px wide camera frame that is ~6% of the frame width.

## Real-image test (2026-12-21)

Owner-approved step 2: real share cards, real codecs and reproducible real-world pipelines instead of the synthetic strip. Everything runs on the Mac; nothing was sent through the actual apps and no device was used.

### Setup

- **Cards: the app's own export.** A test-only render (`app/src/test/.../TideCodeCardRenders.kt`, Robolectric native graphics, the same `ShareImage` + `recordForExport` path the share sheet saves) exported 42 share images:
  - Note (`NoteBig`) and About (`AboutQuote`) cards in all 5 tones (Soft, Mist, Paper, Vivid, Deep) × light / dark, default palette (20);
  - Note cards in all 5 tones on three more cover palettes (yellow, blue, pink with Chinese text) (15);
  - Chinese lyrics cards (`LyricsClassic`), orange palette, Soft / Deep / Vivid (3);
  - About (`AboutReceipt`) and Note stories, 1080 × 1920, light / dark (4).
  Cards export 1440 px wide (360 dp × 4), 1140–2318 px tall.
- **The code** is drawn into each export by Android's Canvas (anti-aliased circles and stroked rings) right after "Yoin" (13 design units of gap), centred on the foot row, at **22 dp** (the mark's size: 88 px on a card), **16 dp** (64 px) and **12 dp** (48 px); on a story 66 / 48 / 36 px. Each image also goes through every pipeline without a code. 168 source images.
- **Pipelines** (`scripts/tidecode/real_pipelines.py`: numpy, Pillow 13 with libjpeg-turbo and libwebp 1.6, ffmpeg 8.1): 45 pipelines, **7,496 images**. The app settings are approximations of each app's reported defaults (hence "-like"), not the apps themselves.
  - **Chat apps:** resize to a long edge (or width), JPEG 4:2:0 / WebP at that app's quality; 1–3 generations; two encoders (libjpeg-turbo, ffmpeg's mjpeg + swscale).
  - **Screenshots:** the card shown full-screen in a phone viewer (1080 × 2400, or an iPhone's 1179 × 2556) or as a chat-bubble thumbnail (540 / 360 px wide), screenshotted as PNG, then sent on.
  - **Photo of a phone screen:** the viewer screenshot lit up on an RGB-stripe subpixel grid, seen by a pinhole camera at an angle (perspective, rotation), 2 × 2 supersampled; lens blur, optional motion blur and glare, vignetting, Bayer RGGB mosaic with shot and read noise, bilinear demosaic, white-balance error, tone curve, an ISP's noise reduction, sharpening, JPEG q90 (q80 hard). The frame is 1080 × 1440 (a scan-sized analysis frame). The colour moiré of a real screen photo comes out of the subpixel sampling by itself.
  - **Print:** the card printed 90 mm wide at 600 dpi: CMYK separation, either a 150 lpi offset halftone (rotated screens) or a stochastic inkjet screen, dot gain, off-white paper with texture; then scanned at 300 dpi or photographed under uneven light (same camera model).
- **Decoding:** `TideRealImageTest` reads each output as the receiving app would get it (JPEG / WebP / PNG), converts it to BT.601 luma and decodes the **whole image**: the reader has to find the code on the card by itself.

### Results

After the reader fixes below; "before" is the reader as committed on 2026-12-19, on the same images. Each row: 120 images with a code (Note stories excluded, see failures) and 42 without (38 for prints).

| Pipeline | Code height px, median (range) | Read before | Read after | Wrong ID, each run |
|---|---|---|---|---|
| WeChat-like: long edge 1280, JPEG q75 | 57 (24–78) | 100% | **100%** | 0 in 162 |
| Telegram-like: 1280 (Lanczos), q87 | 57 (24–78) | 100% | **100%** | 0 in 162 |
| WhatsApp-like: 1600, q70 | 64 (30–88) | 100% | **100%** | 0 in 162 |
| Instagram-like: width 1080, q80 | 48 (36–66) | 100% | **100%** | 0 in 162 |
| LINE-like: 1280 via ffmpeg (swscale bicubic + mjpeg -q:v 4) | 57 (24–78) | 100% | **100%** | 0 in 162 |
| X timeline "small": 680, q85 | 30 (13–42) | 87% | **98%** | 0 in 162 |
| WebP: 1080, q75 (libwebp) | 48 (20–66) | 100% | **100%** | 0 in 162 |
| Data saver: 720 (bilinear), q60 | 32 (14–44) | 88% | **98%** | 0 in 162 |
| Thumbnail / link preview: 480, q70 | 21 (9–29) | 57% | **85%** | 0 in 162 |
| WeChat-like, forwarded 3× (q75 each) | 57 (24–78) | 100% | **100%** | 0 in 162 |
| Telegram → WeChat → LINE (3 apps, 3 encoders) | 48 (20–66) | 100% | **100%** | 0 in 162 |
| 720 q70 twice through ffmpeg | 32 (14–44) | 90% | **98%** | 0 in 162 |
| WebP q75, then JPEG q75 | 48 (20–66) | 100% | **100%** | 0 in 162 |
| q50 three times, 1280 → 1080 → 960 | 43 (18–59) | 98% | **100%** | 0 in 162 |
| Phone viewer (1080×2400) screenshot, PNG | 48 (36–66) | 100% | **100%** | 0 in 162 |
| … then sent WeChat-like (1280 q75) | 26 (19–35) | 98% | **100%** | 0 in 162 |
| iPhone viewer (1179×2556) screenshot → Telegram-like | 26 (20–36) | 100% | **100%** | 0 in 162 |
| Screenshot cropped to the card, shrunk 50 %, q75 | 24 (18–33) | 79% | **100%** | 0 in 162 |
| Screenshot → WeChat → screenshot again → WeChat | 22 (16–30) | 63% | **92%** | 0 in 162 |
| Chat bubble 540 px wide, screenshot → WeChat-like | 13 (10–18) | 32% | **33%** | 0 in 162 |
| Chat bubble 360 px wide (WeChat-size thumbnail), screenshot PNG | 16 (12–22) | 52% | **67%** | 0 in 162 |
| … then sent WeChat-like | 9 (6–12) | 0% | **0%** | 0 in 162 |
| Photo of the phone screen: 60 % of a 1080×1440 frame, tilt ≤10°/8°, rot ≤5° | 29 (21–40) | 77% | **82%** | 0 in 162 |
| Photo of the screen: 45 %, tilt ≤28°/20°, rot ≤12°, motion 2 px, low light, glare | 21 (14–30) | 2% | **2%** | 0 in 162 |
| Mild screen photo, then sent WeChat-like | 26 (19–35) | 75% | **83%** | 0 in 162 |
| Printed 90 mm wide (CMYK 150 lpi offset), scanned 300 dpi, q90 | 47 (35–65) | 100% | **100%** | 0 in 152 |
| Offset print, photographed (55 % of frame, mild) | 26 (20–36) | 79% | **87%** | 0 in 152 |
| Inkjet (stochastic 600 dpi) print, photographed (mild) | 26 (20–36) | 73% | **78%** | 0 in 152 |
| Offset print, photographed (hard) | 21 (15–30) | 2% | **2%** | 0 in 152 |

**Minimum code height** (in the decoded image; pipelines that degrade alike pooled):

| Pipelines | 14–15 px | 16–17 px | 18–19 px | 20–23 px | 24–31 px | ≥ 32 px | Reads 100% from |
|---|---|---|---|---|---|---|---|
| Chat apps (re-encode / resize, all qualities and generations) | 26% | 100% | 100% | 100% | 100% | 100% | **16 px** (before the fixes: 24 px) |
| Screenshots (viewer, chat bubble) | – | 92% | 100% | 100% | 100% | 100% | **18 px** (before: 22 px) |
| Photo of a screen, mild | 0% | 0% | 58% | 34% | 87% | 100% | **≈ 32 px** |
| Photo of a print, mild | – | – | 49% | – | 99% | 100% | **≈ 32 px** (99% from 24 px) |
| Print scanned at 300 dpi | – | – | – | – | – | 100% | all sizes tested (≥ 35 px) |
| Photo, hard (tilt ≤ 28°, motion blur 2 px, low light, glare) | 0% | 0% | 0% | 0% | 5% | – | not reached (≤ 30 px tested) |

**By code size on the card** (card format; median code height in the decoded image in brackets):

| Pipeline | 22 dp | 16 dp | 12 dp |
|---|---|---|---|
| Every chat-app path above down to a 680 px long edge (13 rows) | 100% (42–88 px) | 100% (30–64 px) | 100% (23–48 px) |
| Thumbnail / link preview, 480 px | 100% (29 px) | 89% (21 px) | 74% (16 px) |
| Viewer screenshot → WeChat → screenshot → WeChat | 100% (30 px) | 100% (22 px) | 76% (16 px) |
| Chat bubble 540 px, screenshot → WeChat | 100% (18 px) | 0% (13 px) | 0% (10 px) |
| Chat bubble 360 px, screenshot → WeChat | 0% (12 px) | 0% (9 px) | 0% (6 px) |
| Photo of the screen (60% of the frame) | 100% (39 px) | 100% (29 px) | 47% (22 px) |
| Photo of the screen (45% of the frame) | 50% (30 px) | 3% (22 px) | 0% (16 px) |
| Photo of an offset / inkjet print (mild) | 100% / 100% (36 px) | 100% / 97% (26 px) | 61% / 37% (20 px) |

**Colour:** no tone, theme or palette reads worse than another. With the code ≥ 18 px in chat and screenshot pipelines, all 5 tones × light / dark × 5 palettes read 100%; photo failures spread evenly over the tones. Every tone pairs its colours by Material tone (luminance), so the luma the reader sees always has the contrast; a hue-only pairing would not.

**False reads: 0 wrong IDs in 7,496 decodes** (5,622 with a code, 1,874 without), before and after the fixes.

<details><summary>Size sweeps (one pipeline, the size knob turned)</summary>

| Size sweep | Code px median (range) | before | after |
|---|---|---|---|
|chat: long edge 1280, q75 | 57 (24–78) | 100% | **100%** |
|chat: long edge 1080, q75 | 48 (20–66) | 100% | **100%** |
|chat: long edge 900, q75 | 40 (17–55) | 94% | **100%** |
|chat: long edge 760, q75 | 34 (14–46) | 89% | **98%** |
|chat: long edge 640, q75 | 28 (12–39) | 88% | **90%** |
|chat: long edge 540, q75 | 24 (10–33) | 82% | **88%** |
|chat: long edge 460, q75 | 20 (9–28) | 57% | **68%** |
|chat: long edge 400, q75 | 18 (8–24) | 41% | **55%** |
|chat: long edge 340, q75 | 15 (6–21) | 28% | **28%** |
|chat: long edge 280, q75 | 12 (5–17) | 23% | **23%** |
|screen photo: screen = 85 % of frame width | 41 (30–56) | 98% | **98%** |
|screen photo: screen = 60 % of frame width | 29 (21–40) | 78% | **82%** |
|screen photo: screen = 45 % of frame width | 22 (16–30) | 17% | **18%** |
|screen photo: screen = 34 % of frame width | 16 (12–22) | 14% | **14%** |
|screen photo: screen = 26 % of frame width | 12 (9–17) | 0% | **0%** |
|screen photo: screen = 18 % of frame width | 9 (6–12) | 0% | **0%** |

The chat sweep's long edge applies to cards of different heights (1140–2318 px), so one long edge gives several code heights; the height table above is the precise view.
</details>

### What fails, and why

1. **Text-heavy cards hid the code's rings (fixed).** Letter counters ("o", "e", 口…) are ring candidates too: a full card has dozens, up to ~110. The reader tried only the 12 best ring pairs, and once the code is small its rings lose their centre dots, so letters outranked them. The code's pair ranked 12th–40th in the failures checked. This was the main reason real cards needed 24 px where the synthetic strip needed 18.
2. **Too small to resolve (a size limit, not a bug).** Below ~16 px (files) the rings' holes close up. That is what fails in chat-bubble screenshots (a WeChat-size 360 px thumbnail leaves the code 6–12 px), 480 px link previews of the 12 dp code, and the 280–400 px sweep points. A recipient has to open the image; a screenshot of the chat list will not scan.
3. **Photos need about twice the pixels.** Lens blur, the screen's colour moiré (the RGB-stripe subpixels alias against the sensor and break thin ring strokes in luma), Bayer demosaicing, noise reduction and sharpening together close the rings at 20–24 px, where a file still reads. The moiré also makes results jump with distance: 29 px reads 100% at 60% of the frame but 30 px reads 50% at 45%. Rule: **≥ 32 px in the analysis frame**, i.e. on a 1080 px wide frame the phone screen must fill ~85% of the width for a 22 dp code; the scanner should analyse a larger frame or a full-resolution centre crop. A softer extra pass (σ ≈ 1 px) was tried and read only 9 more of 5,622 images, so it was dropped.
4. **Hard photos fail** (2%): 28° tilt + 2 px motion blur + low light + glare at 14–30 px. The dots smear into each other before the reader can locate them. Bigger codes or steadier frames, not a decoder tweak.
5. **Layout: the code doesn't fit the Note story's foot.** On a Note story the card is zoomed and "Written July 19, 2026" starts ~490 px from the left, but the code ends at 590–735 px: it overlaps the date at all three sizes (157 / 246 still read, 0 wrong). On every card the 22 dp code ends at 740 px of the 1440 px export and the sign starts at ≥ 900 px (the About story: 627 vs 768), so it fits. The card UI will need the sign to move or wrap on stories, or the code on its own row.
6. **Quiet zone:** the 13-unit gap after "Yoin" and the card's own padding were enough; no failure traced back to neighbouring ink.

### Fixes (reader only; code format unchanged)

All in `TideReader`, with unit tests in `TideReaderRobustnessTest`:

- **Try the best 48 ring pairs instead of 12.** In the failures traced, 17–47 pairs passed the size / spacing filter and the code's own pair ranked at most 40th. Test: 30 crisp ◎◎ decoy pairs ahead of a 20 px code; the code must read and be found past rank 12.
- **A spatial index for dot candidates** (a coarse grid for the image, a slot-sized grid per hypothesis). Each hypothesis used to scan every blob and darkness peak in the image. Decode time on images with no code: chat-sized **342 → 68 ms** median (p90 668 → 143), photos **725 → 150 ms** (p90 2,400 → 245 ms). Codes that read: 25 → 17 ms, 54 → 31 ms. (JVM on the Mac, 4 threads.)
- **A gap gate before RS:** 116 design points between the slots, ≥ 1.7 units from any dot, must not be more than 40% ink. Trying 4× more ring pairs would also hand RS 4× more garbage; with the gate, garbage candidates reaching RS on the 1,874 code-less images went from 28,040 (48 pairs, no gate) to 8,805, and on the code-less photos below the old reader's count (4,527 vs 4,900). It turns away 5 of 4,187 real reads, all 19–20 px photos at the edge of reading anyway. Test: a code with ink scattered in its gaps reads as nothing, and no candidate reaches RS.

The synthetic bench (`TideCodeHarnessTest`, 100 IDs per row) gives identical rates to the 2026-12-19 table and runs 25% faster.

### Caveats

- No real app was used: the resize / quality / encoder choices follow each app's reported behaviour, which changes over time and by network.
- The camera is a model. Real phones add autofocus misses, rolling shutter, HDR merging and their own ISP; screen brightness, the subpixel layout (OLED PenTile vs RGB stripe) and the distance all move the moiré. A real-device check is still needed (step 3 below).
- One app default palette per run; other palettes only on light Note cards. Hue-only contrast was not needed by any tone.

### Contact sheets

In `build/tidecode-real/` (not committed; regenerate with the commands under [Run it](#run-it)):
- `sheet-chat.png`, `sheet-shot.png`, `sheet-photo.png`, `sheet-print.png`, `sheet-sweep-chat.png`, `sheet-sweep-photo.png`: per pipeline, crops around the code in the decoded image (misses first, then Vivid, dark, tinted, the smallest), with where the reader found the code outlined in magenta;
- `sheet-photo-print-whole.png`: whole decoded frames for the photo and print pipelines;
- `*-before.png`, `results-before.md`: the same with the reader of 2026-12-19; `results.md`: the full tables.

## Not proven yet

- **Real camera photos:** focus, motion blur, screen moiré, auto-exposure, glare on glossy prints, rolling shutter. The real-image test simulates them (a camera model over a subpixel screen and halftone prints); no real photo has been decoded yet.
- **Real share apps:** their settings were reproduced with real codecs (libjpeg-turbo, ffmpeg, libwebp), not by sending through the apps. HEIF re-encodes were not tried.
- **Printed cards:** a scan at 300 dpi reads 100%; photos of prints were simulated (offset halftone, inkjet), matte paper only, no gloss glare.
- **The scan pipeline on a device:** CameraX frames (the Y plane can go straight in as `TideGray`), cropping and downscaling a 1080p frame, and multi-frame confirmation. Its speed is known now ("On a Pixel Tablet"), not its reading of a real card.
- **The real card:** tested on 42 real exports (3 of the 10 layouts, 5 tones, 5 palettes). All ten layouts were read later ("Every layout with a real number"); real cover art remains.
- **Looks:** 51 hasn't seen it. The rings, the lead dot and the lattice were chosen for reliability. Cosmetic dot-size variation could come back if the smallest dot stays ≥ ~5.8 units.
- No version field. The mask and RS constants define "v1"; a future version should change the mask so old decoders fail cleanly.

## Recommended next step

The simulated real-image test holds for files and screenshots. Before the card UI:

1. **Size:** keep the code at the foot row's **22 dp**. It is the only size that survives every chat path tested, including a 480 px preview, and that photographs at 60% of the frame. 16 dp reads in files but needs the scanner to fill more of the frame; 12 dp fails photos.
2. **Real photos:** the pipeline from the test can take real images as they are. Send the exported cards (`build/tidecode-real/cards/*--h22--*.png`) through WeChat, LINE and X once, take screenshots, and photograph screens and prints with the Pixel Tablet and a phone; drop them into `out/` with an `index.csv` row each and run `TideRealImageTest`. This checks the camera model's ≈ 32 px rule.
3. **Scanner design:** analyse a ≥ 1440 px frame (or a full-resolution centre crop) so the code clears 32 px at a comfortable distance; measure decode time on a phone (the JVM now takes ~70–150 ms on a whole code-less frame).
4. **Layout:** decide where the code goes on stories whose foot has a long sign.

(Done since: the card UI, and the codes' meaning without a server.)

## Run it

```
# smoke tests (always on; a few seconds)
./gradlew :shared:jvmTest --tests 'com.gpo.yoin.shared.tidecode.*'
# full bench → results.md, tidecode_degraded.png, tidecode_design.png (default 60 IDs/row, ~2 min)
./gradlew :shared:jvmTest --tests '*TideCodeHarnessTest*' -Pyoin.tidecodeReport=$PWD/build/tidecode [-Pyoin.tidecodeTrials=100]

# real-image test (≈ 20 min in all, 1.5 GB in build/tidecode-real)
# 1. real share exports with codes (Robolectric, ~2 min) → build/tidecode-real/cards/
#    (--rerun: the variables are not task inputs, so without it Gradle may answer from its cache and write nothing)
YOIN_TIDECODE_CARD_DIR=$PWD/build/tidecode-real/cards ./gradlew :app:testDebugUnitTest --tests '*TideCodeCardRenders*' --rerun
# 2. pipelines (numpy + Pillow + ffmpeg, ~10 min on 4 processes) → out/<pipeline>/…, out/index.csv
python3 -I scripts/tidecode/real_pipelines.py build/tidecode-real --jobs 4
# 3. decode everything (~6 min on 4 threads) → out/results.csv
./gradlew :shared:jvmTest --tests '*TideRealImageTest*' --rerun -Pyoin.tidecodeReal=$PWD/build/tidecode-real -Pyoin.tidecodeThreads=4
# 4. tables + contact sheets → results.md, sheet-*.png
python3 -I scripts/tidecode/real_report.py build/tidecode-real
# v2 renders: the cards print the code themselves (3 IDs a case; YOIN_TIDECODE_IDS changes it)
YOIN_TIDECODE_CARD_DIR=$PWD/build/tidecode-real-v2/cards ./gradlew :app:testDebugUnitTest --tests '*TideCodeCardRenders*' --rerun
# what shared cards really carry: two traditional songs with their own numbers, on every layout
YOIN_TIDECODE_SET=songs YOIN_TIDECODE_CARD_DIR=$PWD/build/tidecode-songs/cards ./gradlew :app:testDebugUnitTest --tests '*TideCodeCardRenders*' --rerun
# a reader trace for given images
./gradlew :shared:jvmTest --tests '*TideRealImageTest.traceImages*' --rerun -i -Pyoin.tidecodeTrace=<image>[,<image>…]
```
