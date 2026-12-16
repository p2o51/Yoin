import SwiftUI
import YoinShared

/*
 * Home's 回响 / Echoes (Android ui/home/HomeEchoes.kt, PR #396; docs/design.md › 回响). It holds Rediscover's slot
 * (id "rediscover": every saved and synced layout keeps its place and switch) and takes one of four layouts a day
 * (:shared `YoinEchoes.home`):
 *  - Cards: each note or review written on this day in past years is a big card in the Activities card's language
 *    (the cover-tinted glass card, the cover, the eyebrow "A year ago today · you wrote", the title, the words as a
 *    pull quote, the footer "Note · 2025" and 「打开专辑 ›」). Several make a pager with page dots (no swiping while
 *    Home is edited); the rest of the day is the 「也是今天」 row under them.
 *  - Row: nothing written on this day: the row alone (anniversaries, listened days, scores).
 *  - Fallback: nothing on this day at all: Rediscover's picks in the row, under 回响's title.
 *  - Hidden: not even those (the section stays out of the feed).
 *
 * iOS draws bare covers (no MaterialShapes backdrop, so no band on the shape): a tile's label ("Turns 2",
 * "2 years ago") stands over its cover in the release label's plain style, and a score is the ScoreEmblem at that
 * line's end, never over the art. Widths: full width in one column (the big card stacks under 480 pt and puts the
 * cover on the left from it); a half column in two columns, where one unit is the compact big card and two are the
 * card over one unit of the row (the dots ride the title row).
 */

/// The column width from which the big card puts its cover on the left and every line on the right.
let echoesSideBySideMin: CGFloat = 480

/// The layout Home's 回响 takes: :shared's rule, with [fallbackCount] Rediscover picks to fall back on.
func homeEchoesMode(_ echoes: HomeEchoes?, fallbackCount: Int) -> EchoesHomeMode {
    echoes?.copy.mode(fallbackCount: fallbackCount) ?? (fallbackCount > 0 ? .fallback : .hidden)
}

/// One tile of the row: an echo, or one of Rediscover's picks on an empty day.
struct EchoTileModel: Identifiable {
    var id: String
    var title: String
    var subtitle: String
    var band: String
    var palette: CoverPalette
    var song: Bool
    var score: Double?
    var average = false
    var accessibility: String
}

