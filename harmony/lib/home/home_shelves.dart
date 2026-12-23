import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../data/model/model.dart';
import '../data/release/release_marks.dart';
import '../detail/detail_strings.dart';
import '../detail/release_kind_labels.dart';
import '../data/source/music_source.dart' show MadeForYouPlaylist;
import '../theme/tokens.dart';
import '../ui/component/component_strings.dart';
import '../ui/component/explicit_badge.dart';
import 'home_actions.dart';
import 'home_album_memory_mark.dart';
import 'home_edit.dart';
import 'home_edit_wiggle.dart';
import 'home_feed_density.dart';
import 'home_header.dart';
import 'home_made_for_you.dart';
import 'home_metrics.dart';
import 'home_selection.dart';
import 'home_strings.dart';
import 'home_ui_state.dart';
import 'widgets/elastic_press.dart';
import 'widgets/home_artwork.dart';
import 'widgets/home_motion.dart';
import 'widgets/home_text.dart';
import 'widgets/spring_height.dart';

/// A shelf card's height: the 108 cover, 6, then two caption lines.
double shelfCardHeight(BuildContext context) {
  final scaler = MediaQuery.textScalerOf(context);
  return HomeTokens.recentlyAddedAlbumCover +
      HomeShelfMetrics.albumCardCaptionGap +
      // The name line holds a version tag (labelMedium + its padding) at most.
      math.max(scaler.scale(TypeTokens.bodySmall.lineHeight), scaler.scale(TypeTokens.labelMedium.lineHeight) + 2 * HomeVersionTagMetrics.paddingV) +
      scaler.scale(TypeTokens.labelSmall.lineHeight);
}

EdgeInsetsDirectional _shelfPadding(HomeFeedFrame frame) => EdgeInsetsDirectional.only(start: frame.start, end: frame.end);

/// The full-bleed section frame: the title inside the page margins, the shelf to the edges.
class _ShelfSection extends StatelessWidget {
  const _ShelfSection({required this.title, required this.frame, required this.gap, required this.shelf});

  final String title;
  final HomeFeedFrame frame;
  final double gap;
  final Widget shelf;

  @override
  Widget build(BuildContext context) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(padding: _shelfPadding(frame), child: HomeSectionTitle(title)),
          SizedBox(height: gap),
          // Edit mode: the bleeding shelf is cut back to its plate.
          HomeEditShelfClip(escapeStart: frame.start, escapeEnd: frame.end, child: shelf),
        ],
      );
}

/// Recently Added: one shelf (no edge fade) whose first item is the track
/// grid, then album cards. Phone: 2 × 2 tracks beside single cards. Wider
/// feeds (N ≥ 3) seat up to 3 / 4 columns (by the resting cover columns) × 4
/// rows of the same 166 dp tile, beside album cards stacked two high and a
/// deeper shelf (HomeFeedDensity.kt); cards never grow. Either half alone
/// takes the full width.
class RecentlyAddedSection extends StatelessWidget {
  const RecentlyAddedSection({super.key, required this.tracks, required this.albums, required this.frame});

  final List<Track> tracks;
  final List<Album> albums;
  final HomeFeedFrame frame;

