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
      final found = LyricCreditsExtractor.scan(
        [for (final l in sorted) l.text],
        timesMs: [for (final l in sorted) l.startMs],
      );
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

/// Takes the production credits out of a song's lyrics (:shared
/// LyricCreditsExtractor, which Android and iOS run; owner 2026-11-05: they
/// read badly in the lyrics view and belong in About). Replays
/// shared/src/commonTest/resources/golden/lyric-credits.json (YOI-42).
/// Each line is weighed on its own first ([_classify]):
/// - Shape: "label：names", "label - names" (English), "label by names", or a
///   free-form studio line ("Recorded at …", "ISRC …").
/// - The label is cut into parts at / & , 、 ・ + and where CJK meets Latin. A
///   part is a role when it holds a role word, ends in an instrument or 词 / 曲,
///   ends in 师 after two characters, or (English) its last word is a role (a
///   plural counts as its singular: All Instruments) or it ends in "by" before a
///   colon. The label is a credit when its role parts outnumber the parts no
///   list knows, or it is a short CJK word glossed by an English role right
///   after it ("歌手Singer", YOI-145).
/// - Headline parts (作词 / 作曲 / 编曲 / 制作人 …) become one credit each.
/// - 出品 / 发行 / 版权 / 监制 labels and copyright lines are notices.
/// - A "label：names" line with an unknown label is a maybe: a credit only
///   between two credit lines, or at the inner end of a block when its names
///   are a studio or company and its time sits with the credits.
/// Then by position: only the head and the tail are scanned, each stopping at
/// the first sung line; a block counts with a headline role, three roles, an
/// unmistakable copyright notice, (head) "role：names" lines that each name
/// people the way credits do ([_Credit.sure]: "All Instruments：Jesse Shatkin"),
/// or (tail, middle runs) once the head counted;
/// if fewer than two lines would be left, nothing is taken. Lyrics that are
/// only a no-lyrics placeholder ([InstrumentalLyrics]) lose every line ([lyricSheetOf]).
abstract final class LyricCreditsExtractor {
  static const int _minLinesLeft = 2;
  static const int _minRoles = 3;
  static const int _maxCjkRole = 12;
  static const int _maxLatinWords = 7;
  static const int _maxByWords = 4;
  static const int _maxTitleLine = 160;
  static const int _maxMaybeLabel = 24;
  static const int _maxMaybeCjk = 8;
  static const int _maxMaybeWords = 4;
  static const int _maxMaybeNames = 60;
  static const int _maxSureNames = 4;
  static const int _maxGlossedCjk = 6;

  /// Credit lines sit this close together (NetEase: 0.25–1 s apart); sung lines are further apart.
  static const int _clusterGapMs = 1500;

