import SwiftUI
import UIKit
import UniformTypeIdentifiers

/*
 * The Inbox's add panel (Android InboxAddPanel.kt, Inbox v3), grown out of its button: 照片 and 拍照, 音频 and 听歌识曲,
 * and the field for a link or some words. What each comes to shows in the same panel; nothing is added until it is said,
 * and what was added flies to its place in the Inbox.
 */

/// Library's floating button (Android LibraryAddButton): the Inbox's +, and over the playlists 新建. One button, so
/// turning from one to the other never blinks it.
struct LibraryAddButton: View {
    var inbox: Bool
    var playlists: Bool
    /// Something of the page's lies over its corner.
    var covered = false
    var scheme: CoverScheme
    var onCreate: (String) -> Void
    @State private var naming = NewPlaylistModel()
    @Bindable private var add = InboxAddModel.shared

    var body: some View {
        AddPanelButton(open: inbox ? add.open : playlists && naming.open,
                       label: inbox ? InboxAddCopy.button : String(localized: "New playlist"),
                       scheme: scheme, hidden: covered || (!inbox && !playlists),
                       onClick: { if inbox { add.open() } else { naming.start() } }) { state in
            inbox ? AnyView(InboxAddPanel(state: state, model: add))
                : AnyView(NewPlaylistPanel(state: state, model: naming, onCreate: onCreate))
        }
        .inboxPhotoPicker(isPresented: $add.pickingPhotos) { add.takePictures($0) }
        .background {
            // Its own view: two system pickers on one don't both open.
            Color.clear.fileImporter(isPresented: $add.pickingAudio, allowedContentTypes: [.audio]) { result in
                switch result {
                case .success(let url): add.keepAudioFile(url)
                case .failure: add.audioPickFailed()
                }
            }
        }
        // Its page is gone, and the panel with it.
        .onDisappear {
            naming.open = false
            add.gone()
        }
        .onChange(of: inbox) { _, inbox in if !inbox { add.close() } }
    }
}

struct InboxAddPanel: View {
    var state: AddPanelState
    @Bindable var model: InboxAddModel

