/// Which catalogue number a card prints for a song that isn't played from Apple Music (Android :shared
/// TideSongMatcher.kt, YOI-246). A card that opens another song is worse than a card without a code, so in doubt there
/// is none: the same ISRC, or the same title, artist and version with the lengths at most
/// [TideSongMatcher.lengthSec] apart. Pure.
library;

import 'package:flutter/foundation.dart';

import '../transfer/track_matcher.dart';

/// The song a card is about. [artist] may credit several; [explicit] null: the service doesn't say.
@immutable
final class TideSong {
  const TideSong({required this.title, required this.artist, this.album, this.durationSec, this.isrc, this.explicit});

  final String title;
  final String artist;
  final String? album;
  final int? durationSec;
  final String? isrc;
  final bool? explicit;
}

/// A song Apple Music's catalogue answered with. [released]: "2018-02-01" or "2018".
@immutable
final class TideCandidate {
  const TideCandidate({
    required this.number,
    required this.title,
    this.artist,
    this.album,
    this.durationSec,
    this.isrc,
    this.released,
    this.explicit = false,
  });

  final String number;
  final String title;
  final String? artist;
  final String? album;
  final int? durationSec;
  final String? isrc;
  final String? released;
  final bool explicit;
}

abstract final class TideSongMatcher {
  static const int lengthSec = TrackMatcher.durationToleranceSec;

  /// The same ISRC with lengths further apart than this: the code is on the wrong file.
  static const int isrcLengthSec = TrackMatcher.durationRejectSec;

  /// Whether [song] says enough to be looked for: its title, a real artist, and its length or ISRC.
  static bool askable(TideSong song) =>
      song.title.trim().isNotEmpty &&
      !_unnamed(song.artist) &&
      (_length(song.durationSec) != null || (song.isrc?.trim().isNotEmpty ?? false));

  /// [song] among [candidates]. The same recording has a number on each release it is on: the album that plays comes
  /// first, else the earliest release, else the lowest number, so one song gets one code.
  static TideCandidate? choose(TideSong song, List<TideCandidate> candidates) {
    if (!askable(song)) return null;
    var same = candidates.where((c) => _sameIsrc(song, c)).toList();
    if (same.isEmpty) same = candidates.where((c) => _sameNames(song, c)).toList();
    final album = _albumKey(song.album);
    int rank(bool last) => last ? 1 : 0;
    int order(TideCandidate a, TideCandidate b) {
      final explicit = song.explicit ?? true;
      final byWords = rank(a.explicit != explicit) - rank(b.explicit != explicit);
      if (byWords != 0) return byWords;
      if (album.isNotEmpty) {
        final byAlbum = rank(_albumKey(a.album) != album) - rank(_albumKey(b.album) != album);
        if (byAlbum != 0) return byAlbum;
      }
      final byDate = _released(a).compareTo(_released(b));
      if (byDate != 0) return byDate;
      final byLength = a.number.length - b.number.length;
      return byLength != 0 ? byLength : a.number.compareTo(b.number);
    }

    TideCandidate? best;
    for (final c in same) {
      if (best == null || order(c, best) < 0) best = c;
    }
    return best;
  }

  /// The storefronts to look in, one after another: the listener's [own], then those that write the names as [song]
  /// has them (Japan's says ビートルズ, China's 周杰伦 where the US says Jay Chou).
  static List<String> stores(TideSong song, String own) {
    final names = '${song.title}${song.artist}';
    return {
      own,
      ...switch (null) {
        _ when _hangul.hasMatch(names) => const ['kr'],
        _ when _kana.hasMatch(names) => const ['jp'],
        _ when _han.hasMatch(song.artist) => const ['cn', 'tw', 'jp'],
        _ when _han.hasMatch(song.title) => const ['jp', 'us'],
        _ => const ['us'],
      },
    }.toList();
  }

  static final _hangul = RegExp('[\uAC00-\uD7A3]');
  static final _kana = RegExp('[\u3041-\u30FF]');
  static final _han = RegExp('[\u3400-\u4DBF\u4E00-\u9FFF]');

  static String _released(TideCandidate c) {
    final released = c.released;
    return released == null || released.trim().isEmpty ? '9999' : released;
  }

