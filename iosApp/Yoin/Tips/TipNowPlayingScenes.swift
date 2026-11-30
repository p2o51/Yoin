import SwiftUI
import YoinShared

/*
 * Now Playing on the demo phone (Android ui/tips/TipNowPlayingScenes.kt): the app's own player column
 * (`NowPlayingView(demo:)`: top bar, cover, rating bar and heart, tabs, lyrics, transport with the wave
 * progress bar, the title and the pills) at the heights its budget gives a phone of this size, in the made-up
 * song's cover colours. Its sheet is the song sheet's own body (TipSongSheet.swift).
 */

/// The player over [demo]: its playhead moves while [playing], a quarter second at a time like the engine's.
struct DemoNowPlaying: View {
    var demo: NowPlayingDemo
    var playing: Bool
    @Namespace private var namespace

    /// The playhead's tick (Android PlayheadTickMs).
    static let tickMs = 250

    var body: some View {
        NowPlayingView(npNamespace: namespace, panel: true, demo: demo)
            // Never the shell's pill ⇄ page morph: this page flies nowhere.
            .environment(\.npMorph, nil)
            .safeAreaPadding(.top, DemoPhoneMetrics.statusBar)
            .onChange(of: playing, initial: true) { _, on in demo.isPlaying = on }
            .task(id: playing) {
                guard playing else { return }
                while !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(Self.tickMs))
                    demo.advance(by: Double(Self.tickMs) / 1000)
                }
            }
    }
}

// MARK: - Shuffle and repeat

/// The play-mode button in its place in the transport: tap through the modes, hold to split it, then each
/// half on its own.
struct PlayModesDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var demo = TipDemo.nowPlaying()

    /// Where the split button's halves are across it (shuffle | repeat).
    static let shuffleFx: CGFloat = 0.27
    static let repeatFx: CGFloat = 0.73

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            demo.split = false
            demo.shuffle = false
            demo.repeatMode = .all
            try await DemoTiming.delay(300)
            try await finger.moveTo("mode")
            try await finger.tap { demo.cyclePlayMode() }
            try await DemoTiming.delay(600)
            try await finger.tap { demo.cyclePlayMode() }
            try await DemoTiming.delay(600)
            try await finger.hold { demo.split = true }
            try await DemoTiming.delay(250)
            try await finger.moveTo("mode", fx: Self.shuffleFx)
            try await finger.tap {
                demo.splitTouches += 1
                demo.shuffle.toggle()
            }
            try await DemoTiming.delay(500)
            try await finger.moveTo("mode", fx: Self.repeatFx)
            try await finger.tap {
                demo.splitTouches += 1
                demo.repeatMode = demo.repeatMode.next
            }
            try await finger.lift()
            // Left alone, the halves merge back.
            try await DemoTiming.delay(Int(PlayModeButton.holdSeconds * 1000) + 600)
        }) {
            DemoNowPlaying(demo: demo, playing: playing)
        }
    }
}

// MARK: - Tap cover to Focus

/// Tap the cover: Focus, as the page's budget lays it out (the top bar, the rating column, the tabs and the
/// pills step away, the cover grows and its colours bloom behind it); tap it again and the player is back.
/// On the 20:9 phone: a 16:9 screen keeps the cover's size in focus.
struct FocusCoverDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var demo = TipDemo.nowPlaying()

    var body: some View {
        DemoPhone(playing: playing, tall: true, scheme: scheme, script: { finger in
            demo.focused = false
            try await DemoTiming.delay(600)
            try await finger.moveTo("cover", fy: 0.45)
            try await finger.tap { demo.focused = true }
            try await finger.lift()
            try await DemoTiming.delay(2_400)
            try await finger.moveTo("cover", fy: 0.45)
            try await finger.tap { demo.focused = false }
            try await finger.lift()
            try await DemoTiming.delay(1_400)
        }) {
            DemoNowPlaying(demo: demo, playing: playing)
        }
    }
}

// MARK: - Clear a rating

