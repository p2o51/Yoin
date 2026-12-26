import 'dart:async';

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/model/model.dart';
import '../desktop/desktop_strings.dart';
import '../detail/detail_routes.dart';
import '../shell/shell_state.dart' show appNavigatorKey;
import '../ui/component/component_strings.dart';
import '../ui/component/desktop_context_menu.dart';
import '../ui/component/desktop_input.dart' show ContextMenuIntent;
import '../ui/component/track_menu_sheet.dart' show goToArtistRows;
import 'overlay_controller.dart' show NowPlayingOverlayScope;

/// A queue row's right click (the Mac app's queueRowMenu): play it, its album and artist, and out of the queue
/// ([onRemove]; null for the song playing now). Rows the song can't fill are left out.
Future<void> showQueueRowMenu(
  BuildContext context, {
  required Offset position,
  required Track track,
  required VoidCallback onPlay,
  required VoidCallback? onRemove,
}) {
  final strings = ComponentStrings.of(context);
  final artist = track.artist?.trim() ?? '';
  final album = track.album?.trim() ?? '';
  void go(void Function(BuildContext navigator) open) {
    if (context.mounted) _leaveQueueTo(context, open);
  }

  return showDesktopContextMenu(
    context,
    position: position,
    builder: (_) => DesktopMenu(
      header: DesktopMenuHeader(
        title: track.title ?? '',
        subtitle: [if (artist.isNotEmpty) artist, if (album.isNotEmpty) album].join(' · '),
        cover: track.coverArt,
        fallbackIcon: YoinSymbols.musicNote,
      ),
      groups: [
        [DesktopMenuAction(label: DesktopStrings.of(context).play, icon: YoinSymbols.playFilled, onTap: onPlay)],
        [
          if (track.albumId case final id?)
            DesktopMenuAction(
              label: strings.goToAlbum,
              icon: YoinSymbols.album,
              onTap: () => go((navigator) => DetailRoutes.openAlbum(navigator, id)),
            ),
          for (final row in goToArtistRows(
            track,
            (id) => go((navigator) => DetailRoutes.openArtist(navigator, id, name: track.artist)),
            strings,
          ))
            DesktopMenuAction(label: row.label, icon: row.icon, onTap: row.onTap),
        ],
        if (onRemove != null)
          [
            DesktopMenuAction(
              label: strings.queueCdRemove,
              icon: YoinSymbols.delete,
              destructive: true,
              onTap: onRemove,
            ),
          ],
      ],
    ),
  );
}

/// Puts the queue sheet away, and the player over the pages with it, then opens a page.
void _leaveQueueTo(BuildContext context, void Function(BuildContext navigator) open) {
  final player = NowPlayingOverlayScope.read(context);
  Navigator.of(context).pop();
  if (player != null && player.expanded) player.close();
  // After the player's back entry has gone (it leaves in a microtask of its own).
  scheduleMicrotask(() {
    final navigator = appNavigatorKey.currentContext;
    if (navigator != null && navigator.mounted) open(navigator);
  });
}

/// The menu key (Shift+F10) on a focused row: [onMenu] with the row's bottom-left corner, as a right click gives
/// the pointer.
class QueueRowMenuKey extends StatelessWidget {
  const QueueRowMenuKey({super.key, required this.onMenu, required this.child});

  final ValueChanged<Offset> onMenu;
  final Widget child;

  @override
  Widget build(BuildContext context) => Actions(
    actions: {
      ContextMenuIntent: CallbackAction<ContextMenuIntent>(
        onInvoke: (_) {
          final box = context.findRenderObject();
          if (box is RenderBox && box.attached) onMenu(box.localToGlobal(box.size.bottomLeft(Offset.zero)));
          return null;
        },
      ),
    },
    child: child,
  );
}
