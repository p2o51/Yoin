import SwiftUI

/*
 * Settings › Smart assist (智慧辅助; Android SmartAssistPage.kt, owner 2026-12-02): what used to be AI features plus
 * Magic links & sharing (was Music links). The page opens on an illustration (SmartAssistHeader), then the assists
 * as rows, each into its own page:
 *
 *   While you listen — Lyrics (translation, finding lyrics, Sing) · About and Ask (About, Ask, suggested
 *   questions) · Home and Memories (greeting, Lyric Cards, Memories titles) · Magic links & sharing (clipboard,
 *   each app's switch, the friends' apps)
 *   Models and services — Online AI (the old AI page: service, tier, key, language, Try a song) ·
 *   On-device models (Apple Intelligence where Android has Gemini Nano, Lyra Sing)
 *
 * A feature sits where the user meets it (lyrics page, About, Home), not by which model runs it; the two model
 * rows hold what the features share. iOS has no Gemini Nano diagnostics page (the system manages its model). On a
 * sub-page what the online AI does sits at the top as plain rows, icon and words on no card and nothing to tap
 * (owner, YOI-90; Android OnlineAiRows), and the Apple Intelligence switches sit under "Powered by Apple Intelligence".
 */

/// Settings › Smart assist, its own page (a pushed page, or the page beside the two-pane list).
struct SmartAssistPage: View {
    private let gemini = GeminiSettings.shared
    private let openIn = OpenInSettings.shared
    private let processor = LyricHighlightProcessor.shared
    private let store = LyricHighlightStore.shared
    private let sing = SingModelLabsController.shared

    var body: some View {
        SettingsPage(title: String(localized: "Smart assist")) { app, row in
            VStack(alignment: .leading, spacing: 28) {
                SmartAssistHeader(app: app)
                AssistGroup(title: String(localized: "While you listen"), app: app, row: row, rows: listeningRows(app))
                AssistGroup(title: String(localized: "Models and services"), app: app, row: row, rows: modelRows(app))
            }
        }
        .onAppear {
            processor.checkNow()
            sing.refresh()
        }
    }

    private var aiReady: Bool { gemini.hasKey }
    private var status: OnDeviceModelStatus? { processor.status }

    private func listeningRows(_ app: CoverScheme) -> [AnyView] {
        let provider = SmartAssistCopy.providerName(gemini.prefs.provider)
        let noKey = String(localized: "No API key")
        return [
            AnyView(AssistNavRow(icon: "lyrics", title: String(localized: "Lyrics"),
                                 lead: aiReady ? AiProviderName.copy(String(localized: "Translation by %@"), provider) : noKey,
                                 detail: SmartAssistCopy.singSummary(sing.status), app: app) {
                AssistLyricsPage()
            }),
            AnyView(AssistNavRow(icon: "dialogue", title: String(localized: "About and Ask"),
                                 lead: aiReady ? AiProviderName.ask(AiProviderName.name(gemini.prefs.provider)) : noKey,
                                 detail: SmartAssistCopy.switchSummary(status: status, name: String(localized: "Suggested questions"),
                                                                       on: store.aboutFollowUpsEnabled),
                                 app: app) {
                AssistAboutPage()
            }),
            AnyView(AssistNavRow(icon: "home", title: String(localized: "Home and Memories"),
                                 lead: SmartAssistCopy.switchSummary(status: status, name: String(localized: "Home greeting"),
                                                                     on: store.greetingsEnabled),
                                 detail: SmartAssistCopy.onDeviceHere(status)
                                     ? SmartAssistCopy.switchSummary(status: status, name: String(localized: "Lyric Cards"), on: store.optedIn)
                                     : nil,
                                 app: app) {
                AssistHomePage()
            }),
            AnyView(AssistNavRow(icon: "link", title: String(localized: "Magic links & sharing"),
                                 lead: openIn.summary,
                                 detail: SmartAssistCopy.linkServicesSummary(off: openIn.disabledServices), app: app) {
                MagicLinksSettingsPage()
            }),
        ]
    }