/// Hold the rating bar: the heart under it turns into the clear button. Slide the score down to 0.0 and on, onto
/// the button, and let go there: the bar is empty again — not rated, which is not 0.0 (Android RatingClearDemo).
struct ClearRatingDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var demo = TipDemo.nowPlaying()

    /// The score before it is cleared.
    static let score: Double = 7.6

    /// The score stepping down to 0.0 a frame at a time, as the bar does under a finger.
    static func slide(_ demo: NowPlayingDemo, from score: Double, ms: Int) async throws {
        let duration = Double(ms) / 1000 / LaunchConfig.animationSpeed
        let start = ContinuousClock.now
        while true {
            let elapsed = (ContinuousClock.now - start).components
            let t = min(1, (Double(elapsed.seconds) + Double(elapsed.attoseconds) / 1e18) / max(duration, 0.001))
            demo.rating = ((score * (1 - t)) * 10).rounded() / 10
            if t >= 1 { return }
            try await Task.sleep(for: .milliseconds(17))
        }
    }

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            let clear = demo.ratingClear
            clear.reset()
            demo.rating = Self.score
            try await DemoTiming.delay(900)
            try await finger.moveTo("rating", fy: 1 - Self.score / 10 + 0.04)
            try await finger.pressAndHold()
            // Held a beat: the heart turns into the clear button.
            clear.arm()
            try await DemoTiming.delay(500)
            // The score slides down to 0.0 with the finger…
            async let slid: Void = Self.slide(demo, from: Self.score, ms: 600)
            try await finger.moveTo("rating", fy: 0.98)
            try await slid
            try await DemoTiming.delay(300)
            // …and on, onto the button: the bar shows empty.
            try await finger.moveTo("clearRating", fy: 0.4)
            clear.over = true
            try await DemoTiming.delay(900)
            // Let go there: not rated.
            withAnimation(Yoin.spatial) { demo.rating = nil }
            clear.reset()
            try await finger.release()
            try await finger.lift()
            try await DemoTiming.delay(2_200)
        }) {
            DemoNowPlaying(demo: demo, playing: playing)
        }
    }
}

// MARK: - Song options, Keep screen on

/// Long-press the cover: the playing song's sheet; with [keepScreenOn], switch Keep screen on in it.
struct CoverMenuDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    var keepScreenOn: Bool
    @State private var demo = TipDemo.nowPlaying()
    @State private var open = false
    @State private var awake = false

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            open = false
            awake = false
            try await DemoTiming.delay(300)
            try await finger.moveTo("cover", fy: 0.45)
            try await finger.hold { open = true }
            if keepScreenOn {
                // The sheet is up and laid out before the finger looks for its last row.
                try await DemoTiming.delay(500)
                try await finger.moveTo("keep", fx: 0.86)
                try await finger.tap { awake.toggle() }
                try await DemoTiming.delay(1_200)
            } else {
                try await finger.lift()
                try await DemoTiming.delay(1_800)
            }
            // On the cover above the sheet.
            try await finger.moveTo("cover", fy: 0.3)
            try await finger.tap { open = false }
            try await DemoTiming.delay(500)
        }) {
            DemoSheetStage(open: open, onDismiss: { open = false }) {
                DemoNowPlaying(demo: demo, playing: playing)
            } sheet: {
                DemoSongSheet(track: PlaylistEntry(album: demo.album, track: demo.track), scheme: scheme, nowPlaying: true,
                              onDismiss: { open = false }) {
                    TrackMenuToggleRow(label: String(localized: "Keep screen on"), icon: "light_mode", scheme: scheme,
                                       isOn: Binding(get: { awake }, set: { on in withAnimation(Yoin.spatialFast) { awake = on } }))
                        .demoTarget("keep")
                }
            }
            .onAppear { demo.onCoverHold = { open = true } }
        }
    }
}

// MARK: - Notes pin the second

