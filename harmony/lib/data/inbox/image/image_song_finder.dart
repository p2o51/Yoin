/// Looks the names read off an Inbox picture up in the listener's accounts
/// (YOI-97; Android data/inbox/image/ImageSongs.kt's ImageSongFinder).
library;

import 'package:flutter/foundation.dart';

import '../../model/model.dart';
import '../../profile/profile.dart';
import '../../source/music_source.dart';
import '../../transfer/track_matcher.dart';
import '../inbox_matcher.dart';
import 'image_song_judge.dart';
import 'inbox_image_models.dart';
import 'song_candidates.dart';

/// A song a search turned up for a candidate, as the 改 picker lists it.
@immutable
final class ImageSongChoice {
  const ImageSongChoice(this.profileId, this.track);

  final String profileId;
  final Track track;

  Set<String> get versionTags => TrackMatcher.versionTags(track.title);
}

/// A search hit in one account: the [track] and the service it came from.
final class _Hit {
  const _Hit(this.track, this.provider);
  final Track track;
  final String provider;
}

/// Looks the candidates up in the listener's accounts, the one in use first,
/// with each service's own search, and judges each hit by the shared rules
/// ([ImageSongJudge]: found, to check, not found) with this app's own
/// [TrackMatcher]. Stops at the first account that finds it for sure. An
/// account that can't be reached counts as no answer, and when no account
/// answered at all the whole check is left for later (null).
class ImageSongFinder {
  const ImageSongFinder(this._accounts);

  final InboxAccounts _accounts;

  static const _judge = ImageSongJudge();

  Future<List<ImageSong>?> find(List<SongCandidate> candidates, String readText) async {
    final profiles = await _accounts.profiles();
    final found = await _judge.find<Profile, _Hit>(candidates, profiles, (profile, candidate) {
      return _accounts.withSource(profile.id, (MusicSource source) {
        return _judge.judge<_Hit>(
          candidate: candidate,
          readText: readText,
          search: (query) async => [for (final t in (await source.library.search(query)).tracks) _Hit(t, source.provider)],
          titleOf: (h) => h.track.title,
          artistOf: (h) => h.track.artist,
        );
      });
    });
    if (found == null) return null;
    return [
      for (var i = 0; i < candidates.length; i++) _songOf(candidates[i], found[i]),
    ];
  }

  ImageSong _songOf(SongCandidate candidate, (Profile, JudgedSong<_Hit>)? best) {
    final judged = best?.$2;
    final hit = judged?.hit;
    if (best == null || judged == null || hit == null) {
      return ImageSong(
        key: candidate.key,
        candidateTitle: candidate.title,
        candidateArtist: candidate.artist,
        state: ImageSong.notFound,
        lines: candidate.lines,
      );
    }
    return songOf(
      key: candidate.key,
      lines: candidate.lines,
      state: judged.verdict.code,
      track: hit.track,
      profileId: best.$1.id,
      provider: hit.provider,
      title: judged.title,
      artist: judged.artist,
    );
  }

  /// The search results for [query] in each account, the one in use first: the 改 picker's list.
  /// Throws the first account's failure when none could be asked: that isn't finding nothing.
  Future<List<ImageSongChoice>> choices(String query, {int perAccount = 5}) async {
    final choices = <ImageSongChoice>[];
    var answered = false;
    (Object, StackTrace)? failure;
    for (final profile in await _accounts.profiles()) {
      try {
        final tracks = await _accounts.withSource(
          profile.id,
          (MusicSource source) async => (await source.library.search(query)).tracks.take(perAccount).toList(),
        );
        if (tracks != null) answered = true;
        for (final t in tracks ?? const <Track>[]) {
          choices.add(ImageSongChoice(profile.id, t));
        }
      } catch (e, stack) {
        // That account couldn't be asked: the others still are.
        failure ??= (e, stack);
      }
    }
    if (!answered && failure != null) Error.throwWithStackTrace(failure.$1, failure.$2);
    return choices;
  }

  /// [track] in [profileId]'s account as the song read as [title] by [artist].
  static ImageSong songOf({
    required String key,
    required List<int> lines,
    required String state,
    required Track track,
    required String profileId,
    required String provider,
    required String title,
    String? artist,
    bool fixed = false,
  }) => ImageSong(
    key: key,
    candidateTitle: title,
    candidateArtist: artist,
    state: state,
    lines: lines,
    profileId: profileId,
    provider: provider,
    mediaId: track.id.rawId,
    title: track.title,
    artist: track.artist,
    album: track.album,
    coverKey: track.coverArt?.storageKey,
    durationSec: track.durationSec,
    fixed: fixed,
  );

  /// [ImageSong.found], [ImageSong.review] or [ImageSong.notFound] for [track]
  /// against a candidate [title] by [artist] read off a picture whose whole text is [readText].
  static String verdict(String title, String? artist, String readText, Track track) =>
      _judge.verdict(title, artist, readText, track.title, track.artist).code;
}
