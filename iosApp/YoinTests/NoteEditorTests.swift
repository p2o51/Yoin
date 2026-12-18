import XCTest
import YoinShared
@testable import Yoin

/// The @ editor (notes phase 1c; YOI-94's picker): the system's pinyin under the shared ranking, the editor's
/// mention state machine (an `@` opens Library search as a picker, a pick takes the `@`'s place, a dismissal
/// leaves it), the formatting row, and the text view's chips round-tripping the stored markup byte for byte.
@MainActor
final class NoteEditorTests: XCTestCase {

    // MARK: Fixtures

    /// The picker's rows: none needed by the model, which only inserts what is picked.
    private struct StubSource: MentionRowSource {
        func accounts() -> [MentionPickerAccount] { [] }
        func recent(_ account: MentionPickerAccount?) -> SearchResultSet { SearchResultSet() }
        func search(_ query: String, in account: MentionPickerAccount?) async throws -> SearchResultSet { SearchResultSet() }
        func close() {}
    }

    private static func track(_ title: String, artist: String? = nil, album: String? = nil, id: String? = nil,
                              account: String? = nil) -> MentionRow {
        MentionRow(kind: .track, provider: "subsonic", rawId: id ?? title, title: title, artist: artist, album: album,
                   cover: nil, source: .search, account: account)
    }

    private func editor(_ text: String = "") -> NoteEditorModel {
        let m = NoteEditorModel(text: text, source: StubSource())
        m.focusChanged(true)
        return m
    }

    /// Types [s] at the caret the way the text view reports it: each character an edit the model may take.
    private func type(_ s: String, into m: NoteEditorModel) {
        for c in s {
            let at = m.selection
            if m.intercept(range: at, replacement: String(c)) == nil {
                let next = (m.text as NSString).replacingCharacters(in: at, with: String(c))
                m.textChanged(next, selection: NSRange(location: at.location + String(c).utf16.count, length: 0), composing: nil)
            }
        }
    }

    // MARK: Pinyin

    func test_should_spellChineseNamesWithTheSystemsPinyin_andNothingElse() {
        let p = PinyinRomanizer.shared
        XCTAssertEqual(p.romanize(text: "纽约"), "niu yue")
        XCTAssertEqual(p.romanize(text: "晴天"), "qing tian")
        XCTAssertNil(p.romanize(text: "New York"))
        let tier = YoinMentionRanking.shared.tier(query: "zjl", title: "晴天", artist: "周杰伦", romanizer: p)
        XCTAssertEqual(tier, .artist)
    }

    // MARK: The mention state machine

    func test_should_openThePickerOnAt_withTheWordsAlreadyTypedAfterIt() {
        let m = editor("Sounds like ")
        XCTAssertFalse(m.pickerOpen)
        type("@", into: m)
        XCTAssertTrue(m.pickerOpen)
        XCTAssertEqual(m.pickerQuery, "")
        // Words already after the @ (pasted with it) seed the picker's search.
        let n = editor("Sounds like ")
        n.textChanged("Sounds like @weyes", selection: NSRange(location: 18, length: 0), composing: nil)
        XCTAssertTrue(n.pickerOpen)
        XCTAssertEqual(n.pickerQuery, "weyes")
        // Only an edit opens it: the caret put back on an old @, or the field focused, doesn't.
        let old = NoteEditorModel(text: "Sounds like @weyes", source: StubSource())
        old.focusChanged(true)
        old.selectionChanged(NSRange(location: 3, length: 0), composing: nil)
        old.selectionChanged(NSRange(location: 18, length: 0), composing: nil)
        XCTAssertFalse(old.pickerOpen)
    }

    func test_should_putThePickInPlaceOfTheAt_thenASpace_andGiveTheKeyboardBack() {
        let m = editor("Sounds like ")
        m.textChanged("Sounds like @no", selection: NSRange(location: 15, length: 0), composing: nil)
        XCTAssertTrue(m.pickerOpen)
        // The picker's field takes the keyboard: the editor loses focus while it is up.
        m.focusChanged(false)
        XCTAssertTrue(m.pickerOpen)
        let asked = m.focusRequest
        m.pick(Self.track("Nothing"))
        let link = "[@Nothing](yoin:track/subsonic:Nothing)"
        XCTAssertEqual(m.text, "Sounds like \(link) ")
        XCTAssertEqual(m.selection.location, ("Sounds like \(link) " as NSString).length, "the caret after the mention")
        XCTAssertFalse(m.pickerOpen)
        m.pickerGone()
        XCTAssertEqual(m.focusRequest, asked + 1, "the sheet gone, the editor takes the keyboard back")
        m.focusChanged(true)
        XCTAssertFalse(m.pickerOpen, "nothing to pick for after the mention")
    }

