import 'dart:convert';

import 'package:flutter/foundation.dart';

import '../data/lyrics/lrc_parser.dart';
import '../data/model/model.dart';

/// One line as Now Playing shows it; [startMs] is null for unsynced text.
@immutable
final class LyricRow {
  const LyricRow(this.text, {this.startMs, this.translation});

  final String text;
  final int? startMs;

  /// The line's translation (Android LyricLine.translation): the lyrics
  /// source's own, or Gemini's; null until the Translate key finds one.
  final String? translation;

  @override
  bool operator ==(Object other) =>
      other is LyricRow && other.text == text && other.startMs == startMs && other.translation == translation;

  @override
  int get hashCode => Object.hash(text, startMs, translation);
}

/// A song's lyrics, ready for the window and the full list, with the credits
/// the source wrote into them (shown in About instead; Android Lyrics.credits).
@immutable
final class LyricSheet {
  const LyricSheet(this.rows, {this.credits});

  static const empty = LyricSheet([]);

  final List<LyricRow> rows;

  /// The production credits taken out of the lines; null when there were none.
  final LyricCredits? credits;

  bool get isEmpty => rows.isEmpty;

  /// Any line has a timestamp (synced lyrics never scroll by hand in the window).
  bool get isSynced => rows.any((r) => r.startMs != null);

  @override
  bool operator ==(Object other) => other is LyricSheet && listEquals(other.rows, rows) && other.credits == credits;

  @override
  int get hashCode => Object.hash(Object.hashAll(rows), credits);
}

/// Source lyrics → rows, credits taken out and kept on the sheet
/// (SubsonicMappers toLyrics + LyricCreditsExtractor.extract): synced lines
/// sorted by start, unsynced text split on newlines into untimed rows.
LyricSheet lyricSheetOf(Lyrics? lyrics) {
  // Only a no-lyrics placeholder (「纯音乐，请欣赏」, "Instrumental", nothing but credits): no lines, the credits
  // still go to About (:shared InstrumentalLyrics, owner 2026-12-01).
  final texts = switch (lyrics) {
    null => const <String>[],
    SyncedLyrics(:final lines) => [
      for (final l in [...lines]..sort((a, b) => a.startMs.compareTo(b.startMs))) l.text,
    ],
    UnsyncedLyrics(:final text) => text.split('\n'),
  }.map((t) => t.trim()).where((t) => t.isNotEmpty).toList();
  if (InstrumentalLyrics.isPlaceholder(texts)) {
    final credits = LyricCreditsExtractor.scan(texts, minLinesLeft: 0)?.credits;
    return credits == null ? LyricSheet.empty : LyricSheet(const [], credits: credits);
  }
  switch (lyrics) {
    case null:
      return LyricSheet.empty;
    case SyncedLyrics(:final lines):
      final sorted = [...lines]..sort((a, b) => a.startMs.compareTo(b.startMs));
      final found = LyricCreditsExtractor.scan([for (final l in sorted) l.text]);
      final removed = found?.removed ?? const <int>{};
      final kept = [
        for (var i = 0; i < sorted.length; i++)
          if (!removed.contains(i)) LyricRow(sorted[i].text, startMs: sorted[i].startMs),
      ];
      if (kept.every((r) => r.text.trim().isEmpty)) {
        return found?.credits == null ? LyricSheet.empty : LyricSheet(const [], credits: found!.credits);
      }
      return LyricSheet(kept, credits: found?.credits);
    case UnsyncedLyrics(:final text):
      final all = text.split('\n');
      final textIndices = [
        for (var i = 0; i < all.length; i++)
          if (all[i].trim().isNotEmpty) i,
      ];
      final found = LyricCreditsExtractor.scan([for (final i in textIndices) all[i].trim()]);
      final removed = {for (final i in found?.removed ?? const <int>{}) textIndices[i]};
      final rows = [
        for (var i = 0; i < all.length; i++)
          if (!removed.contains(i) && all[i].trim().isNotEmpty) LyricRow(all[i].trim()),
      ];
      return LyricSheet(rows, credits: found?.credits);
  }
}