  static bool _sameIsrc(TideSong song, TideCandidate other) {
    final isrc = song.isrc?.trim() ?? '';
    return isrc.isNotEmpty &&
        isrc.toUpperCase() == other.isrc?.trim().toUpperCase() &&
        (_gap(song, other) ?? 0) <= isrcLengthSec;
  }

  static bool _sameNames(TideSong song, TideCandidate other) {
    final gap = _gap(song, other);
    return gap != null &&
        gap <= lengthSec &&
        _sameTitle(song, other) &&
        _sameArtist(song.artist, other.artist ?? '') &&
        setEquals(_versionsOf(song.title, song.album), _versionsOf(other.title, other.album));
  }

  static int? _length(int? seconds) => seconds != null && seconds > 0 ? seconds : null;

  static int? _gap(TideSong song, TideCandidate other) {
    final a = _length(song.durationSec);
    final b = _length(other.durationSec);
    return a == null || b == null ? null : (a - b).abs();
  }

  /// One's lead artist is among the other's.
  static bool _sameArtist(String a, String b) {
    List<Set<String>> credits(String text) =>
        TrackMatcher.splitArtists(text).map(_names).where((n) => n.isNotEmpty).toList();
    final left = credits(a);
    final right = credits(b);
    if (left.isEmpty || right.isEmpty) return false;
    return right.any((names) => names.any(left.first.contains)) || left.any((names) => names.any(right.first.contains));
  }

  static final _notLatin = RegExp('[^a-z0-9]');
  static final _latin = RegExp('[a-z0-9]');
  static const int _minLatinName = 3;
  static const int _minOwnName = 2;

  /// An artist's name, and its halves when it is written in two scripts ("G.E.M.邓紫棋" is "G.E.M." elsewhere).
  static Set<String> _names(String artist) {
    final whole = _fold(artist);
    if (whole.isEmpty) return const {};
    final latin = whole.replaceAll(_notLatin, '');
    final own = whole.replaceAll(_latin, '');
    if (latin.length < _minLatinName || own.length < _minOwnName) return {whole};
    return {latin + own, latin, own, whole};
  }

  static bool _unnamed(String artist) {
    final name = TrackMatcher.normalizeArtist(artist);
    return name.isEmpty || _noArtist.contains(name);
  }

  static const _noArtist = {
    'unknown', 'unknown artist', 'various', 'various artists', 'va', //
    '未知', '未知艺术家', '未知歌手', '群星', '华语群星', 'ヴァリアス アーティスト', '不明なアーティスト', //
  };

  /// The same words, and the same said beside them; "(Live)" may be left to the album when that is the same one.
  static bool _sameTitle(TideSong song, TideCandidate other) {
    final left = _Title(song.title);
    final right = _Title(other.title);
    if (left.name.isEmpty || left.name != right.name) return false;
    if (setEquals(left.asides, right.asides)) return true;
    final album = _albumKey(song.album);
    return album.isNotEmpty && album == _albumKey(other.album) && setEquals(left.others, right.others);
  }

  /// What the title and the album say about which recording it is; the album's word counts as the title's.
  static Set<String> _versionsOf(String title, String? album) {
    final text = '$title\n${album ?? ''}';
    return {
      for (final MapEntry(:key, :value) in _versions.entries)
        if (value.hasMatch(text)) key,
    };
  }

  static String _albumKey(String? album) => _Title(album ?? '').name;

  static String _fold(String text) => TrackMatcher.normalizeArtist(text).replaceAll(' ', '');

