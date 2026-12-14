import SwiftUI

/// How All Memories uses its units on two-column Home (Android MemoryUnitLayout, YOI-53): a full row puts the wall
/// on the leading 38 % with rated albums beside it; a half column puts the wall in unit 1 and rated albums below.
struct MemoryUnitLayout: Equatable {
    var side: Bool
    var wallUnits: Int
    var albumRows: Int

    static func forCell(half: Bool, units: Int) -> MemoryUnitLayout {
        let n = max(units, 1)
        return half ? MemoryUnitLayout(side: false, wallUnits: 1, albumRows: n - 1)
                    : MemoryUnitLayout(side: true, wallUnits: n, albumRows: n)
    }
}

/// The account's rated albums, newest first, each once, with its latest score (Android memoryRatedAlbums).
func memoryRatedAlbums(entries: [LedgerEntry], activeAccount: LedgerAccount?) -> [(album: LedgerAlbum, score: Double)] {
    var seen = Set<String>()
    return entries
        .filter { $0.kind == .albumRating && $0.album != nil && $0.score != nil }
        .filter { activeAccount == nil || $0.account == activeAccount }
        .sorted { $0.at > $1.at }
        .compactMap { entry -> (LedgerAlbum, Double)? in
            guard let album = entry.album, let score = entry.score, seen.insert(album.key).inserted else { return nil }
            return (album, score)
        }
}

