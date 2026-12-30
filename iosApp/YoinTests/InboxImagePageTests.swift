import UIKit
import XCTest
@testable import Yoin

/// An opened picture's page (YOI-226; Android InboxImageViewModelTest, InboxImageKeysTest): its songs as one list to listen
/// to, one put right, words that become more songs, the accounts, and the pictures coming and going.
@MainActor
final class InboxImagePageTests: XCTestCase {
    private var dir: URL!
    private var store: InboxStore!
    private var images: InboxImages!
    private var coordinator: InboxCoordinator!
    private var player: Player!
    private var notices: [(text: String, action: PlaylistActions.ToastAction?)] = []
    private var ids = 0
    private var clock: Int64 = 1_000_000
    private var down: Set<String> = []
    private var asked: [String] = []
    private var written: [String] = []
    private var archived = 0

    private static let one = InboxAccount(id: "p1", provider: "subsonic", name: "Server")
    private static let two = InboxAccount(id: "p2", provider: "spotify", name: "Other")
    private var accounts = [one, two]
    /// What each account has, title and artist.
    private var catalog: [String: [(String, String)]] = [:]

    private final class Player: ImagePlayer {
        var now: InboxNowPlaying?
        var hasList = false
        var positionSec: Double = 33
        var calls: [String] = []
        func playList(_ profileId: String, _ songs: [ImageMatch], start: Int, sec: Double, paused: Bool) async -> Bool {
            calls.append("list \(profileId) \(songs.compactMap(\.title).joined(separator: ",")) @\(start) \(Int(sec))\(paused ? " paused" : "")")
            now = InboxNowPlaying(provider: songs[start].provider, rawId: songs[start].mediaId, isPlaying: !paused)
            hasList = true
            return true
        }
        func hear(_ profileId: String, _ song: ImageMatch) async -> Bool {
            calls.append("hear \(song.title ?? "")")
            now = InboxNowPlaying(provider: song.provider, rawId: song.mediaId, isPlaying: true)
            hasList = false
            return true
        }
        func replace(_ old: String, with song: ImageMatch) {
            calls.append("replace \(old) \(song.title ?? "")")
            if now?.rawId == old { now = InboxNowPlaying(provider: song.provider, rawId: song.mediaId, isPlaying: now?.isPlaying == true) }
        }
        func togglePause() {
            calls.append("pause")
            now?.isPlaying.toggle()
        }
    }

