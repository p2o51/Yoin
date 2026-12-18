/// The Inbox's store (Android data/inbox/InboxRepository.kt; iOS InboxBook):
/// one JSON file in the app's files folder (`inbox/inbox.json`), this device
/// only, never synced or exported. The whole book is held in memory once
/// read; every write that changes the list runs synchronously on it (one
/// "transaction", as Android's Room ones) and is then saved:
///
/// - [add] puts a draft on top. The same thing added again ([InboxDedupe]) is
///   the same row brought to the top, not a second one. Past the cap, the
///   oldest listed entries roll off, quietly: the add itself never fails for room.
/// - [markInLibrary] takes an entry out of the list once it went to a
///   library; [restore] puts it back (the library write failed).
/// - [undo] reverts one [add]; [archive] takes an entry out by hand (kept
///   under 已归档 on the unlimited Inbox, gone on the free one) and
///   [undoArchive] puts it back.
///
/// Rows that leave the list are kept with their state, so 回响 can still say
/// when something was found.
library;

import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/foundation.dart';

import '../../platform/storage/app_files.dart';
import '../openin/music_link.dart';
import 'image/image_text.dart';
import 'image/inbox_image_models.dart';
import 'inbox_models.dart';

/// Where the book is kept.
abstract interface class InboxBookStorage {
  /// The saved text, or null when there is none (or it can't be read).
  Future<String?> read();

  Future<void> write(String json);
}

/// In memory (tests, previews, a build that keeps no files).
final class MemoryInboxBookStorage implements InboxBookStorage {
  MemoryInboxBookStorage([this.text]);

  String? text;

  @override
  Future<String?> read() async => text;

  @override
  Future<void> write(String json) async => text = json;
}

/// `<filesDir>/inbox/inbox.json`, written atomically (a temp file renamed over it).
final class FileInboxBookStorage implements InboxBookStorage {
  FileInboxBookStorage(this._host);

  final AppFilesHost _host;
  final _memory = MemoryInboxBookStorage();

  Future<File?> _file() async {
    final root = await _host.filesDirectory();
    if (root == null) return null;
    return File('${root.path}${Platform.pathSeparator}inbox${Platform.pathSeparator}inbox.json');
  }

  @override
  Future<String?> read() async {
    final file = await _file();
    if (file == null) return _memory.read();
    try {
      return await file.exists() ? await file.readAsString() : null;
    } catch (e) {
      debugPrint('inbox: book unreadable (${e.runtimeType})');
      return null;
    }
  }

  @override
  Future<void> write(String json) async {
    final file = await _file();
    if (file == null) return _memory.write(json);
    await file.parent.create(recursive: true);
    final temp = File('${file.path}.tmp');
    await temp.writeAsString(json, flush: true);
    await temp.rename(file.path);
  }
}

/// An entry found on this month-day [yearsAgo] years ago (回响's data hook, as Android's).
@immutable
final class InboxFind {
  const InboxFind(this.entry, this.yearsAgo);
  final InboxEntry entry;
  final int yearsAgo;
}

