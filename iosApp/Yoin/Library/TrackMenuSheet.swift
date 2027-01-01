import SwiftUI
import UIKit
import UIKit.UIGestureRecognizerSubclass

/// Where a song's sheet was opened: decides the rows it leaves out (Android
/// TrackMenuHost: an album row has no Go to album, it is that album).
struct TrackMenuContext {
    enum Kind { case library, album, playlist, nowPlaying }
    var kind: Kind
    /// Playlist rows: the playlist and the song's position, for Remove.
    var playlistId: String? = nil
    var index: Int? = nil
    /// The album page's own page 2 (Android onViewInScrapbook).
    var viewInScrapbook: (() -> Void)? = nil
    /// Opened from a cover over the shell (an Inbox picture's page): what is that page's own.
    var page: Page? = nil

    struct Page {
        /// Rows of its own, under the others.
        var rows: [TrackMenuRow]
        /// The playlists as that page shows them (the shell's sheet would open under it); nil: not from there.
        var addToPlaylist: (() -> Void)?
        /// The song is another account's than the one in use: what goes to that account's library isn't offered.
        var elsewhere = false
        /// The page goes, before what a row opens does.
        var leave: () -> Void
    }

    static var library: TrackMenuContext { TrackMenuContext(kind: .library) }
    static var nowPlaying: TrackMenuContext { TrackMenuContext(kind: .nowPlaying) }
    static func album(viewInScrapbook: (() -> Void)? = nil) -> TrackMenuContext {
        TrackMenuContext(kind: .album, viewInScrapbook: viewInScrapbook)
    }
    static func playlist(_ id: String, index: Int) -> TrackMenuContext {
        TrackMenuContext(kind: .playlist, playlistId: id, index: index)
    }
}

extension View {
    /// Long-press opens the song's sheet from the bottom (owner 2026-10-17:
    /// a bottom sheet, never a dropdown); so does a secondary click. Presented by the root host, so it
    /// rides over Now Playing and pushed pages alike.
    /// [secondaryClick] false: the host attaches `onSecondaryClick` itself, inside its own tap
    /// (a tap outside it would take the click first).
    func trackMenu(for entry: PlaylistEntry, context: TrackMenuContext = .library,
                   secondaryClick: Bool = true) -> some View {
        modifier(TrackMenuTrigger(entry: entry, context: context, secondaryClick: secondaryClick))
    }

    /// A song row of a list (Android SongListItem / AlbumTrackRow combinedClickable): the
    /// whole row plays on a tap and opens the song's sheet on a long press, and wears the
    /// pressed tint while a finger is on it. On an iPad (and the iPad app on a Mac) the hold lifts the
    /// row instead, as iPadOS lists do: carried away it drops onto the queue or a playlist, let go where
    /// it was it opens the sheet (`HoldReleaseRecognizer`).
    /// [menu]: what the long press does in place of the song's sheet (the tip page's demo phone raises its own).
    func trackRow(for entry: PlaylistEntry, context: TrackMenuContext = .library,
                  play: @escaping () -> Void, menu: (() -> Void)? = nil) -> some View {
        modifier(TrackRowGestures(entry: entry, context: context, play: play, menu: menu))
    }
}

private struct TrackRowGestures: ViewModifier {
    var entry: PlaylistEntry
    var context: TrackMenuContext
    var play: () -> Void
    @Environment(AppModel.self) private var model
    var menu: (() -> Void)?
    @State private var pressing = false
    @State private var hovered = false
    @State private var pressed = 0

    /// Where rows drag (`YoinDrag.available`: an iPad, the iPad app on a Mac): the hold lifts the row to drag
    /// it, and the sheet waits for the finger to let go where it was. Fixed for the run, so the branch below
    /// never changes the view.
    private static let holdLifts = YoinDrag.available

    private func openMenu() {
        if let menu { menu() } else { PlaylistActions.shared.openMenu(entry, context: context) }
    }

    /// The long press (iPhone) or the hold let go in place (iPad): the sheet, with the press's tick.
    private func held() {
        pressed += 1
        openMenu()
    }

    func body(content: Content) -> some View {
        let layer = PointerHover.opacity(hovered: hovered || PointerHover.preview, pressed: pressing)
        let row = content
            // Dragged onto the queue or a playlist: a pointer at once; a finger once the hold lifts the row
            // (iPad). An iPhone has no drag (YoinDrag.available): its long press opens the sheet.
            .yoinDraggable { YoinDrag.song(entry, model: model) }
            .background {
                // The pressed tint, and the same 8 % under a pointer (iPad, the iPad app on a Mac).
                RoundedRectangle(cornerRadius: Tokens.shape.LIST_ROW.cg, style: .continuous)
                    .fill(Color.primary.opacity(layer))
                    .animation(Yoin.effects, value: layer)
            }
            .contentShape(.rect(cornerRadius: Tokens.shape.LIST_ROW.cg))
            .onPointerHover { hovered = $0 }
            // A right-click (pointer, the iPad app on a Mac): the same sheet, never a play.
            .onSecondaryClick { openMenu() }
        Group {
            if Self.holdLifts {
                // Inside the tap, so a hold is never also a play. It opens the sheet only once the finger
                // lets go: until then the hold may still become a drag (the drag's own lift, at its own time).
                row.gesture(HoldRelease(onPress: { pressing = $0 }, onHold: held))
                    .onTapGesture(perform: play)
            } else {
                row.onTapGesture(perform: play)
                    .onLongPressGesture(minimumDuration: HoldReleaseRecognizer.hold, perform: held,
                                        onPressingChanged: { pressing = $0 })
            }
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: pressed)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction(named: "More") { openMenu() }
    }
}

/// The song row's hold on an iPad (`TrackRowGestures`): [onHold] once a press held for the long-press time
/// is let go where it began; [onPress] tells the row's pressed tint when a finger goes down and up.
private struct HoldRelease: UIGestureRecognizerRepresentable {
    var onPress: @MainActor (Bool) -> Void
    var onHold: @MainActor () -> Void

    func makeUIGestureRecognizer(context: Context) -> HoldReleaseRecognizer {
        let recognizer = HoldReleaseRecognizer()
        recognizer.cancelsTouchesInView = false
        recognizer.delaysTouchesEnded = false
        recognizer.onPress = onPress
        return recognizer
    }

    func updateUIGestureRecognizer(_ recognizer: HoldReleaseRecognizer, context: Context) {
        recognizer.onPress = onPress
    }