struct HomeEchoesSection: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    @Environment(\.homeMargin) private var margin
    var echoes: HomeEchoes?
    var fallback: [RediscoverEntry]
    /// The cell it lays out in (two columns: its units and half).
    var cell: HomeCell

    @State private var page: String?
    @State private var pagerX: CGFloat = 0

    private var editing: Bool { edit?.isEditing == true }

    var body: some View {
        let mode = homeEchoesMode(echoes, fallbackCount: fallback.count)
        switch mode {
        case .cards: if let echoes { cards(echoes) }
        case .row:
            if let echoes {
                VStack(alignment: .leading, spacing: 0) {
                    titleRow(date: echoes.copy.dateText)
                    row(echoes.copy.row.map { tile($0, echoes) }, rows: rowStacks) { open($0, echoes) }
                }
            }
        case .fallback:
            VStack(alignment: .leading, spacing: 0) {
                titleRow(date: nil)
                row(fallback.enumerated().map { Self.fallbackTile($1, index: $0) }, rows: rowStacks) { id in
                    guard let i = Int(id.dropFirst(2)), i < fallback.count else { return }
                    let entry = fallback[i]
                    homeTap(edit) {
                        if let song = entry.song {
                            model.play([song])
                        } else {
                            ScrapbookFocusRequest.shared.requestAlbum(entry.album.id)
                            model.open(entry.album)
                        }
                    }
                }
            }
        default: EmptyView()
        }
    }

    /// Rows of tiles on the grid (two at two units without a card), one in one column.
    private var rowStacks: Int { cell.units.map { min(max($0, 1), 2) } ?? 1 }

    // MARK: Title

    @ViewBuilder
    private func titleRow<Trailing: View>(date: String?, @ViewBuilder trailing: () -> Trailing = { EmptyView() }) -> some View {
        let s = scheme ?? .brand(dark: false)
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            HomeSectionTitle(HomeSection.rediscover.title)
            if let date {
                Text(date).homeType(Tokens.type.titleSmall).foregroundStyle(s.onSurfaceVariant).lineLimit(1)
            }
            Spacer(minLength: 0)
            trailing()
        }
        .frame(height: cell.grid ? HomeGrid.titleRow : nil)
        .padding(.bottom, cell.grid ? 0 : 12)
    }

    // MARK: Cards

    private func cards(_ echoes: HomeEchoes) -> some View {
        let cards = echoes.copy.cards
        let rowCards = echoes.copy.row
        let s = scheme ?? .brand(dark: false)
        let current = cards.firstIndex { $0.key == page } ?? 0
        let showRow = !rowCards.isEmpty && (cell.units.map { $0 >= 2 } ?? true)
        let dots = cards.count > 1
        return VStack(alignment: .leading, spacing: 0) {
            titleRow(date: echoes.copy.dateText) {
                // On the grid the dots ride the title row; never while editing.
                if dots, cell.grid, !editing { EchoesPageDots(count: cards.count, current: current) }
            }
            pager(cards, echoes)
            #if DEBUG
                // `-echoesDemoPage <n>` (screenshots): the pager rests on that page.
                .task {
                    let n = UserDefaults.standard.integer(forKey: "echoesDemoPage")
                    if n > 0, n < cards.count { page = cards[n].key }
                }
            #endif
            if dots, !cell.grid {
                EchoesPageDots(count: cards.count, current: current)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 12)
            }
            if showRow {
                if cell.grid {
                    Spacer().frame(height: HomeGrid.gap)
                } else {
                    Text("Also today")
                        .homeType(Tokens.type.titleSmall)
                        .foregroundStyle(s.onSurfaceVariant)
                        .padding(.top, 20)
                        .padding(.bottom, 10)
                }
                row(rowCards.map { tile($0, echoes) }, rows: 1) { open($0, echoes) }
            }
        }
    }

    private func pager(_ cards: [EchoCard], _ echoes: HomeEchoes) -> some View {
        let width = cell.width
        let form: EchoBigCard.Form = cell.grid ? .compact : width >= echoesSideBySideMin ? .sideBySide : .stacked
        // A full-width one-column pager bleeds to the window's edges like the other shelves; on the grid it stays in.
        let bleed = cell.grid ? 0 : margin
        let quotes = cards.compactMap(\.words)
        return ScrollView(.horizontal) {
            LazyHStack(alignment: .top, spacing: 12) {
                ForEach(cards) { card in
                    EchoBigCard(card: card, palette: echoes.covers[card.key] ?? .placeholder(card.key), form: form,
                                quotes: quotes, openable: card.openable(echoes.activeProfileId) != nil) {
                        open(card.key, echoes)
                    }
                    .frame(width: width, height: form == .compact ? HomeGrid.unit : nil)
                }
            }
            .scrollTargetLayout()
            .padding(.horizontal, bleed)
        }
        .scrollIndicators(.hidden)
        .scrollTargetBehavior(.viewAligned)
        .scrollPosition(id: $page, anchor: .leading)
        .scrollDisabled(editing || cards.count < 2)
        .scrollClipDisabled(bleed > 0)
        .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.x } action: { _, x in
            pagerX = x
        }
        .modifier(HomeShelfTideEdge(
            leading: cell.grid && cards.count > 1 && pagerX > 1,
            trailing: cell.grid && cards.count > 1 && pagerX < max(0, CGFloat(cards.count - 1) * (width + 12) - 1)
        ))
        .padding(.horizontal, -bleed)
    }

    // MARK: Row

    private func row(_ tiles: [EchoTileModel], rows: Int, onTap: @escaping (String) -> Void) -> some View {
        let size = cell.grid ? HomeGrid.cover : Self.tileSize(cell.width)
        let bleed = cell.half ? 0 : margin
        let stacks = stride(from: 0, to: tiles.count, by: rows).map { Array(tiles[$0..<min($0 + rows, tiles.count)]) }
        return ScrollView(.horizontal) {
            LazyHStack(alignment: .top, spacing: cell.grid ? HomeGrid.columnGap : 12) {
                ForEach(Array(stacks.enumerated()), id: \.offset) { _, stack in
                    VStack(alignment: .leading, spacing: HomeGrid.gap) {
                        ForEach(stack) { t in
                            EchoTile(tile: t, size: size) { homeTap(edit) { onTap(t.id) } }
                                .frame(height: cell.grid ? HomeGrid.unit : nil, alignment: .top)
                        }
                    }
                }
            }
            .padding(.horizontal, bleed)
        }
        .scrollIndicators(.hidden)
        .scrollDisabled(editing)
        .scrollClipDisabled(bleed > 0)
        .padding(.horizontal, -bleed)
    }

    /// The row's tile edge off the grid: three to a phone's width, never past the grid's own cover (Android
    /// echoesTileSize).
    static func tileSize(_ width: CGFloat) -> CGFloat { min(max((width - 24) / 3, 96), 128) }

    private func tile(_ card: EchoCard, _ echoes: HomeEchoes) -> EchoTileModel {
        EchoTileModel(id: card.key, title: card.title, subtitle: card.subtitle, band: card.band,
                      palette: echoes.covers[card.key] ?? .placeholder(card.key), song: card.song, score: card.score,
                      accessibility: [card.title, card.label].joined(separator: ", "))
    }

    /// One of Rediscover's picks as a tile on an empty day: how long it has been away over the cover ("7 months
    /// away"), or what was kept for an album written about but never played ("3 notes"); its score as the emblem.
    static func fallbackTile(_ e: RediscoverEntry, index: Int) -> EchoTileModel {
        let title = e.song?.track.title ?? e.album.title
        // How long it has been away; a card written about but never played says what was kept instead.
        let band = e.away.isEmpty ? e.reason : e.away
        return EchoTileModel(id: "f:\(index)", title: title,
                             subtitle: e.song?.track.artist?.nonBlank ?? e.album.artist,
                             band: band, palette: e.album.palette, song: e.song != nil, score: e.score,
                             accessibility: [title, band].filter { !$0.isEmpty }.joined(separator: ", "))
    }

    // MARK: Taps

    /// A writing opens its album on the scrapbook page (a song's note brought into view); an anniversary or a
    /// listened day opens the album; another account's writing opens All Memories.
    private func open(_ key: String, _ echoes: HomeEchoes) {
        guard let card = echoes.copy.all.first(where: { $0.key == key }) else { return }
        homeTap(edit) {
            if let id = card.openable(echoes.activeProfileId) {
                if card.written {
                    if let song = card.songId {
                        ScrapbookFocusRequest.shared.request(songId: song, album: id, openSheet: false)
                    } else {
                        ScrapbookFocusRequest.shared.requestAlbum(id)
                    }
                }
                let album = model.store.album(id.rawId) ?? model.store.albums.first { $0.id == id }
                    ?? MockLibrary.allAlbums.first { $0.id == id }
                    ?? Album(id: id, title: card.albumName, artist: card.artist, year: 0,
                             palette: echoes.covers[card.key] ?? .placeholder(card.key), tracks: [])
                model.open(album)
            } else if card.written {
                model.path.append(.allMemories)
            }
        }
    }
}

