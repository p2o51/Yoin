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
5. Data lives in `~/Library/Application Support/Yoin Desktop/store.json` (notes, scores, plays, settings).
   Scores also go to the server and hearts are the server's own, as on Android ("Scores and hearts"
   below). ? shows the keyboard shortcuts.

## Run

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # a JBR: see "Title bar"
./gradlew :desktopApp:run                       # real player when libYoinMacPlayer loads
./gradlew :desktopApp:test                      # layout rules, mapping, Home feed, store, player, bar UI tests
#   BottomBarUiTest drives the bar with the mouse (rate, clear + Undo, cancel, unrated, like, panel) and
#   writes PNGs of each state to -Pyoin.shots=<dir> (default desktopApp/build/ui-shots)
# Packaged + signed (Apple Music's consent on this Mac belongs to the Developer ID signature):
YOIN_SIGN_IDENTITY=<Developer ID SHA-1> ./gradlew :desktopApp:signMacApp \
  -Pyoin.jpackageJdk=$HOME/.gradle/jdks/jbrsdk-25/Contents/Home              # JBR SDK 25 (has jpackage)
```

Development against made-up data (never a real server): `scripts/mac/mock_subsonic_desktop.py`
serves 15 albums / 6 artists / 5 playlists with generated covers and a few synced lyrics; sign in with
`http://127.0.0.1:4534`, user `demo` and the password given to the script. It keeps stars and ratings
like a server (`star` / `unstar` / `setRating` change every song reply and `getStarred2`);
`--record <file>` appends each write as a JSON line, `--fail-writes` refuses them.

```bash
python3 scripts/mac/mock_subsonic_desktop.py --port 4534 --password <throwaway> --media /tmp/yoin-mock
./gradlew :desktopApp:run -Pyoin.desktop.dataDir=/tmp/yoin-ui -Pyoin.fakePlayer=1 \
  -Pyoin.dev.demoMarks=1 "-Pyoin.dev.signin=http://127.0.0.1:4534|demo|<throwaway>" \
  -Pyoin.dev.play=album:al-yehang:0:36 -Pyoin.dev.route=album:al-harbor:al-harbor-t2
```

