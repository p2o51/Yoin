import SwiftUI
import YoinShared

/// Now Playing, ported from Android's phone layout (`CompactPlayingContent` in
/// NowPlayingScreen.kt, heights from NowPlayingBudget.kt, transport from
/// PlaybackControls.kt, pills from BottomPills.kt). Every number is cited in
/// iosApp/docs/fidelity-home-np.md.
///
/// iOS adaptations: the page grows out of the bar's pill; its background is
/// frosted glass over the current, previous and next albums' colors; the
/// transport buttons and the heart are tinted Liquid Glass, and the lyrics run
/// on underneath them. Drag down or tap ⌄ to collapse.
///
/// Open / close morph (phone): the shell mounts this view at the pill's
/// frames with `open == false`, then springs `open` on; closing springs it
/// off and unmounts when the spring lands. The surface, cover and title are
/// matched to the pill (whoever is "open" is the geometry source), so they
/// grow out of it and shrink back into it; the rest fades.
struct NowPlayingView: View, Equatable {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    var npNamespace: Namespace.ID
    /// iPad side panel: no sheet morph, no drag-to-dismiss.
    var panel = false
    /// Phone: the shell's pill ⇄ page morph hosts this page (it draws the
    /// background, owns the drag-down and flies the cover / title).
    @Environment(\.npMorph) private var npMorph
    @Environment(\.npPageLayout) private var npPageLayout
    @Environment(\.npCoordinateSpace) private var npSpace
    /// Morph target: true = the full page, false = folded into the bar's pill.
    var open = true
    /// The tip page's demo phone (NowPlayingDemo.swift): the phone column over a made-up song. The page
    /// reads [demo] where it reads the engine and the account, opens no sheet or page, and writes nothing;
    /// its play-mode button and its cover answer in [demo]. Pass `panel: true` with it.
    var demo: NowPlayingDemo? = nil

    /// Its inputs; state, environment and the model it observes update it as usual.
    nonisolated static func == (a: NowPlayingView, b: NowPlayingView) -> Bool {
        a.npNamespace == b.npNamespace && a.panel == b.panel && a.open == b.open && a.demo === b.demo
    }

    @State private var dragY: CGFloat = 0
    @State private var tab = 0
    /// Android's detail HorizontalPager: a horizontal drag across the page
    /// moves Lyrics / About / Note under the finger (points, + = toward the
    /// previous page); the tabs and the bar under the page follow it.
    @State private var pagerDrag: CGFloat = 0
    @State private var pagerWidth: CGFloat = 1
    /// Android NowPlayingStageMode (NowPlayingStage.swift): compact, the
    /// expanded detail page, or the focused cover.
    @State private var stage: NowPlayingStage = .compact
    /// The expanded page was opened from focus: stepping back returns to focus, not to the resting
    /// player (Android NowPlayingViewModel.expandedFromFocus, owner 2026-11-03: expanded → focus → normal).
    @State private var expandedFromFocus = false
    /// F7 (Android FocusEntryGate): Focus entry requested while the open morph is in flight waits
    /// until `npMorph.inFlight` settles, and is dropped if the morph begins closing.
    @State private var pendingFocusEntry = false
    /// This player's ⌘[ registration with the shell (NowPlayingStageBack.token).
    @State private var backToken = UUID()
    /// The expanded Note page's order (Android NoteSortMode).
    @State private var noteSort: NotesStore.SortMode = .timeline
    @State private var rating: Double? = 6.3
    @State private var favorite = true
    /// 收进资料库's sheet, for the Inbox entry whose own audio plays (Inbox phase 2).
    @State private var keepRequest: NowPlayingTemporaryUI?
    /// One "hands on the controls" state for rating, heart, transport and
    /// the progress bar: while it is on, the progress bar sits in glass.
    /// `-screen np-touch` starts with it (and a held rating) on.
    @State private var interacting = LaunchConfig.baseScreen == "np-touch"
    @State private var ratingHeld = LaunchConfig.baseScreen == "np-touch"
    /// The song a held rating gesture belongs to (set on touch-down).
    @State private var ratingTarget: PlayableTrack?
    /// The rating column's clear button (RatingClear.swift): armed and over are read only by the bar and the
    /// slot, never by this view's body.
    @State private var ownRatingClear = RatingClearTarget()
    @State private var touching: Set<String> = []
    /// The progress bar is (or was last) the control touched.
    @State private var scrubbing = false
    @State private var release: Task<Void, Never>?
    @State private var airPlay = AirPlayRouteTrigger()
    /// The note composer (the Write pill) and its draft: words, and the
    /// song moment they are filed at.
    @State private var composing = false
    @State private var draft = ""
    @State private var draftAnchorMs: Int64?
    /// Editing a saved note (the Note page's long-press Edit): the composer
    /// holds its words and moment; Save writes them back, Cancel leaves it.
    /// A new note's unsaved draft waits in `parkedDraft` meanwhile.
    @State private var editingNoteId: String?
    /// A note emptied in the write bar and saved: the Note page deletes it with Undo.
    @State private var noteDeleteRequest: SongNote?
    @State private var parkedDraft: (words: String, anchorMs: Int64?, target: NoteTarget?)?
    /// The song the draft is written FOR (Android NoteDraft.target): bound
    /// with its moment when writing begins, held across a skip until saved,
    /// cleared or re-aligned to now. Save files it there, not on whatever
    /// plays by then.
    @State private var draftTarget: NoteTarget?
    /// The kept draft is going back in: its song and moment stand (no re-align to now).
    @State private var restoringDraft = false
    @State private var notesSaved = 0
    /// The write bar's keyboard (the note editor is a UIKit text view: a plain flag, not a FocusState).
    @State private var composerFocused = false
    /// The Ask Gemini bar's question (Android `AskGeminiBar` draft) and its field.
    @State private var askDraft = ""
    /// What the open Ask card's @ button attached to the question (YOI-94); emptied with the draft.
    @State private var askAttached: Set<AskAttachment> = []
    /// Apple Intelligence's follow-up questions for the About on show (Android nanoFollowUps); empty until made.
    @State private var aiFollowUps: [String] = []
    @FocusState private var askFieldFocused: Bool
    /// The page's geometry before the keyboard came up (see `page`).
    @State private var frozenGeometry: PageGeometry?
    /// Latest pre-keyboard geometry kept off the render path so morph frames don't invalidate `body`.
    @State private var restGeometry = GeometryBox()
    @State private var keyboardHeight: CGFloat = 0
    /// The phone morph's keyboard rise (safe area, on the keyboard's own animation); nil on iPad.
    @Environment(\.npKeyboardRise) private var keyboardRise
    /// Stays true until `keyboardDidHideNotification` fires so `frozenGeometry` is never released
    /// while the keyboard is still animating down (which caused the docked cover to bounce big→small).
    @State private var keyboardVisible = false
    @State private var spotifyDevicesOpen = false
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    /// iPad round 2: where Queue and Devices pop over from (nil: their sheets). Two columns: the top bar's icons;
    /// the resting single column (the enlarged player, the side panel): the pills.
    private var popoverHost: NowPlayingPopoverHost? {
        guard demo == nil, AnchoredPopover.enabled(isPad: model.isPad, horizontal: horizontalSizeClass) else { return nil }
        return wide ? .topBar : stage == .compact ? .pills : nil
    }
    private var queuePopover: some View {
        QueueSheet()
            .frame(width: AnchoredPopover.queueSize.width, height: AnchoredPopover.queueSize.height)
            .ySolidSheet(scheme.surfaceContainerLow)
    }
    @ViewBuilder private var devicesPopover: some View {
        if let spotify = model.store.spotify {
            SpotifyDevicesSheet(spotify: spotify, scope: model.store.spotifyAccount?.scope, scheme: scheme)
                .frame(width: AnchoredPopover.devicesSize.width, height: AnchoredPopover.devicesSize.height)
        }
    }
    private var spotifySong: Bool { engineTrack?.provider == SpotifyMapping.provider && model.store.spotify != nil }
    /// The expanded Lyrics page (Android NowPlayingScreen's lyricsAutoScroll /
    /// lyricsRecenterTick and LyricsSelectionState): following the playhead,
    /// the Recenter key's tick, select mode and its pick, the editor and the
    /// share card.
    @State private var lyricsFollow = true
    @State private var lyricsRecenterTick = 0
    @State private var lyricsSelecting = false
    @State private var lyricsSelected: Set<Int> = []
    @State private var lyricsLimitNudge = 0
    @State private var lyricsEditing = false
    @State private var lyricsEditTarget: PlayableTrack?
    /// The open share sheet (Android ShareSheet): 歌词 / 关于 / 笔记, frozen when it opened.
    @State private var share: ShareSheetItem?
    /// The transport row is on screen (Android stageControlsLive): off once
    /// the expanded stage has settled over it, on as soon as it collapses.
    @State private var transportLive = true
    /// Offscreen pager neighbours (`About`, `Note`) mount once the open morph has settled
    /// (or immediately on horizontal drag) so frame 0 of prewarm/open only builds `Lyrics`.
    @State private var neighboursWarm = false
    /// FocusInk Metal stage warms once Now Playing has settled (or immediately if Focus is requested),
    /// keeping `MTKView` / `FocusInkEngine` setup off Frame 0 of the open morph.
    @State private var focusInkReady = false
    /// Android auto-immersive lyric tools (LyricToolsIdleState): stepping away (true from the start of the fade).
    @State private var lyricToolsIdle = false
    /// Faded all the way (Android LyricToolsIdleState.hidden, #334): only then do the keys stop taking taps and
    /// the first tap on their strip only wakes them. While they fade out they are still keys.
    @State private var lyricToolsHidden = false
    /// Bumps on every fade out and every return, so a fade that was interrupted can't mark the tools hidden later.
    @State private var lyricToolsFade = 0
    @State private var lyricToolsTouchedAt = Date()
    /// iPad Full in a Wide window (Android DualPane): the two-column player.
    /// Its resting stage is `.expanded` (the right column is the expanded page).
    @State private var wide = false
    /// Two-column focus's edge band: where the cover and the lyrics sit (global), and a tick per lyric line.
    @State private var bandCover: CGPoint = .zero
    @State private var bandLyrics: CGPoint?
    /// Latest global anchors kept off the render path outside Focus so open/close morph stays equatable.
    @State private var bandBox = BandAnchorBox()
    @State private var bandLineTick = 0
    /// Android focus at ease (PR #185): in two-column focus, FocusIdleMs
    /// without a touch while synced lyrics play; the transport's buttons and
    /// times step away, the progress bar stays.
    @State private var focusIdle = false
    /// The keys' glass is on the light or dark side of the picture's paper, not of the app's theme.
    @State private var inkGlassSide = false
    @State private var focusTouchedAt = Date()
    /// Focus v15 (FocusInk/): the ink pool stage behind the page; the layouts report into it and it hands back
    /// which of the cover, the lyric list and the room it draws (docs/FOCUS-V15.md, "iOS").
    @State private var focusInk = FocusInkHost()
    /// Cold Focus entry wait: user tapped Focus before `FocusInkStageView` finished its idle prewarm;
    /// holds `stage` at `.compact` (keeping the resting cover opaque) until `focusInk.drives` flips true
    /// (~60–80 ms) or the 400 ms safety timeout fires.
    @State private var waitingForFocusInk = false
    /// YOI-70: a progress-bar drag's time, which every lyric view, the times and Focus's stage show while it runs
    /// (and while its seek lands). Read through `PlaybackPosition` and `focusInk.position`.
    @State private var scrubPreview = NowPlayingScrubPreview()
    /// The mock snapshot's playhead for the stage (screenshots, the simulator without an account).
    @State private var focusMockClock: FocusInkMockClock?
    /// YOI-47: a double tap on the Focus cover only ever likes (FocusLikeGate).
    @State private var focusLikeGate = FocusLikeGate()
    /// YOI-84 (Android FavoriteButton onLongClick): holding the heart opens Saved in instead of toggling.
    @State private var heartLongPressed = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// VoiceOver / Switch Control send no touches to wake the lyric tools: they never step away then (Android #334).
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @Environment(\.accessibilitySwitchControlEnabled) private var switchControl
    /// Which way the lyric stream moves on a song change (forward in the queue = up).
    @State private var lyricsDirection = LyricsDirection()
    /// The room's lights (NowPlayingGlow.swift): the controls fire them, the layer behind the page draws them.
    @State private var glow = NowPlayingGlow()
    /// The queue position the lights last saw, for which way a song change went.
    @State private var glowIndex: Int?
    /// A play-mode tap here, so a change from elsewhere (lock screen, another device) lights nothing.
    @State private var modeTouchedAt = Date.distantPast

    /// The engine's song; nil = the mock snapshot (screenshots) as before.
    private var engineTrack: PlayableTrack? { demo == nil ? model.player.currentTrack : nil }
    /// The playing song, its album and the albums that one is linked to (album links), in the account in use's
    /// provider; nil when there is nothing to read (no song, no album, another provider's song).
    private var linkedSongsKey: String? {
        guard let t = engineTrack, let albumId = t.albumId, model.store.isReal, model.store.provider == t.provider
        else { return nil }
        let ids = AlbumLinkStore.shared.linkedTo(provider: t.provider, albumId: albumId)
        return "\(NowPlayingData.key(t))|\(albumId)|\(ids.joined(separator: ","))"
    }
    /// What the page shows: the engine's song (or the screenshots' mock); the demo phone's made-up one.
    private var playback: PlaybackSnapshot { demo?.snapshot ?? model.playback }
    private var data: NowPlayingData { .shared }
    private var about: SongAboutLoader { .shared }
    /// The Ask bar is open (its field over the keyboard).
    private var asking: Bool { about.askState == .focused }
    /// The keyboard is up for the composer or the Ask bar: the page keeps its geometry.
    private var keyboardOwned: Bool { composing || asking }
    /// Keep `frozenGeometry` pinned while the keyboard is up or still animating down.
    private var holdGeometry: Bool { keyboardOwned || keyboardVisible || frozenGeometry != nil }

    private var palette: CoverPalette { playback.album.palette }
    private var scheme: CoverScheme { CoverScheme(album: playback.album, dark: colorScheme == .dark) }
    /// The scheme of what stands on Focus v15's pool (the transport, the title, the artist): the picture's own ink.
    private var inkScheme: CoverScheme {
        guard inkOnControls, let keys = focusInk.keyInks, let title = focusInk.textTitle, let dim = focusInk.textDim
        else { return scheme }
        return scheme.focusInked(keys, title: title, dim: dim)
    }
    private var inkOnControls: Bool { inkFocus && focusInk.poolActive }
    /// The side of the light those stand in: the picture's paper in Focus, the app's theme outside it.
    private var inkDark: Bool { inkOnControls ? focusInk.keyInks?.dark ?? (colorScheme == .dark) : colorScheme == .dark }
    /// Full page. The radius stays under the iPhone's screen-corner radius
    /// (62 let Home peek out at the bottom corners); the display mask rounds
    /// the rest.
    private var baseShape: RoundedRectangle {
        RoundedRectangle(cornerRadius: lab.style("npBackground").cornerRadius ?? 44, style: .continuous)
    }
    private var lab: GlassLab { GlassLab.shared }
    private var brand: CoverScheme { .brand(dark: colorScheme == .dark) }
    // Glass parameters live in GlassLab (debug panel); its defaults are the
    // shipped values: transport/heart tint 55 %, colored shadow 18 %, glyph
    // contrast shadow 22 %, container spacing 3.

    var body: some View {
        if let demo {
            // The demo phone: the page alone, without the app's sheets, loads, drafts and keyboard.
            page
                .environment(\.demoPlayhead, demo.playhead)
                // The script (or a press on the cover) focuses it and brings it back.
                .onChange(of: demo.focused, initial: true) { _, on in
                    guard (stage == .focus) != on else { return }
                    withAnimation(Yoin.stageSettle) {
                        tab = NowPlayingDetailPage.lyrics.rawValue
                        stage = on ? .focus : .compact
                    }
                }
                // The script opens a page full screen (the lyrics, the Note page) and puts it back.
                .onChange(of: demo.page, initial: true) { _, page in
                    guard let page else { return }
                    tab = page.rawValue
                    stage = .expanded
                }
                .onChange(of: demo.editing) { _, id in
                    if let note = demo.notes.first(where: { $0.id == id }) {
                        startEditing(note)
                    } else if composing {
                        endEditing()
                    }
                }
                .onChange(of: demo.realignTaps) { _, _ in
                    withAnimation(Yoin.spatialFast) { draftAnchorMs = playheadMs }
                }
                .onChange(of: demo.saveTaps) { _, _ in
                    saveNote()
                    demo.editing = nil
                }
        } else {
            appBody
        }
    }

    private var appBody: some View {
        AnyView(withSheets)
            .onChange(of: engineTrack.map(NowPlayingData.key)) {
                // Android: another song, the Ask bar starts over.
                about.resetAsk()
                scrubPreview.reset()
                ratingTargetReplaced()
            }
            .onChange(of: draft) { old, new in draftChanged(from: old, to: new) }
            // The new note's draft outlives this view (C-F2): kept per account, back on the next open.
            .onAppear { restoreDraft() }
            .onChange(of: model.store.homeScope) { old, _ in
                // Another account: this one's words stay with it.
                NoteDraftStore.shared.save(keptDraft, scope: old)
                if editingNoteId == nil {
                    draft = ""
                    draftAnchorMs = nil
                    draftTarget = nil
                }
                restoreDraft()
            }
            .onChange(of: keptDraft) { _, kept in NoteDraftStore.shared.save(kept, scope: model.store.homeScope) }
            .task(id: lyricToolsAutoHides) { await trackLyricToolsIdle(lyricToolsAutoHides) }
            .task(id: focusAutoHides) { await trackFocusIdle(focusAutoHides) }
            // Any touch on the player re-arms the count (passive: it never
            // takes a touch from anything). Ignored while resident-closed.
            .background(TouchWatcher(
                onTouch: { if npMorph?.mounted != false { wakeLyricTools() } },
                onTouchAt: { if npMorph?.mounted != false { glow.touched(at: $0) } }
            ))
            // Isolated observer so `npMorph?.mounted`, `warming`, `inFlight`, `focusEntryReady`,
            // `closing`, and `focusInk.drives` transitions never rebuild `NowPlayingView.appBody`.
            .background {
                NowPlayingMorphLifecycleHost(
                    demo: demo != nil,
                    focusInk: focusInk,
                    neighboursWarm: $neighboursWarm,
                    focusInkReady: $focusInkReady,
                    pendingFocusEntry: $pendingFocusEntry,
                    waitingForFocusInk: $waitingForFocusInk,
                    onMountedChanged: { mounted in handleMorphMountedChanged(mounted) },
                    onPendingFocusReady: {
                        if npMorph?.inFlight == true { npMorph?.finishOpenForFocus() }
                        enterFocusWhenReady()
                    },
                    onFocusInkReady: { enterFocusImmediate() }
                )
            }
            .modifier(GlowWiring(glow: glow, playing: playback.isPlaying,
                                 songKey: engineTrack.map(NowPlayingData.key), reduceMotion: reduceMotion,
                                 onSongChange: glowSongChanged,
                                 lyricsArea: { glow.frame(.lyrics) }))
            .onAppear { glowIndex = model.player.currentIndex }
            .environment(scrubPreview)
    }

    private func handleMorphMountedChanged(_ mounted: Bool) {
        let slot: NowPlayingBackSlot = panel ? .panel : .full
        if mounted {
            if demo == nil {
                let token = backToken
                model.npStageBack[slot] = NowPlayingStageBack(token: token) { keyboardStageBack() }
                model.npKeyCommands[slot] = NowPlayingKeyCommandTarget(
                    token: token,
                    toggleFocus: { toggleFocusFromKeyboard() },
                    toggleLyrics: { toggleLyricsFromKeyboard() }
                )
                if let pending = model.pendingNPKeyCommand {
                    model.pendingNPKeyCommand = nil
                    switch pending {
                    case .focus: toggleFocusFromKeyboard()
                    case .lyrics: toggleLyricsFromKeyboard()
                    }
                }
            }
        } else {
            if model.npStageBack[slot]?.token == backToken { model.npStageBack[slot] = nil }
            if model.npKeyCommands[slot]?.token == backToken { model.npKeyCommands[slot] = nil }
            glow.stopAll()
            scrubPreview.reset()
            focusInk.resetForClose()
            pendingFocusEntry = false
            waitingForFocusInk = false
            var t = Transaction()
            t.disablesAnimations = true
            withTransaction(t) {
                if wide {
                    if stage != .expanded { stage = .expanded }
                } else if stage != .compact {
                    stage = .compact
                }
                expandedFromFocus = false
                if tab != NowPlayingDetailPage.lyrics.rawValue { tab = NowPlayingDetailPage.lyrics.rawValue }
                pagerDrag = 0
                composing = false
                editingNoteId = nil
                keyboardHeight = 0
                keyboardVisible = false
                frozenGeometry = nil
                leaveLyricsSelect(follow: true)
                about.resetAsk()
            }
        }
    }

    // MARK: Lights (NowPlayingGlow.swift)

    /// The lyrics are what the eye is on (Android lyricsPrimary): the Lyrics page expanded, beside the
    /// cover (two columns), or the small window when it holds more than one line.
    private var glowLyricsLead: Bool {
        guard shownTab == NowPlayingDetailPage.lyrics.rawValue else { return false }
        if wide { return true }
        if stage == .focus { return false }
        return stage == .expanded || (glow.frame(.lyrics)?.height ?? 0) > 80
    }

    private func glowSongChanged() {
        let i = model.player.currentIndex
        let forward = glowIndex.flatMap { last in i.map { $0 >= last } } ?? true
        glowIndex = i
        guard npMorph?.mounted != false else { return }
        glow.songChanged(forward: forward, lyricsLead: glowLyricsLead, inPlace: lyricsDirection.inPlace)
    }

    /// A finger on the wave bar: a light follows it (Android WaveGlow.scrub).
    private func glowScrub(_ fraction: Double?) {
        guard let f = fraction, let b = glow.frame(.progress) else {
            if glow.hold?.kind == .scrub { glow.setHold(nil) }
            return
        }
        glow.setHold(.init(kind: .scrub, point: CGPoint(x: b.minX + b.width * min(max(f, 0), 1), y: b.midY), bar: b))
    }

    /// The bar let go: a flash where the playhead landed.
    private func glowSeekReleased(_ fraction: Double) {
        glow.sought()
        guard let b = glow.frame(.progress) else { return }
        glow.glow(.seekRelease, at: CGRect(x: b.minX + b.width * min(max(fraction, 0), 1), y: b.midY, width: 0, height: 0))
    }

    /// The finger on the rating bar: a column up to it (Android drawGlowHold Rating).
    private func glowRatingHold(_ value: Double?) {
        guard ratingHeld, let bar = glow.frame(.rating) else { return }
        let v = value ?? 0
        glow.setHold(.init(kind: .rating, point: ratingGlowPoint(bar, v), bar: bar, value: v))
    }

    /// The rating landed: a band leaves the bar at its height; a cleared one drains down the bar.
    private func glowRatingCommitted(_ value: Double?) {
        glow.setHold(nil)
        guard let bar = glow.frame(.rating) else { return }
        if let v = value, v > 0 {
            glow.glow(.ratingCommit, at: CGRect(origin: ratingGlowPoint(bar, v), size: .zero), value: v)
        } else {
            glow.glow(.ratingClear, at: bar, area: bar)
        }
    }

    // MARK: Lyric tools idle (Android LyricToolsIdle.kt)

    /// Playing synced lyrics that follow the playhead, on the expanded
    /// Lyrics page, not selecting lines (Android lyricToolsIdleEligible).
    private var lyricToolsIdleEligible: Bool {
        // Keep the lyric bar awake while Sing is preparing or active so the spinner / capsule never auto-hides.
        guard !model.sing.isEnabled else { return false }
        // The expanded page's tools, or the enlarged column's tab-row tools at rest
        // (Android toolsOnScreen: the enlarged tablet's tab row).
        let enlargedRest = model.isPad && !panel && !wide && stage == .compact
        guard stage == .expanded || enlargedRest,
              tab == NowPlayingDetailPage.lyrics.rawValue,
              lyricsFollow, !lyricsSelecting, npMorph?.mounted != false,
              model.player.isPlaying, let l = loadedLyrics else { return false }
        return l.synced
    }

    /// The count runs: eligible, and neither VoiceOver nor Switch Control is on (Android LyricToolsIdleEffect).
    private var lyricToolsAutoHides: Bool {
        LyricToolsIdleRules.autoHides(eligible: lyricToolsIdleEligible, voiceOver: voiceOver, switchControl: switchControl)
    }

    /// The two-column focus's at-ease count, under the same rule (Android: the same effect).
    private var focusAutoHides: Bool {
        LyricToolsIdleRules.autoHides(eligible: focusIdleEligible, voiceOver: voiceOver, switchControl: switchControl)
    }

    /// Android LyricToolsIdleMs (3 s) and its 200 ms poll; a fresh count
    /// each time eligibility returns. Not eligible: the tools are back.
    private func trackLyricToolsIdle(_ eligible: Bool) async {
        if lyricToolsIdle || lyricToolsHidden { showLyricTools() }
        guard eligible else { return }
        lyricToolsTouchedAt = .now
        while !Task.isCancelled {
            let elapsed = Date.now.timeIntervalSince(lyricToolsTouchedAt)
            if elapsed >= LyricToolsIdleRules.idleSeconds {
                if !lyricToolsIdle {
                    // Hidden only once the fade has run out (Android reads the tools' own alpha): until then a
                    // tap on a key is still the key's.
                    lyricToolsFade += 1
                    let fade = lyricToolsFade
                    withAnimation(Self.lyricToolsSpring, completionCriteria: .logicallyComplete) {
                        lyricToolsIdle = true
                    } completion: {
                        if lyricToolsIdle, fade == lyricToolsFade { lyricToolsHidden = true }
                    }
                }
                try? await Task.sleep(for: .milliseconds(200))
            } else {
                try? await Task.sleep(for: .seconds(LyricToolsIdleRules.idleSeconds - elapsed))
            }
        }
    }

    /// The tools back: interactive at once, faded in on the spring.
    private func showLyricTools() {
        lyricToolsFade += 1
        lyricToolsHidden = false
        withAnimation(Self.lyricToolsSpring) { lyricToolsIdle = false }
    }

    private func wakeLyricTools() {
        lyricToolsTouchedAt = .now
        if lyricToolsIdle || lyricToolsHidden { showLyricTools() }
        focusTouchedAt = .now
        if focusIdle { withAnimation(focusIdleSpring) { focusIdle = false } }
    }

    /// Android wideFocusIdleEligible: two-column focus, playing, synced
    /// lyrics (the mock counts as synced), not selecting lines.
    private var focusIdleEligible: Bool {
        // Focus v15 steps the controls away in every layout it draws (Android rememberFocusEntryIdle).
        guard stage == .focus, !lyricsSelecting, wide || inkFocus, npMorph?.mounted != false else { return false }
        guard let t = engineTrack else { return playback.isPlaying }
        // with lyrics or without (Android: the picture and the title stay)
        if inkFocus { return model.player.isPlaying }
        guard model.player.isPlaying, case .lines(let l) = data.lyricsState(t) else { return false }
        return l.synced
    }

    /// Android focusIdle.track(eligible, FocusIdleMs): a fresh count each
    /// time eligibility returns; not eligible, the buttons are back.
    private func trackFocusIdle(_ eligible: Bool) async {
        if focusIdle { withAnimation(focusIdleSpring) { focusIdle = false } }
        guard eligible else { return }
        let wait = DualPaneBudget.focusIdleSeconds
        // Focus v15: the controls leave with the entry (Android round 7b: the first count is 1 ms); a tap brings
        // them back for the full count.
        focusTouchedAt = inkFocus ? .now.addingTimeInterval(-wait) : .now
        while !Task.isCancelled {
            let elapsed = Date.now.timeIntervalSince(focusTouchedAt)
            if elapsed >= wait {
                if !focusIdle { withAnimation(focusIdleSpring) { focusIdle = true } }
            }
            try? await Task.sleep(for: .seconds(LyricToolsIdleRules.nextLook(left: wait - elapsed)))
        }
    }

    /// Android slowSpatialSpec for the step away; Reduce Motion: a plain fade.
    private var focusIdleSpring: Animation { reduceMotion ? Yoin.effects : Yoin.slowSpatial }

    // MARK: Focus v15 (FocusInk/)

    /// Focus v15 draws this focus: the stage has the song ready and the layout can lay it out.
    private var inkFocus: Bool { stage == .focus && focusInk.drives && focusInk.eligible && demo == nil }

    /// The app's own lyrics step away: the ink draws them, or the song has none to show (Android: the picture alone).
    private var inkHidesList: Bool {
        guard inkFocus else { return false }
        guard let t = engineTrack else { return focusInk.ownsLyrics }
        guard case .lines(let l) = data.lyricsState(t) else { return true }
        return focusHidesList(inkDraws: focusInk.ownsLyrics, none: false, synced: l.synced)
    }

    /// The stage takes the cover from the app (it still answers taps through the stage's tap layer).
    private var inkOwnsCover: Bool { focusInk.ownsCover && focusInk.eligible && demo == nil }

    /// The focus change's motion: on the stage's clock when Focus v15 drives (the app's pose rides the sinking
    /// cover's ease, Android round 7c), else the stage spring.
    private func stageMotion(to next: NowPlayingStage) -> Animation {
        guard demo == nil, focusInk.drives, focusInk.eligible, (stage == .focus) != (next == .focus) else {
            return Yoin.stageSettle
        }
        return FocusInkClock.animation(.pose, entering: next == .focus, reduced: reduceMotion)
    }

    /// A phase of the focus change on the stage's clock (chrome, list, tones), entering or leaving with `inkFocus`.
    private func inkMotion(_ phase: FocusInkClock.Phase) -> Animation {
        FocusInkClock.animation(phase, entering: inkFocus, reduced: reduceMotion)
    }

    /// The slot folds on the stage's spring (it is a stage reshape); the
    /// tools' alpha rides the same transaction.
    private static var lyricToolsSpring: Animation { Yoin.stageSettle }

    /// The page with keyboard frame/hide observers split out to keep `withSheets` fast to type-check.
    private var pageWithKeyboard: some View {
        AnyView(page)
            .offset(y: max(0, dragY))
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { n in
                handleKeyboardFrameChange(n)
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { n in
                handleKeyboardWillHide(n)
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidHideNotification)) { _ in
                handleKeyboardDidHide()
            }
    }

    private func handleKeyboardFrameChange(_ n: Notification) {
        // The phone morph's safe area carries the keyboard (`keyboardRise`): nothing here to track or pin.
        if keyboardRise != nil { return }
        guard npMorph?.mounted != false else {
            if keyboardHeight != 0 { keyboardHeight = 0 }
            if keyboardVisible { keyboardVisible = false }
            if frozenGeometry != nil { frozenGeometry = nil }
            return
        }
        guard let end = n.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect,
              let screen = (n.object as? UIScreen) ?? UIApplication.shared.connectedScenes
                .compactMap({ ($0 as? UIWindowScene)?.screen }).first else { return }
        let h = max(0, screen.bounds.maxY - end.minY)
        if h > 0.5 {
            if keyboardOwned {
                if frozenGeometry == nil { frozenGeometry = restGeometry.value }
                if !keyboardVisible { keyboardVisible = true }
            }
        } else {
            // Also release when keyboard frame returns to 0 (e.g. iPad hardware keyboard where
            // `keyboardDidHideNotification` may never fire).
            if keyboardVisible { keyboardVisible = false }
            if !keyboardOwned && frozenGeometry != nil { clearFrozenGeometry() }
        }
        withAnimation(Self.keyboardAnimation(n)) { keyboardHeight = h }
    }

    /// The keyboard's motion as read off its notification, for the page outside the phone morph (iPad), where no safe
    /// area carries the keyboard's own animation: its curve (7, unnamed) as a critically damped spring that lands with
    /// it (measured on the simulator: ~95 % in 0.2 s); any other curve eased over the given duration. No duration (a
    /// hardware keyboard's bar, a rotation): no animation.
    static func keyboardAnimation(_ n: Notification) -> Animation? {
        let duration = (n.userInfo?[UIResponder.keyboardAnimationDurationUserInfoKey] as? NSNumber)?.doubleValue ?? 0.25
        guard duration > 0 else { return nil }
        let curve = (n.userInfo?[UIResponder.keyboardAnimationCurveUserInfoKey] as? NSNumber)?.intValue ?? 7
        switch curve {
        case UIView.AnimationCurve.easeIn.rawValue: return .easeIn(duration: duration)
        case UIView.AnimationCurve.easeOut.rawValue: return .easeOut(duration: duration)
        case UIView.AnimationCurve.linear.rawValue: return .linear(duration: duration)
        case UIView.AnimationCurve.easeInOut.rawValue: return .easeInOut(duration: duration)
        default: return .spring(response: 0.28, dampingFraction: 1)
        }
    }

    private func handleKeyboardWillHide(_ n: Notification) {
        if keyboardRise != nil { return }
        guard npMorph?.mounted != false else {
            if keyboardHeight != 0 { keyboardHeight = 0 }
            if keyboardVisible { keyboardVisible = false }
            if frozenGeometry != nil { frozenGeometry = nil }
            return
        }
        withAnimation(Self.keyboardAnimation(n)) { keyboardHeight = 0 }
    }

    private func handleKeyboardDidHide() {
        if keyboardRise != nil { return }
        if keyboardVisible { keyboardVisible = false }
        if !keyboardOwned && frozenGeometry != nil {
            clearFrozenGeometry()
        }
    }