    private func modelRows(_ app: CoverScheme) -> [AnyView] {
        [
            AnyView(AssistNavRow(icon: "sparkle", title: String(localized: "Online AI"),
                                 lead: aiReady ? SmartAssistCopy.serviceWithTier(gemini.prefs) : String(localized: "No API key"),
                                 app: app) {
                OnlineAIPage()
            }),
            AnyView(AssistNavRow(icon: "smartphone", title: String(localized: "On-device models"),
                                 lead: String(localized: "Apple Intelligence"),
                                 detail: SmartAssistCopy.onDeviceStatus(status), app: app) {
                AssistOnDevicePage()
            }),
        ]
    }
}

/// What the Smart assist rows say, pure so it is tested on its own (Android SmartAssistPage's summaries).
enum SmartAssistCopy {
    /// The AI service as the rows name it (Android `providerName`: Custom by that word, not "AI").
    static func providerName(_ provider: AiProvider, zh: Bool = Tips.showsChinese) -> String {
        switch provider {
        case .gemini: "Gemini"
        case .deepSeek: "DeepSeek"
        case .qwen: zh ? "千问" : "Qwen" // i18n-allow: the service's own names, as GeminiSettingsSection writes them
        case .custom: zh ? "自定义" : "Custom" // i18n-allow
        }
    }

    /// Online AI's row: "Gemini (Good)", the Custom service with its model, or the service alone (Android
    /// `assist_service_with_tier`; Rebecca: the tier beside the service, not as a word of its own).
    static func serviceWithTier(_ prefs: AiProviderPrefs, zh: Bool = Tips.showsChinese) -> String {
        let provider = providerName(prefs.provider, zh: zh)
        let extra: String? = if prefs.provider == .custom {
            prefs.customModel.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
        } else if prefs.provider.tiers.count > 1 {
            prefs.activeTier == .best ? (zh ? "最佳" : "Best") : (zh ? "好" : "Good") // i18n-allow: AiSettingsView's tier names
        } else {
            nil
        }
        guard let extra else { return provider }
        return String(localized: "\(provider) (\(extra))")
    }

    /// Whether the on-device model can run here at all (Android `nanoHere`): known, and not unsupported.
    static func onDeviceHere(_ status: OnDeviceModelStatus?) -> Bool {
        status != nil && status != .unsupported
    }

    /// "Home greeting on" / "Home greeting off", or that it needs Apple Intelligence where there is none
    /// (Android `nanoSwitchSummary`).
    static func switchSummary(status: OnDeviceModelStatus?, name: String, on: Bool) -> String {
        if !onDeviceHere(status) { return String(localized: "Needs Apple Intelligence") }
        return on ? String(localized: "\(name) on") : String(localized: "\(name) off")
    }

    /// On-device models' row: the model's state in a word (Android `assist_nano_*`).
    static func onDeviceStatus(_ status: OnDeviceModelStatus?) -> String {
        switch status {
        case nil: String(localized: "Checking")
        case .available: String(localized: "Ready")
        case .notReady: String(localized: "Downloading")
        // Android has no such state (Gemini Nano can't be switched off): Apple Intelligence is off in Settings.
        case .notEnabled: String(localized: "Off")
        case .unsupported: String(localized: "Not supported")
        }
    }

    /// Lyrics' row: Sing's model ready or not; nothing while it is being looked at.
    static func singSummary(_ status: SingModelLabsController.Status) -> String? {
        switch status {
        case .checking: nil
        case .ready: String(localized: "Sing ready")
        case .notDownloaded, .downloading, .failed: String(localized: "Sing not downloaded")
        }
    }

    /// "All 9 apps" / "7 of 9 apps": the apps whose links Yoin reads (Android `linkServicesSummary`).
    static func linkServicesSummary(off: Set<String>) -> String {
        let all = OpenInLink.Service.allCases
        let on = all.filter { !off.contains($0.storageName) }.count
        return on == all.count ? String(localized: "All \(all.count) apps") : String(localized: "\(on) of \(all.count) apps")
    }

