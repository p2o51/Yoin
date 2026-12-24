import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/albumlink/album_link_store.dart';
import '../data/albumlink/linked_song_ratings.dart';
import '../data/lyrics/lyrics_cache.dart';
import '../data/lyrics/lyrics_loader.dart';
import '../data/lyrics/lyrics_repository.dart';
import '../data/model/model.dart';
import '../data/source/music_source.dart';
import '../detail/detail_cache.dart';
import '../platform/playback/playback_engine.dart';
import '../playback/local_ratings.dart';
import '../playback/playback_context.dart';
import '../playback/playback_controller.dart';
import 'lyrics_logic.dart';
import 'lyrics_prefetch.dart';
import '../playback/play_mode.dart';
import '../playback/song_links.dart';
import 'player_snapshot.dart';
import 'skip_direction.dart';
import 'up_next_timing.dart';

export '../data/lyrics/lyrics_loader.dart' show upNextPrefetchDelayProvider;

/// The playing song's counterparts on the copies its album is linked to ([LinkedSongRatings]): Now
/// Playing falls back to their score when the song has none of its own (Android 3e141db, owner
/// 2026-11-30: 「音乐链接好像歌曲评分没有链接」). Read again when a link changes; empty while
/// unknown, without an account or when anything can't be read (best-effort: never the own score's way).
final linkedSongCounterpartsProvider = FutureProvider.autoDispose
    .family<List<MediaId>, ({MediaId song, MediaId? album})>((ref, key) async {
      if (key.album == null) return const [];
      try {
        final store = await ref.watch(memoryStoreProvider.future);
        if (store == null) return const [];
        final links = AlbumLinkStore.shared(ref.read(keyValueStoreProvider), store.profileId);
        final changes = links.changes.listen((_) => ref.invalidateSelf());
        ref.onDispose(changes.cancel);
        final cache = ref.read(detailCacheProvider);
        return await LinkedSongRatings(
          edges: (provider) => links.edges(provider: provider),
          albumTracks: (id) async => (cache.cachedAlbum(id) ?? await cache.album(id))?.tracks,
        ).counterparts(key.song, key.album);
      } catch (_) {
        return const [];
      }
    });

/// The lyrics of the playing song.
sealed class LyricsState {
  const LyricsState();
}

final class LyricsLoading extends LyricsState {
  const LyricsLoading();
  @override
  bool operator ==(Object other) => other is LyricsLoading;
  @override
  int get hashCode => 1;
}

final class LyricsReady extends LyricsState {
  const LyricsReady(this.sheet);
  final LyricSheet sheet;
  @override
  bool operator ==(Object other) => other is LyricsReady && other.sheet == sheet;
  @override
  int get hashCode => sheet.hashCode;
}

/// Now Playing's UI state (Android NowPlayingUiState, Subsonic subset).
/// Positions never live here: they come from the playback clock.
sealed class NowPlayingUiState {
  const NowPlayingUiState();
}

/// The queue emptied while the player was open (transient).
final class NowPlayingIdle extends NowPlayingUiState {
  const NowPlayingIdle();
  @override
  bool operator ==(Object other) => other is NowPlayingIdle;
  @override
  int get hashCode => 0;
}

@immutable
final class NowPlayingContent extends NowPlayingUiState {
  const NowPlayingContent({
    required this.track,
    required this.isPlaying,
    required this.durationMs,
    required this.rating,
    required this.isStarred,
    required this.canFavorite,
    required this.canRate,
    required this.lyrics,
    required this.queue,
    required this.currentIndex,
    required this.upcoming,
    required this.playMode,
    required this.context,
    required this.isWavePlaying,
    this.upNext,
    this.showTranslation = false,
    this.translating = false,
  });

  /// The lyric translation layer shows under each line (Android showLyricsTranslation; off after a song change).
  final bool showTranslation;

  /// A translation is being fetched (Android lyricsActionInFlight == Translate).
  final bool translating;

  final Track track;

