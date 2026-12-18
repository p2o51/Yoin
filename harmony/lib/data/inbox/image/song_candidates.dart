/// Names of songs in the text read off a screenshot (YOI-97): what to look for
/// in the listener's accounts. Only candidates: nothing here is shown until a
/// search finds it ([ImageSongJudge]). A faithful port of `:shared`
/// com.gpo.yoin.shared.inbox.image.SongCandidates.kt (Android's rules, which
/// the desktop shares), so HarmonyOS picks the same names out of the same text.
library;


import 'package:flutter/foundation.dart';

import '../../lyrics/lyric_candidate_matcher.dart' show nfkcLite;
import 'image_text.dart';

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
  });

  final String title;
  final String? artist;
  final CandidateRule rule;
  final List<int> lines;
  final bool swappable;

  /// The album, when the text names one (only a model reads it out).
  final String? album;

  /// The same candidate however it was written: folded title.
  String get key => ImageNoise.fold(title);

  SongCandidate copyWith({String? title, String? artist, bool clearArtist = false}) => SongCandidate(
    title ?? this.title,
    clearArtist ? null : (artist ?? this.artist),
    rule,
    lines: lines,
    swappable: swappable,
    album: album,
  );

  @override
  bool operator ==(Object other) =>
      other is SongCandidate &&
      other.title == title &&
      other.artist == artist &&
      other.rule == rule &&
      listEquals(other.lines, lines) &&
      other.swappable == swappable &&
      other.album == album;

  @override
  int get hashCode => Object.hash(title, artist, rule, Object.hashAll(lines), swappable, album);

  @override
  String toString() => 'SongCandidate($title, $artist, ${rule.name})';
}

/// Picks the candidates out of what was read, on the device.
abstract interface class SongCandidateExtractor {
  List<SongCandidate> extract(OcrText text);
}

/// Several extractors in turn, each title once (the first extractor's reading of it), at most [limit].
final class CombinedExtractor implements SongCandidateExtractor {
  const CombinedExtractor(this._extractors, {this.limit = maxCandidates});

  final List<SongCandidateExtractor> _extractors;
  final int limit;

  /// No more than this many names from one picture go to search (Rebecca: 3–5).
  static const maxCandidates = 5;

  @override
  List<SongCandidate> extract(OcrText text) =>
      distinctByKey([for (final e in _extractors) ...e.extract(text)]).take(limit).toList();
}

/// [candidates] with each [SongCandidate.key] once, the first kept (Kotlin's distinctBy).
List<SongCandidate> distinctByKey(Iterable<SongCandidate> candidates) {
  final seen = <String>{};
  return [
    for (final c in candidates)
      if (seen.add(c.key)) c,
  ];
}

/// Kotlin Float arithmetic: [x] rounded to 32 bits (the rules' layout sums were written in Float).
double _f32(double x) => (Float32List(1)..[0] = x)[0];

double _times(int a, double b) => _f32(_f32(a.toDouble()) * _f32(b));

/// The rules, in [CandidateRule]'s order: labelled lines, possessives, the layout, brackets, dashes, "by".
final class RuleSongExtractor implements SongCandidateExtractor {
  const RuleSongExtractor();

  static const instance = RuleSongExtractor();

  @override
  List<SongCandidate> extract(OcrText text) {
    final lines = text.lines;
    final found = <SongCandidate>[];
    found.addAll(_labeled(lines));
    // "Also try “Winter” by Iris Kade.": the quotes say which words are the title and "by" says who sang it, so
    // it goes before the looser rules (which would take "try" for the artist).
    final byLines = <(SongCandidate, bool)>[
      for (var i = 0; i < lines.length; i++) ?_by(lines[i].text, i),
    ];
    found.addAll([for (final b in byLines) if (b.$2) b.$1]);
    for (var i = 0; i < lines.length; i++) {
      found.addAll(_possessive(lines[i].text, i));
    }
    found.addAll(_layout(lines));
    for (var i = 0; i < lines.length; i++) {
      found.addAll(_bracketed(lines[i].text, i));
    }
    for (var i = 0; i < lines.length; i++) {
      final d = _dash(lines[i].text, i);
      if (d != null) found.add(d);
    }
    found.addAll([for (final b in byLines) if (!b.$2) b.$1]);
    // A title split over two lines inside one bracket ("《さよーならまた\nいつか！》"): read across the break.
    found.addAll(_bracketedAcross(lines));
    return distinctByKey([for (final c in found) ?_cleaned(c)]).take(CombinedExtractor.maxCandidates).toList();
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
    '听到', '听了', '听', '到', '是', '了', '在', '放', '播', '唱', '推荐', '安利', '还有', '和', '跟', '与', '及', //
    '說', '说', '给', '把', '首', '被', '起', 'で', 'は', 'が', 'も', 'と', 'を', 'に', //
  ];