    /// First half of `withSheets` (sheets only), type-erased at the boundary so Swift's runtime
    /// never instantiates a 60-deep nested opaque `ModifiedContent` type on first Now Playing open.
    private var withSheetsBase: some View {
        // The page doesn't move for the keyboard; the composer sits on it
        // (see `page`).
        AnyView(pageWithKeyboard)
        // iPad Full only; on the phone the morph owns the drag.
        .gesture(dismissDrag, isEnabled: !panel && npMorph == nil)
        // Gemini preset: dim the page under the Queue sheet so its controls
        // don't bleed through the sheet glass (0 in the other presets).
        .overlay {
            Color.black.opacity(model.queueSheetOpen && popoverHost == nil ? lab.extra("sheetPresenterDim") : 0)
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .animation(Yoin.effects, value: model.queueSheetOpen)
        }
        .sheet(isPresented: Binding(get: { spotifyDevicesOpen && popoverHost == nil }, set: { spotifyDevicesOpen = $0 })) {
            if let spotify = model.store.spotify { SpotifyDevicesSheet(spotify: spotify, scope: model.store.spotifyAccount?.scope, scheme: scheme).reportsSheetRise() }
        }
        .sheet(isPresented: Binding(get: { model.queueSheetOpen && popoverHost == nil }, set: { model.queueSheetOpen = $0 })) {
            QueueSheet().reportsSheetRise().ySolidSheet(scheme.surfaceContainerLow)
        }
        // Every sheet NP presents reports its rise, so the page recedes under
        // it (World depth) as it does under the Queue.
        // The lyric tools' sheets (Android LyricsSearchSheet / LyricsApplyDialog / LyricsShareSheet).
        .sheet(isPresented: Binding(get: { LyricsActions.shared.search.isOpen },
                                    set: { if !$0 { LyricsActions.shared.dismissSearch() } })) {
            LyricsSearchSheet(scheme: scheme, onSelect: { match in
                // The song the search was opened for, never the live one.
                if let t = LyricsActions.shared.search.target {
                    LyricsActions.shared.applySearchResult(match, for: t)
                    glow.glow(.lyricsReveal, at: nil, area: glow.frame(.lyrics))
                }
            }, onClose: { LyricsActions.shared.dismissSearch() })
            .reportsSheetRise()
            .ySolidSheet(scheme.surfaceContainerLow)
            .presentationDetents([.large])
        }
        .sheet(isPresented: $lyricsEditing) {
            LyricsEditSheet(scheme: scheme, initialText: lyricsEditTarget.map(editableLyrics) ?? "", onApply: { text in
                lyricsEditing = false
                // The song the editor was opened on, never the live one.
                if let t = lyricsEditTarget {
                    LyricsActions.shared.applyEdited(text, for: t)
                    glow.glow(.lyricsReveal, at: nil, area: glow.frame(.lyrics))
                }
            }, onCancel: { lyricsEditing = false })
            .reportsSheetRise()
            .ySolidSheet(scheme.surfaceContainerLow)
            .presentationDetents([.medium, .large])
        }
        .sheet(item: $share) { item in
            shareSheet(item)
        }
        // 收进资料库 (Inbox phase 2): the accounts the playing Inbox entry was found in.
        .sheet(item: $keepRequest) { request in
            TemporaryKeepSheet(entryId: request.entryId, scheme: scheme).reportsSheetRise()
        }
    }

    /// The page, its keyboard tracking, its sheets and their song resets.
    private var withSheets: some View {
        AnyView(withSheetsBase)
        #if DEBUG
        .task {
            // `-inboxDemoKeep YES`: the keep sheet, once the Inbox entry's own audio plays.
            guard InboxOriginalsDemo.opensKeep, demo == nil else { return }
            for _ in 0..<40 where keepRequest == nil {
                if let temporary { keepRequest = temporary; break }
                try? await Task.sleep(for: .milliseconds(250))
            }
        }
        #endif
        // About's long-press sheet and a note's edit card ask for the share sheet here.
        .onChange(of: ShareSheetHost.shared.serial) { _, _ in
            guard let request = ShareSheetHost.shared.take() else { return }
            openShare(request)
        }
        #if DEBUG
        .task {
            // After Now Playing has risen: a sheet asked for before its host is on screen is dropped.
            guard ShareSheetDemo.tab != nil else { return }
            try? await Task.sleep(for: .seconds(1.5))
            openShareDemo()
        }
        #endif
        // Select mode, the lyric search and the editor belong to one song's
        // lyrics (Android resets them on a song change).
        .onChange(of: engineTrack.map(NowPlayingData.key)) { _, _ in
            leaveLyricsSelect(follow: true)
            if LyricsActions.shared.search.isOpen { LyricsActions.shared.dismissSearch() }
            lyricsEditing = false
        }
        .onChange(of: stage) { _, s in if s != .expanded { leaveLyricsSelect(follow: true) } }
        .onChange(of: stage) { old, s in if s == .expanded, old != .expanded { expandedFromFocus = old == .focus } }
        .onChange(of: tab) { _, t in
            if t != NowPlayingDetailPage.lyrics.rawValue {
                leaveLyricsSelect(follow: false)
            } else if !lyricsFollow {
                lyricsFollow = true
                lyricsRecenterTick += 1
            }
        }
        // ⌘[ steps back inside this player before the shell closes it (AppModel.backFromKeyboard).
        .onAppear {
            guard demo == nil, npMorph?.mounted != false else { return }
            let token = backToken
            let slot: NowPlayingBackSlot = panel ? .panel : .full
            model.npStageBack[slot] = NowPlayingStageBack(token: token) { keyboardStageBack() }
            model.npKeyCommands[slot] = NowPlayingKeyCommandTarget(
                token: token,
                toggleFocus: { toggleFocusFromKeyboard() },
                toggleLyrics: { toggleLyricsFromKeyboard() }
            )
            if let pending = model.pendingNPKeyCommand {
                model.pendingNPKeyCommand = nil
                switch pending {
                case .focus: toggleFocusFromKeyboard()
                case .lyrics: toggleLyricsFromKeyboard()
                }
            }
        }
        .onDisappear {
            let slot: NowPlayingBackSlot = panel ? .panel : .full
            if model.npStageBack[slot]?.token == backToken { model.npStageBack[slot] = nil }
            if model.npKeyCommands[slot]?.token == backToken { model.npKeyCommands[slot] = nil }
        }
        .task(id: engineTrack.map(NowPlayingData.key)) {
            guard let t = engineTrack else { return }
            await data.prepare(t, client: model.session.client, apple: model.store.apple, spotify: model.store.spotify)
        }
        // Spotify's own song: where Spotify plays it from, read once per song (audit 11-15 #35).
        .task(id: model.player.externalTrack.map(NowPlayingData.key)) {
            SpotifyPlayingFrom.shared.observe(model.player.externalTrack, model: model)
        }
        .task(id: tab == NowPlayingDetailPage.about.rawValue ? engineTrack.map(NowPlayingData.key) : nil) {
            // Android fetches About when its page is first shown.
            guard tab == NowPlayingDetailPage.about.rawValue, let t = engineTrack else { return }
            await data.loadAbout(t, client: model.session.client)
        }
        // The on-device follow-ups for the About on show, made in the background while the page is open, so
        // they're there by the time Ask opens (Android AskGeminiBar's LaunchedEffect). Never shown as an error.
        .task(id: followUpKey) {
            guard followUpKey != nil, let rows = aboutRows else { aiFollowUps = []; return }
            let asked = QuickPrompts.asked(in: rows)
            let generator = AboutFollowUpGenerator.shared
            aiFollowUps = generator.peekCached(rows, asked: asked) ?? []
            let made = await generator.suggest(rows, asked: asked)
            guard !Task.isCancelled else { return }
            withAnimation(Yoin.spatial) { aiFollowUps = made }
        }
        #if DEBUG
        .task { await NowPlayingDebugQueue.startIfRequested(model) }
        .task { await runRatingClearDemo() }
        .task {
            guard !panel, NowPlayingStageLaunch.page != nil || NowPlayingStageLaunch.stage != nil
                    || NowPlayingStageLaunch.focusDemo || NowPlayingStageLaunch.focusInkScript != nil
                    || NowPlayingDebugQueue.compose != nil || NowPlayingDebugQueue.editNote
                    || NowPlayingDebugQueue.devices else { return }
            try? await Task.sleep(for: .seconds(4))
            if let page = NowPlayingStageLaunch.page { withAnimation(Yoin.spatial) { tab = page.rawValue } }
            if let s = NowPlayingStageLaunch.stage { withAnimation(Yoin.stageSettle) { stage = s } }
            // `-npAsk YES`: the Ask field open over About, its quick questions showing.
            if NowPlayingStageLaunch.ask {
                try? await Task.sleep(for: .seconds(1))
                startAsking()
            }
            if let script = NowPlayingStageLaunch.focusInkScript { await runFocusInkScript(script) }
            // `-npFocusDemo YES`: the cover tap, in and out, for recordings.
            if NowPlayingStageLaunch.focusDemo {
                for _ in 0..<4 {
                    coverTapped(focusOffered: true)
                    try? await Task.sleep(for: .seconds(2.5))
                }
            }
            if NowPlayingDebugQueue.devices, model.store.spotify != nil { spotifyDevicesOpen = true }
            if let words = NowPlayingDebugQueue.compose {
                startWriting()
                draft = words
            }
            // `-npEditNote YES`: the long-press menu's Edit on the first note.
            if NowPlayingDebugQueue.editNote {
                let key = currentNoteKey
                if NotesStore.shared.notes(provider: key.provider, trackId: key.rawId).isEmpty {
                    NotesStore.shared.add(provider: key.provider, trackId: key.rawId, content: "Bass walks up here",
                                          positionMs: 34_000, title: playback.track.title,
                                          artist: playback.album.artist)
                }
                if let first = NotesStore.shared.notes(provider: key.provider, trackId: key.rawId).first {
                    withAnimation(Yoin.stageSettle) { tab = NowPlayingDetailPage.note.rawValue; stage = .expanded }
                    try? await Task.sleep(for: .seconds(1))
                    startEditing(first)
                    if let words = NowPlayingDebugQueue.editWords { draft = words }
                    // `-npEditSave YES`: Save, two seconds later.
                    if NowPlayingDebugQueue.editSave {
                        try? await Task.sleep(for: .seconds(2))
                        saveNote()
                    }
                }
            }
        }
        #endif
        // The song moving on never ends an edit of a saved note: the edit is bound to that note (Save writes
        // to it by id), and ending it here threw the unsaved words away (Codex 11-07). Save or Cancel ends it.
        .onChange(of: stage) { _, s in
            // The panel's lyrics or focus is a step further in: ⌘[ undoes it first (ShellBackOrder).
            if panel, s != .compact { model.noteBackSurface(.nowPlaying, open: true) }
        }
        .task(id: stage == .expanded && !wide) {
            // Collapse starts: the wave runs again at once. Expanded: it
            // stops once the reshape has settled (the row has faded away).
            // Two columns keep the transport beside the page: it always runs.
            guard stage == .expanded, !wide else { transportLive = true; return }
            try? await Task.sleep(for: .seconds(0.6 / max(LaunchConfig.animationSpeed, 0.05)))
            if !Task.isCancelled, stage == .expanded, !wide { transportLive = false }
        }
        // Two columns (Android WidePlayingContent): no Compact stage, the
        // right column is the expanded page; back in one column, it rests.
        .onChange(of: wide, initial: true) { _, on in
            if on, stage == .compact { stage = .expanded }
            if !on, stage == .expanded, !composing, !asking { stage = .compact }
        }
        .onChange(of: stage) { _, s in if wide, s == .compact { stage = .expanded } }
        .onChange(of: model.sing.pendingExpandToLyricsTick) { _, tick in
            guard tick > 0 else { return }
            withAnimation(Yoin.spatial) {
                tab = 0
                if !wide { stage = .expanded }
            }
        }
        .onChange(of: engineTrack?.id, initial: true) { _, _ in
            guard demo == nil else { return }
            model.sing.onTrackChanged(engineTrack)
        }
        // Album links: the playing song's score falls back to the same song's on a linked copy (Android
        // LinkedSongRatings, owner 2026-11-30); which songs those are is read again when its links change.
        .task(id: linkedSongsKey) {
            guard let t = engineTrack, let albumId = t.albumId else { return }
            let store = model.store
            let ids = AlbumLinkStore.shared.linkedTo(provider: t.provider, albumId: albumId)
            await data.resolveLinkedSongs(t, linkedAlbumIds: ids) { id in
                if store.album(id)?.tracks.isEmpty ?? true { await store.loadAlbum(id) }
                return store.album(id)?.tracks
            }
        }
        .onChange(of: about.askState) { _, s in
            // Android: back to idle (answered, or put away) empties the draft.
            if s == .idle {
                askDraft = ""
                askAttached = []
            }
        }
        .onChange(of: askFieldFocused) { _, focused in
            // Keyboard down unsent: the bar folds back (Android onCollapseRequest).
            if !focused, asking { withAnimation(Yoin.spatial) { about.askCollapse() } }
        }
        .onChange(of: composerFocused) { _, focused in
            // Keyboard down over an empty draft: back to the pills.
            if !focused && draft.isEmpty && editingNoteId == nil { withAnimation(Yoin.spatial) { composing = false } }
        }
        .task {
            // Screenshot aid: `-screen np-airplay` taps Devices once the page is up.
            guard LaunchConfig.baseScreen == "np-airplay", !panel else { return }
            try? await Task.sleep(for: .seconds(1.5))
            airPlay.present()
        }
    }

    /// The background sits outside the GeometryReader so it reaches the
    /// screen's bottom edge (inside, it stopped at the home indicator inset).
    private var page: some View {
        ZStack {
            if panel {
                panelBase
            } else if npMorph == nil {
                base
            }
            if demo == nil {
                // The room's lights, over the background and under everything on it.
                NowPlayingGlowLayer(glow: glow, primary: scheme.primary, secondary: scheme.secondary,
                                    tertiary: scheme.tertiary, dark: colorScheme == .dark)
                    .ignoresSafeArea()
                    .npFade(open, contentFade)
            }
            if demo == nil {
                // Focus v15: the ink pool, under the page's content. Deferred until the open morph
                // settles (or immediately if Focus is entered), and paused rather than dismantled
                // while hidden-resident so reopening Now Playing skips synchronous MTKView creation.
                FocusInkStageHost(host: focusInk, ready: focusInkReady || stage == .focus, reduceMotion: reduceMotion)
                    .ignoresSafeArea()
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
                if focusInkMounted {
                    focusInkExtras
                        .ignoresSafeArea()
                }
            }
            Group {
                if let fixed = npPageLayout, !holdGeometry {
                    let g = PageGeometry(size: fixed.size, top: fixed.top, bottom: fixed.bottom, minY: 0)
                    pageLayoutContent(g: g, liveMinY: 0)
                } else {
                    GeometryReader { geo in
                        let liveMinY: CGFloat = holdGeometry ? geo.frame(in: .global).minY : 0
                        let live = PageGeometry(size: geo.size, top: geo.safeAreaInsets.top,
                                                bottom: geo.safeAreaInsets.bottom, minY: liveMinY)
                        let g = holdGeometry ? (frozenGeometry ?? restGeometry.value ?? live) : live
                        pageLayoutContent(g: g, liveMinY: liveMinY)
                    }
                    .background {
                        Color.clear.onGeometryChange(for: PageGeometry.self) { proxy in
                            PageGeometry(size: proxy.size, top: proxy.safeAreaInsets.top,
                                         bottom: proxy.safeAreaInsets.bottom,
                                         minY: holdGeometry ? proxy.frame(in: .global).minY : 0)
                        } action: { now in
                            handleRestGeometry(now)
                        }
                    }
                }
            }
            .onChange(of: keyboardOwned) { _, owned in
                handleKeyboardOwnedChange(owned)
            }
            .onChange(of: stage == .focus) { _, focused in
                if focused {
                    if !focusInkReady { focusInkReady = true }
                    bandCover = bandBox.cover
                    bandLyrics = bandBox.lyrics
                }
            }
            if focusInkMounted {
                // Focus v15's taps over the stage (a lyric line seeks, the cover leaves focus, a tap with the
                // controls away brings them back); everywhere else touches go through.
                FocusInkTapLayer(host: focusInk, active: inkFocus,
                                 onCover: { coverTapped(focusOffered: true) },
                                 onLike: focusLikeOffered ? { focusLike(at: $0) } : nil,
                                 onSummon: { wakeLyricTools() },
                                 onLyric: { focusLyricTapped($0) })
                    .ignoresSafeArea()
            }
        }
        .onChange(of: stage, initial: true) { _, s in
            focusInk.request = s == .focus
            focusInk.wake()
        }
        // YOI-65 (Android #525): in Focus a pull-down only previews the close (NowPlayingPresentation.focusPull)
        .onChange(of: inkFocus, initial: true) { _, on in npMorph?.focusPull = on }
        .onChange(of: inkOnControls ? focusInk.textTitle : nil, initial: true) { _, ink in npMorph?.focusTitleInk = ink }
        .onChange(of: focusInkSongKey, initial: true) { _, _ in syncFocusInkSong() }
        // Focus v15: light status-bar icons over a dark cover top (Android: the cover's top luminance < .42)
        // and dark ones over a light top, whichever theme the app is in. Check `ownsStatusBar` first so
        // non-Focus Compact open/close never subscribes `page` to `npMorph?.focusClosing` or `SheetRise`.
        // Suppressed while closing from Focus (F2) or while any sheet is up over Focus (F9).
        .statusBar(focusInk.ownsStatusBar && focusInkMounted && npMorph?.focusClosing != true && !SheetRise.shared.isActive ? (focusInk.lightStatusBar ? .light : .dark) : nil)
        .onChange(of: focusIdle) { _, _ in reportFocusInkControls() }
        .onChange(of: inkFocus) { _, _ in reportFocusInkControls() }
        .onAppear {
            if demo == nil { FocusInkRendererStore.shared.ensureLoaded() }
        }
    }

    @ViewBuilder
    private func pageLayoutContent(g: PageGeometry, liveMinY: CGFloat) -> some View {
        // iPad Full: the window's size picks the frame (Android
        // NowPlayingPresentation) — two columns when Wide, else the
        // enlarged phone column. The side panel is the phone column.
        let twoColumns = Self.isWide(padFull: model.isPad && !panel, geometry: g)
        Group {
            if twoColumns {
                AnyView(wideContent(size: g.size, top: g.top, bottomInset: g.bottom))
            } else {
                AnyView(content(size: g.size, bottomInset: g.bottom, windowHeight: g.size.height + g.top + g.bottom))
            }
        }
            .frame(width: g.size.width, height: g.size.height)
            .background {
                // Two-column focus: the edge dots burst out from the cover's side.
                if twoColumns && !reduceMotion {
                    // To the screen's edges, past the status bar and the home indicator.
                    edgeBand.ignoresSafeArea()
                }
            }
            .onChange(of: twoColumns, initial: true) { _, on in if wide != on { wide = on } }
            .overlay(alignment: .bottom) {
                // Two columns: the composer and the Ask bar sit in the
                // right column, at its x and width (Android: they are
                // that column's bottom accessory).
                let column = twoColumns ? wideRightColumn(size: g.size, bottomInset: g.bottom) : nil
                Group {
                let rise = keyboardRise ?? max(0, keyboardHeight - g.bottom)
                if asking {
                    askLayer
                        .padding(.bottom, rise)
                        .ignoresSafeArea(.keyboard)
                        .transition(.opacity)
                } else if composing {
                    composerLayer
                        .padding(.bottom, rise)
                        .ignoresSafeArea(.keyboard)
                        .transition(.opacity)
                }
                }
                .padding(.leading, column?.x ?? 0)
                .padding(.trailing, column.map { g.size.width - $0.x - $0.width } ?? 0)
            }
            .offset(y: holdGeometry ? g.minY - liveMinY : 0)
    }

    // MARK: Focus v15 glue

    /// The stage is in the tree: the app's own player, once warmed past initial open (or Focus requested).
    private var focusInkMounted: Bool {
        demo == nil && (focusInkReady || stage == .focus) && FocusInkStageView.sharedRenderer != nil
    }

    /// What makes another song for the stage: the song, how far its lyrics have loaded.
    private var focusInkSongKey: String {
        if let t = engineTrack {
            var lyrics = "loading"
            if case .lines(let l) = data.lyricsState(t) { lyrics = "\(l.lines.count)|\(l.synced)" }
            else if case .none = data.lyricsState(t) { lyrics = "none" }
            return "\(NowPlayingData.key(t))|\(lyrics)|\(playback.album.palette.cover?.key ?? "")"
        }
        let p = playback
        return "mock|\(p.album.id.rawId)|\(p.track.id.rawId)|\(p.lyrics.count)"
    }

    /// Hands the stage the song, its cover and its clock.
    private func syncFocusInkSong() {
        let p = playback
        focusInk.coordsAreLocal = npMorph != nil
        focusInk.folding = { [weak npMorph] in
            npMorph?.inFlight == true || (npMorph?.pullOffset ?? 0) > 0.5
        }
        focusInk.coverSource = FocusInkSongs.coverSource(palette: p.album.palette, seed: p.album.seed)
        if let t = engineTrack {
            var lines: [(ms: Int64, text: String)] = []
            var synced = false
            var loading = true
            switch data.lyricsState(t) {
            case .lines(let l):
                synced = l.synced
                lines = zip(l.lyrics.lines, l.lines).map { (Int64($0.0.timeMs), $0.1) }
                loading = false
            case .none: loading = false
            default: break
            }
            focusInk.song = FocusInkSongs.song(id: NowPlayingData.key(t),
                                               coverKey: p.album.palette.cover?.key ?? p.album.id.rawId,
                                               lines: lines, synced: synced, loading: loading)
            let player = model.player
            let scrub = scrubPreview
            // YOI-70: the stage's clock follows a progress-bar drag too
            focusInk.position = { scrub.shownSec(player.progress.positionSec) }
            focusInk.positionEpoch = { scrub.epoch }
            focusInk.scrubbing = { scrub.holdsTime }
            // a held preview stands still: the clock doesn't extrapolate past the finger's time
            focusInk.playing = { player.isPlaying && !player.outputStalled && !scrub.holdsTime }
            focusMockClock = nil
        } else {
            let clock = FocusInkMockClock(activeLine: p.activeLyric, lineCount: p.lyrics.count)
            clock.playing = p.isPlaying
            focusMockClock = clock
            focusInk.song = FocusInkSongs.mockSong(id: "mock|\(p.album.id.rawId)|\(p.track.id.rawId)",
                                                   coverKey: p.album.id.rawId, lines: p.lyrics)
            focusInk.position = { clock.position }
            focusInk.scrubbing = { false }
            focusInk.positionEpoch = { 0 }
            focusInk.playing = { clock.playing }
        }
        focusInk.wake()
    }

    /// A lyric line tapped in Focus: the song goes to it, and the controls come up for 2 s (Android FocusLyricTapIdleMs)
    /// of their usual count.
    private func focusLyricTapped(_ sec: Double) {
        if engineTrack != nil { model.player.seek(to: sec) } else { focusMockClock?.seek(sec) }
        wakeLyricTools()
        focusTouchedAt = .now.addingTimeInterval(2 - DualPaneBudget.focusIdleSeconds)
    }

    /// The controls at ease: away for taps everywhere. How far the ink lines clear the single column's transport is
    /// `FocusKeysFade`'s (two columns keep their transport beside the cover, not under the lines).
    private func reportFocusInkControls() {
        let away = inkFocus && focusIdle
        focusInk.controlsAway = away
    }

    /// The cover's double tap in Focus likes the song (Android rememberFocusLike): only where the song can be liked.
    private var focusLikeOffered: Bool { !isEpisode && heartKnown && temporary == nil && hasHeart }

    /// Plex has only ratings: the heart's place stays empty for the rating's clear button.
    private var hasHeart: Bool { engineTrack.map { FavoritesStore.has($0.provider) } ?? true }

    /// Likes the song through the ♡ button's own action unless it is liked already (never unlikes), and shows the heart
    /// where the tap landed (global).
    private func focusLike(at point: CGPoint) {
        let id = engineTrack.map(NowPlayingData.key) ?? "mock|\(playback.track.id.rawId)"
        if focusLikeGate.shouldLike(songId: id, starred: isFavorite, now: CACurrentMediaTime()) {
            toggleFavorite()
        } else {
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        }
        focusInk.likeRequest = point
        focusInk.wake()
    }

    /// A transport key's tap reaches the pool (a ripple from PLAY / PAUSE, a sweep from NEXT / PREVIOUS).
    private func focusInkTransport(_ kind: FocusInkTransportTap.Kind, _ anchor: NowPlayingGlow.Anchor) {
        guard inkFocus, let f = glow.frame(anchor) else { return }
        if kind != .playPause { focusInk.skipDirection = kind == .previous ? -1 : 1 }
        focusInk.transportTap = FocusInkTransportTap(center: CGPoint(x: f.midX, y: f.midY), at: CACurrentMediaTime(),
                                                     kind: kind)
        // the mock snapshot has no engine: its clock pauses here
        if kind == .playPause, let clock = focusMockClock, engineTrack == nil { clock.playing.toggle() }
        focusInk.wake()
    }

    #if DEBUG
    /// `-focusInkScript`: Focus v15 acted out on the mock song (NowPlayingStageLaunch.focusInkScript).
    private func runFocusInkScript(_ script: String) async {
        func wait(_ s: Double) async { try? await Task.sleep(for: .seconds(s)) }
        func tapLyrics() {
            // a tap on a lyric line: the song goes there
            guard let r = focusInk.lyricArea,
                  let tap = focusInk.lyricTapAt(CGPoint(x: r.minX + 40, y: r.minY + 110)) else { return }
            focusInk.seekRequest = tap
            focusLyricTapped(tap.startSec)
            focusInk.wake()
        }
        func doubleTapCover() {
            let c = focusInk.stageCover
            guard !c.isEmpty else { return }
            focusLike(at: CGPoint(x: c.midX + c.width * 0.12, y: c.minY + c.height * 0.45))
        }
        func enter() { if stage != .focus { coverTapped(focusOffered: true) } }
        func leave() { if stage == .focus { coverTapped(focusOffered: true) } }
        switch script {
        case "entry":
            for _ in 0..<3 { enter(); await wait(3); leave(); await wait(2) }
        case "interact":
            enter(); await wait(5)
            tapLyrics(); await wait(3.5)
            doubleTapCover(); await wait(4.5)
            // a tap with the controls away brings them back and parts the ink
            focusInk.summonRequest = CGPoint(x: 200, y: 520)
            wakeLyricTools(); focusInk.wake(); await wait(3)
            focusInkTransport(.playPause, .play); await wait(3)
            focusInkTransport(.playPause, .play); await wait(3)
            await focusInkScriptSkip(); await wait(5)
            leave()
        case "track":
            enter(); await wait(4)
            await focusInkScriptSkip(); await wait(5)
            await focusInkScriptSkip(); await wait(5)
        case "like":
            // YOI-47: a double tap likes (heart + ring); again: it stays liked
            enter(); await wait(4)
            doubleTapCover(); await wait(4.5)
            doubleTapCover(); await wait(4.5)
        case "album":
            // YOI-47: the next song of the same album (no cover animation, only the lyrics change hands), then
            // another album's (the cover sinks / rises; the lyrics as before)
            enter(); await wait(4)
            await focusInkScriptSkip(sameAlbum: true); await wait(5)
            await focusInkScriptSkip(); await wait(5)
        case "pull":
            // YOI-65: a pull in Focus moves the whole scene down intact (a capped preview); let go short of the line it
            // springs home (Focus stays); pulled through, the scene folds into the pill as one; opened again it is the
            // resting player, not Focus
            enter(); await wait(4)
            if let m = npMorph {
                // (the morph's own gesture routes a Focus pull this way: NowPlayingMorph.dismissDrag)
                let travel = UIScreen.main.bounds.height
                func pull(to end: CGFloat, release: Bool) async {
                    for k in 0...40 {
                        m.focusPullChanged(end * CGFloat(k) / 40, closeTravel: travel)
                        await wait(0.03)
                    }
                    await wait(0.8)
                    if release {
                        if m.focusPullEnded(end, velocity: 900, predicted: end + 200) { model.setNowPlaying(expanded: false) }
                    } else {
                        _ = m.focusPullEnded(end, velocity: -400, predicted: 20)
                    }
                }
                await pull(to: 110, release: false); await wait(2.5)
                await pull(to: 320, release: true); await wait(2.5)
                model.setNowPlaying(expanded: true); await wait(4)
            } else {
                // the iPad's full page: its own drag
                for k in 0...40 { dragY = 320 * CGFloat(k) / 40; await wait(0.03) }
                await wait(0.8)
                withAnimation(Yoin.spatial) { dragY = 0 }
                model.setNowPlaying(expanded: false); await wait(2.5)
                model.setNowPlaying(expanded: true); await wait(4)
            }
        case "end":
            // YOI-47: the end of the song as Now Playing's list ends it
            enter(); await wait(3)
            focusMockClock?.seek(focusMockClock.map { $0.length - 26 } ?? 0); await wait(24)
        default:
            enter()
        }
    }

    /// The mock's next song (another mock album): NEXT's sweep and the track change's sink / rise.
    private func focusInkScriptSkip(sameAlbum: Bool = false) async {
        focusInkTransport(.next, .next)
        var m = model.mockPlayback
        if sameAlbum {
            let tracks = m.album.tracks
            let k = ((tracks.firstIndex { $0.id == m.track.id } ?? 0) + 1) % max(tracks.count, 1)
            m.track = tracks[k]
        } else {
            let all = MockLibrary.allAlbums
            let i = ((all.firstIndex { $0.id == playback.album.id } ?? 0) + 1) % all.count
            m.album = all[i]
            m.track = all[i].tracks[min(2, all[i].tracks.count - 1)]
        }
        model.mockPlayback = m
    }
    #endif

