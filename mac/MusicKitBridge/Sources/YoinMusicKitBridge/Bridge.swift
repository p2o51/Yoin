import Foundation
import MusicKit

// C ABI for the JVM (JNA). Every call blocks its (non-main) caller thread until MusicKit answers or
// the timeout passes; MusicKit work runs on the main actor, which AppKit's run loop (AWT's thread 0
// in a Compose desktop app) services. Results are status codes; yoin_mk_last_message() explains.
//
// Codes: 0 ok, 1 timed out, 2 MusicKit error (see message), 3 not authorized, 4 song not found.
// Authorization status: 0 notDetermined, 1 denied, 2 restricted, 3 authorized, -1 unknown.

private let messageLock = NSLock()
private var messagePtr: UnsafeMutablePointer<CChar>? = strdup("")

private func say(_ s: String) {
    messageLock.lock(); defer { messageLock.unlock() }
    free(messagePtr)
    messagePtr = strdup(s)
    FileHandle.standardError.write(("[YoinMusicKitBridge] " + s + "\n").data(using: .utf8)!)
}

@_cdecl("yoin_mk_last_message")
public func yoin_mk_last_message() -> UnsafePointer<CChar>? {
    messageLock.lock(); defer { messageLock.unlock() }
    return UnsafePointer(messagePtr)
}

private final class Box<T>: @unchecked Sendable { var value: T?; }

/// Runs `op` on the main actor and waits up to `timeout` seconds on the calling thread.
private func blocking<T>(_ timeout: Int32, _ op: @escaping @MainActor () async throws -> T) -> Result<T, Error>? {
    if Thread.isMainThread {
        say("called on the main thread; call from a background thread")
        return nil
    }
    let done = DispatchSemaphore(value: 0)
    let box = Box<Result<T, Error>>()
    Task { @MainActor in
        do { box.value = .success(try await op()) } catch { box.value = .failure(error) }
        done.signal()
    }
    if done.wait(timeout: .now() + .seconds(Int(timeout))) == .timedOut { return nil }
    return box.value
}

private func code(_ s: MusicAuthorization.Status) -> Int32 {
    switch s {
    case .notDetermined: return 0
    case .denied: return 1
    case .restricted: return 2
    case .authorized: return 3
    @unknown default: return -1
    }
}

private func describe(_ error: Error) -> String {
    "\(type(of: error)): \(error) | \(String(describing: (error as NSError).userInfo))"
}

@_cdecl("yoin_mk_bundle_info")
public func yoin_mk_bundle_info() -> Int32 {
    let b = Bundle.main
    say("bundle=\(b.bundleIdentifier ?? "nil") path=\(b.bundlePath) usageDescription=\(b.object(forInfoDictionaryKey: "NSAppleMusicUsageDescription") != nil)")
    return 0
}

@_cdecl("yoin_mk_authorization_status")
public func yoin_mk_authorization_status() -> Int32 {
    let s = MusicAuthorization.currentStatus
    say("currentStatus=\(s)")
    return code(s)
}

@_cdecl("yoin_mk_request_authorization")
public func yoin_mk_request_authorization(_ timeout: Int32) -> Int32 {
    guard let r = blocking(timeout, { await MusicAuthorization.request() }) else {
        say("authorization request timed out after \(timeout)s (prompt still open?)")
        return -2
    }
    switch r {
    case .success(let s): say("request() -> \(s)"); return code(s)
    case .failure(let e): say("request() threw \(describe(e))"); return -1
    }
}

/// Supplies our own developer token (Yoin's Worker JWT) instead of the one MusicKit derives from
/// the app's App ID. The user token still comes from the system.
private final class StaticDeveloperTokenProvider: MusicUserTokenProvider, MusicDeveloperTokenProvider, @unchecked Sendable {
    let token: String
    init(token: String) { self.token = token; super.init() }
    func developerToken(options: MusicTokenRequestOptions) async throws -> String { token }
}

@_cdecl("yoin_mk_set_developer_token")
public func yoin_mk_set_developer_token(_ token: UnsafePointer<CChar>?) -> Int32 {
    guard let token, !String(cString: token).isEmpty else {
        MusicDataRequest.tokenProvider = DefaultMusicTokenProvider()
        say("developer token: system (DefaultMusicTokenProvider)")
        return 0
    }
    MusicDataRequest.tokenProvider = StaticDeveloperTokenProvider(token: String(cString: token))
    say("developer token: supplied by the app (length \(strlen(token)))")
    return 0
}

/// Fetches the developer token MusicKit would use, without printing it.
@_cdecl("yoin_mk_probe_developer_token")
public func yoin_mk_probe_developer_token(_ timeout: Int32) -> Int32 {
    guard let r = blocking(timeout, { try await MusicDataRequest.tokenProvider.developerToken(options: [.ignoreCache]) }) else {
        say("developer token: timed out"); return 1
    }
    switch r {
    case .success(let t): say("developer token: OK (\(t.split(separator: ".").count)-part JWT, length \(t.count))"); return 0
    case .failure(let e): say("developer token: FAILED \(describe(e))"); return 2
    }
}

@_cdecl("yoin_mk_play_song")
public func yoin_mk_play_song(_ songId: UnsafePointer<CChar>, _ timeout: Int32) -> Int32 {
    let id = String(cString: songId)
    var step = "start"
    let r = blocking(timeout) { () async throws -> String in
        step = "catalog request"
        let request = MusicCatalogResourceRequest<Song>(matching: \.id, equalTo: MusicItemID(id))
        let response = try await request.response()
        guard let song = response.items.first else { return "NOTFOUND" }
        step = "queue"
        let player = ApplicationMusicPlayer.shared
        player.queue = [song]
        step = "prepareToPlay"
        try await player.prepareToPlay()
        step = "play"
        try await player.play()
        try await Task.sleep(nanoseconds: 1_500_000_000)
        return "\(song.title) — \(song.artistName): status=\(player.state.playbackStatus) t=\(String(format: "%.1f", player.playbackTime))s"
    }
    guard let r else { say("play \(id): timed out at step '\(step)'"); return 1 }
    switch r {
    case .success("NOTFOUND"): say("play \(id): song not in catalog response"); return 4
    case .success(let s): say("playing: \(s)"); return 0
    case .failure(let e): say("play \(id): failed at step '\(step)': \(describe(e))"); return 2
    }
}

@_cdecl("yoin_mk_playback_status")
public func yoin_mk_playback_status(_ timeout: Int32) -> Int32 {
    let r = blocking(timeout) { () -> String in
        let p = ApplicationMusicPlayer.shared
        return "status=\(p.state.playbackStatus) t=\(String(format: "%.1f", p.playbackTime))s entry=\(p.queue.currentEntry?.title ?? "nil")"
    }
    if case .success(let s)? = r { say(s); return 0 }
    say("status: unavailable"); return 1
}

@_cdecl("yoin_mk_pause")
public func yoin_mk_pause(_ timeout: Int32) -> Int32 {
    let r = blocking(timeout) { () -> Void in ApplicationMusicPlayer.shared.pause() }
    if case .success? = r { say("paused"); return 0 }
    say("pause: failed"); return 2
}
