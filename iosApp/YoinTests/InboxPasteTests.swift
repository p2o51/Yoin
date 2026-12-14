import XCTest
import YoinShared
@testable import Yoin

/// The "+" sheet's 粘贴链接 (YOI-63, Android #528: InboxViewModelPasteTest, LinkSourcesLineTest, InboxPastedReceiptTest):
/// an empty clipboard opens the field; text without a link says the right thing; a link goes in through Share to
/// Yoin's pipeline and the receipt follows its read; the sources line follows the Magic links switches.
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

    private func makeSheet(_ lookup: FakeLookup = FakeLookup()) -> (InboxSheetModel, ShareToInbox) {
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
        let sheet = InboxSheetModel(lookup: { _ in nil }, keep: { share.keep($0) })
        return (sheet, share)
    }

    private func settle() async {
        for _ in 0..<20 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(50))
    }

    // MARK: Paste

    func test_should_openTheField_when_theClipboardIsEmpty() {
        let (sheet, share) = makeSheet()
        sheet.paste(nil)
        XCTAssertTrue(sheet.pasteField)
        XCTAssertEqual(sheet.pasteProblem, .clipboardHasNoLink)
        XCTAssertEqual(sheet.mode, .pick)
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
    }

    func test_should_sayTheClipboardHadNoLink_when_itHeldOtherText() {
        let (sheet, share) = makeSheet()
        sheet.paste("see you at the show tonight")
        XCTAssertTrue(sheet.pasteField)
        XCTAssertEqual(sheet.pasteProblem, .clipboardHasNoLink)
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
    }

    func test_should_sayNoLinkFound_when_theFieldHeldNone_andClearItOnTyping() {
        let (sheet, _) = makeSheet()
        sheet.paste("   ", fromField: true)
        XCTAssertTrue(sheet.pasteField)
        XCTAssertNil(sheet.pasteProblem, "an empty field says nothing")
        sheet.paste("not a link", fromField: true)
        XCTAssertEqual(sheet.pasteProblem, .noLink)
        sheet.clearPasteProblem()
        XCTAssertNil(sheet.pasteProblem)
    }

    func test_should_keepALink_asAShare_andFollowItsRead() async {
        let lookup = FakeLookup()
        lookup.meta[playlist] = MusicLinkMetadata(kind: .playlist, title: "Peaceful Piano", artist: "Spotify")
        let (sheet, share) = makeSheet(lookup)
        sheet.paste("Listen to this \(playlist)?si=abc")
        XCTAssertEqual(sheet.mode, .link)
        let pasted = try? XCTUnwrap(sheet.pasted)
        XCTAssertEqual(pasted?.again, false)
        XCTAssertEqual(pasted?.reading, true, "kept before it is read")
        XCTAssertEqual(share.coordinator.store.entry(pasted?.entryId ?? "")?.origin, .shared)
        XCTAssertEqual(share.coordinator.store.entry(pasted?.entryId ?? "")?.linkUrl, playlist)
        XCTAssertFalse(sheet.pasteField)
        await settle()
        XCTAssertEqual(sheet.pasted?.reading, false)
        let entry = share.coordinator.store.entry(sheet.pasted?.entryId ?? "")
        XCTAssertEqual(entry?.title, "Peaceful Piano")
        XCTAssertEqual(entry?.kind, .playlist)
        XCTAssertEqual(share.coordinator.store.items.count, 1, "a playlist is one entry")
    }

    func test_should_sayAlreadyInYourInbox_when_theSameLinkIsPastedAgain() async {
        let (sheet, share) = makeSheet()
        sheet.paste(album)
        await settle()
        sheet.paste("again \(album)?si=2")
        XCTAssertEqual(sheet.pasted?.again, true)
        XCTAssertEqual(share.coordinator.store.items.count, 1)
    }

    func test_should_followTheRow_when_theReadJoinsAnEntryKeptAnotherWay() async {
        let lookup = FakeLookup()
        lookup.meta[album] = MusicLinkMetadata(kind: .album, title: "Low Tide Static", artist: "Kiri Ono")
        let (sheet, share) = makeSheet(lookup)
        let store = share.coordinator.store
        let other = store.add(InboxDraft(kind: .album, title: "Low Tide Static", artist: "Kiri Ono", origin: .scanned))
        sheet.paste(album)
        let first = sheet.pasted?.entryId
        await settle()
        XCTAssertNotEqual(first, other.entryId)
        XCTAssertEqual(sheet.pasted?.entryId, other.entryId, "the receipt shows the row the link joined")
        XCTAssertEqual(store.items.count, 1)
    }

    func test_should_notKeepALink_whenItsServiceIsOff() {
        let (sheet, share) = makeSheet()
        share.serviceEnabled = { $0 != .spotify }
        sheet.paste(album)
        XCTAssertEqual(sheet.mode, .pick)
        XCTAssertEqual(sheet.pasteProblem, .clipboardHasNoLink)
        XCTAssertTrue(share.coordinator.store.items.isEmpty)
    }

    // MARK: Sources line

    func test_should_nameTheBigFourFirst_thenCountTheRest() {
        let all = InboxLinkSources(enabled: OpenInLink.Service.allCases)
        XCTAssertEqual(all.named, [.spotify, .appleMusic, .qqMusic, .netEaseMusic])
        XCTAssertEqual(all.more, OpenInLink.Service.allCases.count - 4)
        XCTAssertEqual(all.total, OpenInLink.Service.allCases.count)
    }

    func test_should_followTheMagicLinksSwitches() {
        let noQQ = InboxLinkSources(enabled: OpenInLink.Service.allCases.filter { $0 != .qqMusic })
        XCTAssertEqual(noQQ.named, [.spotify, .appleMusic, .netEaseMusic, .tidal], "the parser's order fills in")
        XCTAssertEqual(noQQ.more, OpenInLink.Service.allCases.count - 5)
        let few = InboxLinkSources(enabled: [.deezer, .appleMusic])
        XCTAssertEqual(few.named, [.appleMusic, .deezer])
        XCTAssertEqual(few.more, 0)
        XCTAssertNil(InboxLinkSources(enabled: []).text, "every service off: no line")
    }

    func test_should_spellTheLine_inEnglish_andChinese() throws {
        let all = InboxLinkSources(enabled: OpenInLink.Service.allCases)
        let more = OpenInLink.Service.allCases.count - 4
        // In the language the tests run in: the parts as InboxCopy spells them.
        let names = [OpenInLink.Service.spotify, .appleMusic, .qqMusic, .netEaseMusic].map(\.displayName)
            .joined(separator: InboxCopy.sourcesSeparator)
        XCTAssertEqual(all.text, InboxCopy.sourcesMore(names, more: more, total: all.total))
        // English counts the rest; Chinese counts them all (inbox.sheet.paste_sources_count).
        func line(_ language: String, _ names: [String]) throws -> String {
            let path = try XCTUnwrap(Bundle.main.path(forResource: language, ofType: "lproj"))
            let bundle = try XCTUnwrap(Bundle(path: path))
            func s(_ key: String) -> String { bundle.localizedString(forKey: key, value: nil, table: nil) }
            let count = s("inbox.sheet.paste_sources_count") == "all" ? all.total : more
            return String(format: s("inbox.sheet.paste_sources_more %1$@ %2$lld"),
                          names.joined(separator: s("inbox.sheet.paste_sources_separator")), count)
        }
        XCTAssertEqual(try line("en", ["Spotify", "Apple Music", "QQ Music", "NetEase Cloud Music"]),
                       "Works with links from Spotify, Apple Music, QQ Music, NetEase Cloud Music and \(more) more")
        XCTAssertEqual(try line("zh-Hans", ["Spotify", "Apple Music", "QQ 音乐", "网易云音乐"]),
                       "支持 Spotify、Apple Music、QQ 音乐、网易云音乐等 \(all.total) 个平台的链接")
        XCTAssertEqual(InboxLinkSources(enabled: [.spotify, .deezer]).text,
                       InboxCopy.sources(["Spotify", "Deezer"].joined(separator: InboxCopy.sourcesSeparator)))
    }

    // MARK: Receipt

    func test_should_nameTheLinkByItsService_untilRead_thenItsTitle() throws {
        let link = try XCTUnwrap(OpenInLink.findFirst(playlist))
        XCTAssertEqual(InboxPastedReceipt.title(nil, link: link), InboxCopy.origin(.link, service: "Spotify"))
        XCTAssertEqual(InboxPastedReceipt.subtitle(nil, reading: true), InboxCopy.receiptReading)
        XCTAssertNil(InboxPastedReceipt.subtitle(nil, reading: false))
        XCTAssertEqual(InboxPastedReceipt.kindLine(nil, link: link), "\(InboxCopy.playlistKind) · Spotify")
        let read = InboxEntry(id: "e1", kind: .playlist, title: "Peaceful Piano", artist: "Spotify", origin: .shared,
                              linkUrl: playlist, dedupeKey: "k", state: .inbox, addedAt: 1, listedAt: 1, updatedAt: 1)
        XCTAssertEqual(InboxPastedReceipt.title(read, link: link), "Peaceful Piano")
        XCTAssertEqual(InboxPastedReceipt.subtitle(read, reading: false), "Spotify")
        let song = try XCTUnwrap(OpenInLink.findFirst("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"))
        XCTAssertEqual(InboxPastedReceipt.kindLine(nil, link: song), "\(InboxCopy.songKind) · Spotify")
    }
}
