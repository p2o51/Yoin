/// Share to Yoin is "save for later" (YOI-46; Android data/inbox/
/// ShareToInbox.kt): text shared to Yoin from any app goes into the Inbox.
/// The link in it is kept **first** ([InboxRepository.keepLink], before any
/// network), so the entry is there even if the app goes away a moment later;
/// then the link is read (a short link followed, its title, artist and cover
/// through the reads Open in Yoin uses) and the entry filled in and looked
/// for in each account. The same link shared again, or the same song arriving
/// by another link, is one entry: "Already in your Inbox".
///
/// A link that can't be read now stays as a link ([InboxEntry.pending]) and
/// is read again whenever the Inbox is opened ([enrichPending]). HarmonyOS
/// has no WorkManager: there is no background retry while Yoin is closed.
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../openin/music_link.dart';
import '../openin/music_link_metadata.dart';
import '../openin/music_link_resolver.dart';
import 'inbox_audio_files.dart';
import 'inbox_coordinator.dart';
import 'inbox_models.dart';
import 'inbox_playlist_matcher.dart';
import 'inbox_repository.dart';
import 'navidrome_share.dart';
import 'navidrome_share_reader.dart';
import 'shared_playlist_reader.dart';

/// What the share's receipt shows.
sealed class ShareToInboxState {
  const ShareToInboxState();
}

/// The text being read and the link kept: a few milliseconds, before anything is on screen.
final class ShareToInboxSaving extends ShareToInboxState {
  const ShareToInboxSaving();
}

/// No music link Yoin reads in what was shared (or its service is turned off): nothing kept.
final class ShareToInboxNoLink extends ShareToInboxState {
  const ShareToInboxNoLink(this.text);
  final String text;
}

/// Why a link or file Yoin reads isn't kept.
enum ShareRefusal { ownServer, needsPublicShare, shareExpired, notAudio, fileUnreadable }

/// A link Yoin reads but doesn't keep: a share on the listener's own server,
/// a link into a Navidrome web app (it needs a login), a share that is gone,
/// or a file that isn't a song. Nothing kept.
final class ShareToInboxRefused extends ShareToInboxState {
  const ShareToInboxRefused(this.text, this.reason);
  final String text;
  final ShareRefusal reason;
}

/// The link is in the Inbox ([entryId]). While [resolving] its title is being
/// read; then it has one, or it hasn't ([willMatchLater]). [alreadyListed]: it
/// was in the Inbox before this share.
@immutable
final class ShareToInboxKept extends ShareToInboxState {
  const ShareToInboxKept({
    required this.entryId,
    required this.kind,
    this.link,
    this.title,
    this.artist,
    this.artworkUrl,
    this.metadata,
    this.resolving = true,
    this.alreadyListed = false,
    this.serviceLabel,
  });

  final String entryId;

  /// The music link kept; null for audio that isn't one (a Navidrome share, a file shared in).
  final MusicLink? link;
  final InboxKind kind;
  final String? title;
  final String? artist;
  final String? artworkUrl;
  final MusicLinkMetadata? metadata;
  final bool resolving;
  final bool alreadyListed;

  /// Where it came from when that isn't a music service Yoin knows ("Navidrome", "微信").
  final String? serviceLabel;

  MusicLinkService? get service => link?.service;

  /// Read to the end without a title: kept as the link, matched once it can be read.
  bool get willMatchLater => !resolving && (title == null || title!.trim().isEmpty);
}

/// One kept link read ([ShareToInbox.enrich]): the entry it is now, the link followed, and what it names.
@immutable
final class InboxLinkRead {
  const InboxLinkRead({
    required this.entryId,
    required this.link,
    required this.metadata,
    required this.merged,
    required this.alreadyListed,
  });

  final String entryId;
  final MusicLink link;
  final MusicLinkMetadata? metadata;
  final bool merged;
  final bool alreadyListed;
}