    func test_should_writeThePickedAccount_asTheMentionsAccLast() throws {
        let key = "s-0123456789abcdef01234567"
        let m = editor()
        type("@", into: m)
        m.pick(Self.track("Andromeda", artist: "Weyes Blood", album: "Titanic Rising", id: "tr-1", account: key))
        XCTAssertEqual(m.text, "[@Andromeda](yoin:track/subsonic:tr-1?a=Weyes%20Blood&al=Titanic%20Rising&acc=\(key)) ")
        let read = try XCTUnwrap(YoinNoteReader.shared.mentions(text: m.text).first)
        XCTAssertEqual(read.account, key)
        // Every kind Library search lists carries its account; an unknown key writes none.
        let album = MockLibrary.allAlbums[0]
        XCTAssertEqual(MentionRow.album(album, account: key).mention?.account, key)
        XCTAssertEqual(MentionRow.song(album, album.tracks[0], account: key).mention?.account, key)
        let artist = SearchView.ArtistHit(id: MediaId(provider: "subsonic", rawId: "ar-1"), name: "Weyes Blood",
                                          serverId: "ar-1", palette: album.palette, seed: 0, albumCount: nil)
        let artistMention = try XCTUnwrap(MentionRow.artist(artist, account: key).mention)
        XCTAssertEqual(artistMention.link, "yoin:artist/subsonic:ar-1?acc=\(key)")
        XCTAssertNil(MentionRow.album(album, account: nil).mention?.account)
        XCTAssertFalse(MentionRow.album(album, account: nil).mention?.link.contains("acc=") ?? true)
    }

    func test_should_leaveTheAtAsTyped_andStayShut_whenThePickerIsDismissed() {
        let m = editor()
        type("@ab", into: m)
        XCTAssertTrue(m.pickerOpen)
        m.focusChanged(false)
        m.dismissPicker()
        XCTAssertFalse(m.pickerOpen)
        XCTAssertEqual(m.text, "@ab", "the @ and its words stay")
        XCTAssertEqual(m.selection.location, 3, "the caret after them")
        m.pickerGone()
        m.focusChanged(true)
        XCTAssertFalse(m.pickerOpen, "the dismissed @ doesn't reopen it")
        type("c", into: m)
        XCTAssertFalse(m.pickerOpen, "nor do more words after it")
        type(" @", into: m)
        XCTAssertTrue(m.pickerOpen, "another @ opens it again")
        // Return with the picker shut is a newline.
        m.dismissPicker()
        type("\n", into: m)
        XCTAssertTrue(m.text.hasSuffix("\n"))
    }

    func test_should_keepAComposingPinyinQueryOpen_acrossTheKeyboardsSpaces() {
        let m = editor()
        type("@", into: m)
        m.textChanged("@niu yue", selection: NSRange(location: 8, length: 0), composing: NSRange(location: 1, length: 7))
        XCTAssertEqual(m.trigger?.query, "niu yue")
        m.textChanged("@niu yue", selection: NSRange(location: 8, length: 0), composing: nil)
        XCTAssertNil(m.trigger)
    }

    func test_should_takeAMentionWhole_onBackspace() {
        let link = "[@Nothing](yoin:track/subsonic:Nothing)"
        let m = editor("a \(link) b")
        // the text view's backspace on the chip: in stored offsets, the whole link
        let r = NSRange(location: 2, length: (link as NSString).length)
        XCTAssertNil(m.intercept(range: r, replacement: ""), "a whole link removed stands as typed")
        // part of it (another editor's selection) takes the rest along
        let fix = m.intercept(range: NSRange(location: 5, length: 3), replacement: "")
        XCTAssertEqual(fix?.text, "a  b")
    }

    func test_should_applyTheFormattingRow_andReadItsPressedState() {
        let m = editor("words")
        m.textChanged("words", selection: NSRange(location: 0, length: 5), composing: nil)
        m.apply(.bold)
        XCTAssertEqual(m.text, "**words**")
        XCTAssertTrue(m.activeTools.contains(.bold))
        m.apply(.checklist)
        XCTAssertEqual(m.text, "- [ ] **words**")
        XCTAssertTrue(m.activeTools.contains(.checklist))
        m.toggleChecklist(line: 0)
        XCTAssertEqual(m.text, "- [x] **words**")
        m.selectionChanged(NSRange(location: (m.text as NSString).length, length: 0), composing: nil)
        m.apply(.mention)
        XCTAssertTrue(m.text.hasSuffix("@"))
        XCTAssertTrue(m.pickerOpen, "the @ tool opens the picker")
        // Enter on a to-do continues the list
        let n = editor("- [ ] one")
        type("\n", into: n)
        XCTAssertEqual(n.text, "- [ ] one\n- [ ] ")
    }

    func test_should_tellTheHostEveryNewText() {
        let m = editor()
        var told: [String] = []
        m.onChange = { told.append($0) }
        type("hi", into: m)
        m.apply(.heading)
        XCTAssertEqual(told, ["h", "hi", "# hi"])
    }

    // MARK: Chips round-trip

