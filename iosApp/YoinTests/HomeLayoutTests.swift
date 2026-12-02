import XCTest
@testable import Yoin

/// The Home section catalog, its reconcile and edit operations, the layout
/// document (Android HomeLayoutStore's shape) and per-account persistence.
@MainActor
final class HomeLayoutTests: XCTestCase {
    private func tempURL() -> URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("home-layout-\(UUID().uuidString).json")
    }

    func test_should_beCatalogDefault_when_neverCustomized() {
        XCTAssertEqual(HomeLayout.reconcile(nil), .default)
        XCTAssertEqual(HomeLayout.reconcile([]), .default)
        XCTAssertEqual(HomeLayout.default.shownSections,
                       [.activities, .jumpBackIn, .recentlyAdded, .rediscover, .recentlyPlayed, .yourPlaylists, .otherProfiles, .lyricHighlight, .memoryGrid, .madeForYou])
        XCTAssertTrue(HomeLayout.default.isDefault)
    }

    func test_should_keepSavedOrderDropRetiredRetainUnknown_when_reconciling() {
        let prefs = [
            HomeSectionPref(id: "rediscover", enabled: true),
            HomeSectionPref(id: "memory_teaser", enabled: true),
            HomeSectionPref(id: "future_thing", enabled: true, config: Data(#"{"rows":"xl"}"#.utf8)),
            HomeSectionPref(id: "activities", enabled: false),
            HomeSectionPref(id: "activities", enabled: true),
            HomeSectionPref(id: "", enabled: true),
        ]
        let l = HomeLayout.reconcile(prefs)
        XCTAssertEqual(Array(l.sections.prefix(2).map(\.section)), [.rediscover, .activities])
        // First occurrence wins.
        XCTAssertFalse(l.sections[1].enabled)
        XCTAssertEqual(l.retained.map(\.id), ["future_thing"])
        // Appended at appendEnabled: none of these is Rediscover, so all show and none is "New".
        XCTAssertEqual(Set(l.sections.dropFirst(2).map(\.section)),
                       [.jumpBackIn, .recentlyAdded, .recentlyPlayed, .yourPlaylists, .otherProfiles, .lyricHighlight, .memoryGrid, .madeForYou])
        XCTAssertTrue(l.newSections.isEmpty)
    }

    func test_should_appendRediscoverHiddenAndNew_when_customizedLayoutPredatesIt() {
        let l = HomeLayout.reconcile([HomeSectionPref(id: "jump_back_in", enabled: true)])
        let rediscover = l.sections.first { $0.section == .rediscover }
        XCTAssertEqual(rediscover?.enabled, false)
        XCTAssertEqual(l.newSections, [.rediscover])
        XCTAssertEqual(l.trayed, [.rediscover])
        // Shown from the tray it leaves it (the shared layout keeps the read's "New" set, as Android does).
        XCTAssertTrue(l.withEnabled(.rediscover, true).trayed.isEmpty)
    }

    func test_should_moveAmongShownKeepingHiddenSlots_when_reordering() {
        let l = HomeLayout.default.withEnabled(.jumpBackIn, false)
        let moved = l.movedShown(.rediscover, to: 0)
        XCTAssertEqual(moved.shownSections, [.rediscover, .activities, .recentlyAdded, .recentlyPlayed, .yourPlaylists, .otherProfiles, .lyricHighlight, .memoryGrid, .madeForYou])
        // The hidden one keeps its absolute index.
        XCTAssertEqual(moved.sections[1].section, .jumpBackIn)
        XCTAssertFalse(moved.sections[1].enabled)
        // Unchanged when nothing moves.
        XCTAssertEqual(moved.movedShown(.rediscover, to: 0), moved)
        XCTAssertEqual(l.movedShown(.jumpBackIn, to: 2), l)
    }

    func test_should_rejectNonPermutation_when_settingEnabledOrder() {
        let l = HomeLayout.default
        XCTAssertEqual(l.withEnabledOrder([.activities]), l)
        XCTAssertEqual(l.withEnabledOrder(l.enabledSections + [.activities]), l)
    }

    func test_should_backToCatalogKeepingRetained_when_reset() {
        var l = HomeLayout.reconcile([HomeSectionPref(id: "x", enabled: true), HomeSectionPref(id: "rediscover", enabled: true)])
        l = l.withEnabled(.activities, false)
        let r = l.reset()
        XCTAssertTrue(r.isDefault)
        XCTAssertEqual(r.retained.map(\.id), ["x"])
    }

    func test_should_roundTripAndDecodeEntryByEntry_when_codingTheDocument() throws {
        let prefs = [HomeSectionPref(id: "activities", enabled: false),
                     HomeSectionPref(id: "z", enabled: true, config: Data(#"{"rows":"s"}"#.utf8))]
        let layout = try XCTUnwrap(HomeLayoutCodec.decode(HomeLayoutCodec.document(prefs)))
        let json = HomeLayoutCodec.encode(layout)
        XCTAssertTrue(json.hasPrefix(#"{"version":1,"sections":[{"id":"activities","enabled":false}"#))
        XCTAssertFalse(json.contains("null"))
        XCTAssertEqual(layout.retained.map(\.id), ["z"])
        XCTAssertEqual(layout.retained.first?.configJson, #"{"rows":"s"}"#)
        // Android's document, one bad entry: only it drops.
        let android = #"{"sections":[{"id":"rediscover","enabled":true},{"id":5},{"id":"activities","enabled":"yes"}]}"#
        XCTAssertEqual(HomeLayoutCodec.decode(android)?.sections.first?.section, .rediscover)
        XCTAssertNil(HomeLayoutCodec.decode("nope"))
    }

    /// Android's document with its two-column memory (`wide`, design.md「两栏的并排记忆」), a key no build
    /// knows yet, and unknown keys on an entry.
    private let androidWideDoc = #"{"version":1,"sections":[{"id":"activities","enabled":true,"config":{"span":"half"}},"#
        + #"{"id":"jump_back_in","enabled":true,"config":{"span":"half"},"pinned":{"at":[1,2]}},"#
        + #"{"id":"rediscover","enabled":true},{"id":"lyric_highlight","enabled":true}],"#
        + #""wide":{"pairs":[["activities","jump_back_in"],["lyric_highlight","future_section"]],"note":"keep"},"#
        + #""future":{"a":[1,2.5,true,null],"b":"x"}}"#

    private func object(_ json: String) -> NSDictionary {
        (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? NSDictionary ?? [:]
    }

    func test_should_keepUnknownKeysAndDropStaleHalves_when_reorderedAndHidden() throws {
        let original = object(androidWideDoc)
        let layout = try XCTUnwrap(HomeLayoutCodec.decode(androidWideDoc)).movedShown(.rediscover, to: 0).withEnabled(.activities, false)
        let doc = object(HomeLayoutCodec.encode(layout))
        // The document's other keys, as they were; the memory keeps what it can't read.
        XCTAssertEqual(doc["future"] as? NSDictionary, original["future"] as? NSDictionary)
        XCTAssertEqual(doc["version"] as? Int, 1)
        let wide = try XCTUnwrap(doc["wide"] as? NSDictionary)
        XCTAssertEqual(wide["note"] as? String, "keep")
        let pairs = try XCTUnwrap(wide["pairs"] as? [[String]])
        XCTAssertTrue(pairs.contains(["activities", "jump_back_in"]), "order and visibility edits keep the memory")
        XCTAssertTrue(pairs.contains(["lyric_highlight", "future_section"]))
        // The edit landed; each entry keeps its other keys; the hidden one and its old partner lose `span`
        // (the stale-half bug: a document iOS writes now says what two columns would show).
        let sections = try XCTUnwrap(doc["sections"] as? [NSDictionary])
        XCTAssertEqual(sections.prefix(4).map { $0["id"] as? String }, ["rediscover", "activities", "jump_back_in", "lyric_highlight"])
        XCTAssertEqual(sections[1], ["id": "activities", "enabled": false] as NSDictionary)
        XCTAssertEqual(sections[2], ["id": "jump_back_in", "enabled": true, "pinned": ["at": [1, 2]]] as NSDictionary)
        // And it reads back the same.
        let again = try XCTUnwrap(HomeLayoutCodec.decode(HomeLayoutCodec.encode(layout)))
        XCTAssertTrue(again.sameSections(as: layout))
        XCTAssertEqual(HomeLayoutCodec.encode(again), HomeLayoutCodec.encode(layout))
    }

    func test_should_writeOnlyItsOwnKeys_when_documentHasNone() throws {
        let layout = try XCTUnwrap(HomeLayoutCodec.decode(#"{"version":1,"sections":[{"id":"activities","enabled":false}]}"#))
        XCTAssertEqual(Set(object(HomeLayoutCodec.encode(layout)).allKeys as! [String]), ["version", "sections", "wide"])
    }

    func test_should_keepAndroidsWideMemory_when_syncedLayoutIsEditedOnIOS() throws {
        let url = tempURL()
        defer { try? FileManager.default.removeItem(at: url) }
        let store = HomeLayoutStore(fileURL: url)
        XCTAssertTrue(store.applySynced(json: androidWideDoc, updatedAt: 700, scope: "acc"))
        // Through the file and back, then edited (Edit Home saves each step).
        let reopened = HomeLayoutStore(fileURL: url)
        let edit = HomeEditController(store: reopened)
        edit.load(scope: "acc")
        edit.enter()
        edit.move(.rediscover, to: 0)
        edit.hide(.lyricHighlight)
        let sent = try XCTUnwrap(reopened.synced("acc"))
        XCTAssertGreaterThan(sent.updatedAt, 700)
        let doc = object(sent.json)
        let original = object(androidWideDoc)
        XCTAssertEqual(doc["future"] as? NSDictionary, original["future"] as? NSDictionary)
        XCTAssertEqual((doc["wide"] as? NSDictionary)?["note"] as? String, "keep")
        XCTAssertTrue(((doc["wide"] as? NSDictionary)?["pairs"] as? [[String]])?.contains(["lyric_highlight", "future_section"]) == true)
        XCTAssertEqual(reopened.layout("acc").shownSections.first, .rediscover)
        XCTAssertEqual(reopened.layout("acc").trayed, [.lyricHighlight])
        // Still there after a reopen, and Reset clears it with the rest.
        XCTAssertEqual(object(try XCTUnwrap(HomeLayoutStore(fileURL: url).synced("acc")).json)["future"] as? NSDictionary,
                       original["future"] as? NSDictionary)
        edit.reset()
        XCTAssertNil(reopened.synced("acc"))
    }

    func test_should_persistPerAccount_when_saved() {
        let url = tempURL()
        defer { try? FileManager.default.removeItem(at: url) }
        let store = HomeLayoutStore(fileURL: url)
        let a = HomeLayout.default.movedShown(.rediscover, to: 0)
        store.save(a, scope: "subsonic|https://a|me")
        // Another account keeps its own (the default).
        XCTAssertEqual(store.layout("subsonic|https://b|me"), .default)
        // Read back from disk.
        let again = HomeLayoutStore(fileURL: url)
        XCTAssertEqual(again.layout("subsonic|https://a|me").shownSections.first, .rediscover)
        again.clear("subsonic|https://a|me")
        XCTAssertFalse(HomeLayoutStore(fileURL: url).isCustomized("subsonic|https://a|me"))
    }

    func test_should_keepSyncedTextAsReceived_when_anotherDeviceSendsLayout() {
        let url = tempURL()
        defer { try? FileManager.default.removeItem(at: url) }
        let store = HomeLayoutStore(fileURL: url)
        // Android's encoder: id before enabled, no sorted keys.
        let android = #"{"version":1,"sections":[{"id":"rediscover","enabled":true},{"id":"activities","enabled":false}]}"#
        XCTAssertTrue(store.applySynced(json: android, updatedAt: 700, scope: "acc"))
        XCTAssertEqual(store.synced("acc")?.json, android)
        XCTAssertEqual(store.synced("acc")?.updatedAt, 700)
        XCTAssertEqual(store.layout("acc").shownSections.first, .rediscover)
        XCTAssertEqual(store.remoteRevision, 1)
        // Read back from disk unchanged.
        XCTAssertEqual(HomeLayoutStore(fileURL: url).synced("acc")?.json, android)
        // Not a layout document: nothing changes.
        XCTAssertFalse(store.applySynced(json: "nope", updatedAt: 800, scope: "acc"))
        XCTAssertEqual(store.synced("acc")?.updatedAt, 700)
        XCTAssertTrue(store.clearSynced("acc"))
        XCTAssertNil(store.synced("acc"))
    }

    func test_should_readFirstFileFormat_when_upgrading() throws {
        let url = tempURL()
        defer { try? FileManager.default.removeItem(at: url) }
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let old = #"{"acc":{"version":1,"sections":[{"enabled":true,"id":"rediscover"}]}}"#
        try Data(old.utf8).write(to: url)
        let store = HomeLayoutStore(fileURL: url)
        XCTAssertEqual(store.layout("acc").shownSections.first, .rediscover)
        XCTAssertEqual(store.synced("acc")?.updatedAt, 0)
    }

    func test_should_askSyncToSend_when_layoutEditedLocally() {
        let url = tempURL()
        defer { try? FileManager.default.removeItem(at: url); HomeLayoutStore.onLocalChange = nil }
        var sent = 0
        HomeLayoutStore.onLocalChange = { sent += 1 }
        let store = HomeLayoutStore(fileURL: url)
        store.save(HomeLayout.default.movedShown(.rediscover, to: 0), scope: "acc")
        XCTAssertEqual(sent, 1)
        XCTAssertGreaterThan(store.synced("acc")?.updatedAt ?? 0, 0)
        // A remote apply is not sent back.
        _ = store.applySynced(json: #"{"version":1,"sections":[]}"#, updatedAt: 5, scope: "acc")
        XCTAssertEqual(sent, 1)
        store.clear("acc")
        XCTAssertEqual(sent, 2)
    }

    func test_should_saveEachChangeAndUndo_when_editing() {
        let url = tempURL()
        defer { try? FileManager.default.removeItem(at: url) }
        let store = HomeLayoutStore(fileURL: url)
        let edit = HomeEditController(store: store)
        edit.load(scope: "acc")
        edit.enter()
        edit.hide(.jumpBackIn)
        XCTAssertEqual(store.layout("acc").trayed, [.jumpBackIn])
        edit.move(.rediscover, to: 0)
        XCTAssertEqual(store.layout("acc").shownSections.first, .rediscover)
        XCTAssertEqual(edit.undoStack.count, 2)
        edit.undo()
        XCTAssertEqual(store.layout("acc").shownSections,
                       [.activities, .recentlyAdded, .rediscover, .recentlyPlayed, .yourPlaylists, .otherProfiles, .lyricHighlight, .memoryGrid, .madeForYou])
        edit.reset()
        XCTAssertFalse(store.isCustomized("acc"))
        XCTAssertTrue(edit.layout.isDefault)
    }

    func test_should_rippleEachSectionABeatLater_when_entering() {
        XCTAssertEqual(HomeEditController.ripple(1, index: 3), 1)
        XCTAssertEqual(HomeEditController.ripple(0.06, index: 1), 0, accuracy: 1e-9)
        XCTAssertGreaterThan(HomeEditController.ripple(0.5, index: 0), HomeEditController.ripple(0.5, index: 2))
        XCTAssertEqual(HomeEditController.swayAngle(.activities, time: 3, envelope: 0), 0)
    }

    func test_should_sayWhatEachEmptySectionLacks_when_editing() {
        XCTAssertEqual(HomeSection.jumpBackIn.placeholder, loc("Nothing to jump back into"))
        // 回响 / Echoes holds Rediscover's slot (Android PR #396): the id is never renamed.
        XCTAssertEqual(HomeSection.rediscover.rawValue, "rediscover")
        XCTAssertEqual(HomeSection.rediscover.title, loc("Echoes"))
        XCTAssertEqual(HomeSection.rediscover.placeholder, loc("Shows on days with something from years past, or albums to come back to"))
        XCTAssertEqual(HomeSection.lyricHighlight.placeholder, loc("No lyric cards yet"))
        let lines = HomeSection.allCases.map(\.placeholder)
        XCTAssertEqual(Set(lines).count, lines.count, "one line of its own per section (Android placeholderRes)")
    }
}
