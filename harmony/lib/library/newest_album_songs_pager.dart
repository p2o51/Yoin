import '../data/model/model.dart';
import '../data/source/music_source.dart';
import 'library_song_pages.dart';
import 'library_sort.dart';

/// Songs for a server with no song list (Subsonic): the songs of albums,
/// newest album first, each album in its page order (Android
/// NewestAlbumSongsPager).
///
/// Each [next] reads one page of [pageAlbums] albums starting [overlap]
/// albums before where the last page ended (an album deleted meanwhile
/// never makes it skip one), opens the new ones at most [inFlight] at a
/// time and returns their songs. A song is listed once however many albums
/// hold it. A page with no new songs reads on, so an empty result means the
/// end. A failed read leaves the pager where it was (a retry re-reads the
/// same albums); an album that fails twice in a row is left out.
/// Library › Songs read a page at a time: [next] gives the next songs (empty
/// at the end), [ended] says nothing more follows.
abstract interface class LibrarySongsPager {
  bool get ended;
  Future<List<Track>> next();
}

/// Songs for a service whose library lists songs of its own (Android
/// readLibrarySongs, Apple Music): its first [size], in title order (Android
/// songsByTitle: Apple sends them in two A–Z runs). They are read as pages of
/// [pageSize] (Apple's limit), at most [parallelism] at once ([readSongPages];
/// the service resolves each page's regional names as it reads it), and
/// [read]'s `onPage` gets the songs so far, ordered, as each page lands.
/// [latinNames] gives Han titles and artists their pinyin first, as
/// Alphabetical does (null when none of them has Han); a page's are looked up
/// as it lands.
final class ServiceLibrarySongsPager implements LibrarySongsPager {
  ServiceLibrarySongsPager(
    this._collection, {
    this.size = 500,
    this.pageSize = 100,
    this.parallelism = 4,
    this.latinNames,
  });

  final MusicLibraryCollection _collection;
  final int size;
  final int pageSize;
  final int parallelism;
  final Future<Map<String, String>>? Function(Iterable<String> names)? latinNames;
  final _cancel = SongPagesCancel();
  bool _ended = false;

  @override
  bool get ended => _ended;

  /// Stops the read for good: see [SongPagesCancel].
  void cancel() => _cancel.cancel();
  bool get cancelled => _cancel.cancelled;

  @override
  Future<List<Track>> next() async {
    if (_ended) return const [];
    return await read() ?? const [];
  }

  /// The whole list (null once [cancel]led); [onPage] gets the songs read so far as each page lands.
  /// Throws when a page before the library's end failed, after [onPage] had the ones that landed.
  Future<List<Track>?> read({void Function(List<Track> soFar)? onPage}) async {
    final latin = <String, String>{};
    final songs = await readSongPages(
      total: size,
      pageSize: pageSize,
      parallelism: parallelism,
      cancel: _cancel,
      readPage: (offset, n) => _collection.librarySongs(size: n, offset: offset),
      prepare: (page) async {
        try {
          final fetch = latinNames?.call({
            for (final t in page) ...[(t.title ?? '').trim(), (t.artist ?? '').trim()],
          });
          if (fetch != null) latin.addAll(await fetch);
        } catch (_) {
          // Sorted by the names as written.
        }
      },
      onArrived: onPage == null ? null : (soFar) => onPage(librarySongsByTitle(soFar, latinNames: latin)),
    );
    if (songs == null) return null;
    _ended = true;
    return librarySongsByTitle(songs, latinNames: latin);
  }
}

final class NewestAlbumSongsPager implements LibrarySongsPager {
  NewestAlbumSongsPager(
    this._library, {
    Future<Album?> Function(MediaId id)? openAlbum,
    this.pageAlbums = 10,
    this.overlap = 5,
    this.inFlight = 3,
  }) : _openAlbum = openAlbum ?? _library.getAlbum;

  final MusicLibrary _library;
  final Future<Album?> Function(MediaId id) _openAlbum;
  final int pageAlbums;
  final int overlap;
  final int inFlight;

  /// Albums consumed so far (the next page starts [overlap] before this).
  int _consumed = 0;
  final _heldAlbums = <MediaId>{};
  MediaId? _lastAlbum;
  final _seenSongs = <MediaId>{};
  final _failures = <MediaId, int>{};
  bool _ended = false;

  @override
  bool get ended => _ended;

  @override
  Future<List<Track>> next() async {
    while (!_ended) {
      final from = _consumed - overlap < 0 ? 0 : _consumed - overlap;
      final size = pageAlbums + (_consumed - from);
      final page = await _library.getAlbumList(AlbumListType.newest, size: size, offset: from);
      if (page.isEmpty) {
        _ended = true;
        break;
      }
      // The new albums are those after the last one already held.
      final lastIndex = _lastAlbum == null ? -1 : page.indexWhere((a) => a.id == _lastAlbum);
      final fresh = [
        for (final (i, a) in page.indexed)
          if (i > lastIndex && !_heldAlbums.contains(a.id)) a,
      ];
      if (fresh.isEmpty) {
        // The server ignores the offset, or the list ended inside the overlap.
        _ended = true;
        break;
      }
      final opened = await _openAll(fresh);
      // Committed only now: a failure above leaves the pager where it was.
      final songs = <Track>[];
      for (final album in opened) {
        for (final track in album?.tracks ?? const <Track>[]) {
          if (_seenSongs.add(track.id)) songs.add(track);
        }
      }
      for (final a in fresh) {
        _heldAlbums.add(a.id);
      }
      _lastAlbum = fresh.last.id;
      _consumed = from + page.indexWhere((a) => a.id == _lastAlbum) + 1;
      if (page.length < size) _ended = true;
      if (songs.isNotEmpty) return songs;
    }
    return const [];
  }

  /// Opens [albums] (in order, [inFlight] at a time). An album that has
  /// failed twice in a row contributes nothing; any other failure throws.
  Future<List<Album?>> _openAll(List<Album> albums) async {
    final results = List<Album?>.filled(albums.length, null);
    Object? error;
    var nextIndex = 0;
    Future<void> worker() async {
      while (nextIndex < albums.length) {
        final i = nextIndex++;
        final id = albums[i].id;
        try {
          results[i] = await _openAlbum(id);
          _failures.remove(id);
        } catch (e) {
          final count = (_failures[id] ?? 0) + 1;
          _failures[id] = count;
          if (count < 2) error ??= e;
        }
      }
    }

    await Future.wait([for (var w = 0; w < inFlight; w++) worker()]);
    if (error != null) throw error!;
    return results;
  }
}
