import XCTest
@testable import Yoin

/// Reading a public (catalog) Apple Music playlist's songs (Android `AppleMusicPublicPlaylistsTest`): Apple
/// answers 500/504 when they are asked for with their albums and artists together.
@MainActor
final class AppleMusicPublicPlaylistsTests: XCTestCase {
    private struct Refused: HTTPStatusError { let httpStatus: Int }
    private struct Request: Equatable {
        var path: String
        var include: String?
    }

    private var requests: [Request] = []
    /// Answers by path; an `include` is refused with [refusal] first, when it is set.
    private var routes: [String: AppleMusicJSON.Object] = [:]
    private var refusal: (any Error)?

    override func setUp() async throws {
        requests = []
        routes = [:]
        refusal = nil
    }

    private func source() -> AppleMusicSource {
        AppleMusicSource(storefront: "jp") { path, query in
            self.requests.append(Request(path: path, include: query["include"]))
            if query["include"] != nil, let refusal = self.refusal { throw refusal }
            guard let answer = self.routes[path] else { throw Refused(httpStatus: 404) }
            return answer
        }
    }

    private func song(_ id: String, artist: String? = nil) -> AppleMusicJSON.Object {
        var r: AppleMusicJSON.Object = ["id": id, "type": "songs", "attributes": [
            "name": "Song \(id)", "url": "https://music.apple.com/jp/album/a-b/678?i=\(id)"]]
        if let artist { r["relationships"] = ["artists": ["data": [["id": artist, "type": "artists"]]]] }
        return r
    }

    private func songs(_ read: AMPlaylistRead?) -> [AMSong] {
        (read?.entries ?? []).compactMap { if case let .song(s) = $0 { s } else { nil } }
    }

    private func playlist(_ id: String, kind: String = "catalog/jp", type: String = "playlists") -> String {
        let path = "/v1/\(kind)/playlists/\(id)"
        routes[path] = ["data": [["id": id, "type": type, "attributes": ["name": "City"]]]]
        return path + "/tracks"
    }

    func test_should_neverAskForAlbums_andTakeThemFromTheSongsURL_when_readingTheSongs() async throws {
        let tracks = playlist("pl.city")
        routes[tracks] = ["data": [song("9", artist: "55")], "next": tracks + "?offset=100"]
        routes[tracks + "?offset=100"] = ["data": [song("10", artist: "55")]]

        let read = try await source().playlistForBackup("pl.city")

        XCTAssertEqual(songs(read).map(\.rawId), ["9", "10"])
        XCTAssertEqual(songs(read).map(\.albumId), ["678", "678"])
        XCTAssertEqual(songs(read).map(\.artistId), ["55", "55"])
        XCTAssertEqual(requests.dropFirst().map(\.include), ["artists", "artists"])
    }

    func test_should_readTheBareSongs_when_appleRefusesTheirArtists() async throws {
        let tracks = playlist("pl.city")
        routes[tracks] = ["data": [song("9"), song("10")]]
        // A 504 comes with Apple's error, or without a body that can be read.
        let refusals: [any Error] = [Refused(httpStatus: 500), AppleMusicSource.RequestError(message: "", status: 504)]
        for error in refusals {
            requests = []
            refusal = error
            let read = try await source().playlistForBackup("pl.city")
            XCTAssertEqual(songs(read).map(\.rawId), ["9", "10"])
            XCTAssertEqual(songs(read).map(\.albumId), ["678", "678"])
            XCTAssertEqual(requests.dropFirst().map(\.include), ["artists", nil])
        }
    }

    func test_should_failWithoutAskingAgain_when_theRefusalIsNotTheIncludes() async throws {
        let tracks = playlist("pl.city")
        routes[tracks] = ["data": [song("9")]]
        for status in [401, 403, 429] {
            requests = []
            refusal = Refused(httpStatus: status)
            do {
                _ = try await source().playlistForBackup("pl.city")
                XCTFail("expected \(status) to throw")
            } catch {
                XCTAssertEqual(AppleMusicSource.httpStatus(of: error), status)
            }
            XCTAssertEqual(requests.count, 2)
        }
    }

    func test_should_keepTheirOwnQueries_when_readingALibraryPlaylistOrAPersonalMix() async throws {
        routes[playlist("p.MINE", kind: "me/library", type: "library-playlists")] = ["data": [AppleMusicJSON.Object]()]
        routes[playlist("pl.pm-chill")] = ["data": [song("9")]]

        _ = try await source().playlistForBackup("library:p.MINE")
        XCTAssertEqual(requests.last, Request(path: "/v1/me/library/playlists/p.MINE/tracks", include: "catalog"))
        _ = try await source().playlistForBackup("pl.pm-chill")
        XCTAssertEqual(requests.last, Request(path: "/v1/catalog/jp/playlists/pl.pm-chill/tracks", include: nil))
    }
}
