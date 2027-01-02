import SwiftUI
import YoinShared

/// What the page and iOS's Live Activity of a run say alike (Android's MemoryTransferService texts).
@MainActor
enum TransferCopy {
    static func waiting(_ reason: PauseReason, _ target: String) -> String {
        reason == .limited ? SyncCopy.s("settings_xfer_waiting_limited", target) : SyncCopy.s("settings_xfer_waiting_offline")
    }

    static func stopped(_ record: TransferRecord) -> String {
        switch record.stoppedBy {
        case .some(.limited): SyncCopy.s("settings_xfer_stopped_limited", record.target.name)
        case .some(.offline): SyncCopy.s("settings_xfer_stopped_offline")
        case .some(.signedout): SyncCopy.s("settings_xfer_stopped_signed_out", record.target.name)
        default: SyncCopy.s("settings_xfer_stopped_kept")
        }
    }

    static func doneTitle(_ record: TransferRecord) -> String {
        record.total == 0 ? SyncCopy.s("settings_xfer_nothing_new") : SyncCopy.plural("settings_xfer_moved", Int(record.moved))
    }

    static func doneBody(_ record: TransferRecord) -> String {
        record.stays > 0 ? SyncCopy.s("settings_xfer_left", Int(record.stays), record.source.name)
            : SyncCopy.s("settings_xfer_done_kept", record.source.name)
    }

    static func activity(_ state: TransferRunState) -> TransferActivityText {
        let record = state.record
        let done = Int(record.done), total = Int(record.total)
        let (title, subtitle): (String, String) = switch record.phase {
        case .running:
            (SyncCopy.s("settings_xfer_running", record.target.name),
             state.waiting.map { waiting($0, record.target.name) }
                 ?? (total > 0 ? SyncCopy.s("settings_xfer_progress", done, total) : SyncCopy.s("settings_xfer_from", record.source.name)))
        case .stopped: (SyncCopy.s("settings_xfer_stopped"), stopped(record))
        default: (doneTitle(record), doneBody(record))
        }
        return TransferActivityText(title: title, subtitle: subtitle, done: done, total: total)
    }
}

/// 转移 Memories (YOI-248; Android TransferViewModel): choose two accounts, one tap, and the run does the rest
/// (`MemoryTransfers`, which lives on without this page). Opened while one runs, or with a result not yet closed,
/// the page shows that. The unsure ones are looked at afterwards, if at all.
@MainActor
@Observable
final class TransferFlowModel {
    enum Step: Int { case loading, choose, running, stopped, done, review }

    struct Account: Identifiable, Equatable {
        var id: String
        var source: YoinTransferSource
        var account: TransferAccount
        var counts: CloudScopeCounts? = nil
        var cloudOnly: Bool
        var isBackup: Bool = false
        var fromDevice: String?
        var hint: String?

        static func == (a: Account, b: Account) -> Bool { a.id == b.id && a.counts == b.counts }
    }

    /// Where a transfer starts (Android TransferArgs): a source or target the entry already knows.
    struct Args: Hashable {
        var sourceProfileId: String?
        var sourceCloudScope: String?
        var targetProfileId: String?
    }

    /// One song or album that stayed: [chosen] among what the target offers, copied only when [checked].
    struct Row: Identifiable {
        let id: String
        let item: LeftRecord
        let choices: [ChoiceRecord]
        var chosen = 0
        var checked = false

        var unsure: Bool { !choices.isEmpty }
        var choice: ChoiceRecord? { choices.indices.contains(chosen) ? choices[chosen] : nil }

        init(_ item: LeftRecord) {
            id = item.key
            self.item = item
            choices = item.choices
        }
    }

    private(set) var accounts: [Account] = []
    private(set) var backupAccounts: [Account] = []
    private(set) var backupFileName: String?
    private(set) var backupError: Portability.ReadFailure?
    private(set) var loadingBackup = false
    private(set) var sourceKey: String?
    private(set) var targetKey: String?
    /// Both accounts are clear: the page shows the pair instead of the lists to pick from.
    private(set) var paired = false
    /// The review's rows, the unsure ones first; empty elsewhere.
    private(set) var rows: [Row] = []
    private(set) var cleaned = false
    private(set) var cleaning = false
    private(set) var cloudSyncOn = false
    /// A passing line (Android's snackbar): cleaned, couldn't clean, the backup couldn't be kept.
    private(set) var notice: String?

