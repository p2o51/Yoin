/// Inbox phase 1 (#yoin:#120, "纯文本拆歌单"): a song list typed or pasted as
/// plain text — a friend's recommendations in a chat, a concert setlist, a
/// post's track list, an AI's answer (YOI-226) — split into songs on the
/// device, by local rules only (no model, no network). The Dart port of
/// :shared's YoinTextSongList
/// (shared/src/commonMain/kotlin/com/gpo/yoin/shared/openin/YoinTextSongList.kt);
/// test/data/inbox/inbox_parsers_golden_test.dart and copied_text_golden_test.dart
/// replay the Kotlin's answers (golden/inbox-parsers.json, golden/copied-text.json).
///
/// The patterns are the Kotlin's own, read by [ktRegExp].
library;

import 'package:flutter/foundation.dart';

import '../openin/kotlin_text.dart';
import 'answer_text.dart';

/// One song read from a line: [artist] null when the line had no separator.
@immutable
final class TextSong {
  const TextSong({required this.title, required this.artist, required this.line, required this.ambiguous});

  final String title;
  final String? artist;

  /// The line as it was typed (trimmed), for the confirm page and for tests.
  final String line;

  /// The line had two parts with nothing saying which is the title: the confirm page offers a swap.
  final bool ambiguous;

  /// The same song with title and artist the other way round (the confirm page's swap).
  TextSong swapped() =>
      artist == null ? this : TextSong(title: artist!, artist: title, line: line, ambiguous: ambiguous);

  TextSong settled() => ambiguous ? TextSong(title: title, artist: artist, line: line, ambiguous: false) : this;

  TextSong ofLine(String line) => TextSong(title: title, artist: artist, line: line, ambiguous: ambiguous);

  TextSong named(String title, String? artist) =>
      TextSong(title: title, artist: artist, line: line, ambiguous: ambiguous);

  @override
  bool operator ==(Object other) =>
      other is TextSong &&
      other.title == title &&
      other.artist == artist &&
      other.line == line &&
      other.ambiguous == ambiguous;

  @override
  int get hashCode => Object.hash(title, artist, line, ambiguous);

  @override
  String toString() => 'TextSong($title, $artist)';
}

/// A line of the text, and the song it was taken for; null: a line about the
/// list, or nothing Yoin reads as a song.
@immutable
final class TextLine {
  const TextLine(this.text, this.song);

  final String text;
  final TextSong? song;

  @override
  bool operator ==(Object other) => other is TextLine && other.text == text && other.song == song;

  @override
  int get hashCode => Object.hash(text, song);

  @override
  String toString() => 'TextLine($text, $song)';
}

/// How a text is split into songs (YOI-226: "split again").
enum TextSongRule {
  /// Yoin decides which part of a line is the title.
  auto,
  titleFirst,
  artistFirst,

  /// Every line is a title, whatever separators it has.
  wholeLine,
}

/// What a block of text reads as: an optional heading (the playlist's name) and its songs, in order.
@immutable
final class TextSongList {
  const TextSongList({required this.title, required this.songs, this.markedLines = 0, this.lines = const []});

  final String? title;
  final List<TextSong> songs;

  /// How many of the lines were numbered or bulleted ("1.", "•", "-").
  final int markedLines;

  /// Every line of the text in its order, with what it was taken for.
  final List<TextLine> lines;

  static const minSongs = 2;

  /// At most this many songs are read (a long post's tail is dropped, as a shared playlist's is).
  static const maxSongs = 500;

  /// Enough to offer "make a playlist" for: two songs or more, and the text
  /// looks like a list — at least two lines name an artist, or at least two
  /// are numbered / bulleted (a two-line chat message is not a list of two titles).
  bool get isList =>
      songs.length >= minSongs && (songs.where((s) => s.artist != null).length >= minSongs || markedLines >= minSongs);
}

abstract final class TextSongListParser {
  static const _maxLine = 120;
  static const _maxName = 40;

