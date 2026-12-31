import XCTest
import YoinShared
@testable import Yoin

/// Inbox phase 1 (#yoin:#120): pasted text split into a playlist. The splitting rules are `:shared`'s
/// YoinTextSongListParser, called from Swift; these mirror its commonTest (YoinTextSongListParserTest) through the
/// framework, then the confirm page's draft (tick, swap, swap all, the name and artist line) and the "+" sheet's paste
/// (Android InboxViewModelPasteTest's text-list half).
@MainActor
final class InboxTextListTests: XCTestCase {
    private func pairs(_ text: String) -> [[String?]] {
        YoinTextSongListParser.shared.parse(text: text).songs.map { [$0.title, $0.artist] }
    }

    // MARK: The shared parser, from Swift

    func test_should_readTitleThenArtist_when_linesUseSpacedDashes() {
        let list = YoinTextSongListParser.shared.parse(text: "晴天 - 周杰伦\n后来 - 刘若英\n夜曲 - 周杰伦")
        XCTAssertEqual(list.songs.map { [$0.title, $0.artist] }, [["晴天", "周杰伦"], ["后来", "刘若英"], ["夜曲", "周杰伦"]])
        XCTAssertTrue(list.songs.allSatisfy(\.ambiguous))
        XCTAssertNil(list.title)
        XCTAssertTrue(list.isList)
    }

    func test_should_dropNumbersBulletsEmojiAndTimes_when_aChatListHasThem() {
        let text = """
            1. 晴天 - 周杰伦 🎵
            2、后来 - 刘若英
            (3) 03:45 富士山下 / 陈奕迅
            • 红豆 - 王菲 https://y.qq.com/n/ryqq/songDetail/123
            """
        XCTAssertEqual(pairs(text), [["晴天", "周杰伦"], ["后来", "刘若英"], ["富士山下", "陈奕迅"], ["红豆", "王菲"]])
    }

    func test_should_readQuotedTitles_by_andColons() {
        XCTAssertEqual(pairs("《晴天》周杰伦\n周杰伦《七里香》\n「Yellow」 - Coldplay"),
                       [["晴天", "周杰伦"], ["七里香", "周杰伦"], ["Yellow", "Coldplay"]])
        XCTAssertEqual(pairs("Creep by Radiohead\nYellow by Coldplay"), [["Creep", "Radiohead"], ["Yellow", "Coldplay"]])
        XCTAssertEqual(pairs("周杰伦：晴天\n王菲：红豆"), [["晴天", "周杰伦"], ["红豆", "王菲"]])
    }

    func test_should_keepTitlesWhole_andSplitChineseDashes() {
        XCTAssertEqual(pairs("Spider-Man\nRe:Zero"), [["Spider-Man", nil], ["Re:Zero", nil]])
        XCTAssertEqual(pairs("晴天-周杰伦\n后来-刘若英"), [["晴天", "周杰伦"], ["后来", "刘若英"]])
    }

    func test_should_swapEveryLine_when_theLeftSidesRepeat() {
        let text = "Radiohead - Creep\nRadiohead - Karma Police\nRadiohead - No Surprises\nPortishead - Glory Box"
        XCTAssertEqual(pairs(text), [["Creep", "Radiohead"], ["Karma Police", "Radiohead"], ["No Surprises", "Radiohead"],
                                     ["Glory Box", "Portishead"]])
    }

    func test_should_takeTheFirstLineAsTheName_when_itIsAHeading() {
        let list = YoinTextSongListParser.shared.parse(text: "今晚的歌单：\n晴天 - 周杰伦\n后来 - 刘若英")
        XCTAssertEqual(list.title, "今晚的歌单")
        XCTAssertEqual(list.songs.count, 2)
        let setlist = YoinTextSongListParser.shared.parse(text: "Setlist:\n#周末歌单#\nCreep - Radiohead\nEncore\nYellow - Coldplay")
        XCTAssertEqual(setlist.title, "Setlist")
        XCTAssertEqual(setlist.songs.map(\.title), ["Creep", "Yellow"])
    }

    func test_should_notBeAList_when_theTextIsAChatMessageOrOneSong() {
        XCTAssertFalse(YoinTextSongListParser.shared.parse(text: "a note, not a link").isList)
        XCTAssertFalse(YoinTextSongListParser.shared.parse(text: "hey listen to these\nthey are so good").isList)
        XCTAssertFalse(YoinTextSongListParser.shared.parse(text: "晴天 - 周杰伦").isList)
        XCTAssertTrue(YoinTextSongListParser.shared.parse(text: "1. 晴天\n2. 后来\n3. 红豆").isList, "numbered bare titles")
        XCTAssertEqual(pairs("晴天 - 周杰伦、红豆 - 王菲"), [["晴天", "周杰伦"], ["红豆", "王菲"]], "one line, split")
    }

    // MARK: The confirm page's draft

