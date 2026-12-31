import XCTest
import YoinShared
@testable import Yoin

/// What was copied in another app and came back to a picture (YOI-243; Android CopiedIntoPicturesTest): its songs on the
/// list, its links beside them; and how it is kept, by this build and past an older one.
@MainActor
final class InboxCopiedTests: XCTestCase {
    private var dir: URL!
    private var file: URL { dir.appendingPathComponent("Inbox/inbox.json") }
    private var copiedFile: URL { dir.appendingPathComponent("Inbox/copied.json") }
    private var store: InboxStore!
    private var images: InboxImages!
    private let services = Services()

    /// The accounts' searches and the links' services, all made up.
    @MainActor private final class Services: MusicLinkLookup {
        var online = true
        var songs: [(id: String, title: String, artist: String)] = []
        var codes: [String: String] = [:]
        var resolvesTo = OpenInLink.Kind.album
        private(set) var metadataReads = 0

        func resolve(_ link: OpenInLink) async -> OpenInLink? {
            online ? OpenInLink.parse("https://open.spotify.com/\(resolvesTo == .track ? "track" : "album")/7g8H9i0JkL1a2B3c4D5e6F") : nil
        }

        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? {
            metadataReads += 1
            guard online else { return nil }
            return MusicLinkMetadata(kind: link.kind, title: "\(link.kind.rawValue) name", artist: "Otto Vale", isrc: codes[link.id],
                                     artworkUrl: URL(string: "https://covers.example/\(link.id).jpg"))
        }
    }