  /// Reads [text], split by [rule]; never throws. A single line with list
  /// separators (、；; |) is split on them. What an AI's answer or a page puts
  /// around a list — Markdown, a table, labelled fields, the sentences before
  /// and after it ([AnswerText]) — is taken off or left out.
  static TextSongList parse(String text, [TextSongRule rule = TextSongRule.auto]) {
    final rows = _rows(text);
    _readTables(rows);
    _readFields(rows);
    final order = _readOrder(rows);
    final layout = _Layout.of(rows.where((r) => !r.read), ordered: order != null);
    _joinArtists(rows, layout);
    final title = _readTitle(rows);
    var count = 0;
    for (final row in rows) {
      if (!row.read) row.song = _songOf(row, layout, rule);
      if (row.song != null && ++count > TextSongList.maxSongs) row.song = null;
    }
    final songs = _ordered([for (final r in rows) ?r.song], rule, order);
    var at = 0;
    return TextSongList(
      title: title ?? rows.map((r) => r.name).nonNulls.firstOrNull,
      songs: songs,
      markedLines: rows.where((r) => r.marked && r.song != null).length,
      lines: [
        for (final r in rows)
          if (!r.joined) TextLine(r.raw, r.song != null ? songs[at++] : null),
      ],
    );
  }

  /// One line read on its own ("split again" after a line was cut or two were joined); null when it holds no song.
  static TextSong? parseLine(String line, TextSongRule rule) {
    final row = _Row(ktTrim(line), 0, AnswerText.plain(line));
    final fields = AnswerText.fields(clean(row.text, keepListWords: true) ?? '');
    final song = _songOfFields(row, fields) ?? _songOf(row, _Layout.of([row], ordered: false), rule);
    return song == null ? null : _ordered([song], rule, null).single;
  }

  // ── the lines of the text ─────────────────────────────────────────────────

  static List<_Row> _rows(String text) {
    final raw = text.replaceAll('\r\n', '\n').replaceAll('\r', '\n').split('\n').where((l) => !ktIsBlank(l)).toList();
    final List<String> lines;
    if (raw.length == 1) {
      final one = ktTrim(raw.single);
      final parts = AnswerText.numbered(one);
      lines = parts.length > 1 ? parts : _splitInline(one);
    } else {
      lines = [
        for (final line in raw)
          if (AnswerText.numbered(line) case final parts when parts.length > 2) ...parts else line,
      ];
    }
    final rows = <_Row>[];
    for (final line in lines) {
      final row = _Row(ktTrim(line), _indent(line), AnswerText.plain(line));
      final before = rows.lastOrNull;
      // "Title /" and its artist on the next line, or the other way round.
      if (before != null &&
          !row.marked &&
          !line.contains('\t') &&
          (_openEndRe.hasMatch(before.text) || _openStartRe.hasMatch(row.text)) &&
          before.text.length + row.text.length < _maxLine &&
          !before.text.contains('|') &&
          !row.text.contains('|')) {
        final both = '${before.raw} ${row.raw}';
        rows.last = _Row(both, before.indent, AnswerText.plain(both));
      } else {
        rows.add(row);
      }
    }
    return rows;
  }

  static int _indent(String line) {
    var i = 0;
    while (i < line.length && ktIsWhitespace(line.codeUnitAt(i))) {
      i++;
    }
    return i;
  }

  static final _numberRe = ktRegExp(r'^[（(\[【]?(\d{1,3})(?:[.)、:：）\]】．]|\s)');
  static final _openEndRe = ktRegExp(r'\S\s*(?:\s[–—-]|/|／|——)$');
  static final _openStartRe = ktRegExp(r'^(?:/|／|——)\s*\S');

