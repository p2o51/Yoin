# Mac UI (Compose desktop)

The macOS app's interface in `:desktopApp`, built to the desktop shell spec of 2026-12-03 (prototype
V1 "Tinted rooms" plus the owner's changes): one integrated top row, the library rail, one main page,
the optional Lyrics / About / Note panel, the bottom bar, and whole-window Focus. Playback is the
Swift player (`docs/mac-player.md`); this page is the UI and its data.

## First run

1. Open the DMG and drag `Yoin.app` to Applications. Apple silicon, macOS 14 or later.
2. The DMG from `scripts/mac/release-dmg.sh` is notarized and opens normally. A locally signed build
   (`com.gpo.yoin.mac`, team M75T74PTC4) is **not notarized**: the first time, right-click (or Control-click)
   `Yoin.app` → **Open** → **Open**.
3. Apple Music: Settings → **Add Apple Music**. macOS may ask once for access to Apple Music / media;
   allow it. The library, recently played and catalog search then load over the Apple Music API with
   MusicKit's tokens, and songs play through MusicKit (volume = the system volume).
4. Navidrome / Subsonic: Settings (⌘,) → **Add Navidrome / Subsonic** → server URL, user, password. Only
   the Subsonic token pair is kept, in the login Keychain (item "com.gpo.yoin.desktop").
5. Spotify: Settings → **Add Spotify** → paste the Client ID of **your own** Spotify app (developer.spotify.com; Yoin
   ships none, as on Android) whose redirect URIs include `http://127.0.0.1:43819/callback` (YOI-95; the sheet shows it with a copy key) → **Continue with Spotify**.
   The browser signs in and comes back to Yoin; the tokens go to the login Keychain. Audio plays in the Spotify app
   (on this Mac or elsewhere) or on a Connect speaker — Yoin is the remote ("Spotify" below). Needs Premium.
6. Data lives in `~/Library/Application Support/Yoin Desktop/store.json` (notes, scores, plays, settings).
   Scores also go to the server and hearts are the server's own, as on Android ("Scores and hearts"
   below). ? shows the keyboard shortcuts. Rolling backups sit next to it (`store.json.bak.1`–`3`); errors go to
   `~/Library/Logs/Yoin Desktop/yoin.log`, with tokens removed ("Data safety, one instance, error log").
7. Cloud sync with Android: Settings → Cloud sync → **Turn on with Google** — the browser signs in (Drive's hidden
   app folder only) and comes back to Yoin; scores and notes then sync with the phone ("Cloud sync with Android").

## Run

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # a JBR: see "Title bar"
./gradlew :desktopApp:run                       # real player when libYoinMacPlayer loads
./gradlew :desktopApp:test                      # layout rules, mapping, Home feed, store, player, bar and popup UI tests
#   BottomBarUiTest drives the bar with the mouse (ring hold: rate, clear + Undo, in-place release cancels, cancel,
#   unrated, click hint; heart: like on the press, right-click → Add to playlist ›: toggle, New playlist; panel),
#   PopupsUiTest the popup system (placement / flip, playlist popover flows, menu submenu + keyboard, ⇧⌘D, confirm
#   dialog, toasts), PopupShotsUiTest every surface light + dark; all write PNGs to -Pyoin.shots=<dir>
#   (default desktopApp/build/ui-shots)
# Packaged + signed, unhardened (Apple Music's consent on this Mac belongs to the Developer ID signature);
# the notarizable DMG is scripts/mac/release-dmg.sh ("Release DMG" below):
YOIN_SIGN_IDENTITY=<Developer ID SHA-1> ./gradlew :desktopApp:signMacApp \
  -Pyoin.jpackageJdk=$HOME/.gradle/jdks/jbrsdk-25/Contents/Home              # JBR SDK 25 (has jpackage)
```

Development against made-up data (never a real server): `scripts/mac/mock_subsonic_desktop.py`
serves 15 albums / 6 artists / 5 playlists with generated covers and a few synced lyrics; sign in with
`http://127.0.0.1:4534`, user `demo` and the password given to the script. It keeps stars and ratings
like a server (`star` / `unstar` / `setRating` change every song reply and `getStarred2`), and takes playlist
writes (`updatePlaylist` songIdToAdd / songIndexToRemove, `createPlaylist`, `deletePlaylist`; a write moves the
playlist's `changed` to now; one playlist, "Shared by Mika", belongs to another user);
`--record <file>` appends each write as a JSON line (and each `scrobble` / `reportPlayback` call), `--fail-writes` refuses them.
`--odd-formats` adds an album "Odd Formats" (`al-odd`): an Opus and an Ogg Vorbis song (their `stream` sends the Ogg
file unless asked for `format=mp3`, which sends the MP3 as a transcode would, without byte ranges), a song whose
stream is a 404, and a FLAC; `--silent` makes every generated stream digital silence (`silence.*`) for runs with the
real player. `--scale N` adds N made-up albums
(about five songs each: `--scale 20000` ≈ 20,000 albums / 100,000 songs / 2,000 artists / 207 playlists, one of 450
songs) sharing 48 generated covers, for large-library checks; `--delay <ms>` answers every API call that much later
(a server across a network); `--quiet` stops the request log.

```bash
python3 scripts/mac/mock_subsonic_desktop.py --port 4534 --password <throwaway> --media /tmp/yoin-mock
./gradlew :desktopApp:run -Pyoin.desktop.dataDir=/tmp/yoin-ui -Pyoin.fakePlayer=1 \
  -Pyoin.dev.demoMarks=1 "-Pyoin.dev.signin=http://127.0.0.1:4534|demo|<throwaway>" \
  -Pyoin.dev.play=album:al-yehang:0:36 -Pyoin.dev.route=album:al-harbor:al-harbor-t2
```

Spotify, against a fake server only (`scripts/mac/mock_spotify_desktop.py`: the same made-up catalogue as Spotify
JSON, PKCE checked, a Connect player that is only a clock; `--free` = 403 PREMIUM_REQUIRED, `--no-device`,
`--rate-limit N`, `--record <file>`). `yoin.spotify.apiBase` / `authBase` point the app at it; `yoin.dev.spotify=<any
client id>` signs in at launch through the real PKCE flow (the hook follows the authorize URL instead of a browser
and delivers the redirect to the loopback listener, or to the handler macOS calls for `yoin://` with
`yoin.spotify.urlScheme`; tokens in memory only); Open Spotify posts the
fake's `/_dev/open-spotify` (adds this Mac's "Spotify app" device) instead of opening the real app:

```bash
python3 scripts/mac/mock_spotify_desktop.py --port 4535 --media /tmp/yoin-mock
./gradlew :desktopApp:run -Pyoin.desktop.dataDir=/tmp/yoin-spotify -Pyoin.fakePlayer=1 \
  -Pyoin.spotify.apiBase=http://127.0.0.1:4535 -Pyoin.spotify.authBase=http://127.0.0.1:4535 \
  -Pyoin.dev.spotify=fake-client -Pyoin.dev.route=album:al-harbor \
  "-Pyoin.dev.spotifySteps=play:album:al-harbor:1,wait:2000,mode:shuffle,vol:40,next,devices"
```