  @override
  Widget build(BuildContext context) {
    final maxColumns = recentlyAddedTrackColumns(frame.units, frame.coverColumns, compactHeight: frame.landscape);
    final trackRows = recentlyAddedTrackRows(frame.units, compactHeight: frame.landscape);
    final shownTracks = tracks.take(maxColumns * trackRows).toList();
    final albumStack = recentlyAddedAlbumStack(trackRows);
    final shownAlbums = albums.take(recentlyAddedAlbumLimit(maxColumns)).toList();
    final stacks = <List<Album>>[
      for (var i = 0; i < shownAlbums.length; i += albumStack) shownAlbums.sublist(i, math.min(i + albumStack, shownAlbums.length)),
    ];
    final columns = recentlyAddedGridColumns(shownTracks.length, rows: trackRows, maxColumns: maxColumns);
    final rows = (shownTracks.length / columns).ceil();
    final scaler = MediaQuery.textScalerOf(context);
    final tileHeight = math.max(HomeTokens.recentlyAddedTrackCover,
        scaler.scale(TypeTokens.bodyMedium.lineHeight) + scaler.scale(TypeTokens.labelSmall.lineHeight));
    final gridHeight = rows * tileHeight + math.max(0, rows - 1) * HomeShelfMetrics.trackGridRowGap;
    final gridWidth = shownAlbums.isEmpty
        ? frame.content
        : recentlyAddedGridWidth(frame.content, compactHeight: frame.landscape, columns: columns);
    final stackDepth = stacks.isEmpty ? 0 : stacks.map((s) => s.length).reduce(math.max);
    final stackHeight = stackDepth * shelfCardHeight(context) + math.max(0, stackDepth - 1) * HomeShelfMetrics.albumStackGap;
    final height = math.max(shownTracks.isEmpty ? 0.0 : gridHeight, stackHeight);
    final hasGrid = shownTracks.isNotEmpty;
    return _ShelfSection(
      title: HomeStrings.of(context).sectionRecentlyAdded,
      frame: frame,
      gap: HomeSectionMetrics.shelfSpacing,
      shelf: SpringHeight(
        heightKey: (maxColumns, trackRows),
        child: HomeShelf(
          height: height,
          padding: _shelfPadding(frame),
          itemCount: stacks.length + (hasGrid ? 1 : 0),
          itemBuilder: (context, i) {
            if (hasGrid && i == 0) {
              return Align(
                alignment: Alignment.topCenter,
                child: SizedBox(width: gridWidth, child: _TrackGrid(tracks: shownTracks, columns: columns, tileHeight: tileHeight)),
              );
            }
            final stack = stacks[i - (hasGrid ? 1 : 0)];
            return Align(
              key: ValueKey(stack.first.id),
              alignment: Alignment.topCenter,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                spacing: HomeShelfMetrics.albumStackGap,
                children: [for (final album in stack) AlbumShelfCard(key: ValueKey(album.id), album: album)],
              ),
            );
          },
        ),
      ),
    );
  }
}

class _TrackGrid extends StatelessWidget {
  const _TrackGrid({required this.tracks, required this.columns, required this.tileHeight});

  final List<Track> tracks;
  final int columns;
  final double tileHeight;

  @override
  Widget build(BuildContext context) {
    final rows = <List<Track>>[
      for (var i = 0; i < tracks.length; i += columns) tracks.sublist(i, math.min(i + columns, tracks.length)),
    ];
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        for (var r = 0; r < rows.length; r++) ...[
          if (r > 0) const SizedBox(height: HomeShelfMetrics.trackGridRowGap),
          SizedBox(
            height: tileHeight,
            child: Row(
              children: [
                for (var c = 0; c < rows[r].length; c++) ...[
                  if (c > 0) const SizedBox(width: HomeTokens.recentlyAddedTileGap),
                  Expanded(child: TrackTile(key: ValueKey(rows[r][c].id), track: rows[r][c])),
                ],
                if (rows[r].length < columns) ...[
                  const SizedBox(width: HomeTokens.recentlyAddedTileGap),
                  Spacer(flex: columns - rows[r].length),
                ],
              ],
            ),
          ),
        ],
      ],
    );
  }
}

/// A Recently Added track: 52 cover, title (13 Medium) and artist. Tap plays it alone.
class TrackTile extends ConsumerWidget {
  const TrackTile({super.key, required this.track, this.coverSize = HomeTokens.recentlyAddedTrackCover});
  final Track track;