    /// The spine beside the big cover (square / portrait tablet) and the About facts under the two-column cover,
    /// where the stage stands them; they come in with the stage's last stretch.
    @ViewBuilder private var focusInkExtras: some View {
        let p = playback
        ZStack(alignment: .topLeading) {
            if inkFocus, let r = focusInk.spine {
                spineView(p, slot: SpineSlot(band: r.width, length: r.height), ink: focusInk.textDim,
                          onInk: { focusInk.spineInkLength = $0 })
                    .frame(width: r.width, height: r.height, alignment: .leading)
                    .offset(x: r.minX, y: r.minY)
                    // comes once the cover has settled, and steps out of the returning rating column's way at once
                    .transition(.asymmetric(
                        insertion: .opacity.animation(reduceMotion ? Yoin.effects : Yoin.effects.delay(0.5)),
                        removal: .opacity.animation(reduceMotion ? Yoin.effects.speed(2) : .linear(duration: 0.05))))
            }
            if let r = focusInk.aboutBlock {
                // YOI-47: the facts take the title's continuous tone, their labels the artist line's
                FocusInkAbout(items: spineItems(p).0.map { ($0.label, $0.value) }, rect: r,
                              color: focusInk.textTitle ?? scheme.onSurface, labelColor: focusInk.textDim,
                              single: !wide, shown: inkFocus && (wide || focusIdle), onInk: { focusInk.aboutInk = $0 })
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        // the server's facts for it, where no spine is on the page to have read them (a phone)
        .task(id: inkFocus ? engineTrack.map(NowPlayingData.key) : nil) {
            guard inkFocus, let t = engineTrack else { return }
            await data.loadServerFacts(t, client: model.session.client)
        }
        .allowsHitTesting(false)
    }

    private func handleRestGeometry(_ now: PageGeometry) {
        // Window resize or rotation (e.g. iPad Split View / Stage Manager) always updates geometry.
        if let frozen = frozenGeometry, abs(now.size.width - frozen.size.width) > 1 {
            if keyboardVisible && keyboardHeight <= 0.5 { keyboardVisible = false }
            clearFrozenGeometry()
            restGeometry.value = now
            return
        }
        guard !keyboardOwned && !keyboardVisible else { return }
        if let frozen = frozenGeometry, abs(now.size.height - frozen.size.height) <= 1 {
            clearFrozenGeometry()
        }
        if frozenGeometry == nil { restGeometry.value = now }
    }

    private func handleKeyboardOwnedChange(_ owned: Bool) {
        if owned {
            if frozenGeometry == nil { frozenGeometry = restGeometry.value }
        } else if !keyboardVisible && frozenGeometry != nil {
            clearFrozenGeometry()
        }
    }

    private func clearFrozenGeometry() {
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) { frozenGeometry = nil }
    }

    struct PageGeometry: Equatable {
        var size: CGSize
        var top: CGFloat
        var bottom: CGFloat
        var minY: CGFloat
    }

    private final class GeometryBox {
        var value: PageGeometry?
    }

    private final class BandAnchorBox {
        var cover: CGPoint = .zero
        var lyrics: CGPoint?
    }

    /// iPad Full in a Wide window (≥ 840 wide, ≥ 480 tall, the window's own
    /// size: the page plus its system insets).
    static func isWide(padFull: Bool, geometry g: PageGeometry) -> Bool {
        #if DEBUG
        // `-npPadFrame enlarged`: the Medium window's enlarged column on any iPad (QA).
        if UserDefaults.standard.string(forKey: "npPadFrame") == "enlarged" { return false }
        #endif
        return padFull && NowPlayingPadFrame.resolve(width: g.size.width, height: g.size.height + g.top + g.bottom) == .wide
    }

    // MARK: Morph

    /// Surface, cover and title: in quickly on open; on close they hold
    /// until they are nearly pill-sized, then hand over to the pill.
    private var presenceFade: Animation {
        if model.slowMorph { return open ? .easeOut(duration: 1) : .easeIn(duration: 1.5).delay(4.2) }
        return open ? .spring(response: 0.18, dampingFraction: 1) : Yoin.effects.delay(0.12)
    }

    /// Everything else: in once the page has room, out at once on close.
    private var contentFade: Animation {
        if model.slowMorph { return open ? .easeIn(duration: 2).delay(3.5) : .easeOut(duration: 1) }
        return open ? Yoin.effects.delay(0.08) : .spring(response: 0.2, dampingFraction: 1)
    }

    /// Pill title (15 pt) over the hero title (36 pt).
    private static let titleFoldScale: CGFloat = 15 / 36

    // MARK: Interaction

    /// A control reports a finger down / up. The glass progress bar stays
    /// for a second after the last finger lifts.
    private func touch(_ source: String, _ down: Bool) {
        release?.cancel()
        if down {
            scrubbing = source == "progress"
            touching.insert(source)
            if !interacting { withAnimation(Yoin.spatial) { interacting = true } }
        } else {
            touching.remove(source)
            guard touching.isEmpty else { return }
            release = Task { @MainActor in
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled, touching.isEmpty else { return }
                withAnimation(Yoin.spatial) { interacting = false }
            }
        }
    }

    // MARK: Background (iOS)

    /// The iPad side panel's room: Full's frosted glass over the neighbouring albums' colours (not the flat
    /// surfaceContainer → background gradient it had, which read as a card stuck on the window), edge to edge.
    /// No matched geometry: Full is the morph's source.
    private var panelBase: some View {
        ZStack {
            neighbourAmbient
            Rectangle().fill(.clear)
                .labGlass("npBackground", scheme: scheme, brand: brand, auto: scheme.background, in: Rectangle())
        }
        .ignoresSafeArea()
    }

    /// Frosted glass over the albums around this one: previous album's color
    /// at the top edge, next album's at the bottom, this cover in the middle.
    private var base: some View {
        ZStack {
            neighbourAmbient.clipShape(baseShape)
            baseShape.fill(.clear)
                .labGlass("npBackground", scheme: scheme, brand: brand, auto: scheme.background, in: baseShape)
        }
        .matchedGeometryEffect(id: "np.surface", in: npNamespace, isSource: open)
        .npFade(open, presenceFade)
        .ignoresSafeArea()
    }

    /// Colors come from each album's own scheme (Palette seed → MCU
    /// SchemeExpressive): this one's primary in the middle, the previous
    /// album's at the top edge, the next album's at the bottom.
    private var neighbourAmbient: some View {
        NowPlayingAmbient(scheme: scheme)
    }

    // MARK: Content (Android CompactPlayingContent)

    private func content(size: CGSize, bottomInset: CGFloat, windowHeight: CGFloat) -> some View {
        let p = playback
        let column = size.height - max(bottomInset, 16) + bottomInset
        // iPad Full in a Medium window: Android's enlarged phone (the column
        // grows to window − 160, ≤ 640, its rating column with it). The phone
        // and the side panel are the phone column.
        let enlargedColumn = model.isPad && !panel ? NowPlayingPadFrame.enlargedColumnWidth(windowWidth: size.width) : nil
        let ratingColumn = enlargedColumn.map { NowPlayingPadFrame.enlargedRatingColumn(column: $0) }
            ?? Tokens.np.PHONE_RATING_COLUMN.cg
        let controlSize = enlargedColumn.map { NowPlayingPadFrame.enlargedControlSize(column: $0) }
            ?? Tokens.np.CONTROL_SIZE.cg
        let budget = NowPlayingBudget(
            width: size.width,
            height: column,
            forceShort: demo == nil && model.npForceShort,
            enlarged: enlargedColumn.map {
                EnlargedSpec(columnWidth: Float($0), ratingColumn: Float(ratingColumn),
                             controlSize: Float(controlSize))
            }
        )
        let stageWidth = budget.stageWidth
        // Focus v15 near square: the ink lines and the title leave the column for the window's width.
        let inkSpread = enlargedColumn == nil ? nil : NowPlayingPadFrame.inkSpreadMargin(
            window: CGSize(width: size.width, height: windowHeight), stageWidth: stageWidth)
        // A stale focus (the window can no longer grow the cover) reads as compact.
        let focusOffered = budget.focus != nil
        let stage: NowPlayingStage = self.stage == .focus && !focusOffered ? .compact : self.stage
        let pose = stage == .focus ? (budget.focus ?? budget.rest) : budget.rest
        let expanded = stage == .expanded
        // Option B by height alone (Android nowPlayingTabsInTopBar, owner 2026-11-27): only where the budget
        // folds the resting lyrics to one line do Lyrics / About / Note ride the top bar's end, on the expanded
        // page only (they come and go with the docked cover, owner 2026-11-30); every taller column keeps the
        // 52 pt button group when expanded.
        let tabsInBar = NPChrome.tabsInTopBar(lyricOneLine: budget.rest.oneLineLyric)
        // The pager's target page (Android targetPage): the tabs and the
        // bar under the page switch half way through a swipe.
        let page = NowPlayingDetailPage(rawValue: shownTab) ?? .lyrics
        // Expanded (Android ExpandedTopBarHeight …): the cover docks into the
        // top bar, the transport steps away, the page takes what is left.
        let topBarH = expanded ? NowPlayingExpanded.topBar : pose.topBar
        let coverGap = expanded ? NowPlayingExpanded.coverGap : pose.coverGap
        let tabsH = expanded ? (tabsInBar ? 0 : NowPlayingExpanded.tabRow) : pose.tabs
        let tabGap = expanded ? (tabsInBar ? 0 : NowPlayingExpanded.tabGap) : pose.tabGap
        let transportH = expanded ? 0 : pose.transport
        let accessory = expanded
            ? (page == .note || page == .about ? NowPlayingExpanded.writeBar + NowPlayingExpanded.writeBarGap
                // Idle (Android auto-immersive): the tools step away and
                // their slot folds; the title sinks, the lyrics grow.
                : page == .lyrics && engineTrack != nil
                    ? (lyricToolsIdle ? NowPlayingExpanded.bareAccessory : NowPlayingExpanded.lyricTools)
                // The demo phone's lyrics keep their keys (no idle there).
                : page == .lyrics && demo != nil ? NowPlayingExpanded.lyricTools
                : NowPlayingExpanded.bareAccessory)
            : pose.pills
        // Focus v15: the pills step away and the ink lyrics take the room the pose left above the hero (the
        // transport sits on the hero, as Android's phone column), so as many lines as fit show.
        let inkRoom = inkFocus && !expanded ? pose.slack + accessory : 0
        let accessoryH = accessory - (inkFocus && !expanded ? accessory : 0)
        let slack = expanded ? 0 : pose.slack - (inkFocus ? pose.slack : 0)
        let coverH = pose.cover
        let clear = expanded
            ? max(0, column - topBarH - coverGap - tabsH - tabGap - pose.hero - accessory)
            : pose.lyricWindow + inkRoom
        let oneLine = pose.oneLineLyric
        let restCover = budget.rest.cover
        return VStack(alignment: .leading, spacing: 0) {
            topBar(p, docked: expanded, tabs: tabsInBar)
                .frame(height: topBarH)
                // Focus v15: the chrome steps away on the stage's clock (gone by e .33, back early leaving).
                .animation(inkFocus ? inkMotion(.chrome) : (stage == .focus ? .easeOut(duration: 0.08) : Yoin.effects)) {
                    $0.opacity(stage == .focus ? 0 : 1)
                }
                .allowsHitTesting(stage != .focus)
                .modifier(MorphFlightChromeFade())
                .npFade(open, contentFade)
            // A height-capped cover leaves a band between it and the rating
            // column: the spine reads the song there (Android spineBand).
            let spineBand = NowPlayingSpine.band(stageWidth: stageWidth, cover: restCover, ratingColumn: ratingColumn)
            // Focus is the shared Immersive only (Android dropped its private short focus, 2026-11-27): where
            // the budget offers none, the cover is a plain image.
            coverRow(expanded ? restCover : coverH, retreat: stage != .compact,
                     dock: expanded && restCover > 0 ? CoverDock(cover: restCover, topBar: NowPlayingExpanded.topBar) : nil,
                     tappable: focusOffered || stage != .compact,
                     ratingColumn: ratingColumn,
                     spine: spineBand >= NowPlayingSpine.minWidth ? SpineSlot(band: spineBand, length: restCover) : nil) {
                coverTapped(focusOffered: focusOffered)
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)
            // Expanded, the row folds away and the cover flies on to the bar.
            .frame(height: expanded ? 0 : coverH, alignment: .top)
            .zIndex(1)
            Spacer().frame(height: coverGap)
            tabsSlot(expanded: expanded)
                .frame(height: tabsH, alignment: .top)
                // Expanded, the clip stands off so the glass tabs' own edge
                // light and shadow aren't cut to a hard line.
                .clipShape(Rectangle().inset(by: expanded && !tabsInBar ? -64 : 0))
                // The tabs are in the top bar there: the folded slot takes no touch.
                .allowsHitTesting(!tabsInBar)
                .animation(inkMotion(.chrome)) { $0.opacity(inkFocus ? 0 : 1) }
                .npFade(open, contentFade)
            Spacer().frame(height: tabGap)
            // The lyrics run on under the glass transport; the current line
            // always sits in the clear band above it.
            ZStack(alignment: .top) {
                lyricArea(p, page: page, stage: stage, preview: pose.preview, clear: clear, under: transportH,
                          anchor: oneLine
                              // OneLineLyricRow: the 32 pt line centered in its slot.
                              ? Self.oneLineAnchor(clear)
                              : clear * Tokens.np.LYRICS_ANCHOR_FRACTION.cg, fadeTop: !oneLine, oneLine: oneLine)
                // At rest, the one-line lyric sits midway between the cover's bottom edge and the PLAY row
                // (owner 2026-11-30, Android a56df33e3): its slot starts the cover gap below the cover and ends
                // on the transport, so it rises by half that gap. The stage spring carries it into Expanded
                // (the window moves as one, so nothing of the line is clipped); focus keeps its slot centring.
                .offset(y: oneLine && stage == .compact
                        ? -Self.oneLineRestRise(coverGap: coverGap, tabs: tabsH, tabGap: tabGap) : 0)
                .glowAnchor(.lyrics, glow)
                // (the column's own clip is open while the title is wider than it: the About neighbour is cut here)
                .modifier(SideClip(enabled: enlargedColumn != nil, leading: false, trailing: inkFocus && inkSpread != nil,
                                   reach: max(size.width, size.height)))
                // Focus v15: the list hands over to the ink lines (leaving over e .12–.50, crossing them).
                .animation(inkMotion(.list)) { $0.opacity(inkHidesList ? 0 : 1) }
                .modifier(MorphFlightChromeFade())
                .accessibilityHidden(inkHidesList)
                .onGeometryChange(for: CGFloat.self) { $0.frame(in: npSpace).minY } action: { focusInk.lyricsTop = $0 }
                // The small About window takes its own taps (its Settings /
                // Retry buttons first, Android SongInfoDisplay in a tap-to-open box).
                // The one-line row is always the lyrics (its tabs come with the expanded page, in the top bar).
                let windowPage: NowPlayingDetailPage = stage == .focus || oneLine ? .lyrics : page
                if !expanded && !unsyncedLyricsShown(windowPage, stage: stage) && !(windowPage == .about && stage == .compact)
                    && !inkHidesList {
                    // The small window (and the focused line) open the page.
                    Color.clear
                        .frame(height: clear)
                        .contentShape(.rect)
                        .onTapGesture { openPage(windowPage) }
                        .accessibilityAddTraits(.isButton)
                        .accessibilityLabel(windowPage.title)
                }
                // The single column: the time labels under the wave (no width threshold).
                transport(p, control: controlSize, labelsBeside: NPChrome.timeLabelsBeside(twoColumns: false))
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: npSpace).minY } action: { focusInk.controlsTop = $0 }
                    // Focus: taps here (and round them) are the controls', never the lyrics' (YOI-47)
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: npSpace) } action: { focusInk.controlsRect = $0 }
                    // Focus v15 at ease: the controls step away and the ink lyrics run on through their slot
                    // (Android focus at ease); a tap anywhere brings them back.
                    .modifier(FocusKeysFade(host: focusInk))
                    .padding(.top, clear)
                    .opacity(expanded ? 0 : 1)
                    .offset(y: expanded ? 48 : 0)
                    .allowsHitTesting(!expanded)
            }
            .frame(height: clear + transportH, alignment: .top)
            // The whole window takes the swipe, empty parts included.
            .contentShape(.rect)
            // Not in focus, nor on the one-line row (Android: swipe once the
            // lyric page has room), nor while selecting, writing or asking.
            .gesture(pagerPan(enabled: stage != .focus && !(oneLine && stage == .compact)
                                  && !lyricsSelecting && !composing && !asking
                                  // (Not on the demo phone: a sideways drag there turns the tips.)
                                  && demo == nil))
            .npFade(open, contentFade)
            Spacer().frame(height: slack)
            hero(p, inline: budget.inlineHero)
                .animation(inkMotion(.tones), value: inkOnControls)
                .geometryGroup() // only the tones run on that; the place moves with the page
                // Where the ink lines leave the column, the title spreads with them (Android heroSpread).
                .padding(.horizontal, inkFocus
                         ? inkSpread.map { $0 - (size.width - stageWidth) / 2 - Tokens.np.COLUMN_PADDING.cg } ?? 0
                         : 0)
                .onGeometryChange(for: CGFloat.self) { $0.frame(in: npSpace).minY } action: { focusInk.titleTop = $0 }
                // StageHeightSlot: content at the top, air below.
                .frame(height: pose.hero, alignment: .top)
            accessorySlot(page: page, expanded: expanded,
                          rowWidth: min(stageWidth, size.width) - Tokens.np.COLUMN_PADDING.cg * 2)
                // The expanded page's bar rides the swipe (Android's
                // accessory pager, at most half a page either way); the
                // pills at rest belong to every page and stay.
                .offset(x: expanded ? -(pagerPosition - CGFloat(shownTab)) * pagerStride : 0)
                .frame(height: accessoryH, alignment: .bottomLeading)
                .overlay(alignment: .bottom) {
                    // Android lyricToolsWakeGuard: once the tools have faded
                    // away, the first tap where they stood only brings them
                    // back (the title sank into that band). While they fade,
                    // the keys still take their taps.
                    if LyricToolsIdleRules.wakeGuardUp(hidden: lyricToolsHidden) && expanded {
                        Color.clear
                            .frame(height: NowPlayingExpanded.lyricTools)
                            .contentShape(.rect)
                            .onTapGesture { wakeLyricTools() }
                            .accessibilityHidden(true)
                    }
                }
                .animation(inkFocus ? inkMotion(.chrome) : (stage == .focus ? .easeOut(duration: 0.08) : Yoin.effects)) {
                    $0.opacity(stage == .focus ? 0 : 1)
                }
                .allowsHitTesting(stage != .focus)
                .modifier(MorphFlightChromeFade())
                .npFade(open, contentFade)
        }
        .padding(.horizontal, Tokens.np.COLUMN_PADDING.cg)
        // Focus v15: this column offers focus; the ink lyrics run in its text column (global x, width).
        .onGeometryChange(for: CGRect.self) { $0.frame(in: npSpace) } action: { f in
            // (not while a pull-down in Focus scales the page: the ink lines would be re-laid narrower and back)
            if inkFocus && npMorph?.inFlight == true { return }
            let pad = Tokens.np.COLUMN_PADDING.cg
            if let inkSpread {
                let pageLeft = f.minX - (size.width - f.width) / 2
                focusInk.lyricColumn = (pageLeft + inkSpread, size.width - inkSpread * 2)
                focusInk.lyricTypeColumn = f.width - pad * 2
            } else {
                focusInk.lyricTypeColumn = nil
                focusInk.lyricColumn = (f.minX + pad, f.width - pad * 2)
            }
        }
        .onChange(of: focusOffered && demo == nil, initial: true) { _, on in
            focusInk.eligible = on
            focusInk.twoColumn = false
            focusInk.focusCoverSize = .nan
        }
        .frame(maxHeight: .infinity, alignment: .top)
        // The enlarged column, centred in the window (the phone: the window).
        .frame(width: min(stageWidth, size.width))
        // Its pager's neighbours wait beside the column, where the phone's
        // wait off screen: the column's sides cut them (top and foot stay open).
        // Where Focus v15's title spreads past both sides, they open; the lyrics then cut their own neighbour.
        .modifier(SideClip(enabled: enlargedColumn != nil,
                           leading: enlargedColumn != nil && !(inkFocus && inkSpread != nil),
                           trailing: enlargedColumn != nil && !(inkFocus && inkSpread != nil),
                           reach: max(size.width, size.height)))
        .frame(maxWidth: .infinity)
    }

    // 1. Top bar: ⌄ + String(localized: "PLAYING FROM ALBUM") / album name. Expanded (Android
    // StageTopBar docked): the chevron turns to point back, the cover lands
    // in the 48 pt slot after it and the label steps 10 aside.
    /// `tabs`: the column whose resting lyrics fold to one line carries Lyrics / About / Note at the bar's
    /// end (option B by height, Android `nowPlayingTabsInTopBar`) while the page is expanded: they ride in and
    /// out with the docked cover (owner 2026-11-30: at rest, up in the corner, they read odd; the 2026-11-27
    /// rest-state tabs are gone).
    /// Two lines beside the 48 key: larger ones ran into each other and the cover.
    private static let fromTextLimit: CGFloat = 1.4

    private func topBar(_ p: PlaybackSnapshot, docked: Bool, tabs: Bool = false) -> some View {
        HStack(spacing: 4) {
            // A glass circle (the transport's secondary glass), so it reads
            // as a control over the page; it rides along with the drag.
            Button { stageBack() } label: {
                // Android StageTopBar: 28 dp ChevronDown in onSurfaceVariant.
                YoinIcon("chevron_down", size: Tokens.np.CHEVRON_GLYPH.cg)
                    .rotationEffect(.degrees(docked ? 90 : 0))
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .labContrast("transportSecondary")
                    .frame(width: 44, height: 44)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            // Solid surfaces: Android's StageTopBar, the glyph alone.
            .unlessSolid { $0.labGlass("transportSecondary", scheme: scheme, brand: brand,
                                       auto: scheme.surfaceContainerHighest, in: Circle()) }
            .frame(width: 48, height: 48)
            .accessibilityLabel(stage == .compact ? String(localized: "Collapse Now Playing") : String(localized: "Back"))
            // DockedCoverSlot: the cover row flies the cover into it.
            Spacer().frame(width: docked ? NowPlayingExpanded.dockedSlot : 0)
            let from = playingFrom
            if let temporary {
                // An Inbox entry's own audio: the small 收件箱 badge instead (Inbox phase 2).
                TemporaryBadge(temporary: temporary, scheme: scheme)
                    .offset(x: docked ? 10 : 0)
            } else {
            routeLink(from.route, label: from.hint) {
                VStack(alignment: .leading, spacing: 0) {
                    // PlayingFromLabel: labelSmall kind over labelMedium name; started from a list,
                    // the name alone (String(localized: "NOW PLAYING"), no link).
                    if let kind = from.kind {
                        Text(kind)
                            .yoinRole(Tokens.type.labelSmall, limit: Self.fromTextLimit)
                            .foregroundStyle(scheme.onSurfaceVariant.opacity(0.55))
                    }
                    // The album / playlist / artist scrolls rather than ending in "…" (YOI-71).
                    MarqueeText.card(from.name, role: Tokens.type.labelMedium, color: scheme.onSurface, limit: Self.fromTextLimit)
                }
            }
            .lineLimit(1)
            .padding(.vertical, 2)
            .padding(.horizontal, 4)
            .offset(x: docked ? 10 : 0)
            }
            Spacer(minLength: 0)
            // In the tree only while docked: hidden tabs take no taps. They fade in and rise 8 pt with the
            // docked cover, in the stage change's own transaction (Yoin.stageSettle), and leave the same way
            // (Android StageTopBar endTabs: alpha = detail progress, 8 dp rise).
            if tabs && docked {
                topBarTabs()
                    .layoutPriority(1)
                    .transition(.opacity.combined(with: .offset(y: 8)))
            }
            // The side panel's corner button: Full Now Playing (Android topBarAction).
            if demo != nil {
                // The demo phone is a phone: no panel to open in full.
            } else if panel {
                panelToggle(fullscreen: false)
            } else if model.isPad, npMorph == nil, model.padPanelFits {
                // The enlarged Full goes back to the panel where one fits.
                panelToggle(fullscreen: true)
            }
        }
        // Android: page padding 24 + 4 at the start, and the 48 dp icon button
        // centers its 28 dp glyph, so the glyph starts 10 dp further in.
        .padding(.leading, 4)
    }

    /// The text tabs at the top bar's end (Android CompactTextTabs in StageTopBar), on the expanded page: they
    /// follow the pager. Each keeps a 44 pt touch target.
    private func topBarTabs() -> some View {
        let position = pagerPosition
        let shown = shownTab
        return HStack(spacing: 0) {
            ForEach(NowPlayingDetailPage.allCases, id: \.self) { page in
                let i = page.rawValue
                let on = shown == i
                let sel = NowPlayingPager.selection(of: i, at: position)
                Button {
                    settlePager(on: i)
                } label: {
                    Text(page.title)
                        .yoinRole(Tokens.type.labelLarge, weight: on ? .bold : nil, limit: 1.3)
                        .foregroundStyle(scheme.onSurfaceVariant.opacity(0.5 + 0.5 * sel))
                        .scaleEffect(x: 1 + (Tokens.np.TAB_SELECTED_STRETCH.cg - 1) * sel, y: 1, anchor: .leading)
                        .fixedSize()
                        .padding(.horizontal, Tokens.np.TAB_GAP.cg / 2)
                        .frame(minHeight: 44)
                        .contentShape(.rect)
                }
                .buttonStyle(.plain).pointerHighlight()
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }

    /// Android PanelToggleButton: a 44 pt secondaryContainer circle with a
    /// 20 pt glyph — open in full from the panel, back to the panel from Full.
    private func panelToggle(fullscreen: Bool) -> some View {
        Button {
            if fullscreen { model.npFullToPanel() } else { model.npPanelToFull() }
        } label: {
            YoinIcon(fullscreen ? "close_fullscreen" : "open_in_full", size: 20)
                .foregroundStyle(scheme.onSecondaryContainer)
                .frame(width: 44, height: 44)
                .background(scheme.secondaryContainer, in: .circle)
                .contentShape(.circle)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(fullscreen ? String(localized: "Back to side panel") : String(localized: "Full screen"))
    }

    // 2. Cover + rating column.
    /// `retreat`: focus / expanded fold the rating column away (Android
    /// ratingRetreatProgress); `dock`: expanded flies the cover into the top bar.
    private func coverRow(_ cover: CGFloat, retreat: Bool, dock: CoverDock?, tappable: Bool,
                          ratingColumn: CGFloat = Tokens.np.PHONE_RATING_COLUMN.cg,
                          spine: SpineSlot? = nil,
                          dissolve: Bool = false,
                          onTap: @escaping () -> Void) -> some View {
        let p = playback
        return HStack(alignment: .top, spacing: 0) {
            CoverArt(palette: p.album.palette, cornerRadius: 0, seed: p.album.seed)
                .frame(width: cover, height: cover)
                // ContinuousRoundedCornerShape(16dp), smoothing 0.6 ≈ Apple's continuous corners.
                // Folded, it takes the pill cover's 42 pt frame and 6 pt corners.
                .clipShape(.rect(cornerRadius: open ? Tokens.shape.NOW_PLAYING_COVER.cg : 6, style: .continuous))
                // World: the cover is a physical object (contact shadow).
                .labCoverShadow()
                // Focus v15: the stage starts and ends on this rect, and draws the cover while it moves.
                .onGeometryChange(for: CGRect.self) { $0.frame(in: npSpace) } action: {
                    focusInk.appCover = $0
                    if stage != .focus { focusInk.restingCover = $0 }
                }
                .opacity(inkOwnsCover ? 0 : 1)
                .matchedGeometryEffect(id: panel ? "np.cover.panel" : "np.cover", in: npNamespace, isSource: open)
                .npFade(open, presenceFade)
                .npMorphAnchor(.cover)
                .glowAnchor(.cover, glow)
                // A right-click: the song's sheet, inside the cover's tap so it never focuses the artwork.
                .onSecondaryClick {
                    PlaylistActions.shared.openMenu(PlaylistEntry(album: p.album, track: p.track), context: .nowPlaying)
                }
                .modifier(CoverStageEffect(dock: dock, tappable: tappable,
                                           label: stage == .focus ? String(localized: "Show lyrics and rating") : String(localized: "Focus artwork"),
                                           onTap: onTap))
                // Android NowPlayingCoverMenu: long-press = the song's sheet (+ Keep screen on).
                .modifier(CoverMenuHold(entry: PlaylistEntry(album: p.album, track: p.track), demo: demo))
                // YOI-47: in Focus a double tap on the cover likes the song; VoiceOver gets the same like
                .modifier(FocusLikeAction(on: inkFocus && focusLikeOffered) {
                    let c = focusInk.stageCover
                    focusLike(at: CGPoint(x: c.midX, y: c.midY))
                })
                .demoTarget("cover")
            if let spine {
                // It fades with the rating's retreat (Android 1 − ratingRetreatProgress)
                // and its slot folds with the rating column's.
                spineView(p, slot: spine)
                    .frame(width: spine.band, height: spine.length, alignment: .leading)
                    .opacity(retreat ? 0 : 1)
                    .allowsHitTesting(!retreat)
                    .frame(width: retreat ? 0 : spine.band, alignment: .leading)
                    .npFade(open, contentFade)
            }
            Spacer().frame(width: retreat ? 0 : Tokens.np.RATING_GAP.cg)
            VStack(spacing: 0) {
                // The rating bar and its Sing form are one bar (ColumnBar.swift): turning Sing on slides the fill
                // from the score to the vocal level and gives the number's slot to the microphone (Android PR #395).
                SingRatingMorph(showSing: showSingInRatingColumn) {
                  if temporary != nil {
                    LockedRatingBar(scheme: scheme, onHint: showLockedHint)
                  } else {
                    RatingBar(value: ratingBinding, scheme: scheme, held: ratingHeld,
                              gestureKey: engineTrack.map(NowPlayingData.key) ?? "mock", haptics: demo == nil,
                              onHold: { down in
                        // One spring lifts and settles the bar (scale, glass, shadow).
                        withAnimation(Yoin.spatial) { ratingHeld = down }
                        touch("rating", down)
                        if down {
                            ratingTarget = engineTrack
                            glowRatingHold(ratingBinding.wrappedValue)
                        } else if let t = ratingTarget {
                            // Committed to the song the finger went down on.
                            let value = ratingBinding.wrappedValue
                            data.commitRating(t, client: model.session.client)
                            ratingTarget = nil
                            glowRatingCommitted(value)
                        } else {
                            // Also a clear (onClear ran first): the bar's light drains away.
                            glowRatingCommitted(ratingBinding.wrappedValue)
                        }
                    }, clearTarget: ratingClear, onClear: clearRating)
                    .glowAnchor(.rating, glow)
                    .demoTarget("rating")
                    .onChange(of: ratingBinding.wrappedValue) { _, v in glowRatingHold(v) }
                    // A podcast episode is no song: nothing to rate.
                    .opacity(isEpisode ? 0 : 1)
                    .allowsHitTesting(!isEpisode)
                    .animation(Yoin.effects, value: isEpisode)
                  }
                } sing: { arrived in
                    SingVocalVerticalSlider(
                        level: model.sing.sliderPosition,
                        scheme: scheme,
                        haptics: demo == nil,
                        arrived: arrived,
                        fromRating: ratingBinding.wrappedValue,
                        onLevelChange: { nextLevel in
                            model.sing.setSliderPosition(nextLevel)
                        },
                        onExit: {
                            model.sing.exit()
                        }
                    )
                }
                .frame(width: Tokens.np.RATING_BAR_WIDTH.cg, height: max(0, cover - Tokens.np.RATING_BAR_INSET.cg))

                Spacer().frame(height: Tokens.np.RATING_TO_HEART_GAP.cg)

                // Holding the rating bar turns the heart (or Sing's key) into the clear button (RatingClear.swift).
                // Always the same target (an episode's or Sing's bar never arms it), so the slot keeps its structure
                // and Sing's heart ⇄ microphone morph its state.
                RatingClearSlot(target: ratingClear, starred: isFavorite, scheme: scheme) {
                    SingAwareFavoriteSlot(
                        showSing: showSingInFavoriteSlot,
                        isPreparing: model.sing.isPreparing,
                        isFavorite: isFavorite,
                        isEpisode: isEpisode,
                        heartKnown: heartKnown,
                        scheme: scheme,
                        haptics: demo == nil,
                        onExit: { model.sing.exit() }
                    ) {
                        // Nor to like; a Spotify song whose Liked Songs read hasn't answered shows its heart dimmed
                        // and still, not an empty heart that would save it.
                        heart
                    }
                }

                Spacer().frame(height: Tokens.np.HEART_BOTTOM_GAP.cg)
            }
            // World: pressing the rating lifts the heart with it; their glass
            // shares one container, so the two shapes reach for each other.
            .background(alignment: .top) {
                if heartLifts {
                    RatingHeartLift(lifted: ratingHeld, scheme: scheme,
                                    bar: CGSize(width: Tokens.np.RATING_BAR_WIDTH.cg,
                                                height: max(0, cover - Tokens.np.RATING_BAR_INSET.cg)),
                                    gap: Tokens.np.RATING_TO_HEART_GAP.cg, heart: Tokens.np.HEART_SIZE.cg,
                                    heartTint: heartSurfaceTint, hasHeart: hasHeart, clear: ratingClear)
                }
            }
            .frame(width: ratingColumn)
            .offset(x: retreat ? 72 : 0)
            // Two columns: the column breaks into dots as it goes (Android
            // dotDissolve on the landscape rating); the phone keeps its fade.
            .modifier(FocusDissolve(progress: retreat ? 1 : 0, dots: dissolve))
            .allowsHitTesting(!retreat)
            .frame(width: retreat ? 0 : ratingColumn, alignment: .leading)
            .npFade(open, contentFade)
        }
        .background(alignment: .topLeading) {
            NowPlayingFocusField(scheme: scheme, size: cover, on: stage == .focus && !focusInk.poolActive)
                .npFade(open, contentFade)
        }
    }

    /// The spine's facts (Android spineItems): the lyrics' credits, else the cached
    /// About credits (never a Gemini request), and, on Subsonic, the server's own record of the song.
    private func spineView(_ p: PlaybackSnapshot, slot: SpineSlot, ink: Color? = nil,
                           onInk: @escaping (CGFloat) -> Void = { _ in }) -> some View {
        let (items, key) = spineItems(p)
        return NowPlayingSpineView(items: items, songKey: key, length: slot.length, band: slot.band,
                                   ink: ink ?? scheme.onSurfaceVariant, onInk: onInk)
            // The server's facts, without asking Gemini (About's page asks it).
            .task(id: engineTrack.map(NowPlayingData.key)) {
                guard let t = engineTrack else { return }
                await data.loadServerFacts(t, client: model.session.client)
            }
    }

    /// The spine's facts and their song key (the spine, and Focus v15's About under the two-column cover).
    private func spineItems(_ p: PlaybackSnapshot) -> ([SpineItem], String) {
        let items: [SpineItem]
        let key: String
        if let t = engineTrack {
            items = NowPlayingSpine.items(entries: SongAboutLoader.shared.store.entries(AboutSong(t).key),
                                          facts: data.spineFacts(t), album: t.album, artist: t.artist,
                                          title: t.title, labels: .localized, credits: data.lyricCredits(t))
            key = NowPlayingData.key(t)
        } else {
            var entries: [SongAboutStore.Entry] = []
            #if DEBUG
            entries = SongAboutDemo.rows() ?? []
            #endif
            items = NowPlayingSpine.items(entries: entries, facts: nil, album: p.album.title,
                                          artist: p.track.artist ?? p.album.artist, title: p.track.title,
                                          labels: .localized)
            key = "\(p.album.title)\u{0}\(p.track.title)"
        }
        return (items, key)
    }

    /// The engine's song: this device's (or a synced) rating, nil = never
    /// rated (Android reads local_ratings only, never the server's stars);
    /// the mock: the screenshot value.
    private var ratingBinding: Binding<Double?> {
        guard let t = engineTrack else {
            // The demo phone's song keeps its own score (a drag on its bar stays on the phone).
            if let demo { return Binding(get: { demo.rating }, set: { demo.rating = $0 }) }
            return $rating
        }
        return Binding(get: { data.rating(t) }, set: { data.dragRating($0, ratingTarget ?? t) })
    }

    /// The rating column's clear button: the Tips demo phone's own, else this page's.
    private var ratingClear: RatingClearTarget { demo?.ratingClear ?? ownRatingClear }

    /// The finger lifted on the clear button (or VoiceOver's "Clear rating"): the song goes back to not rated
    /// (never 0.0), the clear goes to the server and to cloud sync as a clear, and Undo puts the score back.
    /// The song is the one the press went down on.
    private func clearRating() {
        let target = ratingTarget ?? engineTrack
        ratingTarget = nil
        guard let t = target else {
            if let demo {
                withAnimation(Yoin.spatial) { demo.rating = nil }
            } else if let was = rating {
                // The signed-out mock song (screenshots): its own score, with the same Undo.
                withAnimation(Yoin.spatial) { rating = nil }
                if !ratingHeld { glowRatingCommitted(nil) }
                PlaylistActions.shared.show(String(localized: "Rating cleared"), action: .init(label: String(localized: "Undo")) {
                    withAnimation(Yoin.spatial) { rating = was }
                })
            }
            return
        }
        let client = model.session.client
        let store = data
        let was = withAnimation(Yoin.spatial) { store.clearRating(t, client: client) }
        // Not from a press (VoiceOver): the light drains here; a press drains it on release.
        if !ratingHeld { glowRatingCommitted(nil) }
        guard let was else { return }
        PlaylistActions.shared.show(String(localized: "Rating cleared"), action: .init(label: String(localized: "Undo")) {
            withAnimation(Yoin.spatial) { store.restoreRating(was, t, client: client) }
        })
    }

    /// The song changed under a held rating (auto-advance): Android cancels
    /// the replaced item's gesture without a commit. The draft is dropped, the
    /// bar settles, and RatingBar ignores the rest of that touch.
    private func ratingTargetReplaced() {
        guard let t = ratingTarget else { return }
        data.discardDraftRating(t)
        ratingTarget = nil
        glow.setHold(nil)
        withAnimation(Yoin.spatial) { ratingHeld = false }
        touch("rating", false)
    }

    /// Spotify plays a podcast episode.
    private var isEpisode: Bool { engineTrack.map(SpotifyEpisodes.isEpisode) ?? false }

    private var heartKnown: Bool { engineTrack.map(data.isHeartKnown) ?? true }

    private var isFavorite: Bool {
        guard let t = engineTrack else { return demo?.favorite ?? favorite }
        return data.isFavorite(t)
    }

    private func toggleFavorite() {
        let was = isFavorite
        // The heart filled: two beats and a ring of dots; emptied: a dim light drawn back in.
        // Apple Music's + adds to the library: dots pour into it.
        glow.glow(was ? .favoriteOff : (heartIsLibrary ? .gatherInto : .favoriteOn), from: .heart)
        // Android FavoriteButton: a confirm to like, a tick to unlike (not on the demo phone).
        if demo == nil {
            if was { UISelectionFeedbackGenerator().selectionChanged() }
            else { UINotificationFeedbackGenerator().notificationOccurred(.success) }
        }
        withAnimation(Yoin.spatialFast) {
            if let t = engineTrack {
                data.toggleFavorite(t, client: model.session.client, apple: model.store.apple)
            } else if let demo {
                demo.favorite.toggle()
            } else {
                favorite.toggle()
            }
        }
    }

    /// An Inbox entry's own audio plays (Inbox phase 2, `PlayableTrack.isTemporary`): the 收件箱 badge, 收进资料库 for
    /// the heart, the rating and notes locked. nil for every account's songs.
    private var temporary: NowPlayingTemporaryUI? { NowPlayingTemporaryUI(engineTrack) }

    /// The locked rating's or notes' tap: they open once it is kept.
    private func showLockedHint() { PlaylistActions.shared.show(InboxOriginalCopy.npLocked) }

    @ViewBuilder
    private var heart: some View {
        if let temporary {
            KeepInLibraryButton(scheme: scheme, size: Tokens.np.HEART_SIZE.cg) { keepRequest = temporary }
        } else if hasHeart {
            favoriteHeart
        } else {
            Color.clear.frame(width: Tokens.np.HEART_SIZE.cg, height: Tokens.np.HEART_SIZE.cg).accessibilityHidden(true)
        }
    }

    private var canAddCurrentToPlaylist: Bool {
        demo == nil && temporary == nil && PlaylistActions.shared.canAddToPlaylist(model.store)
    }

    private func openAddToPlaylistFromHeart() {
        guard canAddCurrentToPlaylist else { return }
        heartLongPressed = true
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        let current = model.playback
        PlaylistActions.shared.requestAdd([PlaylistEntry(album: current.album, track: current.track)])
    }

    private var favoriteHeart: some View {
        let favorite = isFavorite
        let canAdd = canAddCurrentToPlaylist
        // The liked heart borrows PAUSE's accent surface, or (World) keeps
        // its own in-flow tonal surface.
        let surface = favorite && lab.extra("heartLikedAccent") > 0.5 ? "transportPrimary" : "heart"
        return Button {
            if heartLongPressed {
                heartLongPressed = false
                return
            }
            toggleFavorite()
        } label: {
            YoinIcon(heartIcon(favorite), size: 24)
                // Android FavoriteButton: liked = onTertiary heart on a
                // tertiary circle, else onTertiaryContainer on
                // tertiaryContainer. Liked, the glass carries the tertiary
                // fill (like PAUSE carries primary) and the glyph stays
                // legible on it in both modes; unliked, plain glass.
                .foregroundStyle(favorite
                                 ? (lab.usesAccentOnColor(surface, dark: colorScheme == .dark)
                                    ? scheme.onTertiary : Color.white)
                                 : (heartTinted ? scheme.onTertiaryContainer : scheme.onSurfaceVariant))
                .labContrast(surface)
                .frame(width: Tokens.np.HEART_SIZE.cg, height: Tokens.np.HEART_SIZE.cg)
                .contentShape(.circle)
        }
        .buttonStyle(PressReport { touch("heart", $0) })
        .simultaneousGesture(
            LongPressGesture(minimumDuration: 0.45)
                .onChanged { _ in
                    if heartLongPressed { heartLongPressed = false }
                }
                .onEnded { _ in
                    openAddToPlaylistFromHeart()
                },
            including: canAdd ? .all : .none
        )
        .glowAnchor(.heart, glow)
        .modifier(HeartSurface(world: heartLifts, lifted: ratingHeld, rest: heartSurfaceTint,
                               surface: surface, scheme: scheme, brand: brand,
                               auto: favorite ? scheme.tertiary : scheme.tertiaryContainer))
        .scaleEffect(heartLifts && ratingHeld ? RatingLift.scale : 1)
        .animation(Yoin.effects, value: favorite)
        .accessibilityLabel(heartLabel(favorite))
        .accessibilityAction(named: Text("Add to playlist")) {
            if canAdd { openAddToPlaylistFromHeart() }
        }
    }

    /// World (liftInFlow, tonal heart): the heart rises into glass with the
    /// rating bar while the bar is held. Pressing the heart alone only toggles.
    private var heartLifts: Bool {
        lab.extra("liftInFlow") > 0.5 && lab.style("heart").variant == .none
            && !(isFavorite && lab.extra("heartLikedAccent") > 0.5)
    }

    /// The heart's own surface colour (liked: tertiary), kept in the glass.
    private var heartSurfaceTint: Color {
        let favorite = isFavorite
        let st = lab.style("heart")
        let o = st.tintOn ? lab.tintOpacity("heart", dark: colorScheme == .dark) : 0
        return st.role.color(in: scheme, brand: brand, auto: favorite ? scheme.tertiary : scheme.tertiaryContainer)
            .opacity(o)
    }

    /// Apple Music's button is add to library (Android TrackLibraryButton): + / ✓.
    private var heartIsLibrary: Bool { engineTrack?.provider == AppleMusicMapping.provider }

    private func heartIcon(_ on: Bool) -> String {
        heartIsLibrary ? (on ? "check" : "add") : (on ? "favorite_filled" : "favorite")
    }

    private func heartLabel(_ on: Bool) -> String {
        heartIsLibrary ? (on ? String(localized: "In library") : String(localized: "Add to library")) : (on ? String(localized: "Remove from favorites") : String(localized: "Add to favorites"))
    }

    /// The lab's heart style is tinted (Current preset): unliked takes
    /// tertiaryContainer's on-color, as on Android.
    private var heartTinted: Bool { lab.style("heart").tintOn && !lab.neutralTint("heart") }

    // 4. Text tabs.
    // The pager's state is read here and handed to the ForEach as values: its row closure only
    // captures `self` otherwise, and NowPlayingView's `==` (inputs only, never its @State) let
    // SwiftUI keep the old rows, so the highlight stayed on the first tab it was drawn on.
    // While the AI writes the About, its page holds its own footprint: no indicator in the tab row (Android PR #390).
    private var tabs: some View {
        let position = pagerPosition
        let shown = shownTab
        return HStack(spacing: 0) {
            ForEach(NowPlayingDetailPage.allCases, id: \.self) { page in
                let i = page.rawValue
                let on = shown == i
                // How selected it reads follows the finger (1 on the page, 0 a page away).
                let sel = NowPlayingPager.selection(of: i, at: position)
                Button { settlePager(on: i) } label: {
                    // CompactTextTabs: labelLarge (Bold on the page the pager is heading for).
                    Text(page.title)
                        .yoinRole(Tokens.type.labelLarge, weight: on ? .bold : nil, limit: 1.3)
                        .foregroundStyle(scheme.onSurfaceVariant.opacity(0.5 + 0.5 * sel))
                        .scaleEffect(x: 1 + (Tokens.np.TAB_SELECTED_STRETCH.cg - 1) * sel, y: 1, anchor: .leading)
                }
                .buttonStyle(.plain).pointerHighlight()
                .accessibilityAddTraits(on ? .isSelected : [])
                .padding(.leading, i == 0 ? 0 : Tokens.np.TAB_GAP.cg)
            }
        }
        .frame(height: Tokens.np.TAB_ROW_NOMINAL.cg, alignment: .top)
    }

    /// Android StageTabs, expanded: the three pages as a button group. They
    /// float over the page as it scrolls, so they're the NP pills' glass:
    /// the selected one primary-tinted (label as on the pills), the others
    /// primaryContainer-tinted.
    private var expandedTabs: some View {
        // As in `tabs`: the pager's state goes into the rows as values.
        let position = pagerPosition
        let shown = shownTab
        return GlassEffectContainer(spacing: 8) {
            HStack(spacing: 8) {
                ForEach(NowPlayingDetailPage.allCases, id: \.self) { page in
                    let on = shown == page.rawValue
                    // The selected pill's tint passes to the next with the finger.
                    let sel = NowPlayingPager.selection(of: page.rawValue, at: position)
                    let dark = colorScheme == .dark
                    let selectedInk: Color = lab.usesAccentOnColor("npFloating", dark: dark) ? scheme.onPrimary : Color.white
                    let restInk: Color = if lab.oneAccentPerLayer {
                        scheme.onSurface
                    } else {
                        lab.usesContainerOnColor("npFloating", dark: dark) ? scheme.onPrimaryContainer : Color.white
                    }
                    let restTint = lab.oneAccentPerLayer ? scheme.surfaceContainerHighest : scheme.primaryContainer
                    let restStrength = GlassLab.solidSurfaces ? 1 : 0.6
                    Button { settlePager(on: page.rawValue) } label: {
                        Text(page.title)
                            .yoinRole(Tokens.type.labelLarge, weight: on ? .bold : .medium, limit: 2)
                            // The ink turns with the bold, half way (a mid-swipe mix of the two
                            // inks sank into the mid-swipe tint).
                            .foregroundStyle(on ? selectedInk : restInk)
                            .labContrast(on ? "transportPrimary" : "npPills")
                            .frame(maxWidth: .infinity)
                            .frame(height: NowPlayingExpanded.tabRow)
                            // The unselected thinner on glass so selection reads in light too; solid keeps opaque roles.
                            .npPillGlass("npFloating",
                                         tint: restTint.mix(with: scheme.primary, by: Double(sel)),
                                         strength: restStrength + (1 - restStrength) * Double(sel), in: Capsule())
                            .contentShape(.capsule)
                            .animation(Yoin.effects, value: on)
                    }
                    .buttonStyle(PressScale())
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
        }
    }

    /// The text tabs at rest, the button group expanded (Android StageTabs). The lyric tools never ride the
    /// resting tab row, the enlarged column's included (owner 2026-11-27, Android dropped
    /// `toolsInCompactTabs`): they live on the expanded page's bottom row at every size.
    private func tabsSlot(expanded: Bool) -> some View {
        ZStack(alignment: .topLeading) {
            tabs
                .opacity(expanded ? 0 : 1)
                .offset(y: expanded ? -6 : 0)
                .allowsHitTesting(!expanded)
            expandedTabs
                .opacity(expanded ? 1 : 0)
                .offset(y: expanded ? 0 : 8)
                .allowsHitTesting(expanded)
        }
    }

    /// The pills at rest; the expanded Note page's write bar.
    /// `rowWidth`: the row the bar has (the lyric keys fit it, shared `lyricsKeyFit`).
    private func accessorySlot(page: NowPlayingDetailPage, expanded: Bool, rowWidth: CGFloat) -> some View {
        ZStack(alignment: .bottomLeading) {
            // The two-column player keeps Queue / Devices / Write in its top bar and is always expanded: no
            // pills under its tools (their glass ignored the zero opacity and the labels showed through,
            // under the Ask Gemini bar on About).
            if !wide {
                pills
                    .opacity(expanded || stage == .focus ? 0 : 1)
                    .allowsHitTesting(!expanded && stage != .focus)
            }
            if expanded && page == .note {
                // Android PageActionRow: the write capsule fills the row, Share at its end.
                HStack(alignment: .bottom, spacing: 8) {
                    NoteWriteBarCapsule(scheme: scheme) { startWriting() }
                    if demo == nil { pageShareKey(.note) }
                }
                .opacity(composing ? 0 : 1)
                .transition(.opacity.combined(with: .offset(y: 12)))
            }
            if expanded && page == .lyrics, let t = engineTrack {
                lyricTools(t, maxWidth: rowWidth)
                    .opacity(lyricToolsIdle ? 0 : 1)
                    .lyricKeysInteractive(LyricToolsIdleRules.keysInteractive(hidden: lyricToolsHidden))
                    .transition(.opacity.combined(with: .offset(y: 12)))
            } else if expanded && page == .lyrics, let demo {
                demoLyricTools(demo, maxWidth: rowWidth)
                    .transition(.opacity.combined(with: .offset(y: 12)))
            }
            if expanded && page == .about {
                // Android PageActionRow: the Ask pill fills the row, Share at its end.
                HStack(alignment: .bottom, spacing: 8) {
                    AskGeminiBar(state: about.askState, scheme: scheme, onFocus: startAsking,
                                 onDismissError: { about.dismissAskError() })
                    if demo == nil { pageShareKey(.about) }
                }
                .opacity(asking ? 0 : 1)
                .transition(.opacity.combined(with: .offset(y: 12)))
            }
        }
    }

    // MARK: Lyric tools (Android LyricsTools / LyricsActionBar / LyricsSelectionBar)

    private var loadedLyrics: NowPlayingData.LoadedLyrics? {
        guard let t = engineTrack, case .lines(let l) = data.lyricsState(t) else { return nil }
        return l
    }

    /// The editor opens on the song's lyrics as LRC (empty when there are none).
    private func editableLyrics(_ t: PlayableTrack) -> String {
        guard case .lines(let l) = data.lyricsState(t) else { return "" }
        return LyricsRules.editableText(l.lyrics)
    }

    /// The editor opens on this song (and only ever applies to it).
    private func openLyricsEditor(_ t: PlayableTrack) {
        lyricsEditTarget = t
        lyricsEditing = true
    }

    /// True when the Lyrics action bar (holding the 5th Sing key / expanded capsule) is visible on screen.
    private var isLyricsSingBarVisible: Bool {
        let lyricsOpen = wide ? (tab == 0 && stage != .focus) : (stage == .expanded && tab == 0)
        return lyricsOpen && !lyricsSelecting
    }

    /// Single Vocal Control Invariant: morph the rating column beside the cover into Vocal Slider + Exit
    /// ONLY when Sing is active and the Lyrics action bar capsule is NOT visible on screen (Phone Compact,
    /// or iPad Wide switched away from Lyrics). Never shows duplicate vocal sliders.
    private var showSingInRatingColumn: Bool {
        demo == nil && model.sing.isActive && !isLyricsSingBarVisible
    }

    /// Show the preparing mic 3-bar animation & exit button in the 44pt favorite slot as soon as
    /// Sing enters `.preparing` (not only `.active`), while the rating bar still waits for `.active`.
    private var showSingInFavoriteSlot: Bool {
        demo == nil && model.sing.isEnabled && !isLyricsSingBarVisible
    }

    /// The lyrics page's bottom row (Android LyricsActionBar, owner 2026-11-27): Sing (where the song can be
    /// sung) at the far left, then Search · Translate · Back to the current line · Select, Select at the far
    /// right; no Share key (lines are shared from select mode). On a row `maxWidth` wide the gaps give first,
    /// then the keys (never under 44), then the open Sing capsule; a row that still can't hold every key hides
    /// Back to the current line, then Translate (shared `lyricsVisibleKeys` / `lyricsKeyFit`). In select mode
    /// the selection keys, in the same slot, cross-faded on the effects spring.
    @ViewBuilder
    private func lyricTools(_ t: PlayableTrack, keySize: CGFloat = 52, maxWidth: CGFloat? = nil) -> some View {
        let actions = LyricsActions.shared
        let loaded = loadedLyrics
        let hasLines = !(loaded?.lines.isEmpty ?? true)
        let idle = actions.inFlight == nil
        let showSing = demo == nil && model.sing.supportsSing(t)
        ZStack(alignment: .bottomLeading) {
            if lyricsSelecting {
                LyricKeyRow(keys: [
                    LyricKey(icon: "close", label: String(localized: "Done selecting lyrics"), emphasized: true) {
                        withAnimation(Yoin.effects) { leaveLyricsSelect(follow: true) }
                    },
                    LyricKey(icon: "copy", label: String(localized: "Copy selected lyrics"), enabled: !lyricsSelected.isEmpty) {
                        copySelectedLyrics(t)
                    },
                    LyricKey(icon: "share", label: String(localized: "Share selected lyrics as an image"),
                             enabled: !lyricsSelected.isEmpty) { shareSelectedLyrics(t) },
                    LyricKey(icon: "edit", label: String(localized: "Edit lyrics")) {
                        withAnimation(Yoin.effects) { leaveLyricsSelect(follow: true) }
                        openLyricsEditor(t)
                    },
                ], scheme: scheme, size: keySize)
                .transition(.opacity.combined(with: .scale(scale: 0.92, anchor: .leading)))
            } else {
                let shown = NPChrome.lyricsVisibleKeys(maxWidth: maxWidth, iconSize: keySize, singSupported: showSing)
                let fit = NPChrome.lyricsKeyFit(maxWidth: maxWidth, iconSize: keySize, keyCount: shown.count,
                                                singSupported: showSing, singExpanded: showSing && model.sing.isActive)
                GlassEffectContainer(spacing: 0) {
                    HStack(spacing: fit.gap) {
                        if showSing {
                            SingLyricsCapsuleKey(
                                phase: model.sing.phase,
                                level: model.sing.sliderPosition,
                                failureTick: model.sing.failureTick,
                                scheme: scheme,
                                keySize: keySize,
                                maxExpandedWidth: maxWidth == nil ? nil : fit.capsuleMax,
                                haptics: demo == nil,
                                onToggle: {
                                    model.sing.toggle(track: t, openLyrics: false)
                                },
                                onLevelChange: { nextLevel in
                                    model.sing.setSliderPosition(nextLevel)
                                },
                                onExit: {
                                    model.sing.exit()
                                }
                            )
                        }
                        LyricKeyRow(keys: shown.map { key -> LyricKey in
                            switch key {
                            case .search:
                                LyricKey(icon: "search", label: String(localized: "Search lyrics"), enabled: idle) {
                                    actions.openSearch(t)
                                }
                            case .translate:
                                LyricKey(icon: "translate", label: String(localized: "Translate lyrics"), enabled: idle && hasLines,
                                         busy: actions.inFlight == .translate) {
                                    withAnimation(Yoin.spatial) { actions.translate(t, lines: loaded?.lines ?? []) }
                                }
                            case .recenter:
                                LyricKey(icon: "recenter", label: String(localized: "Return to current line"),
                                         enabled: idle && !lyricsFollow && (loaded?.synced ?? false)) {
                                    lyricsFollow = true
                                    lyricsRecenterTick += 1
                                }
                            case .select:
                                // ✓ = select lines; with no lines it opens the editor (paste lyrics).
                                LyricKey(icon: "check", label: hasLines ? String(localized: "Select lyrics") : String(localized: "Add lyrics"), enabled: idle) {
                                    if hasLines {
                                        withAnimation(Yoin.effects) {
                                            lyricsSelected = []
                                            lyricsSelecting = true
                                        }
                                    } else {
                                        openLyricsEditor(t)
                                    }
                                }
                            }
                        }, scheme: scheme, size: keySize, keyWidth: fit.keyWidth, spacing: fit.gap)
                    }
                }
                .animation(Yoin.spatial, value: model.sing.isActive)
                .transition(.opacity.combined(with: .scale(scale: 0.92, anchor: .leading)))
            }
        }
        .animation(Yoin.effects, value: lyricsSelecting)
    }

    /// The lyrics page's bottom row on the tip page's demo phone: the same keys as `lyricTools`, Sing first, over the
    /// demo's own Sing (nothing is sung, searched or translated; the other keys only look).
    private func demoLyricTools(_ demo: NowPlayingDemo, keySize: CGFloat = 52, maxWidth: CGFloat?) -> some View {
        let shown = NPChrome.lyricsVisibleKeys(maxWidth: maxWidth, iconSize: keySize, singSupported: true)
        let fit = NPChrome.lyricsKeyFit(maxWidth: maxWidth, iconSize: keySize, keyCount: shown.count,
                                        singSupported: true, singExpanded: demo.singPhase == .active)
        return GlassEffectContainer(spacing: 0) {
            HStack(spacing: fit.gap) {
                SingLyricsCapsuleKey(
                    phase: demo.singPhase, level: demo.singLevel, scheme: scheme, keySize: keySize,
                    maxExpandedWidth: maxWidth == nil ? nil : fit.capsuleMax, haptics: false,
                    onToggle: {
                        withAnimation(Yoin.spatial) {
                            demo.singPhase = demo.singPhase == .active ? .off : .active
                            if demo.singPhase == .active { demo.singLevel = SingGainCurve.defaultSlider }
                        }
                    },
                    onLevelChange: { demo.singLevel = $0 },
                    onExit: { withAnimation(Yoin.spatial) { demo.singPhase = .off } })
                    .demoTarget("singKey")
                LyricKeyRow(keys: shown.map { key -> LyricKey in
                    switch key {
                    case .search: LyricKey(icon: "search", label: String(localized: "Search lyrics")) {}
                    case .translate: LyricKey(icon: "translate", label: String(localized: "Translate lyrics")) {}
                    case .recenter: LyricKey(icon: "recenter", label: String(localized: "Return to current line"),
                                             enabled: false) {}
                    case .select: LyricKey(icon: "check", label: String(localized: "Select lyrics")) {}
                    }
                }, scheme: scheme, size: keySize, keyWidth: fit.keyWidth, spacing: fit.gap)
            }
        }
        .animation(Yoin.spatial, value: demo.singPhase)
    }

    /// Android LyricsFullscreenPane on the expanded page.
    /// [wideType]: the two columns' lyric type (nil on the phone column), with its page's height for the tail.
    /// Every song's list opens on its faint title card (YOI-48); while its lyrics load, or when it has none,
    /// the status row sits under the card.
    private func expandedLyrics(_ t: PlayableTrack, _ state: NowPlayingData.LyricsState,
                                wideType: DualPaneBudget.LyricType?, height: CGFloat) -> some View {
        let actions = LyricsActions.shared
        let loaded: NowPlayingData.LoadedLyrics? = if case .lines(let l) = state { l } else { nil }
        let status: ExpandedLyricsList.Status? = switch state {
        case .loading: .loading
        case .none: .missing
        case .lines: nil
        }
        let lines = loaded?.lines ?? []
        let synced = loaded?.synced ?? false
        let translations = actions.shownTranslations(t, count: lines.count)
        let times = loaded?.lyrics.lines.map(\.timeMs) ?? []
        // No PlaybackPosition around it: a list built inside that closure kept the follow / recenter
        // values of the render that made the closure, so a scroll never stopped following and
        // Recenter never reached the list. It reads the playhead itself.
        return ExpandedLyricsList(
                lines: lines, times: times, translations: translations, loaded: loaded,
                title: t.title, artist: t.artist, status: status, pageHeight: height,
                follow: lyricsFollow && !lyricsSelecting, recenterTick: lyricsRecenterTick,
                selecting: lyricsSelecting, selected: lyricsSelected, limitNudge: lyricsLimitNudge > 0,
                scheme: scheme,
                // Browsing for lines in select mode isn't "stop following".
                onUserScroll: {
                    if !lyricsSelecting { lyricsFollow = false }
                    wakeLyricTools()
                },
                onTap: { i in lyricLineTapped(i, times: times, synced: synced) },
                // Two-column focus prints the lyrics through the halftone (Android WidePlayingContent).
                halftone: wide && stage == .focus,
                // Two columns (option A): larger lines at a reading measure.
                // Two columns (option A): larger lines scaled to the column, running its full height.
                lineSize: wideType?.size ?? 24,
                translationSize: wideType?.translation ?? 16,
                edges: wideType != nil ? ExpandedLyricsList.wideEdges : .standard,
                tailRoom: wideType != nil ? max(96, height * (1 - ExpandedLyricsList.screenSeat)) : 96,
                reseatOnResize: wide,
                onActiveLine: wide ? { _ in if stage == .focus { bandLineTick &+= 1 } } : nil
            )
    }

    private func lyricLineTapped(_ i: Int, times: [Int64], synced: Bool) {
        if lyricsSelecting {
            let step = LyricsRules.nextSelection(lyricsSelected, tapped: i)
            if step.hitLimit {
                UINotificationFeedbackGenerator().notificationOccurred(.error)
                lyricsLimitNudge += 1
                let tick = lyricsLimitNudge
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(1800))
                    if lyricsLimitNudge == tick { lyricsLimitNudge = 0 }
                }
            } else {
                lyricsLimitNudge = 0
                UISelectionFeedbackGenerator().selectionChanged()
                lyricsSelected = step.selected
            }
            return
        }
        // Tap a timed line: seek there and follow again (the title row, -1: back to the start; #62).
        guard synced, i < times.count, engineTrack != nil else { return }
        lyricsFollow = true
        lyricsRecenterTick += 1
        UISelectionFeedbackGenerator().selectionChanged()
        model.player.seek(to: i < 0 ? 0 : Double(times[i]) / 1000)
        glow.lineTapped()
    }

    private func leaveLyricsSelect(follow: Bool) {
        lyricsSelecting = false
        lyricsSelected = []
        lyricsLimitNudge = 0
        if follow { lyricsFollow = true }
    }

    private func pickedLyrics(_ t: PlayableTrack) -> (lines: [String], translations: [String?], starts: Set<Int>)? {
        guard let loaded = loadedLyrics else { return nil }
        let all = LyricsActions.shared.shownTranslations(t, count: loaded.lines.count)
        let picked = lyricsSelected.filter { $0 >= 0 && $0 < loaded.lines.count }.sorted()
        guard !picked.isEmpty else { return nil }
        return (picked.map { loaded.lines[$0] }, picked.map { all[$0] },
                LyricsRules.passageStarts(lyricsSelected, lineCount: loaded.lines.count))
    }

    /// Android onCopyClick: the text with its credit, then leave the mode.
    private func copySelectedLyrics(_ t: PlayableTrack) {
        guard let p = pickedLyrics(t) else { return }
        UIPasteboard.general.string = LyricsRules.clipboardText(lines: p.lines, translations: p.translations,
                                                                passageStarts: p.starts, title: t.title, artist: t.artist)
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        glow.glow(.lineGlow, at: nil, targetY: glow.lyricsLineY)
        PlaylistActions.shared.show(p.lines.count == 1 ? String(localized: "Copied 1 line") : String(localized: "Copied \(p.lines.count) lines"))
        withAnimation(Yoin.effects) { leaveLyricsSelect(follow: true) }
    }

    /// Android openShare: the pick frozen into the share sheet, opened on 歌词.
    private func shareSelectedLyrics(_ t: PlayableTrack) {
        guard let loaded = loadedLyrics else { return }
        let picked = lyricsSelected.filter { $0 >= 0 && $0 < loaded.lines.count }
        guard let first = picked.min() else { return }
        let lines = shareLines(t, loaded)
        let showTranslation = LyricsActions.shared.translationShown(t)
        guard let pick = ShareContentBuilder.pick(lines: lines, selected: Array(picked), showTranslation: showTranslation)
        else { return }
        let words = picked.sorted().map { loaded.lines[$0] }
        let ms = loaded.synced ? loaded.lyrics.lines[first].timeMs : nil
        let account = model.profiles.active.flatMap(MemoryLedgerSource.account(of:))
        glow.glow(.lineGlow, at: nil, targetY: glow.lyricsLineY)
        openShare(ShareRequest(tab: .lyrics), pick: pick, onKept: {
            // A line the listener shares is one they like: it becomes the song's Lyric Card (Android keepUserPick).
            LyricHighlightProcessor.shared.keepUserPick(words, startMs: ms, track: t, account: account)
        })
    }

    // MARK: Share as image

    /// The loaded lyrics as shared: each line's start (synced lyrics only) and its shown translation.
    private func shareLines(_ t: PlayableTrack, _ loaded: NowPlayingData.LoadedLyrics) -> [ShareLyricLine] {
        let translations = LyricsActions.shared.shownTranslations(t, count: loaded.lines.count)
        return loaded.lines.indices.map { i in
            ShareContentBuilder.line(text: loaded.lines[i], startMs: loaded.synced ? loaded.lyrics.lines[i].timeMs : nil,
                                     translation: translations[i])
        }
    }

    /// Everything shareable for the song on show (Android ShareSources.content): [pick] (else the current line),
    /// its About (focused on the long-pressed row) and one note (the asked one, else the one at the playhead).
    private func shareRender(_ request: ShareRequest, pick: ShareLyrics?) -> ShareRender? {
        let position = playheadMs
        let song: ShareSong
        var lyrics = pick
        var about: ShareAbout?
        if let t = engineTrack {
            song = ShareSong(songId: TideCodes.songId(provider: t.provider, id: t.id), title: t.title, artist: t.artist,
                             coverArtUrl: t.coverURL?.absoluteString,
                             albumName: t.album, durationMs: Int64((t.durationSec * 1000).rounded()))
            if lyrics == nil, let loaded = loadedLyrics {
                lyrics = YoinShareCards.shared.currentLine(lyrics: shareLines(t, loaded), positionMs: position,
                                                           showTranslation: LyricsActions.shared.translationShown(t))
            }
            about = ShareContentBuilder.about(entries: SongAboutLoader.shared.store.entries(AboutSong(t).key),
                                              credits: data.lyricCredits(t), spine: data.spineFacts(t),
                                              focus: request.aboutFocus)
        } else {
            let p = playback
            song = ShareSong(songId: p.track.id.rawId, title: p.track.title, artist: p.track.artist ?? p.album.artist,
                             coverArtUrl: nil, albumName: p.album.title, durationMs: Int64(p.track.durationSec) * 1000)
            if lyrics == nil {
                lyrics = YoinShareCards.shared.currentLine(
                    lyrics: p.lyrics.map { ShareContentBuilder.line(text: $0, startMs: nil, translation: nil) },
                    positionMs: position, showTranslation: false)
            }
            #if DEBUG
            if let rows = SongAboutDemo.rows() {
                about = ShareContentBuilder.about(entries: rows, credits: nil, spine: nil, focus: request.aboutFocus)
            }
            #endif
        }
        let key = currentNoteKey
        let notes = NotesStore.shared.notes(provider: key.provider, trackId: key.rawId).map(ShareContentBuilder.note)
        let note = YoinShareCards.shared.notePick(notes: notes, noteId: request.noteId, positionMs: position)
        let content = ShareCardContent(song: song, lyrics: lyrics, about: about, note: note)
        guard !YoinShareCards.shared.tabs(content: content).isEmpty else { return nil }
        return ShareRender(content: content, aiName: AiProviderName.current)
    }

    /// Android `PageShareButton` for [tab]'s page: opens the share sheet there, greyed while that tab has nothing
    /// to share (`ShareContent.has`).
    /// Whether it has something is read without the playhead or the lyrics (`shareRender` reads both, and in `body`
    /// it would recompute the page on every progress tick): the song's notes, or an About to share. The render is
    /// built on the tap.
    private func pageShareKey(_ tab: ShareTab) -> some View {
        PageShareKey(scheme: scheme, enabled: pageHasShare(tab)) { openShare(ShareRequest(tab: tab)) }
    }

    private func pageHasShare(_ tab: ShareTab) -> Bool {
        switch tab {
        case .note:
            let key = currentNoteKey
            return !NotesStore.shared.notes(provider: key.provider, trackId: key.rawId).isEmpty
        case .about:
            if let t = engineTrack {
                return ShareContentBuilder.about(entries: SongAboutLoader.shared.store.entries(AboutSong(t).key),
                                                 credits: data.lyricCredits(t), spine: data.spineFacts(t),
                                                 focus: nil) != nil
            }
            #if DEBUG
            if let rows = SongAboutDemo.rows() {
                return ShareContentBuilder.about(entries: rows, credits: nil, spine: nil, focus: nil) != nil
            }
            #endif
            return false
        default:
            return false
        }
    }

    /// Opens the sheet on [request]'s tab with what Now Playing knows now (frozen from here on); the covers load
    /// while it rises.
    private func openShare(_ request: ShareRequest, pick: ShareLyrics? = nil, onKept: (@MainActor () -> Void)? = nil) {
        guard var render = shareRender(request, pick: pick) else { return }
        let album = playback.album
        let url = engineTrack?.coverURL
        if engineTrack == nil {
            // The mock library: its drawn cover now (screenshots), no network.
            let r = ImageRenderer(content: CoverArt(palette: album.palette, cornerRadius: 0, seed: album.seed)
                .frame(width: 160, height: 160))
            r.scale = 2
            render.cover = r.uiImage
        }
        share = ShareSheetItem(render: render, initialTab: request.tab, onKept: onKept,
                               codes: engineTrack == nil ? nil : TideCodes.shared)
        if engineTrack != nil, url != nil || album.palette.cover != nil {
            Task {
                let cover = await ShareContentBuilder.cover(url: url, album: album)
                if let cover, share?.render.content === render.content { share?.render.cover = cover }
            }
        }
    }

    @ViewBuilder
    private func shareSheet(_ item: ShareSheetItem) -> some View {
        let window = ShareSheetView.keyWindowSize()
        let sheet = ShareSheetView(item: item, scheme: scheme, window: window,
                                   initialFormat: ShareSheetDemo.format, initialTone: ShareSheetDemo.tone,
                                   onShared: {
                                       if item.initialTab == .lyrics, lyricsSelecting {
                                           withAnimation(Yoin.effects) { leaveLyricsSelect(follow: true) }
                                       }
                                   })
            .reportsSheetRise()
            .ySolidSheet(scheme.surfaceContainer)
            .presentationDragIndicator(.visible)
        if ShareSheetView.isWide(window) {
            let size = ShareSheetView.wideSize(window)
            sheet.frame(width: size.width, height: size.height).presentationSizing(.fitted)
        } else {
            sheet.presentationDetents([.large])
        }
    }

    #if DEBUG
    /// `-ratingClearDemo YES` (screenshots; `-ratingClearDemoStart <s>`, default 4): the rating bar's clear acted out
    /// on the page's own clear button, as a finger would: held (the heart turns into the button), over the button
    /// (it swells into the cookie, the bar previews empty), let go there (not rated, with Undo).
    private func runRatingClearDemo() async {
        guard demo == nil, UserDefaults.standard.bool(forKey: "ratingClearDemo") else { return }
        let start = UserDefaults.standard.double(forKey: "ratingClearDemoStart")
        try? await Task.sleep(for: .seconds(start > 0 ? start : 4))
        // Only the page on screen (a resident, hidden one stays still).
        guard open else { return }
        let clear = ratingClear
        withAnimation(Yoin.spatial) { ratingHeld = true }
        clear.arm()
        try? await Task.sleep(for: .seconds(1.6))
        clear.over = true
        try? await Task.sleep(for: .seconds(1.6))
        clearRating()
        withAnimation(Yoin.spatial) { ratingHeld = false }
        glowRatingCommitted(nil)
        clear.reset()
    }

    /// `-shareDemo lyrics|about|note`: the sheet open on that tab over the demo song (screenshots).
    private func openShareDemo() {
        guard share == nil, let tab = ShareSheetDemo.tab, let render = ShareSheetDemo.render(album: playback.album)
        else { return }
        share = ShareSheetItem(render: render, initialTab: tab, codes: ShareSheetDemo.codes)
    }
    #endif

    // MARK: Stage

    /// True when Focus entry should mount/wake `FocusInkStageView` and wait briefly (~60–80 ms) for
    /// `focusInk.drives` instead of starting a cold fallback Focus transition with a grey scrim and
    /// out-of-sync chrome/lyrics handoff.
    nonisolated static func shouldWaitForFocusInk(demo: Bool, hasRenderer: Bool, eligible: Bool, drives: Bool) -> Bool {
        !demo && hasRenderer && eligible && !drives
    }

    /// Evaluates F7 (`FocusEntryGate`) first, then chains into `FocusInk` readiness wait if needed.
    private func requestFocusEntry() {
        guard stage != .focus else { return }
        switch FocusEntryGate.evaluate(inFlight: npMorph?.inFlight == true,
                                       closing: npMorph?.closing == true,
                                       focusEntryReady: npMorph?.focusEntryReady == true) {
        case .drop:
            pendingFocusEntry = false
            waitingForFocusInk = false
        case .deferUntilSettled:
            pendingFocusEntry = true
        case .enterNow:
            pendingFocusEntry = false
            if npMorph?.inFlight == true { npMorph?.finishOpenForFocus() }
            enterFocusWhenReady()
        }
    }

    /// Enters Focus once `FocusInk` has prepared its first pool texture & glyphs (or immediately when already driving).
    private func enterFocusWhenReady() {
        guard stage != .focus else { return }
        if Self.shouldWaitForFocusInk(demo: demo != nil,
                                      hasRenderer: FocusInkStageView.sharedRenderer != nil,
                                      eligible: focusInk.eligible,
                                      drives: focusInk.drives) {
            if !focusInkReady { focusInkReady = true }
            syncFocusInkSong()
            focusInk.wake()
            waitingForFocusInk = true
            return
        }
        waitingForFocusInk = false
        enterFocusImmediate()
    }

    /// Enters Focus immediately (on `FocusInkClock(.pose)` when driving, or fallback spring after timeout).
    private func enterFocusImmediate() {
        guard stage != .focus else { return }
        if npMorph?.inFlight == true { npMorph?.finishOpenForFocus() }
        withAnimation(stageMotion(to: .focus)) {
            tab = NowPlayingDetailPage.lyrics.rawValue
            stage = .focus
        }
        demo?.focused = stage == .focus
    }

    /// Cover tap (Android CompactPlayingContent): focus ⇄ rest where focus
    /// exists; the docked cover goes back to focus (or rest).
    private func coverTapped(focusOffered: Bool) {
        let next: NowPlayingStage = switch stage {
        case .focus: .compact
        case .expanded: focusOffered ? .focus : .compact
        case .compact: focusOffered ? .focus : .compact
        }
        if next == .focus {
            requestFocusEntry()
            return
        }
        pendingFocusEntry = false
        waitingForFocusInk = false
        withAnimation(stageMotion(to: next)) {
            switch stage {
            case .focus:
                stage = .compact
            case .expanded:
                tab = NowPlayingDetailPage.lyrics.rawValue
                stage = .compact
            case .compact:
                return
            }
        }
        // The demo phone's script reads where a press left the cover.
        demo?.focused = stage == .focus
    }

    /// The small window opens its page; an empty Note page opens on the composer.
    private func openPage(_ page: NowPlayingDetailPage) {
        // The demo phone stays on its resting player.
        guard demo == nil else { return }
        pendingFocusEntry = false
        waitingForFocusInk = false
        let key = currentNoteKey
        if page == .note, NotesStore.shared.notes(provider: key.provider, trackId: key.rawId).isEmpty {
            startWriting()
            return
        }
        withAnimation(Yoin.stageSettle) {
            tab = page.rawValue
            stage = .expanded
        }
    }

    /// The Ask bar opens over the keyboard (Android onAskBarFocused, then the
    /// field takes focus once it is in the tree).
    private func startAsking() {
        withAnimation(Yoin.spatial) { about.askFocused() }
        guard asking else { return }
        // Focus in the same update as the field's insertion (as startWriting does), so the keyboard starts with
        // the card's fade and the card never sits a frame at the foot before riding up; a field that wasn't in
        // the hierarchy yet takes it on the next tick.
        askFieldFocused = true
        Task { @MainActor in if asking && !askFieldFocused { askFieldFocused = true } }
    }

    /// The About rows on show, for the quick questions and the on-device follow-ups.
    private var aboutRows: [SongAboutStore.Entry]? {
        if let t = engineTrack { return about.store.entries(AboutSong(t).key) }
        #if DEBUG
        // `-aboutDemo rows` (screenshots): the mock song's demo rows.
        if demo == nil, let rows = SongAboutDemo.rows() { return rows }
        #endif
        return nil
    }

    /// The quick questions the Ask field offers: the on-device follow-ups first, then the static ones, less
    /// those asked about the song on show already (Android AboutFollowUpPrompt.mergeWithFallback over
    /// `quickPromptsFor(askedQuestions())`).
    private var askPrompts: [String] {
        guard let rows = aboutRows else { return [] }
        let asked = QuickPrompts.asked(in: rows)
        return YoinOnDeviceAi.shared.mergeFollowUps(suggested: aiFollowUps,
                                                    fallback: QuickPrompts.remaining(asked: asked), asked: asked)
    }

    /// What the follow-ups are made from while About is the page on show (nil: nothing to ask about).
    private var followUpKey: String? {
        guard tab == NowPlayingDetailPage.about.rawValue, let rows = aboutRows else { return nil }
        return AboutFollowUpGenerator.shared.key(rows, asked: QuickPrompts.asked(in: rows))
    }

    /// The current song's notes for the Ask card's @ (none for an Inbox entry's own audio: its notes are locked).
    private var askNotes: [SongNote] {
        guard engineTrack != nil, temporary == nil else { return [] }
        let key = currentNoteKey
        return NotesStore.shared.notes(provider: key.provider, trackId: key.rawId)
    }

    /// What the Ask card's @ can attach (Android `askAttachable`): lyrics only when the song has some, notes
    /// only when the listener wrote any.
    private var askAttachable: Set<AskAttachment> {
        var out: Set<AskAttachment> = []
        if let loaded = loadedLyrics,
           loaded.lines.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
            out.insert(.lyrics)
        }
        if askNotes.contains(where: { !$0.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
            out.insert(.notes)
        }
        return out
    }

    /// The context for [attached], read when the question is sent, so the lyrics mark the line playing then
    /// (Android `askContextOf`).
    private func askContext(_ attached: Set<AskAttachment>) -> AskContext {
        var context = AskContext()
        if attached.contains(.lyrics), let loaded = loadedLyrics {
            let lines = loaded.lines.indices.map { i in
                AskLyricLine(startMs: loaded.synced ? loaded.lyrics.lines[i].timeMs : nil, text: loaded.lines[i])
            }
            context.lyrics = AskLyrics(lines: lines, positionMs: playheadMs)
        }
        if attached.contains(.notes) {
            context.notes = askNotes.map { AskNote(text: $0.content, positionMs: $0.positionMs, updatedAt: $0.updatedAt) }
        }
        return context
    }

    /// The open Ask bar over the page's foot, above the keyboard. A tap
    /// above it puts the keyboard away (and the bar folds back).
    private var askLayer: some View {
        VStack(spacing: 0) {
            Color.clear
                .contentShape(.rect)
                .onTapGesture {
                    askFieldFocused = false
                    withAnimation(Yoin.spatial) { about.askCollapse() }
                }
            AskGeminiField(scheme: scheme, text: $askDraft, focus: $askFieldFocused, prompts: askPrompts,
                           attachable: askAttachable, attached: $askAttached) { question in
                guard let t = engineTrack else { return }
                let context = askContext(askAttached.intersection(askAttachable))
                withAnimation(Yoin.spatial) {
                    about.ask(title: t.title, artist: t.artist, album: t.album, question: question, context: context)
                }
            }
            .padding(.horizontal, Tokens.np.COLUMN_PADDING.cg)
            .padding(.bottom, 8)
        }
    }

    /// The chevron: back a stage (the expanded page opened from focus goes back to focus, as on Android),
    /// or (at rest) collapse.
    private func stageBack() {
        pendingFocusEntry = false
        waitingForFocusInk = false
        if asking {
            askFieldFocused = false
            withAnimation(Yoin.stageSettle) { about.askCollapse() }
        }
        guard stage != .compact else { return collapse() }
        if editingNoteId != nil { endEditing() }
        composerFocused = false
        let backTo: NowPlayingStage = stage == .expanded && expandedFromFocus ? .focus : .compact
        withAnimation(stageMotion(to: backTo)) {
            if draft.isEmpty { composing = false }
            let back = backTo
            // Focus shows the lyrics, as a cover tap into it does.
            if back == .focus { tab = NowPlayingDetailPage.lyrics.rawValue }
            stage = back
        }
    }

    /// ⌘[ inside this player (Android NowPlayingOverlayHost's stage level): one stage back, as the chevron
    /// and two columns' back do; false at rest, where the shell takes it (Full to the panel, or closed).
    private func keyboardStageBack() -> Bool {
        guard demo == nil,
              NowPlayingStageBackRule.previous(stage, fromFocus: expandedFromFocus, wide: wide) != nil else { return false }
        if wide { wideBack() } else { stageBack() }
        return true
    }

    /// Unsynced lyrics scroll by hand in the small window: their own tap opens the page.
    private func unsyncedLyricsShown(_ page: NowPlayingDetailPage, stage: NowPlayingStage) -> Bool {
        guard page == .lyrics, stage == .compact, let t = engineTrack,
              case .lines(let loaded) = data.lyricsState(t) else { return false }
        return !loaded.synced
    }

    /// The current song's anchored note moments (ms into the track), read outside the 4 Hz playhead.
    private var noteAnchorMs: [Int64] {
        if let demo { return demo.noteAnchorsMs }
        let key = currentNoteKey
        return NotesStore.shared.notes(provider: key.provider, trackId: key.rawId).compactMap(\.positionMs)
    }

    // 5. The detail page. Compact: the small window (Lyrics / About / Note),
    // a list with the active line at 22 % of the window (or one line on
    // short screens) that runs on `under` points further down, behind the
    // glass transport. Focus: the current line under the grown cover.
    // Expanded: the whole page.
    private func lyricArea(_ p: PlaybackSnapshot, page: NowPlayingDetailPage, stage: NowPlayingStage,
                           preview: Bool, clear: CGFloat, under: CGFloat,
                           anchor: CGFloat, fadeTop: Bool, oneLine: Bool) -> some View {
        // Focus's one-line preview of synced lyrics is the compact list
        // itself, the active line alone, moved to the preview's anchor: one
        // lyric object travels (a separate preview tree cross-fading with
        // the list drew the line twice at two anchors).
        let solo = stage == .focus && preview && soloLyricsAvailable
        return ZStack(alignment: .topLeading) {
            switch stage {
            case .expanded:
                detailPager { pg in
                    expandedPage(p, page: pg, height: clear)
                }
                .transition(Self.windowPageSwap)
            case .focus where preview && !solo:
                lyricPreview(p)
                    .frame(height: clear)
                    .transition(.opacity)
            case .focus:
                compactPage(p, page: page, clear: clear, under: under,
                            anchor: solo ? Self.oneLineAnchor(clear) : anchor,
                            fadeTop: solo ? false : fadeTop, wraps: !oneLine && !solo, solo: solo)
                    .transition(.opacity)
            case .compact where oneLine:
                // The one-line row is not a pager page (Android: swipe only
                // once the lyric page has room): it is the current lyric line,
                // whatever tab the expanded page was left on.
                compactPage(p, page: .lyrics, clear: clear, under: under, anchor: anchor,
                            fadeTop: fadeTop, wraps: false, solo: false)
                    .transition(.opacity)
            case .compact:
                detailPager { pg in
                    compactPage(p, page: pg, clear: clear, under: under, anchor: anchor,
                                fadeTop: fadeTop, wraps: true, solo: false)
                }
                .transition(Self.windowPageSwap)
            }
        }
    }

    /// YOI-144: the small window ⇄ the page. The leaving one goes quickly and the arriving one comes in a beat
    /// later: on the stage's shared fade both sets of lines (14 pt in the window, 24 pt on the page, at different
    /// places) showed at once for most of the reshape and read as the lyrics doubling up.
    @MainActor static var windowPageSwap: AnyTransition {
        .asymmetric(insertion: .opacity.animation(Yoin.effects.delay(0.06 / LaunchConfig.animationSpeed)),
                    removal: .opacity.animation(.easeOut(duration: 0.1).speed(LaunchConfig.animationSpeed)))
    }

    // MARK: Detail pager (Android HorizontalPager over Lyrics / About / Note)

    /// Where the pager is: the settled tab, less the finger's drag in pages.
    private var pagerPosition: CGFloat { NowPlayingPager.position(tab: tab, drag: pagerDrag, width: pagerWidth) }

    /// The page the pager is heading for: the tabs show it.
    private var shownTab: Int { NowPlayingPager.shownTab(position: pagerPosition) }

    /// One page across: the window plus the column's two margins, so a
    /// neighbour comes in from the screen's edge, not from inside the margin.
    private var pagerStride: CGFloat { pagerWidth + Tokens.np.COLUMN_PADDING.cg * 2 }

    /// A tab tap slides to its page on the same spring as a released swipe.
    private func settlePager(on page: Int) {
        if tab != page {
            UISelectionFeedbackGenerator().selectionChanged()
        }
        withAnimation(Yoin.spatial) {
            tab = page
            pagerDrag = 0
        }
    }

    /// ⌘F: toggle cover focus stage cleanly (F7: deferred while the open morph is in flight, dropped if closing).
    private func toggleFocusFromKeyboard() {
        if stage != .focus {
            requestFocusEntry()
            return
        }
        pendingFocusEntry = false
        waitingForFocusInk = false
        withAnimation(stageMotion(to: wide ? .expanded : .compact)) {
            stage = wide ? .expanded : .compact
        }
    }

    /// ⌘L: toggle Now Playing lyrics panel/stage cleanly.
    private func toggleLyricsFromKeyboard() {
        pendingFocusEntry = false
        waitingForFocusInk = false
        withAnimation(Yoin.stageSettle) {
            if stage == .expanded && tab == NowPlayingDetailPage.lyrics.rawValue {
                if !wide { stage = .compact }
            } else {
                tab = NowPlayingDetailPage.lyrics.rawValue
                stage = .expanded
            }
        }
    }

    /// The three pages side by side, moved by the pager's position; the one
    /// on screen is always built, and its neighbours join once the open morph settles
    /// or as soon as a horizontal swipe starts (Android beyondViewportPageCount 1).
    private func detailPager<Page: View>(@ViewBuilder page: @escaping (NowPlayingDetailPage) -> Page) -> some View {
        let pos = pagerPosition
        // Only mount offscreen About/Note neighbours when swiping, expanded, or outside phone morph —
        // avoids a ~42 ms `NowPlayingAboutView` freeze right after settling on Compact Lyrics (YOI-187).
        let reach: CGFloat = (stage == .expanded || abs(pagerDrag) > 0.5 || tab != NowPlayingDetailPage.lyrics.rawValue || npMorph == nil) ? 1.5 : 0.5
        return ZStack(alignment: .topLeading) {
            ForEach(NowPlayingDetailPage.allCases, id: \.self) { pg in
                let d = CGFloat(pg.rawValue) - pos
                if abs(d) < reach {
                    page(pg)
                        .offset(x: d * pagerStride)
                        .allowsHitTesting(pg.rawValue == shownTab)
                        .accessibilityHidden(pg.rawValue != shownTab)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: {
            let next = max($0, 1)
            if abs(next - pagerWidth) > 0.5 { pagerWidth = next }
        }
    }

    /// The pager's swipe, on the whole window (its tap-to-open layer and the
    /// transport over it included): horizontal drags only, so the lyrics'
    /// own scroll and the page's drag-down keep the vertical ones.
    private func pagerPan(enabled: Bool) -> AlbumAxisPan {
        AlbumAxisPan(
            claims: { axis, _ in axis == .horizontal && enabled },
            changed: { _, t in pagerDrag = pagerRubberBand(t.x) },
            ended: { _, v, cancelled in pagerReleased(velocity: cancelled ? 0 : v.x, cancelled: cancelled) }
        )
    }

    /// Past the first or last page the drag resists (a rubber band).
    private func pagerRubberBand(_ dx: CGFloat) -> CGFloat {
        NowPlayingPager.rubberBand(tab: tab, dx: dx, width: pagerWidth)
    }

    /// Release: a fling or a drag past a third of a page turns it; the
    /// pager lands on the spatial spring either way.
    private func pagerReleased(velocity: CGFloat, cancelled: Bool) {
        let target = NowPlayingPager.releaseTarget(tab: tab, drag: pagerDrag, width: pagerWidth,
                                                   velocity: velocity, cancelled: cancelled)
        if target != tab { UISelectionFeedbackGenerator().selectionChanged() }
        settlePager(on: target)
    }

    /// OneLineLyricRow: the 32 pt line (bodyLarge + its pads) centered in
    /// its slot; the anchor is the line's top.
    static func oneLineAnchor(_ clear: CGFloat) -> CGFloat {
        (clear - Tokens.type.bodyLarge.lineHeight.cg - 8) / 2 + 4
    }

    /// How far the resting one-line lyric rises out of its slot's centre: half of what lies between the cover's
    /// bottom edge and the slot (the cover gap, and the tab row and its gap where a pose keeps them), so the
    /// line sits midway between the cover and the PLAY row the slot ends on (Android: half the cover gap).
    static func oneLineRestRise(coverGap: CGFloat, tabs: CGFloat, tabGap: CGFloat) -> CGFloat {
        (coverGap + tabs + tabGap) / 2
    }

    /// Synced lines to show in focus (or the mock's list).
    private var soloLyricsAvailable: Bool {
        guard let t = engineTrack else { return true }
        guard case .lines(let loaded) = data.lyricsState(t) else { return false }
        return loaded.synced
    }

    @ViewBuilder
    private func compactPage(_ p: PlaybackSnapshot, page: NowPlayingDetailPage, clear: CGFloat, under: CGFloat,
                             anchor: CGFloat, fadeTop: Bool, wraps: Bool, solo: Bool) -> some View {
        switch page {
        case .lyrics:
            lyricsHandoff(height: clear) {
                lyrics(p, clear: clear, under: under, anchor: anchor, fadeTop: fadeTop, wraps: wraps, solo: solo)
            }
        case .about:
            // Android SongInfoDisplay: the facts, read-only, fading out at the foot.
            NowPlayingAboutView(state: aboutState(p), expanded: false, scheme: scheme,
                                credits: engineTrack.flatMap { data.lyricCredits($0) })
                .frame(height: clear, alignment: .top)
                .contentShape(.rect)
                .onTapGesture { openPage(.about) }
                .accessibilityAction(named: "About") { openPage(.about) }
        case .note:
            noteWindow(clear: clear)
        }
    }

    @ViewBuilder
    /// [wideType]: the two columns' lyric type (`DualPaneBudget.Result.lyric`); nil in the phone column.
    private func expandedPage(_ p: PlaybackSnapshot, page: NowPlayingDetailPage, height: CGFloat,
                              wideType: DualPaneBudget.LyricType? = nil) -> some View {
        switch page {
        case .lyrics:
            // A song's list holds its title card through loading (YOI-48): the lines arrive under it inside
            // the list, instead of the page swapping a spinner for the list.
            lyricsHandoff(height: height, holdsWhileLoading: engineTrack != nil && !EmptyDemo.on("lyrics")) {
                if EmptyDemo.on("lyrics") {
                    lyricsMissing(clear: height, full: true)
                } else if let t = engineTrack {
                    expandedLyrics(t, data.lyricsState(t), wideType: wideType, height: height)
                        .frame(height: height, alignment: .top)
                } else if let wideType, engineTrack == nil {
                    // The demo song (signed out, screenshots): its lines at the two columns' size.
                    WideDemoLyrics(lines: p.lyrics, active: p.activeLyric, type: wideType, primary: scheme.primary,
                                   ink: scheme.onSurfaceVariant)
                        .frame(height: height, alignment: .top)
                } else {
                    lyrics(p, clear: height, under: 0, anchor: height * Tokens.np.LYRICS_ANCHOR_FRACTION.cg,
                           fadeTop: true, full: true)
                }
            }
        case .about:
            NowPlayingAboutView(state: aboutState(p), expanded: true, scheme: scheme, bottomPadding: 48,
                                credits: engineTrack.flatMap { data.lyricCredits($0) }, linkedSong: linkedSong(p))
                .frame(height: height, alignment: .top)
        case .note:
            notePage
                .frame(height: height, alignment: .top)
        }
    }

    private func aboutState(_ p: PlaybackSnapshot) -> NowPlayingData.AboutState {
        guard let t = engineTrack else { return .ready(SongFacts(album: p.album, track: p.track)) }
        return data.aboutState(t)
    }

    /// The song About links to on other sites (the mock's when nothing plays); nil for a podcast episode.
    private func linkedSong(_ p: PlaybackSnapshot) -> AboutSong? {
        guard let t = engineTrack else {
            return AboutSong(title: p.track.title, artist: p.track.artist ?? p.album.artist, album: p.album.title)
        }
        return .linked(t)
    }

    /// Android NoteFullscreenPane over the store: seek, align and delete go
    /// straight to it; the list shows the draft while writing.
    @ViewBuilder
    private var notePage: some View {
        // An Inbox entry's own audio (Inbox phase 2): no notes until it is kept in a library.
        if temporary != nil {
            LockedNotePane(scheme: scheme)
        } else {
            songNotePage
        }
    }

    private var songNotePage: some View {
        let key = currentNoteKey
        let notes = demo?.notes ?? NotesStore.shared.notes(provider: key.provider, trackId: key.rawId)
        return NowPlayingNotePage(
            notes: NotesStore.sorted(notes, noteSort), sort: $noteSort, scheme: scheme,
            draftAnchorMs: draftAnchorMs, writing: composing,
            playheadMs: { playheadMs },
            onSeek: { ms in
                guard engineTrack != nil else { return }
                model.player.seek(to: Double(ms) / 1000)
                glow.lineTapped()
            },
            onDelete: { id in
                // Not written: the note stays, and says so.
                let gone = NotesStore.shared.delete(id: id)
                if gone == nil {
                    PlaylistActions.shared.show(String(localized: "Couldn't delete the note. Try again"))
                } else {
                    // Its line's light shrinks back.
                    glow.glow(.noteDelete, at: nil, targetY: glow.lyricsLineY)
                }
                return gone
            },
            onRestore: { note in
                let back = NotesStore.shared.restore(note)
                if !back { PlaylistActions.shared.show(String(localized: "Couldn't restore the note. Try again")) }
                return back
            },
            onRealign: { NotesStore.shared.realign(id: $0, positionMs: $1) },
            editingId: editingNoteId,
            onEdit: { startEditing($0) },
            deleteRequest: noteDeleteRequest,
            onDeleteRequestTaken: { noteDeleteRequest = nil },
            songKey: "\(key.provider):\(key.rawId)"
        )
    }

    /// Android OneLineLyricPreview: the current line alone, the song's title
    /// before the first one.
    @ViewBuilder
    private func lyricPreview(_ p: PlaybackSnapshot) -> some View {
        if let t = engineTrack {
            if case .lines(let loaded) = data.lyricsState(t), loaded.synced {
                let lyricScript = YoinCJKScript.detect(forLines: loaded.lines)
                PlaybackPosition { position, _ in
                    let i = loaded.activeIndex(positionSec: position)
                    OneLineLyricLine(text: i >= 0 && i < loaded.lines.count && !loaded.lines[i].isEmpty
                                     ? loaded.lines[i] : t.title, primary: scheme.primary, key: i,
                                     script: lyricScript)
                        .equatable()
                }
            } else {
                OneLineLyricLine(text: t.title, primary: scheme.primary,
                                 script: YoinCJKScript.detect(forLines: [t.title, t.artist]))
            }
        } else {
            OneLineLyricLine(text: p.lyrics.indices.contains(p.activeLyric) ? p.lyrics[p.activeLyric] : p.track.title,
                             primary: scheme.primary, key: p.activeLyric,
                             script: YoinCJKScript.detect(forLines: p.lyrics))
        }
    }

    @ViewBuilder
    private func lyrics(_ p: PlaybackSnapshot, clear: CGFloat, under: CGFloat,
                        anchor: CGFloat, fadeTop: Bool, wraps: Bool = true, solo: Bool = false,
                        full: Bool = false) -> some View {
        if EmptyDemo.on("lyrics") {
            lyricsMissing(clear: clear, full: full)
        } else if let t = engineTrack {
            switch data.lyricsState(t) {
            case .loading:
                // Android LyricsDisplay: the loading indicator at the window's start.
                // It waits a beat: a song skipped past (two Next taps) loads in a moment,
                // and a spinner over the leaving song's sliding lines read as a stray row.
                DelayedSpinner(tint: scheme.primary)
                    .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
                    .frame(height: clear, alignment: .center)
                    .accessibilityLabel("Loading lyrics")
            case .none:
                lyricsMissing(clear: clear, full: full)
            case .lines(let loaded) where loaded.synced && !wraps && !solo:
                // The one-line row (Android OneLineLyricRow): the line replaced
                // in place, never a list scrolled through a 32 pt slot.
                lyricWindow(clear: clear, under: under, fadeTop: fadeTop) {
                    let lyricScript = YoinCJKScript.detect(forLines: loaded.lines)
                    PlaybackPosition { position, _ in
                        let i = loaded.activeIndex(positionSec: position)
                        OneLineLyricLine(text: i >= 0 && i < loaded.lines.count && !loaded.lines[i].isEmpty
                                         ? loaded.lines[i] : t.title, primary: scheme.primary, key: i,
                                         script: lyricScript)
                            .equatable()
                            .padding(.top, anchor - 4)
                    }
                }
            case .lines(let loaded) where loaded.synced:
                // Only this subtree reads the position; the line index is
                // derived per tick and the lines re-render when it moves.
                lyricWindow(clear: clear, under: under, fadeTop: fadeTop) {
                    PlaybackPosition { position, duration in
                        let active = loaded.activeIndex(positionSec: position)
                        LyricLinesView(lines: loaded.lines, active: active,
                                       anchor: anchor, primary: scheme.primary,
                                       onSurfaceVariant: scheme.onSurfaceVariant, wraps: wraps, solo: solo,
                                       outro: lyricsOutro(loaded, positionSec: position, durationSec: duration),
                                       // YOI-144: a progress-bar drag glides the lines with the finger.
                                       scrub: scrubPreview.holdsTime
                                           ? loaded.scrubFraction(active: active, positionSec: position) : nil)
                            .equatable()
                    }
                }
            case .lines(let loaded):
                lyricWindow(clear: clear, under: under, fadeTop: fadeTop, interactive: true) {
                    UnsyncedLyricsView(lines: loaded.lines, onSurfaceVariant: scheme.onSurfaceVariant)
                        .onTapGesture { if stage == .compact { openPage(.lyrics) } }
                }
            }
        } else if !wraps && !solo {
            lyricWindow(clear: clear, under: under, fadeTop: fadeTop) {
                OneLineLyricLine(text: p.lyrics.indices.contains(p.activeLyric) ? p.lyrics[p.activeLyric] : p.track.title,
                                 primary: scheme.primary, key: p.activeLyric)
                    .padding(.top, anchor - 4)
            }
        } else {
            lyricWindow(clear: clear, under: under, fadeTop: fadeTop) {
                LyricLinesView(lines: p.lyrics, active: p.activeLyric, anchor: anchor,
                               primary: scheme.primary, onSurfaceVariant: scheme.onSurfaceVariant,
                               wraps: wraps, solo: solo)
            }
        }
    }

    /// Android LyricsDisplay's outro for the playing song: nil before its
    /// window. Past the hand-over the next song's list will open exactly
    /// where its line now sits, so the song change swaps in place.
    private func lyricsOutro(_ l: NowPlayingData.LoadedLyrics, positionSec: Double,
                             durationSec: Double) -> LyricLinesView.Outro? {
        guard l.synced, durationSec > 0 else { return nil }
        let pos = Int64(positionSec * 1000), dur = Int64(durationSec * 1000)
        let last = l.lyrics.lines.last.map { Int64($0.timeMs) }
        let next = data.upNext(model.player.upNextTrack)
        let timing = next != nil
            ? UpNextTiming.forUpNext(lastLineStartMs: last, nextTimed: true, durationMs: dur)
            : UpNextTiming.lastLineOutro(lastLineStartMs: last, durationMs: dur)
        guard let timing else { return nil }
        let p = timing.progress(pos)
        guard p > 0 else { return nil }
        let handing = timing.handingOver(pos)
        // The swap check tolerates one 250 ms tick (Android UpNextHandoffTickSlackMs).
        lyricsDirection.inPlaceNext = pos >= timing.handoffAtMs - 300 ? next?.key : nil
        return .init(stretch: handing ? 0 : p, reveal: p, handingOver: handing, next: next)
    }

    /// Android LyricsTrackTransition + the lyricsLoaded swap: a new song's
    /// lyrics rise in from below while the finished song's drift up and
    /// dissolve (reversed stepping back in the queue); loading → lines rise
    /// a short way into place while the indicator fades. Each side is its
    /// own subtree, so the leaving song keeps showing its own lines.
    /// [holdsWhileLoading]: the content runs loading → lines itself (the expanded list, under its title card),
    /// so it stays one subtree through the arrival.
    private func lyricsHandoff<C: View>(height: CGFloat, holdsWhileLoading: Bool = false,
                                        @ViewBuilder _ content: () -> C) -> some View {
        let key = engineTrack.map(NowPlayingData.key) ?? "mock"
        let ready: Bool = {
            guard !holdsWhileLoading, let t = engineTrack, case .loading = data.lyricsState(t) else { return true }
            return false
        }()
        lyricsDirection.update(key: key, index: demo == nil ? model.player.currentIndex : 0)
        return ZStack(alignment: .topLeading) {
            ZStack(alignment: .topLeading) {
                content()
                    .id(ready)
                    .transition(.asymmetric(insertion: .offset(y: height / 12).combined(with: .opacity),
                                            removal: .opacity))
            }
            .animation(Yoin.spatial, value: ready)
            .id(key)
            .transition(LyricsTrackSlide(direction: lyricsDirection, distance: height / 4))
        }
        // After the outro's hand-over the next song's line already sits where
        // its list opens: the swap is a cut between two identical frames (an
        // animated removal showed the old list again on the way out).
        .animation(lyricsDirection.inPlace ? nil : Yoin.spatial, value: key)
        // Also when the song change arrives inside another animated update.
        .transaction(value: key) { t in
            if lyricsDirection.inPlace {
                t.animation = nil
                t.disablesAnimations = true
            }
        }
    }

    /// A plain label at the window's start (bodyMedium, onSurfaceVariant).
    /// No lyrics (Android LyricsDisplay / LyricsFullscreenPane, #440): the blank lyric sheet and its pencil over
    /// the line, where the slot has room for it. The resting slot: a smaller sheet at the window's start over the
    /// bodyMedium label; the Lyrics page: centred, titleMedium.
    @ViewBuilder
    private func lyricsMissing(clear: CGFloat, full: Bool) -> some View {
        let text = String(localized: "No lyrics available")
        if full {
            EmptyDoodleColumn(doodle: .lyricsMissing, scheme: scheme, reserve: 64) {
                Text(text)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .multilineTextAlignment(.center)
            }
            .padding(.horizontal, 24)
            .frame(maxWidth: .infinity)
            .frame(height: clear)
        } else {
            // Android LyricsDoodleWidth: a little smaller than a page's, the lyrics sit beside the cover.
            EmptyDoodleColumn(doodle: .lyricsMissing, scheme: scheme, reserve: 48, widest: 180, spacing: 12,
                              alignment: .leading) {
                Text(text)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
            }
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
            .frame(height: clear, alignment: .center)
        }
    }

    /// Android NoteCompactPane: the song's notes as lyric-like lines; empty,
    /// `NoteCompactEmpty` (the 写笔记 pill with the live moment; it opens the composer).
    @ViewBuilder
    private func noteWindow(clear: CGFloat) -> some View {
        let key = currentNoteKey
        let notes = EmptyDemo.on("notes") ? [] : NotesStore.shared.notes(provider: key.provider, trackId: key.rawId)
        if notes.isEmpty {
            let trackBacklinks: [NoteBacklink] = EmptyDemo.on("notes") || demo != nil ? []
                : NoteBacklinks.currentTrack(provider: key.provider, id: key.rawId,
                                             title: model.playback.track.title,
                                             artist: model.playback.track.artist,
                                             album: model.playback.album.title)
            NoteCompactEmpty(scheme: scheme,
                             backlinks: trackBacklinks,
                             onOpenBacklink: { link in
                                 NoteMentions.shared.openBacklink(link, provider: key.provider, anchor: "np-backlink")
                             }) { startWriting() }
                .frame(height: clear)
                // Another account's clipping asks before switching (YOI-100).
                .accountSwitchNotice(NoteMentions.shared.gate, anchor: "np-backlink")
        } else {
            PlaybackPosition { position, _ in
                NoteLinesView(notes: notes,
                              activeId: NotesStore.currentAnchoredNoteId(notes, positionMs: Int64(position * 1000)),
                              primary: scheme.primary, onSurfaceVariant: scheme.onSurfaceVariant)
                    .equatable()
            }
            .frame(height: clear)
            .mask(
                LinearGradient(stops: [
                    .init(color: .clear, location: 0),
                    .init(color: .black, location: min(0.2, 16 / max(clear, 1))),
                    .init(color: .black, location: max(0, 1 - 24 / max(clear, 1))),
                    .init(color: .clear, location: 1),
                ], startPoint: .top, endPoint: .bottom)
            )
            .allowsHitTesting(false)
        }
    }

    private func lyricWindow<C: View>(clear: CGFloat, under: CGFloat, fadeTop: Bool, interactive: Bool = false,
                                      @ViewBuilder _ lines: () -> C) -> some View {
        let total = clear + under
        let underStrength = GlassLab.solidSurfaces ? 0 : GlassLab.shared.extra("lyricsUnder")
        return lines()
        .frame(height: total, alignment: .top)
        .clipped()
        .modifier(LyricWindowFlightMask(clear: clear, under: under, total: total, fadeTop: fadeTop, underStrength: underStrength))
        .allowsHitTesting(interactive)
    }

    // 6. Transport: [PAUSE][Next] … [Repeat] / [Prev] 1:14 ~~~ -2:41
    /// `labelsBeside` (shared `timeLabelsBeside`, owner 2026-11-27): the two
    /// columns put the times on the wave's two sides; the single column (phone,
    /// side panel, enlarged column) puts them on a row of their own under it,
    /// at every width (the 360 threshold is gone). Height budgets count that row.
    /// `atEase` (Android PlaybackControls atEase, two-column focus at ease):
    /// the buttons and the times step away, the progress bar stays.
    /// `control`: the enlarged column's 60 where it is ≥ 1.4 phone columns
    /// (Android NowPlayingEnlargedSpec.controlSize), else 56.
    private func transport(_ p: PlaybackSnapshot, atEase: Bool = false,
                           control: CGFloat = Tokens.np.CONTROL_SIZE.cg, labelsBeside: Bool) -> some View {
        let gap = Tokens.np.TRANSPORT_GAP.cg
        let rowGap = Tokens.np.CONTROL_ROW_GAP.cg
        let secondRow = control
        let labelRow = labelsBeside ? 0 : Self.timeLabelLine
        // One glass layer: Pause, Next and Prev sit 4–8 pt apart. A 3 pt
        // container spacing keeps them separate at rest (10 bridged Pause and
        // Prev into one blob) and lets neighbours blend as interactive glass
        // swells on press.
        return GlassEffectContainer(spacing: lab.extra("containerSpacing")) {
        VStack(spacing: rowGap) {
            HStack(spacing: gap) {
                // PLAY ⇄ PAUSE (Android PlaybackControls): one spring reshapes
                // the pill — the word's box and the side padding (16 ⇄ 24) on
                // the Standard fast spatial spring — while the word swaps
                // weight and stretch (0.97 ⇄ 1.06, 1.10 held). The pill and
                // NEXT are one connected group: the pressed key gains 15 % of
                // its width from the other. Keyed on the state itself, so
                // every source animates (button, lock screen, headphones, the
                // engine stopping on its own). One Button, one glass: the
                // glass shape follows the frame, nothing is rebuilt.
                let playing = p.isPlaying
                let pausePressed = touching.contains("pause"), nextPressed = touching.contains("Next")
                let word = Self.playWordWidth(playing: playing)
                let pad: CGFloat = playing ? 24 : 16
                let playRest = word + pad * 2
                let grow = Self.transportKeyExpandedRatio
                let playWidth = playRest + (pausePressed ? grow * playRest : 0) - (nextPressed ? grow * control : 0)
                let nextWidth = control + (nextPressed ? grow * control : 0) - (pausePressed ? grow * playRest : 0)
                Button {
                    guard demo == nil else { return }
                    glow.tapped(.playPause)
                    focusInkTransport(.playPause, .play)
                    model.player.togglePlayPause()
                } label: {
                    playPauseLabel(playing: playing, buffering: p.isBuffering, pressed: pausePressed)
                        .frame(width: word)
                        .padding(.horizontal, pad)
                        .frame(width: max(0, playWidth), height: control)
                        .contentShape(.capsule)
                }
                .buttonStyle(PressReport { down in
                    touch("pause", down)
                    if demo == nil { glow.playHeld(down, playing: playing) }
                })
                .focusKeyFill(inkScheme.primary, on: inkOnControls)
                .labGlass("transportPrimary", scheme: inkScheme, brand: brand, auto: inkScheme.primary, in: Capsule())
                .glowAnchor(.play, glow)
                .accessibilityLabel(playing ? String(localized: "Pause") : String(localized: "Play"))
                .animation(Yoin.standardFastSpatial, value: playing)
                .animation(Yoin.standardDefaultSpatial, value: pausePressed)
                .animation(Yoin.standardDefaultSpatial, value: nextPressed)
                roundButton("skip_next_filled", fill: inkOnControls ? inkScheme.secondary : inkScheme.primary,
                            ink: inkOnControls ? inkScheme.onSecondary : inkScheme.onPrimary,
                            label: String(localized: "playback.next", defaultValue: "Next"), touchKey: "Next",
                            width: max(0, nextWidth), size: control) {
                    guard demo == nil else { return }
                    glow.tapped(.next)
                    focusInkTransport(.next, .next)
                    model.player.next()
                }
                .glowAnchor(.next, glow)
                .animation(Yoin.standardFastSpatial, value: playing)
                .animation(Yoin.standardDefaultSpatial, value: pausePressed)
                .animation(Yoin.standardDefaultSpatial, value: nextPressed)
                Spacer(minLength: 0)
                // Android PlayModeButton: a circle; long-press splits it
                // into shuffle | repeat, each segment one axis.
                if let demo {
                    // The demo phone's: its modes and its split are the demo's own, for its script to drive.
                    PlayModeButton(shuffle: demo.shuffle, repeatMode: demo.repeatMode,
                                   scheme: inkScheme, brand: brand,
                                   onCycle: { demo.cyclePlayMode() },
                                   onShuffle: { demo.shuffle = $0 },
                                   onRepeat: { demo.repeatMode = $0 },
                                   onPress: { touch(String(localized: "Play mode"), $0) },
                                   splitState: Binding(get: { demo.split }, set: { demo.split = $0 }),
                                   outsideTouches: demo.splitTouches, haptics: false, size: control)
                        .demoTarget("mode")
                } else {
                // Spotify's own song: Spotify's own modes, turned in Spotify (the parked queue's stay as they are).
                PlayModeButton(shuffle: model.player.shownShuffle, repeatMode: model.player.shownRepeatMode,
                               scheme: inkScheme, brand: brand,
                               onCycle: { modeTouchedAt = Date(); model.player.cycleShownPlayMode() },
                               onShuffle: { modeTouchedAt = Date(); model.player.setShownShuffle($0) },
                               onRepeat: { modeTouchedAt = Date(); model.player.setShownRepeat($0) },
                               onPress: { touch(String(localized: "Play mode"), $0) }, size: control)
                    .glowAnchor(.mode, glow)
                    // The key's one soft glow (Android playModeGlowKind), for a turn made here.
                    .onChange(of: PlayModeKey(shuffle: model.player.shownShuffle, repeatMode: model.player.shownRepeatMode)) { old, new in
                        guard Date().timeIntervalSince(modeTouchedAt) < 2,
                              let kind = PlayModeKey.glowKind(from: old, to: new) else { return }
                        glow.glow(kind, from: .mode)
                    }
                }
            }
            .frame(height: control)
            // The progress row's place: the row itself is drawn over the
            // container (below), so its glass stays behind the times and the bar.
            Color.clear.frame(height: secondRow + labelRow)
        }
        .overlay(alignment: .topLeading) {
            // PREVIOUS: at the start of the progress row.
            roundButton("skip_previous_filled", fill: inkScheme.secondary, ink: inkScheme.onSecondary, label: String(localized: "Previous"),
                        size: control) {
                guard demo == nil else { return }
                glow.tapped(.previous)
                focusInkTransport(.previous, .previous)
                model.player.previous()
            }
            .glowAnchor(.previous, glow)
            .offset(y: control + rowGap)
        }
        }
        // At ease the keys step away as one layer (their glass is drawn by
        // the container, so the fade sits on it); the progress row stays.
        .opacity(atEase ? 0 : 1)
        .overlay(alignment: .bottom) {
            HStack(spacing: 0) {
                // PREVIOUS's slot (the labels under the wave start after it too).
                Spacer().frame(width: control + gap)
                progress(p, timesAway: atEase, labelsBeside: labelsBeside, barRow: secondRow)
            }
            .font(.gsf(YoinFont.rowSize(14, limit: 1.3), .medium))
            .monospacedDigit()
            .foregroundStyle(inkScheme.onSurfaceVariant)
            .frame(height: secondRow + labelRow)
            .focusInkReport { f in
                // the times' letters: beside the bar, or on their own row under it
                let line = Self.timeLabelLine
                focusInk.timesRect = CGRect(x: f.minX, y: labelsBeside ? f.midY - line / 2 : f.maxY - line,
                                            width: f.width, height: line)
            }
        }
        .environment(\.colorScheme, inkGlassSide ? (inkDark ? .dark : .light) : colorScheme)
        .task(id: inkOnControls) {
            // glass changes sides in one step, so it does while the keys are faded away
            if inkOnControls { try? await Task.sleep(for: .seconds(0.4)) }
            guard !Task.isCancelled else { return }
            inkGlassSide = inkOnControls
        }
        // the picture's ink comes over the keys on the stage's clock; another cover's over the effects spring
        .animation(inkMotion(.tones), value: inkOnControls)
        .animation(Yoin.effects, value: focusInk.keyInks)
        .geometryGroup()
    }

    /// 1:14 ~~~ -2:41. While any control is touched it morphs into glass:
    /// a capsule grows out of the bar's line to hold the times and the bar
    /// (iOS 26 Music's scrubber), and shrinks back a second after release.
    /// The capsule is drawn outside the row, so the bar never changes width
    /// under the finger and rests at Android's width.
    private func progress(_ p: PlaybackSnapshot, timesAway: Bool = false, labelsBeside: Bool = true,
                          barRow: CGFloat = Tokens.np.CONTROL_SIZE.cg) -> some View {
        let demoAnchors = demo?.noteAnchors
        let anchorMs = demoAnchors == nil ? noteAnchorMs : []
        let rawDuration = demo?.playhead.durationSec
            ?? (model.player.currentTrack != nil ? model.player.progress.durationSec : Double(model.mockPlayback.track.durationSec))
        let canScrub = demo == nil && rawDuration > 0
        // The position is read inside PlaybackPosition, so the engine's ticks
        // redraw this row only.
        return PlaybackPosition { position, duration in
        let anchors = demoAnchors ?? (duration > 0 && !anchorMs.isEmpty
            ? anchorMs.map { Double($0) / 1000 / duration } : [])
        let elapsed = formatTime(Int(position))
        let remaining = "-" + formatTime(max(0, Int(duration) - Int(position)))
        let bar = WavyProgressBar(progress: position / duration,
                            duration: duration, isPlaying: p.isPlaying && !p.isBuffering,
                            tint: inkScheme.primary, trackTint: inkOnControls ? inkScheme.primary : inkScheme.surfaceContainerHighest,
                            noteAnchors: anchors,
                            noteInk: inkScheme.onPrimary,
                            live: transportLive && (npMorph?.mounted != false),
                            actedScrub: demo?.scrub,
                            cancelMark: canScrub ? ScrubCancelColors(surface: inkScheme.inverseSurface.opacity(0.9),
                                                                     ink: inkScheme.inverseOnSurface,
                                                                     hot: inkScheme.primary, onHot: inkScheme.onPrimary) : nil,
                            trackStrength: inkOnControls ? 1.8 : 1,
                            onScrubbing: { if canScrub { touch("progress", $0) } },
                            onScrubMove: {
                                guard canScrub else { return }
                                glowScrub($0)
                                // YOI-70: the lyrics and the times follow the finger (nil: lifted, or on the ×)
                                scrubPreview.preview($0.map { $0 * duration })
                            }) { fraction in
                // A length not known yet (a Spotify song before its first state) is the bar's 1 s stand-in:
                // the seek would land at 0-1 s (audit 11-15 #61).
                guard canScrub else { return }
                // YOI-70: the lyrics hold the seek's time until the player gets there
                scrubPreview.released(fraction * duration)
                model.player.seek(to: fraction * duration)
                glowSeekReleased(fraction)
            }
                .frame(height: 40, alignment: .bottom)
                .glowAnchor(.progress, glow)
                .demoTarget("progressBar")
                // Disable scrubbing in demos AND when duration <= 0 (#61).
                .allowsHitTesting(canScrub)
        if labelsBeside {
            HStack(spacing: 0) {
                // PlaybackTimeLabel: labelLarge tabular, min 44 / 52, 8 apart.
                Text(elapsed)
                    .frame(minWidth: Tokens.np.TIME_LABEL_MIN_START.cg, alignment: .leading)
                    .offset(y: 6)
                    .opacity(timesAway ? 0 : 1)
                Spacer().frame(width: Tokens.np.TIME_LABEL_GAP.cg)
                bar
                Spacer().frame(width: Tokens.np.TIME_LABEL_GAP.cg)
                Text(remaining)
                    .frame(minWidth: Tokens.np.TIME_LABEL_MIN_END.cg, alignment: .trailing)
                    .offset(y: 6)
                    .opacity(timesAway ? 0 : 1)
            }
        } else {
            // The single column: the wave has the whole row; the times sit on their own row under it, at
            // its two ends (Android PlaybackControls, labelsBesideWave false).
            VStack(spacing: 0) {
                bar.frame(height: barRow)
                HStack(spacing: 0) {
                    Text(elapsed)
                    Spacer(minLength: Tokens.np.TIME_LABEL_GAP.cg)
                    Text(remaining)
                }
                .frame(height: Self.timeLabelLine)
                .opacity(timesAway ? 0 : 1)
            }
        }
        }
        // The glass is a layer of its own BEHIND the row, outside the
        // transport's glass container: the times and the bar are drawn on
        // top of it, not as its content (as content they were refracted and
        // tinted with it, "inside" the glass). The shape does the morph. The
        // row sits where Android's does; the capsule reaches 4 pt past its
        // leading edge (clear of Previous) and 10 pt past its end.
        .background {
            Color.clear
                .npGlass("ratingTrack", scheme: inkScheme, auto: inkScheme.surfaceVariant, held: true,
                         in: labelsBeside
                            ? ScrubberGlassShape(grow: scrubberLifted ? 1 : 0, leading: 4, trailing: 10)
                            // under the bar the times line up with the wave's ends: the same glass on both sides
                            // (10 pt: the same 4 pt of air to Previous as the beside layout keeps)
                            : ScrubberGlassShape(grow: scrubberLifted ? 1 : 0, leading: 10, trailing: 10,
                                                 stackedTimeLine: Self.timeLabelLine))
                // Keyed on the lift itself: it can turn on without
                // `interacting` changing (scrub during another control's
                // one-second hold), and must still grow / fold on the spring.
                .animation(Yoin.spatial, value: scrubberLifted)
                .allowsHitTesting(false)
        }
    }

    /// The PLAY / PAUSE word (English) or the morphing symbol (every other
    /// language, Android wordLabel), in a box the pill sizes from the word.
    @ViewBuilder
    private func playPauseLabel(playing: Bool, buffering: Bool = false, pressed: Bool) -> some View {
        let stretch: CGFloat = pressed ? 1.10 : (playing ? 1.06 : 0.97)
        let ink = lab.usesAccentOnColor("transportPrimary", dark: inkDark) ? inkScheme.onPrimary : Color.white
        Group {
            if buffering && playing {
                ProgressView()
                    .tint(ink)
                    .scaleEffect(0.95)
            } else if Self.spellsPlayWord {
                // titleLarge × 0.9; PAUSE Bold with 0.5 tracking, PLAY Medium
                // with none. Laid out at its own width (it never sizes the
                // pill); the stretch grows from its leading edge.
                Text(playing ? String(localized: "PAUSE") : String(localized: "PLAY"))
                    // Its box is measured at this size, whatever the text size.
                    .font(.gsf(YoinFont.rowSize(19.8, limit: 1), playing ? .bold : .medium))
                    .tracking(playing ? 0.5 : 0)
                    // The word swaps outright (Android Text): no cross-fade
                    // of PLAY over PAUSE while the pill reshapes.
                    .contentTransition(.identity)
                    .fixedSize()
                    .scaleEffect(x: stretch, y: 1, anchor: .leading)
            } else {
                YoinIcon(playing ? "pause_filled" : "play_filled", size: 28)
                    .contentTransition(.symbolEffect(.replace))
                    .scaleEffect(stretch)
            }
        }
        .foregroundStyle(ink)
        .labContrast("transportPrimary")
        .animation(Yoin.effects, value: buffering && playing)
        // The stretch: fast while held, default otherwise (Android textStretchSpec).
        .animation(pressed ? Yoin.standardFastSpatial : Yoin.standardDefaultSpatial, value: stretch)
        .frame(maxWidth: .infinity)
    }

    /// Android: only English spells the word; every other language (one
    /// added later included) shows the symbol. Read from the language the app
    /// runs in, as Android's configuration locale is (the iOS app is English
    /// only today, so a Chinese phone still reads English UI and the word).
    private static var spellsPlayWord: Bool {
        let lang = Bundle.main.preferredLocalizations.first ?? "en"
        return Locale(identifier: lang).language.languageCode?.identifier == "en"
    }

    /// The time labels' own row under the wave (labelLarge's line, Android `labelLine`).
    static var timeLabelLine: CGFloat { Tokens.type.labelLarge.lineHeight.cg }

    /// M3 ButtonGroupDefaults.ExpandedRatio (Android TransportKeyExpandedRatio).
    private static let transportKeyExpandedRatio: CGFloat = 0.15

    private static let cachedPlayWordWidth: (play: CGFloat, pause: CGFloat) = {
        func measure(_ playing: Bool) -> CGFloat {
            let name = playing ? "GoogleSansFlex-Bold" : "GoogleSansFlex-Medium"
            let font = UIFont(name: name, size: 19.8) ?? .systemFont(ofSize: 19.8, weight: playing ? .bold : .medium)
            let text = NSAttributedString(string: playing ? String(localized: "PAUSE") : String(localized: "PLAY"),
                                          attributes: [.font: font, .kern: playing ? 0.5 : 0])
            return ceil(text.size().width)
        }
        return (measure(false), measure(true))
    }()

    /// The pill's word box: the English word measured in its own style (other
    /// languages use the same box, so the shape never changes with language).
    static func playWordWidth(playing: Bool) -> CGFloat {
        playing ? cachedPlayWordWidth.pause : cachedPlayWordWidth.play
    }

    /// The scrubber's glass: any control touched (iOS 26 Music), or (World,
    /// R1) only the progress bar itself while it is scrubbed.
    private var scrubberLifted: Bool {
        #if DEBUG
        // Screenshots of the held scrubber (`-npHoldScrubber YES`): no touch injection on the simulator.
        if UserDefaults.standard.bool(forKey: "npHoldScrubber") { return true }
        #endif
        return lab.extra("liftInFlow") > 0.5 ? interacting && scrubbing : interacting
    }

    /// [touchKey]: the name the press reports under (`touching`), when it isn't [label]: a label
    /// changes with the language, and Next's press widens PAUSE by its name.
    private func roundButton(_ icon: String, fill: Color, ink: Color, label: String, touchKey: String? = nil,
                             badge: String? = nil, width: CGFloat = 56, size: CGFloat = 56, action: @escaping () -> Void) -> some View {
        // Untinted (Balanced / HIG presets) or a neutral floor (Gemini):
        // the glyph goes on-surface.
        let tinted = GlassLab.shared.style("transportSecondary").tintOn
            && !GlassLab.shared.neutralTint("transportSecondary")
        return Button(action: action) {
            // Android: the glyph is half the control (56 → 28, 60 → 30).
            YoinIcon(icon, size: size / 2)
                .foregroundStyle(tinted ? ink : inkScheme.onSurface)
                .opacity(badge == "off" ? 0.45 : 1)
                .overlay(alignment: .bottomTrailing) {
                    if badge == "1" {
                        Text("1").font(.gsf(YoinFont.rowSize(10, limit: 1.2), .bold)).foregroundStyle(tinted ? ink : inkScheme.onSurface)
                            .offset(x: 4, y: 2)
                    }
                }
                .labContrast("transportSecondary")
                .frame(width: width, height: size)
                .contentShape(.capsule)
        }
        .buttonStyle(PressReport { touch(touchKey ?? label, $0) })
        // A capsule: a circle at 56 × 56, the pill a press widens it into.
        .focusKeyFill(fill, on: inkOnControls)
        .labGlass("transportSecondary", scheme: inkScheme, brand: brand, auto: fill, in: Capsule())
        .accessibilityLabel(label)
    }

    // 7. Hero: stacked (artist over title) or inline on short screens.
    @ViewBuilder
    private func hero(_ p: PlaybackSnapshot, inline: Bool) -> some View {
        if inline {
            // One row: title, then the artist on its baseline 12 after it,
            // the artist capped at 40 % of the row (HeroOneLineArtistShare).
            GeometryReader { g in
                HStack(alignment: .firstTextBaseline, spacing: Tokens.np.HERO_ONE_LINE_GAP.cg) {
                    routeLink(albumRoute(p), label: String(localized: "Go to album")) { heroTitle(p) }
                    .focusInkReport { focusInk.titleInk = $0 }
                        .layoutPriority(1)
                    CappedWidth(cap: g.size.width * Tokens.np.HERO_ONE_LINE_ARTIST_SHARE.cg) {
                        routeLink(artistRoute(p), label: String(localized: "Go to artist")) {
                            artistLine(p, font: .gsf(YoinFont.rowSize(14.4, limit: 1.3), .medium))
                                .focusInkReport { focusInk.artistInk = $0 }
                                .animation(Self.heroStretchSpring) {
                                    $0.scaleEffect(x: artistStretch(p), y: 1, anchor: .leading)
                                }
                        }
                    }
                        // Its own width, capped (Android widthIn(max =)): a short name leaves the title the
                        // row (as a frame that always took the cap, it cut "Slow Light" short beside "Mira Sol"),
                        // a long one is cut with an ellipsis at the cap.
                        // Measured first (capped); the title takes the rest.
                        .layoutPriority(2)
                        .npFade(open, contentFade)
                    Spacer(minLength: 0)
                }
                .lineLimit(1)
            }
            .frame(height: Tokens.type.displaySmall.lineHeight.cg)
        } else {
            VStack(alignment: .leading, spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    routeLink(artistRoute(p), label: String(localized: "Go to artist")) {
                        artistLine(p, font: .gsf(YoinFont.rowSize(14.4, limit: 1.3), .medium))
                            .frame(height: 24, alignment: .leading)
                            .animation(Self.heroStretchSpring) {
                                $0.scaleEffect(x: artistStretch(p), y: 1, anchor: .leading)
                            }
                    }
                    .layoutPriority(1)
                    // The song's format after the artist, a block per tag ("FLAC 16/44.1", "5.1"; Android
                    // NowPlayingFormatTags, #121 #139).
                    if let tags = formatTags, !tags.isEmpty {
                        FocusInkPair(inked: inkOnControls) {
                            FormatTagRow(tags: tags, container: inkScheme.secondaryContainer,
                                         content: inkScheme.onSecondaryContainer, accent: spatialTag,
                                         accentContainer: inkScheme.primaryContainer, accentContent: inkScheme.onPrimaryContainer)
                        }
                            .transition(.opacity)
                    }
                }
                .lineLimit(1)
                .focusInkReport { focusInk.artistInk = $0 }
                .animation(Yoin.effects, value: formatTags)
                .animation(Yoin.effects, value: spatialTag)
                .npFade(open, contentFade)
                routeLink(albumRoute(p), label: String(localized: "Go to album")) { heroTitle(p) }
                    .focusInkReport { focusInk.titleInk = $0 }
                    .frame(height: 44, alignment: .leading)
            }
            .lineLimit(1)
        }
    }

    /// The artist, with the release's EP / Single and version tags after it scrolling with it as one marquee unit
    /// (owner 2026-11-26, iOS option B: the title keeps only the E); the artist alone without tags, scrolling too
    /// rather than ending in "…" (YOI-71, Android's artist lines).
    @ViewBuilder
    private func artistLine(_ p: PlaybackSnapshot, font: Font, role: YoinTokens.TypographyStyle? = nil) -> some View {
        let tags = ReleaseTags.tags(p.album)
        if tags.isEmpty, let role {
            MarqueeText(text: p.album.artist, font: .gsf(role.size.cg, Font.Weight(gsf: role.weight)),
                        color: inkScheme.onSurfaceVariant, initialDelay: 1.5, repeatDelay: 2, edgeFade: 28)
                .tracking(role.letterSpacing.cg)
                .frame(minHeight: role.lineHeight.cg)
        } else if tags.isEmpty {
            MarqueeText(text: p.album.artist, font: font, color: inkScheme.onSurfaceVariant,
                        initialDelay: 1.5, repeatDelay: 2, edgeFade: 28)
        } else {
            MarqueeText(text: p.album.artist, font: font, color: inkScheme.onSurfaceVariant,
                        initialDelay: 1.5, repeatDelay: 2, edgeFade: 28, tags: tags, tagScheme: inkScheme)
        }
    }

    /// The song's format after the artist: the engine's song's, or the demo phone's.
    private var formatTags: [String]? { demo != nil ? demo?.formatTag.map { [$0] } : model.player.currentTrack?.formatTags }
    /// "Spatial" after the format tags while the output spatializes the song (Android NowPlayingFormatTags).
    private var spatialTag: String? { demo != nil ? nil : SpatialAudioMonitor.shared.tag(for: model.player.currentTrack) }

    /// The title is matched to the pill's title by its leading edge; folded,
    /// it scales down to the pill's 15 pt so the glyphs line up.
    private func heroTitle(_ p: PlaybackSnapshot) -> some View {
        let script = YoinCJKScript.detect(forLines: [p.track.title, p.track.artist ?? ""])
        // The "E" right after the title (Android PR #343), at the title's x-height (hero, at most 18): fixed, never
        // scrolling away; the marquee scrolls in the room it leaves (owner 2026-11-26, iOS option B).
        return ExplicitTitle(text: p.track.title, explicit: p.track.isExplicit, fontSize: 36, hero: true,
                             color: inkScheme.onSurfaceVariant) {
            MarqueeText(text: p.track.title, font: .gsf(YoinFont.rowSize(36, limit: 1.15), script: script, display: true), color: inkScheme.onSurface,
                        initialDelay: 1.5, repeatDelay: 2, edgeFade: 28)
        }
            .animation(Self.heroStretchSpring) { $0.scaleEffect(x: titleStretch(p), y: 1, anchor: .leading) }
            .scaleEffect(open ? 1 : Self.titleFoldScale, anchor: .leading)
            .matchedGeometryEffect(id: panel ? "np.title.panel" : "np.title", in: npNamespace,
                                   properties: .position, anchor: .leading, isSource: open)
            .npFade(open, presenceFade)
            .npMorphAnchor(.title)
    }

    // MARK: Hero stretch and routes (Android titleStretchScale / artistStretchScale,
    // rememberNowPlayingRouteInteraction)

    /// PAUSE / NEXT held (Android transportPressed).
    private var transportPressed: Bool { touching.contains("pause") || touching.contains("Next") }

    /// Pressed 1.05, playing 1.03, paused 0.97 (Android, Full motion).
    private func titleStretch(_ p: PlaybackSnapshot) -> CGFloat {
        if UIAccessibility.isReduceMotionEnabled {
            return transportPressed ? 1.02 : p.isPlaying ? 1.01 : 0.99
        }
        return transportPressed ? 1.05 : p.isPlaying ? 1.03 : 0.97
    }

    private func artistStretch(_ p: PlaybackSnapshot) -> CGFloat {
        if UIAccessibility.isReduceMotionEnabled {
            return transportPressed ? 1.015 : p.isPlaying ? 1.008 : 0.992
        }
        return transportPressed ? 1.04 : p.isPlaying ? 1.02 : 0.98
    }

    /// Android heroStretchSpec: the Expressive slow spatial spring.
    private static var heroStretchSpring: Animation {
        let s = Tokens.motion.expressiveSlowSpatial
        let k = s.stiffness
        return Animation.interpolatingSpring(mass: 1, stiffness: k, damping: s.damping * 2 * k.squareRoot())
            .speed(LaunchConfig.animationSpeed)
    }

    /// The song's album, when it has a page (not a lone song's stand-in).
    /// Android PlayingFromLabel: the page the queue was started on (album, playlist, artist), or
    /// String(localized: "NOW PLAYING") alone when it came from a list or Spotify plays its own song. The mock: its album.
    private var playingFrom: (kind: String?, name: String, hint: String, route: (() -> Void)?) {
        if demo != nil { return (String(localized: "PLAYING FROM ALBUM"), playback.album.title, "", nil) }
        if !model.store.isReal {
            return (String(localized: "PLAYING FROM ALBUM"), playback.album.title, String(localized: "Go to album"), albumRoute(playback))
        }
        if let own = model.player.externalTrack {
            // Spotify's own song: where Spotify plays it from, not the parked queue's page (audit 11-15 #35).
            guard let from = SpotifyPlayingFrom.shared.label(for: own) else { return (nil, String(localized: "NOW PLAYING"), "", nil) }
            let route: (() -> Void)? = from.route.map { route in { [model] in
                Self.leaveForRoute(model)
                model.open(route)
            } }
            return (from.kind, from.name, from.hint, route)
        }
        guard let from = model.playingFrom, !from.title.isEmpty else {
            return (nil, String(localized: "NOW PLAYING"), "", nil)
        }
        let hint = switch from {
        case .album: String(localized: "Go to album")
        case .playlist: String(localized: "Go to playlist")
        case .artist: String(localized: "Go to artist")
        }
        return (from.kindLabel, from.title, hint, { [model] in
            Self.leaveForRoute(model)
            model.open(from.route)
        })
    }

    private var currentTrackHasResolvedAlbumId: Bool {
        guard let t = engineTrack else { return true }
        if model.store.albumForPlaying(t) != nil { return true }
        return !(t.albumId ?? "").isEmpty
    }

    private func albumRoute(_ p: PlaybackSnapshot) -> (() -> Void)? {
        let album = p.album
        guard demo == nil else { return nil }
        if !model.store.isReal {
            guard !album.id.rawId.isEmpty, !album.id.rawId.hasPrefix("song:") else { return nil }
            return { [model] in
                Self.leaveForRoute(model)
                model.open(album)
            }
        }
        if currentTrackHasResolvedAlbumId, !album.id.rawId.isEmpty, !album.id.rawId.hasPrefix("song:") {
            return { [model] in
                Self.leaveForRoute(model)
                model.open(album)
            }
        }
        guard !(model.player.currentTrack.map(SpotifyEpisodes.isEpisode) ?? false),
              !p.track.id.rawId.isEmpty,
              !p.track.id.rawId.hasPrefix("spotify:local:") else { return nil }
        return { [model] in
            Task {
                let links = await model.store.loadSongLinks(
                    for: p.track,
                    albumId: nil,
                    artistId: album.artistId,
                    artistName: album.artist
                )
                guard let albumId = links.albumId, !albumId.isEmpty else {
                    PlaylistActions.shared.show(String(localized: "Couldn't open the album"))
                    return
                }
                let resolved = Album(
                    id: MediaId(provider: p.track.id.provider, rawId: albumId),
                    title: album.title,
                    artist: links.artistName ?? album.artist,
                    year: album.year,
                    palette: album.palette,
                    tracks: [],
                    kind: album.kind,
                    artistId: links.artistId ?? album.artistId
                )
                Self.leaveForRoute(model)
                model.open(resolved)
            }
        }
    }

    /// The song's artist, when it can be resolved to a page (PR #244 across Subsonic, Apple Music, Spotify).
    private func artistRoute(_ p: PlaybackSnapshot) -> (() -> Void)? {
        let album = p.album
        guard demo == nil, !album.artist.isEmpty else { return nil }
        if let artistId = album.artistId, !artistId.isEmpty {
            return { [model] in
                Self.leaveForRoute(model)
                model.openArtist(album.artist, id: artistId)
            }
        }
        if album.id.provider == "mock" || !model.store.isReal {
            return { [model] in
                Self.leaveForRoute(model)
                model.openArtist(album.artist, id: album.artistId)
            }
        }
        guard !(model.player.currentTrack.map(SpotifyEpisodes.isEpisode) ?? false),
              !p.track.id.rawId.isEmpty,
              !p.track.id.rawId.hasPrefix("spotify:local:") else { return nil }
        let knownAlbumId = (currentTrackHasResolvedAlbumId && !album.id.rawId.isEmpty && !album.id.rawId.hasPrefix("song:"))
            ? album.id.rawId
            : nil
        return { [model] in
            Task {
                let links = await model.store.loadSongLinks(
                    for: p.track,
                    albumId: knownAlbumId,
                    artistId: album.artistId,
                    artistName: album.artist
                )
                guard let id = links.artistId, !id.isEmpty else {
                    PlaylistActions.shared.show(String(localized: "Couldn't open the artist"))
                    return
                }
                Self.leaveForRoute(model)
                model.openArtist(links.artistName ?? album.artist, id: id)
            }
        }
    }

    /// Now Playing folds away under the page it opens.
    private static func leaveForRoute(_ model: AppModel) {
        if model.npExpanded { model.setNowPlaying(expanded: false) }
        if model.npPanel { withAnimation(Yoin.spatial) { model.npPanel = false } }
    }

    /// A label that opens a page (Android route interaction: it swells under
    /// the finger, on the fast spatial spring). Plain text when there is none.
    @ViewBuilder
    private func routeLink<L: View>(_ route: (() -> Void)?, label: String,
                                    @ViewBuilder _ content: () -> L) -> some View {
        if let route {
            Button(action: route) { content() }
                .buttonStyle(RoutePressStyle())
                .accessibilityHint(label)
        } else {
            content()
        }
    }

    // 8. Bottom pills: Queue · Devices · Write.
    private var pills: some View {
        GlassEffectContainer(spacing: 0) {
            HStack(spacing: 2) {
                // Songs, albums or playlists dragged here (from the shell beside the panel) join the queue.
                pill("queue", String(localized: "Queue"), shape: AnyShape(Capsule()), dropsToQueue: demo == nil) {
                    if demo == nil { model.queueSheetOpen = true }
                }
                .anchoredPopover(isPresented: model.queueSheetOpen && popoverHost == .pills, enabled: demo == nil,
                                 arrowEdge: .bottom, onDismiss: { model.queueSheetOpen = false }) { queuePopover }
                // Yoin as the remote of another Spotify device: the pill names it.
                pill("devices", demo?.deviceName
                        ?? (spotifySong ? SpotifyPlayingDevice.shared.name ?? String(localized: "Devices") : String(localized: "Devices")),
                     shape: AnyShape(RoundedRectangle(cornerRadius: 20))) {
                    // The demo phone's Devices: its own made-up sheet (Tips, SpotifySpeakers).
                    if let demo { demo.onDevices(); return }
                    if spotifySong { spotifyDevicesOpen = true } else { airPlay.present() }
                }
                    .demoTarget("devicesPill")
                    // The system route picker, invisible, over the pill: a
                    // finger lands on its own button (the forwarding in
                    // `present()` is the fallback). A Spotify song plays in the
                    // Spotify app: its Connect devices instead (Codex N17).
                    .overlay {
                        if !spotifySong, demo == nil, neighboursWarm || npMorph == nil {
                            GeometryReader { g in
                                AirPlayRoutePicker(trigger: airPlay)
                                    .frame(width: g.size.width, height: g.size.height)
                                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                                    .contentShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                            }
                        }
                    }
                    .glowAnchor(.devices, glow)
                    .anchoredPopover(isPresented: spotifyDevicesOpen && popoverHost == .pills, enabled: demo == nil,
                                     arrowEdge: .bottom, onDismiss: { spotifyDevicesOpen = false }) { devicesPopover }
                pill("note", String(localized: "np.pill.write", defaultValue: "Write"), shape: AnyShape(Capsule())) { startWriting() }
                    .glowAnchor(.write, glow)
                    .demoTarget("write")
            }
        }
        .demoTarget("pills")
    }

    /// The pills' ink: the primary glass reads mid-tone in both modes, so onPrimary in light and white
    /// in dark; a primary-container glass its on-colour; a neutral floor (Gemini, World) on-surface.
    private var pillInk: Color {
        lab.neutralTint("npPills") ? scheme.onSurface
            : lab.style("npPills").role == .primaryContainer ? scheme.onPrimaryContainer
            : lab.usesAccentOnColor("npPills", dark: colorScheme == .dark) ? scheme.onPrimary : Color.white
    }

    private func pill(_ icon: String, _ title: String, shape: AnyShape, dropsToQueue: Bool = false,
                      action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                YoinIcon(icon, size: 15.8)
                Text(title).font(.gsf(YoinFont.rowSize(12, limit: 1.4), .medium)).tracking(0.1).lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            // The primary glass reads mid-tone in both modes: onPrimary in
            // light; white in dark, where dark onPrimary (and, on glass,
            // onPrimaryContainer too) sank into it.
            // Gemini and World: a neutral glass floor, so on-surface ink.
            .foregroundStyle(pillInk)
            // Same contrast shadow as PAUSE on glass; a solid pill needs none.
            .labContrast(lab.style("npPills").variant == .none ? "npPills" : "transportPrimary")
            .padding(.horizontal, 13.2)
            .frame(minWidth: 58, minHeight: 44)
            // A drop target's dragged state layer sits between the glass and the label (fixed per pill).
            .modifier(QueueDropLayer(enabled: dropsToQueue, shape: shape, ink: pillInk, model: model))
            .labGlass("npPills", scheme: scheme, brand: brand, auto: scheme.primary, in: shape)
        }
        .buttonStyle(PressScale())
    }

    // MARK: Notes

    /// Notes are keyed by the song on screen: the engine's, else the mock's.
    private var currentNoteKey: MediaId {
        if let t = engineTrack { return MediaId(provider: t.provider, rawId: t.id) }
        if let demo { return demo.track.id }
        return model.mockPlayback.track.id
    }

    private var playheadMs: Int64 {
        if let demo { return Int64((demo.playhead.positionSec * 1000).rounded()) }
        let sec = engineTrack != nil ? model.player.progress.positionSec : Double(model.mockPlayback.positionSec)
        return Int64((sec * 1000).rounded())
    }

    /// The Write pill (Android `noteBar.requestWriting()` + the Note page):
    /// the Note window comes up and the composer takes the keyboard, filed
    /// at the moment writing began.
    private func startWriting() {
        // The demo phone writes nothing: its pill keeps the moment, as a note's anchor, on the phone alone.
        if let demo {
            withAnimation(Yoin.spatial) { demo.write() }
            return
        }
        // A temporary track (an Inbox entry's own audio) takes notes once it is kept in a library.
        if temporary != nil {
            showLockedHint()
            return
        }
        if draft.isEmpty {
            draftAnchorMs = playheadMs
            draftTarget = currentNoteTarget
        }
        withAnimation(Yoin.stageSettle) {
            tab = NowPlayingDetailPage.note.rawValue
            stage = .expanded
            composing = true
        }
        composerFocused = true
    }

    /// The Note page's long-press Edit: the composer opens on the note's own
    /// words and moment (an unsaved new draft is parked meanwhile).
    private func startEditing(_ note: SongNote) {
        if editingNoteId == nil, !draft.isEmpty { parkedDraft = (draft, draftAnchorMs, draftTarget) }
        withAnimation(Yoin.stageSettle) {
            editingNoteId = note.id
            draft = note.content
            draftAnchorMs = note.positionMs
            tab = NowPlayingDetailPage.note.rawValue
            stage = .expanded
            composing = true
        }
        // The demo phone never takes the keyboard.
        if demo == nil { composerFocused = true }
    }

    /// Save on an edit: the words (and the moment, when the stamp was
    /// tapped to align it to now) go back to the note.
    private func saveEdit(_ id: String) {
        // The demo phone's note changes on the phone alone.
        if let demo {
            if let i = demo.notes.firstIndex(where: { $0.id == id }) {
                withAnimation(Yoin.spatial) {
                    demo.notes[i].content = draft
                    demo.notes[i].positionMs = draftAnchorMs
                }
            }
            return endEditing()
        }
        // Deleted meanwhile: nothing to write back to.
        guard let before = NotesStore.shared.notes.first(where: { $0.id == id }) else { return endEditing() }
        // Emptied: the note is deleted, Undo standing in its line (Android: an emptied edit deletes).
        if !draft.contains(where: { !$0.isWhitespace }) {
            noteDeleteRequest = before
            return endEditing()
        }
        guard NotesStore.shared.update(id: id, content: draft) != nil else {
            // Not written: the words stay in the field (blank words do nothing).
            if draft.contains(where: { !$0.isWhitespace }) { PlaylistActions.shared.show(String(localized: "Couldn't save the note")) }
            return
        }
        if let ms = draftAnchorMs, ms != before.positionMs { NotesStore.shared.realign(id: id, positionMs: ms) }
        notesSaved += 1
        endEditing()
    }

    /// The note being edited while its words and moment are still as saved (Android `isUntouchedEdit`).
    private var untouchedEditId: String? {
        guard let id = editingNoteId, let note = (demo?.notes ?? NotesStore.shared.notes).first(where: { $0.id == id }),
              note.content == draft, note.positionMs == draftAnchorMs else { return nil }
        return id
    }

    /// The edit card's Share: the keyboard goes, the edit closes unchanged, and the sheet opens on that note.
    private func shareEditedNote(_ id: String) {
        endEditing()
        openShare(ShareRequest(tab: .note, noteId: id))
    }

    /// Back from an edit: the keyboard goes down; a parked new draft comes
    /// back to the composer, waiting under the Write bar.
    private func endEditing() {
        composerFocused = false
        withAnimation(Yoin.spatial) {
            editingNoteId = nil
            if let parked = parkedDraft {
                draft = parked.words
                draftAnchorMs = parked.anchorMs
                draftTarget = parked.target
            } else {
                draft = ""
                draftAnchorMs = nil
                draftTarget = nil
            }
            parkedDraft = nil
            composing = false
        }
    }

    private func saveNote() {
        if let id = editingNoteId { return saveEdit(id) }
        let target = draftTarget ?? currentNoteTarget
        guard NotesStore.shared.add(provider: target.provider, trackId: target.rawId, content: draft,
                                    positionMs: draftAnchorMs, title: target.title, artist: target.artist) != nil
        else {
            // Blank words do nothing; words that couldn't be saved stay in the field.
            if draft.contains(where: { !$0.isWhitespace }) { PlaylistActions.shared.show(String(localized: "Couldn't save the note")) }
            return
        }
        notesSaved += 1
        // Ink rises from Write to the line, which lights; a note filed on the previous song lights nothing.
        if NoteTarget.shouldGlowNoteSave(target: target, current: currentNoteTarget) {
            glow.glow(.noteSave, at: glow.frame(.write) ?? glow.frame(.progress), targetY: glow.lyricsLineY)
        }
        draft = ""
        // The keyboard stays up for the next line, filed at the next moment
        // of what plays now.
        draftAnchorMs = playheadMs
        draftTarget = currentNoteTarget
    }

    /// The song on screen as a note target.
    private var currentNoteTarget: NoteTarget {
        let key = currentNoteKey
        let p = playback
        return NoteTarget(provider: key.provider, rawId: key.rawId, title: p.track.title, artist: p.album.artist)
    }

    /// Android NoteDraft.edit: an unbound draft, or an emptied one still bound
    /// to a song that has ended, binds to what plays with its first word.
    /// The new note's unsaved draft as it is kept: the composer's while it holds a new note, the
    /// parked one while a saved note is being edited.
    private var keptDraft: NoteDraftStore.Draft? {
        if editingNoteId != nil {
            return parkedDraft.map { .init(words: $0.words, anchorMs: $0.anchorMs, target: $0.target.map(NoteDraftStore.Draft.Target.init)) }
        }
        return .init(words: draft, anchorMs: draftAnchorMs, target: draftTarget.map(NoteDraftStore.Draft.Target.init))
    }

    /// The account's kept draft into an idle composer (never over words being written or an edit).
    private func restoreDraft() {
        guard editingNoteId == nil, draft.isEmpty, let kept = NoteDraftStore.shared.draft(scope: model.store.homeScope)
        else { return }
        restoringDraft = true
        draftTarget = kept.target?.noteTarget
        draftAnchorMs = kept.anchorMs
        draft = kept.words
    }

    private func draftChanged(from old: String, to new: String) {
        if restoringDraft { restoringDraft = false; return }
        guard editingNoteId == nil, old.isEmpty, !new.isEmpty else { return }
        let current = currentNoteTarget
        if draftTarget == nil || draftTarget?.sameSong(current) == false {
            draftTarget = current
            draftAnchorMs = playheadMs
        }
    }

    /// The composer over the page's foot, above the keyboard. A tap above it
    /// puts the keyboard away.
    private var composerLayer: some View {
        VStack(spacing: 0) {
            Color.clear
                .contentShape(.rect)
                .onTapGesture {
                    composerFocused = false
                    if draft.isEmpty && editingNoteId == nil { withAnimation(Yoin.spatial) { composing = false } }
                }
            NoteComposer(scheme: scheme, text: $draft, anchorMs: draftAnchorMs, focus: $composerFocused,
                         onRealign: {
                             // "This moment": to now, and to the song playing now (words kept).
                             withAnimation(Yoin.spatialFast) { draftAnchorMs = playheadMs }
                             if editingNoteId == nil { draftTarget = currentNoteTarget }
                         },
                         onSave: saveNote,
                         onCancel: editingNoteId == nil ? nil : { endEditing() },
                         onShare: untouchedEditId.map { id in { shareEditedNote(id) } })
                .padding(.horizontal, Tokens.np.COLUMN_PADDING.cg - 8)
                .padding(.bottom, 8)
                .background(alignment: .bottom) {
                    // Lifts the card off the transport behind it.
                    LinearGradient(colors: [scheme.background.opacity(0), scheme.background.opacity(0.85)],
                                   startPoint: .top, endPoint: .bottom)
                        .padding(.top, -48)
                        .ignoresSafeArea()
                }
        }
        .sensoryFeedback(.success, trigger: notesSaved)
    }

    // MARK: Gesture

    private func collapse() {
        // The demo phone's Now Playing has nowhere to fold to.
        guard demo == nil else { return }
        if panel {
            withAnimation(Yoin.spatial) { model.npPanel = false }
        } else {
            model.setNowPlaying(expanded: false)
        }
    }

    private var dismissDrag: some Gesture {
        // The window's space: `dragY` moves the page this gesture is on, and a finger measured in the
        // moving page's own space feeds its motion back into itself (tracking and release velocity).
        DragGesture(minimumDistance: 12, coordinateSpace: .global)
            .onChanged { v in
                // 1:1 down, rubber-band up.
                let t = v.translation.height
                dragY = t > 0 ? t : -pow(-t, 0.7)
            }
            .onEnded { v in
                if v.translation.height > 140 || v.predictedEndTranslation.height > 380 {
                    // The page folds into the pill from where the finger
                    // left it: the offset springs home with the morph.
                    withAnimation(Yoin.spatial) { dragY = 0 }
                    model.setNowPlaying(expanded: false)
                } else {
                    withAnimation(Yoin.spatial) { dragY = 0 }
                }
            }
    }
}

/// YOI-47: Focus's like as a VoiceOver action on the cover ("Like" / 「喜欢」), where the double tap likes.
private struct FocusLikeAction: ViewModifier {
    var on: Bool
    var action: () -> Void

    func body(content: Content) -> some View {
        if on {
            content.accessibilityAction(named: Text("Like"), action)
        } else {
            content
        }
    }
}

/// Android RatingSlider: 48 dp capsule, primary fill from the bottom, number
/// (titleLarge, tabular) at the top in onSurfaceVariant, onPrimary where the
/// fill runs behind it. Its form is the shared column bar (ColumnBar.swift),
/// which Sing's vocal bar also wears, so the two look the same in the column.
///
/// iOS: held, the whole control reads as a glass slider (iOS 26 sliders):
/// it lifts a touch larger into interactive glass, the fill drawn inset so
/// it sits inside the glass capsule. World (`liftInFlow`): a tonal slot at
/// rest that physically lifts off the stage while held (RatingLift).
///
/// Touch-down sets the score at the finger at once (Android RatingSlider)
/// and the drag carries on from there. nil is "never rated": an empty bar
/// with no number; the first touch rates it, the number fading / scaling in
/// (effects) as the fill grows from nothing (spatial). Dragging to the bottom
/// gives 0.0, a score. Back to unrated is the clear button under the bar
/// ([clearTarget], RatingClear.swift, Android PR #395): a press held 220 ms or
/// dragged past slop arms it, over it the bar previews empty, and lifting
/// there calls [onClear] instead of saving the value; VoiceOver gets the same
/// clear as the "Clear rating" action.
struct RatingBar: View {
    @Binding var value: Double?
    var scheme: CoverScheme
    var held = false
    /// The song the bar rates. A touch belongs to the song it went down on:
    /// if this changes mid-touch, the rest of the touch is ignored (no value,
    /// no release; the owner cancels).
    var gestureKey: String = ""
    /// Off on the Tips demo phone (as PlayModeControl's).
    var haptics = true
    @Environment(\.colorScheme) private var colorScheme
    /// Finger down / up.
    var onHold: (Bool) -> Void = { _ in }
    /// The drop zone that takes the rating back to "not rated" (the clear button under the bar). nil: none.
    var clearTarget: RatingClearTarget? = nil
    /// Takes the rating back to "not rated" (the drop zone, and the accessibility action while there is a score).
    /// Called before `onHold(false)`. nil: the bar offers no clear.
    var onClear: (() -> Void)? = nil

    @State private var down = false
    @State private var downKey: String?
    /// The score the touch went down on, and the last 0.1 step it ticked (Android RatingSlider: the
    /// first position sets the baseline silently, each step crossed afterwards ticks).
    @State private var downValue: Double?
    @State private var lastStep: Double?
    /// One per press, so a still press's arm timer only arms its own press.
    @State private var pressID = 0
    /// A tick per 0.1 step crossed; a confirm when the release leaves a new score (Android ratingBloom).
    @State private var stepTicks = 0
    @State private var commits = 0
    @Environment(\.npCoordinateSpace) private var npSpace

    /// The number as the bar draws it.
    private func ratingLabel(_ label: String) -> some View {
        Text(label)
            // The bar keeps its width: "8.4" broke into "8" and "…" at the larger text sizes.
            .yoinRole(Tokens.type.titleLarge, limit: 1.3)
            .monospacedDigit()
            .lineLimit(1)
            .frame(minWidth: 36)
    }

    /// The bar's number: none while unrated, "10" at the top, else one decimal.
    static func label(_ value: Double?) -> String? {
        guard let value else { return nil }
        return value >= 10 ? "10" : String(format: "%.1f", locale: Locale(identifier: "en_US_POSIX"), value)
    }

    /// Whether this bar offers the clear drop zone.
    private var clears: Bool { clearTarget != nil && onClear != nil }

    var body: some View {
        // Over the clear button the bar shows what lifting there leaves: nothing.
        let over = clearTarget?.over ?? false
        let shown = over ? nil : value
        GeometryReader { geo in
            let h = geo.size.height
            let inset: CGFloat = held ? 4 : 0
            let fillHeight = ColumnBar.fillHeight(fraction: (shown ?? 0) / 10, length: h, inset: inset,
                                                  cap: Tokens.np.RATING_BAR_WIDTH.cg)
            // A bar too short for its number to sit clear of the fill (shared `ratingLabelFits`: under 196
            // standing) shows it only while a finger sets it (owner 2026-11-27: 8.4 printed on the fill).
            let labelShown = NPChrome.ratingLabelFits(length: h, vertical: true) || down || held
            ZStack(alignment: .top) {
                // Track: glass tinted with the container role, so the
                // background shows through; the fill (the score) stays solid.
                ColumnBarTrack(scheme: scheme, held: held)
                if shown == nil {
                    // Unrated: the empty slot must still read as a bar. The
                    // rest tint sank into dark backgrounds (nearly invisible),
                    // so the empty track carries a tonal fill and an outline
                    // of its own (no number, no fill height).
                    Capsule()
                        .fill(scheme.surfaceVariant.opacity(colorScheme == .dark ? 0.32 : 0.22))
                        .overlay(Capsule().strokeBorder(scheme.outline.opacity(colorScheme == .dark ? 0.55 : 0.35),
                                                        lineWidth: 1.5))
                        .transition(.opacity.animation(Yoin.effects))
                        .allowsHitTesting(false)
                }
                // Held, the fill goes full strength (World rests it lower). Unrated: no fill at all; rated, at least
                // the 48 pt cap.
                ColumnBarFillShape(height: shown == nil ? 0 : fillHeight, inset: inset)
                    .fill(scheme.primary.opacity(held ? 1 : GlassLab.shared.extra("ratingFill")))
                    .animation(Yoin.spatial, value: shown == nil)
                // titleLarge (22/28) tabular, onSurfaceVariant over the track and onPrimary where the fill runs
                // behind it, split along the fill's own edge. Crossing by the score alone (80 → 100 %, Android
                // RatingSlider) left 8.6 on a short bar half covered by a fill the number didn't follow.
                if let label = Self.label(shown) {
                    ColumnBarLabel(fillHeight: fillHeight, inset: inset, trackInk: scheme.onSurfaceVariant,
                                   fillInk: scheme.onPrimary) { ink in
                        ratingLabel(label).foregroundStyle(ink)
                    }
                    .opacity(labelShown ? 1 : 0)
                    .animation(Yoin.effects, value: labelShown)
                    .transition(.opacity.combined(with: .scale(scale: 0.6, anchor: .top)).animation(Yoin.effects))
                }
            }
            .contentShape(.capsule)
            // Where the bar is drawn, for the clear button's hit test (a plain field, never observed).
            .onGeometryChange(for: CGRect.self) { $0.frame(in: npSpace) } action: { frame in
                clearTarget?.barFrame = frame
            }
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { v in
                        if !down {
                            down = true
                            downKey = gestureKey
                            downValue = value
                            lastStep = nil
                            pressID &+= 1
                            onHold(true)
                            armAfterDelay(pressID)
                        }
                        guard downKey == gestureKey else {
                            clearTarget?.reset()
                            return
                        }
                        if clears, trackClear(v, size: geo.size) {
                            // Over the button the value holds; the bar previews empty.
                            return
                        }
                        let raw = Double((1 - v.location.y / h) * 10)
                        let snapped = (min(10.0, max(0.0, raw)) * 10).rounded() / 10
                        if haptics, let lastStep, lastStep != snapped { stepTicks &+= 1 }
                        lastStep = snapped
                        value = snapped
                    }
                    .onEnded { _ in
                        let own = downKey == gestureKey
                        let release = RatingClear.release(armed: clearTarget?.armed ?? false,
                                                          over: clearTarget?.over ?? false)
                        down = false
                        downKey = nil
                        pressID &+= 1
                        if own {
                            if clears, release == .clear {
                                // Lifted on the clear button: not rated, not the value under the finger.
                                if haptics { UINotificationFeedbackGenerator().notificationOccurred(.success) }
                                onClear?()
                            } else if haptics, value != downValue {
                                commits &+= 1
                            }
                            onHold(false)
                        }
                        clearTarget?.reset()
                    }
            )
            .sensoryFeedback(.selection, trigger: stepTicks)
            .sensoryFeedback(.success, trigger: commits)
            .animation(Yoin.spatialFast, value: shown)
        }
        .scaleEffect(held ? RatingLift.scale : 1)
        .accessibilityElement()
        .accessibilityLabel("Rating")
        .accessibilityValue(Self.label(value) ?? String(localized: "Not rated"))
        .accessibilityActions {
            // The drop zone is a drag: VoiceOver and Switch Control get the same clear as an action.
            if let onClear, value != nil {
                Button(String(localized: "Clear rating"), action: onClear)
            }
        }
    }

    /// A still press arms the clear button after a beat (a tap lifts before it does).
    private func armAfterDelay(_ press: Int) {
        guard clears, let target = clearTarget else { return }
        Task { @MainActor in
            try? await Task.sleep(for: RatingClear.armDelay)
            guard pressID == press, down, downKey == gestureKey else { return }
            target.arm()
        }
    }

    /// Arms on a drag past slop, and tracks whether the finger is over the armed clear button (a haptic in and
    /// out). True while it is over it.
    private func trackClear(_ v: DragGesture.Value, size: CGSize) -> Bool {
        guard let target = clearTarget else { return false }
        let moved = hypot(v.location.x - v.startLocation.x, v.location.y - v.startLocation.y)
        if RatingClear.arms(moved: moved, heldFor: 0) { target.arm() }
        let onBar = v.location.x >= 0 && v.location.x <= size.width && v.location.y >= 0 && v.location.y <= size.height
        let point = RatingClear.global(v.location, localSize: size, barFrame: target.barFrame)
        let now = target.armed && RatingClear.hit(button: target.buttonFrame, point: point, onBar: onBar)
        if now != target.over {
            target.over = now
            if haptics {
                if now { UIImpactFeedbackGenerator(style: .medium).impactOccurred() }
                else { UISelectionFeedbackGenerator().selectionChanged() }
            }
        }
        return now
    }
}

/// World's rating track (Glass Lab "ratingTrack" + liftInFlow): the tonal
/// slot at rest. While held it fades out and RatingHeartLift's glass, behind
/// it in the rating column, carries the bar. The caller scales the bar by
/// `scale` under the same spring, so lift and settle are one motion.
struct RatingLift: View {
    var lifted: Bool
    var scheme: CoverScheme

    /// The lift's scale (and the settle's, back to 1).
    static let scale: CGFloat = 1.06

    var body: some View {
        let lab = GlassLab.shared
        let tint = lab.style("ratingTrack").role.color(in: scheme, brand: .brand(dark: false), auto: scheme.surfaceVariant)
        Capsule()
            .fill(tint.opacity(lab.extra("liftRestOpacity")))
            .opacity(lifted ? 0 : 1)
            .animation(Yoin.effects, value: lifted)
    }
}

/// World: the rating bar and the heart lift off the stage together (51,
/// 2026-11-04). Both glass shapes sit in ONE GlassEffectContainer whose
/// spacing reaches across the 8 pt gap, so while lifted they bulge toward
/// each other and blend at the near edges (Liquid Glass's two glasses
/// interacting), then part and settle back on release. The glass is
/// inserted / removed (materialize), never switched to `.identity`, which
/// snapped off in one frame; the shadows, from the one light straight above
/// (R4), exist only while lifted. Scale and glass ride the caller's spring.
struct RatingHeartLift: View {
    var lifted: Bool
    var scheme: CoverScheme
    var bar: CGSize
    var gap: CGFloat
    var heart: CGFloat
    /// The heart's surface colour (liked: tertiary), kept inside its glass.
    var heartTint: Color
    var hasHeart = true
    /// The column's clear button: while it is armed the heart has withdrawn into it, so its glass goes too.
    var clear: RatingClearTarget? = nil

    /// Wider than the gap, so the two glasses merge while lifted.
    static let spacing: CGFloat = 24

    var body: some View {
        let lab = GlassLab.shared
        let st = lab.style("ratingTrack")
        let tint = st.role.color(in: scheme, brand: .brand(dark: false), auto: scheme.surfaceVariant)
        let s = lifted ? RatingLift.scale : 1
        // No shadow under the glass while the rating is held (YOI-97: no shadow on press or drag anywhere).
        ZStack(alignment: .top) {
            GlassEffectContainer(spacing: Self.spacing) {
                VStack(spacing: gap) {
                    ZStack {
                        if lifted {
                            Capsule().fill(.clear)
                                .yGlassEffect(.regular.tint(tint.opacity(st.tintOpacity)).interactive(), solid: tint, in: .capsule)
                                .glassEffectTransition(.materialize)
                        }
                    }
                    .frame(width: bar.width, height: bar.height)
                    .scaleEffect(s)
                    ZStack {
                        if lifted && hasHeart && !(clear?.armed ?? false) {
                            Circle().fill(.clear)
                                .yGlassEffect(.regular.tint(heartTint.opacity(0.8)).interactive(), solid: heartTint, in: .circle)
                                .glassEffectTransition(.materialize)
                        }
                    }
                    .frame(width: heart, height: heart)
                    .scaleEffect(s)
                }
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// The NP heart's surface: World's tonal circle at rest, faded out while the
/// rating lift carries the heart in glass (RatingHeartLift); elsewhere the
/// plain Glass Lab surface.
private struct HeartSurface: ViewModifier {
    var world: Bool
    var lifted: Bool
    var rest: Color
    var surface: String
    var scheme: CoverScheme
    var brand: CoverScheme
    var auto: Color

    func body(content: Content) -> some View {
        if world {
            content.background {
                // Lifted, half the tonal circle stays over the glass (same
                // tint), so the glass reads through it yet the heart keeps its
                // colour and brightness: no pale frame while the glass
                // dematerializes, no dark-mode jump on release.
                // Back to whole at once on release: the glass under it goes
                // in one frame, and a circle still fading in let the dark
                // page through for ~0.1 s (dark mode read as a dim blink).
                Circle().fill(rest)
                    .opacity(lifted ? 0.5 : 1)
                    .animation(lifted ? Yoin.effects : nil, value: lifted)
            }
        } else {
            content.labGlass(surface, scheme: scheme, brand: brand, auto: auto, in: Circle())
        }
    }
}

/// The progress row's glass: at 0 an empty sliver on the bar's line, at 1
/// a capsule across the row, centered on what it holds. Times beside the
/// bar: 42 pt tall, 9 pt below the 56 pt row's middle (where the times and
/// the wave sit). Times under the bar (the phone's single column, YOI-70:
/// "the glass should wrap its content, centred"): [stackedTimeLine] is the
/// times' line height, and the capsule wraps the wave (its line 17 pt above
/// the times' row, ±4 pt) and the digits (±5 pt about their row's middle)
/// with 10 pt of glass above and below.
struct ScrubberGlassShape: Shape {
    var grow: CGFloat
    /// How far the grown capsule reaches past the row's ends.
    var leading: CGFloat = 0
    var trailing: CGFloat = 0
    /// The times' line height when they sit under the bar; nil = beside it.
    var stackedTimeLine: CGFloat? = nil

    var animatableData: CGFloat {
        get { grow }
        set { grow = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let g = max(0, grow)
        let inset = (1 - min(g, 1)) * 50
        let full: CGFloat, centerY: CGFloat
        if let line = stackedTimeLine {
            let top = rect.maxY - line - 17 - 4, bottom = rect.maxY - line / 2 + 5
            full = bottom - top + 20
            centerY = (top + bottom) / 2
        } else {
            full = 42
            centerY = rect.midY + 9
        }
        let h = full * g
        let lead = leading * min(g, 1), trail = trailing * min(g, 1)
        let r = CGRect(x: rect.minX - lead + inset, y: centerY - h / 2,
                       width: max(0, rect.width + lead + trail - inset * 2), height: h)
        return Capsule().path(in: r)
    }
}

/// Now Playing's route labels: 1.08 under the finger, from the leading edge.
struct RoutePressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 1.08 : 1, anchor: .leading)
            .animation(Yoin.spatialFast, value: configuration.isPressed)
            .contentShape(.rect)
            .pointerHighlight()
    }
}

/// A plain button that reports press down / up (Now Playing's shared
/// "interacting" state).
struct PressReport: ButtonStyle {
    var onPress: (Bool) -> Void

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .onChange(of: configuration.isPressed) { _, pressed in onPress(pressed) }
            .pointerHighlight()
    }
}

extension View {
    /// Morph opacity with its own animation, leaving the transaction's
    /// spring to the geometry.
    func npFade(_ visible: Bool, _ animation: Animation) -> some View {
        self.animation(animation) { $0.opacity(visible ? 1 : 0) }
    }

    /// The NP pills' glass (Glass Lab "npPills": variant, tint opacity,
    /// shadow) in another tint, for the expanded page's floating controls
    /// (tabs, Ask Gemini, About's buttons). `strength` thins the tint (Ask
    /// Gemini loading). Non-glass presets get the solid fill they had.
    @ViewBuilder
    func npPillGlass<S: Shape>(_ id: String = "npPills", tint: Color, strength: Double = 1, shadow: Bool = true,
                               in shape: S) -> some View {
        let st = GlassLab.shared.style(id)
        Group {
            switch st.variant {
            case .regular, .clear:
                let base: Glass = st.variant == .clear ? .clear : .regular
                let tinted = st.tintOn ? base.tint(tint.opacity(st.tintOpacity * strength)) : base
                yGlassEffect(st.interactive ? tinted.interactive() : tinted, solid: tint.opacity(strength), in: shape)
            case .none, .material:
                background(shape.fill(tint.opacity(strength)))
            }
        }
        .shadow(color: GlassLab.shared.shadowColor(tint).opacity(shadow && !GlassLab.solidSurfaces ? st.shadowOpacity : 0),
                radius: st.shadowRadius, y: st.shadowY)
    }

    /// A Glass Lab surface that turns into interactive glass while `held`,
    /// with its tint thinned so the glass itself carries the look. One
    /// `glassEffect` either way, so holding doesn't rebuild the glass.
    /// Non-glass variants (Apple HIG preset) fall back to `labGlass`.
    @ViewBuilder
    func npGlass<S: Shape>(_ id: String, scheme: CoverScheme, auto: Color, held: Bool, in shape: S) -> some View {
        let st = GlassLab.shared.style(id)
        if GlassLab.shared.extra("liftInFlow") > 0.5 {
            // World: tonal at rest, lifted into glass while held.
            labLift(id, lifted: held, scheme: scheme, auto: auto, in: shape)
        } else {
        switch st.variant {
        case .regular, .clear:
            let tint = st.role.color(in: scheme, brand: .brand(dark: false), auto: auto)
            let base: Glass = st.variant == .clear ? .clear : .regular
            let tinted = st.tintOn ? base.tint(tint.opacity(st.tintOpacity * (held ? 0.6 : 1))) : base
            yGlassEffect(held || st.interactive ? tinted.interactive() : tinted, in: shape)
        case .none, .material:
            labGlass(id, scheme: scheme, brand: .brand(dark: false), auto: auto, in: shape)
        }
        }
    }
}


/// The merged play-mode button's symbol (Android `PlayMode.toSymbol`):
/// shuffle picks the shuffle symbol, else repeat; repeat one wears the 1 and
/// repeat off the slash on either, so all six combinations read apart.
struct PlayModeGlyph: Equatable {
    var icon: String
    var one: Bool
    var off: Bool

    init(shuffle: Bool, repeatMode: RepeatMode) {
        icon = shuffle ? "shuffle" : "repeat"
        one = repeatMode == .one
        off = repeatMode == .off
    }
}

/// Android PlayModeButton (owner 2026-10-17 / 10-21): a round button whose
/// symbol shows the mode; a tap steps the cycle (repeat all → shuffle →
/// shuffle + one → one). A long-press splits it into two segments —
/// shuffle | repeat — each tap switching only its own axis (repeat steps
/// all → one → off, the only way to repeat off); left alone for 3 s, or
/// long-pressed again, it merges back. Width and the symbols' travel ride
/// one spatial spring, colours the effects spring. iOS: one glass capsule
/// that widens (two adjacent glasses in the transport's container would
/// bridge into one blob); the lit segment is a solid primary inset in it.
struct PlayModeButton: View {
    var shuffle: Bool
    var repeatMode: RepeatMode
    var scheme: CoverScheme
    var brand: CoverScheme
    var onCycle: () -> Void
    var onShuffle: (Bool) -> Void
    var onRepeat: (RepeatMode) -> Void
    var onPress: (Bool) -> Void
    /// The split, held outside (the tip page's demo phone, whose script splits it); nil: the button's own.
    var splitState: Binding<Bool>? = nil
    /// Touches counted outside (the demo's scripted taps): the merge waits for a quiet spell after them too.
    var outsideTouches = 0
    /// Off where the touch is acted out.
    var haptics = true

    @State private var ownSplit = false
    private var split: Bool { splitState?.wrappedValue ?? ownSplit }
    /// One more per segment tap: the merge waits for a quiet spell.
    @State private var splitTouches = 0

    /// The transport's control size (56; the large enlarged column's 60).
    var size: CGFloat = 56
    /// Android playModeNaturalWidth: control × 1.6 + the 2 dp gap.
    private var splitWidth: CGFloat { size * 1.6 + 2 }
    static let holdSeconds: Double = 3

    private var tinted: Bool {
        GlassLab.shared.style("transportSecondary").tintOn && !GlassLab.shared.neutralTint("transportSecondary")
    }
    private var ink: Color { tinted ? scheme.onTertiaryContainer : scheme.onSurface }
    /// Android playModeColors: the merged button is lit (primary) in any mode
    /// but the default repeat-all; shown with solid surfaces (glass keeps its floor).
    private var mergedLit: Bool { GlassLab.solidSurfaces && !split && (shuffle || repeatMode != .all) }

    var body: some View {
        let width = split ? splitWidth : size
        let segment = (splitWidth - 2) / 2
        ZStack {
            if split {
                HStack(spacing: 2) {
                    half(lit: shuffle, leading: true, width: segment) {
                        glyph("shuffle", one: false, off: false)
                    }
                    .pointerHighlight()
                    .onTapGesture { tick(); onShuffle(!shuffle) }
                    .accessibilityElement()
                    .accessibilityLabel("Shuffle")
                    .accessibilityValue(shuffle ? String(localized: "On") : String(localized: "Off"))
                    .accessibilityAddTraits(.isButton)
                    half(lit: repeatMode != .all, leading: false, width: segment) {
                        glyph("repeat", one: repeatMode == .one, off: repeatMode == .off)
                    }
                    .pointerHighlight()
                    .onTapGesture { tick(); onRepeat(repeatMode.next) }
                    .accessibilityElement()
                    .accessibilityLabel("Repeat")
                    .accessibilityValue(repeatMode == .one ? "One" : repeatMode == .off ? String(localized: "Off") : "All")
                    .accessibilityAddTraits(.isButton)
                }
                .transition(.opacity.combined(with: .scale(scale: 0.8)))
            } else {
                let merged = PlayModeGlyph(shuffle: shuffle, repeatMode: repeatMode)
                glyph(merged.icon, one: merged.one, off: merged.off)
                    .foregroundStyle(mergedLit ? scheme.onPrimary : ink)
                    .frame(width: size, height: size)
                    .contentShape(.capsule)
                    .pointerHighlight()
                    .onTapGesture { onCycle() }
                    .accessibilityElement()
                    .accessibilityLabel("Play mode")
                    .accessibilityValue(modeDescription)
                    .accessibilityAddTraits(.isButton)
                    .accessibilityAction(named: "Split into shuffle and repeat") { setSplit(true) }
                    .transition(.opacity.combined(with: .scale(scale: 0.8)))
            }
        }
        .frame(width: width, height: size)
        .onLongPressGesture(minimumDuration: 0.4, perform: {
            if haptics { UIImpactFeedbackGenerator(style: .medium).impactOccurred() }
            setSplit(!split)
        }, onPressingChanged: { onPress($0) })
        .labGlass("transportSecondary", scheme: scheme, brand: brand,
                  auto: mergedLit ? scheme.primary : scheme.tertiaryContainer, in: Capsule())
        .animation(Yoin.spatial, value: split)
        .animation(Yoin.effects, value: shuffle)
        .animation(Yoin.effects, value: repeatMode)
        .task(id: split ? splitTouches &+ outsideTouches : -1) {
            guard split else { return }
            try? await Task.sleep(for: .seconds(Self.holdSeconds / max(LaunchConfig.animationSpeed, 0.05)))
            if !Task.isCancelled { setSplit(false) }
        }
    }

    private var modeDescription: String {
        let r = repeatMode == .one ? String(localized: "repeat one") : repeatMode == .off ? String(localized: "repeat off") : String(localized: "repeat all")
        return shuffle ? String(localized: "Shuffle, ") + r : r.prefix(1).uppercased() + r.dropFirst()
    }

    private func setSplit(_ on: Bool) {
        splitTouches = 0
        if let splitState { splitState.wrappedValue = on } else { ownSplit = on }
    }

    private func tick() {
        if haptics { UISelectionFeedbackGenerator().selectionChanged() }
        splitTouches += 1
    }

    /// One segment: outer corners round, inner ones nearly square (Android
    /// PlayModeInnerCornerRatio 0.18); lit, a solid primary inset.
    private func half<G: View>(lit: Bool, leading: Bool, width: CGFloat, @ViewBuilder _ glyph: () -> G) -> some View {
        let outer = size / 2, inner = size * 0.18
        let shape = UnevenRoundedRectangle(topLeadingRadius: leading ? outer : inner,
                                           bottomLeadingRadius: leading ? outer : inner,
                                           bottomTrailingRadius: leading ? inner : outer,
                                           topTrailingRadius: leading ? inner : outer, style: .continuous)
        return glyph()
            .foregroundStyle(lit ? scheme.onPrimary : ink)
            .frame(width: width, height: size)
            .background { shape.fill(scheme.primary).padding(3).opacity(lit ? 1 : 0) }
            .contentShape(shape)
    }

    /// The mode's symbol: repeat one wears a small 1, repeat off is struck
    /// through (drawn in on the effects spring), on the shuffle symbol too
    /// (Android `PlayMode.toSymbol` + `repeatOffSlash`).
    private func glyph(_ icon: String, one: Bool, off: Bool) -> some View {
        YoinIcon(icon, size: 28)
            .overlay(alignment: .bottomTrailing) {
                if one {
                    Text("1").font(.gsf(YoinFont.rowSize(10, limit: 1.2), .bold)).offset(x: 4, y: 2)
                }
            }
            .repeatOffSlash(off, side: 28)
            .labContrast("transportSecondary")
    }
}

/// The cover's long-press: the song's sheet in the app; on the tip page's demo phone, the demo's own.
private struct CoverMenuHold: ViewModifier {
    var entry: PlaylistEntry
    var demo: NowPlayingDemo?

    func body(content: Content) -> some View {
        if let demo {
            content.onLongPressGesture(minimumDuration: 0.4) { demo.onCoverHold() }
        } else {
            // The right-click is taken inside CoverStageEffect's tap (it would focus the artwork from here).
            content.trackMenu(for: entry, context: .nowPlaying, secondaryClick: false)
        }
    }
}

/// A loading indicator that shows only once loading has taken a beat (Android's
/// lyrics wait the same before their indicator).
struct DelayedSpinner: View {
    var tint: Color
    @State private var shown = false
    /// Under this, a load reads as instant.
    static let delay: Duration = .milliseconds(400)

    var body: some View {
        ProgressView()
            .tint(tint)
            .opacity(shown ? 1 : 0)
            .animation(Yoin.effects, value: shown)
            .task {
                try? await Task.sleep(for: Self.delay)
                shown = true
            }
    }
}

// MARK: Two columns (Android WidePlayingContent, PR #163 v10 + PR #185)

extension NowPlayingView {
    /// Android EdgeDotBand, two-column focus only (see NowPlayingEdgeBand).
    var edgeBand: some View {
        let p = playback
        let pal = p.album.palette
        return NowPlayingEdgeBand(
            on: wide && stage == .focus && open,
            playing: p.isPlaying,
            cover: bandCover,
            lyrics: bandLyrics,
            // Wash bottom / top / left / right, the dots' hues round the window.
            palette: [pal.a, pal.b, pal.c, scheme.primary],
            primary: scheme.primary,
            dark: colorScheme == .dark,
            lineTick: bandLineTick,
            songKey: String(describing: p.track.id)
        )
    }

    /// iPad Full in a Wide window (option A, owner 2026-11-27; DualPaneBudget): a full-width top bar with the
    /// page's tabs over the right column, then the content, at most 1220 wide and centred. LEFT the cover with
    /// the rating column at its right, the title and the transport right under them, the block centred in the
    /// height; RIGHT the always-expanded page (Lyrics / About / Note), its lyrics larger at a reading measure,
    /// with only its own tools at the foot. Focus (a tap on the cover): the rating retreats, the cover grows
    /// (DualPaneBudget's focus pose), the top bar, tabs and tools step away (the bar stays when it carries the
    /// title); after FocusIdleMs without a touch the transport's buttons and times step away too.
    func wideContent(size: CGSize, top: CGFloat, bottomInset: CGFloat) -> some View {
        let p = playback
        let F = DualPaneBudget.self
        let budget = wideBudget(size: size, bottomInset: bottomInset)
        let focusOffered = budget.focusOffered
        let inFocus = stage == .focus && focusOffered
        // Focus v15 draws its own cover: the app keeps its resting columns (Android: the title stays bottom-left,
        // the lyric column where it was), and only the stage moves
        let pose = inFocus && !inkFocus ? (budget.focus ?? budget.rest) : budget.rest
        let titleInBar = budget.titleForm == .topBar
        // Focus without lyrics: the type keeps to its column beside the big cover (FocusSoloLayout)
        let inkSlot = inkFocus ? min(pose.slot, focusInk.soloColumnWidth ?? pose.slot) : pose.slot
        // A short window keeps its bar in focus: it carries the title.
        let barAway = inFocus && !titleInBar
        let atEase = inFocus && focusIdle
        let page = NowPlayingDetailPage(rawValue: shownTab) ?? .lyrics
        let rowHeight = budget.rowHeight
        let accessory = wideAccessoryHeight(page: page, inFocus: inFocus)
        let pagerH = max(0, rowHeight - Self.wideInnerGap - accessory)
        // The right column's leading edge in the page (the tabs in the top bar line up with its text).
        let rightX = F.framePadding + budget.contentInset + pose.leftColumn + F.columnGap
        // The spine's facts on one line under the title (Android #486), where the rest pose leaves its room.
        let ticker = tickerFacts(p)
        let tickerOn = !ticker.items.isEmpty
            && SpineTicker.fits(rowHeight: rowHeight, block: budget.rest.block, titleInBar: titleInBar)
        return VStack(alignment: .leading, spacing: 0) {
            ZStack {
                // Focus v15: the bar leaves the tree once it has faded (its glass keys left a faint ghost on the pool
                // at opacity 0)
                if !(inkFocus && !titleInBar) {
                    wideTopBar(p, titleInBar: titleInBar, fromWidth: max(0, rightX - F.framePadding - 56))
                        // The bar fades (as on Android): its AirPlay picker is a UIKit view, which a shader can't draw.
                        .modifier(FocusRetreat(away: barAway, lift: !reduceMotion, dots: false))
                        // The page's tabs: in the bar, over the right column's text (option A).
                        .overlay(alignment: .leading) {
                            tabs
                                .padding(.leading, rightX - F.framePadding + Self.widePageInset)
                                .modifier(FocusRetreat(away: inFocus, lift: !reduceMotion))
                        }
                        .transition(.opacity)
                }
            }
                .frame(height: F.topBarHeight)
                .npFade(open, contentFade)
            Spacer().frame(height: budget.barGap)
            HStack(alignment: .top, spacing: 0) {
                // LEFT — passive: cover + rating column, the title and the transport under them, centred.
                VStack(alignment: .leading, spacing: 0) {
                    coverRow(pose.cover, retreat: inFocus, dock: nil,
                             tappable: focusOffered || stage == .focus, dissolve: !reduceMotion) {
                        coverTapped(focusOffered: focusOffered)
                    }
                    // Focus v15: the stage draws the cover top-left with About under it; the title and the
                    // transport keep the left column's foot (Android: the title stays bottom-left).
                    .frame(width: pose.slot, height: inkFocus ? 0 : pose.cover, alignment: .topLeading)
                    .onGeometryChange(for: CGPoint.self) { proxy in
                        // The cover's centre (its square sits at the slot's top-left).
                        let f = proxy.frame(in: npSpace)
                        return CGPoint(x: f.minX + pose.cover / 2, y: f.minY + pose.cover / 2)
                    } action: { pt in
                        bandBox.cover = pt
                        if inFocus && npMorph?.inFlight != true && npMorph?.mounted != false,
                           abs(pt.x - bandCover.x) > 0.5 || abs(pt.y - bandCover.y) > 0.5 {
                            bandCover = pt
                        }
                    }
                    .zIndex(1)
                    // The title right under the cover (option A: no more sinking to the window's foot).
                    if !titleInBar {
                        Spacer().frame(height: pose.coverToTitle)
                        wideTitle(p, twoLines: budget.titleForm == .twoLines)
                            .frame(width: inkSlot, alignment: .topLeading)
                            .frame(width: pose.slot, alignment: .topLeading)
                            .onGeometryChange(for: CGPoint.self) { $0.frame(in: npSpace).origin } action: {
                                focusInk.titleTop = $0.y
                                focusInk.titleLeft = $0.x
                            }
                            .npFade(open, contentFade)
                    }
                    if tickerOn {
                        // A tap opens About in the right column; focus folds it away (Android: the shelf retreats).
                        NowPlayingSpineTickerView(items: ticker.items, songKey: ticker.key, ink: scheme.onSurfaceVariant) {
                            settlePager(on: NowPlayingDetailPage.about.rawValue)
                        }
                        .frame(width: pose.slot, height: inFocus ? 0 : SpineTicker.height, alignment: .leading)
                        .modifier(FocusRetreat(away: inFocus && !inkFocus, lift: !reduceMotion))
                        // Focus v15: the ticker steps away with the chrome, on the stage's clock.
                        .animation(inkMotion(.chrome)) { $0.opacity(inkFocus ? 0 : 1) }
                        .allowsHitTesting(!inFocus)
                        .accessibilityHidden(inFocus)
                        .npFade(open, contentFade)
                        // The server's facts, without asking Gemini (as the spine reads them).
                        .task(id: engineTrack.map(NowPlayingData.key)) {
                            guard let t = engineTrack else { return }
                            await data.loadServerFacts(t, client: model.session.client)
                        }
                    }
                    // Focus v15 at ease: the whole transport steps away, the wave too, and gives back its height so
                    // the title settles bottom-left (Android hides the transport in Focus)
                    let inkAway = inkFocus && atEase
                    Spacer().frame(height: inkAway ? 0 : pose.titleToTransport)
                    // Two columns: the time labels on the wave's two sides, at every width.
                    transport(p, atEase: atEase, labelsBeside: NPChrome.timeLabelsBeside(twoColumns: true))
                        .frame(width: inkSlot)
                        .frame(width: pose.slot, alignment: .leading)
                        .opacity(inkAway ? 0 : 1)
                        .frame(height: inkAway ? 0 : nil, alignment: .top)
                        .allowsHitTesting(!inkAway)
                        // At ease, the first tap on the hidden buttons only
                        // brings them back (Android lyricToolsInPlaceWakeGuard).
                        .overlay {
                            if atEase {
                                Color.clear.contentShape(.rect)
                                    .onTapGesture { wakeLyricTools() }
                                    .accessibilityHidden(true)
                            }
                        }
                        .npFade(open, contentFade)
                }
                // The block (its own height: a one-line title closes up) centred in the left column and the row;
                // under Focus v15, at the row's foot.
                .frame(width: pose.slot, alignment: .topLeading)
                .frame(width: pose.leftColumn, height: rowHeight, alignment: inkFocus ? .bottom : .center)
                Spacer().frame(width: F.columnGap)
                // RIGHT — the expanded page (its tabs are in the bar): the pager, the tools.
                VStack(alignment: .leading, spacing: 0) {
                    detailPager { pg in
                        expandedPage(p, page: pg, height: pagerH, wideType: budget.lyric)
                            // A reading measure: long lines on a 13" screen were hard to follow.
                            .frame(maxWidth: F.lyricMeasure, alignment: .leading)
                            .padding(.horizontal, Self.widePageInset)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .frame(height: pagerH, alignment: .top)
                    // Focus v15: the list hands over to the ink lines.
                    .animation(inkMotion(.list)) { $0.opacity(inkHidesList ? 0 : 1) }
                    .accessibilityHidden(inkHidesList)
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: npSpace) } action: { f in
                        // the ink lyrics' column, from the settled layout only (Android round 7d: a column moving
                        // with the transition re-laid the lines all through it)
                        let p = focusInk.stageProgress
                        guard p <= 0 || p >= 1 else { return }
                        focusInk.lyricsTop = f.minY
                        focusInk.lyricsBottom = f.maxY
                        focusInk.controlsTop = f.maxY
                        // the ink lines take Android's tablet-landscape column (from half the width, clear of the cover's dissolve), not iOS's
                        // right column, which starts further right behind the rating column
                        let pageLeft = f.minX - rightX
                        let inkLeft = (size.width * 0.5).rounded()
                        focusInk.lyricTypeColumn = nil
                        focusInk.lyricColumn = (pageLeft + inkLeft, min(F.lyricMeasure, size.width - inkLeft - 96))
                    }
                    .onGeometryChange(for: CGPoint.self) { proxy in
                        let f = proxy.frame(in: npSpace)
                        return CGPoint(x: f.midX, y: f.midY)
                    } action: { pt in
                        bandBox.lyrics = pt
                        if inFocus && npMorph?.inFlight != true && npMorph?.mounted != false {
                            let prev = bandLyrics
                            if prev == nil || abs(pt.x - prev!.x) > 0.5 || abs(pt.y - prev!.y) > 0.5 {
                                bandLyrics = pt
                            }
                        }
                    }
                    .glowAnchor(.lyrics, glow)
                    .clipped()
                    // The page fades at its sides instead of a hard cut while it swipes.
                    .mask(HStack(spacing: 0) {
                        LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing)
                            .frame(width: lyricsSelecting ? 0 : Self.widePageInset)
                        Color.black
                        LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing)
                            .frame(width: lyricsSelecting ? 0 : Self.widePageInset)
                    })
                    .contentShape(.rect)
                    // Focus holds the Lyrics page (its tabs have stepped away).
                    .gesture(pagerPan(enabled: !inFocus && !lyricsSelecting && !composing && !asking))
                    Spacer().frame(height: Self.wideInnerGap)
                    accessorySlot(page: page, expanded: true, rowWidth: pose.rightColumn - Self.widePageInset * 2)
                        .offset(x: -(pagerPosition - CGFloat(shownTab)) * pagerStride)
                        .padding(.horizontal, Self.widePageInset)
                        .frame(height: accessory, alignment: .bottomLeading)
                        // A fade, not the dots: the slot is all Liquid Glass (lyric keys, Ask Gemini, the write bar),
                        // which a shader can't draw. Under DotDissolve's `colorEffect` (there even at rest) the glass
                        // was drawn outside the effect's layer, so the opacity and transitions inside it never reached
                        // it: idle keys stayed over the last lyric line, and switching to About left them beside Ask
                        // Gemini.
                        .modifier(FocusRetreat(away: inFocus, lift: !reduceMotion, dots: false))
                        .overlay(alignment: .bottom) {
                            // Faded tools: the first tap where they stood only brings them back.
                            if LyricToolsIdleRules.wakeGuardUp(hidden: lyricToolsHidden) && !inFocus {
                                Color.clear
                                    .frame(height: F.accessoryHeight)
                                    .contentShape(.rect)
                                    .onTapGesture { wakeLyricTools() }
                                    .accessibilityHidden(true)
                            }
                        }
                }
                .frame(width: pose.rightColumn, alignment: .topLeading)
                .frame(height: rowHeight, alignment: .top)
                .npFade(open, contentFade)
            }
            .padding(.horizontal, budget.contentInset)
        }
        .padding(.horizontal, F.framePadding)
        .padding(.top, budget.frameTop)
        .padding(.bottom, budget.frameBottom)
        .frame(width: size.width, height: size.height, alignment: .top)
        .onChange(of: focusOffered && demo == nil, initial: true) { _, on in
            focusInk.eligible = on
            focusInk.twoColumn = true
            // (the transport sits beside the lyrics here, not over them)
            focusInk.controlsRect = nil
        }
        .onChange(of: titleInBar, initial: true) { _, on in if on { focusInk.titleGone() } }
        .onChange(of: (budget.focus ?? budget.rest).cover, initial: true) { _, c in focusInk.focusCoverSize = c }
    }

    /// The spine's facts for the two columns' ticker (`SpineTicker.items`: the spine's, less its album · artist ·
    /// title fallback) and the song they belong to.
    private func tickerFacts(_ p: PlaybackSnapshot) -> (items: [SpineItem], key: String) {
        if let t = engineTrack {
            let items = NowPlayingSpine.items(entries: SongAboutLoader.shared.store.entries(AboutSong(t).key),
                                              facts: data.spineFacts(t), album: t.album, artist: t.artist,
                                              title: t.title, labels: .localized, credits: data.lyricCredits(t))
            return (SpineTicker.items(items), NowPlayingData.key(t))
        }
        var entries: [SongAboutStore.Entry] = []
        #if DEBUG
        entries = SongAboutDemo.rows() ?? []
        #endif
        let items = NowPlayingSpine.items(entries: entries, facts: nil, album: p.album.title,
                                          artist: p.track.artist ?? p.album.artist, title: p.track.title,
                                          labels: .localized)
        return (SpineTicker.items(items), "\(p.album.title)\u{0}\(p.track.title)")
    }

    /// The two-column budget for this page size (see `wideContent`).
    func wideBudget(size: CGSize, bottomInset: CGFloat) -> DualPaneBudget.Result {
        let F = DualPaneBudget.self
        let metrics = F.metrics(controlSize: Tokens.np.CONTROL_SIZE.cg, rowGap: Tokens.np.CONTROL_ROW_GAP.cg,
                                labelLine: Tokens.type.labelLarge.lineHeight.cg,
                                artistLine: Tokens.type.titleMedium.lineHeight.cg,
                                titleLine: Tokens.type.headlineMedium.lineHeight.cg, navBottom: bottomInset)
        // The page sits between the system insets; Android's content height
        // runs from under the status bar to the window's foot.
        // Two columns keep the time labels beside the wave at every width (no narrow re-measure).
        return F.resolve(rowWidth: size.width - F.framePadding * 2,
                         contentHeight: size.height + bottomInset, metrics: metrics)
    }

    /// The right column's x and width in the page (rest or focus pose).
    func wideRightColumn(size: CGSize, bottomInset: CGFloat) -> (x: CGFloat, width: CGFloat) {
        let F = DualPaneBudget.self
        let budget = wideBudget(size: size, bottomInset: bottomInset)
        let pose = stage == .focus && !inkFocus ? (budget.focus ?? budget.rest) : budget.rest
        let x = F.framePadding + budget.contentInset + pose.leftColumn + F.columnGap
        return (x, pose.rightColumn)
    }

    /// The lyric page's inset (Android: the pager pads its pages by 24 and
    /// fades its edges over the same 24; the tabs line up with the text).
    static let widePageInset: CGFloat = 24
    /// Android: 12 between the tabs and the pager, and over the tools.
    static let wideInnerGap: CGFloat = 12

    /// Android bottomAccessoryTargetHeight: the tools / Ask bar / write bar
    /// (68); focus and idle tools fold the Lyrics slot so the lyrics grow.
    private func wideAccessoryHeight(page: NowPlayingDetailPage, inFocus: Bool) -> CGFloat {
        switch page {
        case .lyrics:
            if inFocus || lyricToolsIdle || engineTrack == nil { return 0 }
            return DualPaneBudget.accessoryHeight
        case .about:
            return DualPaneBudget.accessoryHeight
        case .note:
            return NowPlayingExpanded.writeBar + NowPlayingExpanded.writeBarGap
        }
    }

    /// Android WideTopBar: ⌄, then "PLAYING FROM <kind> <name>" on one line
    /// (with "Title - Artist" under it when the title folded into the bar),
    /// and at the row's end the queue / devices / write icons next to the
    /// panel toggle.
    /// [fromWidth]: what "Playing from" may take, so it never runs under the tabs over the right column.
    private func wideTopBar(_ p: PlaybackSnapshot, titleInBar: Bool, fromWidth: CGFloat) -> some View {
        HStack(spacing: 4) {
            Button { wideBack() } label: {
                YoinIcon("chevron_down", size: Tokens.np.CHEVRON_GLYPH.cg)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .labContrast("transportSecondary")
                    .frame(width: 44, height: 44)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            // Solid surfaces: Android's StageTopBar, the glyph alone.
            .unlessSolid { $0.labGlass("transportSecondary", scheme: scheme, brand: brand,
                                       auto: scheme.surfaceContainerHighest, in: Circle()) }
            .frame(width: 48, height: 48)
            .accessibilityLabel(stage == .focus ? String(localized: "Back") : String(localized: "Collapse Now Playing"))
            let from = playingFrom
            VStack(alignment: .leading, spacing: 0) {
                if let temporary {
                    TemporaryBadge(temporary: temporary, scheme: scheme)
                } else {
                routeLink(from.route, label: from.hint) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        if let kind = from.kind {
                            Text(kind)
                                .yoinRole(Tokens.type.labelSmall, limit: Self.fromTextLimit)
                                .foregroundStyle(scheme.onSurfaceVariant.opacity(0.55))
                                .fixedSize()
                        }
                        // The album / playlist / artist scrolls rather than ending in "…" (YOI-71).
                        MarqueeText.card(from.name, role: Tokens.type.labelMedium, color: scheme.onSurface, limit: Self.fromTextLimit)
                    }
                    .lineLimit(1)
                    .padding(.vertical, 2)
                    .padding(.horizontal, 4)
                }
                }
                if titleInBar {
                    MarqueeText.card("\(p.track.title) - \(p.album.artist)", role: Tokens.type.labelMedium,
                                     color: scheme.onSurface, limit: Self.fromTextLimit)
                        .padding(.leading, 4)
                }
            }
            .frame(maxWidth: fromWidth, alignment: .leading)
            Spacer(minLength: 8)
            wideActionIcons
            if model.padPanelFits {
                Spacer().frame(width: 8)
                panelToggle(fullscreen: true)
            }
        }
    }

    /// Android TopBarActionIcons: 40 pt icon buttons, 4 apart.
    private var wideActionIcons: some View {
        HStack(spacing: 4) {
            wideIcon("queue", label: String(localized: "Queue")) { model.queueSheetOpen = true }
                .yoinDropTarget(in: Circle(), ink: scheme.onSurfaceVariant) { YoinDrag.queue($0, model: model) }
                .anchoredPopover(isPresented: model.queueSheetOpen && popoverHost == .topBar, enabled: true,
                                 onDismiss: { model.queueSheetOpen = false }) { queuePopover }
            wideIcon("devices", label: spotifySong ? SpotifyPlayingDevice.shared.name ?? String(localized: "Devices")
                                                   : String(localized: "Devices")) {
                if spotifySong { spotifyDevicesOpen = true } else { airPlay.present() }
            }
            // The system route picker, invisible, over the icon (as on the Devices pill).
            .overlay {
                if !spotifySong {
                    AirPlayRoutePicker(trigger: airPlay)
                        .frame(width: 40, height: 40)
                        .clipShape(.circle)
                        .contentShape(.circle)
                }
            }
            .anchoredPopover(isPresented: spotifyDevicesOpen && popoverHost == .topBar, enabled: true,
                             onDismiss: { spotifyDevicesOpen = false }) { devicesPopover }
            wideIcon("note", label: String(localized: "np.pill.write", defaultValue: "Write")) { startWriting() }
        }
    }

    private func wideIcon(_ icon: String, label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            YoinIcon(icon, size: 24)
                .foregroundStyle(scheme.onSurfaceVariant)
                .frame(width: 40, height: 40)
                .contentShape(.circle)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(label)
    }

    /// Android: the bar's ⌄ steps out of focus first, else closes the player.
    private func wideBack() {
        if stage == .focus {
            withAnimation(stageMotion(to: .expanded)) { stage = .expanded }
            return
        }
        if asking {
            askFieldFocused = false
            withAnimation(Yoin.stageSettle) { about.askCollapse() }
        }
        if editingNoteId != nil { endEditing() }
        composerFocused = false
        if draft.isEmpty { composing = false }
        collapse()
    }

    /// Android's two-column identity: the artist (titleMedium) with the
    /// format tag, then the title (headlineMedium) on two lines, or one when
    /// the window is short.
    private func wideTitle(_ p: PlaybackSnapshot, twoLines: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                routeLink(artistRoute(p), label: String(localized: "Go to artist")) {
                    artistLine(p, font: .gsf(Tokens.type.titleMedium.size.cg, Font.Weight(gsf: Tokens.type.titleMedium.weight)),
                               role: Tokens.type.titleMedium)
                        .animation(Self.heroStretchSpring) {
                            $0.scaleEffect(x: artistStretch(p), y: 1, anchor: .leading)
                        }
                }
                .layoutPriority(1)
                if let tags = model.player.currentTrack?.formatTags, !tags.isEmpty {
                    FocusInkPair(inked: inkOnControls) {
                        FormatTagRow(tags: tags, container: inkScheme.secondaryContainer,
                                     content: inkScheme.onSecondaryContainer, accent: spatialTag,
                                     accentContainer: inkScheme.primaryContainer, accentContent: inkScheme.onPrimaryContainer)
                    }
                        .transition(.opacity)
                }
            }
            .lineLimit(1)
            .focusInkReport { focusInk.artistInk = $0 }
            .animation(Yoin.effects, value: model.player.currentTrack?.formatTags)
            .animation(Yoin.effects, value: spatialTag)
            routeLink(albumRoute(p), label: String(localized: "Go to album")) {
                let titleScript = YoinCJKScript.detect(forLines: [p.track.title, p.track.artist ?? ""])
                let size = Tokens.type.headlineMedium.size.cg
                Group {
                    if twoLines {
                        // Two lines: the E rides inline after the last word (Apple Music's way).
                        (Text(p.track.title)
                            + (p.track.isExplicit ? ExplicitBadgeText.text(fontSize: size, hero: true,
                                                                           color: inkScheme.onSurfaceVariant) : Text("")))
                            .font(.gsf(size, script: titleScript, display: true))
                            .lineSpacing(YoinType.lineSpacing(Tokens.type.headlineMedium))
                            .foregroundStyle(inkScheme.onSurface)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)
                            .accessibilityLabel(p.track.isExplicit
                                ? Text(verbatim: p.track.title) + Text(verbatim: ", ") + Text("Explicit")
                                : Text(verbatim: p.track.title))
                    } else {
                        ExplicitTitle(text: p.track.title, explicit: p.track.isExplicit, fontSize: size, hero: true,
                                      color: inkScheme.onSurfaceVariant) {
                            MarqueeText(text: p.track.title, font: .gsf(size, script: titleScript, display: true),
                                        color: inkScheme.onSurface, initialDelay: 1.5, repeatDelay: 2, edgeFade: 28)
                        }
                    }
                }
                .focusInkReport { focusInk.titleInk = $0 }
                .animation(Self.heroStretchSpring) {
                    $0.scaleEffect(x: titleStretch(p), y: 1, anchor: .leading)
                }
            }
        }
        .animation(inkMotion(.tones), value: inkOnControls)
        .geometryGroup()
    }

}

