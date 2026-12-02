# Share elsewhere (long-press Share)

Android first (2026-12-02, branch `claude/share-elsewhere`). Interaction spec: Carbon's prototype, approved by the
owner ("长按分享跨平台链接（用户视角交互原型）", five scenarios); visual design: three directions under review
(see "Visual directions"). Builds on [Open in Yoin](open-in-yoin.md) (the service list, link parsing and the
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

From the top:

1. **The reference** — the item being shared: cover, title, artist / album, length in tabular figures. Quieter than
   the candidates (smaller cover, no container). **A tap turns it into the search field** (no keyboard until then,
   no other control on the panel). Rewrite chips were dropped (owner 2026-12-02: "那个改搜xxx也不太需要").
2. **song.link's card** — one page for every app (`song.link` / `album.link`), the panel's one tonal card, pinned
   high: the pick for a group chat. Hidden once the listener edits the search (it names the subject, not new words).
3. **Each service's candidates** — searched at once on open with the subject's bare title and lead artist; each
   fills in as it answers (skeleton until then). Every candidate shows its **own** cover, full title (Live / 伴奏 /
   Remaster kept), artist, album and length. The same ISRC wears the only emphasised badge, **同版 / Same
   recording**; a length more than 5 s off the reference is drawn in the tertiary colour. Nothing is picked for the
   listener: the matcher only orders (same recording, likely, another take, other).
4. **Search in the app** — services Yoin can't search and song.link didn't pair: "Search on TIDAL" rows that open
   the service's own search page.
5. **No results** — services that answered with nothing, on one quiet line at the bottom.
6. **Nothing found** — a short line, "Share title and artist only" (plain text), and "Tap the song above to search
   other words".

Actions, the same in every direction:

- **Primary — tap the row (or its Share disc / button)**: the system share sheet with `title — artist\nlink`
  (the candidate's own title and artist; song.link's card sends the subject's).
- **Secondary — hold the row**: Copy link (the clean URL) / Open in browser (to check). Also TalkBack custom
  actions. Not drawn on the row, so a row shows one action.
- A failed service has its own Retry; a 429 says "Busy, try again".

Which services: those on in Settings › Smart assist › Music links (`LinkServiceSwitches`; today it reads the
`disabled_link_services` set the Smart assist page keeps in `yoin_open_in`, all on by default), less the subject's
own service.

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

## Visual directions (owner review)

The owner's note on the prototype's look: no focal point, cluttered; "让用户一眼就能识别出需要点哪里". Three
directions share the data layer and interaction spec (`ShareElsewhereVariant`); debug builds switch with
`adb shell setprop debug.yoin.share_variant list|carousel|tiles`. Default: **A**.

- **A — Service list**: a section per service (badge + name, "N more" toggle); the best match is a hero row (56 dp
  cover, title large, artist, one quiet verification line) with the panel's one primary affordance, a filled
  primary Share disc.
- **B — Service cards**: one tall card per service in a snapping row, cover at 200 dp and a full-width Share
  button; the card at the start of the row lists its other versions underneath.
- **C — App tiles**: a grid of large service tiles (mark, name, best match, a small Share disc); tap a tile to share
  its best match, hold it for the other versions (with Copy / Open there).

Brand colour shows only on the service badge (and C's faint tile wash). Motion: the sheet rises on its spring; rows
stagger in (45 ms steps, Standard spatial spring for the travel, effects spring for the fade); a section's skeleton
gives way to its results with a fade and a size spring.

Renders: `ShareElsewhereRenders*` (`YOIN_RENDER_OUT=… ./gradlew :app:testDebugUnitTest --tests '*ShareElsewhereRenders*'`).

## Code

- `data/shareelsewhere/` — models, `ShareElsewhereMatcher`, `ShareElsewhereSearcher` (+ `NetworkShareElsewhereSearcher`),
  `AggregateLinkClient` (+ `OdesliHttpClient`), `ShareElsewhereSession` (the state machine), `LinkServiceSwitches`.
- `ui/shareelsewhere/` — the Activity, launcher (`ShareElsewhere.open`), shared parts and the three layouts.

## Platform gaps

iOS, macOS and HarmonyOS: not started (logged in [platforms.md](platforms.md)).
