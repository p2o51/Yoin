import XCTest
@testable import Yoin

/// The Magic links switches (Android `OpenInSettingsStore.disabledServices`, owner 2026-12-02): every service on
/// by default, kept by its shared name; a link from a service that is off is left alone by the clipboard card
/// and by "Open in Yoin" (the share).
@MainActor
final class LinkServiceSwitchesTests: XCTestCase {
    private var suite = ""
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        suite = "LinkServiceSwitchesTests.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suite)
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suite)
        super.tearDown()
    }

    private let spotifyTrack = "https://open.spotify.com/track/003vvx7Niy0yvhvHt4a68B?si=abc"
    private let deezerTrack = "https://www.deezer.com/fr/track/3135556"

    func testEveryServiceIsOnByDefaultAndASwitchPersistsByItsSharedName() {
        let settings = OpenInSettings(defaults: defaults)
        XCTAssertEqual(settings.disabledServices, [])
        XCTAssertEqual(settings.enabledServices, OpenInLink.Service.allCases)
        XCTAssertTrue(OpenInLink.Service.allCases.allSatisfy(settings.isServiceEnabled))

        settings.setServiceEnabled(.deezer, false)
        settings.setServiceEnabled(.qqMusic, false)
        XCTAssertFalse(settings.isServiceEnabled(.deezer))
        XCTAssertEqual(Set(defaults.stringArray(forKey: OpenInSettings.disabledServicesKey) ?? []), ["Deezer", "QQMusic"],
                       "kept as Android keeps it: the services turned off, by name")

        let reread = OpenInSettings(defaults: defaults)
        XCTAssertFalse(reread.isServiceEnabled(.deezer))
        XCTAssertFalse(reread.isServiceEnabled(.qqMusic))
        XCTAssertTrue(reread.isServiceEnabled(.spotify))
        XCTAssertFalse(reread.enabledServices.contains(.deezer))

        reread.setServiceEnabled(.deezer, true)
        XCTAssertEqual(OpenInSettings(defaults: defaults).disabledServices, ["QQMusic"])
    }

    func testAServiceNameThisBuildDoesntKnowLeavesTheOthersOn() {
        defaults.set(["SomeFutureService"], forKey: OpenInSettings.disabledServicesKey)
        let settings = OpenInSettings(defaults: defaults)
        XCTAssertEqual(settings.enabledServices, OpenInLink.Service.allCases)
    }

    // MARK: Gating

    private final class Box { var requests: [OpenInRequest] = [] }

    private final class Lookup: MusicLinkLookup {
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { nil }
    }

    private func coordinator(_ settings: OpenInSettings) -> (OpenInCoordinator, Box) {
        let c = OpenInCoordinator()
        c.lookup = Lookup()
        c.profiles = { [Profile(id: "sp", service: .spotify, createdAt: 1)] }
        c.activeId = { "sp" }
        c.serviceEnabled = { settings.isServiceEnabled($0) }
        c.noLinkHold = .milliseconds(50)
        let box = Box()
        c.perform = { box.requests.append($0) }
        return (c, box)
    }

    private func settle() async {
        for _ in 0..<20 { await Task.yield() }
    }

    func testAPastedLinkFromAServiceThatIsOffGetsNoCard() async throws {
        let settings = OpenInSettings(defaults: defaults)
        settings.setServiceEnabled(.deezer, false)
        let (c, box) = coordinator(settings)
        c.offerPaste()
        c.pasted(deezerTrack)
        XCTAssertEqual(c.prompt?.noLink, true, "left alone: the card says no music link, then goes")
        XCTAssertNil(c.prompt?.link)
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertNil(c.prompt)
        XCTAssertTrue(box.requests.isEmpty)

        // Another service is untouched.
        c.offerPaste()
        c.pasted(spotifyTrack)
        await settle()
        XCTAssertEqual(c.prompt?.link?.service, .spotify)

        // Switched back on: Deezer links come through again.
        settings.setServiceEnabled(.deezer, true)
        c.offerPaste()
        c.pasted(deezerTrack)
        await settle()
        XCTAssertEqual(c.prompt?.link?.service, .deezer)
    }

    func testASharedLinkFromAServiceThatIsOffSearchesTheRestOfTheText() async {
        let settings = OpenInSettings(defaults: defaults)
        settings.setServiceEnabled(.spotify, false)
        let (c, box) = coordinator(settings)
        c.offerShared("Blinding Lights \(spotifyTrack)")
        await settle()
        XCTAssertNil(c.prompt)
        XCTAssertEqual(box.requests, [.searchLibrary("Blinding Lights")])

        box.requests = []
        c.offerShared(spotifyTrack)
        await settle()
        XCTAssertNil(c.prompt)
        XCTAssertTrue(box.requests.isEmpty, "only the link was shared: nothing")

        c.offerShared("so good \(deezerTrack)")
        await settle()
        XCTAssertEqual(c.prompt?.link?.service, .deezer, "a service that is on still opens the card")
        XCTAssertEqual(c.prompt?.fromShare, true)
    }

    func testThePasteCardIsntOfferedWithEveryServiceOff() async {
        XCTAssertFalse(ClipboardLinkGate.shouldDetect(enabled: true, hasAccounts: true, landingOpen: false,
                                                      changeCount: 5, lastSeen: 4, anyServiceOn: false))
        let settings = OpenInSettings(defaults: defaults)
        OpenInLink.Service.allCases.forEach { settings.setServiceEnabled($0, false) }
        let watcher = ClipboardLinkWatcher(settings: settings, probe: Probe())
        let offered = await watcher.check(hasAccounts: true, landingOpen: false)
        XCTAssertFalse(offered)
        settings.setServiceEnabled(.appleMusic, true)
        let again = await ClipboardLinkWatcher(settings: settings, probe: Probe()).check(hasAccounts: true, landingOpen: false)
        XCTAssertTrue(again)
    }

    private struct Probe: PasteboardProbe {
        var changeCount = 3
        var mayHoldLink = true
        func probablyWebURL() async -> Bool { true }
    }
}
