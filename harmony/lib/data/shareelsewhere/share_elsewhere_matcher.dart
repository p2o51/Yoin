/// Rates and orders one service's candidates against the [ShareSubject]
/// (docs/share-elsewhere.md; Android ShareElsewhereMatcher.kt). Pure. It never
/// picks: the best candidate leads its tile and the listener taps what they mean.
///
/// Songs: the same ISRC is [ShareMatch.sameRecording]; otherwise
/// [TrackMatcher]'s title / artist / length score, with a version word that
/// differs ("Live", "Instrumental", "Remix") or a length off by more than
/// [ShareElsewhereMatcher.durationNoteSec] making it a [ShareMatch.variant]. A
/// name written in another script ("YOASOBI" / "ヨアソビ") still counts when
/// the title and length agree. Albums: title and artist. Artists: the name.
library;

import 'package:flutter/foundation.dart';

import '../model/model.dart';
import '../transfer/track_matcher.dart';
import 'share_elsewhere_models.dart';

abstract final class ShareElsewhereMatcher {
  /// A length further than this from the subject's is called out next to the candidate's length.
  static const durationNoteSec = 5;

  static List<ShareCandidate> rank(ShareSubject subject, List<ShareCandidate> candidates) {
    final rated = [for (final (i, c) in candidates.indexed) (i, rate(subject, c))];
    int flag(bool b) => b ? 1 : 0;
    rated.sort((a, b) {
      final x = a.$2, y = b.$2;
      // The same recording first; then anything of the subject's own version that resembles it at all,
      // so another version never leads a service while a same-version candidate is there.
      var c = flag(y.match == ShareMatch.sameRecording).compareTo(flag(x.match == ShareMatch.sameRecording));
      if (c != 0) return c;
      c = flag(!y.otherVersion && y.score > 0).compareTo(flag(!x.otherVersion && x.score > 0));
      if (c != 0) return c;
      c = x.match.index.compareTo(y.match.index);
      if (c != 0) return c;
      c = y.score.compareTo(x.score);
      if (c != 0) return c;
      return a.$1.compareTo(b.$1);
    });
    final seen = <String>{};
    return [
      for (final (_, c) in rated)
        if (seen.add(c.url)) c,
    ];
  }

  static ShareCandidate rate(ShareSubject subject, ShareCandidate candidate) {
    final (match, score) = switch (subject.kind) {
      ShareKind.track => _rateTrack(subject, candidate),
      ShareKind.album => _rateAlbum(subject, candidate),
      ShareKind.artist => _rateArtist(subject, candidate),
    };
    final otherVersion =
        subject.kind != ShareKind.artist &&
        match != ShareMatch.sameRecording &&
        !setEquals(versionTags(subject.title), versionTags(candidate.title));
    return candidate.copyWith(match: match, score: score, otherVersion: otherVersion);
  }

  /// The candidate's length is further from the subject's than [durationNoteSec] (both known).
  static bool durationOff(ShareSubject subject, ShareCandidate candidate) {
    if (subject.kind != ShareKind.track) return false;
    final gap = _gap(subject.durationSec, candidate.durationSec);
    return gap != null && gap > durationNoteSec;
  }

  static (ShareMatch, double) _rateTrack(ShareSubject subject, ShareCandidate candidate) {
    final isrc = subject.isrc?.trim();
    final theirs = candidate.isrc?.trim();
    if (isrc != null && isrc.isNotEmpty && theirs != null && theirs.isNotEmpty) {
      if (isrc.toLowerCase() == theirs.toLowerCase()) return (ShareMatch.sameRecording, _isrcScore);
    }
    final source = _track(coreTitle(subject.title), subject.artist, subject.album, subject.durationSec, subject.year);
    final other = _track(coreTitle(candidate.title), candidate.artist, candidate.album, candidate.durationSec, candidate.year);
    final sameVersion = setEquals(versionTags(subject.title), versionTags(candidate.title));
    final direct = TrackMatcher.score(source, other);
    final score = direct > 0 ? direct : _crossScriptScore(subject, candidate);
    final gap = _gap(subject.durationSec, candidate.durationSec);
    // song.link paired it with the subject's own link: the same release, even without an ISRC to show.
    if (candidate.viaAggregate) return (ShareMatch.likely, _aggregateScore);
    if (score <= 0) return (ShareMatch.other, 0.0);
    if (sameVersion && score >= TrackMatcher.matchScore && (gap == null || gap <= durationNoteSec)) {
      return (ShareMatch.likely, score);
    }
    if (score >= TrackMatcher.ambiguousScore || !sameVersion) return (ShareMatch.variant, score);
    return (ShareMatch.other, score);
  }

  static (ShareMatch, double) _rateAlbum(ShareSubject subject, ShareCandidate candidate) {
    if (candidate.viaAggregate) return (ShareMatch.likely, _aggregateScore);
    final title = TrackMatcher.titleSimilarity(coreTitle(subject.title), coreTitle(candidate.title));
    final subjectArtist = subject.artist;
    final artist = subjectArtist == null || subjectArtist.trim().isEmpty
        ? 0.6
        : TrackMatcher.artistSimilarity(subjectArtist, candidate.artist);
    final sameVersion = setEquals(versionTags(subject.title), versionTags(candidate.title));
    final crossScript = artist < _artistFloor && _crossScript(subject.artist, candidate.artist);
    final artistScore = crossScript ? _crossScriptArtist : artist;
    final score = title * 0.65 + artistScore * 0.35;
    if (title >= _albumTitleFloor && artistScore >= _artistFloor && sameVersion) return (ShareMatch.likely, score);
    if (title >= _albumTitleFloor - 0.15 && artistScore >= _artistFloor) return (ShareMatch.variant, score);
    return (ShareMatch.other, score * 0.5);
  }