    /// An answer language (`GeminiSettings.languages`, kept in English) in the app's language (Android
    /// `answerLanguageName`).
    static func answerLanguageName(_ language: String) -> String {
        switch language {
        case "English": String(localized: "English")
        case "Simplified Chinese": String(localized: "Simplified Chinese")
        case "Traditional Chinese": String(localized: "Traditional Chinese")
        case "Japanese": String(localized: "Japanese")
        case "Korean": String(localized: "Korean")
        case "Spanish": String(localized: "Spanish")
        case "French": String(localized: "French")
        case "German": String(localized: "German")
        default: language
        }
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}

// MARK: - Header

/// The doodle at the top of Smart assist (Android SmartAssistHeader's mother form): a tilted lyric sheet with a
/// translation under each line, a sparkle at its corner, and a ribbon pulled out of the sheet that loops once
/// and lands as a note. Android's marks, order, inks and delays; the sheet's corners are its resting ones.
enum SmartAssistDoodle {
    /// A translation line under a lyric, a hair lighter than the lyric's (Android TranslationWeight).
    static let translationWeight: CGFloat = 2.2
    /// Android HeaderMaxWidth.
    static let maxWidth: CGFloat = 340

    static let marks: [DoodleMark] = [
        .fill("M30 34 L142 24 L150 138 L40 148 Z", .paper, delayMs: 0),
        .line("M30 34 L142 24 L150 138 L40 148 Z", .secondary, DoodleWeight.outline, 100, long: true),
        .line("M128 140 C130 130 134 124 149 121", .secondary, DoodleWeight.outline, 850),
        .line("M48 58 C72 54 100 57 126 51", .primary, DoodleWeight.line, 1_000),
        .line("M50 71 C64 69 80 71 98 68", .tertiary, translationWeight, 1_250),
        .line("M50 94 C76 90 102 93 130 87", .primary, DoodleWeight.line, 1_450),
        .line("M52 107 C66 105 84 107 104 104", .tertiary, translationWeight, 1_700),
        .fill(.sparkle(cx: 156, cy: 20, r: 12), .tertiary, delayMs: 1_900, rotation: 12),
        .fill(.dot(x: 177.5, y: 38, r: 3.5), .primary, delayMs: 2_050),
        .line("M150 98 C164 100 170 80 182 76 C196 72 202 90 192 98 C182 106 174 88 186 78 C198 68 214 76 214 92 C214 96 214 100 214 104",
              .primary, DoodleWeight.ribbon, 2_100, long: true),
        .fill("M196 122 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z", .secondary, delayMs: 3_000, rotation: -22),
        .line("M215 119 C214.7 114 214.3 109 214 104", .secondary, DoodleWeight.line, 3_050),
        .line("M232 70 C234.7 67.3 237.3 64.7 240 62", .tertiary, DoodleWeight.outline, 3_250),
        .line("M238 86 C241.3 85.3 244.7 84.7 248 84", .tertiary, DoodleWeight.outline, 3_350),
    ]
}

/// The top of Smart assist: the doodle draws itself in and rests, the caption under it. Android's header then turns
/// the doodle into each assist's own UI and back (the clipboard card, bilingual lyrics, an Ask bubble, Home's
/// greeting); iOS shows its resting frame for now. Reduce Motion: drawn, still. Decorative: the rows say the same.
struct SmartAssistHeader: View {
    var app: CoverScheme

    var body: some View {
        VStack(spacing: 12) {
            DoodleView(marks: SmartAssistDoodle.marks, scheme: app, drawKey: "smartAssist")
                .frame(maxWidth: SmartAssistDoodle.maxWidth)
            Text("A little help while you listen")
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(app.onSurfaceVariant)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 8)
        }
        .frame(maxWidth: .infinity)
        .accessibilityHidden(true)
    }
}

// MARK: - Sub-pages

