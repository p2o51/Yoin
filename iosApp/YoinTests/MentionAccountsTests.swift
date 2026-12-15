import CryptoKit
import XCTest
import YoinShared
@testable import Yoin

/// YOI-94: a mention names the account its id belongs to (`acc`, Android AccountKeys), and resolves against every
/// account on the device: the account in use when the id fits it (:shared's MentionAccounts), else a name match
/// there, else the other account that owns it (opened after a switch, behind the one-off notice), else nothing.
@MainActor
final class MentionAccountsTests: XCTestCase {
    private let here = "s-0123456789abcdef01234567"
    private let there = "s-fedcba9876543210fedcba98"

    private func mention(_ markup: String) throws -> YoinNoteMention {
        try XCTUnwrap(YoinNoteReader.shared.mentions(text: markup).first)
    }

    private func mentions(provider: String = "subsonic", key: String?, names: [NoteMentionName] = [],
                          others: [NoteMentionOwner] = [],
                          gate: AccountSwitchGate = AccountSwitchGate(seen: { true }, markSeen: {}),
                          switched: @escaping @MainActor (NoteMentionOwner) -> Void = { _ in },
                          navigate: @escaping @MainActor (NoteMentionTarget) -> Void = { _ in }) -> NoteMentions {
        NoteMentions(account: { NoteMentionAccount(provider: provider, scope: "scope", profileId: "p-here", key: key) },
                     names: { _, _ in names }, navigate: navigate, others: { others }, gate: gate,
                     switchAccount: { owner in switched(owner); return true })
    }

    /// The resolution once the background name match has answered.
    private func settled(_ m: NoteMentions, _ mention: YoinNoteMention) async throws -> NoteMentionResolution {
        _ = m.resolution(mention)
        for _ in 0..<100 where m.answers.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        return m.resolution(mention)
    }

    private func other(_ id: String, provider: String = "subsonic", key: String?) -> NoteMentionOwner {
        NoteMentionOwner(profileId: id, provider: provider, key: key, name: "Account \(id)")
    }

    // MARK: The format

    func test_should_readAccInAnyOrder_andMentionsWithoutItAsBefore() throws {
        let any = try mention("[@Andromeda](yoin:track/subsonic:tr-1?acc=\(there)&al=Titanic%20Rising&a=Weyes%20Blood)")
        XCTAssertEqual(any.account, there)
        XCTAssertEqual(any.artist, "Weyes Blood")
        XCTAssertEqual(any.album, "Titanic Rising")
        XCTAssertNil(try mention("[@Andromeda](yoin:track/subsonic:tr-1?a=Weyes%20Blood&acc=)").account, "blank is none")
        let old = try mention("[@Andromeda](yoin:track/subsonic:tr-1?a=Weyes%20Blood&al=Titanic%20Rising)")
        XCTAssertNil(old.account)
        XCTAssertEqual(old.link, "yoin:track/subsonic:tr-1?a=Weyes%20Blood&al=Titanic%20Rising")
        let written = YoinNoteEditor.shared.mentionInAccount(kind: .track, provider: "subsonic", id: "tr-1",
                                                             title: "Andromeda", artist: "Weyes Blood",
                                                             album: "Titanic Rising", account: there)
        XCTAssertEqual(written?.link, "yoin:track/subsonic:tr-1?a=Weyes%20Blood&al=Titanic%20Rising&acc=\(there)",
                       "acc is written last")
    }

    // MARK: The account key

    func test_should_keyAnAccountAsAndroidsAccountKeysDoes() throws {
        let p = Profile(id: "p1", service: .subsonic, baseUrl: "https://Music.Example.com/navidrome/", username: " Alice ",
                        createdAt: 1)
        let fingerprint = try XCTUnwrap(Profile.identity(baseUrl: p.baseUrl!, username: p.username!))
        XCTAssertEqual(fingerprint, "subsonic:v1:music.example.com/navidrome\u{1F}alice")
        let hex = SHA256.hash(data: Data(fingerprint.utf8)).map { String(format: "%02x", $0) }.joined()
        XCTAssertEqual(MentionAccountKeys.key(of: p, bindings: []), "s-" + hex.prefix(24))
        XCTAssertEqual(MentionAccountKeys.key(of: p, bindings: []), HandoffAccounts.key(of: p))
        // A binding that syncs names the account by its sync id; one that doesn't sync isn't trusted.
        let syncing = SyncAccountRow(localProfileId: "p1", provider: "subsonic", displayName: "alice",
                                     status: SyncAccountStatusSyncing.shared, syncProfileId: "bound-1")
        XCTAssertEqual(MentionAccountKeys.key(of: p, bindings: [syncing]), "bound-1")
        let paused = SyncAccountRow(localProfileId: "p1", provider: "subsonic", displayName: "alice",
                                    status: SyncAccountStatusNeedsIdentity.shared, syncProfileId: "bound-1")
        XCTAssertEqual(MentionAccountKeys.key(of: p, bindings: [paused]), "s-" + hex.prefix(24))
        // Spotify and Apple Music not syncing: no key (their ids are the service's own).
        XCTAssertNil(MentionAccountKeys.key(of: Profile(id: "sp", service: .spotify, createdAt: 1, spotifyUserId: "u"),
                                            bindings: []))
        XCTAssertNil(MentionAccountKeys.key(of: Profile(id: "am", service: .appleMusic, createdAt: 1), bindings: []))
        let spotifySyncing = SyncAccountRow(localProfileId: "sp", provider: "spotify", displayName: "u",
                                            status: SyncAccountStatusSyncing.shared, syncProfileId: "bound-sp")
        XCTAssertEqual(MentionAccountKeys.key(of: Profile(id: "sp", service: .spotify, createdAt: 1),
                                              bindings: [spotifySyncing]), "bound-sp")
    }