/// Android focusRetreat + dotDissolve: what steps away in two-column focus
/// lifts a little (10) and breaks up into fine dots as it goes, and stops
/// taking taps; the top bar only fades, as on Android. Reduce Motion: a plain fade. (Two columns only: the iPhone's
/// focus has no dots, owner 2026-11-13.)
private struct FocusRetreat: ViewModifier {
    var away: Bool
    var lift: Bool
    /// Off for content holding a UIKit view (a shader draws those as a placeholder).
    var dots = true

    func body(content: Content) -> some View {
        content
            .modifier(FocusDissolve(progress: away ? 1 : 0, dots: lift && dots))
            .offset(y: away && lift ? -10 : 0)
            .allowsHitTesting(!away)
            .accessibilityHidden(away)
    }
}

/// The retreat's progress on the stage's spring: dots (DotDissolve), or a
/// fade under Reduce Motion.
nonisolated private struct FocusDissolve: ViewModifier, Animatable {
    var progress: CGFloat
    var dots: Bool

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    @MainActor func body(content: Content) -> some View {
        let p = min(1, max(0, progress))
        // `dots` is fixed per call site (and by Reduce Motion), so the branch never flips mid-retreat.
        if dots {
            content.dotDissolve(p)
        } else {
            content.opacity(1 - p)
        }
    }
}

