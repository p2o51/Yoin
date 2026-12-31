/// What an answer of an AI, Google Lens or a page wraps a song list in
/// (YOI-226): Markdown, tables, labelled fields ("Title: … / Artist: …"),
/// full-width and circled numbers, the sentences before and after the list.
/// Taken off or recognized here, for [TextSongListParser]. The Dart port of
/// :shared's YoinAnswerText (shared/src/commonMain/kotlin/com/gpo/yoin/shared/openin/YoinAnswerText.kt).
library;

import '../openin/kotlin_text.dart';

/// A line as the parser reads it: its [text], whether it stood as a Markdown
/// heading, and what stood in bold at its start with what follows it.
final class PlainLine {
  const PlainLine(this.text, {required this.heading, required this.bold});

  final String text;
  final bool heading;
  final (String, String)? bold;
}

enum AnswerField { title, artist, listName, other }

/// Which of a table's columns holds the title and which the artist; [named]: its header says so.
final class AnswerColumns {
  const AnswerColumns(this.title, this.artist, {required this.named});

  final int title;
  final int? artist;
  final bool named;
}

abstract final class AnswerText {
  static const _cjk = r'\u3040-\u30ff\u3400-\u9fff';

  // ── one line ──────────────────────────────────────────────────────────────

  static final _imageRe = ktRegExp(r'!\[[^\]]*]\([^)\s]*\)');
  static final _linkRe = ktRegExp(r'\[([^\]]+)]\((?:https?|spotify):[^)\s]*\)');
  static final _boldRe = ktRegExp(r'\*\*(.+?)\*\*');
  static final _underBoldRe = ktRegExp(r'(^|\s)__(\S.*?)__(?=\s|$)');
  static final _italicRe = ktRegExp(r'(^|[\s(（「『/／|:：–—-])\*([^\s*](?:[^*]*[^\s*])?)\*(?=[\s)）」』,，.。/／|:：–—-]|$)');
  static final _underItalicRe = ktRegExp(r'(^|[\s(（「『/／|:：–—-])_([^\s_](?:[^_]*[^\s_])?)_(?=[\s)）」』,，.。/／|:：–—-]|$)');
  static final _codeRe = ktRegExp(r'`([^`]+)`');
  static final _strikeRe = ktRegExp(r'~~(.+?)~~');
  static final _escapeRe = ktRegExp(r'\\([\\`*_{}\[\]()#+.!|~>-])');
  static final _quoteLeadRe = ktRegExp(r'^(?:>\s*)+');
  static final _headingRe = ktRegExp(r'^#{1,6}\s+(\S.*)$');
  static final _citeRe = ktRegExp(r'(?:\s*\[\d{1,2}(?:\s*,\s*\d{1,2})*])+$');
  static final _wideDigitsRe = ktRegExp(r'^(\D{0,3})([０-９]{1,3})');
  static final _circledRe = ktRegExp(r'^([\u2460-\u2473\u3251-\u325f\u2776-\u277f])\s*');
  static final _wideAfterRe = ktRegExp(r'^(\d{1,3})\u3000+');
  static final _lateDotRe = ktRegExp(r'^(\d{1,3})\s+[.．、]\s*(?=\S)');
  static final _rankRe = ktRegExp(r'^第?\s*(\d{1,3})\s*(?:曲目|位|首)(?:\s*[:：.．、）)–—-]\s*|\s+)(\S.*)$');
  static final _rankQuoteRe = ktRegExp(r'^第?\s*(\d{1,3})\s*(?:曲目|位|首)([「『《].*)$');
  static final _ordinalRe = ktRegExp(r'(?i)^(?:no\.?|track|song|曲)\s*(\d{1,3})\s*[:：.．)）–—-]\s*(\S.*)$');

  /// [raw] without its Markdown, its number in plain digits. A line with none of that comes back as it was (trimmed).
  static PlainLine plain(String raw) {
    var s = ktTrim(raw).replaceFirst(_quoteLeadRe, '');
    var heading = false;
    final h = _headingRe.firstMatch(s);
    if (h != null) {
      heading = true;
      s = ktTrimEnd(h[1]!, '# ');
    }
    s = s.replaceAll(_imageRe, ' ').replaceAllMapped(_linkRe, (m) => m[1]!);
    final bold = _boldLead(s);
    return PlainLine(_number(ktTrim(_unmarked(s))), heading: heading, bold: bold);
  }

