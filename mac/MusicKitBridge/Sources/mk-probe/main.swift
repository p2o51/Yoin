import AppKit
import Foundation
import YoinMusicKitBridge

// mk-probe [--token-file PATH] [--song ID] [--no-request]
// Runs the bridge's calls from a background thread while AppKit runs the main thread, like the JVM.
// MusicKit needs a bundle id and Info.plist for real results, so wrap it in an .app to use it; the spike
// ended up testing straight from the packaged Compose app instead (docs/mac-compose-spike.md).
let args = CommandLine.arguments
func arg(_ name: String) -> String? { args.firstIndex(of: name).flatMap { $0 + 1 < args.count ? args[$0 + 1] : nil } }
func msg() -> String { String(cString: yoin_mk_last_message()!) }
func log(_ s: String) { print(s); fflush(stdout) }

let app = NSApplication.shared
app.setActivationPolicy(.regular)

Thread.detachNewThread {
    _ = yoin_mk_bundle_info(); log(msg())
    if let path = arg("--token-file"), let t = try? String(contentsOfFile: path, encoding: .utf8) {
        _ = t.trimmingCharacters(in: .whitespacesAndNewlines).withCString { yoin_mk_set_developer_token($0) }; log(msg())
    }
    _ = yoin_mk_authorization_status(); log(msg())
    if !args.contains("--no-request") { _ = yoin_mk_request_authorization(60); log(msg()) }
    _ = yoin_mk_probe_developer_token(20); log(msg())
    if let song = arg("--song") {
        _ = song.withCString { yoin_mk_play_song($0, 30) }; log(msg())
        Thread.sleep(forTimeInterval: 4)
        _ = yoin_mk_playback_status(5); log(msg())
        _ = yoin_mk_pause(5); log(msg())
    }
    DispatchQueue.main.async { exit(0) }
}
app.run()