/// Cuts a column at its sides only (its top and foot stay open for shadows
/// and the cover's flight). When `enabled == false` (iPhone single-column, where
/// sides never need clipping), skips the full-screen `.mask` offscreen pass entirely.
/// When `enabled == true` (iPad enlarged column), widens the mask past the window
/// rather than branching on `leading` / `trailing` so structural identity stays intact.
struct SideClip: ViewModifier {
    var enabled: Bool = true
    var leading: Bool
    var trailing: Bool
    var reach: CGFloat

    var leadingPadding: CGFloat { leading ? 0 : -reach }
    var trailingPadding: CGFloat { trailing ? 0 : -reach }

    func body(content: Content) -> some View {
        if enabled {
            content.mask {
                Rectangle()
                    .padding(.vertical, -reach)
                    .padding(.leading, leadingPadding)
                    .padding(.trailing, trailingPadding)
            }
        } else {
            content
        }
    }
}

/// Isolated observer for `npMorph?.mounted`, `warming`, `inFlight`, `focusEntryReady`, `closing`,
/// and `focusInk.drives` so open/close/settle and cold Focus readiness flips never rebuild `NowPlayingView.appBody`.
private struct NowPlayingMorphLifecycleHost: View {
    @Environment(\.npMorph) private var npMorph
    var demo: Bool
    var focusInk: FocusInkHost
    @Binding var neighboursWarm: Bool
    @Binding var focusInkReady: Bool
    @Binding var pendingFocusEntry: Bool
    @Binding var waitingForFocusInk: Bool
    var onMountedChanged: (Bool) -> Void
    var onPendingFocusReady: () -> Void
    var onFocusInkReady: () -> Void

