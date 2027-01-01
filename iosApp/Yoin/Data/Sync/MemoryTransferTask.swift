import BackgroundTasks
import UIKit
import YoinShared

/*
 * 转移 Memories going on with Yoin left (YOI-248): iOS's own continued processing (BGContinuedProcessingTask), asked
 * for by the tap that starts a transfer. iOS shows it as a Live Activity of its own, with our title, subtitle and
 * progress, and a way to end it. There is no second activity of ours beside it.
 *
 * iOS may end it at any time, and says the same when the person does. Either way the run keeps its place: the process
 * sleeps, and with Yoin opened again the run goes on. Then without a Live Activity, until the next tap: the one that
 * was ended may have been ended on purpose.
 *
 * Without such a task (the Simulator has none; iOS may refuse one) a run has the short time iOS gives an app that was
 * left.
 */

/// What iOS shows of a run: the texts are `TransferCopy`'s, as the page has them.
struct TransferActivityText: Equatable {
    var title: String
    var subtitle: String
    var done: Int
    var total: Int
}

@MainActor
final class MemoryTransferTask {
    /// As project.yml's BGTaskSchedulerPermittedIdentifiers has it ("….*"); each run's task has its own name.
    static let prefix = "com.gpo.yoin.transfer."
    /// The fastest the texts change: songs come back far faster.
    private static let interval: Duration = .milliseconds(500)
    private static let endedKey = "memoryTransfer.activityEnded"

    private var task: BGContinuedProcessingTask?
    /// The task asked for that iOS hasn't started yet.
    private var requested: String?
    private var shown: TransferActivityText?
    private var shownAt: ContinuousClock.Instant?
    private var latest: TransferRunState?
    private var background: UIBackgroundTaskIdentifier = .invalid
    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    /// Whether a run may show itself: one a tap asked for always, one that goes on by itself unless its activity
    /// was ended.
    static func shows(asked: Bool, ended: Bool) -> Bool { asked || !ended }

    /// A run started, Yoin in front.
    func begin(_ state: TransferRunState, asked: Bool) {
        latest = state
        holdOn()
        if asked { defaults.removeObject(forKey: Self.endedKey) }
        guard Self.shows(asked: asked, ended: defaults.bool(forKey: Self.endedKey)), task == nil, requested == nil else { return }
        let id = Self.prefix + UUID().uuidString
        // The whole name, just before it is asked for: a handler for the wildcard isn't found for it.
        let known = BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: .main) { [weak self] started in
            nonisolated(unsafe) let started = started
            MainActor.assumeIsolated {
                guard let self, let task = started as? BGContinuedProcessingTask else { return started.setTaskCompleted(success: false) }
                self.take(task, id)
            }
        }
        guard known else { return }
        let text = TransferCopy.activity(state)
        let request = BGContinuedProcessingTaskRequest(identifier: id, title: text.title, subtitle: text.subtitle)
        // Busy now: it waits its turn, and the run goes on meanwhile.
        request.strategy = .queue
        if (try? BGTaskScheduler.shared.submit(request)) != nil { requested = id }
    }

    /// Every new state of the runner.
    func follow(_ state: TransferRunState?) {
        latest = state
        guard let state, state.running else { return finish(state) }
        guard let task else { return }
        show(state, on: task)
    }

    private func take(_ new: BGContinuedProcessingTask, _ id: String) {
        guard requested == id, let state = latest, state.running else {
            // The run was over before iOS got to it.
            requested = nil
            return new.setTaskCompleted(success: true)
        }
        requested = nil
        task = new
        new.expirationHandler = { [weak self] in
            DispatchQueue.main.async { MainActor.assumeIsolated { self?.ended() } }
        }
        letGo()
        show(state, on: new, now: true)
    }

    private func show(_ state: TransferRunState, on task: BGContinuedProcessingTask, now: Bool = false) {
        let text = TransferCopy.activity(state)
        guard text != shown else { return }
        // The count, which iOS watches for a task that is stuck, follows every step.
        task.progress.totalUnitCount = Int64(max(text.total, 1))
        task.progress.completedUnitCount = Int64(min(text.done, text.total))
        let clock = ContinuousClock.Instant.now
        if !now, let shownAt, clock - shownAt < Self.interval { return }
        shown = text
        shownAt = clock
        task.updateTitle(text.title, subtitle: text.subtitle)
    }

    /// The run is over (or there is none): its activity says what came of it and goes.
    private func finish(_ state: TransferRunState?) {
        if let requested { BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: requested) }
        requested = nil
        if let task {
            self.task = nil
            if let state {
                let text = TransferCopy.activity(state)
                task.progress.totalUnitCount = Int64(max(text.total, 1))
                task.progress.completedUnitCount = state.record.phase == .done ? task.progress.totalUnitCount : Int64(text.done)
                task.updateTitle(text.title, subtitle: text.subtitle)
            }
            // A stop of the person's own isn't a failure.
            task.setTaskCompleted(success: state.map { $0.record.phase == .done || $0.record.stoppedBy == nil } ?? true)
        }
        shown = nil
        shownAt = nil
        letGo()
    }

    /// iOS, or the person in the Live Activity, ended it. The run is left as it is: see the top of this file.
    private func ended() {
        guard let task else { return }
        defaults.set(true, forKey: Self.endedKey)
        self.task = nil
        shown = nil
        task.setTaskCompleted(success: false)
    }

    private func holdOn() {
        guard background == .invalid else { return }
        background = UIApplication.shared.beginBackgroundTask(withName: "memory-transfer") { [weak self] in
            MainActor.assumeIsolated { self?.letGo() }
        }
    }

    private func letGo() {
        guard background != .invalid else { return }
        UIApplication.shared.endBackgroundTask(background)
        background = .invalid
    }
}