    private var accountsRead = false
    private var reviewing = false
    /// What the page showed when it was closed: it keeps it while it goes.
    private var closing: TransferRunState?
    private var loading = false
    private var backupData: Data?
    private let args: Args
    private let sync: CloudSync
    private let transfers: MemoryTransfers

    init(args: Args = Args(), sync: CloudSync = .shared, transfers: MemoryTransfers = .shared) {
        self.args = args
        self.sync = sync
        self.transfers = transfers
    }

    /// The run, or what came of it; nil while choosing.
    var run: TransferRunState? { closing ?? transfers.state }
    var record: TransferRecord? { run?.record }
    var finishing: Bool { closing != nil }

    var step: Step {
        guard let run else { return accountsRead ? .choose : .loading }
        if run.running || run.settling { return .running }
        if run.record.phase == .stopped { return .stopped }
        return reviewing ? .review : .done
    }

    var sources: [Account] { accounts + backupAccounts }
    var source: Account? { sources.first { $0.id == sourceKey } }
    var target: Account? { accounts.first { $0.id == targetKey } }
    /// Profiles on this device other than the source.
    var targets: [Account] { accounts.filter { $0.account.localProfileId != nil && $0.id != sourceKey } }
    var canStart: Bool { source != nil && target != nil }
    /// Both accounts are on this device: the pair can go the other way too.
    var canSwap: Bool { source?.isBackup == false && source?.account.localProfileId != nil && target != nil }
    var picked: Int { rows.count(where: \.checked) }

    /// Nothing is left in the source account: only then is its cloud data offered for removal.
    var cleanable: Bool {
        guard let record, record.phase == .done, record.stays == 0, record.total > 0, !record.source.backup else { return false }
        return cloudSyncOn && !cleaned && !cleaning && BackupFormat.shared.isSyncScope(scope: record.source.scope)
    }

    static func localKey(_ profileId: String) -> String { "local:\(profileId)" }
    static func cloudKey(_ scope: String) -> String { "cloud:\(scope)" }
    static func backupKey(_ scope: String) -> String { "backup:\(scope)" }

    // MARK: Accounts

    func load() async {
        guard !accountsRead, !loading else { return }
        loading = true
        defer { loading = false }
        transfers.restore()
        dropOthersResult()
        let cloudRows = Dictionary(sync.state.cloudOnlyAccounts.map { ($0.syncProfileId, $0) }, uniquingKeysWith: { a, _ in a })
        var list = (await fetch()).map { s, counts -> Account in
            let cloud = s.kind == .cloudAccount ? cloudRows[s.account.scope] : nil
            return Account(id: s.kind == .localProfile ? Self.localKey(s.account.localProfileId ?? "") : Self.cloudKey(s.account.scope),
                           source: s, account: s.account, counts: counts, cloudOnly: s.kind == .cloudAccount,
                           fromDevice: cloud?.fromDeviceName, hint: cloud?.hint)
        }
        // A preset cloud source the list doesn't name (its descriptor not in the replica yet): read it anyway.
        if let scope = args.sourceCloudScope, !list.contains(where: { $0.id == Self.cloudKey(scope) }) {
            let row = cloudRows[scope]
            let account = TransferAccount(scope: scope, provider: row?.provider ?? "unknown", displayName: row?.displayName ?? scope,
                                          serverKey: nil, localProfileId: nil)
            list.append(Account(id: Self.cloudKey(scope), source: YoinTransferSource(kind: .cloudAccount, account: account),
                                account: account, counts: nil, cloudOnly: true, fromDevice: nil, hint: nil))
        }
        dropOthersResult()
        accounts = list
        cloudSyncOn = sync.state.phase.enabled
        (sourceKey, targetKey) = Self.preset(list, args: args, active: AppModel.shared.profiles.activeId)
        paired = sourceKey != nil && targetKey != nil
        accountsRead = true
    }

    /// The result of another pair doesn't stand in the way of the one the entry asks for.
    private func dropOthersResult() {
        guard let state = transfers.state, !transfers.isRunning, !isPreset(state.record.source) else { return }
        transfers.dismiss()
    }

