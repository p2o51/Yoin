// Add to playlist as Spotify's "Saved in" sheet, while it is open (YOI-49;
// Android NowPlayingPlaylistPickerController, iOS PlaylistPickerSession). It
// reads the playlists the user can add to and which already hold the song
// (Saved in, through [PlaylistMembershipIndex]), stages the user's toggles in
// the shared rules ([PlaylistPicks], the same as Android, iOS and the Mac),
// and when the sheet is dismissed — there is no Cancel or Done — [commit]
// writes them ([PlaylistEditApplier]) with one summary line and Undo, and an
// error per playlist after. One song shows checks and the Favorites row;
// several (an album) only add.
import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/model/model.dart';
import '../data/playlist/playlist_edit_applier.dart';
import '../data/playlist/playlist_membership_index.dart';
import '../data/playlist/playlist_picker.dart';
import '../data/source/music_source.dart';
import '../ui/component/component_strings.dart';
import 'playlist_writes.dart';

/// Saved in's answers, kept for the app's life so the next sheet opens with its checks.
final playlistMembershipProvider = Provider<PlaylistMembershipIndex>((ref) => PlaylistMembershipIndex());

/// What the sheet reads and writes ([SourcePlaylistPickerBackend] in the app, a fake in tests).
abstract interface class PlaylistPickerBackend implements PlaylistEditGateway {
  /// The account the sheet works in (its cache key), or null with no account.
  Future<String?> account();

  /// Whether [account] is still the one in use (an edit made under another is not sent).
  Future<bool> isAccountInUse(String? account);

  bool get canCreate;

  /// The source keeps favourites: one song gets the Favorites row.
  bool get hasFavorites;

  PlaylistMembershipIndex get membership;

  /// The playlists that take songs, in the service's own order.
  Future<List<Playlist>> addablePlaylists();

  /// What [playlist] holds now; null when it can't be read.
  Future<PlaylistContents?> playlistContents(Playlist playlist);

  /// The song's heart as Yoin knows it now.
  bool isFavorite(Track track);
}

/// The active account's playlists and writes, through [PlaylistWrites] (so the
/// Library and an open playlist page re-read) and [FavoriteOverrides] (so the
/// heart shows everywhere at once).
class SourcePlaylistPickerBackend implements PlaylistPickerBackend {
  SourcePlaylistPickerBackend(this._container);

  final ProviderContainer _container;

  MusicSource? get _source => _container.read(activeSourceProvider).value;
  PlaylistWrites get _writes => _container.read(playlistWritesProvider);

  @override
  Future<String?> account() async {
    try {
      return await _container.read(playlistAccountProvider.future);
    } catch (_) {
      return null;
    }
  }

  @override
  Future<bool> isAccountInUse(String? account) => _writes.isAccountInUse(account);

  @override
  bool get canCreate => _source?.playlistWrites != null;

  @override
  bool get hasFavorites => _source?.capabilities.contains(Capability.favorites) ?? false;

  @override
  PlaylistMembershipIndex get membership => _container.read(playlistMembershipProvider);

  @override
  Future<List<Playlist>> addablePlaylists() async {
    final source = await _container.read(activeSourceProvider.future);
    final writes = source?.playlistWrites;
    if (source == null || writes == null) return const [];
    return [
      for (final p in await source.library.getPlaylists())
        if (writes.acceptsTracks(p)) p,
    ];
  }

  @override
  Future<PlaylistContents?> playlistContents(Playlist playlist) async {
    final source = _source;
    if (source == null) return null;
    final read = await source.library.getPlaylist(playlist.id);
    if (read == null) return null;
    return PlaylistContents({for (final t in read.tracks) t.id.rawId});
  }

  @override
  bool isFavorite(Track track) => _container.read(favoriteOverridesProvider.notifier).resolve(track.id, track.isStarred);

  @override
  Future<void> addTracks(MediaId playlistId, List<MediaId> tracks) => _writes.addIds(playlistId, tracks);