  /// The cover's side: 52, or what a grid row leaves in two columns.
  final double coverSize;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final image = resolveHomeCover(ref, context, trackCover(track),
        requestSize: HomeCoverRequest.standard, side: coverSize);
    final artist = track.artist ?? '';
    final titleStyle = text.bodyMedium!.copyWith(
      fontSize: HomeShelfMetrics.trackTitleSize,
      fontWeight: FontWeight.w500,
      color: colors.onSurface,
    );
    // Edit mode: the tile sways on its own (homeEditCard).
    return HomeEditCard(
      kickKey: track.id,
      child: ElasticPress(
        onTap: () => openHomeTarget(context, ref, HomePlaySong(track)),
        child: Row(
          spacing: HomeTokens.recentlyAddedTileGap,
          children: [
            HomeArtwork(image: image, kind: HomeCardKind.album, size: coverSize),
            Expanded(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  ExplicitTitle(
                    text: track.title ?? '',
                    explicit: track.isExplicit,
                    style: titleStyle,
                    child: SeamText(track.title ?? '', style: titleStyle),
                  ),
                  if (artist.isNotEmpty) SeamText(artist, style: text.labelSmall!.copyWith(color: colors.onSurfaceVariant)),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// A 108-wide album card: Bun backdrop cover, name (+ version tag), artist.
class AlbumShelfCard extends ConsumerWidget {
  const AlbumShelfCard({super.key, required this.album, this.size = HomeTokens.recentlyAddedAlbumCover});
  final Album album;

  /// The cover's side (and the card's width): 108, or the grid's U − 44 in two columns.
  final double size;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final card = albumCard(album);
    return _ShelfCard(
      card: card,
      caption: card.subtitle,
      onTap: () => openHomeTarget(context, ref, card.target),
      markAlbum: shelfMarkAlbum(album),
      size: size,
    );
  }
}

/// A 108-wide playlist card: Ghostish backdrop cover, name, "N songs".
class PlaylistShelfCard extends ConsumerWidget {
  const PlaylistShelfCard({super.key, required this.playlist, this.size = HomeTokens.recentlyAddedAlbumCover});
  final Playlist playlist;

  /// The cover's side (and the card's width).
  final double size;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final card = playlistCard(playlist);
    final count = playlist.songCount ?? 0;
    return _ShelfCard(
      card: card,
      caption: count > 0 ? HomeStrings.of(context).playlistSongs(count) : '',
      onTap: () => openHomeTarget(context, ref, card.target),
      size: size,
    );
  }
}

class _ShelfCard extends StatelessWidget {
  const _ShelfCard({
    required this.card,
    required this.caption,
    required this.onTap,
    this.markAlbum,
    this.size = HomeTokens.recentlyAddedAlbumCover,
  });

  final double size;

  final HomeWidgetCard card;
  final String caption;
  final VoidCallback onTap;

  /// An album card's memory mark (home_album_memory_mark.dart); null = a bare cover.
  final MediaId? markAlbum;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    return SizedBox(
      width: size,
      child: HomeEditCard(
        kickKey: card.stableId,
        child: ElasticPress(
          onTap: onTap,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // The kind, version tag and "E" on the shape's band; the name alone under it (PR #343).
              BackdropCover(
                cover: card.cover,
                kind: card.kind,
                size: size,
                markAlbum: markAlbum,
                version: card.version,
                explicit: card.explicit,
                kindTag: releaseKindTag(DetailStrings.of(context), card.releaseType),
                letterName: card.title,
              ),
              const SizedBox(height: HomeShelfMetrics.albumCardCaptionGap),
              Semantics(
                label: card.explicit ? '${card.title}, ${ComponentStrings.of(context).explicitBadge}' : null,
                excludeSemantics: card.explicit,
                child: ShelfCardTitle(
                  ReleaseMarks.nameWithoutKindSuffix(
                    albumNameWithoutVersion(card.title, card.version),
                    card.releaseType,
                  ),
                ),
              ),
              if (caption.isNotEmpty) SeamText(caption, style: text.labelSmall!.copyWith(color: colors.onSurfaceVariant)),
            ],
          ),
        ),
      ),
    );
  }
}

/// A shelf card's title (Android #434): one line that scrolls, faded at both edges, when it does not fit;
/// held still (ellipsized) while Home is being edited and under reduced motion.
class ShelfCardTitle extends ConsumerWidget {
  const ShelfCardTitle(this.title, {super.key});

