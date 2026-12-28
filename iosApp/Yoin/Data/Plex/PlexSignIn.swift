import AuthenticationServices
import Foundation
import Observation
import UIKit
import YoinShared

/// Plex's own sign-in page, shown over the app. Tests use a fake.
@MainActor
protocol PlexSignInPage: AnyObject {
    /// True when the page sent the user back to Yoin, false when it was closed.
    func open(_ url: URL) async -> Bool
    /// Takes the page away; `open` then ends too.
    func close()
}

/// Signing in to Plex (Android `PlexSignIn`): a PIN, Plex's page, then the server and its music library, each asked about
/// only when there is more than one. plex.tv says when the user is done; the page's return only makes Yoin look at once.
///
/// [existing]: the account being signed in to again. It must stay the same Plex user on the same server, or the ratings
/// and notes kept for one account would become another's; its library is kept while it is there.
@MainActor
@Observable
final class PlexSignIn {
    enum State: Equatable {
        case idle
        /// Asking plex.tv for the page.
        case opening
        case inBrowser
        case connecting
        case pickServer([Server], problem: Problem?)
        /// [otherServers]: there are more to go back to.
        case pickLibrary([Library], otherServers: Bool)
        case failed(Problem)
        /// Saved: the account is in the list.
        case done
    }

    struct Server: Equatable, Identifiable {
        var id: String
        var name: String
        var owned: Bool
    }

    struct Library: Equatable, Identifiable {
        var id: String
        var title: String
    }

    enum Problem: Equatable {
        case plex(PlexError)
        case expired, otherAccount, noServer
        case serverGone(String)
        case noMusic(String)
        case notSaved(String)

        var text: String {
            switch self {
            case .plex(let e): e.localizedDescription
            case .expired: String(localized: "The sign-in timed out. Try again.")
            case .otherAccount: String(localized: "This is a different Plex account. Add it as a new account.")
            case .noServer: String(localized: "This Plex account has no server")
            case .serverGone(let name): String(localized: "\(name) is no longer on this Plex account")
            case .noMusic(let name): String(localized: "\(name) has no music library")
            case .notSaved(let why): why
            }
        }
    }

    /// Where Plex's page sends the browser when the user is done, and where that page sends it on. Plex takes only a web
    /// address; given an app's own it opens its home page and never signs in. Neither carries anything.
    nonisolated static let returnPage = "https://yoin.gojyuplus.com/plex"
    nonisolated static let callback = "yoin://auth/plex/callback"

    private(set) var state: State = .idle {
        didSet { asking = Question.next(asking, state: state) }
    }

    /// The choice the user is being asked to make, for text beside the lists.
    private(set) var asking: Question?

    enum Question: Equatable {
        case server, library

        /// The question once the sign-in is at [state]. It stays while the answer is looked up, so text that follows it
        /// doesn't flick back between the two questions.
        static func next(_ current: Question?, state: State) -> Question? {
            switch state {
            case .pickServer: .server
            case .pickLibrary: .library
            case .opening, .inBrowser, .connecting: current
            case .idle, .failed, .done: nil
            }
        }
    }

    /// A step that shows its own list, not the sign-in button.
    var isPicking: Bool {
        switch state {
        case .pickServer, .pickLibrary: true
        default: false
        }
    }

    var isBusy: Bool { state == .opening || state == .inBrowser || state == .connecting }

    @ObservationIgnored private let clients: PlexSession.Clients
    @ObservationIgnored private let page: PlexSignInPage
    @ObservationIgnored private let poll: Duration
    @ObservationIgnored private let existing: () -> PlexCredentials?
    /// Creates or updates the account; the error to show, or nil.
    @ObservationIgnored private let save: (PlexCredentials) -> String?
    @ObservationIgnored private var job: Task<Void, Never>?
    @ObservationIgnored private var account: Account?
    @ObservationIgnored private var server: PlexServer?

    private struct Account {
        var token: PlexToken
        var user: PlexUser
        var servers: [PlexServer]
        var listed: [Server] { servers.map { Server(id: $0.id, name: $0.name, owned: $0.owned) } }
    }

    init(clients: PlexSession.Clients, page: PlexSignInPage, poll: Duration = .seconds(1),
         existing: @escaping () -> PlexCredentials? = { nil }, save: @escaping (PlexCredentials) -> String?) {
        self.clients = clients
        self.page = page
        self.poll = poll
        self.existing = existing
        self.save = save
    }

