import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import '../../shell/bar_suppression.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../playback/keep_screen_on.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../app/providers.dart';
import '../../data/about/song_about_repository.dart';
import '../../data/albumlink/linked_song_ratings.dart';
import '../../data/memory/memory_store.dart';
import '../../data/model/model.dart';
import '../../data/offline/offline_model.dart';
import '../../data/source/music_source.dart';
import '../../detail/detail_share.dart';
import '../../detail/detail_strings.dart';
import '../../detail/scrapbook_focus.dart';
import '../../shareelsewhere/share_elsewhere_sheet.dart';
import '../../shareelsewhere/share_elsewhere_strings.dart';
import '../../offline/offline_providers.dart';
import '../../offline/offline_toggle.dart';
import '../../nowplaying/haptics.dart';
import '../../nowplaying/now_playing_view_model.dart' show linkedSongCounterpartsProvider;
import '../../nowplaying/nowplaying_strings.dart';
import '../../playback/local_ratings.dart';
import '../../playback/playback_controller.dart';
import '../../playback/song_links.dart';
import '../../sing/sing_controller.dart';
import '../../sing/sing_strings.dart';
import '../../theme/tokens.dart';
import 'audio_format_tags.dart';
import 'component_strings.dart';
import 'cover_art.dart';
import 'desktop_context_menu.dart';
import 'expressive/expressive_shapes.dart';
import 'expressive/expressive_surface_button.dart';
import 'track_menu_record_row.dart';

/// One row of the sheet: a symbol and a label; [onTap] runs as the sheet goes
/// down. [onLongPress] (Share's Share elsewhere when the row folds) also runs
/// as it goes; screen readers hear [longPressLabel].
@immutable
final class TrackMenuRow {
  const TrackMenuRow(this.label, this.icon, this.onTap, {this.onLongPress, this.longPressLabel, this.mark});
  final String label;
  final IconData icon;
  final VoidCallback onTap;
  final VoidCallback? onLongPress;
  final String? longPressLabel;

  /// A symbol the family doesn't have, drawn by its owner, in [icon]'s place on the sheet.
  final Widget? mark;
}

/// One button of the sheet's top row (TrackMenu.kt TrackMenuQuickAction): an
/// action on the song itself that lands in one tap. [keepsOpen]: the sheet
/// stays up after it (a toggle, a queue add with its own message). [checked]
/// draws the button selected (Favorite on).
@immutable
final class TrackMenuQuickAction {
  const TrackMenuQuickAction({
    required this.id,
    required this.label,
    required this.icon,
    required this.keepsOpen,
    required this.onTap,
    this.checked = false,
    this.onLongPress,
    this.longPressLabel,
  });

  final TrackMenuActionId id;
  final String label;
  final IconData icon;
  final bool keepsOpen;
  final bool checked;
  final VoidCallback onTap;

  /// A hold does something else, as the sheet goes down (Share: Share
  /// elsewhere, TrackMenu.kt onLongClick); screen readers hear [longPressLabel].
  final VoidCallback? onLongPress;
  final String? longPressLabel;
}

enum TrackMenuActionId { playNext, addToQueue, favorite, addToPlaylist, share }

/// The sheet's layout (TrackMenu.kt TrackMenuSheet): which one-tap actions sit
/// in the top row and which fold into the list.
@immutable
final class TrackMenuLayout {
  const TrackMenuLayout(this.quick, this.folded);
  final List<TrackMenuQuickAction> quick;

  /// Actions that went back to the list because the row would hold fewer than two.
  final List<TrackMenuQuickAction> folded;
}

/// Play next / Add to queue / Favorite / Share on top (owner 2026-11-03); for
/// the playing song ([nowPlaying], queueing it again makes no sense)
/// Favorite / Add to playlist / Share. One button alone is not a row: it goes
/// back to the list (a lone Favorite leaves, as on Android). Null actions are
/// what the song or provider can't do.
TrackMenuLayout trackMenuLayout({
  required bool nowPlaying,
  TrackMenuQuickAction? playNext,
  TrackMenuQuickAction? addToQueue,
  TrackMenuQuickAction? favorite,
  TrackMenuQuickAction? addToPlaylist,
  TrackMenuQuickAction? share,
}) {
  final candidates = nowPlaying ? [?favorite, ?addToPlaylist, ?share] : [?playNext, ?addToQueue, ?favorite, ?share];
  if (candidates.length >= 2) return TrackMenuLayout(candidates, const []);
  return TrackMenuLayout(const [], [
    for (final a in candidates)
      if (a.id != TrackMenuActionId.favorite) a,
  ]);
}

/// "Go to artist", or one "Go to `name`" per credited artist with a page of
/// their own when the service names several (OpenSubsonic `artists`;
/// TrackMenu.kt goToArtistRows). Empty without [go].
List<TrackMenuRow> goToArtistRows(Track track, ValueChanged<MediaId>? go, ComponentStrings strings) {
  if (go == null) return const [];
  final credits = [
    for (final c in track.artistCredits)
      if (c.id != null) c,
  ];
  if (credits.length > 1) {
    return [
      for (final c in credits) TrackMenuRow(strings.goToNamedArtist(c.name), YoinSymbols.artist, () => go(c.id!)),
    ];
  }
  final id = track.artistId;
  return id == null ? const [] : [TrackMenuRow(strings.goToArtist, YoinSymbols.artist, () => go(id))];
}