/// Smart assist › Lyrics: translation and finding lyrics (the AI service), and Sing's on-device model.
struct AssistLyricsPage: View {
    private let gemini = GeminiSettings.shared

    var body: some View {
        SettingsPage(title: String(localized: "Lyrics")) { app, row in
            let provider = AiProviderName.name(gemini.prefs.provider)
            VStack(alignment: .leading, spacing: 28) {
                OnlineAIRows(rows: [
                    AssistInfoRow(icon: "translate", title: String(localized: "Lyrics translation"),
                                  body: AiProviderName.copy(String(localized: "Tap Translate on the lyrics page. %1$@ translates into %2$@"),
                                                            provider, SmartAssistCopy.answerLanguageName(gemini.targetLanguage)),
                                  app: app),
                    AssistInfoRow(icon: "search", title: String(localized: "Finding lyrics"),
                                  body: AiProviderName.copy(String(localized: "When a title doesn't match, %@ looks up its original release name"), provider),
                                  app: app),
                ])
                AssistGroup(title: String(localized: "Sing"), app: app, row: row, rows: [AnyView(LyraSingRow(app: app))])
            }
        }
    }
}

/// Smart assist › About and Ask: About and Ask (the AI service), and suggested questions (Apple Intelligence).
struct AssistAboutPage: View {
    private let gemini = GeminiSettings.shared
    private let processor = LyricHighlightProcessor.shared
    private let store = LyricHighlightStore.shared

    var body: some View {
        SettingsPage(title: String(localized: "About and Ask")) { app, row in
            let provider = AiProviderName.name(gemini.prefs.provider)
            VStack(alignment: .leading, spacing: 28) {
                OnlineAIRows(rows: [
                    AssistInfoRow(icon: "article", title: String(localized: "Song and album About"),
                                  body: AiProviderName.copy(String(localized: "%@ writes song and album background"), provider),
                                  app: app),
                    AssistInfoRow(icon: "dialogue", title: AiProviderName.ask(provider),
                                  body: String(localized: "Ask about the song you're playing"), app: app),
                ])
                OnDeviceSwitches(status: processor.status, app: app, row: row, rows: [
                    AnyView(AssistSwitchRow(icon: "sparkle", title: String(localized: "Suggested questions"),
                                            summary: String(localized: "Follow-up questions from About"),
                                            on: Binding(get: { store.aboutFollowUpsEnabled },
                                                        set: { on in withAnimation(Yoin.effects) { processor.setAboutFollowUpsEnabled(on) } }),
                                            enabled: SmartAssistCopy.onDeviceHere(processor.status), app: app)),
                ])
            }
        }
        .onAppear { processor.checkNow() }
    }
}

/// Smart assist › Home and Memories: Memories titles (the AI service, a line), the greeting and Lyric Cards (Apple
/// Intelligence).
struct AssistHomePage: View {
    private let gemini = GeminiSettings.shared
    private let processor = LyricHighlightProcessor.shared
    private let store = LyricHighlightStore.shared

    var body: some View {
        SettingsPage(title: String(localized: "Home and Memories")) { app, row in
            let here = SmartAssistCopy.onDeviceHere(processor.status)
            VStack(alignment: .leading, spacing: 28) {
                OnlineAIRows(rows: [
                    AssistInfoRow(icon: "memory", title: String(localized: "Memories titles"),
                                  body: AiProviderName.copy(String(localized: "%@ writes titles and lines for your album Memories"),
                                                            AiProviderName.name(gemini.prefs.provider)),
                                  app: app),
                ])
                OnDeviceSwitches(status: processor.status, app: app, row: row, rows: [
                    AnyView(AssistSwitchRow(icon: "light_mode", title: String(localized: "Home greeting"),
                                            summary: String(localized: "Generate greetings based on recent activity"),
                                            on: Binding(get: { store.greetingsEnabled },
                                                        set: { on in withAnimation(Yoin.effects) { processor.setGreetingsEnabled(on) } }),
                                            enabled: here, app: app)),
                    AnyView(AssistSwitchRow(icon: "music_note", title: String(localized: "Lyric Cards"),
                                            summary: String(localized: "Show lyrics picked on this device on Home, and tap to play"),
                                            on: Binding(get: { store.optedIn },
                                                        set: { on in withAnimation(Yoin.effects) { processor.setOptedIn(on) } }),
                                            enabled: here, app: app)),
                ])
            }
        }
        .onAppear { processor.checkNow() }
    }
}

