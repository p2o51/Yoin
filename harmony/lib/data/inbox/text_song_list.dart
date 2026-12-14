/// Inbox phase 1 (#yoin:#120, "纯文本拆歌单"): a song list typed or pasted as
/// plain text — a friend's recommendations in a chat, a concert setlist, a
/// post's track list — split into songs on the device, by local rules only
/// (no model, no network). The Dart port of :shared's YoinTextSongList
/// (shared/src/commonMain/kotlin/com/gpo/yoin/shared/openin/YoinTextSongList.kt);
/// test/data/inbox/inbox_parsers_golden_test.dart replays the Kotlin's answers
/// (golden/inbox-parsers.json).
///
/// Java's regex is matched rule for rule: `\s` is ASCII whitespace there (not
/// JS's Unicode set) and `\b` takes any letter or digit as a word character.
library;

import 'package:flutter/foundation.dart';

import '../openin/kotlin_text.dart';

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

/// What a block of text reads as: an optional heading (the playlist's name) and its songs, in order.
@immutable
final class TextSongList {
  const TextSongList({required this.title, required this.songs, this.markedLines = 0});

  final String? title;
  final List<TextSong> songs;

  /// How many of the lines were numbered or bulleted ("1.", "•", "-").
  final int markedLines;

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

  // Java's `\s` and `\S` (ASCII), spelled out for Dart's regex.
  static const _ws = r'[\t\n\x0B\f\r ]';
  static const _nonWs = r'[^\t\n\x0B\f\r ]';

  /// Reads [text]; never throws. A single line with list separators (、；; |) is split on them.
  static TextSongList parse(String text) {
    final raw = text
        .replaceAll('\r\n', '\n')
        .replaceAll('\r', '\n')
        .split('\n')
        .map(ktTrim)
        .where((l) => l.isNotEmpty)
        .toList();
    final lines = raw.length == 1 ? _splitInline(raw[0]) : raw;
    String? title;
    var marked = 0;
    final songs = <TextSong>[];
    for (final (i, line) in lines.indexed) {
      // The first line, when it reads as a heading and songs follow it: the list's name ("Setlist:" too).
      if (i == 0 && lines.length > 2) {
        final head = clean(ktTrimEnd(ktTrim(line), ':：'), keepListWords: true);
        if (head != null && _isHeading(line, head, lines.sublist(1))) {
          title = head;
          continue;
        }
      }
      final cleaned = clean(line);
      if (cleaned == null) continue;
      if (_markerRe.hasMatch(ktTrim(line))) marked++;
      final song = _split(ktTrim(line), cleaned);
      songs.add(song);
      if (songs.length >= TextSongList.maxSongs) break;
    }
    return TextSongList(title: title, songs: orient(songs), markedLines: marked);
  }

  // ── one line ──────────────────────────────────────────────────────────────

  /// `(?i)\b(?:https?://|www\.)\S+` with Java's `\b` (letters and digits of any script are word characters).
  static final _urlRe = RegExp(
    r'(?<![\p{L}\p{Nd}_])(?:https?://|www\.)'
    '$_nonWs+',
    caseSensitive: false,
    unicode: true,
  );
  static final _hashtagRe = RegExp('#[^#\\t\\n\\x0B\\f\\r ]+#?');

  /// Leading list markers: 1. 1) 1、 01 (1) [1] #1 - * • · ● ○ ▶ → ✓ and the like.
  static final _markerRe = RegExp(
    '^(?:[\\(\\[（【]?\\d{1,3}[\\)\\]）】]?[\\.\\)、:：\\t\\n\\x0B\\f\\r ]$_ws*|#\\d{1,3}$_ws*|'
    '[-–—*•·●○◦▪▫■□►▶▷→➤✓✔☑️◆◇★☆♪♫♬]+$_ws*)+',
  );