    func handleUIGestureRecognizerAction(_ recognizer: HoldReleaseRecognizer, context: Context) {
        if recognizer.state == .ended { onHold() }
    }
}

/// A press held at least `hold` and let go within `slop` of where it went down: an iPad song row's "open the
/// sheet", decided when the finger lifts rather than while it is down, because a held row may still be
/// carried off (iPadOS lifts it for drag and drop, then the drag takes the touch). Shorter presses fail, so
/// the row's tap plays; a press that travels fails, so the list scrolls or the drag goes on.
///
/// No other gesture's start ends it (`canBePrevented(by:)`): the drag's lift begins while the finger is still
/// down, and a lift let go in place has to reach `touchesEnded` here. A secondary click is never its own:
/// SecondaryClick opens the same sheet at once.
final class HoldReleaseRecognizer: UIGestureRecognizer {
    /// The long-press time (an iPhone row's `onLongPressGesture`, Android's long click).
    static let hold: TimeInterval = 0.4
    /// How far the finger may wander and still be holding in place (UIKit's long-press allowance).
    static let slop: CGFloat = 10

    var onPress: (@MainActor (Bool) -> Void)?
    private var start: CGPoint?
    private var downAt: TimeInterval = 0

    /// Whether a press that lasted [elapsed] and ended [travel] points from where it began is a hold.
    nonisolated static func isHold(elapsed: TimeInterval, travel: CGFloat) -> Bool {
        elapsed >= hold && travel <= slop
    }

    override func shouldReceive(_ event: UIEvent) -> Bool {
        !(event.type == .touches
            && SecondaryClickRecognizer.isSecondary(buttons: event.buttonMask, modifiers: event.modifierFlags))
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        guard start == nil, touches.count == 1, let touch = touches.first else {
            give(up: .failed)
            return
        }
        start = touch.windowPoint
        downAt = touch.timestamp
        onPress?(true)
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let start, let touch = touches.first else { return }
        if travel(from: start, to: touch) > Self.slop { give(up: .failed) }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let start, let touch = touches.first else {
            give(up: .failed)
            return
        }
        let hold = Self.isHold(elapsed: touch.timestamp - downAt, travel: travel(from: start, to: touch))
        give(up: hold ? .ended : .failed)
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { give(up: .failed) }

    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }

    override func reset() {
        super.reset()
        start = nil
    }

    private func travel(from start: CGPoint, to touch: UITouch) -> CGFloat {
        let p = touch.windowPoint
        return hypot(p.x - start.x, p.y - start.y)
    }

    /// Ends the press (the tint lifts) with [state].
    private func give(up state: UIGestureRecognizer.State) {
        if start != nil { onPress?(false) }
        start = nil
        self.state = state
    }
}

private struct TrackMenuTrigger: ViewModifier {
    var entry: PlaylistEntry
    var context: TrackMenuContext
    var secondaryClick: Bool
    @State private var pressed = 0

    func body(content: Content) -> some View {
        // Fixed per call site, so the branch never changes a view's identity.
        Group {
            if secondaryClick {
                content.onSecondaryClick { PlaylistActions.shared.openMenu(entry, context: context) }
            } else {
                content
            }
        }
        .onLongPressGesture(minimumDuration: 0.4) {
            pressed += 1
            PlaylistActions.shared.openMenu(entry, context: context)
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: pressed)
        .accessibilityAction(named: "More") { PlaylistActions.shared.openMenu(entry, context: context) }
    }
}

/// A song's sheet (Android TrackMenuSheet): the song (56 Thumb cover, title
/// over artist, then the file's format tags where the server names them),
/// then its record row (notes and About counts in its rating bar, and the
/// note button to its Scrapbook; owner 2026-12-03, TrackMenuRecordRow.swift),
/// then a top row of one-tap actions on the song — Play next / Add to queue /
/// Favorite / Share (owner 2026-11-03, after Apple Music's row) — then Add
/// to playlist, then Go to album / Go to artist, then
/// Remove from playlist on a playlist the user owns, then Keep screen on
/// from Now Playing. A row the song or provider can't do is left out, and so
/// is an empty group. Rows are Settings segments (20 outer / 4 inner, 2
/// apart, groups 12 apart) on the system glass sheet.
///
/// Now Playing context (the mini player's and the cover's long-press): the
/// song is the one playing, so queueing it again makes no sense — the top
/// row is Favorite / Add to playlist / Share. A top-row tap keeps the sheet
/// up (Add to playlist alone leaves: it opens its own sheet).
///
/// Present it with `.trackMenu(for:)` (or `PlaylistActions.shared.openMenu`).
/// Hosting it in a sheet of your own works too: call
/// `PlaylistActions.shared.flushPendingAdd()` from that sheet's onDismiss (and
/// `ShareElsewhereCenter.shared.flushPending` once nothing of yours is up: a held Share).
struct TrackMenuSheet: View {
    var track: PlaylistEntry
    var context: TrackMenuContext

