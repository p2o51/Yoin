/// What the search's All page shows for one query (owner 2026-11-20,
/// prototype v3.1 in #Yoin:#18; :shared search/SearchPage.kt, ported against
/// memory-search.json): the service's rows and the listener's memories merged
/// into the same sections — no Memories section — as Home's Jump Back In
/// tiles. A song met through a note, an album met through its memory's words,
/// is a 1×2 tile; everything else a 1×1. Sections are ordered by how well
/// they met the query; inside one, the tiles interleave the way Home's shelf
/// does ([packSearchTiles]).
///
/// The service's rows go in as names only ([SearchServiceRows]) and come back
/// as indexes into those lists, so the screen keeps its own Track / Album /
/// Artist / Playlist.
library;

import '../../theme/tokens.dart' show SearchTokens;
import 'memory_search.dart';
import 'search_match.dart';
import 'search_row_match.dart';

/// The All page's sections, in their default order.
enum SearchSection { songs, albums, artists, playlists }

/// A row the service returned, as search reads it: provider, raw id and names.
final class SearchSongRow {
  const SearchSongRow({required this.provider, required this.rawId, this.title, this.artist, this.album});
  final String provider;
  final String rawId;
  final String? title;
  final String? artist;
  final String? album;
  String get key => '$provider:$rawId';
}

final class SearchAlbumRow {
  const SearchAlbumRow({required this.provider, required this.rawId, required this.name, this.artist});
  final String provider;
  final String rawId;
  final String name;
  final String? artist;
  String get key => '$provider:$rawId';
  SearchAlbumRef get ref => (provider: provider, rawId: rawId);
}

final class SearchArtistRow {
  const SearchArtistRow({required this.provider, required this.rawId, required this.name});
  final String provider;
  final String rawId;
  final String name;
  String get key => '$provider:$rawId';
}

final class SearchPlaylistRow {
  const SearchPlaylistRow({required this.provider, required this.rawId, required this.name, this.owner});
  final String provider;
  final String rawId;
  final String name;
  final String? owner;
  String get key => '$provider:$rawId';
}

/// What the service answered, in its order.
final class SearchServiceRows {
  const SearchServiceRows({
    this.songs = const [],
    this.albums = const [],
    this.artists = const [],
    this.playlists = const [],
  });
  final List<SearchSongRow> songs;
  final List<SearchAlbumRow> albums;
  final List<SearchArtistRow> artists;
  final List<SearchPlaylistRow> playlists;
}

/// What a tile is. [note] and [memory] come from the ledger alone; the rest are service rows.
enum SearchTileKind { song, note, album, memory, artist, playlist }

/// One tile of a section. [index] points into [SearchServiceRows]' list of
/// its kind; -1 for a ledger tile. [wide] tiles take two cells.
final class SearchPageTile {
  const SearchPageTile({
    required this.kind,
    required this.key,
    required this.index,
    required this.score,
    required this.wide,
    this.note,
    this.hit,
    this.attachment,
  });

  final SearchTileKind kind;

  /// Stable across reloads: the list key (`song:provider:id`, `note:entryId`,
  /// `album:…`, `memory:albumKey`, `artist:…`, `playlist:…`).
  final String key;
  final int index;
  final SearchScore score;

  final bool wide;

  /// Song: one of this account's notes on it the query met, shown beside the cover. Note: the note.
  final NoteSearchHit? note;

  /// Album: the memory's own words met the query, shown beside the cover. Memory: the hit.
  final MemorySearchHit? hit;

  /// Album: the memory kept on it in the account in use (its mark).
  final MemoryAttachment? attachment;
}

/// One row of packed tiles: at most one wide tile; [wideAtEnd] puts it after the singles (rows alternate).
final class PackedTileRow<T> {
  const PackedTileRow(this.tiles, {this.wideAtEnd = false});
  final List<T> tiles;
  final bool wideAtEnd;
}

final class SearchPageSection {
  const SearchPageSection({
    required this.section,
    required this.tiles,
    required this.allRows,
    required this.more,
    required this.score,
  });