  /// The EAGER play intent (playWhenReady): what PLAY|PAUSE shows.
  final bool isPlaying;

  /// Audio is actually moving (waves travel, the hero breathes).
  final bool isWavePlaying;
  final int? durationMs;

  /// Local 0.0–10.0 rating, null = unrated.
  final double? rating;
  final bool isStarred;
  final bool canFavorite;
  final bool canRate;
  final LyricsState lyrics;
  final List<Track> queue;
  final int currentIndex;
  final List<int> upcoming;
  final PlayMode playMode;
  final PlaybackContext context;

  /// The next song's lyrics, fetched ahead for the outro hand-over.
  final UpNextLyrics? upNext;

  String get songKey => track.id.toString();

  /// The credits the lyrics source wrote into the lyrics, shown in About and on
  /// the spine instead (Android NowPlayingUiState.lyricCredits); null until
  /// the lyrics land, or when they named none.
  LyricCredits? get lyricCredits => switch (lyrics) {
    LyricsReady(:final sheet) => sheet.credits,
    _ => null,
  };

  @override
  bool operator ==(Object other) =>
      other is NowPlayingContent &&
      identical(other.track, track) &&
      other.isPlaying == isPlaying &&
      other.isWavePlaying == isWavePlaying &&
      other.durationMs == durationMs &&
      other.rating == rating &&
      other.isStarred == isStarred &&
      other.canFavorite == canFavorite &&
      other.canRate == canRate &&
      other.lyrics == lyrics &&
      listEquals(other.queue, queue) &&
      other.currentIndex == currentIndex &&
      listEquals(other.upcoming, upcoming) &&
      other.playMode == playMode &&
      identical(other.context, context) &&
      other.upNext == upNext &&
      other.showTranslation == showTranslation &&
      other.translating == translating;

  @override
  int get hashCode => Object.hash(
    track,
    isPlaying,
    isWavePlaying,
    durationMs,
    rating,
    isStarred,
    canFavorite,
    canRate,
    lyrics,
    Object.hashAll(queue),
    currentIndex,
    Object.hashAll(upcoming),
    playMode,
    context,
    upNext,
    showTranslation,
    translating,
  );
}

/// What [NowPlayingViewModel.restoreOriginalLyrics] came to; only [restored] changed what is shown.
enum LyricsRestoreOutcome { restored, noneFound, failed, songChanged }

/// What the Translate key did (Android NowPlayingViewModel.translateLyrics'
/// outcomes); the screen says it on the snackbar.
sealed class LyricsTranslateOutcome {
  const LyricsTranslateOutcome();
}

/// The song already had translations: the layer was shown or hidden.
final class LyricsTranslateToggled extends LyricsTranslateOutcome {
  const LyricsTranslateToggled();
}

/// A translation arrived and shows ("Lyrics translated").
final class LyricsTranslateDone extends LyricsTranslateOutcome {
  const LyricsTranslateDone();
}

/// A later lyrics source has this song with a translation: offered with
/// "Switch" ([NowPlayingViewModel.applyTranslationSwitch]).
final class LyricsTranslateOffer extends LyricsTranslateOutcome {
  const LyricsTranslateOffer(this.providerName);
  final String providerName;
}

/// The lines already read as the target language ("Lyrics already appear to be …").
final class LyricsTranslateAlreadyIn extends LyricsTranslateOutcome {
  const LyricsTranslateAlreadyIn(this.language);
  final String language;
}

/// No Gemini key (and nothing else could translate).
final class LyricsTranslateKeyMissing extends LyricsTranslateOutcome {
  const LyricsTranslateKeyMissing();
}

/// The lookup failed; [message] is the repository's (Android shows it raw, English).
final class LyricsTranslateFailed extends LyricsTranslateOutcome {
  const LyricsTranslateFailed(this.message);
  final String message;
}

/// Nothing to do (no lyrics, busy, the song moved on).
final class LyricsTranslateIgnored extends LyricsTranslateOutcome {
  const LyricsTranslateIgnored();
}