    func test_should_showEachMentionAsOneChip_andGiveTheStoredTextBackByteForByte() {
        let link = "[@Andromeda \\[Live\\]](yoin:track/applemusic:1445?a=Weyes%20Blood&al=Titanic%20Rising)"
        let stored = "# 现场\n- [x] 听 \(link)\(link) **好** _轻_ 😀"
        let style = NoteEditorStyle(size: 16, textColor: .black, mentionColor: .red)
        let (display, map) = NoteEditorDisplay.build(stored, style: style)
        XCTAssertEqual(display.string.filter { $0 == "\u{FFFC}" }.count, 2)
        XCTAssertEqual(NoteEditorDisplay.stored(from: display), stored)
        XCTAssertEqual(NoteEditorDisplay.map(of: display), map)
        // offsets both ways: before a chip is the link's start, after it the link's end
        let start = (stored as NSString).range(of: link).location
        let chip = map.display(start)
        XCTAssertEqual(map.stored(chip), start)
        XCTAssertEqual(map.stored(chip + 1), start + (link as NSString).length)
        XCTAssertEqual(map.display(start + 3), chip + 1, "inside a link reads as after its chip")
        XCTAssertEqual(map.stored(display.length), (stored as NSString).length)
        // a typed character beside a chip that picked up its attribute is itself
        let typed = NSMutableAttributedString(attributedString: display)
        typed.insert(NSAttributedString(string: "x", attributes: [.yoinNoteMentionLink: link]), at: chip + 1)
        XCTAssertEqual(NoteEditorDisplay.stored(from: typed),
                       (stored as NSString).replacingCharacters(in: NSRange(location: start + (link as NSString).length, length: 0), with: "x"))
    }

    func test_should_leaveTextWithoutMarkupAsItIs() {
        let style = NoteEditorStyle(size: 16, textColor: .black, mentionColor: .red)
        for text in ["", "plain", "snake_case_name", "2*3*4", "[@Title](yoin:movie/spotify:1)", "line\n\nline"] {
            let (display, map) = NoteEditorDisplay.build(text, style: style)
            XCTAssertEqual(display.string, text)
            XCTAssertTrue(map.spans.isEmpty)
            XCTAssertEqual(NoteEditorDisplay.stored(from: display), text)
        }
    }
    // MARK: The scrapbook track sheet's Notes page (Android #310)

    /// The Notes page writes with the @ editor: a mention picked there is saved as its link, comes back from disk as
    /// the same text, reopens as a chip, and survives an edit around it.
    func test_should_saveAndRestoreMentions_when_writingInTheTrackSheetsNotes() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let url = dir.appendingPathComponent("notes.json")
        let store = NotesStore(fileURL: url)
        let album = MockLibrary.allAlbums[0]
        let track = album.tracks[0]

        // Written: "@" opens the picker, Nothing is picked; the sheet saves the editor's stored text.
        let m = editor("Sounds like ")
        type("@", into: m)
        m.pick(Self.track("Nothing"))
        type("here", into: m)
        let link = "[@Nothing](yoin:track/subsonic:Nothing)"
        XCTAssertEqual(m.text, "Sounds like \(link) here")
        XCTAssertEqual(ScrapNoteSave.draft(m.text + "\n", track: track, album: album, positionMs: 36_000, store: store), .saved)

        // Restored: read back from disk byte for byte, then shown with the mention as one chip.
        let saved = try XCTUnwrap(NotesStore(fileURL: url).notes(provider: track.id.provider, trackId: track.id.rawId).first)
        XCTAssertEqual(saved.content, "Sounds like \(link) here")
        XCTAssertEqual(saved.positionMs, 36_000)
        let reopened = NoteEditorModel(text: saved.content, source: StubSource())
        let style = NoteEditorStyle(size: 15, textColor: .black, mentionColor: .red)
        let (display, _) = NoteEditorDisplay.build(reopened.text, style: style)
        XCTAssertEqual(display.string.filter { $0 == "\u{FFFC}" }.count, 1, "the mention reopens as a chip")
        XCTAssertEqual(NoteEditorDisplay.stored(from: display), saved.content)

        // Edited around the chip: the link stays whole; unchanged words write nothing; emptied asks to delete.
        reopened.focusChanged(true)
        type("!", into: reopened)
        XCTAssertEqual(ScrapNoteSave.edit(saved, reopened.text, store: store), .saved)
        let edited = try XCTUnwrap(NotesStore(fileURL: url).notes(provider: track.id.provider, trackId: track.id.rawId).first)
        XCTAssertEqual(edited.content, "Sounds like \(link) here!")
        XCTAssertEqual(ScrapNoteSave.edit(edited, edited.content, store: store), .unchanged)
        XCTAssertEqual(ScrapNoteSave.edit(edited, "  \n", store: store), .emptied)
        XCTAssertEqual(ScrapNoteSave.draft("   ", track: track, album: album, positionMs: nil, store: store), .unchanged)
        XCTAssertEqual(store.notes(provider: track.id.provider, trackId: track.id.rawId).count, 1)
    }
}