  final SearchSection section;

  /// Every tile of the section: the service's rows in its order, then the ledger's. What its own type chip lists.
  final List<SearchPageTile> tiles;

  /// What All shows of it, packed into rows.
  final List<PackedTileRow<SearchPageTile>> allRows;

  /// Tiles the All page had no room for.
  final int more;
  final SearchScore score;
}

/// The one result the All page leads with, in a large card: [index] into the service's list of [kind].
final class SearchPageBest {
  const SearchPageBest(this.kind, this.index);
  final SearchTileKind kind;
  final int index;
}

final class SearchPageLayout {
  const SearchPageLayout({required this.sections, required this.best, required this.memories});

  static const empty = SearchPageLayout(sections: [], best: null, memories: []);

  final List<SearchPageSection> sections;
  final SearchPageBest? best;

  /// Every note and memory hit, best first: what the Memories type chip lists, one per row.
  final List<SearchPageTile> memories;

  bool get isEmpty => sections.isEmpty && memories.isEmpty;

  SearchPageSection? section(SearchSection section) => sections.where((s) => s.section == section).firstOrNull;
}

/// How many of a list's first rows are the service's own top answers, for the best match between equals.
const _serviceTopRows = 3;

extension SearchRowScores on SearchQuery {
  /// How well this query met one song: its title, its artist or album, or the words of all three together ([scoreRow]).
  SearchScore scoreOfSong(SearchSongRow song) => scoreRow(song.title, [song.artist, song.album]);

  SearchScore scoreOfAlbum(SearchAlbumRow album) => scoreRow(album.name, [album.artist]);

  SearchScore scoreOfArtist(SearchArtistRow artist) => scoreRow(artist.name);

  SearchScore scoreOfPlaylist(SearchPlaylistRow playlist) => scoreRow(playlist.name, [playlist.owner]);

  /// The artist (an index into [SearchServiceRows.artists]) the query names in
  /// full, who then leads the page over songs and albums of that name: "Taylor
  /// Swift" is her, not the song called "Taylor Swift". Null when the service
  /// itself put a song or album of exactly that name first and it is someone
  /// else's: "hello" is Adele's song, though there is a band called Hello. The
  /// service's order decides because its songs may credit the artist in
  /// another script (Jay Chou).
  int? leadingArtist(SearchServiceRows rows) {
    final at = rows.artists.indexWhere((a) => isArtist(a.name));
    if (at < 0) return null;
    final song = rows.songs.firstOrNull;
    final album = rows.albums.firstOrNull;
    final someoneElses =
        (song != null && isTitle(song.title) && !isCredited(song.artist)) ||
        (album != null && isTitle(album.name) && !isCredited(album.artist));
    return someoneElses ? null : at;
  }
}