extension CoverPalette {
    /// A quiet placeholder cover for [key] (no artwork known).
    static func placeholder(_ key: String) -> CoverPalette { AppleMusicMapping.palette(nil, key: key) }
}

// MARK: - Page dots

/// The pager's dots (Android LyricPageDots): 6 pt, the current one a pill 18 pt wide.
struct EchoesPageDots: View {
    @Environment(\.homeScheme) private var scheme
    var count: Int
    var current: Int

    var body: some View {
        let s = scheme ?? .brand(dark: false)
        HStack(spacing: 6) {
            ForEach(0..<count, id: \.self) { i in
                Capsule()
                    .fill(i == current ? s.onSurfaceVariant : s.outlineVariant)
                    .frame(width: i == current ? 18 : 6, height: 6)
                    .animation(Yoin.spatial, value: current)
            }
        }
        .accessibilityElement()
        .accessibilityLabel(Text("Page \(current + 1) of \(count)"))
    }
}

// MARK: - The big card

/// One written echo as an Activities card: the cover-tinted glass, the cover, the eyebrow and title, the words as a
/// pull quote, the footer and 「打开专辑 ›」 (the card's own tap as a button). A card about another account's album has
/// no button: its tap opens All Memories.
struct EchoBigCard: View {
    enum Form { case stacked, sideBySide, compact }

    @Environment(\.homeScheme) private var scheme
    @Environment(\.colorScheme) private var colorScheme
    var card: EchoCard
    var palette: CoverPalette
    var form: Form
    /// Every card's words: each page keeps the tallest one's lines (up to four), so the pager never jumps.
    var quotes: [String]
    var openable: Bool
    var onTap: () -> Void

