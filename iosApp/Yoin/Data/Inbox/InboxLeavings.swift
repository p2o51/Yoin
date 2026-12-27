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
        forget(undo.id)
    }

    /// Ends the time of what is held: it is done now.
    func settle() async {
        clock?.cancel()
        guard let held else { return }
        self.held = nil
        undo = nil
        await held.settle()
        forget(held.undo.id)
    }

    private func hold(_ piece: InboxPiece, _ way: InboxUndo.Way, back: @escaping () -> Void, settle: @escaping () async -> Void) {
        // The one before is over.
        if held != nil {
            let before = held
            held = nil
            Task {
                await before?.settle()
                if let id = before?.undo.id { forget(id) }
            }
        }
        clock?.cancel()
        serial += 1
        let undo = InboxUndo(piece: piece, way: way, serial: serial)
        held = Held(undo: undo, back: back, settle: settle)
        self.undo = undo
        // Leaving Yoin right after doesn't stop the time: what was asked for is still done.
        let awake = UIApplication.shared.beginBackgroundTask(withName: "Inbox undo")
        clock = Task { [weak self] in
            defer { UIApplication.shared.endBackgroundTask(awake) }
            guard let self else { return }
            do {
                try await sleep(Self.time)
                guard held?.undo == undo else { return }
                self.undo = nil
                try await sleep(Self.slack)
            } catch { return }
            guard held?.undo == undo else { return }
            // Not [settle], which would end this very task.
            let mine = held
            held = nil
            await mine?.settle()
            forget(undo.id)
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

    /// The app went while something was held: an add that never got to its library is back in the list; a delete is
    /// finished.
    private func finishLeftovers() {
        for id in defaults.stringArray(forKey: Self.addsKey) ?? [] { store.restoreHeld(id) }
        let deleted = defaults.stringArray(forKey: Self.deletesKey) ?? []
        deleted.forEach(store.purge)
        defaults.removeObject(forKey: Self.addsKey)
        defaults.removeObject(forKey: Self.deletesKey)
        if !deleted.isEmpty { Task { sweep() } }
    }
}
