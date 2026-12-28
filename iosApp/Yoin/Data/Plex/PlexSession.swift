import Foundation
import YoinShared

// "Safe to call from any thread, any number of calls at once" (PlexClient.kt).
extension PlexClient: @retroactive @unchecked Sendable {}

/// One Plex account's way to its server, shared by its library reads, the player and the covers: which address answers
/// now, and the token that opens it (Android `PlexSession`).
///
/// - The server is looked for when first needed, once for everyone waiting, and again after `reconnect` (the network
///   changed) or a lost connection. Where no address answers, plex.tv is asked for the current ones.
/// - A 401 means the server's token may have changed: plex.tv's list is read again before anyone bothers the user. Only
///   when plex.tv turns the account down or no longer lists the server is the sign-in over (`onSignedOut`). A server
///   that refuses the very token plex.tv gives for it (one just restarted, without internet) is waited for: signing in
///   again would bring the same token.
@MainActor
final class PlexSession {
    /// The shared clients, one engine for the app.
    struct Clients {
        var account: () -> PlexAccountClient
        var connector: () -> PlexConnector
        var client: (PlexServer, PlexConnection) -> PlexClient

        init(_ clients: PlexClients) {
            account = { clients.account() }
            connector = { clients.connector() }
            client = { clients.client(server: $0, connection: $1) }
        }
    }

    private struct Failure {
        var error: PlexError
        var until: Date
    }

    let profileId: String
    private(set) var credentials: PlexCredentials

    private let clients: Clients
    private let connector: PlexConnector
    private let clock: () -> Date
    /// The server's token or addresses changed: keep these.
    private let onRenewed: (PlexCredentials) -> Void
    private let onSignedOut: () -> Void

    private var client: PlexClient?
    /// When a better address than [client]'s was last looked for.
    private var lookedAt = Date.distantPast
    private var attempt: Task<PlexClient, Error>?
    private var failure: Failure?
    /// Moves on with every `reconnect`: an address found before the network changed is looked for again.
    private var generation = 0
    private var closed = false
    private var renewing: Task<Bool, Error>?
    /// What a refusal means while plex.tv says the token is right: a screen of covers must not each ask it anew.
    private var refusal: Failure?

    static let failedFor: TimeInterval = 5
    static let lookAgain: TimeInterval = 5 * 60
    static let tokenGood: TimeInterval = 30

    init(profileId: String, credentials: PlexCredentials, clients: Clients, connector: PlexConnector,
         clock: @escaping () -> Date = Date.init, onRenewed: @escaping (PlexCredentials) -> Void,
         onSignedOut: @escaping () -> Void) {
        self.profileId = profileId
        self.credentials = credentials
        self.clients = clients
        self.connector = connector
        self.clock = clock
        self.onRenewed = onRenewed
        self.onSignedOut = onSignedOut
    }

    /// How the server is reached just now; nil until something was asked.
    var connection: PlexConnection? { client?.connection }

    /// The server at the address that answers now.
    func open() async throws -> PlexClient {
        if credentials.revoked { throw Self.signedOut }
        if let client {
            lookForBetter(client)
            return client
        }
        // A screen of covers must not each spend the timeouts anew.
        if let failure, failure.until > clock() { throw failure.error }
        if attempt == nil { attempt = Task { try await search() } }
        let found = try await attempt!.value
        try Task.checkCancellation()
        return found
    }

    /// [body] with a working client, tried a second time after a renewed token or a lost connection. [repeatable] false
    /// for a request that may have arrived although its answer didn't, and must not count twice.
    func call<T>(repeatable: Bool = true, _ body: @MainActor (PlexClient) async throws -> T) async throws -> T {
        let used = try await open()
        do {
            return try await PlexError.wrapping { try await body(used) }
        } catch let error as PlexError {
            try Task.checkCancellation()
            guard try await recover(used, error), repeatable || error.isAuthFailure else { throw error }
            let again = try await open()
            // The same address already took its time once.
            if error.kind == .timeout, again.connection == used.connection { throw error }
            return try await PlexError.wrapping { try await body(again) }
        }
    }

