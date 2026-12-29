import SwiftUI

/// Sheets and covers opened from a page, when they have a top bar of their own.
///
/// SwiftUI hands down, in the environment, which scroll view a safe-area bar's soft edge belongs to, and a sheet
/// gets the environment of the view it is opened from. Opened from a page (the shell's bar is a safe-area bar round
/// all of them), a sheet's bar gave its edge to the page behind: that page went soft down to the sheet's head, and
/// the sheet's own list ran sharp behind its title (iOS 27.2). So these open from a view with the environment as it
/// is outside the shell, which RootView keeps with `keepsShellEnvironment()`. `dismiss` and the like are the
/// sheet's own and unaffected; what a page sets for its own views doesn't reach the sheet.
extension View {
    func pageSheet(isPresented: Binding<Bool>, onDismiss: (() -> Void)? = nil,
                   @ViewBuilder content: @escaping () -> some View) -> some View {
        background { OutsideShell { Color.clear.sheet(isPresented: isPresented, onDismiss: onDismiss, content: content) } }
    }

    func pageSheet<Item: Identifiable>(item: Binding<Item?>,
                                       @ViewBuilder content: @escaping (Item) -> some View) -> some View {
        background { OutsideShell { Color.clear.sheet(item: item, content: content) } }
    }

    func pageCover<Item: Identifiable>(item: Binding<Item?>,
                                       @ViewBuilder content: @escaping (Item) -> some View) -> some View {
        background { OutsideShell { Color.clear.fullScreenCover(item: item, content: content) } }
    }

    /// Round the shell, inside what the root puts in the environment.
    func keepsShellEnvironment() -> some View { modifier(KeepsShellEnvironment()) }
}

private extension EnvironmentValues {
    @Entry var outsideShell: EnvironmentValues? = nil
}

private struct KeepsShellEnvironment: ViewModifier {
    @Environment(\.self) private var environment

    func body(content: Content) -> some View { content.environment(\.outsideShell, environment) }
}

private struct OutsideShell<Content: View>: View {
    @ViewBuilder var content: Content
    @Environment(\.self) private var here

    var body: some View {
        content.environment(\.self, values)
    }

    /// A sheet opened from one of these sheets finds it too.
    private var values: EnvironmentValues {
        // iOS 26 keeps the look it had (SoftTopEdge).
        guard SoftTopEdge.systemBlurs, let outside = here.outsideShell else { return here }
        var values = outside
        values.outsideShell = outside
        return values
    }
}
