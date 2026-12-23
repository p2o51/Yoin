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

/// A kept playlist's songs page (Android InboxPlaylistScreen / InboxPlaylistViewModel, YOI-63), as a sheet: its name
/// and source, one chip per account, the match's progress or "Found 62/64", Play all and Save playlist, the songs
/// found (a tap plays the playlist from that song) and those not found (Replace by a search in that account, or
/// Remove). Past the first 300 songs, "Match remaining N songs".
struct InboxPlaylistPage: View {
    var entryId: String

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var selected: String?
    @State private var reading = false
    @State private var replacing: Replace?

    struct Replace: Identifiable, Hashable {
        var position: Int
        var title: String
        var artist: String
        var profileId: String
        var provider: String
        var id: Int { position }
    }

    private var store: InboxStore { .shared }
    private var matcher: InboxPlaylistMatcher { .shared }

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    /// The page's rows for one account (Android InboxPlaylistViewModel's uiState).
    struct Rows: Equatable {
        struct Found: Hashable, Identifiable {
            var position: Int
            var title: String
            var artist: String
            var durationSec: Int?
            var picked: Bool
            var id: Int { position }
        }
        struct Missing: Hashable, Identifiable {
            var position: Int
            var title: String
            var artist: String
            var id: Int { position }
        }
        var found: [Found] = []
        var missing: [Missing] = []

        init(_ playlist: InboxPlaylist, _ match: InboxPlaylistMatch?) {
            let byPosition = match?.byPosition ?? [:]
            for (i, song) in playlist.tracks.enumerated() {
                guard let m = byPosition[i], !m.isRemoved else { continue }
                if m.isPlayable {
                    found.append(Found(position: i, title: m.title.flatMap { $0.isEmpty ? nil : $0 } ?? song.title,
                                       artist: m.artist.flatMap { $0.isEmpty ? nil : $0 } ?? song.artist,
                                       durationSec: m.durationSec ?? song.durationSec, picked: m.status == .picked))
                } else if m.isUnmatched {
                    missing.append(Missing(position: i, title: song.title, artist: song.artist))
                }
            }
        }
    }

    var body: some View {
        let accounts = InboxCoordinator.shared.accounts()
        let account = accounts.first { $0.id == selected } ?? accounts.first
        ZStack {
            if let entry = store.entry(entryId), let playlist = store.playlist(entryId) {
                ScrollView {
                    content(entry, playlist, accounts: accounts, account: account)
                        .padding(.horizontal, 16)
                        .padding(.bottom, 32)
                }
            } else if reading {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                Text(InboxPlaylistCopy.unreadable)
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 32)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .safeAreaBar(edge: .top) {
            HStack {
                Button { dismiss() } label: {
                    YoinIcon("back", size: 22)
                        .foregroundStyle(scheme.onSurface)
                        .frame(width: 40, height: 40)
                        .contentShape(.circle)
                }
                .buttonStyle(.plain).pointerHighlight()
                .yGlassEffect(.regular.interactive(), in: .circle)
                .frame(width: 48, height: 48)
                .accessibilityLabel(InboxCopy.fullBack)
                Spacer()
            }
            .padding(.leading, 8)
            .padding(.vertical, 4)
            .topEdgeBlur(scheme.surface)
        }
        .background(scheme.surface.ignoresSafeArea())
        // The shell's toast sits under this sheet: the page has its own.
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
            InboxPlaylistReplaceSheet(request: replace, scheme: scheme) { hit in
                store.setPlaylistTrack(entryId, profileId: replace.profileId, provider: replace.provider,
                                       position: replace.position, InboxPlaylistTrackMatch(
                                           position: replace.position, status: .picked, trackId: hit.track.id,
                                           title: hit.track.title, artist: hit.track.artist, album: hit.track.album,
                                           albumId: hit.albumId,
                                           durationSec: hit.track.durationSec.map { Int($0.int32Value) }))
                replacing = nil
            }
        }
    }