  /// The words that name another recording, by what they come to.
  static final Map<String, RegExp> _versions = {
    for (final MapEntry(:key, :value) in const {
      'live':
          r'\blive\b|\bconcert\b|\bao vivo\b|\ben vivo\b|\ben directo\b|\bunplugged\b|现场|現場|ライブ|ライヴ|演唱会|演唱會|音乐会|音樂會',
      'remix': r'\bre-?mix(es|ed)?\b|リミックス|混音',
      'instrumental':
          r'\binstrumentals?\b|\binst\b|\boff vocal\b|\bkaraoke\b|\bbacking track\b|伴奏|纯音乐|純音楽|純音樂|カラオケ|インスト',
      'acoustic': r'\bacoustic\b|アコースティック|不插电|不插電',
      'cover': r'\bcover(s|ed)?\b|\btributes?\b|\bmade famous\b|\bin the style of\b|翻唱|カバー|トリビュート',
      'arranged':
          r'\borchestral\b|\bpiano ver(sion)?\b|\bmusic box\b|\blullab(y|ies)\b|\bnightcore\b|オルゴール|钢琴版|鋼琴版|ピアノ',
      'demo': r'\bdemos?\b|小样|小樣|デモ',
      'edit': r'\b(radio|single|short) edit\b|\bextended\b|\btv (size|ver|version)\b',
      'speed': r'\bsped[- ]up\b|\bslowed\b|\bspeed up\b|加速版|减速版|減速版',
      'voices': r'\ba ?cappella\b|阿卡贝拉|アカペラ',
      'first take': r'\bthe first take\b',
    }.entries)
      key: RegExp('($value)', caseSensitive: false),
  };
}

/// A title's own words ([name]), and what its brackets and its " - …" say beyond credits and editions ([asides]).
final class _Title {
  factory _Title(String title) {
    final apart = [for (final m in _bracketed.allMatches(title)) m[0]!.substring(1, m[0]!.length - 1)];
    var rest = title.replaceAll(_bracketed, ' ');
    final tail = _dashTail.firstMatch(rest);
    if (tail != null) {
      apart.add(tail[1]!);
      rest = rest.substring(0, tail.start);
    }
    final own = TideSongMatcher._fold(rest.replaceFirst(_featTail, ''));
    // All of it in brackets: the title is what it is.
    if (own.isEmpty) return _Title._(TideSongMatcher._fold(title), const {});
    return _Title._(own, {for (final text in apart) ?_aside(text)});
  }

  const _Title._(this.name, this.asides);

  final String name;
  final Set<String> asides;

  /// [asides] but those that only name a version ([TideSongMatcher._versionsOf] compares these).
  Set<String> get others => {
    for (final a in asides)
      if (!a.startsWith(_versionMark)) a,
  };

  static const String _versionMark = '=';

  static String? _aside(String text) {
    final words = text.replaceFirst(_credits, '').trim();
    if (words.isEmpty || _edition.hasMatch(words) || _theme.hasMatch(words)) return null;
    final versions = TideSongMatcher._versionsOf(words, null);
    if (versions.isNotEmpty) {
      // "伴奏" and "Instrumental Version" are one aside.
      var left = words;
      for (final word in TideSongMatcher._versions.values) {
        left = left.replaceAll(word, ' ');
      }
      if (TideSongMatcher._fold(left.replaceAll(_filler, ' ')).isEmpty) {
        return '$_versionMark${(versions.toList()..sort()).join('+')}';
      }
    }
    return TideSongMatcher._fold(words);
  }

  static final _bracketed = RegExp(r'[(\[（【「『][^)\]）】」』]*[)\]）】」』]');
  static final _dashTail = RegExp(r'\s[-–—]\s(.+)$');
  static final _featTail = RegExp(r'\s(feat\.?|ft\.?|featuring)\s.*$', caseSensitive: false);

  /// "Radio Edit - feat. X": the credits after a version.
  static final _credits = RegExp(r'\s([-–—]\s)?(feat\.?|ft\.?|featuring)\s.*$', caseSensitive: false);

  /// An aside that credits someone or names an edition of the same recording.
  static final _edition = RegExp(
    r'^((feat|ft|featuring|with|prod|from)\b.*|'
    r'((19|20)\d{2}\s+)?(digital(ly)?\s+)?remaster(ed)?(\s+(in\s+)?(19|20)\d{2})?(\s+(version|edition))?|'
    r'(deluxe|bonus track|explicit|clean|single|album|original)(\s+(version|edition|mix))?)$',
    caseSensitive: false,
  );

  /// "…主题曲": what the song was used for.
  static final _theme = RegExp('(主题曲|主題曲|主題歌|片尾曲|片头曲|片頭曲|插曲|推广曲|推廣曲)');

  static final _filler = RegExp(r'(\b(version|ver|recording|track)\b|版本|版|音源|バージョン)', caseSensitive: false);
}
