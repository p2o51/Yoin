// A service's playlists held in memory, for Add to playlist's Saved in tests
// (Android FakePlaylistBackend): songs per playlist, every write recorded,
// failures by playlist name.
import 'dart:async';

import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/playlist/playlist_membership_index.dart';
import 'package:yoin/library/playlist_picker_session.dart';

class FakePlaylistBackend implements PlaylistPickerBackend {
  FakePlaylistBackend({
    List<Playlist> playlists = const [],
    Map<String, List<String>> songs = const {},
    this.hasFavorites = true,
    this.canCreate = true,
    this.liked = false,
    this.accountId = 'p1',
    PlaylistMembershipIndex? membership,
  }) : playlists = [...playlists],
       membership = membership ?? PlaylistMembershipIndex(),
       songs = {for (final e in songs.entries) MediaId.subsonic(e.key): [...e.value]};

  final List<Playlist> playlists;

  /// Each playlist's songs (raw ids), in order.
  final Map<MediaId, List<String>> songs;

  /// Every write, as `add:pl:t1,t2`, `remove:pl:t1`, `create:Name`, `delete:pl`, `like:true`.
  final List<String> calls = [];

  /// Writes to playlists with these names (and creates of them) throw.
  final Set<String> failing = {};

  /// Fills of a created playlist throw (it is made, then can't take songs).
  bool failFill = false;

  /// [addablePlaylists] throws.
  bool failList = false;

  /// While set, reads of playlist contents wait for it.
  Completer<void>? holdReads;
  int contentReads = 0;

  bool liked;
  String? accountId;

  @override
  final bool hasFavorites;
  @override
  final bool canCreate;
  @override
  final PlaylistMembershipIndex membership;

  var _created = 0;

  String _nameOf(MediaId id) => playlists.firstWhere((p) => p.id == id, orElse: () => Playlist(id: id, name: id.rawId)).name;

  @override
  Future<String?> account() async => accountId;

  @override
  Future<bool> isAccountInUse(String? account) async => account == accountId;

  @override
  Future<List<Playlist>> addablePlaylists() async {
    if (failList) throw StateError('list');
    return [...playlists];
  }

  @override
  Future<PlaylistContents?> playlistContents(Playlist playlist) async {
    contentReads++;
    await holdReads?.future;
    final held = songs[playlist.id];
    return held == null ? null : PlaylistContents({...held});
  }

  @override
  bool isFavorite(Track track) => liked;

  @override
  Future<void> addTracks(MediaId playlistId, List<MediaId> tracks) async {
    final name = _nameOf(playlistId);
    if (failing.contains(name) || (failFill && playlistId.rawId.startsWith('new-'))) throw StateError('add $name');
    calls.add('add:${playlistId.rawId}:${tracks.map((t) => t.rawId).join(',')}');
    (songs[playlistId] ??= []).addAll(tracks.map((t) => t.rawId));
  }

  @override
  Future<void> removeTracks(MediaId playlistId, List<MediaId> tracks) async {
    final name = _nameOf(playlistId);
    if (failing.contains(name)) throw StateError('remove $name');
    calls.add('remove:${playlistId.rawId}:${tracks.map((t) => t.rawId).join(',')}');
    final raw = tracks.map((t) => t.rawId).toSet();
    songs[playlistId]?.removeWhere(raw.contains);
  }

  @override
  Future<Playlist> createPlaylist(String name) async {
    if (failing.contains(name)) throw StateError('create $name');
    calls.add('create:$name');
    final created = Playlist(id: MediaId.subsonic('new-${++_created}'), name: name, canWrite: true);
    playlists.add(created);
    songs[created.id] = [];
    return created;
  }

  @override
  Future<void> deletePlaylist(MediaId id) async {
    calls.add('delete:${id.rawId}');
    playlists.removeWhere((p) => p.id == id);
    songs.remove(id);
  }

  @override
  Future<void> setFavorite(Track track, bool favorite) async {
    if (failing.contains('Favorites')) throw StateError('like');
    calls.add('like:$favorite');
    liked = favorite;
  }
}

Playlist fakePlaylist(String id, String name, {int? songs, String? updatedAt, bool canWrite = true}) =>
    Playlist(id: MediaId.subsonic(id), name: name, songCount: songs, updatedAt: updatedAt, canWrite: canWrite);

Track fakeTrack(String id, {String title = 'Song', bool starred = false}) =>
    Track(id: MediaId.subsonic(id), title: title, isStarred: starred);
