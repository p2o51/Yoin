import SwiftUI
import YoinShared

/// A kept playlist's words (Android strings_inbox.xml's inbox_playlist_*, EN and zh-Hans), one place.
enum InboxPlaylistCopy {
    static func progress(_ done: Int, _ total: Int) -> String {
        String(format: NSLocalizedString("inbox.playlist.progress %1$lld %2$lld", value: "%1$lld/%2$lld", comment: ""),
               done, total)
    }
    static func foundCount(_ found: Int, _ total: Int) -> String {
        String(format: NSLocalizedString("inbox.playlist.found_count %1$lld %2$lld", value: "Found %1$lld/%2$lld",
                                         comment: ""), found, total)
    }
    static func matchingCount(_ done: Int, _ total: Int) -> String {
        String(format: NSLocalizedString("inbox.playlist.matching_count %1$lld %2$lld", value: "Matching %1$lld/%2$lld…",
                                         comment: ""), done, total)
    }
    static var queued: String { String(localized: "inbox.playlist.queued", defaultValue: "Waiting to match…") }
    static var noneFound: String { String(localized: "inbox.playlist.none_found", defaultValue: "No playable songs found") }
    static var play: String { String(localized: "inbox.playlist.play", defaultValue: "Play") }
    static var playAll: String { String(localized: "inbox.playlist.play_all", defaultValue: "Play all") }
    static var save: String { String(localized: "inbox.playlist.save", defaultValue: "Save playlist") }
    static var view: String { String(localized: "inbox.playlist.view", defaultValue: "View playlist") }
    static func saved(account: String, title: String, count: Int) -> String {
        String(format: NSLocalizedString("inbox.playlist.saved %1$@ %2$@ %3$lld", value: "Saved \"%2$@\" on %1$@ (%3$lld songs)",
                                         comment: ""), account, title, count)
    }
    static var saveFailed: String { String(localized: "inbox.playlist.save_failed", defaultValue: "Couldn't create playlist") }
    static var playFailed: String {
        String(localized: "inbox.playlist.play_failed", defaultValue: "Couldn't start playback on this account")
    }
    static func continueMatch(_ n: Int) -> String {
        String(format: NSLocalizedString("inbox.playlist.continue_match %lld", value: "Match remaining %lld songs",
                                         comment: ""), n)
    }
    static func matchedSection(_ n: Int) -> String {
        String(format: NSLocalizedString("inbox.playlist.matched_section %lld", value: "Matched (%lld)", comment: ""), n)
    }
    static func unmatchedSection(_ n: Int) -> String {
        String(format: NSLocalizedString("inbox.playlist.unmatched_section %lld", value: "Not found (%lld)", comment: ""), n)
    }
    static var replace: String { String(localized: "inbox.playlist.replace", defaultValue: "Replace") }
    static var remove: String { String(localized: "inbox.playlist.remove", defaultValue: "Remove") }
    static var searchTitle: String { String(localized: "inbox.playlist.search_title", defaultValue: "Replace song") }
    static var searchHint: String { String(localized: "inbox.playlist.search_hint", defaultValue: "Search songs or artists") }
    static var searchEmpty: String { String(localized: "inbox.playlist.search_empty", defaultValue: "No matching songs") }
    static var pickedTag: String { String(localized: "inbox.playlist.picked_tag", defaultValue: "Replaced") }
    static var unreadable: String {
        String(localized: "inbox.playlist.unreadable", defaultValue: "Couldn't read this playlist's songs right now")
    }
}

/// Which kept playlist's songs page is open.
struct InboxPlaylistPageRequest: Identifiable, Hashable {
    var entryId: String
    var id: String { entryId }
}

/// A kept playlist's songs page (Android InboxPlaylistScreen / InboxPlaylistViewModel, YOI-63): the playlist as a card
/// with its cover, how much of it was found and its keys; one emblem per account; the songs not found as prints (a tap
/// looks for one by hand); then those found (a tap plays the playlist from there, a pull puts one in that account's
/// library). "…" looks again for the missing ones. In a wide window the card stands beside the songs.
struct InboxPlaylistPage: View {
    var entryId: String

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var selected: String?
    @State private var reading = false
    @State private var refreshing = false
    @State private var replacing: Replace?
    @State private var width: CGFloat = 0
    @State private var handoff = InboxTitleHandoff()
    @State private var pulls = SwipePulls()
    /// The songs put in a library here, by account and song.
    @State private var added: Set<String> = []

