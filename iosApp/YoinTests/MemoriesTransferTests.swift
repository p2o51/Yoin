import XCTest
import YoinShared
@testable import Yoin

/// 转移 Memories on iOS (YOI-248): :shared's runner over Swift's answers, the page over its state, and what iOS shows
/// of a run.
@MainActor
final class MemoriesTransferTests: XCTestCase {
    private final class FakeCatalog: MemoryCatalog {
        var tracks: [String: [CatalogTrack]] = [:]

        func searchTracks(_ query: String) async -> [CatalogTrack] { tracks[query] ?? [] }
        func searchAlbums(_ query: String) async -> [CatalogAlbum] { [] }
    }

    /// The app as the shared runner asks it, with [catalog] as both accounts' services.
    private final class FakeApp: NSObject, YoinTransferApp, @unchecked Sendable {
        let catalog: any MemoryCatalog
        var record: String?
        var written = 0
        init(catalog: any MemoryCatalog) { self.catalog = catalog }

        func readRecord() -> String? { record }
        func writeRecord(json: String?) { record = json }
        func accountKey(profileId: String) -> String? { nil }
        func backup() async -> ParsedBackup? { nil }
        func trackFacts(profileId: String) -> [SourceRef: SourceTrackFacts] { [:] }
        func services(targetProfileId: String, sourceProfileId: String?) -> (any YoinTransferServices)? {
            let services = MainActor.assumeIsolated { MemoryTransferServices(catalog: catalog) }
            return services
        }
        func onRunning() {}
        func onWritten() { written += 1 }
    }

    private let now: Int64 = 1_795_400_000_000

    /// :shared's runner over this app's stores, its questions answered in Swift (YOI-248).
    func test_should_copyWhatIsSure_when_theSharedRunnerAsksSwift() async throws {
        let dir = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let notes = NotesStore(fileURL: dir.appending(path: "notes.json"), scopes: .shared)
        let ratings = LocalRatings(fileURL: dir.appending(path: "ratings.json"), scopes: .shared)
        let albums = AlbumMemoryStore(fileURL: dir.appending(path: "albums.json"), scopes: .shared)
        let bridge = SyncDomainBridge(accounts: {
            .init(subsonic: [.init(profileId: "p-a", url: "https://a.example", username: "me", scope: "https://a.example|me"),
                             .init(profileId: "p-b", url: "https://b.example", username: "me", scope: "https://b.example|me")],
                  appleMusic: false, storefront: nil)
        }, notes: { notes }, ratings: { ratings }, albums: { albums })
        func note(_ id: String, _ track: String, _ title: String) -> SongNoteRow {
            SongNoteRow(id: id, profileId: "p-a", trackId: track, provider: "subsonic", content: "rain", createdAt: now, updatedAt: now,
                        title: title, artist: "Kiri Ono", positionMs: nil)
        }
        XCTAssertTrue(bridge.putNote(row: note("n1", "t1", "Paper Lanterns")))
        XCTAssertTrue(bridge.putNote(row: note("n2", "t2", "Nowhere")))
        let catalog = FakeCatalog()
        catalog.tracks["Paper Lanterns Kiri Ono"] = [
            CatalogTrack(track: MatchTrack(id: "subsonic:b1", title: "Paper Lanterns", artist: "Kiri Ono", album: nil, durationSec: nil, isrc: nil)),
        ]
        let app = FakeApp(catalog: catalog)
        let transfer = YoinMemoryTransfer(domain: bridge, links: TrackAlbumLinkStore(fileURL: nil), kit: nil, app: app)
        func account(_ id: String) -> TransferAccount {
            TransferAccount(scope: "local-\(id)", provider: "subsonic", displayName: id, serverKey: "\(id).example", localProfileId: id)
        }
        let done = expectation(description: "done")
        transfer.onStateChange = { if $0?.record.phase == .done { done.fulfill() } }

        transfer.start(source: account("p-a"), target: account("p-b"))
        await fulfillment(of: [done], timeout: 20)

        let record = try XCTUnwrap(transfer.state?.record)
        XCTAssertEqual(record.moved, 1)
        XCTAssertEqual(record.left.map(\.key), ["track:subsonic:t2"])
        XCTAssertEqual(bridge.notes(profileId: "p-b").map(\.trackId), ["b1"])
        XCTAssertEqual(bridge.notes(profileId: "p-a").count, 2)
        XCTAssertNotNil(app.record)
    }

