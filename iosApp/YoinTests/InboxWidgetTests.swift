import XCTest
@testable import Yoin

/// The Inbox widget (YOI-63, Android #530: InboxWidgetTest): its keys and their links, and Library taking a launch
/// once, the newest winning.
@MainActor
final class InboxWidgetTests: XCTestCase {
    func test_should_offerPasteIdentifyAndScan_inThatOrder() {
        XCTAssertEqual(WidgetLink.InboxWay.keys, [.paste, .identify, .scan])
    }

    func test_should_giveEachKeyItsOwnLink_andReadItBack() {
        let urls = WidgetLink.InboxWay.allCases.map { WidgetLink.inbox($0).url }
        XCTAssertEqual(Set(urls).count, urls.count, "a distinct link per key")
        XCTAssertEqual(WidgetLink.inbox(.paste).url.absoluteString, "yoin://widget/inbox/paste")
        for way in WidgetLink.InboxWay.allCases {
            XCTAssertEqual(WidgetLink(url: WidgetLink.inbox(way).url), .inbox(way))
        }
        XCTAssertNil(WidgetLink(url: URL(string: "yoin://widget/inbox/search")!))
        XCTAssertNil(WidgetLink(url: URL(string: "yoin://widget/inbox/")!))
    }

    func test_should_openTheSheetInTheKeysWay() {
        XCTAssertEqual(InboxAddSheet.mode(.add), .pick)
        XCTAssertEqual(InboxAddSheet.mode(.paste), .pick, "the paste runs on the pick pane, then the receipt")
        XCTAssertEqual(InboxAddSheet.mode(.identify), InboxFeatures.recognitionEnabled ? .identify : .pick)
        XCTAssertEqual(InboxAddSheet.mode(.scan), .barcode)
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
