import ImageIO
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/*
 * The Inbox as a scrapbook (YOI-97; Android ui/inbox/InboxScrapbook.kt): the drop area on top, then each day under
 * its header, newest first, its pieces in lanes (two on a phone, more on a wide window), each dropped into the
 * shortest. A screenshot or photo is a piece of paper taped down, leaning a little, its found songs stuck on the
 * corner; a song, album or link is a sticker (its cover and a small label). Opened, an entry spans the lanes as its
 * full row, one at a time.
 */

/// One day of the scrapbook: [key] its first moment (local), [rows] newest first.
struct InboxDay: Identifiable, Hashable {
    var key: Date
    var rows: [InboxRowUI]
    var id: Date { key }
}

enum InboxDays {
    /// [rows] (newest first) by the day they were listed, in [calendar]'s zone (Android inboxDays).
    static func group(_ rows: [InboxRowUI], calendar: Calendar = .current) -> [InboxDay] {
        var days: [InboxDay] = []
        for row in rows {
            let day = calendar.startOfDay(for: Date(timeIntervalSince1970: TimeInterval(row.entry.listedAt) / 1000))
            if let i = days.firstIndex(where: { $0.key == day }) {
                days[i].rows.append(row)
            } else {
                days.append(InboxDay(key: day, rows: [row]))
            }
        }
        return days
    }

    /// 今天, 昨天, else the date as the locale writes it short ("12月14日", "Dec 14"; the year when not this one).
    static func label(_ day: Date, now: Date, calendar: Calendar = .current) -> String {
        let today = calendar.startOfDay(for: now)
        if day == today { return InboxImageCopy.today }
        if let yesterday = calendar.date(byAdding: .day, value: -1, to: today), day == yesterday {
            return InboxImageCopy.yesterday
        }
        let sameYear = calendar.component(.year, from: day) == calendar.component(.year, from: now)
        return sameYear ? day.formatted(.dateTime.month(.abbreviated).day())
            : day.formatted(.dateTime.year().month(.abbreviated).day())
    }
}

/// How a piece leans and sits (Android scrapLean): a small tilt either way, by its id, and whether it is taped.
struct ScrapLean: Hashable {
    var tilt: Double
    var tape: Bool

    init(_ id: String) {
        // A stable hash (Swift's own is seeded per launch): the same piece leans the same way every time.
        var h: UInt32 = 2_166_136_261
        for b in id.utf8 { h = (h ^ UInt32(b)) &* 16_777_619 }
        tilt = Double(Int(h % 7) - 3) * 0.55
        tape = (h / 31) % 3 != 0
    }
}

/// 什么都可以丢进来 (Android InboxDropArea): the dashed area on top of the Inbox, in place of the old "+". 粘贴 takes
/// what the clipboard holds (a picture, else a link or text, into the sheet's paste), 选图片 the photo picker,
/// 听歌识曲 the sheet's listen, 更多方式 the whole sheet.
struct InboxDropArea: View {
    var scheme: CoverScheme
    var onPaste: () -> Void
    var onPicked: ([Data]) -> Void
    var onListen: (() -> Void)?
    var onMore: () -> Void

