/// An album, playlist or artist cover's right-click menu in the desktop shell (YOI-93; desktopApp Menus.kt
/// itemMenu): play, shuffle, open; play next / add to queue (all its songs, as its page's ▾ menu); go to
/// the artist. The rail's covers and Library's grid open it; the touch shell has no such menu.
library;

import 'dart:async';

import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/model/model.dart';
import '../detail/detail_play.dart';
import '../detail/detail_routes.dart';
import '../playback/playback_context.dart';
import '../shell/shell_state.dart' show appNavigatorKey;
import '../ui/component/component_strings.dart';
import '../ui/component/desktop_context_menu.dart';
import 'desktop_strings.dart';

enum DesktopItemKind { album, playlist, artist }

/// What a cover's menu is about.
@immutable
final class DesktopMenuItem {
  const DesktopMenuItem({
    required this.kind,
    required this.id,
    required this.title,
    required this.onOpen,
    this.subtitle,
    this.cover,
    this.artistId,
  });

  final DesktopItemKind kind;
  final MediaId id;
  final String title;
  final String? subtitle;
  final CoverRef? cover;

  /// An album's artist (Go to artist).
  final MediaId? artistId;

  /// What a click on the cover does (its page in the stage).
  final VoidCallback onOpen;
}

/// The menu for [item], when this opening is a right click in the desktop shell
/// ([desktopContextMenuAnchor]); otherwise nothing (a touch long-press on a cover does nothing, as before).
void openDesktopItemMenu(BuildContext context, DesktopMenuItem item) {
  final at = desktopContextMenuAnchor(context);
  if (at != null) unawaited(showDesktopItemMenu(context, position: at, item: item));
}

/// The menu for [item] at [position] (global).
Future<void> showDesktopItemMenu(BuildContext context, {required Offset position, required DesktopMenuItem item}) {
  final container = ProviderScope.containerOf(context, listen: false);
  final strings = DesktopStrings.of(context);
  final component = ComponentStrings.of(context);
  final player = DetailPlayer.container(container);

  Future<List<Track>> tracks() async {
    switch (item.kind) {
      case DesktopItemKind.album:
        return (await player.cache.album(item.id))?.tracks ?? const [];
      case DesktopItemKind.playlist:
        return (await player.cache.playlist(item.id))?.tracks ?? const [];
      case DesktopItemKind.artist:
        final artist = await player.cache.artist(item.id);
        return artist == null ? const [] : loadArtistTracks(artist.albums, player.cache.album);
    }
  }

  final PlaybackContext playing = switch (item.kind) {
    DesktopItemKind.album => AlbumPlaybackContext(
      albumId: item.id,
      name: item.title,
      artist: item.subtitle,
      artistId: item.artistId,
      cover: item.cover,
    ),
    DesktopItemKind.playlist => PlaylistPlaybackContext(
      playlistId: item.id,
      name: item.title,
      owner: item.subtitle,
      cover: item.cover,
    ),
    DesktopItemKind.artist => ArtistPlaybackContext(artistId: item.id, name: item.title, cover: item.cover),
  };

  void play({required bool shuffle}) =>
      unawaited(player.controller.playWhenLoaded(tracks, context: playing, shuffle: shuffle));

  void queue({required bool next}) => unawaited(() async {
    final added = await queueFromDetail(player, tracks, next: next);
    if (added > 0) player.controller.showMessage(next ? component.playNextCount(added) : component.queued(added));
  }());

  final artistId = item.kind == DesktopItemKind.album ? item.artistId : null;
  return showDesktopContextMenu(
    context,
    position: position,
    builder: (_) => DesktopMenu(
      header: DesktopMenuHeader(
        title: item.title,
        subtitle: item.subtitle,
        cover: item.cover,
        round: item.kind == DesktopItemKind.artist,
        fallbackIcon: switch (item.kind) {
          DesktopItemKind.album => YoinSymbols.album,
          DesktopItemKind.playlist => YoinSymbols.playlist,
          DesktopItemKind.artist => YoinSymbols.artist,
        },
        letterName: item.kind == DesktopItemKind.playlist ? item.title : null,
      ),
      groups: [
        [
          DesktopMenuAction(label: strings.play, icon: YoinSymbols.playFilled, onTap: () => play(shuffle: false)),
          DesktopMenuAction(label: strings.shuffle, icon: YoinSymbols.shuffle, onTap: () => play(shuffle: true)),
          DesktopMenuAction(label: strings.open, icon: YoinSymbols.openInFull, onTap: item.onOpen),
        ],
        [
          DesktopMenuAction(label: component.playNext, icon: YoinSymbols.skipNext, onTap: () => queue(next: true)),
          DesktopMenuAction(label: component.addToQueue, icon: YoinSymbols.queue, onTap: () => queue(next: false)),
        ],
        if (artistId != null)
          [
            DesktopMenuAction(
              label: component.goToArtist,
              icon: YoinSymbols.artist,
              onTap: () {
                final navigator = appNavigatorKey.currentContext;
                if (navigator != null) unawaited(DetailRoutes.openArtist(navigator, artistId));
              },
            ),
          ],
      ],
    ),
  );
}
