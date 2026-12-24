import SwiftUI
import YoinShared

/*
 * Album links on the album page (owner 51, 2026-11-29: "首先是智能提醒，然后是手动绑定"; Android PR #389,
 * ui/detail/AlbumLink.kt): the scrapbook's dashed hint ([AlbumLinkHintCard]), the quiet line on a linked page
 * ([AlbumLinkedLine]), the ▾ menu's 链接到… / 取消链接 ([AlbumLinkMenuItems]) and the picker they open
 * ([AlbumLinkPickerSheet], presented from the root by [View.albumLinkHost]). The rules are :shared's
 * (`YoinAlbumLinks`), the pairs AlbumLinkStore's, the records AlbumLinkRecords.swift's.
 */

/// The album page's link actions and the picker's state, one per app (the ▾ menu lives in the shell's bar, the page
/// in the column: both reach the same picker).
@MainActor
@Observable
final class AlbumLinkCenter {
    static let shared = AlbumLinkCenter()

    /// The album the 链接到… picker is open for.
    struct PickerTarget: Identifiable {
        var album: Album
        var id: String { "\(album.id.provider):\(album.id.rawId)" }
    }

    var picker: PickerTarget?

    // MARK: Actions

    /// ▾ 链接到…: the picker (its list is read fresh each time).
    func openPicker(_ album: Album) {
        guard album.id.provider != "mock" else { return }
        picker = PickerTarget(album: album)
    }

    /// Link [album] to [otherId] (a picker row, or the hint's 链接起来).
    func link(_ album: Album, to otherId: String) {
        guard AlbumLinkStore.shared.link(provider: album.id.provider, albumId: album.id.rawId, other: otherId) else { return }
        PlaylistActions.shared.show(String(localized: "Linked. Both versions show your records."))
    }

    /// ▾ 取消链接: this album leaves its group (the other copies keep their own records, as always).
    func unlink(_ album: Album) {
        guard AlbumLinkStore.shared.unlink(provider: album.id.provider, albumId: album.id.rawId) else { return }
        PlaylistActions.shared.show(String(localized: "Unlinked"))
    }

    /// The hint's 不是同一张: never suggested again for this pair.
    func dismissHint(_ album: Album, otherId: String) {
        AlbumLinkStore.shared.dismiss(provider: album.id.provider, albumId: album.id.rawId, other: otherId)
    }

    // MARK: Candidates

    /// The account in use's albums in [provider] with any record (Android `AlbumLinkStore.options`): named from plays,
    /// album notes, lookups or the kept page; dated from the kept page in memory or on disk. Never the network.
    func options(provider: String, model: AppModel) async -> [AlbumLinkOption] {
        let store = model.store
        guard store.isReal, store.provider == provider else { return [] }
        let account = model.profiles.active.flatMap(MemoryLedgerSource.account(of:))
        let lookup = MemoryLedgerSource.lookup(history: HistoryStore.shared, active: account, details: store.albumDetails)
        let known = LedgerTrackResolver.shared.known
        let ratings = LocalRatings.shared
        let rated = ratings.ratings.keys.compactMap { key -> String? in
            guard let p = LocalRatings.parts(of: key), p.provider == provider, ratings.rating(key: key) != nil else { return nil }
            return p.songId
        }.sorted()
        let inputs = AlbumLinkRules.OptionInputs(
            plays: HistoryStore.shared.plays(scope: store.historyScope, provider: provider),
            albumNotes: AlbumNotesStore.shared.notes(provider: provider),
            albumRecords: AlbumMemoryStore.shared.albums.values.filter { $0.provider == provider }
                .sorted { $0.albumId < $1.albumId },
            songNotes: NotesStore.shared.notes.filter { $0.provider == provider },
            ratedSongs: rated,
            song: { id in
                guard let account else { return nil }
                if let s = lookup.song(account, id), s.albumId != nil { return s }
                let t = known[LedgerTrackResolver.Wanted.key(account, id)]
                return t.map { ($0.albumId, $0.title) }
            },
            named: { id in account.flatMap { lookup.album($0, id) } })
        // Which albums the list needs pages of (the rules ask in their own order), then those pages from disk.
        var wanted: [String] = []
        _ = AlbumLinkRules.options(provider: provider, inputs: inputs, detail: { wanted.append($0); return nil },
                                   palette: { _, _ in nil })
        var kept: [String: Album] = [:]
        for id in wanted {
            if let a = await store.storedAlbum(id) { kept[id] = a }
        }
        return AlbumLinkRules.options(provider: provider, inputs: inputs, detail: { kept[$0] },
                                      palette: { store.palette(albumId: $0, coverKey: $1) })
    }

