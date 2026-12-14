import XCTest
@testable import Yoin

/// The friends' apps question in the landing and as the one-time new-feature page (Android FriendsApps.kt,
/// LandingViewModel.saveFriends, FriendsAppsStore.shouldAskFriendsApps): asked once, never again after an answer
/// or a skip, wherever it was put.
@MainActor
final class FriendsAppsPromptTests: XCTestCase {
    private var suites: [String] = []

    private func freshStore() -> FriendsAppsStore {
        let name = "FriendsAppsPromptTests.\(UUID().uuidString)"
        suites.append(name)
        return FriendsAppsStore(defaults: UserDefaults(suiteName: name)!)
    }

    override func tearDown() {
        for name in suites { UserDefaults(suiteName: name)?.removePersistentDomain(forName: name) }
        suites = []
        super.tearDown()
    }

    // MARK: shouldAskFriendsApps

    /// Every combination of the four inputs: only "through the landing, none on screen, never asked, nothing
    /// chosen" asks.
    func testShouldAskTruthTable() {
        for landingDone in [false, true] {
            for landingShowing in [false, true] {
                for promptSeen in [false, true] {
                    for chosen in [false, true] {
                        let store = freshStore()
                        if promptSeen { store.markPromptSeen() }
                        if chosen { store.setFriendsApps([.qqMusic]) }
                        let expected = landingDone && !landingShowing && !promptSeen && !chosen
                        XCTAssertEqual(shouldAskFriendsApps(landingDone: landingDone, landingShowing: landingShowing, store: store),
                                       expected,
                                       "done \(landingDone) showing \(landingShowing) seen \(promptSeen) chosen \(chosen)")
                    }
                }
            }
        }
    }

    func testOnlyARealLaunchAsks() {
        let store = freshStore()
        XCTAssertTrue(FriendsAppsPrompt.atLaunch(landingDone: true, landingShowing: false, store: store, launch: .normal))
        XCTAssertFalse(FriendsAppsPrompt.atLaunch(landingDone: true, landingShowing: false, store: store, launch: .demo),
                       "screenshot and demo launches never")
        XCTAssertFalse(FriendsAppsPrompt.atLaunch(landingDone: true, landingShowing: false, store: store, launch: .forced))
    }

    /// An install that had an account before the update: the landing gate marks it through, then the page asks.
    func testAnExistingInstallIsAskedAfterTheUpdateAndAFreshOneIsNot() {
        let existing = MemoryLandingStore()
        let existingLanding = LandingGate.atLaunch(store: existing, hasAccount: true, launch: .normal)
        XCTAssertTrue(FriendsAppsPrompt.atLaunch(landingDone: existing.isDone, landingShowing: existingLanding != nil,
                                                 store: freshStore(), launch: .normal))

        let fresh = MemoryLandingStore()
        let freshLanding = LandingGate.atLaunch(store: fresh, hasAccount: false, launch: .normal)
        XCTAssertFalse(FriendsAppsPrompt.atLaunch(landingDone: fresh.isDone, landingShowing: freshLanding != nil,
                                                  store: freshStore(), launch: .normal),
                       "a first run is in the landing, which asks the same question")
    }

    // MARK: The new-feature page

