/// 回响 / Echoes as worded on Home (Android ui/echoes/EchoesCopy.kt, iOS
/// EchoesCopy.swift): on the row, the band label over the cover and the two
/// lines under it; on a big card, its eyebrow, title, byline, words and
/// footer. Built from the day's [EchoPick]s; the rules that chose, ordered and
/// split them are the shared core's ([YoinEchoes]). Pure; unit-tested.
library;

import 'package:flutter/foundation.dart';

import '../data/echoes/echoes.dart';
import '../data/echoes/echoes_inputs.dart';
import '../data/model/model.dart';
import 'home_strings.dart';

@immutable
final class EchoCard {
  const EchoCard({
    required this.key,
    required this.kind,
    required this.label,
    required this.band,
    required this.detail,
    this.words,
    required this.title,
    required this.subtitle,
    required this.eyebrow,
    required this.byline,
    required this.footer,
    this.score,
    required this.song,
    this.songKey,
    this.albumKey,
    this.coverKey,
  });

  /// Stable across reloads.
  final String key;
  final EchoPickKind kind;

  /// One line for the screen reader: "1 year ago · Review · 8.6", "Released today · Turns 2".
  final String label;

  /// Over the cover, like a release kind: "Turns 2", "3 years ago".
  final String band;

  /// [label] without its "N years ago": "Review · 8.6", "Played that day".
  final String detail;

  /// A note's or review's words; null for the rest.
  final String? words;

  /// The song or the album.
  final String title;

  /// The row's line under the title: "Review · Weyes Blood", "Halsey · 2024".
  final String subtitle;

  /// A big card's line over the title: "A year ago today · you wrote".
  final String eyebrow;

  /// A big card's line under the title: the artist, then the album for a song ("Clairo · Charm").
  final String byline;

  /// A big card's footer: "Note · 2025".
  final String footer;

  /// A writing's score (merged into a note or review the same day, or a score on its own), 0–10.
  final double? score;

  /// About a song (its note or score): the song's circle, not the album's shape.
  final bool song;

  /// `profileId|provider|songId` of a song's note or score.
  final String? songKey;

  /// `profileId|provider|albumId`, for the cover and the tap.
  final String? albumKey;
  final String? coverKey;

  EchoAlbumRef? get album => EchoAlbumRef.parse(albumKey);

  /// The album to open when it is in the account in use ([activeProfileId]); null otherwise.
  MediaId? openable(String? activeProfileId) {
    final ref = album;
    if (ref == null || ref.profileId != activeProfileId) return null;
    return ref.mediaId;
  }

  /// The cover to draw: its storage key read back.
  CoverRef? get cover => CoverRef.fromStorageKey(coverKey);

  @override
  bool operator ==(Object other) =>
      other is EchoCard &&
      other.key == key &&
      other.label == label &&
      other.words == words &&
      other.title == title &&
      other.subtitle == subtitle &&
      other.footer == footer &&
      other.score == score &&
      other.albumKey == albumKey &&
      other.coverKey == coverKey;

  @override
  int get hashCode => Object.hash(key, label, words, title, subtitle, footer, score, albumKey, coverKey);
}

/// The whole day as worded for Home's 回响: the big cards and the row of the rest, as [YoinEchoes.home] split them.
@immutable
final class EchoesCopy {
  const EchoesCopy({required this.day, required this.cards, required this.row});

  final EchoesDay day;

  /// The big cards, in showing order: a pager when there are several.
  final List<EchoCard> cards;

  /// The rest of the day, in showing order.
  final List<EchoCard> row;

  EchoDate get today => day.today;

  bool get isEmpty => cards.isEmpty && row.isEmpty;

  /// Every card, big ones first.
  List<EchoCard> get all => [...cards, ...row];

  /// The layout Home takes with [fallbackCount] Rediscover picks to fall back on.
  EchoesHomeMode mode(int fallbackCount) => YoinEchoes.home(day, YoinEchoes.homeMaxCards, fallbackCount).mode;