    @Environment(\.addColors) private var colors
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.dynamicTypeSize) private var typeSize
    @FocusState private var focused: Bool
    @State private var finder = InboxFinderState()
    @State private var visuals = InboxListenVisuals()
    /// The photo rests this long before the panel makes room for what is being looked for on it.
    @State private var alone = true
    private static let shotAlone: Duration = .milliseconds(560)
    /// The problem's words, kept while they go, and how high they are.
    @State private var said = ""
    @State private var saidHeight: CGFloat = 20
    /// Its two halves stay as they were while the bar draws back together.
    @State private var lastSplit: Halves?
    @State private var flight: InboxPanelFlight?
    @State private var path: InboxFlightPath?
    @State private var flew = false
    @ScaledMetric(relativeTo: .body) private var wordsWide: CGFloat = 320
    private var rowHeight = AddRowHeight()

    init(state: AddPanelState, model: InboxAddModel) {
        self.state = state
        self.model = model
    }

    private struct Halves {
        var first: AddAction
        var second: AddAction?
    }

    private var stage: AddStage {
        switch model.mode {
        case .pick: .menu
        case .camera: .camera
        case .shot: model.shot?.page == true ? .print : .shot
        case .picture, .barcode: model.shot != nil ? .shot : .rows
        case .recognize: .listen
        case .link, .text, .file: .rows
        case .textList: .page
        }
    }

    private var grown: AddKey? {
        switch model.mode {
        case .camera, .shot: .camera
        case .picture, .barcode: model.shot != nil ? .photos : nil
        case .recognize: .listen
        default: nil
        }
    }

    private var cameraRefused: Bool { model.mode == .camera && model.camera != .granted }
    private var recognizing: Bool { model.mode == .recognize }
    private var listening: InboxRecognizeModel.State? { recognizing ? model.recognize?.state : nil }
    private var asksForMic: Bool { listening == .rationale || listening == .denied }
    /// A pasted picture never showed in the panel: it leaves the paste key.
    private var pasted: Bool { model.shot?.origin == .pasted }

    private var spec: AddPanelSpec {
        let stage = stage, split = halves != nil
        let keys: Set<AddKey> = InboxFeatures.recognitionEnabled || recognizing ? Set(AddKey.allCases) : [.camera, .photos, .audio]
        return AddPanelSpec(
            open: model.open,
            layout: AddLayout(stage: stage, rows: CGFloat(rows.count) * rowHeight.value,
                              note: noteShown ? saidHeight + 12 : 0, keys: keys, words: asksForMic ? min(wordsWide, 448) : 0),
            grown: grown, act: acting, split: split,
            hushed: !split && (stage == .listen || stage == .page || stage == .print || model.mode == .picture),
            shutter: !cameraRefused && (model.mode == .camera || (model.mode == .shot && stage == .shot)),
            busy: flight != nil)
    }

    private var acting: Bool {
        switch model.sight {
        case .found, .failed: true
        default: false
        }
    }

    private var noteShown: Bool { model.problem != nil && model.mode == .pick }

    private var listenColors: InboxListenColors { InboxListenColors(colors, cover: visuals.cover, tint: visuals.tint) }

    var body: some View {
        let stage = stage
        AddPanelFrame(
            state: state,
            title: InboxCopy.sheetTitle,
            spec: spec,
            onClose: {
                focused = false
                model.close()
            },
            onBack: stage == .print ? { model.closeShotPage() } : nil,
            onClosed: model.closed,
            faces: faces,
            ground: recognizing && visuals.tint > 0 ? listenColors.ground : nil,
            stageColor: recognizing ? listenColors.page : [.shot, .picture, .barcode].contains(model.mode) ? colors.ground : nil,
            stageHeight: stage == .shot || stage == .print || (stage == .camera && !cameraRefused) ? state.tall : nil,
            bar: AnyView(bar),
            stage: AnyView(stageView),
            rows: AnyView(AddRows(state: state, rows: rows)),
            note: AnyView(note),
            page: model.textList == nil ? nil : AnyView(textPage),
            behind: AnyView(mascot),
            front: AnyView(front)
        )
        .background { measure }
        .onChange(of: model.fieldFocus, initial: true) { if model.fieldWanted, model.open { focused = true } }
        .onChange(of: model.mode) { _, mode in if mode != .pick, mode != .text, mode != .link { focused = false } }
        .onChange(of: model.open) { _, open in if !open { focused = false } }
        .onChange(of: model.problem, initial: true) { _, problem in
            guard let problem else { return }
            said = problem.text
            AccessibilityNotification.Announcement(problem.text).post()
        }
        .onChange(of: scenePhase) { _, phase in if phase == .active { model.cameBack() } }
        // 拍照: the camera runs while the viewfinder shows.
        .onChange(of: model.mode == .camera && model.open ? model.camera : nil, initial: true) { _, access in
            if access == nil, model.mode == .shot, model.open { return }
            finder.follow(access, model.doors.camera) { model.cameraAway($0) }
        }
        .task(id: model.shot?.picture.id) {
            alone = true
            guard model.shot != nil else { return }
            try? await Task.sleep(for: Self.shotAlone / LaunchConfig.animationSpeed)
            if !Task.isCancelled {
                alone = false
                // Its last picture lay under the photo as that came.
                if model.mode != .camera { finder.stop() }
            }
        }
        // 听歌识曲.
        .onChange(of: Listening(state: listening, reduced: state.reduced), initial: true) { _, now in
            visuals.show(now.state, reduced: now.reduced)
        }
        .onChange(of: model.recognize?.level) { _, level in visuals.hear(level ?? 0) }
        .onChange(of: model.recognize?.levelKnown) { _, known in if known == false { visuals.hear(0) } }
        .onDisappear {
            finder.stop()
            visuals.stop()
        }
        // What flies to the Inbox.
        .onChange(of: Leaving(leaving: model.leaving, entry: model.landing?.entryId, landed: model.landing?.landed == true,
                              lost: model.lost), initial: true) { _, now in fly(now) }
        .onChange(of: halves != nil, initial: true) { _, split in if split { lastSplit = halves } }
    }

    private struct Listening: Equatable {
        var state: InboxRecognizeModel.State?
        var reduced: Bool
    }

    private struct Leaving: Equatable {
        var leaving: Bool
        var entry: String?
        var landed: Bool
        var lost: Bool
    }

    private var faces: [AddKeyFace?] {
        [AddKeyFace(icon: .yoin("camera"), name: InboxAddCopy.takePhoto) { model.openCamera() },
         AddKeyFace(icon: .yoin("image"), name: InboxAddCopy.photos) { model.pickingPhotos = true },
         InboxFeatures.recognitionEnabled ? AddKeyFace(icon: .panel(.listen), name: InboxRecognizeCopy.title) { model.identify() } : nil,
         AddKeyFace(icon: .panel(.audioFile), name: InboxAddCopy.audio) { model.pickingAudio = true }]
    }

    // MARK: The bar

    private var bar: some View {
        let stage = stage
        // Each is given the bar as it is, however small: what doesn't fit yet is cut, and pushes nothing aside.
        return Color.clear
            .overlay {
                AddField(state: state,
                         text: Binding(get: { model.typed }, set: { model.typed = $0; model.typing() }),
                         placeholder: InboxAddCopy.field, submitIcon: .panel(.up), submitLabel: InboxCopy.sheetAdd,
                         enabled: model.open && (stage == .menu || (stage == .rows && model.mode != .file)),
                         multiline: true, paste: AnyView(pasteKey), focus: $focused, onSubmit: model.submit)
            }
            // Over the field, which takes no touches of its own by then.
            .overlay {
                if model.mode == .camera || model.mode == .shot {
                    InboxShutter(state: state, sight: model.sight, enabled: model.open && model.mode == .camera && !cameraRefused,
                                 onTake: { finder.take { model.onPhoto($0) } }, onAct: model.takeSight)
                }
            }
            .overlay {
                if let last = halves ?? lastSplit {
                    AddSplitBar(state: state, first: last.first, second: last.second, enabled: model.open && halves != nil)
                }
            }
    }

    private var pasteKey: some View {
        InboxPasteKey(tint: colors.scheme.onSurfaceVariant, ground: colors.well) { pictures, text in
            if let picture = pictures.first { model.pastePicture(picture) } else { model.pasteIn(text) }
        }
        .frame(width: 48, height: 48)
        // The system's control has an opaque ground: it is there only while the bar is the well's colour too.
        .modifier(InboxPasteShown(state: state))
        .addFlightStart(state, InboxPanelFlight.pasteKey)
    }

    /// The bar in two: what there is to say about what shows, and the round key beside that.
    private var halves: Halves? {
        let retry = AddAction(icon: .yoin("refresh"), label: InboxRecognizeCopy.retry) { model.identify() }
        let settings = AddAction(icon: .yoin("settings"), label: InboxRecognizeCopy.micSettings) {
            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
        }
        let save = AddAction(icon: .yoin("download"), label: InboxAddCopy.save) { model.saveShot() }
        switch model.mode {
        case .shot:
            return model.shot?.page == true ? nil
                : Halves(first: save, second: AddAction(icon: .panel(.next), label: InboxAddCopy.results) { model.openShotPage() })
        case .barcode:
            if model.shot == nil { return nil }
            if case .looking = model.barcode { return nil }
            return Halves(first: save, second: AddAction(icon: .yoin("image"), label: InboxAddCopy.photos) { model.pickingPhotos = true })
        case .camera:
            switch model.camera {
            case .granted: return nil
            case .denied: return Halves(first: settings)
            case .unavailable:
                return Halves(first: AddAction(icon: .yoin("refresh"), label: InboxRecognizeCopy.retry) { model.openCamera() })
            }
        case .recognize:
            switch model.recognize?.state {
            case .found:
                return Halves(first: AddAction(icon: .yoin("add"), label: InboxCopy.sheetAdd) { model.addRecognized() }, second: retry)
            case .noMatch, .failed: return Halves(first: retry)
            case .rationale:
                return Halves(first: AddAction(icon: .yoin("mic"), label: InboxRecognizeCopy.micContinue) {
                    Task { await model.recognize?.allowMicrophone() }
                })
            case .denied: return Halves(first: settings)
            case .listening, nil: return nil
            }
        default: return nil
        }
    }

    // MARK: The stage

    @ViewBuilder private var stageView: some View {
        switch model.mode {
        case .recognize:
            if let recognize = model.recognize {
                InboxListenStage(state: state, recognize: recognize.state, visuals: visuals, colors: listenColors)
            }
        case .camera, .shot, .picture, .barcode:
            if cameraRefused {
                AddStageWords(model.camera == .unavailable ? InboxAddCopy.cameraUnavailable : InboxAddCopy.cameraDenied, icon: .yoin("camera"))
                    .modifier(InboxGrownIn(state: state, key: .camera))
            } else if model.mode == .camera || (model.shot != nil && !pasted) {
                InboxPhotoStage(state: state, key: grown ?? .camera, finder: finder, live: model.mode == .camera,
                                shot: model.shot,
                                looking: model.open && model.shot != nil && (model.mode == .picture || model.shot?.looking == true),
                                away: InboxPhotoAway(state: state, taken: InboxAddModel.pictureKey, page: stage == .print),
                                onSight: model.onSight)
            }
        default: EmptyView()
        }
    }

    // MARK: Rows and words

    private func songRow(_ hit: InboxHit) -> AddRow.Song {
        AddRow.Song(key: hit.key, title: hit.title, line: hit.line, kind: hit.kind, palette: hit.palette,
                    added: model.isIn(hit)) { model.add(hit) }
    }

    /// What the panel has found so far, or is looking for: a line each.
    private var rows: [AddRow] {
        func failed(_ retry: @escaping () -> Void) -> AddRow {
            .words(.init(text: InboxAddCopy.offline, action: .yoin("refresh"), actionLabel: InboxRecognizeCopy.retry, onClick: retry))
        }
        let sent = AddRow.words(.init(text: InboxImageCopy.privacyCloud, icon: .yoin("send")))
        switch model.mode {
        case .shot:
            guard let shot = model.shot else { return [] }
            var rows: [AddRow] = shot.failed ? [failed(model.retryShot)]
                : shot.looking && shot.hits.isEmpty && alone ? []
                : shot.hits.map { .song(songRow($0)) } + (shot.looking ? [.seeking] : [])
            if shot.look?.textSent == true { rows.append(sent) }
            return rows
        case .barcode:
            switch model.barcode {
            case .idle, .looking: return [.seeking]
            case .found(_, let hit): return [.song(songRow(hit))]
            case .none: return [.words(.init(text: InboxAddCopy.barcodeNone))]
            case .failed: return [failed(model.retryBarcode)]
            }
        case .text:
            let search = AddRow.words(.init(text: InboxImageCopy.yoinSearch, icon: .yoin("search"), onClick: model.searchWords))
            var rows: [AddRow] = switch model.words {
            case .idle, .reading: [.seeking]
            case .found(_, let hits): hits.map { .song(songRow($0)) } + [search]
            case .none: [.words(.init(text: InboxAddCopy.noSong)), search]
            case .failed: [failed(model.retryWords), search]
            }
            if model.wordsSent { rows.append(sent) }
            return rows
        case .link:
            guard let pasted = model.pasted, !pasted.reading else { return [.seeking] }
            let hit = model.linkHit(pasted)
            return [.song(.init(key: hit.key, title: hit.title, line: hit.line, kind: hit.kind, palette: hit.palette, added: true))]
        case .file: return [.seeking]
        default: return []
        }
    }

    private var note: some View {
        Text(said)
            .yoinRole(Tokens.type.bodyMedium)
            .foregroundStyle(model.problem == .clipboardEmpty ? colors.onGround : colors.scheme.error)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    /// The problem's words at the width they get, for their height.
    private var measure: some View {
        Text(said.isEmpty ? " " : said)
            .yoinRole(Tokens.type.bodyMedium)
            .frame(width: max((state.places?.panel.w ?? 0) - 48, 1), alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { saidHeight = $0 }
            .hidden()
            .accessibilityHidden(true)
            .frame(width: 0, height: 0)
    }

    private var textPage: some View {
        InboxTextListView(draft: Binding(get: { model.textList ?? InboxTextListDraft(name: nil, text: CopiedText(text: "", lines: [])) },
                                         set: { model.textList = $0 }), scheme: colors.scheme) { name, line in
            model.keepTextList(name: name, artistLine: line)
        }
        .addPanelScrolls("page")
    }

    // MARK: Around the panel

    private var mascot: some View {
        InboxCornerMascot(listening: model.open && listening == .listening, visuals: visuals, quiet: model.recognize?.quiet == true,
                          reduced: state.reduced)
    }

    @ViewBuilder private var front: some View {
        ZStack {
            if let shot = model.shot, !pasted {
                InboxShotPage(state: state, shot: shot, leaving: !model.open, taken: state.taken == InboxAddModel.pictureKey,
                              row: songRow, onRetry: model.retryShot)
            }
            if let flight, let path {
                InboxAddFlight(flight: flight, path: path, piece: model.landing.flatMap { InboxLandings.shared.piece($0.entryId) })
            }
        }
    }

    // MARK: To the Inbox

    private func fly(_ now: Leaving) {
        if now.landed || (!now.leaving && flight != nil && model.landing == nil) { return finish() }
        if now.lost, let path {
            path.fade()
            Task {
                try? await Task.sleep(for: .milliseconds(240))
                finish()
            }
            return
        }
        guard now.leaving, flight == nil, !flew else { return }
        guard !state.reduced, model.doors.flies, let next = start() else { return model.landed() }
        flew = true
        let path = InboxFlightPath(next)
        path.target = { model.landing.flatMap { InboxLandings.shared.now($0.entryId) } }
        path.known = { model.landing != nil }
        path.onLanded = { [weak path] in
            model.landed(met: path?.met == true)
            finish()
        }
        state.taken = next.key
        self.path = path
        flight = next
    }

    private func finish() {
        guard flight != nil else { return }
        flight = nil
        path?.stop()
        path = nil
    }

    /// What is leaving the panel, and from where in it; nil when nothing can be seen to leave (it is simply there then).
    private func start() -> InboxPanelFlight? {
        let hit = model.landing.flatMap { $0.landed ? nil : $0.hit }
        if model.mode == .recognize {
            // A song with no cover anywhere has nothing its piece would show.
            guard let hit, let cover = visuals.image, let from = state.start(of: InboxPanelFlight.recognized) else { return nil }
            return InboxPanelFlight(key: InboxPanelFlight.recognized, kind: hit.kind, palette: hit.palette, cover: cover, start: from)
        }
        if let shot = model.shot, hit == nil || hit?.key == InboxAddModel.pictureKey {
            let from = pasted ? state.start(of: InboxPanelFlight.pasteKey)
                : shot.page ? state.start(of: InboxAddModel.pictureKey) : state.stageOnScreen
            return from.map {
                InboxPanelFlight(key: InboxAddModel.pictureKey, kind: .image, palette: AppleMusicMapping.palette(nil, key: "picture"),
                                 image: shot.picture.image, start: $0, corner: pasted ? 24 : shot.page ? 6 : 32)
            }
        }
        guard let hit else { return nil }
        if model.shot?.page == true, let tile = state.start(of: inboxTileKey(hit.key)) {
            return InboxPanelFlight(key: inboxTileKey(hit.key), kind: hit.kind, palette: hit.palette, start: tile)
        }
        guard let row = state.start(of: hit.key) ?? state.start(of: addSeekingStart) else { return nil }
        return InboxPanelFlight(key: hit.key, kind: hit.kind, palette: hit.palette, start: row)
    }
}

/// Whether the photo is somewhere else than in its stage this frame: on the results page, or on its way.
@MainActor
struct InboxPhotoAway {
    var state: AddPanelState
    var taken: String
    var page: Bool
    var now: Bool { page || state.taken == taken || state.now.moment.shrunk > 0.001 }
}

private struct InboxPasteShown: ViewModifier {
    var state: AddPanelState
    func body(content: Content) -> some View {
        let now = state.now, m = now.moment
        content.opacity(addRamp(0.85, 1, m.open * now.tone) * (1 - addRamp(0, 0.06, max(m.hush, m.shutter, now.split))))
    }
}

private struct InboxGrownIn: ViewModifier {
    var state: AddPanelState
    var key: AddKey
    func body(content: Content) -> some View {
        content.opacity(addRamp(0.4, 0.9, state.now.moment.grow[key.rawValue]))
    }
}

/// 粘贴: the system's own Paste control (UIPasteControl), the one way iOS lets an app read the clipboard on a tap without
/// asking the listener first. Its picture is the system's; it is dimmed while the clipboard holds nothing Yoin can use.
struct InboxPasteKey: UIViewRepresentable {
    var tint: Color
    var ground: Color
    /// Words alone are wanted, all of them as they were copied: a link in them is seen by itself.
    var wordsOnly = false
    /// The pictures' bytes, and the text or link.
    var onPaste: @MainActor ([Data], String?) -> Void

    static let types: [UTType] = [.image, .url, .plainText]
    static let wordTypes: [UTType] = [.plainText, .url]

    func makeCoordinator() -> Target { Target(wordsOnly: wordsOnly) }

    func makeUIView(context: Context) -> UIView {
        let holder = UIView()
        context.coordinator.onPaste = onPaste
        rebuild(holder, context)
        return holder
    }

    func updateUIView(_ holder: UIView, context: Context) {
        context.coordinator.onPaste = onPaste
        // The control's colours are set once, when it is made.
        let look = Look(tint: UIColor(tint), ground: UIColor(ground))
        if context.coordinator.look != look { rebuild(holder, context) }
    }

    fileprivate struct Look: Equatable {
        var tint: UIColor
        var ground: UIColor
    }

    private func rebuild(_ holder: UIView, _ context: Context) {
        holder.subviews.forEach { $0.removeFromSuperview() }
        let look = Look(tint: UIColor(tint), ground: UIColor(ground))
        context.coordinator.look = look
        let how = UIPasteControl.Configuration()
        how.displayMode = .iconOnly
        how.cornerStyle = .capsule
        how.baseForegroundColor = look.tint
        how.baseBackgroundColor = look.ground
        let control = UIPasteControl(configuration: how)
        // Its icon alone never grows out of the round key: the system blanks a control its contents don't fit.
        control.traitOverrides.preferredContentSizeCategory = .large
        control.target = context.coordinator
        control.accessibilityLabel = InboxAddCopy.paste
        control.accessibilityIdentifier = "add-paste"
        control.frame = holder.bounds
        control.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        holder.addSubview(control)
    }

    @MainActor
    final class Target: UIResponder {
        fileprivate var look: Look?
        var onPaste: @MainActor ([Data], String?) -> Void = { _, _ in }

        private let wordsOnly: Bool

        init(wordsOnly: Bool) {
            self.wordsOnly = wordsOnly
            super.init()
            pasteConfiguration = UIPasteConfiguration(acceptableTypeIdentifiers: (wordsOnly ? InboxPasteKey.wordTypes : InboxPasteKey.types).map(\.identifier))
        }

        override func paste(itemProviders: [NSItemProvider]) {
            let onPaste = onPaste
            if wordsOnly {
                Task {
                    var said: [String] = []
                    for one in itemProviders { if let words = await Self.words(one) { said.append(words) } }
                    onPaste([], said.isEmpty ? nil : said.joined(separator: "\n"))
                }
                return
            }
            // Yoin reads a link or words first where the same thing is given as both (a link copied with its picture).
            if let words = itemProviders.first(where: { $0.canLoadObject(ofClass: URL.self) && !$0.hasItemConformingToTypeIdentifier(UTType.image.identifier) }) {
                _ = words.loadObject(ofClass: URL.self) { url, _ in
                    let text = url?.absoluteString
                    Task { @MainActor in onPaste([], text) }
                }
                return
            }
            if let picture = itemProviders.first(where: { $0.hasItemConformingToTypeIdentifier(UTType.image.identifier) }) {
                _ = picture.loadDataRepresentation(for: .image) { data, _ in
                    Task { @MainActor in onPaste(data.map { [$0] } ?? [], nil) }
                }
                return
            }
            if let words = itemProviders.first(where: { $0.canLoadObject(ofClass: String.self) }) {
                _ = words.loadObject(ofClass: String.self) { text, _ in Task { @MainActor in onPaste([], text) } }
                return
            }
            onPaste([], nil)
        }

        /// What one thing says: its text, or else its link.
        private static func words(_ one: NSItemProvider) async -> String? {
            if one.canLoadObject(ofClass: String.self), let text = await load(one, String.self), !text.isEmpty { return text }
            guard one.canLoadObject(ofClass: URL.self) else { return nil }
            return await load(one, URL.self)?.absoluteString
        }

        private static func load<T: _ObjectiveCBridgeable & Sendable>(_ one: NSItemProvider, _ type: T.Type) async -> T?
            where T._ObjectiveCType: NSItemProviderReading {
            await withCheckedContinuation { done in _ = one.loadObject(ofClass: type) { thing, _ in done.resume(returning: thing) } }
        }
    }
}
