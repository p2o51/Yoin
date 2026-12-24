import SwiftUI
import UIKit

/// Debug: `-inboxDemo pictures` (with `-screen library-inbox`) is the `few` demo with screenshots and a photo kept
/// beside it, already read and checked (two found songs and one to check on a chat, one on a post, a photo with no
/// words yesterday), drawn here so screenshots need no files. `-inboxImageOpen YES` opens the chat's page,
/// `-inboxImageOffline YES` leaves its names not looked for (no account answered), `-inboxImageWords YES` with it opens 选词 with words picked. Release builds never read them.
@MainActor
enum InboxImagesDemo {
    static var on: Bool { InboxDemo.mode == "pictures" }

    static var openId: String? {
        #if DEBUG
        on && UserDefaults.standard.bool(forKey: "inboxImageOpen") ? chatId : nil
        #else
        nil
        #endif
    }

    static var openWords: Bool {
        #if DEBUG
        on && UserDefaults.standard.bool(forKey: "inboxImageWords")
        #else
        false
        #endif
    }

    /// The demo page came up (screenshots retry the open until it has).
    static var pageShown = false

    static let chatId = "demo-image-chat"
    static let postId = "demo-image-post"
    static let photoId = "demo-image-photo"

    /// A found song's cover in the demo: one of the mock albums' (no account to draw a real one).
    static func palette(_ song: ImageSong) -> CoverPalette? {
        guard on, !MockLibrary.allAlbums.isEmpty else { return nil }
        let i = Int(song.key.utf8.reduce(UInt32(7)) { ($0 &* 31) &+ UInt32($1) } % UInt32(MockLibrary.allAlbums.count))
        return MockLibrary.allAlbums[i].palette
    }

    #if DEBUG
    /// 选词 open on the chat: the words of the song to check picked.
    static func pickDemoWords(_ page: InboxImagePageModel) {
        guard let tiles = page.words?.tiles else { return }
        for tile in tiles where ["夜航", "星", "夜航星", "不", "才", "不才"].contains(tile.text) { page.toggle(tile.index) }
        if page.words?.picked.isEmpty == true, let first = tiles.first { page.toggle(first.index) }
    }
    #endif

    /// The demo pictures into [book] (their files drawn into the Inbox image folder).
    static func add(to book: inout InboxBook, accounts: [InboxAccount]) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let dir = InboxImages.directory
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let nav = accounts.first?.id
        let navProvider = accounts.first?.provider
        let sp = accounts.dropFirst().first?.id
        let spProvider = accounts.dropFirst().first?.provider

