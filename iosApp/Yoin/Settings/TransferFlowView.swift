import SwiftUI
import UniformTypeIdentifiers
import YoinShared

/// The transfer flow's page (Android TransferFlow): the two accounts, the run, what came of it.
struct TransferFlowView: View {
    var model: TransferFlowModel

    @Environment(AppModel.self) private var app
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var confirmClean = false
    @State private var addAccount = false
    @State private var pickBackupFile = false
    @State private var expanded: String?
    /// Thousands may have stayed: the review's rows come in portions.
    @State private var limit = Self.portion
    /// This page's claim on the edge swipe (AlbumPopGate): from the review it goes back to the result.
    @State private var gateID = UUID()

    private static let portion = 60

    private var s: CoverScheme { BackupTexts.scheme(app, colorScheme) }
    private var kit: SyncFlowKit { SyncFlowKit(app: s, dark: colorScheme == .dark) }

    var body: some View {
        let step = model.step
        SyncFlowPage(app: s, close: step != .review, hasFooter: hasFooter, onBack: back) {
            VStack(alignment: .leading, spacing: 0) { stepContent(step) }
                .id(step)
                .transition(.opacity)
            if let notice = model.notice {
                Text(notice)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(s.inverseOnSurface)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(s.inverseSurface, in: .rect(cornerRadius: 12, style: .continuous))
                    .padding(.top, 16)
                    .transition(.opacity)
            }
        } footer: {
            footer(step)
        }
        .animation(Yoin.spatial, value: step)
        .animation(Yoin.effects, value: model.notice)
        .task { await model.load() }
        // There the swipe does what the back button does, not a pop that skips it.
        .onAppear {
            AlbumPopGate.claim(model.holdsBack, by: gateID) { state, dx, vx in
                if state == .ended, Self.swipedBack(dx, vx) { back() }
            }
        }
        .onDisappear { AlbumPopGate.release(by: gateID) }
        .onChange(of: model.holdsBack) { _, holds in AlbumPopGate.set(holds, by: gateID) }
        .onChange(of: step) { _, _ in
            expanded = nil
            limit = Self.portion
        }
        .navigationDestination(isPresented: $addAccount) { ServiceSetupView(request: ServiceSetupRequest()) }
        .fileImporter(isPresented: $pickBackupFile, allowedContentTypes: [.zip, .data]) { result in
            if case .success(let url) = result { Task { await model.loadBackupFile(url) } }
        }
        .onChange(of: app.profiles.profiles.map(\.id)) { _, _ in Task { await model.reloadAccounts() } }
        .alert(SyncCopy.s("settings_xfer_clean_title", sourceName), isPresented: $confirmClean) {
            Button(SyncCopy.s("settings_xfer_clean_later"), role: .cancel) {}
            Button(SyncCopy.s("settings_xfer_clean_now"), role: .destructive) { model.cleanSource() }
        } message: {
            Text(SyncCopy.s("settings_xfer_clean_body", sourceName, SyncCopy.s("settings_sync_remove_all_data"),
                            model.record?.target.name ?? ""))
        }
    }

    private var sourceName: String { model.record?.source.name ?? "" }

    /// A swipe from the edge far or fast enough to mean back.
    static func swipedBack(_ dx: CGFloat, _ vx: CGFloat) -> Bool { dx > 80 || (dx > 20 && vx > 500) }

    private func back() {
        if !model.back() { dismiss() }
    }

    // MARK: Footer

    private var hasFooter: Bool {
        switch model.step {
        case .loading: false
        case .running: model.run?.settling != true
        default: true
        }
    }

