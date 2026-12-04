/// Library's collection as one list of cells (Android LibraryCollectionModel.kt): every view is a filter
/// over it, its cells keyed alike from view to view, so a filter switch moves the cells two views share
/// instead of swapping pages. Pure Dart: no widgets.
library;

import 'package:flutter/foundation.dart';

import '../data/model/model.dart';
import 'library_sort.dart';
import 'library_view_model.dart';

/// How the collection lays its cells out: covers in a grid (the default), or rows (Android LibraryLayout).
enum LibraryLayout { grid, list }

/// One cell of Library's collection. An artist, an album, a playlist or a song keeps its [key] from view
/// to view (the keys All has always used, [LibraryItem.key]). [wide] cells take a whole line: the head
/// row, Albums' kind filter, Favorites' section titles, a view's loading or empty state and Songs' foot.
@immutable
sealed class LibraryCell {
  const LibraryCell();

  String get key;

  bool get wide => false;
}

/// The order and the grid / list switch: every view's first line, one key for all, so it stays put.
final class LibraryHeadCell extends LibraryCell {
  const LibraryHeadCell();

  @override
  String get key => 'library-sort-row';

  @override
  bool get wide => true;

  @override
  bool operator ==(Object other) => other is LibraryHeadCell;

  @override
  int get hashCode => key.hashCode;
}

/// Albums' release-kind filter, where the shelf holds two or more kinds.
final class LibraryKindFilterCell extends LibraryCell {
  const LibraryKindFilterCell();

  @override
  String get key => 'library-kind-filter';

  @override
  bool get wide => true;

  @override
  bool operator ==(Object other) => other is LibraryKindFilterCell;

  @override
  int get hashCode => key.hashCode;
}

/// Favorites' groups, each under its title.
enum LibraryFavoritesSection { artists, albums, songs }

final class LibrarySectionCell extends LibraryCell {
  const LibrarySectionCell(this.section);

  final LibraryFavoritesSection section;

  @override
  String get key => 'library-section-${section.name}';

  @override
  bool get wide => true;

  @override
  bool operator ==(Object other) => other is LibrarySectionCell && other.section == section;

  @override
  int get hashCode => key.hashCode;
}

/// The view's list hasn't come yet ([loading]), or came empty. One key for every view's: a filter
/// switch changes the message in place.
final class LibraryStatusCell extends LibraryCell {
  const LibraryStatusCell(this.tab, {required this.loading});

  final LibraryTab tab;
  final bool loading;

  @override
  String get key => 'library-status-${loading ? 'loading' : 'empty'}';

  @override
  bool get wide => true;

  @override
  bool operator ==(Object other) => other is LibraryStatusCell && other.tab == tab && other.loading == loading;

  @override
  int get hashCode => Object.hash(tab, loading);
}

/// Songs' foot while more can follow.
final class LibraryFootCell extends LibraryCell {
  const LibraryFootCell(this.more);

  final SongsMore more;

  @override
  String get key => 'library-songs-foot';

  @override
  bool get wide => true;

  @override
  bool operator ==(Object other) => other is LibraryFootCell && other.more == more;

  @override
  int get hashCode => more.hashCode;
}

final class LibraryArtistCell extends LibraryCell {
  const LibraryArtistCell(this.artist);

  final Artist artist;

  @override
  String get key => 'artist:${artist.id}';

  @override
  bool operator ==(Object other) => other is LibraryArtistCell && other.artist.id == artist.id;

  @override
  int get hashCode => key.hashCode;
}

final class LibraryAlbumCell extends LibraryCell {
  const LibraryAlbumCell(this.album);

  final Album album;

  @override
  String get key => 'album:${album.id}';

  @override
  bool operator ==(Object other) => other is LibraryAlbumCell && other.album.id == album.id;

  @override
  int get hashCode => key.hashCode;
}

final class LibraryPlaylistCell extends LibraryCell {
  const LibraryPlaylistCell(this.playlist);

  final Playlist playlist;

  @override
  String get key => 'playlist:${playlist.id}';

  @override
  bool operator ==(Object other) => other is LibraryPlaylistCell && other.playlist.id == playlist.id;

  @override
  int get hashCode => key.hashCode;
}

/// A song, at [index] in the list it plays on from: Songs' rows, or Favorites' songs ([favorite]).
final class LibrarySongCell extends LibraryCell {
  const LibrarySongCell(this.track, this.index, {required this.favorite});

  final Track track;
  final int index;
  final bool favorite;

  @override
  String get key => 'song:${track.id}';