/// The active row: the last timed row with start ≤ [positionMs] (rows are
/// ascending; the scan stops at the first later start; untimed rows are
/// skipped). -1 when none has started.
int activeLyricIndex(List<LyricRow> rows, int positionMs) {
  var active = -1;
  for (var i = 0; i < rows.length; i++) {
    final start = rows[i].startMs;
    if (start == null) continue;
    if (start > positionMs) break;
    active = i;
  }
  return active;
}

/// HarmonyOS `AVMetadata.lyric` / `singleLyricText` UTF-8 size cap (40 KiB).
const int harmonyMaxSystemLyricBytes = 40960;

/// Formats [sheet]'s timed rows as standard LRC (`[mm:ss.xx]text\r\n`) within
/// [maxBytes] UTF-8 bytes for HarmonyOS AVSession (`AVMetadata.lyric`). Returns
/// null when [sheet] has no timed rows or even the first timed row overflows.
String? formatSystemLrc(LyricSheet sheet, {int maxBytes = harmonyMaxSystemLyricBytes}) {
  if (maxBytes <= 0 || sheet.isEmpty) return null;
  final out = StringBuffer();
  var usedBytes = 0;
  var count = 0;
  for (final row in sheet.rows) {
    final start = row.startMs;
    if (start == null) continue;
    final text = row.text.trim().replaceAll(RegExp(r'[\r\n]+'), ' ');
    if (text.isEmpty) continue;
    final line = '${LrcParser.timestamp(start)}$text';
    final prefix = count > 0 ? '\r\n' : '';
    final chunkBytes = utf8.encode('$prefix$line').length;
    if (usedBytes + chunkBytes > maxBytes) break;
    out.write(prefix);
    out.write(line);
    usedBytes += chunkBytes;
    count++;
  }
  return count == 0 ? null : out.toString();
}

/// What [LyricCreditsExtractor.scan] took: the positions to drop and the
/// credits they held (null when they held only junk).
@immutable
final class LyricCreditsFound {
  const LyricCreditsFound(this.removed, this.credits);
  final Set<int> removed;
  final LyricCredits? credits;
}

/// Takes the production credits out of a song's lyrics (Android
/// data/lyrics/LyricCreditsExtractor.kt; owner 2026-11-05: they read badly in
/// the lyrics view and belong in About). NetEase and QQ write them into the
/// lyrics themselves, at the start and often again at the end.
/// - Only the head and the tail are scanned. Each scan stops at the first line
///   that isn't a credit, so a sung line in the middle ("她说：别走") is never
///   touched, and neither is dialogue right after the credits.
/// - A credit is "role : names" (also "role - names" in English) whose role is
///   a known word in Chinese, Japanese, Korean or English; "Chorus:", "Rap:"
///   and singer markers ("宿涵：") are not roles.
/// - A block counts only when it has a headline role (作词 / 作曲 / 编曲 /
///   制作人), three or more roles, or (for the tail) the head block counted.
/// - Once the head counted, a run of three or more credit lines between the
///   sung lines goes too (Vsinger puts part of the credits after an intro).
/// - If fewer than two lines would be left, nothing is taken.
/// - Lyrics that are only a no-lyrics placeholder ([InstrumentalLyrics]) lose every line ([lyricSheetOf]).
abstract final class LyricCreditsExtractor {
  static const int _minLinesLeft = 2;
  static const int _minRoles = 3;
  static const int _maxCjkRole = 12;
  static const int _maxLatinWords = 7;
  static const int _maxTitleLine = 160;

