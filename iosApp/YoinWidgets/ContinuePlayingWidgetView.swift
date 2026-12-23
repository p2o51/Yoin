import AppIntents
import SwiftUI
import WidgetKit
#if WIDGET_RENDER_HARNESS
@testable import Yoin
#endif

/// Continue playing (继续播放; Android PlayWidget — the 11-23 redesign with the owner's 11-29 rules). With
/// nothing loaded it is the song the listener stopped on, "Continue playing from “album”" — Play carries on at that song and
/// second — and while something is loaded it is that song, with pause / play and next. No eyebrow label.
/// The owner's Android sizes map to iOS families (docs/platforms.md "Widgets"):
///  - Small = Android 2×2: a big cover on a Bun backing (Ghostish for a playlist), the pill over its corner.
///  - Medium = Android 4×2: the song over a strip of recent covers.
///  - Large = Android 4×4: the song, then recently played.
///  - Lock Screen rectangular = Android 1×4 (the strip) and circular = Android 1×2 (the key): albums only.
/// The keys run in the background (Spotify brings Yoin forward: App Remote needs it in front).
struct ContinuePlayingWidgetView: View {
    var entry: SnapshotEntry
    /// A render harness's size (WidgetKit's family can't be set from outside); nil reads the system's.
    var familyOverride: WidgetFamily? = nil
    @Environment(\.widgetFamily) private var systemFamily
    private var family: WidgetFamily { familyOverride ?? systemFamily }

    var body: some View {
        WidgetLookReader { look in
            content(look)
                .containerBackground(for: .widget) { Color(.systemBackground) }
        }
    }

    @ViewBuilder
    private func content(_ look: WidgetLook) -> some View {
        if let snapshot = entry.snapshot, let hero = PlayHero(snapshot) {
            switch family {
            case .accessoryCircular: PlayCircular(hero: hero)
            case .accessoryRectangular: PlayRectangular(hero: hero)
            case .accessoryInline: PlayInline(hero: hero)
            case .systemMedium: PlayMedium(hero: hero, recents: snapshot.recents)
            case .systemLarge: PlayLarge(hero: hero, recents: snapshot.recents)
            default: PlaySmall(hero: hero, look: look)
            }
        } else {
            switch family {
            case .accessoryInline: Text("Nothing played yet")
            case .accessoryCircular:
                ZStack {
                    AccessoryWidgetBackground()
                    Image(systemName: "play.fill").font(.title3)
                }
                .widgetURL(WidgetLink.app.url)
            default: WidgetEmptyView(text: "Nothing played yet", symbol: "play.circle")
            }
        }
    }
}

/// What Continue playing leads with: the song the player holds, else the resume point.
struct PlayHero {
    enum State { case resume, playing, paused }
    var state: State
    var title: String
    /// "Continue playing from “Titanic Rising”" while resuming a song; album · artist while one is loaded.
    var subtitle: String
    /// The same line for the albums-only Lock Screen strip: a playlist's song names its own album.
    var albumSubtitle: String
    var cover: String?
    /// The playlist's letter cover, when there is no [cover] (resuming; a loaded song shows its own cover).
    var letterCover: WidgetSnapshot.LetterCover?
    /// The song's album cover (the albums-only sizes).
    var albumCover: String?
    var isPlaylist: Bool
    var spotify: Bool
    var canSkip: Bool
    var link: URL

    init?(_ s: WidgetSnapshot) {
        let r = s.resumeOrLatest
        if let n = s.nowPlaying {
            state = n.isPlaying ? .playing : .paused
            title = n.title
            subtitle = [n.album, n.artist].filter { !$0.isEmpty }.joined(separator: " · ")
            albumSubtitle = subtitle
            cover = n.cover
            albumCover = n.cover
            isPlaylist = r?.entity == .playlist
            spotify = n.spotify
            canSkip = n.canSkip
            link = WidgetLink.nowPlaying.url
        } else if let r {
            state = .resume
            if let song = r.trackTitle {
                title = song
                subtitle = String(localized: "Continue playing from “\(r.title)”")
                albumSubtitle = String(localized: "Continue playing from “\(r.trackAlbum ?? r.title)”")
            } else {
                title = r.title
                subtitle = r.subtitle
                albumSubtitle = r.subtitle
            }
            cover = r.cover
            letterCover = r.cover == nil ? r.letterCover : nil
            albumCover = r.entity == .playlist ? r.trackAlbumCover : r.cover
            isPlaylist = r.entity == .playlist
            spotify = r.spotify
            canSkip = false
            link = WidgetLink.open(entity: r.entity, provider: r.provider, id: r.id).url
        } else {
            return nil
        }
    }