  @override
  bool operator ==(Object other) =>
      other is LibrarySongCell && other.track.id == track.id && other.index == index && other.favorite == favorite;

  @override
  int get hashCode => Object.hash(track.id, index, favorite);
}

/// What the collection lists for the view on: its [cells] in order, how many wide lines come before the
/// first item ([leadingItems], what the fast scroller counts past), how many items follow ([itemCount])
/// and the fast scroller's [sections].
@immutable
final class LibraryCollectionModel {
  const LibraryCollectionModel({
    required this.cells,
    required this.leadingItems,
    required this.itemCount,
    required this.sections,
  });

  final List<LibraryCell> cells;
  final int leadingItems;
  final int itemCount;
  final List<FastScrollSection> sections;
}

/// The cells [state]'s view lists, over the lists the views always had: All its mixed items, Playlists
/// under By You ([LibraryContent.shownPlaylists]), Albums narrowed to its kind filter
/// ([LibraryContent.shownAlbums]), Songs with its foot, Favorites in its three groups.
LibraryCollectionModel libraryCollection(LibraryContent state) {
  final tab = state.selected;
  final cells = <LibraryCell>[const LibraryHeadCell()];
  if (tab == LibraryTab.albums && state.albumKindFilters.isNotEmpty && state.sorted.albums != null) {
    cells.add(const LibraryKindFilterCell());
  }
  final leading = cells.length;
  List<LibraryCell>? itemCells(SortedView? view) => view?.items.map(_itemCell).toList();
  final List<LibraryCell>? items = switch (tab) {
    // All shows "empty" only once every list it mixes has been read.
    LibraryTab.all => switch (state.sorted.all) {
      final all? when all.items.isNotEmpty || state.allSettled => itemCells(all),
      _ => null,
    },
    LibraryTab.playlists => itemCells(state.shownPlaylists),
    LibraryTab.artists => itemCells(state.sorted.artists),
    LibraryTab.albums => itemCells(state.shownAlbums),
    LibraryTab.songs => switch (state.songs) {
      final songs? => [for (final (i, t) in songs.indexed) LibrarySongCell(t, i, favorite: false)],
      null => null,
    },
    LibraryTab.favorites => switch (state.favorites) {
      final f? => [
        if (f.artists.isNotEmpty) ...[
          const LibrarySectionCell(LibraryFavoritesSection.artists),
          for (final a in f.artists) LibraryArtistCell(a),
        ],
        if (f.albums.isNotEmpty) ...[
          const LibrarySectionCell(LibraryFavoritesSection.albums),
          for (final a in f.albums) LibraryAlbumCell(a),
        ],
        if (f.tracks.isNotEmpty) ...[
          const LibrarySectionCell(LibraryFavoritesSection.songs),
          for (final (i, t) in f.tracks.indexed) LibrarySongCell(t, i, favorite: true),
        ],
      ],
      null => null,
    },
  };
  if (items == null) {
    cells.add(LibraryStatusCell(tab, loading: true));
  } else if (items.isEmpty) {
    cells.add(LibraryStatusCell(tab, loading: false));
  } else {
    cells.addAll(items);
  }
  if (tab == LibraryTab.songs && items != null && state.songsMore != SongsMore.none) {
    cells.add(LibraryFootCell(state.songsMore));
  }
  final sections = switch (tab) {
    // Playlists gets the handle alone (no labels); a narrowed Albums shelf has no sections of its own.
    LibraryTab.all || LibraryTab.artists => state.sorted.of(tab)?.sections ?? const <FastScrollSection>[],
    LibraryTab.albums => state.shownAlbums?.sections ?? const <FastScrollSection>[],
    LibraryTab.playlists || LibraryTab.songs || LibraryTab.favorites => const <FastScrollSection>[],
  };
  return LibraryCollectionModel(
    cells: cells,
    leadingItems: leading,
    itemCount: items?.length ?? 0,
    sections: sections,
  );
}

/// The views with a fast scroller: read by name or by when they were opened, and Playlists (owner
/// 2026-12-02); not Songs (a service's own order) nor Favorites (three short groups).
bool libraryHasFastScroller(LibraryTab tab) =>
    tab == LibraryTab.all || tab == LibraryTab.artists || tab == LibraryTab.albums || tab == LibraryTab.playlists;

LibraryCell _itemCell(LibraryItem item) => switch (item) {
  LibraryArtistItem(:final artist) => LibraryArtistCell(artist),
  LibraryAlbumItem(:final album) => LibraryAlbumCell(album),
  LibraryPlaylistItem(:final playlist) => LibraryPlaylistCell(playlist),
};
