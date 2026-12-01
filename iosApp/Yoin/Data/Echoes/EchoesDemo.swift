#if DEBUG
import Foundation
import YoinShared

/// `-echoesDemo cards|row|fallback|hidden` (DEBUG, with the mock library): a sample 回响 day (Android EchoesSamples,
/// the proposal's October 25) for screenshots and QA. `cards`: three things written over the row of the rest; `row`:
/// anniversaries only; `fallback`: nothing on the day (Rediscover's mock picks under 回响); `hidden`: not even those.
enum EchoesDemo {
    static let profileId = "mock-profile"

    static var mode: String? {
        guard LaunchConfig.demoContent else { return nil }
        return UserDefaults.standard.string(forKey: "echoesDemo")
    }

    /// The section shows no fallback (`hidden`).
    static var hidesFallback: Bool { mode == "hidden" }

    @MainActor
    static func home(model: AppModel) -> HomeEchoes? {
        guard let mode, !model.store.isReal else { return nil }
        let day: EchoesDay
        switch mode {
        case "cards": day = sample()
        case "row": day = YoinEchoes.shared.day(today: today, writings: [], releases: anniversaries, listens: [])
        default: day = YoinEchoes.shared.day(today: today, writings: [], releases: [], listens: [])
        }
        let copy = EchoesCopy.of(day)
        var covers: [String: CoverPalette] = [:]
        for card in copy.all {
            if let ref = EchoesInputs.ref(card.albumKey), let a = MockLibrary.allAlbums.first(where: { $0.id.rawId == ref.rawId }) {
                covers[card.key] = a.palette
            }
        }
        return HomeEchoes(copy: copy, covers: covers, activeProfileId: profileId)
    }

    static var today: EchoDate { EchoDate(year: 2026, month: 10, day: 25) }
    private static var zh: Bool { Bundle.main.preferredLocalizations.first?.hasPrefix("zh") == true }

    private static func album(_ n: Int) -> Album { MockLibrary.allAlbums.first { $0.id.rawId == "al\(n)" } ?? MockLibrary.allAlbums[0] }
    private static func key(_ n: Int) -> String { "\(profileId)|mock|al\(n)" }

    private static func writing(_ id: String, _ kind: EchoWritingKind, _ year: Int32, _ n: Int, text: String? = nil,
                                track: String? = nil, score: Float? = nil) -> EchoWriting {
        let a = album(n)
        return EchoWriting(id: id, kind: kind, date: EchoDate(year: year, month: 10, day: 25), at: Int64(year) * 1000,
                           albumKey: key(n), albumName: a.title, artist: a.artist, coverKey: nil,
                           songKey: track.map { "\(profileId)|mock|al\(n)-t1-\($0)" }, trackTitle: track, text: text,
                           score: score.map { KotlinFloat(value: $0) }, positionMs: track == nil ? nil : KotlinLong(value: 153_000))
    }

    private static func release(_ n: Int, _ year: Int32) -> EchoRelease {
        let a = album(n)
        return EchoRelease(albumKey: key(n), albumName: a.title, artist: a.artist, coverKey: nil,
                           released: EchoDate(year: year, month: 10, day: 25))
    }

    private static var anniversaries: [EchoRelease] { [release(4, 2024), release(9, 2009), release(11, 2001), release(12, 2016)] }

    static func sample() -> EchoesDay {
        let writings = [
            writing("n1", .songnote, 2025, 1, text: zh
                ? "副歌那段贝斯像在慢慢走路，一步一步，不着急。听着听着，就想把这一天也走慢一点。"
                : "The bass in the chorus walks, one slow step at a time. Listening, I wanted the whole day to walk that slowly too.",
                track: "Slow Dance"),
            writing("r1", .review, 2024, 7, text: zh ? "一张关于末日的专辑，却温柔得像一场很长的拥抱。" : "An album about the end of the world, gentle as a long embrace."),
            writing("s1", .albumrating, 2024, 7, score: 8.6),
            writing("n2", .albumnote, 2021, 2, text: zh ? "第一次听到 Immaterial，整个人都亮了一下。" : "The first time Immaterial came on, everything lit up for a second."),
        ]
        let a = album(6)
        let listens = [EchoListen(date: EchoDate(year: 2023, month: 10, day: 25), albumKey: key(6), albumName: a.title,
                                  artist: a.artist, coverKey: nil, plays: 12, lastAt: 0)]
        return YoinEchoes.shared.day(today: today, writings: writings, releases: anniversaries, listens: listens)
    }
}
#endif
