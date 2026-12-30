import UIKit
import XCTest
import YoinShared
@testable import Yoin

/// The Inbox's screenshots and photos (YOI-97; Android InboxImagesTest, ImageNameReaderTest, ImageSongJudgeTest): kept
/// once per picture, read (Vision for real, or a canned reading), named by a model or the rules, looked up in the
/// accounts, kept in the Inbox's file and swept with their entries; the page's 选词 and Google search.
@MainActor
final class InboxImagesTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0
    private var dir: URL!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-images-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: dir)
    }

    private func makeStore(unlimited: Bool = false) -> InboxStore {
        let defaults = UserDefaults(suiteName: "inbox-images-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: unlimited ? .unlimited : .cap10))
        store.clock = { [unowned self] in clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        return store
    }

    private static let accounts = [InboxAccount(id: "p1", provider: "subsonic", name: "Server"),
                                   InboxAccount(id: "p2", provider: "spotify", name: "Spotify")]

    /// A canned reading: [lines] as the Chinese recognizer's, sure of each.
    private struct CannedReader: InboxTextReading {
        var lines: [String]
        var fails = false
        func read(_ url: URL, width: Int, height: Int) async throws -> InboxTextReadings {
            if fails { throw InboxTextReadError() }
            return InboxTextReadings(chinese: lines.enumerated().map { i, text in
                InboxReadLine(line: InboxImageLine(text: text, left: 10, top: 10 + i * 40, right: 300, bottom: 40 + i * 40),
                              confidence: 0.9)
            })
        }
    }

    private struct FakeModel: SongNameModel {
        var reply: SongNameAnswer?
        var delay: Duration = .zero
        func answer(instructions: String, userPrompt: String, prompt: String) async -> SongNameAnswer? {
            if delay > .zero { try? await Task.sleep(for: delay) }
            return reply
        }
    }

    @MainActor final class Calls { var n = 0 }

    private func makeImages(_ store: InboxStore, reader: InboxTextReading, names: InboxNameReader? = nil,
                            catalog: [String: [ImageSearchHit]] = [:], offline: Bool = false) -> InboxImages {
        let images = InboxImages(store: store, directory: dir)
        images.reader = reader
        images.names = names ?? InboxNameReader(device: { nil }, cloud: { nil })
        images.finder = InboxImageFinder(accounts: { Self.accounts }, search: { account, query in
            if offline { throw InboxTextReadError() }
            return (catalog[account.id] ?? []).filter { hit in
                query.lowercased().contains((hit.title ?? "").lowercased())
            }
        })
        images.clock = { [unowned self] in clock }
        return images
    }

    private static func png(_ size: CGSize = CGSize(width: 300, height: 600), lines: [String] = [], seed: CGFloat = 0.5) -> Data {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { ctx in
            UIColor(white: seed, alpha: 1).setFill()
            ctx.fill(CGRect(origin: .zero, size: size))
            let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 44, weight: .medium),
                                                        .foregroundColor: UIColor.black]
            for (i, line) in lines.enumerated() {
                (line as NSString).draw(at: CGPoint(x: 40, y: 60 + CGFloat(i) * 90), withAttributes: attrs)
            }
        }.pngData()!
    }

    private static func hit(_ profileId: String, _ title: String, _ artist: String) -> ImageSearchHit {
        ImageSearchHit(profileId: profileId, provider: profileId == "p1" ? "subsonic" : "spotify",
                       mediaId: "\(profileId)-\(title)", title: title, artist: artist, album: nil)
    }

    // MARK: Keeping

    func test_should_keepAPictureOnce_andBringItToTheTop_whenTheSameBytesComeAgain() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: []))
        let data = Self.png(seed: 0.9)
        guard case .kept(let first, let wasListed) = await images.importData(data, name: "IMG_1.png", origin: .picked) else {
            return XCTFail("not kept")
        }
        XCTAssertFalse(wasListed)
        clock += 60_000
        guard case .kept(let again, _) = await images.importData(data, name: "IMG_1.png", origin: .pasted) else {
            return XCTFail("not kept again")
        }
        XCTAssertEqual(first, again)
        XCTAssertEqual(store.items.filter { $0.entry.kind == .image }.count, 1)
        XCTAssertEqual(store.entry(first)?.listedAt, clock)
        // One copy on the disk: the second import's copy went.
        let files = try FileManager.default.contentsOfDirectory(atPath: dir.path)
        XCTAssertEqual(files.count, 1)
        await images.idle()
    }

    func test_should_refuseWhatIsntAPicture() async {
        let images = makeImages(makeStore(), reader: CannedReader(lines: []))
        let result = await images.importData(Data("not a picture".utf8), name: "a.txt", origin: .pasted)
        XCTAssertEqual(result, .notImage)
    }

    func test_should_tellAScreenshot_fromItsNameOrShape() {
        XCTAssertTrue(InboxImages.looksLikeScreenshot(name: "Screenshot 2026-12-17.png", mime: "image/jpeg", width: 1000, height: 1000))
        XCTAssertTrue(InboxImages.looksLikeScreenshot(name: "微信截图_1.jpg", mime: "image/jpeg", width: 1000, height: 800))
        XCTAssertTrue(InboxImages.looksLikeScreenshot(name: nil, mime: "image/png", width: 1179, height: 2556))
        XCTAssertFalse(InboxImages.looksLikeScreenshot(name: "IMG_0042.jpg", mime: "image/jpeg", width: 4032, height: 3024))
    }

    // MARK: Reading and finding

    func test_should_readThePicture_nameItsSongsByTheRules_andFindThemInTheAccounts() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["周末循环", "晴天 - 周杰伦", "Creep - Radiohead"]),
                                catalog: ["p1": [Self.hit("p1", "晴天", "周杰伦")], "p2": [Self.hit("p2", "Creep", "Radiohead")]])
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let image = try XCTUnwrap(store.image(id))
        XCTAssertEqual(image.textState, .read)
        XCTAssertEqual(image.songsState, .checked)
        XCTAssertEqual(image.namesBy, .rules)
        XCTAssertEqual(image.reading, .done)
        let found = image.foundSongs
        XCTAssertEqual(Set(found.compactMap(\.title)), ["晴天", "Creep"])
        XCTAssertEqual(found.first { $0.title == "Creep" }?.profileId, "p2")
        // The lines each came from, for the page's underlines.
        XCTAssertEqual(found.first { $0.title == "晴天" }?.lines, [1])
        XCTAssertEqual(image.matchedLines, [1, 2])
        XCTAssertFalse(image.textSent)
    }

    func test_should_keepTheNamesNotLookedFor_andLookAgainWithThem_whenNoAccountAnswers() async throws {
        let store = makeStore()
        let offline = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]), offline: true)
        guard case .kept(let id, _) = await offline.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await offline.idle()
        let image = try XCTUnwrap(store.image(id))
        XCTAssertEqual(image.reading, .unreached)
        XCTAssertFalse(image.songs.isEmpty)
        XCTAssertTrue(image.songs.allSatisfy { $0.state == .unlooked }, "not looked for is not \"not found\"")
        XCTAssertFalse(image.songs.flatMap(\.lines).isEmpty)
        XCTAssertEqual(image.matchedLines, [], "nothing found, nothing underlined")

        // The network back: the same names, no model asked again.
        let calls = Calls()
        let names = InboxNameReader(device: { calls.n += 1; return nil }, cloud: { nil })
        let online = makeImages(store, reader: CannedReader(lines: []), names: names,
                                catalog: ["p1": [Self.hit("p1", "晴天", "周杰伦")]])
        online.retryUnreached()
        await online.idle()
        XCTAssertEqual(store.image(id)?.reading, .done)
        XCTAssertEqual(store.image(id)?.foundSongs.map(\.title), ["晴天"])
        XCTAssertEqual(calls.n, 0)
    }

    // MARK: An account that wants to be left alone (YOI-226: a chart of twenty is twenty searches and more)

    private static let chart = (0..<20).map { "Sketch No. \(UnicodeScalar(UInt8(65 + $0)))" }
    private static let chartLines = chart.enumerated().map { "\($0.offset + 1) \($0.element) | Kohaku" }

    @MainActor private final class Service {
        var searches: [String] = []
        /// The searches turned away, by their number, and for how long.
        var busy: [Int: Int] = [:]

        func search(_ query: String) throws -> [ImageSearchHit] {
            searches.append(query)
            if let seconds = busy[searches.count] { throw SpotifyAPIError.rateLimited(retryAfter: seconds) }
            let title = query.replacingOccurrences(of: " Kohaku", with: "")
            return InboxImagesTests.chart.contains(title) ? [InboxImagesTests.hit("p1", title, "Kohaku")] : []
        }
    }

    private func chartCandidates() -> [InboxImageCandidate] {
        Self.chart.enumerated().map {
            InboxImageCandidate(title: $0.element, artist: "Kohaku", lines: [$0.offset], key: $0.element)
        }
    }

    func test_should_waitAndGoOn_whenAnAccountSaysThereWereTooMany() async {
        let service = Service()
        service.busy = [7: 1, 15: 1]
        var waited: [TimeInterval] = []
        let finder = InboxImageFinder(accounts: { [Self.accounts[0]] }, search: { _, q in try service.search(q) }, sleep: {
            waited.append($0)
            try await Task.sleep(for: .seconds($0))
        })
        let looked = await finder.look(chartCandidates().shuffled(), readText: Self.chartLines.joined(separator: "\n"))
        XCTAssertEqual(looked.settled.count, 20)
        XCTAssertTrue(looked.settled.values.allSatisfy { $0?.state == .found })
        XCTAssertEqual(waited.count, 2)
        // From the top of the picture; only what was turned away is asked again.
        var asked = Self.chart.map { "\($0) Kohaku" }
        asked.insert(asked[6], at: 6)
        asked.insert(asked[14], at: 14)
        XCTAssertEqual(service.searches, asked)
    }

    func test_should_leaveTheOthersForLater_neverAsNotFound_whenTheRestIsLong() async throws {
        let store = makeStore()
        let service = Service()
        service.busy = [9: 3_600]
        let images = makeImages(store, reader: CannedReader(lines: Self.chartLines))
        images.finder = InboxImageFinder(accounts: { [Self.accounts[0]] }, search: { _, q in try service.search(q) })
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let image = try XCTUnwrap(store.image(id))
        XCTAssertEqual(image.reading, .unreached)
        XCTAssertEqual(image.songs.count, 20)
        XCTAssertEqual(Set(image.songs.map(\.state)), [.found, .unlooked])
        XCTAssertEqual(service.searches.count, 9, "it isn't asked again meanwhile")

        // Gone on with: only the ones left.
        images.retryUnreached()
        await images.idle()
        XCTAssertEqual(store.image(id)?.reading, .done)
        XCTAssertEqual(store.image(id)?.songs.filter { $0.state == .found }.count, 20)
        XCTAssertEqual(service.searches.count, 21)
    }

    func test_should_keepWhatWasDoneByHand_whenNoAccountAnswersALookAgain() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]),
                                catalog: ["p1": [Self.hit("p1", "晴天", "周杰伦")]])
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let key = try XCTUnwrap(store.image(id)?.foundSongs.first?.key)
        images.updateSong(id, key: key) { var s = $0; s?.saved = true; return s }
        let offline = makeImages(store, reader: CannedReader(lines: []), offline: true)
        offline.recheck(id)
        await offline.idle()
        XCTAssertEqual(store.image(id)?.songs.first { $0.key == key }?.saved, true)
        XCTAssertEqual(store.image(id)?.foundSongs.map(\.title), ["晴天"])
    }

    func test_should_showAWeakName_onlyOnceASearchFindsIt() async {
        let weak = InboxImageCandidate(title: "qhe", artist: nil, weak: true, key: "qhe")
        let real = InboxImageCandidate(title: "晴天", artist: "周杰伦", key: "晴天|周杰伦")
        func finder(_ hits: [ImageSearchHit]) -> InboxImageFinder {
            InboxImageFinder(accounts: { Self.accounts }, search: { _, q in
                hits.filter { q.lowercased().contains(($0.title ?? "").lowercased()) }
            })
        }
        let none = await finder([]).find([weak, real], readText: "qhe\n晴天 周杰伦")
        XCTAssertEqual(none?.map(\.key), ["晴天|周杰伦"])
        let found = await finder([Self.hit("p1", "qhe", "Someone")]).find([weak], readText: "qhe")
        XCTAssertEqual(found?.map(\.key), ["qhe"])
    }

    func test_should_sayNoText_andFailed_andReadAgainWhenItsPageOpens() async throws {
        let store = makeStore()
        let blank = makeImages(store, reader: CannedReader(lines: ["  "]))
        guard case .kept(let quiet, _) = await blank.importData(Self.png(seed: 0.2), name: nil, origin: .picked) else {
            return XCTFail("not kept")
        }
        await blank.idle()
        XCTAssertEqual(store.image(quiet)?.reading, .noText)

        let failing = makeImages(store, reader: CannedReader(lines: [], fails: true))
        guard case .kept(let broken, _) = await failing.importData(Self.png(seed: 0.3), name: nil, origin: .picked) else {
            return XCTFail("not kept")
        }
        await failing.idle()
        XCTAssertEqual(store.image(broken)?.textState, .failed)
        XCTAssertEqual(store.image(broken)?.reading, .notRead)

        let working = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]))
        working.opened(broken)
        await working.idle()
        XCTAssertEqual(store.image(broken)?.textState, .read)
    }

    func test_should_keepWhatWasDoneByHand_whenLookedForAgain() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]),
                                catalog: ["p1": [Self.hit("p1", "晴天", "周杰伦")]])
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let key = try XCTUnwrap(store.image(id)?.foundSongs.first?.key)
        images.updateSong(id, key: key) { s in
            var s = s
            s?.dismissed = true
            return s
        }
        images.recheck(id)
        await images.idle()
        XCTAssertEqual(store.image(id)?.songs.first { $0.key == key }?.dismissed, true)
        XCTAssertTrue(store.image(id)?.foundSongs.isEmpty ?? false)
    }

    func test_should_clearWhatWasRead_andReadAgainOnlyWhenAsked() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]))
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        images.clear(id)
        XCTAssertEqual(store.image(id)?.textState, .cleared)
        XCTAssertNil(store.image(id)?.text)
        XCTAssertTrue(store.image(id)?.songs.isEmpty ?? false)
        images.poke()
        await images.idle()
        XCTAssertEqual(store.image(id)?.textState, .cleared)
        images.reread(id)
        await images.idle()
        XCTAssertEqual(store.image(id)?.textState, .read)
    }

    // MARK: Who names the songs

    private static let lines = [InboxImageLine(text: "最近循环这首：晴天 - 周杰伦", left: 0, top: 0, right: 10, bottom: 10),
                                InboxImageLine(text: "推荐《夜航星》不才", left: 0, top: 20, right: 10, bottom: 30)]

    func test_should_askTheDeviceModelFirst_andReadItsJSON() async {
        let device = FakeModel(reply: .text("```json\n[{\"title\":\"夜航星\",\"artist\":\"不才\"}]\n```"))
        let calls = Calls()
        let reader = InboxNameReader(device: { device }, cloud: { calls.n += 1; return FakeModel(reply: nil) })
        let read = await reader.read(Self.lines)
        XCTAssertEqual(read.by, .device)
        XCTAssertEqual(read.candidates.first?.title, "夜航星")
        XCTAssertEqual(read.candidates.first?.artist, "不才")
        // Its lines found in the text, for the underline.
        XCTAssertEqual(read.candidates.first?.lines, [1])
        XCTAssertEqual(calls.n, 0, "the text never goes to the cloud when the device has a model")
    }

    func test_should_takeGuidedNames_andTidyThem() async {
        let device = FakeModel(reply: .names([SongNameGuess(title: " 晴天 ", artist: "null", album: nil),
                                              SongNameGuess(title: "晴天", artist: nil, album: nil)]))
        let read = await InboxNameReader(device: { device }, cloud: { nil }).read(Self.lines)
        XCTAssertEqual(read.by, .device)
        XCTAssertEqual(read.candidates.first?.title, "晴天")
        XCTAssertEqual(read.candidates.filter { $0.title == "晴天" }.count, 1)
    }

    func test_should_askTheCloud_onlyWithNoDeviceModel_andSaySo() async {
        let cloud = FakeModel(reply: .text("{\"songs\":[{\"title\":\"晴天\",\"artist\":\"周杰伦\"}]}"))
        let read = await InboxNameReader(device: { nil }, cloud: { cloud }).read(Self.lines)
        XCTAssertEqual(read.by, .cloud)
        XCTAssertTrue(read.textSent)
        XCTAssertEqual(read.candidates.first?.title, "晴天")
    }

    func test_should_markTextSent_evenWhenCloudFailsAndFallsBackToRules() async throws {
        let store = makeStore()
        let failingCloud = FakeModel(reply: nil)
        let names = InboxNameReader(device: { nil }, cloud: { failingCloud })
        XCTAssertTrue(names.willUseCloud)
        let direct = await names.read(Self.lines)
        XCTAssertEqual(direct.by, .rules)
        XCTAssertTrue(direct.textSent, "text already left the device even though cloud failed")

        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]), names: names)
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let image = try XCTUnwrap(store.image(id))
        XCTAssertEqual(image.namesBy, .rules)
        XCTAssertTrue(image.textSent, "failed cloud call must still show text-sent privacy notice")
        XCTAssertFalse(image.modelRead)
    }

    func test_should_fallToTheRules_whenTheDeviceModelFailsOrIsSlow_neverToTheCloud() async {
        let calls = Calls()
        let failing = InboxNameReader(device: { FakeModel(reply: nil) }, cloud: { calls.n += 1; return FakeModel(reply: nil) })
        let failed = await failing.read(Self.lines)
        XCTAssertEqual(failed.by, .rules)
        XCTAssertFalse(failed.candidates.isEmpty, "the rules still name them")

        var slow = InboxNameReader(device: { FakeModel(reply: .text("[]"), delay: .seconds(5)) },
                                   cloud: { calls.n += 1; return FakeModel(reply: nil) })
        slow.deviceTimeout = .milliseconds(150)
        let started = ContinuousClock.now
        let late = await slow.read(Self.lines)
        XCTAssertEqual(late.by, .rules)
        XCTAssertLessThan(ContinuousClock.now - started, .seconds(3))
        XCTAssertEqual(calls.n, 0)
    }

    func test_should_fallToTheRules_whenTheModelAnswersNonsense() async {
        let read = await InboxNameReader(device: { FakeModel(reply: .text("I think it's a nice song")) }, cloud: { nil })
            .read(Self.lines)
        XCTAssertEqual(read.by, .rules)
    }

    // MARK: The model's question and answer, as Android's (YOI-142; Android ImageNameReaderTest)

    /// What a model was asked: its user prompt and its one-string prompt.
    @MainActor final class Asked { var user = ""; var prompt = ""; var instructions = "" }

    private struct RecordingModel: SongNameModel {
        var reply: SongNameAnswer?
        var asked: Asked
        func answer(instructions: String, userPrompt: String, prompt: String) async -> SongNameAnswer? {
            await MainActor.run {
                asked.user = userPrompt
                asked.prompt = prompt
                asked.instructions = instructions
            }
            return reply
        }
    }

    /// A two-line playlist: each song's title over its artist, the rows a little apart (the Fold's 東京).
    private static let playlist = [InboxImageLine(text: "東京", left: 160, top: 300, right: 400, bottom: 340),
                                   InboxImageLine(text: "3:52", left: 900, top: 310, right: 980, bottom: 340),
                                   InboxImageLine(text: "米津玄師", left: 160, top: 348, right: 420, bottom: 378),
                                   InboxImageLine(text: "晴天", left: 160, top: 440, right: 400, bottom: 480),
                                   InboxImageLine(text: "4:29", left: 900, top: 450, right: 980, bottom: 480),
                                   InboxImageLine(text: "周杰伦", left: 160, top: 488, right: 420, bottom: 518)]

    func test_should_askTheModelWithThePicturesLayout_rowsBesideAndBlocksApart() async {
        let asked = Asked()
        let device = RecordingModel(reply: .names([]), asked: asked)
        _ = await InboxNameReader(device: { device }, cloud: { nil }).read(Self.playlist)
        XCTAssertEqual(asked.user, "Text:\n東京 | 3:52\n米津玄師\n\n晴天 | 4:29\n周杰伦")
        XCTAssertTrue(asked.prompt.hasSuffix("晴天 | 4:29\n周杰伦"))
        XCTAssertTrue(asked.instructions.contains("artist on the line directly under it"))
        XCTAssertTrue(asked.instructions.contains("same row or block"))
        XCTAssertTrue(asked.instructions.contains("blank line"))
    }

    func test_should_askTheModelWithMisreadDashesPutRight() async {
        let asked = Asked()
        let device = RecordingModel(reply: .names([SongNameGuess(title: "海阔天空", artist: "Beyond")]), asked: asked)
        let line = InboxImageLine(text: "海阔天空 一 Beyond", left: 40, top: 100, right: 600, bottom: 140)
        let read = await InboxNameReader(device: { device }, cloud: { nil }).read([line])
        XCTAssertEqual(asked.user, "Text:\n海阔天空 - Beyond")
        XCTAssertEqual(read.candidates.map(\.title), ["海阔天空"])
        XCTAssertEqual(read.candidates.first?.lines, [0])
    }

    func test_should_useOnlyTheModelsAnswer_evenWhenItNamesNone() async {
        // The rules would add 晴天 - 周杰伦: what the model says stands on its own (the Fold's wrong names).
        let device = FakeModel(reply: .names([SongNameGuess(title: "夜航星", artist: "不才", album: "Album")]))
        let read = await InboxNameReader(device: { device }, cloud: { nil }).read(Self.lines)
        XCTAssertEqual(read.by, .device)
        XCTAssertEqual(read.candidates.map(\.title), ["夜航星"])
        XCTAssertEqual(read.candidates.first?.album, "Album")

        let none = await InboxNameReader(device: { FakeModel(reply: .text("{\"songs\":[]}")) }, cloud: { nil })
            .read(Self.lines)
        XCTAssertEqual(none.by, .device)
        XCTAssertTrue(none.candidates.isEmpty, "no song named is no song, not the rules'")

        let byCloud = await InboxNameReader(device: { nil }, cloud: { FakeModel(reply: .names([])) }).read(Self.lines)
        XCTAssertEqual(byCloud.by, .cloud)
        XCTAssertTrue(byCloud.candidates.isEmpty)
    }

    func test_should_dropATitleTheTextDoesNotHave_andKeepOnesNearlyThere() async {
        let device = FakeModel(reply: .names([SongNameGuess(title: "EEG3I", artist: "Elena"),
                                              SongNameGuess(title: "夜航星", artist: "不才"),
                                              SongNameGuess(title: "晴夭", artist: "周杰伦")]))
        let read = await InboxNameReader(device: { device }, cloud: { nil }).read(
            [InboxImageLine(text: "Night Ferry - Kiri Ono 推荐《夜航星》不才", left: 0, top: 0, right: 10, bottom: 10)])
        XCTAssertEqual(read.by, .device)
        XCTAssertEqual(read.candidates.map(\.title), ["夜航星"])

        let nearly = FakeModel(reply: .names([SongNameGuess(title: "Night Ferrv", artist: nil)]))
        let mended = await InboxNameReader(device: { nearly }, cloud: { nil }).read(
            [InboxImageLine(text: "Night Ferry - Kiri Ono", left: 0, top: 0, right: 10, bottom: 10)])
        XCTAssertEqual(mended.candidates.map(\.title), ["Night Ferrv"], "one letter mended still counts")
    }

    func test_should_keepAWholePlaylist_thoughAModelNamesTwelve() async throws {
        let lines = (1...15).map { i in
            InboxImageLine(text: "Song \(i) - Artist \(i)", left: 40, top: 100 + i * 60, right: 600, bottom: 140 + i * 60)
        }
        let guesses = (1...15).map { SongNameGuess(title: "Song \($0)", artist: "Artist \($0)") }
        let read = await InboxNameReader(device: { FakeModel(reply: .names(guesses)) }, cloud: { nil }).read(lines)
        XCTAssertEqual(read.candidates.map(\.title), (1...15).map { "Song \($0)" })
        XCTAssertEqual(YoinInboxPictures.shared.maxCandidates, 30)
        XCTAssertEqual(YoinInboxPictures.shared.maxModelSongs, 12)
        XCTAssertEqual(YoinInboxPicturesConstants.maxOutputTokens, 640)
        XCTAssertEqual(InboxNameReader(device: { nil }, cloud: { nil }).deviceTimeout, .seconds(40))
        XCTAssertTrue(YoinInboxPictures.shared.modelInstructions().contains("at most 12"))
        // The guided schema's list holds as many as `:shared` asks for.
        let schema = String(decoding: try JSONEncoder().encode(SongNamesSchema.generationSchema), as: UTF8.self)
        XCTAssertTrue(schema.contains("\"maxItems\":\(YoinInboxPictures.shared.maxModelSongs)"), schema)
    }

    // MARK: Vision for real

    func test_should_readTheWordsInAPicture_withVision() async throws {
        let url = dir.appendingPathComponent("words.png")
        try Self.png(CGSize(width: 900, height: 400), lines: ["Creep - Radiohead", "Bohemian Rhapsody"], seed: 1).write(to: url)
        let readings = try await VisionTextReader().read(url, width: 900, height: 400)
        let merged = InboxImageText.merge(readings)
        let text = merged.map(\.text).joined(separator: "\n")
        XCTAssertTrue(text.localizedCaseInsensitiveContains("Radiohead"), text)
        XCTAssertTrue(text.localizedCaseInsensitiveContains("Bohemian"), text)
        XCTAssertEqual(merged.count, 2, text)
        // Boxes in the picture's own pixels, top-left origin: the first line is above the second.
        XCTAssertLessThan(try XCTUnwrap(merged.first).top, try XCTUnwrap(merged.last).top)
        XCTAssertTrue(merged.allSatisfy { $0.right <= 900 && $0.bottom <= 400 && $0.left >= 0 })
    }

    func test_should_readMultilingualCJKAndEnglishWithoutHangulCorruption_withVision() async throws {
        let url = dir.appendingPathComponent("multilingual.png")
        let expected = [
            "1. 宇多田ヒカル - First Love",
            "2. 方大同 - 爱爱爱",
            "红豆 - 王菲",
            "3. Radiohead - Weird Fishes/Arpeggi",
            "4. 아이유 - 밤편지",
            "5. 뉴진스 - Ditto",
        ]
        try Self.png(CGSize(width: 1100, height: 700), lines: expected, seed: 1).write(to: url)
        let readings = try await VisionTextReader().read(url, width: 1100, height: 700)
        let merged = InboxImageText.merge(readings)
        let text = merged.map(\.text).joined(separator: "\n")
        XCTAssertTrue(text.contains("宇多田ヒカル"), text)
        XCTAssertTrue(text.contains("方大同") && text.contains("爱爱爱"), text)
        XCTAssertTrue(text.contains("红豆") && text.contains("王菲"), text)
        XCTAssertTrue(text.localizedCaseInsensitiveContains("Radiohead"), text)
        XCTAssertTrue(text.contains("아이유") && text.contains("밤편지"), text)
        XCTAssertTrue(text.contains("뉴진스") && text.localizedCaseInsensitiveContains("Ditto"), text)
    }

    // MARK: The book

    func test_should_keepPicturesInTheInboxFile_andReadAnOlderFile() throws {
        var book = InboxBook()
        book.entries["e1"] = InboxEntry(
            id: "e1", kind: .image, title: "", artist: "", album: nil, artworkUrl: nil, coverKey: nil, coverProfileId: nil,
            isrc: nil, upc: nil, durationSec: nil, origin: .pasted, originService: nil, originProvider: nil, originId: nil,
            dedupeKey: "image|abc", state: .inbox, addedAt: 1, listedAt: 1, updatedAt: 1)
        book.images["e1"] = InboxImage(entryId: "e1", fileName: "a.jpg", mimeType: "image/jpeg", width: 10, height: 20,
                                       sizeBytes: 3, contentHash: "abc", screenshot: true, appName: nil, textState: .read,
                                       text: "晴天", songs: [ImageSong(key: "k", candidateTitle: "晴天", state: .review)],
                                       namesBy: .cloud)
        let data = try JSONEncoder().encode(book)
        let back = try JSONDecoder().decode(InboxBook.self, from: data)
        XCTAssertEqual(back.images["e1"], book.images["e1"])
        XCTAssertEqual(back.entries["e1"]?.kind, .image)
        XCTAssertTrue(back.images["e1"]?.textSent ?? false)

        // A file from before pictures: no images at all.
        var json = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        json["images"] = nil
        let older = try JSONDecoder().decode(InboxBook.self, from: JSONSerialization.data(withJSONObject: json))
        XCTAssertTrue(older.images.isEmpty)
        // A later build's kind or state reads as something this one knows.
        XCTAssertEqual(try JSONDecoder().decode(InboxImageTextState.self, from: Data("\"waiting\"".utf8)), .pending)
        XCTAssertEqual(try JSONDecoder().decode([InboxKind].self, from: Data("[\"video\"]".utf8)), [.song])
    }

    func test_should_deleteACopy_onlyOnceItsEntryHasBeenGone30s() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: []))
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .picked) else {
            return XCTFail("not kept")
        }
        await images.idle()
        _ = store.archive(id)
        await images.sweep().value
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: dir.path).count, 1, "Undo still has its time")
        clock += InboxImages.graceMs + 1
        await images.sweep().value
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: dir.path).count, 0)
        XCTAssertNil(store.image(id))
    }

    func test_should_keepArchivedImageCopyInUnlimitedInbox_andUnarchiveIntact() async throws {
        let store = makeStore(unlimited: true)
        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]))
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .picked) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let result = try XCTUnwrap(store.archive(id))
        XCTAssertTrue(result.kept)
        XCTAssertEqual(store.archived.map(\.id), [id])
        clock += InboxImages.graceMs + 1
        await images.sweep().value
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: dir.path).count, 1, "archived image kept in unlimited Inbox")
        XCTAssertNotNil(store.image(id))
        store.unarchive(id)
        XCTAssertEqual(store.entry(id)?.state, .inbox)
        XCTAssertNotNil(store.image(id))
        XCTAssertTrue(FileManager.default.fileExists(atPath: images.url(try XCTUnwrap(store.image(id))).path))
    }

    func test_should_groupTheScrapbookByDay() {
        let calendar = Calendar(identifier: .gregorian)
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        func row(_ id: String, _ kind: InboxKind, minutesAgo: Double) -> InboxRowUI {
            let at = Int64((now.timeIntervalSince1970 - minutesAgo * 60) * 1000)
            return InboxRowUI(entry: InboxEntry(
                id: id, kind: kind, title: id, artist: "", album: nil, artworkUrl: nil, coverKey: nil, coverProfileId: nil,
                isrc: nil, upc: nil, durationSec: nil, origin: .added, originService: nil, originProvider: nil,
                originId: nil, dedupeKey: id, state: .inbox, addedAt: at, listedAt: at, updatedAt: at), accounts: [])
        }
        let start = calendar.startOfDay(for: now)
        let minutesToday = now.timeIntervalSince(start) / 60
        let rows = [row("a", .song, minutesAgo: 1), row("b", .image, minutesAgo: 2), row("c", .image, minutesAgo: 3),
                    row("d", .album, minutesAgo: 4), row("e", .image, minutesAgo: minutesToday + 60)]
        let days = InboxDays.group(rows, calendar: calendar)
        XCTAssertEqual(days.map { $0.rows.map(\.id) }, [["a", "b", "c", "d"], ["e"]])
        XCTAssertEqual(InboxDays.label(days[0].key, now: now, calendar: calendar), InboxImageCopy.today)
        XCTAssertEqual(InboxDays.label(days[1].key, now: now, calendar: calendar), InboxImageCopy.yesterday)
    }

    // MARK: The page

    func test_should_pickWords_joinThem_andSearchGoogleForThem() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["推荐《夜航星》不才"]))
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let page = InboxImagePageModel(entryId: id)
        page.images = images
        page.openWords()
        let tiles = try XCTUnwrap(page.words?.tiles)
        XCTAssertFalse(tiles.isEmpty)
        XCTAssertFalse(tiles.contains { $0.text.contains("《") }, "brackets aren't words")
        let star = try XCTUnwrap(tiles.firstIndex { $0.text.contains("夜") })
        page.pickRange(from: tiles[star].index, to: tiles[tiles.count - 1].index, adding: true, base: [])
        XCTAssertTrue(page.words?.query.contains("不才") ?? false, page.words?.query ?? "")
        // 全选, and 清空 once all are picked.
        let allBefore = page.words?.picked.count == tiles.count
        page.pickAll()
        XCTAssertEqual(page.words?.picked.count, allBefore ? 0 : tiles.count)
        page.pickAll()
        XCTAssertEqual(page.words?.picked.count, allBefore ? tiles.count : 0)
        page.setCharacters(true)
        XCTAssertGreaterThan(page.words?.tiles.count ?? 0, tiles.count)

        let url = try XCTUnwrap(InboxImagePageModel.googleURL(" 夜航星 不才 "))
        XCTAssertEqual(url.host, "www.google.com")
        XCTAssertEqual(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first?.value, "夜航星 不才")
    }

    func test_should_confirmTearOffAndFix_aSongOnThePage() async throws {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]),
                                catalog: ["p1": [Self.hit("p1", "晴天", "周杰伦")]])
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let page = InboxImagePageModel(entryId: id)
        page.images = images
        var notices: [String] = []
        page.notify = { text, _ in notices.append(text) }
        let key = try XCTUnwrap(store.image(id)?.songs.first?.key)
        page.tearOff(key)
        XCTAssertEqual(store.image(id)?.songs.first?.dismissed, true)
        XCTAssertEqual(notices, [InboxImageCopy.torn])
        page.fix = ImageFixUI(key: key, search: ImageSearchUI(query: "晴天"))
        page.pickFix(ImageHitUI(hit: Self.hit("p2", "晴天 (Live)", "周杰伦"), accountName: nil, tags: ["live"]))
        let fixed = try XCTUnwrap(store.image(id)?.songs.first)
        XCTAssertEqual(fixed.state, .found)
        XCTAssertTrue(fixed.fixed)
        XCTAssertEqual(fixed.profileId, "p2")
        XCTAssertNil(page.fix)
    }

    func test_should_filterVersionTags_showLookingAfterOcr_andClearPageState() async throws {
        XCTAssertEqual(InboxImagePageModel.tagsOf(["Live", "acoustic", "radio edit"]), ["live"])
        XCTAssertEqual(InboxImagePageModel.tagsOf(["现场版", "翻唱", "Club Mix"]), ["live", "cover", "remix"])
        XCTAssertEqual(InboxImagePageModel.tagsOf(["ライブ", "カバー"]), ["live", "cover"])
        XCTAssertEqual(InboxImagePageModel.tagsOf(["remastered", "deluxe"]), [])

        let workingReading = InboxImage(entryId: "e", fileName: "a.png", mimeType: "image/png", width: 100, height: 100,
                                        sizeBytes: 1, contentHash: "h", screenshot: true, appName: nil, textState: .pending)
        XCTAssertEqual(InboxImageName.state(workingReading), InboxImageCopy.reading)
        let workingLooking = InboxImage(entryId: "e", fileName: "a.png", mimeType: "image/png", width: 100, height: 100,
                                        sizeBytes: 1, contentHash: "h", screenshot: true, appName: nil, textState: .read,
                                        text: "晴天 - 周杰伦", songsState: .pending)
        XCTAssertEqual(InboxImageName.state(workingLooking), InboxImageCopy.looking)

        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]))
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            return XCTFail("not kept")
        }
        await images.idle()
        let page = InboxImagePageModel(entryId: id)
        page.images = images
        page.openWords()
        page.closeWords()
        XCTAssertNil(page.words)

        page.openWords()
        page.highlight = "k"
        page.fix = ImageFixUI(key: "k", search: ImageSearchUI(query: "晴天"))
        page.clearReading()
        XCTAssertNil(page.words)
        XCTAssertNil(page.fix)
        XCTAssertNil(page.highlight)
    }

    // MARK: 改

    @MainActor private final class Gate { var open = false; var fails = false }

    /// 改 open on the page's one song, its search answering once the gate opens.
    private func pageFixing(_ gate: Gate) async throws -> InboxImagePageModel {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["晴天 - 周杰伦"]),
                                catalog: ["p1": [Self.hit("p1", "晴天", "周杰伦")]])
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            throw InboxTextReadError()
        }
        await images.idle()
        let hit = Self.hit("p1", "晴天", "周杰伦")
        images.finder = InboxImageFinder(accounts: { Self.accounts }, search: { _, _ in
            while !gate.open { try await Task.sleep(for: .milliseconds(5)) }
            if gate.fails { throw InboxTextReadError() }
            return [hit]
        })
        let page = InboxImagePageModel(entryId: id)
        page.images = images
        let defaults = UserDefaults(suiteName: "inbox-fix-\(UUID().uuidString)")!
        page.coordinator = InboxCoordinator(store: InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .cap10)))
        page.coordinator.accounts = { Self.accounts }
        page.openFix(try XCTUnwrap(page.image?.songs.first?.key))
        return page
    }

    func test_should_showWhatWasFound_when_theWordsAreEditedMeanwhile() async throws {
        let gate = Gate()
        let page = try await pageFixing(gate)
        XCTAssertEqual(page.fix?.search.running, true)
        page.fix?.search.query = "晴天 周"
        gate.open = true
        for _ in 0..<100 where page.fix?.search.running == true { try? await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(page.fix?.search.running, false, "the wheel stops")
        XCTAssertEqual(page.fix?.search.query, "晴天 周", "the words typed stay")
        XCTAssertEqual(page.fix?.search.hits.first?.hit.title, "晴天")
    }

    func test_should_sayItFailed_when_noAccountCouldBeAsked() async throws {
        let gate = Gate()
        gate.fails = true
        gate.open = true
        let page = try await pageFixing(gate)
        for _ in 0..<100 where page.fix?.search.running == true { try? await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(page.fix?.search.failed, true, "not \"Nothing found\"")
        XCTAssertEqual(page.fix?.search.hits, [])
    }

    // MARK: Searching is Yoin's one Search (51, 2026-12-18)

    private func pageOnChat() async throws -> InboxImagePageModel {
        let store = makeStore()
        let images = makeImages(store, reader: CannedReader(lines: ["推荐《夜航星》不才"]))
        guard case .kept(let id, _) = await images.importData(Self.png(), name: nil, origin: .pasted) else {
            struct NotKept: Error {}
            throw NotKept()
        }
        await images.idle()
        let page = InboxImagePageModel(entryId: id)
        page.images = images
        page.sheetDownDelay = .zero
        return page
    }

    func test_should_handPickedWordsToSearch_andLeave_when_yoinSearchIsTapped() async throws {
        let page = try await pageOnChat()
        let model = AppModel()
        page.openWords()
        let tiles = try XCTUnwrap(page.words?.tiles)
        page.pickRange(from: tiles[0].index, to: tiles[tiles.count - 1].index, adding: true, base: [])
        page.setWordsQuery("  夜航星 不才 \n")
        let task = try XCTUnwrap(page.searchPicked(model: model))
        XCTAssertTrue(page.leave)
        await task.value
        XCTAssertEqual(model.searchStartQuery, "夜航星 不才")
        XCTAssertTrue(model.searchActive, "Search opens, its field holding the words")
    }

    func test_should_handTheDocksWordsToSearch_andLeave_when_sent() async throws {
        let page = try await pageOnChat()
        let model = AppModel()
        page.dockQuery = " 晴天 周杰伦  "
        let task = try XCTUnwrap(page.submitDock(model: model))
        XCTAssertTrue(page.leave)
        await task.value
        XCTAssertEqual(model.searchStartQuery, "晴天 周杰伦")
        XCTAssertTrue(model.searchActive)
    }

    func test_should_tellAnOpenSearchToTakeTheWords_when_searchIsAlreadyUp() async throws {
        let page = try await pageOnChat()
        let model = AppModel()
        model.searchActive = true
        let told = expectation(forNotification: .yoinSearchStartQuery, object: nil)
        page.dockQuery = "Creep"
        await page.submitDock(model: model)?.value
        await fulfillment(of: [told], timeout: 1)
        XCTAssertEqual(model.searchStartQuery, "Creep")
    }

    func test_should_keepTheWords_untilTheFieldSaysSomethingElseOrSearchCloses() {
        let model = AppModel()
        model.searchStartQuery = "Creep"
        model.searchStartsOnCatalog = true
        model.dropSearchStart(unless: "Creep")
        XCTAssertEqual(model.searchStartQuery, "Creep", "the field took it; a Search built again takes it too")
        XCTAssertTrue(model.searchStartsOnCatalog)
        model.dropSearchStart(unless: "Cree")
        XCTAssertNil(model.searchStartQuery)
        XCTAssertFalse(model.searchStartsOnCatalog)
        model.searchStartQuery = "Creep"
        model.dropSearchStart()
        XCTAssertNil(model.searchStartQuery, "Search closed")
    }

    func test_should_doNothing_when_theWordsAreBlank() async throws {
        let page = try await pageOnChat()
        let model = AppModel()
        page.dockQuery = "   \n"
        XCTAssertNil(page.submitDock(model: model))
        page.openWords()
        XCTAssertNil(page.searchPicked(model: model), "nothing picked")
        XCTAssertFalse(page.leave)
        XCTAssertNil(model.searchStartQuery)
        XCTAssertFalse(model.searchActive)
        XCTAssertNil(InboxImagePageModel.searchWords(" \t "))
        XCTAssertEqual(InboxImagePageModel.searchWords(" 晴天 "), "晴天")
    }
}
