import SwiftUI
import YoinShared

/// A Subsonic account's own settings (a Plex one's: quality and spatial audio), at the bottom of its page (ServiceSetupView): settings that
/// belong to one service live on that account's page, never in global Settings (51, 2026-11-04 /
/// 11-06). Stream quality per network, and Downloads (a Subsonic server's songs kept on the device).
/// Same stores and keys as when they were in Settings, so the choices carry over.
///
/// Drawn in ServerSettingsView's Pixel style: primary group label 8 in, each row its own
/// surfaceBright segment (20 outer / 4 inner corners).
struct SubsonicAccountSettings: View {
    var app: CoverScheme
    var row: Color
    /// Downloads come from the account in use.
    var showsDownloads: Bool
    /// Plex sends no ReplayGain.
    var showsLeveling = true

    @Environment(AppModel.self) private var model
    @State private var quality = StreamQualityStore.load()
    /// The quality row whose choices are open under it, if any.
    @State private var qualityOpen: QualityNetwork?

    /// Android Settings › Playback quality: one choice per network.
    enum QualityNetwork: Hashable {
        case wifi, mobile
        var title: String {
            switch self {
            case .wifi: String(localized: "Wi\u{2011}Fi")
            case .mobile: String(localized: "Mobile data")
            }
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 28) {
            qualityGroup
            if showsLeveling { levelingGroup }
            spatialGroup
            if showsDownloads {
                VStack(alignment: .leading, spacing: 8) {
                    label(String(localized: "Downloads"))
                    DownloadsEntryRow(app: app, row: row, shape: CloudSyncView.segment(0, 1))
                }
            }
        }
        .animation(Yoin.spatial, value: qualityOpen)
        .animation(Yoin.effects, value: quality)
    }

    /// A row of the quality group. Each keeps its own identity, so what is under an opened network slides down.
    enum QualityRow: Hashable {
        case network(QualityNetwork)
        case choice(QualityNetwork, String)

        static func rows(open: QualityNetwork?) -> [QualityRow] {
            [QualityNetwork.wifi, .mobile].flatMap { network in
                [.network(network)] + (open == network ? StreamQuality.companion.all.map { .choice(network, $0.key) } : [])
            }
        }
    }

    private var qualityGroup: some View {
        group(String(localized: "Stream quality"), ids: QualityRow.rows(open: qualityOpen)) { id in
            switch id {
            case .network(let network): qualityRow(network)
            case .choice(let network, let key):
                if let choice = StreamQuality.companion.all.first(where: { $0.key == key }) { qualityChoice(choice, for: network) }
            }
        }
    }

    /// Android Settings › Playback › Volume leveling (#139): one choice, applied at once, to the song playing
    /// too. Only songs the server tagged with ReplayGain change.
    private var levelingGroup: some View {
        let leveling = ReplayGainSettings.shared
        return VolumeLevelingGroup(app: app, row: row, mode: leveling.mode) { mode in
            withAnimation(Yoin.effects) { leveling.mode = mode }
        }
    }