/// Lays out the All page for [query] from the service's [rows], the ledger's
/// [memories] and the memories [attachments] kept on the albums returned (by
/// album). [activeProfileId] places the ledger's hits: a note on a returned
/// song joins that song's tile only when it's this account's. [columns] is
/// the grid's width in cells (3 on a phone).
///
/// The rule: the service answers and ranks, this only picks the best match.
/// - Rows: every row the service returned stays, in its order. Its search is
///   fuzzy on purpose (typos, aliases, romanisation, meaning), so a name
///   without the words typed is often the right one: "zhou jielun" is 周杰倫.
///   What All has no room for ([maxRows], [maxWide]) waits under the section's
///   own chip.
/// - Best match: the artist named in full ([SearchRowScores.leadingArtist]);
///   else the thing the query names best ([SearchRowMatch.scoreRow]). Between
///   equals, what the service had in its first three rows, then songs before
///   albums before artists before playlists, then the service's order: for
///   "dont stop me now" and "告白气球" the original it put first leads, not a
///   cover further down that is spelled the same way as the query.
SearchPageLayout layoutSearchPage(
  SearchQuery query,
  SearchServiceRows rows,
  MemorySearchMatches memories,
  Map<SearchAlbumRef, MemoryAttachment> attachments,
  String? activeProfileId, {
  int columns = 3,
  int maxRows = SearchTokens.allMaxRows,
  int maxWide = SearchTokens.allMaxWide,
  SearchPageBest? pinnedBest,
  Set<String> pinnedRelevantKeys = const {},
}) {
  if (query.isBlank) return SearchPageLayout.empty;

  // A music link's search (Open in Yoin): the item it names, and the others
  // that match it, rank as named (Kotlin pinnedScore).
  SearchScore pinnedScore(SearchTileKind kind, int index, String key, SearchScore base) {
    final isBest = pinnedBest?.kind == kind && pinnedBest?.index == index;
    if (!isBest && !pinnedRelevantKeys.contains(key)) return base;
    final boosted = SearchScore(MatchTier.primary, isBest ? MatchStrength.exact : MatchStrength.prefix);
    return SearchScore.max(base, boosted);
  }

  // What each row is called earns the best-match card, never a note or memory on it.
  final names = _BestName();

  // Songs: notes on returned songs (this account's) join their tile; the rest stand alone.
  final notesBySong = <String, List<NoteSearchHit>>{};
  for (final n in memories.notes) {
    if (n.profileId == activeProfileId && n.provider != null && n.songId != null) {
      (notesBySong['${n.provider}:${n.songId}'] ??= []).add(n);
    }
  }
  final songTiles = <SearchPageTile>[];
  for (final (index, song) in rows.songs.indexed) {
    NoteSearchHit? note;
    for (final n in notesBySong[song.key] ?? const <NoteSearchHit>[]) {
      if (note == null) {
        note = n;
        continue;
      }
      final s = n.score.compareTo(note.score);
      if (s > 0 || (s == 0 && n.at > note.at)) note = n;
    }
    final own = query.scoreOfSong(song);
    final key = 'song:${song.key}';
    names.offer(SearchTileKind.song, index, pinnedScore(SearchTileKind.song, index, key, own));
    songTiles.add(
      SearchPageTile(
        kind: SearchTileKind.song,
        key: key,
        index: index,
        score: pinnedScore(SearchTileKind.song, index, key, SearchScore.max(own, note?.score ?? SearchScore.none)),
        wide: note != null,
        note: note,
      ),
    );
  }
  final joinedNotes = {for (final t in songTiles) ?t.note?.entryId};
  final returnedSongs = {for (final s in rows.songs) s.key};
  final seenSongs = <String>{};
  final looseNotes = <SearchPageTile>[];
  for (final n in memories.notes) {
    if (joinedNotes.contains(n.entryId)) continue;
    // One tile per song: its best note (the hits are best first).
    final distinct = n.provider != null && n.songId != null ? '${n.profileId}|${n.provider}|${n.songId}' : n.entryId;
    if (!seenSongs.add(distinct)) continue;
    if (n.profileId == activeProfileId &&
        n.provider != null &&
        n.songId != null &&
        returnedSongs.contains('${n.provider}:${n.songId}')) {
      continue;
    }
    looseNotes.add(_noteTile(n));
  }

  // Albums: a memory hit on a returned album (this account's) joins its tile; the rest stand alone.
  final hitsByAlbum = {for (final m in memories.memories) m.album.key: m};
  final albumTiles = <SearchPageTile>[];
  for (final (index, album) in rows.albums.indexed) {
    final ledgerKey = activeProfileId == null ? null : ledgerAlbumKey(activeProfileId, album.provider, album.rawId);
    final found = ledgerKey == null ? null : hitsByAlbum[ledgerKey];
    final hit = found != null && found.field != MemoryHitField.album ? found : null;
    final own = query.scoreOfAlbum(album);
    final key = 'album:${album.key}';
    names.offer(SearchTileKind.album, index, pinnedScore(SearchTileKind.album, index, key, own));
    albumTiles.add(
      SearchPageTile(
        kind: SearchTileKind.album,
        key: key,
        index: index,
        score: pinnedScore(SearchTileKind.album, index, key, SearchScore.max(own, hit?.score ?? SearchScore.none)),
        wide: hit != null,
        hit: hit,
        attachment: attachments[album.ref],
      ),
    );
  }
  final joinedAlbums = {
    if (activeProfileId != null)
      for (final a in rows.albums) ledgerAlbumKey(activeProfileId, a.provider, a.rawId),
  };
  final looseMemories = [
    for (final m in memories.memories)
      if (!joinedAlbums.contains(m.album.key)) _memoryTile(m),
  ];

  SearchPageTile serviceTile(SearchTileKind kind, String key, int index, SearchScore base) {
    final score = pinnedScore(kind, index, key, base);
    names.offer(kind, index, score);
    return SearchPageTile(kind: kind, key: key, index: index, score: score, wide: false);
  }

  final artistTiles = [
    for (final (index, artist) in rows.artists.indexed)
      serviceTile(SearchTileKind.artist, 'artist:${artist.key}', index, query.scoreOfArtist(artist)),
  ];
  final playlistTiles = [
    for (final (index, playlist) in rows.playlists.indexed)
      serviceTile(SearchTileKind.playlist, 'playlist:${playlist.key}', index, query.scoreOfPlaylist(playlist)),
  ];

  final sections = stableSorted(
    [
      ?_section(
        SearchSection.songs,
        songTiles,
        looseNotes,
        columns, maxRows, maxWide),
      ?_section(
        SearchSection.albums,
        albumTiles,
        looseMemories,
        columns, maxRows, maxWide),
      ?_section(SearchSection.artists, artistTiles, const [], columns, maxRows, maxWide),
      ?_section(SearchSection.playlists, playlistTiles, const [], columns, maxRows, maxWide),
    ],
    (a, b) {
      final s = b.score.compareTo(a.score);
      return s != 0 ? s : a.section.index.compareTo(b.section.index);
    },
  );

  final memoryTiles = stableSorted(
    [
      for (final t in songTiles)
        if (t.note != null) t,
      ...looseNotes,
      for (final t in albumTiles)
        if (t.hit != null) t,
      for (final t in looseMemories)
        if (t.wide) t,
    ],
    (a, b) {
      final s = b.score.compareTo(a.score);
      return s != 0 ? s : a.key.compareTo(b.key);
    },
  );

  return SearchPageLayout(
    sections: sections,
    best: switch ((pinnedBest, query.leadingArtist(rows))) {
      (final pinned?, _) when _isIn(pinned, rows) => pinned,
      (_, final artist?) => SearchPageBest(SearchTileKind.artist, artist),
      _ => names.best,
    },
    memories: memoryTiles,
  );
}