  static String _unmarked(String text) => text
      .replaceAllMapped(_boldRe, (m) => m[1]!)
      .replaceAllMapped(_underBoldRe, (m) => m[1]! + m[2]!)
      .replaceAllMapped(_italicRe, (m) => m[1]! + m[2]!)
      .replaceAllMapped(_underItalicRe, (m) => m[1]! + m[2]!)
      .replaceAllMapped(_codeRe, (m) => m[1]!)
      .replaceAllMapped(_strikeRe, (m) => m[1]!)
      .replaceAllMapped(_escapeRe, (m) => m[1]!)
      .replaceAll(_citeRe, '');

  static final _boldLeadRe = ktRegExp(r'^(?:\*\s+)?[^\p{L}*]{0,8}\*\*([^*]+)\*\*\s*(\S.*)$');

  /// "**Title** Artist", "**Title** (Artist)", "**Title**: Artist": what stands in bold and what follows it.
  static (String, String)? _boldLead(String s) {
    final m = _boldLeadRe.firstMatch(s);
    if (m == null) return null;
    final title = ktTrim(m[1]!);
    if (title.endsWith(':') || title.endsWith('：')) return null;
    var rest = ktTrim(_unmarked(m[2]!));
    if (rest.contains('**')) return null;
    final inParens = (rest.startsWith('(') && rest.endsWith(')')) || (rest.startsWith('（') && rest.endsWith('）'));
    if (inParens) rest = ktTrim(rest.substring(1, rest.length - 1));
    return title.isEmpty || rest.isEmpty ? null : (title, rest);
  }

  /// "１．", "①", "第1位:", "1曲目 " as "1. ".
  static String _number(String text) {
    var s = text;
    final round = _circledRe.firstMatch(s);
    if (round != null) return '${_circled(round[1]!.codeUnitAt(0))}. ${s.substring(round.end)}';
    final wide = _wideDigitsRe.firstMatch(s);
    if (wide != null) {
      final digits = String.fromCharCodes([for (final c in wide[2]!.codeUnits) 0x30 + (c - 0xFF10)]);
      final rest = s.substring(wide.end);
      s = wide[1]! + digits + (rest.startsWith('．') ? '.${rest.substring(1)}' : rest);
    }
    s = s.replaceFirstMapped(_wideAfterRe, (m) => '${m[1]}. ');
    s = s.replaceFirstMapped(_lateDotRe, (m) => '${m[1]}. ');
    final m = _rankRe.firstMatch(s) ?? _rankQuoteRe.firstMatch(s) ?? _ordinalRe.firstMatch(s);
    return m == null ? s : '${m[1]}. ${m[2]}';
  }

  static int _circled(int c) => c >= 0x2460 && c <= 0x2473
      ? c - 0x2460 + 1
      : c >= 0x3251 && c <= 0x325F
      ? c - 0x3251 + 21
      : (c - 0x2776) % 10 + 1;

  // ── lines about the list ──────────────────────────────────────────────────

  /// What an AI answer says around a list: whole lines of the page it was copied from.
  static final _residueRe = ktRegExp(
    r'(?i)^(?:ai overview|ai mode|ai による概要|aiによる概要|ai モード|aiモード|ai 概览|ai 模式|show more|show all|see more|learn more|'
    r'もっと見る|さらに表示|すべて表示|詳細|展开|展开全部|显示更多|查看更多|copy|copy code|コピー|コピーする|复制|复制代码|sources?|'
    r'情報源|出典|来源|google lens|google レンズ|gemini|chatgpt|share|共有|visual matches|search results|検索結果)$',
  );

  static final _strongRe = ktRegExp(
    r"(?i)^(?:here (?:is|are)|here['’]s|sure\b|certainly\b|of course\b|okay,|ok,|absolutely\b|i (?:found|can|have|could|was)\b|"
    r"i['’](?:ve|ll|m)\b|let me know\b|would you\b|do you want\b|the (?:image|picture|photo|screenshot|list|text|handwritten|following)\b|"
    r'this (?:is a|is the|list|image|picture|photo|screenshot|appears|looks|shows)\b|these (?:are|songs|tracks)\b|below (?:is|are)\b|'
    r'(?:text|songs?|tracks?|titles?) (?:read|extracted|from|found|recognized|in) |the text\b|transcri(?:bed|ption)\b|based on\b|'
    r"if you (?:want|need|would|['’]d|like)\b|please\b|feel free\b|hope (?:this|that)\b|note(?: that)?\b[:,]?|you can\b|some (?:of the )?titles\b)"
    r'|以下の|以下は|以下に|次の通り|次のとおり|通りです|とおりです|読み取|書き起こ|抽出し|抽出さ|画像(?:の|から|に|は)|リストです|曲です。|'
    r'いかがで|でしょうか|ましょうか|お気軽|必要であれば|ご希望|ご覧|'
    r'以下是|以下为|如下|识别(?:到|出|结果|为)|提取(?:到|出|的)|图(?:中|片)(?:的|里|中|显示|是)|是否需要|要不要我|'
    r'请告诉|整理(?:好|出|成|如下|为)|手写的|这(?:张|份)(?:图|歌单|清单)',
  );