    @State private var picking = false
    @State private var tapCount = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(InboxImageCopy.dropTitle).yoinRole(Tokens.type.titleMedium).foregroundStyle(scheme.onSurface)
            Text(InboxImageCopy.dropBody)
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 2)
            InboxFlow(spacing: 8) {
                pill("copy", InboxImageCopy.dropPaste, primary: true, action: onPaste)
                pill("image", InboxImageCopy.dropPick) { picking = true }
                if let onListen { pill("mic", InboxImageCopy.dropListen, action: onListen) }
                pill("add", InboxImageCopy.dropMore, action: onMore)
            }
            .padding(.top, 12)
        }
        .padding(.horizontal, 18)
        .padding(.vertical, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay {
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .strokeBorder(scheme.outline.opacity(0.7), style: StrokeStyle(lineWidth: 1.5, dash: [8, 6]))
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .sensoryFeedback(.selection, trigger: tapCount)
        .inboxPhotoPicker(isPresented: $picking, onPicked: onPicked)
    }

    private func pill(_ icon: String, _ label: String, primary: Bool = false, action: @escaping () -> Void) -> some View {
        Button {
            tapCount += 1
            action()
        } label: {
            HStack(spacing: 8) {
                YoinIcon(icon, size: 18)
                Text(label).yoinRole(Tokens.type.labelLarge).lineLimit(1)
            }
            .foregroundStyle(primary ? scheme.onPrimary : scheme.onSecondaryContainer)
            .padding(.horizontal, 16)
            .frame(height: 40)
            .background(primary ? scheme.primary : scheme.secondaryContainer, in: .capsule)
            .frame(minHeight: 48)
            .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
    }
}

/// Lines of chips that wrap (Android FlowRow).
struct InboxFlow: Layout {
    var spacing: CGFloat = 8
    var lineSpacing: CGFloat = 0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let rows = arrange(subviews, width: width)
        let height = rows.map(\.height).reduce(0, +) + CGFloat(max(0, rows.count - 1)) * lineSpacing
        let used = rows.map(\.width).max() ?? 0
        return CGSize(width: proposal.width ?? used, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(subviews, width: bounds.width) {
            var x = bounds.minX
            for i in row.items {
                let size = subviews[i].sizeThatFits(.unspecified)
                subviews[i].place(at: CGPoint(x: x, y: y + (row.height - size.height) / 2), proposal: .unspecified)
                x += size.width + spacing
            }
            y += row.height + lineSpacing
        }
    }

    private struct Row { var items: [Int] = []; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> [Row] {
        var rows: [Row] = [Row()]
        for (i, view) in subviews.enumerated() {
            let size = view.sizeThatFits(.unspecified)
            let next = rows[rows.count - 1].items.isEmpty ? size.width : rows[rows.count - 1].width + spacing + size.width
            if next > width, !rows[rows.count - 1].items.isEmpty {
                rows.append(Row(items: [i], width: size.width, height: size.height))
            } else {
                rows[rows.count - 1].items.append(i)
                rows[rows.count - 1].width = next
                rows[rows.count - 1].height = max(rows[rows.count - 1].height, size.height)
            }
        }
        return rows
    }
}

/// A day's header (Android InboxDayHeader): 今天 and how many things came in that day.
struct InboxDayHeader: View {
    var label: String
    var count: Int
    var scheme: CoverScheme

    var body: some View {
        HStack(alignment: .lastTextBaseline, spacing: 10) {
            Text(label).yoinRole(Tokens.type.headlineSmall).foregroundStyle(scheme.onSurface)
            Text(InboxImageCopy.dayCount(count)).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurfaceVariant)
        }
        .padding(.leading, 20)
        .padding(.top, 20)
        .padding(.bottom, 2)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}

/// The paper a picture is printed on: white by day, a lifted grey at night rather than a black hole.
func inboxPaper(_ scheme: CoverScheme, dark: Bool) -> Color { dark ? scheme.surfaceContainerHigh : scheme.surfaceContainerLowest }

/// Spans every lane (an opened entry): Android's StaggeredGridItemSpan.FullLine.
struct InboxLaneFull: LayoutValueKey { static let defaultValue = false }

extension View {
    func inboxLaneFull(_ full: Bool) -> some View { layoutValue(key: InboxLaneFull.self, value: full) }
}

/// A day's pieces in lanes (Android's LazyVerticalStaggeredGrid): each into the lane that is shortest so far, the
/// first of the shortest on a tie; a full-line piece goes below every lane, and the lanes go on under it.
struct InboxLanes: Layout {
    var lanes: Int
    var spacing: CGFloat = 4

    /// Where a piece sits: its lane (nil: across all of them) and its top.
    struct Spot: Equatable {
        var lane: Int?
        var y: CGFloat
    }

    static func place(_ items: [(full: Bool, height: CGFloat)], lanes: Int) -> (spots: [Spot], height: CGFloat) {
        var tops = Array(repeating: CGFloat(0), count: max(1, lanes))
        var spots: [Spot] = []
        for item in items {
            if item.full {
                let y = tops.max() ?? 0
                spots.append(Spot(lane: nil, y: y))
                tops = tops.map { _ in y + item.height }
            } else {
                let lane = tops.indices.min { tops[$0] < tops[$1] } ?? 0
                spots.append(Spot(lane: lane, y: tops[lane]))
                tops[lane] += item.height
            }
        }
        return (spots, tops.max() ?? 0)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 360
        return CGSize(width: width, height: arrange(subviews, width: width).height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let lane = laneWidth(bounds.width)
        let laid = arrange(subviews, width: bounds.width)
        for (i, subview) in subviews.enumerated() {
            let spot = laid.spots[i]
            let x = spot.lane.map { bounds.minX + CGFloat($0) * (lane + spacing) } ?? bounds.minX
            subview.place(at: CGPoint(x: x, y: bounds.minY + spot.y),
                          proposal: ProposedViewSize(width: spot.lane == nil ? bounds.width : lane, height: nil))
        }
    }

    private func laneWidth(_ width: CGFloat) -> CGFloat {
        let n = CGFloat(max(1, lanes))
        return max(1, (width - spacing * (n - 1)) / n)
    }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> (spots: [Spot], height: CGFloat) {
        let lane = laneWidth(width)
        let items = subviews.map { subview -> (full: Bool, height: CGFloat) in
            let full = subview[InboxLaneFull.self]
            return (full, subview.sizeThatFits(ProposedViewSize(width: full ? width : lane, height: nil)).height)
        }
        return Self.place(items, lanes: lanes)
    }
}

/// A screenshot or photo, taped down (Android InboxImagePiece): the picture (a long screenshot shows its top), its
/// found songs stuck on the corner (two, then "+n") and a quiet caption (where it's from, and how reading it went).
/// A picture with no words sits like a Polaroid. A tap opens it; its menu archives it.
struct InboxImagePiece: View {
    var row: InboxRowUI
    var image: InboxImage
    var now: Date
    var scheme: CoverScheme
    var onOpen: () -> Void
    var onArchive: () -> Void

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme

    static let maxStickers = 2

    /// The picture's shape on its piece: a long screenshot is cut to show its top.
    static func shownAspect(_ image: InboxImage) -> CGFloat { min(1.6, max(0.6, image.aspect)) }

    private var polaroid: Bool { image.reading == .noText || !image.screenshot }
    private var lean: ScrapLean { ScrapLean(row.id) }

    var body: some View {
        let minutes = Int(max(0, now.timeIntervalSince1970 * 1000 - Double(row.entry.listedAt)) / 60_000)
        let spoken = [InboxImageName.of(image), InboxCopy.age(minutes: minutes), InboxImageName.state(image)]
            .joined(separator: ", ")
        let paper = inboxPaper(scheme, dark: colorScheme == .dark)
        Button(action: onOpen) {
            VStack(alignment: .leading, spacing: 0) {
                Color.clear
                    .aspectRatio(1 / Self.shownAspect(image), contentMode: .fit)
                    .overlay(alignment: .top) {
                        InboxPicture(url: InboxImages.shared.url(image), maxPixel: 900, scheme: scheme)
                            .aspectRatio(contentMode: .fill)
                    }
                    .clipShape(.rect(cornerRadius: 2))
                    .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 2))
                InboxImageCaption(row: row, image: image, now: now, scheme: scheme)
                    .padding(.top, polaroid ? 10 : 7)
            }
            .padding(.horizontal, 7)
            .padding(.top, 7)
            .padding(.bottom, polaroid ? 14 : 8)
            .background(paper, in: .rect(cornerRadius: 4))
            .overlay { RoundedRectangle(cornerRadius: 4).strokeBorder(scheme.outlineVariant.opacity(0.6), lineWidth: 0.5) }
            .inboxLandingPlace(row.id, lean: lean.tilt)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .overlay(alignment: .top) { if lean.tape { ScrapTape(seed: row.id, scheme: scheme).offset(y: -10) } }
        .overlay(alignment: .topTrailing) {
            if !image.foundSongs.isEmpty { stickers(paper).offset(x: 8, y: -8) }
        }
        .rotationEffect(.degrees(lean.tilt))
        .padding(.horizontal, 6)
        .padding(.top, 14)
        .padding(.bottom, 6)
        .contextMenu {
            Button(InboxImageCopy.open, action: onOpen)
            Button(InboxCopy.archive, action: onArchive)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(spoken)
        .accessibilityAddTraits(.isButton)
        .accessibilityHint(InboxImageCopy.open)
        .accessibilityActions { Button(InboxCopy.archive, action: onArchive) }
    }

    /// The found songs' covers, stuck on the picture's corner: two at most, then "+n".
    private func stickers(_ paper: Color) -> some View {
        let found = image.foundSongs
        let shown = found.prefix(Self.maxStickers)
        let more = found.count - shown.count
        return HStack(spacing: -14) {
            ForEach(Array(shown.enumerated()), id: \.element.key) { i, song in
                CoverArt(palette: ImageSongCovers.palette(song, store: model.store, activeId: model.profiles.activeId),
                         cornerRadius: 0)
                    .frame(width: 40, height: 40)
                    .clipShape(.circle)
                    .padding(2)
                    .background(paper, in: .circle)
                    .rotationEffect(.degrees(i % 2 == 0 ? 6 : -5))
            }
            if more > 0 {
                Text(InboxImageCopy.moreSongs(more))
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(scheme.onPrimary)
                    .frame(width: 28, height: 28)
                    .background(scheme.primary, in: .circle)
                    .padding(.leading, 16)
            }
        }
        .accessibilityHidden(true)
    }
}

/// A strip of tape across a piece's top edge, in one of the scheme's soft containers.
struct ScrapTape: View {
    var seed: String
    var scheme: CoverScheme

    var body: some View {
        let lean = ScrapLean(seed + "|tape")
        let tapes = [scheme.tertiaryContainer, scheme.primaryContainer, scheme.secondaryContainer]
        let index = Int((lean.tilt / 0.55 + 3).rounded()) % tapes.count
        RoundedRectangle(cornerRadius: 2)
            .fill(tapes[max(0, index)].opacity(0.82))
            .frame(width: 56, height: 18)
            .rotationEffect(.degrees(lean.tilt >= 0 ? 3 : -4))
            .accessibilityHidden(true)
    }
}

/// "微博截图", "截图", "照片" (Android imageName).
enum InboxImageName {
    static func of(_ image: InboxImage) -> String {
        if image.screenshot, let app = image.appName { return InboxImageCopy.screenshotFrom(app) }
        if image.screenshot { return InboxImageCopy.screenshot }
        return image.appName ?? InboxImageCopy.photo
    }

    /// How reading it went, as its piece says it.
    static func state(_ image: InboxImage) -> String {
        switch image.reading {
        case .working: image.text == nil ? InboxImageCopy.reading : InboxImageCopy.looking
        case .noText: InboxImageCopy.noText
        case .notRead: InboxImageCopy.notRead
        case .unreached: image.shownSongs.isEmpty ? InboxImageCopy.noSong
            : image.shownSongs.map(\.candidateTitle).joined(separator: "  ")
        case .done:
            if !image.foundSongs.isEmpty { InboxImageCopy.found(image.foundSongs.count) }
            else if !image.reviewSongs.isEmpty { InboxImageCopy.reviewCount(image.reviewSongs.count) }
            else { InboxImageCopy.noSong }
        }
    }
}

/// The piece's caption: what it is and how old, then how reading it went.
struct InboxImageCaption: View {
    var row: InboxRowUI
    var image: InboxImage
    var now: Date
    var scheme: CoverScheme

    var body: some View {
        let minutes = Int(max(0, now.timeIntervalSince1970 * 1000 - Double(row.entry.listedAt)) / 60_000)
        let found = image.reading == .done && (!image.foundSongs.isEmpty || !image.reviewSongs.isEmpty)
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 6) {
                YoinIcon(image.screenshot ? "smartphone" : "image", size: 14).foregroundStyle(scheme.onSurfaceVariant)
                Text(InboxImageName.of(image))
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .lineLimit(1)
                    .layoutPriority(1)
                Text(InboxCopy.age(minutes: minutes))
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(scheme.onSurfaceVariant.opacity(0.75))
                    .lineLimit(1)
            }
            HStack(spacing: 6) {
                if image.reading == .working { ProgressView().controlSize(.mini) }
                Text(InboxImageName.state(image))
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(found ? scheme.primary : scheme.onSurfaceVariant.opacity(0.75))
                    .lineLimit(1)
                    .contentTransition(.opacity)
            }
        }
        .padding(.horizontal, 2)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A found song's cover: a public one, else the Subsonic cover the account in use draws, else a quiet placeholder.
@MainActor
enum ImageSongCovers {
    static func palette(_ song: ImageSong, store: LibraryStore, activeId: String?) -> CoverPalette {
        if let demo = InboxImagesDemo.palette(song) { return demo }
        if let art = song.artworkUrl.flatMap(URL.init(string:)) { return AppleMusicMapping.palette(art, key: song.key) }
        if let key = song.coverKey, song.profileId == activeId, store.client != nil {
            return store.placeholderPalette(coverId: key)
        }
        return AppleMusicMapping.palette(nil, key: song.key)
    }
}

/// A kept picture, read off the disk at most [maxPixel] on its long side, off the main thread, and kept for the
/// next time it is drawn.
struct InboxPicture: View {
    var url: URL
    var maxPixel: Int
    var scheme: CoverScheme

    @State private var image: UIImage?

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable()
            } else {
                Rectangle().fill(scheme.surfaceContainerHigh)
            }
        }
        .task(id: url) { image = await InboxPictureCache.shared.image(url, maxPixel: maxPixel) }
    }
}