    private static let stackedPadding: CGFloat = 20, stackedTile: CGFloat = 132
    private static let sidePadding: CGFloat = 24, sideTile: CGFloat = 172
    private static let compactPadding: CGFloat = 14, gap: CGFloat = 16
    private static let quoteMaxLines = 4, compactQuoteLines = 2

    var body: some View {
        let s = scheme ?? .brand(dark: false)
        Button(action: onTap) {
            content(s)
                .frame(maxWidth: .infinity, maxHeight: form == .compact ? .infinity : nil, alignment: .topLeading)
                .homeGlassCard(palette, scheme: s, shape: RoundedRectangle(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        }
        .buttonStyle(PressScale())
        .accessibilityElement(children: .combine)
        .accessibilityLabel(Text([card.eyebrow, card.title, card.byline, card.words ?? "", card.footer]
            .filter { !$0.isEmpty }.joined(separator: ", ")))
        .accessibilityHint(openable ? Text("Open album") : Text(""))
    }

    private var hasAnyWords: Bool {
        !(card.words ?? "").isEmpty || quotes.contains { !$0.isEmpty }
    }

    @ViewBuilder
    private func content(_ s: CoverScheme) -> some View {
        switch form {
        case .stacked:
            VStack(alignment: .leading, spacing: 16) {
                HStack(alignment: .center, spacing: Self.gap) {
                    cover(Self.stackedTile)
                    heading(s, big: true)
                }
                if hasAnyWords {
                    quote(s, big: true)
                }
                footer(s, compact: false)
            }
            .padding(Self.stackedPadding)
        case .sideBySide:
            HStack(alignment: .top, spacing: Self.gap) {
                cover(Self.sideTile)
                VStack(alignment: .leading, spacing: 0) {
                    heading(s, big: true)
                    if hasAnyWords {
                        quote(s, big: true).padding(.top, 12)
                    }
                    footer(s, compact: false).padding(.top, 16)
                }
            }
            .padding(Self.sidePadding)
        case .compact:
            HStack(alignment: .center, spacing: Self.gap) {
                cover(HomeGrid.unit - Self.compactPadding * 2)
                VStack(alignment: .leading, spacing: 0) {
                    heading(s, big: false)
                    if hasAnyWords {
                        Spacer(minLength: 2)
                        quote(s, big: false)
                    }
                    Spacer(minLength: 2)
                    footer(s, compact: true)
                }
                .frame(maxHeight: .infinity)
            }
            .padding(Self.compactPadding)
        }
    }

    private var onCover: Bool { EchoesInputs.ref(card.albumKey).map { CoverMarks.onCover(provider: $0.provider) } ?? true }

    /// The cover, a score's emblem hanging off its top corner (a Spotify cover: beside the title instead).
    private func cover(_ size: CGFloat) -> some View {
        EntityBackdrop(entity: card.song ? .song : .album, palette: palette, seed: Self.seed(card.key), size: size,
                       stroke: (scheme ?? .brand(dark: false)).primary)
            .overlay(alignment: .topTrailing) {
                if let score = card.score, onCover {
                    ScoreEmblem(score: score, kind: .album, rated: [], palette: palette,
                                size: min(max(size * 0.28, 36), 46), onCover: true)
                        .offset(x: 8, y: -8)
                }
            }
    }

    static func seed(_ key: String) -> Int { key.unicodeScalars.reduce(0) { ($0 &* 31 &+ Int($1.value)) & 0xFFFF } }

    private func heading(_ s: CoverScheme, big: Bool) -> some View {
        HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: big ? 2 : 0) {
                Text(card.eyebrow)
                    .homeType(Tokens.type.labelLarge, .medium)
                    .foregroundStyle(cardInk(palette, dark: colorScheme == .dark))
                if big {
                    // The card's subject scrolls rather than ending in "…" (YOI-71, Android EchoCardHeading).
                    HomeCardTitle(text: card.title, size: 24, lineHeight: 32, font: .gsf(24, .semibold, display: true),
                                  tracking: Tokens.type.titleLarge.letterSpacing.cg, color: s.onSurface)
                    if !card.byline.isEmpty {
                        Text(card.byline).homeType(Tokens.type.bodyLarge).foregroundStyle(s.onSurfaceVariant)
                    }
                } else {
                    (Text(card.title).foregroundStyle(s.onSurface)
                        + Text(card.byline.isEmpty ? "" : "  " + card.byline).font(.gsf(13)).foregroundStyle(s.onSurfaceVariant))
                        .homeType(Tokens.type.titleMedium, .semibold)
                }
            }
            .lineLimit(1)
            .frame(maxWidth: .infinity, alignment: .leading)
            if let score = card.score, !onCover {
                ScoreEmblem(score: score, kind: .album, rated: [], palette: palette, size: big ? 44 : 32)
            }
        }
    }

