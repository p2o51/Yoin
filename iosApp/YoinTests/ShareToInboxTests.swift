import XCTest
import YoinShared
@testable import Yoin

/// Share to Yoin saves to the Inbox (Android #493 / YOI-46, ShareToInboxTest): the extension's queue and glance,
/// keeping a link before it is read, reading and matching, dedupe, the cap and playlists.
@MainActor
final class ShareToInboxTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0
    private var finds: [String] = []

    private final class FakeLookup: MusicLinkLookup {
        var meta: [String: MusicLinkMetadata] = [:]
        var redirects: [String: OpenInLink] = [:]
        var reads = 0
        func resolve(_ link: OpenInLink) async -> OpenInLink? { redirects[link.url] ?? link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? {
            reads += 1
            return meta[link.canonicalUrl]
        }
    }

    private func makeShare(_ lookup: FakeLookup) -> ShareToInbox {
        let defaults = UserDefaults(suiteName: "share-inbox-tests-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .cap10))
        store.clock = { [unowned self] in clock += 1_000; return clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        let c = InboxCoordinator(store: store)
        c.accounts = { [InboxAccount(id: "p1", provider: "subsonic", name: "Server")] }
        c.activeId = { "p1" }
        c.find = { [unowned self] entry, account in
            finds.append(entry.title)
            return InboxFound(match: InboxMatch(provider: account.provider, state: .notFound))
        }
        let share = ShareToInbox(coordinator: c)
        share.lookup = lookup
        share.serviceEnabled = { _ in true }
        return share
    }

    private func settle() async {
        for _ in 0..<20 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(50))
    }

    private let album = "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa"
    private let playlist = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"

    // MARK: The extension's hand-off

    func test_should_keepEveryShare_inOrder_untilTaken() {
        let defaults = UserDefaults(suiteName: "share-queue-\(UUID().uuidString)")!
        OpenInInbox.enqueue("one", into: defaults)
        OpenInInbox.enqueue("two", into: defaults)
        XCTAssertEqual(OpenInInbox.takeQueued(from: defaults), ["one", "two"])
        XCTAssertEqual(OpenInInbox.takeQueued(from: defaults), [], "taken once")
        (0..<30).forEach { OpenInInbox.enqueue("s\($0)", into: defaults) }
        XCTAssertEqual(OpenInInbox.takeQueued(from: defaults).count, OpenInInbox.queueLimit)
        OpenInInbox.enqueue("old", now: Date(timeIntervalSinceNow: -40 * 24 * 3600), into: defaults)
        XCTAssertEqual(OpenInInbox.takeQueued(from: defaults), [], "a month-old share is dropped")
    }

    /// Pictures shared together stay together, whatever came between; those an older extension left have no share.
    func test_should_putThePicturesOfOneShareTogether() throws {
        let files = [("image-1", "a"), ("image-2", nil), ("image-3", "b"), ("image-4", "a"), ("image-5", nil)].map {
            OpenInInbox.IncomingFile(url: URL(fileURLWithPath: "/tmp/\($0.0).png"), name: $0.0, share: $0.1)
        }
        XCTAssertEqual(ShareToInbox.shares(of: files).map { $0.map(\.name) },
                       [["image-1", "image-4"], ["image-2"], ["image-3"], ["image-5"]])
        XCTAssertTrue(files.allSatisfy(\.isImage))
        let old = Data(#"[{"copy":"image-9.png","name":"Old","at":1}]"#.utf8)
        XCTAssertNil(try JSONDecoder().decode([OpenInInbox.QueuedFile].self, from: old).first?.share)
    }

    func test_should_glanceTheServiceAndKind_fromMessyText() {
        XCTAssertEqual(OpenInInbox.glance("Check this out! \(playlist)?si=abc"),
                       OpenInInbox.Glance(service: "Spotify", kind: .playlist))
        XCTAssertEqual(OpenInInbox.glance("https://music.apple.com/jp/album/x/123?i=456")?.kind, .song)
        XCTAssertEqual(OpenInInbox.glance("https://music.apple.com/us/album/x/123")?.kind, .album)
        XCTAssertEqual(OpenInInbox.glance("分享 林间 的单曲《夜航》 https://music.163.com/song?id=1")?.service, "NetEase")
        XCTAssertNil(OpenInInbox.glance("no link here"))
        XCTAssertNil(OpenInInbox.glance("https://example.com/album/1"))
    }

    // MARK: Saving

    func test_should_saveBeforeReading_thenFillAndMatch() async {
        let lookup = FakeLookup()
        lookup.meta[album] = MusicLinkMetadata(kind: .album, title: "Low Tide Static", artist: "Kiri Ono",
                                               artworkUrl: URL(string: "https://i.scdn.co/image/x"))
        let share = makeShare(lookup)
        guard case .saved(let id, again: false) = share.save("Listen: \(album)") else { return XCTFail() }
        let kept = share.coordinator.store.entry(id)
        XCTAssertEqual(kept?.origin, .shared)
        XCTAssertEqual(kept?.linkUrl, album)
        await settle()
        let read = share.coordinator.store.entry(id)
        XCTAssertEqual(read?.title, "Low Tide Static")
        XCTAssertEqual(read?.kind, .album)
        XCTAssertFalse(read?.pending ?? true)
        XCTAssertEqual(finds, ["Low Tide Static"], "a song or an album is matched once read")
    }

    func test_should_keepAPlaylistAsOneEntry_notMatched_openedFromItsRow() async {
        let lookup = FakeLookup()
        lookup.meta[playlist] = MusicLinkMetadata(kind: .playlist, title: "Peaceful Piano", artist: "Spotify")
        let share = makeShare(lookup)
        guard case .saved(let id, _) = share.save(playlist) else { return XCTFail() }
        await settle()
        let e = share.coordinator.store.entry(id)
        XCTAssertEqual(e?.kind, .playlist)
        XCTAssertEqual(share.coordinator.store.load, 1)
        XCTAssertTrue(e?.opensFromLink ?? false)
        XCTAssertTrue(finds.isEmpty, "a playlist lives on one service: never matched")
    }

    func test_should_bringTheSameLinkBack_asAlreadyInTheInbox() async {
        let lookup = FakeLookup()
        let share = makeShare(lookup)
        guard case .saved(let first, again: false) = share.save(album) else { return XCTFail() }
        share.coordinator.store.add(InboxDraft(kind: .song, title: "Other", artist: "X", origin: .searched))
        guard case .saved(let second, again: true) = share.save("again \(album)?si=1") else { return XCTFail() }
        XCTAssertEqual(first, second)
        XCTAssertEqual(share.coordinator.store.items.first?.entry.id, first, "back to the top")
    }

    func test_should_staySavedAsALink_whenItCantBeRead() async {
        let share = makeShare(FakeLookup())
        guard case .saved(let id, _) = share.save(album) else { return XCTFail() }
        await settle()
        let e = share.coordinator.store.entry(id)
        XCTAssertTrue(e?.pending ?? false)
        XCTAssertEqual(InboxCopy.title(e!), String(format: NSLocalizedString("inbox.source.link %@", value: "%@ link", comment: ""), "Spotify"))
        XCTAssertTrue(finds.isEmpty)
        XCTAssertEqual(share.coordinator.store.pendingLinks.map(\.id), [id])
    }

    func test_should_joinAnEntryKeptAnotherWay_andGiveBackTheRoom() async {
        let lookup = FakeLookup()
        lookup.meta[album] = MusicLinkMetadata(kind: .album, title: "Low Tide Static", artist: "Kiri Ono")
        let share = makeShare(lookup)
        let store = share.coordinator.store
        store.add(InboxDraft(kind: .album, title: "Low Tide Static", artist: "Kiri Ono", origin: .searched))
        (1...9).forEach { store.add(InboxDraft(kind: .song, title: "S\($0)", artist: "A", origin: .searched)) }
        XCTAssertTrue(store.full)
        guard case .saved(let id, again: false) = share.save(album) else { return XCTFail() }
        // The kept link pushed the oldest (the album itself) off…
        await settle()
        // …and, read, it is that album: one entry, back on top with the link, and nothing lost.
        XCTAssertNil(store.entry(id))
        XCTAssertEqual(store.items.first?.entry.title, "Low Tide Static")
        XCTAssertEqual(store.items.first?.entry.linkUrl, album)
        XCTAssertEqual(store.items.count, 10)
    }

    // MARK: The Open in Yoin card's 加入收件箱 on a playlist or an artist (YOI-233)

    private func prompt(_ url: String, serial: Int = 1, title: String? = nil) throws -> OpenInPrompt {
        let link = try XCTUnwrap(OpenInLink.findFirst(url), url)
        return OpenInPrompt(serial: serial, link: link, way: .external(link.canonicalUrl),
                            metadata: title.map { MusicLinkMetadata(kind: link.kind, title: $0, artist: "Mira Sol") })
    }

    func test_should_keepThePlaylistAsSharingDoes_beforeItsTitleIsRead_thenNameTheReceipt() async throws {
        let lookup = FakeLookup()
        lookup.meta[playlist] = MusicLinkMetadata(kind: .playlist, title: "Late Trains", artist: "Mira Sol")
        let shared = makeShare(lookup)
        _ = shared.save(playlist)
        await settle()
        let share = makeShare(lookup)
        let store = share.coordinator.store
        let inbox = OpenInToInbox(share: share)
        let card = try prompt("\(playlist)?si=abc")
        XCTAssertTrue(inbox.canAdd(card))
        inbox.add(card, serviceName: "Spotify")
        XCTAssertEqual(inbox.added?.title, "", "kept at once, not read yet")
        inbox.add(card, serviceName: "Spotify")
        XCTAssertEqual(store.items.count, 1, "a second tap adds nothing")
        await settle()
        XCTAssertEqual(inbox.added?.title, "Late Trains")
        let (mine, theirs) = (try XCTUnwrap(store.items.first?.entry), try XCTUnwrap(shared.coordinator.store.items.first?.entry))
        XCTAssertEqual(mine.kind, theirs.kind)
        XCTAssertEqual(mine.linkUrl, theirs.linkUrl)
        XCTAssertEqual(mine.title, theirs.title)
        XCTAssertEqual(mine.origin, theirs.origin)
        XCTAssertEqual(mine.originService, theirs.originService)
        inbox.undo(1)
        XCTAssertNil(inbox.added)
        XCTAssertTrue(store.items.isEmpty)
    }

    func test_should_keepAQqPlaylist_withoutTheSharersId() throws {
        let share = makeShare(FakeLookup())
        let inbox = OpenInToInbox(share: share)
        inbox.add(try prompt("https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?"
            + "platform=11&hosteuin=oSynthetic0000**&id=7326220501"), serviceName: "QQ Music")
        let url = try XCTUnwrap(share.coordinator.store.items.first?.entry.linkUrl)
        XCTAssertTrue(url.contains("7326220501"))
        XCTAssertFalse(url.contains("hosteuin"))
    }

    func test_should_undoWhileTheLinkIsStillRead_andLeaveNothing() async throws {
        let lookup = FakeLookup()
        lookup.meta[playlist] = MusicLinkMetadata(kind: .playlist, title: "Late Trains", artist: "Mira Sol")
        let share = makeShare(lookup)
        let inbox = OpenInToInbox(share: share)
        inbox.add(try prompt(playlist), serviceName: "Spotify")
        inbox.undo(1)
        await settle()
        XCTAssertNil(inbox.added)
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
    }

    func test_should_putAnEntryKeptBefore_backInItsPlace_withTheTitleReadSince() async throws {
        let lookup = FakeLookup()
        let share = makeShare(lookup)
        let store = share.coordinator.store
        _ = share.save(playlist)
        await settle()
        store.add(InboxDraft(kind: .song, title: "Other", artist: "X", origin: .searched))
        let before = try XCTUnwrap(store.pendingLinks.first)
        lookup.meta[playlist] = MusicLinkMetadata(kind: .playlist, title: "Late Trains", artist: "Mira Sol")
        let inbox = OpenInToInbox(share: share)
        inbox.add(try prompt(playlist), serviceName: "Spotify")
        await settle()
        XCTAssertEqual(store.items.count, 2, "no second entry")
        XCTAssertEqual(store.items.first?.entry.title, "Late Trains")
        inbox.undo(1)
        XCTAssertEqual(store.items.map(\.entry.title), ["Other", "Late Trains"])
        XCTAssertEqual(store.entry(before.id)?.listedAt, before.listedAt)
    }

    func test_should_putBackTheEntryALinkJoined_whenUndone() async throws {
        let lookup = FakeLookup()
        lookup.meta[playlist] = MusicLinkMetadata(kind: .playlist, title: "Late Trains", artist: "Mira Sol")
        let share = makeShare(lookup)
        let store = share.coordinator.store
        store.add(InboxDraft(kind: .playlist, title: "Late Trains", artist: "Mira Sol", origin: .searched))
        let other = try XCTUnwrap(store.items.first?.entry)
        store.add(InboxDraft(kind: .song, title: "Other", artist: "X", origin: .searched))
        let inbox = OpenInToInbox(share: share)
        inbox.add(try prompt(playlist), serviceName: "Spotify")
        await settle()
        XCTAssertEqual(store.items.map(\.entry.id).first, other.id, "one entry, on top")
        XCTAssertEqual(store.items.count, 2)
        inbox.undo(1)
        XCTAssertEqual(store.entry(other.id), other)
        XCTAssertEqual(store.items.map(\.entry.title), ["Other", "Late Trains"])
    }

    func test_should_keepAnArtist_andLeaveAnUnansweredOneAsALink() async throws {
        let share = makeShare(FakeLookup())
        let inbox = OpenInToInbox(share: share)
        inbox.add(try prompt("https://music.apple.com/us/artist/synthetic/1000000001", title: "Mira Sol"), serviceName: "Apple Music")
        XCTAssertEqual(inbox.added?.title, "Mira Sol", "the card had read it")
        await settle()
        let kept = try XCTUnwrap(share.coordinator.store.items.first?.entry)
        XCTAssertEqual(kept.kind, .artist)
        XCTAssertTrue(kept.pending)
        XCTAssertEqual(inbox.added?.result.entryId, kept.id)
    }

    func test_should_keepNothing_whenThereIsNoMusicLink() {
        let share = makeShare(FakeLookup())
        XCTAssertEqual(share.save("just some words"), .noLink)
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
    }

    func test_should_countSharesAgainstTheFreeCap() {
        let share = makeShare(FakeLookup())
        (1...10).forEach { share.coordinator.store.add(InboxDraft(kind: .song, title: "S\($0)", artist: "A", origin: .searched)) }
        _ = share.save(playlist)
        XCTAssertEqual(share.coordinator.store.items.count, 10)
        XCTAssertFalse(share.coordinator.store.items.map(\.entry.title).contains("S1"), "the oldest leaves quietly")
    }

    func test_should_readAnOldBookWithoutLinks() throws {
        let json = """
        {"entries":{"a":{"id":"a","kind":"song","title":"T","artist":"A","origin":"searched","dedupeKey":"k",
        "state":"inbox","addedAt":1,"listedAt":1,"updatedAt":1}},"matches":{}}
        """
        let book = try JSONDecoder().decode(InboxBook.self, from: Data(json.utf8))
        XCTAssertNil(book.entries["a"]?.linkUrl)
        XCTAssertFalse(book.entries["a"]?.pending ?? true)
    }
}