  /// A time at either end: 0:00, 01:23, 1:02:03, (3:45), [03:45].
  static final _timeRe = RegExp(
    '^[\\(\\[]?\\d{1,2}:\\d{2}(?::\\d{2})?[\\)\\]]?$_ws*|$_ws*[\\(\\[]?\\d{1,2}:\\d{2}(?::\\d{2})?[\\)\\]]?\$',
  );

  /// Lines that are about the list, not in it.
  static final _noiseRe = RegExp(
    '^(?:setlist|tracklist|track list|playlist|歌单|曲目|歌曲列表|推荐|分享|encore|安可)$_ws*[:：]?$_ws*\$',
    caseSensitive: false,
  );

  static final _spaces = RegExp('$_ws+');
  static final _letterOrDigit = RegExp(r'[\p{L}\p{Nd}]', unicode: true);

  /// Text without URLs, hashtags, emoji, markers or times; null when nothing a song could be is left.
  @visibleForTesting
  static String? clean(String line, {bool keepListWords = false}) {
    var s = line.replaceAll(_urlRe, ' ');
    s = s.replaceAll(_hashtagRe, ' ');
    s = _stripEmoji(s);
    s = ktTrim(s).replaceFirst(_markerRe, '');
    s = _replaceTimes(ktTrim(s));
    s = _trimChars(ktTrim(s.replaceAll(_spaces, ' ')), '"\'');
    if (s.isEmpty || s.length > _maxLine) return null;
    if (!keepListWords && _matchesWhole(_noiseRe, s)) return null;
    var any = false;
    for (var i = 0; i < s.length; i++) {
      if (_letterOrDigit.hasMatch(s[i])) {
        any = true;
        break;
      }
    }
    if (!any) return null;
    return s;
  }

  /// Kotlin `Regex.replace` over both alternatives of [_timeRe] (non-overlapping, left to right).
  static String _replaceTimes(String s) => s.replaceAll(_timeRe, '');

  static bool _matchesWhole(RegExp re, String s) {
    final m = re.firstMatch(s);
    return m != null && m.start == 0 && m.end == s.length;
  }

  /// Kotlin `trim(*chars)`.
  static String _trimChars(String s, String chars) {
    var start = 0;
    var end = s.length;
    while (start < end && chars.contains(s[start])) {
      start++;
    }
    while (end > start && chars.contains(s[end - 1])) {
      end--;
    }
    return s.substring(start, end);
  }

  /// Kotlin `trimStart(*chars)`.
  static String _trimStartChars(String s, String chars) {
    var start = 0;
    while (start < s.length && chars.contains(s[start])) {
      start++;
    }
    return s.substring(start);
  }

  /// A heading: ends with a colon; or is unnumbered, has none of a song
  /// line's separators, and most of the lines after it do have one (a list of
  /// bare titles keeps its first title).
  static bool _isHeading(String raw, String cleaned, List<String> rest) {
    final t = ktTrim(raw);
    if (t.endsWith(':') || t.endsWith('：')) return true;
    if (_markerRe.hasMatch(t)) return false;
    if (_hasPair(cleaned)) return false;
    final after = [for (final l in rest) ?clean(l)];
    return after.isNotEmpty && after.where(_hasPair).length * 2 > after.length;
  }

  static bool _hasPair(String s) =>
      _quoted(s) != null || _separated(s) != null || _byRe.hasMatch(s) || _colonRe.hasMatch(s);

  static final _quoteRe = RegExp('^[《「『“"](.+?)[》」』”"]$_ws*(.*)\$');
  static final _quoteAfterRe = RegExp('^(.+?)$_ws*[《「『“"](.+?)[》」』”"]$_ws*\$');
  static final _byRe = RegExp('^(.+?)$_ws+by$_ws+(.+)\$', caseSensitive: false);

  /// "歌手：歌名" — a full-width colon, or ": " with a space ("Re:Zero" is a title).
  static final _colonRe = RegExp('^([^:：]{1,40})(?::$_ws|：)$_ws*(.+)\$');
  static final _sepRe = RegExp(
    '^(.+?)$_ws*(?:$_ws[-–—]$_ws|$_ws/$_ws|$_ws\\|$_ws|$_ws·$_ws|$_ws-|-$_ws|——|--|／|｜)$_ws*(.+)\$',
  );