    /// The words as a pull quote across the card; every page as tall as the longest (up to four lines).
    private func quote(_ s: CoverScheme, big: Bool) -> some View {
        let lines = big ? Self.quoteMaxLines : Self.compactQuoteLines
        func styled(_ t: String) -> some View {
            Text("“\(t)”")
                .homeType(big ? Tokens.type.bodyLarge : Tokens.type.bodyMedium, size: big ? 19 : 14, lineHeight: big ? 28 : 19)
                .lineLimit(lines)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
        }
        return ZStack(alignment: .topLeading) {
            if big { ForEach(Array(quotes.enumerated()), id: \.offset) { _, q in styled(q).hidden() } }
            styled(card.words ?? "").foregroundStyle(s.onSurface)
        }
    }

    /// "Note · 2025" and 「打开专辑 ›」, a tonal pill in the cover's own tone.
    private func footer(_ s: CoverScheme, compact: Bool) -> some View {
        HStack(spacing: 8) {
            Text(card.footer)
                .homeType(Tokens.type.labelLarge)
                .foregroundStyle(s.onSurfaceVariant)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            if openable {
                let tone = cardInk(palette, dark: colorScheme == .dark)
                HStack(spacing: 6) {
                    Text("Open album")
                        .homeType(compact ? Tokens.type.labelLarge : Tokens.type.titleSmall, .semibold)
                    YoinIcon("chevron_right", size: compact ? 16 : 18)
                }
                .foregroundStyle(UIColor(tone).yoinLuminance > 0.45 ? Color.black.opacity(0.86) : Color.white)
                .padding(.leading, compact ? 14 : 18)
                .padding(.trailing, compact ? 10 : 14)
                .frame(minHeight: compact ? 32 : 40)
                .background(tone, in: .capsule)
                .accessibilityHidden(true)
            }
        }
    }
}

extension UIColor {
    /// Relative luminance (sRGB), as Compose's `Color.luminance()`.
    var yoinLuminance: CGFloat {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        getRed(&r, green: &g, blue: &b, alpha: &a)
        func lin(_ c: CGFloat) -> CGFloat { c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }
}

// MARK: - A tile of the row

/// Jump Back In's tile for the row: the label over the cover (the release label's plain style), the cover, the
/// title and one line under it; a score's emblem at the label line's end, hanging into the gap, never on the art.
struct EchoTile: View {
    @Environment(\.homeScheme) private var scheme
    var tile: EchoTileModel
    var size: CGFloat
    var onTap: () -> Void

    private static let labelLine: CGFloat = 18

    var body: some View {
        let s = scheme ?? .brand(dark: false)
        let emblem: CGFloat = 30
        Button(action: onTap) {
            VStack(alignment: .leading, spacing: 0) {
                ReleaseLabel(text: tile.band, scheme: s)
                    .frame(width: size - (tile.score != nil ? emblem - 6 : 0), height: Self.labelLine, alignment: .leading)
                EntityBackdrop(entity: tile.song ? .song : .album, palette: tile.palette, seed: EchoBigCard.seed(tile.id),
                               size: size - Self.labelLine, stroke: s.primary)
                VStack(alignment: .leading, spacing: 0) {
                    let role = Tokens.type.bodySmall
                    HomeCardTitle(text: tile.title, size: role.size.cg, lineHeight: role.lineHeight.cg,
                                  font: .gsf(role.size.cg, .medium), tracking: role.letterSpacing.cg, color: s.onSurface)
                    Text(tile.subtitle)
                        .homeType(Tokens.type.labelSmall)
                        .foregroundStyle(s.onSurfaceVariant)
                }
                .lineLimit(1)
                .padding(.top, 6)
            }
            .frame(width: size, alignment: .leading)
            .overlay(alignment: .topTrailing) {
                if let score = tile.score {
                    ScoreEmblem(score: score, kind: tile.average ? .average : .album, rated: [], palette: tile.palette,
                                size: emblem, onCover: true)
                        .offset(x: 6, y: -10)
                }
            }
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(tile.accessibility))
        .accessibilityAddTraits(.isButton)
    }
}
