import Foundation
import YoinShared

/// Loads `PlexUrls` covers for every `URLSession.shared` read in the app (covers, Now Playing's picture, the widget's
/// copy): a `URLProtocol` that answers only `*.plex.invalid`, sends the real request with the token in a header, and
/// never lets the real address out. A lost connection or a refused token gets one more try, as other Plex calls do.
final class PlexCoverLoader: URLProtocol, @unchecked Sendable {
    /// Where the accounts are; tests put their own.
    @MainActor static var sessions: () -> PlexSessions = { .shared }

    static func register() { URLProtocol.registerClass(PlexCoverLoader.self) }

    private let lock = NSLock()
    private var work: Task<Void, Never>?

    override class func canInit(with request: URLRequest) -> Bool { PlexUrls.owner(of: request.url) != nil }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url else { return }
        let task = Task { @Sendable [weak self] in
            do {
                let (data, type, status) = try await Self.load(url)
                self?.finish(url, data: data, type: type, status: status)
            } catch {
                guard let self, !Task.isCancelled else { return }
                // Its message could name the address; the code says enough.
                let code = (error as? URLError)?.code ?? .cannotLoadFromNetwork
                self.client?.urlProtocol(self, didFailWithError: URLError(code))
            }
        }
        lock.withLock { work = task }
    }

    override func stopLoading() { lock.withLock { work }?.cancel() }

    private func finish(_ url: URL, data: Data, type: String?, status: Int) {
        guard !Task.isCancelled, let response = HTTPURLResponse(
            url: url, statusCode: status, httpVersion: "HTTP/1.1",
            headerFields: ["Content-Type": type ?? "application/octet-stream", "Content-Length": "\(data.count)"])
        else { return }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    /// The picture's bytes, asked again once after a new address or token.
    @MainActor
    static func load(_ url: URL) async throws -> (Data, String?, Int) {
        guard let owner = PlexUrls.owner(of: url), let picture = PlexUrls.picture(of: url) else { throw URLError(.badURL) }
        guard let session = sessions().of(owner.profileId) else { throw URLError(.userAuthenticationRequired) }
        let net = sessions().net
        let used = try await session.open()
        // A profile signed in to another server since: its old pictures are gone.
        guard used.server.id == owner.serverId else { throw URLError(.resourceUnavailable) }
        do {
            let first = try await send(picture, used, net)
            guard first.2 == 401 else { return first }
            _ = try await session.recover(used, PlexError(kind: .unauthorized, httpStatus: 401))
        } catch let error as URLError where error.code != .cancelled {
            _ = try await session.recover(used, PlexError(kind: .network))
            let again = try await session.open()
            if again.connection == used.connection { throw error }
            return try await send(picture, again, net)
        }
        return try await send(picture, try await session.open(), net)
    }

    private static func send(_ picture: PlexUrls.Picture, _ client: PlexClient, _ net: PlexNet) async throws -> (Data, String?, Int) {
        let size = picture.sizePx.map { KotlinInt(int: Int32($0)) }
        guard let address = client.artwork(coverArtId: picture.path, sizePx: size),
              let request = net.request(address) else { throw URLError(.badURL) }
        let (data, response) = try await net.session.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        return (data, http.mimeType, http.statusCode)
    }
}
