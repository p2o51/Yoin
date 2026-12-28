import SwiftUI

/// A Settings page another screen can open straight to (Android SettingsScreen's initial feature page).
enum SettingsDestination: Hashable, Sendable {
    case neodb
    /// Smart assist › Magic links & sharing (Open in Yoin's clipboard toggle, the apps' switches).
    case musicLinks
    /// An account's own page (the account card's Reconnect, when it can't fix the account).
    case account(String)
}

/// One of Settings' own pages: the large title, the ← in glass, the rows on surfaceBright (Android
/// SettingsFeatureActivity; 51 2026-11-09: every Settings row opens a page, nothing unfolds in the list).
struct SettingsPage<Content: View>: View {
    var title: String
    /// The tip page's demo phone: the page in these colours, its back button going nowhere.
    var demoScheme: CoverScheme? = nil
    @ViewBuilder var content: (_ app: CoverScheme, _ row: Color) -> Content

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss

    private var app: CoverScheme {
        if let demoScheme { return demoScheme }
        return model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Text(title)
                    .yoinRole(Tokens.type.displaySmall)
                    .foregroundStyle(app.onSurface)
                    .padding(.horizontal, 8)
                    .padding(.top, 8)
                    .accessibilityAddTraits(.isHeader)
                content(app, app.surfaceBright)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 40 + ShellBarMetrics.clearance)
        }
        .scrollDismissesKeyboard(.interactively)
        #if DEBUG
        // `-settingsScrollBottom YES` (QA screenshots): a long page opens at its end.
        .defaultScrollAnchor(UserDefaults.standard.bool(forKey: "settingsScrollBottom") ? .bottom : nil)
        #endif
        .safeAreaBar(edge: .top) {
            HStack {
                Button { if demoScheme == nil { dismiss() } } label: {
                    YoinIcon("back", size: 22)
                        .foregroundStyle(app.onSurface)
                        .frame(width: 40, height: 40)
                        .contentShape(.circle)
                }
                .buttonStyle(.plain).pointerHighlight()
                .yGlassEffect(.regular.interactive(), in: .circle)
                .frame(width: 48, height: 48)
                .accessibilityLabel("Back")
                .settingsPaneBack()
                Spacer()
            }
            .padding(.leading, 8)
            .padding(.vertical, 4)
            .topEdgeBlur(app.surfaceContainer, on: demoScheme == nil)
        }
        .background(app.surfaceContainer.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }
}

/// A Settings row that opens a page (Android SettingsItem): its icon, title and summary. No › on a phone: Android
/// marks an entry row only in the two-pane list (design.md, Settings visual system), where the list passes one.
struct SettingsNavRow<Destination: View>: View {
    var title: String
    var summary: String?
    var app: CoverScheme
    var icon: String? = nil
    @ViewBuilder var destination: () -> Destination

    var body: some View {
        NavigationLink { destination() } label: {
            SettingsRowLabel(title: title, summary: summary, app: app, icon: icon)
        }
        .buttonStyle(.plain).pointerHighlight()
    }
}

/// A row's words (Android SettingsItem, Pixel Settings): the 24 pt icon in a 40 pt column, 12 to the titleMedium
/// title over the bodyMedium summary (wrapping in full, never cut mid-page), an optional trailing icon.
struct SettingsRowLabel: View {
    var title: String
    var summary: String?
    var app: CoverScheme
    var icon: String? = nil
    var trailing: String? = nil

    var body: some View {
        HStack(spacing: SettingsRowMetrics.iconGap) {
            if let icon { SettingsRowIcon(name: icon, app: app) }
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(app.onSurface)
                if let summary, !summary.isEmpty {
                    Text(summary)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                        .fixedSize(horizontal: false, vertical: true)
                        .contentTransition(.opacity)
                }
            }
            Spacer(minLength: 0)
            if let trailing {
                YoinIcon(trailing, size: 20).foregroundStyle(app.onSurfaceVariant)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
        .contentShape(.rect)
    }
}

/// Android SettingsComponents' row metrics: the icon column and the gap after it.
enum SettingsRowMetrics {
    static let iconColumn: CGFloat = 40
    static let iconGap: CGFloat = 12
}

/// Android SettingsRowIcon: a 24 pt Yoin Symbol in onSurfaceVariant, centred in the row's 40 pt icon column.
struct SettingsRowIcon: View {
    var name: String
    var app: CoverScheme

    var body: some View {
        YoinIcon(name, size: 24)
            .foregroundStyle(app.onSurfaceVariant)
            .frame(width: SettingsRowMetrics.iconColumn, height: SettingsRowMetrics.iconColumn)
            .accessibilityHidden(true)
    }
}

/// Settings › Help and about › About Yoin (Settings IA v4): one segmented group — version, website,
/// privacy policy, Yoin Symbols, and open source licenses (Spotoolfy recap removed from Settings).
struct AboutYoinView: View {
    var body: some View {
        SettingsPage(title: String(localized: "About Yoin")) { app, row in
            about(app, row)
        }
    }

