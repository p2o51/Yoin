import SwiftUI
import UIKit
import YoinShared

/// Debug: `-inboxDemo pictures` (with `-screen library-inbox`) is the `few` demo with pictures kept beside it, made up and
/// drawn here so that nothing needs a file: three of one thing already read, one very long, a desktop window with two
/// others, a photo with no words, and what is not read. Songs and accounts are made up too: looked for in `DemoSongs`, and
/// played by a player that makes no sound. `-inboxImageOpen <id>` (`YES`: the three) opens one, `-inboxImageWords YES` with
/// it 分词, `-inboxImageOffline YES` leaves the names not looked for (no account answers). `-inboxImageCopied YES`: a text and
/// links came back to the three; with it `-inboxImageText YES` opens the text, and `-inboxTextLine <n>` that line in it.
/// `-inboxImageClip YES`: something was just copied; `-inboxImagePaste text` (`links`, or any words) is what Paste gives a
/// moment later. Release builds never read them.
@MainActor
enum InboxImagesDemo {
    static var on: Bool { InboxDemo.mode == "pictures" }

    static let threeId = "demo-pictures-three"
    static let longId = "demo-pictures-long"
    static let wideId = "demo-pictures-wide"
    static let photoId = "demo-pictures-photo"

    static var openId: String? {
        #if DEBUG
        guard on, let id = UserDefaults.standard.string(forKey: "inboxImageOpen"), id != "NO" else { return nil }
        return id == "YES" ? threeId : "demo-pictures-\(id)"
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

    /// A found song's cover in the demo: one of the mock albums' (no account to draw a real one).
    static func palette(_ key: String) -> CoverPalette? {
        guard on, !MockLibrary.allAlbums.isEmpty else { return nil }
        let i = Int(key.utf8.reduce(UInt32(7)) { ($0 &* 31) &+ UInt32($1) } % UInt32(MockLibrary.allAlbums.count))
        return MockLibrary.allAlbums[i].palette
    }

    /// What `-inboxImageClip`, `-inboxImageText` and `-inboxImagePaste` ask of the page that came up.
    static func after(_ page: InboxImagePageModel) async {
        #if DEBUG
        guard on else { return }
        let asked = UserDefaults.standard
        if asked.bool(forKey: "inboxImageText"), let text = page.state.copied.first(where: { $0.kind == .text }) { page.openText(text.id) }
        if asked.bool(forKey: "inboxImageClip") { page.offerPaste() }
        guard let paste = asked.string(forKey: "inboxImagePaste") else { return }
        try? await Task.sleep(for: .milliseconds(1_800))
        page.pasted(paste == "text" ? pastedText : paste == "links" ? pastedLinks : paste)
        #endif
    }

    #if DEBUG
    static let pastedText = "今晚的歌\n1. 群青の坂 / ミナトノオト\n2. 向日葵通り / あおいろ\n3. Postcards / 灯台守\n4. 遠雷 / 海と鹿"
    static let pastedLinks = "https://music.apple.com/jp/album/0/900000001\nhttps://music.apple.com/jp/artist/0/900000002"
    private static let copiedText = "冬の終わりに聴く5曲\nCitron - 水野ハル\nPostcards / 灯台守 more than rain / 月の裏庭\n遠雷 - 海と鹿\n電車の窓から"

    /// What the made-up links name.
    private final class Lookup: MusicLinkLookup {
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? {
            try? await Task.sleep(for: .milliseconds(500))
            return switch link.kind {
            case .album: MusicLinkMetadata(kind: .album, title: "待合室の灯り", artist: "小雨書房")
            case .artist: MusicLinkMetadata(kind: .artist, title: "水野ハル", artist: nil)
            default: nil
            }
        }
    }

    /// A text and links beside the songs of [entry].
    private static func addCopied(to book: inout InboxBook, _ entry: String, _ account: InboxAccount, _ now: Int64) {
        let list = YoinCopiedTextReader.shared.split(text: copiedText, rule: .auto_)
        let text = InboxCopied(id: "demo-copied-text", entryId: entry, at: now - 2_000, text: CopiedText(copiedText, list))
        let songs = text.songs.map { song in
            DemoSongs.search(song.query, in: account).first { !($0.title ?? "").hasSuffix("(Live)") }
                .map { song.withAnswer(account.id, ImageMatch($0, state: .found)) } ?? song.withAnswer(account.id, .none)
        }
        book.images[entry]?.songs.insert(contentsOf: songs, at: 0)
        var things = [text]
        for (i, one) in [("https://music.apple.com/jp/album/0/900000001", "待合室の灯り", "小雨書房"),
                         ("https://music.163.com/playlist?id=900000003", "夜行列車のための音楽", "Mina"),
                         ("https://music.apple.com/jp/artist/0/900000002", "水野ハル", ""), ("https://notes.example/winter", "", "")].enumerated() {
            guard var link = YoinCopiedTextReader.shared.read(text: one.0).links.first.map({ CopiedLink($0) }) else { continue }
            link.title = one.1.isEmpty ? nil : one.1
            link.artist = one.2.isEmpty ? nil : one.2
            link.read = true
            things.append(InboxCopied(id: "demo-copied-\(i)", entryId: entry, at: now - 3_000, position: i, link: link))
        }
        for thing in things { book.copied[thing.id] = thing }
    }

    private static let silent = DemoImagePlayer()
    static var player: (any ImagePlayer)? { on ? silent : nil }
    private static var offline: Bool { UserDefaults.standard.bool(forKey: "inboxImageOffline") }

    /// The made-up accounts answer after a moment.
    static func install(_ images: InboxImages) {
        guard on else { return }
        images.copied.lookup = Lookup()
        images.finder.search = { account, query in
            try await Task.sleep(for: .milliseconds(700))
            if offline { throw URLError(.notConnectedToInternet) }
            return DemoSongs.search(query, in: account)
        }
    }
    #else
    static var player: (any ImagePlayer)? { nil }
    static func install(_ images: InboxImages) {}
    #endif

    /// The demo pictures into [book] (their files drawn into the Inbox image folder).
    static func add(to book: inout InboxBook, accounts: [InboxAccount]) {
        #if DEBUG
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let post = DemoShot.post(), note = DemoShot.note(), chart = DemoShot.chart(), many = DemoShot.many(), window = DemoShot.window()
        let long = DemoShot.stacked([post, many, chart])
        put(&book, photoId, [DemoShot.photo()], minutesAgo: 1_500, now)
        put(&book, wideId, [window, post, note], minutesAgo: 40, now)
        put(&book, longId, [long], minutesAgo: 20, now)
        put(&book, threeId, [post, note, chart], minutesAgo: 5, now)
        guard !offline, let nav = accounts.first, let other = accounts.dropFirst().first else { return }

        func song(_ title: String, _ lines: [Int], _ state: ImageSong.State = .found, saved: Bool = false) -> ImageSong {
            let own = DemoSongs.all.first { $0.title == title }
            let base = ImageSong(key: ImageNames.fold(title), candidateTitle: title, candidateArtist: own?.artist, state: .unlooked, lines: lines)
            guard state != .notFound, let own else { return base.withAnswers([nav.id: .none, other.id: .none]) }
            var match = ImageMatch(own.hit(nav), state: state, saved: saved)
            if state == .review { match.title = "\(own.title) (Live)" }
            return base.withAnswer(nav.id, match)
        }
        func line(_ shot: DemoShot, _ text: String) -> Int { shot.lines.firstIndex { $0.text.contains(text) } ?? 0 }
        func set(_ id: String, _ at: Int, _ songs: [ImageSong]) {
            let key = InboxImagesDemo.key(id, at)
            book.images[key]?.songs = songs
        }
        for (id, at) in [(threeId, 0), (wideId, 1)] {
            set(id, at, [song("また明日の駅で", [line(post, "また明日の駅で")]), song("夜明けの自転車", [line(post, "夜明けの自転車")])])
        }
        set(threeId, 1, [song("Paper Moonrise", [line(note, "Paper Moonrise")]), song("踊る影法師", [line(note, "踊る影法師")], saved: true),
                         song("糸車", [line(note, "糸車")], .review), song("片道切符", [line(note, "片道切符")], .notFound)])
        set(threeId, 2, [song("Paper Moonrise", [line(chart, "Paper Moonrise")]), song("踊る影法師", [line(chart, "踊る影法師")], saved: true),
                         song("満ちる潮", [line(chart, "満ちる潮")]), song("7 Lanterns", [line(chart, "7 Lanterns")])])
        if UserDefaults.standard.bool(forKey: "inboxImageCopied") { addCopied(to: &book, threeId, nav, now) }
        set(longId, 0, [song("夜明けの自転車", [line(long, "夜明けの自転車")])])
        #endif
    }

    #if DEBUG
    static func key(_ id: String, _ at: Int) -> String { at == 0 ? id : "\(id)+\(String(format: "%03d", at))" }

    private static func put(_ book: inout InboxBook, _ id: String, _ shots: [DemoShot], minutesAgo: Int64, _ now: Int64) {
        let at = now - minutesAgo * 60_000
        let dir = InboxImages.directory
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        book.entries[id] = InboxEntry(
            id: id, kind: .image, title: "", artist: "", album: nil, artworkUrl: nil, coverKey: nil, coverProfileId: nil,
            isrc: nil, upc: nil, durationSec: nil, origin: .picked, originService: nil, originProvider: nil,
            originId: nil, dedupeKey: "image|\(id)", state: .inbox, addedAt: at, listedAt: at, updatedAt: at)
        for (i, shot) in shots.enumerated() {
            let file = "demo-\(shot.name).png"
            try? shot.image.pngData()?.write(to: dir.appendingPathComponent(file))
            var image = InboxImage(
                id: key(id, i), entryId: id, fileName: file, mimeType: "image/png", width: Int(shot.image.size.width), height: Int(shot.image.size.height),
                sizeBytes: 0, contentHash: "\(id)-\(i)", screenshot: !shot.lines.isEmpty, appName: nil, textState: shot.lines.isEmpty ? .none : .read,
                text: shot.lines.isEmpty ? nil : shot.lines.map(\.text).joined(separator: "\n"), lines: shot.lines, readAt: at,
                songsState: .checked, checkedAt: at, namesBy: shot.lines.isEmpty ? nil : .device)
            image.position = i
            book.images[image.id] = image
        }
    }
    #endif
}

#if DEBUG
/// The made-up songs the demo's accounts have.
@MainActor
struct DemoSongs {
    var title: String
    var artist: String

