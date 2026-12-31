/// Names of songs in the text read off a screenshot (YOI-97): what to look for
/// in the listener's accounts. Only candidates: nothing here is shown until a
/// search finds it ([ImageSongJudge]). A faithful port of `:shared`
/// com.gpo.yoin.shared.inbox.image.SongCandidates.kt (Android's rules, which
/// the desktop shares), so HarmonyOS picks the same names out of the same text.
library;


import 'package:flutter/foundation.dart';

import '../../lyrics/lyric_candidate_matcher.dart' show nfkcLite;
import '../../openin/kotlin_text.dart' show ktRegExp, ktTrimChars;
import 'image_text.dart';
import 'ocr_ranks.dart';
import 'song_name_models.dart' show SongNamePrompt;

/// How a candidate was read: the order they are tried in, most telling first.
enum CandidateRule {
  /// "歌名：…" / "歌手：…" lines (a music app's song page, a share card).
  labeled,

  /// "米津玄師的《…》", "YOASOBIの「…」", "YOASOBI「…」": the artist just before the bracket.
  possessive,

  /// A player's or share card's title: large letters, the artist a little smaller just below.
  layout,

  /// Text inside 《》「」『』“” and the like.
  bracketed,

  /// "artist - title" on a line of its own (either way round).
  dash,

  /// "title by artist".
  by,

  /// A language model named it ([ImageNameReader]).
  model,
}

/// A song the text may name: [title], and its [artist] when the text says it.
/// [lines] are the indexes of the lines it was read from (the opened picture
/// marks them). [swappable]: the text doesn't say which side is the title ("A - B").
@immutable
final class SongCandidate {
  const SongCandidate(
    this.title,
    this.artist,
    this.rule, {
    this.lines = const [],
    this.swappable = false,
    this.album,
    this.doubtful = false,
    this.sharesTitle = false,
  });

  final String title;
  final String? artist;
  final CandidateRule rule;
  final List<int> lines;
  final bool swappable;

  /// The album, when the text names one (only a model reads it out).
  final String? album;

  /// A model's name that doesn't sit in the picture the way its songs do
  /// ([ModelRows]): like a [weak] one, shown only once a search finds it.
  final bool doubtful;

  /// Another song of the picture has this title, by someone else ([distinctSongs]): the artist is part of the [key].
  final bool sharesTitle;

  /// The same candidate however it was written: folded title, with the artist where the title alone names two songs.
  String get key => ImageNoise.fold(title) + (sharesTitle && artist != null ? '|${ImageNoise.fold(artist!)}' : '');

  /// Read by a rule that guesses ([ImageNoise.isWeak]): big letters with
  /// nothing under them, or one Latin word with no artist. Shown only once a
  /// search finds it ([ImageSongJudge.keeps]); a keyboard's "qhe" never is.
  bool get weak => ImageNoise.isWeak(this);

  SongCandidate copyWith({
    String? title,
    String? artist,
    List<int>? lines,
    bool? swappable,
    bool? doubtful,
    bool? sharesTitle,
  }) => SongCandidate(
    title ?? this.title,
    artist ?? this.artist,
    rule,
    lines: lines ?? this.lines,
    swappable: swappable ?? this.swappable,
    album: album,
    doubtful: doubtful ?? this.doubtful,
    sharesTitle: sharesTitle ?? this.sharesTitle,
  );

  /// As it is kept beside its picture: a look-up that failed is tried again without asking a model again.
  Map<String, Object?> toJson() => {
    'title': title,
    'artist': ?artist,
    'album': ?album,
    'rule': rule.name,
    if (lines.isNotEmpty) 'lines': lines,
    if (swappable) 'swappable': true,
    if (doubtful) 'doubtful': true,
    if (sharesTitle) 'sharesTitle': true,
  };