    init(track: PlaylistEntry, context: TrackMenuContext = .library) {
        self.track = track
        self.context = context
        // Non-Apple-Music links (Spotify, etc.) are pure synchronous URL formatting:
        // resolve them upfront so the "Open in Spotify" row is present on frame 0 and
        // never resizes the sheet detent mid-presentation.
        let initialLink = track.track.id.provider == AppleMusicMapping.provider
            ? nil
            : WebLinks.url(kind: .track, id: track.track.id, appleStorefront: nil)
        _link = State(initialValue: initialLink)
    }

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.inPopover) private var inPopover
    @AppStorage("keepScreenOn") private var keepScreenOn = false
    /// The content's measured height; until the first layout, `estimatedHeight`.
    /// (A fixed 420 guess presented the sheet at one height and then re-sized
    /// it mid-rise: the opening looked like two moves.)
    @State private var height: CGFloat?
    @State private var tapped = 0
    /// The song's public link (Spotify, Apple Music), read as the sheet opens.
    @State private var link: URL?
    /// Queue buttons just tapped: their icon turns into a check for a moment.
    @State private var doneQuick: Set<String> = []
    /// The song on the copies its album is linked to (raw ids), for the record row's score.
    @State private var linkedSongs: [String] = []

    private var actions: PlaylistActions { .shared }
    private var store: LibraryStore { model.store }
    private var app: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    private typealias Row = TrackMenuRow
    private typealias Quick = TrackMenuQuick

    private var hasAlbum: Bool { Self.hasAlbum(track.album) }

    private static func hasAlbum(_ album: Album) -> Bool { !album.id.rawId.hasPrefix("song:") && !album.id.rawId.isEmpty }

    /// A song Spotify plays on its own comes without its album id or its artists' ids: read once from
    /// Spotify (GET /tracks/{id}), for Go to album, Scrapbook and Go to artist.
    @State private var resolved: PlaylistEntry?

    private var resolvesFromSpotify: Bool {
        track.track.id.provider == SpotifyMapping.provider && store.spotify != nil
            && !(favoriteTrack.map(SpotifyEpisodes.isEpisode) ?? false)
            && (!hasAlbum || TrackArtistRows.rows(credits: track.track.credits, fallbackArtistId: track.album.artistId).isEmpty)
    }

    /// The album the Go rows open: the song's own, else the one Spotify named.
    private var goAlbum: Album? {
        if hasAlbum { return track.album }
        return resolved.map(\.album).flatMap { Self.hasAlbum($0) ? $0 : nil }
    }

    private func resolveFromSpotify() async {
        guard resolvesFromSpotify, let spotify = store.spotify else { return }
        let entry = try? await spotify.track(track.track.id.rawId)
        guard !Task.isCancelled else { return }
        resolved = entry
    }
    private var artist: String { track.track.artist ?? track.album.artist }

    /// The song's title and artist, then its public link on the next line where it has one (Android
    /// detailShareText).
    private var shareText: String {
        WebLinks.shareText(title: [track.track.title, artist].filter { !$0.isEmpty }.joined(separator: " — "), url: link)
    }

    /// Hold Share: the song's links on the other services (docs/share-elsewhere.md); the sheet goes down first and
    /// the panel rises once it has gone (PlaylistActionsHost flushes it).
    private var shareElsewhere: (() -> Void)? {
        guard store.isReal, !track.track.title.trimmingCharacters(in: .whitespaces).isEmpty else { return nil }
        let entry = resolved ?? track
        let subject = ShareSubject.track(entry, webLink: link, model: model)
        let id = track.track.id
        let isrc: (() async -> String?)? = switch id.provider {
        case AppleMusicMapping.provider: { [store] in await store.apple?.isrc(trackId: id.rawId) }
        case SpotifyMapping.provider: { [store] in await store.spotify?.isrc(trackId: id.rawId) }
        default: nil
        }
        return { [dismiss] in
            ShareElsewhereCenter.shared.openAfterDismiss(subject, isrc: isrc)
            dismiss()
        }
    }

    /// The song as the engine's queue entry, for the heart Now Playing uses
    /// (NowPlayingData): the playing one itself in Now Playing context, else
    /// the store's entry; signed out, a local stand-in (nothing to write to).
    private var favoriteTrack: PlayableTrack? {
        if context.kind == .nowPlaying, let t = model.player.currentTrack, t.id == track.track.id.rawId { return t }
        if let t = store.playable(track) { return t }
        guard !store.isReal, let blank = URL(string: "about:blank") else { return nil }
        var t = PlayableTrack(id: track.track.id.rawId, provider: track.track.id.provider, title: track.track.title,
                              artist: artist, album: track.album.title, albumId: nil,
                              durationSec: Double(track.track.durationSec), streamURL: blank, coverURL: nil)
        t.starred = track.track.starred
        return t
    }

    /// Favorite, or Apple Music's add to library (Now Playing's + / ✓ button).
    private var favoriteQuick: Quick? {
        // A podcast episode can't be liked; the playing Spotify song, until its Liked Songs read answers, offers
        // no heart that would be a guess (Now Playing's heart waits the same way).
        guard let t = favoriteTrack, FavoritesStore.has(t.provider), !SpotifyEpisodes.isEpisode(t),
              context.kind != .nowPlaying || NowPlayingData.shared.isHeartKnown(t) else { return nil }
        let data = NowPlayingData.shared
        let on = data.isFavorite(t)
        let library = t.provider == AppleMusicMapping.provider
        return Quick(id: "favorite",
                     label: library ? (on ? String(localized: "Added") : String(localized: "Add")) : (on ? String(localized: "Favorited") : String(localized: "Favorite")),
                     icon: library ? (on ? "check" : "add") : (on ? "favorite_filled" : "favorite"),
                     checked: on) { [model] in
            data.toggleFavorite(t, client: model.session.client, apple: model.store.apple)
        }
    }

    private func queueQuick(next: Bool) -> Quick {
        let id = next ? "next" : "queue"
        return Quick(id: id, label: next ? String(localized: "Play next") : String(localized: "Add to queue"),
                     icon: doneQuick.contains(id) ? "check" : (next ? "skip_next" : "queue")) { [model, track] in
            model.enqueue([track], next: next) { ok in
                guard ok else { return PlaylistActions.shared.show(String(localized: "Couldn't add to queue")) }
                PlaylistActions.shared.show(next ? String(localized: "1 song will play next") : String(localized: "Added 1 song to the queue"))
                flash(id)
            }
        }
    }

    private var quick: [Quick] {
        // Another account's song can't be queued with this one's.
        if context.page?.elsewhere == true { return [Quick(id: "share", label: String(localized: "Share"), icon: "share", share: shareText)] }
        var share = Quick(id: "share", label: String(localized: "Share"), icon: "share", share: shareText)
        // A server's song has no public page: Share asks the server for a share link (Android #175).
        if link == nil, SubsonicShareLinks.canShare(.track, track.track.id), let client = store.client {
            let target = DetailLinkTarget(kind: .track, id: track.track.id,
                                          title: [track.track.title, artist].filter { !$0.isEmpty }.joined(separator: " — "))
            share = Quick(id: "share", label: String(localized: "Share"), icon: "share", closes: true) {
                SubsonicShareLinks.shared.share(target, client: client)
            }
        }
        share.onHold = shareElsewhere
        if context.kind == .nowPlaying {
            var row = [favoriteQuick].compactMap { $0 }
            if actions.canAddToPlaylist(store) {
                row.append(Quick(id: "playlist", label: String(localized: "Add to playlist"), icon: "playlist", closes: true) { [track] in
                    PlaylistActions.shared.addAfterDismiss([track])
                })
            }
            return row + [share]
        }
        // Spotify plays its own song: only its queue takes songs, and only at the end (no Play next).
        // A song Apple Music won't stream can't be queued (Android TrackMenu queueAvailable).
        let queue = track.track.notStreamed ? []
            : model.player.externalTrack != nil ? [queueQuick(next: false)]
            : [queueQuick(next: true), queueQuick(next: false)]
        return queue + [favoriteQuick].compactMap { $0 } + [share]
    }

    /// The song's public link: Spotify's is its id, Apple Music's needs the storefront.
    private func loadLink() async {
        guard link == nil else { return }
        var shop: String?
        if track.track.id.provider == AppleMusicMapping.provider { shop = await store.apple?.webStorefront() }
        guard !Task.isCancelled else { return }
        let resolvedLink = WebLinks.url(kind: .track, id: track.track.id, appleStorefront: shop)
        if resolvedLink != link { link = resolvedLink }
    }

    private func flash(_ id: String) {
        withAnimation(Yoin.effects) { _ = doneQuick.insert(id) }
        Task {
            try? await Task.sleep(for: .seconds(1.4))
            withAnimation(Yoin.effects) { _ = doneQuick.remove(id) }
        }
    }

    private var groups: [[Row]] {
        var queue: [Row] = []
        if let page = context.page {
            if let add = page.addToPlaylist { queue.append(Row(label: String(localized: "Add to playlist"), icon: "playlist", action: add)) }
            if page.elsewhere { return [queue, page.rows].filter { !$0.isEmpty } }
        } else if context.kind != .nowPlaying && actions.canAddToPlaylist(store) {
            queue.append(Row(label: String(localized: "Add to playlist"), icon: "playlist") { [track] in
                PlaylistActions.shared.addAfterDismiss([track])
            })
        }
        // Android #131: the song alone, with the rows under the quick row.
        if store.isReal, store.client != nil, track.track.id.provider == AccountScope.subsonicProvider {
            let offline = OfflineDownloads.shared
            let key = OfflineDownloads.songKey(track.track.id.rawId)
            let status = offline.status(key)
            queue.append(Row(label: OfflineDownloads.rowLabel(status, holdup: offline.holdup), icon: OfflineDownloads.rowIcon(status)) {
                [model, track] in
                offline.rowTapped(status, key: key) {
                    model.download(.init(kind: .song, id: track.track.id.rawId, title: track.track.title,
                                         subtitle: track.track.artist ?? track.album.artist,
                                         coverId: OfflineDownloads.coverId(track.album.palette.cover)), [track])
                }
            })
        }
        #if DEBUG
        // `-offlineDemo failed`: the Download row on a mock song's sheet, in that state (screenshots).
        if !store.isReal, let demo = OfflineDownloads.demoStatus {
            queue.append(Row(label: OfflineDownloads.rowLabel(demo, holdup: .wifi), icon: OfflineDownloads.rowIcon(demo)) {})
        }
        #endif
        // YOI-63 (Android #531): 加入收件箱, wherever the sheet opens; the toast that follows offers Undo.
        if InboxQuickAdd.songDraft(track, activeId: nil) != nil {
            queue.append(Row(label: InboxCopy.menuAdd, icon: "watch_later") { [track] in
                InboxQuickAdd.shared.song(track)
            })
        }
        var go: [Row] = []
        if context.kind != .album, let album = goAlbum {
            go.append(Row(label: String(localized: "Go to album"), icon: "album") { [model] in
                Self.leaveOverlays(model, context)
                model.open(album)
            })
        }
        var artistRows = TrackArtistRows.rows(credits: track.track.credits, fallbackArtistId: track.album.artistId)
        if artistRows.isEmpty, let resolved {
            artistRows = TrackArtistRows.rows(credits: resolved.track.credits, fallbackArtistId: resolved.album.artistId)
        }
        if !artistRows.isEmpty, !artist.isEmpty {
            for row in artistRows {
                let label = row.name.map { String(localized: "Go to \($0)") } ?? String(localized: "Go to artist")
                go.append(Row(label: label, icon: "artist") { [model, artist] in
                    Self.leaveOverlays(model, context)
                    model.openArtist(row.name ?? artist, id: row.artistId)
                })
            }
        } else if track.album.id.provider == "mock" {
            go.append(Row(label: String(localized: "Go to artist"), icon: "artist") { [model, artist] in
                Self.leaveOverlays(model, context)
                model.openArtist(artist)
            })
        }
        if let link, let label = WebLinks.openInLabel(link) {
            go.append(Row(label: label, icon: "music_note") { [openURL, link] in openURL(link) })
        }
        var edit: [Row] = []
        if context.kind == .playlist, let id = context.playlistId, let index = context.index,
           actions.canEditSongs(model.playlistInfo(id), store: store) {
            edit.append(Row(label: String(localized: "Remove from playlist"), icon: "delete") { [store, track] in
                PlaylistActions.shared.remove(at: index, from: id, store: store, expecting: track)
            })
        }
        edit += context.page?.rows ?? []
        return [queue, go, edit].filter { !$0.isEmpty }
    }

    /// The song's cards on its album's second page: in place on the album page, or the album opened at page 2 on
    /// the song's piece from anywhere else (Android TrackMenu `openScrapbook`). Was the "View in Scrapbook" row; now
    /// the note button at the record row's end.
    private var openScrapbook: (() -> Void)? {
        if let view = context.viewInScrapbook { return view }
        guard let album = goAlbum else { return nil }
        return { [model, track, context] in
            ScrapbookFocusRequest.shared.request(songId: track.track.id, album: album.id, openSheet: false)
            Self.leaveOverlays(model, context)
            model.open(album)
        }
    }

    /// The row above the buttons (owner 2026-12-03): the song's notes, its About entries and its score, live (the
    /// stores are observed). A score is stored here and sent to a Subsonic server as the scrapbook's score sheet
    /// does; a clear (VoiceOver's) takes it back to not rated.
    private var record: TrackMenuRecord? {
        let song = track.track
        guard !song.id.rawId.isEmpty else { return nil }
        var counts = TrackMenuRecordCounts.read(track, linked: linkedSongs)
        #if DEBUG
        if !store.isReal, let demo = TrackMenuRecordCounts.demo { counts = demo }
        #endif
        let ratings = LocalRatings.shared
        return TrackMenuRecord(
            songId: "\(song.id.provider):\(song.id.rawId)",
            notes: counts.notes,
            about: counts.about,
            rating: counts.rating,
            onRatingCommit: { [store] value in
                ratings.set(value, provider: song.id.provider, songId: song.id.rawId)
                Task { _ = await store.setRating(song, rating: value) }
            },
            onRatingClear: { [store] in
                guard ratings.rating(provider: song.id.provider, songId: song.id.rawId) != nil else { return }
                ratings.clear(provider: song.id.provider, songId: song.id.rawId)
                // Subsonic: 0 stars removes the server's rating.
                Task { _ = await store.setRating(song, rating: nil) }
            },
            onOpenScrapbook: openScrapbook.map { open in
                { [dismiss] in
                    tapped += 1
                    open()
                    dismiss()
                }
            }
        )
    }

    /// Which songs on the copies this song's album is linked to are it (Now Playing's `resolveLinkedSongs`): the
    /// album's tracks paired with each copy's. Nothing is read for an album linked to nothing.
    private func loadLinkedSongs() async {
        let album = track.album
        let ids = Self.hasAlbum(album) ? AlbumLinkStore.shared.linkedTo(provider: album.id.provider, albumId: album.id.rawId) : []
        guard !ids.isEmpty else {
            linkedSongs = []
            return
        }
        let store = store
        func tracks(_ id: String) async -> [Track]? {
            if store.album(id)?.tracks.isEmpty ?? true { await store.loadAlbum(id) }
            return store.album(id)?.tracks
        }
        guard let current = await tracks(album.id.rawId), !current.isEmpty else { return }
        var found: [String] = []
        for id in ids where id != album.id.rawId {
            guard let other = await tracks(id),
                  let match = AlbumLinkRules.counterpart(of: track.track.id.rawId, current: current, other: other) else { continue }
            found.append(match)
        }
        guard !Task.isCancelled else { return }
        linkedSongs = found
    }

    /// Going somewhere closes Search and Now Playing first (Search's own rule).
    private static func leaveOverlays(_ model: AppModel, _ context: TrackMenuContext) {
        context.page?.leave()
        withAnimation(Yoin.spatial) { model.searchActive = false }
        if model.npExpanded { model.setNowPlaying(expanded: false) }
    }

    var body: some View {
        ScrollView {
            TrackMenuBody(track: track, scheme: app, quick: quick, groups: groups, record: record,
                          onQuick: { q in
                              tapped += 1
                              q.action()
                              if q.closes { dismiss() }
                          },
                          onShare: { tapped += 1 },
                          onRow: { row in
                              tapped += 1
                              row.action()
                              dismiss()
                          }) {
                if context.kind == .nowPlaying { nowPlayingPlayerSection }
            }
            .task(id: track.track.id) { await loadLink() }
            .task(id: track.track.id) { await resolveFromSpotify() }
            .task(id: track.track.id) { await loadLinkedSongs() }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { new in
                // Avoid frame-1 detent re-solve hitches from minor (<= 2 pt) font-metric variance
                // against `estimatedHeight`; subsequent real content changes still resize above 0.5 pt.
                let tolerance: CGFloat = height == nil ? 2 : 0.5
                if abs(new - (height ?? estimatedHeight)) > tolerance { height = new }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        // No soft scroll edge: it laid a grey band along the sheet's bottom.
        .scrollEdgeEffectHidden(true, for: .bottom)
        // A popover (iPad, regular width) is the content's own size: the sheet's width, its detent's height.
        .frame(width: inPopover ? AnchoredPopover.songMenuWidth : nil,
               height: inPopover ? min((height ?? estimatedHeight) + 8, 640) : nil)
        .presentationDetents([.height(min((height ?? estimatedHeight) + 8, 640))])
        .presentationDragIndicator(.visible)
        .sensoryFeedback(.selection, trigger: tapped)
    }

    private var singRowVisible: Bool {
        context.kind == .nowPlaying && model.sing.supportsSing(model.player.currentTrack)
    }

    /// The content's height from the layout's own numbers (padding 24 + 16,
    /// header 56 + 4, groups 12 apart, the record row 40, the top row 76, rows
    /// 56 two apart, player toggles 56 each), so the sheet presents at its final detent.
    private var estimatedHeight: CGFloat {
        var h: CGFloat = 24 + headerHeight + 4 + 12 + TrackMenuBody<EmptyView>.quickHeight
        if !track.track.id.rawId.isEmpty { h += 12 + TrackMenuRecordRow.height }
        for rows in groups { h += 12 + CGFloat(rows.count) * 56 + CGFloat(max(rows.count - 1, 0)) * 2 }
        if context.kind == .nowPlaying {
            h += 12 + (singRowVisible ? (56 * 2 + 2) : 56)
        }
        return h + 16
    }

    /// The header's height: the 56 cover, or the text beside it where the format tags make it the taller
    /// (title 24, artist 20, then 4 and the tags' 18).
    private var headerHeight: CGFloat {
        var text = Tokens.type.titleMedium.lineHeight.cg
        if !artist.isEmpty { text += Tokens.type.bodyMedium.lineHeight.cg }
        if !track.track.formatTags.isEmpty { text += 4 + FormatTagRow.height }
        return max(56, text)
    }

    /// Now Playing's player section: Sing (when supported, above) + Keep screen on.
    @ViewBuilder
    private var nowPlayingPlayerSection: some View {
        let count = singRowVisible ? 2 : 1
        VStack(spacing: 2) {
            if singRowVisible {
                TrackMenuToggleRow(
                    label: String(localized: "Sing"),
                    icon: "mic",
                    scheme: app,
                    index: 0,
                    count: count,
                    isOn: Binding(
                        get: { model.sing.isEnabled },
                        set: { on in
                            tapped += 1
                            if on {
                                model.sing.enter(track: model.player.currentTrack, openLyrics: true)
                                dismiss()
                            } else {
                                model.sing.exit()
                            }
                        }
                    )
                )
            }
            TrackMenuToggleRow(
                label: String(localized: "Keep screen on"),
                icon: "light_mode",
                scheme: app,
                index: singRowVisible ? 1 : 0,
                count: count,
                isOn: Binding(get: { keepScreenOn }, set: { on in
                    keepScreenOn = on
                    UIApplication.shared.isIdleTimerDisabled = KeepScreenOnObserver.shouldDisableIdleTimer(
                        keepScreenOn: on, npExpanded: model.npExpanded,
                        isPad: model.isPad, npPanel: model.npPanel, isPlaying: model.player.isPlaying)
                    if on { NotificationCenter.default.post(name: NowPlayingGlow.roomLift, object: nil) }
                    tapped += 1
                })
            )
        }
    }

    /// ButtonGroupDefaults.connected*ButtonShapes: ends full outside, 8 inside
    /// (4 pressed); ToggleButtonDefaults.checkedShape: full all round.
    static func quickShape(_ i: Int, _ count: Int, pressed: Bool, checked: Bool) -> UnevenRoundedRectangle {
        let full = TrackMenuBody<EmptyView>.quickHeight / 2
        let inner: CGFloat = checked ? full : (pressed ? 4 : 8)
        let leading = i == 0 ? full : inner
        let trailing = i == count - 1 ? full : inner
        return UnevenRoundedRectangle(topLeadingRadius: leading, bottomLeadingRadius: leading,
                                      bottomTrailingRadius: trailing, topTrailingRadius: trailing,
                                      style: .continuous)
    }

    /// Settings segments: 20 outer, 4 inner.
    static func segment(_ i: Int, _ count: Int) -> UnevenRoundedRectangle { SheetSurface.segment(i, count) }
}

/// The song sheet's surface, shared with the surfaces that should read as the same object (the account
/// card, Home/AccountSwitcherCard.swift; owner 2026-11-13: "if the two differ it weakens the unity"):
/// the system sheet's Liquid Glass, its corner, and the rows on it.
enum SheetSurface {
    /// The sheet's material: plain Liquid Glass, no tint (what iOS 26 draws under a sheet at a detent).
    static let glass: Glass = .regular
    /// The system sheet's corner as iOS 26 draws it at a height detent, on the iPhone (its top corners)
    /// and on the iPad (the form sheet): 36. Read off the simulator, since the system gives no number; a
    /// surface away from the screen's edges can't be concentric with them.
    static let corner: CGFloat = 36

    /// surfaceContainerHigh, thinned so the sheet's glass still reads through.
    static func rowFill(_ scheme: CoverScheme, dark: Bool) -> Color {
        scheme.surfaceContainerHigh.opacity(dark ? 0.55 : 0.7)
    }

    /// Settings segments: 20 outer, 4 inner; [detached] rounds every corner (a row lifted out of its group).
    static func segment(_ i: Int, _ count: Int, detached: Bool = false) -> UnevenRoundedRectangle {
        let top: CGFloat = detached || i == 0 ? 20 : 4
        let bottom: CGFloat = detached || i == count - 1 ? 20 : 4
        return UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: bottom,
                                      bottomTrailingRadius: bottom, topTrailingRadius: top, style: .circular)
    }
}

