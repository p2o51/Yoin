import XCTest
@testable import Yoin

/// Where an opened picture's parts lie (Android InboxImagePlanTest), and where the pictures go once let go.
@MainActor
final class InboxImagePlanTests: XCTestCase {
    private let row: CGFloat = 68
    private let phone = ImageSpace(width: 402, height: 874, top: 62, bottom: 34)
    private let tablet = ImageSpace(width: 820, height: 1180, top: 24, bottom: 20)
    private let lying = ImageSpace(width: 1180, height: 820, top: 24, bottom: 20)
    private let onItsSide = ImageSpace(width: 874, height: 402, bottom: 21, left: 62, right: 62, low: true)

    private func plan(_ space: ImageSpace, _ ratio: CGFloat = 600 / 320, rows: Int = 4, big: Bool = false, extra: CGFloat = 0, bar: Bool = true,
                      tools: CGFloat = 56, rowHeight: CGFloat? = nil) -> ImagePlan {
        .of(space, [ratio], ImageWants(rows: rows, rowHeight: rowHeight ?? row, extra: extra, tools: tools, bar: bar, big: big))
    }

    private func words(_ space: ImageSpace, _ ratios: CGFloat..., rows: Int = 5) -> ImagePlan {
        .of(space, ratios, ImageWants(rows: rows, rowHeight: row, words: true, dots: ratios.count > 1))
    }

    func test_should_showEverySong_when_theyFit() {
        let plan = plan(phone)
        XCTAssertEqual(plan.rowsHeight, 4 * row)
        XCTAssertEqual(plan.rowsTop + plan.rowsHeight, plan.barTop - 16, accuracy: 0.1, "the rows end over the bar")
        XCTAssertEqual(plan.toolsTop, plan.pictureTop + plan.pictureHeight + 12, accuracy: 0.1, "its keys right under the picture")
        XCTAssertEqual(plan.rowsTop, plan.toolsTop + 56 + 16, accuracy: 0.1, "the list under them")
        XCTAssertTrue(plan.grows(600 / 320), "the picture shows only part of itself")
    }

    func test_should_leaveHalfARowShowing_when_thereAreMore() {
        let plan = plan(phone, rows: 12)
        XCTAssertEqual((plan.rowsHeight / row).truncatingRemainder(dividingBy: 1), 0.5, accuracy: 0.001)
        XCTAssertGreaterThanOrEqual(plan.pictureHeight, 240)
    }

    func test_should_giveThePictureAllTheRoom_when_enlarged() {
        let large = plan(phone, big: true)
        XCTAssertEqual(large.rowsHeight, 0)
        XCTAssertGreaterThan(large.pictureHeight, plan(phone).pictureHeight)
        XCTAssertTrue(large.grows(600 / 320), "a tap takes it back")
    }

    func test_should_letThePictureGiveFirst_when_theTypeIsLarge() {
        let plan = plan(phone, rows: 6, tools: 116, rowHeight: 112)
        XCTAssertGreaterThanOrEqual(plan.pictureHeight, 140)
        XCTAssertGreaterThanOrEqual(plan.rowsHeight, 1.5 * 112)
    }

    func test_should_keepEverythingOnScreen_when_theKeyboardIsUp() {
        var typing = phone
        typing.bottom = 336
        let plan = plan(typing)
        XCTAssertGreaterThanOrEqual(plan.pictureHeight, 0)
        XCTAssertGreaterThanOrEqual(plan.rowsTop, plan.pictureTop + plan.pictureHeight)
        XCTAssertGreaterThanOrEqual(plan.rowsHeight, row)
        XCTAssertLessThanOrEqual(plan.barTop + 64, 874 - 336)
    }

    func test_should_showThePictureWhole_when_anIPadStands() {
        let plan = plan(tablet)
        XCTAssertFalse(plan.frame(600 / 320).cropped)
        XCTAssertEqual(plan.middle, 410, accuracy: 0.5)
        XCTAssertEqual(plan.columnWidth, 640)
        XCTAssertGreaterThanOrEqual(plan.toolsWidth, 400)
    }

    func test_should_standSideBySide_when_anIPadLies() {
        let plan = plan(lying)
        XCTAssertGreaterThan(plan.columnLeft, plan.toolsLeft + plan.toolsWidth)
        XCTAssertEqual(plan.toolsTop + plan.toolsHeight, plan.barTop + 64, accuracy: 0.5, "the keys' foot is the bar's")
        XCTAssertEqual(plan.rowsTop, plan.pictureTop)
        XCTAssertEqual(plan.toolsLeft + plan.columnLeft + plan.columnWidth, 1180, accuracy: 0.5, "in the middle")
        XCTAssertFalse(plan.grows(600 / 320))
    }

    func test_should_clearTheRoundButtons_when_aPhoneLies() {
        let plan = plan(onItsSide)
        XCTAssertGreaterThanOrEqual(plan.middle - plan.frame(600 / 320).width / 2, 62 + 16 + 48)
        XCTAssertLessThanOrEqual(plan.columnLeft + plan.columnWidth, 874 - 62 - 16 - 48)
        XCTAssertGreaterThan(plan.pictureHeight, 200)
        XCTAssertGreaterThanOrEqual(plan.rowsHeight, row)
    }

