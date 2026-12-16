import XCTest
@testable import YoinMacPlayer

/// Apple can answer a catalog song id with the song under another id (a re-delivered single, say). The engine caches
/// it under the id it asked for, so the queue finds it instead of failing "Apple Music song … not found".
@MainActor
final class MusicKitIdMatchTests: XCTestCase {
    func testAllFoundNothingToMatch() {
        let m = MusicKitEngine.matchCatalogIds(requested: ["1", "2"], returned: ["2", "1"])
        XCTAssertEqual(m.remapped, [:])
        XCTAssertEqual(m.unresolved, [])
    }

    func testOneSongBackUnderAnotherId() {
        // A single: one id asked, one song back under a new id.
        let m = MusicKitEngine.matchCatalogIds(requested: ["1440000001"], returned: ["1600000002"])
        XCTAssertEqual(m.remapped, ["1440000001": "1600000002"])
        XCTAssertEqual(m.unresolved, [])
    }

    func testOneMissingOneExtraInABatchPairs() {
        let m = MusicKitEngine.matchCatalogIds(requested: ["1", "2", "3"], returned: ["1", "9", "3"])
        XCTAssertEqual(m.remapped, ["2": "9"])
        XCTAssertEqual(m.unresolved, [])
    }

    func testAmbiguousLeftToSingleLookups() {
        let m = MusicKitEngine.matchCatalogIds(requested: ["1", "2", "3"], returned: ["1", "8", "9"])
        XCTAssertEqual(m.remapped, [:])
        XCTAssertEqual(m.unresolved, ["2", "3"])
    }

    func testGoneFromTheCatalogStaysUnresolved() {
        let m = MusicKitEngine.matchCatalogIds(requested: ["1", "2"], returned: ["1"])
        XCTAssertEqual(m.remapped, [:])
        XCTAssertEqual(m.unresolved, ["2"])
    }

    func testIdKind() {
        XCTAssertEqual(MusicKitEngine.idKind("1440000001"), "catalog")
        XCTAssertEqual(MusicKitEngine.idKind("i.AbC123"), "library")
    }
}

/// The account's content restrictions (explicit content blocked) told apart from other MusicKit failures, so the JVM
/// can say so instead of a bare "Can't play".
final class ContentRestrictedTests: XCTestCase {
    func testAppleCode3082UnderAnotherError() {
        let inner = NSError(domain: "ICErrorDomain", code: 3082)
        let outer = NSError(domain: "MPMusicPlayerControllerErrorDomain", code: 6, userInfo: [NSUnderlyingErrorKey: inner])
        XCTAssertTrue(isContentRestricted(outer))
    }

    func testDescriptionNamingExplicitContent() {
        let e = NSError(domain: "MPErrorDomain", code: 1, userInfo: [
            NSLocalizedDescriptionKey: "Explicit content is not allowed by Screen Time",
        ])
        XCTAssertTrue(isContentRestricted(e))
    }

    func testOtherFailuresAreNot() {
        XCTAssertFalse(isContentRestricted(NSError(domain: "MPMusicPlayerControllerErrorDomain", code: 6, userInfo: [
            NSLocalizedDescriptionKey: "Prepare queue failed with unexpected start item",
        ])))
        XCTAssertFalse(isContentRestricted(NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)))
    }
}
