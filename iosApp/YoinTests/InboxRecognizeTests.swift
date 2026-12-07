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
}