  static List<SongCandidate> _possessive(String text, int line) => [
    for (final m in _possessiveRe.allMatches(text))
      if (artistBefore(m[1]!, withParticle: (m[2] ?? '').isNotEmpty) case final artist?)
        SongCandidate(m[3]!, artist, CandidateRule.possessive, lines: [line]),
  ];

  static final _latinTail = RegExp(r"[A-Za-z0-9][A-Za-z0-9 .&'$!_-]*$");
  static final _katakanaTail = RegExp(r'[゠-ヿ]+$');
  static final _hangulTail = RegExp(r'[가-힣]+$');
  static const _maxHanArtist = 8;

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
    if (katakana != null && katakana.length >= 2) return katakana;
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

  /// A line this much taller than the middle line's letters is a title.
  static const _bigLine = 1.3;

  static List<SongCandidate> _layout(List<OcrLine> lines) {
    final usable = <(int, OcrLine)>[
      for (var i = 0; i < lines.length; i++)
        if (!ImageNoise.isNoise(lines[i].text) && lines[i].text.length <= _maxTitle) (i, lines[i]),
    ];
    if (usable.length < 2) return const [];
    final heights = [for (final l in lines) l.height]..sort();
    final median = heights[heights.length ~/ 2];
    final bigLine = _times(median, _bigLine);
    final big = stableSortedBy<(int, OcrLine)>(
      [for (final u in usable) if (u.$2.height >= bigLine) u],
      (u) => u.$2.height,
      descending: true,
    ).take(2);
    return [
      for (final (i, title) in big)
        _withArtistBelow(lines, i, title),
    ];
  }

  static SongCandidate _withArtistBelow(List<OcrLine> lines, int i, OcrLine big) {
    final floor = _f32(_f32(big.bottom.toDouble()) - _times(big.height, 0.2));
    final reach = _times(big.height, 1.2);
    final low = _times(big.height, 0.4).toInt();
    final high = _times(big.height, 0.95).toInt();
    (int, OcrLine)? below;
    for (var j = 0; j < lines.length; j++) {
      final l = lines[j];
      if (j != i &&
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
      final open = _lastIndexWhere(a, _open.contains);
      if (open < 0 || _firstIndexWhere(a, _close.contains) > open) continue;
      final close = _firstIndexWhere(b, _close.contains);
      if (close < 0) continue;
      final title = a.substring(open + 1) + b.substring(0, close);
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

  static final _dashRe = RegExp(r'^(.{1,40}?)\s*(?:\s[-－]\s|[–—―]|\s/\s)\s*(.{1,40})$');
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

  /// Trimmed of the marks around it; null when what is left is noise.
  static SongCandidate? _cleaned(SongCandidate c) {
    final t = _trimMarks(c.title.trim());
    final rawArtist = c.artist == null ? null : _withoutSentenceEnd(_trimMarks(c.artist!.trim()));
    final a = rawArtist != null && rawArtist.isNotEmpty && !ImageNoise.isNoise(rawArtist) ? rawArtist : null;
    // A single character is a title only when it was put in brackets (《糸》).
    final bracketed = c.rule == CandidateRule.bracketed || c.rule == CandidateRule.possessive;
    if (t.isEmpty ||
        t.length > _maxTitle ||
        (ImageNoise.isNoise(t) && !(bracketed && ImageNoise.isSingleSyllable(t)))) {
      return null;
    }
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

  static bool isSingleHan(String text) => text.length == 1 && scriptOf(text.codeUnitAt(0)) == TextScript.han;

  /// One Chinese character or one Hangul syllable: a whole title when it is bracketed (《糸》, ‘봄’).
  static bool isSingleSyllable(String text) =>
      isSingleHan(text) || (text.length == 1 && scriptOf(text.codeUnitAt(0)) == TextScript.hangul);

  static final _spaces = RegExp(r'\s+');

  /// Case, width and spaces folded: the same name however it was typed or read.
  static String fold(String text) => nfkcLite(text).toLowerCase().replaceAll(_spaces, ' ').trim();
}
