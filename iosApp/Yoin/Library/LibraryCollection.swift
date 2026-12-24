import SwiftUI

// Library's collection, ported from Android ui/library/LibraryCollectionModel.kt, LibraryCollection.kt,
// LibraryMorphCell.kt and LibraryLayoutStore.kt (#436): every view in ONE grid, the chips filtering it
// (Spotify's Your Library, owner 2026-12-02). A cell keeps its key from view to view, so a filter switch
// fades out what the new view doesn't list, glides the cells two views share to their new places on the
// spatial spring, and fades in its own. Every view is a grid of covers by default (artists round); the
// grid / list switch at the head's end turns the whole collection to rows, the cells morphing between
// the two.

// MARK: Layout

/// How Library's collection lays its cells out: covers in a grid (the default), or rows.
enum LibraryLayout: String, CaseIterable, Sendable {
    case grid, list
}

/// The collection's layout, one for every filter and every account (Spotify's Your Library: the switch is
/// the collection's, not a filter's): a way of looking, not something about the library. Kept on this
/// device (Android SharedPrefsLibraryLayoutStore). `-libraryLayout list` sets it for a launch.
enum LibraryLayoutStore {
    static let key = "libraryLayout"

    /// A value a later build dropped reads as the default.
    static func layout(defaults: UserDefaults = .standard) -> LibraryLayout {
        defaults.string(forKey: key).flatMap(LibraryLayout.init(rawValue:)) ?? .grid
    }

    static func setLayout(_ layout: LibraryLayout, defaults: UserDefaults = .standard) {
        defaults.set(layout.rawValue, forKey: key)
    }
}

// MARK: Model

/// Favorites' groups, each under its title.
enum LibraryFavoritesSection: String, Sendable {
    case artists, albums, songs

    var title: String {
        switch self {
        case .artists: String(localized: "Artists")
        case .albums: String(localized: "Albums")
        case .songs: String(localized: "Songs")
        }
    }
}

/// Favorites' three lists, as the view shows them (hearts and stars taken off since already gone).
struct LibraryFavorites: Equatable {
    var artists: [LibraryItem]
    var albums: [Album]
    var songs: [PlaylistEntry]
}

/// One cell of Library's collection (Android LibraryCell): the one grid every view shows, a chip being a
/// filter over it. An artist, an album, a playlist or a song keeps its key from view to view. Wide cells
/// take a whole line: the head row, Favorites' section titles, a view's loading or empty state and Songs'
/// foot. The views' own sub-views (Albums' kinds, Favorites' groups, By You) live in the chip row's split
/// pill (YOI-92), not in the collection.
enum LibraryCell: Identifiable, Equatable {
    /// Every view's one tools line: the order (Songs as a random sample: Random mix and its reshuffle) and the
    /// grid / list switch.
    case head
    case section(LibraryFavoritesSection)
    /// The view's list hasn't come yet ([loading]), or came empty.
    case status(loading: Bool)
    /// Songs' foot while more can follow.
    case foot(LibraryStore.SongsMore)
    case artist(LibraryItem)
    case album(LibraryItem)
    case playlist(LibraryItem)
    /// A song at [index] in the list it plays on from: Songs' rows, or Favorites' songs ([favorite]).
    /// [occurrence] tells a song listed twice apart (its second row keys "#2").
    case song(PlaylistEntry, index: Int, favorite: Bool, occurrence: Int = 1)

    var id: String { key }

    var key: String {
        switch self {
        case .head: "library-sort-row"
        case .section(let s): "library-section-\(s.rawValue)"
        // One key for every view's: a filter switch cross-fades the message in place.
        case .status(let loading): "library-status-\(loading ? "loading" : "empty")"
        case .foot: "library-songs-foot"
        case .artist(let a): "artist:\(Self.idKey(a.id))"
        case .album(let a): "album:\(Self.idKey(a.album?.id ?? a.id))"
        case .playlist(let p): "playlist:\(Self.idKey(p.id))"
        case .song(let e, _, _, let n): "song:\(Self.idKey(e.track.id))" + (n > 1 ? "#\(n)" : "")
        }
    }