/// Home's Memories grid (Android ui/home/HomeMemoryLedger.kt, #186 "B3" & YOI-53): how much you've written, the
/// calendar wall, and on two-column Home the rated albums beside or under it. A tap opens All Memories.
struct HomeMemoryLedgerSection: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    var state: LedgerState
    /// In place of opening All Memories (the tip page's demo phone).
    var onOpen: (() -> Void)? = nil
    /// Two columns: the cell it lays out in (wall + rated albums); nil in one column.
    var cell: HomeCell? = nil

    private static let wallSideShare: CGFloat = 0.38
    private static let sideGap: CGFloat = 24

    var body: some View {
        let s = scheme ?? .brand(dark: false)
        if let cell, let units = cell.units {
            gridBody(cell: cell, units: units, s: s)
        } else {
            singleColumnBody(s: s)
        }
    }

    private func singleColumnBody(s: CoverScheme) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HomeSectionTitle(HomeSection.memoryGrid.title)
            wallCard(s: s, maxWidth: 560, maxHeight: nil)
        }
        // The card stays phone-wide; the section keeps to the feed's leading edge like the others.
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func gridBody(cell: HomeCell, units: Int, s: CoverScheme) -> some View {
        let plan = MemoryUnitLayout.forCell(half: cell.half, units: units)
        let rated = memoryRatedAlbums(entries: state.entries, activeAccount: state.activeAccount)
        let wallHeight = HomeGrid.content(units: plan.wallUnits)
        let width = cell.width
        let wallWidth = plan.side ? (width * Self.wallSideShare) : width
        let albumsWidth = plan.side ? max(0, width - wallWidth - Self.sideGap) : width
        return VStack(alignment: .leading, spacing: 0) {
            HomeGridTitleRow(HomeSection.memoryGrid.title)
            if plan.side && !rated.isEmpty {
                HStack(alignment: .top, spacing: Self.sideGap) {
                    wallCard(s: s, maxWidth: wallWidth, maxHeight: wallHeight)
                        .frame(width: wallWidth, height: wallHeight, alignment: .topLeading)
                    ratedAlbumsGrid(rated: rated, width: albumsWidth, rows: plan.albumRows, s: s)
                        .frame(width: albumsWidth, alignment: .topLeading)
                }
            } else if !plan.side && plan.albumRows > 0 && !rated.isEmpty {
                VStack(alignment: .leading, spacing: HomeGrid.gap) {
                    wallCard(s: s, maxWidth: wallWidth, maxHeight: wallHeight)
                        .frame(width: wallWidth, height: wallHeight, alignment: .topLeading)
                    ratedAlbumsGrid(rated: rated, width: albumsWidth, rows: plan.albumRows, s: s)
                        .frame(width: albumsWidth, alignment: .topLeading)
                }
            } else {
                wallCard(s: s, maxWidth: .infinity, maxHeight: HomeGrid.content(units: units))
                    .frame(maxWidth: .infinity, maxHeight: HomeGrid.content(units: units), alignment: .topLeading)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func wallCard(s: CoverScheme, maxWidth: CGFloat?, maxHeight: CGFloat?) -> some View {
        Button { homeTap(edit) { if let onOpen { onOpen() } else { model.path.append(.allMemories) } } } label: {
            VStack(alignment: .leading, spacing: 12) {
                // What you wrote leads; with only scores so far, the scores.
                let wrote = state.stats.writings > 0
                let count = wrote ? state.stats.writings : state.entries.count
                HStack(alignment: .lastTextBaseline, spacing: 6) {
                    Text(count.formatted())
                        .homeType(Tokens.type.titleLarge, .semibold, size: 24)
                        .foregroundStyle(s.onSurface)
                        .contentTransition(.numericText())
                    Text(wrote ? "memories written" : "scores")
                        .homeType(Tokens.type.labelMedium)
                        .foregroundStyle(s.onSurfaceVariant)
                }
                MemoryGridView(grid: state.grid, covers: state.covers, placement: .home,
                               faint: s.onSurface.opacity(0.07), outline: s.primary, label: s.onSurfaceVariant)
                    .allowsHitTesting(false)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: maxWidth, maxHeight: maxHeight, alignment: .topLeading)
            .background(s.surfaceContainerLow, in: .rect(cornerRadius: 28))
            .contentShape(.rect(cornerRadius: 28))
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(Text("Open All Memories"))
    }

    @ViewBuilder
    private func ratedAlbumsGrid(rated: [(album: LedgerAlbum, score: Double)], width: CGFloat, rows: Int,
                                 s: CoverScheme) -> some View {
        let columns = HomeGrid.columns(width: width)
        let shown = Array(rated.prefix(columns * rows))
        let slots = HomeGrid.pack(spans: Array(repeating: 1, count: shown.count), columns: columns, rows: rows)
        HomeGridCellsLayout(slots: slots, columns: columns, gap: HomeGrid.columnGap, rowHeight: HomeGrid.unit,
                            rowGap: HomeGrid.gap) {
            ForEach(slots, id: \.index) { slot in
                let item = shown[slot.index]
                ratedAlbumTile(album: item.album, score: item.score, s: s)
            }
        }
    }

    private func ratedAlbumTile(album: LedgerAlbum, score: Double, s: CoverScheme) -> some View {
        let palette = state.covers[album.key] ?? MemoryGridView.fallback(album.key)
        let scoreText = String(format: "%.1f", score)
        return Button {
            homeTap(edit) {
                if let onOpen {
                    onOpen()
                } else {
                    let resolved = model.store.albumDetails[album.albumId]
                        ?? Album(id: MediaId(provider: album.account.provider, rawId: album.albumId),
                                 title: album.name, artist: album.artist, year: 0, palette: palette, tracks: [])
                    ScrapbookFocusRequest.shared.requestAlbum(resolved.id)
                    model.open(resolved)
                }
            }
        } label: {
            VStack(alignment: .leading, spacing: 4) {
                CoverArt(palette: palette, cornerRadius: Tokens.shape.COVER.cg)
                    .frame(width: HomeGrid.cover, height: HomeGrid.cover)
                HomeCardTitle(text: album.name, size: Tokens.type.labelLarge.size.cg,
                              lineHeight: Tokens.type.labelLarge.lineHeight.cg,
                              font: .gsf(Tokens.type.labelLarge.size.cg, .medium),
                              tracking: Tokens.type.labelLarge.letterSpacing.cg, color: s.onSurface)
                HStack(spacing: 4) {
                    Text(scoreText)
                        .homeType(Tokens.type.labelSmall, .semibold)
                        .foregroundStyle(s.primary)
                    if !album.artist.isEmpty {
                        Text("· \(album.artist)")
                            .homeType(Tokens.type.labelSmall)
                            .foregroundStyle(s.onSurfaceVariant)
                            .lineLimit(1)
                    }
                }
            }
            .frame(width: HomeGrid.cover, height: HomeGrid.unit, alignment: .topLeading)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(Text("\(album.name), \(scoreText)"))
    }
}