/// A song's long-press sheet, rising from the bottom (owner 2026-10-17: a
/// bottom sheet, never a dropdown; TrackMenu.kt TrackMenuSheet): the song
/// (cover, title, artist, format), its record row (notes and About counts in
/// its rating bar, and the note button to its Scrapbook; owner 2026-12-03,
/// [TrackMenuRecordRow]), a top row of one-tap actions, then Add to
/// playlist and Download (an account that downloads), then Go to album /
/// Go to artist (one row per credited artist when the service
/// names several) / Open in Apple Music. Rows the song or provider can't do
/// are left out ([onGoToAlbum] / [onGoToArtist] null leaves those out: an
/// album row has no Go to album — it is that album). The note button moves
/// the album page to its scrapbook at this song ([onViewInScrapbook], on the
/// album page), or opens the album there ([onGoToAlbum] with a
/// [ScrapbookFocusRequest]). [onAddToPlaylist] null leaves out Add to
/// playlist. [onRemoveFromPlaylist] is the playlist page's own: last and on
/// its own, it takes this row's entry out of its playlist (null leaves it
/// out). [onMessage] shows the queue confirmations and failures (the
/// caller's snackbar). [onSing]: Sing's row (Now Playing's cover alone).
/// [otherAccount]: the song is of an account that isn't in use, so what only
/// the one in use can do stays out. [beforeOpenIn] and [lastRows] are the
/// caller's own rows: before Open in, and with what takes something away.
Future<void> showTrackMenuSheet(
  BuildContext context, {
  required Track track,
  bool nowPlaying = false,
  VoidCallback? onSing,
  ValueChanged<MediaId>? onGoToAlbum,
  ValueChanged<MediaId>? onGoToArtist,
  ValueChanged<MediaId>? onViewInScrapbook,
  ValueChanged<List<Track>>? onAddToPlaylist,
  VoidCallback? onRemoveFromPlaylist,
  bool otherAccount = false,
  List<TrackMenuRow> beforeOpenIn = const [],
  List<TrackMenuRow> lastRows = const [],
  required ValueChanged<String> onMessage,
}) {
  // A right click in the desktop shell: the same actions as a compact menu at the pointer (YOI-93).
  if (desktopContextMenuAnchor(context) case final at?) {
    final navigator = Navigator.maybeOf(context);
    return showDesktopContextMenu(
      context,
      position: at,
      builder: (_) => TrackMenuSheet(
        track: track,
        nowPlaying: nowPlaying,
        onSing: onSing,
        desktop: true,
        navigator: navigator,
        onGoToAlbum: onGoToAlbum,
        onGoToArtist: onGoToArtist,
        onViewInScrapbook: onViewInScrapbook,
        onAddToPlaylist: onAddToPlaylist,
        onRemoveFromPlaylist: onRemoveFromPlaylist,
        otherAccount: otherAccount,
        beforeOpenIn: beforeOpenIn,
        lastRows: lastRows,
        onMessage: onMessage,
      ),
    );
  }
  YoinHaptics.longPress();
  return showModalBottomSheet<void>(
    context: context,
    useSafeArea: false,
    isScrollControlled: true,
    showDragHandle: true,
    // The window's bar sits above the Navigator: a sheet sends it away.
    builder: (_) => ChromeBarSuppression(
      child: TrackMenuSheet(
        track: track,
        nowPlaying: nowPlaying,
        onSing: onSing,
        onGoToAlbum: onGoToAlbum,
        onGoToArtist: onGoToArtist,
        onViewInScrapbook: onViewInScrapbook,
        onAddToPlaylist: onAddToPlaylist,
        onRemoveFromPlaylist: onRemoveFromPlaylist,
        otherAccount: otherAccount,
        beforeOpenIn: beforeOpenIn,
        lastRows: lastRows,
        onMessage: onMessage,
      ),
    ),
  );
}

/// The sheet's content; [showTrackMenuSheet] puts it in a modal sheet.
class TrackMenuSheet extends ConsumerStatefulWidget {
  const TrackMenuSheet({
    super.key,
    required this.track,
    required this.onMessage,
    this.nowPlaying = false,
    this.onSing,
    this.onGoToAlbum,
    this.onGoToArtist,
    this.onViewInScrapbook,
    this.onAddToPlaylist,
    this.onRemoveFromPlaylist,
    this.otherAccount = false,
    this.beforeOpenIn = const [],
    this.lastRows = const [],
    this.desktop = false,
    this.navigator,
  });

  final Track track;
  final bool nowPlaying;

  /// Not null: the sheet can turn Sing on where the song can be sung, and does this once it has (Now Playing's
  /// cover: its lyrics come up).
  final VoidCallback? onSing;

  /// The desktop shell's right-click menu ([DesktopMenu]) instead of the sheet's body; a row closes the
  /// menu itself.
  final bool desktop;