Dev switches (`app/DevHooks.kt`; also env vars for a packaged app, `yoin.dev.route` → `YOIN_DEV_ROUTE`):
`yoin.desktop.dataDir`, `yoin.fakePlayer`, `yoin.windowWidth/Height`, `yoin.dev.theme=LIGHT|DARK`,
`yoin.dev.play=album:<id>[:<index>[:<sec>]]`, `yoin.dev.route=home,library,album:<id>[:<trackId>],
artist:<id>,playlist:<id>,search:<text>,settings,signin,focus,panel:lyrics|about|note,rail,shortcuts,
edithome,addapple`, `yoin.dev.demoMarks=1` (scores, hearts, notes and a week of plays on the mock songs),
`yoin.dev.signin=<url>|<user>|<password>` (signs in to the mock server at launch, under the last run's
account id; the token pair stays in memory, never the Keychain), `yoin.dev.rateDemo=rate|clear` (freezes
the bar's hold-to-rate, pointer in the bar at 8.6 / on the clear button, for screenshots),
`yoin.dev.marks=rate:<0–10>,clear,heart,wait:<ms>` (after play and route, on the playing song, through the
same calls as the bar's heart and hold-to-rate: checks the write-back against the mock),
`yoin.dev.queue=next:<albumId>:<track#>,add:…,nextalbum:<albumId>,addalbum:…,remove:<i>,move:<from>:<to>,clear,
skip:<i>,seek:<sec>,mode:<PlayMode>,open,hover:<i>,wait:<ms>` (queue edits through the menus' and the card's calls;
each step prints the queue to stderr; with the real player, `YOIN_AV_DEBUG=1` makes AVQueuePlayer print its own
queue — song ids only — after each edit).

## Layout

| Piece | File | Notes |
|---|---|---|
| Window rules | `shell/ShellLayout.kt` | pure, unit-tested: min window 960 × 620; main ≥ 560; as the window narrows the expanded rail collapses, then the panel narrows (360 → 312), then closes; search field → compact → round key; greeting hides < 1120 |
| Top row | `shell/TitleRow.kt`, `shell/TitleBar.kt` | traffic lights + back/forward, Home + search centred, greeting + shortcuts + settings + avatar (account menu with Edit Home) |
| Rail | `shell/LibraryRail.kt` | covers with memory marks, playing bar; ⌘B expands (filters, titles, scores) |
| Bottom bar | `shell/BottomBar.kt`, `shell/RateHold.kt` | Bar v3e (owner 2026-12-04, YOI-18; prototype `desktop.js` dkBar3): a 72 dp room framed 8 dp in from the window's sides and bottom, a little taller than its 56 dp cover. Left: Now Playing's two rows — the play key (a pill while playing, a circle while paused, width on the spatial spring) and plain Next, the play-mode key at the row's end (Yoin's one key where the prototype draws shuffle + repeat: the player's modes are the phone's), over plain Previous · position · wave (20 % of the window, 200–340) · length; then speaker + slim volume slider. Right: Focus · Queue · Devices (not for Apple Music) · Note, the score ring stacked above a round-backed heart, title / artist right-aligned, the cover and an arrow (left while the panel is closed, right once open) that toggle the panel. Rating: click the heart = like; hold it 0.32 s (it never moves) and a rated song's ring morphs in place into the clear button (circle → rounded square in an error tint with a bin; under the pointer it swells into the red 9-sided cookie) while the rating bar rises above it; drag up into the bar = live score ("Release to rate"), release on the clear button = clear with Undo in the snackbar for 5 s, anywhere else = cancel. An unrated song's ring stays a ring. Mode and volume persist in settings |
| Panel | `shell/RightPanel.kt` | Lyrics / About / Note only |
| Queue card | `shell/QueuePanel.kt` | over the bar's right end (the bar's Queue key): Now playing · Next in queue (Clear) · Next up; click plays, hover shows ✕ and the drag handle, drag moves within a part, right-click Play / Remove, Delete removes the row under the pointer ("Queue editing" below) |
| Focus | `shell/FocusMode.kt` | aurora + dot matrix, cover + lyrics; bar and leave key fade after 4 s idle |
| Pages | `pages/` | Home (Activities — the newest card takes the wide slot, 3 : 2, the second widening to its title —, Jump Back In, Recently Added, Memories deck, Rediscover, Playlists; Edit Home order/visibility), Library, Album / Playlist (+ scrapbook), Artist, Search, Settings, Sign-in |
| Shortcuts | `shell/YoinShell.kt` | Space, ← →, ⌘← ⌘→, ⌘F, ⌘B, ⌘⇧P, ⌘L, ⌘1/⌘2, ⌘[ ⌘], ⌘N, ⌘D, ⌘,, Esc, ? (AWT key dispatch) |
| Right-click | `shell/ContextMenu.kt`, `shell/Menus.kt` | track menu (Play / Play next / Add to queue …), album / playlist / artist menu (… Play next / Add to queue for all its songs) |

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
- `data/LocalStore.kt`: one owner-only JSON file under Application Support — settings, notes, scores
  (`localRatings`, Android's `local_ratings` rows), album scores, recent plays (no stream or cover URLs:
  they carry Subsonic auth).
- `data/TrackMarks.kt`: scores and hearts written back as on Android (next section).
- Lyrics: the server's own first, then `:shared` `LyricsRegistry`.
- Memories (Home deck) are computed from recent plays, scores and notes (`data/HomeFeed.kt`).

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
| Spotify — **Mac** | not connected on the Mac yet: no heart, scores not possible | — | — | — |

