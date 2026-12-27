import XCTest
import YoinShared
@testable import Yoin

/// A link or words handed to the add panel's field (Android InboxViewModelPasteTest): an empty clipboard says so; a link
/// goes in through Share to Yoin's pipeline and the panel follows its read, then leaves; other words are looked for songs.
@MainActor
final class InboxPasteTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0

    private final class FakeLookup: MusicLinkLookup {
        var meta: [String: MusicLinkMetadata] = [:]
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { meta[link.canonicalUrl] }
    }

    private let playlist = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
    private let album = "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa"

    private func makePanel(_ lookup: FakeLookup = FakeLookup(), look: InboxLook = InboxLook()) -> (InboxAddModel, ShareToInbox) {
        let defaults = UserDefaults(suiteName: "inbox-paste-tests-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .cap10))
        store.clock = { [unowned self] in clock += 1_000; return clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        let coordinator = InboxCoordinator(store: store)
        coordinator.accounts = { [] }
        coordinator.activeId = { nil }
        let share = ShareToInbox(coordinator: coordinator)
        share.lookup = lookup
        share.serviceEnabled = { _ in true }
        var doors = InboxAddModel.Doors()
        doors.keep = { share.keep($0) }
        doors.entry = { store.entry($0) }
        doors.lookAtWords = { _ in look }
        let panel = InboxAddModel(doors: doors)
        panel.open()
        return (panel, share)
    }

    private func settle() async {
        for _ in 0..<20 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(50))
    }

    func test_should_sayTheClipboardIsEmpty_andClearItOnTyping() {
        let (panel, share) = makePanel()
        panel.pasteIn(nil)
        XCTAssertEqual(panel.problem, .clipboardEmpty)
        XCTAssertEqual(panel.mode, .pick)
        XCTAssertEqual(panel.fieldFocus, 1)
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
        panel.typing()
        XCTAssertNil(panel.problem)
    }

    func test_should_sayNothing_when_anEmptyFieldIsHandedOn() {
        let (panel, _) = makePanel()
        panel.typed = "   "
        panel.submit()
        XCTAssertNil(panel.problem)
        XCTAssertEqual(panel.mode, .pick)
    }

    func test_should_lookForSongs_when_theWordsAreNoLink() async {
        let (panel, share) = makePanel()
        panel.paste("see you at the show tonight")
        XCTAssertEqual(panel.mode, .text)
        XCTAssertEqual(panel.words, .reading("see you at the show tonight"))
        await settle()
        XCTAssertEqual(panel.words, .none("see you at the show tonight"))
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
        panel.typing()
        XCTAssertEqual(panel.mode, .pick, "typing on goes back to the ways in")
    }

    func test_should_offerRetry_notNoneFound_when_noAccountAnswered() async {
        let (panel, _) = makePanel(look: InboxLook(unreached: true, textSent: true))
        panel.paste("Low Tide Static - Kiri Ono")
        await settle()
        XCTAssertEqual(panel.words, .failed("Low Tide Static - Kiri Ono"))
        XCTAssertTrue(panel.wordsSent)
    }

    func test_should_keepALink_asAShare_andFollowItsRead() async {
        let lookup = FakeLookup()
        lookup.meta[playlist] = MusicLinkMetadata(kind: .playlist, title: "Peaceful Piano", artist: "Spotify")
        let (panel, share) = makePanel(lookup)
        let store = share.coordinator.store
        panel.paste("Listen to this \(playlist)?si=abc")
        XCTAssertEqual(panel.mode, .link)
        XCTAssertEqual(panel.pasted?.again, false)
        XCTAssertEqual(panel.pasted?.reading, true, "kept before it is read")
        let id = panel.pasted?.entryId ?? ""
        XCTAssertEqual(store.entry(id)?.origin, .shared)
        XCTAssertEqual(store.entry(id)?.linkUrl, playlist)
        XCTAssertTrue(panel.awaits(id), "its place in the Inbox is kept free until it flies there")
        await settle()
        XCTAssertEqual(panel.pasted?.reading, false)
        XCTAssertEqual(panel.linkHit(panel.pasted!).title, "Peaceful Piano")
        XCTAssertEqual(store.entry(id)?.kind, .playlist)
        XCTAssertEqual(store.items.count, 1, "a playlist is one entry")
        try? await Task.sleep(for: InboxAddModel.linkShown + .milliseconds(100))
        XCTAssertTrue(panel.leaving, "shown for a moment, then it goes to its place")
        XCTAssertFalse(panel.open)
        panel.landed()
        XCTAssertFalse(panel.awaits(id))
    }

    func test_should_sayItIsInAlready_when_theSameLinkIsPastedAgain() async {
        let (panel, share) = makePanel()
        panel.paste(album)
        await settle()
        panel.paste("again \(album)?si=2")
        XCTAssertEqual(panel.pasted?.again, true)
        XCTAssertEqual(panel.linkHit(panel.pasted!).line, InboxCopy.sheetAdded)
        XCTAssertEqual(share.coordinator.store.items.count, 1)
        XCTAssertFalse(panel.awaits(panel.pasted!.entryId), "it is on the wall as it was")
    }

    func test_should_followTheRow_when_theReadJoinsAnEntryKeptAnotherWay() async {
        let lookup = FakeLookup()
        lookup.meta[album] = MusicLinkMetadata(kind: .album, title: "Low Tide Static", artist: "Kiri Ono")
        let (panel, share) = makePanel(lookup)
        let store = share.coordinator.store
        let other = store.add(InboxDraft(kind: .album, title: "Low Tide Static", artist: "Kiri Ono", origin: .scanned))
        panel.paste(album)
        let first = panel.pasted?.entryId
        await settle()
        XCTAssertNotEqual(first, other.entryId)
        XCTAssertEqual(panel.pasted?.entryId, other.entryId, "the panel shows the row the link joined")
        XCTAssertEqual(store.items.count, 1)
    }

    func test_should_notKeepALink_whenItsServiceIsOff() {
        let (panel, share) = makePanel()
        share.serviceEnabled = { $0 != .spotify }
        panel.paste(album)
        XCTAssertNotEqual(panel.mode, .link)
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
    }

    /// Where there is no camera, an album's barcode is typed into the same field.
    func test_should_takeABarcodesDigits_andOnlyThose() {
        XCTAssertEqual(InboxAddModel.digits("0 724385 522925"), "0724385522925")
        XCTAssertEqual(InboxAddModel.digits("7243-8552-2925"), "724385522925")
        XCTAssertEqual(InboxAddModel.digits("12345670"), "12345670")
        XCTAssertNil(InboxAddModel.digits("1989"), "an album's name, not its barcode")
        XCTAssertNil(InboxAddModel.digits("99 Luftballons"))
        let (panel, _) = makePanel()
        panel.doors.barcode = { _ in nil }
        panel.typed = "0724385522925"
        panel.submit()
        XCTAssertEqual(panel.mode, .barcode)
        XCTAssertEqual(panel.barcode, .looking("0724385522925"))
    }
}
