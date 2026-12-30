#if DEBUG
import SwiftUI

/// QA screenshots of Open in Yoin (debug builds only): `-openInDemo <mode>` with `-screen home`.
///
/// - `hit` / `found`: the clipboard card for a Spotify song link, as a hit (a Spotify account) or found (none).
///   Its title, artist and cover are read live from the open.spotify.com page, as the app reads them without
///   a login; offline it falls back to the same words without a cover.
/// - `playlist`: a QQ Music playlist's card (made up, nothing read): no account to search it on, 加入收件箱 beside the button.
/// - `paste`: the card before the clipboard is read ("Link in clipboard", the system Paste button).
/// - `share-confirm`: the share extension's confirmation (YoinShare/ShareConfirmation.swift) over Home.
/// - `nolink`: after a paste with no music link in it ("No music link found").
/// - `settings`: Settings › Smart assist › Magic links & sharing.
@MainActor
enum OpenInDemo {
    static var mode: String? { UserDefaults.standard.string(forKey: "openInDemo") }

    static let link = OpenInLink.parse("https://open.spotify.com/track/003vvx7Niy0yvhvHt4a68B?si=demo")!
    static let fallback = MusicLinkMetadata(kind: .track, title: "Mr. Brightside", artist: "The Killers",
                                            album: "Hot Fuss", durationSec: 222)

    static func launch(_ model: AppModel) {
        guard let mode else { return }
        switch mode {
        case "settings":
            model.settingsDestination = .musicLinks
            model.path = [.settings]
        case "paste":
            Task {
                try? await Task.sleep(for: .milliseconds(1200))
                withAnimation(Yoin.spatial) { model.openIn.offerPaste() }
            }
        case "share-confirm", "share-nolink":
            // The share extension's confirmation as it shows over the app it was shared from.
            model.openIn.demoShareConfirm = true
        case "nolink":
            // What Paste shows when the clipboard held no music link, held long enough for a screenshot.
            model.openIn.noLinkHold = .seconds(60)
            Task {
                try? await Task.sleep(for: .milliseconds(1200))
                withAnimation(Yoin.spatial) { model.openIn.pasted("https://example.com/not-music") }
            }
        case "playlist":
            Task {
                try? await Task.sleep(for: .milliseconds(1200))
                guard let link = OpenInLink.parse("https://y.qq.com/n/ryqq/playlist/1000000001") else { return }
                withAnimation(Yoin.spatial) {
                    model.openIn.show(OpenInPrompt(serial: 1, link: link,
                                                   way: OpenInRouting.way(link, profiles: [], activeId: nil),
                                                   metadata: MusicLinkMetadata(kind: .playlist, title: "Late Trains", artist: "Mira Sol")))
                }
            }
        case "hit", "found":
            Task {
                let isHit = mode == "hit"
                let target: OpenInTarget = isHit
                    ? .hit(profileId: "demo", profileName: "Spotify", service: .spotify)
                    : .found(profileId: "nav", profileName: "Navidrome", service: .subsonic)
                let accounts = [
                    OpenInAccountChoice(profileId: target.profileId, displayName: target.profileName,
                                        service: target.service, isCurrent: true, directOpen: isHit),
                    OpenInAccountChoice(profileId: isHit ? "nav" : "demo",
                                        displayName: isHit ? "Navidrome" : "Spotify",
                                        service: isHit ? .subsonic : .spotify,
                                        isCurrent: false, directOpen: !isHit),
                ]
                let read = await model.openIn.lookup.metadata(link)
                try? await Task.sleep(for: .milliseconds(600))
                withAnimation(Yoin.spatial) {
                    model.openIn.show(OpenInPrompt(serial: 1, link: link, target: target,
                                                   metadata: read ?? fallback, accounts: accounts))
                }
            }
        default: break
        }
    }
}
#endif
