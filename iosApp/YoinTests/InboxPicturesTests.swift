import UIKit
import XCTest
import YoinShared
@testable import Yoin

/// Several pictures in one Inbox entry (YOI-226; Android InboxPicturesTest): shared together they are one, each is read by
/// itself, their songs make one list, and a picture comes and goes with what it names. And the Inbox's file: what the
/// released app wrote is all there, and what it leaves of a newer one.
@MainActor
final class InboxPicturesTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0
    private var dir: URL!
    private var store: InboxStore!
    private var images: InboxImages!

    /// What is written on the picture this wide.
    private var said: [Int: [String]] = [:]
    private var reads = 0

    private struct Reader: InboxTextReading {
        var lines: @MainActor @Sendable (Int) -> [String]
        func read(_ url: URL, width: Int, height: Int) async throws -> InboxTextReadings {
            InboxTextReadings(chinese: await lines(width).enumerated().map { i, text in
                InboxReadLine(line: InboxImageLine(text: text, left: 10, top: 10 + i * 40, right: 90, bottom: 40 + i * 40), confidence: 0.9)
            })
        }
    }

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-pictures-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let defaults = UserDefaults(suiteName: "inbox-pictures-\(UUID().uuidString)")!
        store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .unlimited))
        store.clock = { [unowned self] in clock += 1; return clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        images = InboxImages(store: store, directory: dir)
        images.clock = { [unowned self] in clock }
        images.reader = Reader { [unowned self] width in
            reads += 1
            return said[width] ?? []
        }
        images.names = InboxNameReader(device: { nil }, cloud: { nil })
        let catalog = [("Lemon", "米津玄師"), ("晴天", "周杰伦"), ("Blue Rev", "Alvvays")]
        images.finder = InboxImageFinder(accounts: { [InboxAccount(id: "p1", provider: "subsonic", name: "Server")] }, search: { account, query in
            catalog.filter { query.lowercased().contains($0.0.lowercased()) }.map {
                ImageSearchHit(profileId: account.id, provider: account.provider, mediaId: $0.0, title: $0.0, artist: $0.1, album: nil)
            }
        })
    }

    override func tearDown() async throws { try? FileManager.default.removeItem(at: dir) }

    /// The picture [n], with [lines] on it.
    private func picture(_ n: Int, _ lines: String...) -> InboxImages.Source {
        if !lines.isEmpty { said[n] = lines }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let data = UIGraphicsImageRenderer(size: CGSize(width: n, height: 40), format: format).pngData { context in
            UIColor.gray.setFill()
            context.fill(CGRect(x: 0, y: 0, width: n, height: 40))
        }
        return .data(data, name: "Screenshot_\(n).png")
    }

    private func share(_ pictures: InboxImages.Source..., into: String? = nil) async throws -> InboxImages.Together {
        let kept = await images.importTogether(pictures, origin: .shared, appName: "Weibo", into: into)
        await images.idle()
        XCTAssertNotNil(kept.entryId)
        return kept
    }

    private func widths(_ id: String) -> [Int] { store.pictures(id).shown.map(\.width) }
    private func songs(_ id: String) -> [String] { store.pictures(id).songs.map { $0.song.title ?? $0.song.query } }
    private var files: Int { (try? FileManager.default.contentsOfDirectory(atPath: dir.path).count) ?? 0 }

    // MARK: Together

    func test_should_beOneEntryWithOneList_when_sharedTogether() async throws {
        let id = try await share(picture(100, "Lemon - 米津玄師"), picture(101, "晴天 - 周杰伦", "Lemon - 米津玄師")).entryId!
        XCTAssertEqual(store.items.count, 1)
        XCTAssertEqual(widths(id), [100, 101])
        XCTAssertEqual(songs(id), ["Lemon", "晴天"], "the same song on two pictures is one row")
        let lemon = try XCTUnwrap(store.pictures(id).songs.first)
        XCTAssertEqual(lemon.copies.count, 2)
        XCTAssertTrue(store.pictures(id).shown.allSatisfy { !lemon.places(on: $0.id).isEmpty }, "marked on both")
        // What is done to it is done to every copy.
        images.updateSong(id, key: lemon.key) { var s = $0; s.saved = true; return s }
        XCTAssertTrue(store.pictures(id).rows.allSatisfy { $0.songs.first { $0.title == "Lemon" }?.saved == true })
        XCTAssertEqual(InboxImageName.of(store.pictures(id)), InboxImageCopy.pictures(2))
    }

    func test_should_beThereOnce_andComeToTheTop_when_theSameOnesOrSomeOfThemComeAgain() async throws {
        let id = try await share(picture(100), picture(101), picture(100)).entryId!
        XCTAssertEqual(widths(id), [100, 101])
        XCTAssertEqual(files, 2, "no copy left over")
        _ = try await share(picture(200))
        let some = try await share(picture(101))
        XCTAssertEqual(some.entryId, id)
        XCTAssertEqual(store.items.first?.entry.id, id)
        XCTAssertEqual(widths(id), [100, 101], "all of it")
        let turned = try await share(picture(101), picture(100))
        XCTAssertEqual(turned.entryId, id)
        XCTAssertEqual(store.items.count, 2)
    }

    func test_should_addPicturesAfterTheOnesThere_andTheirSongsToTheList() async throws {
        let id = try await share(picture(100, "Lemon - 米津玄師")).entryId!
        XCTAssertNotNil(images.remove(id, key: try XCTUnwrap(store.pictures(id).songs.first?.key)))
        let more = try await share(picture(100), picture(101, "晴天 - 周杰伦", "Lemon - 米津玄師"), into: id)
        XCTAssertEqual(more.entryId, id)
        XCTAssertEqual(more.fresh, 1)
        XCTAssertEqual(widths(id), [100, 101])
        XCTAssertEqual(songs(id), ["晴天"], "torn off, it stays away")
        XCTAssertEqual(reads, 2, "read once each")
    }

    // MARK: Out, and back

    func test_should_takeAPictureOutWithItsSongs_andPutItBackAsItWas() async throws {
        let id = try await share(picture(100, "Lemon - 米津玄師"), picture(101, "晴天 - 周杰伦")).entryId!
        let second = store.pictures(id).shown[1]
        _ = images.add(id, .added("糸 中島みゆき"), on: [second.id: []])
        let all = songs(id)
        XCTAssertEqual(all.count, 3)
        XCTAssertTrue(images.takePictureOut(second.id))
        XCTAssertEqual(widths(id), [100])
        XCTAssertEqual(songs(id), [all[0], "Lemon"], "what the listener put on the list stays")
        XCTAssertTrue(images.putPictureBack(second.id))
        XCTAssertEqual(widths(id), [100, 101])
        XCTAssertEqual(songs(id), all)

        // Left out, its copy goes once Undo has had its time.
        XCTAssertTrue(images.takePictureOut(second.id))
        await images.sweep().value
        XCTAssertEqual(files, 2)
        clock += InboxImages.graceMs + 1
        await images.sweep().value
        XCTAssertEqual(files, 1)
        XCTAssertNil(store.picture(second.id))
        XCTAssertFalse(images.putPictureBack(second.id))
        XCTAssertEqual(songs(id), [all[0], "Lemon"])
    }

    /// A new phone: the backup had the Inbox, not its pictures.
    func test_should_keepAllThatWasDone_when_aPictureWhoseCopyIsGoneIsSharedAgain() async throws {
        let id = try await share(picture(100, "Lemon - 米津玄師", "晴天 - 周杰伦"), picture(101)).entryId!
        _ = images.add(id, .added("糸 中島みゆき"))
        XCTAssertNotNil(images.remove(id, key: try XCTUnwrap(store.pictures(id).songs.first { $0.song.title == "晴天" }?.key)))
        images.updateSong(id, key: try XCTUnwrap(store.pictures(id).songs.first { $0.song.title == "Lemon" }?.key)) { var s = $0; s.fixed = true; return s }
        let text = "1. Glass Harbour / The Paper Lamps\n2. Slow Ferry / Marlow Pines\n3. Cedar Smoke / June Alder"
        _ = images.copied.bring(id, YoinCopiedTextReader.shared.read(text: text), text: text)
        // Read in vain while its copy was gone.
        let second = store.pictures(id).shown[1].id
        store.mutate { $0.images[second]?.textState = .failed }
        said[101] = ["Blue Rev - Alvvays"]
        let was = store.pictures(id).rows
        for name in try FileManager.default.contentsOfDirectory(atPath: dir.path) { try FileManager.default.removeItem(at: dir.appendingPathComponent(name)) }
        let (before, copied) = (reads, store.copied(of: id))

        let again = try await share(picture(100), picture(101))
        XCTAssertEqual(again.entryId, id)
        let now = store.pictures(id).rows
        XCTAssertTrue(now.allSatisfy { FileManager.default.fileExists(atPath: images.url($0).path) })
        XCTAssertEqual(files, 2)
        var first = was[0]
        first.fileName = now[0].fileName
        XCTAssertEqual(now[0], first, "all but the copy is as it was")
        XCTAssertEqual(store.copied(of: id), copied)
        XCTAssertEqual(reads, before + 1, "only what couldn't be read is read now")
        XCTAssertTrue(songs(id).contains("Blue Rev"))
    }

    func test_should_handASongOn_when_itWasRemovedFromThePictureThatStays() async throws {
        let id = try await share(picture(100), picture(101)).entryId!
        let shown = store.pictures(id).shown
        let song = ImageSong.added("糸 中島みゆき")
        _ = images.add(id, song, on: [shown[0].id: []])
        XCTAssertNotNil(images.remove(id, key: song.key))
        _ = images.add(id, song, on: [shown[1].id: []])
        XCTAssertEqual(songs(id).count, 1)
        XCTAssertTrue(images.takePictureOut(shown[1].id))
        XCTAssertEqual(songs(id).count, 1)
        clock += InboxImages.graceMs + 1
        await images.sweep().value
        XCTAssertNil(store.picture(shown[1].id))
        XCTAssertEqual(songs(id).count, 1, "still on the list")
        XCTAssertEqual(store.picture(shown[0].id)?.songs.map(\.key), [song.key], "once")
    }

    func test_should_notTakeOutTheOnlyPicture() async throws {
        let id = try await share(picture(100)).entryId!
        XCTAssertFalse(images.takePictureOut(store.pictures(id).shown[0].id), "that is the entry's to archive")
        XCTAssertEqual(widths(id), [100])
    }

    func test_should_beAsItWas_when_anArchivedEntryComesBack() async throws {
        let id = try await share(picture(100, "Lemon - 米津玄師"), picture(101, "晴天 - 周杰伦")).entryId!
        _ = images.add(id, .added("糸 中島みゆき"), on: [store.pictures(id).shown[0].id: []])
        let before = store.pictures(id).rows
        _ = store.archive(id)
        clock += InboxImages.graceMs * 100
        await images.sweep().value
        XCTAssertTrue(store.items.isEmpty)
        XCTAssertEqual(store.archived.map(\.id), [id])
        XCTAssertEqual(widths(id), [100, 101], "shown in the archive")
        store.unarchive(id)
        XCTAssertEqual(store.pictures(id).rows, before)
        XCTAssertEqual(files, 2)
    }

    // MARK: The file

    /// `inbox.json` as build 55 writes it (one picture to an entry, none of the newer keys).
    private static let build55 = """
    {"entries":{"a":{"id":"a","kind":"image","title":"","artist":"","origin":"picked","dedupeKey":"image|h1","state":"inbox","addedAt":10,"listedAt":20,"updatedAt":20},
    "b":{"id":"b","kind":"image","title":"","artist":"","origin":"shared","originService":"Photos","dedupeKey":"image|h2","state":"archived","addedAt":5,"listedAt":5,"updatedAt":6},
    "c":{"id":"c","kind":"song","title":"Creep","artist":"Radiohead","origin":"added","dedupeKey":"song|creep|radiohead","state":"inbox","addedAt":1,"listedAt":1,"updatedAt":1}},
    "matches":{},"playlists":{},"playlistMatches":{},"originals":{},
    "images":{"a":{"entryId":"a","fileName":"a.png","mimeType":"image/png","width":1080,"height":2100,"sizeBytes":99,"contentHash":"h1","screenshot":true,
    "textState":"read","text":"晴天 - 周杰伦\\nCreep - Radiohead\\n夜航星","lines":[{"text":"晴天 - 周杰伦","left":1,"top":2,"right":300,"bottom":40},
    {"text":"Creep - Radiohead","left":1,"top":50,"right":300,"bottom":90},{"text":"夜航星","left":1,"top":100,"right":300,"bottom":140}],"readAt":11,"songsState":"checked","checkedAt":12,
    "namesBy":"cloud","textSentToCloud":true,"names":[{"title":"晴天","artist":"周杰伦","lines":[0],"swappable":false,"weak":false,"key":"晴天|周杰伦"}],
    "songs":[{"key":"晴天|周杰伦","candidateTitle":"晴天","candidateArtist":"周杰伦","state":"found","lines":[0],"profileId":"p1","provider":"subsonic","mediaId":"m1","title":"晴天","artist":"周杰伦","album":"叶惠美","coverKey":"c1","durationSec":269,"saved":true,"dismissed":false,"fixed":false},
    {"key":"creep|radiohead","candidateTitle":"Creep","candidateArtist":"Radiohead","state":"review","lines":[1],"profileId":"p2","provider":"spotify","mediaId":"m2","title":"Creep (Live)","artist":"Radiohead","saved":false,"dismissed":false,"fixed":false},
    {"key":"夜航星","candidateTitle":"夜航星","state":"not_found","lines":[2],"saved":false,"dismissed":true,"fixed":false}]},
    "b":{"entryId":"b","fileName":"b.jpg","mimeType":"image/jpeg","width":10,"height":20,"sizeBytes":3,"contentHash":"h2","screenshot":false,"textState":"none","lines":[],"songsState":"pending","songs":[],"textSentToCloud":false}}}
    """

    func test_should_readAllOfWhatTheReleasedAppWrote() throws {
        let book = try JSONDecoder().decode(InboxBook.self, from: Data(Self.build55.utf8))
        XCTAssertEqual(book.entries.count, 3)
        XCTAssertEqual(book.archived.map(\.id), ["b"])
        let a = try XCTUnwrap(book.images["a"])
        XCTAssertEqual([a.id, a.entryId, a.fileName, a.contentHash], ["a", "a", "a.png", "h1"])
        XCTAssertEqual(a.lines.count, 3)
        XCTAssertEqual([a.readAt, a.checkedAt], [11, 12])
        XCTAssertTrue(a.textSent)
        XCTAssertEqual(a.names?.map(\.title), ["晴天"])
        XCTAssertEqual(book.images["b"]?.textState, InboxImageTextState.none)
        let pictures = InboxPictures(book.imageRows("a"))
        XCTAssertEqual(pictures.shown.count, 1)
        XCTAssertEqual(pictures.songs.map(\.key), ["晴天|周杰伦", "creep|radiohead"], "the one torn off stays off")
        let sunny = pictures.songs[0].song
        XCTAssertEqual([sunny.mediaId, sunny.album, sunny.coverKey], ["m1", "叶惠美", "c1"])
        XCTAssertEqual(sunny.durationSec, 269)
        XCTAssertTrue(sunny.saved)
        XCTAssertEqual(sunny.answers["p1"]?.mediaId, "m1", "its account's answer")
        XCTAssertNil(sunny.answers["p2"], "the other account wasn't asked")
        // Written and read again, nothing is lost.
        XCTAssertEqual(try JSONDecoder().decode(InboxBook.self, from: JSONEncoder().encode(book)), book)
    }

    /// What build 55 keeps of a file when it writes it again: the keys it knows, and nothing else.
    private func through55(_ data: Data) throws -> Data {
        var file = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        let songKeys: Set = ["key", "candidateTitle", "candidateArtist", "state", "lines", "profileId", "provider", "mediaId", "title", "artist", "album",
                             "artworkUrl", "coverKey", "durationSec", "saved", "dismissed", "fixed"]
        let imageKeys: Set = ["entryId", "fileName", "mimeType", "width", "height", "sizeBytes", "contentHash", "screenshot", "appName", "textState", "text",
                              "lines", "readAt", "songsState", "songs", "names", "checkedAt", "namesBy", "textSentToCloud"]
        let images = try XCTUnwrap(file["images"] as? [String: [String: Any]])
        file["images"] = images.mapValues { image in
            var own = image.filter { imageKeys.contains($0.key) }
            own["songs"] = (image["songs"] as? [[String: Any]])?.map { $0.filter { songKeys.contains($0.key) } }
            own["lines"] = (image["lines"] as? [[String: Any]])?.map { $0.filter { $0.key != "angle" } }
            return own
        }
        return try JSONSerialization.data(withJSONObject: file)
    }

    func test_should_keepEveryPictureAndSong_when_theReleasedAppWritesTheFileMeanwhile() async throws {
        let id = try await share(picture(100, "Lemon - 米津玄師"), picture(101, "晴天 - 周杰伦"), picture(102, "Blue Rev - Alvvays")).entryId!
        _ = images.add(id, .added("糸 中島みゆき"), on: [store.pictures(id).shown[1].id: []])
        var book = InboxBook(entries: [id: try XCTUnwrap(store.entry(id))])
        store.pictures(id).rows.forEach { book.images[$0.id] = $0 }
        let newer = try JSONEncoder().encode(book)

        // It looks for an entry's picture by the entry's id: that is the first one, whichever it was kept as.
        let seen = try XCTUnwrap((JSONSerialization.jsonObject(with: newer) as? [String: Any])?["images"] as? [String: [String: Any]])
        XCTAssertEqual(seen[id]?["width"] as? Int, 100)
        XCTAssertEqual(seen.count, 3)

        let back = try JSONDecoder().decode(InboxBook.self, from: through55(newer))
        let after = InboxPictures(back.imageRows(id))
        XCTAssertEqual(after.shown.map(\.width), [100, 101, 102], "in their order")
        XCTAssertEqual(after.songs.map { $0.song.title ?? $0.song.query }, songs(id))
        XCTAssertTrue(try XCTUnwrap(after.songs.first).song.added, "the listener's own is known by its key")
    }

    func test_should_seeAnotherPictureFirst_when_theFirstWasTakenOut() async throws {
        let id = try await share(picture(100), picture(101)).entryId!
        let first = store.pictures(id).shown[0]
        XCTAssertTrue(images.takePictureOut(first.id))
        var book = InboxBook(entries: [id: try XCTUnwrap(store.entry(id))])
        store.pictures(id).rows.forEach { book.images[$0.id] = $0 }
        let data = try JSONEncoder().encode(book)
        let seen = try XCTUnwrap((JSONSerialization.jsonObject(with: data) as? [String: Any])?["images"] as? [String: [String: Any]])
        XCTAssertEqual(seen[id]?["width"] as? Int, 101, "the released app shows one that is there")
        let back = try JSONDecoder().decode(InboxBook.self, from: data)
        XCTAssertEqual(back.images, book.images, "this one knows them by their own names")
    }

    // MARK: Out to other apps

    func test_should_handOutAPicture_withoutWhereAndWithWhatItWasTaken() throws {
        let image = UIGraphicsImageRenderer(size: CGSize(width: 40, height: 20)).image { UIColor.red.setFill(); $0.fill(CGRect(x: 0, y: 0, width: 40, height: 20)) }
        let out = NSMutableData()
        let to = try XCTUnwrap(CGImageDestinationCreateWithData(out, "public.jpeg" as CFString, 1, nil))
        CGImageDestinationAddImage(to, try XCTUnwrap(image.cgImage), [
            kCGImagePropertyOrientation: 6,
            kCGImagePropertyGPSDictionary: [kCGImagePropertyGPSLatitude: 35.0, kCGImagePropertyGPSLatitudeRef: "N", kCGImagePropertyGPSLongitude: 139.0, kCGImagePropertyGPSLongitudeRef: "E"],
            kCGImagePropertyTIFFDictionary: [kCGImagePropertyTIFFModel: "Phone"],
            kCGImagePropertyExifDictionary: [kCGImagePropertyExifDateTimeOriginal: "2026:01:01 10:00:00"],
        ] as CFDictionary)
        XCTAssertTrue(CGImageDestinationFinalize(to))
        XCTAssertTrue(InboxImageOut.tells(out as Data))
        let (plain, type) = try XCTUnwrap(InboxImageOut.plain(out as Data))
        XCTAssertEqual(type, .jpeg)
        XCTAssertFalse(InboxImageOut.tells(plain))
        let up = try XCTUnwrap(UIImage(data: plain))
        XCTAssertGreaterThan(up.size.height, up.size.width, "still the right way up")
        XCTAssertNil(InboxImageOut.plain(Data("no picture".utf8)))
    }

    // MARK: Tide codes (YOI-246)

    /// What a share leaves in the App Group: [names] as the pictures of one share, and what taking it did.
    private func taking(_ names: [String], tide: Int64?, link: String?, left: Bool = false) async throws
        -> (share: ShareToInbox, defaults: UserDefaults, incoming: URL, asked: () -> Int) {
        let defaults = UserDefaults(suiteName: "inbox-tide-\(UUID().uuidString)")!
        let incoming = dir.appendingPathComponent("incoming-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: incoming, withIntermediateDirectories: true)
        for (i, name) in names.enumerated() {
            guard case .data(let data, _) = picture(60 + i) else { continue }
            let url = incoming.appendingPathComponent("image-\(name).png")
            try data.write(to: url)
            if left {
                OpenInInbox.startReading(.init(url: url, name: name, share: "s"), in: defaults)
            } else {
                OpenInInbox.enqueueFile(copy: url.lastPathComponent, name: name, share: "s", into: defaults)
            }
        }
        let share = ShareToInbox(coordinator: InboxCoordinator(store: store))
        share.pictures = { [unowned self] in images }
        share.serviceEnabled = { _ in true }
        share.lookup = NoLookup()
        let asked = Asked()
        share.tideIn = { _ in await asked.add(); return tide }
        share.tideLink = { _ in link }
        share.takeShares(from: defaults, directory: incoming)
        for _ in 0..<100 where defaults.data(forKey: OpenInInbox.readingKey) != nil || store.items.isEmpty {
            try await Task.sleep(for: .milliseconds(20))
        }
        await images.idle()
        let times = await asked.times
        return (share, defaults, incoming, { times })
    }

    private actor Asked {
        var times = 0
        func add() { times += 1 }
    }

    private final class NoLookup: MusicLinkLookup {
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { nil }
    }

    func test_should_keepTheSong_whenOnePictureSharedInCarriesItsCode() async throws {
        let done = try await taking(["a"], tide: 4242, link: "https://music.apple.com/jp/song/4242")
        XCTAssertEqual(store.items.map(\.entry.linkUrl), ["https://music.apple.com/jp/song/4242"])
        XCTAssertEqual(store.items.first?.entry.kind, .song)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: done.incoming.path), [], "its copy goes")
        XCTAssertTrue(done.share.takeShares(from: done.defaults, directory: done.incoming).isEmpty)
    }

    func test_should_keepThePicture_whenItHasNoCode_orItCantBeLookedUp() async throws {
        for tide in [nil, 4242] as [Int64?] {
            let before = store.items.count
            let done = try await taking(["a"], tide: tide, link: nil)
            XCTAssertEqual(done.asked(), 1)
            XCTAssertEqual(store.items.map(\.entry.kind), Array(repeating: .image, count: max(before, 1)), "the same picture again is one entry")
            XCTAssertNil(done.defaults.data(forKey: OpenInInbox.readingKey))
        }
    }

    func test_should_notLookForCodes_inSeveralPicturesSharedTogether() async throws {
        let done = try await taking(["a", "b"], tide: 4242, link: "https://music.apple.com/jp/song/4242")
        for _ in 0..<100 where store.pictures(store.items.first?.entry.id ?? "").shown.count < 2 { try await Task.sleep(for: .milliseconds(20)) }
        XCTAssertEqual(done.asked(), 0)
        XCTAssertEqual(store.items.map(\.entry.kind), [.image])
        XCTAssertEqual(widths(store.items[0].entry.id), [60, 61])
    }

    /// Yoin closed over a picture it was reading: the next start keeps it as it is, without reading it again.
    func test_should_loseNoPicture_whenClosedWhileReadingIt() async throws {
        let done = try await taking(["a"], tide: 4242, link: "https://music.apple.com/jp/song/4242", left: true)
        XCTAssertEqual(done.asked(), 0)
        XCTAssertEqual(store.items.map(\.entry.kind), [.image])
        XCTAssertNil(done.defaults.data(forKey: OpenInInbox.readingKey))
    }
}