    /// The copies linked to [album], each with its tracks (its kept page, loaded if needed) and the track map.
    func linkedCopies(of album: Album, model: AppModel) async -> [AlbumLinkedCopy] {
        let provider = album.id.provider
        let ids = AlbumLinkStore.shared.linkedTo(provider: provider, albumId: album.id.rawId)
        guard !ids.isEmpty, model.store.isReal, model.store.provider == provider else { return [] }
        var out: [AlbumLinkedCopy] = []
        for id in ids {
            if model.store.album(id)?.tracks.isEmpty ?? true { await model.store.loadAlbum(id) }
            let other = model.store.album(id)
            let tracks = other?.tracks ?? []
            out.append(AlbumLinkedCopy(provider: provider, albumId: id, name: other?.title ?? "",
                                       artist: other?.artist ?? "", tracks: tracks,
                                       trackMap: AlbumLinkRules.trackMap(current: album.tracks, other: tracks)))
        }
        return out
    }
}

// MARK: ▾ menu rows

/// ▾ 链接到… always (on a real album of the account in use), 取消链接 while the album is linked (Android DetailMenu,
/// before Open in). Visible rows, not a hidden gesture: no Tip.
struct AlbumLinkMenuItems: View {
    var album: Album
    @Environment(AppModel.self) private var model

    var body: some View {
        if album.id.provider != "mock", model.store.isReal, album.id.provider == model.store.provider {
            Button("Link to…") { AlbumLinkCenter.shared.openPicker(model.resolved(album)) }
            if AlbumLinkStore.shared.isLinked(provider: album.id.provider, albumId: album.id.rawId) {
                Button("Unlink") { AlbumLinkCenter.shared.unlink(album) }
            }
        }
    }
}

// MARK: The hint

/// The hint (Android ScrapLinkHint): a dashed outline in the shape of the "write a note" sticky (the page's
/// placeholder language), the link glyph, "You have 3 notes and a rating on another version", the other copy's
/// name · artist · year, and 不是同一张 / 链接起来 (the listener's own colour: the review's paper). The host folds it
/// away first and sends the answer once it has gone.
struct AlbumLinkHintCard: View {
    var hint: AlbumLinkHint
    var scheme: CoverScheme
    var onLink: () -> Void
    var onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 10) {
                YoinIcon("link", size: 18)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .padding(.top, 2)
                VStack(alignment: .leading, spacing: 2) {
                    Text("You have \(hint.counts.words()) on another version")
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(scheme.onSurface)
                        .fixedSize(horizontal: false, vertical: true)
                    Text(hint.subtitle)
                        .yoinRole(Tokens.type.bodySmall)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .lineLimit(2)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            HStack(spacing: 4) {
                Spacer(minLength: 0)
                Button(action: onDismiss) {
                    Text("Not the same").yoinRole(Tokens.type.labelLarge).lineLimit(1)
                        .foregroundStyle(scheme.onSurface)
                        .padding(.horizontal, 12)
                        .frame(minHeight: 40)
                        .contentShape(.capsule)
                }
                .buttonStyle(PressScale()).pointerHighlight()
                Button(action: onLink) {
                    Text("Link them").yoinRole(Tokens.type.labelLarge).lineLimit(1)
                        .foregroundStyle(AlbumScrapbookView.paperInk(scheme).text)
                        .padding(.horizontal, 16)
                        .frame(minHeight: 40)
                        .background(AlbumScrapbookView.paperInk(scheme).paper, in: .capsule)
                        .contentShape(.capsule)
                }
                .buttonStyle(PressScale()).pointerHighlight()
            }
        }
        .padding(.leading, 18).padding(.trailing, 12).padding(.top, 16).padding(.bottom, 8)
        .frame(maxWidth: 420, alignment: .leading)
        .overlay { StickyOutline().stroke(scheme.outline, style: StrokeStyle(lineWidth: 1.5, dash: [5, 5])) }
        .contentShape(StickyOutline())
        .accessibilityElement(children: .contain)
    }
}

