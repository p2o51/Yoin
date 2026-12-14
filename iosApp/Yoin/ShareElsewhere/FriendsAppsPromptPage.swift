import SwiftUI

/// 魔法链接与魔法分享 as a page of its own (新功能; Android FriendsAppsPromptPage): after the update, once, for
/// listeners who went through the landing before it asked (docs/share-elsewhere.md). Both directions, the friends'
/// apps question on the second. Done saves the picks (none picked: it skips); Escape leaves them empty. Either way it doesn't
/// come back; Settings › Smart assist › Magic links & sharing keeps the same choice.
struct FriendsAppsPromptPage: View {
    var onDone: ([OpenInLink.Service]) -> Void
    var onSkip: () -> Void
    @State private var picked: [OpenInLink.Service]
    @Environment(\.colorScheme) private var colorScheme

    init(initial: [OpenInLink.Service], onDone: @escaping ([OpenInLink.Service]) -> Void, onSkip: @escaping () -> Void) {
        self.onDone = onDone
        self.onSkip = onSkip
        _picked = State(initialValue: initial)
    }

    private var scheme: CoverScheme { .brand(dark: colorScheme == .dark) }

    /// Android widthIn(max = 560) around the 24 margins.
    static let maxWidth: CGFloat = 560

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    ElsewhereDoodle(scheme: scheme)
                        .frame(maxWidth: Doodle.maxWidth)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 16)
                    // Its own key: the plain "New" key already says 新, this kicker says 新功能.
                    Text("friends_apps_new")
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.primary)
                    Text("Magic links & sharing")
                        .yoinRole(Tokens.type.headlineSmall, weight: .semibold)
                        .foregroundStyle(scheme.onSurface)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityAddTraits(.isHeader)
                    MagicTwoWays(friends: picked, scheme: scheme) { service in
                        withAnimation(Yoin.spatial) { picked = FriendsAppsPrompt.toggled(picked, service) }
                    }
                }
                .padding(24)
                .frame(maxWidth: Self.maxWidth)
                .frame(maxWidth: .infinity)
            }
            .scrollBounceBehavior(.basedOnSize)
            // Done floats in the pill and the page scrolls on under it (Android YOI-54). No Skip: Escape skips, and
            // Done with nothing picked skips too.
            .safeAreaBar(edge: .bottom) {
                FloatingActionsBar {
                    Button { picked.isEmpty ? onSkip() : onDone(picked) } label: {
                        Text("Done")
                            .yoinRole(Tokens.type.labelLarge)
                            .foregroundStyle(scheme.onPrimary)
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background(scheme.primary, in: .capsule)
                            .contentShape(.capsule)
                    }
                    .buttonStyle(PressScale())
                    .pointerHighlight()
                    .demoTarget("friendsPromptDone")
                }
                .frame(maxWidth: Self.maxWidth)
            }
            // Inside the top safe area, as Android's safeDrawing column: nothing scrolls under the status bar.
            .clipped()
            .background {
                // Escape still skips (the hardware keyboard's back; Skip is gone from the page).
                Button("", action: onSkip).keyboardShortcut(.cancelAction).hidden().accessibilityHidden(true)
            }
            #if DEBUG
            // `-friendsPromptScrollBottom YES` (QA shots): the page opens at its end, the chips in view.
            .defaultScrollAnchor(UserDefaults.standard.bool(forKey: "friendsPromptScrollBottom") ? .bottom : nil)
            #endif
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(scheme.surface.ignoresSafeArea())
    }
}

/// Mounted by the root above the shell, under the landing: the new-feature page, decided once per launch
/// (`FriendsAppsPrompt.atLaunch`, in AppModel). A first run is still in the landing then (which asks the same
/// question and marks it seen), so only a listener who finished the landing on an earlier version sees it, once.
struct FriendsAppsPromptHost: ViewModifier {
    @Bindable var model: AppModel

    func body(content: Content) -> some View {
        content.overlay {
            if let session = model.friendsPrompt {
                FriendsAppsPromptPage(initial: Self.initialPicks(session)) { picked in
                    if session.persists { FriendsAppsPrompt.done(picked, store: .shared) }
                    close()
                } onSkip: {
                    if session.persists { FriendsAppsPrompt.skip(store: .shared) }
                    close()
                }
                .id(session.id)
                .environment(model)
                .font(.gsf(17))
                .transition(.opacity.combined(with: .offset(y: 80)))
            }
        }
    }

    private func close() {
        withAnimation(Yoin.spatial) { model.friendsPrompt = nil }
    }

    private static func initialPicks(_ session: FriendsPromptSession) -> [OpenInLink.Service] {
        #if DEBUG
        // `-friendsPicks QQMusic,Spotify` (QA shots): the page opens with these picked.
        if !session.persists, let list = UserDefaults.standard.string(forKey: "friendsPicks") {
            return list.split(separator: ",").compactMap { OpenInLink.Service(storageName: String($0)) }
        }
        #endif
        return FriendsAppsStore.shared.friendsApps
    }
}
