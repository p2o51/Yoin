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

/// A catalog id that isn't in the storefront (Apple answers 404): asked for its equivalent once, else a message the
/// JVM turns into "isn't available in your region (jp)".
@MainActor
final class CatalogUnavailableTests: XCTestCase {
    func testUnavailableMessageNamesTheStorefront() {
        let m = MusicKitEngine.unavailableMessage("1824309845", storefront: "jp")
        XCTAssertTrue(m.hasPrefix("unavailable(jp): "), m)
        XCTAssertTrue(m.contains("1824309845"), m)
    }

    func testEquivalentsURL() {
        XCTAssertEqual(
            MusicKitEngine.equivalentsURL(storefront: "jp", id: "1824309845")?.absoluteString,
            "https://api.music.apple.com/v1/catalog/jp/songs?filter%5Bequivalents%5D=1824309845"
        )
        XCTAssertNil(MusicKitEngine.equivalentsURL(storefront: "jp", id: "i.AbC"))
        XCTAssertNil(MusicKitEngine.equivalentsURL(storefront: "j/p", id: "1"))
    }

    func testOnlyA404CountsAsNotFound() {
        XCTAssertFalse(MusicKitEngine.isNotFound(NSError(domain: NSURLErrorDomain, code: 404)))
        XCTAssertFalse(MusicKitEngine.isNotFound(CancellationError()))
    }
}

/// MusicKit failing a request because a newer queue request replaced it (next / previous clicked fast, YOI-138) is told
/// apart from a song that can't play, so the JVM neither skips nor says "Can't play".
final class QueueInterruptedTests: XCTestCase {
    private let interrupted = NSError(domain: "MPMusicPlayerControllerErrorDomain", code: 2, userInfo: [
        NSDebugDescriptionErrorKey: "Queue was interrupted by another queue",
    ])

    func testInterruptedByAnotherQueueIsSuperseded() {
        XCTAssertTrue(isQueueInterrupted(interrupted))
        XCTAssertTrue(isQueueInterrupted(NSError(domain: "MPErrorDomain", code: 1, userInfo: [NSUnderlyingErrorKey: interrupted])))
        XCTAssertEqual(musicKitErrorPrefix(interrupted), supersededPrefix)
    }

    func testRealFailuresAreNot() {
        let startItem = NSError(domain: "MPMusicPlayerControllerErrorDomain", code: 6, userInfo: [
            NSLocalizedDescriptionKey: "Prepare queue failed with unexpected start item",
        ])
        XCTAssertFalse(isQueueInterrupted(startItem))
        XCTAssertEqual(musicKitErrorPrefix(startItem), "")
        XCTAssertFalse(isQueueInterrupted(NSError(domain: "OtherDomain", code: 2)))
        XCTAssertEqual(musicKitErrorPrefix(NSError(domain: "ICErrorDomain", code: 3082)), restrictedPrefix)
    }
}