  /// Words a title has as well: a sentence only when the line is long or ends as one.
  static final _weakRe = ktRegExp('ください|如果你|如果您|需要我|帮你|帮您|为你|为您|我可以|这是一');
  static final _sentenceEndRe = ktRegExp(r'(?:[.!?。！？]|です|ます|ました|ません)[)）」』"”]?$');
  static final _politeRe = ktRegExp(r'(?:です|ます|ました|ません|でした|ですね|ますね|ください|吗|哦|呢|啦)[。！!？?～~]*$');
  static final _cjkRe = ktRegExp('[$_cjk]');
  static final _spaceRe = ktRegExp(r'\s+');

  static bool isResidue(String s) => ktMatches(_residueRe, s);

  /// Whether [s] says something about the list instead of naming a song.
  /// [marked] (numbered, bulleted) and [pair] (it has a title and an artist)
  /// lines are songs unless they are plainly a sentence.
  static bool isTalk(String s, {required bool marked, required bool pair}) {
    if (isResidue(s)) return !marked;
    final said = _strongRe.hasMatch(s);
    final ends = _sentenceEndRe.hasMatch(s);
    if (_cjkRe.hasMatch(s)) {
      final hinted = _weakRe.hasMatch(s) && (s.length >= 12 || ends);
      final polite = _politeRe.hasMatch(s);
      if (marked) return said && s.length >= 12 && (polite || ends);
      if (pair) return said && s.length >= 15 && (polite || ends || s.length >= 40);
      return (said && s.length >= 6) ||
          hinted ||
          (polite && s.length >= 12) ||
          (s.endsWith('。') && s.length >= 8) ||
          s.length > 60;
    }
    final count = s.split(_spaceRe).where(ktHasLetterOrDigit).length;
    if (marked || pair) return said && ends && count >= 7;
    return (said && (count >= 4 || ends)) || (ends && count >= (s.endsWith('?') ? 9 : 6)) || count >= 14;
  }

  // ── labelled fields ───────────────────────────────────────────────────────

  static const _titleWords =
      '曲名|楽曲名|楽曲|タイトル|歌名|歌曲名|歌曲名称|歌曲|标题|曲目|song title|track title|song name|song|title|track|name';
  static const _artistWords =
      'アーティスト名|アーティスト|歌手名|歌手|艺术家|艺人|演唱者|演唱|原唱|歌唱|バンド|artists?|artist name|singers?|bands?|performers?|performed by';
  static const _listWords = '歌单名|歌单|歌单名称|プレイリスト名|プレイリスト|セットリスト|playlist name|playlist|setlist';
  static const _otherWords =
      '专辑|所属专辑|アルバム名|アルバム|収録アルバム|収録|album|发行时间|发行年份|发行|年份|年代|リリース日|リリース年|リリース|発売日|発売|released?|release date|year|'
      '作词|作詞|作曲|编曲|編曲|lyrics|composer|composed by|written by|producers?|ジャンル|流派|风格|genres?|时长|再生時間|duration|length|'
      '备注|備考|说明|説明|理由|特徴|メモ|notes?|description|why|about|链接|リンク|links?|url|语言|言語|language';
  static final _fieldRe = ktRegExp('(?i)^($_titleWords|$_artistWords|$_listWords|$_otherWords)\\s*[:：]\\s*(.*)\$');
  static final _titleWordRe = ktRegExp('(?i)^(?:$_titleWords)\$');
  static final _artistWordRe = ktRegExp('(?i)^(?:$_artistWords)\$');
  static final _listWordRe = ktRegExp('(?i)^(?:$_listWords)\$');
  static final _fieldGapRe = ktRegExp(
    '(?i)\\s*(?:[,，、;；|｜/／·]|\\s[–—-]\\s|\\s)\\s*(?=(?:$_titleWords|$_artistWords|$_otherWords)\\s*[:：])',
  );

  static AnswerField? fieldOf(String word) {
    final w = ktTrim(word);
    if (ktMatches(_titleWordRe, w)) return AnswerField.title;
    if (ktMatches(_artistWordRe, w)) return AnswerField.artist;
    if (ktMatches(_listWordRe, w)) return AnswerField.listName;
    return null;
  }