  /// Tables: the cells under "title" and "artist", or the first two columns with words.
  static void _readTables(List<_Row> rows) {
    var i = 0;
    while (i < rows.length) {
      final ruled = i + 1 < rows.length && AnswerText.isTableRule(rows[i + 1].raw);
      final header = ruled ? AnswerText.openCells(rows[i].raw) : AnswerText.cells(rows[i].raw);
      if (header == null || header.length < 2) {
        i++;
        continue;
      }
      final from = ruled ? i + 2 : i + 1;
      var to = from;
      final body = <List<String>>[];
      while (to < rows.length) {
        final cells = ruled ? AnswerText.openCells(rows[to].raw) : AnswerText.cells(rows[to].raw);
        if (cells == null) break;
        body.add(cells);
        to++;
      }
      final columns = AnswerText.columns(header, body.isEmpty ? [header] : body);
      if (columns == null || (!ruled && !columns.named && body.isEmpty)) {
        i++;
        continue;
      }
      for (var n = i; n < to; n++) {
        rows[n].aside();
      }
      if (!ruled && !columns.named) rows[i].song = _songOfCells(rows[i], header, columns);
      for (final (n, cells) in body.indexed) {
        rows[from + n].song = _songOfCells(rows[from + n], cells, columns);
      }
      i = to;
    }
  }

  static TextSong? _songOfCells(_Row row, List<String> cells, AnswerColumns columns) {
    final title = clean(cells.elementAtOrNull(columns.title) ?? '');
    if (title == null) return null;
    final at = columns.artist;
    final cell = at == null ? null : cells.elementAtOrNull(at);
    final artist = cell == null ? null : clean(cell);
    if (artist == null && at == null) return _split(row.raw, title);
    return TextSong(
      title: _quoted(title)?.$1 ?? title,
      artist: artist,
      line: row.raw,
      ambiguous: !columns.named && artist != null,
    );
  }

  /// "Title: …" and "Artist: …", on one line or on lines of their own; other labels are about the song.
  static void _readFields(List<_Row> rows) {
    _Row? song;
    for (final row in rows) {
      if (row.read) {
        song = null;
        continue;
      }
      final fields = AnswerText.fields(clean(row.text, keepListWords: true) ?? '');
      if (fields.isEmpty) {
        song = row;
        continue;
      }
      final known = _songOfFields(row, fields);
      final artist = _field(fields, AnswerField.artist);
      final before = song;
      if (known != null) {
        row
          ..read = true
          ..song = known;
        song = row;
      } else if (artist != null &&
          before != null &&
          (before.song == null ? !before.pair : before.song!.artist == null)) {
        final cleaned = before.clean;
        final title = before.song?.title ?? (cleaned == null ? null : _quoted(cleaned)?.$1 ?? cleaned);
        row.aside();
        if (title != null) {
          before
            ..raw = '${before.raw}\n${row.raw}'
            ..read = true
            ..song = TextSong(title: title, artist: artist, line: before.raw, ambiguous: false);
          row.joined = true;
        }
      } else {
        row
          ..aside()
          ..name = _field(fields, AnswerField.listName);
      }
    }
  }

  /// The first of [fields] that is [field]; null when it is empty.
  static String? _field(List<(AnswerField, String)> fields, AnswerField field) {
    final value = fields.where((f) => f.$1 == field).firstOrNull?.$2;
    return value == null || value.isEmpty ? null : value;
  }

  static TextSong? _songOfFields(_Row row, List<(AnswerField, String)> fields) {
    final title = _field(fields, AnswerField.title);
    final name = title == null ? null : clean(title);
    if (name == null) return null;
    final artist = _field(fields, AnswerField.artist);
    if (artist == null) return _split(row.raw, name);
    return TextSong(title: _quoted(name)?.$1 ?? name, artist: artist, line: row.raw, ambiguous: false);
  }

  /// The line that names the order ("曲名 / アーティスト"), which is no song; true when the title comes first.
  static bool? _readOrder(List<_Row> rows) {
    for (final row in rows) {
      if (row.read || row.number != null) continue;
      final first = AnswerText.titleFirst(row.text);
      if (first == null) continue;
      row.aside();
      return first;
    }
    return null;
  }

  static final _commaRe = ktRegExp(r'^([^,，、]+)[,，、]\s*([^,，、]+)$');

