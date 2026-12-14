import SwiftUI
import YoinShared

/*
 * Library on the demo phone, as the redone Library lays it out (Library/LibraryView.swift, Android #436): the
 * header (the search pill and the account), the filter chips with their ✕, then the one collection every view
 * shares: the head row (the order, the grid / list switch), Albums' kind tabs, and the view's cells in a grid of
 * shaped covers or in rows, each cell morphing between the two (LibraryMorphCell). The cells are the collection's
 * own (LibraryCollection.model over the demo shelf), so a chip switch glides the cells two views share and fades
 * the rest, as in the app. Nothing here reads or writes the listener's Library (its view, sorts and layout).
 */

// MARK: - The demo shelf

/// What the demo Library lists, per view (Android rememberDemoCollection / the demo library).
struct DemoLibraryShelf {
    var all: [LibraryItem]
    var playlists: [LibraryItem]
    var artists: [LibraryItem]
    var albums: [LibraryItem]
    /// The chips offered.
    var kinds: [LibraryKind]

    /// Library as the other tips show it: the albums with an artist after every third (TipDemo.libraryItems),
    /// Albums' shelf of every kind (TipDemo.kindShelf).
    @MainActor static let standard = DemoLibraryShelf(
        all: TipDemo.libraryItems,
        playlists: [],
        artists: TipDemo.libraryItems.filter { $0.kind == .artist },
        albums: TipDemo.kindShelf,
        kinds: LibraryFilterRow.kinds(favorites: true))

    /// The Library redo's demo (Android TipLibraryCollectionScene.kt rememberDemoCollection): three playlists, the
    /// artists (their first album's cover standing in for a portrait), Albums' shelf of every kind, and All mixing
    /// the three in Recents order. Chips as a service whose favourites are its library gives them (no Favorites).
    @MainActor static let collection: DemoLibraryShelf = {
        let albums = TipDemo.kindShelf
        let names = TipDemo.albums.map(\.artist).reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }
        let artists = names.map { name in
            LibraryItem(id: MediaId(provider: TipDemo.provider, rawId: "tip-artist-\(name)"), kind: .artist, title: name,
                        subtitle: "", palette: TipDemo.albums.first { $0.artist == name }!.palette, count: 2)
        }
        let playlists = DemoLibraryShelf.playlists.enumerated().map { i, p in
            LibraryItem(id: MediaId(provider: TipDemo.provider, rawId: "tip-playlist-\(i)"), kind: .playlist, title: p.name,
                        subtitle: "", palette: TipDemo.albums[p.cover].palette, count: 18 + i * 7, owner: "Mira",
                        ownedByMe: true)
        }
        return DemoLibraryShelf(all: allInRecents(playlists: playlists, artists: artists, albums: albums),
                                playlists: playlists, artists: artists, albums: albums,
                                kinds: LibraryFilterRow.kinds(favorites: false))
    }()

    /// The demo's playlists: a name and the TipDemo album whose cover it shows (Android DemoPlaylists).
    static let playlists: [(name: String, cover: Int)] = [
        ("Late Night Drive", 3),
        ("Sunday Slow", 4),
        ("Rain on the Window", 5),
    ]

    /// All in Recents order (Android demoAllItems): a playlist, then albums and artists between the next ones.
    static func allInRecents(playlists: [LibraryItem], artists: [LibraryItem], albums: [LibraryItem]) -> [LibraryItem] {
        var queue: [LibraryItem] = []
        for (i, album) in albums.prefix(8).enumerated() {
            queue.append(album)
            if i % 2 == 1, artists.indices.contains(i / 2) { queue.append(artists[i / 2]) }
        }
        var out: [LibraryItem] = []
        for (i, playlist) in playlists.enumerated() {
            out.append(playlist)
            let take = i == playlists.count - 1 ? queue.count : min(3, queue.count)
            out += queue.prefix(take)
            queue.removeFirst(take)
        }
        return out
    }

    /// The collection's cells for [filter]'s view (Albums narrowed to [kind]), as LibraryView builds them.
    func model(filter: LibraryKind?, kind: ReleaseMarks.Filter) -> LibraryCollectionModel {
        let tab = LibraryMemory.Tab(filter)
        var state = LibraryCollectionState(tab: tab)
        switch tab {
        case .all: state.allItems = all
        case .playlists: state.playlists = playlists
        case .artists: state.artists = artists
        case .albums: state.albums = albums
        case .songs: state.songs = []
        case .favorites: state.favorites = LibraryFavorites(artists: [], albums: [], songs: [])
        }
        let kinds = tab == .albums ? ReleaseMarks.offeredFilters(albums.map { $0.album?.releaseType }) : []
        return LibraryCollection.model(state, kindFilters: kinds, kindFilter: kind)
    }

    /// The kinds Albums' tabs offer.
    var kindFilters: [ReleaseMarks.Filter] { ReleaseMarks.offeredFilters(albums.map { $0.album?.releaseType }) }
}