    @ViewBuilder private func footer(_ step: TransferFlowModel.Step) -> some View {
        switch step {
        case .loading: EmptyView()
        case .choose:
            // Always a way to the lists from a pair: a backup file can be the source, too.
            kit.flowButtons(SyncCopy.s("settings_xfer_start"), enabled: model.canStart,
                            secondary: model.paired ? SyncCopy.s("settings_xfer_change") : nil,
                            onSecondary: { withAnimation(Yoin.spatial) { model.pickOthers() } }) { model.start() }
        case .running:
            kit.flowButtons(SyncCopy.s("settings_xfer_stop"), quiet: true) { model.stop() }
        case .stopped:
            kit.flowButtons(SyncCopy.s("settings_xfer_resume"), secondary: SyncCopy.s("settings_xfer_change"),
                            onSecondary: { model.chooseAgain() }) { model.resume() }
        case .done:
            kit.flowButtons(SyncCopy.s("settings_sync_done"), enabled: !model.finishing,
                            secondary: (model.record?.notFound ?? 0) > 0 ? SyncCopy.s("settings_sync_try_again") : nil,
                            onSecondary: { model.resume() }) {
                model.finish()
                dismiss()
            }
        case .review:
            kit.flowButtons(SyncCopy.s("settings_xfer_start"), enabled: model.picked > 0,
                            badge: model.picked > 0 ? model.picked : nil) { model.copyPicked() }
        }
    }

    // MARK: Steps

    @ViewBuilder private func stepContent(_ step: TransferFlowModel.Step) -> some View {
        switch step {
        case .loading: SyncProgressHero(app: s)
        case .choose: chooseStep
        case .running: runningStep
        case .stopped: stoppedStep
        case .done: doneStep
        case .review: reviewStep
        }
    }

    /// The two accounts: as a pair when they are clear, else as two lists to pick from.
    private var chooseStep: some View {
        VStack(alignment: .leading, spacing: 8) {
            if model.paired, let source = model.source, let target = model.target {
                pairCard(source, target)
            } else {
                accountLists
            }
            if let source = model.source {
                kit.note("info", SyncCopy.s("settings_xfer_copy_only", source.account.displayName))
            }
        }
        .padding(.top, 8)
    }

    private var accountLists: some View {
        VStack(alignment: .leading, spacing: 28) {
            VStack(alignment: .leading, spacing: 8) {
                kit.group(SyncCopy.s("settings_xfer_source_group"), rows: model.sources.map { a in
                    AnyView(accountPick(a, selected: model.sourceKey == a.id) { model.pickSource(a.id) })
                } + [AnyView(backupRow)])
                if let error = model.backupError {
                    kit.note("info", BackupFlowView.readFailureTitle(error))
                } else if model.backupFileName != nil, model.backupAccounts.isEmpty {
                    kit.note("info", SyncCopy.s("settings_sync_no_data"))
                }
            }
            kit.group(SyncCopy.s("settings_xfer_target_group"), rows: model.targets.map { a in
                AnyView(accountPick(a, selected: model.targetKey == a.id) { model.pickTarget(a.id) })
            } + [AnyView(Button { addAccount = true } label: {
                kit.item("person_add", SyncCopy.s("settings_xfer_add_account"), summary: SyncCopy.s("settings_xfer_add_account_summary"))
                    .contentShape(.rect)
            }.buttonStyle(PressScale()))])
        }
    }

