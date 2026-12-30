import SwiftUI
import YoinShared

/*
 * What a playlist's page is made of (Android InboxPlaylistPieces.kt): the opened card's own language (its cover to the
 * edge, on the cover's colour, with its keys), the songs as slabs under it, and the ones no account's search was sure
 * of as prints, like the pictures on the wall.
 */

/// The playlist as a card: its cover to the edge, its name, how much of it was found, and what can be done with it.
struct InboxPlaylistHead: View {
    var page: InboxPlaylistPageUI
    var palette: CoverPalette
    /// The cover over the words, as wide as the card, where there is height for it.
    var tall: Bool
    var scheme: CoverScheme
    var saving: Bool
    var saved: Bool
    var handoff: InboxTitleHandoff?
    var onPlay: () -> Void
    /// Nil where the account takes no playlists.
    var onSave: (() -> Void)?
    var onContinue: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let ground = InboxGround(palette, kind: .playlist, scheme: scheme, dark: colorScheme == .dark)
        VStack(alignment: .leading, spacing: 0) {
            // Letters this large need the whole width.
            if tall || typeSize.isAccessibilitySize {
                Color.clear
                    .aspectRatio(tall ? 1 : 1.6, contentMode: .fit)
                    .overlay { cover }
                    .clipped()
                words(ground).padding(.horizontal, 24).padding(.top, 20)
            } else {
                HStack(spacing: 0) {
                    cover.frame(width: 136).frame(minHeight: 136, maxHeight: .infinity).clipped()
                    words(ground)
                        .padding(.horizontal, 20)
                        .padding(.vertical, 12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            found(ground)
            keys(ground)
        }
        .background(ground.color)
        .clipShape(.rect(cornerRadius: InboxCardPlaces.corner, style: .continuous))
        .animation(Yoin.effects, value: ground.color)
    }

    private var cover: some View {
        CoverArt(palette: palette, cornerRadius: 0, maxPixel: tall ? 1_024 : 420).scaledToFill().accessibilityHidden(true)
    }

    private func words(_ ground: InboxGround) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(page.entry.title)
                .yoinRole(Tokens.type.headlineSmall)
                .foregroundStyle(ground.ink)
                .lineLimit(typeSize.isAccessibilitySize ? 4 : 2)
                .fixedSize(horizontal: false, vertical: true)
                .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { handoff?.at($0) }
                .accessibilityAddTraits(.isHeader)
            let from = [page.playlist.linkService?.displayName, page.playlist.owner].compactMap { $0 }.filter { !$0.isEmpty }
            if !from.isEmpty {
                Text(from.joined(separator: " · "))
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(ground.ink.mix(with: ground.color, by: 0.2, in: .device))
                    .lineLimit(1)
            }
        }
    }

    /// How much of the list the account has: a mark for each song, tall once it is found, and the count in words.
    @ViewBuilder
    private func found(_ ground: InboxGround) -> some View {
        let strip = page.strip
        if !strip.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                let count = page.active.map { InboxPlaylistCopy.matchingCount($0.done, $0.total) }
                    ?? InboxPlaylistCopy.foundCount(page.found.count, strip.count)
                InboxPlaylistStrip(levels: strip, ink: ground.ink)
                Text(count)
                    .yoinRole(Tokens.type.labelLarge)
                    .monospacedDigit()
                    .foregroundStyle(ground.ink)
                    .contentTransition(.opacity)
                    .animation(Yoin.effects, value: count)
                    .padding(.top, 8)
                    .accessibilityIdentifier("inboxPlaylistCount")
                if page.continues {
                    Button {
                        UISelectionFeedbackGenerator().selectionChanged()
                        onContinue()
                    } label: {
                        Text(InboxPlaylistCopy.continueMatch(page.remaining))
                            .yoinRole(Tokens.type.labelLarge)
                            .foregroundStyle(ground.ink)
                            .padding(.horizontal, 20)
                            .frame(minHeight: 48)
                            .background(ground.color.mix(with: ground.ink, by: 0.16, in: .device), in: .capsule)
                    }
                    .buttonStyle(PressScale())
                    .padding(.top, 12)
                    .transition(.opacity)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 24)
            .padding(.top, 16)
            .padding(.bottom, 8)
        }
    }

    private func keys(_ ground: InboxGround) -> some View {
        let some = !page.found.isEmpty
        return HStack(spacing: InboxCardPlaces.gap) {
            Button {
                UINotificationFeedbackGenerator().notificationOccurred(.success)
                onPlay()
            } label: {
                YoinIcon("play_filled", size: 28)
                    .foregroundStyle(ground.color)
                    .frame(maxWidth: .infinity)
                    .frame(height: InboxCardPlaces.key)
            }
            .buttonStyle(InboxKeyPress(fill: ground.ink, first: true, last: onSave == nil))
            .disabled(!some)
            .opacity(some ? 1 : 0.4)
            .accessibilityLabel(InboxPlaylistCopy.playAll)
            .accessibilityIdentifier("inboxPlaylistPlay")
            if let onSave {
                Button {
                    UINotificationFeedbackGenerator().notificationOccurred(.success)
                    onSave()
                } label: {
                    ZStack {
                        if saving {
                            AboutMorphIndicator(color: ground.ink, size: 28).transition(.opacity)
                        } else {
                            InboxTurningIcon(name: saved ? "library_added" : "library_add", tint: ground.ink).transition(.opacity)
                        }
                    }
                    .animation(Yoin.effects, value: saving)
                    .frame(width: 80, height: InboxCardPlaces.key)
                }
                .buttonStyle(InboxKeyPress(fill: ground.color.mix(with: ground.ink, by: 0.16, in: .device), first: false, last: true))
                .disabled(!some || saving || saved)
                .opacity(some ? 1 : 0.4)
                .accessibilityLabel(saved ? InboxCopy.addedToLibrary : InboxPlaylistCopy.save)
                .accessibilityIdentifier("inboxPlaylistSave")
            }
        }
        .animation(Yoin.effects, value: some)
        .padding(InboxCardPlaces.inset)
    }
}