    /// After [error] from [used]: true when asking `open` again may go better. Throws when the sign-in is over, or when
    /// the token is still good and only this request was refused.
    func recover(_ used: PlexClient, _ error: PlexError) async throws -> Bool {
        switch error.kind {
        case .unauthorized:
            return try await renew(used)
        case .network, .timeout:
            if client === used { client = nil }
            return true
        default:
            return false
        }
    }

    /// The network changed: the next request looks for the best address again. Songs already streaming go on.
    func reconnect() {
        generation += 1
        client = nil
        failure = nil
    }

    /// Replaced by another sign-in, or its account deleted: nothing it still learns is kept.
    func close() { closed = true }

    /// Whether [other] is this same sign-in, whatever plex.tv has said about the server since.
    func isFor(_ other: PlexCredentials) -> Bool {
        credentials.accountToken == other.accountToken && credentials.server.id == other.server.id
            && credentials.libraryId == other.libraryId && credentials.revoked == other.revoked
    }

    // MARK: Finding the server

    private func search() async throws -> PlexClient {
        while true {
            let before = generation
            let found: Result<PlexClient, PlexError>
            do {
                found = .success(try await find())
            } catch {
                found = .failure(PlexError(error) ?? PlexError(kind: .network))
            }
            guard generation == before else { continue }
            attempt = nil
            lookedAt = clock()
            switch found {
            case .success(let c):
                client = c
                failure = nil
                return c
            case .failure(let e):
                failure = Failure(error: e, until: clock().addingTimeInterval(Self.failedFor))
                throw e
            }
        }
    }

    /// The relay nearly always answers, and the internet may too while home wakes up: from there, now and then, the way
    /// home is tried again beside the requests, which go on as they are.
    private func lookForBetter(_ now: PlexClient) {
        guard now.connection.kind != .local, clock().timeIntervalSince(lookedAt) >= Self.lookAgain else { return }
        lookedAt = clock()
        Task {
            guard let best = try? await connector.connect(server: credentials.server.shared),
                  best.kind.ordinal < now.connection.kind.ordinal, client === now else { return }
            client = clients.client(now.server, best)
        }
    }

    private func find() async throws -> PlexClient {
        let known = credentials.server.shared
        let connection: PlexConnection
        do {
            connection = try await PlexError.wrapping { try await connector.connect(server: known) }
        } catch let error as PlexError where error.kind == .unreachable || error.kind == .noSecureConnection {
            // The server may have moved since plex.tv last listed it.
            guard let listed = try await readServer(), listed.connections != known.connections else { throw error }
            connection = try await PlexError.wrapping { try await connector.connect(server: listed) }
        }
        return clients.client(credentials.server.shared, connection)
    }

    // MARK: A refused token

    /// One at a time; the others wait for its answer.
    private func renew(_ used: PlexClient) async throws -> Bool {
        while let running = renewing { _ = try? await running.value }
        // Someone else's 401 already brought a new token.
        if credentials.server.accessToken != used.server.accessToken.value {
            forgetOldToken()
            return true
        }
        if credentials.revoked { throw Self.signedOut }
        if let refusal, refusal.until > clock() { throw refusal.error }
        // Cleared by the task itself: those waiting for it may go on before this call does.
        let task = Task {
            defer { renewing = nil }
            return try await askForToken(used)
        }
        renewing = task
        return try await task.value
    }

    private func askForToken(_ used: PlexClient) async throws -> Bool {
        guard let listed = try await readServer() else { return false }
        if listed.accessToken == used.server.accessToken {
            let error = try await opensNothing(used)
                ? PlexError(kind: .http, message: "The Plex server lets nobody in just now", httpStatus: 401)
                : PlexError(kind: .forbidden, message: "The Plex server refused this one request", httpStatus: 401)
            refusal = Failure(error: error, until: clock().addingTimeInterval(Self.tokenGood))
            throw error
        }
        forgetOldToken()
        return true
    }