  @override
  Future<void> removeTracks(MediaId playlistId, List<MediaId> tracks) => _writes.removeEverywhere(playlistId, tracks);

  @override
  Future<Playlist> createPlaylist(String name) => _writes.create(name);

  @override
  Future<void> deletePlaylist(MediaId id) => _writes.delete(id);

  @override
  Future<void> setFavorite(Track track, bool favorite) async {
    final ok = await _container
        .read(favoriteOverridesProvider.notifier)
        .setFavorite(track.id, target: favorite, previous: !favorite);
    if (!ok) throw StateError('favorite not written');
  }
}

/// One playlist row of the sheet. [key] is its [MediaId] as a string (the shared picks' id).
@immutable
class PlaylistPickerRow {
  const PlaylistPickerRow({
    required this.key,
    required this.playlist,
    required this.updatedAtMs,
    required this.libraryIndex,
  });

  final String key;
  final Playlist playlist;
  final int? updatedAtMs;
  final int libraryIndex;

  MediaId get id => playlist.id;
  String get name => playlist.name;
  int? get songCount => playlist.songCount;
  CoverRef? get cover => playlist.coverArt;

  /// Whether a song can come out of it. An Apple Music library playlist takes
  /// songs but Apple's API removes none: its Saved in check can't be cleared.
  bool get removable => playlist.canWrite;

  PickerPlaylist forOrder() => PickerPlaylist(key, name, updatedAtMs, libraryIndex);

  PlaylistPickerRow withUpdatedAt(int? at) =>
      PlaylistPickerRow(key: key, playlist: playlist, updatedAtMs: at, libraryIndex: libraryIndex);
}

enum PlaylistPickerListState { loading, ready, failed }

/// A line for the shell's snackbar, with its action where there is one (Undo).
typedef PlaylistNoticeSink = void Function(String text, {String? actionLabel, VoidCallback? onAction});

class PlaylistPickerSession extends ChangeNotifier {
  PlaylistPickerSession({
    required List<Track> tracks,
    required this.backend,
    required this.strings,
    required this.notice,
    PlaylistEditApplier? applier,
    DateTime Function()? clock,
  }) : tracks = _distinct(tracks),
       canCreate = backend.canCreate,
       _applier = applier ?? PlaylistEditApplier(backend),
       clock = clock ?? DateTime.now,
       _sort = lastSort;

  static List<Track> _distinct(List<Track> tracks) {
    final seen = <MediaId>{};
    return [for (final t in tracks) if (seen.add(t.id)) t];
  }

  /// The order the user last chose, kept for the next sheet (Android `lastSort`).
  static PlaylistPickerSort lastSort = PlaylistPickerSort.recent;

  final List<Track> tracks;
  final PlaylistPickerBackend backend;
  final ComponentStrings strings;
  final PlaylistNoticeSink notice;
  final PlaylistEditApplier _applier;
  final DateTime Function() clock;
  final bool canCreate;

  List<MediaId> get targets => [for (final t in tracks) t.id];

  /// One song: the sheet shows checks and Saved in. Several (an album): adds only, as on the Mac.
  bool get single => tracks.length == 1;

  Map<String, PlaylistPickerRow> _rows = const {};
  Map<String, PlaylistPickerRow> get rows => _rows;

  List<String> _order = const [];

  /// Every row's key in the sheet's order; fixed while the user works, so rows don't move under a finger.
  List<String> get order => _order;

  PlaylistPickerListState _list = PlaylistPickerListState.loading;
  PlaylistPickerListState get list => _list;

  bool _checking = false;

  /// Saved in is still being read for some playlists.
  bool get checking => _checking;

  PlaylistPicks _picks = const PlaylistPicks();
  PlaylistPicks get picks => _picks;

  PlaylistPickerSort _sort;
  PlaylistPickerSort get sort => _sort;

  String _query = '';
  String get query => _query;

