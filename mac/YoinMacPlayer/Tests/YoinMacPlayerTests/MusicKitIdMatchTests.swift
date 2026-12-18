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

/// Next / previous clicked fast (YOI-138, after #621): the last click decides the song. MusicKit's relative
/// `skipToNextEntry` steps from whatever entry is current when it runs, so with an earlier skip still in flight it would
/// step from the wrong song; and the state ticks taken meanwhile are from before the click.
@MainActor
final class RapidSkipTests: XCTestCase {
    func testTheNextEntryWithNothingInFlightIsMusicKitsOwnSkip() {
        XCTAssertEqual(MusicKitEngine.skipStep(to: 2, current: 1, settling: false), .next)
    }

    func testEverythingElseSetsTheQueueAgainAtTheSong() {
        XCTAssertEqual(MusicKitEngine.skipStep(to: 1, current: 1, settling: false), .restart, "the same song: from its start")
        XCTAssertEqual(MusicKitEngine.skipStep(to: 0, current: 1, settling: false), .restart, "back")
        XCTAssertEqual(MusicKitEngine.skipStep(to: 3, current: 1, settling: false), .restart, "further ahead")
        XCTAssertEqual(MusicKitEngine.skipStep(to: 0, current: nil, settling: false), .restart, "no current entry")
    }

    func testNextPreviousNextClickedFastNeverStepsFromAnEntryAnOlderRequestIsMoving() {
        // "Super in Love" (1) → next: MusicKit's own skip to "More" (2), still in flight.
        XCTAssertEqual(MusicKitEngine.skipStep(to: 2, current: 1, settling: false), .next)
        // → previous: MusicKit still says 1; the queue is set again at 1 (absolute, newest request wins).
        XCTAssertEqual(MusicKitEngine.skipStep(to: 1, current: 1, settling: true), .restart)
        // → next: MusicKit still says 1, but a request is in flight: not a relative step from it (which ended on 1).
        XCTAssertEqual(MusicKitEngine.skipStep(to: 2, current: 1, settling: true), .restart)
    }

    func testASkipThatLandedElsewhereIsSetAgainOnce() {
        XCTAssertTrue(MusicKitEngine.needsCorrection(target: 2, current: 1, corrected: false))
        XCTAssertFalse(MusicKitEngine.needsCorrection(target: 2, current: 1, corrected: true), "only once")
        XCTAssertFalse(MusicKitEngine.needsCorrection(target: 2, current: 2, corrected: false))
    }

    func testNoStateWhileASkipSettles() {
        let now = Date()
        XCTAssertTrue(MusicKitEngine.sendsState(settlingSince: nil, now: now))
        XCTAssertFalse(MusicKitEngine.sendsState(settlingSince: now.addingTimeInterval(-1), now: now))
        XCTAssertTrue(
            MusicKitEngine.sendsState(settlingSince: now.addingTimeInterval(-MusicKitEngine.settleTimeout), now: now),
            "not held back forever"
        )
    }
}
