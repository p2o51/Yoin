import XCTest
import YoinShared
@testable import Yoin

/// Inbox phase 2, the temporary source (Android InboxTemporarySourceTest, InboxViewModelOriginalTest): Navidrome share
/// links read from canned pages, files copied in with their tags or their name, renamed and swept, temporary tracks
/// that never reach history, scrobbles or the heart, and the rows' own-audio states.
@MainActor
final class InboxOriginalsTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0
    private var dir: URL!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-originals-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: dir)
    }

    private func makeStore() -> InboxStore {
        let defaults = UserDefaults(suiteName: "inbox-originals-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .cap10))
        store.clock = { [unowned self] in clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        return store
    }

    private func makeCoordinator(_ store: InboxStore, found: Bool = false) -> InboxCoordinator {
        let c = InboxCoordinator(store: store)
        c.accounts = { [InboxAccount(id: "p1", provider: "subsonic", name: "Server")] }
        c.activeId = { "p1" }
        c.find = { entry, account in
            InboxFound(match: InboxMatch(provider: account.provider, state: found
                ? .found(mediaId: "m-\(entry.id)", title: entry.title, detail: nil) : .notFound))
        }
        return c
    }

    private func settle() async {
        for _ in 0..<20 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(50))
    }

    // MARK: Canned Navidrome pages

    private static let base = "https://music.friend.example"

    private static func page(_ id: String, tracks: [(String, String, String, String)], downloadable: Bool = false,
                             description: String = "") -> String {
        let list = tracks.map { t in ["id": t.0, "title": t.1, "artist": t.2, "album": t.3, "duration": 201.4] as [String: Any] }
        let info: [String: Any] = ["id": id, "description": description, "downloadable": downloadable, "tracks": list]
        let json = String(data: try! JSONSerialization.data(withJSONObject: info), encoding: .utf8)!
        let literal = String(data: try! JSONSerialization.data(withJSONObject: [json]), encoding: .utf8)!.dropFirst().dropLast()
        return """
            <html><head><meta property="og:title" content="\(tracks.first?.1 ?? "")">
            <meta property="og:image" content="\(base)/share/img/\(id)"></head>
            <body><script>window.__SHARE_INFO__ = \(literal)</script></body></html>
            """
    }

    private static let songPage = page("Song1234", tracks: [("tok-1", "夜航星", "不才", "夜航星")])
    private static let albumPage = page("Album123", tracks: [("a1", "序曲", "Lumen", "海边的灯塔"), ("a2", "海边", "Lumen", "海边的灯塔")],
                                        downloadable: true)
    private static let mixPage = page("Mix12345", tracks: [("m1", "晴天", "周杰伦", "叶惠美"), ("m2", "Creep", "Radiohead", "Pablo Honey")],
                                      description: "周末循环")

    /// A reader answering [pages] by share id (a missing one answers 410, Navidrome's words), or throwing ([offline]).
    private final class Pages: @unchecked Sendable {
        var byId: [String: (Int, String)] = [:]
        var offline = false
        var reads = 0
        var reader: NavidromeShareReader {
            NavidromeShareReader { [self] url in
                reads += 1
                if offline { throw URLError(.notConnectedToInternet) }
                let id = url.lastPathComponent
                let (code, body) = byId[id] ?? (410, "Share not available anymore")
                return .init(code: code, body: body)
            }
        }
    }

    // MARK: The reader

    func test_should_readAShare_andTellGoneOfflineAndNotAShareApart() async throws {
        let pages = Pages()
        pages.byId["Song1234"] = (200, Self.songPage)
        pages.byId["Other123"] = (404, "<html>nothing here</html>")
        pages.byId["Down1234"] = (503, "")
        pages.byId["Plain123"] = (200, "<html>a blog</html>")
        func read(_ id: String) async -> NavidromeShareReader.Read {
            await pages.reader.read(YoinNavidromeShareParser.shared.parse(url: "\(Self.base)/share/\(id)")!)
        }
        guard case .ok(let info) = await read("Song1234") else { return XCTFail("a share page reads") }
        XCTAssertEqual(info.tracks.first?.title, "夜航星")
        guard case .gone = await read("Gone1234") else { return XCTFail("410 Share not available anymore: gone") }
        guard case .gone = await read("Other123") else {
            return XCTFail("any 404 on a share-shaped link is a gone share, whatever its page says (Android 3b04e29a6)")
        }
        guard case .unreachable = await read("Down1234") else { return XCTFail("5xx: try later") }
        guard case .notAShare = await read("Plain123") else { return XCTFail("a page with no share info") }
        pages.offline = true
        guard case .unreachable = await read("Song1234") else { return XCTFail("offline: try later") }
    }

    func test_should_keepASongAnAlbumAndAPlaylist_fromTheirShares() throws {
        func info(_ html: String) -> YoinNavidromeShareInfo { YoinNavidromeSharePage.shared.decode(html: html, link: nil)! }
        let link = YoinNavidromeShareParser.shared.parse(url: "\(Self.base)/share/Album123")!
        let song = NavidromeShares.keep(link, info(Self.songPage))
        XCTAssertEqual(song.draft.kind, .song)
        XCTAssertEqual(song.draft.title, "夜航星")
        XCTAssertEqual(song.draft.originService, "Navidrome")
        XCTAssertNil(song.songs)
        let album = NavidromeShares.keep(link, info(Self.albumPage))
        XCTAssertEqual(album.draft.kind, .album)
        XCTAssertEqual(album.draft.title, "海边的灯塔")
        XCTAssertEqual(album.draft.artist, "Lumen")
        XCTAssertEqual(album.songs?.map(\.title), ["序曲", "海边"])
        let original = album.original("e9", 5)
        XCTAssertTrue(original.downloadable)
        XCTAssertEqual(original.tracks.map(\.source), ["a1", "a2"])
        XCTAssertEqual(original.stream(of: 1)?.absoluteString, "\(Self.base)/share/s/a2")
        let mix = NavidromeShares.keep(link, info(Self.mixPage))
        XCTAssertEqual(mix.draft.kind, .playlist)
        XCTAssertEqual(mix.draft.title, "周末循环")
    }

    // MARK: Sharing a link in

    private func makeShare(_ store: InboxStore, pages: Pages, ownHosts: Set<String> = []) -> ShareToInbox {
        let share = ShareToInbox(coordinator: makeCoordinator(store))
        share.navidrome = pages.reader
        share.ownHosts = { ownHosts }
        share.onPlaylistSaved = { _ in }
        return share
    }

    func test_should_keepAShareWithItsOwnAudio_thenMatchIt() async throws {
        let store = makeStore()
        let pages = Pages()
        pages.byId["Album123"] = (200, Self.albumPage)
        let share = makeShare(store, pages: pages)
        let kept = share.keep("听这个 \(Self.base)/share/Album123 ！")
        guard case .saved(let id, false) = kept.outcome else { return XCTFail("kept at once") }
        XCTAssertTrue(kept.navidrome)
        XCTAssertNil(kept.link, "no music link Yoin opens")
        let filled = await kept.reading?.value
        XCTAssertEqual(filled, id)
        let entry = try XCTUnwrap(store.entry(id))
        XCTAssertEqual(entry.kind, .album)
        XCTAssertTrue(entry.fromNavidromeShare)
        XCTAssertEqual(store.original(id)?.type, .navidromeShare)
        XCTAssertEqual(store.playlist(id)?.tracks.count, 2, "its songs kept for the songs page")
        await settle()
        XCTAssertNotNil(store.matches(id)["p1"], "looked for in each account")
    }

    func test_should_refuseOwnServerLoginLinksAndGoneShares() async throws {
        let store = makeStore()
        let pages = Pages()
        let share = makeShare(store, pages: pages, ownHosts: ["music.mine.example"])
        XCTAssertEqual(share.keep("https://music.mine.example/share/Abcd1234").outcome, .refused(.ownServer))
        XCTAssertEqual(share.keep("https://music.mine.example/app/#/album/123/show").outcome, .refused(.ownServer))
        XCTAssertEqual(share.keep("https://music.friend.example/app/#/album/123/show").outcome, .refused(.needsPublicShare))
        XCTAssertTrue(store.items.isEmpty, "nothing kept")
        let gone = share.keep("\(Self.base)/share/Gone1234")
        guard case .saved(let id, _) = gone.outcome else { return XCTFail() }
        let read = await gone.reading?.value
        XCTAssertNil(read)
        XCTAssertNil(store.entry(id), "a gone share leaves again")
        XCTAssertEqual(share.refusal(for: id), .shareExpired)
        XCTAssertEqual(pages.reads, 1, "own server and login links are never fetched")
    }

    /// Android 3b04e29a6 (device QA): a new share-shaped link whose page is a plain 404 (or 410) is 分享链接已失效, never
    /// "No music link found"; nothing is kept, in the paste field as from the share extension.
    func test_should_sayExpired_andKeepNothing_whenANewShareLinkAnswers404Or410() async throws {
        let store = makeStore()
        let pages = Pages()
        pages.byId["Dead1234"] = (404, "404 page not found")
        pages.byId["Gone5678"] = (410, "")
        let share = makeShare(store, pages: pages)
        for id in ["Dead1234", "Gone5678"] {
            let kept = share.keep("http://192.168.1.20:4533/share/\(id)")
            guard case .saved(let entryId, _) = kept.outcome else { return XCTFail() }
            let read = await kept.reading?.value
            XCTAssertNil(read)
            XCTAssertNil(store.entry(entryId), "nothing saved")
            XCTAssertEqual(share.refusal(for: entryId), .shareExpired)
        }
        XCTAssertTrue(store.items.isEmpty)
        XCTAssertTrue(["This share link has expired", "分享链接已失效"].contains(InboxOriginalCopy.refusalTitle(.shareExpired)))
        XCTAssertEqual(InboxPasteProblem.refused(.shareExpired).text, InboxOriginalCopy.refusalTitle(.shareExpired))

        // The add panel says so over its ways in.
        var doors = InboxAddModel.Doors()
        doors.keep = { share.keep($0) }
        doors.refusal = { share.refusal(for: $0) }
        doors.entry = { store.entry($0) }
        let sheet = InboxAddModel(doors: doors)
        sheet.open()
        sheet.paste("http://192.168.1.20:4533/share/Dead1234")
        for _ in 0..<50 where sheet.problem == nil { await settle() }
        XCTAssertEqual(sheet.problem, .refused(.shareExpired))
        XCTAssertEqual(sheet.mode, .pick)
        XCTAssertNil(sheet.pasted)

        // At play: the same 404 marks a kept share 已失效.
        pages.byId["Song1234"] = (200, Self.songPage)
        let song = share.keep("\(Self.base)/share/Song1234")
        guard case .saved(let songId, _) = song.outcome else { return XCTFail() }
        _ = await song.reading?.value
        pages.byId["Song1234"] = (404, "<html>nginx</html>")
        let playback = InboxPlayback()
        playback.store = store
        playback.shares = pages.reader
        var notices: [String] = []
        playback.notify = { text, _ in notices.append(text) }
        playback.playTemporary = { _, _ in XCTFail("nothing plays") }
        let played = await playback.playOriginal(songId)
        XCTAssertFalse(played)
        XCTAssertEqual(store.original(songId)?.expired, true)
        XCTAssertEqual(notices, [InboxOriginalCopy.shareExpired])
    }

    func test_should_keepAShareAsALink_whenOffline_andReadItLater() async throws {
        let store = makeStore()
        let pages = Pages()
        pages.offline = true
        pages.byId["Song1234"] = (200, Self.songPage)
        let share = makeShare(store, pages: pages)
        let kept = share.keep("\(Self.base)/share/Song1234")
        guard case .saved(let id, _) = kept.outcome else { return XCTFail() }
        _ = await kept.reading?.value
        XCTAssertEqual(store.entry(id)?.pending, true, "kept as the link")
        XCTAssertNil(store.original(id))
        pages.offline = false
        share.now = { Date(timeIntervalSinceNow: 3600) }
        share.rereadPending()
        await settle()
        XCTAssertEqual(store.entry(id)?.title, "夜航星", "read once the server answers")
        XCTAssertEqual(store.original(id)?.tracks.first?.source, "tok-1")
    }

    /// Codex review on #560: a share kept offline that later answers gone leaves the Inbox and says it expired.
    func test_should_dropAPendingShare_andSayExpired_whenALaterReadFindsItGone() async throws {
        let store = makeStore()
        let pages = Pages()
        pages.offline = true
        let share = makeShare(store, pages: pages)
        var refused: [ShareRefusal] = []
        share.onRefused = { refused.append($0) }
        let kept = share.keep("\(Self.base)/share/Gone1234")
        guard case .saved(let id, _) = kept.outcome else { return XCTFail() }
        _ = await kept.reading?.value
        XCTAssertEqual(store.entry(id)?.pending, true, "offline: kept as the link")
        pages.offline = false // and the server says 410
        share.now = { Date(timeIntervalSinceNow: 3600) }
        share.rereadPending()
        await settle()
        XCTAssertNil(store.entry(id), "a dead share doesn't stay as an unread link")
        XCTAssertEqual(refused, [.shareExpired])
    }

    /// Codex review on #560: a rename while an account search is under way searches again under the new name.
    func test_should_searchAgain_whenRenamedWhileASearchRuns() async throws {
        let store = makeStore()
        let c = InboxCoordinator(store: store)
        c.accounts = { [InboxAccount(id: "p1", provider: "subsonic", name: "Server")] }
        c.activeId = { "p1" }
        var asked: [String] = []
        c.find = { entry, account in
            asked.append(entry.title)
            if asked.count == 1 { try? await Task.sleep(for: .milliseconds(150)) }
            return InboxFound(match: InboxMatch(provider: account.provider,
                                                state: .found(mediaId: "m-\(entry.title)", title: entry.title, detail: nil)))
        }
        let added = store.add(InboxDraft(kind: .song, title: "track01", artist: "", origin: .searched))
        let search = c.search(added.entryId, "p1")
        try? await Task.sleep(for: .milliseconds(30))
        XCTAssertTrue(store.rename(added.entryId, title: "晴天", artist: "周杰伦"))
        _ = await search?.value
        await settle()
        try? await Task.sleep(for: .milliseconds(100))
        await settle()
        XCTAssertEqual(asked, ["track01", "晴天"], "the old name's answer is dropped and the new name is looked for")
        XCTAssertEqual(store.matches(added.entryId)["p1"]?.found?.mediaId, "m-晴天")
    }

    // MARK: Playing a share

    func test_should_readTheShareAgainAtPlay_andSayWhenItIsGone() async throws {
        let store = makeStore()
        let pages = Pages()
        pages.byId["Song1234"] = (200, Self.songPage)
        let share = makeShare(store, pages: pages)
        let kept = share.keep("\(Self.base)/share/Song1234")
        guard case .saved(let id, _) = kept.outcome else { return XCTFail() }
        _ = await kept.reading?.value
        store.saveMatch(id, profileId: "p1", InboxMatch(provider: "subsonic", state: .found(mediaId: "s1", title: "夜航星", detail: nil)))

        let playback = InboxPlayback()
        playback.store = store
        playback.shares = pages.reader
        var played: [PlayableTrack] = []
        var notices: [(String, PlaylistActions.ToastAction?)] = []
        var matched: [String] = []
        playback.playTemporary = { tracks, _ in played = tracks }
        playback.notify = { notices.append(($0, $1)) }
        playback.accountName = { _ in "Server" }
        playback.playMatch = { profileId, _, _, _, _ in matched.append(profileId); return true }

        // Fresh tokens at play.
        pages.byId["Song1234"] = (200, Self.page("Song1234", tracks: [("tok-fresh", "夜航星", "不才", "夜航星")]))
        let ok = await playback.playOriginal(id)
        XCTAssertTrue(ok)
        XCTAssertEqual(played.first?.streamURL.absoluteString, "\(Self.base)/share/s/tok-fresh")
        XCTAssertTrue(played.first?.isTemporary == true)
        XCTAssertEqual(played.first?.inboxFrom, InboxOriginalCopy.share)
        XCTAssertEqual(InboxTemporaryTracks.entryId(of: played.first), id)

        // Gone since: 已失效, and the account's version offered.
        pages.byId["Song1234"] = nil
        played = []
        let gone = await playback.playOriginal(id)
        XCTAssertFalse(gone)
        XCTAssertTrue(played.isEmpty)
        XCTAssertEqual(store.original(id)?.expired, true)
        XCTAssertEqual(InboxOriginalUI(try XCTUnwrap(store.original(id))).stateLabel, InboxOriginalCopy.expired)
        XCTAssertEqual(notices.last?.0, InboxOriginalCopy.shareExpired)
        XCTAssertEqual(notices.last?.1?.label, InboxOriginalCopy.playOn("Server"))
        notices.last?.1?.run()
        await settle()
        XCTAssertEqual(matched, ["p1"])

        // Back again: it plays, and its rows stop saying 已失效.
        pages.byId["Song1234"] = (200, Self.songPage)
        _ = await playback.playOriginal(id)
        XCTAssertEqual(store.original(id)?.expired, false)
    }

    // MARK: Files

    private func makeFiles(_ store: InboxStore, tags: InboxAudioTags = InboxAudioTags(),
                           directory: URL? = nil) -> InboxAudioFiles {
        let files = InboxAudioFiles(store: store, directory: directory ?? dir.appendingPathComponent("audio"))
        files.tags = { _ in tags }
        files.clock = { [unowned self] in clock }
        return files
    }

    private func shared(_ name: String, bytes: Int = 2_048) throws -> URL {
        let folder = dir.appendingPathComponent("shared-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let url = folder.appendingPathComponent(name)
        try Data(repeating: 7, count: bytes).write(to: url)
        return url
    }

    func test_should_tellFormats_andRefuseOggAndOpusOnIOS() {
        XCTAssertEqual(InboxAudioFiles.format(name: "晴天.FLAC"), "flac")
        XCTAssertEqual(InboxAudioFiles.format(name: "a.mp3"), "mp3")
        XCTAssertEqual(InboxAudioFiles.format(name: "voice", type: .mpeg4Audio), "m4a")
        XCTAssertEqual(InboxAudioFiles.format(name: "song.ogg"), "ogg")
        XCTAssertTrue(InboxAudioFiles.unsupported.contains("opus"))
        XCTAssertNil(InboxAudioFiles.format(name: "notes.pdf", type: .pdf))
        XCTAssertEqual(InboxAudioFiles.title(fromName: "02_晴天.flac"), "02 晴天")
    }

    /// YOI-97: what the bytes are decides the copy's extension (AVFoundation opens a file by it).
    func test_should_keepAnM4aAsM4a_whateverItWasSharedAs() async throws {
        // A tiny MP4 audio header: a 'ftyp' box of brand "M4A ".
        var mp4 = Data([0, 0, 0, 0x1C]) + Data("ftypM4A ".utf8) + Data([0, 0, 2, 0]) + Data("M4A isomiso2".utf8)
        mp4.append(Data(repeating: 0, count: 64))
        XCTAssertEqual(InboxAudioFiles.sniff(mp4), "m4a")
        XCTAssertEqual(InboxAudioFiles.sniff(Data("fLaC".utf8) + Data(repeating: 0, count: 8)), "flac")
        XCTAssertEqual(InboxAudioFiles.sniff(Data([0xFF, 0xF1, 0x50, 0x80])), "aac")
        XCTAssertEqual(InboxAudioFiles.sniff(Data([0xFF, 0xFB, 0x90, 0x64])), "mp3")
        XCTAssertNil(InboxAudioFiles.sniff(Data("%PDF-1.7".utf8)))

        let store = makeStore()
        let files = makeFiles(store)
        let folder = dir.appendingPathComponent("shared-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let source = folder.appendingPathComponent("voice.aac")
        try mp4.write(to: source)
        guard case .kept(let id, _, _, _, "m4a") = await files.importFile(source) else { return XCTFail("kept as an .m4a") }
        let original = try XCTUnwrap(store.original(id))
        XCTAssertEqual(original.format, "m4a")
        XCTAssertTrue(original.filePath?.hasSuffix(".m4a") == true)
        XCTAssertTrue(FileManager.default.fileExists(atPath: dir.appendingPathComponent("audio/\(original.filePath!)").path))
    }

    func test_should_copyAFileIn_withItsTags() async throws {
        let store = makeStore()
        var matched: [String] = []
        let files = makeFiles(store, tags: InboxAudioTags(title: "晴天", artist: "周杰伦", album: "叶惠美", durationSec: 269,
                                                          picture: Data([1, 2, 3])))
        files.matchMissing = { matched.append($0) }
        let source = try shared("track01.flac")
        let imported = await files.importFile(source, appName: "微信")
        guard case .kept(let id, false, "晴天", "周杰伦", "flac") = imported else { return XCTFail("\(imported)") }
        let entry = try XCTUnwrap(store.entry(id))
        XCTAssertEqual(entry.origin, .file)
        XCTAssertEqual(entry.originService, "微信")
        XCTAssertEqual(entry.durationSec, 269)
        let original = try XCTUnwrap(store.original(id))
        XCTAssertEqual(original.type, .file)
        XCTAssertEqual(original.format, "flac")
        XCTAssertEqual(original.sizeBytes, 2_048)
        XCTAssertTrue(FileManager.default.fileExists(atPath: dir.appendingPathComponent("audio/\(original.filePath!)").path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: source.path), "the sharing app's copy is left alone")
        XCTAssertEqual(entry.artworkUrl, original.coverUrl)
        XCTAssertTrue(entry.artworkUrl?.hasPrefix(InboxAudioFiles.refScheme) == true, "a name, never a path")
        XCTAssertEqual(matched, [id])
        XCTAssertEqual(InboxOriginalUI(original).sourceLabel, InboxOriginalCopy.fileFrom("微信"))
        XCTAssertEqual(InboxOriginalUI(original).stateLabel, "FLAC")
    }

    func test_should_nameAFileWithoutTags_byItsName_andRefuseWhatIsntAudio() async throws {
        let store = makeStore()
        let files = makeFiles(store)
        guard case .kept(_, _, "02 晴天 live", "", "mp3") = await files.importFile(try shared("02_晴天 live.mp3")) else {
            return XCTFail("the file's name as its title")
        }
        let ogg = await files.importFile(try shared("voice.ogg"))
        XCTAssertEqual(ogg, .unsupportedFormat)
        XCTAssertEqual(ShareRefusal(ogg), .unsupportedFormat)
        XCTAssertTrue(["iOS can't play this format yet", "iOS 暂不支持这种格式"]
            .contains(InboxOriginalCopy.refusalTitle(.unsupportedFormat)), "said as iOS's own refusal, in either language")
        let pdf = await files.importFile(try shared("doc.pdf"))
        XCTAssertEqual(pdf, .notAudio)
        let empty = await files.importFile(try shared("empty.mp3", bytes: 0))
        XCTAssertEqual(empty, .failed)
        XCTAssertEqual(store.items.count, 1)
    }

    func test_should_renameAFile_andLookForItAgain() async throws {
        let store = makeStore()
        let files = makeFiles(store)
        guard case .kept(let id, _, _, _, _) = await files.importFile(try shared("track01.mp3")) else { return XCTFail() }
        store.saveMatch(id, profileId: "p1", InboxMatch(provider: "subsonic", state: .notFound))
        XCTAssertTrue(store.rename(id, title: " 晴天 ", artist: "周杰伦"))
        XCTAssertEqual(store.entry(id)?.title, "晴天")
        XCTAssertEqual(store.entry(id)?.artist, "周杰伦")
        XCTAssertTrue(store.matches(id).isEmpty, "looked for again under the new name")
        XCTAssertFalse(store.rename(id, title: "  ", artist: "x"), "a title is needed")
        // Plays under its new name.
        let tracks = InboxTemporaryTracks.of(store.entry(id)!, store.original(id)!, from: "微信文件")
        XCTAssertEqual(tracks.first?.title, "晴天")
        XCTAssertEqual(tracks.first?.provider, "inbox")
        // Another entry already has that name: this one keeps a key of its own.
        guard case .kept(let other, _, _, _, _) = await files.importFile(try shared("track02.mp3")) else { return XCTFail() }
        XCTAssertTrue(store.rename(other, title: "晴天", artist: "周杰伦"))
        XCTAssertNotNil(store.entry(id))
        XCTAssertNotNil(store.entry(other))
        XCTAssertEqual(store.items.count, 2)
    }

    func test_should_deleteACopy_onlyOnceItsEntryHasBeenGone30s_andKeepItWhenUndone() async throws {
        let store = makeStore()
        let files = makeFiles(store, tags: InboxAudioTags(title: "A", picture: Data([9])))
        guard case .kept(let id, _, _, _, _) = await files.importFile(try shared("a.mp3")) else { return XCTFail() }
        let original = try XCTUnwrap(store.original(id))
        let copy = dir.appendingPathComponent("audio/\(original.filePath!)")
        let cover = dir.appendingPathComponent("audio/\(InboxAudioFiles.name(ofRef: original.coverUrl!)!)")
        let result = try XCTUnwrap(store.archive(id))
        clock += 10_000
        await files.sweep().value
        XCTAssertTrue(FileManager.default.fileExists(atPath: copy.path), "Undo still has its time")
        store.undoArchive(result)
        clock += 60_000
        await files.sweep().value
        XCTAssertTrue(FileManager.default.fileExists(atPath: copy.path), "undone: kept")
        XCTAssertNotNil(store.original(id))
        _ = store.archive(id)
        clock += InboxAudioFiles.graceMs + 1_000
        await files.sweep().value
        XCTAssertFalse(FileManager.default.fileExists(atPath: copy.path), "archived past Undo: gone")
        XCTAssertFalse(FileManager.default.fileExists(atPath: cover.path))
        XCTAssertNil(store.original(id))
    }

    func test_should_deleteACopy_whenItsEntryWentToALibraryOrRolledOff() async throws {
        let store = makeStore()
        let files = makeFiles(store)
        guard case .kept(let id, _, _, _, _) = await files.importFile(try shared("a.mp3")) else { return XCTFail() }
        let copy = dir.appendingPathComponent("audio/\(store.original(id)!.filePath!)")
        store.markInLibrary(id)
        clock += InboxAudioFiles.graceMs
        await files.sweep().value
        XCTAssertFalse(FileManager.default.fileExists(atPath: copy.path))
        // A copy no entry holds (an import cut short) goes once it is that old.
        let stray = dir.appendingPathComponent("audio/stray.mp3")
        try Data([1]).write(to: stray)
        try FileManager.default.setAttributes([.modificationDate: Date(timeIntervalSince1970: 0)], ofItemAtPath: stray.path)
        await files.sweep().value
        XCTAssertFalse(FileManager.default.fileExists(atPath: stray.path))
    }

    // MARK: Never listening

    func test_should_neverRecordOrScrobbleOrLikeATemporaryTrack() {
        let temp = PlayableTrack(id: "e1:0", provider: InboxTemporaryTracks.provider, title: "夜航星", artist: "不才",
                                 album: "", durationSec: 30, streamURL: URL(string: "https://x.example/share/s/t")!)
        let own = PlayableTrack(id: "s1", provider: MediaRef.companion.PROVIDER_SUBSONIC, title: "夜航星", artist: "不才",
                                album: "", durationSec: 30, streamURL: URL(string: "https://x.example/rest/stream?id=s1")!)
        XCTAssertTrue(temp.isTemporary)
        XCTAssertFalse(own.isTemporary)
        XCTAssertFalse(AppModel.countsAsListening(temp, episode: false), "no scrobble, no play row")
        XCTAssertTrue(AppModel.countsAsListening(own, episode: false))
        XCTAssertFalse(LibraryStore.scrobbles(temp))
        XCTAssertTrue(LibraryStore.scrobbles(own))
        XCTAssertFalse(LibraryStore.recordsHistory(temp, provider: InboxTemporaryTracks.provider))
        XCTAssertTrue(LibraryStore.recordsHistory(own, provider: MediaRef.companion.PROVIDER_SUBSONIC))
        XCTAssertFalse(RemoteCommandState.canLike(provider: temp.provider), "no heart on the lock screen")
        XCTAssertFalse(RemoteCommandState(shuffle: false, repeatMode: .all, provider: temp.provider, liked: false).likeEnabled)
        XCTAssertEqual(InboxTemporaryTracks.entryId(of: temp), "e1")
        XCTAssertNil(InboxTemporaryTracks.entryId(of: own))
        XCTAssertEqual(AppModel.album(for: temp, library: MockLibrary.shared).id.rawId, "song:e1:0", "no album page")
    }

    // MARK: Rows

    func test_should_showARowsOwnAudio_andItsPlayingMark() async throws {
        let store = makeStore()
        // The app's own folder: a file's original plays from there (`InboxOriginal.fileURL`).
        let files = makeFiles(store, directory: InboxAudioFiles.directory)
        guard case .kept(let id, _, _, _, _) = await files.importFile(try shared("a.flac"), appName: "微信") else {
            return XCTFail()
        }
        defer { try? FileManager.default.removeItem(at: InboxAudioFiles.directory.appendingPathComponent(store.original(id)!.filePath!)) }
        let accounts = [InboxAccount(id: "p1", provider: "subsonic", name: "Server")]
        func row(_ playing: InboxNowPlaying?) -> InboxRowUI {
            InboxRowUI.rows(store.items, accounts: accounts, activeId: "p1", searching: [], originals: store.originals,
                            nowPlaying: playing).first!
        }
        let idle = row(nil)
        XCTAssertEqual(idle.original?.type, .file)
        XCTAssertEqual(idle.original?.format, "FLAC")
        XCTAssertTrue(idle.canPlay, "the cover plays its own audio")
        XCTAssertFalse(idle.canAddHere)
        XCTAssertFalse(idle.hasDestination)
        XCTAssertFalse(idle.opensTrackList)
        XCTAssertEqual(idle.playState, .idle)
        let track = InboxTemporaryTracks.of(store.entry(id)!, store.original(id)!, from: nil).first
        XCTAssertEqual(row(InboxNowPlaying(track, isPlaying: true)).playState, .playing)
        XCTAssertEqual(row(InboxNowPlaying(track, isPlaying: false)).playState, .paused)
        // The account's own version playing marks it too.
        store.saveMatch(id, profileId: "p1", InboxMatch(provider: "subsonic", state: .found(mediaId: "s1", title: "A", detail: nil)))
        let own = PlayableTrack(id: "s1", provider: "subsonic", title: "A", artist: "", album: "", durationSec: 1,
                                streamURL: URL(string: "https://x.example/rest/stream?id=s1")!)
        let found = row(InboxNowPlaying(own, isPlaying: true))
        XCTAssertEqual(found.playState, .playing)
        XCTAssertTrue(found.hasDestination)
    }

    // MARK: Persistence and the extension

    func test_should_keepOriginalsInTheInboxFile_andReadAnOlderFile() throws {
        var book = InboxBook()
        book.originals["e1"] = InboxOriginal(entryId: "e1", type: .navidromeShare, pageUrl: "\(Self.base)/share/Song1234",
                                             tracks: [InboxOriginalTrack(title: "夜航星", source: "tok-1")], expiredAt: 5, readAt: 1)
        let read = try JSONDecoder().decode(InboxBook.self, from: JSONEncoder().encode(book))
        XCTAssertEqual(read.originals["e1"], book.originals["e1"])
        XCTAssertEqual(read.originals["e1"]?.expired, true)
        let older = try JSONDecoder().decode(InboxBook.self, from: Data(#"{"entries":{},"matches":{}}"#.utf8))
        XCTAssertTrue(older.originals.isEmpty)
        let laterKind = try JSONDecoder().decode(InboxOriginal.self, from: Data(#"{"entryId":"e","type":"later","readAt":1}"#.utf8))
        XCTAssertEqual(laterKind.type, .file, "a type this build doesn't know reads as a file")
    }

    func test_should_glanceNavidromeLinks_andQueueFiles_inTheExtension() throws {
        XCTAssertEqual(OpenInInbox.navidromeGlance("听 https://Music.Friend.example/share/AbC123xyz0 吧")?.host, "music.friend.example")
        XCTAssertEqual(OpenInInbox.navidromeGlance("https://music.friend.example/share/AbC123xyz0")?.login, false)
        XCTAssertEqual(OpenInInbox.navidromeGlance("https://music.friend.example/app/#/album/1/show")?.login, true)
        XCTAssertNil(OpenInInbox.navidromeGlance("https://music.friend.example/share/s/token123"))
        XCTAssertNil(OpenInInbox.navidromeGlance("https://open.spotify.com/album/1"))

        let defaults = UserDefaults(suiteName: "inbox-files-\(UUID().uuidString)")!
        let copy = dir.appendingPathComponent("abc.flac")
        try Data([1]).write(to: copy)
        OpenInInbox.enqueueFile(copy: "abc.flac", name: "晴天.flac", into: defaults)
        OpenInInbox.enqueueFile(copy: "gone.flac", name: "x.flac", into: defaults)
        let files = OpenInInbox.takeQueuedFiles(from: defaults, directory: dir)
        XCTAssertEqual(files, [OpenInInbox.IncomingFile(url: copy, name: "晴天.flac")], "a copy no longer there is skipped")
        XCTAssertTrue(OpenInInbox.takeQueuedFiles(from: defaults, directory: dir).isEmpty, "taken once")
        OpenInInbox.setOwnHosts(["music.mine.example"], into: defaults)
        XCTAssertEqual(OpenInInbox.ownHosts(from: defaults), ["music.mine.example"])
    }
}