    @ViewBuilder
    private func content(_ entry: InboxEntry, _ playlist: InboxPlaylist, accounts: [InboxAccount],
                         account: InboxAccount?) -> some View {
        let match = account.flatMap { store.playlistMatch(entryId, profileId: $0.id) }
        let rows = Rows(playlist, match)
        let active = matcher.active.flatMap { $0.entryId == entryId && $0.profileId == account?.id ? $0 : nil }
        let checked = active?.done ?? match?.checkedCount ?? 0
        let remaining = max(0, playlist.tracks.count - checked)
        VStack(alignment: .leading, spacing: 0) {
            Text(entry.title)
                .yoinRole(Tokens.type.headlineSmall)
                .foregroundStyle(scheme.onSurface)
                .padding(.top, 8)
            let meta = [playlist.linkService?.displayName, playlist.owner].compactMap { $0 }.filter { !$0.isEmpty }
            if !meta.isEmpty {
                Text(meta.joined(separator: " · "))
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .padding(.top, 4)
            }
            // The share's own songs first (Inbox phase 2): they play from the share as they are.
            if let original = store.original(entryId) {
                InboxPlaylistOriginalGroup(original: InboxOriginalUI(original), tracks: playlist.tracks, scheme: scheme) { index in
                    Task { await InboxPlayback.shared.playOriginal(entryId, startIndex: index) }
                }
                .padding(.top, 16)
                .padding(.bottom, 4)
            }
            if accounts.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(accounts) { a in chip(a, on: a.id == account?.id) }
                    }
                }
                .padding(.top, 14)
            }
            Group {
                if let active {
                    Text(InboxPlaylistCopy.matchingCount(active.done, active.total))
                        .yoinRole(Tokens.type.labelLarge)
                        .monospacedDigit()
                        .foregroundStyle(scheme.primary)
                    ProgressView(value: Double(active.done), total: Double(max(1, active.total)))
                        .tint(scheme.primary)
                        .padding(.top, 8)
                } else if rows.found.count + rows.missing.count + remaining > 0 {
                    Text(InboxPlaylistCopy.foundCount(rows.found.count, rows.found.count + rows.missing.count + remaining))
                        .yoinRole(Tokens.type.labelLarge)
                        .monospacedDigit()
                        .foregroundStyle(scheme.onSurfaceVariant)
                }
            }
            .padding(.top, 14)
            HStack(spacing: 10) {
                pill(InboxPlaylistCopy.playAll, icon: "play_filled", filled: true, enabled: !rows.found.isEmpty) {
                    guard let account else { return }
                    Task { await InboxPlaylistActions.play(entryId, profileId: account.id, model: model) }
                }
                pill(InboxPlaylistCopy.save, icon: "library_add", filled: false,
                     enabled: !rows.found.isEmpty && !matcher.saving.contains(InboxSearchKey(entryId: entryId,
                                                                                             profileId: account?.id ?? ""))) {
                    guard let account else { return }
                    matcher.savePlaylist(entryId, profileId: account.id)
                }
            }
            .padding(.top, 12)
            if active == nil, remaining > 0, let account {
                pill(InboxPlaylistCopy.continueMatch(remaining), icon: nil, filled: false, enabled: true) {
                    matcher.continueMatching(entryId, profileId: account.id)
                }
                .padding(.top, 10)
            }
            if !rows.found.isEmpty {
                section(InboxPlaylistCopy.matchedSection(rows.found.count))
                VStack(spacing: 0) {
                    ForEach(Array(rows.found.enumerated()), id: \.element.id) { i, row in
                        foundRow(i + 1, row) {
                            guard let account else { return }
                            Task {
                                await InboxPlaylistActions.play(entryId, profileId: account.id, startPosition: row.position,
                                                                model: model)
                            }
                        }
                    }
                }
                .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 16, style: .continuous))
            }
            if !rows.missing.isEmpty {
                section(InboxPlaylistCopy.unmatchedSection(rows.missing.count))
                VStack(spacing: 0) {
                    ForEach(rows.missing) { row in
                        missingRow(row, account: account)
                    }
                }
                .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 16, style: .continuous))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .animation(Yoin.effects, value: rows)
    }

    private func chip(_ a: InboxAccount, on: Bool) -> some View {
        Button { withAnimation(Yoin.effects) { selected = a.id } } label: {
            HStack(spacing: 6) {
                YoinIcon(InboxCovers.glyph(a.provider), size: 16)
                Text(a.name).yoinRole(Tokens.type.labelLarge).lineLimit(1)
            }
            .foregroundStyle(on ? scheme.onSecondaryContainer : scheme.onSurfaceVariant)
            .padding(.horizontal, 14)
            .frame(height: 36)
            .background(on ? scheme.secondaryContainer : Color.clear, in: .capsule)
            .overlay { if !on { Capsule().strokeBorder(scheme.outlineVariant, lineWidth: 1) } }
        }
        .buttonStyle(PressScale())
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private func pill(_ title: String, icon: String?, filled: Bool, enabled: Bool,
                      action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let icon { YoinIcon(icon, size: 18) }
                Text(title).yoinRole(Tokens.type.labelLarge).lineLimit(1)
            }
            .foregroundStyle(filled ? scheme.onPrimary : scheme.onSecondaryContainer)
            .padding(.horizontal, 18)
            .frame(height: 40)
            .background(filled ? scheme.primary : scheme.secondaryContainer, in: .capsule)
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.38)
    }

    private func section(_ title: String) -> some View {
        Text(title)
            .yoinRole(Tokens.type.labelLarge)
            .foregroundStyle(scheme.onSurfaceVariant)
            .padding(.leading, 4)
            .padding(.top, 22)
            .padding(.bottom, 8)
    }

    private func foundRow(_ index: Int, _ row: Rows.Found, play: @escaping () -> Void) -> some View {
        Button(action: play) {
            HStack(spacing: 0) {
                Text("\(index)")
                    .yoinRole(Tokens.type.labelMedium)
                    .monospacedDigit()
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(width: 28, alignment: .leading)
                VStack(alignment: .leading, spacing: 2) {
                    Text(row.title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(scheme.onSurface).lineLimit(1)
                    let sub = [row.artist, row.picked ? InboxPlaylistCopy.pickedTag : ""].filter { !$0.isEmpty }
                    if !sub.isEmpty {
                        Text(sub.joined(separator: " · "))
                            .yoinRole(Tokens.type.bodySmall)
                            .foregroundStyle(scheme.onSurfaceVariant)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let sec = row.durationSec, sec > 0 {
                    Text(formatTime(sec))
                        .yoinRole(Tokens.type.labelSmall)
                        .monospacedDigit()
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .padding(.leading, 8)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }

    private func missingRow(_ row: Rows.Missing, account: InboxAccount?) -> some View {
        HStack(spacing: 4) {
            VStack(alignment: .leading, spacing: 2) {
                Text(row.title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
                if !row.artist.isEmpty {
                    Text(row.artist).yoinRole(Tokens.type.bodySmall)
                        .foregroundStyle(scheme.onSurfaceVariant.opacity(0.72)).lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let account {
                Button {
                    replacing = Replace(position: row.position, title: row.title, artist: row.artist,
                                        profileId: account.id, provider: account.provider)
                } label: {
                    HStack(spacing: 4) {
                        YoinIcon("search", size: 16)
                        Text(InboxPlaylistCopy.replace).yoinRole(Tokens.type.labelMedium)
                    }
                    .foregroundStyle(scheme.primary)
                    .padding(.horizontal, 10)
                    .frame(height: 40)
                    .contentShape(.capsule)
                }
                .buttonStyle(PressScale())
                Button {
                    store.setPlaylistTrack(entryId, profileId: account.id, provider: account.provider,
                                           position: row.position, nil)
                } label: {
                    YoinIcon("delete", size: 18).foregroundStyle(scheme.onSurfaceVariant).frame(width: 40, height: 40)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(InboxPlaylistCopy.remove)
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, 8)
        .padding(.vertical, 8)
    }
}

/// Replace a song not found (Android InboxPlaylistReplaceSheet): the account's search, the song's title and artist
/// to start with; a pick stands in for it there ("Replaced").
struct InboxPlaylistReplaceSheet: View {
    var request: InboxPlaylistPage.Replace
    var scheme: CoverScheme
    var onPick: (CatalogTrack) -> Void

    @State private var query = ""
    @State var search = InboxReplaceSearch()
    @FocusState private var focused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(InboxPlaylistCopy.searchTitle)
                .yoinRole(Tokens.type.titleLarge)
                .foregroundStyle(scheme.onSurface)
                .padding(.horizontal, 24)
                .padding(.top, 24)
                .padding(.bottom, 12)
            HStack(spacing: 12) {
                YoinIcon("search", size: 20).foregroundStyle(scheme.onSurfaceVariant)
                TextField(InboxPlaylistCopy.searchHint, text: $query)
                    .font(.gsf(16))
                    .foregroundStyle(scheme.onSurface)
                    .focused($focused)
                    .submitLabel(.search)
                    .autocorrectionDisabled()
                ClearSearchButton(text: $query, color: scheme.onSurfaceVariant)
            }
            .padding(.leading, 16)
            .padding(.trailing, 10)
            .frame(height: 52)
            .background(scheme.surfaceContainerHighest, in: .capsule)
            .padding(.horizontal, 16)
            // One place for the rows and what stands in for them: they fade over each other.
            ZStack(alignment: .top) {
                ScrollView {
                    VStack(spacing: 0) {
                        ForEach(search.results, id: \.track.id) { hit in
                            Button { onPick(hit) } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(hit.track.title ?? "").yoinRole(Tokens.type.bodyLarge)
                                        .foregroundStyle(scheme.onSurface).lineLimit(1)
                                    Text([hit.track.artist, hit.track.album].compactMap { $0 }.filter { !$0.isEmpty }
                                        .joined(separator: "   "))
                                        .yoinRole(Tokens.type.bodySmall)
                                        .foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 24)
                                .padding(.vertical, 10)
                                .contentShape(.rect)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.top, 8)
                    .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: search.results.map(\.track.id))
                }
                if search.failed {
                    SearchFailureLine(message: InboxRecognizeCopy.failedNetwork, scheme: scheme) {
                        Task { await search.run(query, now: true, in: request.profileId) }
                    }
                    .padding(.horizontal, 24)
                    .padding(.top, 16)
                    .transition(.opacity)
                } else if search.loading && search.results.isEmpty {
                    ProgressView().frame(maxWidth: .infinity).padding(.top, 32)
                        .transition(.opacity)
                } else if search.foundNothing {
                    Text(InboxPlaylistCopy.searchEmpty)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 32)
                        .transition(.opacity)
                }
            }
            .animation(Yoin.effects, value: search.shows)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .onAppear {
            if query.isEmpty { query = [request.title, request.artist].filter { !$0.isEmpty }.joined(separator: " ") }
        }
        .task(id: query) { await search.run(query, in: request.profileId) }
    }
}

/// The replace sheet's search of one account. The rows stay while the words change; "No matching songs" is said
/// only of the words it has searched, and an account that can't be reached is a failure, not "no songs".
@MainActor
@Observable
final class InboxReplaceSearch {
    typealias Search = @MainActor (_ profileId: String, _ query: String) async throws -> [CatalogTrack]
    /// Android SEARCH_DEBOUNCE_MS: each change waits a beat; the first search runs at once.
    static let pause: Duration = .milliseconds(320)

    private(set) var results: [CatalogTrack] = []
    private(set) var loading = false
    private(set) var failed = false
    /// The words [results] answer (trimmed); empty: none yet.
    private(set) var answered = ""
    @ObservationIgnored private let find: Search
    @ObservationIgnored private let pause: Duration
    @ObservationIgnored private var asked = 0

    init(pause: Duration = InboxReplaceSearch.pause, find: @escaping Search = InboxReplaceSearch.catalog) {
        self.pause = pause
        self.find = find
    }

    /// What the sheet shows under its field.
    enum Shows { case rows, searching, nothing, failure }
    var shows: Shows {
        if failed { return .failure }
        if loading && results.isEmpty { return .searching }
        return foundNothing ? .nothing : .rows
    }

    var foundNothing: Bool { !answered.isEmpty && !loading && !failed && results.isEmpty }

    func run(_ query: String, now: Bool = false, in profileId: String) async {
        asked += 1
        let turn = asked
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        failed = false
        guard !q.isEmpty else {
            results = []
            answered = ""
            loading = false
            return
        }
        // Nothing searched and nothing under way: the words the sheet fills in, which don't wait.
        let first = answered.isEmpty && !loading
        // Searching from the first letter on: a search dropped for the next one never says it is over.
        loading = true
        if !now, !first { try? await Task.sleep(for: pause) }
        guard turn == asked, !Task.isCancelled else { return }
        do {
            let found = try await find(profileId, q)
            guard turn == asked, !Task.isCancelled else { return }
            results = found
        } catch {
            guard turn == asked, !Task.isCancelled else { return }
            results = []
            failed = true
        }
        answered = q
        loading = false
    }

    /// The account's own catalogue, without switching the app to it.
    static func catalog(_ profileId: String, _ query: String) async throws -> [CatalogTrack] {
        guard let catalog = MemoryCatalogs.make(target: profileId, source: nil) else { throw InboxTextReadError() }
        defer { catalog.close() }
        return try await catalog.searchTracksOrThrow(query)
    }
}