/// Now Playing's view model (Android NowPlayingViewModel): projects the
/// player snapshot, shows each song's lyrics from the app's one memory of them
/// ([LyricsLoader]), keeps the optimistic heart and the local 0–10
/// rating, and forwards transport commands to the [PlaybackController].
class NowPlayingViewModel extends Notifier<NowPlayingUiState> {
  /// The lyrics shown for [_shownFor], and where they came from (the Translate key asks that source for its
  /// own translation first); an empty sheet when none were found.
  LoadedLyrics? _shown;
  String? _shownFor;
  String? _lyricsFetchFor;
  int _lyricsGeneration = 0;

  PlaybackController get _controller => ref.read(playbackControllerProvider.notifier);

  /// The song whose translation layer shows, and the one being translated.
  String? _showTranslationFor;
  String? _translatingFor;
  String? _lastSongKey;

  /// The switch the snackbar offers ("Switch"), for the song it was found for.
  ({String songKey, LyricsSwitchOffer offer})? _pendingSwitch;

  LyricsRepository get _lyricsRepository => ref.read(lyricsRepositoryProvider);
  LyricsLoader get _lyricsLoader => ref.read(lyricsLoaderProvider);

  @override
  NowPlayingUiState build() {
    final snapshot = ref.watch(playerSnapshotProvider);
    final source = ref.watch(activeSourceProvider).value;
    final loader = ref.watch(lyricsLoaderProvider)..addListener(_onLyricsMemory);
    ref.onDispose(() => loader.removeListener(_onLyricsMemory));
    if (source != null) loader.useSource(source);
    ref.listen(lyricsPrefetchProvider, (_, _) {});
    final playing = snapshot.track;
    if (playing == null) {
      _supersedeLyricsLoad();
      _shown = null;
      _shownFor = null;
      return const NowPlayingIdle();
    }
    // A song that came without its album or artist gets them from its service.
    final track = _withLinks(playing, source);
    final key = track.id.toString();
    final caps = source?.capabilities ?? const <Capability>{};
    // A song change turns the translation layer off (Android resets showLyricsTranslation).
    if (key != _lastSongKey) {
      _lastSongKey = key;
      _showTranslationFor = null;
    }

    if (_shownFor != key) {
      final held = loader.peek(track.id);
      if (held != null) {
        // Fetched ahead, or played a moment ago: the song opens on its lines.
        _supersedeLyricsLoad();
        _show(key, held);
      } else if (_lyricsFetchFor != key && source != null) {
        // No source yet (still loading): wait for it, build re-runs when it lands.
        _fetchLyrics(track, source);
      }
    }
    final shown = _shownFor == key ? _shown : null;
    return NowPlayingContent(
      track: track,
      isPlaying: snapshot.playWhenReady,
      isWavePlaying: snapshot.isPlaying,
      durationMs: snapshot.durationMs,
      // Local ratings only (local_ratings, per account): Android never seeds
      // the slider from the server's userRating, so an unrated song shows an
      // empty bar and no number. Without its own, the score the song has on a
      // copy its album is linked to (album links); its own always wins.
      rating: _ratingOf(track),
      // One heart owner (favoriteOverridesProvider): album rows, the system
      // heart and this one stay in step.
      isStarred: ref.watch(favoriteOverridesProvider.select((m) => m[track.id])) ?? track.isStarred,
      canFavorite: caps.contains(Capability.favorites),
      canRate: caps.contains(Capability.rating),
      lyrics: shown == null ? const LyricsLoading() : LyricsReady(shown.sheet),
      queue: snapshot.queue,
      currentIndex: snapshot.index,
      upcoming: snapshot.upcoming,
      playMode: snapshot.playMode,
      context: snapshot.context,
      upNext: _upNextOf(snapshot),
      showTranslation: _showTranslationFor == key,
      translating: _translatingFor == key,
    );
  }

