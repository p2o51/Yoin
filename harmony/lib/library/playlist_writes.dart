import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/activity/activity.dart';
import '../data/model/model.dart';
import '../data/source/music_source.dart';
import '../detail/detail_cache.dart';

/// Bumped after every playlist write that landed: Library re-reads its
/// playlists, an open playlist page re-reads itself.
class PlaylistsRevision extends Notifier<int> {
  @override
  int build() => 0;

  void bump() => state++;
}

final playlistsRevisionProvider = NotifierProvider<PlaylistsRevision, int>(PlaylistsRevision.new);

/// The account in use's profile id, rebuilt with the active source (null with
/// no account, or where the profiles can't be read). A playlist edit carries
/// the id it was made under and is not sent once another account is in use
/// (Android's currentProfileId checks): the same playlist id on that account
/// is another playlist.
final playlistAccountProvider = FutureProvider<String?>((ref) async {
  try {
    await ref.watch(activeSourceProvider.future);
    return (await ref.watch(profileRepositoryProvider).activeProfile())?.id;
  } catch (_) {
    return null;
  }
});

/// What the active account can do to playlists (null source = nothing).
({bool canAdd, bool canEdit}) playlistAbilities(MusicSource? source) {
  final caps = source?.capabilities ?? const <Capability>{};
  final canAdd = source?.playlistWrites != null;
  return (canAdd: canAdd, canEdit: canAdd && caps.contains(Capability.playlistsWrite));
}

/// The one way the app changes playlists (Android repository playlist
/// writes): the source write, then the playlist's cached page dropped and
/// [playlistsRevisionProvider] bumped. Throws what the source throws;
/// [UnsupportedSourceOperation] when the account has no playlist writes.
class PlaylistWrites {
  PlaylistWrites(this._ref);
  final Ref _ref;

  Future<(MusicSource, MusicPlaylistWrites)> _writes() async {
    final source = await _ref.read(activeSourceProvider.future);
    final writes = source?.playlistWrites;
    if (source == null || writes == null) throw const UnsupportedSourceOperation('playlists');
    return (source, writes);
  }

  /// The songs of [tracks] this account can file (another service's are left out).
  static List<MediaId> _ids(MusicSource source, List<Track> tracks) => [
    for (final t in tracks)
      if (t.id.provider == source.provider && t.id.rawId.trim().isNotEmpty) t.id,
  ];

  void _changed(MediaId? playlist) {
    if (playlist != null) _ref.read(detailCacheProvider).evict('playlist', playlist);
    _ref.read(playlistsRevisionProvider.notifier).bump();
  }

  Future<Playlist> create(String name, {List<Track> tracks = const []}) async {
    final (source, writes) = await _writes();
    final Playlist created;
    try {
      created = await writes.createPlaylist(name.trim(), tracks: _ids(source, tracks));
    } on PartialPlaylistCreate catch (partial) {
      // Made, with the songs so far: the Library shows it, the caller still hears of the failure.
      _changed(partial.playlist.id);
      rethrow;
    }
    _changed(created.id);
    return created;
  }

  Future<void> add(MediaId playlist, List<Track> tracks) async {
    final (source, writes) = await _writes();
    await writes.addTracksToPlaylist(playlist, _ids(source, tracks));
    _changed(playlist);
  }

  /// Appends the songs [songs] (ids, another service's left out) to [playlist]
  /// in one request: Add to playlist's batched writes.
  Future<void> addIds(MediaId playlist, List<MediaId> songs) async {
    final (source, writes) = await _writes();
    final ids = [for (final s in songs) if (s.provider == source.provider && s.rawId.trim().isNotEmpty) s];
    if (ids.isEmpty) return;
    await writes.addTracksToPlaylist(playlist, ids);
    _changed(playlist);
  }

  /// Takes every copy of each of [songs] out of [playlist] (Android
  /// removeTracksEverywhere): the positions are read from the playlist as the
  /// service holds it now, then removed from the end. None there: nothing is
  /// sent. A service that can't remove (Apple Music) throws.
  Future<void> removeEverywhere(MediaId playlist, List<MediaId> songs) async {
    final (source, writes) = await _writes();
    final read = await source.library.getPlaylist(playlist);
    if (read == null) throw StateError('Playlist $playlist is gone');
    final wanted = songs.toSet();
    final positions = [
      for (final (i, t) in read.tracks.indexed)
        if (wanted.contains(t.id)) i,
    ];
    if (positions.isEmpty) return;
    await writes.removeFromPlaylist(playlist, positions.reversed.toList());
    _changed(playlist);
  }

  /// The account in use now ([playlistAccountProvider]), for an edit to carry.
  String? accountNow() => _ref.read(playlistAccountProvider).value;

  /// Whether [account] (an edit's [accountNow]) is still the one in use.
  Future<bool> isAccountInUse(String? account) async {
    try {
      return await _ref.read(playlistAccountProvider.future) == account;
    } catch (_) {
      return account == null;
    }
  }

  /// [account]'s activity log (null: no account): the one up while it is the
  /// account in use, else one read from storage. An edit answered after a
  /// switch then changes the rows of the account it was made on, not the
  /// next one's.
  Future<ActivityLog?> activityLogOf(String? account) async {
    if (account == null) return null;
    if (await isAccountInUse(account)) return _ref.read(activityLogProvider.future);
    return StoredActivityLog(_ref.read(keyValueStoreProvider), profileId: account);
  }

  Future<void> rename(MediaId playlist, String name) async {
    final (_, writes) = await _writes();
    await writes.renamePlaylist(playlist, name.trim());
    _changed(playlist);
  }

  Future<void> delete(MediaId playlist) async {
    final (_, writes) = await _writes();
    await writes.deletePlaylist(playlist);
    _changed(playlist);
  }

  /// Takes [items] out of [playlist]: each song at the position the page
  /// listed it. Subsonic's updatePlaylist removes by index and checks
  /// nothing, so each index is found in the playlist as the service holds it
  /// now, never taken from the page (Android SubsonicMusicSource
  /// removeTracksFromPlaylist): another client may have edited it since, and
  /// index 1 of a stale [A, B] is A on the service's [X, A, B]. A song listed
  /// twice loses the entry nearest the one tapped; one already gone sends
  /// nothing.
  Future<void> remove(MediaId playlist, List<({MediaId track, int position})> items) async {
    final (source, writes) = await _writes();
    if (items.isEmpty) return;
    final current = [for (final t in (await source.library.getPlaylist(playlist))?.tracks ?? const <Track>[]) t.id];
    final indexes = {for (final item in items) ?playlistIndexNearest(current, item.track, item.position)};
    if (indexes.isNotEmpty) await writes.removeFromPlaylist(playlist, [...indexes]..sort((a, b) => b.compareTo(a)));
    _changed(playlist);
  }

  /// The playlist's songs in [order] (a reorder).
  Future<void> reorder(MediaId playlist, List<Track> order) async {
    final (source, writes) = await _writes();
    await writes.setPlaylistTracks(playlist, _ids(source, order));
    _changed(playlist);
  }
}

final playlistWritesProvider = Provider<PlaylistWrites>(PlaylistWrites.new);

/// Where [song] sits in [songs], a playlist's songs as the service lists
/// them: at [position] when it is there, else its entry nearest to it (a song
/// can be listed twice); null when the playlist no longer has it (Android
/// playlistIndexNearest).
int? playlistIndexNearest(List<MediaId> songs, MediaId song, int position) {
  int? best;
  for (final (i, id) in songs.indexed) {
    if (id != song) continue;
    if (best == null || (i - position).abs() < (best - position).abs()) best = i;
  }
  return best;
}
