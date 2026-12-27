import SwiftUI

/*
 * The photo's results (Android InboxShotPage.kt, → beside 保存): the photo leaves the panel as a print with a white border,
 * the panel closes on its ✕, and under the print is what was found on it, or what is still being looked for.
 */

/// Where the print and the tiles under it lie.
struct InboxShotPlaces: Equatable {
    var print: AddRect
    var tiles: AddRect
    var cover: CGFloat

    static let tileMost: CGFloat = 112
    static let tileGap: CGFloat = 16

    /// [count] tiles, their words [words] high, over (or, on a low window, beside) the ✕ of [places].
    init(places: AddPlaces, space: AddSpace, count: Int, words: CGFloat) {
        let w = places.panel.w
        let x = places.button.right + 8 - w
        let floor = places.button.y - 24
        let n = CGFloat(min(max(count, 1), 3))
        let cover = min(Self.tileMost, (w - 32 - (n - 1) * Self.tileGap) / n)
        let under = floor - cover - words - 28
        let side = min(w - 16, under - space.top - 16)
        self.cover = cover
        if side >= 160 || space.width < 560 {
            let s = max(side, 120)
            let y = under - s
            print = AddRect(x + (w - s) / 2, y, s, s, 6)
            tiles = AddRect(x, y + s + 28, w, cover + words, 0)
            return
        }
        // Low and wide: beside each other, clear of the ✕.
        let s = min(space.floor - space.top - 32, (places.button.x - space.start) * 0.5)
        let right = places.button.x - 16
        let left = max(space.start + 16, right - 24 - s - 320)
        let top = space.top + (space.floor - space.top - s) / 2
        let y = space.top + (space.floor - space.top - cover - words) / 2
        // As far as the ✕'s own edge where they end above it.
        let end = y + cover + words <= places.button.y - 8 ? places.button.right : right
        print = AddRect(left, top, s, s, 6)
        tiles = AddRect(left + s + 24, y, end - left - s - 24, cover + words, 0)
    }
}

/// The print's border against its side.
let inboxPaperEdge: CGFloat = 0.036

/// Where a tile's cover is, for what flies off it.
func inboxTileKey(_ key: String) -> String { "tile:\(key)" }

/// A photo on its paper: [border] is the paper showing round it, a share of its width. [top] 0 … 1: its middle, its top.
struct InboxPrintedPhoto: View {
    var image: UIImage
    var border: CGFloat
    var top: CGFloat = 0

    var body: some View {
        GeometryReader { geo in
            let edge = geo.size.width * border
            let w = max(geo.size.width - 2 * edge, 1), h = max(geo.size.height - 2 * edge, 1)
            let k = max(w / max(image.size.width, 1), h / max(image.size.height, 1))
            let drawn = image.size.height * k
            Image(uiImage: image)
                .resizable()
                .frame(width: image.size.width * k, height: drawn)
                .offset(y: (drawn - h) / 2 * top)
                .frame(width: w, height: h)
                .clipped()
                .offset(x: edge, y: edge)
        }
        .background(.white)
        .accessibilityElement()
        .accessibilityLabel(InboxImageCopy.photo)
    }
}

/// Drawn over the closing panel while its results page is out. [leaving]: the panel closes from here, and the print goes
/// back into the button with it ([taken]: or it is flying to the wall already).
struct InboxShotPage: View {
    var state: AddPanelState
    var shot: InboxShot
    var leaving: Bool
    var taken: Bool
    var row: (InboxHit) -> AddRow.Song
    var onRetry: () -> Void
    @Environment(\.addColors) private var colors
    @ScaledMetric(relativeTo: .footnote) private var words: CGFloat = 48

    var body: some View {
        let now = state.now
        if now.moment.shrunk > 0.001 || shot.page, let rest = state.places, let space = state.space {
            let count = shot.hits.count + (shot.looking ? 1 : 0)
            let places = InboxShotPlaces(places: rest, space: space, count: count, words: words + 12)
            let out = now.moment.shrunk * (1 - 0.3 * now.peek)
            // Closing: the print goes back into the button as the panel does.
            let gone = leaving ? 1 - addUnit(now.moment.open) : 0
            ZStack(alignment: .topLeading) {
                Color.clear
                if !taken { print(rest, places, out, gone) }
                tiles(places, out, gone)
            }
            .environment(\.layoutDirection, .leftToRight)
        }
    }

    private func print(_ rest: AddPlaces, _ places: InboxShotPlaces, _ out: CGFloat, _ gone: CGFloat) -> some View {
        let b = rest.button
        let open = addMix(rest.stage, places.print, out)
        let at = state.facing(gone == 0 ? open : addMix(open, AddRect(b.x + 16, b.y + 16, 32, 32, 8), gone))
        return InboxPrintedPhoto(image: shot.picture.image, border: inboxPaperEdge * addUnit(out))
            .frame(width: max(at.w, 1), height: max(at.h, 1))
            .clipShape(.rect(cornerRadius: max(at.tl, 0)))
            .addFlightStart(state, InboxAddModel.pictureKey)
            .opacity(1 - addRamp(0.7, 0.96, gone))
            .position(x: at.midX, y: at.midY)
    }

