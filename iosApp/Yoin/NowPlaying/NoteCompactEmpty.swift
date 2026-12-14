import SwiftUI

/// Android `NoteCompactEmpty` (prototype scenario 1): the collapsed Note pane with no notes yet. The Stroke doodle
/// draws itself beside a 写笔记 button that carries the live playhead (the moment a note would be filed at); the
/// doodle only where the button keeps one line beside it (≥ 380 pt wide and tall enough for the doodle). Under the
/// button, when the song is mentioned elsewhere, one quiet line says where (the newest place, and how many more).
struct NoteCompactEmpty: View {
    var scheme: CoverScheme
    /// False while the player is folded away: the stamp stops following the playhead.
    var live = true
    var backlinks: [NoteBacklink] = []
    var onOpenBacklink: ((NoteBacklink) -> Void)? = nil
    var onWrite: () -> Void

    var body: some View {
        GeometryReader { g in
            let doodleWidth = min(g.size.width * 0.36, 150)
            let doodleHeight = doodleWidth * (Doodle.box.height / Doodle.box.width)
            let showDoodle = g.size.width >= 380 && g.size.height >= doodleHeight
            HStack(alignment: .center, spacing: 16) {
                if showDoodle {
                    DoodleView(marks: NoteDoodle.stroke.marks, scheme: scheme, drawKey: "noteCompactEmpty")
                        .frame(width: doodleWidth, height: doodleHeight)
                }
                VStack(alignment: .leading, spacing: 10) {
                    NoteWriteButton(scheme: scheme, live: live, action: onWrite)
                    if let first = backlinks.first {
                        NoteCompactMentionedHint(first: first, more: backlinks.count - 1, scheme: scheme) {
                            onOpenBacklink?(first)
                        }
                    }
                }
            }
            .frame(width: g.size.width, height: g.size.height, alignment: .leading)
        }
    }
}

/// Android `MentionedHint` in `NoteCompactEmpty.kt`: quiet one- or two-line link to the newest backlink mentioning
/// the current song.
private struct NoteCompactMentionedHint: View {
    var first: NoteBacklink
    var more: Int
    var scheme: CoverScheme
    var action: () -> Void

    var body: some View {
        let (name, kind): (String, String) = switch first.source {
        case .songNote(_, _, let title, _, _, _, _):
            (title, String(localized: "notes_source_note", defaultValue: "note"))
        case .albumNote(_, _, let albumName, _):
            (albumName, String(localized: "notes_source_album_note", defaultValue: "album note"))
        case .review(_, let albumName, _):
            (albumName ?? "", String(localized: "notes_source_review", defaultValue: "review"))
        }
        let text: String = if more > 0 {
            String(format: String(localized: "notes_mentioned_in_more",
                                  defaultValue: "Mentioned in a %2$@ on %1$@, and %3$lld more"),
                   name, kind, Int64(more))
        } else {
            String(format: String(localized: "notes_mentioned_in",
                                  defaultValue: "Mentioned in a %2$@ on %1$@"),
                   name, kind)
        }
        Button(action: action) {
            HStack(alignment: .center, spacing: 8) {
                Group {
                    if let palette = ScrapBacklinkCard.palette(first.source) {
                        CoverArt(palette: palette, cornerRadius: 0)
                    } else {
                        scheme.surfaceContainerHighest.overlay {
                            YoinIcon("at", size: 12)
                                .foregroundStyle(scheme.onSurfaceVariant)
                        }
                    }
                }
                .frame(width: 20, height: 20)
                .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
                Text(text)
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            .frame(maxWidth: 260, alignment: .leading)
            .padding(.vertical, 2)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }
}

/// Android `NoteWriteButton`: a primaryContainer pill with a cookie-shaped pen badge in primary (a circle while
/// pressed, turning a quarter into place on arrival), "Write a note" and the live playhead. The pill pops in
/// (0.86 → 1, fading in with it); a press squeezes it.
struct NoteWriteButton: View {
    var scheme: CoverScheme
    var live = true
    var action: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var arrived = false
    @State private var turned = false
    @State private var taps = 0

    /// Android `BadgeTurnDelayMs`.
    private static let turnDelay: Duration = .milliseconds(900)

    var body: some View {
        Button {
            taps += 1
            action()
        } label: {
            PlaybackPosition(live: live) { position, _ in
                let stamp = NotesStore.formatPosition(Int64(position * 1000))
                label(stamp: stamp)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(Text("Write a note at \(stamp)"))
            }
        }
        .buttonStyle(NoteWriteButtonStyle(scheme: scheme, turn: turned || reduceMotion ? 0 : -90))
        .scaleEffect(arrived || reduceMotion ? 1 : 0.86)
        .opacity(arrived || reduceMotion ? 1 : 0)
        .sensoryFeedback(.impact(weight: .medium), trigger: taps)
        .task {
            withAnimation(Yoin.spatial) { arrived = true }
            try? await Task.sleep(for: Self.turnDelay)
            withAnimation(Yoin.slowSpatial) { turned = true }
        }
    }

    private func label(stamp: String) -> some View {
        HStack(spacing: 10) {
            // The badge is drawn by the style (it morphs with the press); this is its room.
            Color.clear.frame(width: 36, height: 36)
            Text("Write a note")
                .yoinRole(Tokens.type.titleSmall)
                .foregroundStyle(scheme.onPrimaryContainer)
                .lineLimit(1)
                .fixedSize()
            Text(stamp)
                .yoinRole(Tokens.type.labelLarge, weight: .semibold)
                .monospacedDigit()
                .foregroundStyle(scheme.onPrimaryContainer.opacity(0.72))
                .lineLimit(1)
                .fixedSize()
        }
        .padding(.leading, 6)
        .padding(.trailing, 16)
        .padding(.vertical, 6)
        .background(scheme.primaryContainer, in: Capsule())
        .contentShape(.capsule)
    }
}

/// The pill's press (Android `elasticPress` + `rememberPressMorphShape`): it squeezes a little and its badge's
/// Cookie9Sided rounds into a circle while held.
private struct NoteWriteButtonStyle: ButtonStyle {
    var scheme: CoverScheme
    var turn: Double

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .overlay(alignment: .leading) {
                ZStack {
                    LandingCookie(depth: configuration.isPressed ? 0 : 0.16)
                        .fill(scheme.primary)
                    YoinIcon("edit_note", size: 20)
                        .foregroundStyle(scheme.onPrimary)
                        .rotationEffect(.degrees(-turn))
                }
                .frame(width: 36, height: 36)
                .rotationEffect(.degrees(turn))
                .padding(.leading, 6)
                .animation(Yoin.spatialFast, value: configuration.isPressed)
                .allowsHitTesting(false)
            }
            .scaleEffect(configuration.isPressed ? 0.94 : 1)
            .animation(Yoin.spatialFast, value: configuration.isPressed)
            .pointerHighlight(.lift)
    }
}
