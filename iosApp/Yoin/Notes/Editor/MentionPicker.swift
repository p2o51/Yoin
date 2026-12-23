import SwiftUI
import YoinShared

/*
 * The @ picker (YOI-94, owner: "why not just reuse the Library search?"): typing @ in a note opens Library search
 * as a full-height sheet that picks instead of plays. The same field (SearchFieldPill), the same type chips (All,
 * Songs, Albums, Artists: no Playlists or Memories, which can't be mentioned), the same tiles, rows and grids; a
 * pick puts the mention in place of the `@` and its words. Above the chips, one chip per account on this device:
 * another account's library is searched where it is, without switching the app to it, and what is picked from it
 * names that account (the mention's `acc`). Before anything is typed it offers what MentionCandidates did: the
 * playing song, its album and artist, and recent plays.
 */
struct MentionPickerSheet: View {
    var model: NoteEditorModel
    var scheme: CoverScheme

    /// The chips: Library search's, less what a note can't mention.
    static let filters: [SearchView.Filter] = [.all, .songs, .albums, .artists]

    private enum Phase { case loading, loaded, failed }

    @State private var query = ""
    @State private var filter: SearchView.Filter = .all
    @State private var accounts: [MentionPickerAccount] = []
    @State private var account: MentionPickerAccount?
    /// Before anything is typed: the account's playing song and recent plays.
    @State private var recent = SearchResultSet()
    /// The search's rows, and the account and words they answer.
    @State private var results = SearchResultSet()
    @State private var resultsAccount = ""
    @State private var resultsQuery = ""
    @State private var phase = Phase.loaded
    @State private var started = false
    /// The results column's width (inside the 16 margins).
    @State private var width: CGFloat = 370
    /// No ledger here: the All page lays out the service's rows alone.
    @State private var memories = SearchMemories()
    @State private var gate = AccountSwitchGate()
    @FocusState private var focused: Bool
    @Environment(\.horizontalSizeClass) private var hSize
    @Environment(\.verticalSizeClass) private var vSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var trimmed: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var searchKey: String { "\(account?.id ?? "")|\(trimmed)" }
    /// The rows are [account]'s, for the words typed now or the ones before: those stay until the new ones come.
    private var hasRows: Bool { resultsAccount == (account?.id ?? "") && !resultsQuery.isEmpty }