    func test_should_tickSwapAndSwapAll_onTheDraft() throws {
        var draft = try XCTUnwrap(InboxTextListDraft.parse("周末循环：\n周杰伦 - 晴天\n刘若英 - 后来\n1. 红豆"))
        XCTAssertEqual(draft.name, "周末循环")
        XCTAssertEqual(draft.picked, 3)
        draft.text = draft.text.swapped(1)
        XCTAssertEqual(draft.songs[0].title, "晴天")
        XCTAssertEqual(draft.songs[0].artist, "周杰伦")
        draft.text = draft.text.swapped()
        XCTAssertEqual(draft.songs[0].title, "周杰伦")
        XCTAssertEqual(draft.songs[2].title, "红豆", "a song with no artist stays as it is")
        draft.text = draft.text.toggled(2)
        XCTAssertEqual(draft.picked, 2)
        XCTAssertEqual(draft.tracks.map(\.title), ["周杰伦", "红豆"])
        XCTAssertEqual(draft.tracks.last?.artists, [])
        XCTAssertNil(InboxTextListDraft.parse("see you at the show tonight"))
    }

    func test_should_nameTheFirstTwoArtists_inTheRowsLine() {
        func line(_ artists: [String?]) -> String {
            InboxTextListDraft(name: nil, text: CopiedText(text: "", lines: artists.map { CopiedLine(text: "t", title: "t", artist: $0) })).artistLine
        }
        XCTAssertEqual(line([nil, nil]), "")
        XCTAssertEqual(line(["周杰伦", "周杰伦 "]), "周杰伦")
        XCTAssertEqual(line(["A", "a", "B"]), InboxTextListCopy.artistsTwo("A", "B"))
        XCTAssertEqual(line(["A", "B", "C"]), InboxTextListCopy.artistsMore("A", "B"))
        XCTAssertTrue(InboxTextListDraft.fallbackName().contains(Date().formatted(date: .abbreviated, time: .omitted)))
    }

    // MARK: Pasted into the add panel

    private final class NoLookup: MusicLinkLookup {
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { nil }
    }

    private func makeSheet() -> (InboxAddModel, ShareToInbox, () -> [(String, String, [InboxPlaylistTrack])]) {
        let defaults = UserDefaults(suiteName: "inbox-text-tests-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .cap10))
        let coordinator = InboxCoordinator(store: store)
        coordinator.accounts = { [] }
        coordinator.activeId = { nil }
        coordinator.onPlaylistKept = { _ in }
        let share = ShareToInbox(coordinator: coordinator)
        share.serviceEnabled = { _ in true }
        share.lookup = NoLookup()
        final class Box { var kept: [(String, String, [InboxPlaylistTrack])] = [] }
        let box = Box()
        var doors = InboxAddModel.Doors()
        doors.keep = { share.keep($0) }
        doors.entry = { store.entry($0) }
        doors.lookAtWords = { _ in InboxLook() }
        doors.keepText = { name, artists, tracks in
            box.kept.append((name, artists, tracks))
            return coordinator.keepTextPlaylist(name: name, artistLine: artists, tracks: tracks)?.entryId
        }
        let sheet = InboxAddModel(doors: doors)
        sheet.open()
        return (sheet, share, { box.kept })
    }

    func test_should_openTheConfirmPage_when_pastedTextIsASongList() {
        let (sheet, share, kept) = makeSheet()
        sheet.paste("今晚的歌单：\n晴天 - 周杰伦\n后来 - 刘若英")
        XCTAssertEqual(sheet.mode, .textList)
        XCTAssertNil(sheet.problem)
        XCTAssertEqual(sheet.textList?.name, "今晚的歌单")
        XCTAssertTrue(share.coordinator.store.items.isEmpty, "nothing is kept before it is confirmed")
        sheet.textList.map { sheet.textList?.text = $0.text.toggled(2) }
        sheet.keepTextList(name: "今晚", artistLine: "周杰伦")
        XCTAssertFalse(sheet.open, "done: the panel goes")
        XCTAssertEqual(kept().count, 1)
        XCTAssertEqual(kept().first?.2.map(\.title), ["晴天"])
        let entry = share.coordinator.store.items.first?.entry
        XCTAssertEqual(entry?.title, "今晚")
        XCTAssertEqual(entry?.artist, "周杰伦")
        XCTAssertEqual(entry?.origin, .text)
        XCTAssertEqual(InboxCopy.origin(.text, service: nil), String(localized: "inbox.source.text", defaultValue: "From text"))
        XCTAssertEqual(InboxCopy.originIcon(.text), "article")
    }

    func test_should_keepNothing_when_everySongIsUnticked() {
        let (sheet, _, kept) = makeSheet()
        sheet.paste("1. 晴天\n2. 后来")
        XCTAssertEqual(sheet.mode, .textList)
        sheet.textList.map { sheet.textList?.text = $0.text.toggled(0).toggled(1) }
        sheet.keepTextList(name: "x", artistLine: "")
        XCTAssertTrue(sheet.open)
        XCTAssertTrue(kept().isEmpty)
    }

    func test_should_lookForSongs_when_theTextIsNotAList() {
        let (sheet, _, _) = makeSheet()
        sheet.paste("hey listen to these\nthey are so good")
        XCTAssertEqual(sheet.mode, .text)
        XCTAssertNil(sheet.textList)
    }

    func test_should_preferALink_when_theTextHasOne() {
        let (sheet, _, _) = makeSheet()
        sheet.paste("晴天 - 周杰伦\n后来 - 刘若英\nhttps://open.spotify.com/album/4m2880jivSbbyEGAKfITCa")
        XCTAssertEqual(sheet.mode, .link)
        XCTAssertNil(sheet.textList)
    }
}
