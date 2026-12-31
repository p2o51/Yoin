import Foundation
import Observation
import UIKit

/// What left the Inbox last and can still be called back: added to the Library, archived, or deleted.
struct InboxUndo: Equatable, Identifiable {
    enum Way: Equatable, Sendable { case added, archived, deleted }

    /// As it was on the wall: its cover is shown beside the add button.
    var piece: InboxPiece
    var way: Way
    /// Tells one leaving from the next, also of the same entry.
    var serial: Int

    var id: String { piece.id }
    /// What happened to it, as it is said.
    var done: String {
        switch way {
        case .added: InboxCopy.addedToLibrary
        case .archived: InboxCopy.archived
        case .deleted: InboxWallCopy.deleted
        }
    }
}

/// Undo for whatever leaves the Inbox (Android InboxViewModel): it has a few seconds, and only then is what was asked
/// for done for good. An entry added to the Library is out of the list at once but written there when its time is
/// over, so taking it back never leaves it in the account; a deleted one keeps everything it held until then. The next
/// one to leave ends the one before.
///
/// What is held is written down too: an app that goes in the middle finds an unwritten add back in the list, and
/// finishes a delete.
@MainActor
@Observable
final class InboxLeavings {
    static let shared = InboxLeavings(store: .shared, coordinator: .shared)

    /// Shown while it can be taken back.
    private(set) var undo: InboxUndo?
    /// Playlists whose own service wouldn't save them: they go in as a playlist of their songs from now on.
    private(set) var unsavable: Set<InboxSearchKey> = []

    /// How long Undo is offered (longer where VoiceOver has to read it out first), and the beat after it before
    /// anything is done.
    static var time: Duration { UIAccessibility.isVoiceOverRunning ? .seconds(15) : .seconds(5) }
    static let slack: Duration = .seconds(1)

    private struct Held {
        var undo: InboxUndo
        /// Its own, until it is done or taken back: leaving Yoin right after doesn't stop what was asked for.
        var awake: InboxAwake
        var back: () -> Void
        var settle: () async -> Void
    }

    @ObservationIgnored private let store: InboxStore
    @ObservationIgnored private let coordinator: InboxCoordinator
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private var held: Held?
    @ObservationIgnored private var clock: Task<Void, Never>?
    @ObservationIgnored private var serial = 0
    @ObservationIgnored var sleep: @MainActor (Duration) async throws -> Void = { try await Task.sleep(for: $0) }
    @ObservationIgnored var stayAwake: @MainActor () -> InboxAwake = { InboxAwake() }
    /// Said when what was asked for didn't happen.
    @ObservationIgnored var notify: @MainActor (String) -> Void = { PlaylistActions.shared.show($0) }
    /// Saves a playlist itself in one account; makes one of its found songs there.
    @ObservationIgnored var saveOriginal: @MainActor (_ profileId: String, _ rawId: String) async throws -> Void = { profileId, rawId in
        guard let spotify = AppModel.shared.spotifySource(forProfile: profileId) else {
            throw InboxWriteError(message: "Spotify isn't signed in")
        }
        try await spotify.followPlaylist(rawId)
    }
    @ObservationIgnored var makePlaylist: @MainActor (_ entryId: String, _ profileId: String) async -> Bool = { id, profileId in
        await InboxPlaylistActions.save(id, profileId: profileId)
    }
    @ObservationIgnored var sweep: @MainActor () -> Void = {
        InboxAudioFiles.shared.sweep()
        InboxImages.shared.sweep()
        // A file that came in a moment ago is too young for that one.
        InboxAudioFiles.shared.sweep(after: .milliseconds(InboxAudioFiles.graceMs + 1_000))
        InboxImages.shared.sweep(after: .milliseconds(InboxImages.graceMs + 1_000))
    }

    static let addsKey = "inbox.heldAdds"
    static let deletesKey = "inbox.heldDeletes"

    init(store: InboxStore, coordinator: InboxCoordinator, defaults: UserDefaults = .standard) {
        self.store = store
        self.coordinator = coordinator
        // A memory-only Inbox (the demo, tests that pass none) leaves nothing behind on this device.
        self.defaults = store.fileURL == nil && defaults === UserDefaults.standard
            ? UserDefaults(suiteName: "inbox-leavings-demo") ?? defaults : defaults
        finishLeftovers()
    }

    // MARK: Leaving

    /// 加入资料库 in the account in use. [playlist]: what that means for one.
    func add(_ piece: InboxPiece, provider: String? = nil) {
        let id = piece.id
        guard let target = coordinator.activeId(), let entry = store.entry(id), entry.state == .inbox else { return }
        store.markInLibrary(id)
        remember(Self.addsKey, id)
        let playlist = piece.playlistAdd
        hold(piece, .added) { [store] in
            store.restoreHeld(id)
        } settle: { [weak self] in
            await self?.write(entry, into: target, playlist: playlist, provider: provider)
        }
    }

