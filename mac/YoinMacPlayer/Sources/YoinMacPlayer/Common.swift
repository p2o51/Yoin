import Foundation

// Shared plumbing for the C ABI: the last-message slot, blocking main-actor calls, and the event
// callback into the JVM.

private let messageLock = NSLock()
private var messagePtr: UnsafeMutablePointer<CChar>? = strdup("")

/// Records [s] as the last message and logs it to stderr. Never pass tokens here.
func say(_ s: String) {
    messageLock.lock(); defer { messageLock.unlock() }
    free(messagePtr)
    messagePtr = strdup(s)
    FileHandle.standardError.write(("[YoinMacPlayer] " + s + "\n").data(using: .utf8)!)
}

@_cdecl("yoin_mk_last_message")
public func yoin_mk_last_message() -> UnsafePointer<CChar>? {
    messageLock.lock(); defer { messageLock.unlock() }
    return UnsafePointer(messagePtr)
}

/// Frees a string this library returned (yoin_am_developer_token, yoin_am_user_token).
@_cdecl("yoin_free")
public func yoin_free(_ p: UnsafeMutableRawPointer?) {
    free(p)
}

final class Box<T>: @unchecked Sendable { var value: T? }

/// Runs `op` on the main actor and waits up to `timeout` seconds on the calling thread.
func blocking<T>(_ timeout: Int32, _ op: @escaping @MainActor () async throws -> T) -> Result<T, Error>? {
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

func describe(_ error: Error) -> String {
    "\(type(of: error)): \(error) | \(String(describing: (error as NSError).userInfo))"
}

/// NSURLError codes that mean the network (or the server's host) failed, not the stream itself.
private let networkURLCodes: Set<Int> = [
    NSURLErrorNotConnectedToInternet, NSURLErrorNetworkConnectionLost, NSURLErrorTimedOut,
    NSURLErrorCannotConnectToHost, NSURLErrorCannotFindHost, NSURLErrorDNSLookupFailed,
    NSURLErrorInternationalRoamingOff, NSURLErrorDataNotAllowed, NSURLErrorCallIsActive,
]

/// POSIX codes under them: ENETDOWN, ENETUNREACH, ECONNRESET, ETIMEDOUT, ECONNREFUSED, EHOSTDOWN, EHOSTUNREACH.
private let networkPOSIXCodes: Set<Int> = [50, 51, 54, 60, 61, 64, 65]

/// Whether [error], or an error under it, is the network failing (offline, connection lost, timed out, host
/// unreachable) rather than the song (not found, a format that can't be read).
func isNetworkError(_ error: Error) -> Bool {
    var current: NSError? = error as NSError
    var depth = 0
    while let e = current, depth < 8 {
        if e.domain == NSURLErrorDomain, networkURLCodes.contains(e.code) { return true }
        if e.domain == NSPOSIXErrorDomain, networkPOSIXCodes.contains(e.code) { return true }
        current = e.userInfo[NSUnderlyingErrorKey] as? NSError
        depth += 1
    }
    return false
}

/// How an Apple Music error's message starts when the account's content restrictions held the song back (the JVM
/// names them in its toast; MacPlayerEvent.Error.restricted).
let restrictedPrefix = "restricted: "

/// How an Apple Music error's message starts when the song isn't in the storefront's catalog: `unavailable(jp): …`
/// (the JVM names the region in its toast; MacPlayerEvent.Error.unavailableIn).
let unavailablePrefix = "unavailable"

/// Apple's failure code for a song the account's explicit-content restriction holds back (webPlayback `failureType`
/// 3082, MusicKit JS's CONTENT_RESTRICTED; Android MUSICKIT_FAILURE_CONTENT_RESTRICTED).
private let contentRestrictedCode = 3082

/// Whether [error], or an error under it, is the account's content restrictions (explicit content blocked under
/// Parental Controls / Screen Time) rather than the song or the network: Apple's code 3082, or a description that
/// says so. MusicKit on the Mac has no documented code for it, so the words are read too.
func isContentRestricted(_ error: Error) -> Bool {
    var current: NSError? = error as NSError
    var depth = 0
    while let e = current, depth < 8 {
        if e.code == contentRestrictedCode { return true }
        let text = [e.localizedDescription, e.localizedFailureReason, e.userInfo[NSDebugDescriptionErrorKey] as? String]
            .compactMap { $0?.lowercased() }.joined(separator: " ")
        if restrictionWords.contains(where: { text.contains($0) }) { return true }
        current = e.userInfo[NSUnderlyingErrorKey] as? NSError
        depth += 1
    }
    return false
}

private let restrictionWords = ["explicit", "parental", "content restriction", "restricted content", "content_restricted"]

/// How an Apple Music error's message starts when MusicKit dropped the request because another queue request replaced
/// it (next / previous clicked fast): not the song's failure, so the JVM neither skips nor says "Can't play"
/// (MacPlayerEvent.Error.superseded).
let supersededPrefix = "superseded: "

/// Whether [error], or an error under it, is MusicKit giving up a request (prepareToPlay, a skip, play) because a newer
/// queue request interrupted it: MPMusicPlayerControllerErrorDomain 2, "Queue was interrupted by another queue".
func isQueueInterrupted(_ error: Error) -> Bool {
    var current: NSError? = error as NSError
    var depth = 0
    while let e = current, depth < 8 {
        if e.domain == "MPMusicPlayerControllerErrorDomain", e.code == 2 { return true }
        current = e.userInfo[NSUnderlyingErrorKey] as? NSError
        depth += 1
    }
    return false
}

/// The start of a MusicKit failure's message for the JVM: [supersededPrefix], [restrictedPrefix] or nothing.
func musicKitErrorPrefix(_ error: Error) -> String {
    if isQueueInterrupted(error) { return supersededPrefix }
    return isContentRestricted(error) ? restrictedPrefix : ""
}

/// An item error as the JVM gets it (and the log shows): "network: <domain> <code>" for a network failure (the JVM
/// waits and reloads the song; MacPlayerEvent.Error.network), else the error's and its underlying errors' domains and
/// codes with the first description. Never the userInfo: it holds the failing URL, and stream URLs carry auth.
func itemErrorMessage(_ error: Error?) -> String {
    guard let error else { return "playback failed" }
    var codes: [String] = []
    var current: NSError? = error as NSError
    while let e = current, codes.count < 4 {
        codes.append("\(e.domain) \(e.code)")
        current = e.userInfo[NSUnderlyingErrorKey] as? NSError
    }
    if isNetworkError(error) { return "network: " + codes.joined(separator: " < ") }
    return codes.joined(separator: " < ") + ": " + (error as NSError).localizedDescription
}

/// Runs [body] on the main thread, in order with other calls (DispatchQueue.main is FIFO).
func onMain(_ body: @escaping @MainActor () -> Void) {
    DispatchQueue.main.async { MainActor.assumeIsolated { body() } }
}

// MARK: - Events to the JVM

/// `kind` is an EventKind raw value; `payload` is tab-separated fields (see EventKind).
public typealias YoinEventCallback = @convention(c) (Int32, UnsafePointer<CChar>?) -> Void

private let callbackLock = NSLock()
private var eventCallback: YoinEventCallback?

@_cdecl("yoin_player_set_event_callback")
public func yoin_player_set_event_callback(_ cb: YoinEventCallback?) {
    callbackLock.lock(); defer { callbackLock.unlock() }
    eventCallback = cb
}

/// Payload fields, tab-separated:
/// - state:  engine, generation, playing 0/1, index, positionMs, durationMs (-1 unknown), item id
/// - ended:  engine, generation                      (the engine played past its last item)
/// - error:  engine, generation, index (-1 n/a), message
/// - remote: command (play|pause|toggle|next|previous|seek), positionMs (seek only, else 0)
/// - cut:    engine, generation                      (an edit was refused; the queue now ends after the current item)
/// - looped: engine, generation                      (repeat one: the current item started over by itself, no gap)
enum EventKind: Int32 {
    case state = 1, ended = 2, error = 3, remote = 4, cut = 5, looped = 6
}

/// Engine ids shared with the JVM.
enum Engine: Int32 {
    case musicKit = 0, av = 1
}

func emit(_ kind: EventKind, _ fields: [String]) {
    let payload = fields
        .map { $0.replacingOccurrences(of: "\t", with: " ").replacingOccurrences(of: "\n", with: " ") }
        .joined(separator: "\t")
    if kind == .error || kind == .ended || kind == .remote || kind == .cut || kind == .looped { say("event \(kind): \(payload.replacingOccurrences(of: "\t", with: " | "))") }
    callbackLock.lock(); let cb = eventCallback; callbackLock.unlock()
    guard let cb else { return }
    payload.withCString { cb(kind.rawValue, $0) }
}

/// A repeating timer on the main queue.
@MainActor
final class MainTicker {
    private var source: DispatchSourceTimer?
    private let interval: Double
    private let action: @MainActor () -> Void

    init(interval: Double, action: @escaping @MainActor () -> Void) {
        self.interval = interval
        self.action = action
    }

    func start() {
        guard source == nil else { return }
        let s = DispatchSource.makeTimerSource(queue: .main)
        s.schedule(deadline: .now() + interval, repeating: interval, leeway: .milliseconds(50))
        let action = self.action
        s.setEventHandler { MainActor.assumeIsolated { action() } }
        s.resume()
        source = s
    }

    func stop() {
        source?.cancel()
        source = nil
    }
}

func ms(_ seconds: Double) -> Int64 {
    seconds.isFinite ? Int64((seconds * 1000).rounded()) : -1
}