  static (ShareMatch, double) _rateArtist(ShareSubject subject, ShareCandidate candidate) {
    final score = TrackMatcher.artistSimilarity(subject.title, candidate.title);
    return score >= _artistNameFloor ? (ShareMatch.likely, score) : (ShareMatch.other, score);
  }

  /// A title that agrees with a lead artist named in another script, with the length to back it.
  static double _crossScriptScore(ShareSubject subject, ShareCandidate candidate) {
    if (!_crossScript(subject.artist, candidate.artist)) return 0;
    if (TrackMatcher.titleSimilarity(coreTitle(subject.title), coreTitle(candidate.title)) < _crossScriptTitleFloor) {
      return 0;
    }
    final gap = _gap(subject.durationSec, candidate.durationSec);
    if (gap == null) return _crossScriptUnconfirmed;
    return gap <= durationNoteSec ? _crossScriptConfirmed : 0;
  }

  /// The words that name another recording: [TrackMatcher.versionTags] plus
  /// the ones Chinese and Japanese catalogues use (伴奏, 现场, ライブ, カバー,
  /// THE FIRST TAKE…), lower case.
  static Set<String> versionTags(String? title) => {
    ...TrackMatcher.versionTags(title),
    for (final m in _extraVersion.allMatches(title ?? '')) _canonicalVersion(m[0]!),
  };

  /// [title] without its bracketed asides and " - …" tail, what the title /
  /// artist / length score compares: a catalogue's translated title
  /// ("夜に駆ける (向夜晚奔去)") or a version word ("(伴奏)") is read apart,
  /// through [versionTags].
  static String coreTitle(String title) {
    final core = title.replaceAll(_bracketed, ' ').replaceAll(_dashSuffix, '').replaceAll(_spaces, ' ').trim();
    return core.isEmpty ? title : core;
  }

  static String _canonicalVersion(String word) {
    final lower = word.toLowerCase().trim();
    switch (lower) {
      case '伴奏' || '纯音乐' || '純音楽' || 'off vocal' || 'inst' || 'inst.':
        return 'instrumental';
      case '现场' || '現場' || 'ライブ':
        return 'live';
      case 'english ver' || 'english ver.' || 'english version':
        return 'english version';
      case '翻唱' || 'カバー':
        return 'cover';
    }
    final edition = _yearEdition.firstMatch(lower);
    if (edition != null) {
      // "2014 Remastered" / "Remastered 2014" → "remaster 2014"; "2022 Mix" → "mix 2022".
      String? year;
      for (var i = 0; i <= edition.groupCount; i++) {
        final g = edition.group(i) ?? '';
        if (_year.hasMatch(g)) {
          year = g;
          break;
        }
      }
      final kind = edition[0]!.contains('remaster') ? 'remaster' : 'mix';
      return '$kind $year';
    }
    return word.toLowerCase().replaceAll(_spaces, ' ').trim().replaceAll('remastered', 'remaster');
  }

  static bool _crossScript(String? left, String? right) {
    final a = left?.trim() ?? '';
    final b = right?.trim() ?? '';
    if (a.isEmpty || b.isEmpty) return false;
    return _hasNonLatinLetter(a) != _hasNonLatinLetter(b);
  }

  static bool _hasNonLatinLetter(String s) {
    for (final unit in s.codeUnits) {
      if (unit > _maxLatin && _letter.hasMatch(String.fromCharCode(unit))) return true;
    }
    return false;
  }

  static int? _gap(int? a, int? b) {
    if (a == null || a <= 0 || b == null || b <= 0) return null;
    return (a - b).abs();
  }

  static Track _track(String title, String? artist, String? album, int? durationSec, int? year) => Track(
    id: MediaId('share', 'candidate'),
    title: title,
    artist: artist,
    album: album,
    durationSec: durationSec,
    year: year,
  );

  static const _isrcScore = 2.0;
  static const _aggregateScore = 1.5;
  static const _albumTitleFloor = 0.75;
  static const _artistFloor = 0.5;
  static const _artistNameFloor = 0.8;
  static const _crossScriptArtist = 0.7;
  static const _crossScriptTitleFloor = 0.9;
  static const _crossScriptConfirmed = 0.86;
  static const _crossScriptUnconfirmed = 0.7;
  static const _maxLatin = 0x024F;
  static final _letter = RegExp(r'\p{L}', unicode: true);
  static final _bracketed = RegExp(r'[(\[（【「『][^)\]）】」』]*[)\]）】」』]');
  static final _spaces = RegExp(r'\s+');
  static final _year = RegExp(r'^(19|20)\d{2}$');

  /// Kotlin's matchEntire: anchored at both ends.
  static final _yearEdition = RegExp(r'^(?:((19|20)\d{2})\s+(remaster(ed)?|mix)|(remaster(ed)?|mix)\s+((19|20)\d{2}))$');
  static final _dashSuffix = RegExp(r'\s[-–—]\s.+$');
  static final _extraVersion = RegExp(
    r'(伴奏|纯音乐|純音楽|现场|現場|ライブ|翻唱|カバー|\boff vocal\b|\binst\.?(?=$|[\s)）\]])|\bcover\b|'
    r'\b(19|20)\d{2}\s+(remaster(ed)?|mix)\b|\b(remaster(ed)?|mix)\s+(19|20)\d{2}\b|\bremaster(ed)?\b|'
    r'\btv (size|ver\.?|version)\b|\bthe first take\b|\benglish ver(sion|\.)?|(?<!original )\bmix\b)',
    caseSensitive: false,
  );
}
