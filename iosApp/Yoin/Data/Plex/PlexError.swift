import Foundation
import YoinShared

/// A failed Plex call in Swift's own terms (Kotlin's `PlexException`). [message] never holds a token.
struct PlexError: LocalizedError, Equatable, Sendable {
    enum Kind: Equatable, Sendable {
        case unauthorized, forbidden, notFound, maintenance, rateLimited, http, timeout, network, parse
        case noSecureConnection, unreachable, signInExpired, playbackRefused, wrongServer
    }

    var kind: Kind
    var message: String
    var httpStatus: Int?

    /// The sign-in or the server's token isn't taken; anything else says nothing about it.
    var isAuthFailure: Bool { kind == .unauthorized }

    /// The item is why: gone, another server's or not allowed. The same request for another item may go well.
    var isAboutTheItem: Bool { kind == .notFound || kind == .wrongServer || kind == .forbidden }

    /// Worth asking again unchanged.
    var isTransient: Bool {
        switch kind {
        case .maintenance, .rateLimited, .timeout, .network: true
        case .http: (httpStatus ?? 0) >= 500
        default: false
        }
    }

    var errorDescription: String? {
        switch kind {
        case .unauthorized: String(localized: "Sign in again")
        case .unreachable, .noSecureConnection, .timeout, .network: String(localized: "Couldn't reach the server")
        case .maintenance: String(localized: "The Plex server is starting up")
        case .forbidden, .playbackRefused: String(localized: "The Plex server refused this")
        case .notFound, .wrongServer: String(localized: "Not on the Plex server any more")
        case .rateLimited, .http, .parse, .signInExpired: String(localized: "The Plex server had a problem")
        }
    }

    /// Nil for a cancellation and for anything that isn't Plex's.
    init?(_ error: Error) {
        if let own = error as? PlexError { self = own; return }
        guard let e = (error as NSError).kotlinException as? PlexException else { return nil }
        self.init(kind: Self.kind(e.kind), message: PlexSecrets.shared.redact(text: e.message ?? ""),
                  httpStatus: e.httpStatus.map { Int($0.int32Value) })
    }

    init(kind: Kind, message: String = "", httpStatus: Int? = nil) {
        self.kind = kind
        self.message = message
        self.httpStatus = httpStatus
    }

    private static func kind(_ k: PlexErrorKind) -> Kind {
        switch k {
        case .unauthorized: .unauthorized
        case .forbidden, .insecureAddress: .forbidden
        case .notFound: .notFound
        case .maintenance: .maintenance
        case .rateLimited: .rateLimited
        case .timeout: .timeout
        case .network: .network
        case .parse: .parse
        case .noSecureConnection: .noSecureConnection
        case .unreachable: .unreachable
        case .signInExpired: .signInExpired
        case .playbackRefused: .playbackRefused
        case .wrongServer: .wrongServer
        default: .http
        }
    }

    /// [body]'s Plex failures as this type; a stopped coroutine as a cancellation.
    @MainActor
    static func wrapping<T>(_ body: @MainActor () async throws -> T) async throws -> T {
        do {
            return try await body()
        } catch {
            if (error as NSError).kotlinException is KotlinCancellationException { throw CancellationError() }
            throw PlexError(error) ?? error
        }
    }
}