  /// Two parts with a wide space between them ("夜の庭　白瀬ナギ").
  static final _gapRe = ktRegExp(r'^(.*?\S)(?:\u3000+|\s{2,})(\S(?:(?!\s{2}|\u3000).)*)$');

  /// Titles with a line of its own under each, which is the artist: under a number, or further in than its title.
  static void _joinArtists(List<_Row> rows, _Layout layout) {
    final open = rows.where((r) => !r.read && r.clean != null).toList();
    if (open.isEmpty) return;
    final edge = open.map((r) => r.indent).reduce((a, b) => a < b ? a : b);
    bool isTitle(_Row r) => layout.numbered ? r.number != null : r.marked && r.indent == edge;
    if (!layout.numbered && !open.any((r) => r.indent > edge)) return;
    final pairs = <(_Row, _Row)>[];
    var titles = 0;
    for (final (i, row) in rows.indexed) {
      if (row.read || !isTitle(row)) continue;
      titles++;
      final under = rows.elementAtOrNull(i + 1);
      if (under == null || isTitle(under) || under.read || !(layout.numbered || under.indent > edge)) continue;
      final name = under.clean;
      if (name == null) continue;
      if (!row.pair &&
          !under.pair &&
          !under.heading &&
          name.length <= _maxName &&
          !'.。!！?？:：'.contains(name[name.length - 1])) {
        pairs.add((row, under));
      }
    }
    if (pairs.length < 2 || pairs.length * 2 < titles) return;
    for (final (row, under) in pairs) {
      final title = row.clean;
      if (title == null) continue;
      row
        ..raw = '${row.raw}\n${under.raw}'
        ..read = true
        ..song = TextSong(title: title, artist: under.clean, line: row.raw, ambiguous: true);
      under
        ..aside()
        ..joined = true;
    }
  }

  /// The list's name: its first line when that reads as a heading; sentences before it are none.
  static String? _readTitle(List<_Row> rows) {
    if (rows.length <= 2) return null;
    for (final (i, row) in rows.indexed) {
      if (row.read) {
        if (row.song != null) return null;
        continue;
      }
      final head = clean(ktTrimEnd(ktTrim(row.text), ':：'), keepListWords: true);
      // "す。" is the end of the sentence before it, on a line of its own.
      final tail = head != null && row.number == null && head.endsWith('。') && head.length <= 6;
      if (head != null && (tail || AnswerText.isTalk(head, marked: row.marked, pair: row.pair))) {
        row.aside();
        continue;
      }
      final rest = rows.skip(i + 1).where((r) => !r.read || r.song != null).toList();
      if (head != null &&
          rest.length >= 2 &&
          (row.heading && !row.pair && row.number == null || _isHeading(row.text, head, rest))) {
        row.aside();
        return head;
      }
      // Noise (hashtags, a lone link) before the list's name is skipped; a song ends the search.
      if (row.clean != null) return null;
    }
    return null;
  }

  static TextSong? _songOf(_Row row, _Layout layout, TextSongRule rule) {
    final cleaned = row.clean;
    if (cleaned == null) return null;
    final s = row.marked ? _keepNumberInTitle(row.text, cleaned) : cleaned;
    if (AnswerText.isTalk(s, marked: row.marked, pair: _hasPair(s))) return null;
    if (rule == TextSongRule.wholeLine) return TextSong(title: s, artist: null, line: row.raw, ambiguous: false);
    final gap = layout.gaps ? _gapRe.firstMatch(row.text.replaceFirst(_markerRe, '')) : null;
    final pair = gap != null || layout.commas || _hasPair(s) || (layout.slashes && _slashed(s) != null);
    if (row.number == null && !pair) {
      if (row.text.endsWith(':') || row.text.endsWith('：') || row.heading) return null;
      // Between or after numbered songs: what is said about them.
      if (layout.numbered && (!row.marked || row.indent > 0)) return null;
    }
    if (gap != null) return _guessed(gap[1]!, gap[2]!, row.raw);
    if (layout.commas && !_hasPair(s)) {
      final m = _commaRe.firstMatch(s);
      if (m != null) return _guessed(m[1]!, m[2]!, row.raw);
    }
    if (row.bold case (final title, final rest)) {
      final said = clean(_trimArtist(rest));
      final artist = said == null ? null : _name(said);
      final bare = clean(title);
      if (bare != null) {
        final whole = _keepNumberInTitle('- $title', bare);
        if (artist != null && !_hasPair(whole) && artist.length <= _maxName) {
          return TextSong(title: whole, artist: artist, line: row.raw, ambiguous: !_byLeadRe.hasMatch(rest));
        }
      }
    }
    if (layout.slashes && _quoted(s) == null) {
      final parts = _slashed(s);
      if (parts != null) return TextSong(title: parts.$1, artist: parts.$2, line: row.raw, ambiguous: true);
    }
    final song = _split(row.raw, s);
    final artist = song.artist;
    return artist == null ? song : song.named(song.title, _name(artist));
  }