    var body: some View {
        let mounted = npMorph?.mounted
        let settled = npMorph == nil || (mounted == true && npMorph?.warming != true && npMorph?.inFlight != true)
        Color.clear
            .onChange(of: mounted) { _, now in
                if let now { onMountedChanged(now) }
            }
            .onChange(of: npMorph?.focusEntryReady) { _, ready in
                guard pendingFocusEntry else { return }
                if npMorph?.closing == true || npMorph?.mounted == false {
                    pendingFocusEntry = false
                    return
                }
                if ready == true {
                    pendingFocusEntry = false
                    onPendingFocusReady()
                }
            }
            .onChange(of: npMorph?.inFlight) { _, inFlight in
                guard pendingFocusEntry else { return }
                if npMorph?.closing == true || npMorph?.mounted == false {
                    pendingFocusEntry = false
                    return
                }
                if inFlight != true {
                    pendingFocusEntry = false
                    onPendingFocusReady()
                }
            }
            .onChange(of: focusInk.drives) { _, drives in
                guard waitingForFocusInk, drives else { return }
                if npMorph?.closing == true || npMorph?.mounted == false {
                    waitingForFocusInk = false
                    return
                }
                waitingForFocusInk = false
                onFocusInkReady()
            }
            .onChange(of: npMorph?.closing) { _, closing in
                if closing == true {
                    pendingFocusEntry = false
                    waitingForFocusInk = false
                }
            }
            .task(id: waitingForFocusInk) {
                guard waitingForFocusInk else { return }
                if focusInk.drives {
                    waitingForFocusInk = false
                    if npMorph?.closing != true && npMorph?.mounted != false { onFocusInkReady() }
                    return
                }
                // Safety cap so a missing cover or ineligible renderer never drops the user's Focus tap.
                try? await Task.sleep(for: .milliseconds(400))
                guard !Task.isCancelled, waitingForFocusInk else { return }
                waitingForFocusInk = false
                if npMorph?.closing != true && npMorph?.mounted != false { onFocusInkReady() }
            }
            .task(id: settled) {
                // Idle post-settle prewarm: mount `FocusInkStageView` at 650 ms (well after open
                // settles so `nptap` open/close pays zero extra cost) and `AirPlayRoutePicker` at 800 ms.
                // `About`/`Note` still mount strictly on demand.
                guard settled else { return }
                if !demo && !focusInkReady {
                    try? await Task.sleep(for: .milliseconds(650))
                    guard !Task.isCancelled else { return }
                    focusInkReady = true
                    if !neighboursWarm {
                        try? await Task.sleep(for: .milliseconds(150))
                        guard !Task.isCancelled else { return }
                        neighboursWarm = true
                    }
                } else if !neighboursWarm {
                    try? await Task.sleep(for: .milliseconds(800))
                    guard !Task.isCancelled else { return }
                    neighboursWarm = true
                }
            }
    }
}

