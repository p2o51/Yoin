import SwiftUI

/// Now Playing's Queue pill, laid out as Android's `component/QueueSheet.kt`:
/// "Playing from" over the source, then Now playing, Next in queue (songs the
/// user queued, with Clear) and Next from: the source. Tap a row to play it,
/// long-press and drag to reorder within its part, swipe to remove (the
/// current song stays, Android rule). Songs, albums and playlists dragged in
/// from elsewhere (YoinDrag) join the queue, before the row they land on.
///
/// iOS: the sheet keeps the system's iOS 26 glass (no presentation
/// background of our own), the same material as the Devices (AirPlay) sheet.
/// Text is the cover scheme's on-surface roles, which read over it in both modes.
struct QueueSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme

    private var engine: PlayerEngine { model.player }
    private var scheme: CoverScheme { CoverScheme(album: model.playback.album, dark: colorScheme == .dark) }

    /// Android QueueRowHeight.
    private static let rowHeight: CGFloat = 64

    @Environment(\.scenePhase) private var scenePhase

    /// Spotify's own queue while it plays a song of its own (picked in the Spotify app, here or on a
    /// speaker): App Remote never reports it, so it is read through the Web API, as Android does
    /// (SpotifyMusicSource.playerQueue), when the sheet opens, when Spotify moves to another song, after
    /// an Add to queue and when Yoin comes back to the front. No timed re-read: it would spend the
    /// account's Web API allowance while the sheet sits open (audit 11-15 #37).
    @State private var spotifyQueue: SpotifyQueueRead = .loading
    /// The song [spotifyQueue] was read under: another song starts the list over.
    @State private var spotifyQueueSong: String?
    @State private var spotifyQueueRetry = 0
    /// Bumps when Yoin comes back to the front (a change made in the Spotify app shows then).
    @State private var spotifyQueueForeground = 0
    @State private var pulls = SwipePulls()
    @State private var menuTarget: QueueMenuTarget?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// How rows go to their places when the song changes under the open sheet.
    private var rowsMotion: Animation { reduceMotion ? Yoin.effects : Yoin.spatial }

    /// Spotify plays a song that isn't the queue's: the sheet shows Spotify's queue, not Yoin's parked one.
    private var spotifysOwn: PlayableTrack? {
        guard let t = engine.externalTrack, t.provider == SpotifyMapping.provider, model.store.spotify != nil else { return nil }
        return t
    }

    var body: some View {
        Group {
            if let own = spotifysOwn {
                spotifyList(own)
            } else {
                queueList
            }
        }
        .sheet(item: $menuTarget, onDismiss: {
            PlaylistActions.shared.flushPendingAdd()
            if PlaylistActions.shared.adding {
                model.queueSheetOpen = false
            }
            // A held Share: the panel rises from the root, so the queue steps aside first.
            if ShareElsewhereCenter.shared.hasPending {
                model.queueSheetOpen = false
                Task {
                    try? await Task.sleep(for: .milliseconds(450))
                    ShareElsewhereCenter.shared.flushPending(model)
                }
            }
        }) { target in
            TrackMenuSheet(track: target.entry, context: target.context)
                .environment(model)
                // A sheet of its own, even over the queue's popover.
                .environment(\.inPopover, false)
                .reportsSheetRise()
                .ySolidSheet()
        }
        .onChange(of: model.path) { _, _ in
            model.queueSheetOpen = false
        }
    }

    private var queueList: some View {
        let start = (engine.currentIndex ?? -1) + 1
        let upcoming = Array(engine.upcoming.enumerated()).map { (index: start + $0.offset, item: $0.element) }
        let queued = upcoming.filter { $0.item.userQueued }
        let next = upcoming.filter { !$0.item.userQueued }
        return List {
            header
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            if let current = engine.currentItem {
                sectionLabel(String(localized: "Now playing"))
                // By its id: the next song comes in as itself, not as the last one's words swapped.
                ForEach([current], id: \.id) { row($0, index: engine.currentIndex ?? 0, current: true) }
            }
            if !queued.isEmpty {
                sectionLabel(String(localized: "Next in queue")) {
                    // Android QueueSheet: Clear confirms.
                    UINotificationFeedbackGenerator().notificationOccurred(.success)
                    withAnimation(Yoin.spatial) { for q in queued { engine.remove(id: q.item.id) } }
                }
                part(queued)
            }
            if !next.isEmpty {
                sectionLabel(sourceTitle.map { String(localized: "Next from: \($0)") } ?? String(localized: "Next up"))
                part(next)
            }
            if upcoming.isEmpty {
                // Empty: a label, not a blank sheet under the header.
                Text(engine.currentItem == nil ? String(localized: "Queue is empty") : String(localized: "Nothing up next"))
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 24)
                    .padding(.top, 18)
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }
        }
        // Songs, albums or playlists dropped on the sheet go after what's queued (the native Mac's rule);
        // on a row, right before it.
        .dropDestination(for: YoinDragItem.self) { items, _ in
            YoinDrag.queue(items, model: model)
            return true
        }
        .animation(rowsMotion, value: [engine.currentItem?.id] + upcoming.map(\.item.id))
        .modifier(SheetChrome())
    }

    /// The sheet around either list.
    private struct SheetChrome: ViewModifier {
        func body(content: Content) -> some View {
            content
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
                // The soft scroll edge drew a grey band along the sheet's bottom edge
                // over the glass; the sheet's own rounded edge already ends the list.
                .scrollEdgeEffectHidden(true, for: .bottom)
                .contentMargins(.bottom, 16, for: .scrollContent)
                .presentationDetents([.medium, .large])
                .presentationDragIndicator(.visible)
                .presentationContentInteraction(.scrolls)
        }
    }

    /// Spotify's song, Yoin's parked queue under it when there is one (tap a row to go back to it, audit
    /// 11-15 #13; Android keeps its queue and slots the foreign song in), then what Spotify plays after
    /// it, read-only: Spotify's queue can't be reordered or trimmed from outside, and its rows don't jump
    /// (#37: until a tap can start there without the Web API on this iPhone, they don't look tappable).
    private func spotifyList(_ own: PlayableTrack) -> some View {
        List {
            header
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            sectionLabel(String(localized: "Now playing"))
            ForEach([own], id: \.id) { own in
                spotifyRow(title: own.title, artist: own.artist, cover: own.coverURL, current: true)
                    .onSecondaryClick { openMenu(for: own, current: true) }
            }
            if let parked = engine.currentItem {
                // The parked song and what follows it: a tap plays the queue again from there.
                let start = (engine.currentIndex ?? -1) + 1
                let upcoming = Array(engine.upcoming.enumerated()).map { (index: start + $0.offset, item: $0.element) }
                sectionLabel(String(localized: "Your queue"))
                row(parked, index: engine.currentIndex ?? 0, current: false)
                    .moveDisabled(true)
                part(upcoming)
            }
            switch spotifyQueue {
            case .loading:
                EmptyView()
            case .loaded(let entries) where !entries.isEmpty:
                sectionLabel(String(localized: "Next in Spotify"))
                ForEach(entries) { e in
                    spotifyRow(title: e.title, artist: e.artist, cover: e.coverURL, current: false)
                        .onSecondaryClick { openMenu(for: e) }
                }
            case .loaded:
                emptyLabel(String(localized: "Nothing up next"))
            case .failed:
                failedLabel
            }
        }
        .animation(rowsMotion, value: own.id)
        .animation(rowsMotion, value: spotifyQueue)
        .modifier(SheetChrome())
        // No timed re-read while the sheet is open (see spotifyQueue): reads again when Spotify moves to
        // another song, after an Add to queue, on Retry, and when Yoin returns to the front.
        .task(id: SpotifyQueueKey(song: own.id, revision: model.spotifyQueueRevision, retry: spotifyQueueRetry,
                                  foreground: spotifyQueueForeground)) {
            if spotifyQueueSong != own.id {
                spotifyQueueSong = own.id
                spotifyQueue = spotifyQueue.moved(to: own.id)
            }
            await readSpotifyQueue()
        }
        .task(id: own.id) { SpotifyPlayingFrom.shared.observe(own, model: model) }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { spotifyQueueForeground += 1 }
        }
    }

    private func readSpotifyQueue() async {
        guard let source = model.store.spotify else { return }
        do {
            let entries = try await source.playerQueue()
            guard !Task.isCancelled else { return }
            spotifyQueue = spotifyQueue.read(entries)
        } catch {
            PlayTrace.log("SP queue read failed \(SpotifySource.message(for: error))")
            guard !Task.isCancelled else { return }
            spotifyQueue = spotifyQueue.afterFailedRead
        }
    }

    /// The read failed with nothing shown yet: said so, with Retry (not "Nothing up next").
    private var failedLabel: some View {
        HStack(spacing: 8) {
            Text("Couldn't load Spotify's queue")
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .lineLimit(2)
            Spacer(minLength: 8)
            Button {
                spotifyQueue = .loading
                spotifyQueueRetry += 1
            } label: {
                Text("Retry")
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(scheme.primary)
                    .frame(minWidth: 44, minHeight: 36)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain).pointerHighlight()
        }
        .padding(.leading, 24)
        .padding(.trailing, 12)
        .padding(.top, 12)
        .listRowInsets(EdgeInsets())
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private func spotifyRow(title: String, artist: String, cover: URL?, current: Bool) -> some View {
        HStack(spacing: 14) {
            Group {
                if let cover {
                    RemoteCover(ref: CoverRef(url: cover), placeholder: scheme.surfaceContainerHigh)
                } else {
                    Rectangle().fill(scheme.surfaceContainerHigh)
                }
            }
            .frame(width: 48, height: 48)
            .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
            titleAndArtist(title: title, artist: artist, current: current)
            Spacer(minLength: 0)
            if current {
                YoinIcon("equalizer", size: 22)
                    .foregroundStyle(scheme.primary)
            }
        }
        .padding(.horizontal, 24)
        .frame(height: Self.rowHeight)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .listRowInsets(EdgeInsets())
        .accessibilityElement(children: .combine)
    }

    private func emptyLabel(_ text: String) -> some View {
        Text(text)
            .yoinRole(Tokens.type.bodyMedium)
            .foregroundStyle(scheme.onSurfaceVariant)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 24)
            .padding(.top, 18)
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)
            .listRowSeparator(.hidden)
    }

    /// Where the queue plays from (Android queuePlayingFrom): the album,
    /// playlist or artist page it was started on. Started from a list (Home,
    /// Library, Search): "Queue" / "Next up". The mock: its album.
    private var sourceTitle: String? {
        guard engine.currentTrack != nil else { return model.playback.album.title }
        // Spotify's own song: where Spotify plays it from (audit 11-15 #35), not the parked queue's page.
        if let own = spotifysOwn { return SpotifyPlayingFrom.shared.label(for: own)?.name }
        guard let from = model.playingFrom, !from.title.isEmpty else { return nil }
        return from.title
    }

    /// Android QueueHeader: labelMedium "Playing from" over the source in titleLarge.
    private var header: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let source = sourceTitle {
                Text("Playing from")
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                // The album / playlist scrolls rather than ending in "…" (YOI-71, Android QueueHeader).
                MarqueeText.card(source, role: Tokens.type.titleLarge, color: scheme.onSurface)
            } else {
                Text("Queue")
                    .yoinRole(Tokens.type.titleLarge)
                    .foregroundStyle(scheme.onSurface)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 24)
        .padding(.top, 24)
        .padding(.bottom, 4)
    }

    /// Android QueueSectionLabel: titleSmall SemiBold, 18 above, Clear at the end.
    private func sectionLabel(_ text: String, clear: (() -> Void)? = nil) -> some View {
        HStack(spacing: 0) {
            Text(text)
                .yoinRole(Tokens.type.titleSmall, weight: .semibold)
                .foregroundStyle(scheme.onSurface)
                .lineLimit(1)
            Spacer(minLength: 8)
            if let clear {
                Button(action: clear) {
                    Text("Clear")
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.primary)
                        .frame(minWidth: 44, minHeight: 36)
                        .contentShape(.rect)
                }
                .buttonStyle(.plain).pointerHighlight()
            }
        }
        .padding(.leading, 24)
        .padding(.trailing, 12)
        .padding(.top, 18)
        .padding(.bottom, 2)
        .listRowInsets(EdgeInsets())
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .moveDisabled(true)
        .deleteDisabled(true)
    }

    /// One part of the upcoming songs: reorders within itself, swipes away.
    private func part(_ rows: [(index: Int, item: QueueItem)]) -> some View {
        ForEach(rows, id: \.item.id) { entry in
            row(entry.item, index: entry.index, current: false, removes: true)
        }
        .onMove { offsets, destination in
            // The part's songs are one run of the queue: map its offsets onto it.
            let indices = rows.map(\.index)
            guard let first = indices.first, let last = indices.last else { return }
            let target = destination < indices.count ? indices[destination] : last + 1
            engine.move(fromOffsets: IndexSet(offsets.map { indices[$0] }), toOffset: max(first, target))
        }
    }

    /// A row's title over its artist. Only the current song scrolls (YOI-71, Android QueueTrackRow); the rest of
    /// the list keeps its "…".
    @ViewBuilder private func titleAndArtist(title: String, artist: String, current: Bool) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if current {
                MarqueeText.card(title, role: Tokens.type.bodyLarge, weight: .semibold, color: scheme.primary)
                MarqueeText.card(artist, role: Tokens.type.bodyMedium, color: scheme.onSurfaceVariant)
            } else {
                Text(title)
                    .yoinRole(Tokens.type.bodyLarge, weight: .medium)
                    .foregroundStyle(scheme.onSurface)
                Text(artist)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
            }
        }
        .lineLimit(1)
    }

    /// Android QueueTrackRow: 48 cover, 14 apart, title (bodyLarge Medium,
    /// SemiBold primary when current) over the artist (bodyMedium), the
    /// equalizer at the end of the current song.
    private func row(_ item: QueueItem, index: Int, current: Bool, removes: Bool = false) -> some View {
        let album = AppModel.album(for: item.track, library: model.library)
        // Pulled away as every row in the app is (Android's queue, YOI-164); the list closes over it.
        let remove = removes ? SwipePillAction(look: .remove(scheme, label: String(localized: "Remove"), doneLabel: String(localized: "Removed")),
                                               ends: .taken) {
            withAnimation(Yoin.spatial) { engine.remove(id: item.id) }
        } : nil
        return SwipePillFrame(swipe: pulls[item.id.uuidString], toStart: remove) {
            Button {
                // Android: select, then the sheet goes away.
                guard !current else { return }
                engine.jump(to: index)
                model.queueSheetOpen = false
            } label: {
                HStack(spacing: 14) {
                    CoverArt(palette: album.palette, cornerRadius: 0, seed: album.seed)
                        .frame(width: 48, height: 48)
                        .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
                    titleAndArtist(title: item.track.title, artist: item.track.artist, current: current)
                    Spacer(minLength: 0)
                    if current {
                        YoinIcon("equalizer", size: 22)
                            .foregroundStyle(scheme.primary)
                    }
                }
                .padding(.horizontal, 24)
                .frame(height: Self.rowHeight)
                .contentShape(.rect)
            }
            .buttonStyle(.plain).pointerHighlight()
            .onSecondaryClick { openMenu(for: item.track, current: current) }
            .accessibilityHint(current ? (engine.isPlaying ? String(localized: "Playing") : String(localized: "Paused")) : String(localized: "Plays this song"))
        }
        .yoinDropTarget(in: Rectangle(), ink: scheme.primary) { YoinDrag.queue($0, before: current ? nil : item.id, model: model) }
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .listRowInsets(EdgeInsets())
        .moveDisabled(current)
    }

    private func openMenu(for track: PlayableTrack, current: Bool) {
        guard !track.id.hasPrefix("spotify:local:") else { return }
        let album = model.store.albumForPlaying(track) ?? AppModel.album(for: track, library: model.library)
        let entry = PlaylistEntry(album: album, track: AppModel.track(for: track))
        menuTarget = QueueMenuTarget(entry: entry, context: current ? .nowPlaying : .library)
    }

    private func openMenu(for entry: SpotifySource.QueueEntry) {
        guard entry.uri.hasPrefix("spotify:track:") else { return }
        let trackId = String(entry.uri.dropFirst("spotify:track:".count))
        guard !trackId.isEmpty else { return }
        let playable = PlayableTrack(
            id: trackId, provider: SpotifyMapping.provider,
            title: entry.title, artist: entry.artist,
            album: "", albumId: nil, durationSec: 0,
            streamURL: SpotifyAudioOutput.streamURL(trackId: trackId),
            coverURL: entry.coverURL
        )
        openMenu(for: playable, current: false)
    }
}

