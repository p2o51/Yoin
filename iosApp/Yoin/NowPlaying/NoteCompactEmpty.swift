import SwiftUI

/// Android `NoteCompactEmpty` (prototype scenario 1): the collapsed Note pane with no notes yet. The Stroke doodle
/// draws itself beside a 写笔记 button that carries the live playhead (the moment a note would be filed at); the
/// doodle only where the button keeps one line beside it (≥ 380 pt wide and tall enough for the doodle).
///
/// Not ported: Android's quiet "Mentioned in a note on …" line under the button needs song-level backlinks, which iOS
/// doesn't have yet (`NoteBacklinks` is album-level).
struct NoteCompactEmpty: View {
    var scheme: CoverScheme
    /// False while the player is folded away: the stamp stops following the playhead.
    var live = true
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
                NoteWriteButton(scheme: scheme, live: live, action: onWrite)
            }
            .frame(width: g.size.width, height: g.size.height, alignment: .leading)
        }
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
