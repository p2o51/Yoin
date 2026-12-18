import XCTest
@testable import Yoin
import YoinShared

/// Unit tests for YOI-84 iOS / iPadOS P1 parity (all 7 items):
/// - The @ picker model state (open, pick, close)
/// - Cloud data inspection (summary, per-account browser, global browser, device files)
/// - Memories transfer polish (item counts, `.zip` backup file as transfer source)
/// - Track-level NoteBacklinks (empty Now Playing Note pane hint)
/// - Focus v15 no-lyrics centred layout geometry & loading hold
/// - iPad Home YOI-53 helpers (half-track columns, LyricBackdropSpec, MemoryUnitLayout, rated albums)
final class Yoi84ParityTests: XCTestCase {

    // MARK: - The @ picker (NoteEditorModel; YOI-94 replaced the "Search all" sheet)

    @MainActor
    func test_mentionPicker_opensWithTriggerQueryAndReplacesOnPick() {
        struct EmptySource: MentionRowSource {
            func accounts() -> [MentionPickerAccount] { [] }
            func recent(_ account: MentionPickerAccount?) -> SearchResultSet { SearchResultSet() }
            func search(_ query: String, in account: MentionPickerAccount?) async throws -> SearchResultSet { SearchResultSet() }
            func close() {}
        }
        let model = NoteEditorModel(text: "Listen to ", source: EmptySource())
        model.focusChanged(true)
        model.textChanged("Listen to @harb", selection: NSRange(location: 15, length: 0), composing: nil)
        XCTAssertTrue(model.pickerOpen)
        XCTAssertEqual(model.pickerQuery, "harb")

        // Losing focus while the picker is up must still keep the @ for insertion.
        model.focusChanged(false)
        let row = MentionRow(kind: .track, provider: "subsonic", rawId: "t1", title: "Harbour Lights",
                             artist: "Mira Sol", album: "Harbour", cover: nil, source: .search)
        model.pick(row)

        XCTAssertFalse(model.pickerOpen)
        XCTAssertTrue(model.text.hasPrefix("Listen to [@Harbour Lights]"), "Picked mention replaces @harb: \(model.text)")
        XCTAssertFalse(model.text.contains("@harb"))
    }

    // MARK: - Track-level NoteBacklinks

    func test_trackBacklinks_findsSongMentionsAndExcludesOwnSongNotes() {
        let editor = YoinNoteEditor.shared
        let targetMention = editor.mention(kind: .track, provider: "subsonic", id: "t-target",
                                           title: "Northbound", artist: "Mira Sol", album: "Harbour Lights")
            .flatMap(editor.serializeMention) ?? ""
        let otherMention = editor.mention(kind: .track, provider: "subsonic", id: "t-other",
                                          title: "Other Song", artist: "Mira Sol", album: "Harbour Lights")
            .flatMap(editor.serializeMention) ?? ""
        let albumMention = editor.mention(kind: .album, provider: "subsonic", id: "a-1",
                                          title: "Harbour Lights", artist: "Mira Sol", album: nil)
            .flatMap(editor.serializeMention) ?? ""

        let writings = [
            BacklinkWriting(source: .songNote(noteId: "own", trackId: "t-target", title: "Northbound",
                                              artist: "Mira Sol", positionMs: 1000, albumId: "a-1", coverKey: nil),
                            text: "Self mention \(targetMention)", at: 300),
            BacklinkWriting(source: .songNote(noteId: "n1", trackId: "t-else", title: "Paper Moons",
                                              artist: "The Lanterns", positionMs: 5000, albumId: "a-2", coverKey: nil),
                            text: "Reminds me of \(targetMention)", at: 200),
            BacklinkWriting(source: .albumNote(noteId: "a1", albumId: "a-2", albumName: "Paper Moons",
                                               artist: "The Lanterns"),
                            text: "Opening echoes \(targetMention)", at: 250),
            BacklinkWriting(source: .review(albumId: "a-3", albumName: "Night Garden", artist: "Okto"),
                            text: "Mentions album \(albumMention) and \(otherMention)", at: 400),
        ]

        let target = BacklinkTrack(provider: "subsonic", id: "t-target", title: "Northbound",
                                   artist: "Mira Sol", album: "Harbour Lights")
        let links = NoteBacklinks.find(writings, track: target)

        XCTAssertEqual(links.count, 2)
        XCTAssertEqual(links[0].source.sortKey, "a:a1", "Newest mentioning writing comes first")
        XCTAssertEqual(links[1].source.sortKey, "n:n1")
    }