  /// "Title: X, Artist: Y" as its fields in order; empty when [s] doesn't start with a label.
  static List<(AnswerField, String)> fields(String s) {
    if (!_fieldRe.hasMatch(s)) return const [];
    final all = <(AnswerField, String)>[];
    for (final part in s.split(_fieldGapRe)) {
      final m = _fieldRe.firstMatch(ktTrim(part));
      if (m != null) all.add((fieldOf(m[1]!) ?? AnswerField.other, ktTrim(m[2]!)));
    }
    return all.any((f) => f.$2.isNotEmpty) ? all : const [];
  }

  static final _orderRe = ktRegExp(
    '(?i)(?:^|[^\\p{L}])(?:($_titleWords)\\s*(?:[/／|｜・,，、–—-]|\\s)\\s*($_artistWords)|'
    '($_artistWords)\\s*(?:[/／|｜・,，、–—-]|\\s)\\s*($_titleWords))(?:\$|[^\\p{L}])',
  );

  /// "曲名 / アーティスト", "(Artist - Title)": a line that names the order of
  /// the two parts. True: the title first; null when the line is something else.
  static bool? titleFirst(String s) {
    final m = _orderRe.firstMatch(s);
    if (m == null) return null;
    final rest = ktLettersOrDigits(s.substring(0, m.start) + s.substring(m.end));
    if (rest > 12 && !_strongRe.hasMatch(s)) return null;
    return (m[1] ?? '').isNotEmpty;
  }

  // ── tables ────────────────────────────────────────────────────────────────

  static final _ruleRe = ktRegExp(r'^\|?\s*:?-{2,}:?\s*(?:\|\s*:?-{2,}:?\s*)*\|?$');

  static bool isTableRule(String s) => s.contains('|') && ktMatches(_ruleRe, s);

  /// The cells of a table's row ("| a | b |", or tabs between them); null when [raw] is none.
  static List<String>? cells(String raw) {
    final s = ktTrim(raw);
    if (s.length > 2 && s.startsWith('|') && s.endsWith('|')) {
      return [for (final c in s.substring(1, s.length - 1).split('|')) plain(c).text];
    }
    if (ktTrimChars(raw, '\n').contains('\t')) return [for (final c in s.split('\t')) plain(c).text];
    return null;
  }

  /// "a | b" inside a table whose outer bars were left out.
  static List<String>? openCells(String raw) {
    final s = ktTrim(raw);
    return s.contains('|') ? [for (final c in ktTrimChars(s, '|').split('|')) plain(c).text] : null;
  }

  static final _onlyNumberRe = ktRegExp(r'^[#\d\s.:：()-]*$');

  static AnswerColumns? columns(List<String> header, List<List<String>> rows) {
    final roles = [for (final h in header) fieldOf(h)];
    final title = roles.indexOf(AnswerField.title);
    final artist = roles.indexOf(AnswerField.artist);
    final worded = [
      for (var i = 0; i < header.length; i++)
        if (rows.any((r) => i < r.length && r[i].isNotEmpty && !ktMatches(_onlyNumberRe, r[i]))) i,
    ];
    if (title >= 0 || artist >= 0) {
      final named = title >= 0 ? title : worded.where((i) => i != artist).firstOrNull;
      return named == null ? null : AnswerColumns(named, artist >= 0 ? artist : null, named: true);
    }
    if (worded.isEmpty) return null;
    return AnswerColumns(worded.first, worded.elementAtOrNull(1), named: false);
  }

  // ── a list on one line ────────────────────────────────────────────────────

  static final _inlineNumberRe = ktRegExp(r'(^|\s)(\d{1,3})(?:[.．、)）]\s*|:\s+)(?=\D)');

  /// "1. A 2. B 3. C" on one line, cut before every number that counts on; one part when it isn't that.
  static List<String> numbered(String raw) {
    final cuts = <int>[];
    var next = -1;
    for (final m in _inlineNumberRe.allMatches(raw)) {
      final n = int.parse(m[2]!);
      if (cuts.isEmpty) {
        if (n != 1 && ktHasLetterOrDigit(raw.substring(0, m.start))) continue;
        cuts.add(m.start);
        next = n + 1;
      } else if (n == next) {
        cuts.add(m.start);
        next++;
      }
    }
    if (cuts.length < 3 && !(cuts.length == 2 && next == 3)) return [raw];
    return [
      if (cuts.first > 0) raw.substring(0, cuts.first),
      for (final (i, from) in cuts.indexed) raw.substring(from, i + 1 < cuts.length ? cuts[i + 1] : raw.length),
    ].map(ktTrim).where((p) => p.isNotEmpty).toList();
  }
}