// MARK: - The page

/// Library on the phone: the header, the chips, the collection, the bar (Library selected). [searching]: Search is up
/// over it, so Library's chips step out (LibraryView). [nowPlaying]: the bar's mini player. [pull]: how far the
/// collection is pulled down (screen points); [refreshing]: the pull let go and the view reads again, the spinner
/// over the head as `.refreshable`'s is. [keys]: keycaps on a tray of their own that the bar sits on. [filter],
/// [albumKind] and [layout] are held outside where a demo acts them out; otherwise the page's own (All, a grid).
struct DemoLibraryPage: View {
    var scheme: CoverScheme
    var searching = false
    var nowPlaying: NowPlayingDemo? = nil
    var onLibraryHold: (() -> Void)? = nil
    var onPillHold: (() -> Void)? = nil
    var pull: CGFloat = 0
    var refreshing = false
    var keys: AnyView? = nil
    var shelf: DemoLibraryShelf = .standard
    var filter: Binding<LibraryKind?>? = nil
    var albumKind: Binding<ReleaseMarks.Filter>? = nil
    var layout: Binding<LibraryLayout>? = nil
    @State private var ownFilter: LibraryKind?
    @State private var ownKind: ReleaseMarks.Filter = .all
    @State private var ownLayout: LibraryLayout = .grid
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// The phone's grid: three to a row, as Library lays a phone out (LibraryGrid).
    static let columns = 3
    /// The room the refresh spinner holds open above the collection while it reads (UIRefreshControl's), and how
    /// far a pull goes before the spinner is all there.
    static let refreshRoom: CGFloat = 60

    private var filterBinding: Binding<LibraryKind?> { filter ?? $ownFilter }
    private var kindBinding: Binding<ReleaseMarks.Filter> { albumKind ?? $ownKind }
    private var layoutBinding: Binding<LibraryLayout> { layout ?? $ownLayout }
    private var tab: LibraryMemory.Tab { LibraryMemory.Tab(filterBinding.wrappedValue) }
    private var list: Bool { layoutBinding.wrappedValue == .list }

