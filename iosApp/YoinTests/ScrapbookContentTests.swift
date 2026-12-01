import XCTest
@testable import Yoin

/// Page 2's About pieces and notes overflow (parity B-F9, B-F10), as Android buildAlbumScrapbook builds them.
@MainActor
final class ScrapbookContentTests: XCTestCase {
    private func entry(_ kind: String, _ key: String, answer: String, prompt: String? = nil, title: String? = nil) -> SongAboutStore.Entry {
        SongAboutStore.Entry(titleKey: "t", artistKey: "a", albumKey: "al", titleDisplay: "T", artistDisplay: "A",
                             albumDisplay: "Al", kind: kind, entryKey: key, promptText: prompt, titleText: title,
                             answerText: answer, createdAt: 0, updatedAt: 0, language: "en")
    }

    func test_should_show_the_newest_question_and_count_the_rest() {
        let pieces = ScrapAboutPieces.of([
            entry("ask", "why", answer: "Because. It works.", prompt: "Why the echo?", title: "The echo"),
            entry("ask", "who", answer: "Them.", prompt: "Who plays?", title: "Players"),
        ])
        XCTAssertEqual(pieces.ask, .init(question: "Why the echo?", title: "The echo", answer: "Because. It works."))
        XCTAssertEqual(pieces.moreAsks, 1)
        XCTAssertNil(pieces.aboutLine)
        XCTAssertTrue(pieces.needsCluster)
    }

    func test_should_show_the_paragraphs_first_sentence_when_there_is_no_question() {
        let pieces = ScrapAboutPieces.of([
            entry("canonical", SongAboutStore.Canon.review, answer: "Written in a week. Recorded live."),
        ])
        XCTAssertEqual(pieces.aboutLine, "Written in a week.")
        XCTAssertTrue(pieces.tags.isEmpty)
    }

    func test_should_tag_short_facts_in_order_and_count_the_hidden() {
        let pieces = ScrapAboutPieces.of([
            entry("canonical", SongAboutStore.Canon.producer, answer: "P"),
            entry("canonical", SongAboutStore.Canon.creationTime, answer: "2019"),
            entry("canonical", SongAboutStore.Canon.composer, answer: "C"),
            entry("canonical", SongAboutStore.Canon.lyricist, answer: "L"),
            entry("canonical", SongAboutStore.Canon.creationLocation, answer: ""),
        ])
        XCTAssertEqual(pieces.tags.map(\.label), [loc("Created"), loc("Lyricist"), loc("Composer")])
        XCTAssertEqual(pieces.hiddenTags, 1)
        XCTAssertTrue(pieces.touches)
    }

    func test_should_leave_the_track_alone_when_it_has_no_about() {
        XCTAssertEqual(ScrapAboutPieces.of([]), .none)
        XCTAssertFalse(ScrapAboutPieces.of([entry("canonical", "review", answer: " ")]).touches)
    }

    func test_should_cut_answers_at_whole_sentences_within_the_budget() {
        let long = String(repeating: "word ", count: 30) + "end. Second sentence here."
        let e = ScrapbookText.answerExcerpt(long, budget: 130)
        XCTAssertTrue(e.text.hasSuffix("end."))
        XCTAssertTrue(e.truncated)
        XCTAssertEqual(ScrapbookText.answerExcerpt("One. Two. Three.", budget: 130),
                       ScrapExcerpt(text: "One. Two.", truncated: true))
        XCTAssertEqual(ScrapbookText.weightedLength("**你好**ab"), 6)
    }

    func test_should_say_how_many_notes_wait_in_the_sheet() {
        XCTAssertEqual(ScrapbookText.hiddenNotes(1), String(localized: "+1 note"))
        XCTAssertEqual(ScrapbookText.hiddenNotes(4), String(localized: "+\(4) notes"))
    }

    func test_should_scroll_without_a_sheet_when_viewing_in_scrapbook() {
        let request = ScrapbookFocusRequest()
        let id = MediaId(provider: "subsonic", rawId: "s1")
        request.request(songId: id, openSheet: false)
        XCTAssertEqual(request.take(for: [id])?.openSheet, false)
        request.request(songId: id)
        XCTAssertEqual(request.take(for: [id])?.openSheet, true)
    }

    /// Android ScrapbookFocusRequestNewPageTest.should_openOnTheScrapbook_when_aRequestWaitsForTheNewPage
    /// (owner 2026-11-30: a page opened to show a memory starts on the scrapbook).
    func test_should_openOnTheScrapbook_when_aRequestWaitsForTheNewPage() {
        let request = ScrapbookFocusRequest()
        let al2 = MediaId(provider: "subsonic", rawId: "al-2"), al3 = MediaId(provider: "subsonic", rawId: "al-3")
        let t0 = Date()
        request.requestAlbum(al2, now: t0)
        // Only looks: the page's own path still takes it.
        XCTAssertTrue(request.waits(for: al2, songIds: [], now: t0))
        XCTAssertFalse(request.waits(for: al3, songIds: [], now: t0))
        XCTAssertTrue(request.takeAlbum(al2, now: t0))
        XCTAssertFalse(request.waits(for: al2, songIds: [], now: t0))

        let al4 = MediaId(provider: "subsonic", rawId: "al-4"), t9 = MediaId(provider: "subsonic", rawId: "t9")
        request.request(songId: t9, openSheet: false, now: t0)
        XCTAssertTrue(request.waits(for: al4, songIds: [t9], now: t0))
        XCTAssertFalse(request.waits(for: al4, songIds: [], now: t0), "no tracks yet, no album named: unknown")
        // Stale: no longer opens there.
        let later = t0.addingTimeInterval(11)
        XCTAssertFalse(request.waits(for: al4, songIds: [t9], now: later))
        XCTAssertNil(request.take(for: [t9], now: later))

        // The asker names the album: its page opens on the scrapbook before its tracks are in.
        request.request(songId: t9, album: al4, openSheet: false, now: t0)
        XCTAssertTrue(request.waits(for: al4, songIds: [], now: t0))
        XCTAssertFalse(request.waits(for: al3, songIds: [], now: t0))
        XCTAssertNotNil(request.take(for: [t9], now: t0), "peeking left it in place")
    }
}
