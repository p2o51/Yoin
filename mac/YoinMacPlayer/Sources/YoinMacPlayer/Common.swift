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
enum EventKind: Int32 {
    case state = 1, ended = 2, error = 3, remote = 4, cut = 5
}

/// Engine ids shared with the JVM.
enum Engine: Int32 {
    case musicKit = 0, av = 1
}

func emit(_ kind: EventKind, _ fields: [String]) {
    let payload = fields
        .map { $0.replacingOccurrences(of: "\t", with: " ").replacingOccurrences(of: "\n", with: " ") }
        .joined(separator: "\t")
    if kind == .error || kind == .ended || kind == .remote || kind == .cut { say("event \(kind): \(payload.replacingOccurrences(of: "\t", with: " | "))") }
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