    /// Android Settings › Spatial audio: 5.1 / 7.1 files spatialized on headphones that support it. The
    /// switch says what a 5.1 song would get right now, on the output in use; what the setting covers sits
    /// under the group.
    private var spatialGroup: some View {
        let s = ReplayGainSettings.shared
        let status = Self.spatialStatus(settingOn: s.spatializeMultichannel,
                                        outputSpatializes: SpatialAudioMonitor.shared.outputSpatializes)
        return VStack(alignment: .leading, spacing: 8) {
            group(String(localized: "Spatial audio"), ids: [0]) { _ in
                Toggle(isOn: Binding(get: { s.spatializeMultichannel },
                                              set: { on in withAnimation(Yoin.effects) { s.spatializeMultichannel = on } })) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Spatialize 5.1 and 7.1 songs").yoinRole(Tokens.type.bodyLarge).foregroundStyle(app.onSurface)
                        Text(status)
                            .yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
                            .contentTransition(.opacity)
                            .animation(Yoin.effects, value: status)
                    }
                }
                .tint(app.primary)
                .padding(.horizontal, 16)
                .padding(.vertical, 14)
            }
            Text("Only for songs that are 5.1 or 7.1 files, played as the original. Stereo songs aren't changed.")
                .yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
                .padding(.horizontal, 8)
        }
    }

    /// Android `spatialAudioStatus`, as far as iOS tells: off by choice, on and spatialized on this output, or
    /// ready for headphones with Spatial Audio (iOS says it per output, switched per headset; it doesn't say
    /// whether the head is tracked).
    nonisolated static func spatialStatus(settingOn: Bool, outputSpatializes: Bool) -> String {
        guard settingOn else { return String(localized: "Off. Multichannel songs play folded down to stereo.") }
        return outputSpatializes
            ? String(localized: "On. Multichannel songs are spatialized on this output.")
            : String(localized: "Ready. The current output can't be spatialized; it starts on headphones that support spatial audio.")
    }

    private func selected(_ network: QualityNetwork) -> StreamQuality {
        network == .wifi ? quality.wifi : quality.mobile
    }

    /// Android Settings › Playback quality, as two rows (Wi‑Fi, Mobile data):
    /// each shows its choice; a tap opens Android's five choices right under
    /// it. Auto follows the output (wired Original, Bluetooth 320 kbps,
    /// speaker 192 kbps). The next song opened plays at the new choice.
    private func qualityRow(_ network: QualityNetwork) -> some View {
        let open = qualityOpen == network
        return Button { qualityOpen = open ? nil : network } label: {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(network.title)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(app.onSurface)
                    Text(selected(network).localizedLabel)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                        .contentTransition(.opacity)
                }
                Spacer(minLength: 16)
                YoinIcon("chevron_down", size: 20)
                    .foregroundStyle(app.onSurfaceVariant)
                    .rotationEffect(.degrees(open ? 180 : 0))
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityLabel(network.title)
        .accessibilityValue(selected(network).localizedLabel)
    }

    private func qualityChoice(_ choice: StreamQuality, for network: QualityNetwork) -> some View {
        let isSelected = choice == selected(network)
        return Button {
            guard !isSelected else { return }
            switch network {
            case .wifi: StreamQualityStore.setWifi(choice)
            case .mobile: StreamQualityStore.setMobile(choice)
            }
            quality = StreamQualityStore.load()
            model.player.streamQualityDidChange()
        } label: {
            HStack(spacing: 16) {
                ZStack {
                    Circle().strokeBorder(isSelected ? app.primary : app.onSurfaceVariant, lineWidth: 2)
                    Circle().fill(app.primary).padding(5).scaleEffect(isSelected ? 1 : 0.01).opacity(isSelected ? 1 : 0)
                }
                .frame(width: 20, height: 20)
                .padding(.horizontal, 2)
                VStack(alignment: .leading, spacing: 2) {
                    Text(choice.localizedLabel)
                        .yoinRole(Tokens.type.titleMedium)
                        .foregroundStyle(app.onSurface)
                    if choice == .auto_ {
                        Text(AudioOutputKind.localizedAutoDetail)
                            .yoinRole(Tokens.type.bodyMedium)
                            .foregroundStyle(app.onSurfaceVariant)
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
    }

    private func label(_ title: String) -> some View {
        Text(title)
            .yoinRole(Tokens.type.labelLarge)
            .foregroundStyle(app.primary)
            .padding(.horizontal, 8)
            .accessibilityAddTraits(.isHeader)
    }

    private func group<ID: Hashable, Row: View>(_ title: String, ids: [ID],
                                                @ViewBuilder content: @escaping (ID) -> Row) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            label(title)
            VStack(spacing: 2) {
                ForEach(Array(ids.enumerated()), id: \.element) { i, id in
                    content(id)
                        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                        .background(row, in: CloudSyncView.segment(i, ids.count))
                        .transition(.opacity)
                }
            }
            // An opened network's choices are at their final places at once: the group's moving edge uncovers them.
            .clipped()
        }
    }
}

/// Volume leveling's choices as the Subsonic account's page draws them (its label, then a row each, Pixel style):
/// the page passes Yoin's choice, the VolumeLeveling tip's demo phone one of its own (Android
/// VolumeLevelingPageBody). Each row is named `leveling-<mode>` for the demo's touch.
struct VolumeLevelingGroup: View {
    var app: CoverScheme
    var row: Color
    var mode: ReplayGainMode
    var onPick: (ReplayGainMode) -> Void

    var body: some View {
        let modes = ReplayGainMode.allCases
        VStack(alignment: .leading, spacing: 8) {
            Text("Volume leveling")
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(app.primary)
                .padding(.horizontal, 8)
                .accessibilityAddTraits(.isHeader)
            VStack(spacing: 2) {
                ForEach(Array(modes.enumerated()), id: \.element) { i, m in
                    choice(m)
                        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                        .background(row, in: CloudSyncView.segment(i, modes.count))
                        .demoTarget("leveling-\(m.rawValue)")
                }
            }
        }
    }

    private func choice(_ m: ReplayGainMode) -> some View {
        let on = mode == m
        return Button { onPick(m) } label: {
            HStack(spacing: 16) {
                ZStack {
                    Circle().strokeBorder(on ? app.primary : app.onSurfaceVariant, lineWidth: 2)
                    Circle().fill(app.primary).padding(5).scaleEffect(on ? 1 : 0.01).opacity(on ? 1 : 0)
                }
                .frame(width: 20, height: 20)
                .padding(.horizontal, 2)
                Text(m.label).yoinRole(Tokens.type.titleMedium).foregroundStyle(app.onSurface)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
    }
}

extension StreamQuality {
    /// The shared label in the listener's language (Android strings_stream_quality.xml): Auto and Original
    /// are words, the kbps choices read the same everywhere.
    var localizedLabel: String {
        switch self {
        case .auto_: String(localized: "Auto")
        case .original: String(localized: "Original")
        default: label
        }
    }
}

extension AudioOutputKind {
    /// What Auto picks on each output (Android settings_stream_quality_auto_detail), in the listener's language.
    static var localizedAutoDetail: String {
        String(localized: "Wired \(AudioOutputKind.wired.autoQuality.localizedLabel)   Bluetooth \(AudioOutputKind.bluetooth.autoQuality.localizedLabel)   Speaker \(AudioOutputKind.speaker.autoQuality.localizedLabel)")
    }
}