  /// Positions in [texts] to drop, and the credits they held; null when nothing is taken, or when fewer than
  /// [minLinesLeft] lines would be left. [timesMs], one per text, are the synced lines' start times.
  static LyricCreditsFound? scan(List<String> texts, {List<int>? timesMs, int minLinesLeft = _minLinesLeft}) {
    if (texts.isEmpty) return null;
    final times = timesMs != null && timesMs.length == texts.length ? timesMs : null;
    final kinds = texts.map(_classify).toList();
    // A parenthesised line only continues the credit right above it; anywhere else it is sung.
    for (var i = 0; i < kinds.length; i++) {
      if (kinds[i] is _Continuation) {
        final above = i > 0 ? kinds[i - 1] : null;
        if (above is! _Credit && above is! _Continuation) kinds[i] = const _Lyric();
      }
    }
    final removed = <int>{};
    final head = _block(kinds, [for (var i = 0; i < texts.length; i++) i], head: true, times: times);
    final headOk = head.isNotEmpty && _counts(head, kinds, extra: false, head: true);
    if (headOk) removed.addAll(head);
    final tail = _block(
      kinds,
      [for (var i = texts.length - 1; i >= 0; i--) i],
      head: false,
      times: times,
    ).where((i) => !removed.contains(i)).toList();
    if (tail.isNotEmpty && _counts(tail, kinds, extra: headOk)) removed.addAll(tail);
    if (headOk) removed.addAll(_middleRuns(kinds, removed));
    if (removed.isEmpty || texts.length - removed.length < minLinesLeft) return null;

    final sorted = removed.toList()..sort();
    final roles = <LyricCredit>[];
    final notices = <String>[];
    for (final i in sorted) {
      switch (kinds[i]) {
        case _Credit(:final entries):
          roles.addAll(entries.where((e) => e.names.isNotEmpty));
        case _Maybe(:final role, :final names):
          roles.add(LyricCredit(role, names));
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

  /// The credit block from the start of [order]: the run up to the first sung line, cut at the first maybe
  /// that neither sits between two credit lines nor, at the run's inner end, holds a studio and keeps time
  /// with the credits. A "Title - Artist" line may sit in the head run; at the tail it is sung.
  static List<int> _block(List<_Kind> kinds, List<int> order, {required bool head, List<int>? times}) {
    final run = <int>[];
    for (final i in order) {
      final kind = kinds[i];
      if (kind is _Lyric || (kind is _TitleLine && !head)) break;
      run.add(i);
    }
    final beyond = run.length < order.length ? order[run.length] : null;
    final anchors = [
      for (var p = 0; p < run.length; p++)
        if (kinds[run[p]].anchors) p,
    ];
    int? last;
    for (var p = 0; p < run.length; p++) {
      final index = run[p];
      final kind = kinds[index];
      if (kind is _Maybe) {
        final between = anchors.any((a) => a < p) && anchors.any((a) => a > p);
        final above = last;
        final withCredits = kind.studio && above != null && _clustered(times, above, index, beyond);
        if (!between && !withCredits) return run.sublist(0, p);
      }
      if (kind is! _Junk) last = index;
    }
    return run;
  }

  /// Whether [index] keeps time with the credit line [last] rather than with the sung line [beyond].
  static bool _clustered(List<int>? times, int last, int index, int? beyond) {
    if (times == null) return false;
    final gap = (times[index] - times[last]).abs();
    return gap <= _clusterGapMs && (beyond == null || (times[beyond] - times[index]).abs() > gap);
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

  /// Whether a run is really credits: a headline role, three roles or an unmistakable copyright notice; at the
  /// [head], also credit lines that are each [_Credit.sure], with no maybe among them. A tail run after a head
  /// run that was counts as it is.
  static bool _counts(List<int> run, List<_Kind> kinds, {required bool extra, bool head = false}) {
    final lines = run.map((i) => kinds[i]).toList();
    final credits = lines.whereType<_Credit>().where((c) => c.names.isNotEmpty).toList();
    final sure = head &&
        credits.isNotEmpty &&
        !lines.any((k) => k is _Maybe) &&
        lines.whereType<_Credit>().every((c) => c.sure);
    return extra ||
        sure ||
        credits.any((c) => c.headline != null) ||
        credits.length >= _minRoles ||
        lines.any((k) => k is _Notice && k.strong);
  }

  static _Kind _classify(String raw) {
    final text = raw.trim();
    final kind = _classifyLine(text);
    if ((kind is _Lyric || kind is _Maybe) && raw.length <= _maxTitleLine && _titleLine.hasMatch(text)) {
      return const _TitleLine();
    }
    return kind;
  }

  static _Kind _classifyLine(String text) {
    if (text.isEmpty || _junk.hasMatch(text)) return const _Junk();
    if (_code.hasMatch(text)) return _Credit.one('', text);
    if (_continuation.hasMatch(text) && (text.length > 20 || text.contains('/'))) return _Continuation(text);

    final match = _credit.firstMatch(text);
    if (match != null) {
      final written = match.group(1)!.trim();
      final names = match.group(2)!.trim();
      if (names.isNotEmpty && _sentenceEnd.hasMatch(names)) return const _Lyric();
      final credit = _creditOf(written, names, colon: true);
      if (credit is _Credit && !_everydayLabel(written) && _creditedPeople(names)) return credit.asSure();
      if (credit != null) return credit;
      if (_noticeMark.hasMatch(text)) return _noticeOf(text);
      return _maybe(written, names) ?? const _Lyric();
    }
    final dash = _dashCredit.firstMatch(text);
    if (dash != null) {
      final key = dash.group(1)!.trim();
      if (!_hasCjk.hasMatch(key)) {
        final credit = _creditOf(key, dash.group(2)!.trim(), colon: false);
        if (credit is _Credit) return credit;
      }
    }
    final by = _byCredit.firstMatch(text);
    if (by != null) {
      final credit = _creditOf(by.group(1)!.trim(), by.group(2)!.trim(), colon: false);
      if (credit is _Credit) return credit;
    }
    if (_prose.hasMatch(text)) return _Credit.one('', text);
    if (_notice.hasMatch(text)) return _noticeOf(text);
    return const _Lyric();
  }

  static _Notice _noticeOf(String text) => _Notice(text, strong: _strongNotice.hasMatch(text));

  /// "[written] : [names]" as a credit or a notice; null when the label isn't a role. Bilingual labels: the
  /// Chinese half names the role and is what About shows; the English half can vouch for it too.
  static _Kind? _creditOf(String written, String names, {required bool colon}) {
    final bilingual = _bilingualKey.firstMatch(written);
    final key = bilingual?.group(1)?.trim() ?? written;
    final english = bilingual?.group(2)?.trim();

    final keyParts = _parts(key);
    var headlines = _headlinesOf(keyParts);
    if (headlines.isEmpty && english != null) {
      headlines = [for (final (_, role) in _headlinesOf(_parts(english))) (key, role)];
    }
    if (headlines.isNotEmpty) {
      // "作曲/吉他：某人": the composer, and 吉他 as another credit.
      final named = {for (final (part, _) in headlines) part};
      final rest = [
        for (final part in keyParts)
          if (!named.contains(part) && _isRole(part, colon: colon)) part,
      ];
      return _Credit([
        for (final (part, role) in headlines) LyricCredit(part, names, headline: role),
        if (rest.isNotEmpty) LyricCredit(rest.join('/'), names),
      ]);
    }
    if (_noticeRole.hasMatch(key)) return _noticeOf('$written：$names');
    return _isRole(written, colon: colon) ? _Credit.one(key, names) : null;
  }

  /// A credit-shaped line whose label no list knows; null when it isn't credit-shaped.
  static _Maybe? _maybe(String written, String names) {
    if (names.isEmpty || names.length > _maxMaybeNames || _maybeNamesEnd.hasMatch(names)) return null;
    if (written.length > _maxMaybeLabel || _maybeLabelBan.hasMatch(written)) return null;
    if (_hasCjk.allMatches(written).length > _maxMaybeCjk) return null;
    if (_latinWord.allMatches(written).length > _maxMaybeWords) return null;
    final key = _bilingualKey.firstMatch(written)?.group(1)?.trim() ?? written;
    return _Maybe(key, names, studio: _studio.hasMatch(names));
  }

  /// Whether [names] read as the people a credit names, not as words sung after a colon: each name (split like
  /// a label) is a Latin personal name of two to four capitalised words ("Jesse Shatkin", "Ludwig van
  /// Beethoven"), none of them a common lyric word ("Come On", "Oh Baby"); or the names put someone "@" a
  /// studio ("이동근 @ HYBE Studio"). A trailing "(…)" aside is ignored.
  static bool _creditedPeople(String names) {
    final at = names.indexOf('@');
    if (at > 0 && _studio.hasMatch(names.substring(at + 1))) return true;
    final people = _parts(names.replaceAll(_aside, '').trim());
    return people.isNotEmpty &&
        people.length <= _maxSureNames &&
        people.every((name) {
          final words = name.split(_spaces);
          return words.length >= 2 &&
              words.length <= 4 &&
              words.where(_personWord.hasMatch).length >= 2 &&
              words.every((w) => _personWord.hasMatch(w) || _nameParticles.contains(w)) &&
              !words.any((w) => _notNameWords.contains(w.toLowerCase().replaceAll(_trailingDots, '')));
        });
  }

  /// Whether [written] is a one-word English label that is also an everyday word ("Cover", "Mixes", "Keys",
  /// "Solo"): one such line alone could be sung ("Cover: Every Breath"), so it never makes a block alone.
  static bool _everydayLabel(String written) {
    if (_hasCjk.hasMatch(written)) return false;
    final content =
        written.toLowerCase().split(_nonWord).where((w) => w.isNotEmpty && !_fillers.contains(w)).toList();
    return content.length == 1 && _forms(content.single).any(_everydayRole.contains);
  }

  /// An English role word, plurals included ("Instruments", "Pianos", "Harmonies").
  static bool _isLatinRole(String word) => _forms(word).any(_latinRoles.contains);

  /// [word] and, for a plural, its singulars ("instruments" → "instrument", "harmonies" → "harmony").
  static List<String> _forms(String word) {
    if (word.length <= 3 || !word.endsWith('s')) return [word];
    return [
      word,
      word.substring(0, word.length - 1),
      if (word.endsWith('es')) word.substring(0, word.length - 2),
      if (word.endsWith('ies')) '${word.substring(0, word.length - 3)}y',
    ];
  }

  static List<String> _parts(String label) =>
      label.split(_separator).map((p) => p.trim()).where((p) => p.isNotEmpty).toList();

  static List<(String, LyricCreditRole)> _headlinesOf(List<String> parts) {
    final out = <(String, LyricCreditRole)>[];
    void add(String part, LyricCreditRole role) {
      if (!out.any((h) => h.$2 == role)) out.add((part, role));
    }

    for (final part in parts) {
      if (_bothWriters.hasMatch(part)) {
        add(part, LyricCreditRole.lyricist);
        add(part, LyricCreditRole.composer);
        continue;
      }
      for (final (role, pattern) in _headlines) {
        if (pattern.hasMatch(part)) {
          add(part, role);
          break;
        }
      }
    }
    return out;
  }

  /// Whether the label's role parts outnumber the parts no list knows, or it is a [_glossed] role.
  static bool _isRole(String written, {required bool colon}) {
    final verdicts = [
      for (final part in _parts(written))
        for (final run in _scriptRun.allMatches(part))
          if (run.group(0)!.trim().isNotEmpty) _verdict(run.group(0)!.trim(), colon: colon),
    ];
    final roles = verdicts.where((v) => v == _Verdict.role).length;
    return (roles > 0 && roles > verdicts.where((v) => v == _Verdict.unknown).length) ||
        _glossed(written, colon: colon);
  }

  /// Whether [written] is one short CJK word glossed by an English role right after it ("歌手Singer",
  /// "录音棚 Recording Studio"): the English names the role in both languages, so the word no list knows counts
  /// as that role too (YOI-145, 那艺娜「三万孤单」, whose head block opens with "歌手Singer : 那艺娜").
  static bool _glossed(String written, {required bool colon}) {
    final bilingual = _bilingualKey.firstMatch(written);
    if (bilingual == null) return false;
    return _glossedWord.hasMatch(bilingual.group(1)!.trim()) && _isRole(bilingual.group(2)!.trim(), colon: colon);
  }

  static _Verdict _verdict(String chunk, {required bool colon}) {
    if (_hasCjk.hasMatch(chunk)) {
      final cjk = _hasCjk.allMatches(chunk).map((m) => m.group(0)).join();
      if (cjk.length > _maxCjkRole) return _Verdict.unknown;
      final role = _cjkRole.hasMatch(cjk) || _cjkRoleEnd.hasMatch(cjk) || _cjkRoleWhole.contains(cjk);
      return role ? _Verdict.role : _Verdict.unknown;
    }
    final words = chunk.toLowerCase().split(_nonWord).where((w) => w.isNotEmpty).toList();
    final content = words.where((w) => !_fillers.contains(w)).toList();
    if (content.isEmpty) return _Verdict.filler;
    if (words.length > _maxLatinWords) return _Verdict.unknown;
    if (_isLatinRole(content.last)) return _Verdict.role;
    // "Rap by：…", "Lettering by：…": a colon after "by" names whoever did it.
    if (colon && words.last == 'by' && words.length <= _maxByWords) return _Verdict.role;
    return _Verdict.unknown;
  }

  static final _credit = RegExp(r'^([^:：]{1,60}?)\s*[:：]\s*(.*)$');
  static final _dashCredit = RegExp(r'^([^-–]{1,40}?)\s+[-–]\s+(.+)$');
  static final _byCredit = RegExp(r"^([A-Za-z][A-Za-z .&'/,-]{0,48}?\bby)\s+(\S.*)$", caseSensitive: false);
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
  static final _noticeMark = RegExp(r'(℗|©|copyright|all rights reserved)', caseSensitive: false);
  static final _strongNotice = RegExp(
    r'(版权所有|版權所有|著作权人|著作權人|℗|©|all rights reserved|'
    r'未经.{0,10}许可.{0,4}(不得|请勿|禁止|严禁|不可)|未經.{0,10}許可.{0,4}(不得|請勿|禁止|嚴禁|不可))',
    caseSensitive: false,
  );
  static final _noticeRole = RegExp(r'(版权|版權|出品|发行|發行|监制|監製|著作)');
  static final _sentenceEnd = RegExp(r'[。！？]$');
  static final _hasCjk = RegExp(r'[぀-ヿ㐀-鿿가-힯]');
  static final _latinWord = RegExp(r'[A-Za-z]+');
  static final _scriptRun = RegExp(r'[぀-ヿ㐀-鿿가-힯]+|[^぀-ヿ㐀-鿿가-힯]+');
  static final _bilingualKey = RegExp(r"^(.*[぀-ヿ㐀-鿿가-힯])\s*([A-Za-z][A-Za-z0-9 &.'/()-]*)$");
  static final _nonWord = RegExp(r'[^a-z&]+');

  /// The CJK half of a [_glossed] label: one word, no separator, no Latin.
  static final _glossedWord = RegExp('^[぀-ヿ㐀-鿿가-힯]{1,$_maxGlossedCjk}\$');

  /// "A&R" and "R&B" stay whole; "Synth &Electric", "Mixing & Mastering" split.
  static final _separator = RegExp(
    r'[/／,，、・·+＋|｜]|(?<![A-Za-z])[&＆]|[&＆](?![A-Za-z])|(?<=[A-Za-z]{2})[&＆](?=[A-Za-z]{2})|\s(?:and|x)\s',
    caseSensitive: false,
  );
  /// One word of a Latin personal name: "Jesse", "O'Brien", "J.", "Jean-Luc", "McCartney", "Sjöberg".
  static final _personWord = RegExp(r"^\p{Lu}[\p{L}'’.-]*$", unicode: true);
  static final _spaces = RegExp(r'\s+');
  static final _aside = RegExp(r'\s*[(（][^()（）]*[)）]$');
  static final _trailingDots = RegExp(r'\.+$');

  /// Lower-case words a personal name may hold.
  static const _nameParticles = {'de', 'van', 'von', 'der', 'den', 'da', 'di', 'du', 'del', 'la', 'le', 'bin'};

  /// Capitalised words a sung line opens with and a name doesn't hold ("Come On", "Oh Baby", "Let It Go").
  static final Set<String> _notNameWords =
      ("i i'm im you me my your we us our he she it it's its they them the a an to on in up out go come let "
              "oh ah yeah baby love no yes now down back so get all and of is are be do don't can can't what when "
              'where who why how this that here there with for from just like one more never ever stop not')
          .split(' ')
          .toSet();

  static final _maybeNamesEnd = RegExp(r'[。！？!?…~～]$');
  static final _maybeLabelBan = RegExp(r'[0-9０-９「」『』“”"《》()（）\[\]【】!?！？。，,]');
  static final _studio = RegExp(
    r'(@|有限公司|有限責任公司|公司|工作室|录音室|錄音室|唱片|传媒|傳媒|文化|娱乐|娛樂|厂牌|廠牌|'
    r'studio|\brecords?\b|\brecordings\b|\bmusic\b|\bentertainment\b|\bltd\b|\blimited\b|\binc\b|'
    r'\bllc\b|\bco\.)',
    caseSensitive: false,
  );
  static final _bothWriters = RegExp(r'^(词曲|詞曲|作词作曲|作詞作曲|作词曲|作詞曲)$');

  static final _headlines = [
    (
      LyricCreditRole.lyricist,
      RegExp(
        r'^(作词|作詞|词|詞|填词|填詞|lyricist|lyricists|lyrics|lyrics by|lyric by|written by|words|words by|작사)$',
        caseSensitive: false,
      ),
    ),
    (
      LyricCreditRole.composer,
      RegExp(r'^(作曲|曲|composer|composers|composed by|composition|music|music by|작곡)$', caseSensitive: false),
    ),
    (
      LyricCreditRole.arranger,
      RegExp(r'^(编曲|編曲|arranger|arrangers|arranged by|arrangement|편곡)$', caseSensitive: false),
    ),
    (
      LyricCreditRole.producer,
      RegExp(r'^(制作人|製作人|监制|監製|producer|producers|produced by|prod\.? by|prod\.|프로듀서|プロデューサー)$', caseSensitive: false),
    ),
  ];

  /// Role words anywhere in a part.
  static final _cjkRole = RegExp(
    '(作词|作詞|作曲|编曲|編曲|制作|製作|琵琶|吉他|贝斯|貝斯|唢呐|嗩吶|键盘|鍵盤|弦乐|弦樂|和声|和聲|和音|合声|合唱|'
    '人声|人聲|配唱|伴唱|采样|採樣|录音|錄音|混音|缩混|混缩|母带|母帶|工程|助理|编写|編寫|编程|編程|演奏|'
    '乐队|樂隊|乐手|樂手|乐团|樂團|总监|總監|监制|監製|统筹|統籌|企划|企劃|策划|策劃|协力|協力|出品|发行|發行|'
    '版权|版權|宣传|宣傳|推广|推廣|宣发|营销|營銷|视觉|視覺|封面|摄影|攝影|设计|設計|後期|后期|贡献者|'
    '调声|調聲|調声|调教|調教|调校|翻译|翻譯|经纪|經紀|编辑|編輯|剪辑|剪輯|美术|美術|动画|動畫|插画|插畫|绘画|'
    '合成器|合成|音效|音频|音頻|声乐|聲樂|指导|指導|顾问|顧問|鸣谢|鳴謝|致谢|致謝|感谢|感謝|配器|管乐|管樂|'
    '铜管|銅管|打击乐|打擊樂|指挥|指揮|首席|原唱|演唱|翻唱|作者|厂牌|廠牌|监修|監修|导演|導演|制片|製片|造型|'
    '笛子|鼓手|乐器|樂器|'
    'ギター|ベース|ドラム|ピアノ|コーラス|レコーディング|ミックス|マスタリング|プログラミング|シンセ|'
    'ストリングス|エンジニア|ディレクター|イラスト|アレンジ|楽器|'
    '믹싱|마스터링|녹음|기타|베이스|드럼|피아노|코러스|디렉팅|프로그래밍|엔지니어|디렉터|세션|악기|연주)',
  );

  /// Instruments and 词 / 曲 end a part ("二胡", "作曲"); "胡夏" is a singer. 师 after two characters: 调音师.
  static final _cjkRoleEnd = RegExp(r'((词|詞|曲|琴|筝|箏|阮|笙|埙|塤|鼓|箫|簫|笛|胡|绘|繪|絵|谱|譜)|^.{2,}[师師])$');

  /// Parts that are a role only as a whole (Japanese "歌：初音ミク").
  static const _cjkRoleWhole = {'歌', '唄'};

  static const _fillers = {'by', 'all', 'and', 'of', 'the', 'at', 'for', 'with', 'from', '&'};

  /// Role words that are everyday words too: a one-word label of one is no lone credit ([_everydayLabel]).
  static final Set<String> _everydayRole =
      ('art beat background backing bell cover credits digital edit electric executive feat featuring keys '
              'label lead loop master mix original pad photo sample section solo studio sub thanks video voice')
          .split(' ')
          .toSet();

  /// English role words; a part is a role when its last word is one ("Electric Guitars", "Mixing Engineer").
  static final Set<String> _latinRoles =
      ('guitar guitars bass drums drum percussion keyboard keyboards keys synth synths synthesizer '
              'synthesizers synthesiser piano organ strings string violin viola cello horn horns trumpet sax '
              'saxophone flute choir harmony hormony vocal vocals voice background programming programing programmer '
              'engineer engineers engineering mixer mix mixing mixed master mastering mastered recording recorded '
              'recordings studio studios personnel producer producers production produced prod arrange arranger '
              'arranged arrangement composer composed lyrics lyricist written directed director direction assistant '
              'coordinator coordination a&r timpani gong sample samples sampling additional executive op sp publisher '
              'publishers publishing label loop loops pads pad programmed lead backing electric acoustic talkbox '
              'tenor alto baritone editing editor edited edit edits digital assisted engineered original writer '
              'writers sub musicians credits arragement arrangements orchestra orchestration conductor conducted '
              'brass trombone woodwinds clarinet harp banjo mandolin ukulele turntables scratches beats beat tuning '
              'tuner translator translation manager management supervisor illustration illustrator artwork art '
              'animation animator video pv guzheng pipa erhu dizi xiao guqin suona solo section rhodes mellotron '
              'moog sequencing photography photographer photo design designer stylist styling choreographer '
              'choreography thanks contributor contributors featuring feat performed performer performers '
              'distribution marketing promotion publicity cover lettering typography vocalist guitarist bassist '
              'drummer percussionist pianist violinist cellist keyboardist music instrument instruments '
              'instrumentation bassoon oboe tuba marimba vibraphone xylophone glockenspiel celesta harpsichord '
              'accordion harmonica sitar theremin kalimba tambourine shaker congas bongos cajon claps handclaps '
              'fiddle dobro steel bells chimes ensemble quartet singer')
          .split(' ')
          .toSet();
}

enum _Verdict { role, filler, unknown }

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
        // A maybe ("天笑：好好好") is only a credit between credits (LyricCreditsExtractor); here it is sung.
        case _Lyric() || _Maybe():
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

  /// Lines a maybe between them makes a credit.
  bool get anchors => this is _Credit || this is _Notice || this is _Continuation || this is _TitleLine;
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

/// A credit line: one entry per role it names ("词/曲：李荣浩" credits the lyricist and the composer).
/// [sure]: a "role：names" line whose names read as credited people (Latin personal names, or someone "@" a
/// studio), enough to make a head block on its own.
final class _Credit extends _Kind {
  const _Credit(this.entries, {this.sure = false});
  _Credit.one(String role, String names, {LyricCreditRole? headline})
    : entries = [LyricCredit(role, names, headline: headline)],
      sure = false;
  final List<LyricCredit> entries;
  final bool sure;
  _Credit asSure() => _Credit(entries, sure: true);
  String get names => entries.first.names;
  LyricCreditRole? get headline => entries.map((e) => e.headline).whereType<LyricCreditRole>().firstOrNull;
}

/// [strong]: unmistakable on its own (版权所有, 未经…许可不得, ℗, ©), enough to make a block.
final class _Notice extends _Kind {
  const _Notice(this.text, {this.strong = false});
  final String text;
  final bool strong;
}

final class _Continuation extends _Kind {
  const _Continuation(this.text);
  final String text;
}

/// "label：names" with a label no list knows: a credit only inside a block. [studio]: the names are a studio
/// or company.
final class _Maybe extends _Kind {
  const _Maybe(this.role, this.names, {required this.studio});
  final String role;
  final String names;
  final bool studio;
}