  /// Positions in [texts] to drop, and the credits they held; null when nothing is taken, or when fewer than
  /// [minLinesLeft] lines would be left.
  static LyricCreditsFound? scan(List<String> texts, {int minLinesLeft = _minLinesLeft}) {
    if (texts.isEmpty) return null;
    final kinds = texts.map(_classify).toList();
    // A parenthesised line only continues the credit right above it; anywhere else it is sung.
    for (var i = 0; i < kinds.length; i++) {
      if (kinds[i] is _Continuation) {
        final above = i > 0 ? kinds[i - 1] : null;
        if (above is! _Credit && above is! _Continuation) kinds[i] = const _Lyric();
      }
    }
    final removed = <int>{};
    final head = _block(kinds, [for (var i = 0; i < texts.length; i++) i], head: true);
    final headOk = head.isNotEmpty && _counts(head, kinds, extra: false);
    if (headOk) removed.addAll(head);
    final tail = _block(kinds, [
      for (var i = texts.length - 1; i >= 0; i--) i,
    ], head: false).where((i) => !removed.contains(i)).toList();
    if (tail.isNotEmpty && _counts(tail, kinds, extra: headOk)) removed.addAll(tail);
    if (headOk) removed.addAll(_middleRuns(kinds, removed));
    if (removed.isEmpty || texts.length - removed.length < minLinesLeft) return null;

    final sorted = removed.toList()..sort();
    final roles = <LyricCredit>[];
    final notices = <String>[];
    for (final i in sorted) {
      switch (kinds[i]) {
        case _Credit(:final role, :final names, :final headline):
          if (names.isNotEmpty) roles.add(LyricCredit(role, names, headline: headline));
        case _Continuation(:final text):
          if (roles.isNotEmpty) roles[roles.length - 1] = roles.last.withNames('${roles.last.names} $text');
        case _Notice(:final text):
          notices.add(text);
        case _Junk() || _TitleLine() || _Lyric():
          break;
      }
    }
    final credits = LyricCredits(roles, notices: notices);
    return LyricCreditsFound(sorted.toSet(), credits.isEmpty ? null : credits);
  }

  static List<int> _block(List<_Kind> kinds, List<int> order, {required bool head}) {
    final hit = <int>[];
    for (final i in order) {
      final kind = kinds[i];
      if (kind is _Lyric || (kind is _TitleLine && !head)) break;
      hit.add(i);
    }
    return hit;
  }

  static List<int> _middleRuns(List<_Kind> kinds, Set<int> removed) {
    final taken = <int>[];
    var run = <int>[];
    void close() {
      final roles = run.where((i) {
        final k = kinds[i];
        return k is _Credit && k.names.isNotEmpty;
      }).length;
      if (roles >= _minRoles) taken.addAll(run);
      run = [];
    }

    for (var i = 0; i < kinds.length; i++) {
      final kind = kinds[i];
      final creditLine =
          kind is _Credit || kind is _Notice || kind is _Continuation || (kind is _Junk && run.isNotEmpty);
      if (!removed.contains(i) && creditLine) {
        run.add(i);
      } else {
        close();
      }
    }
    close();
    return taken;
  }

  static bool _counts(List<int> run, List<_Kind> kinds, {required bool extra}) {
    final credits = run.map((i) => kinds[i]).whereType<_Credit>().where((c) => c.names.isNotEmpty).toList();
    return extra || credits.any((c) => c.headline != null) || credits.length >= _minRoles;
  }

  static _Kind _classify(String raw) {
    final text = raw.trim();
    final kind = _classifyLine(text);
    if (kind is _Lyric && raw.length <= _maxTitleLine && _titleLine.hasMatch(text)) return const _TitleLine();
    return kind;
  }