/// One button of the song sheet's top row (Android TrackMenuQuickAction).
struct TrackMenuQuick: Identifiable {
    var id: String
    var label: String
    var icon: String
    /// Drawn selected (Favorite on): the tonal fill, rounded to a pill.
    var checked = false
    var share: String? = nil
    /// Leaves the sheet (Add to playlist opens a sheet of its own).
    var closes = false
    var action: () -> Void = {}
    /// A hold does something else (Share's Share elsewhere); VoiceOver lists it as "Share from another app".
    var onHold: (() -> Void)? = nil
}

/// One list row of the song sheet (Android TrackMenuRow).
struct TrackMenuRow: Identifiable {
    var id: String { label }
    var label: String
    var icon: String
    var share: String? = nil
    var action: () -> Void = {}
}

/// The song sheet as drawn (Android TrackMenuSheetBody): the song, its record row ([record], nil: none), the top
/// row of one-tap actions, the row groups, then [player] (Now Playing's Keep screen on). TrackMenuSheet fills it
/// from the account in use; the tip page's demo phone fills it with a made-up song (Tips/TipSongSheet.swift).
struct TrackMenuBody<Player: View>: View {
    var track: PlaylistEntry
    var scheme: CoverScheme
    var quick: [TrackMenuQuick]
    var groups: [[TrackMenuRow]]
    var record: TrackMenuRecord? = nil
    var onQuick: (TrackMenuQuick) -> Void
    /// The Share button was tapped (the system's share sheet is its own).
    var onShare: () -> Void = {}
    var onRow: (TrackMenuRow) -> Void
    @ViewBuilder var player: () -> Player

