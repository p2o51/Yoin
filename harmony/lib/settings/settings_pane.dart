import 'package:flutter/widgets.dart';

/// What the wide window's right pane shows (SettingsTablet): an account's
/// page, a page it opens (Streaming quality, Volume leveling), or one of the
/// Help and about pages.
sealed class SettingsPane {
  const SettingsPane();

  /// The page this one was opened from inside the pane: back (the pane
  /// page's own back button, and system back) returns there. Null for the
  /// pages the list opens directly.
  SettingsPane? get parent => switch (this) {
    DownloadsPane(:final fromStorage) when fromStorage => const StoragePane(),
    StreamQualityPane(:final profileId) ||
    DownloadsPane(:final profileId) ||
    VolumeLevelingPane(:final profileId) => AccountPane(profileId),
    AssistLyricsPane() || AssistAboutPane() || AssistHomePane() || MusicLinksPane() => const SmartAssistPane(),
    AiPane(:final from) => from ?? const SmartAssistPane(),
    AiTiersPane() || AiTryPane() => const AiPane(),
    ScrollEdgePane() || ScreenCornersPane() => const AppearancePane(),
    CloudSyncPane() || NeoDbPane() || PlaylistBackupsPane() => const SyncAndBackupsPane(),
    PlaylistBackupPane() => const PlaylistBackupsPane(),
    TipsPane() => const HelpAndFeedbackPane(),
    LicensesPane() => const AboutPane(),
    _ => null,
  };
}

/// Settings › Features and appearance › Appearance (v4).
final class AppearancePane extends SettingsPane {
  const AppearancePane();
  @override
  bool operator ==(Object other) => other is AppearancePane;
  @override
  int get hashCode => 16;
}

/// Settings › Sync and storage › Sync and backups (v4).
final class SyncAndBackupsPane extends SettingsPane {
  const SyncAndBackupsPane();
  @override
  bool operator ==(Object other) => other is SyncAndBackupsPane;
  @override
  int get hashCode => 17;
}

/// Settings › Sync and storage › Storage (v4).
final class StoragePane extends SettingsPane {
  const StoragePane();
  @override
  bool operator ==(Object other) => other is StoragePane;
  @override
  int get hashCode => 18;
}

/// Settings › Help and about › Help and feedback (v4).
final class HelpAndFeedbackPane extends SettingsPane {
  const HelpAndFeedbackPane();
  @override
  bool operator ==(Object other) => other is HelpAndFeedbackPane;
  @override
  int get hashCode => 19;
}

final class AccountPane extends SettingsPane {
  const AccountPane(this.profileId);
  final String profileId;

  @override
  bool operator ==(Object other) => other is AccountPane && other.profileId == profileId;
  @override
  int get hashCode => profileId.hashCode;
}

/// An account's Streaming quality page (StreamQualityPage.kt), opened from
/// that account's page.
final class StreamQualityPane extends SettingsPane {
  const StreamQualityPane(this.profileId);
  final String profileId;

  @override
  bool operator ==(Object other) => other is StreamQualityPane && other.profileId == profileId;
  @override
  int get hashCode => Object.hash(3, profileId);
}

/// The account in use's Downloads page (DownloadsPage.kt), opened from that
/// account's page or from Settings › Storage ([fromStorage]).
final class DownloadsPane extends SettingsPane {
  const DownloadsPane(this.profileId, {this.fromStorage = false});
  final String profileId;
  final bool fromStorage;

  @override
  bool operator ==(Object other) =>
      other is DownloadsPane && other.profileId == profileId && other.fromStorage == fromStorage;
  @override
  int get hashCode => Object.hash(4, profileId, fromStorage);
}

/// Volume leveling (VolumeLevelingPage.kt), opened from a Subsonic account's
/// page. The choice is the device's, not the account's; [profileId] is the
/// page back returns to.
final class VolumeLevelingPane extends SettingsPane {
  const VolumeLevelingPane(this.profileId);
  final String profileId;

  @override
  bool operator ==(Object other) => other is VolumeLevelingPane && other.profileId == profileId;
  @override
  int get hashCode => Object.hash(5, profileId);
}

/// Settings › Cloud sync (CloudSyncScreen).
final class CloudSyncPane extends SettingsPane {
  const CloudSyncPane();
  @override
  bool operator ==(Object other) => other is CloudSyncPane;
  @override
  int get hashCode => 6;
}

/// Settings › Sync and storage › NeoDB (SettingsFeature.NeoDb).
final class NeoDbPane extends SettingsPane {
  const NeoDbPane();
  @override
  bool operator ==(Object other) => other is NeoDbPane;
  @override
  int get hashCode => 15;
}