    static let all = [
        ("また明日の駅で", "水野ハル"), ("夜明けの自転車", "ミナトノオト"), ("Paper Moonrise", "白瀬ナギ"), ("踊る影法師", "Kohaku"), ("満ちる潮", "柊そら"),
        ("糸車", "小雨書房"), ("片道切符", "Lumen 44"), ("7 Lanterns", "NORTH LAMP"), ("群青の坂", "ミナトノオト"), ("Citron", "水野ハル"),
        ("向日葵通り", "あおいろ"), ("なんでもない朝", "NORTH LAMP"), ("白い昼", "Grey Heron"), ("Postcards", "灯台守"), ("more than rain", "月の裏庭"),
        ("遠雷", "海と鹿"), ("Slow Ferry", "Tidewater"), ("自転車になりたい", "こまち座"), ("Dawn Bicycle", "Half Lantern"),
    ].map { DemoSongs(title: $0.0, artist: $0.1) }

    func hit(_ account: InboxAccount, _ suffix: String = "") -> ImageSearchHit {
        ImageSearchHit(profileId: account.id, provider: account.provider, mediaId: "demo-\(title)\(suffix)", title: title + suffix, artist: artist,
                       album: "Demo", artworkUrl: nil, coverKey: nil, durationSec: 180 + title.count * 7)
    }