  /// "晴天-周杰伦": an unspaced dash only between CJK text ("Spider-Man" stays one title).
  static final _tightDashRe = RegExp(r'^([^-]*[぀-ヿ㐀-鿿][^-]*)-([^-]*[぀-ヿ㐀-鿿][^-]*)$');

  static (String, String)? _quoted(String s) {
    final m = _quoteRe.firstMatch(s);
    if (m != null) return (ktTrim(m.group(1)!), _trimArtist(m.group(2)!));
    // "周杰伦《晴天》": the artist before the quoted title
    final a = _quoteAfterRe.firstMatch(s);
    if (a != null) return (ktTrim(a.group(2)!), _trimArtist(a.group(1)!));
    return null;
  }

  static (String, String)? _separated(String s) {
    var m = _sepRe.firstMatch(s);
    if (m == null) {
      final tight = _tightDashRe.firstMatch(s);
      if (tight != null && !tight.group(1)!.endsWith(' ')) m = tight;
    }
    if (m == null) return null;
    final a = ktTrim(m.group(1)!);
    final b = ktTrim(m.group(2)!);
    return a.isEmpty || b.isEmpty ? null : (a, b);
  }

  static String _trimArtist(String s) {
    final t = _trimStartChars(ktTrim(s), '-–—/／|｜·:： ');
    return ktTrim(ktStartsWithIgnoreCase(t, 'by ') ? t.substring(3) : t);
  }

  static TextSong _split(String line, String s) {
    final q = _quoted(s);
    if (q != null) {
      return TextSong(title: q.$1, artist: q.$2.isEmpty ? null : q.$2, line: line, ambiguous: false);
    }
    final by = _byRe.firstMatch(s);
    if (by != null) {
      return TextSong(title: ktTrim(by.group(1)!), artist: ktTrim(by.group(2)!), line: line, ambiguous: false);
    }
    // "歌手：歌名" (only when the left side is short and has no separator of its own)
    final colon = _colonRe.firstMatch(s);
    if (colon != null) {
      final left = ktTrim(colon.group(1)!);
      if (_separated(left) == null) {
        return TextSong(title: ktTrim(colon.group(2)!), artist: left, line: line, ambiguous: false);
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
    var i = 0;
    while (i < s.length) {
      final c = s.codeUnitAt(i);
      if (c >= 0xD800 && c <= 0xDBFF && i + 1 < s.length) {
        final cp = ((c - 0xD800) << 10) + (s.codeUnitAt(i + 1) - 0xDC00) + 0x10000;
        // Supplementary symbols and pictographs (emoji): dropped; CJK extensions and other letters kept.
        if (cp < 0x1F000 || cp > 0x1FAFF) {
          out.writeCharCode(c);
          out.writeCharCode(s.codeUnitAt(i + 1));
        }
        i += 2;
        continue;
      }
      // Dingbats / misc symbols, variation selectors and the zero-width joiner.
      if ((c >= 0x2600 && c <= 0x27BF) || c == 0xFE0F || c == 0x200D || c == 0x20E3) {
        i++;
        continue;
      }
      out.writeCharCode(c);
      i++;
    }
    return out.toString();
  }

  /// One line holding the whole list ("晴天 - 周杰伦、红豆 - 王菲"): split on
  /// 、；; and commas when every part then names a song and its artist (a
  /// sentence with a comma stays one line).
  static List<String> _splitInline(String line) {
    final parts = line.split(RegExp('[、；;，,]')).map(ktTrim).where((p) => p.isNotEmpty).toList();
    if (parts.length >= 2 &&
        parts.every((p) {
          final c = clean(p);
          return c != null && _hasPair(c);
        })) {
      return parts;
    }
    return [line];
  }
}