  /// The Navigator the menu was opened over (the desktop menu sits above it): Share from another app's panel.
  final NavigatorState? navigator;
  final ValueChanged<MediaId>? onGoToAlbum;
  final ValueChanged<MediaId>? onGoToArtist;

  /// The album page's own View in Scrapbook: page 2 at this song.
  final ValueChanged<MediaId>? onViewInScrapbook;
  final ValueChanged<List<Track>>? onAddToPlaylist;

  /// The playlist page's "Remove from playlist" for this row's entry (TrackMenu.kt onRemoveFromPlaylist).
  final VoidCallback? onRemoveFromPlaylist;
  final bool otherAccount;
  final List<TrackMenuRow> beforeOpenIn;
  final List<TrackMenuRow> lastRows;
  final ValueChanged<String> onMessage;

  @override
  ConsumerState<TrackMenuSheet> createState() => _TrackMenuSheetState();
}

class _TrackMenuSheetState extends ConsumerState<TrackMenuSheet> {
  /// A tap shows its state at once until the overrides catch up.
  bool? _pendingFavorite;

  /// Its album and artist as its service names them, for a song that came
  /// without them (TrackMenu.kt songLinks: Home's cards, Apple Music's
  /// playlist and library songs), so Go to album / artist are there too.
  Track? _linked;

  Track get _track => _linked ?? widget.track;

  @override
  void initState() {
    super.initState();
    _askLinks();
  }

  @override
  void didUpdateWidget(TrackMenuSheet oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (identical(oldWidget.track, widget.track)) return;
    _linked = null;
    _askLinks();
  }

  void _askLinks() {
    final track = widget.track;
    if (widget.otherAccount || SongLinks.of(track).complete || (widget.onGoToAlbum == null && widget.onGoToArtist == null)) return;
    () async {
      try {
        // The account's source, once it is up (the menu can open as the app starts).
        await ref.read(activeSourceProvider.future);
        if (!mounted) return;
        final links = await ref.read(songLinksResolverProvider).linksFor(track);
        if (mounted && identical(widget.track, track)) setState(() => _linked = links.applyTo(track));
      } catch (_) {
        // No source: the rows stay as the song came.
      }
    }();
  }

  /// Play next / Add to queue (the detail ▾ rows for one song): the count is
  /// the queue's new entries, so only a real success is confirmed.
  Future<void> _queue({required bool next}) async {
    final strings = ComponentStrings.of(context);
    final container = ProviderScope.containerOf(context, listen: false);
    final controller = container.read(playbackControllerProvider.notifier);
    final before = container.read(playbackControllerProvider).entryIds.toSet();
    try {
      await controller.addToQueue([_track], next: next);
    } catch (error) {
      debugPrint('YoinTrackMenu: queue failed: $error');
      return;
    }
    final added = math.min(
      container.read(playbackControllerProvider).entryIds.where((id) => !before.contains(id)).length,
      1,
    );
    if (added > 0) widget.onMessage(next ? strings.playNextCount(added) : strings.queued(added));
  }

  Future<void> _toggleFavorite(bool current) async {
    final strings = ComponentStrings.of(context);
    final next = !current;
    setState(() => _pendingFavorite = next);
    final ok = await ref
        .read(favoriteOverridesProvider.notifier)
        .setFavorite(_track.id, target: next, previous: current);
    if (mounted) setState(() => _pendingFavorite = null);
    if (!ok) widget.onMessage(next ? strings.couldntSaveFavorite : strings.couldntRemoveFavorite);
  }

  void _close(VoidCallback then) {
    Navigator.of(context).pop();
    then();
  }

  /// The record row's content (TrackMenu.kt recordRow): the counts, the score (its own, else a linked album copy's,
  /// as Now Playing reads it), the write a committed score makes, and the way to the Scrapbook.
  TrackMenuRecord _record(ProviderContainer container) {
    final track = _track;
    final counts =
        ref
            .watch(
              trackMenuRecordCountsProvider((
                id: track.id,
                title: track.title ?? '',
                artist: track.artist ?? '',
                album: track.album ?? '',
              )),
            )
            .value ??
        const TrackMenuRecordCounts();
    final linked = track.albumId == null
        ? const <MediaId>[]
        : ref.watch(linkedSongCounterpartsProvider((song: track.id, album: track.albumId))).value ?? const <MediaId>[];
    final rating = ref.watch(
      localRatingsProvider.select((m) => LinkedSongRatings.scoreOf(track.id, linked, (id) => m[id]?.rating)),
    );
    final ratings = ref.read(localRatingsProvider.notifier);
    final openScrapbook = _openScrapbook(container);
    return TrackMenuRecord(
      songId: track.id.toString(),
      notes: counts.notes,
      about: counts.about,
      rating: rating,
      onRatingCommit: (value) => unawaited(ratings.setRating(track.id, (value * 10).round() / 10)),
      onRatingClear: () => unawaited(ratings.clearRating(track.id)),
      onOpenScrapbook: switch (openScrapbook) {
        null => null,
        final open => () {
          YoinHaptics.contextClick();
          _close(open);
        },
      },
    );
  }

