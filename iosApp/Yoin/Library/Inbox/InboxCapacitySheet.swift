import SwiftUI
import YoinShared

/// The Inbox's capacity page (Android InboxCapacityPage, presented as a sheet here): the oldest entry's cover
/// breaking up, what the free Inbox holds and that the oldest makes room, and OK. No price or unlock while there
/// is no purchase (`InboxRelease.showsPurchase`, owner 12-04). Debug builds: the unlimited switch.
struct InboxCapacitySheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var unlimited = InboxStore.shared.unlimited

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        let oldest = InboxStore.shared.items.last?.entry
        ScrollView {
            VStack(spacing: 0) {
                InboxCover(kind: oldest?.kind ?? .song,
                           palette: oldest.map { InboxCovers.palette($0, store: model.store, activeId: model.profiles.activeId) }
                               ?? AppleMusicMapping.palette(nil, key: "inbox"),
                           size: 148, stroke: scheme.onSurface)
                    .dotDissolve(0.42)
                Spacer().frame(height: 28)
                Text(InboxCopy.fullTitle)
                    .yoinRole(Tokens.type.headlineSmall)
                    .foregroundStyle(scheme.onSurface)
                    .multilineTextAlignment(.center)
                Spacer().frame(height: 12)
                Text(InboxCopy.fullBody(InboxCapacity.freeLimit))
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: 420)
                Spacer().frame(height: 36)
                Button { dismiss() } label: {
                    Text(InboxCopy.fullOK)
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.onPrimary)
                        .padding(.horizontal, 28)
                        .frame(height: 48)
                        .background(scheme.primary, in: .capsule)
                }
                .buttonStyle(PressScale())
                if InboxDebug.capacityLink {
                    Toggle(InboxCopy.debugUnlimited, isOn: $unlimited)
                        .font(.gsf(14))
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: 320)
                        .padding(.top, 32)
                        .onChange(of: unlimited) { _, on in InboxStore.shared.setDebugUnlimited(on) }
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 32)
            .frame(maxWidth: .infinity)
        }
        .safeAreaBar(edge: .top) {
            HStack {
                Button { dismiss() } label: {
                    YoinIcon("back", size: 22)
                        .foregroundStyle(scheme.onSurface)
                        .frame(width: 40, height: 40)
                        .contentShape(.circle)
                }
                .buttonStyle(.plain).pointerHighlight()
                .yGlassEffect(.regular.interactive(), in: .circle)
                .frame(width: 48, height: 48)
                .accessibilityLabel(InboxCopy.fullBack)
                Spacer()
            }
            .padding(.leading, 8)
            .padding(.vertical, 4)
            .topEdgeBlur(scheme.surface)
        }
        .background(scheme.surface.ignoresSafeArea())
    }
}
