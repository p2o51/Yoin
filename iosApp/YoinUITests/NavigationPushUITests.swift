import XCTest

/// YOI-224: On iOS 26.5, reading `UIWindow.safeAreaInsets` inside `LabRecedeModifier.body`
/// (which wraps `PhoneShell`'s `NavigationStack`) triggered an AttributeGraph cycle that stalled
/// every `NavigationStack` push (Home, Library, Search — albums and artists alike), leaving the
/// root screen visible while the bottom bar switched to the destination's Play controls.
///
/// This test verifies that pushing albums and artists from Home, Library, and Search actually
/// renders the destination page (`Back` button visible), both before and after an open/close
/// Now Playing recede cycle, as well as pushing an album directly from Now Playing while it folds.
final class NavigationPushUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func launchMockHome() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = [
            "-activeSource", "mock",
            "-screen", "home",
            "-silentAudio", "YES",
            "-AppleLanguages", "(en)",
            "-AppleLocale", "en_US",
        ]
        app.launch()
        XCTAssertTrue(app.buttons["Account"].firstMatch.waitForExistence(timeout: 20), "Home loaded")
        return app
    }

    private func assertPushesAndReturns(_ app: XCUIApplication, context: String, openAction: () -> Void) {
        let back = app.buttons["Back"].firstMatch
        openAction()
        XCTAssertTrue(
            back.waitForExistence(timeout: 5),
            "[\(context)] pushed destination must render its Back button (YOI-224)"
        )
        back.tap()
        XCTAssertTrue(
            app.buttons["Library"].firstMatch.waitForExistence(timeout: 5),
            "[\(context)] tapping Back returns to root shell bar"
        )
    }

    private func isOnScreenHittable(_ element: XCUIElement, app: XCUIApplication) -> Bool {
        guard element.exists else { return false }
        let f = element.frame
        let bounds = app.frame
        guard f.width > 1, f.height > 1,
              f.midX > bounds.minX, f.midX < bounds.maxX,
              f.midY > bounds.minY, f.midY < bounds.maxY else {
            return false
        }
        return element.isHittable
    }

    private func waitHittable(_ query: XCUIElementQuery, in app: XCUIApplication, label: String, timeout: TimeInterval = 5) -> XCUIElement {
        let matching = query.matching(NSPredicate(format: "label == %@", label))
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if let hit = matching.allElementsBoundByIndex.first(where: { isOnScreenHittable($0, app: app) }) {
                return hit
            }
            Thread.sleep(forTimeInterval: 0.15)
        }
        return matching.firstMatch
    }

    private func waitHittablePrefix(_ query: XCUIElementQuery, in app: XCUIApplication, prefix: String, timeout: TimeInterval = 5) -> XCUIElement {
        let matching = query.matching(NSPredicate(format: "label BEGINSWITH %@", prefix))
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if let hit = matching.allElementsBoundByIndex.first(where: { isOnScreenHittable($0, app: app) }) {
                return hit
            }
            Thread.sleep(forTimeInterval: 0.15)
        }
        return matching.firstMatch
    }

    private func waitSearchHit(in app: XCUIApplication, title: String, excluding homeMarker: String, timeout: TimeInterval = 5) -> XCUIElement {
        let matching = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND NOT (label CONTAINS %@)", title, homeMarker))
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if let hit = matching.allElementsBoundByIndex.first(where: { el in
                guard el.exists else { return false }
                let f = el.frame
                return f.width > 20 && f.height > 20 && f.midY > 180 && f.midY < 500
            }) {
                return hit
            }
            Thread.sleep(forTimeInterval: 0.15)
        }
        return matching.firstMatch
    }

    private func openNowPlaying(_ app: XCUIApplication, context: String) -> XCUIElement {
        let collapse = app.buttons["Collapse Now Playing"].firstMatch
        for attempt in 1...2 {
            let pill = waitHittablePrefix(app.buttons, in: app, prefix: "Now playing,")
            XCTAssertTrue(pill.exists && pill.isHittable, "[\(context)] Mini player pill visible (attempt \(attempt))")
            pill.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()

            let deadline = Date().addingTimeInterval(3)
            while Date() < deadline {
                if collapse.exists && collapse.frame.height > 20 && collapse.frame.minY < 200 {
                    Thread.sleep(forTimeInterval: 0.4)
                    return collapse
                }
                // On Simulator, first-ever Metal glass compilation during touch-down `prewarm()`
                // can block the main thread past the 0.45 s LongPressGesture threshold and open
                // the Song Sheet instead; dismiss it and retry now that shaders are compiled.
                if app.buttons["Go to album"].firstMatch.exists && isOnScreenHittable(app.buttons["Go to album"].firstMatch, app: app) {
                    app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)).tap()
                    _ = app.buttons["Go to album"].firstMatch.waitForNonExistence(timeout: 4)
                    Thread.sleep(forTimeInterval: 0.3)
                    break
                }
                Thread.sleep(forTimeInterval: 0.15)
            }
        }
        XCTFail("[\(context)] Now Playing did not expand to top of screen (collapse frame: \(collapse.frame))")
        return collapse
    }

    private func openAndCloseNowPlaying(_ app: XCUIApplication) {
        let collapse = openNowPlaying(app, context: "Open/Close NP")
        collapse.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        // Wait for the ~360 ms collapse spring + full unmount (`np.mounted == false`) so Pass 2's
        // first tap never lands on `NowPlayingMorphStage`'s `np.closing` reopen gesture.
        let deadline = Date().addingTimeInterval(6)
        var collapsed = false
        while Date() < deadline {
            if !collapse.exists || collapse.frame.minY > 500 {
                collapsed = true
                break
            }
            Thread.sleep(forTimeInterval: 0.2)
        }
        XCTAssertTrue(collapsed, "Now Playing collapsed (collapse exists=\(collapse.exists), frame=\(collapse.frame))")
        Thread.sleep(forTimeInterval: 1.5)
        let pill = waitHittablePrefix(app.buttons, in: app, prefix: "Now playing,")
        XCTAssertTrue(pill.exists && pill.isHittable, "Mini player pill restored and hittable after collapse")
    }

    private func waitLibraryChip(in app: XCUIApplication, label: String, maxMidX: CGFloat, timeout: TimeInterval = 5) -> XCUIElement {
        // Resident hidden SearchView also keeps an "Albums" (midX ~388) and "Artists" (midX ~563)
        // chip in its ScrollView at the same header y; Library's chips always sit further left.
        let matching = app.buttons.matching(NSPredicate(format: "label == %@", label))
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if let chip = matching.allElementsBoundByIndex.first(where: { el in
                el.exists && el.frame.width > 20 && el.frame.minY > 110 && el.frame.maxY < 220 && el.frame.midX < maxMidX
            }) {
                return chip
            }
            Thread.sleep(forTimeInterval: 0.15)
        }
        return matching.firstMatch
    }

    private func waitHomeCard(in app: XCUIApplication, contains a: String, and b: String, timeout: TimeInterval = 5) -> XCUIElement {
        let matching = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", a, b))
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if let card = matching.allElementsBoundByIndex.first(where: { el in
                el.exists && el.frame.width > 20 && el.frame.midY > 120 && el.frame.midY < 700
            }) {
                return card
            }
            Thread.sleep(forTimeInterval: 0.15)
        }
        return matching.firstMatch
    }

    private func runAllEntryPoints(_ app: XCUIApplication, phase: String) {
        // 1) Home -> Album (zoom transition)
        assertPushesAndReturns(app, context: "\(phase) Home -> Album") {
            let album = waitHomeCard(in: app, contains: "12m ago", and: "Afterglow Letters")
            XCTAssertTrue(album.exists, "[\(phase)] Afterglow Letters card visible")
            album.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }

        // 2) Home -> Artist (standard push, no zoom)
        assertPushesAndReturns(app, context: "\(phase) Home -> Artist") {
            let artist = waitHomeCard(in: app, contains: "2h ago", and: "Kaito Mori")
            XCTAssertTrue(artist.exists, "[\(phase)] Kaito Mori card visible")
            artist.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }

        // 3) Library -> Album & Library -> Artist
        let libraryTab = waitHittable(app.buttons, in: app, label: "Library")
        XCTAssertTrue(libraryTab.exists)
        libraryTab.tap()
        // Wait for SectionContent's horizontal slide transition to settle before tapping Library chips.
        Thread.sleep(forTimeInterval: 0.5)

        assertPushesAndReturns(app, context: "\(phase) Library -> Album") {
            let albumsChip = waitLibraryChip(in: app, label: "Albums", maxMidX: 370)
            XCTAssertTrue(albumsChip.exists, "[\(phase)] Library Albums chip visible")
            albumsChip.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            Thread.sleep(forTimeInterval: 0.4)
            let row = waitHittable(app.staticTexts, in: app, label: "After Lines")
            XCTAssertTrue(row.exists && row.isHittable, "[\(phase)] Library album row visible")
            row.tap()
        }

        assertPushesAndReturns(app, context: "\(phase) Library -> Artist") {
            let artistsChip = waitLibraryChip(in: app, label: "Artists", maxMidX: 330)
            XCTAssertTrue(artistsChip.exists, "[\(phase)] Library Artists chip visible")
            artistsChip.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            Thread.sleep(forTimeInterval: 0.4)
            let row = waitHittable(app.staticTexts, in: app, label: "Kaito Mori")
            XCTAssertTrue(row.exists && row.isHittable, "[\(phase)] Library artist row visible")
            row.tap()
        }

        // Return to Home tab before Search
        waitHittable(app.buttons, in: app, label: "Home").tap()
        Thread.sleep(forTimeInterval: 0.5)

        // 4) Search -> Album & Search -> Artist
        assertPushesAndReturns(app, context: "\(phase) Search -> Album") {
            waitHittable(app.buttons, in: app, label: "Search").tap()
            let field = app.textFields.firstMatch
            XCTAssertTrue(field.waitForExistence(timeout: 5), "[\(phase)] Search text field visible")
            field.tap()
            field.typeText("Afterglow")
            let hit = waitSearchHit(in: app, title: "Afterglow Letters", excluding: "12m ago")
            XCTAssertTrue(hit.exists, "[\(phase)] Search album hit visible")
            hit.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }

        assertPushesAndReturns(app, context: "\(phase) Search -> Artist") {
            waitHittable(app.buttons, in: app, label: "Search").tap()
            let field = app.textFields.firstMatch
            XCTAssertTrue(field.waitForExistence(timeout: 5), "[\(phase)] Search text field visible")
            field.tap()
            field.typeText("Kaito")
            let hit = waitSearchHit(in: app, title: "Kaito Mori", excluding: "2h ago")
            XCTAssertTrue(hit.exists, "[\(phase)] Search artist hit visible")
            hit.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
    }

    func test_yoi224_navigationPushAcrossHomeLibrarySearchAndAfterNowPlaying() {
        let app = launchMockHome()

        // Pass 1: fresh launch (recede never activated)
        runAllEntryPoints(app, phase: "Fresh")

        // Open and close Now Playing to exercise WorldRecede active -> inactive cycle
        openAndCloseNowPlaying(app)

        // Pass 2: after Now Playing recede cycle
        runAllEntryPoints(app, phase: "Post-NP")

        // Pass 3: push album directly from Now Playing header while Now Playing folds (recede active during push)
        _ = openNowPlaying(app, context: "Pass 3 NP")
        let fromAlbum = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "PLAYING FROM ALBUM")).firstMatch
        XCTAssertTrue(fromAlbum.waitForExistence(timeout: 5), "[During NP close] PLAYING FROM ALBUM button visible")
        fromAlbum.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        let back = waitHittable(app.buttons, in: app, label: "Back")
        XCTAssertTrue(back.exists && back.isHittable, "[During NP close] Go to album must render Back button (YOI-224)")
        back.tap()
        XCTAssertTrue(
            app.buttons["Library"].firstMatch.waitForExistence(timeout: 5),
            "[During NP close] tapping Back returns to root shell bar"
        )
    }
}