  /// The song's cards on its album's second page: in place on the album page, or the album opened at page 2 from
  /// anywhere else. Was the "View in Scrapbook" row; now the note button at the record row's end.
  VoidCallback? _openScrapbook(ProviderContainer container) {
    final track = _track;
    return switch ((widget.onViewInScrapbook, widget.onGoToAlbum, track.albumId)) {
      (final view?, _, _) => () => view(track.id),
      (null, final go?, final id?) => () {
        ScrapbookFocusRequest.request(container, track.id);
        go(id);
      },
      _ => null,
    };
  }

  @override
  Widget build(BuildContext context) {
    final strings = ComponentStrings.of(context);
    final source = ref.watch(activeSourceProvider).value;
    final caps = source?.capabilities ?? const <Capability>{};
    final resolved = ref.watch(favoriteOverridesProvider)[_track.id] ?? _track.isStarred;
    final favorite = _pendingFavorite ?? resolved;
    final detailStrings = DetailStrings.of(context);
    // Rows run after the sheet has gone: they hold the container, not this state.
    final container = ref.container;
    // The song's public page (Apple Music): Share carries it, Open in opens it.
    final link = ref.watch(detailWebLinkProvider((WebLinkKind.track, _track.id))).value;
    final openIn = openInLabel(link, detailStrings);
    final here = !widget.otherAccount;
    final canFavorite =
        here &&
        caps.contains(Capability.favorites) &&
        _track.id.rawId.trim().isNotEmpty &&
        source?.provider == _track.id.provider;

    final layout = trackMenuLayout(
      nowPlaying: widget.nowPlaying,
      playNext: here
          ? TrackMenuQuickAction(
              id: TrackMenuActionId.playNext,
              label: strings.playNext,
              icon: YoinSymbols.skipNext,
              keepsOpen: true,
              onTap: () => _queue(next: true),
            )
          : null,
      addToQueue: here
          ? TrackMenuQuickAction(
              id: TrackMenuActionId.addToQueue,
              label: strings.addToQueue,
              icon: YoinSymbols.queue,
              keepsOpen: true,
              onTap: () => _queue(next: false),
            )
          : null,
      favorite: canFavorite
          ? TrackMenuQuickAction(
              id: TrackMenuActionId.favorite,
              label: favorite ? strings.favorited : strings.favorite,
              icon: favorite ? YoinSymbols.favoriteFilled : YoinSymbols.favorite,
              keepsOpen: true,
              checked: favorite,
              onTap: () => _toggleFavorite(favorite),
            )
          : null,
      addToPlaylist: widget.onAddToPlaylist == null
          ? null
          : TrackMenuQuickAction(
              id: TrackMenuActionId.addToPlaylist,
              label: strings.addToPlaylist,
              icon: YoinSymbols.playlist,
              keepsOpen: false,
              onTap: () => widget.onAddToPlaylist!([_track]),
            ),
      share: TrackMenuQuickAction(
        id: TrackMenuActionId.share,
        label: strings.share,
        icon: YoinSymbols.share,
        keepsOpen: false,
        // Hold: the same song on the other music services (docs/share-elsewhere.md).
        onLongPress: _track.title?.trim().isNotEmpty ?? false ? () => _shareElsewhere(container, link) : null,
        longPressLabel: ShareElsewhereStrings.of(context).entry,
        onTap: () => DetailShare.share(
          container,
          kind: WebLinkKind.track,
          id: _track.id,
          title: trackShareTitle(_track),
          webLink: link,
          linkFailedMessage: detailStrings.shareLinkFailed,
        ),
      ),
    );

    // Download this song alone (TrackMenu.kt). A song kept as part of a
    // downloaded album or playlist has no row: that page's own Download says
    // it, and removes it.
    final offline = here && source?.provider == _track.id.provider && _track.id.rawId.trim().isNotEmpty
        ? watchOfflineToggle(
            ref,
            context,
            collection: OfflineCollection.song(_track),
            tracks: () async => [_track],
            onMessage: widget.onMessage,
          )
        : null;
    final keptByCollection =
        offline != null &&
        offline.status is OfflineNone &&
        ref.watch(offlineLibraryProvider.select((library) => library.isDownloaded(_track.id.toString())));

    final playlistRows = [
      for (final a in layout.folded)
        TrackMenuRow(a.label, a.icon, a.onTap, onLongPress: a.onLongPress, longPressLabel: a.longPressLabel),
      if (widget.onAddToPlaylist case final add? when !widget.nowPlaying && here)
        TrackMenuRow(strings.addToPlaylist, YoinSymbols.playlist, () => add([_track])),
      if (offline != null && !keptByCollection) TrackMenuRow(offline.label, offline.icon, offline.onTap),
    ];
    final goRows = [
      if ((widget.onGoToAlbum, _track.albumId) case (final go?, final id?) when here)
        TrackMenuRow(strings.goToAlbum, YoinSymbols.album, () => go(id)),
      if (here) ...goToArtistRows(_track, widget.onGoToArtist, strings),
      ...widget.beforeOpenIn,
      if ((link, openIn) case (final url?, final label?))
        TrackMenuRow(label, YoinSymbols.launch, () => openDetailLink(container, url)),
    ];
    // Last and on its own: the one row that takes something away.
    final editRows = [
      if (widget.onRemoveFromPlaylist case final remove?)
        TrackMenuRow(strings.removeFromPlaylist, YoinSymbols.delete, remove),
      ...widget.lastRows,
    ];
    if (widget.desktop) {
      return _desktopMenu(
        strings: strings,
        container: container,
        link: link,
        favorite: canFavorite ? favorite : null,
        offline: offline != null && !keptByCollection ? offline : null,
        goRows: goRows,
      );
    }
    // The row above the buttons (owner 2026-12-03): the song's notes, its About entries and its score, live. It
    // starts at nothing so the row is there as the sheet rises; the counts and the fill arrive on their springs.
    final record = !here || _track.id.rawId.trim().isEmpty ? null : _record(container);
    return TrackMenuContent(
      track: _track,
      record: record,
      quick: layout.quick,
      groups: [playlistRows, goRows, editRows],
      onQuick: (action) {
        if (action.keepsOpen) {
          YoinHaptics.tick();
          action.onTap();
        } else {
          YoinHaptics.contextClick();
          _close(action.onTap);
        }
      },
      onRow: (row) {
        YoinHaptics.contextClick();
        _close(row.onTap);
      },
      onLongPress: (hold) => _close(hold),
      footer: widget.nowPlaying ? _PlayerRows(sing: _sing(), onSing: _setSing) : null,
    );
  }