    private func fetch() async -> [(YoinTransferSource, CloudScopeCounts?)] {
        (try? await sync.withBackup { facade in
            var out: [(YoinTransferSource, CloudScopeCounts?)] = []
            for s in try await facade.transferSources() {
                out.append((s, (try? await facade.memoryItems(source: s, backup: nil)).map(CloudScopeCounts.of)))
            }
            return out
        }) ?? []
    }

    private func isPreset(_ source: TransferParty) -> Bool {
        if let id = args.sourceProfileId { return source.profileId == id }
        if let scope = args.sourceCloudScope { return source.scope == scope && source.profileId == nil }
        return true
    }

    /// What the entry asks for, completed where only one answer fits; the account in use is where Memories go.
    static func preset(_ accounts: [Account], args: Args, active: String?) -> (source: String?, target: String?) {
        func valid(_ key: String?) -> String? { accounts.contains { $0.id == key } ? key : nil }
        let source = valid(args.sourceProfileId.map(localKey) ?? args.sourceCloudScope.map(cloudKey))
        let others = accounts.filter { $0.account.localProfileId != nil && $0.id != source }
        var target = valid(args.targetProfileId.map(localKey))
        if target == source { target = nil }
        target = target ?? (others.count == 1 ? others[0].id : nil) ?? others.first { $0.account.localProfileId == active }?.id
            ?? (accounts.count == 2 ? others.first?.id : nil)
        guard source == nil, let target else { return (source, target) }
        let rest = accounts.filter { $0.id != target }
        return (rest.count == 1 ? rest[0].id : nil, target)
    }

    /// An account was added meanwhile (the target list's "Add account…"): list it, keep what was chosen.
    func reloadAccounts() async {
        guard accountsRead, step == .choose else { return }
        for (s, counts) in await fetch() where s.kind == .localProfile {
            let key = Self.localKey(s.account.localProfileId ?? "")
            guard !accounts.contains(where: { $0.id == key }) else { continue }
            accounts.append(Account(id: key, source: s, account: s.account, counts: counts, cloudOnly: false, fromDevice: nil, hint: nil))
        }
    }

    // MARK: A backup file as the source (iOS)

    func loadBackupFile(_ url: URL) async {
        guard step == .choose, !loadingBackup else { return }
        let scoped = url.startAccessingSecurityScopedResource()
        let data = try? Data(contentsOf: url)
        if scoped { url.stopAccessingSecurityScopedResource() }
        guard let data else {
            backupError = .unreadable
            return
        }
        await loadBackupData(data, fileName: url.lastPathComponent)
    }

    func loadBackupData(_ data: Data, fileName: String) async {
        loadingBackup = true
        backupError = nil
        defer { loadingBackup = false }
        let outcome = try? await sync.withBackup { facade -> Result<[Account], Portability.ReadFailure> in
            switch Portability.read(data, with: facade) {
            case .failure(let error): return .failure(error)
            case .success(let parsed):
                var out: [Account] = []
                for s in facade.transferSourcesOf(backup: parsed) {
                    let counts = (try? await facade.memoryItems(source: s, backup: parsed)).map(CloudScopeCounts.of)
                    out.append(Account(id: Self.backupKey(s.account.scope), source: s, account: s.account, counts: counts,
                                       cloudOnly: false, isBackup: true, fromDevice: nil, hint: fileName))
                }
                return .success(out)
            }
        }
        switch outcome ?? .failure(.unreadable) {
        case .failure(let error): backupError = error
        case .success(let loaded):
            backupData = data
            backupFileName = fileName
            backupAccounts = loaded
            if let key = sourceKey, key.hasPrefix("backup:"), !loaded.contains(where: { $0.id == key }) { sourceKey = nil }
            if loaded.count == 1 { pickSource(loaded[0].id) }
        }
    }

    // MARK: Choosing

    func pickSource(_ key: String) {
        guard step == .choose else { return }
        sourceKey = key
        if targetKey == key { targetKey = nil }
    }

    func pickTarget(_ key: String) {
        guard step == .choose, targets.contains(where: { $0.id == key }) else { return }
        targetKey = key
    }