    @Environment(\.colorScheme) private var colorScheme
    /// The top-row button under the finger (it widens, its corners squeeze).
    @State private var pressedQuick: String?
    /// The top-row button just held: the tap its release makes is not a tap.
    @State private var heldQuick: String?

    var body: some View {
        VStack(spacing: 12) {
            header
            if let record { TrackMenuRecordRow(record: record, scheme: scheme) }
            quickRow
            ForEach(Array(groups.enumerated()), id: \.offset) { _, rows in
                VStack(spacing: 2) {
                    ForEach(Array(rows.enumerated()), id: \.element.id) { i, row in
                        rowView(row, shape: TrackMenuSheet.segment(i, rows.count))
                            // For the tip page's demo touch (nothing outside a demo phone).
                            .demoTarget("menuRow.\(row.icon)")
                    }
                }
            }
            player()
        }
        .padding(.horizontal, 16)
        .padding(.top, 24)
        .padding(.bottom, 16)
    }

    /// TrackMenuHeader: 56 Thumb, 16, titleMedium SemiBold over bodyMedium, then the file's format tags.
    private var header: some View {
        let artist = track.track.artist ?? track.album.artist
        let tags = track.track.formatTags
        return HStack(spacing: 16) {
            CoverArt(palette: track.album.palette, cornerRadius: 0, seed: track.album.seed)
                .frame(width: 56, height: 56)
                .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
            VStack(alignment: .leading, spacing: 0) {
                // The sheet's song and artist scroll rather than ending in "…" (YOI-71, Android TrackMenuHeader).
                MarqueeText.card(track.track.title, role: Tokens.type.titleMedium, weight: .semibold,
                                 color: scheme.onSurface)
                if !artist.isEmpty {
                    MarqueeText.card(artist, role: Tokens.type.bodyMedium, color: scheme.onSurfaceVariant)
                }
                // The file's own format (Subsonic); what is playing shows on Now Playing.
                if !tags.isEmpty {
                    FormatTagRow(tags: tags, container: scheme.secondaryContainer, content: scheme.onSecondaryContainer)
                        .padding(.top, 4)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 8)
        .padding(.bottom, 4)
    }

    // MARK: Top row

    /// Android TrackMenuQuickRow, an MD3 Expressive connected button group:
    /// 2 apart, outer corners full, inner 8; a press squeezes the inner
    /// corners to 4 and widens the button while its neighbours give way; a
    /// checked button rounds into a pill in primaryContainer.
    private var quickRow: some View {
        let row = quick
        return ConnectedRow(spacing: 2, pressed: row.firstIndex { $0.id == pressedQuick }) {
            ForEach(Array(row.enumerated()), id: \.element.id) { i, q in
                quickButton(q, index: i, count: row.count)
                    // For the tip page's demo touch (nothing outside a demo phone).
                    .demoTarget("trackMenuQuick.\(q.id)")
            }
        }
        .frame(height: Self.quickHeight)
        .animation(Yoin.spatialFast, value: pressedQuick)
    }

    static var quickHeight: CGFloat { 76 }

    @ViewBuilder
    private func quickButton(_ q: TrackMenuQuick, index: Int, count: Int) -> some View {
        let pressed = pressedQuick == q.id
        let shape = TrackMenuSheet.quickShape(index, count, pressed: pressed, checked: q.checked)
        let style = QuickPress { down in
            if down { pressedQuick = q.id } else if pressedQuick == q.id { pressedQuick = nil }
        }
        let label = quickContent(q)
            .background(q.checked ? scheme.primaryContainer : rowFill, in: shape)
            .contentShape(shape)
            .animation(Yoin.spatialFast, value: pressed)
            .animation(Yoin.spatialFast, value: q.checked)
        if let hold = q.onHold {
            // Tap shares as before; held past the long-press time the hold runs and the tap that ends it is dropped
            // (Android alsoOnLongPress). Without a text to share (the tip page's demo sheet) the tap is the button's.
            Button {
                if heldQuick == q.id { heldQuick = nil; return }
                if let text = q.share {
                    onShare()
                    SystemShare.present(text)
                } else {
                    onQuick(q)
                }
            } label: { label }
                .buttonStyle(style)
                .simultaneousGesture(LongPressGesture(minimumDuration: 0.5).onEnded { _ in
                    heldQuick = q.id
                    hold()
                })
                .accessibilityAction(named: Text("shareElsewhere.entry", comment: "Android share_elsewhere_entry")) { hold() }
                .sensoryFeedback(.impact(weight: .medium), trigger: heldQuick) { _, new in new != nil }
        } else if let text = q.share {
            ShareLink(item: text) { label }
                .buttonStyle(style)
                .simultaneousGesture(TapGesture().onEnded { onShare() })
        } else {
            Button { onQuick(q) } label: { label }
                .buttonStyle(style)
                .accessibilityAddTraits(q.checked ? .isSelected : [])
        }
    }

    private func quickContent(_ q: TrackMenuQuick) -> some View {
        VStack(spacing: 6) {
            YoinIcon(q.icon, size: 24)
                .contentTransition(.symbolEffect(.replace))
            Text(q.label)
                .yoinRole(Tokens.type.labelMedium)
                .lineLimit(1)
                .minimumScaleFactor(0.5)
        }
        .foregroundStyle(q.checked ? scheme.onPrimaryContainer : scheme.onSurface)
        .padding(.horizontal, 4)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .animation(Yoin.effects, value: q.checked)
    }

    @ViewBuilder
    private func rowView(_ row: TrackMenuRow, shape: UnevenRoundedRectangle) -> some View {
        if let text = row.share {
            ShareLink(item: text) { rowContent(row) }
                .buttonStyle(.plain).pointerHighlight()
                .background(rowFill, in: shape)
                .contentShape(shape)
        } else {
            Button { onRow(row) } label: { rowContent(row) }
                .buttonStyle(PressScale())
                .background(rowFill, in: shape)
                .contentShape(shape)
        }
    }

    /// TrackMenuRowContent: 56 tall, 20 in, icon onSurfaceVariant, 16, bodyLarge.
    private func rowContent(_ row: TrackMenuRow) -> some View {
        HStack(spacing: 16) {
            YoinIcon(row.icon, size: 24).foregroundStyle(scheme.onSurfaceVariant)
            Text(row.label)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurface)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 20)
        .frame(minHeight: 56)
        .contentShape(.rect)
    }

    /// surfaceContainerHigh, thinned so the sheet's glass still reads through.
    private var rowFill: Color { Self.rowFill(scheme, dark: colorScheme == .dark) }

    static func rowFill(_ scheme: CoverScheme, dark: Bool) -> Color { SheetSurface.rowFill(scheme, dark: dark) }
}

/// A switch row of the song sheet (Android TrackMenuToggleRow): Now Playing's Sing + Keep screen on.
struct TrackMenuToggleRow: View {
    var label: String
    var icon: String
    var scheme: CoverScheme
    var index: Int = 0
    var count: Int = 1
    @Binding var isOn: Bool
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        HStack(spacing: 16) {
            YoinIcon(icon, size: 24).foregroundStyle(scheme.onSurfaceVariant)
            Toggle(isOn: $isOn) {
                Text(label)
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurface)
            }
            .tint(scheme.primary)
        }
        .padding(.horizontal, 20)
        .frame(minHeight: 56)
        .background(TrackMenuBody<EmptyView>.rowFill(scheme, dark: colorScheme == .dark), in: TrackMenuSheet.segment(index, count))
    }
}