  /// Sing for the song this sheet is about, on or off; null: no row for it.
  bool? _sing() {
    if (widget.onSing == null) return null;
    final (shown, enabled) = ref.watch(singControllerProvider.select((s) => (s.shown, s.enabled)));
    return shown ? enabled : null;
  }

  /// On: the sheet goes down and the lyrics come up, with the vocal level. Off: the sheet stays.
  void _setSing(bool on) {
    YoinHaptics.tick();
    final sing = ref.read(singControllerProvider.notifier);
    if (!on) {
      unawaited(sing.exit());
      return;
    }
    _close(() {
      unawaited(sing.enter());
      widget.onSing?.call();
    });
  }

  /// The desktop shell's right-click menu (desktopApp Menus.kt trackMenu): play next / add to queue; add to
  /// playlist, favorite, download; the scrapbook, album, artists, Open in, Share and Share from another app;
  /// Keep screen on for the playing song; Remove from playlist alone, last, in the error colour. Every row
  /// closes the menu, then acts (a favorite toggles once, as the bar's heart does).
  Widget _desktopMenu({
    required ComponentStrings strings,
    required ProviderContainer container,
    required String? link,
    required bool? favorite,
    required OfflineToggle? offline,
    required List<TrackMenuRow> goRows,
  }) {
    final track = _track;
    final detailStrings = DetailStrings.of(context);
    final shareElsewhere = ShareElsewhereStrings.of(context);
    final artist = track.artist?.trim();
    final album = track.album?.trim();
    final here = !widget.otherAccount;
    final scrapbook = here ? _openScrapbook(container) : null;
    DesktopMenuAction row(TrackMenuRow r) => DesktopMenuAction(label: r.label, icon: r.icon, onTap: r.onTap);
    final keepOn = widget.nowPlaying ? ref.watch(keepScreenOnPreferenceProvider) : null;
    return DesktopMenu(
      header: DesktopMenuHeader(
        title: track.title ?? '',
        subtitle: [?(artist?.isEmpty ?? true ? null : artist), ?(album?.isEmpty ?? true ? null : album)].join(' · '),
        cover: track.coverArt,
        fallbackIcon: YoinSymbols.musicNote,
      ),
      groups: [
        if (!widget.nowPlaying && here)
          [
            DesktopMenuAction(label: strings.playNext, icon: YoinSymbols.skipNext, onTap: () => _queue(next: true)),
            DesktopMenuAction(label: strings.addToQueue, icon: YoinSymbols.queue, onTap: () => _queue(next: false)),
          ],
        [
          if (widget.onAddToPlaylist case final add? when here)
            DesktopMenuAction(label: strings.addToPlaylist, icon: YoinSymbols.playlist, onTap: () => add([track])),
          if (favorite case final on?)
            DesktopMenuAction(
              label: on ? NowPlayingStrings.of(context).cdRemoveFavorite : strings.favorite,
              icon: on ? YoinSymbols.favoriteFilled : YoinSymbols.favorite,
              onTap: () => _toggleFavorite(on),
            ),
          if (offline != null) DesktopMenuAction(label: offline.label, icon: offline.icon, onTap: offline.onTap),
        ],
        [
          if (scrapbook != null)
            DesktopMenuAction(label: strings.viewInScrapbook, icon: YoinSymbols.note, onTap: scrapbook),
          ...goRows.map(row),
          DesktopMenuAction(
            label: strings.share,
            icon: YoinSymbols.share,
            onTap: () => DetailShare.share(
              container,
              kind: WebLinkKind.track,
              id: track.id,
              title: trackShareTitle(track),
              webLink: link,
              linkFailedMessage: detailStrings.shareLinkFailed,
            ),
          ),
          if ((track.title?.trim().isNotEmpty ?? false) && widget.navigator != null)
            DesktopMenuAction(
              label: shareElsewhere.entry,
              icon: YoinSymbols.share,
              onTap: () => _shareElsewhere(container, link),
            ),
        ],
        if (keepOn != null)
          [
            if (_sing() case final on?)
              DesktopMenuAction(
                label: SingStrings.of(context).sing,
                icon: YoinSymbols.mic,
                checked: on,
                onTap: () {
                  final sing = container.read(singControllerProvider.notifier);
                  unawaited(on ? sing.exit() : sing.enter());
                  if (!on) widget.onSing?.call();
                },
              ),
            DesktopMenuAction(
              label: strings.keepScreenOn,
              icon: YoinSymbols.lightMode,
              checked: keepOn,
              onTap: () => container.read(keepScreenOnPreferenceProvider.notifier).set(!keepOn),
            ),
          ],
        if (widget.onRemoveFromPlaylist case final remove?)
          [
            DesktopMenuAction(
              label: strings.removeFromPlaylist,
              icon: YoinSymbols.delete,
              destructive: true,
              onTap: remove,
            ),
          ],
        if (widget.lastRows.isNotEmpty)
          [
            for (final r in widget.lastRows)
              DesktopMenuAction(label: r.label, icon: r.icon, destructive: true, onTap: r.onTap),
          ],
      ],
    );
  }