    /// The pair the other way round.
    func swap() {
        guard step == .choose, canSwap else { return }
        (sourceKey, targetKey) = (targetKey, sourceKey)
    }

    /// Other accounts than the preset pair, or a backup file.
    func pickOthers() {
        guard step == .choose else { return }
        paired = false
    }

    // MARK: The run

    func start() {
        guard step == .choose, let source, let target else { return }
        if source.isBackup {
            guard let backupData, transfers.start(backup: backupData, source: source.account, target: target.account) else {
                return say(SyncCopy.s("settings_xfer_read_failed", source.account.displayName))
            }
        } else {
            transfers.start(source: source.account, target: target.account)
        }
    }

    func stop() { transfers.stop() }

    /// Goes on where it stopped; after a finished run, looks again for what stayed.
    func resume() { transfers.resume() }

    /// A stopped run given up: choose again. What was copied stays.
    func chooseAgain() {
        guard step == .stopped, let record else { return }
        func key(_ party: TransferParty) -> String? {
            sources.first { a in
                if party.backup { return a.isBackup && a.account.scope == party.scope }
                if let id = party.profileId { return a.account.localProfileId == id }
                return a.cloudOnly && a.account.scope == party.scope
            }?.id
        }
        sourceKey = key(record.source)
        targetKey = key(record.target)
        paired = false
        transfers.dismiss()
    }

    // MARK: What stayed

    func review() {
        guard step == .done, let record else { return }
        let all = record.left.map(Row.init)
        rows = all.filter(\.unsure) + all.filter { !$0.unsure }
        reviewing = true
    }

    func setChecked(_ id: String, _ checked: Bool) {
        guard step == .review, let i = rows.firstIndex(where: { $0.id == id }), rows[i].unsure else { return }
        rows[i].checked = checked
    }

    /// Picking a candidate is consent: the row is checked.
    func choose(_ id: String, _ index: Int) {
        guard step == .review, let i = rows.firstIndex(where: { $0.id == id }), rows[i].choices.indices.contains(index) else { return }
        rows[i].chosen = index
        rows[i].checked = true
    }

    /// The review's button: what was picked is copied now, the rest stays.
    func copyPicked() {
        guard step == .review, picked > 0 else { return }
        let picks = Dictionary(rows.filter(\.checked).compactMap { row in row.choice.map { (row.id, $0) } }, uniquingKeysWith: { a, _ in a })
        closeReview()
        transfers.settle(picks)
    }

    private func closeReview() {
        reviewing = false
        rows = []
    }

    // MARK: Leaving

    /// The review goes back to the result; leaving a result with nothing left to decide closes it.
    var holdsBack: Bool { step == .review || step == .done }

    /// Back inside the flow; false = close the page (a run goes on without it).
    func back() -> Bool {
        if step == .review {
            closeReview()
            return true
        }
        // With unsure ones the result waits for the next visit.
        if step == .done, record?.unsure == 0 { close() }
        return false
    }

    /// Done: the result was seen.
    func finish() {
        guard step == .done else { return }
        close()
    }

    private func close() {
        guard closing == nil else { return }
        closing = transfers.state
        transfers.dismiss()
    }

    /// The done page's "remove the original's cloud data", after its confirmation.
    func cleanSource() {
        guard cleanable, let source = record?.source else { return }
        cleaning = true
        Task {
            let ok = await sync.removeAccountFromCloud(source.scope)
            cleaning = false
            cleaned = cleaned || ok
            say(SyncCopy.s(ok ? "settings_xfer_cleaned" : "settings_sync_remove_failed", source.name))
        }
    }

    private func say(_ text: String) {
        notice = text
        Task {
            try? await Task.sleep(for: .seconds(3))
            if notice == text { notice = nil }
        }
    }

    #if DEBUG
    /// Screenshots and tests: a page set by hand; nothing is read or copied.
    func show(accounts: [Account], source: String?, target: String?, paired: Bool = true, run: TransferRunState? = nil,
              review: Bool = false, cloudSyncOn: Bool = false) {
        self.accounts = accounts
        sourceKey = source
        targetKey = target
        self.paired = paired
        self.cloudSyncOn = cloudSyncOn
        accountsRead = true
        transfers.show(run)
        if review { self.review() }
    }
    #endif
}