    /// The accounts of an exported backup can be the source, too.
    private var backupRow: some View {
        Button { pickBackupFile = true } label: {
            kit.item("folder", SyncCopy.s(model.backupAccounts.isEmpty ? "settings_xfer_backup_pick" : "settings_xfer_backup_change"),
                     summary: model.backupFileName ?? SyncCopy.s("settings_xfer_backup_summary")) {
                if model.loadingBackup {
                    ProgressView().controlSize(.small)
                } else {
                    chevron
                }
            }
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .disabled(model.loadingBackup)
    }

    private var chevron: some View { YoinIcon("chevron_right", size: 20).foregroundStyle(s.onSurfaceVariant) }

    /// A radio row for an account: glyph, name (Cloud only / Backup), service line, item counts.
    private func accountPick(_ a: TransferFlowModel.Account, selected: Bool,
                             action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                kit.accountGlyph(a.account.provider)
                VStack(alignment: .leading, spacing: 2) {
                    SyncMetaFlow(spacing: 8, lineSpacing: 2) {
                        Text(a.account.displayName).yoinRole(Tokens.type.titleMedium).foregroundStyle(s.onSurface)
                        if a.isBackup {
                            kit.pill(SyncCopy.s("settings_xfer_backup_badge"), container: s.secondaryContainer, content: s.onSecondaryContainer)
                        } else if a.cloudOnly {
                            kit.pill(SyncCopy.s("settings_sync_cloud_only"), container: s.secondaryContainer, content: s.onSecondaryContainer)
                        }
                    }
                    let line = ImportReviewView.accountLine(provider: a.account.provider, name: a.account.displayName,
                                                            hint: a.hint, fromDevice: a.fromDevice)
                    if !line.isEmpty { kit.metaLine(line) }
                    if let counts = a.counts {
                        let stats = CloudDataCopy.scopeStatGroups(counts)
                        if stats.isEmpty {
                            Text(SyncCopy.s("settings_sync_no_data"))
                                .yoinRole(Tokens.type.bodySmall)
                                .foregroundStyle(s.onSurfaceVariant.opacity(0.6))
                        } else {
                            kit.metaLine(stats, style: Tokens.type.bodySmall)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                ZStack {
                    Circle().strokeBorder(selected ? s.primary : s.outline, lineWidth: 2)
                    Circle().fill(s.primary).padding(6).scaleEffect(selected ? 1 : 0.01).opacity(selected ? 1 : 0)
                }
                .frame(width: 22, height: 22)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .background(selected ? s.secondaryContainer : Color.clear)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .animation(Yoin.effects, value: selected)
        .sensoryFeedback(.selection, trigger: selected)
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }

    private func pairCard(_ source: TransferFlowModel.Account, _ target: TransferFlowModel.Account) -> some View {
        let stats = source.counts.map(CloudDataCopy.scopeStatGroups) ?? []
        return kit.group(nil, rows: [AnyView(VStack(spacing: 16) {
            // Level with the two accounts' marks, whatever is written under them.
            HStack(alignment: .top, spacing: 8) {
                pairSide(source)
                if model.canSwap {
                    Button { withAnimation(Yoin.spatial) { model.swap() } } label: {
                        YoinIcon("forward", size: 24)
                            .foregroundStyle(s.onSecondaryContainer)
                            .frame(width: 48, height: 48)
                            .background(s.secondaryContainer, in: .circle)
                            .contentShape(.circle)
                    }
                    .buttonStyle(PressScale())
                    .padding(.top, 2)
                    .accessibilityLabel(SyncCopy.s("settings_xfer_swap"))
                    .sensoryFeedback(.selection, trigger: model.sourceKey)
                } else {
                    YoinIcon("forward", size: 28).foregroundStyle(s.primary).padding(.top, 12)
                }
                pairSide(target)
            }
            if !stats.isEmpty { kit.metaLine(stats) }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 20))])
    }

    private func pairSide(_ a: TransferFlowModel.Account) -> some View {
        let service = SyncCopy.service(a.account.provider)
        let subtitle: String? = a.cloudOnly ? SyncCopy.s("settings_sync_cloud_only") : a.isBackup ? SyncCopy.s("settings_xfer_backup_badge")
            : a.hint ?? (a.account.displayName.caseInsensitiveCompare(service) == .orderedSame ? nil : service)
        return VStack(spacing: 6) {
            kit.accountGlyph(a.account.provider, size: 52)
            Text(a.account.displayName).yoinRole(Tokens.type.titleMedium).foregroundStyle(s.onSurface)
                .multilineTextAlignment(.center).lineLimit(2)
            if let subtitle {
                Text(subtitle).yoinRole(Tokens.type.bodySmall).foregroundStyle(s.onSurfaceVariant).multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func serviceLine(_ provider: String, _ text: String) -> some View {
        HStack(spacing: 10) {
            kit.accountGlyph(provider)
            Text(text).yoinRole(Tokens.type.titleMedium).foregroundStyle(s.onSurfaceVariant).lineLimit(2)
        }
    }

    /// The run: how far it is, where to, and why it rests when it does. The page can be left.
    @ViewBuilder private var runningStep: some View {
        if let run = model.run {
            let record = run.record
            let known = record.total > 0 && !run.settling
            SyncProgressHero(app: s, progress: known ? Double(record.done) / Double(record.total) : nil,
                             count: known ? SyncCopy.s("settings_xfer_progress", Int(record.done), Int(record.total)) : nil) {
                VStack(spacing: 12) {
                    serviceLine(record.target.provider, SyncCopy.s("settings_xfer_running", record.target.name))
                    if !run.settling {
                        Text(run.waiting.map { TransferCopy.waiting($0, record.target.name) } ?? SyncCopy.s("settings_xfer_leave"))
                            .yoinRole(Tokens.type.bodyMedium)
                            .foregroundStyle(s.onSurfaceVariant)
                            .multilineTextAlignment(.center)
                            .contentTransition(.opacity)
                    }
                }
                .animation(Yoin.effects, value: run.waiting)
            }
        }
    }

    @ViewBuilder private var stoppedStep: some View {
        if let record = model.record {
            SyncOutcomeHero(app: s, icon: "pause_filled", title: SyncCopy.s("settings_xfer_stopped"), bodyText: TransferCopy.stopped(record)) {
                if record.total > 0 {
                    Text(SyncCopy.s("settings_xfer_progress", Int(record.done), Int(record.total)))
                        .yoinRole(Tokens.type.titleLarge)
                        .foregroundStyle(s.onSurface)
                }
            }
        }
    }

    /// What came of it: n transferred, m stay; the unsure ones open their review from here.
    @ViewBuilder private var doneStep: some View {
        if let record = model.record {
            VStack(alignment: .leading, spacing: 28) {
                SyncOutcomeHero(app: s, icon: "check", title: TransferCopy.doneTitle(record), bodyText: TransferCopy.doneBody(record))
                let left: [AnyView] = (record.unsure > 0 ? [AnyView(leftRow("search", SyncCopy.s("playlist_restore_to_check"), Int(record.unsure),
                                                                            summary: SyncCopy.s("settings_xfer_choose_match")))] : [])
                    + (record.notFound > 0 ? [AnyView(leftRow("music_note", SyncCopy.s("playlist_restore_not_found"), Int(record.notFound)))] : [])
                if !left.isEmpty { kit.group(nil, rows: left) }
                if model.cleanable {
                    kit.group(nil, rows: [AnyView(Button { confirmClean = true } label: {
                        kit.item("delete_sweep", SyncCopy.s("settings_xfer_clean"),
                                 summary: SyncCopy.s("settings_xfer_clean_summary", record.target.name, record.source.name)) { chevron }
                            .contentShape(.rect)
                    }.buttonStyle(PressScale()))])
                }
            }
        }
    }

    private func leftRow(_ icon: String, _ title: String, _ count: Int, summary: String? = nil) -> some View {
        Button { model.review() } label: {
            kit.item(icon, title, summary: summary) {
                HStack(spacing: 8) {
                    kit.metaLine([SyncCopy.stat("settings_sync_unit_count", count)], style: Tokens.type.bodyLarge, color: s.onSurface)
                    chevron
                }
                .fixedSize()
            }
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
    }

    // MARK: Review

    /// The songs and albums that stayed: the unsure ones with what the target offers, then what wasn't found.
    private var reviewStep: some View {
        let unsure = model.rows.count(where: \.unsure)
        let shown = model.rows.prefix(limit)
        return VStack(alignment: .leading, spacing: 28) {
            if unsure > 0 { leftGroup(SyncCopy.s("playlist_restore_to_check"), unsure, Array(shown.prefix(unsure))) }
            if shown.count > unsure {
                leftGroup(SyncCopy.s("playlist_restore_not_found"), model.rows.count - unsure, Array(shown.dropFirst(unsure)))
            }
            if model.rows.count > limit {
                Button(SyncCopy.s("settings_xfer_more")) { limit += Self.portion }
                    .font(.gsf(16, .medium))
                    .foregroundStyle(s.primary)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .buttonStyle(PressScale())
            }
        }
        .padding(.top, 8)
    }

    private func leftGroup(_ title: String, _ count: Int, _ rows: [TransferFlowModel.Row]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text(title).yoinRole(Tokens.type.titleMedium).foregroundStyle(s.primary).accessibilityAddTraits(.isHeader)
                Text("\(count)").yoinRole(Tokens.type.titleMedium).foregroundStyle(s.onSurfaceVariant)
            }
            .padding(.horizontal, 8)
            LazyVStack(spacing: 2) {
                ForEach(Array(rows.enumerated()), id: \.element.id) { i, row in
                    reviewRow(row).background(s.surfaceBright, in: CloudSyncView.segment(i, rows.count))
                }
            }
        }
    }

    /// One song or album that stayed, as playlist restore draws its rows (mark, name, what the target offers).
    private func reviewRow(_ row: TransferFlowModel.Row) -> some View {
        let open = row.unsure && expanded == row.id
        let title = row.item.title.flatMap { $0.isEmpty ? nil : $0 } ?? SyncCopy.s("settings_sync_unknown_song")
        let artist = row.item.artist ?? ""
        return VStack(spacing: 0) {
            HStack(spacing: 14) {
                Button {
                    model.setChecked(row.id, !row.checked)
                } label: {
                    ZStack {
                        Circle().fill(row.checked ? s.primary : Color.clear)
                        Circle().strokeBorder(row.checked ? s.primary : s.outline, lineWidth: 2)
                        if row.checked { YoinIcon("check", size: 18).foregroundStyle(s.onPrimary).transition(.scale) }
                    }
                    .frame(width: 28, height: 28)
                    .frame(width: 44, height: 44)
                    .contentShape(.circle)
                }
                .buttonStyle(.plain).pointerHighlight()
                .disabled(!row.unsure)
                .opacity(row.unsure ? 1 : 0.3)
                .sensoryFeedback(.selection, trigger: row.checked)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(s.onSurface).lineLimit(1)
                    if !artist.isEmpty {
                        Text(artist).yoinRole(Tokens.type.bodyMedium).foregroundStyle(s.onSurfaceVariant).lineLimit(1)
                    }
                    if row.unsure {
                        Text(row.checked ? "→ \(row.choice?.title ?? "")" : SyncCopy.s("settings_xfer_choose_match"))
                            .yoinRole(Tokens.type.bodyMedium).foregroundStyle(s.primary).lineLimit(1)
                    }
                }
                .opacity(row.unsure ? 1 : 0.6)
                Spacer(minLength: 8)
                if row.item.album {
                    kit.pill(String(localized: "Album"), container: s.surfaceContainerHighest, content: s.onSurfaceVariant)
                }
            }
            .padding(.leading, 4)
            .padding(.trailing, 16)
            .padding(.vertical, 6)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
            .onTapGesture {
                guard row.unsure else { return }
                withAnimation(Yoin.spatial) { expanded = open ? nil : row.id }
            }
            if open {
                VStack(spacing: 2) {
                    ForEach(Array(row.choices.enumerated()), id: \.offset) { i, c in
                        let chosen = i == row.chosen && row.checked
                        Button { model.choose(row.id, i) } label: {
                            HStack(spacing: 14) {
                                ZStack {
                                    Circle().strokeBorder(chosen ? s.primary : s.onSurfaceVariant, lineWidth: 2)
                                    Circle().fill(s.primary).padding(5).scaleEffect(chosen ? 1 : 0.01).opacity(chosen ? 1 : 0)
                                }
                                .frame(width: 20, height: 20)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(c.title ?? "").yoinRole(Tokens.type.bodyLarge).foregroundStyle(s.onSurface).lineLimit(1)
                                    Text([c.artist, c.album, c.durationSec.map { formatTime(Int($0.intValue)) }].compactMap { $0 }
                                        .joined(separator: "   "))
                                        .yoinRole(Tokens.type.bodyMedium).foregroundStyle(s.onSurfaceVariant).lineLimit(1)
                                }
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, 16)
                            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
                            .background(chosen ? s.secondaryContainer : s.surfaceContainer,
                                        in: CloudSyncView.segment(i, row.choices.count))
                            .contentShape(.rect)
                        }
                        .buttonStyle(.plain).pointerHighlight()
                        .animation(Yoin.effects, value: chosen)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.bottom, 12)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .clipped()
    }
}
