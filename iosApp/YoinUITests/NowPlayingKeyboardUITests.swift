import XCTest

/// Now Playing's two keyboard surfaces (YOI-40 item 3): Write opens the note composer and Ask opens the Ask field,
/// each riding the software keyboard up and resting on it (Android: the IME carries the bar up with it). Each is
/// opened twice: the first keyboard of a process loads slowly in the simulator, the second shows the motion as it is.
/// Run on a simulator showing the software keyboard (no hardware keyboard connected), with
/// `xcrun simctl io <udid> recordVideo` alongside to see the rise.
final class NowPlayingKeyboardUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func launch(_ args: [String]) {
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"] + args
        app.launch()
    }

    /// The keyboard, once it has come up and settled; nil when a hardware keyboard keeps it off screen.
    private func settledKeyboard(file: StaticString = #filePath, line: UInt = #line) -> CGRect? {
        let keyboard = app.keyboards.firstMatch
        XCTAssertTrue(keyboard.waitForExistence(timeout: 10), "the keyboard comes up", file: file, line: line)
        // Past the keyboard's own animation and the bar's settle.
        Thread.sleep(forTimeInterval: 1.5)
        let frame = keyboard.frame
        return frame.minY < app.windows.firstMatch.frame.maxY ? frame : nil
    }

    /// The keyboard's suggestion bar sits over the keys' frame (`keyboards` reports the keys alone).
    private let suggestionBar: CGFloat = 52

    func test_should_restTheNoteComposerOnTheKeyboard_whenWriteIsTapped() throws {
        launch(["-screen", "np"])
        let write = app.buttons["Write"]
        XCTAssertTrue(write.waitForExistence(timeout: 20))
        for round in 0..<2 {
            Thread.sleep(forTimeInterval: 1.5)
            XCTAssertTrue(write.waitForExistence(timeout: 5))
            write.tap()
            guard let keyboard = settledKeyboard() else { throw XCTSkip("a hardware keyboard is connected") }
            let composer = app.otherElements["np.noteComposer"]
            XCTAssertTrue(composer.waitForExistence(timeout: 5))
            let gap = keyboard.minY - composer.frame.maxY
            XCTAssertGreaterThanOrEqual(gap, -1, "the composer sits above the keyboard, not under it")
            XCTAssertLessThan(gap, suggestionBar + 12, "the composer rests on the keyboard, not stranded above it")
            if round == 0 {
                // A tap above the empty composer puts the keyboard away and folds it back to the pills.
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)).tap()
                Thread.sleep(forTimeInterval: 1.5)
                // Back to the resting player for the second rise.
                app.buttons["Back"].firstMatch.tapIfExists()
            }
        }
    }

    func test_should_restTheAskFieldOnTheKeyboard_whenAskIsTapped() throws {
        launch(["-screen", "np", "-npTab", "about-full"])
        let bar = app.descendants(matching: .any)["np.askBar"]
        XCTAssertTrue(bar.waitForExistence(timeout: 20))
        for round in 0..<2 {
            Thread.sleep(forTimeInterval: 1.5)
            bar.tap()
            guard let keyboard = settledKeyboard() else { throw XCTSkip("a hardware keyboard is connected") }
            let field = app.descendants(matching: .any)["np.askField"]
            XCTAssertTrue(field.waitForExistence(timeout: 5))
            XCTAssertLessThanOrEqual(field.frame.maxY, keyboard.minY + 1, "the Ask field sits above the keyboard")
            XCTAssertGreaterThan(field.frame.minY, keyboard.minY - suggestionBar - askCard - 24,
                                 "the Ask card rests on the keyboard")
            if round == 0 {
                // A tap above the card puts the keyboard away and folds the card back into the bar.
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
            }
        }
    }

    /// `AskGeminiField.height`.
    private let askCard: CGFloat = 252
}

private extension XCUIElement {
    func tapIfExists() { if exists && isHittable { tap() } }
}