    // MARK: Resolution

    func test_should_resolveHere_when_theIdFitsTheAccountInUse() throws {
        let m = mentions(key: here)
        // Written before acc, by this account, or by an account this one can't tell apart: its id is the item.
        XCTAssertEqual(m.resolution(try mention("[@A](yoin:track/subsonic:tr-1)")), .here("tr-1"))
        XCTAssertEqual(m.resolution(try mention("[@A](yoin:track/subsonic:tr-1?acc=\(here))")), .here("tr-1"))
        XCTAssertEqual(mentions(key: nil).resolution(try mention("[@A](yoin:track/subsonic:tr-1?acc=\(there))")),
                       .here("tr-1"), "this account's key isn't known")
        // A Spotify id, or an Apple Music catalogue id, is the same item on every account of the service.
        XCTAssertEqual(mentions(provider: "spotify", key: "bound-a")
            .resolution(try mention("[@A](yoin:album/spotify:sp1?acc=bound-b)")), .here("sp1"))
        XCTAssertEqual(mentions(provider: "applemusic", key: "bound-a")
            .resolution(try mention("[@A](yoin:album/applemusic:1440?acc=bound-b)")), .here("1440"))
        XCTAssertNotEqual(mentions(provider: "applemusic", key: "bound-a")
            .resolution(try mention("[@A](yoin:album/applemusic:l.abc?acc=bound-b)")), .here("l.abc"),
                          "an Apple Music library id is the listener's own")
    }

    func test_should_openAnotherAccountsMention_afterTheOneOffSwitchNotice() async throws {
        let theirs = other("p-there", key: there)
        var seen = false
        let gate = AccountSwitchGate(seen: { seen }, markSeen: { seen = true })
        var switchedTo: [NoteMentionOwner] = []
        var opened: [NoteMentionTarget] = []
        let m = mentions(key: here, others: [other("p-else", key: "s-000000000000000000000000"), theirs], gate: gate,
                         switched: { switchedTo.append($0) }, navigate: { opened.append($0) })
        let text = "[@Andromeda](yoin:track/subsonic:tr-1?a=Weyes%20Blood&acc=\(there))"
        let andromeda = try mention(text)
        let resolved = try await settled(m, andromeda)
        XCTAssertEqual(resolved, .elsewhere(theirs))
        XCTAssertNil(m.resolvedId(andromeda), "not this account's item")
        let link = try XCTUnwrap(URL(string: andromeda.link))
        XCTAssertEqual(m.draw(andromeda, links: true), .linked(link), "tappable")

        // The first time, the notice asks; confirmed, the switch, then the song's album as a mention opens it.
        XCTAssertTrue(m.take(link, in: text, anchor: "note-1"))
        XCTAssertEqual(gate.pending?.anchor, "note-1")
        XCTAssertEqual(gate.pending?.account, "Account p-there")
        XCTAssertEqual(gate.pending?.subject, "Andromeda")
        XCTAssertTrue(switchedTo.isEmpty, "nothing switches before it is confirmed")
        gate.confirm()
        for _ in 0..<100 where opened.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(switchedTo, [theirs])
        XCTAssertEqual(opened, [.track(provider: "subsonic", id: "tr-1", title: "Andromeda", artist: "Weyes Blood")])
        XCTAssertTrue(seen, "asked once: the next switch goes straight through")
    }

    func test_should_preferANameMatchHere_overAnotherAccount() async throws {
        let names = [NoteMentionName(id: "s-9", title: "Andromeda", artist: "Weyes Blood", album: "Titanic Rising")]
        let m = mentions(key: here, names: names, others: [other("p-there", key: there)])
        let andromeda = try mention("[@Andromeda](yoin:track/subsonic:tr-1?a=Weyes%20Blood&al=Titanic%20Rising&acc=\(there))")
        let resolved = try await settled(m, andromeda)
        XCTAssertEqual(resolved, .here("s-9"))
    }

    func test_should_findTheOwner_forAGlobalIdWithoutAcc_butNotASubsonicOne() async throws {
        let spotify = other("p-sp", provider: "spotify", key: nil)
        let subsonic = other("p-sub", key: there)
        let m = mentions(provider: "applemusic", key: nil, others: [subsonic, spotify])
        // A Spotify id means the same on any Spotify account: the first one on the device.
        let charm = try await settled(m, try mention("[@Charm](yoin:album/spotify:sp1?a=Clairo)"))
        XCTAssertEqual(charm, .elsewhere(spotify))
        // A Subsonic id with no acc could be any server's: nothing to open.
        let n = mentions(provider: "applemusic", key: nil, others: [subsonic, spotify])
        let unnamed = try mention("[@Charm](yoin:album/subsonic:al-1?a=Clairo)")
        let anyServer = try await settled(n, unnamed)
        XCTAssertEqual(anyServer, .unresolved)
        XCTAssertEqual(n.draw(unnamed, links: true), .plain)
    }

    func test_should_drawPlain_when_noAccountHereOwnsTheMention() async throws {
        var opened: [NoteMentionTarget] = []
        let m = mentions(key: here, others: [other("p-other", key: "s-111111111111111111111111")],
                         navigate: { opened.append($0) })
        let text = "[@Andromeda](yoin:track/subsonic:tr-1?acc=\(there))"
        let andromeda = try mention(text)
        let resolved = try await settled(m, andromeda)
        XCTAssertEqual(resolved, .unresolved)
        XCTAssertEqual(m.draw(andromeda, links: true), .plain)
        XCTAssertTrue(m.take(try XCTUnwrap(URL(string: andromeda.link)), in: text))
        XCTAssertTrue(opened.isEmpty)
        XCTAssertNil(m.gate.pending)
    }
}