    /// Takes a whole line of the grid.
    var isWide: Bool {
        switch self {
        case .head, .section, .status, .foot: true
        case .artist, .album, .playlist, .song: false
        }
    }

    static func idKey(_ id: MediaId) -> String { "\(id.provider):\(id.rawId)" }
}

/// What the collection lists for the view on: its [cells] in order, how many wide lines come before the
/// first item ([leadingItems]), how many items it lists, and the fast scroller's [sections].
struct LibraryCollectionModel: Equatable {
    var cells: [LibraryCell]
    var leadingItems: Int
    var itemCount: Int
    var sections: [LibraryFastScroller.Section]
}

extension LibraryFastScroller.Section: Equatable {
    static func == (a: Self, b: Self) -> Bool { a.label == b.label && a.start == b.start }
}

/// The lists the collection reads, per view (Android LibraryUiState.Content). A list not loaded yet is nil;
/// the view fills in only the one it shows.
struct LibraryCollectionState {
    /// The item type by a name the tests can spell (YoinShared has a `LibraryItem` of its own).
    typealias Item = LibraryItem

    var tab: LibraryMemory.Tab
    var allItems: [LibraryItem]? = nil
    var playlists: [LibraryItem]? = nil
    /// Playlists narrowed to the user's own (By You offered and on, Android PlaylistsByYou).
    var playlistsByYou = false
    var artists: [LibraryItem]? = nil
    var albums: [LibraryItem]? = nil
    var songs: [PlaylistEntry]? = nil
    var favorites: LibraryFavorites? = nil
    var canReshuffleSongs = false
    var songsMore: LibraryStore.SongsMore = .none
    var scrollSections: [LibraryMemory.Tab: [LibraryFastScroller.Section]] = [:]
}

enum LibraryCollection {
    /// The grid ↔ list switch morphs each cell (LibraryMorphCell: the cover resizes on its way to its new
    /// slot). On probation (owner 2026-12-02, Android LibraryLayoutMorph): false swaps it for a plain
    /// cross-fade of the two layouts, nothing else changing.
    static let layoutMorph = true

    /// The views read by name or by when they were opened, and Playlists (owner 2026-12-02); not Songs
    /// (a service's own order) nor Favorites (three short groups).
    static func hasFastScroller(_ tab: LibraryMemory.Tab) -> Bool {
        switch tab {
        case .all, .artists, .albums, .playlists: true
        case .songs, .favorites: false
        }
    }

    /// The views whose scroller names sections (Android SortedLibraryLists.sections): Playlists' is a
    /// handle only.
    static func hasScrollSections(_ tab: LibraryMemory.Tab) -> Bool {
        switch tab {
        case .all, .artists, .albums: true
        case .playlists, .songs, .favorites: false
        }
    }