private struct QueueMenuTarget: Identifiable {
    let id = UUID()
    let entry: PlaylistEntry
    let context: TrackMenuContext
}

/// What the queue sheet holds of Spotify's own queue.
enum SpotifyQueueRead: Equatable {
    case loading
    case loaded([SpotifySource.QueueEntry])
    case failed

    /// A read failed: a list already shown stays (a later read may answer); nothing shown is a failure.
    var afterFailedRead: SpotifyQueueRead {
        if case .loaded = self { return self }
        return .failed
    }

    /// Spotify went on to [trackId]: what followed it in the list shown stays while the queue is read again, so the
    /// list moves up instead of emptying. A song that wasn't in it, or its last: nothing to keep.
    func moved(to trackId: String) -> SpotifyQueueRead {
        guard case .loaded(let entries) = self,
              let at = entries.firstIndex(where: { $0.uri == "spotify:track:\(trackId)" }),
              at + 1 < entries.count else { return .loading }
        return .loaded(Array(entries[(at + 1)...]))
    }

    /// A fresh read over the list shown: a row still there keeps its id (a song can be queued twice), whatever the
    /// read adds before or after it, so the list moves instead of starting over; a new row gets an id of its own.
    func read(_ fresh: [SpotifySource.QueueEntry]) -> SpotifyQueueRead {
        guard case .loaded(let shown) = self else { return .loaded(fresh) }
        // What follows on from the top first: a short playlist on repeat lists the same songs again below.
        let kept = zip(shown, fresh).prefix { $0.uri == $1.uri }.count
        var ids: [Int?] = shown.prefix(kept).map(\.id)
        var rest: [Int?] = shown.dropFirst(kept).map(\.id)
        var gone: [String: [Int]] = [:]
        for change in fresh.dropFirst(kept).map(\.uri).difference(from: shown.dropFirst(kept).map(\.uri)) {
            switch change {
            case .remove(let at, let uri, _):
                if let id = rest.remove(at: at) { gone[uri, default: []].insert(id, at: 0) }
            case .insert(let at, _, _):
                rest.insert(nil, at: at)
            }
        }
        ids += rest
        var next = (shown.map(\.id).max() ?? -1) + 1
        return .loaded(zip(fresh, ids).map { entry, id in
            var entry = entry
            if let id {
                entry.id = id
            } else if let moved = gone[entry.uri]?.first {
                // Elsewhere in the list now: the same row.
                gone[entry.uri]?.removeFirst()
                entry.id = moved
            } else {
                entry.id = next
                next += 1
            }
            return entry
        })
    }
}

/// When the sheet reads Spotify's queue again.
private struct SpotifyQueueKey: Equatable {
    var song: String
    var revision: Int
    var retry: Int
    var foreground: Int
}
