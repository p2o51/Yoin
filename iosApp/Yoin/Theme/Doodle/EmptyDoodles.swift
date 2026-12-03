import SwiftUI

/// The empty, waiting and error states' doodles (Android ui/component/doodle/EmptyDoodles.kt, owner 2026-12-02:
/// "find other places it could go; draw separate ones"), in the hand of the Note page's doodles (`DoodleView`).
/// The path data, order, inks, weights and delays are Android's, mark for mark (`DoodleParityTests` reads them
/// off the Kotlin). Each says what its state is:
/// - `lyricsMissing`: a lyric sheet with its title and nothing under it but blank dashes, a pencil laid down at
///   the end of them (Now Playing's lyrics, no lyrics);
/// - `noResults`: a magnifier over an empty record sleeve, three dots in the lens (search found nothing);
/// - `emptyLibrary`: a record crate holding only its divider card (Library, a view with nothing in it);
/// - `offline`: a plug whose cable is cut on its way to a note, sparks at the cut (a page that could not load);
/// - `memories`: a blank polaroid taped up over an envelope, a caret on its caption (Memories, nothing kept yet);
/// - `emptyPlaylist`: a cassette with a blank label and an empty window (a playlist with no songs);
/// - `elsewhere`: two record sleeves, one passing its record over, three service dots on the other, arrows both
///   ways (the landing page for links to and from friends' music apps; `ElsewhereDoodle`).
enum EmptyDoodle: String, CaseIterable, Sendable {
    case lyricsMissing, noResults, emptyLibrary, offline, memories, emptyPlaylist, elsewhere

    /// Android's enum name (the parity test's key).
    var androidName: String {
        switch self {
        case .lyricsMissing: "LyricsMissing"
        case .noResults: "NoResults"
        case .emptyLibrary: "EmptyLibrary"
        case .offline: "Offline"
        case .memories: "Memories"
        case .emptyPlaylist: "EmptyPlaylist"
        case .elsewhere: "Elsewhere"
        }
    }

    // All coordinates are in the 260 × 170 box. Paper fills pop first, outlines draw round, writing and
    // details follow, motion ticks and sparkles last — the order the Note doodles draw in.
    var marks: [DoodleMark] {
        switch self {
        case .lyricsMissing: Self.lyricsMissingMarks
        case .noResults: Self.noResultsMarks
        case .emptyLibrary: Self.emptyLibraryMarks
        case .offline: Self.offlineMarks
        case .memories: Self.memoriesMarks
        case .emptyPlaylist: Self.emptyPlaylistMarks
        case .elsewhere: Self.elsewhereMarks
        }
    }

    private static let lyricsMissingMarks: [DoodleMark] = [
        // The sheet, tilted the other way from the Note page's sticky note.
        .fill("M50 20 C95 21 141 29 186 30 C184 70 179 109 178 148 C133 144 87 145 42 140 C45 100 46 59 50 20 Z", .paper, delayMs: 0),
        .line("M50 20 C95 21 141 29 186 30 C184 70 179 109 178 148", .secondary, DoodleWeight.outline, 100, long: true),
        .line("M178 148 C133 144 87 145 42 140 C45 100 46 59 50 20", .secondary, DoodleWeight.outline, 550, long: true),
        // The title, written; under it only blanks.
        .line("M64 48 C88 44 118 50 150 47", .primary, DoodleWeight.line, 1_000),
        .line("M62 78 C67 77.6 72 78.2 78 77.8", .outline, DoodleWeight.line, 1_300),
        .line("M90 78.4 C95 78 100 78.6 106 78.2", .outline, DoodleWeight.line, 1_400),
        .line("M118 78.6 C123 78.2 128 78.8 134 78.4", .outline, DoodleWeight.line, 1_500),
        .line("M60 104 C65 103.6 70 104.2 76 103.8", .outline, DoodleWeight.line, 1_600),
        .line("M88 104.4 C93 104 98 104.6 104 104.2", .outline, DoodleWeight.line, 1_700),
        // The pencil, laid down where the next line would start.
        .fill("M120 112 L129.7 97.9 L185.4 58.9 L192.2 68.7 L136.5 107.7 Z", .paper, delayMs: 1_850),
        .line("M120 112 L129.7 97.9 L185.4 58.9 L192.2 68.7 L136.5 107.7 L120 112", .secondary, DoodleWeight.outline, 1_900, long: true),
        .line("M129.7 97.9 L136.5 107.7", .secondary, DoodleWeight.outline, 2_300),
        .fill("M120 112 L126.2 110.4 L123.7 106.8 Z", .primary, delayMs: 2_350),
        .fill("M185.4 58.9 L192.2 68.7 L184 74.4 L177.2 64.6 Z", .tertiary, delayMs: 2_400),
        .line("M200 50 l7 -7", .tertiary, DoodleWeight.outline, 2_600),
        .line("M206 64 l10 -1", .tertiary, DoodleWeight.outline, 2_700),
    ]