  static TextSong _guessed(String title, String artist, String line) =>
      TextSong(title: ktTrim(title), artist: ktTrim(artist), line: line, ambiguous: true);

  static final _byLeadRe = ktRegExp(r'(?i)^(?:by|[–—-]\s*by)\s');

  /// The artist without what an answer adds after it: "X – a dreamy tune from 2010", "X (2019)".
  static String _name(String artist) {
    final said = _saidRe.firstMatch(artist);
    final short = said != null && said.start > 0 ? artist.substring(0, said.start) : artist;
    final name = ktTrim(short.replaceAll(_yearRe, ''));
    return name.isEmpty ? artist : name;
  }

  static final _saidRe = ktRegExp(
    r'(?:\s[–—-]\s|:\s|：|。)(?:\S+\s+){3,}\S.*$|'
    r'(?:\s[–—-]\s|:\s|：|。)[^\s]*[\u3040-\u30ff\u3400-\u9fff][^\s]{11,}.*$',
  );
  static final _yearRe = ktRegExp(r'\s*[(（](?:19|20)\d{2}年?[)）]$');

  /// "1. 99 Nights": the line's own number is taken off, the title's stays
  /// ("(3) 03:45 …" is a number and a time). [cleaned] otherwise.
  static String _keepNumberInTitle(String text, String cleaned) {
    final own = _ownNumberRe.firstMatch(text);
    if (own == null) return cleaned;
    final rest = text.substring(own.end);
    final number = _titleNumberRe.firstMatch(rest)?[0];
    if (number == null || cleaned.startsWith(number)) return cleaned;
    final after = clean(rest.substring(number.length));
    return after == null ? cleaned : number + after;
  }

  static final _ownNumberRe = ktRegExp(r'^(?:[(（\[【]?\d{1,3}[.)、）\]】．]+\s*|[*•●▪-]\s+)');
  static final _titleNumberRe = ktRegExp(r'^\d{1,3}\s+(?=[\p{L}])');

  /// "Title/Artist" where the list's lines have slashes: at the spaced one, else the only one, else the last.
  static (String, String)? _slashed(String s) {
    final spaced = s.indexOf(' / ');
    final full = s.indexOf('／');
    // "Rain - AB/CD": the slash is a name's.
    if (spaced <= 0 && full <= 0 && _separated(s) != null && !_tightSlashRe.hasMatch(s)) return null;
    var at = spaced > 0 ? spaced + 1 : full;
    if (at <= 0) {
      at = s.lastIndexOf('/');
      if (at <= 0 || _betweenDigits(s, at)) return null;
    }
    final a = ktTrim(s.substring(0, at));
    final b = ktTrim(s.substring(at + 1));
    return a.isEmpty || b.isEmpty ? null : (a, b);
  }

  static final _digit = RegExp(r'\p{Nd}', unicode: true);

  static bool _betweenDigits(String s, int at) =>
      at > 0 && at + 1 < s.length && _digit.hasMatch(s[at - 1]) && _digit.hasMatch(s[at + 1]);