    struct Replace: Identifiable, Hashable {
        var position: Int
        var title: String
        var artist: String
        var profileId: String
        var provider: String
        var id: Int { position }
    }

    /// Wide enough for the playlist's card beside its songs; the card beside them is as wide as an opened one on the
    /// wall; songs in one column read no wider than that.
    static let twoPanes: CGFloat = 840
    static let headPane: CGFloat = 404
    static let oneColumn: CGFloat = 640
    static let edge: CGFloat = 16

    private var store: InboxStore { .shared }
    private var matcher: InboxPlaylistMatcher { .shared }

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        let accounts = InboxCoordinator.shared.accounts()
        let account = accounts.first { $0.id == selected } ?? accounts.first
        let entry = store.entry(entryId)
        let page = store.playlist(entryId).flatMap { playlist in
            entry.map { entry in
                InboxPlaylistPageUI(entry: entry, playlist: playlist, match: account.flatMap { store.playlistMatch(entryId, profileId: $0.id) },
                                    active: matcher.active.flatMap { $0.entryId == entryId && $0.profileId == account?.id ? $0 : nil })
            }
        }
        ZStack {
            if let page {
                content(page, accounts: accounts, account: account)
            } else if reading {
                AboutMorphIndicator(color: scheme.primary, size: 48).frame(maxWidth: .infinity, maxHeight: .infinity)
                    .transition(.opacity)
            } else {
                Text(InboxPlaylistCopy.unreadable)
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 32)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .transition(.opacity)
            }
        }
        .animation(Yoin.effects, value: page == nil)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .safeAreaBar(edge: .top) { bar(page, account: account) }
        .background(scheme.surface.ignoresSafeArea())
        // The shell's toast sits under this page: it has its own.
        .overlay(alignment: .bottom) {
            if let t = PlaylistActions.shared.toast {
                ToastPill(toast: t)
                    .padding(.horizontal, 24)
                    .padding(.bottom, 12)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .id(t.id)
            }
        }
        .animation(Yoin.spatial, value: PlaylistActions.shared.toast)
        .task {
            if selected == nil { selected = accounts.first?.id }
            if store.playlist(entryId) == nil {
                reading = true
                _ = await ShareToInbox.shared.playlistOf(entryId)
                reading = false
            }
            matcher.enqueue(entryId)
        }
        .sheet(item: $replacing) { replace in
            InboxPlaylistReplaceSheet(request: replace, scheme: scheme, palette: { hit in
                palette(InboxPlaylistTrackMatch(position: 0, status: .picked, trackId: hit.track.id, title: hit.track.title, albumId: hit.albumId,
                                                artworkUrl: hit.artwork, coverKey: hit.coverId), in: replace.profileId)
            }, onPick: { hit in
                store.setPlaylistTrack(entryId, profileId: replace.profileId, provider: replace.provider,
                                       position: replace.position, InboxPlaylistTrackMatch(
                                           position: replace.position, status: .picked, trackId: hit.track.id,
                                           title: hit.track.title, artist: hit.track.artist, album: hit.track.album,
                                           albumId: hit.albumId, durationSec: hit.track.durationSec.map { Int($0.int32Value) },
                                           artworkUrl: hit.artwork, coverKey: hit.coverId))
                UINotificationFeedbackGenerator().notificationOccurred(.success)
                replacing = nil
            })
        }
    }

    // MARK: The top bar

    private func bar(_ page: InboxPlaylistPageUI?, account: InboxAccount?) -> some View {
        HStack(spacing: 4) {
            Button { dismiss() } label: { Self.barIcon("back", scheme) }
                .buttonStyle(.plain).pointerHighlight()
                .yGlassEffect(.regular.interactive(), in: .circle)
                .frame(width: 48, height: 48)
                .accessibilityLabel(InboxCopy.fullBack)
            Text(page?.entry.title ?? "")
                .yoinRole(Tokens.type.titleLarge)
                .foregroundStyle(scheme.onSurface)
                .lineLimit(1)
                .modifier(InboxTitleHandoff.Arriving(handoff: handoff))
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityHidden(true)
            if let page, let account {
                Menu {
                    Button { refresh(account) } label: { Label { Text(InboxWallCopy.again) } icon: { YoinIcon("refresh") } }
                        .disabled(!page.refreshable || refreshing)
                        .accessibilityIdentifier("inboxSearchAgain")
                } label: { Self.barIcon("more_horizontal", scheme) }
                    .buttonStyle(.plain).pointerHighlight()
                    .yGlassEffect(.regular.interactive(), in: .circle)
                    .frame(width: 48, height: 48)
                    .accessibilityLabel(InboxImageCopy.more)
                    .accessibilityIdentifier("inboxPlaylistMenu")
            }
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(alignment: .top) {
            ProgressiveEdgeBlur(tint: scheme.surface, dense: true)
                .padding(.bottom, -10)
                .ignoresSafeArea(edges: .top)
        }
    }

    private static func barIcon(_ name: String, _ scheme: CoverScheme) -> some View {
        YoinIcon(name, size: 22)
            .foregroundStyle(scheme.onSurface)
            .frame(width: 40, height: 40)
            .contentShape(.circle)
    }

    // MARK: The page

    @ViewBuilder
    private func content(_ page: InboxPlaylistPageUI, accounts: [InboxAccount], account: InboxAccount?) -> some View {
        if width >= Self.twoPanes {
            HStack(alignment: .top, spacing: 0) {
                ScrollView {
                    VStack(spacing: 12) {
                        head(page, account: account, tall: true)
                        if accounts.count > 1 { tabs(accounts, account: account, edge: 0) }
                    }
                    .animation(Yoin.spatial, value: page.continues)
                    .frame(width: Self.headPane)
                    .padding(.leading, Self.edge)
                    .padding(.top, 8)
                    .padding(.bottom, 32)
                }
                .scrollIndicators(.hidden)
                .fixedSize(horizontal: true, vertical: false)
                ScrollView { songs(page, account: account).padding(.top, 8).padding(.bottom, 32) }
            }
            .onAppear { handoff.leave() }
        } else {
            ScrollView {
                VStack(spacing: 0) {
                    // The card's own edge, a little out from the songs'.
                    head(page, account: account, tall: false).padding(.horizontal, 8)
                    if accounts.count > 1 { tabs(accounts, account: account, edge: Self.edge).padding(.top, 12) }
                    songs(page, account: account).padding(.top, 16)
                }
                // The card and all under it move as one when its button comes and goes.
                .animation(Yoin.spatial, value: page.continues)
                .frame(maxWidth: Self.oneColumn)
                .frame(maxWidth: .infinity)
                .padding(.top, 8)
                .padding(.bottom, 32)
            }
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { handoff.viewport = $0 }
            .accessibilityIdentifier("inboxPlaylistScroll")
        }
    }

    private func head(_ page: InboxPlaylistPageUI, account: InboxAccount?, tall: Bool) -> some View {
        let key = InboxSearchKey(entryId: entryId, profileId: account?.id ?? "")
        return InboxPlaylistHead(
            page: page, palette: cover(page, account: account), tall: tall, scheme: scheme,
            saving: matcher.saving.contains(key),
            saved: !page.found.isEmpty && matcher.made[key] == page.found.map(\.trackId),
            handoff: tall ? nil : handoff,
            onPlay: { play(account) },
            onSave: { if let account { matcher.savePlaylist(entryId, profileId: account.id) } },
            onContinue: { if let account { matcher.continueMatching(entryId, profileId: account.id) } })
    }

    private func tabs(_ accounts: [InboxAccount], account: InboxAccount?, edge: CGFloat) -> some View {
        InboxPlaylistAccounts(accounts: accounts, selected: account?.id, scheme: scheme, edge: edge) { id in
            withAnimation(Yoin.spatial) { selected = id }
        }
    }

    private func songs(_ page: InboxPlaylistPageUI, account: InboxAccount?) -> some View {
        let original = store.original(entryId).map { InboxOriginalUI($0) }
        let slabs = page.slabs(waits: original == nil)
        return VStack(alignment: .leading, spacing: 0) {
            // The share's own songs first (Inbox phase 2): they play from the share as they are.
            if let original {
                InboxPlaylistOriginalGroup(original: original, tracks: page.playlist.tracks, scheme: scheme) { index in
                    Task { await InboxPlayback.shared.playOriginal(entryId, startIndex: index) }
                }
                .padding(.horizontal, Self.edge)
                .padding(.bottom, 24)
            }
            if !page.missing.isEmpty, let account {
                VStack(alignment: .leading, spacing: 0) {
                    Text(InboxWallCopy.none)
                        .yoinRole(Tokens.type.titleLarge)
                        .foregroundStyle(scheme.onSurface)
                        .padding(.horizontal, Self.edge)
                        .accessibilityAddTraits(.isHeader)
                    InboxPlaylistMissing(rows: page.missing, scheme: scheme,
                                         palette: { palette($0, in: account.id) },
                                         onSearch: { row in
                                             replacing = Replace(position: row.position, title: row.title, artist: row.artist,
                                                                 profileId: account.id, provider: account.provider)
                                         },
                                         onTake: { row in
                                             guard let track = row.candidate else { return }
                                             store.setPlaylistTrack(entryId, profileId: account.id, provider: account.provider,
                                                                    position: row.position, track)
                                         },
                                         onRemove: { row in
                                             store.setPlaylistTrack(entryId, profileId: account.id, provider: account.provider,
                                                                    position: row.position, nil)
                                         })
                }
                .padding(.bottom, 16)
                .transition(.opacity)
            }
            LazyVStack(spacing: 3) {
                ForEach(slabs) { slab in
                    InboxPlaylistSong(
                        slab: slab, first: slab.id == slabs.first?.id, last: slab.id == slabs.last?.id, scheme: scheme,
                        palette: slab.match.map { palette($0, in: account?.id) },
                        added: slab.match?.trackId.map { added.contains("\(account?.id ?? "")|\($0)") } ?? false,
                        swipe: pulls["\(account?.id ?? "")|\(slab.id)"],
                        onPlay: { play(account, from: slab.id) },
                        onAdd: { if let account, let match = slab.match { add(match, to: account) } })
                        .transition(.opacity)
                }
            }
            .padding(.horizontal, Self.edge)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .animation(Yoin.spatial, value: page.shape)
    }

    // MARK: What it does

    private func play(_ account: InboxAccount?, from position: Int? = nil) {
        guard let account else { return }
        Task { await InboxPlaylistActions.play(entryId, profileId: account.id, startPosition: position, model: model) }
    }

    /// Search again: the songs this account didn't have are looked for once more; the found and picked ones stay.
    private func refresh(_ account: InboxAccount) {
        guard !refreshing else { return }
        refreshing = true
        UISelectionFeedbackGenerator().selectionChanged()
        Task {
            if await !matcher.refresh(entryId, profileId: account.id) {
                PlaylistActions.shared.show(InboxRecognizeCopy.failedNetwork)
            }
            refreshing = false
        }
    }

    /// One found song into that account's library: said at once, taken back if it didn't go through.
    private func add(_ match: InboxPlaylistTrackMatch, to account: InboxAccount) {
        guard let track = match.trackId, let provider = match.provider, let rawId = match.rawId else { return }
        let key = "\(account.id)|\(track)"
        guard !added.contains(key) else { return }
        withAnimation(Yoin.spatialFast) { _ = added.insert(key) }
        Task {
            do {
                try await InboxCoordinator.shared.write(account.id, .song, provider, rawId)
            } catch {
                withAnimation(Yoin.spatialFast) { _ = added.remove(key) }
                PlaylistActions.shared.show(InboxCopy.addFailed)
            }
        }
    }

    // MARK: Covers

    private func palette(_ match: InboxPlaylistTrackMatch, in profileId: String?) -> CoverPalette {
        InboxPlaylistPageUI.palette(match, profileId: profileId, store: model.store, activeId: InboxCoordinator.shared.activeId())
    }

    /// Its own cover, else the first song's found, else its letter.
    private func cover(_ page: InboxPlaylistPageUI, account: InboxAccount?) -> CoverPalette {
        let own = InboxCovers.palette(page.entry, store: model.store, activeId: InboxCoordinator.shared.activeId())
        guard own.cover == nil, InboxDemo.palette(page.entry) == nil else { return own }
        return page.found.lazy.map { palette($0.match, in: account?.id) }.first { $0.cover != nil || InboxDemo.mode != nil } ?? own
    }
}