  /// The Favorites row shows (one song, a source with favourites).
  bool get hasLikedRow => _picks.likedInitial != null;

  /// The song the Favorites row is for.
  Track? _likedTrack;

  String? _account;

  /// The user has touched the sheet (toggled, searched, named, sorted): the order stays as it is.
  bool _interacted = false;

  /// Its changes were handed to the writer (a dismiss is seen once); later reads land nowhere.
  bool _committed = false;
  bool get committed => _committed;

  /// Whether Recent has times to sort by.
  bool get recentHasTimes => _rows.values.any((r) => r.updatedAtMs != null);

  PickerSections get sections => _picks.sections([for (final k in _order) ?_rows[k]?.forOrder()], _query);

  /// The staged new playlists the query matches.
  List<String> get creates {
    final q = _query.trim().toLowerCase();
    return [for (final c in _picks.creates) if (q.isEmpty || c.toLowerCase().contains(q)) c];
  }

  void _set(VoidCallback change, {bool touch = true}) {
    if (_committed) return;
    if (touch) _interacted = true;
    change();
    notifyListeners();
  }

  // ─────────────────────────────────────────────────────────────── staging

  /// Whether [key]'s row takes a tap: a song can't be taken out of a playlist
  /// the service removes nothing from (its held check stays).
  bool canToggle(String key) {
    final row = _rows[key];
    if (row == null) return false;
    return row.removable || !_picks.isOn(key) || _picks.isPending(key);
  }

  void toggle(String key) {
    if (!canToggle(key)) return;
    _set(() => _picks = _picks.toggle(key));
  }

  void toggleLiked() => _set(() => _picks = _picks.toggleLiked());

  void stageNewPlaylist(String name) => _set(() {
    _picks = _picks.stageCreate(name);
    _query = '';
  });

  void unstageNewPlaylist(String name) => _set(() => _picks = _picks.unstageCreate(name));

  void setQuery(String query) {
    if (query == _query) return;
    _set(() => _query = query);
  }

  void setSort(PlaylistPickerSort sort) {
    lastSort = sort;
    _set(() {
      _sort = sort;
      _order = _ordered(_rows.values, sort);
    });
  }

  // ─────────────────────────────────────────────────────────────── reading

  /// Reads the playlists and Saved in (and the heart, for one song).
  Future<void> load() async {
    if (single && backend.hasFavorites) {
      final track = tracks.single;
      _likedTrack = track;
      _set(() => _picks = _picks.copyWith(likedInitial: () => backend.isFavorite(track)), touch: false);
    }
    final account = await backend.account();
    _account = account;
    final List<Playlist> playlists;
    try {
      playlists = await backend.addablePlaylists();
    } catch (_) {
      _set(() => _list = PlaylistPickerListState.failed, touch: false);
      return;
    }
    if (_committed) return;
    final byKey = {for (final p in playlists) p.id.toString(): p};
    final rows = <String, PlaylistPickerRow>{};
    final holding = <String, bool>{};
    final target = single ? tracks.single.id.rawId : null;
    for (final (i, p) in playlists.indexed) {
      final cached = account == null ? null : backend.membership.peek(account, p);
      final key = p.id.toString();
      rows[key] = PlaylistPickerRow(
        key: key,
        playlist: p,
        updatedAtMs: _updatedAt(p, cached?.contents),
        libraryIndex: i,
      );
      if (target != null && cached != null) holding[key] = cached.contents.trackIds.contains(target);
    }
    final stale = account == null ? const <Playlist>[] : backend.membership.stale(account, playlists);
    _set(() {
      _rows = rows;
      _order = _ordered(rows.values, _sort);
      _list = PlaylistPickerListState.ready;
      _checking = stale.isNotEmpty;
      _picks = _picks.withHolding(holding);
    }, touch: false);
    if (account == null || stale.isEmpty) return;
    // The rows in view come first: the scan goes in the order the sheet shows.
    final inOrder = [for (final k in _order) ?byKey[k]];
    await backend.membership.refresh(
      account,
      inOrder,
      read: backend.playlistContents,
      onAnswer: (playlist, contents) {
        if (contents == null) return;
        final key = playlist.id.toString();
        _set(() {
          final old = _rows[key];
          if (old == null) return;
          _rows = {..._rows, key: old.withUpdatedAt(_updatedAt(playlist, contents))};
          if (target != null) _picks = _picks.withHolding({key: contents.trackIds.contains(target)});
        }, touch: false);
      },
    );
    // A cold scan can only now sort by time: re-order once, unless the user has started.
    _set(() {
      _checking = false;
      if (!_interacted) _order = _ordered(_rows.values, _sort);
    }, touch: false);
  }