    private static let noResultsMarks: [DoodleMark] = [
        // The sleeve, with its round die-cut and nothing in it.
        .fill("M40 28 C76 25 112 25 148 22 C150 58 151 96 154 132 C118 133 82 137 46 138 C44 102 42 64 40 28 Z", .paper, delayMs: 0),
        .line("M40 28 C76 25 112 25 148 22 C150 58 151 96 154 132", .secondary, DoodleWeight.outline, 100, long: true),
        .line("M154 132 C118 133 82 137 46 138 C44 102 42 64 40 28", .secondary, DoodleWeight.outline, 550, long: true),
        .line(.circle(cx: 97, cy: 80, r: 15), .outline, DoodleWeight.outline, 900),
        // The magnifier over its edge.
        .line("M160 66 C176.6 65 190 79.4 190 96 C190 112.6 176.6 126 160 126 C143.4 126 130 112.6 130 96 C130 79.4 143.4 66.6 160 66",
              .primary, DoodleWeight.ribbon, 1_100, long: true),
        .line("M182 118 C190 126 200 136 208 144", .secondary, DoodleWeight.bold, 1_800),
        .line("M142 90 C143 82 148 76 155 74", .tertiary, DoodleWeight.outline, 2_050),
        // Three dots in the lens: looked, nothing.
        .fill(.dot(x: 149, y: 101, r: 2.6), .outline, delayMs: 2_250),
        .fill(.dot(x: 160, y: 101, r: 2.6), .outline, delayMs: 2_350),
        .fill(.dot(x: 171, y: 101, r: 2.6), .outline, delayMs: 2_450),
        .line("M196 62 l8 -8", .tertiary, DoodleWeight.outline, 2_600),
        .line("M202 78 l10 -2", .tertiary, DoodleWeight.outline, 2_700),
    ]

    private static let emptyLibraryMarks: [DoodleMark] = [
        // Back rim and sides of the crate (behind everything).
        .line("M56 84 L76 62 C122 61 168 60 214 58 L200 80", .secondary, DoodleWeight.outline, 900, long: true),
        // The divider card, the only thing in it (its foot hidden by the front).
        .fill("M116 92 L119 52 L130 52 C131 44 134 41 140 41 L152 42 C157 42 159 46 159 53 L172 54 L169 94 Z", .paper, delayMs: 1_400),
        .line("M116 92 L119 52 L130 52 C131 44 134 41 140 41 L152 42 C157 42 159 46 159 53 L172 54 L169 94",
              .primary, DoodleWeight.line, 1_500, long: true),
        // The front.
        .fill("M56 84 C104 83 152 81 200 80 C199 102 197 124 196 146 C150 147 106 147 60 148 C59 126 57 106 56 84 Z", .paper, delayMs: 0),
        .line("M56 84 C104 83 152 81 200 80 C199 102 197 124 196 146", .secondary, DoodleWeight.outline, 100, long: true),
        .line("M196 146 C150 147 106 147 60 148 C59 126 57 106 56 84", .secondary, DoodleWeight.outline, 550, long: true),
        .line("M214 58 C213 80 211 102 210 124 L196 146", .secondary, DoodleWeight.outline, 1_250),
        .line("M58 120 C104 119 150 118 197 116", .outline, DoodleWeight.outline, 2_000),
        .line("M112 98 C124 96.6 140 96.6 152 97", .outline, DoodleWeight.bold, 2_150),
        // A sparkle over it, and dust.
        .fill(.sparkle(cx: 226, cy: 34, r: 10), .tertiary, delayMs: 2_350, rotation: 12),
        .line("M96 40 l-4 -9", .tertiary, DoodleWeight.outline, 2_500),
        .line("M82 50 l-9 -4", .tertiary, DoodleWeight.outline, 2_600),
    ]