  static _Kind _classifyLine(String text) {
    if (text.isEmpty || _junk.hasMatch(text)) return const _Junk();
    if (_code.hasMatch(text)) return _Credit('', text);
    if (_continuation.hasMatch(text) && (text.length > 20 || text.contains('/'))) return _Continuation(text);

    final match = _credit.firstMatch(text);
    if (match == null) {
      final dash = _dashCredit.firstMatch(text);
      if (dash != null) {
        final key = dash.group(1)!.trim();
        if (!_hasCjk.hasMatch(key) && _isLatinRole(key)) {
          return _Credit(key, dash.group(2)!.trim(), headline: _headlineOf(key));
        }
      }
      if (_prose.hasMatch(text)) return _Credit('', text);
      if (_notice.hasMatch(text)) return _Notice(text);
      return const _Lyric();
    }
    final written = match.group(1)!.trim();
    final names = match.group(2)!.trim();
    if (names.isNotEmpty && _sentenceEnd.hasMatch(names)) return const _Lyric();

    // Bilingual roles ("作词 Lyricist", "调声 Tuning", "录音版权Sub Publishing", Vsinger's albums): the
    // Chinese part names the role, and is what About shows; the English part can vouch for it too.
    final bilingual = _bilingualKey.firstMatch(written);
    final key = bilingual?.group(1)?.trim() ?? written;
    final english = bilingual?.group(2)?.trim();

    final headline = _headlineOf(key) ?? (english == null ? null : _headlineOf(english));
    if (headline != null) return _Credit(key, names, headline: headline);
    if (_noticeRole.hasMatch(key)) return _Notice('$written：$names');
    final isRole = _hasCjk.hasMatch(key)
        ? (key.length <= _maxCjkRole && _cjkRole.hasMatch(key)) || (english != null && _isLatinRole(english))
        : _isLatinRole(key);
    return isRole ? _Credit(key, names) : const _Lyric();
  }

  static LyricCreditRole? _headlineOf(String key) {
    for (final (role, pattern) in _headlines) {
      if (pattern.hasMatch(key)) return role;
    }
    return null;
  }

  static bool _isLatinRole(String key) {
    final words = key.toLowerCase().split(_nonWord).where((w) => w.isNotEmpty).toList();
    return words.isNotEmpty && words.length <= _maxLatinWords && words.any(_latinRoles.contains);
  }

  static final _credit = RegExp(r'^([^:：]{1,40}?)\s*[:：]\s*(.*)$');
  static final _dashCredit = RegExp(r'^([^-–]{1,40}?)\s+[-–]\s+(.+)$');
  static final _titleLine = RegExp(r'^.+\s[-–]\s.+$');
  static final _continuation = RegExp(r'^[(（].*[)）]$');
  static final _junk = RegExp(r'^[\s\-–—_~·•*.。,，♪]+$');
  static final _code = RegExp(r'^(isrc|upc|ean)\b', caseSensitive: false);
  static final _prose = RegExp(
    r'^(recorded|mixed|mastered|published|produced|engineered|written|performed|edited|'
    r'courtesy|licensed|distributed|administered|arranged|programmed)\b.*\b(at|by|of)\b',
    caseSensitive: false,
  );
  static final _notice = RegExp(r'(版权|版權|著作权|著作權|未经|未經|许可|許可|℗|©|copyright|all rights reserved)', caseSensitive: false);
  static final _noticeRole = RegExp(r'(版权|版權|出品|发行|發行|监制|監製|著作)');
  static final _sentenceEnd = RegExp(r'[。！？]$');
  static final _hasCjk = RegExp(r'[぀-ヿ㐀-鿿가-힯]');
  static final _bilingualKey = RegExp(r"^(.*[぀-ヿ㐀-鿿가-힯])\s*([A-Za-z][A-Za-z0-9 &.'/()-]*)$");
  static final _nonWord = RegExp(r'[^a-z&]+');

  static final _headlines = [
    (
      LyricCreditRole.lyricist,
      RegExp(r'^(作词|作詞|词|詞|填词|填詞|lyricist|lyricists|lyrics|lyrics by|written by|words by|작사)$', caseSensitive: false),
    ),
    (LyricCreditRole.composer, RegExp(r'^(作曲|曲|composer|composers|composed by|music by|작곡)$', caseSensitive: false)),
    (
      LyricCreditRole.arranger,
      RegExp(r'^(编曲|編曲|arranger|arrangers|arranged by|arrangement|편곡)$', caseSensitive: false),
    ),
    (
      LyricCreditRole.producer,
      RegExp(r'^(制作人|製作人|监制|監製|producer|producers|produced by|프로듀서|プロデューサー)$', caseSensitive: false),
    ),
  ];