SearchPageTile _noteTile(NoteSearchHit note) => SearchPageTile(
  kind: SearchTileKind.note,
  key: 'note:${note.entryId}',
  index: -1,
  score: note.score,
  wide: true,
  note: note,
);

SearchPageTile _memoryTile(MemorySearchHit hit) => SearchPageTile(
  kind: SearchTileKind.memory,
  key: 'memory:${hit.album.key}',
  index: -1,
  score: hit.score,
  wide: hit.field != MemoryHitField.album,
  hit: hit,
);

SearchPageSection? _section(
  SearchSection section,
  List<SearchPageTile> service,
  List<SearchPageTile> ledger,
  int columns,
  int maxRows,
  int maxWide,
) {
  if (service.isEmpty && ledger.isEmpty) return null;
  // The service's order stands inside its rows (it ranks by more than names); the ledger's hits follow.
  final tiles = [...service, ...ledger];
  final packed = packSearchTiles(tiles, columns, maxRows: maxRows, maxWide: maxWide, isWide: (t) => t.wide);
  var score = SearchScore.none;
  for (final (i, t) in tiles.indexed) {
    score = i == 0 ? t.score : SearchScore.max(score, t.score);
  }
  return SearchPageSection(
    section: section,
    tiles: tiles,
    allRows: packed,
    more: tiles.length - packed.fold(0, (sum, row) => sum + row.tiles.length),
    score: score,
  );
}