/// Fades secondary Now Playing chrome (top bar, lyrics window, bottom pills) out during the fast
/// pill ⇄ page flight and smoothly back in as the card nears landing (`chromeReady` at `progress >= 0.72`),
/// without rebuilding `NowPlayingView.body` (51 / YOI-181 / YOI-187: lighter flight, identical settled look).
/// Always visible under Reduce Motion, VoiceOver, and iPad panel ⇄ full (`fromPanel`), and keeps
/// `opacity >= 0.011` while hidden so mid-flight taps still hit buttons.
private struct MorphFlightChromeFade: ViewModifier {
    @Environment(\.npMorph) private var npMorph
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        let hide = npMorph != nil
            && npMorph?.fromPanel != true
            && !reduceMotion
            && !UIAccessibility.isVoiceOverRunning
            && (npMorph?.mounted == false || npMorph?.chromeReady == false)
        content
            .opacity(hide ? 0.011 : 1)
            .animation(hide ? .easeOut(duration: 0.08) : .easeOut(duration: 0.16), value: hide)
    }
}

/// Applies the lyric fade `.mask` once the card arrives (`glassReady`) so the fast pill ⇄ page flight
/// pays zero offscreen mask passes for the lyrics window.
private struct LyricWindowFlightMask: ViewModifier {
    @Environment(\.npMorph) private var npMorph
    var clear: CGFloat
    var under: CGFloat
    var total: CGFloat
    var fadeTop: Bool
    var underStrength: Double

