import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/model/model.dart';
import '../data/source/music_source.dart';
import '../detail/detail_cache.dart';
import 'playlist_writes.dart';

/// What an album's library row says (Android AlbumLibraryRow). Android's Remove
/// is Spotify's; HarmonyOS has no Spotify account.
enum AlbumLibraryRow {
  /// Not in the library, or not all of it.
  save,

  /// On its way in; the row only says so.
  saving,

  /// In the library; the row only says so, as Apple Music has no way for an
  /// app to take it out: its own app does that (Open in Apple Music).
  inLibrary;

  bool get acts => this == save;
}

/// Bumped when an album went into the library or was found gone from it:
/// Library reads its lists again. [songs]: the ones known to be there now.
class LibraryRevision extends Notifier<({int count, Set<MediaId> songs})> {
  @override
  ({int count, Set<MediaId> songs}) build() => (count: 0, songs: const {});

  void bump(Set<MediaId> songs) => state = (count: state.count + 1, songs: songs);
}

final libraryRevisionProvider = NotifierProvider<LibraryRevision, ({int count, Set<MediaId> songs})>(
  LibraryRevision.new,
);

/// An album of one account: a switch in the middle of an add leaves both right.
typedef AccountAlbum = (String account, MediaId album);

/// What is known of the albums asked about, and the adds under way.
@immutable
final class AlbumLibraryState {
  const AlbumLibraryState({this.known = const {}, this.adding = const {}});

  final Map<AccountAlbum, LibraryMembership> known;
  final Set<AccountAlbum> adding;

  /// [album]'s row in [account]; null leaves it out (not known yet).
  AlbumLibraryRow? rowOf(AccountAlbum album) {
    if (adding.contains(album)) return AlbumLibraryRow.saving;
    return switch (known[album]) {
      LibraryMembership.added => AlbumLibraryRow.inLibrary,
      LibraryMembership.pending => AlbumLibraryRow.saving,
      LibraryMembership.notAdded => AlbumLibraryRow.save,
      LibraryMembership.unknown || null => null,
    };
  }
}

/// Whole albums into a library that says later whether it has them (Android
/// ConfirmedAlbumSaves, YOI-237): the album's page and the Inbox add through
/// here, so an add runs once, goes on when its page is left, and shows wherever
/// the album does. The state is always asked anew ([refresh]): the album may
/// have been added or removed in Apple Music's own app a moment ago.
class AlbumLibrary extends Notifier<AlbumLibraryState> {
  /// Opening a page may ask several times at once; coming back from another
  /// app takes longer (Android SAME_OPENING_MS).
  static const sameOpening = Duration(seconds: 1);

  @visibleForTesting
  static DateTime Function() now = DateTime.now;

  final _running = <AccountAlbum, Future<LibraryMembership>>{};

  /// The newest question about each album; an older one's answer is dropped.
  final _asked = <AccountAlbum, DateTime>{};
  final _question = <AccountAlbum, Object>{};

  @override
  AlbumLibraryState build() => const AlbumLibraryState();

  Future<(String, MusicSource, MusicAlbumSaves)?> _inUse() async {
    final source = await ref.read(activeSourceProvider.future);
    final account = await ref.read(playlistAccountProvider.future);
    final saves = source?.albumSaves;
    if (!ref.mounted || source == null || saves == null || account == null || !_isInUse(source)) return null;
    return (account, source, saves);
  }

  bool _isInUse(MusicSource source) => identical(ref.read(activeSourceProvider).value, source);

  /// Asks the library what it has of [album]. A failed question leaves what was known.
  Future<void> refresh(MediaId album) => _refresh(album);

  /// [afterAdd]: an add nobody confirmed ended just now, and may have put some of the songs in.
  Future<void> _refresh(MediaId album, {bool afterAdd = false}) async {
    try {
      final inUse = await _inUse();
      if (inUse == null) return;
      final (account, source, saves) = inUse;
      if (album.provider != source.provider) return;
      final key = (account, album);
      final at = now();
      if (_running.containsKey(key)) return;
      final last = _asked[key];
      if (!afterAdd && last != null && at.difference(last) < sameOpening) return;
      _asked[key] = at;
      final question = _question[key] = Object();
      final answer = await saves.albumInLibrary(album);
      // Asked again since, or before an add: the newer one knows better. Another account's answer isn't this one's.
      if (!ref.mounted || !identical(_question[key], question) || !_isInUse(source)) return;
      final before = state.known[key];
      _learn(key, answer.membership);
      final partlyIn = afterAdd && answer.songs.isNotEmpty;
      if (partlyIn || before != null && before != answer.membership) _changed(album, answer.songs);
    } catch (_) {
      // What was known stays.
    }
  }

  void _learn(AccountAlbum key, LibraryMembership membership) =>
      state = AlbumLibraryState(known: {...state.known, key: membership}, adding: {..._running.keys});

  /// Library's lists again; a library album's own page lists the songs it has now.
  void _changed(MediaId album, Set<MediaId> songs) {
    if (album.rawId.startsWith('library:')) ref.read(detailCacheProvider).evict('album', album);
    ref.read(libraryRevisionProvider.notifier).bump(songs);
  }

  /// Puts the whole of [album] in the library of the account in use; a second
  /// call while one is under way waits for that one. Throws when the service
  /// refused it, or accepted it and never had it.
  Future<LibraryMembership> save(MediaId album) async {
    final inUse = await _inUse();
    if (inUse == null) throw const UnsupportedSourceOperation('saveAlbum');
    final (account, source, saves) = inUse;
    final key = (account, album);
    if (_running[key] case final running?) return running;
    final add = _running[key] = _save(key, source, saves);
    // A question still out was asked before the add.
    _question.remove(key);
    state = AlbumLibraryState(known: state.known, adding: {..._running.keys});
    return add;
  }

  Future<LibraryMembership> _save(AccountAlbum key, MusicSource source, MusicAlbumSaves saves) async {
    final album = key.$2;
    try {
      final AlbumInLibrary answer;
      try {
        // Not before [save] has put this future in [_running].
        await null;
        answer = await saves.saveAlbum(album);
      } finally {
        _running.remove(key);
      }
      if (!ref.mounted) return answer.membership;
      _learn(key, answer.membership);
      if (answer.membership == LibraryMembership.added && _isInUse(source)) _changed(album, answer.songs);
      return answer.membership;
    } catch (error) {
      if (ref.mounted) {
        state = AlbumLibraryState(known: state.known, adding: {..._running.keys});
        if (error is LibraryAddUnconfirmed && _isInUse(source)) unawaited(_refresh(album, afterAdd: true));
      }
      rethrow;
    }
  }
}

final albumLibraryProvider = NotifierProvider<AlbumLibrary, AlbumLibraryState>(AlbumLibrary.new);

/// [album]'s library row in the account in use; null leaves it out: an account
/// without one, or not known yet.
final albumLibraryRowProvider = Provider.autoDispose.family<AlbumLibraryRow?, MediaId>((ref, album) {
  final source = ref.watch(activeSourceProvider).value;
  final account = ref.watch(playlistAccountProvider).value;
  if (source?.albumSaves == null || account == null || album.provider != source!.provider) return null;
  return ref.watch(albumLibraryProvider.select((s) => s.rowOf((account, album))));
});
