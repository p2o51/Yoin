# Mac UI (Compose desktop)

The macOS app's interface in `:desktopApp`, built to the desktop shell spec of 2026-12-03 (prototype
V1 "Tinted rooms" plus the owner's changes): one integrated top row, the library rail, one main page,
the optional Lyrics / About / Note panel, the bottom bar, and whole-window Focus. Playback is the
Swift player (`docs/mac-player.md`); this page is the UI and its data.

## First run (the zipped Yoin.app)

1. Unzip and move `Yoin.app` to Applications (or run it from anywhere).
2. It is signed with the Developer ID (`com.gpo.yoin.mac`, team M75T74PTC4) but **not notarized**: the
   first time, right-click (or Control-click) `Yoin.app` → **Open** → **Open**. After that it opens normally.
3. Apple Music: Settings → **Add Apple Music**. macOS may ask once for access to Apple Music / media;
   allow it. The library, recently played and catalog search then load over the Apple Music API with
   MusicKit's tokens, and songs play through MusicKit (volume = the system volume).
4. Navidrome / Subsonic: Settings (⌘,) → **Add Navidrome / Subsonic** → server URL, user, password. Only
   the Subsonic token pair is kept, in the login Keychain (item "com.gpo.yoin.desktop").
5. Data lives in `~/Library/Application Support/Yoin Desktop/store.json` (notes, scores, hearts, plays,
   settings). ? shows the keyboard shortcuts.

## Run

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # a JBR: see "Title bar"
./gradlew :desktopApp:run                       # real player when libYoinMacPlayer loads
./gradlew :desktopApp:test                      # layout rules, mapping, Home feed, store, player
# Packaged + signed (Apple Music's consent on this Mac belongs to the Developer ID signature):
YOIN_SIGN_IDENTITY=<Developer ID SHA-1> ./gradlew :desktopApp:signMacApp \
  -Pyoin.jpackageJdk=$HOME/.gradle/jdks/jbrsdk-25/Contents/Home              # JBR SDK 25 (has jpackage)
```

Development against made-up data (never a real server): `scripts/mac/mock_subsonic_desktop.py`
serves 15 albums / 6 artists / 5 playlists with generated covers and a few synced lyrics; sign in with
`http://127.0.0.1:4534`, user `demo` and the password given to the script.

```bash
python3 scripts/mac/mock_subsonic_desktop.py --port 4534 --password <throwaway> --media /tmp/yoin-mock
./gradlew :desktopApp:run -Pyoin.desktop.dataDir=/tmp/yoin-ui -Pyoin.fakePlayer=1 \
  -Pyoin.dev.demoMarks=1 -Pyoin.dev.play=album:al-yehang:0:36 -Pyoin.dev.route=album:al-harbor:al-harbor-t2
```

Dev switches (`app/DevHooks.kt`; also env vars for a packaged app, `yoin.dev.route` → `YOIN_DEV_ROUTE`):
`yoin.desktop.dataDir`, `yoin.fakePlayer`, `yoin.windowWidth/Height`, `yoin.dev.theme=LIGHT|DARK`,
`yoin.dev.play=album:<id>[:<index>[:<sec>]]`, `yoin.dev.route=home,library,album:<id>[:<trackId>],
artist:<id>,playlist:<id>,search:<text>,settings,signin,focus,panel:lyrics|about|note,rail,shortcuts,
edithome,addapple`, `yoin.dev.demoMarks=1` (scores, hearts, notes and a week of plays on the mock songs).

## Layout

| Piece | File | Notes |
|---|---|---|
| Window rules | `shell/ShellLayout.kt` | pure, unit-tested: min window 960 × 620; main ≥ 560; as the window narrows the expanded rail collapses, then the panel narrows (360 → 312), then closes; search field → compact → round key; greeting hides < 1120 |
| Top row | `shell/TitleRow.kt`, `shell/TitleBar.kt` | traffic lights + back/forward, Home + search centred, greeting + shortcuts + settings + avatar (account menu with Edit Home) |
| Rail | `shell/LibraryRail.kt` | covers with memory marks, playing bar; ⌘B expands (filters, titles, scores) |
| Bottom bar | `shell/BottomBar.kt` | 72 dp, a little taller than its 56 dp cover (owner 2026-12-04, Spotify-like). Left: song + score cookie + heart (click: like; hold: rating bar rises, drag, release writes once). Centre: Previous · short PLAY / PAUSE pill (morphing symbol) · Next as plain icons, over the wave with position / length. Right: play-mode key (repeat all → shuffle → shuffle + repeat one → repeat one, Yoin Symbols painter, lit + dot off repeat-all), speaker (mute) + slim volume slider (≥ 1180 wide), Note, panel, queue, devices, Focus. Mode and volume persist in settings |
| Panel | `shell/RightPanel.kt` | Lyrics / About / Note only |
| Focus | `shell/FocusMode.kt` | aurora + dot matrix, cover + lyrics; bar and leave key fade after 4 s idle |
| Pages | `pages/` | Home (Activities, Jump Back In, Recently Added, Memories deck, Rediscover, Playlists; Edit Home order/visibility), Library, Album / Playlist (+ scrapbook), Artist, Search, Settings, Sign-in |
| Shortcuts | `shell/YoinShell.kt` | Space, ← →, ⌘← ⌘→, ⌘F, ⌘B, ⌘⇧P, ⌘L, ⌘1/⌘2, ⌘[ ⌘], ⌘N, ⌘D, ⌘,, Esc, ? (AWT key dispatch) |
| Right-click | `shell/ContextMenu.kt`, `shell/Menus.kt` | track menu, album / playlist / artist menu |

**Title bar.** On the JetBrains Runtime the native title bar is made 52 dp tall (`jbr-api`
`CustomTitleBar`) so macOS centres the traffic lights on the row; empty parts of the row pass presses
to the system (drag, double-click zoom). The packaged app must be built with a JBR SDK for this; on
another JDK the system title bar stays and the row moves the window itself.

**Ported components** (`ported/`, each file names its Android source): type and shapes, backdrop
artwork (entity shapes + cover tones), wave progress, rating column bar, score cookie, lyrics list,
About receipt, scrapbook stickies / tickets / notes clippings, Focus backdrop. To be deduplicated
into a shared UI module. Icons are Yoin Symbols compiled from the sibling `../yoin-symbols` checkout.

## Data

- `data/SubsonicLibrary.kt` over `:shared`'s `SubsonicClient`; sign-in pings with the password and
  keeps only the token pair, in the login Keychain (`data/Secrets.kt`, `security -i` on stdin).
- `data/AppleMusicLibrary.kt`: REST (`/v1/me/library/*`, `/v1/me/recent/played`, catalog search and
  albums) with `AppleMusicTokens` from the player library.
- `data/LocalStore.kt`: one owner-only JSON file under Application Support — settings, notes, scores,
  hearts, album scores, recent plays (no stream or cover URLs: they carry Subsonic auth).
- Lyrics: the server's own first, then `:shared` `LyricsRegistry`.
- Memories (Home deck) are computed from recent plays, scores and notes (`data/HomeFeed.kt`).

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

## Not done yet

Scores and hearts stay on this Mac (not sent to Subsonic / Apple Music); no sync with Android;
album-page scrapbook lacks Ask / About cards and to-dos; Spotify; queue editing ("play next" re-hands
the queue to the player at the same second — a native insert needs MusicKit `queue.insert` and an
AVQueuePlayer insert behind a new C call); localisation beyond en / zh; notarization.
