import Foundation

/// How the listener's accounts are asked for a picture's songs (Android AccountAsking, YOI-226: up to thirty of them). An
/// account is one server: [atOnce] questions go to it at a time, in the order they came. When it answers that there were
/// too many, it is left alone for as long as it says, and is asked again.
@MainActor
final class InboxAccountAsking {
    enum Answer<T: Sendable>: Sendable {
        case given(T)
        /// No answer in time.
        case silent
        /// This question failed; another may not.
        case failed
        /// Not asked: the account is to be left alone for this much longer, more than a question waits here.
        case resting(TimeInterval)
    }

    static let atOnce = 3
    /// How long a question waits for an account to be ready again before it is left for later.
    static let patience: TimeInterval = 30
    static let timeout: Duration = .seconds(15)

    private var rests: [String: Date] = [:]
    private var busy: [String: Int] = [:]
    private var queue: [String: [CheckedContinuation<Void, Never>]] = [:]

    /// How long the account [id] is still to be left alone; 0: it can be asked.
    func rest(_ id: String) -> TimeInterval { max(0, rests[id]?.timeIntervalSinceNow ?? 0) }

    func ask<T: Sendable>(_ id: String, patience: TimeInterval = InboxAccountAsking.patience,
                          sleep: @MainActor (TimeInterval) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
                          _ question: @escaping @MainActor @Sendable () async throws -> T) async -> Answer<T> {
        await take(id)
        defer { leave(id) }
        var left = patience
        while true {
            // Those behind keep their places: a rest is waited out where the question stands.
            let rest = rest(id)
            if rest > 0 {
                guard rest <= left, (try? await sleep(rest)) != nil else { return .resting(rest) }
                left -= rest
                rests[id] = nil
            }
            let answer = await OnDeviceTimeout.run(Self.timeout, fallback: Result<T, any Error>?.none) {
                do { return .success(try await question()) } catch { return .failure(error) }
            }
            switch answer {
            case .success(let value): return .given(value)
            case .failure(let error):
                guard let wait = InboxImageFinder.rest(error) else { return .failed }
                rests[id] = Date(timeIntervalSinceNow: wait)
            case nil: return .silent
            }
        }
    }

    private func take(_ id: String) async {
        if busy[id, default: 0] < Self.atOnce {
            busy[id, default: 0] += 1
        } else {
            // The place is handed on by whoever leaves.
            await withCheckedContinuation { queue[id, default: []].append($0) }
        }
    }

    private func leave(_ id: String) {
        if var waiting = queue[id], !waiting.isEmpty {
            let next = waiting.removeFirst()
            queue[id] = waiting
            next.resume()
        } else {
            busy[id, default: 1] -= 1
        }
    }
}