@MainActor
final class InboxPictureCache {
    static let shared = InboxPictureCache()
    private let cache = NSCache<NSString, UIImage>()

    func image(_ url: URL, maxPixel: Int) async -> UIImage? {
        let key = "\(url.lastPathComponent)|\(maxPixel)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        let made = await Task.detached(priority: .userInitiated) { Self.load(url, maxPixel: maxPixel) }.value
        if let made { cache.setObject(made, forKey: key) }
        return made
    }

    nonisolated static func load(_ url: URL, maxPixel: Int) -> UIImage? {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixel,
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary).map { UIImage(cgImage: $0) }
    }
}

/// 选图片: the system photo picker (no photo library permission: only what is picked comes in), up to ten at once.
private struct InboxPhotoPicker: ViewModifier {
    @Binding var isPresented: Bool
    var onPicked: ([Data]) -> Void
    @State private var selection: [PhotosPickerItem] = []

    func body(content: Content) -> some View {
        content
            .photosPicker(isPresented: $isPresented, selection: $selection, maxSelectionCount: InboxImages.maxPerShare,
                          matching: .images, preferredItemEncoding: .compatible)
            .onChange(of: selection) { _, items in
                guard !items.isEmpty else { return }
                selection = []
                Task {
                    var data: [Data] = []
                    for item in items {
                        if let d = try? await item.loadTransferable(type: Data.self) { data.append(d) }
                    }
                    onPicked(data)
                }
            }
    }
}

extension View {
    func inboxPhotoPicker(isPresented: Binding<Bool>, onPicked: @escaping ([Data]) -> Void) -> some View {
        modifier(InboxPhotoPicker(isPresented: isPresented, onPicked: onPicked))
    }
}

/// The pictures on the clipboard, as their bytes (read only on 粘贴's tap: iOS asks the listener then).
enum InboxClipboard {
    @MainActor
    static func images(_ board: UIPasteboard = .general) -> [Data] {
        guard board.hasImages else { return [] }
        let types: [UTType] = [.png, .jpeg, .heic, .heif, .gif, .webP, .tiff, .bmp]
        var out: [Data] = []
        for i in 0..<board.numberOfItems {
            let set = IndexSet(integer: i)
            for type in types {
                if let data = board.data(forPasteboardType: type.identifier, inItemSet: set)?.first as? Data, !data.isEmpty {
                    out.append(data)
                    break
                }
            }
        }
        if out.isEmpty { out = (board.images ?? []).compactMap { $0.jpegData(compressionQuality: 0.92) } }
        return out
    }
}