/// Reports the press, leaving the look to the label (the shape morph).
private struct QuickPress: ButtonStyle {
    var onPress: (Bool) -> Void

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .onChange(of: configuration.isPressed) { _, down in onPress(down) }
            .pointerHighlight()
    }
}

/// The top row's layout: equal widths, the pressed one 15 % wider and its
/// neighbours narrower (Android ButtonGroup animateWidth), so a press
/// animates as a spring on the frames.
private struct ConnectedRow: Layout {
    var spacing: CGFloat
    var pressed: Int?
    var grow: CGFloat = 0.15

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 360, height: proposal.height ?? 76)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard !subviews.isEmpty else { return }
        let weights = subviews.indices.map { $0 == pressed ? 1 + grow : 1 }
        let total = weights.reduce(0, +)
        let room = bounds.width - spacing * CGFloat(subviews.count - 1)
        var x = bounds.minX
        for (i, v) in subviews.enumerated() {
            let w = room * weights[i] / total
            v.place(at: CGPoint(x: x, y: bounds.minY), proposal: ProposedViewSize(width: w, height: bounds.height))
            x += w + spacing
        }
    }
}

// MARK: Root host

extension View {
    /// The one place the song sheet, Add to playlist, the playlist dialogs and
    /// the confirmations are presented from (RootView).
    func playlistActionsHost() -> some View { modifier(PlaylistActionsHost()) }
}