/// [levels] side by side, in the playlist's order; more songs than there is room for share a mark.
struct InboxPlaylistStrip: View {
    var levels: [CGFloat]
    var ink: Color

    @State private var way = Glide(1)
    @State private var from: [CGFloat] = []
    @State private var to: [CGFloat] = []

    static let gap: CGFloat = 3
    static let least: CGFloat = 3
    static let low: CGFloat = 6

    /// Which songs each of the marks stands for in a strip this [width] wide.
    static func marks(_ count: Int, width: CGFloat) -> [Range<Int>] {
        let most = max(1, Int((width + gap) / (least + gap)))
        let marks = min(count, most)
        return (0..<marks).map { mark in
            let first = mark * count / marks
            return first..<max(first + 1, (mark + 1) * count / marks)
        }
    }

    var body: some View {
        let t = way.value
        let goal = to.isEmpty ? levels : to
        Canvas { context, size in
            let marks = Self.marks(goal.count, width: size.width)
            guard !marks.isEmpty else { return }
            let wide = (size.width - CGFloat(marks.count - 1) * Self.gap) / CGFloat(marks.count)
            for (i, songs) in marks.enumerated() {
                let level = songs.reduce(CGFloat(0)) { $0 + Self.level(from, goal, $1, t) } / CGFloat(songs.count)
                let tall = min(size.height, max(2, Self.low + (size.height - Self.low) * level))
                let mark = CGRect(x: CGFloat(i) * (wide + Self.gap), y: (size.height - tall) / 2, width: wide, height: tall)
                context.fill(Path(roundedRect: mark, cornerRadius: min(wide / 2, 6)),
                             with: .color(ink.opacity(min(1, max(0, 0.28 + 0.72 * level)))))
            }
        }
        .frame(height: 28)
        .flipsForRightToLeftLayoutDirection(true)
        .accessibilityHidden(true)
        .onAppear { if to.isEmpty { from = levels; to = levels } }
        .onChange(of: levels) { _, next in
            guard next != to else { return }
            // From where the marks stand now, not from where they were going.
            from = next.indices.map { Self.level(from, to, $0, way.glimpse) }
            to = next
            way.snap(0)
            way.go(1, InboxSprings.now.place)
        }
    }

    private static func level(_ from: [CGFloat], _ to: [CGFloat], _ i: Int, _ t: CGFloat) -> CGFloat {
        let goal = to.indices.contains(i) ? to[i] : 0
        let was = from.indices.contains(i) ? from[i] : goal
        return was + (goal - was) * t
    }
}

/// The accounts to look at the list in, each its emblem; the one looked at says its name.
struct InboxPlaylistAccounts: View {
    var accounts: [InboxAccount]
    var selected: String?
    var scheme: CoverScheme
    var edge: CGFloat
    var onSelect: (String) -> Void

    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 4) {
                ForEach(accounts) { account in
                    let on = account.id == selected
                    Button {
                        if !on { UISelectionFeedbackGenerator().selectionChanged() }
                        onSelect(account.id)
                    } label: {
                        HStack(spacing: 0) {
                            InboxAccountEmblem(profileId: account.id, provider: account.provider, ink: scheme.onSurface,
                                               ground: scheme.surface, size: 40)
                            if on {
                                Text(account.name)
                                    .yoinRole(Tokens.type.labelLarge)
                                    .foregroundStyle(scheme.onSecondaryContainer)
                                    .lineLimit(1)
                                    .fixedSize()
                                    .padding(.leading, 10)
                                    .padding(.trailing, 14)
                                    .transition(.opacity)
                            }
                        }
                        .padding(6)
                        .background(scheme.secondaryContainer.opacity(on ? 1 : 0), in: .capsule)
                        .clipShape(.capsule)
                        .contentShape(.capsule)
                    }
                    .buttonStyle(PressScale())
                    .accessibilityLabel(account.name)
                    .accessibilityAddTraits(on ? .isSelected : [])
                    .accessibilityIdentifier("inboxPlaylistAccount-\(account.id)")
                }
            }
            .padding(.horizontal, edge)
        }
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
    }
}