  /// The first linked copy's score for [track], as last read (null: none or unlinked).
  double? _linkedRatingOf(Track track) {
    if (track.albumId == null) return null;
    final linked = ref.read(linkedSongCounterpartsProvider((song: track.id, album: track.albumId))).value;
    if (linked == null || linked.isEmpty) return null;
    final ratings = ref.read(localRatingsProvider);
    return LinkedSongRatings.linkedScoreOf(linked, (id) => ratings[id]?.rating);
  }

  double? _ratingOf(Track track) {
    final linked = track.albumId == null
        ? const <MediaId>[]
        : ref.watch(linkedSongCounterpartsProvider((song: track.id, album: track.albumId))).value ?? const <MediaId>[];
    return ref.watch(
      localRatingsProvider.select((m) => LinkedSongRatings.scoreOf(track.id, linked, (id) => m[id]?.rating)),
    );
  }

  /// Song key → its album and artist as its service named them, for a
  /// playing song that came without them (Android resolvedLinks: Home's
  /// cards rebuild songs from local history, Apple Music's playlist and
  /// library songs lack them): asked once it plays, so the title and artist
  /// still open their pages.
  final Map<String, SongLinks> _resolvedLinks = {};
  final Set<String> _linksAsked = {};

  /// The last song filled in, and what it became (one Track per song, so the state stays equal).
  Track? _linkedFrom;
  Track? _linked;

  /// The account the links were asked of: another account's answers don't
  /// carry over (two servers of one kind can share a raw id for different songs).
  MusicSource? _linksSource;
  int _linksGeneration = 0;

  Track _withLinks(Track track, MusicSource? source) {
    if (track.albumId != null && track.artistId != null) return track;
    if (source != null && !identical(source, _linksSource)) {
      if (_linksSource != null) {
        _resolvedLinks.clear();
        _linksAsked.clear();
        _linkedFrom = null;
        _linked = null;
        _linksGeneration++;
      }
      _linksSource = source;
    }
    final key = track.id.toString();
    final links = _resolvedLinks[key];
    if (links == null) {
      if (source != null && _linksAsked.add(key)) _resolveLinks(track, key);
      return track;
    }
    if (identical(_linkedFrom, track)) return _linked!;
    _linkedFrom = track;
    return _linked = links.applyTo(track);
  }

  void _resolveLinks(Track track, String key) {
    if (_linksAsked.length > _linksKept) {
      _linksAsked
        ..clear()
        ..add(key);
      _resolvedLinks.clear();
    }
    final generation = _linksGeneration;
    () async {
      final SongLinks links;
      try {
        links = await ref.read(songLinksResolverProvider).linksFor(track);
      } catch (e) {
        debugPrint('song links not resolved: ${e.runtimeType}');
        return;
      }
      // Gone, or the account changed while it was asked: the answer is the old account's.
      if (!ref.mounted || generation != _linksGeneration) return;
      _resolvedLinks[key] = links;
      final current = state;
      if (current is NowPlayingContent && current.songKey == key) {
        final filled = links.applyTo(current.track);
        if (identical(filled, current.track)) return;
        _linkedFrom = current.track;
        _linked = filled;
        state = _copy(current, track: filled);
      }
    }();
  }

  /// Songs whose links are remembered before the memory starts over.
  static const int _linksKept = 256;

  /// The next song's lyrics for the outro's hand-over, once [lyricsPrefetchProvider] has them in memory.
  UpNextLyrics? _upNextOf(PlayerSnapshot snapshot) {
    final next = lyricsPrefetchCandidates(snapshot, limit: 1).firstOrNull;
    final held = next == null ? null : _lyricsLoader.peek(next.id);
    if (next == null || held == null) return null;
    return UpNextLyrics(
      songKey: next.id.toString(),
      title: next.title ?? '',
      artist: next.artist ?? '',
      sheet: held.sheet,
    );
  }

