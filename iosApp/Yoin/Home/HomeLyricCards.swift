import SwiftUI
import YoinShared

/*
 * Home's Lyric Cards (Android ui/home/HomeLyricHighlight.kt, #180 #189): passages the on-device model picked
 * from the listener's songs, in a pager that keeps them all composed. A tap plays the song from that line.
 * The first time the section can show, an intro card offers the beta (owner 2026-11-08: the model runs only
 * after the opt-in); the listener's own shared or saved lines show whether or not it's on. No title on the
 * feed (#189).
 */
struct HomeLyricCardsSection: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    @Environment(\.homeMargin) private var margin
    var cards: [LyricHighlightRow]
    /// The tip page's demo phone (Tips/TipHomeScenes.swift): made-up cards with their covers, a pager the
    /// demo turns, and nothing played or marked shown.
    var demo: LyricCardsDemo? = nil
    /// Two columns: the cell it lays out in (unit cards on a paging shelf under the title row); nil in one column.
    var cell: HomeCell? = nil
    private let store = LyricHighlightStore.shared
    private let processor = LyricHighlightProcessor.shared
    /// How each card's song has been heard (Android's card kind), worked out once per set of cards.
    @State private var kinds: [String: LyricHighlightSelector.Bucket] = [:]

    var body: some View {
        let s = scheme ?? .brand(dark: false)
        Group {
            if let cell, let units = cell.units { grid(cell, units: units, s) } else { column(s) }
        }
        .onAppear {
            guard demo == nil else { return }
            let now = LyricHighlightProcessor.nowMs
            if let first = cards.first { store.markShown(first.id, at: now) }
        }
        .task(id: cards.map(\.id)) {
            guard demo == nil, let account = model.profiles.active.flatMap(MemoryLedgerSource.account(of:)) else { return }
            kinds = processor.kinds(of: cards, account: account)
        }
    }

    /// On the grid (Android LyricUnitSection): the title row, then whole cards a page, one in a half and two in a
    /// full row, each exactly the box's height under the title row. The intro takes one grid cell and fills it
    /// (its row is one unit then, HomeGrid.shownUnits; iPad round 2: the half beside it had a hole under it).
    @ViewBuilder
    private func grid(_ cell: HomeCell, units: Int, _ s: CoverScheme) -> some View {
        let height = HomeGrid.content(units: min(max(units, 1), 2))
        if demo == nil, !store.introSeen && !store.optedIn {
            VStack(alignment: .leading, spacing: 0) {
                HomeGridTitleRow(HomeSection.lyricHighlight.title)
                intro(s, inCell: true).frame(maxWidth: .infinity, maxHeight: HomeGrid.content(units: 1), alignment: .topLeading)
            }
        } else {
            let perPage = cell.half ? 1 : 2
            let width = HomeGrid.cardWidth(page: cell.width, perPage: perPage)
            // A full row pages too, whole cards (Android pagedFull).
            let paged = HomeCell(density: cell.density, units: cell.units, half: true, height: cell.height)
            HomeGridShelf(title: HomeSection.lyricHighlight.title, cell: paged, cardWidth: width, cards: cards.count, minGap: 14) { _ in
                ForEach(cards) { backdropCard($0, s, units: min(max(units, 1), 2), width: width, height: height) }
            }
        }
    }

    private func column(_ s: CoverScheme) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            if demo == nil, !store.introSeen && !store.optedIn { intro(s) }
            if !cards.isEmpty {
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 12) {
                        ForEach(cards) { card($0, s).containerRelativeFrame(.horizontal) { w, _ in min(w * 0.86, 420) } }
                    }
                    .scrollTargetLayout()
                    .padding(.horizontal, margin)
                }
                .scrollTargetBehavior(.viewAligned)
                .modifier(LyricCardsDemoPager(position: demo?.position))
                .scrollIndicators(.hidden)
                .padding(.horizontal, -margin)
            }
        }
    }

    /// Two-column wide card (YOI-53 option A, Android LyricBackdropCard): full-height square cover at the trailing
    /// edge washed into the card's tint so words read cleanly on any cover, eyebrow at top, large lyric, song at foot.
    private func backdropCard(_ c: LyricHighlightRow, _ s: CoverScheme, units: Int, width: CGFloat, height: CGFloat) -> some View {
        let spec = LyricBackdropSpec.forUnits(units)
        let tint = s.surfaceContainerLow.mix(with: BackdropColors(palette(c)).base, by: 0.14, in: .perceptual)
        let pad = spec.padding
        let textMaxW = max(80, min(0.78 * max(width - 2 * pad, 0), 420))
        let coverStart = max(0, width - height)
        let textEnd = pad + textMaxW
        let stops = LyricBackdropSpec.scrimStops(width: width, coverStart: coverStart, textEnd: textEnd)
        let kind = c.isUserPick ? LyricHighlightSelector.Bucket.user : kinds[c.id]
        let eyebrow = kind.flatMap(Self.label)
        return Button { homeTap(edit) { if let demo { demo.onPlay(c) } else { model.playFromLine(c) } } } label: {
            ZStack(alignment: .leading) {
                tint
                HStack(spacing: 0) {
                    Spacer(minLength: 0)
                    CoverArt(palette: palette(c), cornerRadius: 0)
                        .frame(width: height, height: height)
                        .clipped()
                }
                LinearGradient(
                    stops: stops.map { .init(color: tint.opacity($0.1), location: $0.0) },
                    startPoint: .leading,
                    endPoint: .trailing
                )
                VStack(alignment: .leading, spacing: units <= 1 ? 6 : 10) {
                    if let eyebrow {
                        Text(eyebrow)
                            .homeType(Tokens.type.labelSmall)
                            .foregroundStyle(s.onSurfaceVariant)
                            .lineLimit(1)
                    }
                    Text(LyricCardText.shown(c.text))
                        .font(.gsf(spec.maxSize, .medium))
                        .lineSpacing(spec.maxSize * 0.28)
                        .foregroundStyle(s.onSurface)
                        .multilineTextAlignment(.leading)
                        .lineLimit(spec.maxLines)
                        .minimumScaleFactor(spec.minSize / spec.maxSize)
                        .frame(maxWidth: textMaxW, alignment: .leading)
                    Spacer(minLength: 0)
                    if spec.songOnOneLine {
                        HStack(spacing: 6) {
                            HomeCardTitle(text: c.title, size: Tokens.type.labelLarge.size.cg,
                                          lineHeight: Tokens.type.labelLarge.lineHeight.cg,
                                          font: .gsf(Tokens.type.labelLarge.size.cg, .semibold),
                                          tracking: Tokens.type.labelLarge.letterSpacing.cg, color: s.onSurface)
                            if !c.artist.isEmpty {
                                Text("· \(c.artist)")
                                    .homeType(Tokens.type.labelMedium)
                                    .foregroundStyle(s.onSurfaceVariant)
                                    .lineLimit(1)
                            }
                        }
                        .frame(maxWidth: textMaxW, alignment: .leading)
                    } else {
                        VStack(alignment: .leading, spacing: 1) {
                            HomeCardTitle(text: c.title, size: Tokens.type.labelLarge.size.cg,
                                          lineHeight: Tokens.type.labelLarge.lineHeight.cg,
                                          font: .gsf(Tokens.type.labelLarge.size.cg, .semibold),
                                          tracking: Tokens.type.labelLarge.letterSpacing.cg, color: s.onSurface)
                            if !c.artist.isEmpty {
                                Text(c.artist)
                                    .homeType(Tokens.type.labelMedium)
                                    .foregroundStyle(s.onSurfaceVariant)
                                    .lineLimit(1)
                            }
                        }
                        .frame(maxWidth: textMaxW, alignment: .leading)
                    }
                }
                .padding(pad)
            }
            .frame(width: width, height: height, alignment: .leading)
            .clipShape(.rect(cornerRadius: 28, style: .continuous))
            .contentShape(.rect(cornerRadius: 28))
        }
        .buttonStyle(PressScale())
        .accessibilityHint(Text("Play from this line"))
    }

    /// One column's card (Android LyricHighlightCard): every card in the shelf one height — the passage's box is
    /// always `LyricCardText.maxLines` lines tall (a hidden template sets it, so it follows the type), over the song
    /// row. A longer passage ends in "…". (YOI-144: each card took its passage's height and the shelf took its
    /// height from the first card, so a four-line passage further along was cut through the artist.)
    private func card(_ c: LyricHighlightRow, _ s: CoverScheme) -> some View {
        Button { homeTap(edit) { if let demo { demo.onPlay(c) } else { model.playFromLine(c) } } } label: {
            VStack(alignment: .leading, spacing: LyricCardText.gap) {
                ZStack(alignment: .topLeading) {
                    Text(LyricCardText.template)
                        .homeType(Tokens.type.titleMedium, .medium, size: LyricCardText.size, lineHeight: LyricCardText.lineHeight)
                        .fixedSize(horizontal: false, vertical: true)
                        .hidden()
                        .accessibilityHidden(true)
                    Text(LyricCardText.shown(c.text))
                        .homeType(Tokens.type.titleMedium, .medium, size: LyricCardText.size, lineHeight: LyricCardText.lineHeight)
                        .foregroundStyle(s.onSurface)
                        .multilineTextAlignment(.leading)
                        .lineLimit(LyricCardText.maxLines)
                        .truncationMode(.tail)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                HStack(spacing: 10) {
                    CoverArt(palette: palette(c), cornerRadius: 4).frame(width: 32, height: 32)
                    VStack(alignment: .leading, spacing: 0) {
                        // The song scrolls rather than ending in "…" (YOI-71, Android LyricHighlightCard).
                        HomeCardTitle(text: c.title, size: Tokens.type.labelLarge.size.cg,
                                      lineHeight: Tokens.type.labelLarge.lineHeight.cg,
                                      font: .gsf(Tokens.type.labelLarge.size.cg, .semibold),
                                      tracking: Tokens.type.labelLarge.letterSpacing.cg, color: s.onSurface)
                        Text(c.artist).homeType(Tokens.type.labelMedium).foregroundStyle(s.onSurfaceVariant).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    // How the song has been heard; nothing for a song not heard yet (Android).
                    if let kind = c.isUserPick ? LyricHighlightSelector.Bucket.user : kinds[c.id], let label = Self.label(kind) {
                        Text(label).homeType(Tokens.type.labelSmall).foregroundStyle(s.onSecondaryContainer)
                            .padding(.horizontal, 8).frame(height: 22)
                            .background(s.secondaryContainer, in: .capsule)
                    }
                }
            }
            .padding(LyricCardText.padding)
            .frame(maxWidth: .infinity, alignment: .topLeading)
            .background(s.surfaceContainerLow.mix(with: BackdropColors(palette(c)).base, by: 0.14, in: .perceptual),
                        in: .rect(cornerRadius: 28))
            .contentShape(.rect(cornerRadius: 28))
        }
        .buttonStyle(PressScale())
        .accessibilityHint(Text("Play from this line"))
    }

    /// Android `labelRes`: on repeat, been a while, your pick; a fresh song has none.
    static func label(_ kind: LyricHighlightSelector.Bucket) -> String? {
        switch kind {
        case .heavy: String(localized: "On repeat")
        case .rediscover: String(localized: "Been a while")
        case .user: String(localized: "Your pick")
        case .fresh: nil
        }
    }

    private func palette(_ c: LyricHighlightRow) -> CoverPalette {
        if let demo { return demo.palettes[c.id] ?? MemoryGridView.fallback(c.id) }
        if c.provider == AccountScope.subsonicProvider, let client = model.store.client {
            return SubsonicMapping(client: client).palette(coverId: c.coverKey ?? c.albumId)
        }
        if c.provider == PlexSource.provider, let plex = model.store.plex { return plex.mapping.palette(coverId: c.coverKey) }
        return AppleMusicMapping.palette(c.coverKey.flatMap(URL.init(string:)), key: c.id)
    }

    // MARK: Intro

    /// The beta's first-use offer: compact, phone-wide on a tablet, the model's state folded into one line.
    /// [inCell] (two-column Home): one grid cell, filled, its buttons beside the title so the words keep the rest.
    private func intro(_ s: CoverScheme, inCell: Bool = false) -> some View {
        let status = processor.status ?? processor.checkNow()
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text("Beta").homeType(Tokens.type.labelSmall, .semibold).foregroundStyle(s.onPrimaryContainer)
                    .padding(.horizontal, 7).frame(height: 18).background(s.primaryContainer, in: .capsule)
                Text("You found a beta feature").homeType(Tokens.type.titleSmall, .semibold).foregroundStyle(s.onSurface)
                    .lineLimit(1)
                if inCell {
                    Spacer(minLength: 8)
                    introButtons(status, s)
                }
            }
            Text(LabsCopy.introBody + " " + LabsCopy.introStatus(status))
                .homeType(Tokens.type.bodySmall).foregroundStyle(s.onSurfaceVariant)
                .lineLimit(inCell ? 5 : nil)
                .fixedSize(horizontal: false, vertical: !inCell)
            if !inCell {
                HStack(spacing: 8) {
                    Spacer()
                    introButtons(status, s)
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .frame(maxWidth: inCell ? .infinity : 560, maxHeight: inCell ? .infinity : nil, alignment: .topLeading)
        .background(s.surfaceContainerLow, in: .rect(cornerRadius: 24))
        .transition(.opacity.combined(with: .scale(scale: 0.96)))
    }

    @ViewBuilder
    private func introButtons(_ status: OnDeviceModelStatus, _ s: CoverScheme) -> some View {
        if status == .unsupported {
            introButton(String(localized: "Got it"), prominent: false, scheme: s) {
                withAnimation(Yoin.spatial) { store.introSeen = true }
            }
        } else {
            introButton(String(localized: "Not now"), prominent: false, scheme: s) {
                withAnimation(Yoin.spatial) { store.introSeen = true }
            }
            introButton(String(localized: "Turn on"), prominent: true, scheme: s) {
                withAnimation(Yoin.spatial) { processor.optIn() }
            }
        }
    }

    /// Crisp Material capsule inside the opaque intro card (avoids `.buttonStyle(.glass)` lens blur on cards).
    private func introButton(_ title: String, prominent: Bool, scheme: CoverScheme,
                             action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(prominent ? scheme.onPrimary : scheme.onSecondaryContainer)
                .padding(.horizontal, 14)
                .frame(minHeight: 32)
                .background(prominent ? scheme.primary : scheme.secondaryContainer, in: Capsule())
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
    }
}

/// The one-column lyric card's text and numbers (YOI-144).
enum LyricCardText {
    /// The passage: 19 / 27, at most four lines (Android LyricHighlightCard's "two to four lines").
    static let size: CGFloat = 19
    static let lineHeight: CGFloat = 27
    static let maxLines = 4
    static let padding: CGFloat = 18
    static let gap: CGFloat = 14
    /// What sets the passage's box: `maxLines` lines in the card's type, Latin and CJK (the taller of the two).
    static let template = Array(repeating: "Ag国", count: maxLines).joined(separator: "\n")

    /// The passage as the card shows it: trimmed, with quotation marks left unpaired by where the passage starts or
    /// ends taken out (a pick that starts inside a quote showed only its closing mark; Android shows the words as they
    /// are, without adding marks of its own, so neither side gets one).
    static func shown(_ text: String?) -> String {
        balancedQuotes((text ?? "").trimmingCharacters(in: .whitespacesAndNewlines))
    }

    /// Paired marks (single quotes are left alone: they double as apostrophes).
    private static let pairs: [(open: Character, close: Character)] = [("“", "”"), ("「", "」"), ("『", "』"), ("«", "»")]

    /// `text` without its unpaired quotation marks. Opening and closing marks are matched in order; a straight
    /// `"` is paired with the next one, and when their count is odd the one left over goes: the leading one if the
    /// text opens on it, else the last.
    static func balancedQuotes(_ text: String) -> String {
        var chars = Array(text)
        var drop = Set<Int>()
        for pair in pairs {
            var open: [Int] = []
            for (i, ch) in chars.enumerated() {
                if ch == pair.open { open.append(i) } else if ch == pair.close {
                    if open.isEmpty { drop.insert(i) } else { open.removeLast() }
                }
            }
            drop.formUnion(open)
        }
        let straight = chars.indices.filter { chars[$0] == "\"" }
        if straight.count % 2 == 1, let first = straight.first, let last = straight.last {
            drop.insert(first == 0 ? first : last)
        }
        guard !drop.isEmpty else { return text }
        chars = chars.indices.filter { !drop.contains($0) }.map { chars[$0] }
        // A mark dropped from a line's edge leaves no stray space there.
        return String(chars).split(separator: "\n", omittingEmptySubsequences: false)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .joined(separator: "\n")
    }
}

/// What the tip page's demo phone shows Lyric Cards with.
struct LyricCardsDemo {
    /// Card id → its cover.
    var palettes: [String: CoverPalette]
    /// The card the pager rests on; the demo turns it.
    var position: Binding<String?>
    var onPlay: (LyricHighlightRow) -> Void
}

/// The demo's hand on the pager; the feed's own pager is left as it is.
private struct LyricCardsDemoPager: ViewModifier {
    var position: Binding<String?>?

    func body(content: Content) -> some View {
        // Leading, where a swipe leaves a card (the shelf's view-aligned rest).
        if let position { content.scrollPosition(id: position, anchor: .leading) } else { content }
    }
}

extension AppModel {
    /// Plays a card's song from its line (Android "Play from this line").
    func playFromLine(_ c: LyricHighlightRow) {
        let palette: CoverPalette = store.plex.map { $0.mapping.palette(coverId: c.coverKey) }
            ?? store.client.map { SubsonicMapping(client: $0).palette(coverId: c.coverKey ?? c.albumId) }
            ?? AppleMusicMapping.palette(c.coverKey.flatMap(URL.init(string:)), key: c.id)
        let album = store.albumDetails[c.albumId]
            ?? Album(id: MediaId(provider: c.provider, rawId: c.albumId.isEmpty ? "song:\(c.songId)" : c.albumId),
                     title: c.album, artist: c.artist, year: 0, palette: palette, tracks: [])
        let track = album.tracks.first { $0.id.rawId == c.songId }
            ?? Track(id: MediaId(provider: c.provider, rawId: c.songId), number: 1, title: c.title,
                     durationSec: Int(c.durationMs / 1000), rating: nil)
        // Settings IA v4 (#yoin:485b61d3): tapping a lyric card on Home plays the song from the beginning.
        play([PlaylistEntry(album: album, track: track)], startSec: 0)
    }
}

/// Android `LyricBackdropSpec` / `lyricBackdropScrim` (YOI-53 option A): two-column wide lyric card layout numbers.
struct LyricBackdropSpec: Equatable {
    var padding: CGFloat
    var maxSize: CGFloat
    var minSize: CGFloat
    var maxLines: Int
    var songOnOneLine: Bool

    static let textScrim: Double = 0.90
    static let endScrim: Double = 0.30

    static func forUnits(_ units: Int) -> LyricBackdropSpec {
        if units <= 1 {
            LyricBackdropSpec(padding: 16, maxSize: 20, minSize: 15, maxLines: 3, songOnOneLine: true)
        } else {
            LyricBackdropSpec(padding: 24, maxSize: 28, minSize: 18, maxLines: 6, songOnOneLine: false)
        }
    }

    static func scrimStops(width: CGFloat, coverStart: CGFloat, textEnd: CGFloat) -> [(CGFloat, Double)] {
        guard width > 0 else { return [(0, 1), (1, 1)] }
        let text = min(max(textEnd / width, 0), 1)
        let cover = min(max(coverStart / width, 0), 1)
        if cover >= text {
            return [(0, 1), (cover, 1), (1, endScrim)]
        }
        return [(0, 1), (cover, 1), (text, textScrim), (1, endScrim)]
    }
}