    func testDoneKeepsThePicksInOrderAndNeverAsksAgain() {
        let store = freshStore()
        var picked: [OpenInLink.Service] = []
        picked = FriendsAppsPrompt.toggled(picked, .netEaseMusic)
        picked = FriendsAppsPrompt.toggled(picked, .spotify)
        picked = FriendsAppsPrompt.toggled(picked, .deezer)
        picked = FriendsAppsPrompt.toggled(picked, .spotify)
        XCTAssertEqual(picked, [.netEaseMusic, .deezer], "a chip let go closes up the order")
        FriendsAppsPrompt.done(picked, store: store)
        XCTAssertEqual(store.friendsApps, [.netEaseMusic, .deezer])
        XCTAssertTrue(store.promptSeen)
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: store))
        // Cleared later in Settings: still never asked again.
        store.setFriendsApps([])
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: store))
    }

    func testSkipKeepsNothingAndNeverAsksAgain() {
        let store = freshStore()
        FriendsAppsPrompt.skip(store: store)
        XCTAssertEqual(store.friendsApps, [])
        XCTAssertTrue(store.promptSeen)
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: store))
    }

    // MARK: The landing's Friends step

    func testTheFriendsStepComesRightBeforeReadyInEveryList() {
        for picked: Set<LandingService> in [[], [.subsonic], [.spotify, .appleMusic]] {
            for hasAccount in [false, true] {
                let steps = landingSteps(picked: picked, hasAccount: hasAccount)
                XCTAssertEqual(Array(steps.suffix(2)), [.friends, .ready])
                XCTAssertEqual(steps.filter { $0 == .friends }.count, 1)
            }
        }
        XCTAssertLessThan(LandingStep.home.order, LandingStep.friends.order)
        XCTAssertLessThan(LandingStep.friends.order, LandingStep.ready.order)
    }

    func testFriendsStepSaysSkipUntilSomethingIsPickedAndAsksInTheBubble() {
        var flow = LandingFlow(mode: .firstRun)
        flow.goTo(.friends)
        XCTAssertEqual(flow.step, .friends)
        XCTAssertEqual(flow.primary(hasAccount: false), LandingPrimary(label: String(localized: "Skip"), style: .tonal))
        XCTAssertFalse(flow.refusesPrimary(hasAccount: false), "nothing picked is fine")
        flow.toggleFriend(.qqMusic)
        flow.toggleFriend(.appleMusic)
        XCTAssertEqual(flow.friends, [.qqMusic, .appleMusic])
        XCTAssertEqual(flow.primary(hasAccount: false), LandingPrimary(label: String(localized: "Next"), style: .filled))
        flow.toggleFriend(.qqMusic)
        flow.toggleFriend(.appleMusic)
        XCTAssertEqual(flow.primary(hasAccount: false).label, String(localized: "Skip"))

        let line = landingBubble(.friends, noAccounts: false)
        XCTAssertEqual(line.title, loc("What do your friends listen on?"))
        XCTAssertEqual(line.body, loc("Pick as many as you like."))
    }

    func testTheStepStartsFromTheSavedPicks() {
        let flow = LandingFlow(mode: .rerun, friends: [.tidal, .spotify])
        XCTAssertEqual(flow.friends, [.tidal, .spotify])
    }

    func testLeavingTheStepKeepsThePicksAndMarksItAsked() {
        let store = freshStore()
        FriendsAppsPrompt.leaveLandingStep([.lineMusic, .qqMusic], store: store)
        XCTAssertEqual(store.friendsApps, [.lineMusic, .qqMusic])
        XCTAssertTrue(store.promptSeen)
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: store))
    }

    func testSkippingTheStepWritesNothingButStillNeverAsksAgain() {
        let store = freshStore()
        FriendsAppsPrompt.leaveLandingStep([], store: store)
        XCTAssertEqual(store.friendsApps, [])
        XCTAssertTrue(store.promptSeen)
        XCTAssertFalse(shouldAskFriendsApps(landingDone: true, landingShowing: false, store: store),
                       "skipped in the landing: the new-feature page doesn't come later")
    }

    func testARerunThatLetsEveryPickGoClearsTheSavedOnes() {
        let store = freshStore()
        store.setFriendsApps([.deezer])
        var flow = LandingFlow(mode: .rerun, friends: store.friendsApps)
        flow.toggleFriend(.deezer)
        FriendsAppsPrompt.leaveLandingStep(flow.friends, store: store)
        XCTAssertEqual(store.friendsApps, [])
    }

    // MARK: Copy (Android strings_share_elsewhere.xml, en + zh)

    func testCopyMatchesAndroid() {
        let zh = Bundle.main.preferredLocalizations.first?.hasPrefix("zh") ?? false
        XCTAssertEqual(loc("friends_apps_new"), zh ? "新功能" : "New")
        XCTAssertEqual(loc("Links you get"), zh ? "收到链接" : "Links you get")
        XCTAssertEqual(loc("Links you send"), zh ? "发出链接" : "Links you send")
        XCTAssertEqual(loc("Hold Share to send a link that opens in your friend's app."),
                       zh ? "长按「分享」，用朋友常用 App 的链接发出去。" : "Hold Share to send a link that opens in your friend's app.")
        XCTAssertEqual(loc("What do your friends listen on?"), zh ? "你朋友一般用什么软件听歌？" : "What do your friends listen on?")
        XCTAssertEqual(shareServiceName(.netEaseMusic), zh ? "网易云音乐" : "NetEase Music")
        XCTAssertEqual(shareServiceName(.tidal), "TIDAL")
    }
}
