import AppKit
import Foundation
import MediaPlayer

/// The system's Now Playing entry (Control Center, menu bar, lock screen) and the media keys /
/// headset / Touch Bar / Control Center buttons, which arrive as `remote` events for the JVM.
@MainActor
final class NowPlaying {
    static let shared = NowPlaying()

    private var center: MPNowPlayingInfoCenter { .default() }
    private var info: [String: Any] = [:]
    private var artworkURL: String?
    private var artwork: MPMediaItemArtwork?
    private var artworkTask: URLSessionDataTask?
    private var remoteRegistered = false

    private init() {}

    func set(title: String, artist: String, album: String?, artworkURL url: String?, durationMs: Int64, positionMs: Int64, playing: Bool) {
        var i: [String: Any] = [
            MPMediaItemPropertyTitle: title,
            MPMediaItemPropertyArtist: artist,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
        ]
        if let album, !album.isEmpty { i[MPMediaItemPropertyAlbumTitle] = album }
        info = i
        applyTimes(positionMs: positionMs, durationMs: durationMs, playing: playing)
        loadArtwork(url)
        publish(playing: playing)
    }

    func update(positionMs: Int64, durationMs: Int64, playing: Bool) {
        guard !info.isEmpty else { return }
        applyTimes(positionMs: positionMs, durationMs: durationMs, playing: playing)
        publish(playing: playing)
    }

    func clear() {
        info = [:]
        artworkTask?.cancel()
        artworkURL = nil
        artwork = nil
        center.nowPlayingInfo = nil
        center.playbackState = .stopped
    }

    private func applyTimes(positionMs: Int64, durationMs: Int64, playing: Bool) {
        if durationMs > 0 { info[MPMediaItemPropertyPlaybackDuration] = Double(durationMs) / 1000 }
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = Double(max(0, positionMs)) / 1000
        info[MPNowPlayingInfoPropertyPlaybackRate] = playing ? 1.0 : 0.0
        info[MPNowPlayingInfoPropertyDefaultPlaybackRate] = 1.0
    }

    private func publish(playing: Bool) {
        if let artwork { info[MPMediaItemPropertyArtwork] = artwork }
        center.nowPlayingInfo = info
        center.playbackState = playing ? .playing : .paused
    }

    private func loadArtwork(_ raw: String?) {
        // Apple Music artwork URLs are templates: {w}x{h}.
        let url = raw?.replacingOccurrences(of: "{w}", with: "600").replacingOccurrences(of: "{h}", with: "600")
        guard url != artworkURL else { return }
        artworkURL = url
        artwork = nil
        info[MPMediaItemPropertyArtwork] = nil
        artworkTask?.cancel()
        guard let url, let u = URL(string: url) else { return }
        let task = URLSession.shared.dataTask(with: u) { data, _, _ in
            guard let data, let image = NSImage(data: data) else { return }
            onMain { NowPlaying.shared.artworkLoaded(image, for: url) }
        }
        artworkTask = task
        task.resume()
    }

    private func artworkLoaded(_ image: NSImage, for url: String) {
        guard artworkURL == url, !info.isEmpty else { return }
        artwork = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
        info[MPMediaItemPropertyArtwork] = artwork
        center.nowPlayingInfo = info
    }

    // MARK: Remote commands

    func setRemoteEnabled(_ enabled: Bool) {
        let c = MPRemoteCommandCenter.shared()
        if enabled, !remoteRegistered {
            remoteRegistered = true
            func on(_ cmd: MPRemoteCommand, _ name: String) {
                cmd.addTarget { _ in emit(.remote, [name, "0"]); return .success }
            }
            on(c.playCommand, "play")
            on(c.pauseCommand, "pause")
            on(c.togglePlayPauseCommand, "toggle")
            on(c.nextTrackCommand, "next")
            on(c.previousTrackCommand, "previous")
            c.changePlaybackPositionCommand.addTarget { event in
                guard let e = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
                emit(.remote, ["seek", "\(ms(e.positionTime))"])
                return .success
            }
        }
        for cmd in [c.playCommand, c.pauseCommand, c.togglePlayPauseCommand, c.nextTrackCommand,
                    c.previousTrackCommand, c.changePlaybackPositionCommand] {
            cmd.isEnabled = enabled
        }
    }

    /// Debug: what the system was given (title, artist, album, has artwork, duration s, elapsed s,
    /// rate, playbackState raw value). Read back from MPNowPlayingInfoCenter itself.
    func describe() -> String {
        let i = center.nowPlayingInfo ?? [:]
        func s(_ k: String) -> String { i[k].map { "\($0)" } ?? "-" }
        return "title=\(s(MPMediaItemPropertyTitle)) artist=\(s(MPMediaItemPropertyArtist)) album=\(s(MPMediaItemPropertyAlbumTitle)) " +
            "artwork=\(i[MPMediaItemPropertyArtwork] != nil) duration=\(s(MPMediaItemPropertyPlaybackDuration)) " +
            "elapsed=\(s(MPNowPlayingInfoPropertyElapsedPlaybackTime)) rate=\(s(MPNowPlayingInfoPropertyPlaybackRate)) " +
            "state=\(center.playbackState.rawValue)"
    }
}