    var playing: Bool { state == .playing }
    var mainAction: WidgetPlaybackAction { state == .resume ? .resume : .toggle }
    var mainSymbol: String { playing ? "pause.fill" : "play.fill" }
    var mainLabel: Text { playing ? Text("Pause") : Text("Play") }
    var showsNext: Bool { state != .resume && canSkip }
}

/// The app's transport rule: English spells PLAY / PAUSE, every other language shows the symbol.
enum PlayWord {
    static var spells: Bool { (Bundle.main.preferredLocalizations.first ?? "en").hasPrefix("en") }
}

/// The pill key: PLAY / PAUSE (English) or the symbol, in Yoin's accent; the accent takes the tint in tinted mode.
private struct PlayPill: View {
    var hero: PlayHero
    var height: CGFloat
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Group {
            if hero.spotify {
                Button(intent: WidgetPlaybackInAppIntent(hero.mainAction)) { pill }
            } else {
                Button(intent: WidgetPlaybackIntent(hero.mainAction)) { pill }
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(hero.mainLabel)
    }

    private var pill: some View {
        ZStack {
            Capsule().fill(WidgetTone.accent(scheme)).widgetAccentable()
            if PlayWord.spells {
                Text(hero.playing ? "PAUSE" : "PLAY")
                    .font(.system(size: height * 0.42, weight: hero.playing ? .bold : .medium))
                    .tracking(hero.playing ? 0.5 : 0)
                    .foregroundStyle(WidgetTone.onAccent(scheme))
            } else {
                Image(systemName: hero.mainSymbol)
                    .font(.system(size: height * 0.42, weight: .semibold))
                    .foregroundStyle(WidgetTone.onAccent(scheme))
            }
        }
        .frame(width: height * 1.7, height: height)
    }
}

/// Next: a quiet round key, only while a song is loaded.
private struct NextKey: View {
    var hero: PlayHero
    var size: CGFloat