    /// The cells [state]'s view lists (Android libraryCollection): All its mixed items, Playlists under By
    /// You, Albums narrowed to [kindFilter] (one of [kindFilters], Albums' split pill), Songs with its foot,
    /// Favorites in its three groups or only [favoritesSection] (one of `favoritesSectionsOffered`,
    /// Favorites' split pill). Every view opens on its head line.
    static func model(_ state: LibraryCollectionState, kindFilters: [ReleaseMarks.Filter],
                      kindFilter: ReleaseMarks.Filter,
                      favoritesSection: LibraryFavoritesSection? = nil) -> LibraryCollectionModel {
        let tab = state.tab
        var cells: [LibraryCell] = [.head]
        let activeKind = kindFilters.contains(kindFilter) ? kindFilter : .all
        let activeSection = favoritesSection.flatMap { favoritesSectionsOffered(state.favorites).contains($0) ? $0 : nil }
        let leading = cells.count
        let items: [LibraryCell]? = switch tab {
        case .all: state.allItems?.map(Self.cell)
        case .playlists: state.playlists
            .map { list in state.playlistsByYou ? list.filter { $0.ownedByMe == true } : list }?
            .map(LibraryCell.playlist)
        case .artists: state.artists?.map(LibraryCell.artist)
        case .albums: state.albums
            .map { list in activeKind == .all ? list : list.filter { activeKind.accepts($0.album?.releaseType) } }?
            .map(LibraryCell.album)
        case .songs: state.songs.map { songCells($0, favorite: false) }
        case .favorites: state.favorites.map { starred in
            var out: [LibraryCell] = []
            // One group picked: its items alone, no title over them.
            switch activeSection {
            case .artists?: return starred.artists.map(LibraryCell.artist)
            case .albums?: return starred.albums.map { LibraryCell.album(albumItem($0)) }
            case .songs?: return songCells(starred.songs, favorite: true)
            case nil: break
            }
            if !starred.artists.isEmpty {
                out.append(.section(.artists))
                out += starred.artists.map(LibraryCell.artist)
            }
            if !starred.albums.isEmpty {
                out.append(.section(.albums))
                out += starred.albums.map { LibraryCell.album(albumItem($0)) }
            }
            if !starred.songs.isEmpty {
                out.append(.section(.songs))
                out += songCells(starred.songs, favorite: true)
            }
            return out
        }
        }
        if let items {
            cells += items.isEmpty ? [.status(loading: false)] : items
        } else {
            cells.append(.status(loading: true))
        }
        if tab == .songs, items != nil, state.songsMore != .none { cells.append(.foot(state.songsMore)) }
        // A narrowed shelf has no letter sections of its own.
        let sections = tab == .albums && activeKind != .all ? [] : state.scrollSections[tab] ?? []
        return LibraryCollectionModel(cells: cells, leadingItems: leading, itemCount: items?.count ?? 0,
                                      sections: sections)
    }

    /// Favorites' groups its split pill offers (Android favoritesSectionsOffered): those it holds, while it
    /// holds two or more.
    static func favoritesSectionsOffered(_ starred: LibraryFavorites?) -> [LibraryFavoritesSection] {
        guard let starred else { return [] }
        var held: [LibraryFavoritesSection] = []
        if !starred.artists.isEmpty { held.append(.artists) }
        if !starred.albums.isEmpty { held.append(.albums) }
        if !starred.songs.isEmpty { held.append(.songs) }
        return held.count >= 2 ? held : []
    }

    /// The Inbox's kinds its split pill offers (Android inboxKindsOffered): those its entries (listed or
    /// archived) are, in the kinds' order, while two or more.
    static func inboxKindsOffered(_ kinds: [InboxKind]) -> [InboxKind] {
        let held = InboxKind.allCases.filter(kinds.contains)
        return held.count >= 2 ? held : []
    }

    private static func cell(_ item: LibraryItem) -> LibraryCell {
        switch item.kind {
        case .artist: .artist(item)
        case .album: .album(item)
        case .playlist: .playlist(item)
        }
    }

    /// Songs keyed by song and occurrence (a song listed twice is two cells).
    private static func songCells(_ entries: [PlaylistEntry], favorite: Bool) -> [LibraryCell] {
        var seen: [MediaId: Int] = [:]
        return entries.enumerated().map { i, e in
            let n = (seen[e.track.id] ?? 0) + 1
            seen[e.track.id] = n
            return .song(e, index: i, favorite: favorite, occurrence: n)
        }
    }

    /// A starred album as the collection's album cell (the same key as in All and Albums).
    static func albumItem(_ a: Album) -> LibraryItem {
        LibraryItem(id: a.id, kind: .album, title: a.title, subtitle: a.artist, palette: a.palette, album: a)
    }

