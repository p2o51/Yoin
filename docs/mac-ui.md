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
5. Spotify: Settings → **Add Spotify** → paste the Client ID of **your own** Spotify app (developer.spotify.com; Yoin
   ships none, as on Android) whose redirect URIs include `yoin://auth/spotify/callback` → **Continue with Spotify**.
   The browser signs in and comes back to Yoin; the tokens go to the login Keychain. Audio plays in the Spotify app
   (on this Mac or elsewhere) or on a Connect speaker — Yoin is the remote ("Spotify" below). Needs Premium.
6. Data lives in `~/Library/Application Support/Yoin Desktop/store.json` (notes, scores, plays, settings).
   Scores also go to the server and hearts are the server's own, as on Android ("Scores and hearts"
   below). ? shows the keyboard shortcuts.
7. Cloud sync with Android: Settings → Cloud sync → **Turn on with Google** — the browser signs in (Drive's hidden
   app folder only) and comes back to Yoin; scores and notes then sync with the phone ("Cloud sync with Android").

## Run

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # a JBR: see "Title bar"
./gradlew :desktopApp:run                       # real player when libYoinMacPlayer loads
./gradlew :desktopApp:test                      # layout rules, mapping, Home feed, store, player, bar UI tests
#   BottomBarUiTest drives the bar with the mouse (ring hold: rate, clear + Undo, in-place release cancels, cancel,
#   unrated, click hint; heart: like, hold → playlist picker add / create; panel) and
#   writes PNGs of each state to -Pyoin.shots=<dir> (default desktopApp/build/ui-shots)
# Packaged + signed (Apple Music's consent on this Mac belongs to the Developer ID signature):
YOIN_SIGN_IDENTITY=<Developer ID SHA-1> ./gradlew :desktopApp:signMacApp \
  -Pyoin.jpackageJdk=$HOME/.gradle/jdks/jbrsdk-25/Contents/Home              # JBR SDK 25 (has jpackage)