  /// Share's hold: the sheet goes down and the panel rises over the same navigator.
  void _shareElsewhere(ProviderContainer container, String? link) {
    final navigator = widget.navigator ?? Navigator.of(context);
    final track = _track;
    final source = ref.read(activeSourceProvider).value;
    final cover = switch (track.coverArt) {
      final art? when source != null && source.provider == track.id.provider => source.resolveCoverUrl(art, size: 300),
      _ => null,
    };
    unawaited(() async {
      final subject = await ShareElsewhere.trackSubject(container, track, coverUrl: cover, webLink: link);
      await ShareElsewhere.open(navigator, container, subject);
    }());
  }
}

/// The song sheet's body (TrackMenu.kt TrackMenuSheetBody): the song, its
/// [record] row, the top row of one-tap actions, then each group of rows, then [footer]. What
/// a tap does is the caller's ([onQuick], [onRow]); the tip pages' demo
/// phone shows the same body with its own rows.
class TrackMenuContent extends StatelessWidget {
  const TrackMenuContent({
    super.key,
    required this.track,
    required this.quick,
    required this.groups,
    required this.onQuick,
    required this.onRow,
    this.onLongPress,
    this.footer,
    this.rowWrapper,
    this.record,
  });

  final Track track;
  final List<TrackMenuQuickAction> quick;
  final List<List<TrackMenuRow>> groups;
  final ValueChanged<TrackMenuQuickAction> onQuick;
  final ValueChanged<TrackMenuRow> onRow;

  /// Runs a button's or row's hold ([TrackMenuQuickAction.onLongPress]); null runs it as it is.
  final ValueChanged<VoidCallback>? onLongPress;
  final Widget? footer;

  /// Wraps each row (the demo names one for its touch).
  final Widget Function(TrackMenuRow row, Widget child)? rowWrapper;

  /// The record row above the buttons; null leaves it out.
  final TrackMenuRecord? record;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final navBottom = MediaQuery.paddingOf(context).bottom;
    final tags = audioFormatTags(track.audioFormat);
    Widget wrap(TrackMenuRow row, Widget child) => rowWrapper?.call(row, child) ?? child;