    var body: some View {
        let drop = refreshing ? max(pull, Self.refreshRoom) : pull
        let model = shelf.model(filter: filterBinding.wrappedValue, kind: kindBinding.wrappedValue)
        let laid = LibraryCollection.groups(model.cells)
        ZStack(alignment: .bottom) {
            VStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: LibraryFilterRow.Style.current.isTrack ? 0 : -4) {
                    header
                    LibraryFilterRow(filter: filterBinding, kinds: shelf.kinds, scheme: scheme, style: .current,
                                     overContent: false)
                        .opacity(searching ? 0 : 1)
                        .animation(searching ? nil : Yoin.effects, value: searching)
                }
                .zIndex(1)
                ZStack(alignment: .top) {
                    if refreshing || pull > 0 {
                        ProgressView()
                            .controlSize(.regular)
                            .tint(scheme.onSurfaceVariant)
                            .frame(height: Self.refreshRoom)
                            .opacity(refreshing ? 1 : Double(min(pull / Self.refreshRoom, 1)))
                            .transition(.opacity)
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        VStack(alignment: .leading, spacing: 0) {
                            ForEach(laid.leading) { wideCell($0) }
                        }
                        .padding(.horizontal, 16)
                        collectionGrid(laid.groups)
                            .id(LibraryCollection.layoutMorph && !reduceMotion ? "collection" : layoutBinding.wrappedValue.rawValue)
                            .transition(.opacity)
                    }
                    .padding(.top, Tokens.library.GRID_TOP_PADDING.cg)
                    .offset(y: drop)
                    .demoTarget("libraryGrid")
                }
            }
            .padding(.top, DemoPhoneMetrics.statusBar)
            .frame(minWidth: 0, maxWidth: .infinity, minHeight: 0, maxHeight: .infinity, alignment: .topLeading)
            VStack(spacing: 14) {
                if let keys { keys }
                DemoShellBar(scheme: scheme, selected: .library, nowPlaying: nowPlaying,
                             onLibraryHold: onLibraryHold, onPillHold: onPillHold)
            }
            .padding(.top, keys == nil ? 0 : 16)
            .padding(.horizontal, 14)
            .padding(.bottom, DemoHomeMetrics.barBottom)
            .background {
                if keys != nil {
                    UnevenRoundedRectangle(topLeadingRadius: 28, topTrailingRadius: 28, style: .continuous)
                        .fill(scheme.surfaceContainer)
                }
            }
        }
        .background(LinearGradient(colors: [scheme.surfaceContainer, scheme.background, scheme.surfaceContainerLow],
                                   startPoint: .top, endPoint: .bottom))
        .clipped()
    }

    /// LibraryView.header: the search pill and the account.
    private var header: some View {
        HStack(spacing: 8) {
            LibrarySearchPillLabel()
                .labSearchGlass(scheme: scheme, in: .capsule)
            DemoAccountAvatar(profile: TipDemo.accounts[0], scheme: scheme)
        }
        .padding(.horizontal, 16)
        .padding(.top, SearchView.headerTop)
        .padding(.bottom, 4)
    }

    @ViewBuilder
    private func wideCell(_ c: LibraryCell) -> some View {
        switch c {
        case .head: headRow
        case .kindFilter: kindFilterRow
        default: EmptyView()
        }
    }

    /// LibraryView.headRow: the view's order on the left (Recents), the grid / list switch at the right end.
    private var headRow: some View {
        HStack(spacing: 0) {
            if tab != .songs && tab != .favorites {
                HStack(spacing: 6) {
                    Text(LibrarySortOrder.recents.label).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface)
                    YoinIcon("sort", size: 18).foregroundStyle(scheme.onSurfaceVariant)
                }
                .padding(.vertical, 10)
                .frame(minHeight: 48)
                .transition(.opacity.animation(Yoin.effects))
            }
            Spacer(minLength: 0)
            layoutToggle
        }
        .frame(minHeight: 48)
    }

    /// LibraryView.layoutToggle: the mark is the layout a tap switches to.
    private var layoutToggle: some View {
        let next: LibraryLayout = list ? .grid : .list
        return Button { switchLayout(to: next) } label: {
            ZStack {
                YoinIcon(next == .list ? "view_list" : "view_cards", size: 20)
                    .id(next)
                    .transition(.scale(scale: 0.6).combined(with: .opacity))
            }
            .foregroundStyle(scheme.onSurfaceVariant)
            .frame(width: 48, height: 48)
            .contentShape(.circle)
            .animation(Yoin.effects, value: next)
        }
        .buttonStyle(.plain)
        .offset(x: 14)
        .demoTarget("libraryLayoutToggle")
        .accessibilityLabel(next == .list ? String(localized: "Show as list") : String(localized: "Show as grid"))
    }

    private func switchLayout(to next: LibraryLayout) {
        withAnimation(LibraryCollection.layoutMorph && !reduceMotion ? Yoin.spatial : Yoin.effects) {
            layoutBinding.wrappedValue = next
        }
    }

    /// LibraryView.kindFilterRow: Albums' release-kind tabs.
    private var kindFilterRow: some View {
        let kinds = shelf.kindFilters
        let current = kinds.contains(kindBinding.wrappedValue) ? kindBinding.wrappedValue : .all
        return ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(kinds, id: \.self) { k in
                    LibraryKindChip(title: k.label, on: current == k, scheme: scheme) {
                        withAnimation(Yoin.spatial) { kindBinding.wrappedValue = k }
                    }
                    .demoTarget("kind.\(k.rawValue)")
                }
            }
        }
        .scrollIndicators(.hidden)
        .contentMargins(.horizontal, 16, for: .scrollContent)
        .padding(.horizontal, -16)
        .padding(.bottom, 8)
        .transition(.opacity)
    }

    /// LibraryView.collectionGrid: one grid for every view, in the grid's columns or the list's one.
    private func collectionGrid(_ groups: [LibraryCollection.Groups.Group]) -> some View {
        let side = LibraryGrid.cell(width: DemoPhoneMetrics.screenWidth, columns: Self.columns)
        let rowWidth = DemoPhoneMetrics.screenWidth - 32
        let gutter = Tokens.library.GRID_GUTTER_H.cg
        let item = GridItem(.fixed(list ? rowWidth : side), spacing: gutter, alignment: .top)
        return LazyVGrid(columns: Array(repeating: item, count: list ? 1 : Self.columns), alignment: .leading,
                         spacing: list ? LibraryCollection.listRowGap : Tokens.library.GRID_GUTTER_V.cg) {
            ForEach(groups) { group in
                Section {
                    ForEach(group.cells) { c in
                        cell(c, side: side, rowWidth: rowWidth)
                            .transition(.opacity.animation(Yoin.effects))
                    }
                }
            }
        }
        .padding(.horizontal, 16)
        .animation(Yoin.spatial, value: groups.map { $0.cells.map(\.key) })
    }

    @ViewBuilder
    private func cell(_ c: LibraryCell, side: CGFloat, rowWidth: CGFloat) -> some View {
        switch c {
        case .artist(let item), .album(let item), .playlist(let item):
            entityCell(item, side: side, rowWidth: rowWidth)
        default:
            EmptyView()
        }
    }

    /// LibraryView.entityCell: an artist (round), an album or a playlist; a card in the grid, a row in the list.
    private func entityCell(_ item: LibraryItem, side: CGFloat, rowWidth: CGFloat) -> some View {
        let inAll = tab == .all
        let entity: EntityBackdrop.Entity = switch item.kind {
        case .artist: .artist
        case .album: .album
        case .playlist: .playlist
        }
        return LibraryMorphCell(progress: list ? 1 : 0, list: list, gridSide: side, rowWidth: rowWidth,
                                centered: item.kind == .artist) {
            LibraryCover(entity: entity, palette: item.palette, seed: item.id.rawId.count, stroke: scheme.primary)
        } title: {
            if let album = item.album, item.kind == .album {
                AlbumVersionTitle(album: album, scheme: scheme, explicitSize: Tokens.type.titleSmall.size.cg,
                                  plainTag: true) { name in cellTitle(name) }
            } else {
                cellTitle(item.title)
            }
        } gridSubtitle: {
            if let text = Self.gridSubtitle(item) { cellSubtitle(text) }
        } listSubtitle: {
            if item.kind == .playlist && !inAll {
                PlaylistMetaLine(item: item, scheme: scheme)
            } else if let text = Self.listSubtitle(item, inAll: inAll) {
                cellSubtitle(text)
            }
        } trailing: {
            if let album = item.album, !inAll, ReleaseMarks.showsKindTag(album.releaseType) {
                ReleaseLabel(text: album.kind.label, scheme: scheme)
            }
        }
    }

    private func cellTitle(_ text: String) -> some View {
        Text(text).lineLimit(1).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface)
    }

    private func cellSubtitle(_ text: String) -> some View {
        Text(text).lineLimit(1).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
    }

    /// Under a card (LibraryView.gridSubtitle): an artist's album count, an album's artist (its kind where the
    /// cover has no band to wear it), a playlist's owner.
    static func gridSubtitle(_ item: LibraryItem) -> String? {
        switch item.kind {
        case .artist: albumCount(item)
        case .album: item.album.map { ReleaseMarks.showsKindTag($0.releaseType) ? $0.kindLine : $0.artist }
        case .playlist: item.owner ?? String(localized: "Playlist")
        }
    }

    /// Beside a row (LibraryView.listSubtitle): in All, "Kind • creator"; elsewhere what the view is of.
    static func listSubtitle(_ item: LibraryItem, inAll: Bool) -> String? {
        switch item.kind {
        case .artist: inAll ? String(localized: "Artist") : albumCount(item)
        case .album: item.album.map { inAll ? $0.kindLine : $0.artist }
        case .playlist: KindLine.make(String(localized: "Playlist"), item.owner ?? "")
        }
    }

    private static func albumCount(_ item: LibraryItem) -> String? {
        item.count.map { $0 == 1 ? String(localized: "1 album") : String(localized: "\($0) albums") }
    }
}