    private func write(_ entry: InboxEntry, into target: String, playlist: InboxPlaylistAdd?, provider: String?) async {
        let done: Bool
        switch playlist {
        case .original:
            do {
                guard let rawId = provider.flatMap(entry.originalPlaylist(on:)) else { throw InboxWriteError(message: "No link") }
                try await saveOriginal(target, rawId)
                done = true
            } catch {
                unsavable.insert(InboxSearchKey(entryId: entry.id, profileId: target))
                store.restoreHeld(entry.id)
                notify(InboxCopy.addFailed)
                done = false
            }
        case .whole:
            // It says itself how that went.
            done = await makePlaylist(entry.id, target)
            if !done { store.restoreHeld(entry.id) }
        case .review, nil:
            if case .success = await coordinator.writeHeld(entry.id, into: target) {
                done = true
            } else {
                notify(InboxCopy.addFailed)
                done = false
            }
        }
        if done { sweep() }
    }

    /// 归档. Whether it is kept under 已归档 (else it is gone for good); nil when it wasn't listed any more.
    @discardableResult
    func archive(_ piece: InboxPiece) -> Bool? {
        guard let result = coordinator.archive(piece.id) else { return nil }
        hold(piece, .archived) { [coordinator] in
            coordinator.undoArchive(result)
        } settle: { [weak self] in
            self?.sweep()
        }
        return result.kept
    }

    /// 删除: gone with everything it held, once Undo has had its time.
    func delete(_ piece: InboxPiece) {
        let id = piece.id
        guard let result = store.delete(id) else { return }
        remember(Self.deletesKey, id)
        hold(piece, .deleted) { [coordinator] in
            coordinator.undoArchive(result)
        } settle: { [weak self] in
            self?.store.purge(id)
            self?.sweep()
        }
    }

    // MARK: Undo

    /// Takes back what [undo] says, if it still can.
    func take(_ undo: InboxUndo) {
        guard let held, held.undo == undo else { return }
        clock?.cancel()
        self.held = nil
        self.undo = nil
        held.back()
        forgetOnceWritten([undo.id])
        held.awake.end()
    }

    /// Ends the time of what is held: it is done now.
    func settle() async {
        clock?.cancel()
        guard let held else { return }
        self.held = nil
        undo = nil
        await finish(held)
    }

    private func finish(_ held: Held) async {
        await held.settle()
        await store.written()
        forget(held.undo.id)
        held.awake.end()
    }

    private func hold(_ piece: InboxPiece, _ way: InboxUndo.Way, back: @escaping () -> Void, settle: @escaping () async -> Void) {
        // The one before is over.
        if let before = held {
            held = nil
            Task { await finish(before) }
        }
        clock?.cancel()
        serial += 1
        let undo = InboxUndo(piece: piece, way: way, serial: serial)
        held = Held(undo: undo, awake: stayAwake(), back: back, settle: settle)
        self.undo = undo
        clock = Task { [weak self] in
            guard let self else { return }
            do {
                try await sleep(Self.time)
                guard held?.undo == undo else { return }
                self.undo = nil
                try await sleep(Self.slack)
            } catch { return }
            // Not [settle], which would end this very task.
            guard let mine = held, mine.undo == undo else { return }
            held = nil
            await finish(mine)
        }
    }

    // MARK: What is held, written down

    private func remember(_ key: String, _ id: String) {
        var ids = defaults.stringArray(forKey: key) ?? []
        if !ids.contains(id) { ids.append(id) }
        defaults.set(ids, forKey: key)
    }

    private func forget(_ id: String) {
        // Let go of again meanwhile: that one's to forget.
        guard held?.undo.id != id else { return }
        for key in [Self.addsKey, Self.deletesKey] {
            guard var ids = defaults.stringArray(forKey: key), ids.contains(id) else { continue }
            ids.removeAll { $0 == id }
            defaults.set(ids.isEmpty ? nil : ids, forKey: key)
        }
    }

    /// Forgets [ids] once the list as it is now is on disk: until then what is written down here is what makes it good.
    private func forgetOnceWritten(_ ids: [String]) {
        Task {
            await store.written()
            ids.forEach(forget)
        }
    }

    /// The app went while something was held: an add that never got to its library is back in the list; a delete is
    /// finished.
    private func finishLeftovers() {
        // Not known yet what the Inbox holds: at the next launch.
        guard store.isRead else { return }
        let added = defaults.stringArray(forKey: Self.addsKey) ?? []
        added.forEach(store.restoreHeld)
        let deleted = defaults.stringArray(forKey: Self.deletesKey) ?? []
        deleted.forEach(store.purge)
        if !(added + deleted).isEmpty { forgetOnceWritten(added + deleted) }
        if !deleted.isEmpty { Task { sweep() } }
    }
}

/// Background time for one thing that leaves, given back once: when that is done, or when the system wants it back (what
/// is held is written down, so what didn't get done is made good at the next launch).
@MainActor
final class InboxAwake {
    private var id = UIBackgroundTaskIdentifier.invalid
    private let giveBack: @MainActor (UIBackgroundTaskIdentifier) -> Void

    init(ask: @MainActor (@escaping @MainActor @Sendable () -> Void) -> UIBackgroundTaskIdentifier = {
             UIApplication.shared.beginBackgroundTask(withName: "Inbox undo", expirationHandler: $0)
         },
         giveBack: @escaping @MainActor (UIBackgroundTaskIdentifier) -> Void = { UIApplication.shared.endBackgroundTask($0) }) {
        self.giveBack = giveBack
        id = ask { self.end() }
    }

    func end() {
        guard id != .invalid else { return }
        let mine = id
        id = .invalid
        giveBack(mine)
    }
}