  final String title;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final editing = ref.watch(homeEditProvider.select((s) => s.editing));
    final theme = Theme.of(context);
    return VersionTitle(
      title: title,
      style: theme.textTheme.bodySmall!.copyWith(fontWeight: FontWeight.w500, color: theme.colorScheme.onSurface),
      marquee: !editing,
    );
  }
}

/// Made For You (Android MadeForYouSection, owner 2026-11-15,「为你推荐」):
/// the playlists the service makes for this account, the Recently Added
/// card's size on the playlist backdrop shape, whose it is under the name. A
/// tap opens the playlist's page.
class MadeForYouSection extends ConsumerWidget {
  const MadeForYouSection({super.key, required this.playlists, required this.frame});

  final List<MadeForYouPlaylist> playlists;
  final HomeFeedFrame frame;

  @override
  Widget build(BuildContext context, WidgetRef ref) => _ShelfSection(
    title: HomeStrings.of(context).sectionMadeForYou,
    frame: frame,
    gap: HomeSectionMetrics.shelfSpacing,
    shelf: HomeShelf(
      height: shelfCardHeight(context),
      padding: _shelfPadding(frame),
      itemCount: playlists.length,
      itemBuilder: (context, i) => Align(
        alignment: Alignment.topCenter,
        child: MadeForYouShelfCard(key: ValueKey(playlists[i].id), playlist: playlists[i]),
      ),
    ),
  );
}

/// One Made For You card: the playlist backdrop at [size], its name, whose it is.
class MadeForYouShelfCard extends ConsumerWidget {
  const MadeForYouShelfCard({super.key, required this.playlist, this.size = HomeTokens.recentlyAddedAlbumCover});

  final MadeForYouPlaylist playlist;
  final double size;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final card = HomeWidgetCard(
      stableId: 'made-for-you:${playlist.id.rawId}',
      kind: HomeCardKind.playlist,
      title: playlist.title,
      subtitle: madeForYouCardSubtitle(playlist),
      cover: playlist.cover,
      target: HomeOpenPlaylist(
        Playlist(id: playlist.id, name: playlist.title, coverArt: playlist.cover, comment: playlist.subtitle),
      ),
    );
    return _ShelfCard(
      card: card,
      caption: card.subtitle,
      onTap: () => openHomeTarget(context, ref, card.target),
      size: size,
    );
  }
}

/// Recently Played: album cards, bleeding to the screen edge (no fade).
class RecentlyPlayedSection extends StatelessWidget {
  const RecentlyPlayedSection({super.key, required this.albums, required this.frame});

  final List<Album> albums;
  final HomeFeedFrame frame;

  @override
  Widget build(BuildContext context) => _ShelfSection(
    title: HomeStrings.of(context).sectionRecentlyPlayed,
    frame: frame,
    gap: HomeSectionMetrics.shelfSpacing,
    shelf: HomeShelf(
      height: shelfCardHeight(context),
      padding: _shelfPadding(frame),
      itemCount: albums.length,
      itemBuilder: (context, i) => Align(
        alignment: Alignment.topCenter,
        child: AlbumShelfCard(key: ValueKey(albums[i].id), album: albums[i]),
      ),
    ),
  );
}

/// Your Playlists: playlist cards, bleeding to the screen edge (no fade).
class YourPlaylistsSection extends StatelessWidget {
  const YourPlaylistsSection({super.key, required this.playlists, required this.frame});

  final List<Playlist> playlists;
  final HomeFeedFrame frame;

  @override
  Widget build(BuildContext context) => _ShelfSection(
    title: HomeStrings.of(context).sectionYourPlaylists,
    frame: frame,
    gap: HomeSectionMetrics.shelfSpacing,
    shelf: HomeShelf(
      height: shelfCardHeight(context),
      padding: _shelfPadding(frame),
      itemCount: playlists.length,
      itemBuilder: (context, i) => Align(
        alignment: Alignment.topCenter,
        child: PlaylistShelfCard(key: ValueKey(playlists[i].id), playlist: playlists[i]),
      ),
    ),
  );
}