    private struct Reader: InboxTextReading {
        func read(_ url: URL, width: Int, height: Int) async throws -> InboxTextReadings { InboxTextReadings() }
    }

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-page-\(UUID().uuidString)")
        let defaults = UserDefaults(suiteName: "inbox-page-\(UUID().uuidString)")!
        store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .unlimited))
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        store.clock = { [unowned self] in clock += 1; return clock }
        images = InboxImages(store: store, directory: dir)
        images.reader = Reader()
        images.names = InboxNameReader(device: { nil }, cloud: { nil })
        coordinator = InboxCoordinator(store: store)
        coordinator.accounts = { [unowned self] in accounts }
        coordinator.activeId = { "p1" }
        coordinator.write = { [unowned self] profile, _, _, id in
            if down.contains("write") { throw URLError(.timedOut) }
            written.append("\(profile) \(id)")
        }
        player = Player()
        let own = [("糸車", "小雨書房"), ("Paper Moonrise", "白瀬ナギ"), ("満ちる潮", "柊そら"), ("Citron", "水野ハル"), ("Citron (Live)", "水野ハル"), ("また明日の駅で", "水野ハル")]
        catalog = ["p1": own, "p2": Array(own.prefix(2))]
        images.finder = InboxImageFinder(accounts: { [unowned self] in accounts }, search: { [unowned self] account, query in
            asked.append("\(account.id) \(query)")
            if down.contains(account.id) { throw URLError(.notConnectedToInternet) }
            let said = ImageNames.letters(query)
            return (catalog[account.id] ?? []).filter { song in
                let title = ImageNames.letters(song.0.replacingOccurrences(of: " (Live)", with: ""))
                return said.contains(title) || title.contains(said)
            }
                .map { Self.hit(account, $0.0, $0.1) }
        })
    }

    override func tearDown() async throws { try? FileManager.default.removeItem(at: dir) }

    private static func hit(_ account: InboxAccount, _ title: String, _ artist: String) -> ImageSearchHit {
        ImageSearchHit(profileId: account.id, provider: account.provider, mediaId: "\(account.id)-\(title)", title: title, artist: artist, album: nil)
    }

    private func song(_ title: String, _ artist: String? = nil, _ state: ImageSong.State = .found, lines: [Int] = []) -> ImageSong {
        let base = ImageSong(key: ImageNames.fold(title), candidateTitle: title, candidateArtist: artist, state: .unlooked, lines: lines)
        switch state {
        case .unlooked: return base
        case .notFound: return base.withAnswer("p1", .none)
        default: return base.withAnswer("p1", ImageMatch(Self.hit(Self.one, title, artist ?? ""), state: state))
        }
    }

    /// An entry of pictures, each with what is written on it and the songs found there.
    private func keep(_ pictures: ([String], [ImageSong])...) -> String {
        store.mutate { book in
            book.entries["e"] = InboxEntry(
                id: "e", kind: .image, title: "", artist: "", album: nil, artworkUrl: nil, coverKey: nil, coverProfileId: nil, isrc: nil, upc: nil,
                durationSec: nil, origin: .picked, originService: nil, originProvider: nil, originId: nil, dedupeKey: "image|e", state: .inbox,
                addedAt: 1, listedAt: 1, updatedAt: 1)
            for (i, (lines, songs)) in pictures.enumerated() {
                let id = i == 0 ? "e" : "e+\(i)"
                var image = InboxImage(id: id, entryId: "e", fileName: "\(i).png", mimeType: "image/png", width: 400, height: 800, sizeBytes: 1, contentHash: "h\(i)",
                                       screenshot: true, appName: nil, textState: .read, text: lines.joined(separator: "\n"),
                                       lines: lines.enumerated().map { InboxImageLine(text: $1, left: 0, top: $0 * 60, right: 390, bottom: $0 * 60 + 40) },
                                       readAt: 1, songsState: .checked, songs: songs, checkedAt: 1, namesBy: .rules)
                image.position = i
                book.images[id] = image
            }
        }
        return "e"
    }

    private func open(_ id: String = "e") -> InboxImagePageModel {
        let page = InboxImagePageModel(entryId: id, images: images, coordinator: coordinator, player: player, onArchive: { [unowned self] in archived += 1 })
        page.notify = { [unowned self] text, action in notices.append((text, action)) }
        page.canAdd = { _ in true }
        page.needsReconnect = { false }
        page.offline = { false }
        page.useAccount = { _ in true }
        page.searchPause = .milliseconds(20)
        return page
    }

    /// Until [check] holds, or two seconds.
    private func until(_ what: String, _ check: () -> Bool, line: UInt = #line) async {
        for _ in 0..<200 where !check() { try? await Task.sleep(for: .milliseconds(10)) }
        XCTAssertTrue(check(), what, line: line)
    }

    private func tiles(_ page: InboxImagePageModel, _ words: String...) -> Set<Int> {
        Set(page.state.here.tiles.filter { tile in words.contains { $0.contains(tile.text) } }.map(\.index))
    }

    // MARK: Listening

    func test_should_playWhatIsFoundAsOneList_fromTheOneTapped_andPauseIt() async {
        _ = keep((["a"], [song("糸車"), song("夜", nil, .notFound), song("Paper Moonrise"), song("満ちる潮", nil, .review)]))
        let page = open()
        XCTAssertEqual(page.state.list.map(\.title), ["糸車", "Paper Moonrise"])
        XCTAssertEqual(page.state.hanging.map(\.words), ["夜", "満ちる潮"], "not sure, or not there: under the list")
        page.play(page.state.list[1].key)
        await until("plays") { page.state.playing }
        XCTAssertEqual(player.calls, ["list p1 糸車,Paper Moonrise @1 0"])
        XCTAssertEqual(page.state.nowKey, page.state.list[1].key)
        page.playAll()
        XCTAssertEqual(player.calls.last, "pause", "its list is what plays")
        XCTAssertFalse(page.state.playing)
        page.play(page.state.list[0].key)
        await until("the other one") { player.calls.count == 3 }
        XCTAssertEqual(player.calls.last, "list p1 糸車,Paper Moonrise @0 0")
    }

    func test_should_showAndPlayTheSongs_asTheAccountChosenHasThem() async {
        _ = keep((["a"], [song("糸車", "小雨書房"), song("満ちる潮", "柊そら")]))
        let page = open()
        XCTAssertEqual(page.state.source, "p1")
        page.openSources()
        await until("asked") { page.state.sources.allSatisfy { !$0.asking } && page.state.sources.map(\.songs) == [2, 1] }
        page.chooseSource("p2")
        XCTAssertEqual(page.state.found.map(\.title), ["糸車"])
        XCTAssertEqual(page.state.hanging.map(\.words), ["満ちる潮 柊そら"])
        page.playAll()
        await until("plays") { !player.calls.isEmpty }
        XCTAssertEqual(player.calls, ["list p2 糸車 @0 0"])
        XCTAssertNil(page.state.nowKey, "what plays is the account in use's, not this one's")
    }

    func test_should_beginWithTheAccountThatHasTheSongs_when_theOneInUseHasNone() {
        _ = keep((["a"], [song("糸車", nil, .notFound).withAnswer("p2", ImageMatch(Self.hit(Self.two, "糸車", ""), state: .found))]))
        XCTAssertEqual(open().state.source, "p2")
    }

    // MARK: Keeping

    func test_should_keepEverySongForSure_andLeaveThoseToCheck_andSayOnceWhatFailed() async {
        _ = keep((["a"], [song("糸車"), song("Paper Moonrise"), song("満ちる潮", nil, .review)]))
        let page = open()
        page.saveAll()
        await until("kept") { page.state.allSaved }
        XCTAssertEqual(written, ["p1 p1-糸車", "p1 p1-Paper Moonrise"])
        page.confirm(page.state.hanging[0].key)
        XCTAssertTrue(page.state.hanging.isEmpty, "sure now")
        down.insert("write")
        page.saveAll()
        await until("said") { !notices.isEmpty }
        XCTAssertEqual(notices.map(\.text), [InboxImageCopy.saveFailed])
    }

    func test_should_takeASongOff_withAWayBack() {
        _ = keep((["a"], [song("糸車"), song("Paper Moonrise")]))
        let page = open()
        page.remove(page.state.list[0].key)
        XCTAssertEqual(page.state.list.map(\.title), ["Paper Moonrise"])
        XCTAssertEqual(notices.last?.text, InboxImageCopy.removed)
        notices.last?.action?.run()
        XCTAssertEqual(page.state.list.map(\.title), ["糸車", "Paper Moonrise"])
    }

    // MARK: Words

    func test_should_putTheChosenWordsOnTheList_lookForThemAtOnce_andCountThem() async throws {
        _ = keep((["循环 Citron 水野ハル", "満ちる潮 柊そら"], [song("糸車")]))
        let page = open()
        page.openWords()
        XCTAssertEqual(page.state.mode, .words)
        XCTAssertEqual(page.state.keys, [.done])
        page.pickWords(tiles(page, "Citron", "水野ハル"), on: true)
        XCTAssertEqual(page.state.words?.query, "Citron 水野ハル")
        page.drop()
        XCTAssertEqual(page.state.words?.query, "", "the next ones can be chosen")
        XCTAssertEqual(page.state.dropped?.words, "Citron 水野ハル")
        XCTAssertEqual(page.state.added.count, 1)
        await until("found") { page.state.list.first?.title == "Citron" }
        page.pickWords(tiles(page, "満ちる潮"), on: true)
        page.done()
        XCTAssertEqual(page.state.mode, .songs, "the words still chosen are the last song")
        await until("both, the newest on top") { page.state.list.map(\.title) == ["満ちる潮", "Citron", "糸車"] }
        page.openWords()
        XCTAssertEqual(page.state.added.count, 0, "counted anew")
    }

    func test_should_stirTheSongThatIsThere_when_itsWordsComeAgain() async {
        _ = keep((["糸車"], [song("糸車")]))
        let page = open()
        page.openWords()
        page.setQuery("糸車")
        page.drop()
        XCTAssertEqual(page.state.songs.count, 1)
        XCTAssertEqual(page.state.nudged?.key, page.state.songs[0].key)
        XCTAssertTrue(page.state.added.isEmpty)
        page.setQuery("   ")
        let before = page.state.dropped
        page.drop()
        XCTAssertEqual(page.state.dropped, before, "nothing said, nothing done")
    }

    func test_should_putTogetherASong_fromWordsOfTwoPictures() async throws {
        _ = keep((["Citron"], []), (["水野ハル"], []))
        let page = open()
        page.openWords()
        page.pickWords(tiles(page, "Citron"), on: true)
        page.turnTo(1)
        page.pickWords(tiles(page, "水野ハル"), on: true)
        XCTAssertEqual(page.state.words?.query, "Citron 水野ハル")
        page.done()
        await until("found") { page.state.list.first?.title == "Citron" }
        XCTAssertEqual(page.state.list.first?.places.keys.sorted(), ["e", "e+1"], "marked on both")
    }

    func test_should_takeATitleBrokenOverTwoLines_asOneWord() {
        _ = keep((["下班路上随机到水野ハル的《また明日の駅", "で》，前奏一出来直接愣在地铁口。评论区说"], []))
        let page = open()
        page.openWords()
        let all = page.state.here.tiles
        let first = all.filter { $0.line == 0 && $0.start >= ("下班路上随机到水野ハル的《" as NSString).length }
        let last = all.filter { $0.line == 1 }.prefix(1)
        page.pickWords(Set((first + last).map(\.index)), on: true)
        XCTAssertEqual(page.state.words?.query, "また明日の駅で")
    }

    func test_should_keepWhatIsChosen_when_lettersArePickedInstead() {
        _ = keep((["晚风电台 Citron"], []))
        let page = open()
        page.openWords()
        let words = page.state.here.tiles.count
        page.pickWords(tiles(page, "Citron"), on: true)
        page.byLetter(true)
        XCTAssertGreaterThan(page.state.here.tiles.count, words)
        XCTAssertFalse(page.state.here.picked.isEmpty)
        page.byLetter(false)
        XCTAssertEqual(page.state.here.picked, tiles(page, "Citron"))
    }

    func test_should_sayWhy_when_itCouldNotBeLookedFor_andHangIt_when_thereIsNone() async {
        _ = keep((["a"], []))
        let page = open()
        page.openWords()
        page.setQuery("Nowhere Song")
        page.drop()
        await until("hangs") { page.state.hanging.map(\.words) == ["Nowhere Song"] }
        down = ["p1", "p2"]
        page.setQuery("Citron 水野ハル")
        page.done()
        await until("not looked up") { page.state.list.first?.state == .unlooked }
        XCTAssertEqual(page.state.trouble, .unreachable)
        XCTAssertTrue(ImageRow.of(page.state).contains(.trouble(.unreachable)))
        down = []
        page.play(page.state.list[0].key)
        await until("found") { page.state.list.first?.state == .found }
        XCTAssertNil(page.state.trouble)
    }

    // MARK: One put right

    func test_should_putTheRightSongInTheWrongOnesPlace_inTheQueueToo() async throws {
        _ = keep((["Citron 水野ハル"], [song("Citron", "水野ハル", lines: [0]), song("糸車")]))
        let page = open()
        page.playAll()
        await until("plays") { page.state.playing }
        let key = page.state.list[0].key
        page.openWords(key)
        XCTAssertEqual(page.state.mode, .fix)
        XCTAssertEqual(player.calls.last, "pause", "the ears are wanted")
        XCTAssertFalse(page.state.here.picked.isEmpty, "its own words are chosen")
        await until("others") { page.state.words?.hits.count == 2 }
        XCTAssertEqual(page.state.words?.hits.map(\.current), [true, false], "what it is now leads")
        let live = try XCTUnwrap(page.state.words?.hits.last)
        page.pickHit(live)
        XCTAssertEqual(page.state.mode, .songs)
        XCTAssertEqual(page.state.list.map(\.title), ["Citron (Live)", "糸車"])
        XCTAssertEqual(page.state.landed, key)
        XCTAssertEqual(player.calls.suffix(2), ["replace p1-Citron Citron (Live)", "pause"], "and it goes on")
        // Looked for again it stays what the listener said.
        images.recheck("e")
        await images.idle()
        XCTAssertEqual(page.state.list.first?.title, "Citron (Live)")
    }

    func test_should_goBackToWhereTheListWas_when_oneWasOnlyListenedTo_andGoOnWithTheOneTaken() async throws {
        _ = keep((["Citron 水野ハル"], [song("Citron", "水野ハル"), song("糸車")]))
        let page = open()
        page.play(page.state.list[1].key)
        await until("plays") { page.state.playing }
        page.openWords(page.state.list[0].key)
        await until("others") { page.state.words?.hits.count == 2 }
        let live = try XCTUnwrap(page.state.words?.hits.last)
        page.hear(live)
        await until("heard") { page.state.words?.hits.last?.heard == true }
        page.showSongs()
        await until("back") { player.calls.last?.hasPrefix("list") == true }
        XCTAssertEqual(player.calls.last, "list p1 Citron,糸車 @1 33")

        page.openWords(page.state.list[0].key)
        await until("others") { page.state.words?.hits.count == 2 }
        page.hear(try XCTUnwrap(page.state.words?.hits.last))
        await until("heard") { page.state.words?.hits.last?.heard == true }
        page.pickHit(live)
        await until("goes on") { player.calls.last?.hasPrefix("list") == true }
        XCTAssertEqual(player.calls.last, "list p1 Citron (Live),糸車 @0 33")
    }

    func test_should_lookOnce_when_theWordsChangeOneAfterAnother() async {
        _ = keep((["a"], [song("夜", nil, .notFound)]))
        let page = open()
        page.openWords(page.state.hanging[0].key)
        await until("answered") { page.state.words?.running == false }
        asked = []
        for word in ["C", "Ci", "Citron"] { page.setQuery(word) }
        await until("answered") { page.state.words?.hits.isEmpty == false }
        XCTAssertEqual(asked, ["p1 Citron"])
        XCTAssertEqual(ImageRow.of(page.state).count, 2)
    }

    // MARK: The pictures

    func test_should_showThePictureThatNamesIt_when_aSongIsTapped() async {
        _ = keep((["a"], [song("糸車")]), (["b"], [song("Paper Moonrise")]))
        let page = open()
        page.play(page.state.list[1].key)
        XCTAssertEqual(page.state.at, 1)
        page.play(page.state.list[0].key)
        XCTAssertEqual(page.state.at, 0)
    }

    func test_should_takeThePictureInViewOut_withOneUndo_andArchiveWithTheLast() {
        _ = keep((["a"], [song("糸車")]), (["b"], [song("Paper Moonrise")]))
        let page = open()
        page.turnTo(1)
        page.takeOut()
        XCTAssertEqual(page.state.pictures.map(\.id), ["e"])
        XCTAssertEqual(page.state.at, 0)
        XCTAssertEqual(page.state.list.map(\.title), ["糸車"])
        XCTAssertEqual(notices.last?.text, InboxImageCopy.takenOut)
        notices.last?.action?.run()
        XCTAssertEqual(page.state.pictures.map(\.id), ["e", "e+1"])
        XCTAssertEqual(page.state.at, 1, "in view again")
        page.takeOut()
        page.takeOut()
        XCTAssertEqual(archived, 1, "the only one: the entry goes")
        XCTAssertTrue(page.leave)
    }

    func test_should_clearOnlyThePictureInView() {
        _ = keep((["a"], [song("糸車")]), (["b"], [song("Paper Moonrise")]))
        let page = open()
        page.turnTo(1)
        page.clearReading()
        XCTAssertEqual(page.state.list.map(\.title), ["糸車"])
        XCTAssertTrue(page.state.unread)
        XCTAssertTrue(ImageRow.of(page.state).contains(.unread), "the way to read it again")
    }

    // MARK: What it offers

    func test_should_offerWhatIsWantedMost_first() {
        _ = keep((["a"], [song("糸車"), song("夜", nil, .notFound)]))
        let page = open()
        XCTAssertEqual(page.state.keys, [.play, .source, .saveAll, .toPlaylist])
        XCTAssertNil(page.state.leadingTool, "one filled key is enough")
        page.canAdd = { _ in false }
        XCTAssertEqual(page.state.keys, [.play, .source, .saveAll])
        accounts = [Self.one]
        XCTAssertEqual(page.state.keys, [.play, .saveAll])
        page.openWords(page.state.list[0].key)
        XCTAssertEqual(page.state.keys, [])
    }

    func test_should_leadWithWords_orLensWhereThereAreNone() {
        _ = keep((["a"], []), ([], []))
        let page = open()
        XCTAssertEqual(page.state.leadingTool, .words)
        page.turnTo(1)
        XCTAssertEqual(page.state.leadingTool, .lens)
        XCTAssertEqual(page.state.keys, [])
    }

    func test_should_sayWhyNothingWasLookedFor() {
        XCTAssertEqual(InboxImagePageModel.trouble(noAccount: true, needsReconnect: true, offline: true), .noAccount)
        XCTAssertEqual(InboxImagePageModel.trouble(noAccount: false, needsReconnect: true, offline: true), .offline)
        XCTAssertEqual(InboxImagePageModel.trouble(noAccount: false, needsReconnect: true, offline: false), .reconnect)
        XCTAssertEqual(InboxImagePageModel.trouble(noAccount: false, needsReconnect: false, offline: false), .unreachable)
    }

    func test_should_sayWhatWasFound_onceItIs() {
        func one(_ state: ImageSongState) -> [ImageSongUI] { [ImageSongUI(key: "k", state: state, words: "citron", title: "Citron", artist: "水野ハル", palette: nil, saved: false)] }
        XCTAssertEqual(InboxImageScreenState.news(one(.looking), one(.found)), "Citron, 水野ハル")
        XCTAssertEqual(InboxImageScreenState.news(one(.looking), one(.notFound)), "citron, \(InboxImageCopy.notFound)")
        XCTAssertEqual(InboxImageScreenState.news(one(.found), one(.found)), "")
    }

    func test_should_searchTheWebForTheWords() throws {
        let url = try XCTUnwrap(InboxImagePageModel.googleURL(" 夜航星 不才 "))
        XCTAssertEqual(url.host, "www.google.com")
        XCTAssertEqual(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first?.value, "夜航星 不才")
    }
}