    /// The model's cells as the grid lays them out: the wide lines before the first item, the items in
    /// groups (Favorites' under their titles; every other view one group, so its cells keep one identity
    /// across views), and the wide lines after them.
    struct Groups {
        struct Group: Identifiable {
            var id: String
            var title: LibraryFavoritesSection?
            var cells: [LibraryCell]
        }

        var leading: [LibraryCell] = []
        var groups: [Group] = []
        var trailing: [LibraryCell] = []
        /// Lightweight order/membership signature for grid animations (avoids allocating `[[String]]` per body pass).
        var signature: Int = 0
    }

    static func groups(_ cells: [LibraryCell]) -> Groups {
        var out = Groups()
        var hasher = Hasher()
        for cell in cells {
            switch cell {
            case .head:
                out.leading.append(cell)
            case .status, .foot:
                out.trailing.append(cell)
            case .section(let s):
                let id = "library-section-\(s.rawValue)"
                out.groups.append(.init(id: id, title: s, cells: []))
                hasher.combine(id)
            case .artist, .album, .playlist, .song:
                if out.groups.isEmpty {
                    out.groups.append(.init(id: "library-items", title: nil, cells: []))
                    hasher.combine("library-items")
                }
                out.groups[out.groups.count - 1].cells.append(cell)
                hasher.combine(cell.key)
            }
        }
        out.signature = hasher.finalize()
        return out
    }

    /// Under Reduce Motion the grid's cells don't travel: once they change places it is another grid, cross-faded
    /// with the last. Cells that only follow on below (Songs' next page) keep it.
    final class Turns {
        private(set) var turn = 0
        private var signature: Int?
        private var keys: [String] = []

        func turn(for laid: Groups) -> Int {
            guard laid.signature != signature else { return turn }
            let next = laid.groups.flatMap { g in [g.id] + g.cells.map(\.key) }
            if signature != nil, keys.isEmpty || !next.starts(with: keys) { turn += 1 }
            signature = laid.signature
            keys = next
            return turn
        }
    }

    /// List rows: one column on a phone; past it, as many rows at least [listMinWidth] wide as fit side by
    /// side (Android libraryListCells).
    static func listColumns(width: CGFloat, compact: Bool) -> Int {
        guard !compact else { return 1 }
        let gutter = Tokens.library.GRID_GUTTER_H.cg
        return max(1, Int((width - 32 + gutter) / (listMinWidth + gutter)))
    }

    static let listMinWidth: CGFloat = 320
    /// Between list rows; the grid keeps its 16 between card rows.
    static let listRowGap: CGFloat = 12
}

// MARK: Morph

/// The grid ↔ list morph's labels (Android LibraryMorphCell.kt). Text never travels (owner review
/// 2026-12-02: no text on text mid-morph): mid-morph the cells cross each other's paths, so the labels leave
/// in the first part of the morph and come back in the last, the covers alone carrying the motion between.
/// Both ways: progress runs 0 → 1 to the list and 1 → 0 back to the grid.
enum LibraryMorph {
    static let textLeave: CGFloat = 0.3
    static let subtitleLeave: CGFloat = 0.25

    /// The title: out over the first [textLeave] of the way, back over the last.
    static func titleAlpha(_ progress: CGFloat) -> CGFloat {
        let p = min(1, max(0, progress))
        return min(1, max(0, max(1 - p / textLeave, (p - (1 - textLeave)) / textLeave)))
    }

    /// The grid's subtitle, gone sooner than the title.
    static func gridOnlyAlpha(_ progress: CGFloat) -> CGFloat { min(1, max(0, 1 - progress / subtitleLeave)) }

    /// The list's subtitle and end marks, back later than the title.
    static func listOnlyAlpha(_ progress: CGFloat) -> CGFloat {
        min(1, max(0, (progress - (1 - subtitleLeave)) / subtitleLeave))
    }