/// The songs not found for sure, each a print: a tap looks for it, its key takes the song that may be the one.
struct InboxPlaylistMissing: View {
    var rows: [InboxPlaylistPageUI.Missing]
    var scheme: CoverScheme
    var palette: (InboxPlaylistTrackMatch) -> CoverPalette
    var onSearch: (InboxPlaylistPageUI.Missing) -> Void
    var onTake: (InboxPlaylistPageUI.Missing) -> Void
    var onRemove: (InboxPlaylistPageUI.Missing) -> Void

    var body: some View {
        ScrollView(.horizontal) {
            LazyHStack(alignment: .top, spacing: 12) {
                ForEach(rows) { row in
                    InboxMatchPrint(title: row.title, line: row.artist,
                                    candidate: row.candidate.map { .init(title: $0.title ?? "", artist: $0.artist ?? "", palette: palette($0)) },
                                    seed: row.position, value: InboxWallCopy.none, hint: InboxPlaylistCopy.replace, id: "\(row.position)",
                                    scheme: scheme, onSearch: { onSearch(row) }, onTake: { onTake(row) }, onRemove: { onRemove(row) })
                        .transition(.scale(scale: 0.6).combined(with: .opacity))
                }
            }
            .padding(.horizontal, InboxPlaylistPage.edge)
            .padding(.vertical, 8)
            .animation(Yoin.spatial, value: rows)
        }
        .scrollIndicators(.hidden)
        // The leaning corners reach past the row's own bounds.
        .scrollClipDisabled()
        .accessibilityIdentifier("inboxPlaylistMissing")
    }
}

/// A song that wasn't found for sure, as a print: its cover (or a search glyph), its words, and on them the key that takes
/// the song it may be. An Inbox picture's page pins its own up the same way.
struct InboxMatchPrint: View {
    struct Candidate: Hashable {
        var title: String
        var artist: String
        var palette: CoverPalette
    }

    var title: String
    var line: String
    var candidate: Candidate?
    /// Which way it leans, and how much.
    var seed: Int
    var titleLines = 1
    var value: String
    var hint: String
    var id: String
    var scheme: CoverScheme
    var onSearch: () -> Void
    var onTake: () -> Void
    var onRemove: () -> Void

    @ScaledMetric(relativeTo: .body) private var grown: CGFloat = InboxMatchPrint.width
    private var width: CGFloat { Self.width(grown) }
    static let width: CGFloat = 156
    static func width(_ grown: CGFloat) -> CGFloat { min(grown, 260) }
    static let paper: CGFloat = 6

    private var lean: Double { (1.4 + Double(seed % 3) * 0.3) * ((seed * 31 + title.count) % 2 == 0 ? 1 : -1) }

    var body: some View {
        let ink = InboxGround.ink(on: .white)
        let side = width - 2 * Self.paper
        Button {
            UISelectionFeedbackGenerator().selectionChanged()
            onSearch()
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                Group {
                    if let candidate {
                        CoverArt(palette: candidate.palette, cornerRadius: 0, maxPixel: 480)
                    } else {
                        YoinIcon("search", size: 40)
                            .foregroundStyle(scheme.onSecondaryContainer)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .background(scheme.secondaryContainer)
                    }
                }
                .frame(width: side, height: side)
                .clipped()
                Text(title)
                    .yoinRole(Tokens.type.titleSmall)
                    .foregroundStyle(ink)
                    .lineLimit(titleLines, reservesSpace: titleLines > 1)
                    .padding(.top, 8)
                // An empty line keeps the prints one height.
                Text(line.isEmpty ? " " : line)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(ink.mix(with: .white, by: 0.3, in: .device))
                    .lineLimit(1)
                    .padding(.bottom, 6)
            }
            .frame(width: side, alignment: .leading)
            .padding(Self.paper)
            .background(.white, in: .rect(cornerRadius: InboxPictureSpot.printCorner, style: .continuous))
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel([title, line == value ? "" : line].filter { !$0.isEmpty }.joined(separator: ", "))
        .accessibilityValue(value)
        .accessibilityHint(hint)
        .accessibilityIdentifier("inboxMissing-\(id)")
        .overlay(alignment: .topTrailing) { remove(ink).padding(Self.paper) }
        .overlay(alignment: .top) {
            if let candidate {
                take(candidate)
                    .frame(width: side, height: side, alignment: .bottom)
                    .padding(.top, Self.paper)
            }
        }
        .rotationEffect(.degrees(lean))
    }

