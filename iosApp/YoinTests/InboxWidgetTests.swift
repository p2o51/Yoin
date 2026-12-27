import XCTest
@testable import Yoin

/// The Inbox widget (YOI-63, Android #530: InboxWidgetTest): its keys and their links, and Library taking a launch
/// once, the newest winning.
@MainActor
final class InboxWidgetTests: XCTestCase {
    func test_should_offerAPicture_listening_andALinkOrText_inThatOrder() {
        XCTAssertEqual(WidgetLink.InboxWay.keys, [.image, .identify, .text])
    }

    func test_should_giveEachKeyItsOwnLink_andReadItBack() {
        let urls = WidgetLink.InboxWay.allCases.map { WidgetLink.inbox($0).url }
        XCTAssertEqual(Set(urls).count, urls.count, "a distinct link per key")
        XCTAssertEqual(WidgetLink.inbox(.image).url.absoluteString, "yoin://widget/inbox/image")
        XCTAssertEqual(WidgetLink(url: URL(string: "yoin://widget/inbox/paste")!), .inbox(.paste), "a widget drawn before the update")
        XCTAssertEqual(WidgetLink(url: URL(string: "yoin://widget/inbox/scan")!), .inbox(.scan))
        for way in WidgetLink.InboxWay.allCases {
            XCTAssertEqual(WidgetLink(url: WidgetLink.inbox(way).url), .inbox(way))
        }
        XCTAssertNil(WidgetLink(url: URL(string: "yoin://widget/inbox/search")!))
        XCTAssertNil(WidgetLink(url: URL(string: "yoin://widget/inbox/")!))
    }

    func test_should_openThePanelAtTheKeysPlace() {
        func opened(_ way: WidgetLink.InboxWay) -> InboxAddModel {
            var doors = InboxAddModel.Doors()
            doors.camera = InboxCameraDoor(access: { .granted }, ask: { true }, make: { fatalError("the panel's own") })
            doors.recognizer = { InboxRecognizeModel(recognizer: NoSound()) }
            let model = InboxAddModel(doors: doors)
            model.open(way)
            return model
        }
        XCTAssertEqual(opened(.add).mode, .pick)
        XCTAssertEqual(opened(.image).mode, .camera)
        XCTAssertEqual(opened(.scan).mode, .camera, "an old widget's Scan barcode: the camera reads it")
        XCTAssertEqual(opened(.identify).mode, .recognize)
        for way in [WidgetLink.InboxWay.text, .paste] {
            XCTAssertEqual(opened(way).mode, .pick)
            XCTAssertEqual(opened(way).fieldFocus, 1, "the field asks for the keyboard; nothing reads the clipboard")
        }
        XCTAssertEqual(opened(.add).fieldFocus, 0)
    }

    private final class NoSound: SongRecognizer {
        func listen() -> AsyncStream<RecognitionEvent> { AsyncStream { $0.finish() } }
    }

    func test_should_turnTheInboxOn_andHandTheLaunchOverOnce_newestWins() {
        let memory = LibraryMemory()
        memory.inbox = false
        memory.openInbox(.identify)
        memory.openInbox(.paste)
        XCTAssertTrue(memory.inbox)
        XCTAssertEqual(memory.takeInboxLaunch()?.way, .paste)
        XCTAssertNil(memory.takeInboxLaunch(), "taken once")
        memory.openInbox(.scan)
        XCTAssertEqual(memory.takeInboxLaunch()?.way, .scan)
    }

    func test_should_deliverTheWidgetsWay_toTheApp() async throws {
        var got: [WidgetLink] = []
        let before = WidgetRequests.handler
        WidgetRequests.handler = { got.append($0) }
        defer { WidgetRequests.handler = before }
        _ = try await OpenInboxIntent(.scan).perform()
        XCTAssertEqual(got, [.inbox(.scan)])
    }
}
