# Open in Yoin & clipboard music links

Owner-approved 2026-11-24 (Android updated 2026-11-29; iOS aligned #388 2026-11-30). Android shipped first (#306); iOS follows `:shared`'s parser (`YoinMusicLinkParser`) with active-account-first routing, `"Open in Yoin"` Split Button account switching, and direct Search-box URL lookup (see [iOS](#ios) and [platforms.md](platforms.md)); HarmonyOS is still a gap ([platforms.md](platforms.md)).

## What it does

- **Share target "Open in Yoin"** (`在 Yoin 中打开`): text shared from any app (Spotify's or Apple Music's share sheet, a chat, a browser). A music link in it opens in Yoin; any other text goes into Library search.
- **Clipboard prompt** (setting in Settings › Features and appearance › Music links, on by default): when Yoin comes to the foreground and the clipboard holds a Spotify or Apple Music link it hasn't offered before, a small card at the bottom of the shell offers to open it.
- Yoin does **not** register to VIEW `open.spotify.com` / `music.apple.com` links: tapping a link elsewhere never lands in Yoin unasked.

## Supported links (`:shared` `YoinMusicLinkParser`)

| Service | Recognised |
| :--- | :--- |
| Spotify | `open.spotify.com/{track,album,playlist,artist}/<22-char id>` (also `play.spotify.com`, `/intl-xx/`, `/embed/`, legacy `/user/<name>/playlist/<id>`, any query such as `si=`); `spotify:{track,album,playlist,artist}:<id>` and `spotify:user:<name>:playlist:<id>` URIs; `spotify.link`, `spoti.fi`, `spotify.app.link` short links (`YoinMusicLinkKind.ShortLink`, followed by the app) |
| Apple Music | `music.apple.com/<storefront>/{song,album,playlist,artist}/<slug>/<id>` (slug and storefront optional, raw-Unicode or percent-encoded slugs, `geo.` / `embed.` hosts); an album URL with `?i=<trackId>` is that song; legacy `itunes.apple.com/<storefront>/album/<slug>/id<id>[?i=<trackId>]` |

Not links Yoin opens: podcasts/episodes/shows, Apple stations and music videos, other hosts. In shared text the **first** supported link wins; links end at whitespace, quotes and CJK / full-width punctuation (`听这首：https://…，好听`).

Swift-facing API (flat names): `YoinMusicLink` (service, kind, id, storefront, url, `key`, `canonicalUrl`, `needsRedirectResolution`), `YoinMusicLinkService`, `YoinMusicLinkKind`, `YoinMusicLinkParser.findFirst/parse/containsLink`, `YoinSpotifyPageParser.parse` → `YoinSpotifyPageMeta`. None of them throw.

## Reading what a link names (no user login)

- **Apple Music**: public catalog API (`GET /v1/catalog/<storefront>/{songs,albums,artists,playlists}/<id>`) with Yoin's developer token (`YoinTokenService`); no Music User Token is sent. The link's storefront first, then `us`. Gives title, artist / curator, album, ISRC, duration, artwork.
- **Spotify**: with a Spotify account in use, its Web API (track, album, artist). Otherwise the public open.spotify.com page, read from its `<meta>` tags (`og:title`, `og:description`, `music:musician_description`, `music:duration`, `og:image`, falling back to `<title>`). The request carries no cookie, token or identifier: a generic browser user agent and `Accept-Language: en`. Timeout 6 s.
- **Short links**: redirects followed by hand (≤ 5 hops) until one names a supported link; a Branch landing page is scanned for its first open.spotify.com link.

Failures are silent: the card keeps its plain line ("Spotify link in clipboard").

## Where a link goes (owner 2026-11-24, updated 2026-11-29)

Routed by the user's **active account** by default (or their sole account when only one exists):

- **Hit** — the target account is on the link's service (Spotify link + active Spotify account; Apple Music link + active Apple Music account). The card is rich: cover, title, artist, the service's name, and an Expressive **Open in Yoin** (`在 Yoin 中打开`) Split Button. Tapping it plays the song (`getTrack`, else by id alone) or opens the album / artist / playlist page directly on that account.
- **Found** — the target account is on another service. The card is text only (`title · artist`, no cover) with the same Expressive **Open in Yoin** Split Button (keeping `"Open in Yoin"` as its accessible name and `"Search on <service>"` on the click action label). Tapping it opens **Choose a match** (`OpenInResultsActivity`): that account is searched (ISRC first where the link's service named one, then `TrackMatcher.searchQuery`, then the bare title) and ranked with the playlist-transfer `TrackMatcher`. A found link never plays by itself, however close the match.
- **Account switcher in the Split Button menu**: opening the chevron opens a menu with **Current account** (`当前账号`) followed by **Other accounts** (`其他账号`), showing each profile's service logo and whether selecting it **Open**s (`打开`) directly or **Search**es (`搜索`) there.

The share target (`OpenInShareActivity`) shows the same prompt card with account switcher when the shared text holds a music link; plain text (or text left over when a shared short link fails to resolve) opens Library search immediately.

## Library search box URL recognition (Android, 2026-11-29)

- **URL matching the current search service** (Spotify URL while searching Spotify catalog or active Spotify library; Apple Music URL while searching Apple Music catalog or active Apple Music library): `album` / `artist` / `playlist` URLs navigate directly to the corresponding page; a `track` URL (`?i=` / `/song/` on Apple Music, `/track/` on Spotify) calls `getTrack` to resolve `albumId` and navigate to its album (falling back to keyword search if unresolved).
- **Cross-service URL (or fallback)**: resolves metadata via `MusicLinkLookup` and derives readable keywords via `OpenInMatcher.searchKeyword` (`TrackMatcher.searchQuery` for tracks, title + artist for albums, bare title for artists and playlists without curator), falling back to an offline Apple Music URL slug when metadata lookup returns nothing. Pressing Enter / Search (`submitSearch`) triggers immediate recognition (including links inside pasted/typed text) without waiting for typing debounce.

## Clipboard rules (`ClipboardLinkGate`, `ClipboardLinkWatcher`)

1. Once per foreground (process `ON_START`), when the shell window gets focus (Android only lets the focused app read the clipboard), never under the landing.
2. First only `ClipboardManager.primaryClipDescription` — reading it shows no "pasted from your clipboard" notice. The content is read only if: the setting is on; the clip isn't marked sensitive (`EXTRA_IS_SENSITIVE`); it is text (`text/plain`, `text/html`, `text/uri-list`); its timestamp differs from the last clip looked at; and, on API 31+ when classification is complete, `getConfidenceScore(TextClassifier.TYPE_URL)` ≥ 0.5.
3. Only the item's own text or URI is read (never `coerceToText`). The first supported link is offered unless its key hash (SHA-256 of `service:kind:id`) equals the last one offered. Nothing is offered before the first account exists.
4. Kept on the device (`OpenInSettingsStore`, prefs `yoin_open_in`): the toggle, the last clip timestamp, the last link hash. Never the clip text; nothing is uploaded except the link's own id to its service for the metadata read above. Not part of cloud sync.

The card auto-dismisses after 12 s (longer under TalkBack via `calculateRecommendedTimeoutMillis`), has a close button, and hides while Now Playing covers the window. Motion: `YoinMotion` expressive slide + scale + fade in, standard out; text cross-fades when the title arrives. Colours: the Continue On card's inverse surface (`continueOnCardScheme`).

## Settings › Features and appearance › Music links (Carbon + Rebecca, owner-approved 2026-11-24)

The third row of the 「功能与外观 / Features and appearance」 group (Settings IA v4), after AI features and Appearance: icon `YoinSymbols.Link`, title 「音乐链接 / Music links」, summary 「剪贴板识别已开启 / Clipboard detection on」 or 「剪贴板识别已关闭 / Clipboard detection off」 (live from `OpenInSettingsStore`). Like every v4 row it opens its own page, `SettingsFeature.MusicLinks` in `SettingsFeatureActivity` (on windows ≥ 840dp the `settings-setup` split rule puts it in the right pane and the row shows as the open one), titled 「音乐链接 / Music links」:

1. **Detect music links in clipboard** (`ClipboardLinksRow`), the switch. The whole row toggles and is a switch to TalkBack (`Role.Switch` + on/off state, via `SettingsItem(checked = …)`).
2. Two read-only rows explaining how links reach Yoin: **Open in Yoin** (`YoinSymbols.Share`: pick it from another app's share menu) and **Open or search across services** (`YoinSymbols.Search`: links open or search in your current service by default, and you can switch accounts from the card's menu).

The toggle no longer sits directly in the Features group.

## Strings (copy: Rebecca, 2026-11-24; updated 2026-11-29)

`open_in_share_label`, `open_in_open`, `open_in_link_in_clipboard`, `open_in_link_shared`, `open_in_search`, `open_in_search_on`, `open_in_current_account`, `open_in_other_accounts`, `open_in_cd_more_accounts`, `open_in_results_title`, `open_in_results_description`, `open_in_results_empty`, `settings_music_links_title`, `settings_music_links_summary_on` / `_off`, `settings_clipboard_links_title`, `settings_clipboard_links_summary`, `settings_music_links_share_title` / `_body`, `settings_music_links_cross_title` / `_body` in `res/values{,-zh-rCN}/strings_open_in.xml`. No Tip yet (owner: skip for now).

## Code

- `shared/.../openin/YoinMusicLink.kt`, `YoinSpotifyPageMeta.kt` (+ commonTest with saved Spotify page fixtures)
- `app/.../data/openin/`: `OpenInRouting` (hit / found, hit action), `OpenInMatcher` (ranking), `MusicLinkMetadata`, `MusicLinkResolver` (network), `OpenInCoordinator` (prompt + requests), `ClipboardLinkGate` / `ClipboardLinkWatcher`, `OpenInSettingsStore`
- `app/.../ui/openin/`: `OpenInCard`, `OpenInShareActivity` (target of the exported `.OpenInYoin` alias), `OpenInResultsActivity` / `Screen` / `ViewModel`
- Shell: `YoinNavHost` collects `OpenInCoordinator.requests` while resumed and draws the card above the snackbar host; `LibraryViewModel.openSearchShortcut(scope, query)`.
- Settings › Features and appearance › Music links: `MusicLinksItem` (row, `SettingsScreen.kt`), `MusicLinksPage.kt` (page + `ClipboardLinksRow`).

Back surfaces: Choose a match is a PushPage-style Activity with Pattern A native cross-Activity back (top-bar back button finishes); the share target has no window.

## iOS

Same parser (`YoinMusicLinkParser`, `YoinSpotifyPageParser` through `YoinShared`), same routing (defaults to active account or oldest profile, with Split Button menu switching across all configured accounts), same strings (Android's `strings_open_in.xml`, EN + zh-Hans, in `Localizable.xcstrings`; the extension's name in `YoinShare/InfoPlist.xcstrings`). What differs is how a link gets in.

**Share extension "Open in Yoin" (`YoinShare`)**, public API only (owner 2026-11-25: it must pass App Review; iOS sharing is secondary, the clipboard card is the main way in). It takes the shared URL (else text), writes it to the App Group `group.com.gpo.yoin` (`OpenInInbox`: the text and a timestamp), posts a Darwin notification, and shows a small confirmation (`ShareConfirmation`: ✓, 「已存到 Yoin / Saved to Yoin」, 「打开 Yoin 即可继续 / Open Yoin to continue」, 完成 / Done). It does **not** open Yoin: Apple documents `NSExtensionContext.open(_:completionHandler:)` for Today and iMessage extensions only (https://developer.apple.com/documentation/foundation/nsextensioncontext/open(_:completionhandler:)), and no App Intent can receive a share-sheet item and foreground the app. Yoin takes the text once the next time it comes to the front, or at once when it is already in front (iPad beside another app, a Mac) through the Darwin notification; older than 10 min it is dropped. Then `OpenInCoordinator.offerShared`: a music link presents the same `"Open in Yoin"` card (`fromShare = true`, Split Button account switcher) so the user can open or search in any configured account; other text (or a dead short link with surrounding text) opens Search holding it. Activation: one web URL or text. Yoin still registers no `open.spotify.com` / `music.apple.com` handling, and no URL scheme for the share.

**Clipboard: pre-detect, then the system Paste button.** iOS shows "Yoin pasted from …" whenever an app reads the pasteboard's content, so on each return to the front (launch and `willEnterForeground`, then the scene going active; never under the landing, never before the first account) Yoin only asks what reading-free APIs say: `changeCount` (a clip already looked at is skipped; the count is remembered, like Android's timestamp), `hasURLs || hasStrings`, then `detectPatterns(for: [\.probableWebURL])`. A probable web link shows the **Paste card**: the link glyph, 「剪贴板里有链接 / Link in clipboard」, SwiftUI's `PasteButton` (system label "Paste" / 「粘贴」; the secure control reads on the user's tap without the banner) and ✕. Pasted text with a Spotify / Apple Music link becomes the card proper (hit: cover, service, title, artist, Split Button **"Open"**; found: "title · artist", Split Button **"Search"**, VoiceOver "Search on <service>", chevron opens `Current account` / `Other accounts` switcher); anything else turns the card into 「未识别到音乐链接 / No music link found」 for 2.5 s (announced to VoiceOver), then it goes. Nothing is read before the tap; nothing is stored but the change count and the toggle (`OpenInSettings`, UserDefaults, not synced). The card sits over the bar on tinted Liquid Glass (solid with Solid Surfaces), leaves after 12 s while its menu is closed (not while VoiceOver runs) and hides under Now Playing and Search.

**Metadata without login (`MusicLinkResolver`)**: Apple Music through MusicKit's `MusicDataRequest` on `/v1/catalog/<storefront>/…` (the app's developer token, no user token; the link's storefront, then `us`). Spotify: the Spotify account in use's Web API, else the open.spotify.com page on an ephemeral `URLSession` (no cookies, cache or credentials; Android's generic user agent, `Accept-Language: en`, first 512 KB). Short links followed by hand (≤ 5 hops). 6 s each; failures leave the plain line.

**Hit**: `ProfileManager.switchTo` when another account is in use, then `libraryFollows` (the switched account's library is up), then a song plays alone (`SpotifySource.track` / `AppleMusicSource.catalogEntry`), an album / artist / playlist page opens. **Found**: `Route.openInResults` → `OpenInResultsView` (Choose a match, a pushed page): `LibraryStore.openInSearch` (catalogue on Apple Music / Spotify, `search3` on a server), `openInSongs(isrc:)` where the link named an ISRC, ranked by `OpenInMatcher` over the shared `TrackMatcher` (same order and "exact" rule as Android). Nothing plays until a row is tapped.

**Settings › Features and appearance › Music links** (`MusicLinksSettingsPage`, third row of the group, summary from the toggle; a `SettingsPane` in the two-pane iPad Settings; `SettingsDestination.musicLinks`): the toggle (on by default) and the two read-only rows, as on Android.

Code: `iosApp/Yoin/OpenIn/` (`OpenInRouting`, `MusicLinkResolver`, `OpenInMatcher`, `OpenInCoordinator`, `ClipboardLinks`, `OpenInInbox`, `OpenInCard`, `OpenInResultsView`, `AppModel+OpenIn`, `OpenInDemo` for QA shots), `iosApp/YoinShare/`; tests `YoinTests/OpenInTests.swift`. QA: `-screen home -openInDemo hit|found|paste|results|settings`.

Needs a real device: the share sheet entry and its confirmation, Yoin taking the share on its next return, `detectPatterns` / `PasteButton` without the paste banner, and Apple Music catalogue reads (MusicKit's developer token is not available to the ad-hoc-signed simulator build).

**iOS-only copy** (Rebecca, 2026-11-24): 「剪贴板里有链接 / Link in clipboard」 (the Paste card, before the tap) and 「未识别到音乐链接 / No music link found」 (after a paste with no supported link). Share confirmation (Rebecca, 2026-11-25; `YoinShare/Share.xcstrings`): 「已存到 Yoin / Saved to Yoin」, 「打开 Yoin 即可继续 / Open Yoin to continue」, 「完成 / Done」.