    private func tiles(_ places: InboxShotPlaces, _ out: CGFloat, _ gone: CGFloat) -> some View {
        let at = state.facing(places.tiles)
        let count = shot.hits.count + (shot.looking ? 1 : 0)
        return VStack(spacing: 0) {
            ZStack(alignment: .top) {
                ScrollView(.horizontal) {
                    HStack(alignment: .top, spacing: InboxShotPlaces.tileGap) {
                        ForEach(0..<count, id: \.self) { i in
                            InboxShotTile(state: state, row: i < shot.hits.count ? row(shot.hits[i]) : nil, index: i, side: places.cover)
                        }
                    }
                    .padding(.horizontal, 16)
                    // The plus stands out of its cover's corner.
                    .padding(.bottom, 8)
                    .frame(minWidth: at.w)
                    .environment(\.layoutDirection, state.mirrored ? .rightToLeft : .leftToRight)
                }
                .scrollIndicators(.hidden)
                .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
                .scrollClipDisabled()
                if count == 0 { nothing.transition(.opacity.combined(with: .offset(y: 16))) }
            }
            .animation(state.reduced ? nil : Yoin.spatial, value: count == 0)
            if shot.look?.textSent == true, !shot.looking {
                HStack(spacing: 6) {
                    YoinIcon("send", size: 14)
                    Text(InboxImageCopy.privacyCloud).yoinRole(Tokens.type.labelMedium)
                }
                .foregroundStyle(colors.scheme.onSurfaceVariant)
                .padding(.horizontal, 16)
                .padding(.vertical, 4)
            }
        }
        .frame(width: at.w, alignment: .top)
        .opacity(addRamp(0.25, 0.8, out) * (1 - addRamp(0, 0.4, gone)))
        // The covers come up from under the print's foot.
        .offset(x: at.x, y: at.y - (1 - out) * 96 + gone * 24)
        .allowsHitTesting(out > 0.5 && gone == 0)
        .accessibilityHidden(!shot.page)
    }

    private var nothing: some View {
        let label = HStack(spacing: 12) {
            Text(shot.failed ? InboxAddCopy.offline : InboxAddCopy.noSong)
                .yoinRole(Tokens.type.titleSmall)
                .foregroundStyle(colors.scheme.onSurface)
            if shot.failed { YoinIcon("refresh", size: 24).foregroundStyle(colors.scheme.primary) }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        return Group {
            if shot.failed {
                Button {
                    AddHaptics.tick()
                    onRetry()
                } label: { label.contentShape(.capsule) }.buttonStyle(PressScale())
            } else {
                label
            }
        }
    }
}

/// A found song under the print; before it is known, the shape that is looking.
private struct InboxShotTile: View {
    var state: AddPanelState
    var row: AddRow.Song?
    var index: Int
    var side: CGFloat
    @Environment(\.addColors) private var colors
    @State private var loader: CGFloat = 0
    @State private var cover: CGFloat = 0
    @State private var words: CGFloat = 0
    @State private var plus: CGFloat = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            ZStack {
                AddLoader(size: side * 0.5).scaleEffect(max(loader, 0.001)).opacity(loader < 0.01 ? 0 : 1)
                if let row {
                    InboxFoundCover(kind: row.kind, palette: row.palette)
                        .scaleEffect(max(cover, 0.001))
                        .opacity(state.taken == inboxTileKey(row.key) ? 0 : 1)
                        .addFlightStart(state, inboxTileKey(row.key))
                }
            }
            .frame(width: side, height: side)
            .overlay(alignment: .bottomTrailing) {
                if let row { AddPlusKey(title: row.title, added: row.added, shown: plus, onAdd: row.onAdd).offset(x: 8, y: 8) }
            }
            if let row {
                VStack(alignment: .leading, spacing: 0) {
                    Text(row.title).yoinRole(Tokens.type.titleSmall).foregroundStyle(colors.scheme.onSurface).lineLimit(1)
                    if !row.line.isEmpty {
                        Text(row.line).yoinRole(Tokens.type.bodySmall).foregroundStyle(colors.scheme.onSurfaceVariant).lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .opacity(addRamp(0.1, 0.9, words))
                .offset(y: (1 - words) * -12)
                .accessibilityElement(children: .combine)
            }
        }
        .frame(width: side)
        .onChange(of: row == nil, initial: true) { _, seeking in
            @MainActor func go(_ spring: Animation, _ after: Double, _ change: () -> Void) {
                if state.reduced { change() } else { withAnimation(spring.delay(after / LaunchConfig.animationSpeed), change) }
            }
            let turn = Double(index) * 0.09
            go(Yoin.spatialFast, seeking ? 0.2 : turn) { loader = seeking ? 1 : 0 }
            go(Yoin.spatialFast, turn + 0.06) { cover = seeking ? 0 : 1 }
            go(Yoin.spatial, turn + 0.11) { words = seeking ? 0 : 1 }
            go(Yoin.spatialFast, turn + 0.17) { plus = seeking ? 0 : 1 }
        }
    }
}