/// A linked page's quiet line under the opening (Android ScrapLinkedLine): the link glyph and the other copies'
/// names, so a score or a note written there doesn't read as lost or doubled. A tap opens that copy's scrapbook; with
/// several copies linked it asks which first (a menu of their names). A chevron at its end says it goes somewhere.
struct AlbumLinkedLine: View {
    /// The linked copies with a name (Android drops the nameless ones).
    var copies: [AlbumLinkedCopy]
    var scheme: CoverScheme
    var open: (AlbumLinkedCopy) -> Void = { AlbumLinkedLine.openScrapbook($0) }

    @State private var tick = 0

    var body: some View {
        Group {
            if copies.count == 1, let only = copies.first {
                Button {
                    tick += 1
                    open(only)
                } label: { line }
            } else if copies.count > 1 {
                Menu {
                    ForEach(copies, id: \.albumId) { copy in
                        Button(copy.name) {
                            tick += 1
                            open(copy)
                        }
                    }
                } label: { line }
            }
        }
        .buttonStyle(.plain)
        .pointerHighlight()
        .sensoryFeedback(.selection, trigger: tick)
        .frame(maxWidth: 420, alignment: .leading)
    }

    private var line: some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            YoinIcon("link", size: 14)
                .foregroundStyle(scheme.onSurfaceVariant)
                .alignmentGuide(.firstTextBaseline) { $0[VerticalAlignment.center] + 4 }
            Text("Also showing your records from another version, \(copies.map(\.name).joined(separator: String(localized: "album-link list separator")))")
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
                .multilineTextAlignment(.leading)
            YoinIcon("chevron_right", size: 14)
                .foregroundStyle(scheme.onSurfaceVariant)
                .alignmentGuide(.firstTextBaseline) { $0[VerticalAlignment.center] + 4 }
                .padding(.leading, -4)
        }
        .padding(.horizontal, 4).padding(.vertical, 6)
        .contentShape(.rect(cornerRadius: 8))
    }

    /// The copy's own scrapbook, as a mention of the album opens it (Android NoteDestination.AlbumScrapbook).
    static func openScrapbook(_ copy: AlbumLinkedCopy) {
        NoteMentions.navigate(.albumScrapbook(provider: copy.provider, id: copy.albumId, title: copy.name,
                                              artist: copy.artist.nonBlank))
    }
}

// MARK: The picker

/// ▾ 链接到… (Android AlbumLinkPickerSheet): the albums the listener left records on, likely matches first, then the
/// rest, with a search field. A pick links this album to it and closes the sheet; dragging down closes it.
struct AlbumLinkPickerSheet: View {
    var album: Album
    /// The tip page's demo phone: these rows instead of the account's, and a pick is told here (nothing linked).
    var demo: AlbumLinkPickerDemo? = nil

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var options: [AlbumLinkOption]?
    @State private var picked = 0

    private var app: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    private var rows: [AlbumLinkRules.PickerRow] {
        if let demo { return demo.rows }
        guard let options else { return [] }
        return AlbumLinkRules.pickerRows(for: album, options: options,
                                         edges: AlbumLinkStore.shared.edges(provider: album.id.provider), query: query)
    }