// MARK: - One Library

/// The Library redo (Android LibraryCollectionDemo, #436): one collection, the chips filtering it, acted out in five
/// steps:
///
/// 1. All at rest: every kind in one grid of shaped covers.
/// 2. Artists, then Albums: a chip is a filter, the ✕ unfolds in front of the row, the cells glide.
/// 3. Albums' release-kind tabs: Singles & EPs.
/// 4. The grid / list switch at the end of the head row: each cover morphs into its row.
/// 5. ✕ back to All, still a list (one layout for the whole Library); the switch brings the grid back.
struct LibraryCollectionDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var step = 0
    @State private var filter: LibraryKind?
    @State private var kind: ReleaseMarks.Filter = .all
    @State private var layout: LibraryLayout = .grid

    /// The five steps' captions: Android's tip_library_collection_step_1…5 (values, values-zh-rCN).
    static let steps: [DemoStepLine] = [
        DemoStepLine(text: "Playlists, artists, and albums in one grid",
                     textZhHans: "播放列表、艺术家和专辑，都排在同一个网格里"),
        DemoStepLine(text: "Tap a chip to filter by kind",
                     textZhHans: "轻点顶部标签，只看这一类"),
        DemoStepLine(text: "Narrow albums further by release type",
                     textZhHans: "选「专辑」后，还能按发行类型再筛"),
        DemoStepLine(text: "Use the sort row toggle to switch to a list",
                     textZhHans: "点排序栏右侧图标，切换成列表"),
        DemoStepLine(text: "Tap ✕ to show all — your layout stays",
                     textZhHans: "点 ✕ 回到全部，选好的排版会一直保留"),
    ]

    private func set(_ change: () -> Void) { withAnimation(Yoin.spatial, change) }

    var body: some View {
        DemoSteps(step: step, lines: Self.steps, scheme: scheme) {
            DemoPhone(playing: playing, scheme: scheme, script: { finger in
                step = 0
                filter = nil
                kind = .all
                layout = .grid
                try await DemoTiming.delay(1_800)
                // 2. A chip is a filter over the one collection.
                step = 1
                try await finger.moveTo("libraryChip.\(LibraryKind.artists.rawValue)")
                try await DemoTiming.delay(250)
                try await finger.tap { set { filter = .artists } }
                try await DemoTiming.delay(1_500)
                try await finger.moveTo("libraryChip.\(LibraryKind.albums.rawValue)")
                try await DemoTiming.delay(250)
                try await finger.tap { set { filter = .albums } }
                try await DemoTiming.delay(1_300)
                // 3. Albums' release kinds.
                step = 2
                try await finger.moveTo("kind.\(ReleaseMarks.Filter.singlesAndEps.rawValue)")
                try await DemoTiming.delay(250)
                try await finger.tap { set { kind = .singlesAndEps } }
                try await DemoTiming.delay(1_700)
                // 4. Grid ↔ list, at the head row's end.
                step = 3
                try await finger.moveTo("libraryLayoutToggle")
                try await DemoTiming.delay(250)
                try await finger.tap { set { layout = .list } }
                try await DemoTiming.delay(2_000)
                // 5. Back to everything, the list kept; then the grid again.
                step = 4
                try await finger.moveTo("chipClear")
                try await DemoTiming.delay(250)
                try await finger.tap {
                    set {
                        filter = nil
                        kind = .all
                    }
                }
                try await DemoTiming.delay(1_600)
                try await finger.moveTo("libraryLayoutToggle")
                try await DemoTiming.delay(250)
                try await finger.tap { set { layout = .grid } }
                try await finger.lift()
                try await DemoTiming.delay(1_800)
            }) {
                DemoLibraryPage(scheme: scheme, shelf: .collection, filter: $filter, albumKind: $kind, layout: $layout)
            }
        }
    }
}

// MARK: - Filter by release type

/// Filter by release type (Android LibraryKindFilterDemo): Library › Albums carries the kinds its albums are (All,
/// Albums, Singles & EPs, Compilations). A tap on Singles & EPs leaves only those in the grid; another on Albums
/// swaps them for the albums; All brings the shelf back.
struct LibraryKindFilterDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var kind: ReleaseMarks.Filter = .all

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            kind = .all
            for next in [ReleaseMarks.Filter.singlesAndEps, .albums, .all] {
                try await DemoTiming.delay(next == .singlesAndEps ? 1_000 : 1_900)
                try await finger.moveTo("kind.\(next.rawValue)")
                try await DemoTiming.delay(250)
                try await finger.tap { withAnimation(Yoin.spatial) { kind = next } }
            }
            try await finger.lift()
            try await DemoTiming.delay(1_200)
        }) {
            DemoLibraryPage(scheme: scheme, filter: .constant(.albums), albumKind: $kind)
        }
    }
}