bool _isIn(SearchPageBest best, SearchServiceRows rows) {
  final count = switch (best.kind) {
    SearchTileKind.song => rows.songs.length,
    SearchTileKind.album => rows.albums.length,
    SearchTileKind.artist => rows.artists.length,
    SearchTileKind.playlist => rows.playlists.length,
    SearchTileKind.note || SearchTileKind.memory => 0,
  };
  return best.index >= 0 && best.index < count;
}

/// The row the query names best, offered in kind then service order: the first of equals stays.
final class _BestName {
  SearchScore _score = SearchScore.none;
  bool _isTop = false;
  SearchPageBest? best;

  void offer(SearchTileKind kind, int index, SearchScore score) {
    if (!score.isStrongName) return;
    final top = index < _serviceTopRows;
    final order = score.compareTo(_score);
    if (best != null && (order < 0 || (order == 0 && (_isTop || !top)))) return;
    _score = score;
    _isTop = top;
    best = SearchPageBest(kind, index);
  }
}

/// Packs [tiles] (in rank order) into rows of [columns] cells, Home's Jump
/// Back In way: a row holding a 1×2 ([isWide]) is that 1×2 and `columns - 2`
/// singles; the 1×2 rows are spread between rows of singles rather than
/// stacked, and alternate sides. A full row of singles leads when there is
/// one (names rank above notes); a short one goes last, so no row in the
/// middle has a hole. At most [maxRows] rows and [maxWide] 1×2s (0 = no
/// limit); a 1×2 over the limit is left out, as is what doesn't fit.
List<PackedTileRow<T>> packSearchTiles<T>(
  List<T> tiles,
  int columns, {
  int maxRows = 0,
  int maxWide = 0,
  required bool Function(T) isWide,
}) {
  if (tiles.isEmpty) return const [];
  final cols = columns < 2 ? 2 : columns;
  final allWides = tiles.where(isWide).toList();
  final wides = maxWide > 0 ? allWides.take(maxWide).toList() : allWides;
  final singles = tiles.where((t) => !isWide(t)).toList();
  final perWide = cols - 2;
  final pairN = wides.length * perWide < singles.length ? wides.length * perWide : singles.length;
  final restN = singles.length - pairN;
  var singleRows = (restN + cols - 1) ~/ cols;
  final leadSingle = restN >= cols;
  // Leading full rows take the best singles; otherwise the best ride beside the 1×2s.
  final rest = leadSingle ? singles.take(restN).toList() : singles.skip(pairN).toList();
  final pairs = leadSingle ? singles.skip(restN).toList() : singles.take(pairN).toList();
  var restAt = 0;
  var pairAt = 0;
  final plan = <bool>[]; // true = a 1×2 row
  var w = wides.length;
  if (leadSingle && singleRows > 0) {
    plan.add(false);
    singleRows--;
  }
  while (w > 0 || singleRows > 0) {
    if (w > 0) {
      plan.add(true);
      w--;
    }
    if (singleRows > 0 && (restN % cols == 0 || singleRows > 1 || w == 0)) {
      plan.add(false);
      singleRows--;
    }
  }
  final rows = <PackedTileRow<T>>[];
  var nextWide = 0;
  var side = 0;
  for (final wideRow in plan) {
    if (maxRows > 0 && rows.length >= maxRows) break;
    if (wideRow) {
      final row = <T>[wides[nextWide++]];
      for (var k = 0; k < perWide && pairAt < pairs.length; k++) {
        row.add(pairs[pairAt++]);
      }
      rows.add(PackedTileRow(row, wideAtEnd: side % 2 == 1));
      side++;
    } else {
      final row = <T>[];
      for (var k = 0; k < cols && restAt < rest.length; k++) {
        row.add(rest[restAt++]);
      }
      rows.add(PackedTileRow(row));
    }
  }
  return rows;
}
