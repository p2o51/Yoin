/// Looks the names read off an Inbox picture up in the listener's accounts
/// (YOI-97, YOI-226; Android data/inbox/image/ImageSongs.kt's ImageSongFinder).
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../../applemusic/apple_music_api.dart';
import '../../model/model.dart';
import '../../profile/profile.dart';
import '../../source/music_source.dart';
import '../../transfer/track_matcher.dart';
import '../inbox_matcher.dart';
import 'account_asking.dart';
import 'image_song.dart';
import 'image_song_judge.dart';
import 'song_candidates.dart';

/// A song a search turned up for a candidate, as the 换一首 picker lists it.
@immutable
final class ImageSongChoice {
  const ImageSongChoice(this.profileId, this.track);

  final String profileId;
  final Track track;

  Set<String> get versionTags => TrackMatcher.versionTags(track.title);
}

/// What a look-up came to. [settled]: each name answered, with its song (null:
/// a weak name no search backed, not shown). [left]: the names still to be
/// asked about, with what is known so far; [rest]: in how long, when an account
/// asked to be left alone; [failed]: some for another reason.
final class ImageSongsLooked {
  const ImageSongsLooked(this.settled, this.left, this.rest, {required this.failed});

  final Map<SongCandidate, ImageSong?> settled;
  final Map<SongCandidate, ImageSong> left;
  final Duration? rest;
  final bool failed;

  /// The songs to show; null when no account answered for any name.
  List<ImageSong>? get songs => settled.isEmpty && left.isNotEmpty ? null : settled.values.nonNulls.toList();
}

/// How long an account that answered [error] wants to be left alone; null: it failed another way.
Duration? _restAfter(Object error) => error is AppleMusicApiException && error.failure == AppleMusicFailure.rateLimited
    // Apple says no more than "too many".
    ? const Duration(minutes: 15)
    : null;

/// Looks the candidates up in the listener's accounts, the one in use first,
/// with each service's own search, and judges each hit by the shared rules
/// ([ImageSongJudge]) with this app's own [TrackMatcher]. Stops at the first
/// account that finds it for sure. An account that can't be reached counts as
/// no answer, and a name no account answered for is left for later: it isn't "not found".
class ImageSongFinder {
  ImageSongFinder(this._accounts, {this.accountTimeout = ImageSongJudge.accountTimeout, AccountAsking? asking})
    : _asking = asking ?? AccountAsking(restOf: _restAfter);

  final InboxAccounts _accounts;

  /// How long one account gets for one name before it counts as not reached.
  final Duration accountTimeout;

  /// Every picture's questions, and the page's: a few at a time to each account, none while it wants to be left alone.
  final AccountAsking _asking;

  static const _judge = ImageSongJudge();
  static const _matcher = InboxMatcher();

  /// Each candidate with every account's answer to it (one that found it for
  /// sure ends the asking). What isn't answered in [timeout] is left, and so is
  /// a name an account that rests may have.
  Future<ImageSongsLooked> find(List<SongCandidate> candidates, String readText, {Duration? timeout}) async {
    final profiles = await _accounts.profiles();
    final answers = {for (final c in candidates) c: <String, ImageMatch>{}};
    final best = <SongCandidate, JudgedSong<Track>>{};
    final rests = <SongCandidate, Duration>{};
    var over = false;
    final all = _judge.find<Profile, Track>(
      candidates,
      profiles,
      (profile, candidate) async {
        // The time is up: nothing more is asked.
        if (over) return null;
        final judged = await _accounts.withSource(
          profile.id,
          (MusicSource source) => _judged(source, candidate, readText),
        );
        if (judged != null && !over) answers[candidate]![profile.id] = _match(judged);
        return judged;
      },
      timeout: accountTimeout,
      asking: _asking,
      idOf: (p) => p.id,
      readText: readText,
      onAnswer: (candidate, found, rest) {
        if (over) return;
        if (rest != null) rests[candidate] = rest;
        if (found != null) best[candidate] = found.$2;
      },
    );
    if (timeout == null) {
      await all;
    } else {
      await all.timeout(timeout, onTimeout: () => null);
    }
    over = true;

    ImageSong songOf(SongCandidate candidate, JudgedSong<Track>? judged) => ImageSong(
      key: candidate.key,
      candidateTitle: judged?.hit != null ? judged!.title : candidate.title,
      candidateArtist: judged?.hit != null ? judged!.artist : candidate.artist,
      state: ImageSong.unlooked,
      lines: candidate.lines,
    );

    final settled = <SongCandidate, ImageSong?>{};
    final left = <SongCandidate, ImageSong>{};
    for (final candidate in candidates) {
      final judged = best[candidate];
      final known = answers[candidate]!;
      if (judged == null || judged.hit == null && rests.containsKey(candidate)) {
        left[candidate] = songOf(candidate, null).copyWith(matches: known);
      } else {
        // A weak name (big letters alone, one Latin word) shows only once a search finds it.
        final shown = _judge.keeps(candidate, judged.hit == null ? null : judged.verdict);
        settled[candidate] = shown ? songOf(candidate, judged).withAnswers(known) : null;
      }
    }
    final waits = [for (final c in left.keys) ?rests[c]]..sort();
    return ImageSongsLooked(settled, left, waits.firstOrNull, failed: left.keys.any((c) => !rests.containsKey(c)));
  }