  static List<TextSong> _ordered(List<TextSong> songs, TextSongRule rule, bool? titleFirst) {
    final first = switch (rule) {
      TextSongRule.titleFirst => true,
      TextSongRule.artistFirst => false,
      _ => titleFirst,
    };
    if (first == null) return orient(songs);
    return [for (final s in songs) s.ambiguous ? (first ? s : s.swapped()).settled() : s];
  }

  // ── one line ──────────────────────────────────────────────────────────────

  static final _urlRe = ktRegExp(r'(?i)\b(?:https?://|www\.)\S+');
  static final _hashtagRe = ktRegExp(r'#[^#\s]+#?');

  /// Leading list markers: 1. 1) 1、 01 (1) [1] #1 - * • · ● ○ ▶ → ✓ and the like.
  static final _markerRe = ktRegExp(
    r'^(?:[\(\[（【]?\d{1,3}[\)\]）】]?[\.\)、:：\s]\s*|#\d{1,3}\s*|[-–—*•·●○◦▪▫■□►▶▷→➤✓✔☑️◆◇★☆♪♫♬]+\s*)+',
  );

  /// A time at either end: 0:00, 01:23, 1:02:03, (3:45), [03:45].
  static final _timeRe = ktRegExp(
    r'^[\(\[]?\d{1,2}:\d{2}(?::\d{2})?[\)\]]?\s*|\s*[\(\[]?\d{1,2}:\d{2}(?::\d{2})?[\)\]]?$',
  );

  /// Lines that are about the list, not in it.
  static final _noiseRe = ktRegExp(
    r'(?i)^(?:setlist|tracklist|track list|playlist|歌单|曲目|歌曲列表|推荐|分享|encore|安可)\s*[:：]?\s*$',
  );

  /// The wide space too, which a Japanese list has between its parts.
  static final _spacesRe = ktRegExp(r'[\s\u3000\u00a0]+');

  /// Text without URLs, hashtags, emoji, markers or times; null when nothing a song could be is left.
  static String? clean(String line, {bool keepListWords = false}) {
    var s = line.replaceAll(_urlRe, ' ').replaceAll(_hashtagRe, ' ');
    s = ktTrim(_stripEmoji(s)).replaceFirst(_markerRe, '');
    s = ktTrim(s).replaceAll(_timeRe, '');
    s = ktTrimChars(ktTrim(s.replaceAll(_spacesRe, ' ')), '"\'');
    if (s.isEmpty || s.length > _maxLine) return null;
    if (!keepListWords && ktMatches(_noiseRe, s)) return null;
    return ktHasLetterOrDigit(s) ? s : null;
  }

  /// A heading: ends with a colon; or is unnumbered, has none of a song
  /// line's separators, and most of the lines after it do have one (a list of
  /// bare titles keeps its first title).
  static bool _isHeading(String raw, String cleaned, List<_Row> rest) {
    final t = ktTrim(raw);
    if (t.endsWith(':') || t.endsWith('：')) return true;
    if (_markerRe.hasMatch(t)) return false;
    if (_hasPair(cleaned)) return false;
    final after = rest.where((r) => r.clean != null).toList();
    if (after.where((r) => r.number != null).length * 10 >= after.length * 8 && after.length >= 3) return true;
    return after.isNotEmpty && after.where((r) => r.pair || r.song?.artist != null).length * 2 > after.length;
  }

  static bool _hasPair(String s) =>
      _quoted(s) != null || _separated(s) != null || _byRe.hasMatch(s) || _colonRe.hasMatch(s);

  static final _quoteRe = ktRegExp(r'^[《「『“"](.+?)[》」』”"]\s*(.*)$');
  static final _quoteAfterRe = ktRegExp(r'^(.+?)\s*[《「『“"](.+?)[》」』”"]\s*$');
  static final _byRe = ktRegExp(r'(?i)^(.+?)\s+by\s+(.+)$');