    private static let offlineMarks: [DoodleMark] = [
        // The plug.
        .fill("M44 88 C53 87 61 87 70 86 C71 95 71 105 72 114 C63 115 55 115 46 116 C45 106 45 97 44 88 Z", .paper, delayMs: 0),
        .line("M44 88 C53 87 61 87 70 86 C71 95 71 105 72 114 C63 115 55 115 46 116 C45 106 45 97 44 88",
              .secondary, DoodleWeight.outline, 100, long: true),
        .line("M44 95 L30 95.5", .secondary, DoodleWeight.line, 650),
        .line("M45 108 L31 108.5", .secondary, DoodleWeight.line, 750),
        // Its cable, cut halfway; the rest of it runs on into the note.
        .line("M72 100 C86 100 90 82 104 84 C114 86 114 100 120 98", .primary, DoodleWeight.ribbon, 900, long: true),
        .line("M142 92 C150 88 152 112 166 114 C176 116 180 120 190 122", .primary, DoodleWeight.ribbon, 1_500, long: true),
        .fill("M190 124 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z", .secondary, delayMs: 2_000, rotation: -22),
        .line("M209 121 L208 76", .secondary, DoodleWeight.line, 2_100),
        .line("M208 76 C220 80 226 90 220 102", .secondary, DoodleWeight.line, 2_350),
        // Sparks at the cut.
        .line("M126 86 l-3 -9", .tertiary, DoodleWeight.outline, 2_550),
        .line("M131 96 l6 -1", .tertiary, DoodleWeight.outline, 2_650),
        .line("M136 104 l3 9", .tertiary, DoodleWeight.outline, 2_750),
    ]

    private static let memoriesMarks: [DoodleMark] = [
        // An envelope behind (it arrives after the polaroid, so it reads as tucked under it).
        .fill("M150 64 C177 66 203 70 230 72 C229 91 227 109 226 128 C199 126 173 124 146 122 C147 103 149 83 150 64 Z", .paper, delayMs: 1_300),
        .line("M150 64 C177 66 203 70 230 72 C229 91 227 109 226 128 C199 126 173 124 146 122 C147 103 149 83 150 64",
              .secondary, DoodleWeight.outline, 1_400, long: true),
        .line("M150 66 C163 77 177 88 190 98 C203 90 216 82 229 74", .secondary, DoodleWeight.outline, 1_800),
        // The polaroid, blank.
        .fill("M48 26 C85 23 121 21 158 18 C161 62 163 106 166 150 C129 153 93 155 56 158 C53 114 51 70 48 26 Z", .paper, delayMs: 0),
        .line("M48 26 C85 23 121 21 158 18 C161 62 163 106 166 150", .secondary, DoodleWeight.outline, 100, long: true),
        .line("M166 150 C129 153 93 155 56 158 C53 114 51 70 48 26", .secondary, DoodleWeight.outline, 550, long: true),
        .line("M60 36 C89 34 119 32 148 30 C150 59 152 89 154 118 C125 120 95 122 66 124 C64 95 62 65 60 36",
              .outline, DoodleWeight.outline, 900, long: true),
        // A bit of tape, a glint in the empty photo, and a caret on the caption, waiting.
        .fill("M88 13 L128 8 L130 24 L90 29 Z", .outline, delayMs: 2_000),
        .fill(.sparkle(cx: 126, cy: 58, r: 10), .tertiary, delayMs: 2_150, rotation: 12),
        .line("M236 58 l8 -8", .tertiary, DoodleWeight.outline, 2_300),
        .line("M242 74 l10 -2", .tertiary, DoodleWeight.outline, 2_400),
        .caret("M76 131 L77 147", .primary, DoodleWeight.line, 2_500),
    ]

    private static let emptyPlaylistMarks: [DoodleMark] = [
        // The cassette.
        .fill("M40 38 C98 36 156 34 214 32 C216 69 217 105 218 142 C160 144 102 146 44 148 C43 111 41 75 40 38 Z", .paper, delayMs: 0),
        .line("M40 38 C98 36 156 34 214 32 C216 69 217 105 218 142", .secondary, DoodleWeight.outline, 100, long: true),
        .line("M218 142 C160 144 102 146 44 148 C43 111 41 75 40 38", .secondary, DoodleWeight.outline, 550, long: true),
        .fill(.dot(x: 52, y: 48, r: 2.4), .outline, delayMs: 900),
        .fill(.dot(x: 203, y: 43, r: 2.4), .outline, delayMs: 950),
        // Its label, blank but for the line a name would go on.
        .line("M58 52 C104 50 150 48 196 46 C197 63 197 80 198 98 C152 99 106 101 60 102 C59 85 59 69 58 52",
              .secondary, DoodleWeight.outline, 1_050, long: true),
        .line("M72 80 C110 79 148 77 184 76", .outline, DoodleWeight.line, 1_550),
        // The window, its reels with no tape wound on them.
        .line("M90 112 C114 111 140 111 166 110 C167 116 167 122 168 128 C142 129 116 129 92 130 C91 124 91 118 90 112",
              .secondary, DoodleWeight.outline, 1_750),
        .line(.circle(cx: 110, cy: 120, r: 6.5), .primary, DoodleWeight.line, 2_050),
        .line(.circle(cx: 148, cy: 119.5, r: 6.5), .primary, DoodleWeight.line, 2_150),
        .line("M80 147 L88 134 C118 133 146 133 174 132 L182 145", .secondary, DoodleWeight.outline, 2_300),
        .line("M222 26 l8 -8", .tertiary, DoodleWeight.outline, 2_500),
        .line("M228 42 l10 -2", .tertiary, DoodleWeight.outline, 2_600),
    ]

