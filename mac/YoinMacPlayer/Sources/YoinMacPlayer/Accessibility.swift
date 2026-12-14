import AppKit

// macOS accessibility settings the Compose app follows (desktopApp theme/ReduceMotion.kt).

/// 1 while System Settings › Accessibility › Display › Reduce motion is on, else 0. A plain read: any thread.
@_cdecl("yoin_reduce_motion")
public func yoin_reduce_motion() -> Int32 {
    NSWorkspace.shared.accessibilityDisplayShouldReduceMotion ? 1 : 0
}