    var body: some View {
        VStack(spacing: 0) {
            header
            ScrollView {
                content
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 32)
            }
            .offeredWidth {
                let next = max(0, $0 - 32)
                if abs(next - width) > 0.5 { width = next }
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background(scheme.surfaceContainerHigh.ignoresSafeArea())
        .onAppear(perform: start)
        .onDisappear { model.source.close() }
        // Library search's pause (300 ms) before the service is asked; another account asks again.
        .task(id: searchKey) { await load() }
    }

    // MARK: Header

    private var header: some View {
        VStack(alignment: .leading, spacing: Tokens.search.FILTER_ROW_PADDING_V.cg) {
            HStack(spacing: 8) {
                SearchFieldPill(placeholder: placeholder, text: $query, focus: $focused, scheme: scheme,
                                searching: !trimmed.isEmpty && phase == .loading)
                Button { model.dismissPicker() } label: {
                    YoinIcon("close", size: 20)
                        .foregroundStyle(Yoin.ink)
                        .frame(width: 48, height: 48)
                        .contentShape(.circle)
                }
                .buttonStyle(.plain).pointerHighlight()
                .labSearchGlass(scheme: scheme, in: .circle)
                .accessibilityLabel("Close search")
            }
            .padding(.horizontal, 16)
            if accounts.count > 1 {
                MentionAccountRow(accounts: accounts, selected: account?.id, scheme: scheme) { picked in
                    guard picked.id != account?.id else { return }
                    withAnimation(Yoin.spatial) { account = picked }
                }
            }
            SegmentChipRow(groups: [Self.filters], selected: [filter], label: \.title,
                           onTap: { f in withAnimation(Yoin.spatial) { filter = f } },
                           scheme: scheme, style: .current, overContent: false)
                .padding(.vertical, -4)
        }
        .padding(.top, 20)
        .padding(.bottom, Tokens.search.FILTER_ROW_PADDING_V.cg)
    }

    /// Library search's words for what it searches: the library, or the service's whole catalogue.
    private var placeholder: String {
        switch account?.service {
        case .appleMusic: String(localized: "Search \("Apple Music")")
        case .spotify: String(localized: "Search \(String(localized: "Spotify"))")
        default: String(localized: "Search library")
        }
    }

    // MARK: Content

    @ViewBuilder
    private var content: some View {
        if trimmed.isEmpty {
            switch filter {
            case .albums: albumGrid(recent.albums, source: .recent)
            case .artists: artistGrid(recent.artists, source: .current)
            default: songList(recent.tracks, source: .recent)
            }
        } else if phase == .failed {
            RetryRow(scheme: scheme, message: failure, doodle: true) { Task { await load(now: true) } }
                .transition(.opacity.animation(Yoin.effects))
        } else if !hasRows || (shownEmpty && (phase == .loading || resultsQuery != trimmed)) {
            RowSkeleton(scheme: scheme, rows: 5)
                .transition(.opacity.animation(Yoin.effects))
        } else if shownEmpty {
            EmptyStateLine(text: String(localized: "No results found"), doodle: .noResults, scheme: scheme)
                .frame(maxWidth: .infinity, minHeight: 280)
                .allowsHitTesting(false)
        } else {
            switch filter {
            case .songs: songList(results.tracks, source: .search)
            case .albums: albumGrid(results.albums, source: .search)
            case .artists: artistGrid(results.artists, source: .search)
            default: allResults
            }
        }
    }

    /// Why there are no rows, by the service's name.
    private var failure: String {
        guard let name = account?.service.name else { return String(localized: "Couldn't reach the server") }
        return String(localized: "Couldn't search \(name)")
    }

    private var shownEmpty: Bool {
        switch filter {
        case .songs: results.tracks.isEmpty
        case .albums: results.albums.isEmpty
        case .artists: results.artists.isEmpty
        default: results.isEmpty
        }
    }

    /// The All page (Library search's SearchAllTiles): the best match, then each kind as Home's tiles. A tile
    /// picks; Show all opens its kind's chip.
    private var allResults: some View {
        let columns = SearchMemories.columns(width: width + 32, regularWidth: hSize == .regular,
                                             compactHeight: vSize == .compact)
        let r = results
        let page = memories.page(r.names, query: resultsQuery, columns: columns)
        let key = account?.key
        let actions = SearchTileActions(
            onSong: { i in if r.tracks.indices.contains(i) { pick(.song(r.tracks[i].0, r.tracks[i].1, account: key)) } },
            onNote: { _, _, _ in },
            onAlbum: { i, _ in if r.albums.indices.contains(i) { pick(.album(r.albums[i], account: key)) } },
            onLedgerAlbum: { _, _ in },
            onArtist: { i in if r.artists.indices.contains(i) { pick(.artist(r.artists[i], account: key)) } },
            onPlaylist: { _ in },
            onShowAll: { section in withAnimation(Yoin.spatial) { filter = SearchView.Filter(section) } },
            picks: true)
        return SearchAllTiles(page: page, query: resultsQuery, results: r, memories: memories,
                              width: width, columns: columns, scheme: scheme, actions: actions, gate: gate)
            .animation(rowsMotion, value: page.rowKeys)
    }

    /// Library search's song list (LibrarySongRow); a row picks its song.
    private func songList(_ tracks: [(Album, Track)], source: YoinMentionSource) -> some View {
        let key = account?.key
        let playing = AppModel.shared.playback.track.id
        let keys = searchRowKeys(tracks.map(\.1.id))
        return VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(zip(tracks.indices, keys)), id: \.1) { i, _ in
                let item = tracks[i]
                Button {
                    pick(.song(item.0, item.1, account: key, source: i == 0 && item.1.id == playing ? .current : source))
                } label: {
                    LibrarySongRow(album: item.0, track: item.1, current: account?.inUse != false && item.1.id == playing,
                                   scheme: scheme, horizontalPadding: 0)
                        .contentShape(.rect)
                }
                .buttonStyle(.plain).pointerHighlight()
            }
        }
        .animation(rowsMotion, value: keys)
    }

    /// How rows go to their places when the next answer lands (Library search's).
    private var rowsMotion: Animation { reduceMotion ? Yoin.effects : Yoin.spatial }

    private var gridColumns: Int {
        LibraryGrid.columns(width: width + 32, regularWidth: hSize == .regular, compactHeight: vSize == .compact)
    }

    private var cell: CGFloat { LibraryGrid.cell(width: width + 32, columns: gridColumns) }

    /// Library search's Albums grid; a cell picks its album.
    private func albumGrid(_ albums: [Album], source: YoinMentionSource) -> some View {
        let key = account?.key
        return LazyVGrid(columns: Array(repeating: GridItem(.fixed(cell), spacing: Tokens.library.GRID_GUTTER_H.cg,
                                                            alignment: .top), count: gridColumns),
                         alignment: .leading, spacing: Tokens.library.GRID_GUTTER_V.cg) {
            ForEach(albums, id: \.id) { a in
                Button { pick(.album(a, account: key, source: source)) } label: {
                    SearchAlbumCellFace(album: a, subtitle: a.artist, cell: cell, scheme: scheme)
                }
                .buttonStyle(PressScale())
            }
        }
        .animation(rowsMotion, value: albums.map(\.id))
    }

    /// Library search's Artists grid; a cell picks its artist.
    private func artistGrid(_ artists: [SearchView.ArtistHit], source: YoinMentionSource) -> some View {
        let key = account?.key
        return LazyVGrid(columns: Array(repeating: GridItem(.fixed(cell), spacing: Tokens.library.GRID_GUTTER_H.cg,
                                                            alignment: .top), count: gridColumns),
                         alignment: .leading, spacing: Tokens.library.GRID_GUTTER_V.cg) {
            ForEach(artists) { a in
                Button { pick(.artist(a, account: key, source: source)) } label: {
                    SearchArtistCellFace(name: a.name, palette: a.palette, seed: a.seed,
                                         subtitle: SearchView.albumCount(a.albumCount), cell: cell, scheme: scheme)
                }
                .buttonStyle(PressScale())
            }
        }
        .animation(rowsMotion, value: artists.map(\.id))
    }

    // MARK: Actions

    private func start() {
        guard !started else { return }
        started = true
        accounts = model.source.accounts()
        account = accounts.first
        query = model.pickerQuery
        recent = model.source.recent(account)
        Task {
            // After the sheet has come up: the keyboard follows the field.
            try? await Task.sleep(for: .milliseconds(120))
            focused = true
        }
    }

    private func pick(_ row: MentionRow) {
        focused = false
        model.pick(row)
    }

    /// Asks [account] for the words on screen (after Library search's pause, unless [now]).
    private func load(now: Bool = false) async {
        let key = searchKey
        let q = trimmed
        if q.isEmpty {
            recent = model.source.recent(account)
            results = SearchResultSet()
            resultsQuery = ""
            phase = .loaded
            return
        }
        phase = .loading
        if !now {
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
        }
        do {
            let found = try await model.source.search(q, in: account)
            guard !Task.isCancelled, key == searchKey else { return }
            results = found
            resultsAccount = account?.id ?? ""
            resultsQuery = q
            phase = .loaded
        } catch {
            guard !Task.isCancelled, key == searchKey else { return }
            results = SearchResultSet()
            resultsQuery = ""
            phase = .failed
        }
    }
}

