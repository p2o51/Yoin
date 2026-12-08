import ShazamKit
import XCTest
@testable import Yoin

/// 听歌识曲 (Android #488, InboxViewModelRecognitionTest): the listen's states, the quiet hint, adding the song.
@MainActor
final class InboxRecognizeTests: XCTestCase {
    private final class ScriptedRecognizer: SongRecognizer {
        var events: [RecognitionEvent]
        var listens = 0
        init(_ events: [RecognitionEvent]) { self.events = events }
        func listen() -> AsyncStream<RecognitionEvent> {
            listens += 1
            let events = events
            return AsyncStream { c in
                events.forEach { c.yield($0) }
                c.finish()
            }
        }
    }

    private func settle() async {
        for _ in 0..<10 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(30))
    }

    private let song = RecognizedSong(title: "Get Lucky", artist: "Daft Punk", album: "Random Access Memories",
                                      isrc: "USQX91300108", artworkURL: URL(string: "https://example.com/c.jpg"))

    func test_should_findTheSong_andAddItAsARecognizedEntry() async {
        let model = InboxRecognizeModel(recognizer: ScriptedRecognizer([.level(0.4), .result(song)]))
        model.permission = { .granted }
        model.begin()
        await settle()
        XCTAssertEqual(model.state, .found(song))
        XCTAssertEqual(model.foundSerial, 1)
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(
            defaults: UserDefaults(suiteName: "rec-\(UUID().uuidString)")!, mode: .cap10))
        let coordinator = InboxCoordinator(store: store)
        coordinator.accounts = { [] }
        model.addToInbox(coordinator)
        let entry = store.items.first?.entry
        XCTAssertEqual(entry?.title, "Get Lucky")
        XCTAssertEqual(entry?.origin, .recognized)
        XCTAssertEqual(entry?.isrc, "USQX91300108")
        XCTAssertEqual(entry?.kind, .song)
    }

    func test_should_sayNoMatch_andListenAgainOnRetry() async {
        let recognizer = ScriptedRecognizer([.result(nil)])
        let model = InboxRecognizeModel(recognizer: recognizer)
        model.permission = { .granted }
        model.begin()
        await settle()
        XCTAssertEqual(model.state, .noMatch)
        model.retry()
        await settle()
        XCTAssertEqual(recognizer.listens, 2)
    }

    func test_should_askFirst_thenListen_orSayDenied() async {
        let model = InboxRecognizeModel(recognizer: ScriptedRecognizer([.result(nil)]))
        model.permission = { .undetermined }
        model.begin()
        XCTAssertEqual(model.state, .rationale, "Yoin says why before the system prompt")
        model.requestPermission = { false }
        await model.allowMicrophone()
        XCTAssertEqual(model.state, .denied)
        model.permission = { .denied }
        model.begin()
        XCTAssertEqual(model.state, .denied)
    }

    func test_should_showFailures() async {
        let model = InboxRecognizeModel(recognizer: ScriptedRecognizer([.failure(.network)]))
        model.permission = { .granted }
        model.begin()
        await settle()
        XCTAssertEqual(model.state, .failed(.network))
        XCTAssertEqual(InboxRecognizeCopy.failure(.network), InboxRecognizeCopy.failedNetwork)
    }

    func test_should_hintTheRoomIsQuiet_afterSilence() async {
        var clock = Date(timeIntervalSince1970: 1_000)
        let quiet = (0..<10).map { _ in RecognitionEvent.level(0.01) }
        let recognizer = ScriptedRecognizer(quiet)
        let model = InboxRecognizeModel(recognizer: recognizer)
        model.permission = { .granted }
        model.now = { clock.addTimeInterval(0.5); return clock }
        model.begin()
        await settle()
        XCTAssertTrue(model.quiet, "5 s of silence")
        // A loud moment clears it.
        recognizer.events = [.level(0.01), .level(0.5)]
        model.retry()
        await settle()
        XCTAssertFalse(model.quiet)
    }

    func test_should_mapTheLevel_fromSilenceToLoud() {
        XCTAssertEqual(SongRecognition.level(rms: 0), 0)
        XCTAssertEqual(SongRecognition.level(rms: pow(10, -60 / 20)), 0, "under −50 dB is silence")
        XCTAssertEqual(SongRecognition.level(rms: pow(10, -30 / 20)), 0.5, accuracy: 0.001)
        XCTAssertEqual(SongRecognition.level(rms: 1), 1)
    }

    func test_should_layTheCoverOnTheFieldsLattice() {
        let made = CoverCell.cells(nil, side: 150, pitch: 6, sheet: CGSize(width: 400, height: 800))
        XCTAssertGreaterThan(made.cells.count, 600)
        XCTAssertTrue(made.cells.allSatisfy { $0.u >= -0.02 && $0.u <= 1.02 && $0.v <= 1.02 })
        XCTAssertNil(made.average, "no picture: the backdrop takes the theme's colour")
    }

    // MARK: Errors (ShazamKit's matchAttemptFailed is a network failure only when its cause is)

    func test_should_sayCouldntConnect_onlyForANetworkCause() {
        let url = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)
        let network = NSError(domain: SHErrorDomain, code: SHError.Code.matchAttemptFailed.rawValue,
                              userInfo: [NSUnderlyingErrorKey: url])
        XCTAssertEqual(ShazamKitRecognizer.failure(network), .network)
        // The App Service not enabled for the App ID answers matchAttemptFailed with no network cause.
        let service = NSError(domain: SHErrorDomain, code: SHError.Code.matchAttemptFailed.rawValue)
        XCTAssertEqual(ShazamKitRecognizer.failure(service), .unavailable)
        XCTAssertEqual(ShazamKitRecognizer.failure(NSError(domain: "other", code: 1)), .unavailable)
    }

    // MARK: The field (Android #523: sparse drifts, fuller at the edges)

    func test_should_printTheFieldSparsely_andFullerAtTheEdges() {
        var mid = 0.0, foot = 0.0
        var n = 0
        for q in 0..<60 {
            for r in 0..<60 {
                let x = Double(q) * 6, y = Double(r) * 5.2
                let a = sin(x * 2 * .pi / 170), b = sin(y * 2 * .pi / 130)
                let swell = 0.5 + 0.25 * (a + b) + (RecognizeField.siteHash(q, r) - 0.5) * RecognizeField.siteJitter
                mid += RecognizeField.printed(swell, edge: 0) > 0.05 ? 1 : 0
                foot += RecognizeField.printed(swell, edge: 1) > 0.05 ? 1 : 0
                n += 1
            }
        }
        XCTAssertLessThan(mid / Double(n), 0.6, "open paper between the drifts")
        XCTAssertGreaterThan(mid / Double(n), 0.1)
        XCTAssertGreaterThan(foot, mid, "the bottom edge prints fuller")
        XCTAssertEqual(RecognizeField.k0, 0.332, accuracy: 0.001)
    }

    func test_should_hashEachSiteToAFixedShare() {
        let a = RecognizeField.siteHash(3, 7)
        XCTAssertEqual(a, RecognizeField.siteHash(3, 7))
        XCTAssertNotEqual(a, RecognizeField.siteHash(4, 7))
        for q in -2..<40 { for r in 0..<40 { XCTAssertTrue((0...1).contains(RecognizeField.siteHash(q, r))) } }
    }
}