private struct PlaylistActionsHost: ViewModifier {
    @Environment(AppModel.self) private var model
    @State private var name = ""

    @Environment(\.horizontalSizeClass) private var horizontalSizeClass

    /// iPad in a regular-width window, opened by a touch or a click: the song sheet pops over from that point.
    private func pops(_ t: PlaylistActions.MenuTarget?) -> Bool {
        t?.anchor != nil && AnchoredPopover.enabled(isPad: model.isPad, horizontal: horizontalSizeClass)
    }

    func body(content: Content) -> some View {
        @Bindable var actions = PlaylistActions.shared
        content
            .sheet(item: Binding(get: { pops(actions.menu) ? nil : actions.menu }, set: { actions.menu = $0 }),
                   onDismiss: {
                       PlaylistActions.shared.flushPendingAdd()
                       ShareElsewhereCenter.shared.flushPending(model)
                   }) { t in
                TrackMenuSheet(track: t.entry, context: t.context).environment(model).reportsSheetRise().ySolidSheet()
            }
            .overlay {
                // The popover's anchor: the window, so the touch's window point is its own.
                // Skip mounting the `.popover` presentation overlay on iPhone (`!model.isPad`).
                if model.isPad {
                    Color.clear
                        .allowsHitTesting(false)
                        .ignoresSafeArea()
                        .popover(item: Binding(get: { pops(actions.menu) ? actions.menu : nil }, set: { actions.menu = $0 }),
                                 attachmentAnchor: .rect(.rect(actions.menu?.anchor ?? .zero)),
                                 // Wherever it fits round the point (a row high up, the mini player at the foot).
                                 arrowEdge: Optional<Edge>.none) { t in
                            TrackMenuSheet(track: t.entry, context: t.context)
                                .environment(model)
                                .environment(\.inPopover, true)
                                .ySolidSheet()
                                .presentationCompactAdaptation(.sheet)
                                .onDisappear {
                                    PlaylistActions.shared.flushPendingAdd()
                                    ShareElsewhereCenter.shared.flushPending(model)
                                }
                        }
                }
            }
            .sheet(item: $actions.picker) { session in
                // Dismissed any way (a swipe, a tap outside, VoiceOver's escape): what it staged is written.
                AddToPlaylistSheet(session: session).environment(model).reportsSheetRise().ySolidSheet()
                    .onDisappear { PlaylistActions.shared.commitPicker(session) }
            }
            .alert("Rename playlist", isPresented: Binding(get: { actions.renaming != nil },
                                                           set: { if !$0 { actions.renaming = nil } }),
                   presenting: actions.renaming) { p in
                TextField("Name", text: $name)
                Button("Cancel", role: .cancel) {}
                Button("Rename") { PlaylistActions.shared.rename(p, to: name, store: model.store) }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .alert("Delete playlist?", isPresented: Binding(get: { actions.deleting != nil },
                                                            set: { if !$0 { actions.deleting = nil } }),
                   presenting: actions.deleting) { p in
                Button("Cancel", role: .cancel) {}
                Button("Delete", role: .destructive) { PlaylistActions.shared.delete(p, model: model) }
            } message: { p in
                Text("\"\(p.title)\" will be removed from your library.")
            }
            .onChange(of: actions.renaming?.id) { _, _ in name = actions.renaming?.title ?? "" }
            .overlay(alignment: .bottom) {
                if let toast = actions.toast {
                    // Over the phone bar's failure banner, not on it (a held failure shows both at once).
                    let lifted = !model.isPad && model.player.failure != nil
                    ToastPill(toast: toast)
                        .padding(.horizontal, 24)
                        .padding(.bottom, 96 + (lifted ? PlaybackFailureBanner.toastLift(model.failureBannerHeight) : 0))
                        .animation(Yoin.spatial, value: lifted)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                        .id(toast.id)
                }
            }
            .sensoryFeedback(.success, trigger: actions.toast?.id)
            #if DEBUG
            .task { await PlaylistActions.shared.runDemo(model) }
            #endif
            .background(KeepScreenOnObserver())
            .shareElsewhereHost()
    }
}

/// Isolates `model.npExpanded` and `model.player.isPlaying` observation so RootView's
/// `PlaylistActionsHost` never re-evaluates on every Now Playing open/close or play/pause.
/// Matches Android `NowPlayingOverlayHost.kt`: only keeps the screen awake while Now Playing
/// is visible AND playback is actively running.
struct KeepScreenOnObserver: View {
    @Environment(AppModel.self) private var model
    @AppStorage("keepScreenOn") private var keepScreenOn = false