  static int? _epochMs(String? iso) =>
      iso == null || iso.trim().isEmpty ? null : DateTime.tryParse(iso)?.millisecondsSinceEpoch;

  static int? _updatedAt(Playlist playlist, PlaylistContents? contents) =>
      _epochMs(contents?.latestAddedAt) ?? _epochMs(playlist.updatedAt);

  static List<String> _ordered(Iterable<PlaylistPickerRow> rows, PlaylistPickerSort sort) => [
    for (final p in PlaylistPickerOrder.sort([for (final r in rows) r.forOrder()], sort)) p.id,
  ];

  // ─────────────────────────────────────────────────────────────── writing

  /// The sheet was dismissed (a swipe, the scrim, back, the handle): writes
  /// what was staged — optimistic, one line with Undo now, errors per
  /// playlist after. Nothing staged: it only closes. Completes when the
  /// writes have answered (tests wait on it; the sheet doesn't).
  Future<void> commit() async {
    if (_committed) return;
    _committed = true;
    final plan = _picks.plan(order: _order);
    if (plan.isEmpty) return;
    final likedName = strings.playlistFavorites;
    final edits = <PlaylistEdit>[
      for (final name in plan.creates) PlaylistEditCreate(name),
      for (final key in plan.adds)
        if (_rows[key] case final r?) PlaylistEditAdd(r.id, r.name),
      for (final key in plan.removes)
        if (_rows[key] case final r?) PlaylistEditRemove(r.id, r.name),
      if (plan.like case final like? when _likedTrack != null) PlaylistEditLike(like, likedName),
    ];
    if (edits.isEmpty) return;
    final account = _account;
    if (!await backend.isAccountInUse(account)) return;
    final targets = this.targets;
    final rawIds = [for (final t in targets) t.rawId];
    final like = _likedTrack;
    final membership = backend.membership;
    // Saved in shows the change at once (and the next sheet opens with it).
    if (account != null) {
      for (final e in edits) {
        _record(membership, account, e, rawIds, undo: false);
      }
    }
    final apply = _applier.apply(edits, targets, like).then((result) {
      if (account != null) {
        for (final failed in result.failed) {
          _record(membership, account, failed.edit, rawIds, undo: true);
        }
        for (final done in result.applied) {
          if (done.createdId case final id?) membership.recordWrite(account, id, added: rawIds);
        }
      }
      final text = _failureText(result);
      if (text != null) notice(text);
      return result;
    });
    final summary = _summary(edits);
    if (summary != null) {
      notice(summary, actionLabel: strings.playlistUndo, onAction: () => unawaited(_undo(apply, targets, like, account, rawIds)));
    }
    await apply;
  }

  static void _record(PlaylistMembershipIndex index, String account, PlaylistEdit edit, List<String> rawIds, {required bool undo}) {
    switch (edit) {
      case PlaylistEditAdd(:final playlistId):
        undo ? index.recordWrite(account, playlistId, removed: rawIds) : index.recordWrite(account, playlistId, added: rawIds);
      case PlaylistEditRemove(:final playlistId):
        undo ? index.recordWrite(account, playlistId, added: rawIds) : index.recordWrite(account, playlistId, removed: rawIds);
      case PlaylistEditCreate() || PlaylistEditLike():
        break;
    }
  }

