import Observation

/// Tells an `@Observable` class's readers of a change once it is stored, not just before, as the macro's own registrar
/// does. SwiftUI sometimes draws right inside that notice: whenever a change with another transaction is still waiting
/// (a plain one after an animated one, say). A view then read the old value and, where an animated `@State` was what
/// waited, was told nothing more: a page that never came, a panel that stayed up (iOS 27.2; YOI-224, YOI-229).
///
/// For a class whose state changes along with an animation. The macro uses the registrar a class declares itself:
///
///     @ObservationIgnored private let _$observationRegistrar = StoreFirst()
///
/// The rest is as before: `didSet` runs first, writing an equal value tells nobody, and a reader's
/// `withObservationTracking` hears of the first change only (in its `onChange` the new value is already there).
struct StoreFirst: Sendable {
    private let readers = ObservationRegistrar()

    func access<S: Observable, V>(_ subject: S, keyPath: KeyPath<S, V>) {
        readers.access(subject, keyPath: keyPath)
    }

    /// A change in place (`list.append`) is about to be made: not yet.
    func willSet<S: Observable, V>(_ subject: S, keyPath: KeyPath<S, V>) {}

    func didSet<S: Observable, V>(_ subject: S, keyPath: KeyPath<S, V>) {
        readers.withMutation(of: subject, keyPath: keyPath) {}
    }

    func withMutation<S: Observable, V, T>(of subject: S, keyPath: KeyPath<S, V>, _ change: () throws -> T) rethrows -> T {
        defer { didSet(subject, keyPath: keyPath) }
        return try change()
    }
}
