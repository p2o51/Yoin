import AppKit
import CoreGraphics

// Another app (the Spotify app) started and kept in the background for Yoin: Settings › Spotify › "Play through
// Spotify in the background" (desktopApp spotify/SpotifyBackground.kt decides when; these calls only do it).
// Public AppKit / CoreGraphics only: NSWorkspace.openApplication (activates = false, hides = true — `open -g -j`),
// NSRunningApplication.hide(), CGWindowListCopyWindowInfo (owner pid, layer, alpha: no Screen Recording permission
// needed for those), CGEventSource's seconds since the last click / key. Nothing here changes the other app's bundle.

private func bundleId(_ p: UnsafePointer<CChar>?) -> String? {
    guard let p else { return nil }
    let s = String(cString: p)
    return s.isEmpty ? nil : s
}

private func running(_ id: String) -> [NSRunningApplication] {
    NSRunningApplication.runningApplications(withBundleIdentifier: id).filter { !$0.isTerminated }
}

/// 1 when an app with [bundle] is installed (Launch Services knows it), else 0.
@_cdecl("yoin_app_installed")
public func yoin_app_installed(_ bundle: UnsafePointer<CChar>?) -> Int32 {
    guard let id = bundleId(bundle) else { return 0 }
    return NSWorkspace.shared.urlForApplication(withBundleIdentifier: id) == nil ? 0 : 1
}

/// Starts [bundle] without bringing it forward or showing a window (`open -g -j -b`), if it isn't running.
/// 1 = started now, 2 = was already running (left as it is), 0 = not installed, -1 = the launch failed or took longer
/// than [timeoutMs]. Blocks its caller (never the main thread) until Launch Services answers.
@_cdecl("yoin_app_launch_hidden")
public func yoin_app_launch_hidden(_ bundle: UnsafePointer<CChar>?, _ timeoutMs: Int32) -> Int32 {
    guard let id = bundleId(bundle) else { return 0 }
    if !running(id).isEmpty { return 2 }
    guard let url = NSWorkspace.shared.urlForApplication(withBundleIdentifier: id) else { return 0 }
    let config = NSWorkspace.OpenConfiguration()
    config.activates = false
    config.hides = true
    config.addsToRecentItems = false
    config.createsNewApplicationInstance = false
    let done = DispatchSemaphore(value: 0)
    let result = LaunchResult()
    NSWorkspace.shared.openApplication(at: url, configuration: config) { app, error in
        result.set(app != nil && error == nil ? 1 : -1)
        if let error { say("launch \(id) failed: \(error.localizedDescription)") }
        done.signal()
    }
    let wait = DispatchTime.now() + .milliseconds(Int(max(timeoutMs, 1)))
    return done.wait(timeout: wait) == .success ? result.get() : -1
}

private final class LaunchResult: @unchecked Sendable {
    private let lock = NSLock()
    private var value: Int32 = -1
    func set(_ v: Int32) { lock.lock(); value = v; lock.unlock() }
    func get() -> Int32 { lock.lock(); defer { lock.unlock() }; return value }
}

/// What [bundle] looks like now, as bits: 1 running, 2 hidden, 4 frontmost (active), 8 has a normal window on screen.
/// 0 = not running. A plain read: any thread.
@_cdecl("yoin_app_state")
public func yoin_app_state(_ bundle: UnsafePointer<CChar>?) -> Int32 {
    guard let id = bundleId(bundle) else { return 0 }
    let apps = running(id)
    if apps.isEmpty { return 0 }
    var bits: Int32 = 1
    if apps.allSatisfy({ $0.isHidden }) { bits |= 2 }
    if apps.contains(where: { $0.isActive }) { bits |= 4 }
    let pids = Set(apps.map { $0.processIdentifier })
    if hasWindowOnScreen(pids) { bits |= 8 }
    return bits
}

/// A layer-0 (normal) window of [pids] on screen, visible and bigger than a sliver.
private func hasWindowOnScreen(_ pids: Set<pid_t>) -> Bool {
    guard let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] else {
        return false
    }
    return list.contains { w in
        guard let pid = (w[kCGWindowOwnerPID as String] as? NSNumber)?.int32Value, pids.contains(pid) else { return false }
        let layer = (w[kCGWindowLayer as String] as? NSNumber)?.intValue ?? 0
        let alpha = (w[kCGWindowAlpha as String] as? NSNumber)?.doubleValue ?? 1
        guard layer == 0, alpha > 0 else { return false }
        if let b = w[kCGWindowBounds as String] as? NSDictionary, let r = CGRect(dictionaryRepresentation: b) {
            return r.width > 40 && r.height > 40
        }
        return true
    }
}

/// Hides every running [bundle] (as ⌘H: its windows go, its Dock icon stays). 1 when one was running, else 0.
@_cdecl("yoin_app_hide")
public func yoin_app_hide(_ bundle: UnsafePointer<CChar>?) -> Int32 {
    guard let id = bundleId(bundle) else { return 0 }
    let apps = running(id)
    if apps.isEmpty { return 0 }
    onMain { apps.forEach { _ = $0.hide() } }
    return 1
}

/// Seconds since the user last clicked or pressed a key anywhere (a Dock click, ⌘-Tab, typing), from the session's
/// event state: reads no events, needs no permission.
@_cdecl("yoin_seconds_since_input")
public func yoin_seconds_since_input() -> Double {
    let kinds: [CGEventType] = [.leftMouseDown, .rightMouseDown, .otherMouseDown, .keyDown, .flagsChanged]
    return kinds.map { CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: $0) }.min() ?? .greatestFiniteMagnitude
}