    private struct Offline: Error {}

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-copied-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        open()
    }

    override func tearDown() async throws { try? FileManager.default.removeItem(at: dir) }

    /// Yoin started: the store read from the file.
    private func open() {
        let defaults = UserDefaults(suiteName: "inbox-copied-\(UUID().uuidString)")!
        store = InboxStore(fileURL: file, entitlement: InboxEntitlement(defaults: defaults, mode: .unlimited), center: NotificationCenter())
        images = InboxImages(store: store, directory: dir)
        images.copied.lookup = services
        let accounts = [InboxAccount(id: "nav", provider: "subsonic", name: "Server"), InboxAccount(id: "sp", provider: "spotify", name: "Spotify")]
        images.finder = InboxImageFinder(accounts: { accounts }, search: { [services] account, _ in
            guard services.online else { throw Offline() }
            return account.id == "sp" ? [] : services.songs.map {
                ImageSearchHit(profileId: account.id, provider: account.provider, mediaId: $0.id, title: $0.title, artist: $0.artist)
            }
        }, byCode: { [services] account, code in
            account.id == "nav" && services.online ? [ImageSearchHit(profileId: "nav", provider: "subsonic", mediaId: "by-\(code)", title: "x", artist: "y")] : []
        }, sleep: { _ in })
    }

    private func picture(_ songs: ImageSong...) -> String {
        let kept = store.keepImages([InboxNewPicture(hash: "h") { id in
            InboxImage(entryId: id, fileName: "h.png", mimeType: "image/png", width: 1080, height: 2400, sizeBytes: 1, contentHash: "h",
                       screenshot: true, appName: nil, textState: .read, text: "", readAt: 1, songsState: .checked, songs: songs, checkedAt: 1)
        }], origin: .picked, appName: nil, copyExists: { _ in true })
        return kept.result.entryId
    }

    private func read(_ key: String, _ title: String, _ artist: String? = nil) -> ImageSong {
        ImageSong(key: key, candidateTitle: title, candidateArtist: artist, state: .notFound)
    }

    private func found(_ title: String, _ artist: String?, as name: String, by: String, id: String) -> ImageSong {
        ImageSong(key: "\(title)|", candidateTitle: title, candidateArtist: artist, state: .found, lines: [2], profileId: "nav",
                  provider: "subsonic", mediaId: id, title: name, artist: by)
    }

    private func bring(_ id: String, _ text: String) -> CopiedIntoPictures.Arrival {
        images.copied.bring(id, YoinCopiedTextReader.shared.read(text: text), text: text)
    }

    private func names(_ id: String) -> [String] {
        store.pictures(id).songs.map { [$0.song.calledTitle, $0.song.calledArtist].compactMap { $0 }.joined(separator: " / ") }
    }

    private func links(_ id: String) -> [CopiedLink] { store.copied(of: id).compactMap(\.link) }

    private func look(_ id: String, _ key: String, in account: String = "nav") async {
        await images.lookUp(id, key: key, profileId: account, justAdded: true)
    }

    private let list = "以下の通りです。\n1. 夜の庭 / 白瀬ナギ\n2. Citron / Otto Vale\n3. Glass Harbour / The Paper Lamps"
    private let album = "https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL"
    private let track = "https://open.spotify.com/track/7k8L9m0N1o2P3q4R5s6T7u"

    // MARK: Songs

    func test_should_putEverySongOnTheListInOrder_andTakeThemAllBack_when_aTextComesBack() async throws {
        let id = picture(read("slow tram|", "Slow Tram"))
        services.online = false
        let arrival = bring(id, list)
        XCTAssertEqual(names(id), ["夜の庭 / 白瀬ナギ", "Citron / Otto Vale", "Glass Harbour / The Paper Lamps", "Slow Tram"])
        XCTAssertEqual(arrival.songs.count, 3)
        for key in arrival.songs { await look(id, key) }
        XCTAssertEqual(images.lookUps.unanswered.count, 3, "no network: they stay, and are looked for later")
        XCTAssertEqual(names(id).count, 4)
        XCTAssertEqual(store.copied(of: id).map { $0.text?.text }, [list], "as it was copied")

        images.copied.takeBack(arrival)
        XCTAssertEqual(names(id), ["Slow Tram"])
        XCTAssertEqual(store.copied(of: id), [])
    }

    func test_should_doubleNoSong_when_itIsOnTheListAlready() {
        let citron = found("Citron", "Otto Vale", as: "Citron", by: "Otto Vale", id: "c")
        let id = picture(citron)
        let mine = images.add(id, .added("Glass Harbour The Paper Lamps"))
        let arrival = bring(id, list)
        XCTAssertEqual(names(id).count, 3, "the one read is in its place in the text; the listener's own stays where it is")
        XCTAssertEqual(arrival.there, [mine.key])
        XCTAssertEqual(store.pictures(id).songs.first { $0.song.calledTitle == "Citron" }?.song.mediaId, "c", "what was found is known still")

        XCTAssertFalse(bring(id, list).isNew, "the same text again brings nothing")
        XCTAssertEqual(store.copied(of: id).count, 1)

        images.copied.takeBack(arrival)
        XCTAssertEqual(Set(store.pictures(id).songs.map(\.key)), [mine.key, citron.key])
    }

    func test_should_takeInTheSongRead_when_theLookUpTellsTheyAreOne() async {
        let id = picture(found("Glas Harbor", nil, as: "Glass Harbour", by: "The Paper Lamps", id: "g"), read("x|", "Something Else"))
        services.songs = [("g", "Glass Harbour (Live)", "The Paper Lamps")]
        let arrival = bring(id, "1. Citron / Otto Vale\n2. Glass Harbour (Live) / The Paper Lamps")
        await look(id, arrival.songs[1])
        let songs = store.pictures(id).songs
        XCTAssertEqual(songs.map(\.song.calledTitle), ["Citron", "Glass Harbour (Live)", "Something Else"])
        XCTAssertEqual(songs[1].song.mediaId, "g")
        XCTAssertTrue(songs[1].song.also.contains { $0.lines == [2] }, "it is named where the misread one was")

        images.copied.takeBack(arrival)
        XCTAssertEqual(Set(store.pictures(id).songs.map(\.song.candidateTitle)), ["Glas Harbor", "Something Else"])
    }

    func test_should_beOneSong_when_theOneReadWasFoundAsAnotherRelease() async {
        // Read with a letter wrong in the artist, found as a remaster; the text would find the first release.
        let remaster = found("Citron", "0tt0 Va1e", as: "Citron (Remastered 2014)", by: "Otto Vale", id: "r")
        // Known by a name in other letters: only the look-up tells.
        let abroad = found("Glass Harb0ur", nil, as: "Glass Harbour (Remastered 2019)", by: "ザ・ペーパーランプス", id: "m")
        // Another recording, and one by somebody else: songs of their own.
        let live = found("Citron (Live)", "Otto Vale", as: "Citron (Live)", by: "Otto Vale", id: "l")
        let other = found("Citron cover", nil, as: "Citron", by: "Mara Lind", id: "o")
        let id = picture(remaster, abroad, live, other)
        services.songs = [("g", "Glass Harbour", "ザ・ペーパーランプス")]
        let arrival = bring(id, "1. Glass Harbour / ザ・ペーパーランプス\n2. Citron / Otto Vale")
        await look(id, arrival.songs[0])
        let songs = store.pictures(id).songs
        XCTAssertEqual(songs.map(\.song.calledTitle), ["Glass Harbour", "Citron", "Citron (Live) Otto Vale", "Citron cover"])
        XCTAssertEqual(songs[1].song.mediaId, "r", "what was found is known still")

        images.copied.takeBack(arrival)
        XCTAssertEqual(Set(store.pictures(id).songs.map(\.song.mediaId)), ["r", "m", "l", "o"])
    }

    func test_should_beOneSong_when_onlyTheLookUpTellsTheArtistsAreOne() async {
        let id = picture(found("Glass Harb0ur", nil, as: "Glass Harbour (Remastered 2019)", by: "Paper Lamps", id: "m"))
        services.songs = [("g", "Glass Harbour", "Paper Lamps")]
        let arrival = bring(id, "1. Glass Harbour / Paper Lamps Trio\n2. Citron / Otto Vale")
        XCTAssertEqual(names(id).count, 3, "not sure yet")
        await look(id, arrival.songs[0])
        XCTAssertEqual(store.pictures(id).songs.map(\.song.calledTitle), ["Glass Harbour", "Citron"])
        XCTAssertEqual(store.pictures(id).songs[0].song.mediaId, "g")
    }

    // MARK: The text, split again

    func test_should_lookOnlyForWhatIsNew_when_theTextIsSplitAgain() async throws {
        let id = picture()
        let arrival = bring(id, list)
        services.songs = [("n", "夜の庭", "白瀬ナギ")]
        await look(id, arrival.songs[0])
        let thing = try XCTUnwrap(store.copied(of: id).first)
        let text = try XCTUnwrap(thing.text)
        // The second turned round, the third left out.
        let now = text.swapped(2).toggled(3)
        XCTAssertEqual(images.copied.split(thing.id, now).count, 1)
        XCTAssertEqual(names(id), ["夜の庭 / 白瀬ナギ", "Otto Vale / Citron"])
        XCTAssertEqual(store.pictures(id).songs.first?.song.mediaId, "n")
        XCTAssertEqual(store.copied(of: id).first?.text, now)
        // The text's own order, whenever a line came on.
        images.copied.split(thing.id, text.by(.auto))
        XCTAssertEqual(store.pictures(id).songs.map(\.song.calledTitle), ["夜の庭", "Citron", "Glass Harbour"])
    }

    func test_should_leaveTheTextAsTheListenerLeftIt_when_itIsCopiedAgain() throws {
        let id = picture()
        let arrival = bring(id, list)
        let text = try XCTUnwrap(store.book.copied[arrival.id!]?.text)
        let left = try XCTUnwrap(text.lines.firstIndex { $0.title == "Citron" }), turned = try XCTUnwrap(text.lines.firstIndex { $0.title == "Glass Harbour" })
        images.copied.split(arrival.id!, text.toggled(left).swapped(turned))
        let songs = names(id), kept = store.copied(of: id)
        XCTAssertEqual(songs, ["夜の庭 / 白瀬ナギ", "The Paper Lamps / Glass Harbour"])

        let again = bring(id, list.replacingOccurrences(of: "\n", with: " \r\n") + "\n")
        XCTAssertFalse(again.isNew)
        XCTAssertEqual(again.there, [arrival.id!], "the text itself is what is there")
        XCTAssertEqual(names(id), songs)
        XCTAssertEqual(store.copied(of: id), kept)

        XCTAssertTrue(bring(id, "\(list)\n4. Slow Tram / June Alder").isNew, "one line more is another text")
        XCTAssertEqual(store.copied(of: id).count, 2)
        _ = images.copied.removeText(arrival.id!)
        XCTAssertTrue(bring(id, list).isNew, "taken off, it comes as new")
    }

    func test_should_putALineRight_when_itIsJoinedCutOrTurnedRound() throws {
        let text = CopiedText(text: list, lines: []).by(.auto)
        XCTAssertEqual(text.lines.map(\.title), [nil, "夜の庭", "Citron", "Glass Harbour"])
        XCTAssertEqual(text.toggled(0).lines[0].title, "以下の通りです。", "a line about the list is a title once it is taken")
        XCTAssertEqual(text.swapped(2).lines[2].title, "Otto Vale")
        let torn = CopiedText(text: "Paper Moonrise\nHalf Lantern", lines: ["Paper Moonrise", "Half Lantern"].map { CopiedLine(text: $0, title: $0) })
        XCTAssertEqual(torn.joined(0).lines.map { [$0.title, $0.artist] }, [["Paper Moonrise", "Half Lantern"]])
        let line = text.lines[2].text
        let cut = text.cut(2, from: try XCTUnwrap(line.range(of: "Otto")).lowerBound.utf16Offset(in: line))
        XCTAssertEqual(cut.lines.count, 5)
        XCTAssertEqual(cut.lines[2...3].map { [$0.title, $0.artist] }, [["Citron", nil], ["Otto Vale", nil]])
        XCTAssertEqual(text.cut(2, from: 0), text, "nothing on one side: no cut")
        XCTAssertEqual(text.by(.wholeLine).lines.compactMap(\.title).filter { $0.contains("Citron") }, ["Citron / Otto Vale"])
    }

    func test_should_untickItsLine_when_aSongOfATextIsTakenOff_andTickIt_when_itIsBack() throws {
        let id = picture()
        let arrival = bring(id, list)
        let key = arrival.songs[1]
        let torn = try XCTUnwrap(images.remove(id, key: key))
        images.copied.tick(arrival.id!, key: key, on: false)
        XCTAssertEqual(store.book.copied[arrival.id!]?.text?.picked, 2)
        images.putBack(id, torn)
        images.copied.tick(arrival.id!, key: key, on: true)
        XCTAssertEqual(store.book.copied[arrival.id!]?.text?.picked, 3)
        XCTAssertEqual(names(id).count, 3)
    }

    func test_should_bringTheTextAndItsSongsBack_when_itsRemovalIsUndone() throws {
        let id = picture()
        let arrival = bring(id, list)
        let was = names(id), kept = store.copied(of: id)
        let undo = try XCTUnwrap(images.copied.removeText(arrival.id!))
        XCTAssertEqual(names(id), [])
        XCTAssertEqual(undo(), arrival.songs, "looked for again")
        XCTAssertEqual(names(id), was)
        XCTAssertEqual(store.copied(of: id), kept)
    }

    // MARK: Links

    func test_should_keepTheAlbumBesideTheSongs_andReadItsName_when_theNetworkIsBack() async {
        let id = picture()
        services.online = false
        let arrival = bring(id, "Listen to this! \(album)")
        await images.copied.read(id)
        XCTAssertEqual(names(id), [])
        XCTAssertEqual(links(id).map { [$0.host, $0.title] }, [["open.spotify.com", nil]])

        services.online = true
        await images.copied.readAll()
        XCTAssertEqual(links(id).map(\.title), ["album name"])
        XCTAssertEqual(links(id).first?.music?.kind, .album)
        let reads = services.metadataReads
        await images.copied.readAll()
        XCTAssertEqual(services.metadataReads, reads, "read once")
        XCTAssertFalse(bring(id, album).isNew, "once")

        images.copied.takeBack(arrival)
        XCTAssertEqual(links(id), [])
    }

    func test_should_followAShortLink_when_itIsRead() async {
        let id = picture()
        _ = bring(id, "https://spotify.link/AbCdEfGh")
        await images.copied.read(id)
        XCTAssertEqual(links(id).map(\.url), ["https://open.spotify.com/album/7g8H9i0JkL1a2B3c4D5e6F"])
        XCTAssertEqual(links(id).map(\.title), ["album name"])
    }

    func test_should_beASong_when_aShortLinkLeadsToOne() async {
        let id = picture()
        services.resolvesTo = .track
        _ = bring(id, "https://spotify.link/AbCdEfGh")
        await images.copied.read(id)
        XCTAssertEqual(links(id), [])
        XCTAssertEqual(names(id), ["track name / Otto Vale"])
    }

    func test_should_beASong_when_aSongsLinkComesBack() async throws {
        let id = picture()
        let arrival = bring(id, "\(track)?si=1")
        let key = try XCTUnwrap(arrival.songs.first)
        XCTAssertEqual(names(id), ["open.spotify.com"])
        await look(id, key, in: "sp")
        let song = try XCTUnwrap(store.pictures(id).songs.first?.song)
        XCTAssertEqual(song.inAccount("sp").mediaId, "7k8L9m0N1o2P3q4R5s6T7u", "the account on its service has that very song")
        XCTAssertEqual(names(id), ["track name / Otto Vale"])
        XCTAssertNil(song.answers["nav"])
        images.copied.takeBack(arrival)
        XCTAssertEqual(names(id), [])
    }

    func test_should_findALinksSongElsewhere_byItsCode_orItsNames() async throws {
        let id = picture()
        services.codes = ["7k8L9m0N1o2P3q4R5s6T7u": "XX0000000001"]
        let key = try XCTUnwrap(bring(id, track).songs.first)
        await look(id, key)
        XCTAssertEqual(store.pictures(id).songs.first?.song.answers["nav"]?.mediaId, "by-XX0000000001")

        services.songs = [("t", "track name", "Otto Vale")]
        let second = try XCTUnwrap(bring(id, "https://open.spotify.com/track/1k8L9m0N1o2P3q4R5s6T7u").songs.first)
        await images.lookUp(id, key: second, profileId: "nav")
        XCTAssertEqual(store.pictures(id).song(second)?.song.answers["nav"]?.mediaId, "t")
    }

    func test_should_leaveALinksSongForLater_when_itCannotBeRead() async throws {
        let id = picture()
        services.online = false
        let key = try XCTUnwrap(bring(id, track).songs.first)
        await look(id, key)
        XCTAssertEqual(images.lookUps.unanswered.map(\.key), [key])
        services.online = true
        images.retryUnreached()
        for _ in 0..<200 where store.pictures(id).songs.first?.song.answers["nav"] == nil { try await Task.sleep(for: .milliseconds(5)) }
        XCTAssertEqual(names(id), ["track name / Otto Vale"])
        XCTAssertEqual(images.lookUps.unanswered, [])
    }

    // MARK: How it is kept

    func test_should_haveItAll_when_yoinStartsAgain() async throws {
        let id = picture(read("slow tram|", "Slow Tram"))
        _ = bring(id, "\(list)\n\(album)")
        _ = bring(id, track)
        await images.copied.read(id)
        let was = store.book
        await store.written()
        open()
        XCTAssertEqual(store.book, was)
        XCTAssertEqual(store.copied(of: id).count, 2)
    }

    func test_should_writeNoFileOfItsOwn_when_nothingCameBack() async {
        _ = picture()
        await store.written()
        XCTAssertTrue(FileManager.default.fileExists(atPath: file.path))
        XCTAssertFalse(FileManager.default.fileExists(atPath: copiedFile.path))
    }

    /// A build that knows neither `copied.json` nor what a song has of it writes the Inbox's file again.
    func test_should_loseNothing_when_anOlderBuildWritesTheInboxMeanwhile() async throws {
        let id = picture()
        _ = bring(id, "\(list)\n\(album)")
        _ = bring(id, track)
        await images.copied.read(id)
        await store.written()
        let was = store.book
        var json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [String: Any])
        var pictures = try XCTUnwrap(json["images"] as? [String: [String: Any]])
        for (key, picture) in pictures {
            pictures[key]?["songs"] = (picture["songs"] as? [[String: Any]])?.map { song in
                var song = song
                XCTAssertNotNil(song["from"] ?? song["link"])
                for own in ["from", "swappable", "link"] { song[own] = nil }
                // What that build makes of a song put there by hand without words.
                song["words"] = song["candidateTitle"]
                return song
            }
        }
        json["images"] = pictures
        try JSONSerialization.data(withJSONObject: json).write(to: file)
        open()
        XCTAssertEqual(store.book, was)
    }

    func test_should_openAStoreWithoutIt_andOneThatIsDamaged() async throws {
        let id = picture(read("slow tram|", "Slow Tram"))
        _ = bring(id, list)
        _ = bring(id, album)
        await store.written()
        var json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: copiedFile)) as? [String: Any])
        var things = try XCTUnwrap(json["things"] as? [[String: Any]])
        let text = try XCTUnwrap(things.firstIndex { $0["text"] != nil })
        things[1 - text]["id"] = 7
        json["things"] = things
        try JSONSerialization.data(withJSONObject: json).write(to: copiedFile)
        open()
        XCTAssertEqual(store.copied(of: id).map { $0.text?.text }, [list], "one that can't be read loses only itself")
        try FileManager.default.removeItem(at: copiedFile)
        open()
        XCTAssertEqual(store.copied(of: id), [])
        XCTAssertEqual(names(id).count, 4)
    }

    /// Yoin was stopped, or the disk full, after `copied.json` was written and before `inbox.json`.
    func test_should_bringTheSongsOfATextBack_when_onlyItsOwnFileWasWritten() async throws {
        let id = picture(read("slow tram|", "Slow Tram"))
        await store.written()
        let before = try Data(contentsOf: file)
        let arrival = bring(id, list)
        let all = names(id)
        XCTAssertEqual(arrival.songs.count, 3)
        images.copied.tick(try XCTUnwrap(arrival.id), key: arrival.songs[1], on: false)
        await store.written()
        for _ in 0..<2 {
            try before.write(to: file)
            open()
            XCTAssertEqual(names(id), [all[0], all[2], all[3]], "but for the line left out")
            XCTAssertEqual(store.pictures(id).songs.first?.song.from, arrival.id)
            await store.written()
        }
        XCTAssertFalse(bring(id, list).isNew)
        // One of its songs is there: so was the rest, and it went since.
        store.editSongs(id) { $0.edited($0.rows.map(\.id)) { $0.songs.filter { $0.key != arrival.songs[0] } } }
        await store.written()
        open()
        XCTAssertEqual(names(id), [all[2], all[3]])
        // All of them turned out to be songs that were there already: they are no songs of the text any more.
        store.editSongs(id) { $0.edited($0.rows.map(\.id)) { $0.songs.filter { $0.from == nil } } }
        await store.written()
        open()
        XCTAssertEqual(names(id), ["Slow Tram"])
    }

    func test_should_goWithThePictures() async {
        let id = picture()
        _ = bring(id, list)
        _ = store.delete(id)
        XCTAssertEqual(store.copied(of: id).count, 1, "its Undo is still there")
        store.purge(id)
        XCTAssertEqual(store.book.copied, [:])
        await store.written()
        open()
        XCTAssertEqual(store.book.copied, [:])
    }
}