  static EchoesCopy of(EchoesDay day, HomeStrings strings) {
    final home = YoinEchoes.home(day, YoinEchoes.homeMaxCards, 0);
    final words = _EchoesWords(strings);
    return EchoesCopy(
      day: day,
      cards: [for (final p in home.cards) words.card(p)],
      row: [for (final p in home.row) words.card(p)],
    );
  }

  @override
  bool operator ==(Object other) =>
      other is EchoesCopy && other.today == today && listEquals(other.cards, cards) && listEquals(other.row, row);

  @override
  int get hashCode => Object.hash(today, Object.hashAll(cards), Object.hashAll(row));
}

/// A score as every Yoin label shows it: one decimal ("8.6").
String echoScoreText(double value) => ((value * 10).round() / 10).toStringAsFixed(1);

final class _EchoesWords {
  const _EchoesWords(this.s);

  final HomeStrings s;
  static const _sep = ' · ';

  String? _nonBlank(String? v) => v == null || v.trim().isEmpty ? null : v;

  EchoCard card(EchoPick pick) => switch (pick.kind) {
    EchoPickKind.writing => _writing(pick, pick.writing!),
    EchoPickKind.anniversary => _anniversary(pick.anniversary!),
    EchoPickKind.listen => _listen(pick, pick.listen!),
  };

  EchoCard _writing(EchoPick pick, EchoWriting w) {
    final kind = switch (w.kind) {
      EchoWritingKind.review => s.echoesKindReview,
      EchoWritingKind.albumNote || EchoWritingKind.songNote => s.echoesKindNote,
      EchoWritingKind.albumRating || EchoWritingKind.trackRating => s.echoesKindRating,
    };
    final song = w.kind == EchoWritingKind.songNote || w.kind == EchoWritingKind.trackRating;
    final title = (song ? _nonBlank(w.trackTitle) : null) ?? w.albumName ?? '';
    final artist = _nonBlank(w.artist);
    final album = song && _nonBlank(w.albumName) != null && w.albumName != title ? w.albumName : null;
    final score = w.score == null ? null : echoScoreText(w.score!);
    final words = w.text?.trim();
    return EchoCard(
      key: 'w:${w.id}',
      kind: pick.kind,
      label: [s.echoesYearsAgo(pick.years), kind, ?score].join(_sep),
      band: s.echoesYearsAgo(pick.years),
      detail: [kind, ?score].join(_sep),
      words: words == null || words.isEmpty ? null : words,
      title: title,
      subtitle: [kind, ?artist].join(_sep),
      eyebrow: s.echoesCardEyebrow(pick.years),
      byline: [?artist, ?album].join(_sep),
      footer: s.echoesCardFooter(kind, w.date.year),
      score: w.score,
      song: song,
      songKey: w.songKey,
      albumKey: w.albumKey,
      coverKey: w.coverKey,
    );
  }

  EchoCard _anniversary(EchoAnniversary a) {
    final byline = [a.release.artist, '${a.release.released.year}'].where((v) => v.trim().isNotEmpty).join(_sep);
    final turns = s.echoesAnniversary(a.years);
    return EchoCard(
      key: 'a:${a.release.albumKey}',
      kind: EchoPickKind.anniversary,
      label: '${s.echoesReleasedToday}$_sep$turns',
      band: turns,
      detail: turns,
      title: a.release.albumName,
      subtitle: byline,
      eyebrow: s.echoesReleasedToday,
      byline: byline,
      footer: turns,
      song: false,
      albumKey: a.release.albumKey,
      coverKey: a.release.coverKey,
    );
  }

  EchoCard _listen(EchoPick pick, EchoListen l) {
    final plays = s.echoesPlays(l.plays);
    return EchoCard(
      key: 'l:${l.date.year}:${l.albumKey}',
      kind: EchoPickKind.listen,
      label: '${s.echoesYearsAgo(pick.years)}$_sep${s.echoesListened}',
      band: s.echoesYearsAgo(pick.years),
      detail: s.echoesListened,
      title: l.albumName,
      subtitle: plays,
      eyebrow: s.echoesListened,
      byline: l.artist,
      footer: plays,
      song: false,
      albumKey: l.albumKey,
      coverKey: l.coverKey,
    );
  }
}