    func test_should_tellARestFromAMiss_byWhatTheServiceSaid() {
        func reason(_ error: Error) -> PauseReason? { MemoryTransferServices.answer(to: error).pause?.reason }
        XCTAssertEqual(reason(SpotifyAPIError.rateLimited(retryAfter: 7)), .limited)
        XCTAssertEqual(MemoryTransferServices.answer(to: SpotifyAPIError.rateLimited(retryAfter: 7)).pause?.retryAfterMs, 7_000)
        XCTAssertEqual(reason(SpotifyAPIError.unauthorized), .signedout)
        XCTAssertEqual(reason(SpotifyAPIError.http(status: 503, message: nil)), .offline)
        XCTAssertNil(reason(SpotifyAPIError.http(status: 404, message: nil)))
        XCTAssertEqual(reason(AppleMusicSource.RequestError(message: "busy", status: 429)), .limited)
        XCTAssertEqual(reason(URLError(.notConnectedToInternet)), .offline)
        XCTAssertEqual(reason(SubsonicException(kind: .wrongCredentials, code: 40, message: "no", httpStatus: nil, cause: nil).asError()), .signedout)
    }

    // MARK: The page

    private func account(_ id: String, _ provider: String = "subsonic", cloud: Bool = false) -> TransferFlowModel.Account {
        let account = TransferAccount(scope: "s-\(id)", provider: provider, displayName: id, serverKey: nil, localProfileId: cloud ? nil : id)
        return .init(id: cloud ? TransferFlowModel.cloudKey("s-\(id)") : TransferFlowModel.localKey(id),
                     source: YoinTransferSource(kind: cloud ? .cloudAccount : .localProfile, account: account), account: account, cloudOnly: cloud)
    }

    private func page(_ run: TransferRunState? = nil) -> TransferFlowModel {
        let model = TransferFlowModel(transfers: MemoryTransfers())
        model.show(accounts: [account("sp", "spotify"), account("am", "applemusic")], source: "local:sp", target: "local:am", run: run)
        return model
    }

    private func left(_ id: String, _ choices: [String] = []) -> LeftRecord {
        LeftRecord(album: false, provider: "spotify", id: id, title: id, artist: nil, durationSec: nil, choices: choices.map {
            ChoiceRecord(provider: "applemusic", id: $0, title: $0, artist: nil, album: nil, albumId: nil, durationSec: nil)
        })
    }

    func test_should_followTheRun_when_itStopsOrEnds() {
        XCTAssertEqual(page().step, .choose)
        XCTAssertEqual(page(PortabilityDemo.run(.running, moved: 1, left: [])).step, .running)
        XCTAssertEqual(page(PortabilityDemo.run(.stopped, moved: 1, left: [], stoppedBy: .offline)).step, .stopped)
        XCTAssertEqual(page(PortabilityDemo.run(.done, moved: 1, left: [])).step, .done)
    }

    func test_should_presetThePair_whenOnlyOneAnswerFits() {
        typealias Model = TransferFlowModel
        let sp = account("sp", "spotify"), am = account("am", "applemusic"), nas = account("nas"), old = account("old", cloud: true)
        var pair = Model.preset([sp, am, nas], args: .init(sourceProfileId: "sp", targetProfileId: "am"), active: "nas")
        XCTAssertEqual([pair.source, pair.target], ["local:sp", "local:am"])
        // The account in use is where Memories go.
        pair = Model.preset([sp, am, nas], args: .init(sourceProfileId: "sp"), active: "nas")
        XCTAssertEqual([pair.source, pair.target], ["local:sp", "local:nas"])
        pair = Model.preset([sp, am, nas], args: .init(sourceProfileId: "sp"), active: "sp")
        XCTAssertEqual([pair.source, pair.target], ["local:sp", nil])
        pair = Model.preset([sp, old], args: .init(), active: "sp")
        XCTAssertEqual([pair.source, pair.target], ["cloud:s-old", "local:sp"])
        pair = Model.preset([sp, am], args: .init(), active: "am")
        XCTAssertEqual([pair.source, pair.target], ["local:sp", "local:am"])
        pair = Model.preset([sp], args: .init(sourceProfileId: "sp"), active: "sp")
        XCTAssertEqual([pair.source, pair.target], ["local:sp", nil])
    }

    func test_should_swapOnlyAccountsOnThisDevice() {
        let model = page()
        model.swap()
        XCTAssertEqual([model.sourceKey, model.targetKey], ["local:am", "local:sp"])
        model.show(accounts: [account("old", cloud: true), account("am", "applemusic")], source: "cloud:s-old", target: "local:am")
        XCTAssertFalse(model.canSwap)
        model.swap()
        XCTAssertEqual(model.sourceKey, "cloud:s-old")
    }

    func test_should_checkOnlyWhatWasPicked_when_reviewing() {
        let model = page(PortabilityDemo.run(.done, moved: 3, left: [left("none"), left("live", ["a", "b"])], total: 5))
        XCTAssertFalse(model.cleanable, "something stays")
        model.review()
        XCTAssertEqual(model.step, .review)
        XCTAssertEqual(model.rows.map(\.item.id), ["live", "none"], "the unsure ones first")
        XCTAssertEqual(model.picked, 0)
        model.choose("track:spotify:live", 1)
        model.setChecked("track:spotify:none", true)
        XCTAssertEqual(model.rows.filter(\.checked).map { $0.choice?.id }, ["b"])
        XCTAssertTrue(model.back(), "back to the result")
        XCTAssertEqual(model.step, .done)
        XCTAssertFalse(model.back(), "then the page closes")
        XCTAssertEqual(model.step, .done)
    }