    /// A list row's artwork: the row's height.
    static let listThumb: CGFloat = 56
    /// Grid: artwork to title (AlbumCard's).
    static let gridTextGap: CGFloat = Tokens.library.COVER_TO_TITLE.cg
    /// List: artwork to text, and text to the row's end marks.
    static let listTextGap: CGFloat = 12
    static let listTrailingGap: CGFloat = 8
}

/// The part of a morph cell a subview is.
enum LibraryMorphPart: Sendable {
    case art, title, gridSubtitle, listSubtitle, trailing
}

private struct LibraryMorphPartKey: LayoutValueKey {
    static let defaultValue: LibraryMorphPart = .art
}

/// A collection cell that is a grid card and a list row at once (Android LibraryMorphCell): [progress] 0
/// draws the card (artwork the cell's width, title and grid subtitle under it), 1 the row (a 56 artwork,
/// title and list subtitle beside it, the trailing marks at the row's end). Between the two the artwork
/// shrinks or grows in place while the text slides beside or under it; the grid's item placement carries
/// the cell to its new slot meanwhile, on the same spring. The cell takes the size of the layout it is in
/// ([list]); what lies past it mid-morph draws unclipped. [gridSide] and [rowWidth] are the two ends'
/// widths, whichever layout shows.
struct LibraryMorphLayout: Layout {
    var progress: CGFloat
    var list: Bool
    var gridSide: CGFloat
    var rowWidth: CGFloat
    /// The grid card centres its text (an artist under the round portrait).
    var centered = false

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    private func part(_ p: LibraryMorphPart, _ subviews: Subviews) -> LayoutSubview? {
        subviews.first { $0[LibraryMorphPartKey.self] == p }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        if list { return CGSize(width: rowWidth, height: LibraryMorph.listThumb) }
        let text = ProposedViewSize(width: gridSide, height: nil)
        let title = part(.title, subviews)?.sizeThatFits(text).height ?? 0
        let sub = part(.gridSubtitle, subviews)?.sizeThatFits(text).height ?? 0
        return CGSize(width: gridSide, height: gridSide + LibraryMorph.gridTextGap + title + sub)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        // A bouncy spring may overshoot a little either way: the cell follows it, within reason.
        let p = min(1.2, max(-0.2, progress))
        func lerp(_ a: CGFloat, _ b: CGFloat) -> CGFloat { a + (b - a) * p }
        let thumb = LibraryMorph.listThumb
        let art = max(1, lerp(gridSide, thumb))
        part(.art, subviews)?.place(at: bounds.origin, anchor: .topLeading,
                                    proposal: ProposedViewSize(width: art, height: art))

        let trailing = part(.trailing, subviews)
        let endProposal = ProposedViewSize(width: rowWidth / 2, height: nil)
        let endSize = trailing?.sizeThatFits(endProposal) ?? .zero
        let endWidth = endSize.width > 0 ? endSize.width + LibraryMorph.listTrailingGap : 0
        let listTextWidth = max(0, rowWidth - thumb - LibraryMorph.listTextGap - endWidth)
        let textWidth = max(0, lerp(gridSide, listTextWidth))
        let text = ProposedViewSize(width: textWidth, height: nil)
        let title = part(.title, subviews), gridSub = part(.gridSubtitle, subviews)
        let listSub = part(.listSubtitle, subviews)
        let titleSize = title?.sizeThatFits(text) ?? .zero
        let gridSubSize = gridSub?.sizeThatFits(text) ?? .zero
        let listSubSize = listSub?.sizeThatFits(text) ?? .zero

        let gridTextTop = gridSide + LibraryMorph.gridTextGap
        let listTextTop = (thumb - titleSize.height - listSubSize.height) / 2
        let textX = lerp(0, thumb + LibraryMorph.listTextGap)
        let textY = lerp(gridTextTop, listTextTop)
        func centring(_ width: CGFloat) -> CGFloat {
            centered ? ((textWidth - width) / 2) * (1 - p) : 0
        }
        let origin = bounds.origin
        title?.place(at: CGPoint(x: origin.x + textX + centring(titleSize.width), y: origin.y + textY),
                     proposal: text)
        let subY = origin.y + textY + titleSize.height
        gridSub?.place(at: CGPoint(x: origin.x + textX + centring(gridSubSize.width), y: subY), proposal: text)
        listSub?.place(at: CGPoint(x: origin.x + textX + centring(listSubSize.width), y: subY), proposal: text)
        trailing?.place(at: CGPoint(x: origin.x + rowWidth - endSize.width, y: origin.y + (thumb - endSize.height) / 2),
                        proposal: endProposal)
    }
}