  Future<void> _undo(
    Future<PlaylistApplyResult> apply,
    List<MediaId> targets,
    Track? like,
    String? account,
    List<String> rawIds,
  ) async {
    final PlaylistApplyResult result;
    try {
      result = await apply;
    } catch (_) {
      return;
    }
    final notUndone = await _applier.undo(result, targets, like);
    if (account != null) {
      final membership = backend.membership;
      for (final done in result.applied) {
        if (notUndone.contains(done.edit)) continue;
        switch (done.edit) {
          case PlaylistEditAdd(:final playlistId):
            membership.recordWrite(account, playlistId, removed: rawIds);
          case PlaylistEditRemove(:final playlistId):
            membership.recordWrite(account, playlistId, added: rawIds);
          case PlaylistEditCreate():
            if (done.createdId case final id?) membership.forget(account, id);
          case PlaylistEditLike():
            break;
        }
      }
    }
    notice(notUndone.isEmpty ? strings.playlistUndone : strings.playlistUndoPartial);
  }

  /// "Added to X", "… and N more", "Removed from X", "Updated N playlists". Favorites counts as a playlist.
  String? _summary(List<PlaylistEdit> edits) {
    final added = [
      for (final e in edits)
        if (e is PlaylistEditAdd || e is PlaylistEditCreate || (e is PlaylistEditLike && e.favorite)) e.name,
    ];
    final removed = [
      for (final e in edits)
        if (e is PlaylistEditRemove || (e is PlaylistEditLike && !e.favorite)) e.name,
    ];
    return switch (PlaylistEditSummary.of(added, removed)) {
      null => null,
      PlaylistEditSummaryAdded(:final first, :final more) =>
        more == 0 ? strings.addedTo(first) : strings.addedToMore(first, more),
      PlaylistEditSummaryRemoved(:final first, :final more) =>
        more == 0 ? strings.removedFrom(first) : strings.removedFromMore(first, more),
      PlaylistEditSummaryUpdated(:final count) => strings.updatedPlaylists(count),
    };
  }

  /// "Couldn't add to X" for one failure; "Couldn't update X, Y" naming each when several fail.
  String? _failureText(PlaylistApplyResult result) {
    final failed = result.failed;
    if (failed.isEmpty) return null;
    if (failed.length == 1) {
      final only = failed.single;
      return switch (only.edit) {
        PlaylistEditAdd(:final name) => strings.couldntAddTo(name),
        PlaylistEditRemove(:final name) => strings.couldntRemoveFrom(name),
        PlaylistEditCreate(:final name) =>
          only.createdId != null ? strings.createdButFailed(name) : strings.couldntCreate(name),
        PlaylistEditLike(:final favorite) => favorite ? strings.couldntSaveFavorite : strings.couldntRemoveFavorite,
      };
    }
    // Each playlist named; the list separator is copy ("A, B" / "A、B").
    final names = [for (final f in failed) f.edit.name];
    return strings.couldntUpdatePlaylists(names.skip(1).fold(names.first, strings.listJoin));
  }

  /// "Updated today / yesterday / 3 days ago / last week / in November" (Android `updatedLabel`).
  String? updatedLabel(int? atMs) {
    if (atMs == null) return null;
    final at = DateTime.fromMillisecondsSinceEpoch(atMs);
    final now = clock();
    final days = DateTime.utc(now.year, now.month, now.day).difference(DateTime.utc(at.year, at.month, at.day)).inDays;
    if (days <= 0) return strings.playlistUpdatedToday;
    if (days == 1) return strings.playlistUpdatedYesterday;
    if (days < 7) return strings.playlistUpdatedDays(days);
    if (days < 14) return strings.playlistUpdatedLastWeek;
    return strings.playlistUpdatedIn(at.month);
  }
}