  static final _cjkRole = RegExp(
    '(词|詞|曲|制作|製作|琴|筝|箏|琵琶|阮|笙|埙|吉他|贝斯|貝斯|鼓|箫|笛|胡|唢呐|键盘|鍵盤|弦乐|弦樂|和声|和聲|和音|合声|合唱|人声|人聲|配唱|'
    '采样|录音|錄音|混音|缩混|母带|母帶|工程|助理|编写|編寫|编程|演奏|乐队|樂隊|乐手|乐团|樂團|总监|監製|监制|'
    '统筹|統籌|企划|企劃|策划|协力|協力|出品|发行|發行|版权|版權|宣传|推广|视觉|封面|摄影|设计|後期|后期|谱|譜|贡献者|'
    '调声|調聲|调教|調教|调校|翻译|翻譯|经纪|經紀|编辑|編輯|剪辑|剪輯|绘|繪|美术|美術|动画|動畫|'
    'ギター|ベース|ドラム|ピアノ|コーラス|レコーディング|ミックス|マスタリング|プログラミング|'
    '믹싱|마스터링|녹음|기타|베이스|드럼|피아노|코러스|디렉팅|프로그래밍)',
  );

  static final Set<String> _latinRoles =
      ('by guitar guitars bass drums drum percussion keyboard keyboards keys synth synths synthesizer piano organ '
              'strings string violin viola cello horn horns trumpet sax saxophone flute choir harmony hormony vocal '
              'vocals background programming programing programmer engineer engineers engineering mixer mix mixing '
              'mixed master mastering mastered recording recorded studio studios personnel producer producers '
              'production produced arrange arranger arranged arrangement composer composed lyrics lyricist written '
              'directed director assistant coordinator coordination a&r timpani gong sample samples additional '
              'executive op sp publisher publishers publishing label loop loops pads pad programmed lead backing '
              'electric acoustic talkbox tenor alto baritone editing editor edited digital assisted engineered '
              'original writer writers sub musicians credits arragement arrangements orchestra orchestration '
              'conductor conducted brass trombone woodwinds clarinet harp banjo mandolin ukulele turntables '
              'scratches beats beat tuning tuner translator translation manager management supervisor illustration '
              'illustrator artwork animation animator video pv guzheng pipa erhu dizi xiao guqin suona')
          .split(' ')
          .toSet();
}

/// Lyrics that only say the song has no words (:shared InstrumentalLyrics, owner 2026-12-01): NetEase's
/// 「作曲 : Ludovico Einaudi」 over 「纯音乐，请欣赏」, QQ's 「此歌曲为没有填词的纯音乐，请您欣赏」, "Instrumental",
/// or nothing but credit lines. Such a song has no lyrics ([lyricSheetOf] gives no rows).
///
/// Conservative: every line has to be a placeholder phrase, a credit or notice line, a "Title - Artist" first
/// line or junk; one sung line and the lyrics stay as they are. A phrase is the whole line, give or take
/// spaces, punctuation and brackets. Replays shared/src/commonTest/resources/golden/instrumental-lyrics.json.
abstract final class InstrumentalLyrics {
  /// Whether [lines] (a song's lyric lines, credits still in) are only a no-lyrics placeholder.
  static bool isPlaceholder(List<String> lines) {
    final texts = [for (final l in lines) l.trim()].where((t) => t.isNotEmpty).toList();
    if (texts.isEmpty) return false;
    var phrase = false;
    var credited = false;
    _Kind? previous;
    for (var i = 0; i < texts.length; i++) {
      final text = texts[i];
      if (isPlaceholderPhrase(text)) {
        phrase = true;
        previous = null;
        continue;
      }
      final kind = LyricCreditsExtractor._classify(text);
      switch (kind) {
        case _Credit(:final names):
          if (names.isNotEmpty) credited = true;
        case _Notice() || _Junk():
          break;
        // A parenthesised line only continues the credit right above it; anywhere else it is sung.
        case _Continuation():
          if (previous is! _Credit && previous is! _Continuation) return false;
        // QQ starts with "Title - Artist"; anywhere else that shape is sung.
        case _TitleLine():
          if (i != 0) return false;
        case _Lyric():
          return false;
      }
      previous = kind;
    }
    return phrase || credited;
  }