    var body: some View {
        let current = rows
        let likely = current.filter(\.likely)
        let others = current.filter { !$0.likely }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                Text("Link to another version")
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(app.onSurface)
                    .accessibilityAddTraits(.isHeader)
                    .padding(.horizontal, 24)
                    .padding(.top, 8)
                Text("Pick an album you left records on. Each version shows the other's records; nothing is moved.")
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(app.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 24)
                    .padding(.top, 4)
                    .padding(.bottom, 12)
                searchField
                    .padding(.horizontal, 16)
                if options == nil {
                    ProgressView()
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 32)
                } else if current.isEmpty {
                    Text(query.trimmingCharacters(in: .whitespaces).isEmpty
                         ? String(localized: "No albums with your records yet.") : String(localized: "No matching albums."))
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                        .padding(.horizontal, 24)
                        .padding(.top, 24)
                        .padding(.bottom, 32)
                } else {
                    if !likely.isEmpty {
                        section(String(localized: "Likely the same"))
                        ForEach(likely) { row($0.option) }
                    }
                    if !others.isEmpty {
                        section(String(localized: "Other albums"))
                        ForEach(others) { row($0.option) }
                    }
                }
            }
            .padding(.top, 20)
            .animation(Yoin.spatial, value: options == nil)
        }
        .contentMargins(.bottom, 16, for: .scrollContent)
        .scrollDismissesKeyboard(.interactively)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationContentInteraction(.scrolls)
        .sensoryFeedback(.selection, trigger: picked)
        .task {
            if let demo {
                options = demo.rows.map(\.option)
                return
            }
            #if DEBUG
            if let demo = AlbumLinkDemo.pickerQuery { query = demo }
            #endif
            options = await AlbumLinkCenter.shared.options(provider: album.id.provider, model: model)
        }
    }

    private var searchField: some View {
        HStack(spacing: 12) {
            YoinIcon("search", size: 20)
                .foregroundStyle(app.onSurfaceVariant)
            TextField(String(localized: "Search albums or artists"), text: $query)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(app.onSurface)
            ClearSearchButton(text: $query, color: app.onSurfaceVariant)
        }
        .padding(.leading, 16)
        .padding(.trailing, query.isEmpty ? 16 : 8)
        .frame(height: 48)
        .background(app.surfaceContainerHighest, in: .capsule)
    }

    private func section(_ label: String) -> some View {
        Text(label)
            .yoinRole(Tokens.type.labelLarge)
            .foregroundStyle(app.primary)
            .accessibilityAddTraits(.isHeader)
            .padding(.horizontal, 24)
            .padding(.top, 16)
            .padding(.bottom, 4)
    }

    private func row(_ option: AlbumLinkOption) -> some View {
        Button {
            picked += 1
            if let demo { return demo.onPick(option) }
            dismiss()
            AlbumLinkCenter.shared.link(album, to: option.id)
        } label: {
            HStack(spacing: 14) {
                Group {
                    if let palette = option.palette {
                        CoverArt(palette: palette, cornerRadius: 0)
                    } else {
                        YoinIcon("album", size: 24)
                            .foregroundStyle(app.onSurfaceVariant)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .background(app.surfaceVariant)
                    }
                }
                .frame(width: 48, height: 48)
                .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
                VStack(alignment: .leading, spacing: 0) {
                    Text(option.name).lineLimit(1)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(app.onSurface)
                    let meta = [option.artist.nonBlank, option.year.map(String.init)].compactMap { $0 }.joined(separator: " · ")
                    if !meta.isEmpty {
                        Text(meta).lineLimit(1)
                            .yoinRole(Tokens.type.bodySmall)
                            .foregroundStyle(app.onSurfaceVariant)
                    }
                    Text(option.counts.words(list: true)).lineLimit(1)
                        .yoinRole(Tokens.type.bodySmall)
                        .foregroundStyle(app.primary)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 8)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .pointerHighlight()
        .transition(.opacity)
        .demoTarget("linkRow.\(option.id)")
    }
}

/// What the tip page's demo phone hands the picker: its made-up rows (likely ones first) and where a pick goes.
struct AlbumLinkPickerDemo {
    var rows: [AlbumLinkRules.PickerRow]
    var onPick: (AlbumLinkOption) -> Void
}

// MARK: Root host

extension View {
    /// Where ▾ 链接到…'s picker is presented from (RootView, beside the playlist sheets).
    func albumLinkHost() -> some View { modifier(AlbumLinkHost()) }
}

private struct AlbumLinkHost: ViewModifier {
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        @Bindable var center = AlbumLinkCenter.shared
        content
            .sheet(item: $center.picker) { target in
                AlbumLinkPickerSheet(album: target.album).environment(model).reportsSheetRise().ySolidSheet()
            }
    }
}

#if DEBUG
/// Screenshot hooks: `-albumLinkPicker YES` opens the picker over the album page, `-albumLinkQuery <text>` types
/// into its search field, `-albumLinkWith <album id>` links the page's album to that one, `-albumLinkedDemo <n>`
/// shows a mock album as linked to the next n mock albums (the scrapbook's "Also showing" line).
enum AlbumLinkDemo {
    static var opensPicker: Bool { UserDefaults.standard.bool(forKey: "albumLinkPicker") }
    static var pickerQuery: String? { UserDefaults.standard.string(forKey: "albumLinkQuery") }
    static var linkWith: String? { UserDefaults.standard.string(forKey: "albumLinkWith") }

    static func mockLinked(_ album: Album) -> [AlbumLinkedCopy]? {
        let n = UserDefaults.standard.integer(forKey: "albumLinkedDemo")
        guard n > 0, album.id.provider == "mock" else { return nil }
        let others = MockLibrary.allAlbums.filter { $0.id != album.id }.prefix(n)
        return others.map {
            AlbumLinkedCopy(provider: "mock", albumId: $0.id.rawId, name: $0.title, artist: $0.artist, tracks: [],
                            trackMap: [:])
        }
    }
}
#endif