/// A morph label's opacity, read off the morph's progress as it runs.
struct LibraryMorphFade: ViewModifier, @preconcurrency Animatable {
    enum Curve { case title, gridOnly, listOnly }

    var progress: CGFloat
    var curve: Curve

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func body(content: Content) -> some View {
        let alpha = switch curve {
        case .title: LibraryMorph.titleAlpha(progress)
        case .gridOnly: LibraryMorph.gridOnlyAlpha(progress)
        case .listOnly: LibraryMorph.listOnlyAlpha(progress)
        }
        content.opacity(alpha)
    }
}

/// [LibraryMorphLayout] with its parts: the artwork, the title, each layout's subtitle and the row's end
/// marks. When settled (`morphing == false`), uses native `VStack` / `HStack` and mounts only the active
/// layout's subtrees to eliminate custom `Layout` measurement and 4 `Animatable` fade modifiers per scroll cell.
struct LibraryMorphCell<Art: View, Title: View, GridSub: View, ListSub: View, Trailing: View>: View {
    var progress: CGFloat
    var list: Bool
    var gridSide: CGFloat
    var rowWidth: CGFloat
    var centered = false
    /// True only during the grid ↔ list morph transition; false while settled (scrolling / idle).
    var morphing = true
    @ViewBuilder var art: Art
    @ViewBuilder var title: Title
    @ViewBuilder var gridSubtitle: GridSub
    @ViewBuilder var listSubtitle: ListSub
    @ViewBuilder var trailing: Trailing

    var body: some View {
        if !morphing {
            if list {
                HStack(spacing: LibraryMorph.listTextGap) {
                    art.frame(width: LibraryMorph.listThumb, height: LibraryMorph.listThumb)
                    VStack(alignment: .leading, spacing: 0) {
                        title
                        listSubtitle
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    trailing
                }
                .frame(width: rowWidth, height: LibraryMorph.listThumb, alignment: .leading)
            } else {
                VStack(alignment: centered ? .center : .leading, spacing: LibraryMorph.gridTextGap) {
                    art.frame(width: gridSide, height: gridSide)
                    VStack(alignment: centered ? .center : .leading, spacing: 0) {
                        title
                        gridSubtitle
                    }
                    .frame(width: gridSide, alignment: centered ? .center : .leading)
                }
                .frame(width: gridSide, alignment: .topLeading)
            }
        } else {
            LibraryMorphLayout(progress: progress, list: list, gridSide: gridSide, rowWidth: rowWidth,
                               centered: centered) {
                art.layoutValue(key: LibraryMorphPartKey.self, value: .art)
                title
                    .modifier(LibraryMorphFade(progress: progress, curve: .title))
                    .layoutValue(key: LibraryMorphPartKey.self, value: .title)
                gridSubtitle
                    .modifier(LibraryMorphFade(progress: progress, curve: .gridOnly))
                    .accessibilityHidden(list)
                    .layoutValue(key: LibraryMorphPartKey.self, value: .gridSubtitle)
                listSubtitle
                    .modifier(LibraryMorphFade(progress: progress, curve: .listOnly))
                    .accessibilityHidden(!list)
                    .layoutValue(key: LibraryMorphPartKey.self, value: .listSubtitle)
                trailing
                    .modifier(LibraryMorphFade(progress: progress, curve: .listOnly))
                    .accessibilityHidden(!list)
                    .layoutValue(key: LibraryMorphPartKey.self, value: .trailing)
            }
        }
    }
}

// MARK: Covers

/// The cover's outline at any size: an artist's circle, everything else the iOS bare-cover rounded square
/// (`EntityBackdrop.corner`, read off the size it is drawn at, so it stays right while a cover resizes).
struct LibraryCoverShape: InsettableShape {
    var round: Bool
    var inset: CGFloat = 0