Dev switches (`app/DevHooks.kt`; also env vars for a packaged app, `yoin.dev.route` → `YOIN_DEV_ROUTE`):
`yoin.desktop.dataDir`, `yoin.fakePlayer`, `yoin.windowWidth/Height`, `yoin.dev.theme=LIGHT|DARK`,
`yoin.dev.play=album:<id>[:<index>[:<sec>]]`, `yoin.dev.route=home,library,album:<id>[:<trackId>],
artist:<id>,playlist:<id>,search:<text>,memories[:<memory key>],ledger,settings,signin,focus,panel:lyrics|about|note,rail,shortcuts,
edithome,addapple,about,licenses[:<component id>]`, `yoin.dev.reduceMotion=1|0` (overrides macOS's Reduce motion), `yoin.dev.demoMarks=1` (scores, hearts, notes and a week of plays on the mock songs),
`yoin.dev.signin=<url>|<user>|<password>` (signs in to the mock server at launch, under the last run's
account id; the token pair stays in memory, never the Keychain), `yoin.dev.rateDemo=rate|clear` (freezes
the score ring's hold, pointer in the bar at 8.6 / back on the ring = the clear button, for screenshots),
`yoin.dev.marks=rate:<0–10>,clear,heart,playlist,addto:<playlist id>,newlist:<name>,wait:<ms>` (after play and
route, on the playing song, through the same calls as the bar's ring, heart and the playlist picker: checks the
write-back against the mock),
`yoin.dev.popup=playlist[:<query>][:<id>+<id>…],menu:track:<row>[:sub],menu:album[:sub],account,devices,queue,
confirm:album|signout,toast,tip,close,wait:<ms>` (after play and route: opens the popup system's surfaces through the
shell's own calls, for screenshots; without `tip` the album's first-run tip is marked seen),
`yoin.dev.queue=next:<albumId>:<track#>,add:…,nextalbum:<albumId>,addalbum:…,remove:<i>,move:<from>:<to>,clear,
skip:<i>,seek:<sec>,mode:<PlayMode>,open,hover:<i>,wait:<ms>` (queue edits through the menus' and the card's calls;
each step prints the queue to stderr; with the real player, `YOIN_AV_DEBUG=1` makes AVQueuePlayer print its own
queue — song ids only — after each edit).

### Run a test copy beside the installed app

A branch's app can run while the installed `/Applications/Yoin.app` is open, without touching its data or sign-ins:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew --no-configuration-cache :desktopApp:run \
  -Pyoin.desktop.dataDir=/tmp/yoin-test-copy/data -Pyoin.desktop.logDir=/tmp/yoin-test-copy/logs
```

- `yoin.desktop.dataDir` (or `YOIN_DESKTOP_DATADIR`) moves everything kept on disk: `store.json`, the single-instance
  lock and socket (so it is a second instance, not a hand-off to the open app), the library cache, downloads, Inbox
  audio and pictures, the sync copy and Drive backups. A fresh folder starts with no accounts and cloud sync off.
- **Sign-ins**: with any data folder but the usual one the copy keeps its secrets under a Keychain service of its own
  (`com.gpo.yoin.desktop.dev-<hash of the folder>`, `KeychainSecretStore.serviceFor`; Windows' DPAPI files already live in
  the data folder), so signing in or out there never reads, overwrites or deletes the installed app's (Google's fixed
  `google-drive-sync` included); the same folder finds its own again next run. To keep nothing at all, add
  `-Pyoin.dev.signin=<url>|<user>|<password>` (a mock server) — any dev sign-in keeps every secret in memory.
- `yoin.desktop.logDir`: otherwise both apps append to `~/Library/Logs/Yoin Desktop/yoin.log`.
- **Sign-in callbacks**: custom URL schemes (`yoin://`, Google's reversed client id) are registered only by the packaged
  app, so macOS hands them to the installed Yoin, never to `gradle run`. Spotify and Google sign in through the loopback
  redirect by default on the Mac (YOI-95; Google needs the build's desktop client id in `local.properties`); don't pass
  `-Pyoin.spotify.urlScheme` / `-Pyoin.google.urlScheme`, or use `yoin.dev.signin` / the fake servers above.
- **Media keys and Now Playing** go to whichever app played last; `-Pyoin.fakePlayer=1` keeps the copy out of them. Apple
  Music under `gradle run` needs `-Pyoin.musickitToken=worker` (the bundle isn't signed as `com.gpo.yoin.mac`).
- Cloud sync in the copy, if turned on with the real Google account, writes to the same Drive as the installed app (as a
  device of its own); use the fake Google (below) unless that is the test.

## Layout

| Piece | File | Notes |
|---|---|---|
| Window rules | `shell/ShellLayout.kt` | pure, unit-tested: min window 960 × 620; main ≥ 560; the Library panel is the rail (76) or open 264 … 45 % of the window; as the window narrows the open Library narrows, then folds to the rail, then the panel narrows (360 → 312), then closes; search field → compact → an oval with the magnifier (72 × 44); greeting hides < 1120 |
| Top row | `shell/TitleRow.kt`, `shell/TitleBar.kt` | traffic lights + back/forward, Home + search centred (one Home key; the Library is the panel, YOI-93), Memories (`shell/MemoriesKey.kt`, YOI-250: a fan of up to three covers and the down arrow, no word; up and back on Memories; absent while there are none) + shortcuts + settings + avatar (account menu with Edit Home) |
| Rail | `shell/LibraryRail.kt` | covers, each on its entity's Yoin shape as on Home (`BackdropArtwork`, Android `WidgetBackdropArtwork`: album → Bun, playlist → Ghostish, tinted from the cover; the cover at 72 % in the bottom-end corner; 56 dp on the rail, 48 dp in the open panel's rows; artists a clean circle); hover (or a press) morphs the shape into the Triangle token and back on exit (critically damped, ≈ 110 ms, no bounce: YOI-61) (Android's press morph, `:ui:components` `PressShapeMorph.kt` with `hoverMorphs`); the open page's entry marked only by the accent bar 4 dp in from the rail's edge (no box behind it), the playing record (when not the open one) by a short tick there; no score on the rail or the panel (the rail's tooltip has it); a click on the gap beside it, the handle under the covers (never on one) or ⌘B opens the panel: "Library panel" below |
| Bottom bar | `shell/BottomBar.kt`, `shell/RateHold.kt` | Bar v3e (owner 2026-12-04, YOI-18; prototype `desktop.js` dkBar3): a 72 dp room framed 8 dp in from the window's sides and bottom, a little taller than its 56 dp cover. Left: Now Playing's two rows — the play key (a pill while playing, a circle while paused, width on the spatial spring) and plain Next, then the shuffle key and the repeat key at the row's end (YOI-153, as the owner's YOI-18 sketch and the prototype draw them: two bare 32 dp glyphs, `onSurfaceVariant` when off, primary with a dot under the glyph when on; shuffle toggles, repeat steps off → all → one → off, the glyph turning to repeat one's, and struck through while off by the phone's line (`repeatOffSlash`: 1.5 on the 24 artboard, the glyph's own line weight, with a gap cut in the glyph; it draws in and out on the default effects spring; numbers in `:shared` `YoinTokens.RepeatOffSlash`); shuffle always loops, so while shuffled repeat steps all ↔ one, as the menu's Repeat › Off is greyed; the tooltip and VoiceOver name are Shuffle and the repeat state), over plain Previous · position · wave (20 % of the window, 200–340) · length; then speaker + slim volume slider. Right: Focus · Queue · Devices (not for Apple Music) · Note, the score ring stacked above a round-backed heart, title / artist right-aligned, the cover and an arrow (left while the panel is closed, right once open) that toggle the panel. Rating (YOI-43): hold the **score ring** 0.32 s (it never moves) and the rating bar rises above it; for a rated song the ring morphs in place into the clear button (circle → rounded square in an error tint with a bin). Drag up into the bar = live score ("Release to rate"); release there = rate. Leave the ring and come back onto it and it swells into the red 9-sided cookie ("Release to clear"): release = clear with Undo in the snackbar for 5 s. A hold released in place without leaving the ring cancels (a stray slow click never wipes a score), as does a release anywhere else; an unrated song's ring has nothing to clear. A click on the ring only says how ("Long-press the ring, then drag up into the bar to rate"). The **heart**: click = like, on the press (YOI-61); **Add to playlist** is its right-click menu (Add to playlist ›, the picker cascading as in the track menus; it was a 0.45 s hold, Android's `onLongClick`, owner 2026-12-07) and ⇧⌘D; where the account can't add to playlists (Apple Music's library key, as Android) there's no menu. Mode and volume persist in settings |
| Panel | `shell/RightPanel.kt` | Lyrics / About / Note only; lyrics at 21 / 29 sp (a size up from the phone's list), the current line's centre seated at 42 % of the panel, top and bottom edges fading (`:ui:components` `edgeFade`) |
| Add to playlist | `shell/PlaylistPopover.kt` | a popover ("Popup system" below) from ⇧⌘D and the menus' Add to playlist › submenu (the heart's right-click menu too): search, New playlist (inline, or `New playlist "query"`), Saved in (Liked Songs) / Recently updated, multi-toggle, Cancel / Done, Undo toast. Playlists the user may add to (Subsonic `canWrite`; Spotify `owner.id == me`), read fresh each time, most recently changed first |
| Queue | `shell/QueuePanel.kt`, `shell/Popovers.kt` | a tall popover on the bar's Queue key: Now playing · Next in queue (Clear) · Next up; click plays, hover shows ✕ and the drag handle, drag moves within a part, right-click Play / Remove, Delete removes the row under the pointer ("Queue editing" below) |
| Focus | `shell/FocusMode.kt` | aurora + dot matrix, cover + lyrics, the current lyric level with the cover's middle (measured seating, `LyricsList`), both edges fading; title and artist under the cover share a line when both fit whole (`FocusTitleRule`), else artist over title; opens bare: the bar (its Focus key leaves, Esc too) belongs to the bottom edge, the lyric tools to the top one (`FocusEdges`), each comes with the pointer there (the bar with Tab too) and goes 3 s after it was last used; hidden keys aren't composed, and the window under Focus takes no click, Tab or VoiceOver; going to a page (⌘F, ⌘1…) leaves Focus |
| Album header | `pages/AlbumPage.kt` | Android's title cluster: the title; artist · Album · year in one size; then a quieter line of facts (songs · minutes · last played). On the right (D8, owner 2026-12-16: the bar was crammed): the score, Play, Shuffle and ⋯ only — ⋯ opens with Open / Close scrapbook, then the album's menu without Play / Shuffle / Open (Download is there); the download key shows beside Play only once a download has a state (its ring, the tick, Retry). The list closes with the release date and ℗ label, set apart; how the list works (click = scrapbook, double-click = play, secondary click (Windows: right-click) = menu) is a one-time tip on the first album opened and in the ? sheet |
| Library panel | `shell/LibraryShell.kt`, `shell/LibraryRail.kt` | YOI-93, below |
| Pages | `pages/` | Library (grid / list, Android's sorts, the Inbox: "Library extras"; the Library panel's full screen, not a page of its own), Album (your score and review: "Album score and review"), Home (Android's sections in the account's synced layout — Activities (the newest card takes the wide slot, 3 : 2, the second widening to its title), Jump Back In, Recently Added, 回响 / Echoes, Recently Played, Your Playlists, the Memories deck; Edit Home order/visibility: "Home: Echoes, Recently Played, the phone's layout"), Memories and All Memories ("Memories and All Memories"), Album / Playlist (+ scrapbook), Artist, Search, Settings, Sign-in |
| Shortcuts | `shell/YoinShell.kt` | Space, ← →, ⌘← ⌘→, ⌘F, ⌘B, ⌘⇧P, ⌘L, ⌘1 / ⌘2 (Home / the Library full screen), ⌘B (fold / unfold the Library panel), ⌘3 / ⌘4 (Memories / All Memories), ⌘[ ⌘], ⌘N, ⌘D, ⇧⌘D (Add to playlist… for the playing song), ⌘,, Esc, ? (AWT key dispatch; the open surface takes its keys first) |
| Right-click | `shell/ContextMenu.kt`, `shell/Menus.kt` | track menu (Play / Play next / Add to queue; Add to playlist ›, note, like; album / artist / copy; Clear score), album / playlist / artist menu (Play / Shuffle / Open; Play next / Add to queue / Add to playlist › for all its songs; artist, copy; an album's Clear album scores…); the album page's cover has the album menu |

**First acceptance pass (YOI-43, 2026-12-05).** Ring hold rates / heart hold adds to a playlist (above); side-panel
lyrics larger with soft edges; rail: no tinted selection box, no "no score yet" disc on every cover (the old corner
disc was the Home memory mark — filled for a scored album, dashed for none — which read as noise on the rail); Focus
lyrics centred on the cover instead of near the bottom (the old seating added the list's 40 % padding to a negative
scroll offset, putting the current line at ~82 % of the height); album header and footer re-spaced. Before / after
captures from the real app against the mock and the UI tests' PNGs were taken on this Mac. Playlist writes:
Subsonic `updatePlaylist` / `createPlaylist` (created empty, then the song added, as Android), Spotify `POST
/v1/playlists/{id}/items` / `POST /v1/me/playlists` (private) — the Spotify ones only against the fake server.

**Rail, round 2 (YOI-43, 2026-12-05).** The owner: no score on the rail at all, keep it minimal, and the Yoin shape under each cover; the shape turns into the triangle on hover, as the phone's does on press. `RailArtworkUiTest` checks the morph by pixels (Bun at rest, Triangle hovered, back on exit) and writes rest / mid-morph / morphed PNGs.

**Title bar.** On the JetBrains Runtime the native title bar is made 52 dp tall (`jbr-api`
`CustomTitleBar`) so macOS centres the traffic lights on the row; empty parts of the row pass presses
to the system (drag, double-click zoom). The packaged app must be built with a JBR SDK for this; on
another JDK the system title bar stays and the row moves the window itself.

**Shared UI**: colours, type, shapes and Yoin Symbols come from `:ui:core`, the same code Android draws with
(`docs/platforms.md`, "The shared Compose UI").

**Ported components** (`ported/`, each file names its Android source): backdrop
artwork (entity shapes + cover tones), rating column bar, score cookie, lyrics list,
About receipt, scrapbook stickies / tickets / notes clippings, Focus backdrop, motion. The folder takes
no new files; its components move into `ui/` one by one.

## Popup system (2026-12-05)

Built to the owner-approved prototype `artifacts/mac-popups/index.html` (scenes + spec panel), with both open
proposals taken: "Add to playlist ›" in the track and album / playlist menus, and ⇧⌘D = Add to playlist… for the
playing song (in the ? sheet). Colours are the live cover-seeded scheme (`YoinDesktopTheme`), radii
`YoinShapeTokens`, motion `YoinMotion` (YoinTokens.Motion). Nothing on the Mac is a bottom sheet.

| Surface | Code | Look and behaviour |
|---|---|---|
| Primitive | `shell/Popups.kt`, `shell/Placement.kt` | `AnchoredSurface`: placed next to an anchor (window px; bar keys, the avatar, the album rows register with `Modifier.popAnchor`) by `placePopup` — bar popovers rise 8 above the bar room's top edge centred on their key, "below" flips above, a submenu goes right and flips left, a menu's corner sits at the pointer and flips left / up; clamped 8 from the window, between the top row and the bar band. Opens 0.94 → 1 on the fast spatial spring (alpha on default effects) with `transformOrigin` at the anchor; closes at 0.97 with a fast-effects fade (`Presence` keeps it on screen while it leaves). No scrim: a transparent catcher takes a press outside (menus close, popovers commit). Surface: surfaceContainer (light) / surfaceContainerHigh (dark), 1 px outlineVariant hairline (45 / 55 %), the spec's elevation 3 as CSS box shadows drawn with a Skia blur (`boxShadow`). The anchor stays lit (bar key secondaryContainer, the heart a primary halo, a right-clicked row / cover a 1.5 dp primary ring, the avatar a ring). Keys: the open surface registers a `KeyLayer`; `handleShortcut` (AWT dispatch) hands the topmost one ↑ ↓ ← → Home End ↩ ⌘↩ Space Esc Tab and letters before any shortcut — Esc closes menu → popover → dialog → overlay → tip, then Focus, then goes back. Focus goes back to the anchor on close |
| Add to playlist | `shell/PlaylistPopover.kt` | 360 wide, radius 20, rows 56 (44 covers, radius 12). Header + ✕; the search field (36, focused at once: typing filters, the match marked, "N found"); New playlist (inline name field; with a query `New playlist "query"`, "Creates it with this song in it"); Saved in (Liked Songs = the heart, one song on a favourites service); Recently updated (Subsonic `changed`; "Playlists" when the service has no times); multi-toggle — the circle morphs into the primary 12-sided cookie (`Morph(Circle, Cookie12Sided)`) on the fast spatial spring, check spinning in, a tertiary dot on a pending change; the list fades under the footer (`edgeFade`); footer "Click to toggle · several at once" / "N changes · ⌘↩", Cancel, Done sliding in (width, default spatial) on the first change. Keys: ↓ ↑ wrap, ↩ (Space off the field) toggles the highlighted row, ⌘↩ = Done, Esc clears the query first, then cancels; a click outside commits. Commit: adds, removals (a checked playlist unticked), new playlists (created then filled, as Android), Liked Songs; one toast ("Added to X" / "… and N more" / "Removed from X" / "Updated N playlists") with Undo: removes the last copy it added, adds back what it removed, deletes (Spotify: unfollows) a playlist it made, flips the heart back. Max list 420 (300 as the submenu); for an album / playlist the popover adds all its songs (no checks, no Liked row) |
| Menu | `shell/ContextMenu.kt`, `shell/Menus.kt` | 248 wide (account menu 264), radius 16, padding 6, 32 rows (radius 10), 18 icons, chords right-aligned; head with the cover; groups split by hairlines; the destructive item alone in the last group in error ink (errorContainer when lit). One highlight (hover and keys): ↑ ↓ wrap, Home / End, ↩ chooses, → opens the submenu, ← closes it, a letter jumps to the next item starting with it, Esc closes. The Add to playlist › submenu cascades 6 to the right, its search field level with the row, after 120 ms of hover (or →); it stays open while the pointer heads for it (safe triangle). Opening a menu closes a popover (one transient surface at a time), except a queue row's menu over the queue |
| Account menu | `shell/TitleRow.kt` (`accountMenu`) | the same Menu below the avatar, end-aligned: the accounts (avatar, check on the active one), Add account, Edit Home, Settings ⌘, |
| Devices | `shell/Popovers.kt` | "Play on" popover on the Devices key, 360: single choice, applied on click; the current device (secondaryContainer, primary glyph, equalizer while playing) with its volume inline (16 dp pill); Spotify Connect devices below on a Spotify account (refresh key, Open Spotify only on its click); AirPlay & Bluetooth → "Choose in macOS…" opens Sound settings (only on that click); on a Navidrome / Subsonic account the DLNA speakers on the network (`dlna/`, "Speakers on this network": found when the popover opens and on the refresh key, each "DLNA UPnP" or Casting with its own volume; a click hands the queue, song and place to the speaker, the This Mac / This PC row ("Switch back to this Mac") brings it back; Android's copy and errors inline) — not on Apple Music or Spotify; Windows says This PC, Windows sound output and Sound output instead of the Mac's words |
| Queue | `shell/Popovers.kt`, `shell/QueuePanel.kt` | the queue card's content in a 380-wide popover on the Queue key, up to the window − top row − bar band − 16; the list fades at the bottom |
| Confirm dialog | `shell/ConfirmDialog.kt` | centred, 400, radius 28, surfaceContainerHigh on a 32 % scrim over everything that does not dismiss it; the red 9-sided cookie, title, body, the object it acts on; "Esc cancel", Cancel (tonal, focused at start) and the error button. Tab / ← → move focus, ↩ / Space press it, Esc cancels; 0.9 → 1 on default spatial. Used for Clear album scores… (loads the album's songs; none rated → a toast), Sign out (Settings; it had no confirm) and cloud sync's Start fresh (was inline) |
| Large dialogs | `shell/Overlays.kt` (`LargeDialogCard`), `SpotifySheets.kt`, `CloudSyncSheet.kt` | Edit Home (520, a close key), Add Spotify (520), Cloud sync (560): radius 28, padding 24, surfaceContainerHigh with its groups on surfaceContainerHighest; same scrim and motion as the dialog; the close key or Esc — the scrim doesn't close them |
| ? sheet | `shell/Overlays.kt` | "Keyboard & mouse", 800 wide, three columns of 32 rows with key caps, type-to-filter (non-matches dim to 30 %, the match marked), "Menus and popovers: ↑ ↓ move · → open submenu · ↵ choose · type to search"; Esc, ? or a scrim click closes it |
| Toasts | `shell/Toasts.kt` | bottom-left, x 16, 12 above the bar band (over the rail, clear of the bar's popovers); up to 3 stack, newest at the bottom, older ones at 0.96 and tinted; inverseSurface, radius 14, optional 32 cover, the action in inversePrimary, ✕; 4 s (6 s with an action), paused while hovered, time left as a 2 dp hairline; rise on default spatial |
| Tooltip | `shell/Common.kt` (`Tip`) | inverseSurface, radius 8, label + each key as a cap; after 450 ms, at once within 600 ms of the last one; a short rise and fade; gone on leave, press or scroll |
| First-run tip | `shell/RichTip.kt`, `pages/AlbumPage.kt` | the album list's one-time usage tip (was a snackbar): a 320 card under the first three rows with a primary ring on them — "Tip", "Songs answer three ways", Click / Double-click / Right-click, "Also in ?", Got it; Got it, Esc or using a gesture on a row closes it for good |

Data for the popover (`data/MusicLibrary.kt`): `createPlaylist` returns the new id; `removeFromPlaylist` (Subsonic:
indexes read from `getPlaylist` as the server holds it now, every copy or the last one, as Android; Spotify:
`DELETE /v1/playlists/{id}/items` `{"items":[{"uri"}]}`), `deletePlaylist` (Subsonic `deletePlaylist`; Spotify unfollow =
`DELETE /v1/me/library?uris=spotify:playlist:…`), `playlistContains` (the checks; Subsonic `getPlaylist`, others the
playlist's songs), `LibraryItem.updatedAt` (Subsonic `changed`).

**Verified** (2026-12-05, this Mac): `./gradlew :desktopApp:test` — 228 tests, all green (197 before + `PlacementTest`
7, `PopupsUiTest` 12, `PopupShotsUiTest` 12; `BottomBarUiTest` / `QueueCardUiTest` moved to the popovers). The real app
(`gradle run`, silent player) against `mock_subsonic_desktop.py` only, every surface opened with `yoin.dev.popup`,
light and dark. Before / after captures and side-by-sides with the prototype: the run's scratchpad `mac-popups-impl/`.

**Not like the prototype, and why.** Liked Songs' row says "Pinned" instead of a song count (counting Liked Songs means
reading the whole list on Spotify); Spotify playlists have no update time, so their section is "Playlists" in the
service's order; the menus keep "Copy title" (no song links on the Mac yet) and View in scrapbook; a submenu's search
field sits level with its row (the prototype's 58 offset) rather than the spec text's "8 above"; under macOS's Reduce
motion (read since WP7) surfaces fade in without growing; the first-run tip has no "1 of 2" (there is one
tip); ↵ stands for the return key in menus (macOS draws ↩ alone as the colour emoji); new playlists are staged and made
on Done like every other change in the popover; Undo of a removal adds the song back at the playlist's end; on Spotify
an Undo of an add removes every copy of the song (its API removes by URI).

## Data

- `data/SubsonicLibrary.kt` over `:shared`'s `SubsonicClient`; sign-in pings with the password and
  keeps only the token pair, in the login Keychain (`data/Secrets.kt`, `security -i` on stdin).
- `data/AppleMusicLibrary.kt`: REST (`/v1/me/library/*`, `/v1/me/recent/played`, catalog search and
  albums) with `AppleMusicTokens` from the player library. Artwork comes as a template (`…/{w}x{h}bb.jpg`, sometimes
  `{c}` / `{f}`): `image/ArtworkUrls.fill` sets them where the library builds URLs, where another account's cover
  reference is used as a URL (Memories, All Memories, the Inbox), and in `CoverImages` as a last resort (YOI-95: a
  template from the Apple Music account reached the loader while Spotify was in use and every fetch failed with
  `URISyntaxException`).
- `spotify/SpotifyLibrary.kt` over the Web API (`spotify/SpotifyApi.kt`); the tokens (`SpotifyTokens`, with the Client ID
  they belong to) in the login Keychain under the account id, written back on every refresh; the Client ID itself in
  settings (`spotifyClientId`, a public identifier).
- `data/LocalStore.kt`: one owner-only JSON file under Application Support — settings, notes, scores
  (`localRatings`, Android's `local_ratings` rows), album scores, recent plays (no stream or cover URLs:
  they carry Subsonic auth).
  Durability below ("Data safety, one instance, error log").
- `data/TrackMarks.kt`: scores and hearts written back as on Android (next section).
- Lyrics: the server's own first, then `:shared` `LyricsRegistry`.
- Memories and All Memories (Mac 0.8 WP16): Android's album Memories and memory ledger over the store (`data/memories/`), "Memories and All Memories" below.
- Home's layout per account (`StoreData.homeLayouts`, Android's `home_layout` document) and 回响 / Echoes' inputs (`data/MacEchoes.kt`, `data/Rediscover.kt`): "Home: Echoes, Recently Played, the phone's layout".

## Data safety, one instance, error log (Mac 0.8 WP2, 2026-12-05)

Notes and scores are the user's own writing and now sync with the phone, so a bad file must never wipe them.

- **Atomic writes** (`data/AtomicFiles.kt`): `store.json` (and cloud sync's `sync/yoin-sync.json`) are written to a
  `.tmp` file beside them, fsynced, renamed over the old file in one step, then the directory is fsynced. A crash or a
  full disk mid-write leaves the previous file whole; a leftover `.tmp` is deleted at the next launch.
- **Rolling backups**: `store.json.bak.1` (newest) … `.bak.3`. The file on disk is copied there before the first
  write of each run and then at most once an hour, and only if it still reads, so one bad write can't reach every backup.
- **Unreadable store.json** (bad JSON, cut off, empty, not UTF-8): never replaced by an empty store. It is moved to
  `store.json.corrupt-<yyyyMMdd-HHmmss>` and kept; the newest backup that reads is loaded and written back as
  `store.json`. A toast says so for 12 s with **Show in Finder** (selects the kept file). No backup reads: the store
  starts empty and the toast says the file was kept. The file can't be moved aside either (permissions): nothing is
  saved this run, so it is never overwritten, and the toast says changes won't be saved.
- **Save failures** are reported, not swallowed: `LocalStore.saveError` and one toast ("Couldn't save your changes.
  Yoin will keep trying.") when saving starts failing; the write is retried after 2 s, 4 s … up to every minute until it
  lands or a newer change replaces it. Cloud sync doesn't write its sync file while the store isn't on disk.
- **One Yoin per data dir** (`app/SingleInstance.kt`): an OS file lock on `instance.lock` in the data dir (released
  however the process ends). A second launch asks the first over the Unix socket `instance.sock` (or a short one in the
  temp dir when the data dir's path is too long) to bring its window to the front, then quits; if the first doesn't
  answer, the second shows "Yoin is already open" and quits. Another `-Pyoin.desktop.dataDir` is another instance.
- **Error log** (`app/CrashLog.kt`): `~/Library/Logs/Yoin Desktop/yoin.log` (Console.app → Log Reports), owner-only,
  1 MB then `yoin.log.1`, `.2`. It gets uncaught exceptions on any thread (default handler), failures in the app's
  coroutine scopes, store and sync trouble, and a copy of the app's own stderr lines. Every line is redacted first
  (`LogRedactor`): Subsonic `u`/`t`/`s`/`p`/`apiKey`, OAuth parameters and JSON fields (tokens, `code`,
  `code_verifier`, `client_secret`, `key`), `Authorization` / `Bearer` values, JWTs (Apple Music tokens, Google id
  tokens), Google `ya29.` / `1//` tokens. `-Pyoin.desktop.logDir=<dir>` moves it (development).

Tests: `LocalStoreDurabilityTest` (corrupt, cut-off and empty file, leftover temp file, no readable backup, damaged
backup skipped, three backups newest first, once per hour, failed save reported and the old file kept, read-only when
the file can't be set aside), `SingleInstanceTest` (a second JVM process: hand-off, no answer → refused, lock freed when
the first quits; long data-dir paths), `CrashLogTest` (redaction of every token kind, rolling, an uncaught exception's
stack trace redacted), `StoreNoticeTest` (the toasts), `PopupShotsUiTest.storeRecoveredNotice` (PNG, light and dark).

**Verified** (2026-12-05, this Mac): `./gradlew :desktopApp:test` — 251 tests, all green (228 before + 23). The real app
(`gradle run`, silent player, a scratch data and log dir): a second launch of the same command quit in 0.2 s and logged
the hand-off; quitting the first removed the socket.

## Note edit and delete (Mac 0.8 WP3, 2026-12-05)

Notes are the listener's own writing and sync with the phone, so the Mac can fix or remove them as Android can.

- **Where.** The Note panel: right-click a note, or the ⋯ key that shows on hover → **Edit** / **Align to <second>**
  (when its song is playing) / **Delete**; a double-click also opens it. The album scrapbook: a click on a sticky opens
  it in place; right-click a sticky or a line of a song's notes clipping for the same menu.
- **The note card** (Android `NoteEditCard`, `shell/NoteEditing.kt`): the second, the words, a rule, then Delete,
  Align to now (the playhead's second, live; only for the playing song) and Done. ⌘↩ = Done, Esc puts it away
  unchanged (Android's card has no Cancel either). Blank words + Done delete the note, with Undo.
- **Unsaved words** (`notes/NoteDrafts.kt`, held by `YoinApp`): the panel's new note keeps its words, song, account and
  second over a song change, a tab change, the panel closing and playback stopping, and is filed on the song it was
  started on; an open note card and the scrapbook's new sticky keep theirs too. Not kept over a quit.
- **Android's rules** (`NotesAndMemoriesRepository`): an edit trims the words and sets `updatedAt` to the clock (the
  record's version time in cloud sync, so the edit reaches the phone and wins over older copies); Align to now changes
  only `positionMs`; a delete removes the row and cloud sync publishes a **tombstone** (`del: true`, no payload) for
  `song_note` / `album_note`; Undo re-inserts the same note (same id, `createdAt`) stamped
  `updatedAt = max(now, updatedAt + 1)` (Android `restoreNote`), so it beats a tombstone already in the cloud.
  Code: `LocalStore.editNote` / `deleteNote` / `restoreNote` and the album twins, `YoinApp.editNote` /
  `deleteNote` / `alignNoteToNow` (toast "Note deleted" / "Album note deleted" + Undo).
- **Mentions** (`[@Title](yoin:…)` links written on Android) read as "@Title" chips everywhere a note shows (Note
  panel, stickies, clippings; `ported/component/NoteMarkupText.kt`, a port of Android's `NoteEditorDisplay`, with
  light Markdown: bold, italic, headings, bullets, to-dos). In the note card the field edits the stored text through
  that display: a mention is one chip the caret steps over, and every edit passes `:shared`
  `NoteEditorText.reconcile`, so a Backspace at a chip takes the whole link and typing never lands inside one — the
  link reaches the phone byte for byte. Read-only notes draw a mention as Android's pill (cover + name, no "@"); see
  "Notes: @ mentions, pills, formatting, to-dos, 被提及" below for writing, opening and backlinks.
- Dev: `-Pyoin.dev.notes=edit:<n>,delete:<n>,align:<n>,sticky:<albumId>:<n>,unsticky:<albumId>:<n>,undo,close,wait:<ms>`
  (after play and route; the playing song's n-th note by second). `yoin.dev.demoMarks` now seeds one note with a
  mention.

Tests: `NoteEditsTest` (trim + clock, unchanged edit writes nothing, Align to now, blank deletes, Undo stamped newer,
album notes), `MacCloudSyncTest.should_carryTheMacsNoteEditsDeletesAndUndoToThePhone_asAndroidWritesThem` (the
Mac's file carries Android's `song_note` record with `ts` = `updatedAt` and the mention byte for byte, a tombstone for
the deleted sticky, the phone takes the edit, loses the sticky, gets it back after Undo), `NoteEditUiTest` (menu →
Edit → Done, double-click / Esc / ⌘↩, Align to now, Delete → Undo, emptied → deleted, Backspace takes a whole mention;
PNGs light and dark).

## Notes: @ mentions, pills, formatting, to-dos, 被提及 (2026-12-16)
Android's notes revamp (YOI-94 picker, pills, backlinks) on the Mac, in desktop idioms. Code: `desktopApp/…/notes/`.
- **@ picker** (`MentionPicker.kt`): typing `@` at a word start in any note field (Note panel composer and card,
  scrapbook sticky writer and card, the album review field) opens a popover under the `@` (`PopupLayer`,
  `MentionPickerHost`). Blank: the song playing and this Mac's plays; typed: Library's lists at once, then the
  service's search (200 ms debounce). Rows ranked by `:shared` `YoinMentionRanking` (5 per kind, best kind first);
  account chips list the Mac's other accounts (their plays, notes and kept albums; no covers). ↑ ↓ move, ↩ / ⇥
  mention, Esc closes and leaves the `@` typed (it stays shut until another `@`); a press on a row mentions it without
  taking the field's focus. The link keeps Android's ids and `acc` (the account's sync binding id, else the Subsonic
  fingerprint id). No pinyin matching on the JVM (the romanizer returns null; Chinese names match by their characters).
- **Formatting bar** (`NoteField.kt`): Mention, Bold, Italic, Heading, List, To-do (Android's order) under the field,
  `:shared` `NoteEditorText.apply`; tools the caret sits in read pressed; each names itself on hover. No ⌘B / ⌘I
  (⌘B is the rail). The Note panel's composer is multi-line now: ↩ saves, ⇧↩ breaks the line.
- **Pills** (`NoteMarkupView.kt`, a port of Android `NoteMarkupText`): a mention that lands (`MentionResolver`: own id,
  then by name, then another account via `MentionAccounts.owner`) is a pill; unresolved is plain words. A press opens
  it (album → scrapbook; song → its album's scrapbook at the song; artist → page; another account's after a confirm
  that switches); hovering 450 ms shows a peek card. A to-do's box ticks on press (saved, `updatedAt` stamped).
- **被提及 / Mentioned in** (`Backlinks.kt`, `BacklinksView.kt`, rules in `:shared` `NoteBacklinks`): at the scrapbook's
  foot (the album and its songs) and under the Note panel's notes (the song); every account's writings, YOI-100's
  cross-account rule. A clipping opens where it was written.
- **Search**: Library's instant hits and their highlight fold like `:shared` search (Björk for "bjork", full width);
  a noted song wears the note mark (`SearchTags.noted`).
- Tests: `NoteMentionsTest`, `NoteMentionsUiTest` (picker keys, Esc, pill opens, peek, backlink opens, to-do ticks,
  the bar; PNGs light and dark), `NoteBacklinksTest` (`:shared`), `SearchMemoriesUiTest.aNotedSongWearsTheNoteMark`.

## Complete libraries, cache, large libraries (Mac 0.8 WP4, 2026-12-05)

- **Subsonic**: Library reads every album (`getAlbumList2` 500 a page until the server runs out; the 2,000 cap is
  gone). **Songs** is Android's Songs filter, not 100 random songs: the newest albums' songs, album by album, ten albums
  a page, three opened at once, paged on as the list nears its end (`data/NewestAlbumSongsPager.kt`, a port of
  Android's pager with its re-read / broken-album rules).
- **Apple Music**: library albums, artists, playlists and songs follow Apple's `next` past 100 (100 a page);
  album and playlist pages follow the tracks relationship's `next` (`/v1/me/library/playlists/{id}/tracks?offset=100`),
  so a 450-song playlist has 450 rows. A `next` is followed only on the same resource. Reads are retried as Apple asks:
  a 429 after its `Retry-After` (≤ 30 s, else 0.5 / 1 / 2 s), a 5xx after 0.5 / 1 / 2 s, a 401 once with the tokens
  asked for again; then the error shows as before.
- **Library cache** (`app/LibraryFeed.kt`, `data/LibraryCache.kt`): opening Library no longer reloads the whole
  library. Per account, the lists are kept in memory and as a JSON snapshot
  (`~/Library/Caches/Yoin Desktop/library-<account>.json`; `<data dir>/cache` with `yoin.desktop.dataDir`,
  `-Pyoin.desktop.cacheDir` to move it): what was kept shows at once, and is read again in the background only when it
  came from disk (each launch) or is older than 10 minutes — "Updating…" beside the search field meanwhile, "Couldn't
  update. This is your library as last saved." if that fails. Settings › Reload reads it now. A first read with
  nothing kept shows the albums as their pages arrive ("12,500 albums so far…"). The snapshot holds no URL: Subsonic's
  cover and stream URLs carry the account's token, so they are rebuilt by the account's library; it keeps the Songs
  view's first 300 songs. Signing out deletes it. The sorted / filtered cells are computed once per change, not per
  recomposition.
- **Covers**: kept on disk too (`…/Caches/Yoin Desktop/covers`, files named by a hash of the URL without Subsonic's
  auth parameters, trimmed to 400 MB least recently used first, at launch), and decoded covers in memory are bounded by
  pixel bytes (192 MB) instead of a count.
- **Measured** (2026-12-05, this Mac, `gradle run`, silent player, `mock_subsonic_desktop.py --scale 20000 --delay 25`:
  20,015 albums, 99,937 songs, 2,006 artists, 207 playlists; `-Pyoin.dev.libraryBench=1,quit`, which times Library from
  its first composition, then scrolls the grid at 2,400 dp/s for 8 s and 8,000 dp/s for 4 s timing every frame):

  | | first lists shown | whole library read | frames 2,400 dp/s | frames 8,000 dp/s | heap after GC | process RSS |
  |---|---|---|---|---|---|---|
  | All, nothing kept (first launch) | 0.39 s (first page) | 1.75 s | 60 fps, p99 18.0 ms, max 34.6 ms, 3 > 25 ms | p99 17.6 ms, max 33.7 ms | 48 MB | 879 MB |
  | All, from the snapshot (next launch) | 0.39 s (snapshot, 5.5 MB) | 1.83 s (revalidated) | p99 17.9 ms, max 32.9 ms | p99 18.0 ms, max 34.8 ms | 73 MB | 1,084 MB |
  | Songs, paging while scrolling | 0.33 s | 1.96 s | p99 19.3 ms, max 25.6 ms; 829 songs paged in during the run | p99 17.9 ms | 57 MB | 828 MB |

  Without `--delay` the whole read took 0.25 s. Before this package the same mock showed 2,000 albums at most, Songs
  was 100 random songs, and every visit to Library read everything again.
- Not here yet: Spotify's lists are read whole once
  a session (as before; Spotify pages internally).

Tests: `LibraryPagingTest` (2,600 Subsonic albums in 500s; the Songs pager's pages and each song once; a broken album
fails one read then is left out; Apple Music 250 albums / 230 artists / 120 playlists / 250 songs over `next`; a
450-song playlist; 429 / 503 / one 401 retried, two 401s = sign in again, 5xx past the retries fails; `next` only on
the same resource; the snapshot without URLs or tokens, shown at once next launch, covers rebuilt, read again because
it came from disk, not read again while fresh, Reload, sign-out deletes it; a first read shows albums as they come and
Songs pages on demand).

## Scores and hearts (parity with Android, 2026-12-04)

Android's rules (`FavoritesAndRatingsRepository`, `NowPlayingTrackActionsController`, the sources'
`MusicWriteActions`) and what the Mac does:

| Service | Rate (0–10) | Clear rating | Like / heart | Unlike |
|---|---|---|---|---|
| **Subsonic / Navidrome** — Android | stored at once in `local_ratings` (per profile + provider + song, owed to the server), then `setRating` with round(score / 2) stars, 0–5; pushes one at a time, a push overtaken by a newer score skipped; the server's yes clears the debt only while the row still holds that score; owed scores are resent at start-up | the row stays with rating null (so the clear syncs) and `setRating 0` removes the server's | `star?id=` (song id); the heart follows once the server took it; failure: "Couldn't save to favorites" | `unstar?id=`; "Couldn't remove from favorites" |
| Subsonic — **Mac** | the same (`TrackMarks`, `LocalStore.localRatings`, `TrackRatingScale` in `:shared`); owed scores resent when an account connects | the same | the same; the heart reads the song's `starred`, and `getSong` again when it starts playing | the same |
| **Apple Music** — Android | stored in `local_ratings` only: Apple Music has no rating API (`setRating` unsupported, the row stays owed) | the same, local | no heart: Now Playing shows the library button — `POST /v1/me/library?ids[songs]=<catalog id>` (202), then polls `/v1/catalog/{sf}/songs/{id}/library` (0, 0.5, 1, 2, 4 s) for Added / Pending; a library song is Added | nothing (the button only adds; Added is final) |
| Apple Music — **Mac** | the same (song ids as Android's: catalog id, or `library:<id>`) | the same | the heart key becomes the library button (add / in library / pending glyphs, still holds to rate); same calls and polling; album rows and the menu likewise | nothing |
| **Spotify** — Android | `local_ratings` only (no rating API) | local | save to Your Library (`PUT /v1/me/library`), optimistic with the saved-tracks mirror | `DELETE /v1/me/library` |
| Spotify — **Mac** | the same: `local_ratings` only (`SpotifyLibrary.setRating` unsupported, the row stays owed and local) | local | the same calls (`PUT /v1/me/library?uris=spotify:track:…`), optimistic, put back if Spotify refuses; the heart reads Liked Songs as the song starts (`/v1/me/library/contains`), album / playlist rows from one `contains` read | `DELETE /v1/me/library` |

Scores sync across devices through **cloud sync** (Google Drive appDataFolder, kind `track_rating`, per
account, last writer wins); hearts don't sync — they are the service's own state, so the phone and the Mac
agree through the server. Scores the Mac kept before this change (`ratings` in store.json) move under the
song's account and are not sent to the server (they were given as Mac-only); hearts from before (`likes`)
are kept in the file but no longer shown — the server's stars are.

Not the same yet: Android shows a song's score from a linked album copy when it has none (album links);
Android's album rows flip the heart at once (optimistic), the Mac's when the server answers; Android
seeds an Apple Music album's library state when it loads, the Mac checks it when a song plays or on add.

Scores and notes reach Android through **Cloud sync** (next section).

## Cloud sync with Android (Google Drive, 2026-12-04)

The Mac joins the same Google Drive appDataFolder as Android and iOS (Google Cloud project `yoin-510700`), with the
same engine: `:shared`'s `CloudSyncCore` / `SyncEngine` / `DriveAppDataClient` on the JVM, Android's file layout
(`yoin-state-<device id>.json.gz`, artifacts shards, reset / purge / migrated markers), merge and conflict rules
(`:shared` `SyncContracts` / `SyncEngine` and their golden tests). Code: `sync/GoogleAuth.kt`, `sync/MacSyncDomain.kt`, `sync/MacCloudSync.kt`,
`shell/CloudSyncSheet.kt` (Settings › Cloud sync), `Main.kt` (URL handler, window focus triggers).

| What | Android | Mac |
|---|---|---|
| Song scores (`track_rating`) | `local_ratings`, per account, last writer wins, a clear is a value | the same rows (`LocalStore.localRatings`); a score from another device lands `needsSync = false` (not pushed to the server again, as Android) |
| Song notes (`song_note`) | per account, id kept, LWW with a live edit beating a concurrent delete, deletes as tombstones | the same; Mac notes now carry their account, title, artist, `updatedAt` (`Note`); notes from before get their service's account once (`StoreData.migrated`) |
| Album notes (`album_note`) | the scrapbook's notes, same rules | the same (album scrapbook stickies; playlist scrapbooks stay on the Mac) |
| `setting` | translation language, Spotify Client ID, scroll edge | the Spotify Client ID (bootstrap: taken when the Mac has none and no Spotify account; published when set here) and `translation_language` (Settings › Lyrics › Translate lyrics into: Android's adapter rules, an explicit choice only, one of the eight languages, 2026-12-16); the scroll edge is skipped and carried |
| `account` descriptors | published per bound account | the same (`AccountDescriptorSyncAdapter`) |
| album About (`album_about`) | synced | **kept, read only**: every language, shown on the scrapbook, relayed as the phone wrote it ("Navidrome playback and the scrapbook About") |
| Home layout (`home_layout`) | per account, the layout document as an opaque `sectionsJson`, LWW, Restore default deletes the row | **the same** (`HomeLayoutSyncAdapter` over `StoreData.homeLayouts`): the phone's document kept byte for byte, the Mac's edits written by Android's codec and persist rule; sections the Mac doesn't draw keep their place and switch |
| Album scores and reviews (`album_rating`, `album_review`) | one `album_ratings` row per account + album, two kinds over it (each writes only its own field), LWW for the score, the review KEEP_BOTH_TEXT (concurrent edits keep both texts); a cleared score (0) or review (null) is a value, never a delete | **the same** (Mac 0.8 WP14: `StoreData.albumRatings`, :shared `AlbumRatingSyncAdapter` / `AlbumReviewSyncAdapter` over `MacSyncDomain`); written on the album page's Rate and comment, shown on the page, the scrapbook, Home's Jump Back In marks, 回响 / Echoes and Rediscover |
| Memory titles (`album_title`) | `album_memory_titles`, per account, LWW, a restore of Yoin's title deletes the row (a tombstone) | **the same** (Mac 0.8 WP16: `StoreData.albumMemoryTitles`, :shared `AlbumTitleSyncAdapter` over `MacSyncDomain`); written in Memories' title editor, shown on the card, the diary, Home's deck and All Memories |
| Memory copy and AI titles (`memory_copy`, `memory_title`) | `memory_copy_cache`, per account, two kinds over one row (the Gemini narration + its key; the AI title), LWW, never deleted | **kept and shown, never written** (Mac 0.8 WP16: `StoreData.memoryCopies`, :shared `MemoryCopySyncAdapter` / `MemoryTitleSyncAdapter`): the AI title stands under your own; the narration speaks in the diary when its key is today's brief, as on Android; the Mac relays the phone's versions unchanged |
| translations, playlist backups | synced | **not on the Mac**: no adapter, so the engine carries the records unchanged in the Mac's file (nothing Android wrote is lost or rewritten) |
| hearts | not synced (the service's state) | the same |

Accounts match as between two phones (`AccountBinder`): a Subsonic account by server + user fingerprint, Spotify by
the user id (`/v1/me`, kept as the account's `username`), Apple Music only after **Start syncing** (or **Link to …**
an Apple Music account already in Drive), as Android. Paused / removed-from-cloud accounts get Android's actions.

**Sign-in.** The iOS-type OAuth client "Yoin Mac" (client id `747031130557-jc008vcot35888b7aj057fptkhd8lnkt`, bundle
`com.gpo.yoin.mac`, no secret) through a plain Authorization Code + PKCE flow in Kotlin (what GoogleSignIn does
underneath; no SDK): **Turn on with Google** opens Google's consent page in the browser with scope
`drive.appdata` only; Google redirects to `com.googleusercontent.apps.747031130557-jc008vcot35888b7aj057fptkhd8lnkt:/oauthredirect`,
a URL scheme the app registers in Info.plist next to `yoin`, and macOS hands it to the app (AWT open-URI handler) — or,
since YOI-95, when the build has the Desktop app client (`yoin.google.desktopClientId` / `…Secret`, local.properties and
the CI secrets), through the loopback redirect as on Windows ("Sign-in redirects" below);
state checked, code swapped at `oauth2.googleapis.com/token`, the granted scopes checked ("Google didn't allow Drive
access." if Drive was unticked). The refresh token goes to the login Keychain (service `com.gpo.yoin.desktop`, account
`google-drive-sync`); access tokens stay in memory, refreshed a minute before expiry and after a 401 (Drive retries
once), a rotated refresh token is kept; a revoked one (`invalid_grant`) is forgotten and the sheet shows "Signed out of
Google" + **Sign in**. `CloudSyncCore` checks each new token's Drive `permissionId` against the account sync was
turned on with, so a cycle never writes into another Google account's Drive.

**When it syncs** (Android's triggers): the window coming forward (≤ once a minute), 8 s after a score / note /
account / Spotify Client ID change, the window losing focus with changes waiting, **Sync now**. **Turn off on this
device** keeps everything (this Mac's data, its sync copy, the Drive, the Google sign-in: turning on again needs no
browser); **Sign out** also forgets the Google sign-in. **Managing the cloud** (Android's, 2026-12-16), each confirmed in
the window's confirm dialog first: an account's **Remove from cloud…** (its synced data leaves Drive on every device, a
purge marker; it stops syncing; this computer keeps its data), another device's **Remove from sync…** (its copy goes; it
uploads again if it still syncs; this device can't be removed) and **Delete cloud data…** (every device's files, backed up
on this computer first; sync turns off everywhere; local data stays) — :shared `CloudSyncCore`'s calls. Backup export /
import and Memories transfer are in Settings › Backup and migration ("Backup and migration" below); a cloud-only account's
row has **Transfer Memories**. Not on the Mac: switching to iCloud (the JVM app has no CloudKit).

**First sync on a Mac** (as iOS): read-only — every peer file is read and mapped into the Mac's store, and the whole
appDataFolder is backed up to `~/Library/Application Support/Yoin Desktop/sync-backups/<date>/` before anything is
written; only then (next cycle) does the Mac write its **own** files. It never edits or deletes Android's files. On
that first join each record goes to whichever side changed it last (the row's `updatedAt` vs the cloud version's
time); rows only one side has are kept by both. Scores from the old Mac-only format (`ratings` in store.json, no
time kept) carry the oldest possible time (`StoreData.LEGACY_SCORE_TIME` = 0), and those an earlier build had stamped
with the moment it moved them (one batch, not owed to a server) are set back to it once (`legacyScoresRestamped`):
wherever the phone or the cloud has a score for the same song, that score wins; songs only the Mac scored still
upload. Notes keep their own creation time and ids, so a Mac note never replaces a phone note. The sync copy and bookkeeping: `…/Yoin Desktop/sync/yoin-sync.json`
(owner-only); the store file is always written before it, so an apply is never recorded before its row is on disk.

**Run against fakes only** (never Google): `scripts/mac/mock_google_oauth.py` (authorize / token with PKCE) +
`iosApp/tools/sync/fake_drive.py` (appDataFolder; `--seed` loads Android-written files). A fake Google keeps its tokens
in memory and its sign-in page is followed without a browser; `yoin.dev.syncSteps` drives the sheet's calls
(`on, syncnow, off, signout, start:<account id>, sheet, close, wait:<ms>`; refused against the real Google):

```bash
python3 scripts/mac/mock_subsonic_desktop.py --port 4534 --password <throwaway> --media /tmp/yoin-mock
python3 iosApp/tools/sync/fake_drive.py --port 8765 --token x --seed <android-files.json> --state /tmp/yoin-drive
python3 scripts/mac/mock_google_oauth.py --port 4536 --access-token x
./gradlew :desktopApp:run -Pyoin.desktop.dataDir=/tmp/yoin-sync -Pyoin.fakePlayer=1 \
  "-Pyoin.dev.signin=http://127.0.0.1:4534|demo|<throwaway>" \
  -Pyoin.google.authBase=http://127.0.0.1:4536 -Pyoin.google.driveBase=http://127.0.0.1:8765 \
  -Pyoin.dev.route=settings "-Pyoin.dev.syncSteps=wait:1500,on,wait:2000,syncnow,sheet"
```

**Verified** (2026-12-04, this Mac): `./gradlew :desktopApp:test` — `GoogleAuthTest` (authorize URL, redirect parsing,
sign-in through a fake Google, state mismatch, Drive unticked, cancel, refresh on expiry and after a 401, rotated and
revoked refresh tokens, offline), `MacCloudSyncTest` against a fake Drive (Android's golden files from
`iosApp/YoinTests/Fixtures/sync-golden.json` merged read-only first, backed up, then the Mac's own file published with
Android's kinds carried byte-for-byte and Android's files untouched; LWW on first join and after; concurrent pending
edits both ways; clears; notes and album notes both ways with edits and a delete; the Spotify Client ID bootstrap;
Apple Music only after Start syncing; token refresh mid-sync; revoked → Sign in; turn off / sign out keep data;
restart), `MacSyncDomainTest` (id mapping, old notes' accounts, read-back), `CloudSyncSheetUiTest` (off → browser →
on with Android's data → Sync now → Start syncing → Sign out; revoked → Sign in; PNGs). The real app (`gradle run`)
against the three fakes only: turn on, read-only pull, backup, two-way publish, a "Pixel Tablet" seed's scores and
notes on the album page and in the Note panel, the Mac's newer demo scores winning the join.

**Not verified with a real Google account** (nothing here signed in to Google or touched a real Drive): Google's
consent page for the "Yoin Mac" client and its redirect reaching the packaged app (the browser asks to open Yoin;
another app claiming the same scheme would take it); whether Google returns a refresh token on every consent for this
client (the Mac keeps the previous one if not); Android and the Mac seeing each other in the owner's real Drive.

## Queue editing (parity with Android, 2026-12-04)

Android's rules come from `Media3QueueController` (`addItemsToQueue`, `moveQueueItem`, `removeQueueItem`,
`clearUserQueue`, `skipToQueueItem`), `AppleMusicMedia3Player` and `ui/component/QueueSheet.kt`. The Mac keeps the
queue on the JVM (`player/PlayQueue.kt`, the source of truth; both players use it) and edits the native queue in
place, so the song that plays never stops or jumps (`docs/mac-player.md`, "Queue edits").

| Android | Mac |
|---|---|
| **Play next** (track menu; album / playlist / artist menu for all its songs): right after the current song; several in a row → the last one added plays first; snackbar "N songs will play next" | the same (`YoinApp.playNext`, `DesktopPlayer.playNext`), same snackbar |
| **Add to queue**: after the user-added songs that follow the current one ("Next in queue"), before the rest of the album / playlist; snackbar "Added N songs to the queue". Apple Music on Android can only append there (MusicKit for Android: after current or at the end) | the same for every source — MusicKit on macOS can insert anywhere in its entries, so Apple Music follows the Subsonic rule |
| Nothing playing: the songs go into the idle player, nothing starts | the same: they become the queue, paused; Play starts them |
| **Queue sheet**: Now playing · Next in queue (Clear) · Next from: album / Next up; played songs hidden | the queue card: Playing from <album or playlist> · Now playing · Next in queue (Clear) · Next from: <name> / Next up (Next up once the queue holds songs the album didn't bring) |
| **Remove**: swipe a row left; any song but the current one | hover ✕, right-click → Remove from queue, or Delete / ⌫ over the row; not the current song |
| **Move**: drag a row's handle within its part (queued or the rest); Media3 `moveMediaItem(from, to)` | drag the row (hover shows the handle) within its part; same semantics |
| **Clear** (Next in queue): removes every user-added song still to play | the same (`clearQueued`) |
| **Tap a song**: plays it from its start | click a row (or right-click → Play) |
| **Shuffle**: Media3 inserts added songs at random points of its shuffle order; no reordering while shuffled ("Shuffle is on: turn it off to reorder songs."), removing works | the Mac's queue *is* the play order while shuffled, so Play next plays next and Add to queue lands after Next in queue; added songs join the unshuffled order right after the song they follow, so turning shuffle off keeps them there; turning shuffle **on** keeps Next in queue right after the current song, in order, and shuffles only the rest (YOI-34: Media3 and iOS deal them out with the rest) — the engine keeps what it preloaded for them; no reordering while shuffled (same hint), removing works |
| Apple Music: remove only, no reordering (MusicKit for Android) | Apple Music can be reordered too (MusicKit's entries on macOS) |
| Spotify: Play next and Add to queue both append to Spotify's queue (App Remote `queue(uri)`: after earlier additions, before the rest); the sheet is read only | the same (`POST /me/player/queue?uri=`); the queue card shows Spotify's queue read only (no ✕, drag or Clear); a click restarts the album / playlist at that row (Android `restartAt`) |

## Spotify (Connect remote, parity with Android, 2026-12-04)

Yoin is the UI, the library and the remote; the audio plays in the Spotify app (this Mac's or another's) or on any
Spotify Connect speaker, driven through the Web API's player endpoints. Code: `spotify/` (`SpotifyAuth.kt`,
`SpotifyHttp.kt`, `SpotifyApi.kt`, `SpotifyLibrary.kt`, `SpotifyConnectPlayer.kt`, `SpotifyStartPlan.kt`,
`SpotifyQueueMirror.kt`, each naming its Android source), `player/RoutingDesktopPlayer.kt`, `shell/SpotifySheets.kt`.
Android's code stays in `app/` (it depends on OkHttp / Room / App Remote); the Mac ports the pure parts.

| Android | Mac |
|---|---|
| Account: the user's own Client ID (Settings › Spotify, `spotifyClientIdFlow`; none built in), PKCE, redirect `yoin://auth/spotify/callback`, Android's scope list; tokens encrypted per profile | the same Client ID rule, PKCE, redirect and scopes; the **Add Spotify** sheet (Android's intro rows and copy, the redirect URI with a copy key); the browser signs in and comes back to a one-shot listener on `127.0.0.1:43819` (YOI-95; it was `yoin://…` through `CFBundleURLTypes` / AWT `setOpenURIHandler`, which still handles other `yoin://` links); state checked; tokens in the login Keychain, the Client ID in settings |
| Refresh: coalesced, rotated refresh token saved; `invalid_grant` → profile needs reconnecting | the same (`SpotifyTransport`); the account shows "Sign in again" in Settings, snackbar "Spotify access expired. Reconnect in Settings." |
| Library: saved albums, playlists, followed + library artists, Liked Songs, album / playlist / artist pages, search; Development Mode's 403 on others' playlists opens the page without songs; in-memory single-flight caches + Room mirror | the same calls and rules; in-memory caches for the session (no persistent mirror; Settings › Reload library drops them) |
| Start: `PUT /me/player/play` with the album / playlist / Liked Songs (`spotify:collection:tracks`) context at the song's URI (a playlist's proven raw offset), else the plain list (100-song window, 20 back); then the saved play mode | the same plan (`spotifyStartAttempts`, `startWindow`); then shuffle / repeat from Yoin's mode, only the setting that differs |
| Target: the device playing elsewhere, else this phone's Spotify (App Remote) | the device picked in Devices, else the active one, else the Spotify app on this Mac (Connect device named after the Mac); with devices but none of those: "Pick a Spotify device to play on." + Devices; with none: "Can't reach Spotify. Open it, come back, and this song plays." + **Open Spotify** (`open -b com.spotify.client`, only on that click), then the waiting start plays on the first device that appears (30 s) |
| Pause / resume / next / previous / seek / shuffle / repeat / volume through App Remote or Connect | Connect: `/me/player/pause|play|next|previous|seek|shuffle|repeat|volume` on the active device; Previous past 3 s restarts the song (the Mac's own rule); volume sent 150 ms after the slider settles (the device's volume, not saved as the Mac's) |
| Following: App Remote's `PlayerState`; `GET /me/player` every 2 s while driving another device | `GET /me/player` ≈ 1 s while the window is visible and playing, 3 s paused, 6 s with nothing active, 10 s minimised; a 429's Retry-After holds every request; a read that overlaps a command is dropped; a song outside Yoin's list adopts Spotify's queue (`GET /me/player/queue`) |
| Devices sheet: Spotify Connect devices, transfer | the bar's Devices card on a Spotify account: `/me/player/devices` (this Mac's marked, the active one checked), click = `PUT /me/player {device_ids, play}`; the Devices key's tooltip names the device playing |
| Premium: "Spotify Premium is required for in-app playback." | the same text on 403 PREMIUM_REQUIRED (no second start attempted); Settings shows "Premium required" for a free plan (`/me` product) |
| Busy (429): "Spotify is busy right now. Try again in a moment." | the same |

**Verified** (2026-12-04, this Mac): `./gradlew :desktopApp:test` — `SpotifyAuthTest` (PKCE vector, authorize URL,
callback parsing, sign-in through a fake accounts server, state mismatch, declined, coalesced + rotated refresh, 401
retry, revoked, 429 gate), `SpotifyConnectPlayerTest` (album context + offset + device + mode, context → list fallback,
every transport command, mode mapping, debounced volume, queue additions, following / adopting, 429 Retry-After,
device transfer, Premium, no device → Open Spotify → start, pick a device, queue-row restart), `SpotifyLibraryTest`
(album mapping, optimistic Liked Songs heart and its rollback, local-only score), `SpotifySheetsUiTest` (add sheet
through the browser and the callback; device picker list, transfer, Open Spotify only on click; PNGs). The real app
(`gradle run`, the silent local player) against `mock_spotify_desktop.py` only: sign-in, Home / Library / album pages,
play from an album, shuffle, volume, next, heart, Devices, a read-only queue with additions, Premium required, pick a
device, Open Spotify (the fake's stand-in) then the waiting start, Settings.

**Not verified with a real Spotify account** (nothing here signed in to Spotify, drove the Spotify app or played
audio): Spotify's real answers and timings (how fast `GET /me/player` reflects a command; relinked songs; Development
Mode limits on another user's app); the Mac Spotify app's Connect device name matching the computer name; volume on
devices that refuse it; the browser hand-off from the packaged, signed app. The owner's Spotify app must list
`http://127.0.0.1:43819/callback` among its redirect URIs (next to `yoin://auth/spotify/callback`, which Android and
iOS use) — sign-in on the Mac no longer goes through `yoin://` ("Sign-in redirects" below).

### Sign-in redirects (YOI-95, 2026-12-15)

macOS hands a URL scheme to whichever app claims it, and an old iPad build of Yoin running on the owner's Mac claims
`yoin` too: Spotify's `yoin://auth/spotify/callback` went there and the Mac app never saw it. Sign-in no longer depends
on a URL scheme:
- **Spotify**: always the loopback redirect (`SpotifyAuthConfig.usesLoopback`, `auth/LoopbackRedirect.kt`), as on
  Windows: `http://127.0.0.1:43819/callback` (any free port if that one's taken; Spotify accepts any port on a
  registered loopback path). **Register it** in the Spotify app (developer.spotify.com → the app → Edit settings →
  Redirect URIs) — Settings › Add Spotify shows it with a copy key. Signed-in accounts keep working (refreshing needs no
  redirect). `-Dyoin.spotify.urlScheme` / `YOIN_SPOTIFY_URLSCHEME` goes back to `yoin://` (development only).
- **Google** (cloud sync): Google takes loopback redirects only for a "Desktop app" OAuth client, not the iOS-type
  "Yoin Mac" — so the Mac uses the loopback redirect with the Desktop app client whenever the build has it
  (`yoin.google.desktopClientId` / `yoin.google.desktopClientSecret`; already in local.properties and the CI secrets,
  as Windows), and keeps "Yoin Mac" with its own scheme (`com.googleusercontent.apps.…`, not `yoin`) otherwise.
  A refresh token from an earlier "Yoin Mac" sign-in keeps refreshing through "Yoin Mac" (`GoogleSecret.clientId`
  records the client; none recorded = Yoin Mac on the Mac, `GoogleAuthConfig.clientFor`), so nobody is signed out; a
  new sign-in uses the Desktop client. Google needs nothing registered for loopback on a Desktop app client.
  `-Dyoin.google.urlScheme` keeps the URL scheme.
- `yoin://` links other than sign-in are still handled (`YoinApp.handleOpenUri`); Info.plist keeps both schemes.
- Tests: `SpotifyAuthTest.should_useTheRegisteredLoopbackRedirect_onEveryOs`, `GoogleAuthTest.should_signInOnTheMacThroughLoopback_…`,
  `…should_refreshAMacTokenThroughItsOwnClient_afterSwitchingToTheDesktopClient`, `SpotifySheetsUiTest` (the sheet's URI).

**Home when one library endpoint fails (YOI-95, 2026-12-15).** On the owner's Mac a Spotify account's Home said
"Couldn't load this page" while search worked; the log said only `library read failed: LibraryException`. Home's
Recently Added (`recentlyAdded` → `GET /v1/me/albums`, which also feeds Jump Back In's frequent half and Library's albums)
was the one read not caught, so one endpoint took the page down. Now:
- the log line names the failure: `LibraryException.describe` — the reason, the HTTP status and the endpoint's path
  template (`GET /v1/me/albums`, never a URL with its query or a token), and Spotify's message (`library read failed:` from
  Library, `Home newest read failed:` etc. from Home);
- Home reads its four parts (recently played, recently added, frequent, playlists) each on its own; a part that fails
  leaves its section with one line, "Couldn't load this section just now. · Try again" (Recently Added for its read, Your
  Playlists for theirs, Recently Played for the history, Jump Back In only when both of its reads failed); the page fails
  only when every read failed. `HomeSectionFailureUiTest` (the fake answering 403 / 429 on `me/albums` only, PNGs),
  `SpotifyLibraryTest.should_sayTheStatusAndEndpoint_…`.
- Which endpoint, and why: Spotify's February 2026 development-mode changes (and the December 2026 "Personal" tier
  changelog) keep `GET /me/albums`, `/me/tracks`, `/me/playlists`, `/me/following`, `/me/player/recently-played` and
  `/me/top/{type}`; what went were the batch reads (`GET /albums?ids=`, back in December), `/browse/*`,
  `/artists/{id}/top-tracks`, `/users/{id}…`, the per-type save / contains calls (Yoin already uses `/me/library`) and
  `/playlists/{id}/tracks` (Yoin uses `/items`). So `/me/albums` isn't gone; the likely cause is **429**: the first
  read of a session pages Liked Songs (up to 40 calls), saved albums (up to 20), playlists and followed artists at once
  plus album pages for Memories, which a Personal-tier app's rate limit refuses; after a 429 the transport holds every
  call until Retry-After (the three failures 2 s and 9 s apart in the log fit that). A 403 on it would mean the token
  lacks `user-library-read` (sign in again). The next log line on the owner's Mac will say which.

## Spotify in the background, hidden (M1, 2026-12-15)

Settings › Accounts, under the Spotify account: **Play through Spotify in the background (hidden)** (off by default;
Mac only — `SpotifyAppHost.supported` is false on Windows or without the Swift library, and the row isn't shown).
With it on, Yoin can be the only interface while the Spotify app plays out of sight. Code: `spotify/SpotifyBackground.kt`
(host, hide rule, watch), `SpotifyConnectPlayer` (`startInBackground`, `awaitThisMac`, `playOnLaunched`,
`playOnThisMac`), `mac/YoinMacPlayer/Sources/YoinMacPlayer/BackgroundApp.swift` (the AppKit calls), Settings
(`SpotifyBackgroundSetting`), Devices (Play on this Mac).

- **When**: a Spotify song is started (or resumed) and Spotify reports no active device, nothing was picked in Devices,
  and this Mac's Spotify isn't listed yet — even if other idle devices are listed (instead of "Pick a Spotify device").
  Or Devices › **Play on this Mac** (shown in place of Open Spotify while this Mac isn't a device). With a device
  already playing (the phone, a speaker) or this Mac's Spotify already listed, nothing changes.
- **Launch**: `NSWorkspace.openApplication` for `com.spotify.client` with `activates = false`, `hides = true`,
  `addsToRecentItems = false` (`open -g -j -b`). A Spotify that is already running is left exactly as it is. Snackbar:
  "Starting Spotify in the background…".
- **Wait**: `GET /me/player/devices` every 1.5 s for up to 30 s (after any Retry-After) until this Mac's device is there —
  the one named after the Mac, else the one new computer that wasn't listed before the launch (`is_restricted` devices
  are never picked).
- **Transfer and play**: `PUT /me/player {device_ids:[mac], play:false}` (from Play on this Mac: `play` = whether it was
  playing), then the waiting start (`PUT /me/player/play?device_id=…`) as before; a just-started app answering "no device"
  is tried twice more, 1.5 s apart. Only endpoints the remote already used; tokens, 401 refresh, 429 / Retry-After and
  Premium as everywhere else.
- **Hide rule** (`SpotifyHideRule`; the watch reads Spotify's state every 200 ms): Yoin hides Spotify again
  (`NSRunningApplication.hide()`, as ⌘H) when it comes forward or puts a normal window on screen, but only (1) if Yoin
  started it this time, (2) within 20 s of that start, (3) unless the user clicked or pressed a key outside Yoin's window
  in the last 1.5 s after the start (a Dock click, ⌘-Tab, a click on Spotify — the system's "seconds since last event",
  compared with Yoin's own last click from an AWT listener; watching then stops for good), (4) at most 3 times. Open
  Spotify and Open in Spotify end the watch at once; turning the setting off does too. After that Spotify is an ordinary
  app: the Dock icon (which stays — Spotify's bundle is never touched) shows it.
- **Failures**: Spotify not installed → the setting says so with **Get Spotify** (spotify.com/download/mac) and the
  switch is off; at play time the old "Can't reach Spotify… Open Spotify" applies. Launch failed or no device within 30 s
  → "Spotify didn't start in the background. Open it to play." + **Open Spotify** (the song stays waiting and plays once
  a device appears, as before). Free plan → "Spotify Premium is required…". Busy → the usual 429 message.
- **Dev**: against `mock_spotify_desktop.py` (`yoin.spotify.apiBase`), the "launch" posts the fake's
  `/_dev/open-spotify` instead; the real app is never started or hidden. `SpotifyBackgroundTest` (rule, watch, player
  flow on `FakeSpotifyServer` + a fake app), `SpotifyBackgroundUiTest` (Settings on / not installed / hidden, Devices'
  Play on this Mac; PNGs), Swift `BackgroundAppTests` (a bundle id that doesn't exist only).

**Not verified with the real Spotify app** (needs the owner's session): whether Spotify honours `hides` on launch or
shows its window anyway (the rule covers it), how long its Connect device takes to appear, and whether it still shows a
login / update window that needs the user.

## Apple Music queue: "Prepare queue failed with unexpected start item"

`ApplicationMusicPlayer.Queue(for:startingAt:)` + `prepareToPlay()` fails with
MPMusicPlayerControllerErrorDomain 6 for some albums and playlists (every song of BREAK EVEN - EP,
Detour, MAMIHLAPINATAPAI, J-Pop Now on this Mac, macOS 27.2) although every catalog id resolves, is
unique and has play parameters; the same queue without a start item prepares fine, and the same album
sometimes succeeds on a later try. MusicKit doesn't match the start item against the entries it built.
`MusicKitEngine.prepareQueue` now falls back to queueing all songs without a start item and moving
`queue.currentEntry` to it (or, if MusicKit dropped entries, starting the queue at the start item and
reloading when the user goes back past it). `YOIN_MK_NO_START_ITEM=1` forces the fallback,
`YOIN_MK_DEBUG=1` logs the queue. Album / playlist tracks that aren't songs (music videos) are no
longer rows (`AppleMusicMapper.song`).

## Navidrome playback and the scrapbook About (Mac 0.8 WP5, WP6)

- **Settings › Playback › Streaming quality**: Original / 320 / 192 / 128 kbps chips (Android's choices without Auto)
  and a note on what they do; the rules are in `docs/mac-player.md` ("Stream quality"). Ogg / Opus / APE / WMA… play
  as MP3 transcodes.
- **A song that can't be played** is skipped with a toast ("Couldn't play “…”. Skipped to the next song."); three in
  a row stop with one ("Couldn't play 3 songs in a row, so playback stopped."). **A dropped stream** shows "Connection
  lost. “…” carries on from here when it's back." and resumes where it was.
- **Plays reach the server** (`scrobble`), so the phone's Home shows what the Mac played.
- **OpenSubsonic `reportPlayback`** (as Android): a server that lists the `playbackReport` extension hears each song
  start, play, pause, seek and stop with its position (ignoreScrobble=true; the play itself still goes through
  `scrobble`); a plain Subsonic server keeps hearing "now playing" only. The extension is asked once a session, a no
  again after ten minutes.
- **Play-mode changes** mid-song keep the hand-over to the next song gapless on Navidrome songs, and on Apple Music
  songs since YOI-34 (MusicKit's entries rewritten in place); repeat one loops in the engine without a reload or a gap
  (`docs/mac-player.md`, "Routing and queues").
- **The phone's album About on the scrapbook**, read only (no AI on the Mac): cloud sync now keeps `album_about`
  (`MacAlbumAboutSyncAdapter`: :shared's `AlbumAboutSyncAdapter` per language over the store's `albumAbouts`; every
  language kept, never rewritten — the Mac relays the phone's versions as they are; the language shown is the one
  the phone wrote last). At the scrapbook's head: "Released <date>" (not beside the list, which ends with it) and Android's credits line (the service's label
  first, then producer · mastering · recorded … from the phone, :shared `YoinAlbumAbout`); after the stickies, in
  Android's place and forms: the tertiary About card (✦ About, four lines, Read all — opening it in place shows the
  whole paragraph, the questions asked on the phone and where it came from), the newest question as the card when
  there's no paragraph, or the dashed ✦ circle (its tooltip says to generate it again on the phone) when the AI knew
  nothing. Dark themes with a bright tertiary container get a deep card with light ink (Android `albumAboutRoles`).
- **Apple Music's own album notes** (YOI-34): an Apple Music album's `editorialNotes` (a library album's through its
  `catalog` relationship, `include=tracks,catalog`; `standard`, else `short`, as plain text by :shared
  `YoinAlbumAbout.editorialNotes`) are the card's paragraph before the phone's AI one, as on Android: no ✦, "Apple
  Music" after About, "Apple Music's own notes on the album." when opened; the label falls back to the catalog's too.
  The Mac still writes no AI About or Ask itself: there is no AI provider (Gemini key, on-device model) on the Mac, so
  generating, regenerating and asking stay on the phone. `AppleMusicEditorialNotesTest`,
  `PlaybackAboutUiTest.scrapbookAboutFromApplesNotes` (PNGs light and dark).
- **Checked**: `MacPlayerRobustnessTest` (stream URLs per quality and format; skip, three in a row, a song ahead;
  reconnect with back-off, pause while reconnecting, a stall; gapless mode changes), `MacScrobblerTest`,
  `MacCloudSyncTest.should_showThePhonesAlbumAbout_readOnly_andRelayItUnchanged` (Android-format records from a seeded
  Drive file), `AlbumAboutViewTest`, `PlaybackAboutUiTest` (the setting's click reaching the next stream URL, the skip
  toast from the player's own error path, the About card and Read all; PNGs light and dark), `swift test`. The real
  app (`gradle run`, the real AVQueuePlayer at volume 0 against `mock_subsonic_desktop.py --odd-formats --silent
  --record`, 2026-12-05): the Opus song streamed as `format=mp3&maxBitRate=320` and played; shuffle and back mid-song
  rewrote the queue in place (`YOIN_AV_DEBUG`: "replace from 1", no reload); `scrobble` submission=false at the
  start and submission=true at 95 s of the 190 s song in the record; the 404 song was skipped to the next.
- **Not verified**: a real network drop or sleep / wake (the reconnect path ran in tests only); a real Navidrome's
  transcodes and seeking inside one; Apple Music's editorial notes against the real API (read from a fake only).

## Mac basics: menu bar, About, licenses, window (Mac 0.8 WP7, 2026-12-05)

- **Menu bar** (`app/MacMenus.kt` builds it from the app's state, `shell/MacMenuBar.kt` draws it as macOS's own bar
  through Swing's screen menu bar). The app menu is macOS's: **About Yoin**, **Settings… ⌘,** (`java.awt.Desktop`'s
  about / preferences handlers), Services, **Hide Yoin ⌘H**, Hide Others, Show All, **Quit Yoin ⌘Q** (the quit handler
  flushes the store and stops the player). Then:
  - **File**: Close Window ⌘W.
  - **Edit**: Undo ⌘Z, Redo ⇧⌘Z, Cut ⌘X, Copy ⌘C, Paste ⌘V, Select All ⌘A — a click sends the chord to the focused field.
  - **View**: Home ⌘1, Library ⌘2, Search ⌘F, Back ⌘[, Forward ⌘], Expand / Collapse Library ⌘B, Show / Hide Lyrics,
    About and Note ⇧⌘P, Focus ⌘L (checked).
  - **Playback**: Play / Pause (Space; the label follows the player), Next Song ⌘→, Previous Song ⌘←, Shuffle (checked),
    Repeat › Off / All / One (the phone's modes: shuffle always loops, so Off is greyed while shuffled), Increase /
    Decrease Volume ⌘↑ ⌘↓ (tenths), Mute, Like ⌘D (checked when liked), Add to Playlist… ⇧⌘D, Write a Note at This
    Second ⌘N; disabled with nothing playing.
  - **Window**: Minimize ⌘M, Zoom, Yoin ⌘0 (the main window, checked while shown), Bring All to Front.
  - **Help**: Yoin Help (the docs site, only on that click), Keyboard Shortcuts (the ? sheet), Open-Source Licenses, Show
    Error Log in Finder (selects `yoin.log`; "Report a problem").
  - Keys: while a Yoin window is key, every key goes to Java first and `handleShortcut` takes it, so each key equivalent
    in the bar is also one of the window's shortcuts (`MacMenusTest` checks every one; ⌘W ⌘M ⌘0 ⌘↑ ⌘↓ are new). A menu
    item reached through its key does nothing itself; a click runs it, reading the command afresh. The About and
    licenses windows take ⌘W ⌘M ⌘0 ⌘, and the playback chords; ⌘C / ⌘A stay with their selectable text. The ? sheet
    lists ⌘↑ ⌘↓, ⌘, and ⌘W.
  - **Dock**: the icon's menu has Play / Pause, Next Song, Previous Song. A bar is also installed as macOS's default
    (`Desktop.setDefaultMenuBar`), so with the main window closed Playback and Window › Yoin still work.
- **Closing the window keeps the music playing** (the owner's default, as Music.app): the red button or ⌘W hides the
  main window and flushes the store; Yoin stays in the Dock and plays on; clicking the Dock icon (`AppReopenedListener`),
  Window › Yoin ⌘0 or a second launch brings the window back; ⌘Q quits. While hidden the Spotify state isn't polled.
  On Windows the close button and Ctrl+W both quit (`closeMainWindow`), and the ? sheet says so.
- **Window frame per display** (`app/WindowFrames.kt`, `Settings.windowFrames` / `windowScreen`): the size and place are
  kept for the display the window settles on (keyed by the display's bounds, 0.6 s after a move or resize, not while
  zoomed or minimised); at launch the last display's frame if it's connected, else one saved for a connected display,
  else 1440 × 900 centred; always clamped into the display's usable area (below the menu bar, above the Dock) and the
  960 × 620 minimum. Left maximised (`Settings.windowMaximized`), it reopens maximised on that display and un-maximises
  to the kept frame; full screen isn't kept. A dev size (`yoin.windowWidth/Height`) wins and isn't kept.
- **About window** (`about/AboutWindows.kt`, a window of its own: it opens with the main one closed): the app's mark,
  Yoin, **Version 0.8.0 (build)** and the commit, what Yoin is, Open-source licenses, Website / Source code (open only on a
  click), the copyright and Apache 2.0, the Java runtime it runs on. Settings shows the version with About Yoin / Open-
  source licenses keys. The numbers come from `yoin-build.properties` (Gradle `generateBuildInfo`: 0.8.0, the commit
  count as the build, `-Pyoin.buildNumber` overrides). **Bundle version**: jpackage refuses a version starting with 0,
  so the app is built as `packageVersion` 1.0.0 and `patchMacInfoPlist` writes `CFBundleShortVersionString` 0.8.0 and
  `CFBundleVersion` before `signMacApp` signs; the DMG path (`scripts/mac/release-dmg.sh`) uses the same task.
  The same task copies `desktopApp/macos/zh-Hans.lproj/InfoPlist.strings` into the bundle, so the Apple Music and
  Local Network prompts are in Chinese on a Chinese Mac (YOI-141).
- **Open-source licenses** (`about/OssCatalog.kt`, the licenses window: components down the left, the chosen one's
  copyright, licenses, Maven modules with versions and every license text in full, selectable). From the dependency
  graph: Gradle `generateOssModules` walks `runtimeClasspath`, reads each module's POM `<licenses>` and writes
  `oss/modules.tsv` (142 modules now); a module without a license it knows fails the build. `OssCatalog` groups them
  (Compose Multiplatform, Jetpack / AndroidX, Skiko, Kotlin, kotlinx, JetBrains annotations, Ktor, OkHttp + Okio, JNA, JBR
  API, JSpecify, SLF4J) and adds what isn't a Maven module: the **Java runtime** (GPL 2.0 with the Classpath Exception;
  every notice in its own `legal/` folder, which the jlinked runtime keeps — FreeType, HarfBuzz, libpng, zlib, ICU…),
  **inside skiko's native library** Skia (BSD 3) and what Skia builds in (Expat, HarfBuzz, ICU, libjpeg-turbo, libpng,
  libwebp, zlib, Wuffs, PIEX, DNG SDK — read from the shipped dylib's strings), **libffi** inside JNA, the **Public Suffix
  List** inside OkHttp (MPL 2.0), **Google Sans Flex** (OFL 1.1), **Yoin Symbols** (MIT), and the code `:shared` ports
  (Material Color Utilities, AndroidX Palette; Apache 2.0). The texts are in `desktopApp/src/main/resources/licenses/`
  (the projects' own license files). No Material Symbols / icons are bundled (every icon is Yoin Symbols). The Swift
  player is Yoin's own and links only Apple's frameworks. `OssCatalogTest` checks every module is named and every text
  is there.
- **Reduce motion** (`theme/ReduceMotion.kt`, Swift `yoin_reduce_motion`): macOS's setting (on Windows, Animation
  effects turned off, `SPI_GETCLIENTAREAANIMATION`), read when a window comes
  forward and every 5 s, honoured where Android's reduced profile is: spatial springs settle as the effects springs of
  the same speed (no overshoot), pages, Focus, popovers, dialogs, tooltips and toasts fade without growing or rising,
  and Focus's aurora and dot waves stand still. `ReduceMotionTest`.
- **Checked** (2026-12-05, this Mac): `MacMenusTest`, `WindowFramesTest`, `OssCatalogTest`, `ReduceMotionTest`,
  `AboutWindowsUiTest` (PNGs), `swift test` (`AccessibilityTests`). The real app (`gradle run`, the silent fake player,
  the mock server), driven through macOS accessibility (no pointer): every menu opened and captured in en and zh; ⌘W
  hid the window, the app stayed up with Playback still saying Pause, a Dock click brought it back; Settings… from the
  app menu; Quit Yoin quit; the next launch reopened at the saved frame; About and the licenses window light and dark.
- **Not done**: the app menu's own items are AWT's and stay English in a zh run, under `gradle run` and in the packaged
  app alike (the packaged JBR 25 also says "Preferences…" where `gradle run`'s JBR 21 says "Settings…"; only "Quit and
  Keep Windows" comes in Chinese) — localizing them needs the bundle's lproj / a custom app menu (WP8 or later); `gradle run`'s Dock tile says "java"
  and has Java's icon; Edit's menu clicks forward the chord to the
  focused field and weren't tried with a real field; the Help menu has no search field (AWT).

**App icon (2027-01-02)**: `desktopApp/icons/Yoin.icns`, the iOS icon on macOS's icon grid (an 824 px rounded square in
1024 px, with the template's shadow). Made by `swift scripts/mac/make-icon.swift <AppIcon-1024.png> <out.icns>`; run it
again when the iOS icon changes. Windows has its own `Yoin.ico`.

## Accessibility and localization (Mac 0.8 WP9, 2026-12-05)

Checklist and findings (VoiceOver = what Compose desktop hands macOS's accessibility; keyboard = Tab / ⇧Tab):

| Area | Before | Now |
|---|---|---|
| Icon-only keys (`RoundKey`, the bar's keys, play key) | named through their icon, no role | named, Button role, a focus ring (`focusRing`: 2 dp primary) |
| Bar cover + arrow (panel toggle) | no name (a picture and an arrow) | "Open / Close lyrics, About and Note", Button, focus ring |
| Score ring | named, gesture only | an adjustable 0–10 in tenths (VoiceOver can rate without the hold), read as "Score 8.6", Clear score as an action |
| Heart | named, gesture only | Button with a click action; Add to playlist in its right-click menu (YOI-61) |
| Volume, song position | no semantics | sliders read in percent and seconds ("Volume" 64, "Song position" 60 of 0–247; macOS reads a slider value as a whole number, so 0..1 read as 0 / 1), stateDescription "64%" / "1:00 of 4:07", VoiceOver increment / decrement step 5 % / 5 s (`sliderSemantics`' `onStep`: JBR's actions 0 / 1 are click / long click); the wave indicator's own 0..1 node is cleared |
| Rail covers (collapsed: covers only) | no name | "Title, Artist / Playlist / Artist", selected when open, "Playing", Play as an action, focus ring |
| Chips (Library filters, Appearance, Streaming quality) | text only | Tab role with selected state, focus ring |
| Panel tabs (Lyrics / About / Note) | text only | Tab role, selected |
| Album rows' heart, toast ✕, note Send, the scrapbook's dashed sticky | no name | named ("Like" / "Add to Apple Music library", "Close", "Save", "Stick an album note") |
| Home cards (`hoverCard`) | text | Button role, focus ring |
| Focus order | composition order | top row → rail → page → panel → bar (composition order); popovers, menus and dialogs keep their own keys (`KeyLayer`) |
| Strings | key sets equal by eye | `StringResourcesTest`: en and zh have the same keys, no empty text or plural item, the same placeholders |
| Hard-coded words | the ? sheet's key caps (Space, Click, Double-click, Right-click, Hold ◯ / ♥, Hover, Move) and the play key's tooltip were English in zh | localized (`kc_*`); what stays literal is names (Spotify, MusicKit, license names and texts, Esc / ⌘ caps) |

zh copy follows `docs/i18n/zh-glossary.md` (资料库, 首页, 播放列表, 剪贴簿…); the menu bar uses macOS's own zh words
(文件 / 编辑 / 显示 / 窗口 / 帮助, 拷贝, 前置全部窗口). Android ships en and zh-CN only, so there is no ja. `AccessibilityUiTest`
checks every clickable control in the bar has a name, the ring / volume / position adjust from accessibility, the
heart's actions, and Tab focusing a named control. **Not verified**: a real VoiceOver pass (Compose desktop's macOS
accessibility bridge is limited; the semantics are in place but VoiceOver wasn't run); pages beyond the bar weren't
audited control by control (rows with text are read by their text).

## Release DMG: signed, notarizable (Mac 0.8 WP8, 2026-12-05)

```bash
scripts/mac/release-dmg.sh                 # build, sign, pre-flight, notarize + staple (with the profile), DMG
scripts/mac/release-dmg.sh --skip-build    # sign what desktopApp/build/compose/binaries/main/app/Yoin.app holds
scripts/mac/release-dmg.sh --no-notarize   # stop before submitting; --out DIR, --copy-to DIR (see the header)
```

- **Output**: `<main checkout>/release/mac/Yoin-<version>-<commit>.dmg` (`release/` is git-ignored; a linked worktree
  writes to the main checkout's), plus `<name>.preflight.txt` and, once notarized, `<name>.notary-app.json` /
  `<name>.notary-dmg.json` (Apple's logs). Without the keychain profile the DMG is `…-unnotarized.dmg` and the script
  exits 2: Gatekeeper blocks it on other Macs, so don't hand it out. `-dirty` is added to the commit when tracked
  files differ from it. The script prints the SHA-256.
- **Steps**: `:desktopApp:patchMacInfoPlist` (the same `createDistributable` + `CFBundleShortVersionString` 0.8.0 /
  `CFBundleVersion` = commit count as the zip path; JBR SDK 25 as `yoin.jpackageJdk`, Android Studio's JBR runs Gradle)
  → a copy in `desktopApp/build/mac-release/stage` → sign inside out with the **Developer ID Application** identity
  of team M75T74PTC4 (by SHA-1; `YOIN_SIGN_IDENTITY` overrides), every signature `--options runtime --timestamp`:
  1. Mach-O files **inside jars**, found with `file` (not by name): today only JNA's
     `com/sun/jna/darwin-aarch64/` and `darwin-x86-64/libjnidispatch.jnilib`; extracted, signed and written back at
     the same path, so JNA extracts a signed copy to `~/Library/Caches/JNA/temp` as before. Skiko's dylib is already
     outside its jar (`Contents/app`, `skiko.library.path`).
  2. Every loose Mach-O: skiko, `resources/libYoinMacPlayer.dylib`, the runtime's 30 dylibs and `jspawnhelper`.
  3. The runtime bundle (`Contents/runtime`), then the app with `mac/entitlements.plist`.
  4. `codesign --verify --deep --strict --verbose=2`, `spctl -a -t exec -vv` ("Unnotarized Developer ID" until
     stapled).
- **Pre-flight** (what Apple's notary checks, run locally first): `codesign -dv --verbose=4` on the bundle and every
  Mach-O in it and in its jars (read back from the repacked jars); each must be Developer ID, team M75T74PTC4,
  hardened (`flags=…(runtime)`) and carry a secure `Timestamp=`. Any miss stops the run before anything is submitted.
  Today: 36 Mach-O, 0 problems.
- **Notarization** only through the owner's keychain profile: `xcrun notarytool submit … --keychain-profile
  yoin-notary --wait`. The owner creates it once, `xcrun notarytool store-credentials yoin-notary --apple-id <Apple
  ID> --team-id M75T74PTC4` with an app-specific password; the script never sees the credentials and checks for the
  profile with `notarytool history`. The zipped app is submitted and stapled first (so a copy dragged out of the DMG
  passes Gatekeeper offline), then the DMG is built from it, signed, submitted and stapled; `stapler validate` and
  `spctl -a -t open --context context:primary-signature -vv` close the run. A rejection prints the log's issues and
  stops.
- **DMG**: `hdiutil` UDZO (HFS+), volume **"Yoin 0.8.0"**, `Yoin.app` + an `Applications` link, no background yet;
  signed with the Developer ID (timestamped). ~75 MB.
- **Entitlements** (`mac/entitlements.plist`, on the launcher only; the libraries carry none). Each was tried:
  - `com.apple.security.cs.allow-jit` — **kept**. HotSpot writes its compiled code to MAP_JIT memory; without it the
    hardened app dies at launch (SIGTRAP in the JVM's startup, checked).
  - `allow-unsigned-executable-memory` — **not needed**: Apple-silicon HotSpot uses MAP_JIT, and JNA's callbacks
    (libffi trampolines) ran without it (a JNA `qsort` callback inside the hardened app, see "Checked").
  - `disable-library-validation` — **not needed**: everything the process loads from the bundle, and JNA's extracted
    `libjnidispatch`, is signed by the same team; Apple's frameworks are platform binaries.
  - `network.client` — not added: it is an App Sandbox key and Yoin isn't sandboxed (no effect).
  - `device.audio-input` — not added: Yoin only plays; output needs no entitlement.
  - `automation.apple-events` — not added: Yoin sends no Apple Events (Spotify, Finder, System Settings and the
    browser are opened through `open` / `Desktop.browse`, i.e. Launch Services).
  - MusicKit needs none (the spike played under the hardened runtime with only the JIT keys,
    `docs/mac-compose-spike.md`); `NSAppleMusicUsageDescription` is in Info.plist.
- **Checked** (2026-12-05, this Mac, before notarization): the pipeline end to end without the profile (it isn't
  created yet); verify `valid on disk` / `satisfies its Designated Requirement`; `spctl` rejected as "Unnotarized
  Developer ID" (expected); the mounted DMG holds `Yoin.app` (verifies `--deep --strict`) and the link. The signed,
  hardened app launched with an empty data dir: window drawn (skiko), `libYoinMacPlayer.dylib` and JNA's
  `libjnidispatch` loaded under library validation; with a test agent (`JAVA_TOOL_OPTIONS=-javaagent:…`) a child
  process started through `jspawnhelper` and a JNA callback ran. Same app signed without `allow-jit`: crash at launch.
- **Not done**: notarization itself (needs the profile); the WP8 acceptance on a second account or VM with the
  quarantine flag; the Apple Music consent prompt after re-signing; `yoin://` and Google's redirect into the
  notarized app; a DMG background; Intel (the app is arm64 only). `signMacApp` stays the quick, unhardened dev path.

## Lyric translations (Mac 0.8 WP11, 2026-12-05)

Android's Translate (`NowPlayingLyricsController.translateLyrics` + `LyricsRepository.translateLyricsWithProvider`)
without the AI step (`data/LyricTranslation.kt`, `YoinApp.translateLyrics`):

- **Key**: 文A (Yoin Symbols' animated translate painter, turning while it fetches, lit while shown) in the right
  panel's header on the Lyrics tab and among Focus's lyric tools; one state for both; ⌘T; View › Translate Lyrics (checked while shown);
  ? sheet. Enabled once there are lyrics.
- **Flow** (Android's): a translation already in → show / hide. Else, with a Chinese translation language: Chinese
  lyrics already → "Lyrics already appear to be …"; the current provider (QQ / NetEase / Huawei) asked for its own
  translation by the song id the lyrics came with (`:shared LyricsRegistry.fetchTranslation`, aligned by timestamp in
  `LyricTranslations`) → "Lyrics translated"; none → the next automatic provider that has one is offered in a 10 s toast
  ("NetEase translation is available" · Switch: lyrics and translation replaced, "Lyrics translated from NetEase").
  Server or LRCLIB lyrics → "No <language> translation for these lyrics"; with a non-Chinese language (Android's AI
  path) there is no key, ⌘T does nothing and the menu item is off (`YoinApp.translatesLyrics`); every provider
  failing → "Couldn't reach the lyrics services". Off at every song change (Android resets it
  too); a translation stays with the song for the session (Android also caches it in Room — the Mac doesn't persist it).
- **Display** (Android `LyricsFullscreenPane.LyricRow`): a second line under each translated line, 0.68 of its size
  (bodyLarge under headlineSmall), Medium on the current line / Normal elsewhere, the line's colour at 82 % / 70 %,
  4 dp above; lines without one show none. Opening and closing is one movement (YOI-250, `shell/LyricsSeat.kt`): one
  value, 0 … 1 on `swapSpec` (≈ 300 ms, critically damped), opens the room under every line at once; the words fade in
  from 35 % of it, in their place. The sung line's own words keep their middle on the seat in the same frame, so the rows
  above it move up and those below down; the song moving on adds its glide to it; words that come late open the same way;
  turned round halfway it goes back from where it is. Scrolled by hand, the line at the seat is the one held. Lines break
  as their widest cut (the sung one's) from the start. Reduce motion: the room is there at once and the words fade.
  `LyricsTranslationMotionUiTest` reads it frame by frame.
- **Settings › Lyrics › Translate lyrics into**: Android's eight languages (`GeminiConfig.SUPPORTED_TARGET_LANGUAGES`).
  Default: the app language's (zh → Simplified / Traditional Chinese, else English). **Deviation**: Android defaults to
  English for everyone and sends non-Chinese targets to AI; the Mac has no AI, so for zh the default is the language it
  can serve. Synced with the phone (`translation_language`, an explicit choice only; the default isn't published).
- Tests: `LyricTranslationTest` (outcomes, Android's Chinese-text rule, the toggle, the switch offer),
  `LyricsLinksUiTest` (panel / Focus PNGs, Settings).
- The rest of WP11 (lyric tools: find / apply, select and copy) is in "Lyric tools" below.

## Lyric tools (desktop lyrics parity, 2026-12-16)

Android's `LyricsActionBar` + selection bar + search sheet, in the desktop's idiom (`shell/LyricsTools.kt`,
`shell/LyricsPopovers.kt`, `shell/LyricsCard.kt`, `app/DesktopLyrics.kt`, `app/LyricsSelection.kt`):

- **Tool pill** (replaces the lone Translate key): Find lyrics · Translate (⌘T) · Back to current line (only after the
  list was scrolled by hand; synced lyrics) · Select ✓. At the foot of the panel's Lyrics tab (the header has no room at
  312–360) and before Focus's leave key (stays while lines are picked).
- **Picking lines**: ✓ then click; or ⇧-click, ⌘-click (Ctrl on Windows) or a drag across lines from rest. A plain
  click outside select mode still seeks. Cap 15 (Android `MaxSelectedLyricLines`): the count reads "N / 15", red when a
  step is refused. The pill turns into the pick bar: Done (Esc) · count · Copy (⌘C, also Edit › Copy) · Lyrics card ·
  Edit lyrics. Copy text is Android's: a blank line where the pick skips part of the song, the translation under its
  line while shown, then "— Title / Artist"; select mode ends; toast "Copied N lines".
- **Right-click a line**: Play from here (synced) · Copy line / Copy picked lines · Share as image… (that line, or the
  pick it is in, as the lyrics card) · Select · Translate · Find lyrics… · Edit lyrics….
- **Find lyrics** (popover, 380): the title + artist query, one section per provider (QQ Music, NetEase, Huawei Music,
  LRCLIB; searching / no results / couldn't search per section), the one in use marked "In use", ↑↓ ↵, Paste lyrics….
  Apply fetches the result (`LyricsRegistry.fetchSelected`), keeps it as your pick for the song (LocalStore
  `lyricsPicks`, newest 400; it wins over the server's and the providers' lyrics from then on — Android's user-chosen
  cache that never expires), toast "Lyrics applied from X". Not synced (Android doesn't sync it either).
- **Edit lyrics** (popover, 440): the current lyrics as LRC; ⌘↵ applies them as a "manual" pick. The empty state offers
  Find lyrics and Paste lyrics.
- **Lyrics card** (Android's share sheet, lyrics tab, Classic): a popover drawn with the share toolkit
  (`com.gpo.yoin.desktop.share`: `ShareCardFrame(…, ShareRole.Lyrics)`, `ShareHead` / `ShareFoot`) — the Lyrics tones
  and Card / Story like the song and album images (the style row is the share popover's `ShareStyleRow`) — with Copy
  image and Save image… through `ShareCardExport` (Card 1440 wide, Story 1080 × 1920; `YoinShareCards.fileName`).
- **YOI-48**: the next two songs' lyrics are fetched once the queue holds still for 2 s; a song that starts while its
  fetch runs joins it. (The title card before the first line is not ported: the bar and panel show the title.)
- **YOI-70**: dragging the progress bar shows the lyrics at the drag point live (panel and Focus). No slide-up cancel:
  the desktop bar seeks on press (YOI-61).
- **Menus**: View › Find Lyrics…, Select Lyrics, Edit Lyrics… (no chords). The ? sheet lists ⌘C and ⇧ click · drag.
- Not ported: the card's other layouts / tones / Story format.
- **Sing** (the Mac only; Android's lyrics Sing key; design/hifi `lyrics.html` `sing=`): the lyric tools' last key
  (`shell/SingKey.kt`, in the pill of the right panel's Lyrics tab and of Focus). Off, the mic key ("Sing"); on, the
  short capsule (124 × 52 scaled to the pill's keys): a surfaceVariant track, the primary fill at the vocal level, the
  detent notch at the default 12 % (`SingGainCurve`), the mic on its left = Exit Sing. Click or drag along it (or the
  wheel) sets the level, snapping to 12 % near it; no % text. While the vocal is being separated the fill is faint and the
  tip says "Preparing Sing…"; once the vocal covers the next 4 s it turns solid and the vocal glides out over 950 ms.
  With Sing on and an Apple Music song playing, the capsule stays, its tip "Sing works with Navidrome and downloaded
  songs."; the next Navidrome song is sung. The key shows only for a Navidrome / Subsonic song (or with Sing already on):
  none for Apple Music or Spotify, as on Android; none on Windows (Sing there is phase 2); none while a DLNA speaker
  plays (it fetches the original stream itself; with Sing already on, the capsule's tip says so). A song without lyrics (and
  one whose lyrics are loading) has no tool pill, so the Lyrics tab keeps a pill of just the Sing key at its foot
  (`SingPill`): the state and the vocal level stay reachable, as Android keeps them in the player's rating column.
  Playback › Sing toggles it (checked while on); turning it on there also opens the panel on Lyrics (Android opens its
  lyrics page), unless Focus is showing it already. Accessibility: the capsule is a slider, "Vocal volume", whose value
  is the fill in percent (0–100; macOS reads a slider's value as a whole number), VoiceOver's increment / decrement
  step it 5 % (they reach Compose only as the node's first two actions, so they are its click / long-click semantics),
  as do ↑ / ↓ once it has focus (← → stay seek); the mic is a separate "Exit Sing" button. Tests: `SingUiTest` (the
  empty state's pill off → on → off, PNGs `sing-no-lyrics-{off,on}-{light,dark}`; the menu opening the tab; the
  slider's value, steps, set value, keys and the exit button). Settings › Playback › Sing cache shows the separated
  vocals kept and Clear. A failure turns Sing
  off with a toast (Android's "Couldn't prepare Sing for this song." / "Couldn't load the Sing model.") and a red mic for
  a moment. Engine and audio: [`mac-player.md`](mac-player.md#sing).
- Tests: `DesktopLyricsTest` (pick rules, copy text, apply kept and preferred, manual, prefetch, follow),
  `LyricToolsUiTest` (pill, select / copy / drag / menu, Find lyrics, Edit, card export, empty state, Focus; PNGs).

## Links and playlist editing (Mac 0.8 WP12, 2026-12-05)

- **Copy link** (Android's Share, as the clipboard; `YoinApp.copyLink`) in the track menu and the album / playlist /
  artist menu: the service's page — Spotify `https://open.spotify.com/<album|artist|playlist|track>/<id>`, Apple Music
  `https://music.apple.com/<storefront>/<album|artist|playlist|song>/<id>` for catalog ids only (digits or a `pl.`
  playlist; library ids have no page) — or on Subsonic a `createShare` link named like Android's share title ("Song —
  Artist", "Album – Artist", the playlist's name); a playlist the server won't share by id goes as its songs; a refusal
  (Subsonic error, HTTP 400 / 404 / 405 / 501) stops asking for the session and copies the name with Android's notice;
  no artists on Subsonic. "Link copied". **Deviation**: Android writes Apple Music songs as `/track/<id>`, which
  music.apple.com doesn't serve; the Mac writes `/song/<id>`. Android has no Yoin link format of its own (the
  `:shared/openin` parser is for links coming in), so none is made here.
- **Open in Spotify / Apple Music** (Android `openInLabel`, Launch symbol) where there is such a page: Spotify opens
  in the Spotify app as its `spotify:` URI when it's installed, else the browser; Apple Music pages go to the browser,
  which hands them to Music. Against the fake Spotify server nothing opens.
- **Playlist editing** (Android `PlaylistDetailViewModel` / `PlaylistDeletions` / TrackMenu), for playlists the user
  may edit (`LibraryItem.editable`: Subsonic not read-only and theirs, Spotify their own; never Apple Music): the page's
  new ⋯ key (and the cover's / Library's right-click menu) has **Rename…** — an anchored popover under the title with
  the name selected, Rename only when the trimmed name changed, ↩ / Esc; the new name shows at once, "Renamed", or the
  old name back with "Couldn't rename playlist" (Subsonic `updatePlaylist` name, Spotify `PUT /v1/playlists/{id}`) —
  and **Delete playlist…** — the confirm dialog ("Delete playlist?", "“X” will be removed from your library.",
  Delete); the page closes and the playlist leaves Library / Home / the rail at once, "Playlist deleted" or it comes
  back with "Couldn't delete playlist" (Spotify unfollows, as Android). A song's menu on its playlist page has
  **Remove from playlist** (by row: one copy of a song listed twice goes; Subsonic the copy nearest the row in the
  playlist as the server holds it now, Spotify by raw position with the page's `snapshot_id`); the row leaves at once,
  the page reads the playlist again in place, "Removed from X" with **Undo** (Mac addition: Android has no Undo here),
  which puts the song back at its position (Spotify `POST …/items` with `position`; Subsonic one `updatePlaylist` that
  takes the tail off and adds the song + tail back, relying on removals before additions, as Navidrome does). No
  reordering: Android has none.
- Mocks: `mock_subsonic_desktop.py` renames with `updatePlaylist` `name` and answers `createShare` (`/share/<n>`;
  `--no-shares` refuses); the test `FakeSpotifyServer` takes rename, position removals / inserts and playlist reads.
- Tests: `PlaylistEditsTest` (editable, rename, row remove + Undo, shares and refusal, Spotify / Apple Music URLs),
  `LyricsLinksUiTest` (⋯ menu, Copy link, Rename popover, Remove + Undo, delete dialog; PNGs light / dark).
- **Not done** (rest of WP12): save / remove an album in the library (Spotify, Apple Music); the Share elsewhere panel
  (song.link); Open in Yoin / incoming links.

## Share, share images and album links (2026-12-16)

- **Share…** in a song's and an album's menu (`shell/SharePopover.kt`, `Popover.Share`): Copy link (above), **Copy
  song.link / album.link** (Android `AggregateLinkClient.pageUrlFor`: `https://song.link/s/<spotify id>` or
  `/i/<apple id>`, album.link for albums; only items with a Spotify or Apple Music catalog page), and **Share as image**:
  the phone's images for the song (About as the Receipt, the note as Big type) and the album (About, your review and
  score), in the phone's tones and Card / Story, with a live preview; **Copy image** puts a PNG on the clipboard, **Save
  image…** opens the save dialog (`Yoin - <title> - <ms>.png`, Pictures). Rules and sizes are `:shared`
  `YoinShareCards` (Card 1440 px wide, Story 1080 × 1920).
- **The share-card kit** (`share/`): `ShareCardFrame`, `ShareCardTheme`, `ShareTone.colors`, `ShareHead` / `ShareFoot`
  / `ShareCover` / `ShareMark`, and `ShareCardExport` (`render` / `renderNow` off-screen through `ImageComposeScene`,
  `copy`, `save`, `writeTo`). The lyrics card builds on it.
- **Album links** on the album's scrapbook, under its notes (`pages/AlbumLinks.kt`, `data/AlbumLinkOptions.kt`):
  Android's hint ("You have 3 notes and a rating on another version", Not the same / Link them), the linked line with
  Unlink, and Link to… (likely matches first, search). Pairs use Android's ids, per account, synced both ways as
  `album_link` (`:shared` `AlbumLinkSyncAdapter`). The Mac has no `track_album_links`, so a song's notes and scores
  count toward an album only when the Mac saw the song played from it. **A linked copy's records show on the other
  copy** (Android `mergeLinkedScrapbook` / `linkedMarks`; `AlbumLinkData.view`, read only): its song scores and notes
  on the same songs (`mapTracks`; this copy's own score wins, notes add up), its album notes, its About where this
  copy has none, and its album score and review where this copy has none. Edits land where a note lives (note edits
  find a note by its id). Not merged: the copy's plays and Memory titles.
- **Song About** (`song_about`) syncs read only, every language kept (`sync/MacSongAboutSyncAdapter.kt`): shown under
  the song's About receipt ("From your phone") and used for the About image.
- **Not done**: no outbound Open in Yoin link (decided 2026-12-16: the phone has none either); no macOS share menu
  for now; the Share elsewhere tiles wait for PR #603; the other song layouts and the lyrics layouts (the lyrics card
  is built separately).

## Home: Echoes, Recently Played, the phone's layout (Mac 0.8 WP13, 2026-12-05)

- **The phone's layout.** Home's sections, order and switches are Android's own model (`:shared` `HomeLayout`, the same
  10-section catalog, `reconcile`, `forTwoColumn`, `moved` / `withEnabled` / `reset`, `homeEditStep`,
  `homePersistAction`), kept **per account** in `StoreData.homeLayouts` as Android's document (`HomeLayoutCodec`,
  `{"version":1,"sections":[…],"wide":{"pairs":[…]}}`) and synced as `home_layout` (`HomeLayoutSyncAdapter`; the cloud
  sync table above). A document from the phone is kept exactly as written: a newer build's sections, row presets,
  halves, units and keys ride along through a Mac edit. The Mac keeps its desktop composition (`pages/HomePage.kt`):
  the account's layout at Home's width (`forTwoColumn`: a never-customized layout shows Android's large-screen default
  in two columns), then the sections the Mac draws that have something today (Android's per-section `hasContent`),
  then the rows `homeFeedRows` makes of the layout's pairs (Activities | Jump Back In by default). All Memories' slot
  shows the Mac's Memories deck. Made For You shows Apple Music's personal mixes (`/v1/me/recommendations`, `pl.pm-…`,
  read again after ten minutes); Spotify's are phone-only (App Remote; the public Web API answers 404 for Spotify-made
  playlists since 2024-11-27), so a Spotify account's Home has no such row. On Your Other Accounts shows the albums the
  other accounts here played in the last 90 days (most played first, six an account, twelve in all, in turn), with the
  account's name; a click asks before switching (Android's notice), then opens it there (Android plays it; a card on the
  Mac only opens, owner 2026-12-16). Lyric Cards (Gemini Nano)
  aren't drawn on the Mac (their place and switch still sync; Edit Home says "Shows on your phone"). Each row's size
  (Android's S–XL as rows) is drawn for Activities, Jump Back In, Recently Added and the shelves; 回响 and the Memories
  deck keep theirs.
- **Edit Home** (`shell/Overlays.kt`): On Home (the shown sections in order, ↑ ↓, a switch; under the words ‹ n rows ›
  and, in two columns, Place beside previous / Make full width — Android's resize handle and pairing) and Hidden (a switch brings
  one back to its place), each with Android's supporting line; Restore default (Android's reset at Home's width: no
  row, which syncs as a delete — a layout holding a newer build's sections keeps them, as on Android). Edits are
  Android's edit steps at Home's width (two columns remember the pairs they show), written stamped now.
- **Migration**: the Mac's old one-for-all order (`Settings.homeBlocks`) becomes each account's layout once (its blocks
  in its order, in the slots they hold by default), stamped 0 so the phone's layout wins the first sync; an untouched
  Mac writes nothing.
- **回响 / Echoes** in Rediscover's slot (id `rediscover`), replacing the Mac's old "N months away" shelf:
  `data/MacEchoes.kt` turns the Mac's rows into `:shared` `YoinEchoes` inputs (song notes, album notes — the phone's
  synced ones too — and track scores as writings, every account that still exists, the active one first; library albums
  with a day-precise release date as releases: the active account's Library lists (Home reads them again when they are
  missing or older than 10 min, Library's rule; `LibraryItem.releaseDate` from Subsonic `releaseDate` / Spotify
  `release_date` / Apple Music `releaseDate`, kept in the library snapshot) and the other accounts' snapshots; this
  Mac's plays summed per album and day as listened days), each time a date in the Mac's zone. :shared decides
  everything else (Feb 29, ranking, the score merged into the same day's note, Home's cards / row split and mode).
  `pages/HomeEchoes.kt` draws Android's four layouts: **Cards** — each written echo a big card (cover-tinted container,
  the cover on its shape: Bun for an album, Circle for a song, the score cookie on the shape's band; eyebrow, title,
  byline, the words as a pull quote with every page as tall as the longest (≤ 4 lines), footer "Note · 2024", Open album
  in the cover's tone), stacked under a 480 column, cover-left from it; several page sideways (dots and ‹ › by the
  title with today's date, or a horizontal scroll) — then "Also today" and the row; **Row** (anniversaries, listened
  days, scores on their own); **Fallback** — Rediscover's picks (`data/Rediscover.kt`, Android's `RediscoverSelection`
  rules: rated or written about and not played here for 90 days, scored first, note cards for albums written about
  but never played here every third place, songs whose album is on the shelf left off, Recently Added's albums left
  out) with "N months away" / "N notes" on the band; **Hidden**. Tiles carry their label on the shape's band by
  `:shared` `YoinReleaseMarks.coverBand`. Clicks as Android: a writing opens its album's scrapbook (a song's note with
  the song in view: `Route.Album(…, focusTrackId, scrapbook = true)`), an anniversary or listened day the album, a
  Rediscover song plays, an album opens; another account's writing opens All Memories (since WP16, as the phone). Right-click is the album's menu; no double-click to play.
- **Recently Played** (`HomeFeed.recentlyPlayed`, Android `spliceRecentlyPlayed`): the service's recently played
  albums (Subsonic `getAlbumList2 type=recent`, Spotify's recently played tracks' albums, Apple Music `recent/played`),
  once each, without the albums Activities shows as album cards; a cover shelf.
- **Differs from Android**: (until WP14 album scores and reviews didn't echo or score Rediscover picks; they do now,
  see the WP14 section); a writing's album
  is known when this Mac played the song (or for an album note); plays are this Mac's, the newest 600; the empty day's
  "next anniversary" isn't shown (Android's Home doesn't either); no midnight precompute (computed on Home); no drag,
  sizes or pairing edits in Edit Home (the phone's are kept). Edit Home's rows drag to reorder since WP14.
- Tests: `HomeLayoutsTest` (Android's document, restore default, per account, a phone document's unknown parts kept
  through a Mac edit, the two-column default, the migration), `MacEchoesTest` (the words Android shows, the score merge,
  Feb 29, fallback / hidden, release dates), `RediscoverTest`, `HomeFeedTest` (Recently Played), `MacCloudSyncTest`
  (`home_layout` round trip with an Android-format record: kept byte for byte, the Mac's edit published as Android
  writes it, taken by another device, reset and the delete), `HomeEchoesUiTest` (Home in the phone's order, the cards,
  pager and clicks, the fallback row, Edit Home writing the document; PNGs light / dark).

## Album score and review (Mac 0.8 WP14, 2026-12-06)

Your own score and comment for an album, Android's album rating UX (`AlbumDetailScreen` `AlbumScoreEmblem` /
`AlbumHeroComment`, `AlbumDetailComponents` `AlbumRateSheet` / `AlbumReviewField`, `AlbumScrapbookPage`
`ReviewClipping` / `BlankReview`), with its rules and copy. Code: `shell/AlbumRating.kt`, `data/AlbumRatings.kt`,
`LocalStore.setAlbumRating` / `setAlbumReview`, `ported/component/RatingBar.kt` (`RatingSliderHorizontal`).

- **The score on the album page** (the header, before the scrapbook key): Android's `albumScore()` — your album score
  (the cookie in the primary container), else the rated songs' average (the secondary container, with "2/6 rated"
  beside it), else the dashed mould. A click (tooltip "Rate and comment") opens **Rate and comment**.
- **Rate and comment**: Android's rate sheet as an anchored popover under the score (nothing on the Mac is a bottom
  sheet): "Rate" and the album's name, the score emblem (the Mac's 12-sided cookie stands in for Android's groove
  emblem; it lifts and leans while the bar is held and settles with a stamp on release), Now Playing's rating bar lying
  down (Android `RatingSlider` `Orientation.Horizontal`: 0–10 in tenths, the number inside at the end, two-toned along
  the fill; the score is saved when the bar is let go; the start is 0, which clears the album's score, as on Android),
  then one review field that grows from a capsule (28) into a card (20) once focused or written, placeholder "Review",
  the note field's look (mentions as chips, edits through `NoteEditorText.reconcile`), and under it, once there are
  words, "Short comment  12 / 360" or "Review  412" (Android's count: plain words through `NoteMarkup.plainText`, code
  points; `NeoDbShortCommentMax` 360). Done (⌘↩), Esc and a click outside close it; the words are saved on any close
  when they changed (Android saves the draft when the sheet closes).
- **Rules** (Android `NotesAndMemoriesRepository.setAlbumRating` / `setAlbumReview`): one row per account + album holds
  both; a score is clamped to 0–10 and stamps `updatedAt`; 0 keeps the row (so the clear syncs and the review stays);
  the review is trimmed, blank = none, `reviewUpdatedAt` = now for new words, kept for the same words, null once
  cleared. Ids as Android keys them (Apple Music library albums `library:<id>`). Scores stay local (no server takes an
  album score; Android pushes them only to NeoDB).
- **Where it shows**: your review as one line under the header's facts (a click edits it); on the scrapbook,
  only when that line is cut, a clipping in the primary container with the day it was written ("Just now", "2 days
  ago"…), which opens Rate and comment too. The board leaves out what the page shows (`BoardRule`, YOI-250): no title, score
  or pen; the cover only while the header has none (page < 720 dp); Home's Jump Back In marks
  and the rail's tooltip show your score over the songs' average (`StoreData.shownAlbumScore`).
- **回响 / Echoes and Rediscover**: as Android's ledger (`buildMemoryLedger`): a score echoes on the day it was given
  ("Rated · 9.2"), a review on the day it was written (a "Review" card with the words); an album nothing names (not in a
  library list, never played here) is left out. Rediscover reads your score before the songs' average (past the 60 %
  gate), counts a review as writing, and an album you scored or reviewed but never played here can come back as a
  note card.
- **Sync**: `album_rating` and `album_review` both ways in Android's exact records (the cloud sync table above).
- **Edit Home drag** (a WP13 leftover): the ⠿ handle now drags a shown section (the row lifts with a shadow, neighbours
  make way on the spatial spring, 68-pt rows); the drop is Android's move at Home's width, the same edit as ↑ ↓. Hidden
  sections' handles are dimmed (they have no place to move to until shown).
- **Not on the Mac**: NeoDB (its line in the sheet, pushing the score and review, "What others say"); the groove
  emblem and its award ceremony with haptics (the cookie and a small stamp instead); a linked album copy's score
  (album links); page 1's three-line comment (one
  line in the desktop header).
- Tests: `AlbumRatingsTest` (Android's store rules, ids, the shown score, the count, Echoes writings, Rediscover),
  `MacCloudSyncTest.should_syncAlbumScoresAndReviewsWithThePhone_inAndroidsFormat` (the golden Android records land on
  the Mac; the Mac's score / review published as Android writes them, Android's own versions relayed; a second device
  takes them; clears as values), `AlbumRatingUiTest` (the average, Rate and comment, the bar's release, the count,
  Done, the header, clearing; the scrapbook's clipping; PNGs light / dark), `HomeEchoesUiTest` (Edit Home drag).

## Volume leveling (Mac 0.8 WP15, 2026-12-06)

- **Settings › Playback › Volume leveling** under Streaming quality: **Off / By track / By album** (Android's and iOS's
  words: 关 / 按曲目 / 按专辑), one choice, By album by default (owner 2026-11-04, Android and iOS), kept as
  `settings.volumeLeveling` (Android's keys `off` / `track` / `album`), applied at once — to the song playing and the
  preloaded ones too. A note says what it covers (Navidrome / Subsonic songs with ReplayGain tags; untagged songs play
  as they are). Android shows it only for accounts with ReplayGain; the Mac shows it always (it only ever acts on
  Subsonic songs).
- **The gain** (`player/ReplayGain.kt`, ported from Android `player/ReplayGain.kt` + `data/model/ReplayGain.kt`): the
  song's OpenSubsonic `replayGain` (:shared `SongAudio`, now on `DesktopTrack.replayGain`), "0 dB and no peak" read as no
  tag; By track = the track gain, By album = the album gain else the track's; +4 dB pre-amp; lowered so the song's peak
  (the track's, else the album's) stays at full scale; untagged and Off = unity.
- **Where it applies**: the Swift AV engine (`ReplayGain.swift`, iOS's AVAudioMix method; docs/mac-player.md): each
  item's audio mix from a table the JVM sends per song id (`MacPlayerNative.setGains` → `yoin_player_set_gains`). Local
  and streamed Subsonic files, transcodes included (as Android). Not Apple Music or Spotify: Android levels neither
  (their services do).
- **Differs from Android**: AVAudioMix can't raise a song (volume ≤ 1, iOS's limit too), so a gain above 0 dB (a quiet
  master, often only after the +4 dB pre-amp) plays at full scale where Android's audio processor would boost it up to
  the peak. Not here: iOS's Spatial audio switch, a ReplayGain debug line, Android's tip for the setting.
- Tests: `ReplayGainTest` (Android's vectors: sources, pre-amp, peak guard, untagged / Off, the server's zeros, the Mac
  cap; the table sent at load, for added songs and when the setting changes, not resent unchanged; kept across
  launches), `PlaybackAboutUiTest.volumeLevelingSetting` (the chips reach the store and the playing song's gain; PNGs
  light / dark), `swift test` `ReplayGainTests` (the table's parsing and cap, each queued item's AVAudioMix volume, a new
  table reaching the items already enqueued, no mix for unity).

## Memories and All Memories (Mac 0.8 WP16, 2026-12-06)

Android's Memories (`ui/memories/`: `MemoriesScreen`, `MemoriesDeckCoordinator`, `MemoryEntryResolver`, `MemoryCardFace`,
`MemoryTitleEditor`, `MemoryDiary`) and All Memories (`ui/memories/ledger/`, `data/memory/MemoryLedger*.kt`, `MemoryGrid.kt`)
on the Mac, with Android's rules and words. Code: `data/memories/` (`MemoryCopy.kt` and `MemoryLedgerViews.kt` are
Android's copy, ledger views and wall ported verbatim; `MacMemories.kt` the candidates, pool, deal and cards over the
store; `MacMemoryLedger.kt` the ledger entries), `app/MemoriesState.kt`, `pages/MemoriesPage.kt`, `pages/MemoryLedgerPage.kt`.

- **Which albums** (Android `AlbumMemoryCandidateBuilder`): per account (the one in use 48, each other 24), seeded in
  Android's order — album score / review rows, album notes, then the albums of noted or scored songs and of plays —
  an album is a Memory when written about (60 % of its songs scored, a review, or two notes) and it has four songs or more
  (unknown counts don't block); the pool best first (reviewed, coverage, notes, the latest play). Every account that works
  counts; another account's Memory is read only, and opening its album asks first ("Switch to …?", Android's notice) and
  switches.
- **Memories** (⌘3, View › Memories, Home's deck): a deck of six dealt at random from the pool (Android `MEMORY_DECK_SIZE`),
  the focused card first when opened from Home; the dots (each in its album's colour) and ‹ › move through it, and past
  either end a new deck of the ones not shown is dealt (Android's pull past the last card). The **card**: the cover with the
  score seal on its corner (your album score, else the songs' average with "Avg.", else the dashed mould with "Unrated"
  — the Mac's 12-sided cookie, as the album page, in place of Android's groove emblem), the title (yours, else the phone's AI
  title, both in the serif; else the album's name), the album, artist · year, the excerpt (Android `MemoryExcerpt`: whole
  sentences of your review, else a song note in album order, else the shortest; the first that fits five lines, signed
  "Your review · Jul 26" / "Your note · Night Ferry 0:52"; never cut), Diary (with the notes' count) and Go to album, and
  "From <account>". The **diary**: your review under its date, or Yoin's words while there's none — the phone's Gemini
  narration when its key (`narration-v2:<brief hash>`) is today's brief, else Android's template (`MemoryVoice`, in the
  language you write in) — then album notes, the songs you scored or wrote on in album order with their notes by anchor (a
  click plays from there), and the foot: plays and days since you first heard it here. A main column of 900 or more shows
  card and diary side by side (Android's spread); narrower, Diary turns the card to the diary. "Last heard" in the top
  bar; All Memories beside the deck keys.
- **The title editor** (Android `MemoryTitleEditor`): a click on the title (your own account's Memory) edits it in place in
  the same type, seeded with the shown title (empty, with Yoin's / the album's name as the placeholder, when the album's
  name stands in); one line, 80 characters; Restore AI title (your title over the phone's), Cancel, Save; Return saves, Esc
  cancels. Saving the same words writes nothing; an emptied field restores Yoin's title. Store rules are Android's
  `AlbumMemoryTitleStore`: trimmed, `updatedAt` = the edit, a restore deletes the row (synced as `album_title`, a delete).
- **All Memories** (⌘4, View › All Memories, Home's All Memories card, another account's 回响 writing): Android's ledger
  page — "All Memories", the four figures (albums, written, characters, songs scored), the wall (a cell a month, a week or a
  day as you write more; cells coloured from their albums' covers, split on the diagonal; a click shows that stretch only,
  its chip clears it), then Timeline (months newest first, quiet months folded into one line, an album's card with its
  memory title, score, review and scored songs, song notes and unnamed scores as small cards), Cards or List (sorted by
  Recent, Highest score or Name; the view is kept in settings), "From <account>" when two accounts have memories, and
  "Kept since …". Entries are every account's song notes, scored songs, album notes, album scores, reviews and titles, the
  phone's synced ones too (`MacMemoryLedger`, Android's ids and kinds); an album opens its page (another account's after
  the notice). An album's title on every view is **yours** as the store holds it now (set here or on the phone, through
  `album_title`), else the phone's AI title (`MacMemoryLedger.title`). YOI-95: the Timeline builds a month's album card from
  that month's entries only, so a title given in an earlier month was missing from it and the AI title showed instead — the
  owner's edited titles never appeared on the Mac; the title is now read from the store.
- **Home**: All Memories' slot (now named so in Edit Home, with Android's supporting line) shows the Memories deck — the
  pool's best five, fanned; the top card opens Memories on it — and Android's All Memories card (the count of memories
  written, or of scores, over the wall), which opens All Memories.
- **Sync**: your titles both ways, the phone's AI titles and narrations kept and relayed (the cloud sync table above).
- **Differs from Android**: the Mac learns a song's album from its own plays (no song → album table), so a note or score on a
  song this Mac never played counts toward its album only once the album's songs are loaded (the account in use; another
  account's albums aren't loaded, Android reads their disk cache); the Groove emblem is simplified to rings
  round the score seal (one per song, up to twelve; the share scored cut solid, the rest dotted), with no award ceremony,
  tilt or haptics; the diary writes a review only on its blank Today page (as Android) and has no NeoDB line or "What others say"; no
  gestures (pull to deal, swipe up to Home) — keys and dots instead; no AI (titles and narrations come from the phone);
  the wall's month cells are six to a row; the timeline is one column.
- Tests: `MemoriesTest` (eligibility and seeds, the pool's order and the deal, the card — title precedence, score kinds,
  excerpts, the diary rows —, the phone's narration only on today's key, the title editor's outcomes and store rules, the
  ledger's entries / items / timeline / wall), `MacCloudSyncTest.should_syncMemoryTitlesAndThePhonesMemoryCopy_inAndroidsFormat`
  (the golden `album_title` / `memory_copy` / `memory_title` records land; a Mac title and a restore published as Android
  writes them; the AI lines relayed unchanged; a second device follows; LWW back), `MemoriesUiTest` (spread, card, diary, the
  title saved and restored, a dot; All Memories' views and a picked stretch; PNGs light / dark).

## Library extras: list, sort, release marks, artists, Inbox (Mac 0.8 WP17, 2026-12-06)

Android's Library (`ui/library/`: `LibrarySortRow`, `LibrarySort`, `LibraryLayoutStore`, `LibraryMorphCell`), release marks
(`ui/component/ExplicitBadge.kt`, `ReleaseKind.kt`, :shared `YoinReleaseMarks`), artist page (`ArtistDetailScreen`) and
Inbox (`ui/inbox/`, `data/inbox/`) on the Mac. Code: `pages/LibraryPage.kt`, `pages/LibrarySort.kt`, `pages/InboxPane.kt`,
`app/InboxActions.kt`, `data/Inbox.kt`, `:ui:components` `ExplicitBadge` / `RowEndBadges`, `pages/ArtistSearchPages.kt`.

- **Grid / list**: the key at the end of the filter row (ViewList while the grid shows, ViewCards while the list shows;
  "Show as list" / "Show as grid"), one choice for every view and account (`settings.libraryLayout`, Android's
  `yoin_library_layout`). The list is Android's: 320-wide rows, the cover on its Yoin shape (56), the title, a line per kind
  — in All "Kind · creator" (the creator muted), else the artist / owner · songs / "N albums" — and the row's end marks.
- **Sort** (Android `librarySortOptions` / `LibrarySorter`): a menu on the row's start key, the view's options with the
  current one checked — All / Albums / Playlists: Recents, Recently added (where that kind has library dates: Subsonic and
  Apple Music both, Spotify albums only), Alphabetical, Creator; Artists: Recents, Alphabetical; Songs, Favorites and Inbox
  none. Kept per account and view (`settings.librarySorts`, "<account>/<view>"). Alphabetical by the locale's collation, a
  leading article skipped on Subsonic; Recently added newest first (an artist as new as its newest album in All), undated
  last; Recents = opened here (`StoreData.libraryOpens`, Android `LibraryRecents`), played here or in the service's
  recently played, never seen last; Creator = artist / owner / the artist's own name.
- **Release marks**: the Explicit E (a rounded square with the E knocked out, sized from the text by :shared's rules; "Explicit"
  to VoiceOver) after song titles (Library's Songs, the album page's rows, search and top songs), after the album page's title,
  and at a row's end; read from OpenSubsonic `explicitStatus`, Spotify `explicit` (an album is explicit when a song is) and Apple
  Music `contentRating` (`LibraryItem.explicit` / `TrackItem.explicit`, kept in the library snapshot). An EP or a single wears
  its kind as plain text (Android `coverKindTag`, 10 sp Medium at 78 %, never a chip) at the row's end (in the grid after the
  artist); the album page's header names the real kind (Android `headerKind`) and drops Apple Music's " - EP" / " - Single".
  Kinds are read, never guessed (`LibraryItem.releaseKind`: Subsonic `releaseTypes`, Spotify `album_type` with a four-song
  "single" an EP, Apple Music `isSingle` / `isCompilation` / the suffix).
- **Artist page**: the discography newest first with Android's kind filter (All / Albums / Singles & EPs / Compilations,
  :shared `ReleaseKindFilter.offeredFor`: shown when two kinds or more are there; unknown kinds only in All), and Follow /
  Favorite where the service has favorites (Android `Capability.FAVORITES`): Spotify "Follow" / "Following" (`PUT` / `DELETE
  /v1/me/library?uris=spotify:artist:…`, the state from `/v1/me/library/contains`), Subsonic "Favorite" / "Favorited" (`star` /
  `unstar` with `artistId`, the state from the artist's `starred`); Apple Music has none. Optimistic, with Android's pop; put
  back with "Couldn't save the change" when refused. `MusicLibrary.setFavorite` / `isFavorite` / `favoriteItems`.
- **Inbox** (收件箱), Library's first chip: a to-listen list of songs and albums, local to this Mac (never synced, as on
  Android). Add to Inbox is a search field at the top (the account in use's songs and albums, Android's "+" sheet without the
  barcode scan); a hit adds with Undo ("Added to your Inbox"), "In your Inbox" once listed; the same song again comes back to
  the top (kind, title and artist folded). The free Inbox holds ten ("7/10"), the oldest leaving quietly for an eleventh
  (Android `InboxCapacity`). Rows: the cover on its shape, the title, "artist · album" / "Album · artist", "Searched · 12 min
  ago", and Add to Library where the account in use has the entry (Android's route: a song → Subsonic star / Spotify Liked
  Songs / Apple Music library; an album → Spotify Your Library / Subsonic star / Apple Music every song), "In Library" after,
  or a search again when not found; hover shows Archive (Android's swipe right): the free Inbox lets it go, Undo brings it back,
  and the first archive shows Android's note. A click opens the entry in place (the scrapbook below; it never plays: #620),
  right-click has Play, Go to album / artist, Add to Library and Archive. An entry not yet looked for in the account in use is searched there once (Android `matchMissing`).
- **Mac tip**: Library's one-time tip (the album page's rich tip, under the filter row with a ring on it): "One Library, three
  ways in" — Inbox / Sort / List / grid. **Its words were written here, in Android's tip style, not by Argon: they need the
  owner's review** (AGENTS.md "Tips Follow Every Feature").
- **Choice chips** (also in this round): Settings' Streaming quality, Volume leveling, Translate into, Appearance and Library's
  filters are Android's FilterChip — unselected outlined (outlineVariant, no fill), selected secondaryContainer with a leading
  check — so the choice reads in the dark scheme too (it was two close fills).
- **Inbox phase 2** (2026-12-16; Android `OpenInInbox`, `MusicLinkResolver`, `NavidromeShares`, `InboxAudioFiles`; code
  `data/InboxSources.kt`): the field also takes a **pasted music link** (Spotify, Apple Music, TIDAL, Qobuz, QQ Music,
  NetEase, Amazon, LINE MUSIC, Deezer — :shared `YoinMusicLinkParser`; short links followed by hand, HTTPS only; read
  without signing in: Apple's iTunes lookup, Deezer's and NetEase's public APIs, else the page through :shared's readers;
  kept by its link when unreadable), a **Navidrome public share** (one song / an album / a playlist, each song with its own
  stream: plays at once in any account, never scrobbled; a share of your own server, a sign-in page and an expired share
  say so) and **text split into a song list** (:shared `YoinTextSongListParser`: a card to name it, pick songs, swap title
  and artist one by one or all; kept as a playlist "From text" whose songs are looked for in the account in use on Play).
  **Paste link** reads the clipboard; **Add an audio file…** copies a file into Yoin's folder (title, artist, album,
  length and cover from its tags, as Android's MediaMetadataRetriever reads them — here jaudiotagger, LGPL-2.1, the
  unmodified jar; no tags → the file's name is the title; the copy and its cover are swept 30 s after the entry leaves). Song, album and artist menus have **Add to
  Inbox** ("Added in Yoin"). A row's chevron shows **In your accounts**: the entry looked for in every account (another
  account's library opened for the search and closed after; Apple Music only on a Mac), Found / Not found / In Library,
  and Add to Library in that account. The **unlimited Inbox** (no cap, Archived — found by Search, no field of its own — and Back to Inbox) is what a
  debug build of the phone switches to; here `-Pyoin.dev.inboxUnlimited=1`. Released builds keep the free Inbox of ten.
- **The Inbox as a scrapbook** (YOI-97 on desktop, 2026-12-16; Android `InboxScrapbook.kt`, `data/inbox/image/`; code
  `pages/InboxScrapbook.kt`, `pages/InboxPane.kt`, `data/InboxImages.kt`, `app/InboxActions.kt`): the field and its keys sit
  in a dashed **drop area** ("Drop anything in here" / 什么都可以丢进来) with **Paste** (the clipboard's picture, files copied
  in Finder / Explorer, else its link, share or song list), **Pick pictures**, **Add an audio file…** and the count; the whole
  pane takes a **drag-and-drop** (pictures and audio files, a picture from an app, a link from the browser; the outline goes
  solid, "Let go to keep it"). The phone's 听歌识曲 isn't there (no recognizer on desktop). The list is grouped by **day**
  (Today / Yesterday / "Dec 14", with the count); pieces lean ±1.65°, tuck up to 10 dp under the one above, two in three are
  taped, in lanes ≥ 210 dp (the shortest lane first, as a staggered grid). Songs, albums, playlists and links are
  **stickers** (the cover on its shape, a label with the title, byline, mark line and the one key); a hovered piece
  straightens and shows Archive (the phone's pulls). A click **opens the piece in place**, spanning the day (scrolled into
  view when it lands low): the full row with Archive, the one key, Play (a found song) or Go to album / artist (the cover
  goes there too, #620), Fold, and In your accounts. **Pictures** (screenshots and photos, `KIND_IMAGE`, origin `picked` /
  `pasted`): copied into `inbox-images/` beside the store (40 MB in at most, kept no wider than 1600 and no larger than 16 MP,
  else re-encoded with Skia; PNG / JPEG / WebP / GIF / BMP as they are; HEIC / HEIF / TIFF / AVIF through ImageIO on a Mac
  (`yoin_image_to_jpeg`), refused off the Mac with "This kind of picture can't be opened here"), ten at a time, one entry
  per picture (its SHA-256), counted against the free ten, swept 30 s after no entry keeps them. A picture **pasted from the
  clipboard** is a screenshot; a picked or dropped file keeps Android's rule (its name, or a tall PNG). They sit as prints
  (a photo as a Polaroid), the songs found on them stuck on the corner (two, then +N), the caption "Screenshot · Just now"
  and Reading the words / Looking for songs / "1 song found" / Check these / "Search for its songs".
  **Words read on the Mac** (`app/InboxPictureReading.kt`, Swift `TextReading.swift`, `mac/MacPictures.kt`): Vision's accurate
  recognizer on this Mac (no generation, nothing uploaded; "Words are read on this Mac and never uploaded"), one pass that
  detects each line's language (zh-Hans, zh-Hant, ja-JP, ko-KR, en-US; no language correction), as the iPhone reads —
  a forced pass per script merged by `OcrMerge` let the Korean pass write Chinese lines as Hangul (2026-12-17); then
  Android's rules, verdicts and word tiles, **moved to `:shared`** (`com.gpo.yoin.shared.inbox.image`: `RuleSongExtractor`,
  `ImageNoise`, `OcrMerge`, `ImageSongJudge`, `WordTiles`; Android now calls them there with its own `TrackMatcher`, so its
  behaviour is unchanged): ≤ 5 names, each looked up in every account (the one in use first) — **found** sticks on the
  picture, **to check** and **not found** wait on the opened picture. No language model names them on the desktop (desktop
  0.8 has no AI), so the rules alone, as on a phone without one. **Opened**: the picture large; **Songs in it** (Play where
  found in the account in use, Save to library — Subsonic star, Spotify Liked Songs, Apple Music library — then a tick, ✕
  Not this one with Undo, kept as torn off so a new look-up doesn't stick it back); **Check these** (That's it, ✕); **Not
  found** (Search for it: the account in use's songs searched under it, That's it sticking the pick, as the phone's 改); **Pick words** (选词: the words read as tiles cut by macOS's ICU tokenizer
  `CFStringTokenizer` — Android's `BreakIterator` — click to pick, Shift-click for every word in between (the phone's
  slide), One by one, Select all / Clear, Copy, the joined words editable, Search; while it is open its field is the
  page's field, with Search Google under it, so there is one field as on the phone); the field's words (Return, or the
  picker's Search) go to **Search** (`searchFromInbox`: Route.Search, searched at once) — the page has no search results
  of its own (YOI-97, 2026-12-18: one search); ⋯ has Open picture file, Copy text, Read
  again, Clear what was read, Look again and Archive. **Windows** has no text reader (no hook wired yet: `PictureTextReader`
  is where `Windows.Media.Ocr` would go), so there a picture's songs are found by the search, as before. **Not on
  desktop**: names by Gemini Nano / the AI service (no AI in 0.8), Google Lens (left out), the faint underlines on the
  picture, 改's version-tagged picker (Search for it and That's it instead).
- **Inbox in Search, Add all, junk names** (YOI-97 next, 2026-12-17/18; Android `LibrarySearchTiles` Inbox section,
  `InboxImageViewModel`; code `data/Inbox.kt` `InboxEntries.search` / `snippet`, `pages/SearchInbox.kt`,
  `app/InboxPictureAddAll.kt`): the Inbox has **no search of its own** — **Search** finds Inbox entries (title, artist,
  album, where it came from, the songs on a picture, and **the words read in a picture**: `:shared` `InboxWords`, the same
  reading as Android's full-text index, Chinese / Japanese / Korean by the character, other words from their start) in an
  **Inbox** section of All, after songs (six, then Show all; archived ones too when the Inbox is unlimited): a picture
  found by its words shows, as a song row does, its name and under it the line holding them, the words lit (cut on a word's edge in spaced
  scripts); a click shows it in the Inbox (`revealInInbox`: Library full screen on Inbox, a listed picture opened, an
  archived entry's archive opened and scrolled to). The Inbox's field stays the add-by-search card (Android's add sheet)
  and no longer narrows the scrapbook. An opened picture with songs found has **Add all to a playlist** (全部收进歌单) by Songs in it, where the account in
  use's playlists take songs: the Add to playlist popover with them all, each taken as the account in use has it (a song
  found in another account looked for here by name, the picture's judge deciding); what isn't there is left out and a
  line under the popover's header says how many. The rules drop **junk names** (`:shared` `ImageNoise.isJunk`: keyboard rows like qwerty / asdf,
  "q" without its "u", a lowercase word with no vowel, letters standing alone), and a name only a weak rule picked out
  (a lone word, a line's place) — or Hangul glued to digits or symbols ("1커", "몸☆1", a Korean recognizer's go at Chinese)
  — stays only when the search backs it (`ImageSongJudge.keeps`). "title - artist" splits with a space on one side of
  the dash ("晴天 -周杰伦") and at a wide or long dash with none ("花火とカセット－米津玄師"), never inside Jay-Z.
- **Artist page** (2026-12-16): explicit / clean twins once (:shared `ExplicitTwins`: the edition rated here, else played
  more here, else the explicit one) and **Latest** on the newest release. **Spotify albums**: Save to library / Remove
  from library in the album's menus (Android's `ALBUM_SAVE`), with Undo. **Apple Music albums** (2026-12-31, YOI-242):
  Save to library, Saving to library… while Apple hasn't confirmed, then In library; no Remove, Apple has none.
- **Differs from Android**: no grid ⇄ list cell morph (the cells animate into place); the fast scroller (`pages/LibraryFastScroller.kt`, sections
  in `pages/LibraryIndex.kt`, :shared `FastScrollMath`) uses a bundled Han → pinyin table for the CJK Unified block only
  (rarer Han files under "#"), and Alphabetical now sorts Han by its pinyin; the
  grid's marks sit after the artist instead of on a cover band; the Inbox has no barcode scan, song recognition, share
  sheet or Google Lens, and no AI names for a picture's songs (pictures come by drop, paste or picker; their words are read
  on a Mac only); a text list's songs aren't matched one by one with Replace (they are looked for on Play); the artist page has no
  "Show all"; a Spotify library album is marked Explicit when any of its songs is (its list carries the album's songs, not
  an album flag).
- Tests: `LibraryExtrasTest` (sort options per view and service, the stored choice's fallback, each order, release kinds,
  the kind filter, the Inbox's dedupe / roll-off / Undo), `PagesLogicTest`, `LibraryExtrasUiTest` (the tip, grid, list, the
  sort menu, the Inbox from search to Add to Library and Archive with Undo, the artist filter and Favorite, Settings' chips;
  PNGs light / dark), `InboxScrapbookTest` (days, leans, lanes, the opened piece's place, pictures kept / made smaller /
  refused / deduped / counted / swept, HEIC refused or converted, a pasted picture a screenshot, old stores read),
  `InboxScrapbookUiTest` (off the Mac: a pasted screenshot, a dropped photo and a refused text file, the opened picture
  searched, two stuck, one saved, one torn off and back with Undo, a song opened without playing; on a Mac with a fake
  Vision: found / to check / not found, That's it, Search for it, 选词, Clear and Read again; PNGs light / dark),
  `KeychainServiceTest` (a test copy's own Keychain service), `:shared` `ImageSongJudgeTest` (the moved rules, verdicts and
  tiles).

## Library panel: always there, resizable, full screen (YOI-93, 2026-12-15)

The owner (round 2, after a first take that swapped Library and a compact Home): keep the Mac / Windows logic with
**one Home key**; the Library is **always there** on the left; the **gap** between it and the page **drags** to size
it, as on Spotify's site; the page (Home) takes the rest and shows one or two columns by its width — one column is the
phone's Home, never a list; the Library's head has **Full screen**, **Collapse** and **Search** (searches the Library).

- **Panel** (`shell/LibraryShell.kt` `LibraryAndPage`, `shell/LibraryRail.kt`): collapsed it is the rail of covers
  (76 dp, the handle at its foot opens it); open it is 264 dp … 45 % of the window: "资料库 / Library", then
  **Search** (a field under the title that filters the panel by title or artist — not the global search; Esc or the
  key again clears it), **Full screen** (⌘2) and **Collapse** (⌘B); the chips Inbox / All / Playlists / Albums /
  Artists (Inbox first, as on the phone; it opens the Library full screen on the Inbox, since the scrapbook needs the
  room — the panel itself stays a list); then
  the whole library as rows (cover on its shape, title, artist or kind; from 400 dp the kind at the row's end), what
  was played lately first (the rail's shelf), then playlists, albums, artists from the Library cache. Click opens,
  double-click plays, right-click has the item menu, the open / playing record is marked on the edge.
- **The gap** (8 dp, hit 6 dp into the page too): a **click** folds / unfolds (YOI-250; a press right after it, a
  double-click's second, is dropped: a row would have come under the pointer). The hand, the resize cursor while dragged; a hairline while hovered (outline) or dragged (primary). Dragging follows the
  pointer live (the page lays out as it goes); narrower than half way between the rail and 264 it snaps to the rail;
  the most is 45 % of the window or what leaves the page 560. The open width and
  the open / rail state are kept (settings `libraryWidth`, `railExpanded`); folding keeps the width for next time.
- **The page** takes the rest. Home picks two columns at ≥ 1064 dp of page (`ShellLayout.homeTwoColumns`) — beside
  the rail on a 1280 window — and one column beside an open Library: the phone's Home composition (Activities' bento,
  Jump Back In, …), not a list.
- **Full screen** (the panel's key, ⌘2, View › Library): the Library fills the content area — the full Library page
  (Inbox, chips, search, sort, grid / list) — with "Exit full screen" at its head's end; Home (⌘1, the Home key) also
  leaves it. It is a state of the place you're on (`Navigator.libraryFullScreen`): toggling never enters Back /
  Forward; an album / artist / playlist opened from it shows as a page beside the panel, and **Back returns to the
  full-screen Library**. There is no Library route.
- **Motion**: fold / unfold and full screen glide on `YoinMotion.swapSpec` (critically damped, ≈ 300 ms); each side's
  content keeps its width while the edge moves (no reflow per frame) and the outgoing one fades by 30 %; a drag follows
  the pointer; a page change snaps (YOI-61). Reduce motion: sizes change at once, contents only cross-fade.
- **Narrow windows**: the page keeps ≥ 560; the open Library narrows, then folds to the rail, then the right panel
  narrows, then closes.
- **Focus**: only what shows is composed: Tab goes top row → Library (rail, or the panel's keys, field, chips, rows)
  → page → right panel → bar. The gap has no key stop (⌘B folds / unfolds).
- Tests: `ShellLayoutTest` (widths, the snap, the narrowing order, Home's columns, the panel's items and filters),
  `NavigatorTest` (full screen as a state of the place), `MacMenusTest`, `LibraryPanelUiTest` (the real shell: drag
  the gap and keep the width, snap to the rail, double-click unfolds gliding, Collapse; Search filters the panel; Full
  screen, an album from it and Back; the Inbox chip opens the Inbox full screen; Reduce motion; the minimum window;
  PNGs `yoi93b-*`: rail, 320, 480, full screen,
  search, dark, three frames of a drag, Chinese).

## Desktop feel: instant clicks, no phone motion (YOI-61 phase 1, 2026-12-07)

The Mac app responds where and when you click, as AppKit and Spotify do. Owner's decisions (2026-12-07): the desktop
is exempt from "animation is mandatory" — only short fades (≤ 150 ms) stay, for cover swaps; the rail's hover morph
stays, without the bounce; cards open on a click (no double-click to play; YOI-95's click on the cover to play is gone
since 2026-12-16: a cover opens, and the one quick play is a double-click in the left Library); the
heart likes on a click and Add to playlist moves to its right-click menu (no hold); a click outside a popover only
closes it; menu rows keep the arrow cursor, keys and cards the hand.

| Piece | Where | Rule |
|---|---|---|
| Clicks | `shell/DesktopClickable.kt` (`Modifier.desktopClickable`) | acts on the **press** for selection and navigation (rail, cards, rows, chips, Back / Forward / Home / Settings, the Queue and Devices keys) and on the **release** for commits (play / pause, next / previous, dialog buttons); a double-click is told by macOS's click count (`MouseEvent.getClickCount`, the user's own speed), so the first click is never held back (Compose's `combinedClickable` waited 300 ms on every one). Hand cursor, Tab focus + the 2 dp ring, Return / Space, Button role and VoiceOver's click built in; the secondary button is left to `contextMenu`. Track rows: press selects, the second click plays; the rail: press opens, the second click plays; song rows (Library, Artist, Search) and Inbox rows: press plays / opens; lyric note lines: press seeks, the second click edits |
| Cards | `pages/HomePage.kt` (`itemGestures`, `CellCover`) | Home, Library, Artist and Search cells open on the press, the cover as much as the words. No double-click, no play key. **Since 2026-12-16** (owner: "当然是都是打开详情，快速播放的只有左侧 library 双击") a cover is never a play target outside the left Library: YOI-95's click-the-cover-to-play and its Triangle under the pointer are gone (the Triangle stays the rail's hover). Play is in the right-click menu; the one quick play is a double-click on a rail / Library panel entry. The ? sheet says "Click a cover: open it" and "Play from the Library on the left" (double-click). On Your Other Accounts' cards ask before switching, then open the album there (Android plays it). The hover layer is the card's 12 dp rounded shape grown 6 dp around it (`ShapedStateLayer`) and the card is not clipped to it, so no letter is shaved off (it was: "LLIT" for ILLIT) |
| State layer | `theme/DesktopFeel.kt` (`DesktopStateLayer`, the theme's `LocalIndication`) | the content colour at 8 % on hover and 12 % while pressed, drawn the frame after the event, no fade, draw-only; no ripple anywhere (`LocalRippleConfiguration` null) |
| Motion | `ported/theme/YoinShapesMotion.kt` (`MotionProfile.DESKTOP`), `DesktopMotionScheme` for Material | every spring critically damped: movement ≈ 66 ms, fades ≈ 86 ms, cover cross-fades ≈ 133 ms, hover / press colours none; nothing scales or slides in; no press or hover scales (heart squish, bar cover 1.04, rail artist lift); the rail's morph ≈ 110 ms; the lyrics' auto-scroll keeps a calm glide; the Library panel's fold / unfold and full screen ≈ 300 ms (YOI-93). `-Pyoin.dev.motion=phone` brings the expressive springs back for A/B. Android is untouched |
| Pages | `shell/YoinShell.kt` | the new page replaces the old one in the next frame (no cross-fade, no scale) |
| Surfaces | `shell/Popups.kt` (`AnchoredSurface`), `Overlays.kt`, `ConfirmDialog.kt`, `Common.kt` (`TipBubble`) | fully drawn in their first frame; close with a ≈ 74 ms fade; a click outside a popover closes it and does nothing else |
| Theme | `theme/DesktopTheme.kt` | a new cover's colours snap (one recomposition) instead of 27 colours animating for ≈ 240 ms |
| Scrolling | `Main.kt`, `shell/Common.kt` (`PageScrollbar`) | `compose.scrolling.smooth.enabled=false` (a wheel notch moves at once); always-visible 8 dp scrollbars on Home, Library, album / playlist songs, Search and the Queue |
| Search | `pages/ArtistSearchPages.kt` | 120 ms debounce (was 250); the service's last rows stay up while the next answer loads (`pages/SearchService.kt`); a type's chip reads on as it scrolls where the service pages (Spotify, 10 a time); the chip is kept across Back |

**Latency probe** (`app/LatencyProbe.kt`): `-Pyoin.dev.latency=1` stamps each mouse / key press as it reaches the
event thread and logs, per change, the first frame that draws it, the frame its opacity reaches 0.5 and the frame
it's settled (`slot,value,input,osToEdtMs,firstFrameMs,visibleMs,settledMs` to stderr and `latency.csv` in the data
dir). `-Pyoin.dev.latency=auto[,rounds=N][,quit]` also drives open-album-from-Home, Back, Space, Next, the Queue
popover and two rail items with synthetic AWT events (no OS permission; a red ring marks each press for
recordings). Measured 2026-12-07 on this Mac (gradle run, fake player, `mock_subsonic_desktop.py`, 8 rounds, medians,
ms from the press; "before" = `claude/mac-ui` with the probe only):

| Interaction | before: first frame / settled | after: first frame / settled |
|---|---|---|
| Open album from Home (card) | 418 / 601 | 23 / 23 |
| Back (title row key) | 113 / 296 | 15 / 15 |
| Play / pause (Space) | 9 / 556 | 7 / 128 |
| Next (bar key, acts on release) | 111 / 292 | 117 / 227 |
| Queue popover | 121 / 294 | 17 / 17 |
| Switch rail item | 417 / 598 | 16 / 16 |

### Phase 2: instant pages, Back / Forward with their scroll, scroll bars, cursors (2026-12-08)

| Piece | Where | Rule |
|---|---|---|
| Page cache | `data/DetailCache.kt`, `YoinApp.loadDetail` | the album / playlist / artist pages read this session, for the account in use: an LRU of 48 pages, one read per page at a time (a page opened while its hover read is on the wire waits for that read), reads run in the app's scope so leaving a page doesn't throw its answer away; failures aren't kept; a page older than 2 min is shown, then read again quietly; everything is forgotten on an account switch, a sign-in again and Settings › Reload library, and every playlist page on a playlist write. Play / Shuffle / Add to queue of a card read through it too |
| Instant head | `pages/AlbumPage.kt`, `pages/ArtistSearchPages.kt`, `pages/DetailLoad.kt` | a page not kept yet stands on the item it was opened from (`DetailCache.rememberItem`: a card, a rail row, a menu; Go to album from a song uses the song's album, artist and cover): the head (cover, title, artist, kind, year, the song count and length when the list had them) in the click's frame, the songs when they come; nothing for 400 ms, then a quiet ring (`QuietLoading`; also the other pages' `LoadingState` on the desktop profile); a failure shows in place of the songs with Retry. Play and Shuffle work before the songs are there |
| Hover prefetch | `app/HoverPrefetch.kt`, `Modifier.prefetchOnHover` (cards via `itemGestures`, rail rows) | the pointer resting 150 ms on a card reads its page; leaving cancels the wait (a read already on the wire finishes into the cache); held while the wheel or trackpad scrolled in the last 150 ms (`ScrollActivity`); two reads at a time and eight per 5 s at most; nothing for a kept page, a song or another account's item |
| Back / Forward | `app/Navigation.kt` (`currentKey`), `shell/YoinShell.kt` (`SaveableStateHolder`) | each place in the history keeps its saved state (scroll positions, the artist's kind filter) under its own key: Back and Forward land where the page was left; opening a page anew starts at the top (a browser's rule); places that leave the history (forward history cleared, beyond 100) let theirs go. Home draws its last read at once and reads again quietly |
| Scroll bars | `shell/Common.kt` (`PageScrollbar`, `FittedScrollbar`, `YoinScrollbar`), `theme/ScrollbarMode.kt` | they follow macOS (`+[NSScroller preferredScrollerStyle]`, read at launch, on focus and every 5 s): with overlay scrollers (a trackpad, "When scrolling") a bar shows the moment its list scrolls or the pointer reaches it and fades 900 ms after (draw-only); with "Always" or a mouse they're always shown, as in phase 1. Now also on Artist, Settings, Memories (deck and diary), All Memories, the Inbox, the scrapbook, the open Library panel, the playlist popover and the licenses. `-Pyoin.dev.scrollbars=overlay\|always` overrides |
| Wheel | `Main.kt` | per notch, drawn in the next frame, no animation (phase 1's `compose.scrolling.smooth.enabled=false`). No extra glide after a wheel or trackpad burst: Compose 1.13 only flings after the wheel for a non-default `FlingBehavior` (`ScrollingLogic.onScrollStopped` → `shouldBeTriggeredByMouseWheel` is false for `ScrollableDefaultFlingBehavior`, checked in the bytecode), and Yoin's lists use the default; the trackpad's momentum is macOS's own events. Only the Echoes pager snaps after the wheel (a pager should) |
| Cursors | `shell/DesktopClickable.kt` (`Modifier.handCursor`) | the hand on every Material button and switch (Settings, sign-in, Cloud sync, Spotify, Edit Home, About, licenses, Retry), the rating bar, the Cloud sync row and a lyric note's ⋯; a disabled button keeps the arrow; menu rows keep the arrow (macOS) |

The latency probe has a navigation run: `-Pyoin.dev.latency=auto,nav[,rounds=N][,quit]` starts each round cold
(`LatencyProbe.resetCaches`), then opens an album card with no dwell, Back, the same album again, Back, another card
after resting 500 ms on it, scrolls its songs, Back, ⌘] Forward, ⌘[ Back, one wheel notch on Home, scrolls Home, opens
a card and goes Back; `phase` lines group the results, `restore <slot> <before> <after>` says whether a scroll came
back. New marks: `page.tracks` (the first song row), `home.scroll` / `album.scroll` (read while drawing,
`Modifier.latencyLive`).

Measured 2026-12-09 on this Mac (gradle run, fake player, the demo Subsonic server — directly, and behind a proxy that
answers every API call 80 ms later, a server across a network; 1280×820; 8 rounds each; medians, ms from the press or
key reaching the event thread; "before" = main with only the probe; the Mac was otherwise quiet, load ≈ 12):

| Step | before, 80 ms server | after, 80 ms server | before, local | after, local |
|---|---|---|---|---|
| Open an album card (cold): head / songs | 119 / 120 | **8** / 112 | 24 / 25 | **8** / 27 |
| Open the same album again: songs | 119 | **13** | 27 | **12** |
| Open a card rested on 500 ms: songs | 126 | **18** | 38 | **18** |
| Back to Home: content | 126 | **21** | 35 | **22** |
| ⌘] Forward to the album: songs | 126 | **17** | 26 | **17** |
| One wheel notch: moved / settled | 2 / 2 | 2 / 2 | 2 / 2 | 2 / 2 |
| Home's scroll after Back | lost (8 / 8) | **kept (8 / 8)** | lost | **kept** |

### Phase 3: nothing redraws for nothing (2026-12-09)

| Piece | Where | Rule |
|---|---|---|
| Focus | `shell/FocusMode.kt` | the pointer moving only nudges a conflated channel (no state write): the idle timer restarts in a `collectLatest`, and `idle` changes only when the controls fade out or come back; the controls' fade is read in layers (and through a `derivedStateOf` for showing the bar); the 5 Hz position reaches the lyrics through `derivedStateOf` on the current line (`rememberPositionState`). Moving the mouse over Focus recomposes nothing |
| Seek | `shell/SeekBar.kt` (the wave, its glide and the time bubble are `:ui:components` `SeekWave`) | Spotify's bar: the **press** seeks (the playhead and the sound go there at once), the pointer drags the playhead from the first pixel (one gesture, no slop), the release commits where it ended (a press and release in place seeks once); after a seek the bar shows the new spot until the player reports it (no flash back to the old one). Only the time bubble reads the pointer, so hovering the bar recomposes the bubble alone |
| Menu rows | `shell/ContextMenu.kt` | the highlight moves in the row's pointer handler (it came from a `LaunchedEffect` on the hover state, a recomposition and an effect later); a move over a row takes the highlight back after the keys moved it away |
| List placement | `shell/Common.kt` (`itemPlacement`) | Library's grid and list, the rail and the Inbox lay out a sort, filter or view change at once on the desktop profile; the phone profile keeps `animateItem` |
| Toasts | `shell/Toasts.kt` | the time left is an `Animatable` run down linearly (held while hovered) and read only in the hairline's draw: the countdown recomposes nothing (it was a `withFrameMillis` loop recomposing the toast every frame) |

Probe: `-Pyoin.dev.latency=auto,feel3[,rounds=N][,quit]` — recompositions per second of Focus with the pointer still
and moving, and of a toast left alone (`LatencyProbe.count`, a `SideEffect` in each composable); a press held 300 ms
on the paused wave (`wave` slot = the shown fraction ×1000); a 30 px drag in 6 px steps; four menu rows hovered
(`menu.hl`). Measured 2026-12-09 on this Mac (gradle run, fake player, the demo Subsonic server, 1280×820, 16 rounds,
medians; "before" = phase 2 with the probe only):

| Measure | before | after |
|---|---|---|
| Focus, pointer moving: recompositions / s | 59.8 | **0** |
| Press on the wave → playhead there | 318 ms (on the release) | **8.8 ms** |
| Drag release: playhead flashes back to the old spot | every time | **never** |
| Hover → menu row lit | 5.6 ms | **2.4 ms** |
| A toast counting down: recompositions / s | 60.5 | **0** |

### Phase 4: zero-waste ticks, instant covers & 0 ms local search (2026-12-09)

| Piece | Where | Rule |
|---|---|---|
| Playback & store slicing | `Main.kt`, `shell/BottomBar.kt`, `shell/FocusMode.kt`, `shell/RightPanel.kt`, `shell/QueuePanel.kt`, `shell/LibraryRail.kt`, `shell/TitleRow.kt`, `pages/HomePage.kt`, `pages/AlbumPage.kt`, `pages/LibraryPage.kt` | the window root collects only `(current?.coverUrl, settings.themeMode)`; `BottomBar`, `FocusMode`, `LyricsTab`, `QueueCard` and `LibraryRail` exclude the player's 4 Hz `positionMs` samples from their state slices (`rememberPositionState(app.playback)` collects inside `produceState` so only `TransportProgressRow`, `NoteComposerRow` and lyric line changes recompose); Home / Library / TitleRow ignore `libraryOpens` and unrelated settings; `MenuLabels` is provided once via `LocalMenuLabels` in `YoinShell` (removing 26 `stringResource` calls per card/cell) |
| Cover image engine | `image/CoverImages.kt`, `app/YoinApp.kt` | 4 decode buckets (`128 / 256 / 512 / 1024`) with an O(1) cross-bucket fallback (`cachedOrBest`) so opening an album header paints the already-decoded cover on frame 0 with zero placeholder flash and upgrades quietly; in-flight deduplication for bytes, Skia decode and palette seeds on an independent cache scope; explicit `.use {}` Skia native disposal (`SkImage`, `Surface`, `Paint`, snapshot); `diskName` cached with a thread-local SHA-256; disk mtime touched at most once per session off the read path; synchronous frame-0 `rememberCoverSeed`; hover prefetch and current-track observer pre-warm the hovered item's and next queued song's cover & seed |
| Home lazy rows & caches | `pages/HomePage.kt`, `data/LibraryCache.kt`, `data/LocalStore.kt`, `app/LibraryFeed.kt` | `HomeContent` composes rows lazily in a `LazyColumn` and caches computed Echoes & Memory Ledger across Back/Forward (`keptHomeEchoes`, `keptMemoryLedger`); `LibraryCache.keptAlbums` caches disk reads in memory and `LibraryFeed.attach` exposes in-memory libraries synchronously; `LocalStore.update` skips full `.migrated()` scans on routine hot updates once no migration is pending |
| Instant 0 ms local search & parallel reads | `pages/ArtistSearchPages.kt`, `data/SubsonicLibrary.kt`, `shell/LibraryRail.kt` | `SearchPage` runs `localSearch` over in-memory `LibraryContents` and `store.notes` synchronously at 0 ms on every keystroke (prefix matches before substring) and merges debounced server hits seamlessly (`mergeSearchHits`); `SubsonicLibrary.search` runs `search3` + `playlists()` in parallel (2× faster remote search); `LibraryRail.loadShelf` runs its 4 cold shelf fetches in parallel |

Probe: `-Pyoin.dev.latency=auto,perf4[,rounds=N][,quit]` — measures `BottomBar`, window root and `LibraryRail` recompositions/s while playing, recompositions on album-card clicks (`libraryOpens`), and instant local Search keystroke → first rendered result latency (`search.results`). Measured 2026-12-09 on this Mac (gradle run, fake player, `mock_subsonic_desktop.py --delay 150`, 1440×900, medians):

| Measure | before (phase 3) | after (phase 4) |
|---|---|---|
| `BottomBar` while playing: recompositions / s | 4.0–5.0 | **0.0** |
| Window root / `LibraryRail` while playing: recompositions / s | 4.0 | **0.0** |
| Album click (`libraryOpens` write): root / bar / rail recompositions | ≥ 1 each | **0 / 0 / 0** |
| Search keystroke → first rendered results (150 ms server) | ~420 ms | **15.7–23.8 ms** (~20× faster) |
| Back to Home (scrolled / all Back, `auto,nav`) | 39.1 / 41.1 ms | **25.7 / 33.0 ms** (1.52× / 1.25×) |
| ⌘] Forward to album (`auto,nav`) | 26.3 ms | **19.1 ms** (1.38×) |
| Open hovered card (`auto,nav`) | 32.2 ms | **25.5 ms** (1.26×) |

## Downloads and the audio cache (parity with Android, 2026-12-16)

Android's offline downloads and playback cache (`data/offline/`, `player/OfflineFirstDataSource.kt`) on Mac and Windows,
Navidrome / Subsonic only (`offline/`).

- **Download**: a song, an album or a playlist. Right-click › Download (track, album and playlist menus; Cancel / Remove /
  Retry download by state; a song already kept by an album or playlist has no row, as on Android), and the Download key
  beside ⋯ on the album / playlist page: a ring fills round it while the songs come down (a click cancels), a tick once
  they're here (a click removes them). Downloaded songs carry a small tick in the list.
- **Library › Downloaded** (a chip for Navidrome / Subsonic accounts): what the account downloaded, newest first, with
  progress or size. Click opens the page, double-click or ▶ plays from disk (offline too), right-click Play / Open /
  Remove download.
- **Settings › Downloads and storage**: Download quality (Original / 320 / 192 / 128, 320 by default as Android), what the
  downloads take and where (Show in Finder / File Explorer), Remove all downloads (asks first); the audio cache's use,
  its size (250 MB – 5 GB, 500 MB by default as Android) and Clear cache.
- **Keys and files**: a song is kept under its server + user + id (Android's `OfflineKeys`: no token, so any streaming
  quality finds it and two accounts never share one); another account's downloads wait for it. Downloads are in
  `<data dir>/Downloads` with `offline.json` (no credential: the URL is signed by the account as each download starts);
  on Windows in `%LOCALAPPDATA%\Yoin\Downloads`, not the roaming `%APPDATA%`, and a roaming `Downloads` folder from an
  earlier build is moved there once (if a file can't move, the old folder stays in use until it can). The cache is in
  `<cache dir>/audio`. A quit mid-song downloads that song again next launch.
- **Playback**: `MacDesktopPlayer.itemFor` asks `LocalAudio` first, so AVFoundation (Mac) and libVLC (Windows) open the
  `file:` URI: a download at the quality it was kept, else a cached copy of the very stream it would ask for. ReplayGain
  is sent under the file's URI too. The Mac downloads what AVFoundation can't open (Ogg, Opus…) as an MP3 transcode.
- **Differs from Android**: the cache can't tee the engine's stream (AVFoundation and libVLC keep their bytes), so a
  song that plays 10 s from the network is fetched once more into the cache. No mobile-data switch, no notification;
  album pages don't open offline (the page cache is in memory), Library › Downloaded plays them instead.
- Tests: `DesktopDownloadsTest` (keys, signing, the Mac's transcode, removing, accounts, failures, a relaunch, the cache's
  size, the player opening the file with its gain; against a `stream` double), `DownloadsUiTest` (the key's ring and
  tick, the menu, Library › Downloaded, Settings and Remove all; PNGs light / dark).

## Backup and migration (parity with Android, 2026-12-16)

Settings › **Backup and migration**, right after Cloud sync (Android Cloud sync's 备份与迁移 group; shown with sync on
or off), with Android's row symbols (Download, Folder, Forward; a chevron):
**Download all data** (sync off: "Download this computer's data"), **Import from backup**, **Transfer Memories**. Each
opens a sheet like Cloud sync's (`portability/PortabilitySheets.kt`). The rules and the file format are `:shared`
`portability/` unchanged (`BackupExport`, `BackupParser`, `SnapshotAssembler`, `ImportPlanner` + `BackupMerger`,
`memories/`), run over the Mac's own sync adapters (`macSyncAdapters`), not iOS's `YoinBackup` facade (which hardcodes
the shared adapters). `portability/DesktopPortability.kt` is the Mac's port: the export, reading and planning an import,
the transfer sources, plans and runs.

- **Download all data**: the system Save dialog (AWT `FileDialog`, Downloads, `yoin-backup-YYYY-MM-DD.zip`), then the
  zip written next to it and moved into place whole (`exportTo`). Entries as Android writes them (`manifest.json`,
  `data/snapshot.json`, `readable/…`). The manifest's location is Google Drive with Cloud sync on, this device without.
  With sync on, accounts only in the cloud are in it too. The sheet shows the file's name, its size, the account and
  item counts, and what is inside, as Android's export page does. There is no Show in Finder button yet.
- **Import from backup**: the Open dialog (`.zip`), then the review: when the backup was made, where (device and
  location), that its checksum matched, and each account's counts and where it goes (Android's choices: into the
  account here, another account of the same kind, or Skip). **Merge and import** runs `BackupMerger` with global data,
  then syncs if sync is on. Damaged, foreign or newer files get Android's messages (`BackupReadException`).
- **Transfer Memories**: Android's five steps (source → target → summary → match → review → copy → done). The steps
  drop to four when nothing needs matching (same server, other user: ids carry over). Sources are this computer's
  accounts plus, with sync on, accounts only in the cloud. A cloud-only row in Cloud sync opens the flow with that
  source preset. Matching searches the target's library (`LibraryMemoryCatalog`) with the shared `TrackMatcher`, as
  iOS's `TransferMatching` does. Sure matches are checked, unsure ones ("To check") offer up to 3 candidates, missing
  ones stay in the source. Albums follow their matched songs, else an album search. The ledger means a rerun only
  copies what is new. Done offers **Remove original account card** (Settings' Sign out) for a local source, and
  **Remove original cloud data** for a cloud one.
- **Tip**: Android's CloudExportTransfer tip, once, anchored on the section (`backupTipShown`). It shows the first time
  the section is wholly on screen, not on Home as on Android.
- **Differs from Android**:
  - No ISRC lookups. Matching is by title, artist and length only, so a song Android matches by ISRC may land in "To
    check" here.
  - The Mac has no `track_album_links` table. Links a backup or transfer brings are kept in store.json
    (`trackAlbumLinks`, additive, never synced), and the rest come from the Mac's plays.
  - Without Cloud sync, the transfer ledger lives in store.json (`transferLedger`). With sync on, it is also written to
    the replica's sync_meta, as Android does.
  - A busy sheet (writing, reading, matching, copying) can't be closed with Esc or the close key. Esc elsewhere goes
    back a step.
  - The target step's "Add account" is only a hint to sign in from Settings.
  - No NeoDB note in the summary.
  - No iCloud location.
- **Tests**:
  - `DesktopBackupCompatTest` checks byte compatibility against `shared/src/commonTest/resources/golden`. The Mac's
    export entries equal `backup-export.json`'s and `backup-export-ios.zip`'s. Imports of `backup-import.json`'s cases
    give the golden counts and rows. Round trip and damaged files are covered too.
  - `TransferFlowTest` covers direct, matched, the ledger across a restart, an unreachable target, and a cloud-only
    source over a fake Google Drive.
  - `PortabilityUiTest` writes light / dark PNGs to `-Pyoin.shots`.
- **Owner review**: the tip's words (Mac wording in Android's tip style) and the sheet copy that differs from the phone
  (the match method line without ISRC).

## Not done yet

Cloud sync against a real Google account, and the kinds the Mac doesn't keep yet (AI translations and the translation language, song About, playlist backups — carried, not shown; "Cloud sync with Android");
album-page scrapbook lacks writing its own About / Ask (AI) and to-dos; Spotify against a real account ("Spotify" above); MusicKit's queue edits are built against
the macOS 27.2 SDK and unit-tested on the JVM side only — they were not run against a real Apple Music queue (the
AVQueuePlayer ones were, silently, against the mock); localisation beyond en / zh; notarization (the pipeline is ready, the owner's `notarytool` profile isn't: "Release
DMG"); a VoiceOver pass and
the app menu's zh in the packaged app (WP7 / WP9 above).