  /// The loader's memory changed: the next song's lyrics may have landed.
  void _onLyricsMemory() {
    if (!ref.mounted) return;
    final current = state;
    if (current is! NowPlayingContent) return;
    final upNext = _upNextOf(ref.read(playerSnapshotProvider));
    if (upNext != null && upNext != current.upNext) state = _copy(current, upNext: upNext);
  }

  void _show(String key, LoadedLyrics lyrics) {
    _shownFor = key;
    _shown = lyrics;
  }

  /// Whatever is still loading for the shown song no longer lands on it.
  void _supersedeLyricsLoad() {
    _lyricsGeneration++;
    _lyricsFetchFor = null;
  }

  void _fetchLyrics(Track track, MusicSource source) {
    final key = track.id.toString();
    _lyricsFetchFor = key;
    final generation = ++_lyricsGeneration;
    () async {
      // Joins the song's prefetch when it is still running. Then the repository's load order (Android
      // getLoadedLyrics): the user's pick, the Subsonic server, a cached automatic row, the fallback chain.
      LoadedLyrics? loaded;
      try {
        loaded = await _lyricsLoader.load(track, source);
      } catch (e) {
        debugPrint('lyrics load failed: ${e.runtimeType}');
      }
      // A skip moved on: the loader keeps what it found, the state isn't touched.
      if (!ref.mounted || generation != _lyricsGeneration) return;
      _lyricsFetchFor = null;
      final landed = loaded ?? const LoadedLyrics(sheet: LyricSheet.empty);
      _show(key, landed);
      final current = state;
      if (current is NowPlayingContent && current.songKey == key) {
        state = _copy(current, lyrics: LyricsReady(landed.sheet));
      }
    }();
  }

  /// Applies lyrics the user chose for the playing song (Android
  /// YoinRepository.applyLyrics / applyLyricsSearchResult): typed or pasted
  /// ([LyricsCachePolicy.manualProvider]) or a search result's. They are kept
  /// as the user's pick for this song (never expiring) and shown at once;
  /// false when there is nothing to apply or the song moved on.
  Future<bool> applyLyrics(
    String rawLrc, {
    String provider = LyricsCachePolicy.manualProvider,
    String? providerSongId,
  }) async {
    final current = state;
    if (current is! NowPlayingContent || rawLrc.trim().isEmpty) return false;
    final key = current.songKey;
    _supersedeLyricsLoad();
    final LoadedLyrics? applied;
    try {
      applied = await _lyricsRepository.applyLyrics(
        current.track,
        rawLrc,
        provider: provider,
        providerSongId: providerSongId,
      );
    } catch (e) {
      debugPrint('lyrics apply failed: ${e.runtimeType}');
      return false;
    }
    if (!ref.mounted || applied == null) return false;
    _lyricsLoader.replace(current.track.id, applied);
    if (_showTranslationFor == key) _showTranslationFor = null;
    if (_pendingSwitch?.songKey == key) _pendingSwitch = null;
    final now = state;
    if (now is! NowPlayingContent || now.songKey != key) return false;
    _show(key, applied);
    state = _copy(now, lyrics: LyricsReady(applied.sheet), showTranslation: false);
    return true;
  }

  /// The lyrics on screen are the user's own pick, so the lyrics search offers the way back to the automatic ones.
  bool get showsPickedLyrics {
    final current = state;
    return current is NowPlayingContent && _shownFor == current.songKey && (_shown?.userChosen ?? false);
  }