    func path(in rect: CGRect) -> Path {
        let r = rect.insetBy(dx: inset, dy: inset)
        if round { return Circle().path(in: r) }
        return RoundedRectangle(cornerRadius: max(0, EntityBackdrop.corner(rect.width) - inset), style: .continuous)
            .path(in: r)
    }

    func inset(by amount: CGFloat) -> LibraryCoverShape {
        var s = self
        s.inset += amount
        return s
    }
}

/// [EntityBackdrop] that fills whatever square it is given (the morph resizes it every frame): the cover,
/// its hairline and its tinted shadow, round for an artist.
struct LibraryCover: View {
    var entity: EntityBackdrop.Entity
    var palette: CoverPalette
    var seed: Int
    var stroke: Color
    /// The song playing now (YOI-72): a ring in [stroke] at full strength around the cover, so the
    /// playing cell stands out at a glance (Android turns its circle backdrop into the triangle).
    var current: Bool = false
    /// Known settled square size: lets CoreAnimation use built-in hardware `RoundedRectangle` / `Circle`
    /// cornerRadius + shadowPath instead of rasterizing custom `LibraryCoverShape` paths per cell.
    var settledSide: CGFloat? = nil
    var maxPixel: Int = CoverArtwork.gridMaxPixel
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        if entity == .artist {
            coverBody(shape: Circle())
        } else if let side = settledSide {
            coverBody(shape: RoundedRectangle(cornerRadius: EntityBackdrop.corner(side), style: .continuous))
        } else {
            coverBody(shape: LibraryCoverShape(round: false))
        }
    }

    @ViewBuilder
    private func coverBody<S: InsettableShape>(shape: S) -> some View {
        let art = CoverArt(palette: palette, cornerRadius: 0, seed: seed, maxPixel: maxPixel)
            .clipShape(shape)
            .overlay {
                // Not over Spotify artwork (CoverMarks).
                if palette.cover?.isSpotify != true {
                    shape.strokeBorder(stroke.opacity(0.08), lineWidth: 0.5)
                }
            }
        if entity == .song {
            art
                .padding(current ? 4 : 0)
                .overlay {
                    if current {
                        shape.strokeBorder(stroke, lineWidth: 2.5)
                            .transition(.opacity)
                    }
                }
                .animation(Yoin.spatial, value: current)
                .background {
                    shape.fill(Yoin.surface).shadow(color: palette.a.opacity(0.22), radius: 8, y: 6)
                }
        } else {
            let shadow = LetterCover.shadow(palette, dark: colorScheme == .dark)
            art
                .background {
                    shape.fill(Yoin.surface).shadow(color: shadow.opacity(0.22), radius: 8, y: 6)
                }
        }
    }
}

// MARK: Tab parts

/// A view's own sub-views in Library's tab row (YOI-92, Android LibraryTabParts): Playlists' All | By You, Albums'
/// kinds, Favorites' groups, the Inbox's kinds. The chip that is on grows into a split pill holding them
/// (SegmentChipRow): its name, then the parts, the one in use in the ink. Part 0 is always All, which the ✕ goes
/// back to. [keys] name the parts for the tips' demo touches.
struct LibraryTabParts {
    var labels: [String]
    var selected: Int
    var keys: [String]
    var onSelect: (Int) -> Void
}
