import ImageIO
import PhotosUI
import SwiftUI

/// One day of the wall: [key] its first moment (local), [rows] newest first.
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

/// "微博截图", "截图", "照片" (Android imageName).
enum InboxImageName {
    static func of(_ image: InboxImage) -> String {
        if image.screenshot, let app = image.appName { return InboxImageCopy.screenshotFrom(app) }
        if image.screenshot { return InboxImageCopy.screenshot }
        return image.appName ?? InboxImageCopy.photo
    }

    static func of(_ pictures: InboxPictures) -> String {
        pictures.shown.count > 1 ? InboxImageCopy.pictures(pictures.shown.count) : pictures.shown.first.map(of) ?? InboxImageCopy.kind
    }

    /// How reading them went, as their piece says it.
    static func state(_ pictures: InboxPictures) -> String {
        let songs = pictures.songs.map(\.song)
        return switch pictures.reading {
        case .working: pictures.shown.contains { $0.reading == .working && $0.text == nil } ? InboxImageCopy.reading : InboxImageCopy.looking
        case .noText: InboxImageCopy.noText
        case .notRead: InboxImageCopy.notRead
        case .unreached: songs.isEmpty ? InboxImageCopy.noSong : songs.map(\.candidateTitle).joined(separator: "  ")
        case .done:
            !pictures.found.isEmpty ? InboxImageCopy.found(pictures.found.count)
                : !pictures.review.isEmpty ? InboxImageCopy.reviewCount(pictures.review.count) : InboxImageCopy.noSong
        }
    }
}

/// A found song's cover: a public one, else the server's cover the account in use draws, else a quiet placeholder.
@MainActor
enum ImageSongCovers {
    static func palette(_ song: ImageSong, store: LibraryStore, activeId: String?) -> CoverPalette {
        palette(key: song.key, artworkUrl: song.artworkUrl, coverKey: song.coverKey, provider: song.provider, profileId: song.profileId,
                store: store, activeId: activeId)
    }

    /// The cover of the song [key] as [profileId]'s account has it: public artwork, or that server's own.
    static func palette(key: String, artworkUrl: String?, coverKey: String?, provider: String?, profileId: String?, store: LibraryStore,
                        activeId: String?) -> CoverPalette {
        if let demo = InboxImagesDemo.palette(key) { return demo }
        if let art = artworkUrl.flatMap(URL.init(string:)) { return AppleMusicMapping.palette(art, key: key) }
        if let coverKey, let profileId {
            if profileId == activeId, store.mapping != nil { return store.placeholderPalette(coverId: coverKey) }
            if profileId != activeId, let provider,
               let other = OtherAccountCovers.palette(coverKey: coverKey, owner: NoteMentionOwner(profileId: profileId, provider: provider, name: "")) {
                return other
            }
        }
        return AppleMusicMapping.palette(nil, key: key)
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
    /// How large each was last read, for whoever wants one at once ([there]).
    private var last: [String: Int] = [:]

    /// The picture as it was last read, if it is still kept.
    func there(_ url: URL) -> UIImage? {
        last[url.lastPathComponent].flatMap { cache.object(forKey: "\(url.lastPathComponent)|\($0)" as NSString) }
    }

    func image(_ url: URL, maxPixel: Int) async -> UIImage? {
        let key = "\(url.lastPathComponent)|\(maxPixel)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        let made = await Task.detached(priority: .userInitiated) { Self.load(url, maxPixel: maxPixel) }.value
        if let made {
            cache.setObject(made, forKey: key)
            last[url.lastPathComponent] = max(maxPixel, last[url.lastPathComponent] ?? 0)
        }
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