  /// Drops the user's pick for the playing song, back to the lyrics it gets on its own (Android
  /// restoreOriginalLyrics); the pick is kept when none are found.
  Future<LyricsRestoreOutcome> restoreOriginalLyrics() async {
    final current = state;
    final source = ref.read(activeSourceProvider).value;
    if (current is! NowPlayingContent || source == null) return LyricsRestoreOutcome.failed;
    final key = current.songKey;
    final LoadedLyrics original;
    try {
      original = await _lyricsRepository.restoreOriginalLyrics(current.track, source);
    } on NoOriginalLyrics {
      return LyricsRestoreOutcome.noneFound;
    } catch (e) {
      debugPrint('lyrics restore failed: ${e.runtimeType}');
      return LyricsRestoreOutcome.failed;
    }
    if (!ref.mounted) return LyricsRestoreOutcome.songChanged;
    _lyricsLoader.replace(current.track.id, original);
    if (_showTranslationFor == key) _showTranslationFor = null;
    if (_pendingSwitch?.songKey == key) _pendingSwitch = null;
    final now = state;
    if (now is! NowPlayingContent || now.songKey != key) return LyricsRestoreOutcome.songChanged;
    _supersedeLyricsLoad();
    _show(key, original);
    state = _copy(now, lyrics: LyricsReady(original.sheet), showTranslation: false);
    return LyricsRestoreOutcome.restored;
  }

  /// The Translate key (Android NowPlayingViewModel.translateLyrics): a song
  /// that already has translations shows / hides the layer; otherwise the
  /// repository looks — the lyrics' own source, a later source to switch to
  /// (offered, not applied), then Gemini — and a translation that arrives is
  /// shown under the lines.
  Future<LyricsTranslateOutcome> translateLyrics() async {
    final current = state;
    if (current is! NowPlayingContent || current.lyrics is! LyricsReady || _translatingFor != null) {
      return const LyricsTranslateIgnored();
    }
    final key = current.songKey;
    final sheet = (current.lyrics as LyricsReady).sheet;
    if (sheet.isEmpty) return const LyricsTranslateIgnored();
    if (sheet.rows.any((r) => r.translation?.trim().isNotEmpty ?? false)) {
      _showTranslationFor = _showTranslationFor == key ? null : key;
      state = _copy(current, showTranslation: _showTranslationFor == key);
      return const LyricsTranslateToggled();
    }

    _translatingFor = key;
    state = _copy(current, translating: true);
    final source = _shownFor == key ? _shown : null;
    LyricsTranslationResult result;
    try {
      result = await _lyricsRepository.translateLyrics(
        track: current.track,
        sheet: sheet,
        currentProviderName: source?.providerName,
        currentProviderSongId: source?.providerSongId,
      );
    } catch (e) {
      debugPrint('translate failed: ${e.runtimeType}');
      result = const LyricsTranslationFailed('Failed to translate lyrics');
    }
    if (!ref.mounted) return const LyricsTranslateIgnored();
    if (_translatingFor == key) _translatingFor = null;
    final now = state;
    if (now is! NowPlayingContent || now.songKey != key) return const LyricsTranslateIgnored();
    final nowSheet = now.lyrics is LyricsReady ? (now.lyrics as LyricsReady).sheet : null;
    if (nowSheet != sheet) {
      // Other lyrics landed meanwhile: what came back was for the old ones.
      state = _copy(now, translating: false);
      return const LyricsTranslateIgnored();
    }
    switch (result) {
      case LyricsTranslated(:final translations, sheet: final fetched, :final providerName, :final providerSongId):
        final base = fetched ?? sheet;
        if (translations.isEmpty) {
          state = _copy(now, translating: false);
          return const LyricsTranslateFailed('Failed to translate lyrics');
        }
        _showTranslated(
          now,
          base,
          translations,
          providerName: providerName ?? source?.providerName,
          providerSongId: providerSongId ?? source?.providerSongId,
          userChosen: source?.userChosen ?? false,
        );
        return const LyricsTranslateDone();
      case LyricsSwitchAvailable(:final offer):
        _pendingSwitch = (songKey: key, offer: offer);
        state = _copy(now, translating: false);
        return LyricsTranslateOffer(offer.providerName);
      case LyricsAlreadyTargetLanguage(:final targetLanguage):
        state = _copy(now, translating: false);
        return LyricsTranslateAlreadyIn(targetLanguage);
      case LyricsApiKeyMissing():
        state = _copy(now, translating: false);
        return const LyricsTranslateKeyMissing();
      case LyricsTranslationFailed(:final message):
        state = _copy(now, translating: false);
        return LyricsTranslateFailed(message);
    }
  }