  static SongCandidate? fromJson(Object? json) {
    if (json is! Map || json['title'] is! String) return null;
    String? s(String k) => json[k] is String ? json[k] as String : null;
    final lines = json['lines'];
    return SongCandidate(
      json['title'] as String,
      s('artist'),
      CandidateRule.values.where((r) => r.name == json['rule']).firstOrNull ?? CandidateRule.model,
      lines: [if (lines is List) for (final l in lines) if (l is num) l.toInt()],
      swappable: json['swappable'] == true,
      album: s('album'),
      doubtful: json['doubtful'] == true,
      sharesTitle: json['sharesTitle'] == true,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is SongCandidate &&
      other.title == title &&
      other.artist == artist &&
      other.rule == rule &&
      listEquals(other.lines, lines) &&
      other.swappable == swappable &&
      other.album == album &&
      other.doubtful == doubtful &&
      other.sharesTitle == sharesTitle;

  @override
  int get hashCode =>
      Object.hash(title, artist, rule, Object.hashAll(lines), swappable, album, doubtful, sharesTitle);

  @override
  String toString() => 'SongCandidate($title, $artist, ${rule.name})';
}

/// Picks the candidates out of what was read, on the device.
abstract interface class SongCandidateExtractor {
  List<SongCandidate> extract(OcrText text);
}

/// Each song once, by its title: the first reading of it stays, with the lines
/// of the others. The same title again is another song when it stands somewhere
/// else in the picture and both say who sings it, differently (a list with two
/// songs called 花火). One read without its artist takes it from the other.
List<SongCandidate> distinctSongs(Iterable<SongCandidate> candidates) {
  final kept = <SongCandidate>[];
  List<int> both(SongCandidate a, SongCandidate b) => {...a.lines, ...b.lines}.toList()..sort();
  for (final candidate in candidates) {
    final title = ImageNoise.fold(candidate.title);
    final same = [
      for (var i = 0; i < kept.length; i++)
        if (ImageNoise.fold(kept[i].title) == title) i,
    ];
    final only = same.length == 1 ? kept[same.single] : null;
    if (only != null && only.artist == null && candidate.artist != null) {
      kept[same.single] = only.copyWith(
        artist: candidate.artist,
        lines: both(only, candidate),
        swappable: candidate.swappable,
        doubtful: only.doubtful && candidate.doubtful,
      );
    } else if (same.isEmpty) {
      kept.add(candidate.copyWith(sharesTitle: false));
    } else if (same.every((i) => _isAnotherThan(kept[i], candidate))) {
      kept.add(candidate.copyWith(sharesTitle: true));
    } else if (only != null) {
      kept[same.single] = only.copyWith(lines: both(only, candidate));
    }
  }
  return kept;
}

bool _isAnotherThan(SongCandidate a, SongCandidate b) {
  if (a.artist == null || b.artist == null) return false;
  final mine = ImageNoise.fold(a.artist!);
  final theirs = ImageNoise.fold(b.artist!);
  if (theirs.contains(mine) || mine.contains(theirs)) return false;
  return a.lines.isNotEmpty && b.lines.isNotEmpty && !a.lines.any(b.lines.contains);
}

/// Several extractors in turn, each song once (the first extractor's reading of it), at most [limit].
final class CombinedExtractor implements SongCandidateExtractor {
  const CombinedExtractor(this._extractors, {this.limit = maxCandidates});

  final List<SongCandidateExtractor> _extractors;
  final int limit;

  /// No more than this many names from one picture go to search: a top 30
  /// comes in whole (YOI-226). What a model is asked for is less ([SongNamePrompt.maxSongs]).
  static const maxCandidates = 30;

  @override
  List<SongCandidate> extract(OcrText text) =>
      distinctSongs([for (final e in _extractors) ...e.extract(text)]).take(limit).toList();
}

/// Kotlin Float arithmetic: [x] rounded to 32 bits (the rules' layout sums were written in Float).
double _f32(double x) => (Float32List(1)..[0] = x)[0];

double _times(int a, double b) => _f32(_f32(a.toDouble()) * _f32(b));

/// The rules, in [CandidateRule]'s order: labelled lines, possessives, the layout, brackets, dashes, "by".
final class RuleSongExtractor implements SongCandidateExtractor {
  const RuleSongExtractor();

  static const instance = RuleSongExtractor();

  /// At most [CombinedExtractor.maxCandidates]; a chart's rows before what else is named.
  @override
  List<SongCandidate> extract(OcrText text) {
    final (:names, :rows) = read(text);
    const limit = CombinedExtractor.maxCandidates;
    if (names.length <= limit) return names;
    final first = rows.take(limit);
    final kept = {...first, ...names.where((n) => !rows.contains(n)).take(limit - first.length)};
    return names.where(kept.contains).toList();
  }

  /// The names in a picture's text, and those of them that are a chart's rows ([OcrRanks]).
  static ({List<SongCandidate> names, List<SongCandidate> rows}) read(OcrText text) {
    // A dash misread as 一 or ー ("海阔天空 一 Beyond") is a dash again first, and a chart's places are no names.
    final chart = OcrRanks.chart(text.dashesNormalized().lines);
    final lines = chart.lines;
    // "Also try “Winter” by Iris Kade.": the quotes say which words are the title and "by" says who sang it, so
    // it goes before the looser rules (which would take "try" for the artist).
    final byLines = <(SongCandidate, bool)>[for (final (i, l) in lines.indexed) ?_by(l.text, i)];
    final found = [
      ..._labeled(lines),
      ..._ranked(chart),
      for (final b in byLines)
        if (b.$2) b.$1,
      for (final (i, l) in lines.indexed) ..._possessive(l.text, i),
      // The chart's first row isn't who sings its heading.
      ..._layout(lines, chart.rows.keys.toSet()),
      for (final (i, l) in lines.indexed) ..._bracketed(l.text, i),
      for (final (i, l) in lines.indexed) ?_dash(l.text, i),
      for (final b in byLines)
        if (!b.$2) b.$1,
      // A title split over two lines inside one bracket ("《さよーならまた\nいつか！》"): read across the break.
      ..._bracketedAcross(lines),
    ];
    final names = distinctSongs([for (final c in found) ?_cleaned(c)]);
    return (names: names, rows: names.where((n) => n.lines.any(chart.rows.containsKey)).toList());
  }

  // ── Labelled lines ──────────────────────────────────────────────────────────────────────────

  static final _titleLabel = RegExp(
    r'^\s*(?:歌名|歌曲名?|曲名|单曲|單曲|曲目|タイトル|楽曲|곡명|제목|노래|Song|Title|Track)\s*[:：]\s*(.+)$',
    caseSensitive: false,
  );
  static final _artistLabel = RegExp(
    r'^\s*(?:歌手|演唱|演唱者|艺人|藝人|艺术家|歌|アーティスト|가수|아티스트|Artist|Singer|By)\s*[:：]\s*(.+)$',
    caseSensitive: false,
  );

  static List<SongCandidate> _labeled(List<OcrLine> lines) {
    final titles = <(String, int)>[];
    for (var i = 0; i < lines.length; i++) {
      final m = _titleLabel.firstMatch(lines[i].text);
      if (m != null) titles.add((m[1]!, i));
    }
    if (titles.isEmpty) return const [];
    (String, int)? artist;
    for (var i = 0; i < lines.length && artist == null; i++) {
      final m = _artistLabel.firstMatch(lines[i].text);
      if (m != null) artist = (m[1]!, i);
    }
    return [
      for (final (title, i) in titles)
        SongCandidate(title, artist?.$1, CandidateRule.labeled, lines: [i, ?artist?.$2]),
    ];
  }

  // ── Possessives: 米津玄師的《…》, YOASOBIの「…」, 아이유의 ‘밤편지’, YOASOBI「…」 ────────────────────────────

  // ‘…’: Korean writes song titles in single quotes ("아이유의 ‘밤편지’").
  static const _open = '《「『“"〈＂‘';
  static const _close = '》」』”"〉＂’';
  static const _brackets = [
    ('《', '》'), ('「', '」'), ('『', '』'), ('“', '”'), ('"', '"'), ('〈', '〉'), ('＂', '＂'), ('【', '】'), ('‘', '’'), //
  ];
  static final _possessiveRe = RegExp(
    r'([^\s，。、,.!！?？:：;；《「『“"〈＂‘（）()]{1,24}?)\s*(的|の|의)?\s*[《「『“"〈＂‘]([^《》「」『』“”"〈〉＂‘’]{1,40})[》」』”"〉＂’]',
  );

  /// Words that end what came before the artist in a sentence ("随机到米津玄師的《…》": the artist after 到).
  static const _leadIns = [
    '听到', '听了', '听', '到', '是', '了', '在', '放', '播', '唱', '循环', '循環', '推荐', '安利', '还有', '和', '跟', '与', '及', //
    '說', '说', '给', '把', '首', '被', '起', 'で', 'は', 'が', 'も', 'と', 'を', 'に', //
  ];

  static List<SongCandidate> _possessive(String text, int line) => [
    for (final m in _possessiveRe.allMatches(text))
      if (artistBefore(m[1]!, withParticle: (m[2] ?? '').isNotEmpty) case final artist?)
        SongCandidate(m[3]!, artist, CandidateRule.possessive, lines: [line]),
  ];

  static final _latinTail = RegExp(r"[A-Za-z0-9][A-Za-z0-9 .&'$!_-]*$");
  static final _katakanaTail = RegExp(r'[゠-ヿ]+$');
  static final _hanTail = RegExp(r'[\u4E00-\u9FFF々]+$');
  static final _hangulTail = RegExp(r'[가-힣]+$');
  static const _maxHanArtist = 8;

  /// A name's Chinese characters before its katakana ("宇多田ヒカル").
  static const _maxHanName = 4;

  /// The artist at the end of [before]: a Latin or kana run as it is; a run of
  /// Chinese characters from the last lead-in word on ("下班路上随机到米津玄師" →
  /// "米津玄師"). Without 的/の only a Latin or katakana run counts
  /// ("YOASOBI「アイドル」"): a Chinese word right before a bracket is mostly the sentence ("推荐《…》").
  @visibleForTesting
  static String? artistBefore(String before, {required bool withParticle}) {
    final trimmed = before.trim();
    if (trimmed.isEmpty) return null;
    final latin = _latinTail.firstMatch(trimmed)?[0]?.trim();
    if (latin != null && anyLetter(latin) && latin.length >= 2) return latin;
    final katakana = _katakanaTail.firstMatch(trimmed)?[0];
    if (katakana != null && katakana.length >= 2) {
      // "水野ハル", "宇多田ヒカル": the Chinese characters before it are the name's too, from the last lead-in word on.
      final han = _hanTail.firstMatch(trimmed.substring(0, trimmed.length - katakana.length))?[0] ?? '';
      var said = -1;
      for (final lead in _leadIns) {
        final at = han.lastIndexOf(lead);
        if (at >= 0 && at + lead.length > said) said = at + lead.length;
      }
      final name = said < 0 ? '' : han.substring(said);
      return withParticle && name.isNotEmpty && name.length <= _maxHanName ? name + katakana : katakana;
    }
    if (!withParticle) return null;
    // Korean spaces its words: the last one, Hangul, before 의 ("출근길에 아이유의 ‘…’" → "아이유").
    final hangul = _hangulTail.firstMatch(trimmed)?[0];
    if (hangul != null && hangul.length >= 2) return hangul;
    var start = 0;
    for (final lead in _leadIns) {
      final at = trimmed.lastIndexOf(lead);
      if (at >= 0 && at + lead.length > start && at + lead.length < trimmed.length) start = at + lead.length;
    }
    final rest = trimmed.substring(start);
    final run = rest.length <= _maxHanArtist ? rest : rest.substring(rest.length - _maxHanArtist);
    return run.length >= 2 ? run : null;
  }

  // ── The layout: a big title, a smaller artist just below ───────────────────────────────────────

  static const _titleMarks = '《》「」『』〈〉';

  /// A chart's rows with the artist under the title; one that has both on a line is read as any such line is.
  static List<SongCandidate> _ranked(OcrChart chart) {
    final found = <SongCandidate>[];
    for (final MapEntry(key: at, value: below) in chart.rows.entries) {
      final title = chart.lines[at].text.trim();
      if (title.isEmpty || ImageNoise.isNoise(title) || _dash(title, at) != null || _by(title, at) != null) continue;
      final artist = below == null ? null : ktTrimChars(chart.lines[below].text, ' |｜');
      found.add(
        SongCandidate(
          title,
          artist == null || artist.isEmpty ? null : artist,
          CandidateRule.layout,
          lines: [at, ?below],
        ),
      );
    }
    return found;
  }

  /// A line this much taller than the middle line's letters is a title.
  static const _bigLine = 1.3;

  static List<SongCandidate> _layout(List<OcrLine> lines, Set<int> rows) {
    final usable = <(int, OcrLine)>[
      for (var i = 0; i < lines.length; i++)
        if (!ImageNoise.isNoise(lines[i].text) && lines[i].text.length <= _maxTitle) (i, lines[i]),
    ];
    if (usable.length < 2) return const [];
    final heights = [for (final l in lines) l.height]..sort();
    final median = heights[heights.length ~/ 2];
    final bigLine = _times(median, _bigLine);
    final big = stableSortedBy<(int, OcrLine)>(
      // One with a title's brackets in it is a sentence that names one.
      [for (final u in usable) if (u.$2.height >= bigLine && !u.$2.text.split('').any(_titleMarks.contains)) u],
      (u) => u.$2.height,
      descending: true,
    ).take(2);
    return [
      for (final (i, title) in big)
        _withArtistBelow(lines, i, title, rows),
    ];
  }

  static SongCandidate _withArtistBelow(List<OcrLine> lines, int i, OcrLine big, Set<int> rows) {
    final floor = _f32(_f32(big.bottom.toDouble()) - _times(big.height, 0.2));
    final reach = _times(big.height, 1.2);
    final low = _times(big.height, 0.4).toInt();
    final high = _times(big.height, 0.95).toInt();
    (int, OcrLine)? below;
    for (var j = 0; j < lines.length; j++) {
      final l = lines[j];
      if (j != i &&
          !rows.contains(j) &&
          l.top >= floor &&
          l.top - big.bottom <= reach &&
          l.height >= low &&
          l.height <= high &&
          ((l.left - big.left).abs() <= big.width ~/ 2 || (l.centerX - big.centerX).abs() <= big.width ~/ 3) &&
          !ImageNoise.isNoise(l.text)) {
        below = (j, l);
        break;
      }
    }
    return SongCandidate(big.text, below?.$2.text, CandidateRule.layout, lines: [i, ?below?.$1]);
  }

  // ── Brackets ───────────────────────────────────────────────────────────────────────────────

  static final _bracketRes = [
    for (final (open, close) in _brackets)
      (
        open,
        RegExp('${RegExp.escape(open)}([^${_classEscape(open + close)}]{1,40})${RegExp.escape(close)}'),
      ),
  ];

  /// [chars] safe inside a character class.
  static String _classEscape(String chars) => chars.replaceAllMapped(RegExp(r'[\]\\^\-\[]'), (m) => '\\${m[0]}');

  static List<SongCandidate> _bracketed(String text, int line) => [
    for (final (open, re) in _bracketRes)
      for (final m in re.allMatches(text))
        // 【4K 现场】 and the like label the post, not a song.
        if (!(open == '【' && m[1]!.isNotEmpty && _looksLikeLabel(m[1]!)))
          SongCandidate(m[1]!, null, CandidateRule.bracketed, lines: [line]),
  ];

  static bool _looksLikeLabel(String text) =>
      text.codeUnits.any(isDigitUnit) || text.length <= 4 || _labelWords.any(text.contains);

  static const _labelWords = ['现场', '直播', '官方', 'MV', '转载', '高清', '合集', '推荐', '翻唱', 'Live', 'LIVE'];

  static int _lastIndexWhere(String s, bool Function(String) test) {
    for (var i = s.length - 1; i >= 0; i--) {
      if (test(s[i])) return i;
    }
    return -1;
  }

  static int _firstIndexWhere(String s, bool Function(String) test) {
    for (var i = 0; i < s.length; i++) {
      if (test(s[i])) return i;
    }
    return -1;
  }

  static List<SongCandidate> _bracketedAcross(List<OcrLine> lines) {
    final found = <SongCandidate>[];
    for (var i = 0; i < lines.length - 1; i++) {
      final a = lines[i].text;
      final b = lines[i + 1].text;
      var open = _lastIndexWhere(a, _open.contains);
      if (open < 0) {
        // A text reader takes 《 for a parenthesis at times: one that only the next line's 》 closes.
        final at = _lastIndexWhere(a, '(（'.contains);
        final next = _firstIndexWhere(b, '《「『(（》」』)）'.contains);
        if (at >= 0 && a.indexOf(RegExp('[)）]'), at) < 0 && next >= 0 && '》」』'.contains(b[next])) open = at;
      }
      if (open < 0 || _firstIndexWhere(a, _close.contains) > open) continue;
      final close = _firstIndexWhere(b, _close.contains);
      if (close < 0) continue;
      final before = a.substring(open + 1).trimRight();
      final after = b.substring(0, close).trimLeft();
      final title = before + (SongNamePrompt.spaced(before, after) ? ' ' : '') + after;
      final particle = a.substring(0, open).trimRight();
      final artist = particle.endsWith('的') || particle.endsWith('の') || particle.endsWith('의')
          ? artistBefore(particle.substring(0, particle.length - 1), withParticle: true)
          : artistBefore(particle, withParticle: false);
      found.add(
        SongCandidate(
          title,
          artist,
          artist != null ? CandidateRule.possessive : CandidateRule.bracketed,
          lines: [i, i + 1],
        ),
      );
    }
    return found;
  }

  // ── "A - B", "title by artist" ─────────────────────────────────────────────────────────────────

  /// Han, kana and Hangul, as a regex class's insides: the scripts whose lines go without spaces in OCR.
  static const _cjk =
      r'\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF\u3041-\u309F\u30A1-\u30FA\u30FC-\u30FF\uFF66-\uFF9F'
      r'\u1100-\u11FF\u3130-\u318F\uAC00-\uD7AF';

  /// "A - B": a dash with a space on at least one side ("晴天 -周杰伦"); a wide or long dash needs none, nor does a
  /// hyphen between Han, kana or Hangul ("夜曲黄昏-周杰伦"); a slash with a space on at least one side; a bar. A hyphen
  /// inside a Latin word never splits it (Jay-Z, K-pop).
  static final _dashRe = ktRegExp(
    '^(.{1,40}?)\\s*(?:\\s[-－–—―]|[-－–—―]\\s|[－–—―]|(?<=[$_cjk])-(?=[$_cjk])|\\s/|/\\s|[|｜])\\s*(.{1,40})\$',
  );
  static final _byRe = RegExp(r'^(.{1,40}?)\s+by\s+(.{1,40})$', caseSensitive: false);

  static SongCandidate? _dash(String text, int line) {
    final m = _dashRe.firstMatch(text.trim());
    if (m == null) return null;
    final a = m[1]!, b = m[2]!;
    if (ImageNoise.isNoise(a) || ImageNoise.isNoise(b)) return null;
    // Mostly "title - artist" in players and share cards: the finder tries the other way round too.
    return SongCandidate(a, b, CandidateRule.dash, lines: [line], swappable: true);
  }

  /// The candidate, and whether its title was in quotes ("…“Winter” by Iris Kade").
  static (SongCandidate, bool)? _by(String text, int line) {
    final m = _byRe.firstMatch(text.trim());
    if (m == null) return null;
    final before = m[1]!, artist = m[2]!;
    final quoted = _quotedAtEnd(before);
    final title = quoted ?? before;
    if (ImageNoise.isNoise(title) || ImageNoise.isNoise(artist)) return null;
    return (SongCandidate(title, artist, CandidateRule.by, lines: [line]), quoted != null);
  }

  /// What the last quotes or brackets hold when they close the text ("Also try “Winter”" → "Winter"), else null.
  static String? _quotedAtEnd(String text) {
    final t = text.trimRight();
    for (final (open, close) in _brackets) {
      if (!t.endsWith(close)) continue;
      final from = t.length - close.length - 1;
      if (from < 0) continue;
      final start = t.lastIndexOf(open, from);
      if (start < 0) continue;
      final inner = t.substring(start + open.length, t.length - close.length);
      final clean =
          inner.trim().isNotEmpty &&
          !_open.split('').any(inner.contains) &&
          !_close.split('').any(inner.contains);
      if (clean) return inner;
    }
    return null;
  }

  static const _maxTitle = 40;

  /// Trimmed of the marks around it; null when what is left is noise or junk (a keyboard's keys).
  static SongCandidate? _cleaned(SongCandidate c) {
    final t = _trimMarks(c.title.trim());
    final rawArtist = c.artist == null ? null : _withoutSentenceEnd(_trimMarks(c.artist!.trim()));
    final a =
        rawArtist != null && rawArtist.isNotEmpty && !ImageNoise.isNoise(rawArtist) && !ImageNoise.isJunk(rawArtist)
        ? rawArtist
        : null;
    // A single character is a title only when it was put in brackets (《糸》).
    final bracketed = c.rule == CandidateRule.bracketed || c.rule == CandidateRule.possessive;
    if (t.isEmpty ||
        t.length > _maxTitle ||
        (ImageNoise.isNoise(t) && !(bracketed && ImageNoise.isSingleSyllable(t)))) {
      return null;
    }
    if (c.rule != CandidateRule.labeled && ImageNoise.isJunk(t)) return null;
    return SongCandidate(t, a, c.rule, lines: c.lines, swappable: c.swappable, album: c.album);
  }

  /// An artist at the end of a sentence loses the sentence's last mark ("by
  /// Iris Kade." → "Iris Kade"), but initials keep their dot ("M.I.A.").
  static String _withoutSentenceEnd(String artist) {
    var a = artist;
    while (a.isNotEmpty && _sentenceEnd.contains(a[a.length - 1])) {
      final initials =
          a[a.length - 1] == '.' && a.length >= 3 && a[a.length - 3] == '.' && isLetterUnit(a.codeUnitAt(a.length - 2));
      if (initials) break;
      a = a.substring(0, a.length - 1).trimRight();
    }
    return a;
  }

  static const _sentenceEnd = '.。,，!！?？;；…～~';

  static const _trimSet = ' 　《》「」『』“”"〈〉＂，,。、：:·・';

  /// Kotlin's `trim(*chars)`: those characters off both ends.
  static String _trimMarks(String s) {
    var start = 0;
    var end = s.length;
    while (start < end && _trimSet.contains(s[start])) {
      start++;
    }
    while (end > start && _trimSet.contains(s[end - 1])) {
      end--;
    }
    return s.substring(start, end);
  }
}

/// UI words and numbers that are never a song: likes, reposts, times, counts, single characters.
abstract final class ImageNoise {
  static final _numberish = RegExp(r'^[\d\s.,:：/\-+%·万千百亿wWkKmM]+$');
  static final _time = RegExp(r'^\d{1,2}[:：]\d{2}(?:[:：]\d{2})?$');
  static final _counted = RegExp(
    r'^(?:赞|评论|转发|收藏|分享|回复|播放|喜欢|点赞|弹幕|关注|粉丝|좋아요|댓글|공유|조회수|재생|Likes?|Comments?|Shares?|Plays?)?\s*[\d.,]+\s*[万千만천wWkK]?\s*(?:赞|评论|转发|收藏|分享|回复|播放|次播放|人喜欢|条评论|万|千|회|개|likes?|comments?|shares?|plays?|views?)?$',
    caseSensitive: false,
  );

  /// What apps put around a post or a player: never a song's name.
  static const uiWords = <String>{
    '赞', '评论', '转发', '收藏', '关注', '已关注', '分享', '回复', '点赞', '喜欢', '播放', '暂停', '下载', '更多', '歌词', //
    '评论区', '私信', '首页', '发现', '我的', '消息', '搜索', '返回', '完成', '取消', '全部', '热门', '最新', '推荐', //
    '微博正文', '正文', '动态', '粉丝', '置顶', '展开', '收起', '查看更多', '打开', '链接', '网页链接', '相关推荐', //
    '单曲循环', '列表循环', '随机播放', '下一首', '上一首', '播放列表', '立即播放', '加入歌单', '音质', '会员', //
    '좋아요', '댓글', '공유', '팔로우', '팔로잉', '구독', '재생', '일시정지', '다음 곡', '이전 곡', '더보기', '가사', '답글', '저장', //
    '다운로드', '검색', '홈', '보관함', '재생목록', //
    'いいね', 'フォロー', 'リポスト', '返信', 'シェア', 'コメント', '再生', 'ダウンロード', '歌詞', 'もっと見る', //
    'like', 'likes', 'share', 'comment', 'comments', 'follow', 'following', 'repost', 'reply', 'play', 'more', 'lyrics', //
    'pause', 'next', 'previous', 'shuffle', 'repeat', 'queue', 'download', 'home', 'search', 'library', 'now playing', //
  };

  static bool isNoise(String text) {
    final t = text.trim();
    if (t.length < 2) return true;
    if (_numberish.hasMatch(t) || _time.hasMatch(t) || _counted.hasMatch(t)) return true;
    if (uiWords.contains(fold(t))) return true;
    final lower = t.toLowerCase();
    if (lower.startsWith('http') || lower.startsWith('www.')) return true;
    // Nothing but marks and digits.
    if (!anyLetter(t)) return true;
    return false;
  }

  // ── Junk: what a photo of a keyboard, a code or a smudge reads as ────────────────────────────

  /// A keyboard's rows (QWERTY, AZERTY, QWERTZ): three or more keys in a row are never a song.
  static const _keyRows = [
    'qwertyuiop', 'asdfghjkl', 'zxcvbnm', 'azertyuiop', 'qsdfghjklm', 'wxcvbn', 'qwertzuiop', 'yxcvbnm', //
  ];
  static final _vowel = RegExp('[aeiouyàáâãäåèéêëìíîïòóôõöùúûüý]');
  static final _oddQ = RegExp('q[bcdfghjklmnpqrstvwxz]');

  static bool _isLatin(int c) =>
      (c >= 0x61 && c <= 0x7A) || (c >= 0x41 && c <= 0x5A) || (c >= 0x00C0 && c <= 0x024F);

  /// Latin letters no song is called: three or more keys of a keyboard's row
  /// ("asdf"), single letters spaced out ("q w e"), a lowercase word with no
  /// vowel ("hjkl"), or a q before a consonant ("qhe"). Words in capitals keep
  /// their letters (MGMT, BTS). Only Latin text is judged.
  static bool isJunk(String text) {
    final t = text.trim();
    if (t.isEmpty || t.codeUnits.any((c) => isLetterUnit(c) && !_isLatin(c))) return false;
    final words = t.split(_spaces);
    final letters = String.fromCharCodes(t.codeUnits.where(isLetterUnit)).toLowerCase();
    if (letters.isEmpty) return false;
    if (words.length >= 3 && words.every((w) => w.length == 1)) return true;
    if (letters.length >= 3 &&
        letters.length == t.replaceAll(_spaces, '').length &&
        _keyRows.any((row) => row.contains(letters))) {
      return true;
    }
    if (words.length != 1) return false;
    final word = words.single;
    if (word.length < 2 || !word.codeUnits.every(isLetterUnit)) return false;
    final lower = word.toLowerCase();
    if (word.toUpperCase() == word && word != lower) return false;
    return _oddQ.hasMatch(lower) || lower.length >= 3 && !_vowel.hasMatch(lower);
  }

  /// Whether [candidate] was read by a rule that guesses: big letters with
  /// nothing named under them, or a single Latin word with no artist, from
  /// anything but a label or a language model. Such a name shows only once a
  /// search finds it ([ImageSongJudge.keeps]).
  static bool isWeak(SongCandidate candidate) {
    if (candidate.doubtful) return true;
    // Hangul a recognizer made up out of other letters ("1커 - 몸☆1"): only a search can vouch for it.
    if (isGarbledHangul(candidate.title) || candidate.artist != null && isGarbledHangul(candidate.artist!)) return true;
    if (candidate.rule == CandidateRule.labeled || candidate.rule == CandidateRule.model) return false;
    if (candidate.artist != null) return false;
    if (candidate.rule == CandidateRule.layout) return true;
    final t = candidate.title.trim();
    return t.isNotEmpty &&
        t.codeUnits.every((c) => isLetterUnit(c) && _isLatin(c) || isDigitUnit(c) || c == 0x27 || c == 0x2019 || c == 0x2D);
  }

  /// Numbers Korean writes right after its digits ("3월", "2002년", "1위"): a digit before them is no smudge.
  static const _koreanCounters = '년월일시분초위번개명살집회부장곡화층호차주편';

  /// Marks that sit in real names beside Hangul ("봄날 (Spring Day)", "Love, Me!").
  static const _nameMarks = "'’-.,!?&~·:()[]";

  /// Hangul glued to digits or symbols in one word, as a Korean recognizer
  /// writes Chinese or Japanese it can't read ("1커", "몸☆1").
  static bool isGarbledHangul(String text) => text.trim().split(_spaces).any((word) {
    final first = word.split('').indexWhere(OcrMerge.hasHangul);
    if (first < 0) return false;
    final symbol = word.split('').any((c) => !isLetterOrDigitUnit(c.codeUnitAt(0)) && !_nameMarks.contains(c));
    final digitAfter = word.codeUnits.skip(first + 1).any(isDigitUnit);
    final digitBefore = first > 0 && isDigitUnit(word.codeUnitAt(first - 1)) && !_koreanCounters.contains(word[first]);
    return symbol || digitAfter || digitBefore;
  });

  static bool isSingleHan(String text) => text.length == 1 && scriptOf(text.codeUnitAt(0)) == TextScript.han;

  /// One Chinese character or one Hangul syllable: a whole title when it is bracketed (《糸》, ‘봄’).
  static bool isSingleSyllable(String text) =>
      isSingleHan(text) || (text.length == 1 && scriptOf(text.codeUnitAt(0)) == TextScript.hangul);

  static final _spaces = RegExp(r'\s+');

  /// Case, width and spaces folded: the same name however it was typed or read.
  static String fold(String text) => nfkcLite(text).toLowerCase().replaceAll(_spaces, ' ').trim();

  /// [fold]'s letters and digits alone: marks and spaces aside.
  static String letters(String text) => String.fromCharCodes(fold(text).codeUnits.where(isLetterOrDigitUnit));
}
