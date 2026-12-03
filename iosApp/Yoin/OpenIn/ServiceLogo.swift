import SwiftUI

/*
 * The music services' own logos, as brand artwork (AGENTS.md: brand marks stay in the app, they are not Yoin
 * Symbols; Android ui/brand/ServiceLogos.kt). For Share elsewhere's tiles, Settings › Smart assist › Magic links
 * and the landing's friends' apps step.
 *
 * Logos from Simple Icons (https://simpleicons.org, CC0 1.0; NOTICE, Settings › About › Open source licenses):
 * Spotify, Apple Music, TIDAL, LINE (for LINE MUSIC), NetEase Cloud Music and Deezer, as single-path SVG template
 * images in Assets.xcassets/ServiceLogos (the same paths as Android's res/drawable/ic_service_*.xml, vector data
 * kept), drawn in one colour. Simple Icons has no Amazon Music, Qobuz or QQ Music (its "QQ" is the messenger):
 * those keep a monogram until there is artwork Yoin may use.
 */
enum ServiceLogos {
    /// The service's logo in the asset catalog, or nil where Yoin has none (a monogram stands in).
    static func imageName(_ service: OpenInLink.Service) -> String? {
        switch service {
        case .spotify: "service-spotify"
        case .appleMusic: "service-apple-music"
        case .tidal: "service-tidal"
        case .lineMusic: "service-line-music"
        case .netEaseMusic: "service-netease-music"
        case .deezer: "service-deezer"
        case .amazonMusic, .qobuz, .qqMusic: nil
        }
    }

    /// The brand colour (Simple Icons' hex where it has the logo); nil for a black mark (TIDAL): the theme's ink.
    static func brandColor(_ service: OpenInLink.Service) -> Color? {
        switch service {
        case .spotify: Color(argb: 0xFF1ED760)
        case .appleMusic: Color(argb: 0xFFFA243C)
        case .lineMusic: Color(argb: 0xFF00C300)
        case .netEaseMusic: Color(argb: 0xFFD43C33)
        case .deezer: Color(argb: 0xFFA238FF)
        case .qqMusic: Color(argb: 0xFF31C27C)
        case .qobuz: Color(argb: 0xFF4A86F7)
        case .amazonMusic: Color(argb: 0xFF25D1DA)
        case .tidal: nil
        }
    }

    /// The stand-in letters for a service without a logo (as Settings › Smart assist › Magic links draws them).
    static func monogram(_ service: OpenInLink.Service) -> String {
        switch service {
        case .tidal: "T"
        case .qobuz: "Q"
        case .qqMusic: "QQ"
        case .netEaseMusic: "网" // i18n-allow: the app's own mark
        case .amazonMusic: "a"
        case .lineMusic: "L"
        case .deezer: "D"
        case .spotify, .appleMusic: ""
        }
    }

    /// How far the brand colour is pulled toward the theme's ink: a little in the dark, more in the light,
    /// where a bright green or red would glare (Android `serviceLogoInk`).
    static func inkPull(dark: Bool) -> Double { dark ? 0.08 : 0.28 }

    /// The logo's ink: the brand colour pulled toward [onSurface] until it reads on the surface; a black mark
    /// (TIDAL) takes the theme's ink.
    static func ink(_ service: OpenInLink.Service, onSurface: Color, dark: Bool) -> Color {
        guard let brand = brandColor(service) else { return onSurface }
        return brand.mix(with: onSurface, by: inkPull(dark: dark), in: .perceptual)
    }
}

/// The service's logo (or monogram) in [ink], [size] across. Decorative: the row or tile names the service.
struct ServiceLogo: View {
    let service: OpenInLink.Service
    let size: CGFloat
    let ink: Color

    var body: some View {
        Group {
            if let name = ServiceLogos.imageName(service) {
                Image(name)
                    .renderingMode(.template)
                    .resizable()
                    .scaledToFit()
                    .foregroundStyle(ink)
            } else {
                let monogram = ServiceLogos.monogram(service)
                Text(verbatim: monogram)
                    .font(YoinFont.font(size: size * (monogram.count > 1 ? 0.62 : 0.8), YoinFont.Axes(weight: 700)))
                    .foregroundStyle(ink)
                    .lineLimit(1)
                    .fixedSize()
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

#Preview {
    VStack(spacing: 16) {
        ForEach(OpenInLink.Service.allCases, id: \.self) { s in
            HStack {
                ServiceLogo(service: s, size: 28, ink: ServiceLogos.ink(s, onSurface: .black, dark: false))
                Text(s.rawValue)
            }
        }
    }
    .padding()
}