/// Write keeps the second it was tapped at as the note's anchor; scrubbing the wave progress bar back across
/// it, the bar catches there and its bubble reads Note (WavyProgressBar's note anchors). The scrub is acted
/// out on the bar (`NowPlayingDemo.scrub`), a frame at a time, as a finger's would be.
struct NoteMomentsDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var demo = TipDemo.nowPlaying()

    /// How far past the anchor the scrub starts, and where it ends before it (fractions of the bar; Android).
    static let scrubFrom: Double = 0.14
    static let scrubPast: Double = 0.05
    /// Where on the bar's 40-tall frame the line runs (it sits at the frame's foot).
    static let barFy: CGFloat = 0.85

    /// [from] to [to] along the drag's curve (FastOutSlowIn) over [ms], after the finger's touch-down.
    @MainActor
    static func scrub(_ demo: NowPlayingDemo, from: Double, to: Double, ms: Int) async throws {
        try await DemoTiming.delay(DemoTiming.dragDownMs)
        let curve = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0.4, y: 0), endControlPoint: UnitPoint(x: 0.2, y: 1))
        let frames = max(1, ms / 16)
        for i in 1...frames {
            try await DemoTiming.delay(16)
            demo.scrub = from + (to - from) * curve.value(at: Double(i) / Double(frames))
        }
    }

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            do {
                try await act(finger)
            } catch {
                // Stopped mid-scrub (the user took the phone): the bar lets go.
                withAnimation(.spring(duration: 0.3, bounce: 0)) { demo.scrub = nil }
                throw error
            }
        }) {
            DemoNowPlaying(demo: demo, playing: playing)
        }
    }

    private func act(_ finger: DemoFinger) async throws {
        demo.noteAnchorsMs = []
        demo.scrub = nil
        try await DemoTiming.delay(900)
        try await finger.moveTo("write")
        try await finger.tap { withAnimation(Yoin.spatial) { demo.write() } }
        try await DemoTiming.delay(1_600)
        guard let anchor = demo.noteAnchors.last else { return }
        let from = min(anchor + Self.scrubFrom, 1), to = max(anchor - Self.scrubPast, 0)
        let start = finger.at("progressBar", fx: from, fy: Self.barFy)
        try await finger.moveTo(x: start.x, y: start.y)
        withAnimation(.spring(duration: 0.35, bounce: 0.3)) { demo.scrub = from }
        let onNote = finger.at("progressBar", fx: anchor, fy: Self.barFy)
        async let bar: Void = Self.scrub(demo, from: from, to: anchor, ms: 1_100)
        try await finger.drag(toX: onNote.x, toY: onNote.y, ms: 1_100)
        try await bar
        // On the anchor the bar holds and its bubble reads Note.
        try await DemoTiming.delay(1_100)
        let past = finger.at("progressBar", fx: to, fy: Self.barFy)
        async let leave: Void = Self.scrub(demo, from: anchor, to: to, ms: 500)
        try await finger.drag(toX: past.x, toY: past.y, ms: 500)
        try await leave
        try await DemoTiming.delay(200)
        withAnimation(.spring(duration: 0.3, bounce: 0)) { demo.scrub = nil }
        try await finger.lift()
        try await DemoTiming.delay(1_600)
    }
}

// MARK: - Share cards