    private func about(_ app: CoverScheme, _ row: Color) -> some View {
        VStack(spacing: 2) {
            // Android About Yoin: Info, then Launch on the links, Code on the licenses.
            SettingsRowLabel(title: String(localized: "Version \(AboutLinks.versionName())"), summary: nil, app: app,
                             icon: "info")
            .background(row, in: CloudSyncView.segment(0, 5))
            .accessibilityElement(children: .combine)
            Link(destination: AboutLinks.website(language: AboutLinks.currentLanguage)) {
                SettingsRowLabel(title: String(localized: "Website"), summary: nil, app: app, icon: "launch")
            }
            .buttonStyle(.plain).pointerHighlight()
            .background(row, in: CloudSyncView.segment(1, 5))
            Link(destination: AboutLinks.privacyPolicy) {
                SettingsRowLabel(title: String(localized: "Privacy policy"), summary: nil, app: app, icon: "launch")
            }
            .buttonStyle(.plain).pointerHighlight()
            .background(row, in: CloudSyncView.segment(2, 5))
            Link(destination: AboutLinks.yoinSymbols) {
                SettingsRowLabel(title: String(localized: "Icons: Yoin Symbols"), summary: nil, app: app, icon: "launch")
            }
            .buttonStyle(.plain).pointerHighlight()
            .background(row, in: CloudSyncView.segment(3, 5))
            SettingsNavRow(title: String(localized: "Open source licenses"), summary: nil, app: app, icon: "code") {
                OpenSourceLicensesView()
            }
            .background(row, in: CloudSyncView.segment(4, 5))
            Text("Plex and Plex Media Server are trademarks of Plex, Inc.")
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(app.onSurfaceVariant)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 8)
                .padding(.top, 14)
        }
    }
}

/// Settings › Features and appearance › Appearance (iOS: Solid Surfaces toggle).
struct AppearanceSettingsPage: View {
    var body: some View {
        SettingsPage(title: String(localized: "Appearance")) { app, row in
            Toggle(isOn: Binding(get: { GlassLab.shared.solidSurfaces },
                                 set: { on in withAnimation(Yoin.effects) { GlassLab.shared.solidSurfaces = on } })) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Solid Surfaces").yoinRole(Tokens.type.titleMedium).foregroundStyle(app.onSurface)
                    Text("Replace in-app Liquid Glass with opaque bars, panels, and filled buttons")
                        .yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
                }
            }
            .tint(app.primary)
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .background(row, in: CloudSyncView.segment(0, 1))
        }
    }
}

/// Settings › Help and about › Help and feedback (Settings IA v4): Tips, Welcome guide, and Docs above;
/// Send feedback and Export log below.
struct HelpAndFeedbackPage: View {
    @Environment(AppModel.self) private var model
    private let tipsStore = TipReadStore.shared

    var body: some View {
        SettingsPage(title: String(localized: "Help and feedback")) { app, row in
            VStack(alignment: .leading, spacing: 28) {
                VStack(spacing: 2) {
                    SettingsNavRow(title: String(localized: "Tips"),
                                   summary: Tips.readSummary(read: tipsStore.read.count, total: Tips.all.count),
                                   app: app, icon: "sparkle") {
                        TipsView(focus: nil)
                    }
                    .background(row, in: CloudSyncView.segment(0, 3))
                    Button { model.openWelcomeGuide() } label: {
                        // Android's summary names its steps (accounts, Home, scroll edge); iOS's guide has no
                        // scroll-edge step, so the row goes without one rather than promise it.
                        SettingsRowLabel(title: String(localized: "Welcome guide"), summary: nil, app: app,
                                         icon: "refresh")
                    }
                    .buttonStyle(.plain).pointerHighlight()
                    .background(row, in: CloudSyncView.segment(1, 3))
                    Link(destination: AboutLinks.docs(language: AboutLinks.currentLanguage)) {
                        SettingsRowLabel(title: String(localized: "Docs"), summary: nil, app: app, icon: "note")
                    }
                    .buttonStyle(.plain).pointerHighlight()
                    .background(row, in: CloudSyncView.segment(2, 3))
                }
                VStack(spacing: 2) {
                    Link(destination: AboutLinks.feedback) {
                        SettingsRowLabel(title: String(localized: "Send feedback"), summary: nil, app: app, icon: "send")
                    }
                    .buttonStyle(.plain).pointerHighlight()
                    .background(row, in: CloudSyncView.segment(0, 2))
                    ShareLink(item: PlayTraceExport(), preview: SharePreview("Yoin log")) {
                        SettingsRowLabel(title: String(localized: "Export log"),
                                         summary: String(localized: "Playback diagnostics"),
                                         app: app, icon: "share")
                    }
                    .buttonStyle(.plain).pointerHighlight()
                    .background(row, in: CloudSyncView.segment(1, 2))
                }
            }
        }
    }
}

/// Settings › Sync and storage › NeoDB, its own page.
struct NeoDBSettingsPage: View {
    var body: some View {
        SettingsPage(title: "NeoDB") { app, row in
            NeoDBSettingsSection(app: app, row: row, page: true)
        }
    }
}
