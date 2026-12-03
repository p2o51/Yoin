# Share elsewhere (long-press Share)

Android first (2026-12-02, branch `claude/share-elsewhere`). Interaction spec: Carbon's prototype, approved by the
owner ("长按分享跨平台链接（用户视角交互原型）", five scenarios); visual design: the app-tiles direction (owner 2026-12-02, see "Visual design"). Builds on [Open in Yoin](open-in-yoin.md) (the service list, link parsing and the
per-service readers).

## What it does

A tap on Share is unchanged: it sends the current service's link. **Holding** Share opens a sheet that finds the
same song (album, artist) on the other music services, so the listener can send a friend a link that opens in the
friend's own app, or one link for a group chat.

| Entry | Hold opens |
| --- | --- |
| Track menu (any song's long-press sheet, Now Playing's cover menu): Share in the top row, or the Share row when the row folds | the song |
| Album page, bottom bar Share (Activity and wide-window column) | the album (song.link's album.link page) |
| Artist page, bottom bar Share | the artist (no song.link) |
| Playlist pages, lyric / note image shares | nothing new: a private playlist has no counterpart elsewhere, and those Shares make a picture |

The hold is `Modifier.alsoOnLongPress` (`ui/component/LongPressAlso.kt`): past the long-press timeout it runs and
consumes the rest of the gesture, so the button's own tap never fires; TalkBack gets it as the long-click action
("Share from another app").

## The panel

`ShareElsewhereActivity`: a modal sheet in a see-through window of its own (it rises over any page and outlives the
track menu that opened it). Back and a drag down close it the M3 way; the Activity finishes with the sheet.
Layout: **compact app tiles** (owner 2026-12-02: direction C as first drawn; A list and B cards were removed).

From the top:

1. **The reference** — the item being shared: cover (round for an artist), title, artist / album, length in tabular
   figures. **A tap turns it into the search field** (no keyboard until then); no rewrite chips.
2. **song.link's banner** — full width, the panel's one tinted card: "通用链接", "每位朋友都用自己的 App 打开",
   song.link / album.link and how many apps it covers; two icon buttons, 查看 (outlined) and 分享 (filled).
3. **Tiles** — two columns on a phone (more on wide windows): the services that found something, then the ones
   still searching, the failed and the empty. A tile: the service's mark top-left with two icon buttons on its
   centre line top-right (搜索 outlined: re-pick; 分享 filled: sends what the tile shows), the service's name, then
   the match: a small cover beside its title (up to two lines) and the meta line (song: length; album: year and
   track count) with **同版 / Same recording** for an ISRC match or **不同版本 / Other version** (muted accent) when
   the titles name different versions, then "其余 N 条" (opens the re-pick). A faint wash of the service's colour
   once it has a match. Failed: 搜索 + 重试; empty: 搜索 only. Holding a tile: Copy link / Open in browser.
4. **Search in the app** — services Yoin can't search and song.link didn't pair, as rows ("在 TIDAL 中搜索").
5. **Nothing found** — no tiles; a short line, "Share title and artist only", "Tap the song above to search other
   words", and which services had nothing.

**Alignment**: one 16 dp inset for everything; the mark, the name, the cover and "其余 N 条" share one left edge;
the buttons sit on the mark's centre line. Tiles in a row take the taller one's height (the slack goes between the
name and the match, and the "其余" line keeps its room), so the matches of a row sit at one height.
`LocalTileKeylines` draws these lines in the review render (`tiles-*-keylines.png`). The panel says "NetEase Music"
so no name is cut.

**Service logos**: the services' own logos from Simple Icons (CC0; NOTICE) — Spotify, Apple Music, TIDAL, LINE,
NetEase Cloud Music, Deezer — as single-colour vector drawables (`res/drawable/ic_service_*.xml`, `ui/brand/ServiceLogos.kt`,
shared with Smart assist's Music links list later), tinted with the brand colour pulled toward the theme's ink for
contrast (TIDAL's black mark takes the ink). Simple Icons has no Amazon Music, Qobuz or QQ Music: those keep a
monogram.

**The sheet's top**: the panel draws its own handle (M3's size and colour) inside its content and steps it down by
the part of the status bar the sheet's top has slid under (`sheetTopClearancePx`, following the drag), so at full
height nothing sits under the status bar. The corners stay rounded at full height, as on every Yoin sheet. The tiles
scroll inside M3's sheet nested scroll: a drag scrolls the tiles first and moves the sheet once they are at the top.

**分享** sends `title — artist\nlink` for what the tile shows (song.link's sends the subject's title). **搜索** opens
the re-pick: a second sheet with the service's search field (prefilled with title + artist) and its candidates; a
search runs on that service alone, a tap puts the result on the tile.

## Friends' music apps (Magic sharing, 0.6.4)

The listener tells Yoin which apps their friends listen on; holding Share puts those tiles first, in the order
picked (song.link's banner stays on top). Nothing picked: the panel's own order. Stored on this device
(`FriendsAppsStore`, `yoin_open_in`).

- **Settings › Smart assist › 魔法链接与魔法分享 / Magic links & sharing** (renamed from 魔法链接): a section
  「朋友常用的音乐 App / Your friends' music apps」, one row per app with its logo; a tap picks it (its place in
  the order shows on the row) or lets it go.
- **Landing**: a step after the screen corners. The mascot asks 「你朋友一般用什么软件听歌？ / What do your friends
  listen on?」; the window shows 魔法链接与魔法分享 in its two directions: **收到链接 / Links you get** (a friend's
  Spotify, Apple Music, QQ 音乐, 网易云, TIDAL… link plays in Yoin: copy it and open Yoin, or 「在 Yoin 中打开」 in
  the share menu; a picture of a chat link turning into Yoin's card) and **发出链接 / Links you send** (hold Share;
  the held-Share picture), with the friends' apps chips under the second. 下一步 saves; 跳过 leaves it empty.
- **After the update**: a listener who finished the landing on an earlier version, has no friends' apps and was
  never asked sees the same two directions once as a page of its own (新功能 · 魔法链接与魔法分享, the question
  above the chips) on the next open. 完成 saves, 跳过 /
  back dismisses; either way it never comes back (`shouldAskFriendsApps`). A first run answers (or skips) it in
  the landing and never sees the page; picking in Settings first also stops it.

## Which services resolve how

| Service | How Yoin finds it | Notes |
| --- | --- | --- |
| Apple Music | Catalog search API with Yoin's developer token only (no Music User Token), in the device's region; a song with an ISRC is also looked up by ISRC | storefront = device region (`Locale.country`) |
| Spotify | the active Spotify account's search; without one, song.link's link | Spotify has no public search |
| QQ 音乐 | `c.y.qq.com/soso/fcgi-bin/client_search_cp` (songs t=0, albums t=8, singers t=9) | unofficial, no login |
| 网易云音乐 | `music.163.com/api/cloudsearch/pc` (1 / 10 / 100) | unofficial, no login; `search/get/web` answers encrypted |
| Deezer (0.6.4) | public API `api.deezer.com/search` (a song first with `artist:"…" track:"…"`, then plain words), `/search/album`, `/search/artist`; the share link is the result's `link` | no key; songs carry their ISRC (同版 / 不同版本 as elsewhere); about 50 requests / 5 s, an `error` code 4 reads as rate-limited; song.link also lists Deezer |
| TIDAL, Amazon Music | song.link's link, read through Open in Yoin's `MusicLinkResolver` for its own cover / title | else "Search on …" |
| Qobuz, LINE MUSIC | "Search on …" (song.link doesn't list them) | |

**song.link (Odesli).** The public API (`api.song.link/v1-alpha.1/links`) answers **401
`PUBLIC_API_ACCESS_DEPRECATED`** without a key since late 2026. `OdesliHttpClient` still tries it first, retires it
for the process on 401/403, then reads song.link's own page for the link (`song.link/<url>`), whose server-rendered
`__NEXT_DATA__` lists the same per-platform links (bounded read, no cookie, generic UA). If that read fails, a
Spotify / Apple Music subject still gets its page URL built offline (`song.link/s/<id>`, `song.link/i/<id>`,
album.link likewise), so the card stays. A server's song (Subsonic / Lyra) has no link: the first same-recording
result on Apple Music or Spotify seeds song.link. Artists never use song.link. 429 → the card is left out.

Timeouts: 10 s per service, 12 s for song.link; failures are per service (Retry).

## Visual design

The owner's note on the prototype's look: no focal point, cluttered ("让用户一眼就能识别出需要点哪里"). Three
directions were rendered (A service list, B service cards, C app tiles; renders kept under
`artifacts/share-elsewhere/design/abc-round1`, B's round in `cards-round2`); the owner chose **C** (2026-12-02), in its compact first form. The tile's one filled button
is the primary action; brand colour shows only on the service badge. Motion: the sheet rises on its spring; tiles
stagger in (45 ms steps, Standard spatial spring for the travel, effects spring for the fade); a tile's skeleton
gives way to its match with a fade and a size spring.

Renders: `ShareElsewhereRenders*` (`YOIN_RENDER_OUT=… ./gradlew :app:testDebugUnitTest --tests '*ShareElsewhereRenders*'`).

## Code

- `data/shareelsewhere/` — models, `ShareElsewhereMatcher`, `ShareElsewhereSearcher` (+ `NetworkShareElsewhereSearcher`),
  `AggregateLinkClient` (+ `OdesliHttpClient`), `ShareElsewhereSession` (the state machine), `LinkServiceSwitches`.
- `ui/shareelsewhere/` — the Activity, launcher (`ShareElsewhere.open`), the tiles (`ShareElsewhereTiles.kt`), the re-pick sheet (`ShareElsewhereRepick.kt`) and shared parts.

## Platform gaps

iOS / iPadOS / macOS (2026-12-03, parity of #438): `iosApp/Yoin/ShareElsewhere/` ports the data layer (`ShareElsewhereModels`, `ShareElsewhereMatcher` over the shared `TrackMatcher`, `NetworkShareElsewhereSearcher`, `OdesliHttpClient`, `ShareElsewhereSession`) and the panel (`ShareElsewherePanel`, `ShareElsewhereRepick`, presented by `ShareElsewhereCenter` as a sheet of its own over the root). The matcher, version marks, search words, tile order and song.link's offline page replay this app's golden vectors (`shared/src/commonTest/resources/golden/share-elsewhere.json`, written by `ShareElsewhereGoldenTest`; iOS `ShareElsewhereTests`). Differences: a SwiftUI menu row can't be held, so the album / artist entry is iPad's detail column only, where Share is a round button beside the Play split (as Android's CenteredBar promotes it; iPhone keeps Share in ▾ like Android's compact bar); a hold on a tile is the system context menu; the song's ISRC is read as the panel opens (iOS tracks don't carry it); "Link copied" shows in the panel (iOS has no system confirmation). Groundwork from 2026-12-03: the Simple Icons logos (`Assets.xcassets/ServiceLogos/`, `OpenIn/ServiceLogo.swift`), `FriendsAppsStore` and the per-service switches (`OpenInSettings`). The friends' apps question is in too (parity i3, 2026-12-03): the landing's Friends step right before Ready and the one-time 新功能 page after the update (`ShareElsewhere/FriendsAppsPromptPage.swift`, `FriendsAppsViews.swift`), with the same rules (`FriendsAppsPrompt`, `shouldAskFriendsApps`).
HarmonyOS (2026-12-04, parity h6): `harmony/lib/data/shareelsewhere/` ports the data layer (`share_elsewhere_models.dart`,
`share_elsewhere_matcher.dart` over the Dart `TrackMatcher`, `NetworkShareElsewhereSearcher`, `OdesliHttpClient`,
`ShareElsewhereSession`, `FriendsAppsStore`), held to this app's golden vectors (`share_elsewhere_golden_test.dart` replays
`share-elsewhere.json`), and `harmony/lib/shareelsewhere/` the panel, the re-pick sheet, the friends' apps parts, the landing's step
and the 新功能 page. Differences: **no Spotify search** (HarmonyOS has no Spotify account): Spotify's tile is song.link's link, else
the 「在 Spotify 中搜索」 row; Apple Music is searched only when an Apple Music account on the device names a token service (its
developer token), else it is a song.link / search row like Spotify; the song's ISRC isn't known (HarmonyOS tracks don't carry it), so
同版 comes from the services' own ISRCs only against a subject that has one; the panel is a modal sheet of the app's navigator (no
Activity); 分享 goes through Share Kit; "Link copied" shows in the panel (HarmonyOS confirms no copy). The logos are the same Simple
Icons paths (`harmony/lib/ui/brand/service_logo_paths.dart`, drawn by `ServiceLogo`), also on Settings › Magic links & sharing. The
album / artist entry is the promoted round Share of the centred detail bar, as on Android. Tip: `HomeBubbleTip.magicSharing`.