/// Smart assist › On-device models: Apple Intelligence (where Android has Gemini Nano and its diagnostics) and
/// Lyra Sing.
struct AssistOnDevicePage: View {
    private let processor = LyricHighlightProcessor.shared
    @Environment(\.openURL) private var openURL

    var body: some View {
        SettingsPage(title: String(localized: "On-device models")) { app, row in
            AssistGroup(title: nil, app: app, row: row, rows: [
                AnyView(OnDeviceModelRow(status: processor.status, app: app,
                                         onOpenSettings: {
                                             if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                                         },
                                         onCheckAgain: { withAnimation(Yoin.effects) { _ = processor.checkNow() } })),
                AnyView(LyraSingRow(app: app)),
            ])
        }
        .onAppear { processor.checkNow() }
    }
}

/// Smart assist › Online AI: the old AI features page (service, tradeoff chart, tiers, key, answer language, Try a
/// song; Android AiSettingsPage).
struct OnlineAIPage: View {
    var body: some View {
        SettingsPage(title: String(localized: "Online AI")) { app, row in
            GeminiSettingsSection(app: app, row: row, page: true)
        }
    }
}

// MARK: - Rows

/// A group on a Smart assist page (Android SettingsGroup, or SettingsSegments without a title): a labelLarge
/// primary label 8 in over its rows as segments 2 apart, and an optional note under them.
struct AssistGroup: View {
    var title: String?
    var app: CoverScheme
    var row: Color
    var rows: [AnyView]
    var note: String? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 8) {
                if let title {
                    Text(title)
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(app.primary)
                        .padding(.horizontal, 8)
                        .accessibilityAddTraits(.isHeader)
                }
                VStack(spacing: 2) {
                    ForEach(rows.indices, id: \.self) { i in
                        rows[i]
                            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                            .background(row, in: CloudSyncView.segment(i, rows.count))
                    }
                }
            }
            if let note {
                Text(note)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(app.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 8)
            }
        }
    }
}

/// What the online AI does on a page, at its top (Android OnlineAiRows; owner, YOI-90): read-only AssistInfoRows that
/// keep their icon, title and line but sit on no card, with nothing to tap and no chevron.
struct OnlineAIRows: View {
    var rows: [AssistInfoRow<EmptyView>]