    func start() {
        launch(.opening) { [self] in
            let account = clients.account()
            defer { account.close() }
            let pin = try await PlexError.wrapping { try await account.createPin() }
            try Task.checkCancellation()
            guard let url = URL(string: account.authUrl(pin: pin, forwardUrl: Self.returnPage)) else {
                throw PlexError(kind: .parse)
            }
            state = .inBrowser
            guard let token = try await token(account, pin, url) else {
                forget()
                state = .idle
                return
            }
            try await signedIn(token)
        }
    }

    func cancel() {
        job?.cancel()
        page.close()
        forget()
        state = .idle
    }

    func pickServer(_ id: String) {
        guard let account, let server = account.servers.first(where: { $0.id == id }) else { return }
        launch(.connecting) { [self] in
            do {
                try await connect(account, server)
            } catch let error as PlexError {
                try Task.checkCancellation()
                // Off, out of reach or refusing: another may not be, and the sign-in still holds.
                state = .pickServer(account.listed, problem: .plex(error))
            }
        }
    }

    /// From one server's libraries back to the servers.
    func otherServers() {
        guard let account, case .pickLibrary(_, true) = state else { return }
        state = .pickServer(account.listed, problem: nil)
    }

    func pickLibrary(_ id: String) {
        guard case .pickLibrary(let libraries, _) = state, let library = libraries.first(where: { $0.id == id }) else { return }
        finish(library)
    }

    // MARK: Steps

    private func launch(_ first: State, _ steps: @escaping @MainActor () async throws -> Void) {
        job?.cancel()
        page.close()
        state = first
        job = Task {
            do {
                try await steps()
            } catch {
                guard !Task.isCancelled, !(error is CancellationError) else { return }
                let plex = PlexError(error) ?? PlexError(kind: .network)
                fail(plex.kind == .signInExpired ? .expired : .plex(plex))
            }
        }
    }

    /// The account's token once plex.tv has it, whichever comes first of the page's return and a look at the PIN; nil when
    /// the page was closed without signing in.
    private func token(_ account: PlexAccountClient, _ pin: PlexPin, _ url: URL) async throws -> PlexToken? {
        var ended = false
        var sentBack = false
        let open = Task {
            let back = await page.open(url)
            (ended, sentBack) = (true, back)
        }
        defer {
            // Cancelled, its page is closed already, and the one open now may be the next sign-in's.
            if !Task.isCancelled { page.close() }
            open.cancel()
        }
        let deadline = ContinuousClock.now + .seconds(Int(pin.expiresInSec))
        /// Looks left once the page is gone: the answer can be a moment behind it.
        var left = 10
        while true {
            let closed = ended
            do {
                if let token = try await PlexError.wrapping({ try await account.checkPin(pin: pin) }) { return token }
            } catch let error as PlexError where error.isTransient {
                // The user may be in another app for a code, with Yoin off the network.
            }
            try Task.checkCancellation()
            if closed {
                if !sentBack { return nil }
                left -= 1
                if left == 0 { throw PlexError(kind: .signInExpired) }
            }
            if ContinuousClock.now >= deadline { throw PlexError(kind: .signInExpired) }
            // The page's end cuts the wait short.
            let next = ContinuousClock.now + poll
            while ContinuousClock.now < next, ended == closed { try await Task.sleep(for: min(poll, .milliseconds(50))) }
        }
    }

    private func signedIn(_ token: PlexToken) async throws {
        state = .connecting
        let plexTv = clients.account()
        defer { plexTv.close() }
        let account = Account(token: token, user: try await PlexError.wrapping { try await plexTv.user(token: token) },
                              servers: try await PlexError.wrapping { try await plexTv.servers(token: token) })
        try Task.checkCancellation()
        self.account = account
        if let known = existing() {
            if known.userId != account.user.uuid { return fail(.otherAccount) }
            guard let server = account.servers.first(where: { $0.id == known.server.id }) else {
                return fail(.serverGone(known.server.name))
            }
            return try await connect(account, server, keeping: known.libraryId)
        }
        switch account.servers.count {
        case 0: fail(.noServer)
        case 1: try await connect(account, account.servers[0])
        default: state = .pickServer(account.listed, problem: nil)
        }
    }