    var body: some View {
        if hero.spotify {
            WidgetKey(intent: WidgetPlaybackInAppIntent(.next), symbol: "forward.fill", size: size, prominent: false,
                      label: Text("Next track"))
        } else {
            WidgetKey(intent: WidgetPlaybackIntent(.next), symbol: "forward.fill", size: size, prominent: false,
                      label: Text("Next track"))
        }
    }
}

/// The title and the line under it; no eyebrow (owner 11-29). The title takes the tint in tinted mode.
private struct PlayWords: View {
    var hero: PlayHero
    var titleSize: CGFloat
    var titleLines = 1

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(hero.title)
                .font(.system(size: titleSize, weight: .semibold))
                .foregroundStyle(.primary)
                .lineLimit(titleLines)
                .widgetAccentable()
            if !hero.subtitle.isEmpty {
                Text(hero.subtitle)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Small (Android 2×2): a big cover on a Bun backing (Ghostish for a playlist) peeking out at its lower left,
/// the pill over its top-right corner, next at the lower right while a song is loaded.
private struct PlaySmall: View {
    var hero: PlayHero
    var look: WidgetLook
    @Environment(\.colorScheme) private var scheme

    /// The shape behind the cover: the accent, or a letter cover's own backdrop.
    private var backing: Color {
        if let l = hero.letterCover { return Color(argb: scheme == .dark ? l.backdropDark : l.backdrop) }
        return WidgetTone.accent(scheme).opacity(scheme == .dark ? 0.42 : 0.24)
    }

    var body: some View {
        GeometryReader { geo in
            let s = min(geo.size.width, geo.size.height)
            let cover = s * 0.7
            let back = s * 0.7
            ZStack(alignment: .topLeading) {
                WidgetBackdrop(kind: hero.isPlaylist ? .ghostish : .bun)
                    .fill(backing)
                    .widgetAccentable()
                    .frame(width: back, height: back)
                    .offset(x: 0, y: s - back)
                WidgetCover(file: hero.cover, letter: hero.letterCover, size: cover, radius: 8)
                    .offset(x: s * 0.13, y: s * 0.13)
                PlayPill(hero: hero, height: s * 0.24)
                    .offset(x: s - s * 0.24 * 1.7, y: s * 0.04)
                if hero.showsNext {
                    NextKey(hero: hero, size: s * 0.2)
                        .offset(x: s - s * 0.2, y: s - s * 0.2)
                }
            }
            .frame(width: s, height: s, alignment: .topLeading)
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .widgetURL(hero.link)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(Text(hero.title))
    }
}

/// Medium (Android 4×2, the owner's "correct as is"): the song — cover, words, keys — over a strip of recent covers.
private struct PlayMedium: View {
    var hero: PlayHero
    var recents: [WidgetSnapshot.Play]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .center, spacing: 12) {
                Link(destination: hero.link) {
                    HStack(spacing: 12) {
                        WidgetCover(file: hero.cover, letter: hero.letterCover, size: 64)
                        PlayWords(hero: hero, titleSize: 16)
                    }
                }
                if hero.showsNext { NextKey(hero: hero, size: 34) }
                PlayPill(hero: hero, height: 38)
            }
            Spacer(minLength: 8)
            if !recents.isEmpty {
                HStack(spacing: 0) {
                    ForEach(Array(recents.prefix(5).enumerated()), id: \.element.key) { i, r in
                        if i > 0 { Spacer(minLength: 8) }
                        Link(destination: WidgetLink.open(entity: r.entity, provider: r.provider, id: r.id).url) {
                            WidgetCover(file: r.cover, letter: r.letterCover, size: 46, radius: 5).accessibilityLabel(r.title)
                        }
                    }
                    if recents.count < 5 { Spacer(minLength: 0) }
                }
            }
        }
    }
}

/// Large (Android 4×4): the song, then recently played.
private struct PlayLarge: View {
    var hero: PlayHero
    var recents: [WidgetSnapshot.Play]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 14) {
                Link(destination: hero.link) { WidgetCover(file: hero.cover, letter: hero.letterCover, size: 108) }
                VStack(alignment: .leading, spacing: 0) {
                    Link(destination: hero.link) { PlayWords(hero: hero, titleSize: 17, titleLines: 2) }
                    Spacer(minLength: 6)
                    HStack(spacing: 10) {
                        PlayPill(hero: hero, height: 44)
                        if hero.showsNext { NextKey(hero: hero, size: 40) }
                    }
                }
                .frame(height: 108)
            }
            if !recents.isEmpty {
                Divider().padding(.top, 12).padding(.bottom, 8)
                Text("Recently Played")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(.secondary)
                    .padding(.bottom, 2)
                ForEach(recents.prefix(4), id: \.key) { r in
                    Link(destination: WidgetLink.open(entity: r.entity, provider: r.provider, id: r.id).url) {
                        HStack(spacing: 12) {
                            WidgetCover(file: r.cover, letter: r.letterCover, size: 40, radius: 5)
                            VStack(alignment: .leading, spacing: 0) {
                                Text(r.title).font(.subheadline.weight(.medium)).lineLimit(1)
                                Text(r.subtitle).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                        }
                        .frame(height: 48)
                    }
                }
            }
            Spacer(minLength: 0)
        }
    }
}

// MARK: Lock Screen

/// Circular (Android 1×2): the key itself, on the system's accessory backdrop.
private struct PlayCircular: View {
    var hero: PlayHero

    var body: some View {
        Group {
            if hero.spotify {
                Button(intent: WidgetPlaybackInAppIntent(hero.mainAction)) { circle }
            } else {
                Button(intent: WidgetPlaybackIntent(hero.mainAction)) { circle }
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(hero.playing ? Text("Pause") : Text("Continue playing"))
    }

    private var circle: some View {
        ZStack {
            AccessoryWidgetBackground()
            Image(systemName: hero.mainSymbol).font(.system(size: 24, weight: .semibold)).widgetAccentable()
        }
    }
}

/// Rectangular (Android 1×4, the strip): the song, "Continue playing from “album”" (albums only), a tap opens it.
private struct PlayRectangular: View {
    var hero: PlayHero

    var body: some View {
        HStack(alignment: .center, spacing: 6) {
            VStack(alignment: .leading, spacing: 0) {
                Text(hero.title).font(.headline).lineLimit(1).widgetAccentable()
                Text(hero.albumSubtitle).font(.caption).foregroundStyle(.secondary).lineLimit(2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: hero.mainSymbol).font(.system(size: 16, weight: .semibold))
        }
        .widgetURL(hero.link)
    }
}

/// Inline, above the clock: "▶ Andromeda".
private struct PlayInline: View {
    var hero: PlayHero

    var body: some View {
        Label {
            Text(hero.title)
        } icon: {
            Image(systemName: hero.mainSymbol)
        }
        .widgetURL(hero.link)
    }
}
