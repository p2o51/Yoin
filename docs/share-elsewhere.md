# Share elsewhere (long-press Share)

Android first (2026-12-02, branch `claude/share-elsewhere`). Interaction spec: Carbon's prototype, approved by the
owner ("长按分享跨平台链接（用户视角交互原型）", five scenarios); visual design: the service-cards direction (owner 2026-12-02, see "Visual design"). Builds on [Open in Yoin](open-in-yoin.md) (the service list, link parsing and the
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
Layout: **service cards** (owner 2026-12-02 chose direction B of three; A list and C tiles were removed).

From the top:

1. **The reference** — the item being shared: cover (round for an artist), title, artist / album, length in tabular
   figures. Quieter than the cards. **A tap turns it into the search field** (no keyboard until then); rewrite chips
   were dropped (owner 2026-12-02).
2. **Service chips** — one per service in panel order (song.link first): searching (a small spinner), found, not
   found (dimmed), failed (an error glyph), or search-in-app (a launch glyph). A tap brings that service's card to
   the front; a search-in-app chip opens the service's own search. The chips never reorder, so nothing moves under
   the finger, and a card that is still loading or failed is never hidden.
3. **Cards** — a row that swipes and snaps. **song.link's card first** (the subject's own cover and title, "每位朋友都用
   自己的 App 打开", the apps it covers; QQ 音乐 / 网易云 keep their own cards), then the services that found
   something, then the ones still searching, then the failed and the empty. A card shows its service's best match
   at cover size: its **own** cover (round photo for an artist), full title (Live / 伴奏 / Remaster kept), artist,
   then album and length (album: year and track count; artist: the name). The same ISRC wears the only emphasised
   badge, **同版 / Same recording**; a title naming another version (Remaster/Mix + year, Live, Acoustic, 伴奏,
   TV size, THE FIRST TAKE…) without an ISRC match says **不同版本 / Other version** in the muted accent, and such a
   candidate never leads while a same-version one exists; a length more than 5 s off is drawn in the same accent.
4. **Other versions** — the front card's other candidates, under the row; "换成这个 / Use" puts one on the card.
5. **Search in the app** — services Yoin can't search and song.link didn't pair ("在 TIDAL 中搜索").
6. **Nothing found** — no cards; a short line, "Share title and artist only", "Tap the song above to search
   other words", and which services had nothing.

Every card has **exactly two buttons**:

- **分享 / Share** (filled primary): the system share sheet with `title — artist\nlink` for what the card shows
  (song.link's card sends the subject's title).
- **搜索 / Search** (outlined): re-pick for that service when the match looks wrong — a second sheet with the
  service's search field (prefilled with the words it was searched with, title + artist to begin with) and its
  candidates; a search runs on that service alone, a tap puts the result on the card. song.link's card has
  **查看 / View** here instead (opens the page to check).
- A failed card: 搜索 + 重试 / Retry. An empty card: 搜索 only.
- Holding a card: Copy link / Open in browser (also TalkBack actions).

## Which services resolve how

| Service | How Yoin finds it | Notes |
| --- | --- | --- |
| Apple Music | Catalog search API with Yoin's developer token only (no Music User Token), in the device's region; a song with an ISRC is also looked up by ISRC | storefront = device region (`Locale.country`) |
| Spotify | the active Spotify account's search; without one, song.link's link | Spotify has no public search |
| QQ 音乐 | `c.y.qq.com/soso/fcgi-bin/client_search_cp` (songs t=0, albums t=8, singers t=9) | unofficial, no login |
| 网易云音乐 | `music.163.com/api/cloudsearch/pc` (1 / 10 / 100) | unofficial, no login; `search/get/web` answers encrypted |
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
`artifacts/share-elsewhere/design/abc-round1`); the owner chose **B** (2026-12-02). The card's one filled button
is the primary action; brand colour shows only on the service badge. Motion: the sheet rises on its spring; cards
stagger in (45 ms steps, Standard spatial spring for the travel, effects spring for the fade); a card's skeleton
gives way to its match with a fade and a size spring.

Renders: `ShareElsewhereRenders*` (`YOIN_RENDER_OUT=… ./gradlew :app:testDebugUnitTest --tests '*ShareElsewhereRenders*'`).

## Code

- `data/shareelsewhere/` — models, `ShareElsewhereMatcher`, `ShareElsewhereSearcher` (+ `NetworkShareElsewhereSearcher`),
  `AggregateLinkClient` (+ `OdesliHttpClient`), `ShareElsewhereSession` (the state machine), `LinkServiceSwitches`.
- `ui/shareelsewhere/` — the Activity, launcher (`ShareElsewhere.open`), the cards (`ShareElsewhereCarousel.kt`), the re-pick sheet (`ShareElsewhereRepick.kt`) and shared parts.

## Platform gaps

iOS, macOS and HarmonyOS: not started (logged in [platforms.md](platforms.md)).
