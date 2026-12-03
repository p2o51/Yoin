import SwiftUI

/// Debug `-screen doodles`: every doodle in the brand scheme (Android EmptyDoodlesPreview), for screenshots in
/// light / dark. `-doodleStill YES` shows them drawn; without it they draw themselves in.
struct DoodleGallery: View {
    @Environment(\.colorScheme) private var colorScheme

    /// `-screen doodles`, debug builds only.
    static var requested: Bool {
        #if DEBUG
        LaunchConfig.baseScreen == "doodles"
        #else
        false
        #endif
    }

    private var scheme: CoverScheme { .brand(dark: colorScheme == .dark) }

    private var items: [(String, [DoodleMark])] {
        EmptyDoodle.allCases.map { ($0.androidName, $0.marks) } + NoteDoodle.allCases.map { ("Note·\($0.androidName)", $0.marks) }
    }

    var body: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 160), spacing: 12)], spacing: 16) {
                ForEach(items, id: \.0) { name, marks in
                    VStack(spacing: 4) {
                        DoodleView(marks: marks, scheme: scheme, drawKey: name)
                        Text(name).yoinRole(Tokens.type.labelMedium).foregroundStyle(scheme.onSurfaceVariant)
                    }
                }
            }
            .padding(16)
        }
        .background(scheme.surface.ignoresSafeArea())
    }
}