class InboxRepository {
  InboxRepository(
    this._storage, {
    int Function()? clock,
    String Function()? newId,
    this.releaseMode = InboxRelease.mode,
    this.debug = kDebugMode,
  }) : _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch),
       _newId = newId ?? _randomId;

  final InboxBookStorage _storage;
  final int Function() _clock;
  final String Function() _newId;
  final InboxReleaseMode releaseMode;

  /// A debug build's capacity page can turn the unlimited Inbox on and off.
  final bool debug;

  final _entries = <String, InboxEntry>{};
  final _matches = <String, Map<String, InboxMatch>>{};
  final _playlists = <String, InboxPlaylist>{};
  final _playlistMatches = <String, Map<String, InboxPlaylistMatch>>{};
  final _originals = <String, InboxOriginal>{};
  final _images = <String, InboxImage>{};
  bool _archiveNoteSeen = false;
  bool? _debugUnlimited;

  Future<void>? _loading;
  Future<void> _saving = Future.value();
  final _changes = StreamController<void>.broadcast();
  int _revision = 0;

  static String _randomId() {
    final r = Random.secure();
    String hex(int n) => List.generate(n, (_) => r.nextInt(16).toRadixString(16)).join();
    return '${hex(8)}-${hex(4)}-4${hex(3)}-${hex(4)}-${hex(12)}';
  }

  /// Each change once it is in memory (the save follows).
  Stream<void> get changes => _changes.stream;

  /// Bumped by every change: a snapshot taken at the same revision is the same.
  int get revision => _revision;

  /// Reads the book once; every call after waits for that read.
  Future<void> ready() => _loading ??= _load();

  Future<void> _load() async {
    final text = await _storage.read();
    if (text == null || text.isEmpty) return;
    try {
      final root = jsonDecode(text);
      if (root is! Map) return;
      for (final e in (root['entries'] as List?) ?? const []) {
        final entry = InboxEntry.fromJson(e);
        if (entry != null) _entries[entry.id] = entry;
      }
      final matches = root['matches'];
      if (matches is Map) {
        for (final MapEntry(:key, :value) in matches.entries) {
          if (key is! String || value is! Map) continue;
          _matches[key] = {
            for (final m in value.entries)
              if (m.key is String && InboxMatch.fromJson(m.value) != null)
                m.key as String: InboxMatch.fromJson(m.value)!,
          };
        }
      }
      for (final p in (root['playlists'] as List?) ?? const []) {
        final playlist = InboxPlaylist.fromJson(p);
        if (playlist != null) _playlists[playlist.entryId] = playlist;
      }
      for (final p in (root['playlistMatches'] as List?) ?? const []) {
        final match = InboxPlaylistMatch.fromJson(p);
        if (match != null) (_playlistMatches[match.entryId] ??= {})[match.profileId] = match;
      }
      for (final o in (root['originals'] as List?) ?? const []) {
        final original = InboxOriginal.fromJson(o);
        if (original != null) _originals[original.entryId] = original;
      }
      // A book from before pictures (YOI-97) has no `images`: none kept.
      for (final i in (root['images'] as List?) ?? const []) {
        final image = InboxImage.fromJson(i);
        if (image != null) _images[image.entryId] = image;
      }
      _archiveNoteSeen = root['archiveNoteSeen'] == true;
      _debugUnlimited = root['debugUnlimited'] is bool ? root['debugUnlimited'] as bool : null;
    } catch (e) {
      debugPrint('inbox: book unreadable (${e.runtimeType})');
    }
  }

  String _encode() => jsonEncode({
    'version': 1,
    'entries': [for (final e in _entries.values) e.toJson()],
    'matches': {
      for (final MapEntry(:key, :value) in _matches.entries)
        if (value.isNotEmpty) key: {for (final m in value.entries) m.key: m.value.toJson()},
    },
    'playlists': [for (final p in _playlists.values) p.toJson()],
    'playlistMatches': [
      for (final byProfile in _playlistMatches.values)
        for (final m in byProfile.values) m.toJson(),
    ],
    'originals': [for (final o in _originals.values) o.toJson()],
    if (_images.isNotEmpty) 'images': [for (final i in _images.values) i.toJson()],
    if (_archiveNoteSeen) 'archiveNoteSeen': true,
    'debugUnlimited': ?_debugUnlimited,
  });

  /// The change is in memory: tell the listeners and save, one save after another.
  void _changed() {
    _revision++;
    final text = _encode();
    _saving = _saving.then((_) => _storage.write(text)).catchError((Object e) {
      debugPrint('inbox: not saved (${e.runtimeType})');
    });
    if (!_changes.isClosed) _changes.add(null);
  }

  /// Waits for every save so far (tests, the app going to the background).
  Future<void> flush() => _saving;

  void dispose() => unawaited(_changes.close());

  // ── entitlement ───────────────────────────────────────────────────────────

  /// Whether the Inbox is unlimited now: the release mode, or a debug build's switch.
  bool get unlimited => (debug ? _debugUnlimited : null) ?? releaseMode == InboxReleaseMode.unlimited;

  /// The cap in force now, or null for the unlimited Inbox.
  int? get limit => InboxCapacity.limit(unlimited: unlimited);

  Future<void> setDebugUnlimited(bool on) async {
    await ready();
    if (!debug) return;
    _debugUnlimited = on;
    _evictOverflow(_clock());
    _changed();
  }

  /// Whether the free Inbox's one-time "archived items aren't kept" note has been read.
  bool get archiveNoteSeen => _archiveNoteSeen;

  Future<void> markArchiveNoteSeen() async {
    await ready();
    if (_archiveNoteSeen) return;
    _archiveNoteSeen = true;
    _changed();
  }

  // ── reads (after [ready]) ─────────────────────────────────────────────────

  /// The list, newest first, each entry with its matches.
  List<InboxItem> get items {
    final listed = _entries.values.where((e) => e.listed).toList()
      ..sort((a, b) {
        final c = b.listedAt.compareTo(a.listedAt);
        return c != 0 ? c : b.updatedAt.compareTo(a.updatedAt);
      });
    return [for (final e in listed) InboxItem(e, Map.unmodifiable(_matches[e.id] ?? const {}))];
  }

  /// The unlimited Inbox's archive (newest archived first); always empty on the free Inbox.
  List<InboxEntry> get archived {
    if (!unlimited) return const [];
    return _entries.values.where((e) => e.state == InboxState.archived).toList()
      ..sort((a, b) => b.updatedAt.compareTo(a.updatedAt));
  }

  InboxEntry? entry(String id) => _entries[id];

  Map<String, InboxMatch> matches(String entryId) => Map.unmodifiable(_matches[entryId] ?? const {});

  InboxPlaylist? playlist(String entryId) => _playlists[entryId];

  Map<String, InboxPlaylistMatch> playlistMatches(String entryId) =>
      Map.unmodifiable(_playlistMatches[entryId] ?? const {});

  InboxPlaylistMatch? playlistMatch(String entryId, String profileId) => _playlistMatches[entryId]?[profileId];

  InboxOriginal? original(String entryId) => _originals[entryId];

  /// The listed entries' own audio, by entry id.
  Map<String, InboxOriginal> get listedOriginals => {
    for (final o in _originals.values)
      if (_entries[o.entryId]?.listed == true) o.entryId: o,
  };

  /// Every entry's own audio with its entry as it is now (null: the entry is gone), for the file sweep.
  List<(InboxOriginal, InboxEntry?)> get originalsWithEntries => [
    for (final o in _originals.values) (o, _entries[o.entryId]),
  ];

  /// Whether [kind] [title] by [artist] is listed now (the "+" sheet's 已在收件箱).
  bool isListed(InboxKind kind, String title, String artist) =>
      _byDedupeKey(InboxDedupe.key(kind, title, artist))?.listed == true;

  Set<String> get listedKeys => {
    for (final e in _entries.values)
      if (e.listed) e.dedupeKey,
  };

  /// Archived entries whose title, artist or album hold every word of [query] (the unlimited Inbox only).
  List<InboxEntry> searchArchived(String query) {
    if (!unlimited || query.trim().isEmpty) return const [];
    return archived.where((e) => InboxDedupe.matches(query, [e.title, e.artist, e.album])).toList();
  }

  /// Listed entries kept from a link whose title isn't read yet, oldest first.
  List<InboxEntry> get pendingLinks =>
      _entries.values.where((e) => e.listed && e.pending).toList()..sort((a, b) => a.listedAt.compareTo(b.listedAt));

  InboxEntry? _byDedupeKey(String key) {
    for (final e in _entries.values) {
      if (e.dedupeKey == key) return e;
    }
    return null;
  }

  InboxEntry? _byLinkUrl(String url) {
    for (final e in _entries.values) {
      if (e.linkUrl == url) return e;
    }
    return null;
  }

  // ── adding ────────────────────────────────────────────────────────────────

  Future<InboxAddResult> add(InboxDraft draft) async {
    await ready();
    final result = _add(draft, _clock());
    _changed();
    return result;
  }

  InboxAddResult _add(InboxDraft draft, int now) {
    final key = InboxDedupe.key(draft.kind, draft.title, draft.artist);
    final existing = _byDedupeKey(key);
    final id = existing?.id ?? _newId();
    _entries[id] = InboxEntry(
      id: id,
      kind: draft.kind,
      title: draft.title.trim(),
      artist: draft.artist.trim(),
      album: draft.album ?? existing?.album,
      artworkUrl: draft.artworkUrl ?? existing?.artworkUrl,
      coverKey: draft.coverKey ?? existing?.coverKey,
      coverProfileId: draft.coverKey != null ? draft.coverProfileId : existing?.coverProfileId,
      isrc: draft.isrc ?? existing?.isrc,
      upc: draft.upc ?? existing?.upc,
      durationSec: draft.durationSec ?? existing?.durationSec,
      origin: draft.origin,
      originService: draft.originService,
      originProvider: draft.originProvider ?? existing?.originProvider,
      originId: draft.originId ?? existing?.originId,
      linkUrl: draft.linkUrl ?? existing?.linkUrl,
      dedupeKey: key,
      state: InboxState.inbox,
      // First found stays first found: 回响's date.
      addedAt: existing?.addedAt ?? now,
      listedAt: now,
      updatedAt: now,
    );
    final known = draft.known;
    if (known != null) (_matches[id] ??= {})[known.profileId] = known.match;
    return InboxAddResult(entryId: id, created: existing == null, previous: existing, evicted: _evictOverflow(now));
  }

  /// Reverts one [add]: a new entry goes (with everything kept beside it), a
  /// re-added one goes back to where it was, and whatever the add pushed off comes back.
  Future<void> undo(InboxAddResult result) async {
    await ready();
    if (result.created) {
      _forget(result.entryId);
    } else if (result.previous != null) {
      _entries[result.entryId] = result.previous!;
    }
    for (final e in result.evicted) {
      _entries[e.id] = e;
    }
    _changed();
  }

  void _forget(String id) {
    _entries.remove(id);
    _matches.remove(id);
    _originals.remove(id);
    _images.remove(id);
    _playlists.remove(id);
    _playlistMatches.remove(id);
  }

  // ── shared links (YOI-46) ─────────────────────────────────────────────────

  /// Keeps a shared link at once, before anything about it is read: the entry
  /// it already is (by [url]) comes back to the top, else a new one goes on top
  /// with no title yet ([InboxEntry.pending]) until [fillLink]. The cap applies.
  Future<InboxLinkKept> keepLink(String url, InboxKind kind, String? originService) async {
    await ready();
    final now = _clock();
    final existing = _byLinkUrl(url);
    final entry =
        existing?.copyWith(
          state: InboxState.inbox,
          origin: InboxOrigin.shared,
          originService: originService,
          listedAt: now,
          updatedAt: now,
        ) ??
        InboxEntry(
          id: _newId(),
          kind: kind,
          title: '',
          artist: '',
          origin: InboxOrigin.shared,
          originService: originService,
          dedupeKey: _pendingKey(url),
          state: InboxState.inbox,
          addedAt: now,
          listedAt: now,
          updatedAt: now,
          linkUrl: url,
        );
    _entries[entry.id] = entry;
    final kept = InboxLinkKept(
      entry: entry,
      created: existing == null,
      wasListed: existing?.listed == true,
      evicted: _evictOverflow(now),
    );
    _changed();
    return kept;
  }

  /// A short link followed to the item it names: [id] now keeps [url] (and
  /// its [kind]). When another entry already holds that link, the two become one.
  Future<InboxLinkFilled?> relinkLink(String id, String url, InboxKind kind) async {
    await ready();
    final row = _entries[id];
    if (row == null) return null;
    if (row.linkUrl == url) return InboxLinkFilled(id, merged: false, alreadyListed: false);
    final other = _byLinkUrl(url);
    if (other != null && other.id != id) {
      final merged = _mergeInto(row, other);
      _changed();
      return merged;
    }
    _entries[id] = row.copyWith(
      kind: kind,
      linkUrl: url,
      dedupeKey: row.title.trim().isEmpty ? _pendingKey(url) : row.dedupeKey,
      updatedAt: _clock(),
    );
    _changed();
    return InboxLinkFilled(id, merged: false, alreadyListed: false);
  }

  /// What a kept link names, read: [id] takes [draft]'s kind, title, artist,
  /// cover and the rest, and the dedupe key they make. When that key is
  /// already another entry's, the two become one and no second row is left.
  Future<InboxLinkFilled?> fillLink(String id, InboxDraft draft) async {
    await ready();
    final filled = _fill(id, draft);
    if (filled != null) _changed();
    return filled;
  }

  InboxLinkFilled? _fill(String id, InboxDraft draft) {
    final row = _entries[id];
    if (row == null) return null;
    final rowLink = row.linkUrl;
    final shortLink = rowLink != null && MusicLinkParser.parse(rowLink)?.kind == MusicLinkKind.shortLink;
    final key = InboxDedupe.key(draft.kind, draft.title, draft.artist);
    final other = _byDedupeKey(key);
    if (other != null && other.id != id) return _mergeInto(row, other);
    _entries[id] = InboxEntry(
      id: id,
      kind: draft.kind,
      title: draft.title.trim(),
      artist: draft.artist.trim(),
      album: draft.album ?? row.album,
      artworkUrl: draft.artworkUrl ?? row.artworkUrl,
      coverKey: row.coverKey,
      coverProfileId: row.coverProfileId,
      isrc: draft.isrc ?? row.isrc,
      upc: row.upc,
      durationSec: draft.durationSec ?? row.durationSec,
      origin: row.origin,
      originService: row.originService,
      originProvider: row.originProvider,
      originId: row.originId,
      // A short link (a NetEase / QQ Music share code) is kept as what it led to.
      linkUrl: shortLink ? (draft.linkUrl ?? row.linkUrl) : row.linkUrl,
      dedupeKey: key,
      state: row.state,
      addedAt: row.addedAt,
      listedAt: row.listedAt,
      updatedAt: _clock(),
    );
    return InboxLinkFilled(id, merged: false, alreadyListed: false);
  }

  /// [pending] turned out to be [other]: [pending] goes, and [other] keeps its
  /// link. If [pending] was listed, [other] takes its place on top.
  InboxLinkFilled _mergeInto(InboxEntry pending, InboxEntry other) {
    final now = _clock();
    final otherListed = other.listed;
    _matches.remove(pending.id);
    final songs = _playlists.remove(pending.id);
    if (songs != null && !_playlists.containsKey(other.id)) {
      _playlists[other.id] = InboxPlaylist(
        entryId: other.id,
        service: songs.service,
        owner: songs.owner,
        description: songs.description,
        episode: songs.episode,
        totalTracks: songs.totalTracks,
        tracks: songs.tracks,
        readAt: songs.readAt,
      );
    }
    final pendingMatches = _playlistMatches.remove(pending.id);
    if (pendingMatches != null) {
      final target = _playlistMatches[other.id] ??= {};
      for (final m in pendingMatches.values) {
        target.putIfAbsent(
          m.profileId,
          () => InboxPlaylistMatch(
            entryId: other.id,
            profileId: m.profileId,
            provider: m.provider,
            checkedCount: m.checkedCount,
            totalTracks: m.totalTracks,
            tracks: m.tracks,
            completed: m.completed,
            updatedAt: m.updatedAt,
          ),
        );
      }
    }
    final original = _originals.remove(pending.id);
    if (original != null && !_originals.containsKey(other.id)) _originals[other.id] = original.forEntry(other.id);
    final image = _images.remove(pending.id);
    if (image != null && !_images.containsKey(other.id)) _images[other.id] = image.forEntry(other.id);
    _entries.remove(pending.id);
    final listed = pending.listed;
    _entries[other.id] = InboxEntry(
      id: other.id,
      kind: other.kind,
      title: other.title,
      artist: other.artist,
      album: other.album,
      artworkUrl: other.artworkUrl,
      coverKey: other.coverKey,
      coverProfileId: other.coverProfileId,
      isrc: other.isrc,
      upc: other.upc,
      durationSec: other.durationSec,
      origin: listed ? pending.origin : other.origin,
      originService: listed ? (pending.originService ?? other.originService) : other.originService,
      originProvider: other.originProvider,
      originId: other.originId,
      linkUrl: other.linkUrl ?? pending.linkUrl,
      dedupeKey: other.dedupeKey,
      state: listed ? InboxState.inbox : other.state,
      addedAt: other.addedAt,
      listedAt: listed ? max(pending.listedAt, other.listedAt) : other.listedAt,
      updatedAt: now,
    );
    if (listed) _evictOverflow(now);
    return InboxLinkFilled(other.id, merged: true, alreadyListed: otherListed);
  }

  /// Entries a [keepLink] pushed off, back in the list where they were, as far
  /// as the cap allows: the link was an entry already listed after all.
  Future<void> restoreEvicted(List<InboxEntry> rows) async {
    await ready();
    if (rows.isEmpty) return;
    final now = _clock();
    for (final row in rows) {
      final current = _entries[row.id];
      if (current != null && current.state == InboxState.evicted) {
        _entries[row.id] = current.copyWith(state: InboxState.inbox, updatedAt: now);
      }
    }
    _evictOverflow(now);
    _changed();
  }

  static String _pendingKey(String url) => 'link|$url';

  // ── screenshots and photos (YOI-97) ───────────────────────────────────────

  /// The listed entries' pictures, by entry id.
  Map<String, InboxImage> get listedImages => {
    for (final i in _images.values)
      if (_entries[i.entryId]?.listed == true) i.entryId: i,
  };

  InboxImage? image(String entryId) => _images[entryId];

  /// Keeps a picture whose bytes hash to [hash] as an image entry on top of
  /// the list. The same picture again is the same entry brought to the top;
  /// when its copy is still there (it was listed, or left only lately) that
  /// copy and what was read off it stay and [image] isn't used
  /// ([InboxImageKept.reusedCopy]). The cap applies as for any add.
  Future<InboxImageKept> keepImage({
    required String hash,
    required InboxOrigin origin,
    required String? appName,
    required InboxImage Function(String entryId) image,
    required bool Function(InboxImage kept) copyExists,
  }) async {
    await ready();
    final now = _clock();
    final key = '${InboxKind.image.token}|$hash';
    final existing = _byDedupeKey(key);
    final id = existing?.id ?? _newId();
    _entries[id] = InboxEntry(
      id: id,
      kind: InboxKind.image,
      title: '',
      artist: '',
      origin: origin,
      originService: appName,
      dedupeKey: key,
      state: InboxState.inbox,
      addedAt: existing?.addedAt ?? now,
      listedAt: now,
      updatedAt: now,
    );
    final before = _images[id];
    final reused = before != null && copyExists(before);
    if (!reused) _images[id] = image(id);
    final kept = InboxImageKept(
      result: InboxAddResult(entryId: id, created: existing == null, previous: existing, evicted: _evictOverflow(now)),
      reusedCopy: reused,
    );
    _changed();
    return kept;
  }

  /// Listed pictures whose text isn't read yet, or whose names haven't been looked for yet, oldest listed first.
  List<InboxImage> get imagesToWork {
    final work = [
      for (final i in _images.values)
        if (_entries[i.entryId]?.listed == true &&
            (i.textState == ImageTextState.pending ||
                (i.textState == ImageTextState.read && i.songsState == ImageSongsState.pending)))
          i,
    ];
    return work..sort((a, b) => _entries[a.entryId]!.listedAt.compareTo(_entries[b.entryId]!.listedAt));
  }

  /// Reads that failed (or waited) are tried again.
  Future<void> retryFailedImages() async {
    await ready();
    var changed = false;
    for (final i in _images.values.toList()) {
      if (i.textState == ImageTextState.failed || i.textState == ImageTextState.waiting) {
        _images[i.entryId] = i.withTextState(ImageTextState.pending);
        changed = true;
      }
    }
    if (changed) _changed();
  }

  /// [entryId] read again if its last read failed or waited; true when it will be.
  Future<bool> retryImage(String entryId) async {
    await ready();
    final i = _images[entryId];
    if (i == null || (i.textState != ImageTextState.failed && i.textState != ImageTextState.waiting)) return false;
    _images[entryId] = i.withTextState(ImageTextState.pending);
    _changed();
    return true;
  }

  /// What reading [entryId] came to; its songs are looked for again after.
  Future<void> setImageText(String entryId, String state, String? text, List<OcrLine> lines) async {
    await ready();
    final i = _images[entryId];
    if (i == null) return;
    _images[entryId] = i.withText(state, text, lines, _clock());
    _changed();
  }

  /// The songs [entryId]'s names came to (null: the check is pending again).
  Future<void> setImageSongs(String entryId, List<ImageSong>? songs) async {
    await ready();
    final i = _images[entryId];
    if (i == null) return;
    _images[entryId] = songs == null ? i.songsPending() : i.withSongs(songs, _clock());
    _changed();
  }

  /// Who picked the names out of the text ([NamesBy.code]).
  Future<void> setImageNamesBy(String entryId, String? namesBy) async {
    await ready();
    final i = _images[entryId];
    if (i == null || i.namesBy == namesBy) return;
    _images[entryId] = i.withNamesBy(namesBy);
    _changed();
  }

  /// 清除识别结果: what was read and found goes; it is read again only when asked ([rereadImage]).
  Future<void> clearImageReading(String entryId) => _clearImage(entryId, ImageTextState.cleared);

  /// Read again from the start (重新识别, or a read that failed).
  Future<void> rereadImage(String entryId) => _clearImage(entryId, ImageTextState.pending);

  Future<void> _clearImage(String entryId, String state) async {
    await ready();
    final i = _images[entryId];
    if (i == null) return;
    _images[entryId] = i.cleared(state);
    _changed();
  }

  /// Every picture with its entry as it is now (null: the entry is gone), for the file sweep.
  List<(InboxImage, InboxEntry?)> get imagesWithEntries => [
    for (final i in _images.values) (i, _entries[i.entryId]),
  ];

  Future<void> deleteImage(String entryId) async {
    await ready();
    if (_images.remove(entryId) != null) _changed();
  }

  // ── kept playlists ────────────────────────────────────────────────────────

  /// Keeps [playlist]'s songs with entry [entryId] (replacing what was kept); nothing when there's no such entry.
  Future<void> savePlaylist(InboxPlaylist playlist) async {
    await ready();
    if (!_entries.containsKey(playlist.entryId)) return;
    _playlists[playlist.entryId] = playlist;
    _changed();
  }

  /// A song list split from text: a new playlist entry named [name] on top,
  /// its songs kept with it, never merged into another entry (two lists can
  /// share a name). [artistLine] is the row's second line. The cap applies.
  Future<InboxLinkKept> keepTextPlaylist(String name, String artistLine, List<InboxPlaylistTrack> tracks) async {
    await ready();
    final now = _clock();
    final id = _newId();
    final entry = InboxEntry(
      id: id,
      kind: InboxKind.playlist,
      title: name.trim(),
      artist: artistLine.trim(),
      origin: InboxOrigin.text,
      dedupeKey: 'text|$id',
      state: InboxState.inbox,
      addedAt: now,
      listedAt: now,
      updatedAt: now,
    );
    _entries[id] = entry;
    _playlists[id] = InboxPlaylist(
      entryId: id,
      service: InboxPlaylist.textService,
      totalTracks: tracks.length,
      tracks: tracks,
      readAt: now,
    );
    final kept = InboxLinkKept(entry: entry, created: true, wasListed: false, evicted: _evictOverflow(now));
    _changed();
    return kept;
  }

  Future<void> savePlaylistMatch(InboxPlaylistMatch match) async {
    await ready();
    if (!_entries.containsKey(match.entryId)) return;
    (_playlistMatches[match.entryId] ??= {})[match.profileId] = match;
    _changed();
  }

  /// Replaces (a manual pick, [track] `provider:rawId` and its lines) or
  /// removes ([track] null) the song at [position] for [profileId].
  Future<void> setPlaylistTrack(
    String entryId,
    String profileId,
    String provider,
    int position,
    InboxPlaylistTrackMatch? track,
  ) async {
    await ready();
    final playlist = _playlists[entryId];
    if (playlist == null) return;
    final existing = _playlistMatches[entryId]?[profileId];
    final byPosition = <int, InboxPlaylistTrackMatch>{...?existing?.byPosition};
    byPosition[position] =
        track ?? InboxPlaylistTrackMatch(position: position, status: InboxPlaylistTrackMatch.removed);
    final total = existing?.totalTracks ?? playlist.tracks.length;
    final checked = min(max(existing?.checkedCount ?? 0, position + 1), total);
    (_playlistMatches[entryId] ??= {})[profileId] = InboxPlaylistMatch(
      entryId: entryId,
      profileId: profileId,
      provider: existing?.provider ?? provider,
      checkedCount: checked,
      totalTracks: total,
      tracks: byPosition.values.toList()..sort((a, b) => a.position.compareTo(b.position)),
      completed: existing?.completed ?? checked >= total,
      updatedAt: _clock(),
    );
    _changed();
  }

  // ── an entry's own audio (phase 2) ────────────────────────────────────────

  /// [draft] added as any add is ([add]), carrying [original] (built for the
  /// entry's id) and, for several tracks, [songs] kept as its playlist.
  Future<InboxAddResult> keepWithOriginal(
    InboxDraft draft,
    InboxOriginal Function(String entryId, int now) original, {
    List<InboxPlaylistTrack>? songs,
  }) async {
    await ready();
    final now = _clock();
    final result = _add(draft, now);
    _originals[result.entryId] = original(result.entryId, now);
    if (songs != null) _replaceOriginalSongs(result.entryId, songs, now);
    _changed();
    return result;
  }

  /// A kept link read as a share at last ([fillLink]), carrying [original] and its [songs].
  Future<InboxLinkFilled?> fillWithOriginal(
    String id,
    InboxDraft draft,
    InboxOriginal Function(String entryId, int now) original, {
    List<InboxPlaylistTrack>? songs,
  }) async {
    await ready();
    final filled = _fill(id, draft);
    if (filled == null) return null;
    final now = _clock();
    _originals[filled.entryId] = original(filled.entryId, now);
    if (songs != null) _replaceOriginalSongs(filled.entryId, songs, now);
    _changed();
    return filled;
  }

  /// Keeps [songs] as [entryId]'s playlist. When they differ from the songs it
  /// had, each account's matches are dropped: they're by position.
  void _replaceOriginalSongs(String entryId, List<InboxPlaylistTrack> songs, int now) {
    final before = _playlists[entryId]?.tracks;
    if (before != null && !listEquals(before, songs)) _playlistMatches.remove(entryId);
    _playlists[entryId] = InboxPlaylist(
      entryId: entryId,
      service: InboxPlaylist.originalService,
      totalTracks: songs.length,
      tracks: songs,
      readAt: now,
    );
  }

  /// A share read again: its tracks (fresh tokens) and cover, and it plays again.
  Future<void> refreshOriginal(InboxOriginal original) async {
    await ready();
    if (!_entries.containsKey(original.entryId)) return;
    _originals[original.entryId] = original.copyWith(expired: false);
    _changed();
  }

  /// The share answered "not found" or "expired": its rows read 已失效 until it plays again.
  Future<void> markOriginalExpired(String entryId) async {
    await ready();
    final o = _originals[entryId];
    if (o == null || o.expired) return;
    _originals[entryId] = o.copyWith(expired: true);
    _changed();
  }

  Future<void> deleteOriginal(String entryId) async {
    await ready();
    if (_originals.remove(entryId) != null) _changed();
  }

  /// 改名: [id] now reads [title] by [artist]. What its accounts had found
  /// goes (it is looked for again). When another entry already has that name,
  /// this one keeps a key of its own rather than merging.
  Future<bool> rename(String id, String title, String artist) async {
    await ready();
    final row = _entries[id];
    if (row == null) return false;
    final newTitle = title.trim();
    if (newTitle.isEmpty) return false;
    final newArtist = artist.trim();
    if (newTitle == row.title && newArtist == row.artist) return true;
    final key = InboxDedupe.key(row.kind, newTitle, newArtist);
    final taken = _byDedupeKey(key)?.id;
    _entries[id] = row.copyWith(
      title: newTitle,
      artist: newArtist,
      dedupeKey: taken != null && taken != id ? '$key|$id' : key,
      updatedAt: _clock(),
    );
    _matches.remove(id);
    _playlistMatches.remove(id);
    _changed();
    return true;
  }

  // ── leaving and coming back ───────────────────────────────────────────────

  /// Takes [id] out of the list. On the unlimited Inbox it is kept under 已归档;
  /// on the free one it is gone for good. Either way [undoArchive] puts it back.
  Future<InboxArchiveResult?> archive(String id) async {
    await ready();
    final row = _entries[id];
    if (row == null || !row.listed) return null;
    final kept = unlimited;
    _entries[id] = row.copyWith(state: kept ? InboxState.archived : InboxState.discarded, updatedAt: _clock());
    if (!kept) _matches.remove(id);
    _changed();
    return InboxArchiveResult(entryId: id, kept: kept, previous: row);
  }

  /// The archive undone: the entry back where it was in the list (the cap applied again).
  Future<void> undoArchive(InboxArchiveResult result) async {
    await ready();
    _entries[result.entryId] = result.previous;
    _evictOverflow(_clock());
    _changed();
  }

  /// An archived entry back on top of the list (the unlimited Inbox's 已归档 and search).
  Future<void> unarchive(String id) async {
    await ready();
    final row = _entries[id];
    if (row == null || row.state != InboxState.archived) return;
    final now = _clock();
    _entries[id] = row.copyWith(state: InboxState.inbox, listedAt: now, updatedAt: now);
    _evictOverflow(now);
    _changed();
  }

  Future<void> markInLibrary(String id) => _setState(id, InboxState.library);

  /// Back in the list where it was (a library write that failed).
  Future<void> restore(String id) async {
    await ready();
    final row = _entries[id];
    if (row == null) return;
    _entries[id] = row.copyWith(state: InboxState.inbox, updatedAt: _clock());
    _evictOverflow(_clock());
    _changed();
  }

  Future<void> _setState(String id, InboxState state) async {
    await ready();
    final row = _entries[id];
    if (row == null) return;
    _entries[id] = row.copyWith(state: state, updatedAt: _clock());
    _changed();
  }

  /// Rolls the oldest listed entries off until the list fits the cap; returns them as they were.
  List<InboxEntry> _evictOverflow(int now) {
    final cap = limit;
    if (cap == null) return const [];
    final listed = _entries.values.where((e) => e.listed).toList()
      ..sort((a, b) {
        final c = a.listedAt.compareTo(b.listedAt);
        return c != 0 ? c : a.updatedAt.compareTo(b.updatedAt);
      });
    var load = listed.fold<int>(0, (sum, e) => sum + InboxCapacity.weightOf(e.kind));
    final evicted = <InboxEntry>[];
    for (final row in listed) {
      if (load <= cap) break;
      _entries[row.id] = row.copyWith(state: InboxState.evicted, updatedAt: now);
      evicted.add(row);
      load -= InboxCapacity.weightOf(row.kind);
    }
    return evicted;
  }

  // ── matches ───────────────────────────────────────────────────────────────

  Future<void> saveMatch(String entryId, String profileId, InboxMatch match) async {
    await ready();
    if (!_entries.containsKey(entryId)) return;
    (_matches[entryId] ??= {})[profileId] = match;
    _changed();
  }

  /// Fills a cover in when an entry had none it could show (a match found one).
  Future<void> fillArtwork(String entryId, String artworkUrl) async {
    await ready();
    final row = _entries[entryId];
    if (row == null || row.artworkUrl != null) return;
    _entries[entryId] = row.copyWith(artworkUrl: artworkUrl);
    _changed();
  }

  /// Drops what accounts since removed had matched.
  Future<void> forgetProfilesExcept(Iterable<String> profileIds) async {
    await ready();
    final keep = profileIds.toSet();
    var changed = false;
    for (final byProfile in [..._matches.values, ..._playlistMatches.values]) {
      final before = byProfile.length;
      byProfile.removeWhere((profileId, _) => !keep.contains(profileId));
      changed |= byProfile.length != before;
    }
    if (changed) _changed();
  }

  /// Entries first found on [date]'s month-day in an earlier year (Feb 29
  /// finds show on a common year's Feb 28), the most recent year first.
  List<InboxFind> findsOn(DateTime date) {
    final leapYear = (date.year % 4 == 0 && date.year % 100 != 0) || date.year % 400 == 0;
    final leapFallback = date.month == 2 && date.day == 28 && !leapYear;
    final finds = <InboxFind>[];
    for (final row in _entries.values) {
      if (row.title.trim().isEmpty) continue;
      final found = DateTime.fromMillisecondsSinceEpoch(row.addedAt);
      final sameDay = found.month == date.month && (found.day == date.day || (leapFallback && found.day == 29));
      if (sameDay && found.year < date.year) finds.add(InboxFind(row, date.year - found.year));
    }
    return finds..sort((a, b) => a.yearsAgo.compareTo(b.yearsAgo));
  }
}