/// Settings › Playlist cloud backup (PlaylistBackupsPage): every backup.
final class PlaylistBackupsPane extends SettingsPane {
  const PlaylistBackupsPane();
  @override
  bool operator ==(Object other) => other is PlaylistBackupsPane;
  @override
  int get hashCode => 10;
}

/// One backup's page (PlaylistBackupActivity), opened from the backups list:
/// on a wide window it opens over the list in the right pane, back returns to it.
final class PlaylistBackupPane extends SettingsPane {
  const PlaylistBackupPane(this.backupId);
  final String backupId;

  @override
  bool operator ==(Object other) => other is PlaylistBackupPane && other.backupId == backupId;
  @override
  int get hashCode => Object.hash(11, backupId);
}

/// Settings › Features and appearance › Smart assist (SmartAssistPage.kt): what was AI features.
final class SmartAssistPane extends SettingsPane {
  const SmartAssistPane();
  @override
  bool operator ==(Object other) => other is SmartAssistPane;
  @override
  int get hashCode => 20;
}

/// Smart assist › Lyrics (AssistLyricsPageBody).
final class AssistLyricsPane extends SettingsPane {
  const AssistLyricsPane();
  @override
  bool operator ==(Object other) => other is AssistLyricsPane;
  @override
  int get hashCode => 21;
}

/// Smart assist › About and Ask (AssistAboutPageBody).
final class AssistAboutPane extends SettingsPane {
  const AssistAboutPane();
  @override
  bool operator ==(Object other) => other is AssistAboutPane;
  @override
  int get hashCode => 22;
}

/// Smart assist › Home and Memories (AssistHomePageBody).
final class AssistHomePane extends SettingsPane {
  const AssistHomePane();
  @override
  bool operator ==(Object other) => other is AssistHomePane;
  @override
  int get hashCode => 23;
}

/// Smart assist › Online AI (the service, its tier and key, Custom, the answer language), opened from Smart
/// assist or from one of its pages ([from]: back returns there, as Android's page stack does).
final class AiPane extends SettingsPane {
  const AiPane({this.from});
  final SettingsPane? from;
  @override
  bool operator ==(Object other) => other is AiPane && other.from == from;
  @override
  int get hashCode => Object.hash(7, from);
}

/// The AI tier page (AiTiers), opened from Online AI's ⓘ.
final class AiTiersPane extends SettingsPane {
  const AiTiersPane();
  @override
  bool operator ==(Object other) => other is AiTiersPane;
  @override
  int get hashCode => 8;
}

/// 「拿一首歌试试」 (AiTry), opened from Online AI.
final class AiTryPane extends SettingsPane {
  const AiTryPane();
  @override
  bool operator ==(Object other) => other is AiTryPane;
  @override
  int get hashCode => 9;
}

/// Smart assist › Magic links & sharing (MusicLinksPage.kt).
final class MusicLinksPane extends SettingsPane {
  const MusicLinksPane();
  @override
  bool operator ==(Object other) => other is MusicLinksPane;
  @override
  int get hashCode => 24;
}

/// Settings › Appearance › Scroll edge (ScrollEdgePage.kt).
final class ScrollEdgePane extends SettingsPane {
  const ScrollEdgePane();
  @override
  bool operator ==(Object other) => other is ScrollEdgePane;
  @override
  int get hashCode => 13;
}

/// Settings › Appearance › Screen corners (ScreenCornersPage.kt).
final class ScreenCornersPane extends SettingsPane {
  const ScreenCornersPane();
  @override
  bool operator ==(Object other) => other is ScreenCornersPane;
  @override
  int get hashCode => 14;
}

final class TipsPane extends SettingsPane {
  const TipsPane();
  @override
  bool operator ==(Object other) => other is TipsPane;
  @override
  int get hashCode => 1;
}

/// Settings › Help and about › Yoin: the version, the website and the privacy policy.
final class AboutPane extends SettingsPane {
  const AboutPane();
  @override
  bool operator ==(Object other) => other is AboutPane;
  @override
  int get hashCode => 12;
}

final class LicensesPane extends SettingsPane {
  const LicensesPane();
  @override
  bool operator ==(Object other) => other is LicensesPane;
  @override
  int get hashCode => 2;
}

/// Opens [pane]'s page: in the right pane on a wide window, else pushed.
typedef OpenSettingsPane = void Function(SettingsPane pane);

/// The list-detail's right pane, for the pages inside it: a page there opens
/// the next one ([open]) in the same pane instead of pushing it over the
/// whole window. Absent (null from [maybeOf]) when the page is pushed.
class SettingsPaneScope extends InheritedWidget {
  const SettingsPaneScope({super.key, required this.open, required super.child});

  final OpenSettingsPane open;

  static OpenSettingsPane? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<SettingsPaneScope>()?.open;

  @override
  bool updateShouldNotify(SettingsPaneScope oldWidget) => oldWidget.open != open;
}