  /// "Switch" on the offer (applyLyricsTranslationSwitchOffer): the offered
  /// source's lyrics and translation replace the shown ones and are kept as
  /// the user's pick. The provider name when it was applied, else null.
  Future<String?> applyTranslationSwitch() async {
    final pending = _pendingSwitch;
    final current = state;
    if (pending == null || current is! NowPlayingContent || current.songKey != pending.songKey) return null;
    if (_translatingFor != null) return null;
    final key = current.songKey;
    _translatingFor = key;
    state = _copy(current, translating: true);
    try {
      await _lyricsRepository.applySwitch(current.track, pending.offer);
    } catch (e) {
      debugPrint('switch failed: ${e.runtimeType}');
    }
    if (!ref.mounted) return null;
    if (_translatingFor == key) _translatingFor = null;
    _pendingSwitch = null;
    final now = state;
    if (now is! NowPlayingContent || now.songKey != key) return null;
    // The whole set changes: whatever was loading for this song is superseded.
    _supersedeLyricsLoad();
    _showTranslated(
      now,
      pending.offer.sheet,
      pending.offer.translations,
      providerName: pending.offer.providerName,
      providerSongId: pending.offer.providerSongId,
      userChosen: true,
    );
    return pending.offer.providerName;
  }

  void _showTranslated(
    NowPlayingContent now,
    LyricSheet base,
    Map<int, String> translations, {
    required String? providerName,
    required String? providerSongId,
    required bool userChosen,
  }) {
    final key = now.songKey;
    final translated = LyricSheet([
      for (var i = 0; i < base.rows.length; i++)
        LyricRow(base.rows[i].text, startMs: base.rows[i].startMs, translation: translations[i]),
    ], credits: base.credits);
    final loaded = LoadedLyrics(
      sheet: translated,
      providerName: providerName,
      providerSongId: providerSongId,
      userChosen: userChosen,
    );
    // Kept with its translation: coming back to the song shows it without asking again.
    _lyricsLoader.replace(now.track.id, loaded);
    _show(key, loaded);
    _showTranslationFor = key;
    state = _copy(now, lyrics: LyricsReady(translated), translating: false, showTranslation: true);
  }

  // Transport ----------------------------------------------------------------

  /// PLAY|PAUSE toggles on the intent, not on isPlaying, so a buffering dip
  /// doesn't flip it. PLAY after the queue ended restarts it (controller).
  Future<void> togglePlayPause() {
    final current = state;
    if (current is NowPlayingContent && current.isPlaying) return _controller.pause();
    return _controller.play();
  }

  /// NEXT / PREVIOUS also tell the cover which side the song comes from.
  Future<void> next() {
    ref.read(coverSkipDirectionProvider.notifier).forward();
    return _controller.next();
  }

  Future<void> previous() {
    ref.read(coverSkipDirectionProvider.notifier).back();
    return _controller.previous();
  }

  Future<void> skipTo(int index) => _controller.skipTo(index);

  Future<void> seekToFraction(double fraction) {
    final current = state;
    final duration = current is NowPlayingContent ? current.durationMs : null;
    if (duration == null || duration <= 0) return Future.value();
    return _controller.seekTo((fraction.clamp(0.0, 1.0) * duration).round());
  }

  Future<void> seekTo(int positionMs) => _controller.seekTo(positionMs);

  Future<void> cyclePlayMode() async {
    final current = state;
    if (current is! NowPlayingContent) return;
    await setPlayMode(current.playMode.next());
  }

  /// The play-mode button's choice (a round tap, or a split segment's axis).
  Future<void> setPlayMode(PlayMode mode) async {
    if (state is! NowPlayingContent) return;
    try {
      await _controller.setMode(mode);
    } catch (e) {
      debugPrint('setPlayMode failed: $e');
    }
  }

