import UIKit
import XCTest
@testable import Yoin

/// The friends' music apps (Android `FriendsAppsStore` / `FriendsAppsTest`): empty by default, kept in the order
/// picked, put first by Share elsewhere; the new-feature page asks once.
@MainActor
final class FriendsAppsTests: XCTestCase {
    private var suite = ""
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        suite = "FriendsAppsTests.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suite)
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suite)
        super.tearDown()
    }

    func testEmptyByDefaultAndKeepsThePickedOrderAcrossLaunches() {
        let store = FriendsAppsStore(defaults: defaults)
        XCTAssertEqual(store.friendsApps, [])
        XCTAssertFalse(store.promptSeen)

        store.setFriendsApps([.netEaseMusic, .deezer, .tidal, .deezer])
        XCTAssertEqual(store.friendsApps, [.netEaseMusic, .deezer, .tidal], "a repeat keeps its first place")
        XCTAssertEqual(defaults.stringArray(forKey: FriendsAppsStore.appsKey), ["NetEaseMusic", "Deezer", "Tidal"],
                       "kept by the shared names, as Android keeps them")
        XCTAssertEqual(FriendsAppsStore(defaults: defaults).friendsApps, [.netEaseMusic, .deezer, .tidal])

        store.setFriendsApps([.qqMusic])
        XCTAssertEqual(FriendsAppsStore(defaults: defaults).friendsApps, [.qqMusic])
        store.setFriendsApps([])
        XCTAssertEqual(FriendsAppsStore(defaults: defaults).friendsApps, [])
    }

    func testAnAppThisBuildDoesntKnowIsSkipped() {
        defaults.set(["SomeFutureService", "AppleMusic"], forKey: FriendsAppsStore.appsKey)
        XCTAssertEqual(FriendsAppsStore(defaults: defaults).friendsApps, [.appleMusic])
    }

    func testFriendsAppsComeFirstInTheirOrderThenTheRestInTheirs() {
        // Share elsewhere's panel for a Spotify song: every service but Spotify, in panel order.
        let rest = ShareElsewhereServices.order.filter { $0 != .spotify }
        XCTAssertEqual(orderByFriends(rest: rest, friends: [.netEaseMusic, .tidal]),
                       [.netEaseMusic, .tidal, .appleMusic, .qqMusic, .deezer, .amazonMusic, .qobuz, .lineMusic])
        // A friend's app that is the subject's own service or switched off is left out; the rest keep their order.
        XCTAssertEqual(orderByFriends(rest: [.appleMusic, .qqMusic, .netEaseMusic], friends: [.spotify, .tidal, .qqMusic]),
                       [.qqMusic, .appleMusic, .netEaseMusic])
        XCTAssertEqual(orderByFriends(rest: rest, friends: []), rest, "no friends: panel order")
        XCTAssertEqual(Set(ShareElsewhereServices.order), Set(OpenInLink.Service.allCases), "every service in the panel")
    }

    func testAsksOnceOnlyAfterTheLandingAndNeverAfterAnAnswerOrSkip() {
        let store = FriendsAppsStore(defaults: defaults)
        // A fresh install mid-landing, or the landing on screen: no.
        XCTAssertFalse(shouldAskFriendsApps(landingDone: false, landingShowing: false, store: store))
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: true, store: store))
        // An existing install after the update: yes, once.
        XCTAssertTrue(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: store))
        store.markPromptSeen()
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: store))
        XCTAssertTrue(FriendsAppsStore(defaults: defaults).promptSeen, "remembered")

        // Chosen in Settings before the page came: no.
        let suite2 = "\(suite).chosen"
        let other = UserDefaults(suiteName: suite2)!
        defer { other.removePersistentDomain(forName: suite2) }
        let chosen = FriendsAppsStore(defaults: other)
        chosen.setFriendsApps([.qqMusic])
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: chosen))
    }

    // MARK: Service logos (Simple Icons, docs/share-elsewhere.md)

    func testLogosAreBundledForTheSixSimpleIconsServicesAndMonogramsStandInForTheRest() {
        for service in OpenInLink.Service.allCases {
            if let name = ServiceLogos.imageName(service) {
                XCTAssertNotNil(UIImage(named: name, in: .main, with: nil), "\(name) in the asset catalog")
            } else {
                XCTAssertFalse(ServiceLogos.monogram(service).isEmpty, "\(service) has a monogram")
            }
        }
        XCTAssertEqual(OpenInLink.Service.allCases.filter { ServiceLogos.imageName($0) != nil },
                       [.spotify, .appleMusic, .tidal, .netEaseMusic, .lineMusic, .deezer])
        XCTAssertNil(ServiceLogos.brandColor(.tidal), "a black mark takes the theme's ink")
        XCTAssertEqual(ServiceLogos.inkPull(dark: true), 0.08)
        XCTAssertEqual(ServiceLogos.inkPull(dark: false), 0.28)
    }
}