class ShareToInbox {
  ShareToInbox({
    required InboxRepository repository,
    required InboxCoordinator coordinator,
    required MusicLinkLookup lookup,
    required SharedPlaylistLookup playlists,
    required InboxPlaylistMatcher playlistMatcher,
    this.navidrome,
    this.audioFiles,
    Future<bool> Function(MusicLinkService service)? serviceEnabled,
    Future<Set<String>> Function()? ownHosts,
    String Function(List<String> artists)? artistLine,
    int Function()? clock,
  }) : _repository = repository,
       _coordinator = coordinator,
       _lookup = lookup,
       _playlists = playlists,
       _playlistMatcher = playlistMatcher,
       _serviceEnabled = serviceEnabled ?? ((_) async => true),
       _ownHosts = ownHosts ?? (() async => const {}),
       _artistLine = artistLine ?? ((a) => a.toSet().take(2).join(', ')),
       _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch);

  final InboxRepository _repository;
  final InboxCoordinator _coordinator;
  final MusicLinkLookup _lookup;
  final SharedPlaylistLookup _playlists;
  final InboxPlaylistMatcher _playlistMatcher;

  /// Reads Navidrome public shares (Inbox phase 2); null: such links aren't read.
  final NavidromeShareReader? navidrome;

  /// Audio files shared in (Inbox phase 2); null: files aren't kept.
  final InboxAudioFiles? audioFiles;
  final Future<bool> Function(MusicLinkService service) _serviceEnabled;
  final Future<Set<String>> Function() _ownHosts;
  final String Function(List<String> artists) _artistLine;
  final int Function() _clock;

  final _reads = <String, Future<InboxLinkRead?>>{};
  final _lastTried = <String, int>{};

  /// How long a link that couldn't be read rests before the Inbox opening tries it again.
  static const pendingCooldownMs = 60000;

  /// Keeps the link in [text] and reads it, the receipt following along. [known]: what the link names, when it was read
  /// on the way here (a tide code's).
  ValueListenable<ShareToInboxState> share(String text, {MusicLinkMetadata? known}) {
    final state = ValueNotifier<ShareToInboxState>(const ShareToInboxSaving());
    unawaited(run(text, state, known: known));
    return state;
  }

  /// Audio [files] shared in from another app ([appName]): each kept as a song
  /// that plays at once. The receipt shows the last one kept, or why none was.
  ValueListenable<ShareToInboxState> shareFiles(List<SharedAudio> files, {String? appName}) {
    final state = ValueNotifier<ShareToInboxState>(const ShareToInboxSaving());
    unawaited(() async {
      final importer = audioFiles;
      final results = <InboxImport>[
        if (importer != null)
          for (final f in files) await importer.import(f, appName: appName),
      ];
      final kept = results.whereType<InboxImportKept>().lastOrNull;
      final names = [for (final f in files) ?f.name].join('\n');
      if (kept != null) {
        state.value = ShareToInboxKept(
          entryId: kept.entryId,
          kind: InboxKind.song,
          title: kept.title,
          artist: kept.artist.trim().isEmpty ? null : kept.artist,
          artworkUrl: kept.coverUrl,
          resolving: false,
          alreadyListed: kept.wasListed,
          serviceLabel: appName,
        );
      } else {
        final notAudio = results.isNotEmpty && results.every((r) => r is InboxImportNotAudio);
        state.value = ShareToInboxRefused(names, notAudio ? ShareRefusal.notAudio : ShareRefusal.fileUnreadable);
      }
    }());
    return state;
  }

  /// The first music link Yoin reads in shared text, wherever it sits.
  static MusicLink? linkIn(String? text) => text == null ? null : MusicLinkParser.findFirst(text);

  /// What the Inbox keeps a link as; null for a short link not followed yet.
  static InboxKind? kindOf(MusicLink link) => switch (link.kind) {
    MusicLinkKind.track => InboxKind.song,
    MusicLinkKind.album => InboxKind.album,
    MusicLinkKind.playlist => InboxKind.playlist,
    MusicLinkKind.artist => InboxKind.artist,
    MusicLinkKind.shortLink => null,
  };

  @visibleForTesting
  Future<void> run(String text, ValueNotifier<ShareToInboxState> state, {MusicLinkMetadata? known}) async {
    var link = linkIn(text);
    if (link != null && !await _serviceEnabled(link.service)) link = null;
    if (link == null) {
      if (await _keepNavidromeShare(text, state)) return;
      state.value = ShareToInboxNoLink(text.trim());
      return;
    }
    final kept = await _repository.keepLink(link.canonicalUrl, kindOf(link) ?? InboxKind.song, link.service.wire);
    final entry = kept.entry;
    final shown = ShareToInboxKept(
      entryId: entry.id,
      link: link,
      kind: entry.kind,
      title: entry.title.trim().isEmpty ? null : entry.title,
      artist: entry.artist.trim().isEmpty ? null : entry.artist,
      artworkUrl: entry.artworkUrl,
      resolving: entry.pending,
      alreadyListed: kept.wasListed,
    );
    state.value = shown;
    if (!entry.pending) {
      // Read before (the same link shared again): only accounts added since to look in.
      _coordinator.matchMissing(entry.id);
      return;
    }
    InboxLinkRead? read;
    try {
      read = await enrich(entry.id, known: known);
    } catch (_) {
      read = null;
    }
    // The link was an entry listed before this share (the same song by another way in): it took no room after
    // all, so what it pushed off comes back.
    final joinedListed =
        read != null && read.merged && (read.alreadyListed || kept.evicted.any((e) => e.id == read!.entryId));
    if (joinedListed && !kept.wasListed) {
      await _repository.restoreEvicted([
        for (final e in kept.evicted)
          if (e.id != read.entryId) e,
      ]);
    }
    final now = read == null ? null : _repository.entry(read.entryId);
    state.value = ShareToInboxKept(
      entryId: read?.entryId ?? shown.entryId,
      link: read?.link ?? shown.link,
      kind: now?.kind ?? shown.kind,
      title: now == null || now.title.trim().isEmpty ? null : now.title,
      artist: now == null || now.artist.trim().isEmpty ? null : now.artist,
      artworkUrl: now?.artworkUrl ?? read?.metadata?.artworkUrl,
      metadata: read?.metadata,
      resolving: false,
      alreadyListed: kept.wasListed || joinedListed,
    );
  }

  /// Reads the link [entryId] was kept from and fills the entry in; null when
  /// there is no such entry or link. One read per entry at a time.
  Future<InboxLinkRead?> enrich(String entryId, {MusicLinkMetadata? known}) =>
      _reads[entryId] ??= _read(entryId, known).whenComplete(() {
        _reads.remove(entryId);
      });

  Future<InboxLinkRead?> _read(String entryId, MusicLinkMetadata? known) async {
    await _repository.ready();
    final entry = _repository.entry(entryId);
    final url = entry?.linkUrl;
    if (entry == null || url == null) return null;
    if (entry.originService == navidromeService) {
      final share = NavidromeShareParser.parse(url);
      if (share != null) return _readNavidromeShare(entry, share);
    }
    final link = MusicLinkParser.parse(url) ?? MusicLinkParser.findFirst(url);
    if (link == null) return null;
    _lastTried[entryId] = _clock();
    final followed = await _lookup.resolve(link);
    if (followed == null) {
      return InboxLinkRead(entryId: entryId, link: link, metadata: null, merged: false, alreadyListed: false);
    }
    var id = entryId;
    var merged = false;
    var alreadyListed = false;
    if (followed.canonicalUrl != url) {
      final relinked = await _repository.relinkLink(entryId, followed.canonicalUrl, kindOf(followed) ?? entry.kind);
      if (relinked == null) return null;
      id = relinked.entryId;
      merged = relinked.merged;
      alreadyListed = relinked.alreadyListed;
      final other = _repository.entry(id);
      if (merged && other != null && !other.pending) {
        _coordinator.matchMissing(id);
        return InboxLinkRead(
          entryId: id,
          link: followed,
          metadata: _metadataOf(other, followed.kind),
          merged: true,
          alreadyListed: alreadyListed,
        );
      }
    }
    // A NetEase / QQ Music playlist (or NetEase radio program) is read whole: one entry, its songs kept with it.
    final songs = await _readSongs(followed);
    MusicLinkMetadata? metadata = songs?.toMetadata();
    if (metadata == null) {
      final read = known ?? await _lookup.metadata(followed);
      if (read != null && (read.title?.trim().isNotEmpty ?? false)) metadata = read;
    }
    if (metadata == null) {
      return InboxLinkRead(entryId: id, link: followed, metadata: null, merged: merged, alreadyListed: alreadyListed);
    }
    final filled = await _repository.fillLink(
      id,
      draftOf(metadata, kindOf(followed) ?? entry.kind, url: followed.canonicalUrl),
    );
    if (filled == null) return null;
    if (songs != null) {
      await _repository.savePlaylist(songs.toInbox(filled.entryId, _clock()));
      _playlistMatcher.enqueue(filled.entryId);
    }
    _coordinator.matchMissing(filled.entryId);
    return InboxLinkRead(
      entryId: filled.entryId,
      link: followed,
      metadata: metadata,
      merged: merged || filled.merged,
      alreadyListed: alreadyListed || filled.alreadyListed,
    );
  }

  // ── Navidrome public shares (Inbox phase 2) ───────────────────────────────

  /// A Navidrome public share link in [text], kept with its own audio: read
  /// first (its page says whether it is a share at all), then kept as a song,
  /// an album or a playlist and looked for in each account. A share on the
  /// listener's own server isn't kept, nor a link into the web app, nor a
  /// share that is gone (404 / 410: 分享链接已失效, nothing kept). Offline,
  /// the link is kept as a link and read later. False when [text] holds no
  /// such link (or none that turned out a share).
  Future<bool> _keepNavidromeShare(String text, ValueNotifier<ShareToInboxState> state) async {
    final reader = navidrome;
    if (reader == null) return false;
    final share = NavidromeShareParser.findFirst(text);
    if (share == null) {
      final login = NavidromeShareParser.findLoginLink(text);
      if (login == null) return false;
      final own = (await _ownHosts()).contains(NavidromeShareParser.hostOf(login));
      state.value = ShareToInboxRefused(text.trim(), own ? ShareRefusal.ownServer : ShareRefusal.needsPublicShare);
      return true;
    }
    if ((await _ownHosts()).contains(share.host)) {
      state.value = ShareToInboxRefused(text.trim(), ShareRefusal.ownServer);
      return true;
    }
    switch (await reader.read(share)) {
      case NavidromeShareNotAShare():
        return false;
      case NavidromeShareGone():
        state.value = ShareToInboxRefused(text.trim(), ShareRefusal.shareExpired);
      case NavidromeShareUnreachable():
        // Kept as the link, read once the server answers (the Inbox opening).
        final kept = await _repository.keepLink(share.pageUrl, InboxKind.song, navidromeService);
        state.value = ShareToInboxKept(
          entryId: kept.entry.id,
          kind: kept.entry.kind,
          title: kept.entry.title.trim().isEmpty ? null : kept.entry.title,
          artist: kept.entry.artist.trim().isEmpty ? null : kept.entry.artist,
          artworkUrl: kept.entry.artworkUrl,
          resolving: false,
          alreadyListed: kept.wasListed,
          serviceLabel: navidromeService,
        );
      case NavidromeShareOk(:final info):
        final keep = NavidromeShares.keepOf(share, info, _artistLine);
        final result = await _repository.keepWithOriginal(keep.draft, keep.original, songs: keep.songs);
        _afterShareKept(result.entryId, keep);
        final entry = _repository.entry(result.entryId);
        state.value = ShareToInboxKept(
          entryId: result.entryId,
          kind: entry?.kind ?? keep.draft.kind,
          title: entry?.title ?? keep.draft.title,
          artist: (entry?.artist ?? keep.draft.artist).trim().isEmpty ? null : (entry?.artist ?? keep.draft.artist),
          artworkUrl: entry?.artworkUrl ?? keep.draft.artworkUrl,
          resolving: false,
          alreadyListed: result.wasListed,
          serviceLabel: navidromeService,
        );
    }
    return true;
  }

  /// A pending share link read at last: filled in with its audio, or left as it is.
  Future<InboxLinkRead?> _readNavidromeShare(InboxEntry entry, NavidromeShareLink share) async {
    final reader = navidrome;
    if (reader == null) return null;
    _lastTried[entry.id] = _clock();
    final read = await reader.read(share);
    if (read is! NavidromeShareOk) return null;
    final keep = NavidromeShares.keepOf(share, read.info, _artistLine);
    final filled = await _repository.fillWithOriginal(entry.id, keep.draft, keep.original, songs: keep.songs);
    if (filled != null) _afterShareKept(filled.entryId, keep);
    return null;
  }

  void _afterShareKept(String entryId, NavidromeShareKeep keep) {
    if (keep.draft.kind == InboxKind.playlist) {
      _playlistMatcher.enqueue(entryId);
    } else {
      _coordinator.matchMissing(entryId);
    }
  }

  /// A share read again before it plays (its tokens may have changed): its
  /// tracks refreshed, or marked 已失效 when the server says it is gone.
  /// False when it can't play now.
  Future<bool> refreshShare(String entryId) async {
    final reader = navidrome;
    final original = _repository.original(entryId);
    final share = original?.share;
    if (reader == null || original == null || share == null) return false;
    switch (await reader.read(share)) {
      case NavidromeShareOk(:final info):
        await _repository.refreshOriginal(NavidromeShares.originalOf(entryId, share, info, _clock()));
        return true;
      case NavidromeShareGone():
        await _repository.markOriginalExpired(entryId);
        return false;
      case NavidromeShareUnreachable() || NavidromeShareNotAShare():
        // Played from what was read before, if it still answers.
        return !original.expired;
    }
  }

  Future<SharedPlaylist?> _readSongs(MusicLink link) async {
    if (link.kind != MusicLinkKind.playlist) return null;
    try {
      return await _playlists.read(link);
    } catch (_) {
      return null;
    }
  }

  /// The songs kept with [entryId], read from its link now when they weren't:
  /// what opening a shared NetEase / QQ Music playlist shows. Null when its
  /// link names no playlist Yoin reads whole, or it can't be read now.
  Future<InboxPlaylist?> playlistOf(String entryId) async {
    await _repository.ready();
    final kept = _repository.playlist(entryId);
    if (kept != null) return kept;
    final entry = _repository.entry(entryId);
    final url = entry?.linkUrl;
    if (entry == null || entry.kind != InboxKind.playlist || url == null) return null;
    final link = MusicLinkParser.parse(url);
    if (link == null || link.needsRedirectResolution) return null;
    final songs = await _readSongs(link);
    if (songs == null) return null;
    await _repository.savePlaylist(songs.toInbox(entryId, _clock()));
    _playlistMatcher.enqueue(entryId);
    return _repository.playlist(entryId);
  }

  /// Reads every listed link still without a title, each at most once per
  /// [pendingCooldownMs] (the Inbox opening often must not mean as many reads
  /// of a dead link). How many are still not read after.
  Future<int> enrichPending({bool force = false}) async {
    await _repository.ready();
    final now = _clock();
    for (final entry in _repository.pendingLinks) {
      if (!force && now - (_lastTried[entry.id] ?? 0) < pendingCooldownMs) continue;
      try {
        await enrich(entry.id);
      } catch (_) {
        // Left as a link; the next pass tries again.
      }
    }
    return _repository.pendingLinks.length;
  }

  static InboxDraft draftOf(MusicLinkMetadata metadata, InboxKind kind, {String? url}) => InboxDraft(
    kind: kind,
    title: metadata.title?.trim() ?? '',
    artist: metadata.artist?.trim() ?? '',
    album: kind == InboxKind.song ? metadata.album : null,
    artworkUrl: metadata.artworkUrl,
    isrc: metadata.isrc,
    durationSec: metadata.durationSec,
    origin: InboxOrigin.shared,
    linkUrl: url,
  );

  static MusicLinkMetadata _metadataOf(InboxEntry entry, MusicLinkKind kind) => MusicLinkMetadata(
    kind: kind,
    title: entry.title,
    artist: entry.artist.trim().isEmpty ? null : entry.artist,
    album: entry.album,
    isrc: entry.isrc,
    durationSec: entry.durationSec,
    artworkUrl: entry.artworkUrl,
  );
}