        // A chat: three songs named, two found, one to check.
        let chat = draw(size: CGSize(width: 1080, height: 2100), dark: false, bubbles: [
            (false, "周末听什么？"),
            (true, "最近循环这首：晴天 - 周杰伦"),
            (false, "还有 Creep - Radiohead 也太好听了"),
            (true, "推荐《夜航星》不才，路上听很合适"),
            (false, "好，收藏了"),
        ])
        save(chat.image, "demo-chat.png", dir)
        let chatSongs = [
            ImageSong(key: "晴天|周杰伦", candidateTitle: "晴天", candidateArtist: "周杰伦", state: .found, lines: [1],
                      profileId: nav, provider: navProvider, mediaId: "demo-sunny", title: "晴天", artist: "周杰伦",
                      album: "叶惠美"),
            ImageSong(key: "creep|radiohead", candidateTitle: "Creep", candidateArtist: "Radiohead", state: .found,
                      lines: [2], profileId: sp, provider: spProvider, mediaId: "demo-creep", title: "Creep",
                      artist: "Radiohead", album: "Pablo Honey"),
            ImageSong(key: "夜航星|不才", candidateTitle: "夜航星", candidateArtist: "不才", state: .review, lines: [3],
                      profileId: nav, provider: navProvider, mediaId: "demo-night", title: "夜航星 (Live)", artist: "不才"),
            ImageSong(key: "周末听什么", candidateTitle: "周末听什么", state: .notFound, lines: [0]),
        ]
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "inboxImageOffline") {
            put(&book, id: chatId, file: "demo-chat.png", size: chat.size, lines: chat.lines, screenshot: true,
                appName: nil, origin: .pasted, at: now - 10 * 60_000, songs: chatSongs.dropLast().map {
                    ImageSong(key: $0.key, candidateTitle: $0.candidateTitle, candidateArtist: $0.candidateArtist,
                              state: .unlooked, lines: $0.lines)
                }, namesBy: .device)
            book.images[chatId]?.songsState = .unreached
            return
        }
        #endif
        put(&book, id: chatId, file: "demo-chat.png", size: chat.size, lines: chat.lines, screenshot: true,
            appName: nil, origin: .pasted, at: now - 10 * 60_000, songs: chatSongs, namesBy: .device)

        // A post: one song found.
        let post = draw(size: CGSize(width: 1080, height: 1500), dark: true, bubbles: [
            (false, "Now playing"),
            (true, "Bohemian Rhapsody — Queen"),
            (false, "A Night at the Opera · 1975"),
        ])
        save(post.image, "demo-post.png", dir)
        let postSongs = [
            ImageSong(key: "bohemian rhapsody|queen", candidateTitle: "Bohemian Rhapsody", candidateArtist: "Queen",
                      state: .found, lines: [1], profileId: nav, provider: navProvider, mediaId: "demo-bohemian",
                      title: "Bohemian Rhapsody", artist: "Queen", album: "A Night at the Opera"),
        ]
        put(&book, id: postId, file: "demo-post.png", size: post.size, lines: post.lines, screenshot: true,
            appName: "Instagram", origin: .shared, at: now - 12 * 60_000, songs: postSongs, namesBy: .rules)

        // A photo with no words, yesterday.
        let photo = drawPhoto(CGSize(width: 1200, height: 900))
        save(photo, "demo-photo.jpg", dir)
        put(&book, id: photoId, file: "demo-photo.jpg", size: CGSize(width: 1200, height: 900), lines: [], screenshot: false,
            appName: nil, origin: .picked, at: now - 1_500 * 60_000, songs: [], namesBy: nil, textState: .none)
    }

    private static func put(_ book: inout InboxBook, id: String, file: String, size: CGSize, lines: [InboxImageLine],
                            screenshot: Bool, appName: String?, origin: InboxOrigin, at: Int64, songs: [ImageSong],
                            namesBy: InboxNamesBy?, textState: InboxImageTextState = .read) {
        book.entries[id] = InboxEntry(
            id: id, kind: .image, title: "", artist: "", album: nil, artworkUrl: nil, coverKey: nil, coverProfileId: nil,
            isrc: nil, upc: nil, durationSec: nil, origin: origin, originService: appName, originProvider: nil,
            originId: nil, dedupeKey: "image|\(id)", state: .inbox, addedAt: at, listedAt: at, updatedAt: at)
        book.images[id] = InboxImage(
            entryId: id, fileName: file, mimeType: file.hasSuffix(".png") ? "image/png" : "image/jpeg",
            width: Int(size.width), height: Int(size.height), sizeBytes: 0, contentHash: id, screenshot: screenshot,
            appName: appName, textState: textState, text: textState == .read ? lines.map(\.text).joined(separator: "\n") : nil,
            lines: lines, readAt: at, songsState: .checked, songs: songs, checkedAt: at, namesBy: namesBy)
    }

    private static func save(_ image: UIImage, _ name: String, _ dir: URL) {
        let data = name.hasSuffix(".png") ? image.pngData() : image.jpegData(compressionQuality: 0.9)
        try? data?.write(to: dir.appendingPathComponent(name))
    }

    /// A chat-like screenshot: bubbles down the page, each one line; the lines' boxes as Vision would give them.
    private static func draw(size: CGSize, dark: Bool, bubbles: [(Bool, String)]) -> (image: UIImage, size: CGSize, lines: [InboxImageLine]) {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        var lines: [InboxImageLine] = []
        let image = UIGraphicsImageRenderer(size: size, format: format).image { ctx in
            (dark ? UIColor(white: 0.08, alpha: 1) : UIColor(red: 0.93, green: 0.93, blue: 0.95, alpha: 1)).setFill()
            ctx.fill(CGRect(origin: .zero, size: size))
            // A status bar and a title.
            let ink = dark ? UIColor.white : UIColor.black
            let bar: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 40, weight: .semibold), .foregroundColor: ink]
            ("9:41" as NSString).draw(at: CGPoint(x: 80, y: 40), withAttributes: bar)
            var y: CGFloat = 220
            let font = UIFont.systemFont(ofSize: 52, weight: .regular)
            for (mine, text) in bubbles {
                let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: mine ? UIColor.white : ink]
                let textSize = (text as NSString).size(withAttributes: attrs)
                let bubble = CGRect(x: mine ? size.width - textSize.width - 140 : 60, y: y,
                                    width: textSize.width + 80, height: textSize.height + 56)
                (mine ? UIColor(red: 0.2, green: 0.55, blue: 0.95, alpha: 1)
                      : (dark ? UIColor(white: 0.2, alpha: 1) : UIColor.white)).setFill()
                UIBezierPath(roundedRect: bubble, cornerRadius: 44).fill()
                let origin = CGPoint(x: bubble.minX + 40, y: bubble.minY + 28)
                (text as NSString).draw(at: origin, withAttributes: attrs)
                lines.append(InboxImageLine(text: text, left: Int(origin.x), top: Int(origin.y),
                                            right: Int(origin.x + textSize.width), bottom: Int(origin.y + textSize.height)))
                y = bubble.maxY + 48
            }
        }
        return (image, size, lines)
    }

    /// A photo with no words: a sunset over water, roughly.
    private static func drawPhoto(_ size: CGSize) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { ctx in
            let colors = [UIColor(red: 0.98, green: 0.62, blue: 0.38, alpha: 1).cgColor,
                          UIColor(red: 0.55, green: 0.36, blue: 0.62, alpha: 1).cgColor,
                          UIColor(red: 0.12, green: 0.2, blue: 0.38, alpha: 1).cgColor]
            let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors as CFArray,
                                      locations: [0, 0.55, 1])!
            ctx.cgContext.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: 0, y: size.height), options: [])
            UIColor(red: 1, green: 0.85, blue: 0.55, alpha: 0.9).setFill()
            ctx.cgContext.fillEllipse(in: CGRect(x: size.width * 0.58, y: size.height * 0.38, width: 180, height: 180))
            UIColor(red: 0.08, green: 0.12, blue: 0.24, alpha: 0.85).setFill()
            ctx.fill(CGRect(x: 0, y: size.height * 0.62, width: size.width, height: size.height * 0.38))
        }
    }
}
