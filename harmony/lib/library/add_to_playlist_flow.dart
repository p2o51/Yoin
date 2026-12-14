import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/model/model.dart';
import '../playback/playback_controller.dart';
import '../theme/tokens.dart';
import '../ui/component/add_to_playlist_sheet.dart';
import '../ui/component/component_strings.dart';
import 'playlist_picker_session.dart';
import 'playlist_writes.dart';

/// Whether the active account can file songs into playlists (Add to playlist shows).
bool canAddToPlaylists(WidgetRef ref) => playlistAbilities(ref.read(activeSourceProvider).value).canAdd;

/// Add to playlist for [tracks] (every entry point: the song sheet, the
/// album's menu, Now Playing, the desktop bar's held heart): the Saved in
/// sheet (YOI-49) over the active account's playlists, written when it is
/// dismissed. Its lines — the summary with Undo, an error per playlist, Undo's
/// answer — go to the shell's snackbar ([PlaybackController.showMessage]),
/// which outlives the page that opened the sheet: the writes answer after it
/// may have gone.
Future<void> addToPlaylistFlow(BuildContext context, List<Track> tracks) {
  final container = ProviderScope.containerOf(context, listen: false);
  final controller = container.read(playbackControllerProvider.notifier);
  final session = PlaylistPickerSession(
    tracks: tracks,
    backend: SourcePlaylistPickerBackend(container),
    strings: ComponentStrings.of(context),
    notice: (text, {actionLabel, onAction}) => controller.showMessage(
      text,
      actionLabel: actionLabel,
      onAction: onAction,
      duration: onAction == null ? null : const Duration(milliseconds: DesktopShellTokens.undoSnackbarMs),
    ),
  );
  return showAddToPlaylistSheet(context, session: session);
}