  /// How long [profileId]'s account still wants to be left alone; zero: it can be asked.
  Duration rest(String profileId) => _asking.rest(profileId);

  /// What [profileId]'s account has for [song]: by the song another account
  /// was told it is, or found for sure; else by the words it was added with, or
  /// the name read. Null when that account couldn't be asked, or rests ([rest]).
  Future<ImageMatch?> answerIn(String profileId, ImageSong song, String readText) async {
    final answer = await _asking.ask<ImageMatch>(
      profileId,
      accountTimeout,
      () => _accounts.withSource(profileId, (MusicSource source) => _answer(source, song, readText)),
    );
    return answer is AnswerGiven<ImageMatch> ? answer.value : null;
  }

  Future<ImageMatch> _answer(MusicSource source, ImageSong song, String readText) async {
    final answers = song.answers.values;
    final link = song.link;
    if (link != null && !answers.any((m) => m.fixed)) {
      final own = link.answerOn(source.provider);
      if (own != null) return own;
      // The song a link names, on another service: by its recording, else by its names.
      final hit = await _matcher.findTrack(link.metadata, source);
      return hit == null ? ImageMatch.none : ImageMatch.of(hit, ImageSong.found);
    }
    final sure = answers.where((m) => m.found && m.title != null);
    final known = sure.where((m) => m.fixed).firstOrNull ?? sure.firstOrNull;
    if (known != null) {
      final byName = _match(
        await _judged(source, SongCandidate(known.title!, known.artist, CandidateRule.labeled), readText),
      );
      if (byName.mediaId != null || song.words == null) return byName;
    }
    final words = song.words;
    if (words != null) {
      return _match(
        await _judge.judgeWords<Track>(
          words: words,
          lineBreaks: song.wordsPerLine,
          readText: readText,
          search: (query) async => (await source.library.search(query)).tracks,
          searchSongs: (query, count) => _songs(source, query, count),
          titleOf: (t) => t.title,
          artistOf: (t) => t.artist,
        ),
      );
    }
    return _match(
      await _judged(
        source,
        SongCandidate(song.candidateTitle, song.candidateArtist, CandidateRule.labeled, swappable: song.swappable),
        readText,
      ),
    );
  }

  static Future<List<Track>> _songs(MusicSource source, String query, int count) async =>
      (await source.library.search(query, trackCount: count)).tracks;

  static Future<JudgedSong<Track>> _judged(MusicSource source, SongCandidate candidate, String readText) =>
      _judge.judge<Track>(
        candidate: candidate,
        readText: readText,
        search: (query) async => (await source.library.search(query)).tracks,
        searchSongs: (query, count) => _songs(source, query, count),
        titleOf: (t) => t.title,
        artistOf: (t) => t.artist,
      );

  static ImageMatch _match(JudgedSong<Track> judged) =>
      judged.hit == null ? ImageMatch.none : ImageMatch.of(judged.hit!, judged.verdict.code);

  /// [song] in [profileId]'s account (全部添加到播放列表): its own id when that
  /// account found it, else the first of the account's search hits sure to be
  /// it. Null when that account hasn't it, or couldn't be asked.
  Future<MediaId?> idIn(String profileId, ImageSong song, String readText) async {
    final here = song.inAccount(profileId);
    if (here.state != ImageSong.unlooked) return here.isFound ? here.id : null;
    final answer = await answerIn(profileId, song, readText);
    return answer != null && answer.found ? MediaId(answer.provider!, answer.mediaId!) : null;
  }

  /// The search results for [query] in [profileId]'s account: what 换一首 chooses from. Null: it couldn't be asked.
  Future<List<ImageSongChoice>?> choices(String profileId, String query, int count) async {
    try {
      return await _accounts
          .withSource(
            profileId,
            (MusicSource source) async => [
              for (final t in (await source.library.search(query)).tracks.take(count)) ImageSongChoice(profileId, t),
            ],
          )
          .timeout(accountTimeout);
    } catch (_) {
      return null;
    }
  }

  /// [ImageSong.found], [ImageSong.review] or [ImageSong.notFound] for [track]
  /// against a candidate [title] by [artist] read off a picture whose whole text is [readText].
  static String verdict(String title, String? artist, String readText, Track track) =>
      _judge.verdict(title, artist, readText, track.title, track.artist).code;

  /// Whether one of [artist]'s names (a "A & B" line split) is written in [text], however it was cased.
  static bool artistNamedIn(String text, String? artist) => _judge.artistNamedIn(text, artist);
}
