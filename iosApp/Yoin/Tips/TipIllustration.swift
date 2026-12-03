import SwiftUI

/// How a tip is done, as a small live phone built from the app's own views (Android
/// ui/tips/TipIllustration.kt; owner 2026-10-19: native UI the user can press too, with nothing behind it).
/// A touch dot acts the gesture out on a loop and the phone answers the way the app does (DemoPhone). It
/// runs only while [playing] (its page is the settled one). Decorative for accessibility: the text says it.
struct TipIllustration: View {
    var tip: Tip
    var playing: Bool
    var scheme: CoverScheme

    /// The tips that have a demo so far; the others' pages open on their title.
    static let scenes: Set<String> = [
        "MagicSharing", "LibraryCollection", "SearchByLink", "OpenInYoin", "AlbumLinks", "ShareCards", "LongPressNote", "AlbumArtistLink", "SingMode", "AlbumAbout",
        "LibraryKindFilter", "NoteMentions", "MentionedIn", "MemorySearch",
        "SpotifyElsewhere", "MemoryLedger", "LyricHighlight", "AccountQuickSwitch", "FocusCover", "Downloads", "EditHome",
        "CoverMenu", "SongMenu", "PlayModes", "KeepScreenOn", "MiniPlayerMenu", "NoteMoments", "LibrarySearch", "Labs",
        "Name", "VolumeLeveling", "PullForMemories", "MemoriesAllAccounts", "KeyboardShortcuts", "LibraryRefresh",
        "SpotifySpeakers", "HomeScreenWidgets", "ContinueOn", "AiServices", "CloudSync", "AppleMusicSongNames", "ICloudSync",
        "AlbumStickies", "ClearRating",
    ]

    static func has(_ id: String) -> Bool { scenes.contains(id) }

    var body: some View {
        scene
            .frame(maxWidth: .infinity)
            .padding(.vertical, 16)
            .background(scheme.surfaceContainerLow, in: .rect(cornerRadius: 28, style: .continuous))
            .accessibilityHidden(true)
    }

    @ViewBuilder
    private var scene: some View {
        switch tip.id {
        case "MagicSharing": MagicSharingDemo(playing: playing, scheme: scheme)
        case "LibraryCollection": LibraryCollectionDemo(playing: playing, scheme: scheme)
        case "SearchByLink": SearchByLinkDemo(playing: playing, scheme: scheme)
        case "OpenInYoin": OpenInYoinDemo(playing: playing, scheme: scheme)
        case "AlbumLinks": AlbumLinksTipDemo(playing: playing, scheme: scheme)
        case "ShareCards": ShareCardsDemo(playing: playing, scheme: scheme)
        case "LongPressNote": LongPressNoteDemo(playing: playing, scheme: scheme)
        case "AlbumArtistLink": AlbumArtistLinkDemo(playing: playing, scheme: scheme)
        case "SingMode": SingModeDemo(playing: playing, scheme: scheme)
        case "AlbumAbout": AlbumAboutTipDemo(playing: playing, scheme: scheme)
        case "LibraryKindFilter": LibraryKindFilterDemo(playing: playing, scheme: scheme)
        case "NoteMentions": NoteMentionsTipDemo(playing: playing, scheme: scheme)
        case "MentionedIn": MentionedInDemo(playing: playing, scheme: scheme)
        case "MemorySearch": MemorySearchDemo(playing: playing, scheme: scheme)
        case "SpotifyElsewhere": SpotifyElsewhereDemo(playing: playing, scheme: scheme)
        case "MemoryLedger": MemoryLedgerDemo(playing: playing, scheme: scheme)
        case "LyricHighlight": LyricHighlightDemo(playing: playing, scheme: scheme)
        case "AccountQuickSwitch": AccountQuickSwitchDemo(playing: playing, scheme: scheme)
        case "Downloads": DownloadsDemo(playing: playing, scheme: scheme)
        // iPad and Mac: the tablet in two columns, with the drop beside; an iPhone's Home never has two.
        case "EditHome": EditHomeDemo(playing: playing, scheme: scheme, wide: Tips.largeScreen)
        case "FocusCover": FocusCoverDemo(playing: playing, scheme: scheme)
        case "ClearRating": ClearRatingDemo(playing: playing, scheme: scheme)
        case "CoverMenu": CoverMenuDemo(playing: playing, scheme: scheme, keepScreenOn: false)
        case "SongMenu": SongMenuDemo(playing: playing, scheme: scheme)
        case "PlayModes": PlayModesDemo(playing: playing, scheme: scheme)
        case "KeepScreenOn": CoverMenuDemo(playing: playing, scheme: scheme, keepScreenOn: true)
        case "MiniPlayerMenu": MiniPlayerMenuDemo(playing: playing, scheme: scheme)
        case "NoteMoments": NoteMomentsDemo(playing: playing, scheme: scheme)
        case "LibrarySearch": LibrarySearchDemo(playing: playing, scheme: scheme)
        case "Labs": LabsDemo(playing: playing, scheme: scheme)
        case "VolumeLeveling": VolumeLevelingDemo(playing: playing, scheme: scheme)
        case "PullForMemories": PullForMemoriesDemo(playing: playing, scheme: scheme)
        case "MemoriesAllAccounts": MemoriesAllAccountsDemo(playing: playing, scheme: scheme)
        case "KeyboardShortcuts": KeyboardShortcutsDemo(playing: playing, scheme: scheme)
        case "LibraryRefresh": LibraryRefreshDemo(playing: playing, scheme: scheme)
        case "SpotifySpeakers": SpotifySpeakersDemo(playing: playing, scheme: scheme)
        case "HomeScreenWidgets": HomeScreenWidgetsDemo(playing: playing, scheme: scheme)
        case "ContinueOn": ContinueOnDemo(playing: playing, scheme: scheme)
        case "AiServices": AiServicesDemo(playing: playing, scheme: scheme)
        case "CloudSync": CloudSyncDemo(playing: playing, scheme: scheme)
        case "AppleMusicSongNames": AppleMusicSongNamesDemo(playing: playing, scheme: scheme)
        case "ICloudSync": ICloudSyncDemo(playing: playing, scheme: scheme)
        case "AlbumStickies": AlbumStickiesDemo(playing: playing, scheme: scheme)
        case "Name": NameDemo(playing: playing, scheme: scheme)
        default: EmptyView()
        }
    }
}