/// Share as cards: tap tabs (Lyrics -> About -> Note) and colour tones on a compact preview sheet.
struct ShareCardsDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var demo = TipDemo.nowPlaying()
    @State private var tab: ShareTab = .lyrics
    @State private var tone: ShareTone = .soft

    private var album: Album { TipDemo.albums[0] }

    private var render: ShareRender {
        let labels = ShareStrings.aboutLabels()
        let song = ShareSong(
            songId: "tip-song",
            title: TipDemo.trackTitles[0],
            artist: album.artist,
            coverArtUrl: nil,
            albumName: album.title,
            durationMs: Int64(TipDemo.songSec) * 1000
        )
        let lyrics = ShareLyrics(
            lines: [
                ShareLyricLine(startMs: KotlinLong(value: 60_000), text: TipDemo.lyrics[2].text, translation: nil),
                ShareLyricLine(startMs: KotlinLong(value: 68_000), text: TipDemo.lyrics[3].text, translation: nil),
            ],
            passageStarts: [],
            showTranslation: false
        )
        let about = ShareAbout(
            credits: [
                ShareCredit(label: labels.lyricist, value: album.artist, ai: false, fact: false),
                ShareCredit(label: labels.year, value: "2024", ai: false, fact: true),
            ],
            heading: labels.review,
            paragraph: "Recorded in one late session with tape delay across the final chorus."
        )
        let note = ShareNote(
            noteId: "tip-note",
            content: "The guitar drops out right before the chorus.",
            positionMs: KotlinLong(value: 58_000),
            createdAt: 1_784_390_400_000
        )
        return ShareRender(content: ShareCardContent(song: song, lyrics: lyrics, about: about, note: note),
                           aiName: AiProviderName.current)
    }

    private var layout: ShareLayout {
        switch tab {
        case .lyrics: .lyricsposter
        case .about: .aboutquote
        case .note: .notetimeline
        default: .lyricsposter
        }
    }

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            tab = .lyrics
            tone = .soft
            try await DemoTiming.delay(700)
            try await finger.moveTo("shareTabAbout")
            try await finger.tap {
                withAnimation(Yoin.spatial) {
                    tab = .about
                    tone = .mist
                }
            }
            try await DemoTiming.delay(900)
            try await finger.moveTo("shareTabNote")
            try await finger.tap {
                withAnimation(Yoin.spatial) {
                    tab = .note
                    tone = .paper
                }
            }
            try await DemoTiming.delay(800)
            try await finger.moveTo("shareToneVivid")
            try await finger.tap {
                withAnimation(Yoin.effects) { tone = .vivid }
            }
            try await DemoTiming.delay(1_800)
        }) {
            ZStack(alignment: .bottom) {
                DemoNowPlaying(demo: demo, playing: playing)

                VStack(spacing: 12) {
                    HStack(spacing: 6) {
                        tabPill(String(localized: "Lyrics"), target: "shareTabLyrics", selected: tab == .lyrics) {
                            tab = .lyrics
                            tone = .soft
                        }
                        tabPill(String(localized: "About"), target: "shareTabAbout", selected: tab == .about) {
                            tab = .about
                            tone = .mist
                        }
                        tabPill(String(localized: "Notes"), target: "shareTabNote", selected: tab == .note) {
                            tab = .note
                            tone = .paper
                        }
                    }

                    ShareImage(render: render, layout: layout, format: .card, tone: tone, scheme: scheme)
                        .scaleEffect(0.58, anchor: .top)
                        .frame(width: ShareMetrics.cardWidth * 0.58, height: 175, alignment: .top)
                        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                        .animation(Yoin.effects, value: tab)
                        .animation(Yoin.effects, value: tone)

                    HStack(spacing: 10) {
                        ForEach([ShareTone.soft, .mist, .vivid, .paper], id: \.name) { option in
                            let colors = option.colors(scheme, role: layout.tab.role)
                            Button {
                                withAnimation(Yoin.effects) { tone = option }
                            } label: {
                                Circle()
                                    .fill(colors.card)
                                    .overlay {
                                        if tone == option {
                                            Circle().strokeBorder(scheme.primary, lineWidth: 2)
                                        } else {
                                            Circle().strokeBorder(scheme.outlineVariant, lineWidth: 1)
                                        }
                                    }
                                    .frame(width: 24, height: 24)
                            }
                            .buttonStyle(.plain)
                            .demoTarget(option == .vivid ? "shareToneVivid" : "shareTone_\(option.name)")
                        }
                    }
                    .padding(.bottom, 6)
                }
                .padding(.horizontal, 16)
                .padding(.top, 16)
                .padding(.bottom, 12)
                .frame(maxWidth: .infinity)
                .background(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .fill(scheme.surfaceContainer)
                )
            }
        }
    }

    private func tabPill(_ label: String, target: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button {
            withAnimation(Yoin.spatial) { action() }
        } label: {
            Text(label)
                .yoinRole(Tokens.type.labelMedium, weight: .semibold)
                .foregroundStyle(selected ? scheme.onPrimaryContainer : scheme.onSurfaceVariant)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(
                    Capsule().fill(selected ? scheme.primaryContainer : scheme.surfaceContainerHigh)
                )
        }
        .buttonStyle(.plain)
        .demoTarget(target)
    }
}

// MARK: - Long-press note