    private static let elsewhereMarks: [DoodleMark] = [
        // A record half out of the left sleeve (behind it), on its way over.
        .fill(.dot(x: 106, y: 88, r: 26), .secondary, delayMs: 600),
        .line(.circle(cx: 106, cy: 88, r: 17), .outline, DoodleWeight.outline, 700),
        .fill(.dot(x: 106, y: 88, r: 6), .tertiary, delayMs: 800),
        .fill("M24 52 C52 49 78 47 106 44 C108 71 110 99 112 126 C85 129 57 131 30 134 C28 107 26 79 24 52 Z", .paper, delayMs: 0),
        .line("M24 52 C52 49 78 47 106 44 C108 71 110 99 112 126 C85 129 57 131 30 134 C28 107 26 79 24 52",
              .secondary, DoodleWeight.outline, 100, long: true),
        // The friend's sleeve, three service dots on it.
        .fill("M150 40 C177 43 205 45 232 48 C230 75 228 103 226 130 C199 127 171 125 144 122 C146 95 148 67 150 40 Z", .paper, delayMs: 950),
        .line("M150 40 C177 43 205 45 232 48 C230 75 228 103 226 130 C199 127 171 125 144 122 C146 95 148 67 150 40",
              .secondary, DoodleWeight.outline, 1_050, long: true),
        .fill(.dot(x: 171, y: 86, r: 4.5), .primary, delayMs: 1_550),
        .fill(.dot(x: 187, y: 87, r: 4.5), .secondary, delayMs: 1_650),
        .fill(.dot(x: 203, y: 88, r: 4.5), .tertiary, delayMs: 1_750),
        // Passed over, and passed back.
        .line("M66 34 C96 12 146 10 186 28", .primary, DoodleWeight.ribbon, 1_900, long: true),
        .line("M186 28 l-5 -9", .primary, DoodleWeight.ribbon, 2_400),
        .line("M186 28 l-10 2", .primary, DoodleWeight.ribbon, 2_450),
        .line("M194 144 C164 164 108 164 74 146", .tertiary, DoodleWeight.ribbon, 2_550, long: true),
        .line("M74 146 l10 -1", .tertiary, DoodleWeight.ribbon, 3_050),
        .line("M74 146 l4.5 9", .tertiary, DoodleWeight.ribbon, 3_100),
    ]
}

/// The Note page's empty state (Android NoteEmptyDoodle.kt, 2026-10-08 owner: a doodle instead of a prompt).
/// Three drawings, one picked at random per song:
/// - `stroke`: a wave pulled out of the playhead's dot that lands as a note — the progress wave's idea;
/// - `paper`: a tilted sticky note whose third line stops halfway, a caret waiting;
/// - `mark`: the app icon's three arrows sketched in a loose circle.
enum NoteDoodle: String, CaseIterable, Sendable {
    case stroke, paper, mark

    var androidName: String { rawValue.prefix(1).uppercased() + rawValue.dropFirst() }

    // All coordinates are in the 260 × 170 box (the approved web prototype's viewBox).
    var marks: [DoodleMark] {
        switch self {
        case .stroke: Self.strokeMarks
        case .paper: Self.paperMarks
        case .mark: Self.markMarks
        }
    }

    private static let strokeMarks: [DoodleMark] = [
        .fill("M25 104 a5 5 0 1 0 10 0 a5 5 0 1 0 -10 0 Z", .tertiary, delayMs: 0),
        .line("M30 104 C44 78 58 128 74 104 S102 78 116 104 S144 128 158 102 S184 80 198 100", .primary, 3.2, 250, long: true),
        .fill("M196 122 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z", .secondary, delayMs: 1_300, rotation: -22),
        .line("M215 119 L214 76", .secondary, 3, 1_400),
        .line("M214 76 C226 80 232 90 226 102", .secondary, 3, 1_700),
        .line("M232 66 l8 -8", .tertiary, 2.4, 2_000),
        .line("M240 80 l10 -2", .tertiary, 2.4, 2_100),
    ]