    func body(content: Content) -> some View {
        let active = npMorph == nil || npMorph?.fromPanel == true
            || (npMorph?.mounted == true && npMorph?.chromeReady == true)
        if active {
            content.mask {
                if under <= 0 {
                    NowPlayingAboutView.fade(top: fadeTop ? 16 : 0, bottom: 64)
                } else {
                    LinearGradient(stops: [
                        .init(color: fadeTop ? .clear : .black, location: 0),
                        .init(color: .black, location: fadeTop ? min(0.12, 16 / total) : 0),
                        .init(color: .black, location: max(0, clear - 24) / total),
                        .init(color: .black.opacity(min(1, underStrength / 0.7)), location: clear / total),
                        .init(color: .black.opacity(underStrength), location: (clear + 56) / total),
                        .init(color: .clear, location: (clear + 100) / total),
                    ], startPoint: .top, endPoint: .bottom)
                }
            }
        } else {
            content
        }
    }
}

/// Isolated host for `FocusInkStageView` that observes `npMorph?.mounted` locally so pausing/resuming
/// the Metal view on close/reopen never invalidates `NowPlayingView.page`.
private struct FocusInkStageHost: View {
    @Environment(\.npMorph) private var npMorph
    var host: FocusInkHost
    var ready: Bool
    var reduceMotion: Bool

    var body: some View {
        if ready, FocusInkStageView.sharedRenderer != nil {
            FocusInkStageView(host: host, reduceMotion: reduceMotion, active: npMorph?.mounted != false)
        }
    }
}

/// Now Playing's Queue pill as a drop target: the songs dropped on it join the queue (YoinDrag).
private struct QueueDropLayer: ViewModifier {
    var enabled: Bool
    var shape: AnyShape
    var ink: Color
    var model: AppModel

    func body(content: Content) -> some View {
        if enabled {
            content.yoinDropTarget(in: shape, ink: ink) { YoinDrag.queue($0, model: model) }
        } else {
            content
        }
    }
}

/// F7 (Android FocusEntryGate): decides whether a Focus entry request should run now
/// (already settled or visually landed with `focusEntryReady == true`), wait until the
/// opening morph reaches `focusReadyProgress` / settles, or be dropped because Now Playing
/// is already closing.
enum FocusEntryGate: Sendable {
    enum Decision: Equatable, Sendable {
        case enterNow
        case deferUntilSettled
        case drop
    }

    static func evaluate(inFlight: Bool, closing: Bool, focusEntryReady: Bool = false) -> Decision {
        if closing { return .drop }
        if !inFlight || focusEntryReady { return .enterNow }
        return .deferUntilSettled
    }
}

/// Android's `widthIn(max =)`: the child at its own width up to [cap], cut (an ellipsis for text) past it.
/// A `frame(maxWidth:)` takes the whole cap whenever more is offered; this reports the child's width.
struct CappedWidth: Layout {
    var cap: CGFloat

    /// The width offered to the child: the parent's offer, never more than the cap (the cap when the
    /// parent asks for an ideal size).
    static func offer(_ proposed: CGFloat?, cap: CGFloat) -> CGFloat {
        min(proposed ?? cap, cap)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        let size = child.sizeThatFits(ProposedViewSize(width: Self.offer(proposal.width, cap: cap), height: proposal.height))
        return CGSize(width: min(size.width, cap), height: size.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(width: bounds.width, height: bounds.height))
    }

    /// The child's baselines, so the row's first-text-baseline alignment still reaches the name.
    func explicitAlignment(of guide: VerticalAlignment, in bounds: CGRect, proposal: ProposedViewSize,
                           subviews: Subviews, cache: inout ()) -> CGFloat? {
        guard let child = subviews.first else { return nil }
        return bounds.minY + child.dimensions(in: ProposedViewSize(width: bounds.width, height: bounds.height))[guide]
    }
}