    private func connect(_ account: Account, _ server: PlexServer, keeping: String? = nil) async throws {
        let connector = clients.connector()
        defer { connector.close() }
        let connection = try await PlexError.wrapping { try await connector.connect(server: server) }
        try Task.checkCancellation()
        let client = clients.client(server, connection)
        defer { client.close() }
        let libraries = try await PlexError.wrapping { try await client.libraries() }.map { Library(id: $0.id, title: $0.title) }
        try Task.checkCancellation()
        self.server = server
        let another = account.servers.count > 1 && keeping == nil
        if let kept = libraries.first(where: { $0.id == keeping }) ?? (libraries.count == 1 ? libraries[0] : nil) {
            finish(kept)
        } else if !libraries.isEmpty {
            state = .pickLibrary(libraries, otherServers: another)
        } else if another {
            // Another server may have the music.
            state = .pickServer(account.listed, problem: .noMusic(server.name))
        } else {
            fail(.noMusic(server.name))
        }
    }

    private func finish(_ library: Library) {
        guard let account, let server else { return }
        let named = [account.user.title, account.user.username].compactMap { $0 }
            .first { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        let failure = save(PlexCredentials(accountToken: account.token.value, userId: account.user.uuid, userName: named,
                                           server: .init(server), libraryId: library.id, libraryTitle: library.title))
        if let failure { return fail(.notSaved(failure)) }
        forget()
        state = .done
    }

    private func fail(_ problem: Problem) {
        forget()
        state = .failed(problem)
    }

    private func forget() {
        account = nil
        server = nil
    }
}

extension PlexSignIn {
    /// The app's own: into [profileId]'s account, or a new one.
    convenience init(profiles: ProfileManager, profileId: String?, activate: @escaping () -> Bool) {
        self.init(clients: profiles.plexSessions.clients, page: SystemPlexPage.launched,
                  existing: { profileId.flatMap(profiles.store.plex) },
                  save: { profiles.connectPlex($0, activate: activate()) })
    }
}

/// ASWebAuthenticationSession over the app's key window, with Safari's own sign-ins.
@MainActor
final class SystemPlexPage: NSObject, PlexSignInPage {
    private var session: ASWebAuthenticationSession?
    private var answer: CheckedContinuation<Bool, Never>?
    /// How many pages were opened: which one an answer is from.
    private var opened = 0

    func open(_ url: URL) async -> Bool {
        await withCheckedContinuation { continuation in
            answer = continuation
            opened += 1
            let mine = opened
            let s = ASWebAuthenticationSession(url: url, callback: .customScheme("yoin")) { callback, _ in
                Task { @MainActor [weak self] in
                    // A page taken away says so late, when the next one may be open.
                    guard let self, mine == opened else { return }
                    finish(callback?.absoluteString.hasPrefix(PlexSignIn.callback) == true)
                }
            }
            s.presentationContextProvider = self
            session = s
            if !s.start() { finish(false) }
        }
    }

    func close() {
        session?.cancel()
        finish(false)
    }

    private func finish(_ sentBack: Bool) {
        session = nil
        answer?.resume(returning: sentBack)
        answer = nil
    }
}

extension SystemPlexPage: ASWebAuthenticationPresentationContextProviding {
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let windows = scenes.flatMap(\.windows)
        if let key = windows.first(where: \.isKeyWindow) ?? windows.first { return key }
        // Sign-in starts from a tap, so a scene is always there.
        guard let scene = scenes.first else { preconditionFailure("Plex sign-in without a window scene") }
        return UIWindow(windowScene: scene)
    }
}

extension SystemPlexPage {
    /// With `-plexFake YES` the made-up account needs no page.
    static var launched: PlexSignInPage {
        #if DEBUG
        if PlexFake.launched != nil { return PlexFakePage() }
        #endif
        return SystemPlexPage()
    }
}

#if DEBUG
/// Stands in for Plex's page: sends the user back after a moment, or stays open (`-plexFakePageStays YES`).
@MainActor
final class PlexFakePage: PlexSignInPage {
    func open(_ url: URL) async -> Bool {
        try? await Task.sleep(for: UserDefaults.standard.bool(forKey: "plexFakePageStays") ? .seconds(3600) : .milliseconds(400))
        return !Task.isCancelled
    }

    func close() {}
}
#endif
