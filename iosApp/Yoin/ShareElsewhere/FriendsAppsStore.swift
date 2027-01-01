import Foundation
import Observation

/// The music apps the listener's friends use (Android `FriendsAppsStore`; Settings › Smart assist › Magic links &
/// sharing and the landing's "What do your friends listen on?", owner 2026-12-02 for 0.6.4). Share elsewhere puts
/// these first, in the order they were picked. Empty by default. Kept on this device only, not part of cloud sync.
///
/// [promptSeen]: the question was put to the listener (in the landing, or once as a new-feature page after the
/// update), whether they answered or skipped; it is never asked again on its own.
@MainActor
@Observable
final class FriendsAppsStore {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    static let shared = FriendsAppsStore()

    /// Android `friends_music_apps`: the shared `YoinMusicLinkService` names, in the listener's order.
    nonisolated static let appsKey = "openIn.friendsMusicApps"
    /// Android `friends_apps_prompt_seen`.
    nonisolated static let promptSeenKey = "openIn.friendsAppsPromptSeen"

    @ObservationIgnored private let defaults: UserDefaults
    private(set) var friendsApps: [OpenInLink.Service]
    private(set) var promptSeen: Bool

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        // A name this build doesn't know (written by a newer one) is skipped, as Android skips it.
        friendsApps = (defaults.stringArray(forKey: Self.appsKey) ?? []).compactMap(OpenInLink.Service.init(storageName:))
        promptSeen = defaults.bool(forKey: Self.promptSeenKey)
    }

    /// The friends' apps in the listener's order; a repeat keeps its first place.
    func setFriendsApps(_ apps: [OpenInLink.Service]) {
        var seen = Set<OpenInLink.Service>()
        let list = apps.filter { seen.insert($0).inserted }
        defaults.set(list.map(\.storageName), forKey: Self.appsKey)
        friendsApps = list
    }

    func markPromptSeen() {
        guard !promptSeen else { return }
        defaults.set(true, forKey: Self.promptSeenKey)
        promptSeen = true
    }
}

/// The services Share elsewhere offers, in its panel order (Android `ShareElsewhereServices.order`).
enum ShareElsewhereServices {
    static let order: [OpenInLink.Service] = [
        .appleMusic, .spotify, .qqMusic, .netEaseMusic, .deezer, .tidal, .amazonMusic, .qobuz, .lineMusic,
    ]
}

/// The friends' apps first (in the listener's order), then every other service in [rest]'s order; a friend's app
/// not in [rest] (switched off, the item's own service) is left out (Android `orderByFriends`).
func orderByFriends(rest: [OpenInLink.Service], friends: [OpenInLink.Service]) -> [OpenInLink.Service] {
    friends.filter(rest.contains) + rest.filter { !friends.contains($0) }
}

/// Whether the new-feature page asks now: an install that has been through the landing (or skipped it as an
/// existing user), with no friends' apps chosen and the question never put, and no landing on screen (Android
/// `shouldAskFriendsApps`).
@MainActor
func shouldAskFriendsApps(landingDone: Bool, landingShowing: Bool, store: FriendsAppsStore) -> Bool {
    landingDone && !landingShowing && !store.promptSeen && store.friendsApps.isEmpty
}

/// What the friends' apps question does with an answer, wherever it is put (the landing's Friends step, the
/// one-time new-feature page; Android LandingViewModel.saveFriends and FriendsAppsPromptHost).
@MainActor
enum FriendsAppsPrompt {
    /// A chip: picked last, or let go (the rest close up).
    nonisolated static func toggled(_ picked: [OpenInLink.Service], _ service: OpenInLink.Service) -> [OpenInLink.Service] {
        picked.contains(service) ? picked.filter { $0 != service } : picked + [service]
    }

    /// The new-feature page's Done: the picks are kept, and the page doesn't come back.
    static func done(_ picked: [OpenInLink.Service], store: FriendsAppsStore) {
        store.setFriendsApps(picked)
        store.markPromptSeen()
    }

    /// The new-feature page's Skip: nothing kept, and the page doesn't come back either.
    static func skip(store: FriendsAppsStore) {
        store.markPromptSeen()
    }

    /// Leaving the landing's Friends step forward: what was picked is kept (nothing picked over nothing saved
    /// writes nothing: Share elsewhere keeps its own order), and the question is never put again on its own.
    static func leaveLandingStep(_ picked: [OpenInLink.Service], store: FriendsAppsStore) {
        if !picked.isEmpty || !store.friendsApps.isEmpty { store.setFriendsApps(picked) }
        store.markPromptSeen()
    }

    /// The launch's decision, made once (Android FriendsAppsPromptHost): only a real launch asks; screenshot and
    /// QA launches (`-screen …`, `-demo`) and the forced landing never do.
    static func atLaunch(landingDone: Bool, landingShowing: Bool, store: FriendsAppsStore, launch: LandingLaunch) -> Bool {
        launch == .normal && shouldAskFriendsApps(landingDone: landingDone, landingShowing: landingShowing, store: store)
    }
}

/// The new-feature page on screen. [persists]: Done / Skip are recorded (not for the `-friendsPrompt` QA page).
struct FriendsPromptSession: Identifiable, Equatable, Sendable {
    let id = UUID()
    var persists: Bool
}