    /// The check and the name of the song that may be the one meant.
    private func take(_ candidate: Candidate) -> some View {
        Button {
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            onTake()
        } label: {
            HStack(spacing: 4) {
                YoinIcon("check", size: 20)
                Text(candidate.title).yoinRole(Tokens.type.labelLarge).lineLimit(1)
                Spacer(minLength: 0)
            }
            .foregroundStyle(scheme.onPrimary)
            .padding(.leading, 8)
            .padding(.trailing, 12)
            .frame(minHeight: 36)
            .background(scheme.primary, in: .capsule)
            .padding(6)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel([candidate.title, candidate.artist].filter { !$0.isEmpty }.joined(separator: ", "))
        .accessibilityHint(InboxPlaylistCopy.take)
        .accessibilityIdentifier("inboxTake-\(id)")
    }

    private func remove(_ ink: Color) -> some View {
        Button {
            UISelectionFeedbackGenerator().selectionChanged()
            onRemove()
        } label: {
            YoinIcon("close", size: 16)
                .foregroundStyle(ink)
                .frame(width: 28, height: 28)
                .background(.white, in: .circle)
                .padding(6)
                .frame(width: 48, height: 48, alignment: .topTrailing)
                .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(InboxPlaylistCopy.remove)
        .accessibilityIdentifier("inboxRemove-\(id)")
    }
}

/// A song's slab: round at the list's ends, nearly square between its rows. As it came while it is looked for; found,
/// a tap plays the list from it, and a pull to the start puts it in that account's library, as on the wall: it stays
/// in the playlist, marked.
struct InboxPlaylistSong: View {
    var slab: InboxPlaylistPageUI.Slab
    var first: Bool
    var last: Bool
    var scheme: CoverScheme
    var palette: CoverPalette?
    var added: Bool
    var swipe: SwipePull
    var onPlay: () -> Void
    /// Nil where the account's library takes no songs.
    var onAdd: (() -> Void)?

    static let round: CGFloat = 24
    static let square: CGFloat = 6
    static let cover: CGFloat = 64

    var body: some View {
        SwipePillFrame(swipe: swipe, toStart: SwipePillAction(look: .addToLibrary(scheme), enabled: onAdd != nil && slab.match != nil && !added,
                                                              ends: .returns, commit: { onAdd?() })) {
            Button {
                UISelectionFeedbackGenerator().selectionChanged()
                onPlay()
            } label: { face }
                .buttonStyle(.plain).pointerHighlight()
                .disabled(slab.match == nil)
                .accessibilityElement(children: .combine)
                .accessibilityValue(added ? InboxCopy.inLibrary : "")
                .accessibilityIdentifier("inboxSong-\(slab.id)")
        }
    }

    private var face: some View {
        HStack(spacing: 0) {
            ZStack {
                if let palette {
                    CoverArt(palette: palette, cornerRadius: 0, maxPixel: 200).transition(.opacity)
                } else {
                    // Its cover is still to come.
                    YoinIcon("music_note", size: 24)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(scheme.surfaceContainerHighest)
                        .transition(.opacity)
                }
            }
            .frame(width: Self.cover)
            .frame(minHeight: Self.cover, maxHeight: .infinity)
            .clipped()
            VStack(alignment: .leading, spacing: 0) {
                Text(slab.title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(scheme.onSurface)
                if !slab.line.isEmpty {
                    Text(slab.line).yoinRole(Tokens.type.bodyMedium).foregroundStyle(scheme.onSurfaceVariant)
                }
            }
            .lineLimit(1)
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            if added {
                YoinIcon("library_added", size: 24)
                    .foregroundStyle(scheme.primary)
                    .padding(.trailing, 20)
                    .transition(.scale(scale: 0.01).combined(with: .opacity))
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .background(scheme.surfaceContainerHigh)
        .clipShape(shape)
        .contentShape(shape)
        .animation(Yoin.effects, value: palette == nil)
    }

    private var shape: UnevenRoundedRectangle {
        UnevenRoundedRectangle(topLeadingRadius: first ? Self.round : Self.square, bottomLeadingRadius: last ? Self.round : Self.square,
                               bottomTrailingRadius: last ? Self.round : Self.square, topTrailingRadius: first ? Self.round : Self.square,
                               style: .continuous)
    }
}