    private static let paperMarks: [DoodleMark] = [
        .fill("M56 26 L200 18 L208 132 L66 142 Z", .paper, delayMs: 0),
        .line("M56 26 L200 18 L208 132 L184 134", .secondary, 2.4, 100, long: true),
        .line("M184 134 L66 142 L56 26", .secondary, 2.4, 550, long: true),
        .line("M184 134 C186 124 190 116 207 114", .secondary, 2.4, 900),
        .line("M78 58 C108 52 146 56 182 50", .primary, 3, 1_150),
        .line("M80 82 C116 78 150 81 186 76", .primary, 3, 1_500),
        .line("M82 106 C98 103 112 105 126 102", .primary, 3, 1_850),
        .caret("M134 92 L135 114", .tertiary, 3, 2_150),
    ]

    private static let markMarks: [DoodleMark] = [
        .line("M66 96 C58 52 120 30 168 44 C210 56 214 116 176 134 C138 150 76 140 66 104", .outline, 2.4, 0, long: true),
        .line("M128 88 L88 56", .primary, 5, 600),
        .line("M88 56 L106 58", .primary, 5, 950),
        .line("M88 56 L91 74", .primary, 5, 1_050),
        .line("M128 88 L178 80", .secondary, 5, 1_200),
        .line("M178 80 L163 70", .secondary, 5, 1_550),
        .line("M178 80 L165 93", .secondary, 5, 1_650),
        .line("M128 88 L119 136", .tertiary, 5, 1_800),
        .line("M119 136 L108 123", .tertiary, 5, 2_150),
        .line("M119 136 L131 125", .tertiary, 5, 2_250),
    ]

    /// The song's doodle, picked "at random per song" (Android `remember(songId) { entries.random() }`), but
    /// stable for a song: the same song shows the same drawing when its page comes back.
    static func forSong(_ key: String) -> NoteDoodle {
        var h: UInt64 = 1469598103934665603 // FNV-1a: stable across launches, unlike hashValue
        for b in key.utf8 { h = (h ^ UInt64(b)) &* 1099511628211 }
        return allCases[Int(h % UInt64(allCases.count))]
    }
}

/// `doodle`, drawing itself in (still under Reduce Motion), at the box's aspect ratio.
struct EmptyStateDoodle: View {
    var doodle: EmptyDoodle
    var scheme: CoverScheme

    var body: some View {
        DoodleView(marks: doodle.marks, scheme: scheme, drawKey: doodle.rawValue)
    }
}

/// The doodle for the landing page about links between Yoin and friends' music apps (Android ElsewhereDoodle,
/// owner 2026-12-02): drawn over the 「新功能」 page's title.
struct ElsewhereDoodle: View {
    var scheme: CoverScheme

    var body: some View {
        EmptyStateDoodle(doodle: .elsewhere, scheme: scheme)
    }
}

/// An empty or error state's words under `doodle` (Android EmptyDoodleColumn): the doodle drops out where the
/// area offered can't hold it over `reserve`.
struct EmptyDoodleColumn<Content: View>: View {
    var doodle: EmptyDoodle
    var scheme: CoverScheme
    var reserve: CGFloat
    var widest: CGFloat = Doodle.maxWidth
    var spacing: CGFloat = 16
    var alignment: HorizontalAlignment = .center
    @ViewBuilder var content: Content

    var body: some View {
        DoodleColumn(marks: doodle.marks, scheme: scheme, drawKey: doodle.rawValue, reserve: reserve, widest: widest,
                     spacing: spacing, alignment: alignment) { content }
    }
}

/// The empty and error pages' one line, centred under a doodle (owner 2026-12-02: bodyLarge, onSurfaceVariant,
/// no panel behind it). Android EmptyState.
struct EmptyStateLine: View {
    var text: String
    var doodle: EmptyDoodle = .emptyLibrary
    var scheme: CoverScheme
    /// Room kept for the line (and some air) under the doodle (Android EmptyLineReserve).
    var reserve: CGFloat = 96

    var body: some View {
        EmptyDoodleColumn(doodle: doodle, scheme: scheme, reserve: reserve) {
            Text(text)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, 40)
        .transition(.opacity.animation(Yoin.effects))
    }
}

/// Debug: `-emptyDemo lyrics|library|error|memories|playlist|notes` shows that empty or failed state over the mock
/// content, for the doodles' screenshots. Release builds never show it.
enum EmptyDemo {
    static func on(_ kind: String) -> Bool {
        #if DEBUG
        UserDefaults.standard.string(forKey: "emptyDemo") == kind
        #else
        false
        #endif
    }
}