    return SingleChildScrollView(
      padding: EdgeInsets.fromLTRB(SheetTokens.trackMenuPaddingH, 0, SheetTokens.trackMenuPaddingH, 16 + navBottom),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _Header(track: track, tags: tags),
          if (record case final record?) ...[
            const SizedBox(height: SheetTokens.trackMenuGroupGap),
            TrackMenuRecordRow(key: ValueKey(record.songId), record: record),
          ],
          if (quick.isNotEmpty) ...[
            const SizedBox(height: SheetTokens.trackMenuGroupGap),
            _QuickRow(actions: quick, onTap: onQuick, onLongPress: (hold) => (onLongPress ?? (h) => h())(hold)),
          ],
          for (final rows in groups)
            if (rows.isNotEmpty) ...[
              const SizedBox(height: SheetTokens.trackMenuGroupGap),
              for (var i = 0; i < rows.length; i++) ...[
                if (i > 0) const SizedBox(height: SheetTokens.trackMenuRowGap),
                wrap(
                  rows[i],
                  Material(
                    color: colors.surfaceContainerHigh,
                    shape: _segmentShape(i, rows.length),
                    clipBehavior: Clip.antiAlias,
                    child: InkWell(
                      onTap: () => onRow(rows[i]),
                      onLongPress: switch (rows[i].onLongPress) {
                        final hold? => () => (onLongPress ?? (h) => h())(hold),
                        null => null,
                      },
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: SheetTokens.trackMenuRowHeight),
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: SheetTokens.trackMenuRowPaddingH),
                          child: Row(
                            children: [
                              rows[i].mark ?? Icon(rows[i].icon, color: colors.onSurfaceVariant),
                              const SizedBox(width: SheetTokens.trackMenuIconGap),
                              Expanded(
                                child: Text(
                                  rows[i].label,
                                  style: Theme.of(context).textTheme.bodyLarge!.copyWith(color: colors.onSurface),
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ],
            ],
          if (footer case final footer?) ...[const SizedBox(height: SheetTokens.trackMenuGroupGap), footer],
        ],
      ),
    );
  }
}

/// Now Playing's player settings (Android NowPlayingCoverMenu): Sing, where the song can be sung, and Keep screen on
/// while the player is open and playing.
class _PlayerRows extends ConsumerWidget {
  const _PlayerRows({required this.sing, required this.onSing});

  /// null: this song, or this menu, has no Sing.
  final bool? sing;
  final ValueChanged<bool> onSing;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final sing = this.sing;
    final count = sing == null ? 1 : 2;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (sing != null) ...[
          _SwitchRow(
            key: const ValueKey('track-menu-sing'),
            icon: YoinSymbols.mic,
            label: SingStrings.of(context).sing,
            on: sing,
            onChanged: onSing,
            shape: _segmentShape(0, count),
          ),
          const SizedBox(height: SheetTokens.trackMenuRowGap),
        ],
        KeepScreenOnRow(
          on: ref.watch(keepScreenOnPreferenceProvider),
          onChanged: (value) {
            YoinHaptics.tick();
            ref.read(keepScreenOnPreferenceProvider.notifier).set(value);
          },
          index: count - 1,
          count: count,
        ),
      ],
    );
  }
}

/// The Keep screen on row itself, [index] of the [count] rows in its group.
class KeepScreenOnRow extends StatelessWidget {
  const KeepScreenOnRow({super.key, required this.on, required this.onChanged, this.index = 0, this.count = 1});

  final bool on;
  final ValueChanged<bool> onChanged;
  final int index;
  final int count;

  @override
  Widget build(BuildContext context) => _SwitchRow(
    icon: YoinSymbols.lightMode,
    label: ComponentStrings.of(context).keepScreenOn,
    on: on,
    onChanged: onChanged,
    shape: _segmentShape(index, count),
  );
}

/// A symbol, a label and a switch; a tap anywhere flips it.
class _SwitchRow extends StatelessWidget {
  const _SwitchRow({
    super.key,
    required this.icon,
    required this.label,
    required this.on,
    required this.onChanged,
    required this.shape,
  });