/// One chip per account on this device (its avatar mark and name), the one in use first: the account the picker
/// searches. On secondaryContainer when chosen, as Library's chips are.
private struct MentionAccountRow: View {
    var accounts: [MentionPickerAccount]
    var selected: String?
    var scheme: CoverScheme
    var onSelect: (MentionPickerAccount) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Tokens.library.CHIP_GAP.cg) {
                ForEach(accounts) { a in
                    let on = a.id == selected
                    Button { onSelect(a) } label: {
                        HStack(spacing: 8) {
                            AccountMark(service: a.service, shape: a.shape, size: 22)
                            Text(a.name)
                                .yoinRole(Tokens.type.labelLarge)
                                .lineLimit(1)
                        }
                        .foregroundStyle(on ? scheme.onSecondaryContainer : scheme.onSurfaceVariant)
                        .padding(.leading, 8)
                        .padding(.trailing, 14)
                        .frame(height: 36)
                        .background(on ? scheme.secondaryContainer : scheme.surfaceContainerHighest,
                                    in: .capsule)
                        .contentShape(.capsule)
                    }
                    .buttonStyle(PressScale())
                    .pointerHighlight()
                    .accessibilityLabel(Text(verbatim: "\(a.name), \(a.service.name)"))
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 2)
        }
        .scrollBounceBehavior(.basedOnSize)
        .animation(Yoin.spatial, value: selected)
    }
}