    /// The second account lacks two of them; each song has a live one beside it.
    static func search(_ query: String, in account: InboxAccount) -> [ImageSearchHit] {
        let q = ImageNames.letters(query)
        guard !q.isEmpty else { return [] }
        let has = account.id == InboxDemo.accounts[0].id ? all : all.filter { !["Paper Moonrise", "踊る影法師"].contains($0.title) }
        return has.filter { q.contains(ImageNames.letters($0.title)) || ImageNames.letters($0.title).contains(q) || q == ImageNames.letters($0.artist) }
            .flatMap { [$0.hit(account), $0.hit(account, " (Live)")] }
    }
}

/// A player without sound.
@MainActor
@Observable
private final class DemoImagePlayer: ImagePlayer {
    private(set) var now: InboxNowPlaying?
    private(set) var hasList = false
    var positionSec: Double { 12 }

    func playList(_ profileId: String, _ songs: [ImageMatch], start: Int, sec: Double, paused: Bool) async -> Bool {
        put(songs[start], playing: !paused)
        hasList = true
        return true
    }
    func hear(_ profileId: String, _ song: ImageMatch) async -> Bool {
        put(song, playing: true)
        hasList = false
        return true
    }
    func replace(_ old: String, with song: ImageMatch) { if hasList, now?.rawId == old { put(song, playing: now?.isPlaying == true) } }
    func togglePause() { now?.isPlaying.toggle() }
    private func put(_ song: ImageMatch, playing: Bool) { now = InboxNowPlaying(provider: song.provider, rawId: song.mediaId, isPlaying: playing) }
}

/// A picture drawn as another app's screen would look, and its lines as a text reader has them.
@MainActor
struct DemoShot {
    var name: String
    var image: UIImage
    var lines: [InboxImageLine] = []