  final IconData icon;
  final String label;
  final bool on;
  final ValueChanged<bool> onChanged;
  final ShapeBorder shape;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Material(
      color: colors.surfaceContainerHigh,
      shape: shape,
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: () => onChanged(!on),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: SheetTokens.trackMenuRowHeight),
          child: Padding(
            padding: const EdgeInsets.only(left: SheetTokens.trackMenuRowPaddingH, right: 12),
            child: Row(
              children: [
                Icon(icon, color: colors.onSurfaceVariant),
                const SizedBox(width: SheetTokens.trackMenuIconGap),
                Expanded(
                  child: Text(label, style: Theme.of(context).textTheme.bodyLarge!.copyWith(color: colors.onSurface)),
                ),
                Switch(value: on, onChanged: onChanged),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// A group of rows, segmented like Settings: outer corners round, inner corners tight.
ShapeBorder _segmentShape(int index, int count) {
  const outer = Radius.circular(SheetTokens.segmentOuterCorner);
  const inner = Radius.circular(SheetTokens.segmentInnerCorner);
  final top = index == 0 ? outer : inner;
  final bottom = index == count - 1 ? outer : inner;
  return RoundedRectangleBorder(
    borderRadius: BorderRadius.only(topLeft: top, topRight: top, bottomLeft: bottom, bottomRight: bottom),
  );
}

/// The song the sheet is about: its cover, its title and artist, its format.
class _Header extends StatelessWidget {
  const _Header({required this.track, required this.tags});
  final Track track;
  final List<String> tags;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final artist = track.artist?.trim();
    return Padding(
      padding: const EdgeInsets.fromLTRB(8, 0, 8, 4),
      child: Row(
        children: [
          track.coverArt == null
              ? Container(
                  width: SheetTokens.trackMenuCover,
                  height: SheetTokens.trackMenuCover,
                  decoration: BoxDecoration(
                    color: colors.surfaceContainerHighest,
                    borderRadius: BorderRadius.circular(ShapeTokens.thumb),
                  ),
                  child: Icon(YoinSymbols.musicNote, color: colors.onSurfaceVariant),
                )
              : CoverArt(cover: track.coverArt, size: SheetTokens.trackMenuCover, radius: ShapeTokens.thumb),
          const SizedBox(width: 16),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  track.title ?? '',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: text.titleMedium!.copyWith(fontWeight: FontWeight.w600, color: colors.onSurface),
                ),
                if (artist != null && artist.isNotEmpty)
                  Text(
                    artist,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: text.bodyMedium!.copyWith(color: colors.onSurfaceVariant),
                  ),
                if (tags.isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.only(top: 4),
                    child: AudioFormatTagRow(
                      tags: tags,
                      description: NowPlayingStrings.of(context).formatDescription(tags.join(' ')),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// ButtonGroupDefaults connected shapes: outer corners full, inner corners
/// 8 dp pressing to 4 dp; a checked button rounds into a pill.
InteractionShapes connectedButtonShapes(int index, int count) {
  const inner = M3eShapeTokens.cornerSmall;
  const pressedInner = M3eShapeTokens.cornerExtraSmall;
  const full = M3eShapeTokens.cornerFull;
  final first = index == 0;
  final last = index == count - 1;
  return InteractionShapes(
    rest: CornerRadii.horizontal(start: first ? full : inner, end: last ? full : inner),
    pressed: CornerRadii.horizontal(start: first ? full : pressedInner, end: last ? full : pressedInner),
    checked: CornerRadii.full,
  );
}

/// The top row: an MD3 Expressive connected button group. Outer corners
/// round, inner corners tight; a press squeezes the corners and a checked
/// button rounds into a pill in the tonal colour.
class _QuickRow extends StatelessWidget {
  const _QuickRow({required this.actions, required this.onTap, required this.onLongPress});

  static Color _content(ColorScheme colors, TrackMenuQuickAction a) =>
      a.checked ? colors.onPrimaryContainer : colors.onSurface;
  final List<TrackMenuQuickAction> actions;
  final ValueChanged<TrackMenuQuickAction> onTap;
  final ValueChanged<VoidCallback> onLongPress;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final label = Theme.of(context).textTheme.labelMedium!;
    return Row(
      children: [
        for (var i = 0; i < actions.length; i++) ...[
          if (i > 0) const SizedBox(width: SheetTokens.trackMenuQuickGap),
          Expanded(
            child: Semantics(
              onLongPressHint: actions[i].longPressLabel,
              child: ExpressiveSurfaceButton(
                shapes: connectedButtonShapes(i, actions.length),
                height: SheetTokens.trackMenuQuickHeight,
                checked: actions[i].checked,
                color: actions[i].checked ? colors.primaryContainer : colors.surfaceContainerHigh,
                contentColor: _content(colors, actions[i]),
                padding: const EdgeInsetsDirectional.symmetric(horizontal: 4),
                semanticLabel: actions[i].label,
                onTap: () => onTap(actions[i]),
                onLongPress: switch (actions[i].onLongPress) {
                  final hold? => () => onLongPress(hold),
                  null => null,
                },
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(actions[i].icon, size: 24),
                    const SizedBox(height: 6),
                    FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(
                        actions[i].label,
                        maxLines: 1,
                        style: label.copyWith(color: _content(colors, actions[i])),
                        textAlign: TextAlign.center,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ],
      ],
    );
  }
}

/// Which song the record row counts for: its id (notes) and its title, artist and album (About's keys).
typedef TrackMenuRecordKey = ({MediaId id, String title, String artist, String album});

/// [key]'s notes on the active account and its About entries (questions asked and the listener's own entries; the
/// AI's credits and paragraph are not counted), live (TrackMenu.kt trackMenuRecordCounts). Nothing counted while a
/// side can't be read.
final trackMenuRecordCountsProvider = StreamProvider.autoDispose.family<TrackMenuRecordCounts, TrackMenuRecordKey>((
  ref,
  key,
) {
  final out = StreamController<TrackMenuRecordCounts>();
  var notes = 0;
  var about = 0;
  void emit() {
    if (!out.isClosed) out.add(TrackMenuRecordCounts(notes: notes, about: about));
  }

  final subscriptions = <StreamSubscription<Object?>>[];
  var closed = false;
  ref.onDispose(() {
    closed = true;
    for (final s in subscriptions) {
      s.cancel();
    }
    out.close();
  });

  Future<void> readNotes(MemoryStore store) async {
    try {
      final rows = await store.notesForTracks([key.id]);
      notes = rows.where((n) => !n.isBlank).length;
      emit();
    } catch (_) {
      // Unreadable: the notes stay as last read.
    }
  }

  // The account's store: another account rebuilds the counts.
  final storeFuture = ref.watch(memoryStoreProvider.future);
  () async {
    try {
      final store = await storeFuture;
      if (store == null || closed) return;
      subscriptions.add(store.changes.where((c) => c == MemoryStoreChange.songNotes).listen((_) => readNotes(store)));
      await readNotes(store);
    } catch (_) {
      // No account or no store: no notes.
    }
  }();
  try {
    subscriptions.add(
      ref.read(songAboutRepositoryProvider).watch(key.title, key.artist, key.album).listen((rows) {
        about = rows.where((r) => !r.isCanonical && r.answerText.trim().isNotEmpty).length;
        emit();
      }, onError: (Object _) {}),
    );
  } catch (_) {
    // No About store: no About.
  }
  return out.stream;
});