Scores sync across devices through **cloud sync** (Google Drive appDataFolder, kind `track_rating`, per
account, last writer wins); hearts don't sync — they are the service's own state, so the phone and the Mac
agree through the server. Scores the Mac kept before this change (`ratings` in store.json) move under the
song's account and are not sent to the server (they were given as Mac-only); hearts from before (`likes`)
are kept in the file but no longer shown — the server's stars are.

Not the same yet: Android shows a song's score from a linked album copy when it has none (album links);
Android's album rows flip the heart at once (optimistic), the Mac's when the server answers; Android
seeds an Apple Music album's library state when it loads, the Mac checks it when a song plays or on add.

**Cloud sync with Android — design note, not built.** Everything but the sign-in is in the repo: `:shared`
has the whole engine for the JVM (`sync/CloudSyncKit`, `CloudSyncCore`, `DriveAppDataClient` on Ktor,
`TrackRatingSyncAdapter`, `AccountFingerprints` for Subsonic server + user scopes), and the Mac's score rows
already have Android's shape (provider tokens, song ids, null = cleared, `updatedAt`), so a `SyncDomain` over
`LocalStore` (like iOS's `SyncDomainBridge`) can carry them unchanged and keep other kinds opaque. What's
missing is a Google client the desktop app may use: Android signs in with Play services (an Android client
bound to the package + signing key), iOS with GoogleSignIn and an iOS client for bundle `com.gpo.yoin`.
Neither works for a JVM app signed as `com.gpo.yoin.mac`. The owner would need to create, in Google Cloud
project `yoin-510700` (the same project, so the same appDataFolder), either a **Desktop app** OAuth client
(loopback redirect + PKCE; Google issues it a client secret, which must be supplied at build time and never
committed) or an **iOS-type client for `com.gpo.yoin.mac`** used through GoogleSignIn in the Swift bridge
(custom URL scheme in the app's Info.plist), and add it to the consent screen's test users / verification.
Then: refresh token in the Keychain, the read-only first pull and backup as on iOS, and Settings › Cloud sync.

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
| **Queue sheet**: Now playing · Next in queue (Clear) · Next from: album / Next up; played songs hidden | the queue card: Now playing · Next in queue (Clear) · Next up (the Mac doesn't track "playing from" yet, so no album name) |
| **Remove**: swipe a row left; any song but the current one | hover ✕, right-click → Remove from queue, or Delete / ⌫ over the row; not the current song |
| **Move**: drag a row's handle within its part (queued or the rest); Media3 `moveMediaItem(from, to)` | drag the row (hover shows the handle) within its part; same semantics |
| **Clear** (Next in queue): removes every user-added song still to play | the same (`clearQueued`) |
| **Tap a song**: plays it from its start | click a row (or right-click → Play) |
| **Shuffle**: Media3 inserts added songs at random points of its shuffle order; no reordering while shuffled ("Shuffle is on: turn it off to reorder songs."), removing works | the Mac's queue *is* the play order while shuffled, so Play next plays next and Add to queue lands after Next in queue; added songs join the unshuffled order right after the song they follow, so turning shuffle off keeps them there; no reordering while shuffled (same hint), removing works |
| Apple Music: remove only, no reordering (MusicKit for Android) | Apple Music can be reordered too (MusicKit's entries on macOS) |
| Spotify: read only | Spotify doesn't play on the Mac yet |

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

Cloud sync of scores with Android (needs a Google client for the desktop app — "Scores and hearts" above);
album-page scrapbook lacks Ask / About cards and to-dos; Spotify (its heart, sign-in, playback); the queue card's
"Next from: <album>" (the Mac doesn't keep what a queue was started from); MusicKit's queue edits are built against
the macOS 27.2 SDK and unit-tested on the JVM side only — they were not run against a real Apple Music queue (the
AVQueuePlayer ones were, silently, against the mock); localisation beyond en / zh; notarization.