  /// "歌手：歌名" — a full-width colon, or ": " with a space ("Re:Zero" is a title).
  static final _colonRe = ktRegExp(r'^([^:：]{1,40})(?::\s|：)\s*(.+)$');
  static final _sepRe = ktRegExp(r'^(.+?)\s*(?:\s[-–—]\s|\s/\s|\s\|\s|\s·\s|\s-|-\s|——|--|／|｜)\s*(.+)$');

  /// "晴天-周杰伦": an unspaced dash only between CJK text ("Spider-Man" stays one title).
  static final _tightDashRe = ktRegExp(
    r'^([^-]*[\u3040-\u30ff\u3400-\u9fff][^-]*)-([^-]*[\u3040-\u30ff\u3400-\u9fff][^-]*)$',
  );

  /// "夜の庭/白瀬ナギ": one unspaced slash with Chinese or Japanese on a side of it ("AC/DC" and "1/2の神話" stay whole).
  static final _tightSlashRe = ktRegExp(
    r'^([^/]*[\u3040-\u30ff\u3400-\u9fff][^/]*)/([^/]+)$|^([^/]*[^/\d])/([^/]*[\u3040-\u30ff\u3400-\u9fff][^/]*)$',
  );

  static (String, String)? _quoted(String s) {
    final m = _quoteRe.firstMatch(s);
    if (m != null) return (ktTrim(m[1]!), _trimArtist(m[2]!));
    // "周杰伦《晴天》": the artist before the quoted title
    final a = _quoteAfterRe.firstMatch(s);
    if (a != null) return (ktTrim(a[2]!), _trimArtist(a[1]!));
    return null;
  }

  static (String, String)? _separated(String s) {
    String? a;
    String? b;
    var m = _sepRe.firstMatch(s);
    if (m == null) {
      final tight = _tightDashRe.firstMatch(s);
      if (tight != null && !tight[1]!.endsWith(' ')) m = tight;
    }
    if (m != null) {
      (a, b) = (m[1], m[2]);
    } else {
      m = _tightSlashRe.firstMatch(s);
      if (m == null) return null;
      (a, b) = (m[1] ?? m[3], m[2] ?? m[4]);
    }
    final left = ktTrim(a ?? '');
    final right = ktTrim(b ?? '');
    return left.isEmpty || right.isEmpty ? null : (left, right);
  }

  static String _trimArtist(String s) {
    final t = ktTrimStart(ktTrim(s), '-–—/／|｜·:： ');
    return ktTrim(ktStartsWithIgnoreCase(t, 'by ') ? t.substring(3) : t);
  }

  static TextSong _split(String line, String s) {
    final q = _quoted(s);
    if (q != null) return TextSong(title: q.$1, artist: q.$2.isEmpty ? null : q.$2, line: line, ambiguous: false);
    final by = _byRe.firstMatch(s);
    if (by != null) return TextSong(title: ktTrim(by[1]!), artist: ktTrim(by[2]!), line: line, ambiguous: false);
    // "歌手：歌名" (only when the left side is short and has no separator of its own)
    final colon = _colonRe.firstMatch(s);
    if (colon != null) {
      final left = ktTrim(colon[1]!);
      if (_separated(left) == null) {
        return TextSong(title: ktTrim(colon[2]!), artist: left, line: line, ambiguous: false);
      }
    }
    final pair = _separated(s);
    if (pair != null) return TextSong(title: pair.$1, artist: pair.$2, line: line, ambiguous: true);
    return TextSong(title: s, artist: null, line: line, ambiguous: false);
  }

  // ── the whole list ────────────────────────────────────────────────────────

  /// "A - B" lines read title-first ("晴天 - 周杰伦", NetEase's own share
  /// text). A list where the left sides repeat and the right sides don't (a
  /// setlist: "Radiohead - Creep", "Radiohead - Karma Police") is
  /// artist-first: every ambiguous line is swapped.
  @visibleForTesting
  static List<TextSong> orient(List<TextSong> songs) {
    final pairs = songs.where((s) => s.ambiguous && s.artist != null).toList();
    if (pairs.length < 2) return songs;
    final leftRepeats = pairs.length - pairs.map((p) => p.title.toLowerCase()).toSet().length;
    final rightRepeats = pairs.length - pairs.map((p) => p.artist!.toLowerCase()).toSet().length;
    if (leftRepeats <= rightRepeats) return songs;
    return [for (final s in songs) s.ambiguous && s.artist != null ? s.swapped() : s];
  }