    // MARK: - Focus v15 No-Lyrics Centred Composition

    func test_focusLyricsLaidTarget_holdsWhileLoadingThenDropsToCentred() {
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: true, loading: false, loadingHeld: false, last: 0), 1)
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: false, loading: false, loadingHeld: false, last: 1), 0)
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: false, loading: true, loadingHeld: false, last: 1), 1)
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: false, loading: true, loadingHeld: true, last: 1), 0)
    }

    func test_focusFloatingLayout_dissolvesAllFourEdgesAndSetsLayK() {
        let phone = FocusInkLayout.phone(393, 852)
        XCTAssertEqual(phone.effectiveLayK, 0)
        let floating = focusFloatingLayout(phone, 1)
        XCTAssertEqual(floating.edges, [1, 1, 1, 1])
        XCTAssertEqual(floating.far, [0, 0, 0, 0])
        XCTAssertEqual(floating.effectiveLayK, 1)
        XCTAssertEqual(floating.bottomFeather, focusFloatingFeather)
        XCTAssertEqual(floating.sideFeather, focusFloatingSideFeather)
        XCTAssertEqual(floating.flowTear, 0)

        let cover = focusFloatingCover(widthDp: 393, heightDp: 852, controlsTopDp: 620, titleTopDp: 700, twoColumn: false)
        XCTAssertEqual(cover[2], cover[3], accuracy: 0.01, "Floating cover stays square")
        XCTAssertEqual(cover[0] + cover[2] * 0.5, 393 * 0.5, accuracy: 0.5, "Floating cover is horizontally centred")
    }

    // MARK: - iPad Home YOI-53 Helpers

    func test_homeGridHalfTrackColumns_switchesToTwoAt368pt() {
        XCTAssertEqual(HomeGrid.halfTrackColumns(width: 360), 1)
        XCTAssertEqual(HomeGrid.halfTrackColumns(width: 368), 2)
        XCTAssertEqual(HomeGrid.halfTrackColumns(width: 420), 2)
    }

    func test_lyricBackdropSpec_scrimStopsAndUnits() {
        let one = LyricBackdropSpec.forUnits(1)
        XCTAssertEqual(one.maxSize, 20)
        XCTAssertTrue(one.songOnOneLine)

        let two = LyricBackdropSpec.forUnits(2)
        XCTAssertEqual(two.maxSize, 28)
        XCTAssertFalse(two.songOnOneLine)

        let stops = LyricBackdropSpec.scrimStops(width: 400, coverStart: 100, textEnd: 320)
        XCTAssertEqual(stops.count, 4)
        XCTAssertEqual(stops[1].0, 0.25, accuracy: 0.001)
        XCTAssertEqual(stops[1].1, 1.0, accuracy: 0.001)
        XCTAssertEqual(stops[2].1, LyricBackdropSpec.textScrim, accuracy: 0.001)
        XCTAssertEqual(stops[3].1, LyricBackdropSpec.endScrim, accuracy: 0.001)
    }

    func test_memoryUnitLayout_andRatedAlbumsDeduplicateNewestFirst() {
        XCTAssertEqual(MemoryUnitLayout.forCell(half: true, units: 1), MemoryUnitLayout(side: false, wallUnits: 1, albumRows: 0))
        XCTAssertEqual(MemoryUnitLayout.forCell(half: true, units: 2), MemoryUnitLayout(side: false, wallUnits: 1, albumRows: 1))
        XCTAssertEqual(MemoryUnitLayout.forCell(half: false, units: 2), MemoryUnitLayout(side: true, wallUnits: 2, albumRows: 2))

        let acc = LedgerAccount(provider: "subsonic", scope: "s1")
        let a1 = LedgerAlbum(account: acc, albumId: "1", name: "Harbour Lights", artist: "Mira Sol", coverKey: nil)
        let a2 = LedgerAlbum(account: acc, albumId: "2", name: "Paper Moons", artist: "The Lanterns", coverKey: nil)
        let entries = [
            LedgerEntry(id: "e1", kind: .albumRating, at: 100, account: acc, album: a1, score: 7.5),
            LedgerEntry(id: "e2", kind: .albumRating, at: 300, account: acc, album: a1, score: 8.8),
            LedgerEntry(id: "e3", kind: .albumRating, at: 200, account: acc, album: a2, score: 9.0),
            LedgerEntry(id: "e4", kind: .songNote, at: 400, account: acc, album: a2, text: "Nice"),
        ]
        let rated = memoryRatedAlbums(entries: entries, activeAccount: acc)
        XCTAssertEqual(rated.map(\.album.albumId), ["1", "2"])
        XCTAssertEqual(rated[0].score, 8.8, accuracy: 0.001)
    }

    // MARK: - Cloud Data Inspection (P1-2)

    func test_cloudDataInspector_summarizesAccountsAndGlobalAndIgnoresTombstones() {
        let sep = String(UnicodeScalar(0x1F))
        let globalScope = SyncFormat.shared.GLOBAL_SCOPE
        let records = [
            record(kind: SyncKinds.shared.SONG_NOTE, scope: "acc1", key: "n1", ts: 100,
                   payload: #"{"provider":"subsonic","trackId":"t1","title":"Harbour","artist":"Mira","content":"Late night","positionMs":42000,"updatedAt":100}"#),
            record(kind: SyncKinds.shared.SONG_NOTE, scope: "acc1", key: "n-deleted", ts: 200, deleted: true,
                   payload: #"{"provider":"subsonic","trackId":"t2","title":"Gone","artist":"Mira","content":"Deleted"}"#),
            record(kind: SyncKinds.shared.ALBUM_NOTE, scope: "acc1", key: "an1", ts: 150,
                   payload: #"{"provider":"subsonic","albumId":"al1","albumName":"Harbour Lights","artist":"Mira","content":"Warm vinyl","updatedAt":150}"#),
            record(kind: SyncKinds.shared.ALBUM_RATING, scope: "acc1", key: "subsonic\(sep)al1", ts: 160,
                   payload: #"{"rating":8.5}"#),
            record(kind: SyncKinds.shared.ALBUM_REVIEW, scope: "acc1", key: "subsonic\(sep)al1", ts: 170,
                   payload: #"{"review":"Great flow"}"#),
            record(kind: SyncKinds.shared.TRACK_RATING, scope: "acc1", key: "subsonic\(sep)t1", ts: 180,
                   payload: #"{"provider":"subsonic","songId":"t1","rating":9.0}"#),
            record(kind: SyncKinds.shared.ALBUM_TITLE, scope: "acc1", key: "subsonic\(sep)al1", ts: 190,
                   payload: #"{"title":"Midnight Pier"}"#),
            record(kind: SyncKinds.shared.PLAYLIST_BACKUP, scope: globalScope, key: "pl1", ts: 300,
                   payload: #"{"name":"Evening Mix","sourceProvider":"spotify","sourceProfileLabel":"51","lastBackedUpAt":300,"content":"{\"tracks\":[{\"title\":\"A\"},{\"title\":\"B\"}]}"}"#),
            record(kind: SyncKinds.shared.LYRICS_TRANSLATION, scope: globalScope, key: "tr1", ts: 310,
                   payload: #"{"trackProvider":"subsonic","trackRawId":"t1","targetLanguage":"zh-Hans"}"#),
            record(kind: SyncKinds.shared.LYRICS_TRANSLATION, scope: globalScope, key: "tr2", ts: 320,
                   payload: #"{"trackProvider":"subsonic","trackRawId":"t1","targetLanguage":"zh-Hans"}"#),
            record(kind: SyncKinds.shared.SONG_ABOUT, scope: globalScope, key: "ab1", ts: 330,
                   payload: #"{"titleDisplay":"Harbour","artistDisplay":"Mira","titleText":"Inspiration","answerText":"Written by the sea.","updatedAt":330}"#),
        ]

        let summary = CloudDataInspector.summary(records: records)
        let acc1 = summary.scopes["acc1"]
        XCTAssertEqual(acc1?.notes, 2)
        XCTAssertEqual(acc1?.albums, 1, "Rating and review on the same album count once")
        XCTAssertEqual(acc1?.songRatings, 1)
        XCTAssertEqual(acc1?.memoryTitles, 1)
        XCTAssertEqual(summary.global, CloudGlobalCounts(playlistBackups: 1, translations: 1, songAbout: 1))

        let content = CloudDataInspector.accountContent(records: records, scope: "acc1")
        XCTAssertEqual(content.notes.count, 2)
        XCTAssertEqual(content.notes.first?.id, "album:an1", "Newest note first")
        XCTAssertEqual(content.albums.count, 1)
        XCTAssertEqual(content.albums[0].name, "Harbour Lights")
        XCTAssertEqual(content.albums[0].rating, 8.5)
        XCTAssertEqual(content.albums[0].review, "Great flow")
        XCTAssertEqual(content.songRatings.count, 1)
        XCTAssertEqual(content.songRatings[0].title, "Harbour")
        XCTAssertEqual(content.titles.count, 1)
        XCTAssertTrue(content.titles[0].custom)
        XCTAssertEqual(content.titles[0].subject, "Harbour Lights")

        let global = CloudDataInspector.globalContent(records: records)
        XCTAssertEqual(global.playlistBackups.count, 1)
        XCTAssertEqual(global.playlistBackups[0].trackCount, 2)
        XCTAssertEqual(global.translations.count, 1, "Duplicate track+language translations deduplicate")
        XCTAssertEqual(global.translations[0].title, "Harbour")
        XCTAssertEqual(global.about.count, 1)
        XCTAssertEqual(global.about[0].question, "Inspiration")
    }

    func test_cloudDataInspector_groupsDeviceFilesWithThisDeviceFirst() {
        let files = [
            SyncRemoteFileEntity(fileId: "f-other-art", deviceId: "dev-other", fileKind: "artifacts", shard: 1, version: 2,
                                 modifiedTime: KotlinLong(value: 500), deviceName: "Pixel Tablet", writtenAt: KotlinLong(value: 500), own: false),
            SyncRemoteFileEntity(fileId: "f-other-state", deviceId: "dev-other", fileKind: "state", shard: 0, version: 3,
                                 modifiedTime: KotlinLong(value: 600), deviceName: "Pixel Tablet", writtenAt: KotlinLong(value: 600), own: false),
            SyncRemoteFileEntity(fileId: "f-mine-state", deviceId: "dev-mine", fileKind: "state", shard: 0, version: 4,
                                 modifiedTime: KotlinLong(value: 400), deviceName: "iPhone", writtenAt: KotlinLong(value: 400), own: true),
        ]
        let grouped = CloudDataInspector.deviceFiles(remoteFiles: files, devices: [], thisDeviceId: "dev-mine", thisDeviceName: "My iPhone")
        XCTAssertEqual(grouped.map(\.deviceId), ["dev-mine", "dev-other"])
        XCTAssertTrue(grouped[0].isThisDevice)
        XCTAssertEqual(grouped[0].deviceName, "My iPhone")
        XCTAssertEqual(grouped[1].files.map(\.kind), ["state", "artifacts"], "State file sorted before artifacts")
    }

    // MARK: - Memories Transfer Backup Source & Counts (P1-3)

    @MainActor
    func test_transferFlowModel_loadsZipBackupAsSourceWithCountsAndRejectsInvalidZip() async throws {
        let model = TransferFlowModel()
        await model.loadBackupData(Data("not a zip".utf8), fileName: "bad.txt")
        XCTAssertEqual(model.backupError, .notABackup)
        XCTAssertTrue(model.backupAccounts.isEmpty)

        // Export a real backup zip via YoinBackup and feed it back as a transfer source.
        let exported = try await Portability.export()
        await model.loadBackupData(exported.zip, fileName: exported.fileName)
        XCTAssertNil(model.backupError)
        XCTAssertNotNil(model.parsedBackup)
        XCTAssertEqual(model.backupFileName, exported.fileName)
        for account in model.backupAccounts {
            XCTAssertTrue(account.isBackup)
            XCTAssertNotNil(account.counts)
            XCTAssertTrue(account.id.hasPrefix("backup:"))
        }
    }

    private func record(kind: String, scope: String, key: String, ts: Int64, deleted: Bool = false, payload: String?) -> SyncRecordEntity {
        SyncRecordEntity(kind: kind, scope: scope, key: key, kindVersion: 1, ts: ts, device: "dev-1",
                         prevTs: nil, prevDevice: nil, deleted: deleted, payload: payload, payloadHash: nil)
    }
}