    func test_should_holdTheSwipeBack_when_leavingMeansMoreThanAPop() {
        let model = page()
        XCTAssertFalse(model.holdsBack)
        model.show(accounts: [], source: nil, target: nil, run: PortabilityDemo.run(.running, moved: 0, left: []))
        XCTAssertFalse(model.holdsBack, "a run goes on without its page")
        model.show(accounts: [], source: nil, target: nil, run: PortabilityDemo.run(.done, moved: 1, left: [left("x", ["a"])]), review: true)
        XCTAssertTrue(model.holdsBack)
        XCTAssertTrue(TransferFlowView.swipedBack(120, 0))
        XCTAssertTrue(TransferFlowView.swipedBack(30, 900))
        XCTAssertFalse(TransferFlowView.swipedBack(10, 900))
    }

    func test_should_offerTheWayIn_when_appleMusicHasOneSpotifyBesideIt() {
        func profile(_ id: String, _ service: Profile.Service) -> Profile { Profile(id: id, service: service, createdAt: 1) }
        let apple = profile("am", .appleMusic), spotify = profile("sp", .spotify)
        XCTAssertEqual(ServiceSetupView.transferSource(into: apple, among: [apple, spotify])?.id, "sp")
        XCTAssertNil(ServiceSetupView.transferSource(into: apple, among: [apple, spotify, profile("sp2", .spotify)]))
        XCTAssertNil(ServiceSetupView.transferSource(into: spotify, among: [apple, spotify]))
    }

    // MARK: What iOS shows

    func test_should_sayWhereItStands_inTheLiveActivity() {
        var text = TransferCopy.activity(PortabilityDemo.run(.running, moved: 40, left: [left("x")], total: 90))
        XCTAssertEqual(text, TransferActivityText(title: SyncCopy.s("settings_xfer_running", "Apple Music"),
                                                  subtitle: SyncCopy.s("settings_xfer_progress", 41, 90), done: 41, total: 90))
        text = TransferCopy.activity(PortabilityDemo.run(.running, moved: 40, left: [], waiting: .limited))
        XCTAssertEqual(text.subtitle, SyncCopy.s("settings_xfer_waiting_limited", "Apple Music"))
        text = TransferCopy.activity(PortabilityDemo.run(.stopped, moved: 40, left: [], stoppedBy: .signedout))
        XCTAssertEqual(text.subtitle, SyncCopy.s("settings_xfer_stopped_signed_out", "Apple Music"))
        text = TransferCopy.activity(PortabilityDemo.run(.done, moved: 88, left: [left("x"), left("y")], total: 90))
        XCTAssertTrue(text.title.contains("88"))
        XCTAssertTrue(text.subtitle.contains("2") && text.subtitle.contains("Chen"), text.subtitle)
        XCTAssertFalse(text.subtitle.contains("%"), text.subtitle)
    }

    func test_should_notComeBackByItself_when_theLiveActivityWasEnded() {
        XCTAssertTrue(MemoryTransferTask.shows(asked: false, ended: false))
        XCTAssertFalse(MemoryTransferTask.shows(asked: false, ended: true))
        XCTAssertTrue(MemoryTransferTask.shows(asked: true, ended: true))
        let allowed = Bundle.main.object(forInfoDictionaryKey: "BGTaskSchedulerPermittedIdentifiers") as? [String]
        XCTAssertEqual(allowed, [MemoryTransferTask.prefix + "*"])
    }
}

/// Android's copy as the backup and transfer pages read it (Localizable.xcstrings, manual keys).
@MainActor
final class PortabilityCopyTests: XCTestCase {
    func test_should_resolveEveryAndroidKey_inThisLanguage() {
        for key in ["settings_sync_export_title", "settings_sync_import_title", "settings_xfer_title", "settings_sync_read_checksum",
                    "settings_sync_import_verified_summary", "settings_xfer_leave", "playlist_restore_to_check", "settings_xfer_stopped_kept"] {
            XCTAssertNotEqual(SyncCopy.s(key), key)
        }
        XCTAssertTrue(SyncCopy.s("settings_xfer_progress", 2, 5).contains("5"))
        XCTAssertTrue(SyncCopy.s("settings_xfer_clean_body", "kiri", "N", "Chen").contains("kiri"))
    }

    func test_should_splitAPluralStat_intoItsNumberAndUnit() {
        let one = SyncCopy.stat("settings_sync_unit_accounts", 1), many = SyncCopy.stat("settings_sync_unit_accounts", 3)
        XCTAssertEqual(one.0, "1")
        XCTAssertEqual(many.0, "3")
        XCTAssertNotNil(many.1)
        XCTAssertFalse(many.1!.contains("%"))
        XCTAssertEqual(SyncCopy.joined(["a"]), "a")
        XCTAssertTrue(SyncCopy.joined(["a", "b", "c"]).hasSuffix("c"))
    }
}