  static String _stripEmoji(String s) {
    final out = StringBuffer();
    for (final c in s.runes) {
      // Supplementary symbols and pictographs (emoji), dingbats and misc symbols, variation selectors and the
      // zero-width joiner; CJK extensions and other letters stay.
      if ((c >= 0x1F000 && c <= 0x1FAFF) || (c >= 0x2600 && c <= 0x27BF) || c == 0xFE0F || c == 0x200D || c == 0x20E3) {
        continue;
      }
      out.writeCharCode(c);
    }
    return out.toString();
  }

  static final _inlineSepRe = RegExp('[、；;，,]');

  /// One line holding the whole list ("晴天 - 周杰伦、红豆 - 王菲"): split on
  /// 、；; and commas when every part then names a song and its artist (a
  /// sentence with a comma stays one line).
  static List<String> _splitInline(String line) {
    final parts = line.split(_inlineSepRe).map(ktTrim).where((p) => p.isNotEmpty).toList();
    bool named(String p) {
      final c = clean(p);
      return c != null && _hasPair(c);
    }

    return parts.length >= 2 && parts.every(named) ? parts : [line];
  }
}

/// One line of the text while it is read.
class _Row {
  _Row(this.raw, this.indent, PlainLine plain) : text = plain.text, heading = plain.heading, bold = plain.bold;

  String raw;
  final int indent;
  final String text;
  final bool heading;
  final (String, String)? bold;

  /// Cleaned: null when the line holds nothing a song could be.
  late final String? clean = TextSongListParser.clean(text);
  late final bool marked = TextSongListParser._markerRe.hasMatch(text);
  late final int? number = switch (TextSongListParser._numberRe.firstMatch(text)?[1]) {
    final String n => int.parse(n),
    null => null,
  };
  late final bool pair = clean != null && TextSongListParser._hasPair(clean!);
  TextSong? song;

  /// Already known for what it is: a song, or a line about the list.
  bool read = false;

  /// Part of the line before it.
  bool joined = false;

  /// The list's name, when this line gives it.
  String? name;

  void aside() {
    read = true;
    song = null;
  }
}

/// What the lines have in common: whether they are numbered, and what stands between title and artist.
class _Layout {
  const _Layout({required this.numbered, required this.slashes, required this.gaps, required this.commas});

  factory _Layout.of(Iterable<_Row> rows, {required bool ordered}) {
    final numbers = [for (final r in rows) ?r.number];
    var rising = 0;
    for (var i = 1; i < numbers.length; i++) {
      if (numbers[i] == numbers[i - 1] + 1 || numbers[i] == 1) rising++;
    }
    final songs = rows
        .where(
          (r) => r.clean != null && !(r.number == null && AnswerText.isTalk(r.clean!, marked: r.marked, pair: r.pair)),
        )
        .toList();
    final slashed = songs.where((r) => TextSongListParser._slashed(r.clean!) != null).length;
    final gapped = songs.where((r) => ktMatches(TextSongListParser._gapRe, r.text) && !r.pair).length;
    final commas = ordered ? songs.where((r) => !r.pair && ktMatches(TextSongListParser._commaRe, r.clean!)).length : 0;
    return _Layout(
      numbered: numbers.length >= 3 && rising * 2 >= numbers.length,
      slashes: slashed >= 2 && slashed * 10 >= songs.length * 7,
      gaps: gapped >= 2 && gapped * 10 >= songs.length * 6,
      // Only under a line that says "Title, Artist": a comma is a title's or a name's else.
      commas: ordered && commas * 10 >= songs.length * 7,
    );
  }

  final bool numbered;
  final bool slashes;
  final bool gaps;
  final bool commas;
}
