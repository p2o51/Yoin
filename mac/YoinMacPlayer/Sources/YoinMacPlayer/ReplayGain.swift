import AVFoundation
import Foundation

/// Volume leveling on the AV engine (Mac 0.8 WP15), ported from iOS `iosApp/Yoin/Playback/ReplayGain.swift` and
/// `AVAudioOutput.applyGain`: each item gets its song's ReplayGain as the item's `AVAudioMix` (per item, so the
/// preloaded next song carries its own). The JVM decides the gain (Android's rules: Settings › Volume leveling, the
/// song's tags, the pre-amp, the peak guard — `desktopApp/.../player/ReplayGain.kt`) and hands it over as a linear
/// factor per song id; this side only applies it. AVAudioMix can only turn a song down (volume ≤ 1), as on iOS, so a
/// gain above 0 dB plays at full scale. A song without a gain (untagged, not Subsonic, leveling off) has no mix.
@MainActor
final class ReplayGainTable {
    /// Linear gain by song id (a Subsonic stream URL's `id`, else the whole URL).
    private(set) var gains: [String: Float] = [:]

    /// The key [url] is looked up by: the Subsonic `id` query item, else the URL itself.
    nonisolated static func key(_ url: URL) -> String {
        URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "id" }?.value
            ?? url.absoluteString
    }

    /// Replaces the table ("id\tlinear" lines; a bad line is skipped).
    func replace(_ lines: [String]) {
        var next: [String: Float] = [:]
        for line in lines {
            let parts = line.split(separator: "\t", maxSplits: 1).map(String.init)
            guard parts.count == 2, !parts[0].isEmpty, let v = Float(parts[1]), v.isFinite, v > 0 else { continue }
            next[parts[0]] = v
        }
        gains = next
    }

    /// The volume [url]'s item plays at: its gain capped at 1 (AVAudioMix can't boost); 1 = no mix.
    func volume(for url: URL) -> Float {
        min(1, gains[Self.key(url)] ?? 1)
    }

    /// Sets (or clears) [item]'s audio mix for [url]: its gain, and while Sing is armed the live tap (SingLiveTap; the
    /// item keeps the one it was given, so a new gain table doesn't start its alignment over). The audio track loads
    /// first (a stream's tracks arrive with its header), then the mix is set; an item already gone by then is left
    /// alone. With Sing off an item that has no gain gets no mix, as before (a tap given earlier goes with it).
    func apply(to item: AVPlayerItem, url: URL) {
        let volume = volume(for: url)
        guard volume < 0.999 || SingTapControl.shared.armed else {
            item.audioMix = nil
            return
        }
        let asset = item.asset
        Task { @MainActor [weak item] in
            guard let tracks = try? await asset.loadTracks(withMediaType: .audio), let track = tracks.first,
                  let item else { return }
            // The table (or Sing) may have changed while the tracks loaded.
            let now = self.volume(for: url)
            let sing = SingTapControl.shared.armed
            guard now < 0.999 || sing else { item.audioMix = nil; return }
            let params = AVMutableAudioMixInputParameters(track: track)
            params.setVolume(now, at: .zero)
            if sing { params.audioTapProcessor = SingLiveTap.tap(for: item, key: Self.key(url)) }
            let mix = AVMutableAudioMix()
            mix.inputParameters = [params]
            item.audioMix = mix
        }
    }
}