  /// The heart: the controller writes it through favoriteOverridesProvider,
  /// which flips it at once everywhere and rolls it back if the write fails.
  Future<void> toggleFavorite() async {
    final current = state;
    if (current is! NowPlayingContent || !current.canFavorite) return;
    try {
      await _controller.toggleFavorite();
    } catch (e) {
      debugPrint('toggleFavorite failed: $e');
    }
  }

  /// Commits a rating from the slider (on lift): stored locally 0.0–10.0
  /// for this account (survives restarts), then pushed to the server as
  /// round(r / 2) stars; a push that fails is retried later (LocalRatings).
  Future<void> commitRating(double rating) async {
    final current = state;
    if (current is! NowPlayingContent) return;
    final value = (rating * 10).round() / 10;
    state = _copy(current, rating: value);
    try {
      await ref.read(localRatingsProvider.notifier).setRating(current.track.id, value);
    } catch (e) {
      debugPrint('setRating failed: $e');
    }
  }

  /// Clears the playing song's rating back to "not rated" (null, never 0.0).
  /// Returns the cleared track and previous score so the UI can offer Undo;
  /// returns null when the song had no stored score (no Undo needed).
  Future<({MediaId trackId, double previous})?> clearRating() async {
    final current = state;
    if (current is! NowPlayingContent) return null;
    final trackId = current.track.id;
    final own = ref.read(localRatingsProvider.notifier).ratingOf(trackId);
    // A linked copy's score (shown while the song has none of its own) isn't this song's to clear.
    if (own == null && current.rating != null && current.rating == _linkedRatingOf(current.track)) return null;
    final previous = own ?? current.rating;
    if (previous == null) return null;
    state = _copy(current, clearRating: true);
    try {
      await ref.read(localRatingsProvider.notifier).clearRating(trackId);
    } catch (e) {
      debugPrint('clearRating failed: $e');
    }
    return (trackId: trackId, previous: previous);
  }

  /// Restores a previously cleared rating (Undo snackbar). Safe if the user
  /// skipped tracks in the meantime: writes to [trackId], and updates UI state
  /// only when [trackId] is still the playing song.
  Future<void> restoreRating(MediaId trackId, double rating) async {
    final value = (rating * 10).round() / 10;
    final current = state;
    if (current is NowPlayingContent && current.track.id == trackId) {
      state = _copy(current, rating: value);
    }
    try {
      await ref.read(localRatingsProvider.notifier).setRating(trackId, value);
    } catch (e) {
      debugPrint('restoreRating failed: $e');
    }
  }

  NowPlayingContent _copy(
    NowPlayingContent c, {
    Track? track,
    LyricsState? lyrics,
    bool? isStarred,
    double? rating,
    bool clearRating = false,
    UpNextLyrics? upNext,
    bool? showTranslation,
    bool? translating,
  }) => NowPlayingContent(
    track: track ?? c.track,
    isPlaying: c.isPlaying,
    isWavePlaying: c.isWavePlaying,
    durationMs: c.durationMs,
    rating: clearRating ? null : (rating ?? c.rating),
    isStarred: isStarred ?? c.isStarred,
    canFavorite: c.canFavorite,
    canRate: c.canRate,
    lyrics: lyrics ?? c.lyrics,
    queue: c.queue,
    currentIndex: c.currentIndex,
    upcoming: c.upcoming,
    playMode: c.playMode,
    context: c.context,
    upNext: upNext ?? c.upNext,
    showTranslation: showTranslation ?? c.showTranslation,
    translating: translating ?? c.translating,
  );
}

final nowPlayingViewModelProvider = NotifierProvider<NowPlayingViewModel, NowPlayingUiState>(NowPlayingViewModel.new);

/// Whether the engine reports an error with nothing to show (pill text).
bool isPlaybackUnavailable(PlayerSnapshot s) => !s.hasTrack && (s.phase == PlaybackPhase.error || s.errorKind != null);