    nonisolated static func shouldDisableIdleTimer(keepScreenOn: Bool, npExpanded: Bool, isPad: Bool,
                                                   npPanel: Bool, isPlaying: Bool) -> Bool {
        keepScreenOn && (npExpanded || (isPad && npPanel)) && isPlaying
    }

    private var active: Bool {
        Self.shouldDisableIdleTimer(keepScreenOn: keepScreenOn, npExpanded: model.npExpanded,
                                    isPad: model.isPad, npPanel: model.npPanel, isPlaying: model.player.isPlaying)
    }

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: active, initial: true) { _, on in
                UIApplication.shared.isIdleTimerDisabled = on
            }
    }
}

/// The shell's one-line confirmation on glass; with an action (Undo), its
/// button sits after the text and only it takes touches.
struct ToastPill: View {
    var toast: PlaylistActions.Toast

    var body: some View {
        HStack(spacing: 16) {
            Text(toast.text)
                .yoinRole(Tokens.type.labelLarge)
                .lineLimit(2)
                .allowsHitTesting(false)
            if let action = toast.action {
                Button(action.label) { PlaylistActions.shared.runToastAction() }
                    .yoinRole(Tokens.type.labelLarge, weight: .semibold)
                    .buttonStyle(PressScale())
            }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
        .yGlassEffect(toast.action == nil ? .regular : .regular.interactive(), in: .capsule)
        .allowsHitTesting(toast.action != nil)
    }
}