```

Development against made-up data (never a real server): `scripts/mac/mock_subsonic_desktop.py`
serves 15 albums / 6 artists / 5 playlists with generated covers and a few synced lyrics; sign in with
`http://127.0.0.1:4534`, user `demo` and the password given to the script. It keeps stars and ratings
like a server (`star` / `unstar` / `setRating` change every song reply and `getStarred2`), and takes playlist
writes (`updatePlaylist` songIdToAdd, `createPlaylist`; one playlist, "Shared by Mika", belongs to another user);
`--record <file>` appends each write as a JSON line, `--fail-writes` refuses them.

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
and hands the redirect to the same handler macOS calls for `yoin://`; tokens in memory only); Open Spotify posts the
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
artist:<id>,playlist:<id>,search:<text>,settings,signin,focus,panel:lyrics|about|note,rail,shortcuts,
edithome,addapple`, `yoin.dev.demoMarks=1` (scores, hearts, notes and a week of plays on the mock songs),
`yoin.dev.signin=<url>|<user>|<password>` (signs in to the mock server at launch, under the last run's
account id; the token pair stays in memory, never the Keychain), `yoin.dev.rateDemo=rate|clear` (freezes
the score ring's hold, pointer in the bar at 8.6 / back on the ring = the clear button, for screenshots),
`yoin.dev.marks=rate:<0–10>,clear,heart,playlist,addto:<playlist id>,newlist:<name>,wait:<ms>` (after play and
route, on the playing song, through the same calls as the bar's ring, heart and the playlist picker: checks the
write-back against the mock),
`yoin.dev.queue=next:<albumId>:<track#>,add:…,nextalbum:<albumId>,addalbum:…,remove:<i>,move:<from>:<to>,clear,
skip:<i>,seek:<sec>,mode:<PlayMode>,open,hover:<i>,wait:<ms>` (queue edits through the menus' and the card's calls;
each step prints the queue to stderr; with the real player, `YOIN_AV_DEBUG=1` makes AVQueuePlayer print its own
queue — song ids only — after each edit).

## Layout

| Piece | File | Notes |
|---|---|---|
| Window rules | `shell/ShellLayout.kt` | pure, unit-tested: min window 960 × 620; main ≥ 560; as the window narrows the expanded rail collapses, then the panel narrows (360 → 312), then closes; search field → compact → round key; greeting hides < 1120 |
| Top row | `shell/TitleRow.kt`, `shell/TitleBar.kt` | traffic lights + back/forward, Home + search centred, greeting + shortcuts + settings + avatar (account menu with Edit Home) |
| Rail | `shell/LibraryRail.kt` | covers, each on its entity's Yoin shape as on Home (`BackdropArtwork`, Android `WidgetBackdropArtwork`: album → Bun, playlist → Ghostish, tinted from the cover; the cover at 72 % in the bottom-end corner; 56 dp collapsed, 48 dp expanded; artists a clean circle); hover (or a press) morphs the shape into the Triangle token on the expressive fast spatial spring and back on exit (Android's press morph, `ported/component/PressShapeMorph.kt`); the open page's entry marked only by the accent bar 4 dp in from the rail's edge (no box behind it), the playing record (when not the open one) by a short tick there; no score on the rail, collapsed or expanded (the collapsed rail's tooltip has it); ⌘B expands (filters, titles) |
| Bottom bar | `shell/BottomBar.kt`, `shell/RateHold.kt` | Bar v3e (owner 2026-12-04, YOI-18; prototype `desktop.js` dkBar3): a 72 dp room framed 8 dp in from the window's sides and bottom, a little taller than its 56 dp cover. Left: Now Playing's two rows — the play key (a pill while playing, a circle while paused, width on the spatial spring) and plain Next, the play-mode key at the row's end (Yoin's one key where the prototype draws shuffle + repeat: the player's modes are the phone's), over plain Previous · position · wave (20 % of the window, 200–340) · length; then speaker + slim volume slider. Right: Focus · Queue · Devices (not for Apple Music) · Note, the score ring stacked above a round-backed heart, title / artist right-aligned, the cover and an arrow (left while the panel is closed, right once open) that toggle the panel. Rating (YOI-43): hold the **score ring** 0.32 s (it never moves) and the rating bar rises above it; for a rated song the ring morphs in place into the clear button (circle → rounded square in an error tint with a bin). Drag up into the bar = live score ("Release to rate"); release there = rate. Leave the ring and come back onto it and it swells into the red 9-sided cookie ("Release to clear"): release = clear with Undo in the snackbar for 5 s. A hold released in place without leaving the ring cancels (a stray slow click never wipes a score), as does a release anywhere else; an unrated song's ring has nothing to clear. A click on the ring only says how ("Long-press the ring, then drag up into the bar to rate"). The **heart**: click = like (unchanged); hold 0.45 s = **Add to playlist** (Android's Now Playing heart, `onLongClick = onAddCurrentToPlaylist`), the release then does nothing; where the account can't add to playlists (Apple Music's library key, as Android) a hold does nothing and never likes. Mode and volume persist in settings |
| Panel | `shell/RightPanel.kt` | Lyrics / About / Note only; lyrics at 21 / 29 sp (a size up from the phone's list), the current line's centre seated at 42 % of the panel, top and bottom edges fading (`ported/component/EdgeFade.kt`) |
| Playlist picker | `shell/PlaylistPicker.kt` | the heart's long press (Android `AddToPlaylistSheet`): the song, "Create new playlist…" (a name field in place, Enter creates), the playlists the user may add to (Subsonic `canWrite`; Spotify `owner.id == me`), read fresh each time; a click adds and closes, the snackbar says "Added to X" / "Couldn't add to X" / "Created X but couldn't add tracks" |
| Queue card | `shell/QueuePanel.kt` | over the bar's right end (the bar's Queue key): Now playing · Next in queue (Clear) · Next up; click plays, hover shows ✕ and the drag handle, drag moves within a part, right-click Play / Remove, Delete removes the row under the pointer ("Queue editing" below) |
| Focus | `shell/FocusMode.kt` | aurora + dot matrix, cover + lyrics, the current lyric level with the cover's middle (measured seating, `LyricsList`), both edges fading; bar and leave key fade after 4 s idle |
| Album header | `pages/AlbumPage.kt` | Android's title cluster: the title; artist · Album · year in one size; then a quieter line of facts (songs · minutes · last played). The list closes with the release date and ℗ label, set apart; how the list works (click = scrapbook, double-click = play, right-click = menu) is a one-time tip on the first album opened and in the ? sheet |
| Pages | `pages/` | Home (Activities — the newest card takes the wide slot, 3 : 2, the second widening to its title —, Jump Back In, Recently Added, Memories deck, Rediscover, Playlists; Edit Home order/visibility), Library, Album / Playlist (+ scrapbook), Artist, Search, Settings, Sign-in |
| Shortcuts | `shell/YoinShell.kt` | Space, ← →, ⌘← ⌘→, ⌘F, ⌘B, ⌘⇧P, ⌘L, ⌘1/⌘2, ⌘[ ⌘], ⌘N, ⌘D, ⌘,, Esc, ? (AWT key dispatch) |
| Right-click | `shell/ContextMenu.kt`, `shell/Menus.kt` | track menu (Play / Play next / Add to queue …), album / playlist / artist menu (… Play next / Add to queue for all its songs) |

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

**Ported components** (`ported/`, each file names its Android source): type and shapes, backdrop
artwork (entity shapes + cover tones), wave progress, rating column bar, score cookie, lyrics list,
About receipt, scrapbook stickies / tickets / notes clippings, Focus backdrop. To be deduplicated
into a shared UI module. Icons are Yoin Symbols compiled from the sibling `../yoin-symbols` checkout.

## Data

- `data/SubsonicLibrary.kt` over `:shared`'s `SubsonicClient`; sign-in pings with the password and
  keeps only the token pair, in the login Keychain (`data/Secrets.kt`, `security -i` on stdin).
- `data/AppleMusicLibrary.kt`: REST (`/v1/me/library/*`, `/v1/me/recent/played`, catalog search and
  albums) with `AppleMusicTokens` from the player library.
- `spotify/SpotifyLibrary.kt` over the Web API (`spotify/SpotifyApi.kt`); the tokens (`SpotifyTokens`, with the Client ID
  they belong to) in the login Keychain under the account id, written back on every refresh; the Client ID itself in
  settings (`spotifyClientId`, a public identifier).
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
(`docs/cloud-sync.md`). Code: `sync/GoogleAuth.kt`, `sync/MacSyncDomain.kt`, `sync/MacCloudSync.kt`,
`shell/CloudSyncSheet.kt` (Settings › Cloud sync), `Main.kt` (URL handler, window focus triggers).

| What | Android | Mac |
|---|---|---|
| Song scores (`track_rating`) | `local_ratings`, per account, last writer wins, a clear is a value | the same rows (`LocalStore.localRatings`); a score from another device lands `needsSync = false` (not pushed to the server again, as Android) |
| Song notes (`song_note`) | per account, id kept, LWW with a live edit beating a concurrent delete, deletes as tombstones | the same; Mac notes now carry their account, title, artist, `updatedAt` (`Note`); notes from before get their service's account once (`StoreData.migrated`) |
| Album notes (`album_note`) | the scrapbook's notes, same rules | the same (album scrapbook stickies; playlist scrapbooks stay on the Mac) |
| `setting` | translation language, Spotify Client ID, scroll edge | only the Spotify Client ID (bootstrap: taken when the Mac has none and no Spotify account; published when set here); the others are skipped and carried |
| `account` descriptors | published per bound account | the same (`AccountDescriptorSyncAdapter`) |
| album ratings / reviews, Home layout, translations, About, Memory copy / titles, album titles, album links, playlist backups | synced | **not on the Mac**: no adapter, so the engine carries the records unchanged in the Mac's file (nothing Android wrote is lost or rewritten) |
| hearts | not synced (the service's state) | the same |

Accounts match as between two phones (`AccountBinder`): a Subsonic account by server + user fingerprint, Spotify by
the user id (`/v1/me`, kept as the account's `username`), Apple Music only after **Start syncing** (or **Link to …**
an Apple Music account already in Drive), as Android. Paused / removed-from-cloud accounts get Android's actions.

**Sign-in.** The iOS-type OAuth client "Yoin Mac" (client id `747031130557-jc008vcot35888b7aj057fptkhd8lnkt`, bundle
`com.gpo.yoin.mac`, no secret) through a plain Authorization Code + PKCE flow in Kotlin (what GoogleSignIn does
underneath; no SDK): **Turn on with Google** opens Google's consent page in the browser with scope
`drive.appdata` only; Google redirects to `com.googleusercontent.apps.747031130557-jc008vcot35888b7aj057fptkhd8lnkt:/oauthredirect`,
a URL scheme the app registers in Info.plist next to `yoin`, and macOS hands it to the app (AWT open-URI handler);
state checked, code swapped at `oauth2.googleapis.com/token`, the granted scopes checked ("Google didn't allow Drive
access." if Drive was unticked). The refresh token goes to the login Keychain (service `com.gpo.yoin.desktop`, account
`google-drive-sync`); access tokens stay in memory, refreshed a minute before expiry and after a 401 (Drive retries
once), a rotated refresh token is kept; a revoked one (`invalid_grant`) is forgotten and the sheet shows "Signed out of
Google" + **Sign in**. `CloudSyncCore` checks each new token's Drive `permissionId` against the account sync was
turned on with, so a cycle never writes into another Google account's Drive.

**When it syncs** (Android's triggers): the window coming forward (≤ once a minute), 8 s after a score / note /
account / Spotify Client ID change, the window losing focus with changes waiting, **Sync now**. **Turn off on this
device** keeps everything (this Mac's data, its sync copy, the Drive, the Google sign-in: turning on again needs no
browser); **Sign out** also forgets the Google sign-in. Not on the Mac: "Delete cloud data", removing another device,
"Remove from cloud", backup export / import, Memories transfer, switching to iCloud (the JVM app has no CloudKit).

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
| **Queue sheet**: Now playing · Next in queue (Clear) · Next from: album / Next up; played songs hidden | the queue card: Now playing · Next in queue (Clear) · Next up (the Mac doesn't track "playing from" yet, so no album name) |
| **Remove**: swipe a row left; any song but the current one | hover ✕, right-click → Remove from queue, or Delete / ⌫ over the row; not the current song |
| **Move**: drag a row's handle within its part (queued or the rest); Media3 `moveMediaItem(from, to)` | drag the row (hover shows the handle) within its part; same semantics |
| **Clear** (Next in queue): removes every user-added song still to play | the same (`clearQueued`) |
| **Tap a song**: plays it from its start | click a row (or right-click → Play) |
| **Shuffle**: Media3 inserts added songs at random points of its shuffle order; no reordering while shuffled ("Shuffle is on: turn it off to reorder songs."), removing works | the Mac's queue *is* the play order while shuffled, so Play next plays next and Add to queue lands after Next in queue; added songs join the unshuffled order right after the song they follow, so turning shuffle off keeps them there; no reordering while shuffled (same hint), removing works |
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
| Account: the user's own Client ID (Settings › Spotify, `spotifyClientIdFlow`; none built in), PKCE, redirect `yoin://auth/spotify/callback`, Android's scope list; tokens encrypted per profile | the same Client ID rule, PKCE, redirect and scopes; the **Add Spotify** sheet (Android's intro rows and copy, the redirect URI with a copy key); the browser signs in and macOS hands `yoin://…` back (`CFBundleURLTypes` in Info.plist, AWT `setOpenURIHandler`); state checked; tokens in the login Keychain, the Client ID in settings |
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
devices that refuse it; `yoin://` reaching this app when another app on the Mac claims the scheme too (the iPad build
of Yoin registers `yoin` as well — macOS picks one); the browser hand-off from the packaged, signed app. The owner's
Spotify app must list `yoin://auth/spotify/callback` among its redirect URIs (Android and iOS use the same one).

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

Cloud sync against a real Google account, and the kinds the Mac doesn't keep yet (album ratings / reviews, Home
layout, translations, About, playlist backups — carried, not shown; "Cloud sync with Android");
album-page scrapbook lacks Ask / About cards and to-dos; Spotify against a real account ("Spotify" above); the queue card's
"Next from: <album>" (the Mac doesn't keep what a queue was started from); MusicKit's queue edits are built against
the macOS 27.2 SDK and unit-tested on the JVM side only — they were not run against a real Apple Music queue (the
AVQueuePlayer ones were, silently, against the mock); localisation beyond en / zh; notarization.
