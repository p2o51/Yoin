import XCTest
@testable import Yoin

/// The Spotify devices sheet's lines (NowPlaying/SpotifyDevicesSheet, Android DevicesSheet, parity C-U10):
/// a failure shows above the list on its own, so a list with devices no longer hides it.
@MainActor
final class SpotifyDevicesSheetTests: XCTestCase {
    private let device = SpotifySource.Device(id: "d", name: "Desk", type: "Computer", isActive: false)

    func test_should_sayNothingWhereTheListIs_when_devicesAreThere() {
        XCTAssertNil(SpotifyDevicesSheet.statusLine(devices: [device], failed: true))
        XCTAssertNil(SpotifyDevicesSheet.statusLine(devices: [device], failed: false))
    }

    func test_should_sayItIsLooking_when_notLoadedYet() {
        XCTAssertEqual(SpotifyDevicesSheet.statusLine(devices: nil, failed: false), loc("Looking for devices…"))
    }

    func test_should_dropAnOldFailure_when_aLaterReadGoesThrough() {
        XCTAssertNil(SpotifyDeviceReads.failure(after: nil, showing: "No connection", moveFailed: false))
    }

    func test_should_sayAReadFailed_when_devicesAreAlreadyListed() {
        XCTAssertEqual(SpotifyDeviceReads.failure(after: "No connection", showing: nil, moveFailed: false), "No connection")
    }

    func test_should_keepWhatAMoveSaid_when_theListIsReadAfterIt() {
        XCTAssertEqual(SpotifyDeviceReads.failure(after: nil, showing: "Asleep", moveFailed: true), "Asleep")
        XCTAssertEqual(SpotifyDeviceReads.failure(after: "No connection", showing: "Asleep", moveFailed: true), "Asleep")
    }

    func test_should_leaveTheEmptyLineToTheFailure_when_theLoadFailed() {
        XCTAssertNil(SpotifyDevicesSheet.statusLine(devices: [], failed: true))
        XCTAssertNotNil(SpotifyDevicesSheet.statusLine(devices: [], failed: false))
    }

    /// A read that ends when the test says.
    @MainActor private final class Held {
        private var go: CheckedContinuation<[SpotifySource.Device], any Error>?
        var started: Bool { go != nil }
        func read() async throws -> [SpotifySource.Device] { try await withCheckedThrowingContinuation { go = $0 } }
        func end(_ result: Result<[SpotifySource.Device], any Error>) { go?.resume(with: result); go = nil }
    }

    private func start(_ reads: SpotifyDeviceReads, _ held: Held, moveFailed: Bool = false) async -> Task<Void, Never> {
        let task = Task { await reads.load(moveFailed: moveFailed) { try await held.read() } }
        while !held.started { await Task.yield() }
        return task
    }

    func test_should_ignoreAnEarlierRead_when_itEndsAfterALaterOne() async {
        let phone = SpotifySource.Device(id: "p", name: "Phone", type: "Smartphone", isActive: false)
        for late: Result<[SpotifySource.Device], any Error> in [.failure(URLError(.timedOut)), .success([phone])] {
            let reads = SpotifyDeviceReads(), slow = Held(), quick = Held()
            let a = await start(reads, slow), b = await start(reads, quick)
            quick.end(.success([device]))
            await b.value
            XCTAssertFalse(reads.loading, "the read left over doesn't count")
            slow.end(late)
            await a.value
            XCTAssertNil(reads.failure)
            XCTAssertEqual(reads.devices, [device])
        }
    }

    func test_should_keepWhatAMoveSaid_when_anEarlierReadEndsDuringItsReload() async {
        let reads = SpotifyDeviceReads(), slow = Held(), reload = Held()
        let a = await start(reads, slow)
        reads.failure = "Asleep"
        let b = await start(reads, reload, moveFailed: true)
        slow.end(.success([device]))
        await a.value
        XCTAssertEqual(reads.failure, "Asleep")
        reload.end(.success([device]))
        await b.value
        XCTAssertEqual(reads.failure, "Asleep")
        XCTAssertEqual(reads.devices, [device])
    }

    func test_should_countTheEarlierRead_when_theLaterOneIsCalledOff() async {
        let reads = SpotifyDeviceReads(), slow = Held(), pull = Held()
        let a = await start(reads, slow), b = await start(reads, pull)
        pull.end(.failure(CancellationError()))
        await b.value
        XCTAssertNil(reads.failure)
        XCTAssertTrue(reads.loading)
        slow.end(.success([device]))
        await a.value
        XCTAssertEqual(reads.devices, [device])
        XCTAssertFalse(reads.loading)

        // The same when the earlier one ended first.
        let again = SpotifyDeviceReads()
        let c = await start(again, slow), d = await start(again, pull)
        slow.end(.success([device]))
        await c.value
        XCTAssertNil(again.devices)
        pull.end(.failure(CancellationError()))
        await d.value
        XCTAssertEqual(again.devices, [device])
        XCTAssertFalse(again.loading)
    }
}