    var body: some View {
        VStack(spacing: 0) {
            ForEach(rows.indices, id: \.self) { i in rows[i] }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The Apple Intelligence switches of a page (Android NanoSwitches): "Powered by Apple Intelligence", with the reason
/// under them where this device has none.
struct OnDeviceSwitches: View {
    var status: OnDeviceModelStatus?
    var app: CoverScheme
    var row: Color
    var rows: [AnyView]

    var body: some View {
        AssistGroup(title: String(localized: "Powered by Apple Intelligence"), app: app, row: row, rows: rows,
                    note: status == .unsupported ? String(localized: "Not supported on this device") : nil)
    }
}

/// A row's icon (Android SettingsRowIcon): 24 in onSurfaceVariant, in the 40 pt icon column.
private struct AssistIcon: View {
    var name: String
    var app: CoverScheme
    var body: some View { SettingsRowIcon(name: name, app: app) }
}

/// A Smart assist row (Android AssistRow): icon, title, its state as a MetaLine (the lead, then a muted detail
/// that drops out when the line has no room), ›. Opens `destination`.
struct AssistNavRow<Destination: View>: View {
    var icon: String
    var title: String
    var lead: String
    var detail: String? = nil
    var app: CoverScheme
    @ViewBuilder var destination: () -> Destination

    var body: some View {
        NavigationLink { destination() } label: {
            HStack(spacing: SettingsRowMetrics.iconGap) {
                AssistIcon(name: icon, app: app)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).yoinRole(Tokens.type.titleMedium).foregroundStyle(app.onSurface)
                    meta
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                        .lineLimit(1)
                        .contentTransition(.opacity)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityElement(children: .combine)
    }

    /// Android MetaLine: groups 12 apart, never joined by a glyph; the trailing group drops when it doesn't fit.
    @ViewBuilder private var meta: some View {
        if let detail {
            ViewThatFits(in: .horizontal) {
                HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                    Text(lead)
                    Text(detail).opacity(Tokens.metaLine.MUTED_ALPHA)
                }
                Text(lead)
            }
        } else {
            Text(lead)
        }
    }
}

/// A row that says what an assist does: icon, title, body in full. With a `destination` it opens it (the AI
/// service's page, where the feature's service is chosen).
struct AssistInfoRow<Destination: View>: View {
    var icon: String
    var title: String
    var body_: String
    var app: CoverScheme
    var destination: (() -> Destination)?

    init(icon: String, title: String, body: String, app: CoverScheme, destination: @escaping () -> Destination) {
        self.icon = icon
        self.title = title
        self.body_ = body
        self.app = app
        self.destination = destination
    }

    var body: some View {
        if let destination {
            NavigationLink { destination() } label: { label(chevron: true) }
                .buttonStyle(.plain).pointerHighlight()
        } else {
            label(chevron: false)
        }
    }

    private func label(chevron: Bool) -> some View {
        HStack(spacing: SettingsRowMetrics.iconGap) {
            AssistIcon(name: icon, app: app)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).yoinRole(Tokens.type.titleMedium).foregroundStyle(app.onSurface)
                Text(body_).yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
            }
            // No › (Android: an entry row is marked only in the two-pane list).
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

extension AssistInfoRow where Destination == EmptyView {
    /// A read-only row.
    init(icon: String, title: String, body: String, app: CoverScheme) {
        self.icon = icon
        self.title = title
        self.body_ = body
        self.app = app
        self.destination = nil
    }
}

/// A switch row (Android NanoSwitchRow / ClipboardLinksRow): icon, title, summary, the switch; the whole row
/// toggles. Off and greyed while `enabled` is false (the model can't run here).
struct AssistSwitchRow: View {
    var icon: String
    var title: String
    var summary: String? = nil
    @Binding var on: Bool
    var enabled = true
    var app: CoverScheme

    var body: some View {
        Toggle(isOn: Binding(get: { on && enabled }, set: { on = $0 })) {
            HStack(spacing: SettingsRowMetrics.iconGap) {
                AssistIcon(name: icon, app: app)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).yoinRole(Tokens.type.titleMedium).foregroundStyle(app.onSurface)
                    if let summary {
                        Text(summary).yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
        .tint(app.primary)
        .disabled(!enabled)
        .padding(16)
        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
    }
}

#if DEBUG
/// `-settingsOpenPage assist|lyrics|about|home|ondevice|online|links` (with `-screen settings`, QA screenshots): the
/// Smart assist page pushed on the phone's Settings a beat after it opens. On a wide iPad window `-settingsPick
/// assist|musicLinks` picks the row instead.
enum SmartAssistQA {
    enum Page: String, Hashable, Identifiable {
        case assist, lyrics, about, home, ondevice, online, links
        var id: String { rawValue }

        @MainActor @ViewBuilder var view: some View {
            switch self {
            case .assist: SmartAssistPage()
            case .lyrics: AssistLyricsPage()
            case .about: AssistAboutPage()
            case .home: AssistHomePage()
            case .ondevice: AssistOnDevicePage()
            case .online: OnlineAIPage()
            case .links: MagicLinksSettingsPage()
            }
        }
    }

    static var requested: Page? { UserDefaults.standard.string(forKey: "settingsOpenPage").flatMap(Page.init(rawValue:)) }
}
#endif