/// Long-press a note in Now Playing to edit it, align its timestamp to now, or share it.
struct LongPressNoteDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var demo = TipDemo.nowPlaying()
    @State private var noteTime = "00:42"
    @State private var editorOpen = false

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            noteTime = "00:42"
            editorOpen = false
            try await DemoTiming.delay(800)
            try await finger.moveTo("npNoteCard")
            try await finger.hold {
                withAnimation(Yoin.spatial) { editorOpen = true }
            }
            try await finger.lift()
            try await DemoTiming.delay(900)
            try await finger.moveTo("npNoteAlign")
            try await finger.tap {
                withAnimation(Yoin.spatial) {
                    noteTime = "00:58"
                    editorOpen = false
                }
            }
            try await DemoTiming.delay(2_000)
        }) {
            ZStack(alignment: .bottom) {
                DemoNowPlaying(demo: demo, playing: playing)

                VStack(alignment: .leading, spacing: 12) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(noteTime)
                            .yoinRole(Tokens.type.labelMedium, weight: .semibold)
                            .monospacedDigit()
                            .foregroundStyle(scheme.onPrimaryContainer)
                        Text("The guitar drops out right before the chorus")
                            .yoinRole(Tokens.type.bodyMedium)
                            .foregroundStyle(scheme.onPrimaryContainer)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
                    .background(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(scheme.primaryContainer)
                    )
                    .contentShape(.rect)
                    .onLongPressGesture(minimumDuration: 0.4) {
                        withAnimation(Yoin.spatial) { editorOpen = true }
                    }
                    .demoTarget("npNoteCard")

                    if editorOpen {
                        Button {
                            withAnimation(Yoin.spatial) {
                                noteTime = "00:58"
                                editorOpen = false
                            }
                        } label: {
                            HStack(spacing: 10) {
                                YoinIcon("edit_note", size: 18)
                                Text("00:58")
                                    .yoinRole(Tokens.type.labelLarge, weight: .semibold)
                                    .monospacedDigit()
                            }
                            .foregroundStyle(scheme.onSurface)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .fill(scheme.surfaceContainerHigh)
                            )
                        }
                        .buttonStyle(.plain)
                        .demoTarget("npNoteAlign")
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 18)
                .padding(.bottom, 22)
                .frame(maxWidth: .infinity)
                .background(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .fill(scheme.surfaceContainer)
                )
            }
        }
    }
}

// MARK: - Sing mode

/// Sing mode: tap the microphone in lyrics to turn down vocals and slide vocal volume.
struct SingModeDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var demo = TipDemo.nowPlaying()
    @State private var singActive = false
    @State private var vocalPos: Float = SingGainCurve.defaultSlider

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            singActive = false
            vocalPos = SingGainCurve.defaultSlider
            try await DemoTiming.delay(800)
            try await finger.moveTo("singMicBtn")
            try await finger.tap {
                withAnimation(Yoin.spatial) {
                    singActive = true
                    vocalPos = 0.25
                }
            }
            try await DemoTiming.delay(2_200)
        }) {
            ZStack(alignment: .bottomLeading) {
                LyricLinesView(
                    lines: demo.lyrics.map(\.text),
                    active: max(demo.activeLyric, 0),
                    anchor: 0.36,
                    primary: scheme.primary,
                    onSurfaceVariant: scheme.onSurfaceVariant
                )
                .padding(.horizontal, 24)
                .padding(.top, DemoPhoneMetrics.statusBar + 20)
                .padding(.bottom, 88)

                SingLyricsCapsuleKey(
                    phase: singActive ? .active : .off,
                    level: vocalPos,
                    scheme: scheme,
                    haptics: false,
                    onToggle: {
                        withAnimation(Yoin.spatial) {
                            singActive.toggle()
                            if singActive { vocalPos = 0.25 }
                        }
                    },
                    onLevelChange: { vocalPos = $0 },
                    onExit: {
                        withAnimation(Yoin.spatial) { singActive = false }
                    }
                )
                .demoTarget("singMicBtn")
                .padding(.horizontal, 24)
                .padding(.bottom, 22)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(scheme.surfaceContainerHigh)
            .onChange(of: playing, initial: true) { _, on in demo.isPlaying = on }
            .task(id: playing) {
                guard playing else { return }
                while !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(DemoNowPlaying.tickMs))
                    demo.advance(by: Double(DemoNowPlaying.tickMs) / 1000)
                }
            }
        }
    }
}