    /// Drawn on a page 360 wide.
    private final class Pen {
        var lines: [InboxImageLine] = []
        static let scale: CGFloat = 3

        /// [read]: a text reader has it. Its right end is at [right], where given.
        func text(_ text: String, _ size: CGFloat, _ x: CGFloat, _ y: CGFloat, _ color: UIColor, weight: UIFont.Weight = .regular, read: Bool = true, right: CGFloat? = nil) {
            let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: size, weight: weight), .foregroundColor: color]
            let box = (text as NSString).size(withAttributes: attrs)
            let x = right.map { $0 - box.width } ?? x
            (text as NSString).draw(at: CGPoint(x: x, y: y), withAttributes: attrs)
            guard read else { return }
            let s = Self.scale, air = size * 0.12
            lines.append(InboxImageLine(text: text, left: Int(x * s), top: Int((y + air) * s), right: Int((x + box.width) * s), bottom: Int((y + box.height - air) * s)))
        }

        func fill(_ rect: CGRect, _ color: UIColor, corner: CGFloat = 0) {
            color.setFill()
            UIBezierPath(roundedRect: rect, cornerRadius: corner).fill()
        }
    }

    private static let ink = UIColor(white: 0.13, alpha: 1), grey = UIColor(white: 0.58, alpha: 1)

    private static func rgb(_ hex: Int) -> UIColor {
        UIColor(red: CGFloat(hex >> 16 & 0xFF) / 255, green: CGFloat(hex >> 8 & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
    }

    private static func draw(_ name: String, height: CGFloat, ground: UIColor, _ paint: (Pen) -> Void) -> DemoShot {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let pen = Pen(), s = Pen.scale
        let image = UIGraphicsImageRenderer(size: CGSize(width: 360 * s, height: height * s), format: format).image { context in
            context.cgContext.scaleBy(x: s, y: s)
            pen.fill(CGRect(x: 0, y: 0, width: 360, height: height), ground)
            paint(pen)
        }
        return DemoShot(name: name, image: image, lines: pen.lines)
    }

    private static func bar(_ pen: Pen, _ time: String) {
        pen.text(time, 12, 18, 7, ink, weight: .semibold, read: false)
        for i in 0..<3 { pen.fill(CGRect(x: 296 + CGFloat(i) * 15, y: 10, width: CGFloat(8 + i * 2), height: 8), ink, corner: 2) }
    }

    /// Somebody's post about two songs.
    static func post() -> DemoShot {
        draw("post", height: 526, ground: .white) { pen in
            bar(pen, "21:06")
            pen.text("微博正文", 16, 148, 40, ink, weight: .semibold, read: false)
            pen.fill(CGRect(x: 0, y: 72, width: 360, height: 1), rgb(0xF0F0F0))
            pen.fill(CGRect(x: 14, y: 87, width: 40, height: 40), rgb(0xF08C6A), corner: 20)
            pen.text("晚风吹过的耳机", 15, 64, 88, rgb(0xEB7350), weight: .medium)
            pen.text("12-14 21:02", 11, 64, 109, grey, read: false)
            for (i, line) in ["下班路上随机到水野ハル的《また明日の駅", "で》，前奏一出来直接愣在地铁口。评论区说", "ミナトノオト 的《夜明けの自転車》也要补，", "今晚就循环这两首。"].enumerated() {
                pen.text(line, 16, 14, 138 + CGFloat(i) * 25, ink)
            }
            pen.fill(CGRect(x: 14, y: 252, width: 332, height: 68), rgb(0xF4F4F4), corner: 4)
            pen.fill(CGRect(x: 22, y: 260, width: 52, height: 52), rgb(0x9FC4D8), corner: 2)
            pen.text("また明日の駅で", 14, 84, 266, ink)
            pen.text("水野ハル", 12, 84, 287, grey)
            for (x, text) in [(14.0, "转发 128"), (156, "评论 46"), (300, "赞 2.1万")] { pen.text(text, 12, x, 338, grey, read: false) }
            pen.fill(CGRect(x: 0, y: 368, width: 360, height: 8), rgb(0xF2F2F2))
            for (i, said) in [("小鹿乱撞", "这首真的是今年听过最多的"), ("雨天不出门", "求 ミナトノオト 那首的现场版")].enumerated() {
                let y = 384 + CGFloat(i) * 56
                pen.fill(CGRect(x: 14, y: y, width: 28, height: 28), rgb(0xD9D4E8), corner: 14)
                pen.text(said.0, 13, 50, y, rgb(0x507DAF), read: false)
                pen.text(said.1, 14, 50, y + 19, ink, read: false)
            }
        }
    }

    /// A note with five songs under each other.
    static func note() -> DemoShot {
        draw("note", height: 548, ground: .white) { pen in
            bar(pen, "23:40")
            pen.fill(CGRect(x: 42, y: 36, width: 30, height: 30), rgb(0xB9D7C5), corner: 15)
            pen.text("日文歌搬运工", 14, 80, 42, ink, read: false)
            pen.fill(CGRect(x: 0, y: 74, width: 360, height: 372), rgb(0xF7EEDD))
            pen.text("冬天循环的 5 首日文歌", 24, 24, 100, rgb(0x3B2F2A), weight: .bold)
            for (i, one) in ["Paper Moonrise", "踊る影法師", "満ちる潮", "糸車", "片道切符"].enumerated() {
                let y = 158 + CGFloat(i) * 55
                pen.text("\(i + 1)", 18, 24, y + 8, rgb(0xE06C4F), weight: .bold, read: false)
                pen.text(one, 18, 46, y, rgb(0x3B2F2A))
                pen.text(DemoSongs.all.first { $0.title == one }?.artist ?? "", 13, 46, y + 23, rgb(0x8C7B70))
            }
            pen.text("天冷就想听这些，一首比一首暖。#日文歌 #冬日", 15, 14, 460, ink, read: false)
            pen.text("歌单", 15, 14, 482, ink, read: false)
            pen.text("12-13", 11, 14, 514, grey, read: false)
        }
    }

    /// A chart: the place, the title and the artist in one line.
    static func chart() -> DemoShot {
        draw("chart", height: 368, ground: rgb(0xEFF4FA)) { pen in
            pen.text("本周热歌榜", 26, 20, 28, ink, weight: .bold)
            for (i, one) in ["Paper Moonrise", "踊る影法師", "満ちる潮", "7 Lanterns", "糸車", "片道切符"].enumerated() {
                pen.text("\(i + 1) \(one) | \(DemoSongs.all.first { $0.title == one }?.artist ?? "")", 19, 20, 84 + CGFloat(i) * 42, ink)
            }
        }
    }

    /// A long list of an app in its dark theme.
    static func many() -> DemoShot {
        let songs = DemoSongs.all.dropFirst(2).prefix(13)
        return draw("many", height: 72 + CGFloat(songs.count) * 76, ground: rgb(0x14101C)) { pen in
            for (i, one) in songs.enumerated() {
                pen.text(one.title, 22, 24, 36 + CGFloat(i) * 76, rgb(0xF1ECF7), weight: .bold)
                pen.text(one.artist, 14, 24, 64 + CGFloat(i) * 76, grey)
            }
        }
    }

    /// A window of a desktop player: wider than it is tall.
    static func window() -> DemoShot {
        draw("window", height: 190, ground: rgb(0x1D2430)) { pen in
            pen.fill(CGRect(x: 0, y: 0, width: 76, height: 190), rgb(0x161B25))
            for i in 0..<6 { pen.fill(CGRect(x: 8, y: 8 + CGFloat(i) * 15, width: CGFloat(34 + i % 3 * 9), height: 6), rgb(0x39445A), corner: 3) }
            pen.text("最近播放", 13, 90, 12, .white, weight: .bold)
            for (i, one) in DemoSongs.all.suffix(4).enumerated() {
                let y = 40 + CGFloat(i) * 31
                pen.fill(CGRect(x: 90, y: y, width: 20, height: 20), UIColor(hue: CGFloat(i) * 0.22, saturation: 0.4, brightness: 0.8, alpha: 1), corner: 3)
                pen.text(one.title, 11, 120, y + 3, .white)
                pen.text(one.artist, 10, 0, y + 4, grey, right: 346)
            }
        }
    }

    /// A record on a table: no words.
    static func photo() -> DemoShot {
        draw("photo", height: 420, ground: rgb(0x6E472E)) { pen in
            for i in 0..<6 { pen.fill(CGRect(x: 170 - CGFloat(i) * 2, y: 110 + CGFloat(i) * 17, width: 200 - CGFloat(i) * 30, height: 200 - CGFloat(i) * 34), UIColor(white: i % 2 == 0 ? 0.08 : 0.16, alpha: 1), corner: 100) }
            pen.fill(CGRect(x: 44, y: 100, width: 220, height: 220), rgb(0xF6E7C8))
            pen.fill(CGRect(x: 44, y: 236, width: 220, height: 84), rgb(0x3D5A80))
            pen.fill(CGRect(x: 146, y: 176, width: 72, height: 72), rgb(0xF2724B), corner: 36)
        }
    }

    /// One under the other: a scrolling screenshot.
    static func stacked(_ shots: [DemoShot]) -> DemoShot {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let size = CGSize(width: shots.map(\.image.size.width).max() ?? 1, height: shots.map(\.image.size.height).reduce(0, +))
        var lines: [InboxImageLine] = []
        let image = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            var y: CGFloat = 0
            for shot in shots {
                shot.image.draw(at: CGPoint(x: 0, y: y))
                lines += shot.lines.map {
                    InboxImageLine(text: $0.text, left: $0.left, top: $0.top + Int(y), right: $0.right, bottom: $0.bottom + Int(y))
                }
                y += shot.image.size.height
            }
        }
        return DemoShot(name: "long", image: image, lines: lines)
    }
}
#endif