  /// Whether [line] is, as a whole, one of the sources' "no words here" phrases.
  static bool isPlaceholderPhrase(String line) {
    final key = normalize(line);
    return key.isNotEmpty && _phrases.any((p) => p.hasMatch(key));
  }

  /// Lower case, Traditional Chinese folded to Simplified, without spaces, punctuation or brackets.
  static String normalize(String line) {
    final out = StringBuffer();
    for (final rune in line.toLowerCase().runes) {
      final char = String.fromCharCode(rune);
      if (_space.hasMatch(char) || _stripped.contains(char)) continue;
      out.write(_traditional[char] ?? char);
    }
    return out.toString();
  }

  static final RegExp _space = RegExp(r'\s');

  static const String _stripped = ',，、.。．!！?？~～…·・:：;；\'"“”‘’「」『』()（）[]［］【】{}<>＜＞《》〈〉-－–—_＿*＊♪♫♬☆★/／\\|｜#＃';

  /// Only the characters the phrases below use.
  static const Map<String, String> _traditional = {
    '純': '纯', '樂': '乐', '請': '请', '賞': '赏', '為': '为', '沒': '没', '詞': '词', //
    '無': '无', '暫': '暂', '這': '这', '聽': '听', '時': '时', '該': '该',
  };

  static final List<RegExp> _phrases = [
    // 纯音乐 · 纯音乐，请欣赏 · 此歌曲为没有填词的纯音乐，请您欣赏 · 纯音乐，暂无歌词
    RegExp(
      r'^(?:此歌曲为|此曲为|本歌曲为|本曲为|该歌曲为|这首歌是|这是一首)?(?:没有填词的|无填词的|没有歌词的|无歌词的)?'
      r'纯音乐(?:(?:请|敬请)您?(?:欣赏|收听|聆听)|(?:暂无|无|没有)歌词)?$',
    ),
    // 暂无歌词 · 暂时没有歌词
    RegExp(r'^(?:暂无|暂时没有|没有|无|尚无)歌词$'),
    // Instrumental · This is an instrumental · This track is instrumental · Instrumental only
    RegExp(r'^(?:this(?:song|track|piece)?is(?:an)?)?instrumental(?:only|track|song|piece|version|music)?$'),
    // No lyrics · No lyrics available · Lyrics not available
    RegExp(r'^(?:no|there(?:are|is)no)lyrics(?:available|found)?$|^lyricsnot(?:available|found)$'),
    // インストゥルメンタル · この曲はインストです · 歌詞なし
    RegExp(r'^(?:この(?:曲|楽曲)は)?(?:インストゥルメンタル|インストルメンタル|インスト)(?:曲|楽曲)?(?:です)?$'),
    // (normalize has folded 詞 / 無 to 词 / 无)
    RegExp(r'^歌词(?:なし|无し|はありません|がありません)$'),
    // 연주곡 · 이 곡은 연주곡입니다 · 가사 없음
    RegExp(r'^(?:이곡은)?연주곡(?:입니다)?$'),
    RegExp(r'^가사(?:없음|가없습니다|준비중(?:입니다)?)$'),
  ];
}

sealed class _Kind {
  const _Kind();
}

final class _Lyric extends _Kind {
  const _Lyric();
}

final class _Junk extends _Kind {
  const _Junk();
}

final class _TitleLine extends _Kind {
  const _TitleLine();
}

final class _Credit extends _Kind {
  const _Credit(this.role, this.names, {this.headline});
  final String role;
  final String names;
  final LyricCreditRole? headline;
}

final class _Notice extends _Kind {
  const _Notice(this.text);
  final String text;
}

final class _Continuation extends _Kind {
  const _Continuation(this.text);
  final String text;
}