    func test_should_moveThePicture_soTheNamesAreSeen() {
        let frame = plan(phone).frame(600 / 320)
        let pan = ImagePlan.pan(frame, [500, 560], now: 0)
        XCTAssertGreaterThan(500 + pan, 0)
        XCTAssertLessThan(560 + pan, frame.height)
        XCTAssertEqual(ImagePlan.pan(frame, [frame.imageHeight], now: 0), frame.height - frame.imageHeight, "never past its foot")
        XCTAssertEqual(ImagePlan.pan(frame, [4], now: -80), 0, "nor over its top")
        XCTAssertEqual(ImagePlan.pan(frame, nil, now: -20), -20, "left as it is")
        XCTAssertEqual(ImagePlan.pan(frame, [4], now: -9_999, zoom: 2), frame.height - frame.imageHeight * 2, accuracy: 0.1,
                       "made larger there is further to go, and nothing moves it by itself")
    }

    // MARK: Several pictures, and picking words

    func test_should_showAPictureWhole_withNoListUnderIt_when_wordsArePicked() {
        for space in [phone, tablet] {
            let plan = words(space, 1.6)
            let frame = plan.frame(1.6)
            XCTAssertFalse(frame.cropped)
            XCTAssertEqual(frame.height / frame.width, 1.6, accuracy: 0.01, "its own ratio")
            XCTAssertEqual(plan.rowsHeight, 0)
            XCTAssertTrue(plan.folds)
            XCTAssertEqual(plan.toolsTop + plan.toolsHeight, plan.barTop - 16, accuracy: 0.5, "its keys right over the bar")
        }
    }

    func test_should_letALongOneScroll_readable_when_wordsArePicked() {
        for space in [phone, tablet, lying] {
            let frame = words(space, 9).frame(9)
            XCTAssertGreaterThanOrEqual(frame.width, 370)
            XCTAssertTrue(frame.cropped)
        }
    }

    func test_should_moveNothing_fromOnePictureToTheNext() {
        let ratios: [CGFloat] = [0.5, 2, 9]
        for space in [phone, tablet, lying] {
            let plan = ImagePlan.of(space, ratios, ImageWants(rows: 5, rowHeight: row, dots: true))
            for ratio in ratios {
                XCTAssertLessThanOrEqual(plan.frame(ratio).height, plan.pictureHeight + 0.1)
                XCTAssertGreaterThan(plan.step, plan.frame(ratio).width, "next to it is another")
            }
            XCTAssertGreaterThan(plan.dotsY, plan.pictureTop + plan.pictureHeight)
            XCTAssertLessThan(plan.dotsY, plan.toolsTop)
        }
    }

    func test_should_keepTheListBesideIt_onlyWhereItTakesNothingFromThePicture() {
        let tall = words(lying, 2.1)
        XCTAssertFalse(tall.folds)
        XCTAssertGreaterThan(tall.rowsHeight, 0)
        let wide = words(lying, 0.56)
        XCTAssertTrue(wide.folds)
        XCTAssertGreaterThan(wide.frame(0.56).width, 850)
        // Under it one line: the keys, then the bar's.
        XCTAssertLessThan(wide.toolsLeft + wide.toolsWidth, wide.columnLeft)
        XCTAssertEqual(wide.toolsTop + wide.toolsHeight / 2, wide.barTop + 32, accuracy: 0.5)
        XCTAssertLessThan(wide.pictureTop + wide.pictureHeight, wide.toolsTop)
    }

    // MARK: What came back from another app

    func test_should_standBetweenTheKeysAndTheSongs_when_textsAndLinksCameBack() {
        for space in [phone, tablet, lying, onItsSide] {
            let before = plan(space, rows: 12)
            let plan = ImagePlan.of(space, [600 / 320], ImageWants(rows: 12, rowHeight: row, copied: 56))
            XCTAssertEqual(plan.copiedTop + 56 + 8, plan.rowsTop, accuracy: 0.1, "the songs right under them")
            XCTAssertEqual(before.rowsTop - (before.toolsTop - plan.toolsTop), plan.copiedTop, accuracy: 0.1, "where the songs would be")
            XCTAssertLessThanOrEqual(plan.rowsTop + plan.rowsHeight, plan.barTop - 15.9, "nothing reaches into the bar")
        }
        let alone = ImagePlan.of(phone, [600 / 320], ImageWants(rows: 0, rowHeight: row, copied: 56))
        XCTAssertLessThanOrEqual(alone.copiedTop + 56, alone.barTop - 15.9, "with no song either")
        XCTAssertEqual(plan(phone).copiedHeight, 0)
    }

    func test_should_fallTogether_intoTheirRows_orAsOneIntoDone() {
        let beat = ImageBeat(key: "a", n: 3, words: "A", keys: (0..<20).map { "\($0)" })
        let rows = ImageFalling.drops(beat, toList: true)
        XCTAssertEqual(rows.count, 12, "no screen shows more")
        XCTAssertEqual(rows.map(\.order), Array(0..<12))
        XCTAssertEqual(ImageFalling(drops: rows).rows.count, 12)
        XCTAssertEqual(ImageFalling.drops(beat, toList: false).map(\.key), ["a"])
        XCTAssertTrue(ImageFalling(drops: ImageFalling.drops(beat, toList: false)).rows.isEmpty)
    }

    func test_should_goOnToTheNext_afterAFlickOrAGoodPull_andNoFurther() {
        XCTAssertEqual(ImageStage.turned(from: 1, gone: 0.1, velocity: -900), 2, "a flick to the start goes on")
        XCTAssertEqual(ImageStage.turned(from: 1, gone: -0.1, velocity: 900), 0)
        XCTAssertEqual(ImageStage.turned(from: 1, gone: 0.4, velocity: 0), 2)
        XCTAssertEqual(ImageStage.turned(from: 1, gone: 0.2, velocity: 50), 1, "let go too early")
        XCTAssertEqual(ImageStage.turned(from: 1, gone: 0.6, velocity: 900), 1, "thrown back")
    }
}