    /// The client may be a newer one than the refused one, made with the same old token after the network changed.
    private func forgetOldToken() {
        if client?.server.accessToken.value != credentials.server.accessToken { client = nil }
    }

    /// Whether [used]'s token is refused for the libraries too, which any account on the server may read.
    private func opensNothing(_ used: PlexClient) async throws -> Bool {
        do {
            _ = try await PlexError.wrapping { try await used.libraries() }
            return false
        } catch let error as PlexError where error.isAuthFailure {
            return true
        }
    }

    /// The server as plex.tv lists it now, kept; nil when plex.tv can't say.
    private func readServer() async throws -> PlexServer? {
        let account = clients.account()
        defer { account.close() }
        let servers: [PlexServer]
        do {
            servers = try await PlexError.wrapping {
                try await account.servers(token: PlexToken(value: credentials.accountToken))
            }
        } catch let error as PlexError {
            if error.isAuthFailure { throw endSignIn() }
            return nil
        }
        // No server at all is more often plex.tv's bad moment than the last one taken away.
        if servers.isEmpty { return nil }
        guard let listed = servers.first(where: { $0.id == credentials.server.id }) else { throw endSignIn() }
        let renewed = PlexCredentials.Server(listed)
        if renewed != credentials.server {
            credentials.server = renewed
            if !closed { onRenewed(credentials) }
        }
        return listed
    }

    private func endSignIn() -> PlexError {
        credentials.revoked = true
        if !closed { onSignedOut() }
        return Self.signedOut
    }

    private static var signedOut: PlexError {
        PlexError(kind: .unauthorized, message: "The Plex sign-in is over", httpStatus: 401)
    }
}

/// The Plex accounts' `PlexSession`s, one per profile for as long as the app runs. The player and the covers know a song
/// or picture only by its `PlexUrls` address and find the account here.
@MainActor
final class PlexSessions {
    static let shared = PlexSessions()

    let clients: PlexSession.Clients
    let net: PlexNet
    private var sessions: [String: PlexSession] = [:]
    private lazy var connector = clients.connector()
    private let clock: () -> Date

    /// A profile's stored credentials; nil when it isn't a Plex account or they can't be read (`ProfileManager` sets these).
    var credentialsOf: (String) -> PlexCredentials? = { _ in nil }
    var onRenewed: (String, PlexCredentials) -> Void = { _, _ in }
    var onSignedOut: (String) -> Void = { _ in }

    init(net: PlexNet = .shared, identity: PlexIdentity? = nil, clock: @escaping () -> Date = Date.init) {
        self.net = net
        self.clock = clock
        clients = .init(PlexClients(identity: identity ?? .yoin, reach: net))
    }

    /// [profileId]'s session, signed in as [credentials]: the one already there unless the sign-in is another.
    func open(_ profileId: String, _ credentials: PlexCredentials) -> PlexSession {
        if let known = sessions[profileId] {
            if known.isFor(credentials) { return known }
            known.close()
        }
        let made = PlexSession(profileId: profileId, credentials: credentials, clients: clients, connector: connector,
                               clock: clock,
                               onRenewed: { [weak self] in self?.onRenewed(profileId, $0) },
                               onSignedOut: { [weak self] in self?.onSignedOut(profileId) })
        sessions[profileId] = made
        return made
    }

    func of(_ profileId: String) -> PlexSession? {
        if let known = sessions[profileId] { return known }
        return credentialsOf(profileId).map { open(profileId, $0) }
    }

    /// The account is gone.
    func close(_ profileId: String) { sessions.removeValue(forKey: profileId)?.close() }

    func networkChanged() { sessions.values.forEach { $0.reconnect() } }
}
