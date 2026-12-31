/// A model's names weighed against where they sit in the picture. A model
/// names text that is in the picture but is no song (a post's username, a
/// footer listing artists, one misread glyph), and skips a playlist's "Intro"
/// row as if it were a heading. A list's songs sit as rows of the same shape:
/// the title, and its artist under it (or beside it). Names that don't are
/// kept only if a search finds them; rows of that shape the model left out are
/// put back. The Dart port of :shared's ModelRows.kt.
library;

import 'dart:math' as math;

import '../../transfer/track_matcher.dart';
import 'image_text.dart';
import 'song_candidates.dart';

/// Where a name's title and artist were read; [stacked]: the artist under the title.
typedef _Row = ({int title, int artist, bool stacked});

abstract final class ModelRows {
  static const _brackets = [
    ('《', '》'), ('「', '」'), ('『', '』'), ('“', '”'), ('"', '"'), ('〈', '〉'), ('＂', '＂'), ('【', '】'), ('‘', '’'), //
  ];
  static const _nearly = 0.7;
  static const _maxTitle = 60;

  /// [names] (a model's, in its order) settled against [text]: a name marked
  /// [SongCandidate.doubtful] when it isn't bracketed in the text and isn't a
  /// row of its own (title, artist under or beside it), and it is one
  /// character, or the picture's other names are such rows, or it has no
  /// artist while others have one or are bracketed. Rows shaped like the
  /// names' rows that the model left out are put back in their place, and so
  /// are the rows the rules read of the same list: of its [chart] when two of
  /// its rows are among the names, and of [others] those in line with the
  /// names' rows. At most [limit], the doubtful ones left out first.
  static List<SongCandidate> settle(
    OcrText text,
    List<SongCandidate> names, {
    List<SongCandidate> chart = const [],
    List<SongCandidate> others = const [],
    int limit = CombinedExtractor.maxCandidates,
  }) {
    final lines = text.lines;
    if (names.isEmpty) return const [];
    final rows = [for (final n in names) _rowOf(lines, n)];
    final shaped = rows.nonNulls.toList();
    final listLike = shaped.length >= 2;
    final someArtist = names.any((n) => n.artist != null);
    // A post that brackets its song (《了不起的女孩》) says which words are one, whether the model gave it an artist
    // or not: a name with no artist beside it is as doubtful as beside one with an artist (the poster's username).
    final someBracketed = names.any((n) => bracketedIn(text.text, n.title));
    // Each name with the line it sits at (its title's), to put the rows left out in their place.
    final settled = <(SongCandidate, int?)>[
      for (final (k, name) in names.indexed)
        (
          rows[k] == null &&
                  !bracketedIn(text.text, name.title) &&
                  (_letters(name.title).length == 1 ||
                      listLike ||
                      ((someArtist || someBracketed) && name.artist == null))
              ? name.copyWith(doubtful: true)
              : name,
          rows[k]?.title ?? (name.lines.isEmpty ? null : name.lines.reduce(math.min)),
        ),
    ];
    void putBack(List<SongCandidate> rows) {
      for (final row in rows) {
        final at = row.lines.first;
        final before = settled.indexWhere((s) => s.$2 != null && s.$2! > at);
        // Another song of the same title: the lines are this row's, not both's.
        for (var i = 0; i < settled.length; i++) {
          final (name, line) = settled[i];
          if (_letters(name.title) != _letters(row.title)) continue;
          settled[i] = (
            name.copyWith(
              lines: [
                for (final l in name.lines)
                  if (!row.lines.contains(l)) l,
              ],
            ),
            line,
          );
        }
        settled.insert(before < 0 ? settled.length : before, (row, at));
      }
    }

    final charted = _leftOut(names, chart);
    final ruled = [
      if (chart.length - charted.length >= 2) ...charted,
      ..._leftOut(names, [
        for (final o in others)
          if (o.artist != null && _inLine(lines, o, shaped)) o,
      ]),
    ];
    putBack(ruled);
    final stacked = shaped.where((r) => r.stacked).toList();
    if (stacked.length >= 2) putBack(_skippedRows(lines, [...names, ...ruled], stacked));
    final unique = distinctSongs(settled.map((s) => s.$1));
    while (unique.length > limit) {
      final drop = unique.lastIndexWhere((c) => c.doubtful);
      if (drop < 0) break;
      unique.removeAt(drop);
    }
    return unique.take(limit).toList();
  }

  /// Where [name] sits as a row: its title a line of its own, its artist one under it or beside it.
  static _Row? _rowOf(List<OcrLine> lines, SongCandidate name) {
    final artist = name.artist;
    if (artist == null) return null;
    final t = _letters(name.title);
    final a = _letters(artist);
    for (var i = 0; i < lines.length; i++) {
      // "晴天 - 周杰伦" read as one line.
      final whole = _letters(lines[i].text);
      if (whole.isNotEmpty && (whole == t + a || whole == a + t)) return (title: i, artist: i, stacked: false);
      if (!_matches(lines[i].text, name.title)) continue;
      for (var j = 0; j < lines.length; j++) {
        if (j == i || !_matches(lines[j].text, artist, leading: true)) continue;
        if (_under(lines[i], lines[j])) return (title: i, artist: j, stacked: true);
        if (_beside(lines[i], lines[j])) return (title: i, artist: j, stacked: false);
      }
    }
    return null;
  }

  /// Those of [rows] that none of [names] is: each name is one row, the one most like it.
  static List<SongCandidate> _leftOut(List<SongCandidate> names, List<SongCandidate> rows) {
    final named = <int>{};
    final told = <int>{};
    final pairs = [
      for (var n = 0; n < names.length; n++)
        for (var r = 0; r < rows.length; r++)
          if (_likeness(names[n], rows[r]) case final l when l >= _nearly) (n, r, l),
    ];
    for (final (n, r, _) in stableSortedBy<(int, int, double)>(pairs, (p) => p.$3, descending: true)) {
      if (named.contains(n) || told.contains(r)) continue;
      named.add(n);
      told.add(r);
    }
    return [
      for (final (r, row) in rows.indexed)
        if (!told.contains(r)) row,
    ];
  }

  /// How alike a [name] and a [row] are: 2 for the same title and artist (either way round), 1.5 for the same title.
  static double _likeness(SongCandidate name, SongCandidate row) {
    final title = _letters(name.title);
    final artist = _letters(name.artist ?? '');
    final rowTitle = _letters(row.title);
    final rowArtist = _letters(row.artist ?? '');
    if (title == rowTitle && artist == rowArtist || title == rowArtist && artist == rowTitle) return 2;
    if (title == rowTitle) return 1.5;
    return math.max(
      TrackMatcher.similarity(title + artist, rowTitle + rowArtist),
      TrackMatcher.similarity(title + artist, rowArtist + rowTitle),
    );
  }

  /// Whether [name] begins where the titles of two of [rows] or more do, in letters as tall.
  static bool _inLine(List<OcrLine> lines, SongCandidate name, List<_Row> rows) {
    if (rows.length < 2 || name.lines.isEmpty || name.lines.first >= lines.length) return false;
    final line = lines[name.lines.first];
    final height = _median([for (final r in rows) lines[r.title].height]);
    return _asTall(line.height, height) &&
        (line.left - _median([for (final r in rows) lines[r.title].left])).abs() <= height;
  }

  /// Rows the model left out ("Intro" over 洛天依): a line aligned with the
  /// named rows' titles and as tall, with a line as tall as their artists
  /// under it, neither one a named row's nor noise.
  static List<SongCandidate> _skippedRows(List<OcrLine> lines, List<SongCandidate> names, List<_Row> rows) {
    final used = {
      for (final r in rows) ...[r.title, r.artist],
      for (var i = 0; i < lines.length; i++)
        if (names.any((n) => _matches(lines[i].text, n.title))) i,
    };
    final titleHeight = _median([for (final r in rows) lines[r.title].height]);
    final artistHeight = _median([for (final r in rows) lines[r.artist].height]);
    final titleLeft = _median([for (final r in rows) lines[r.title].left]);
    final found = <SongCandidate>[];
    bool dull(String s) => ImageNoise.isNoise(s) || ImageNoise.isJunk(s);
    for (var i = 0; i < lines.length; i++) {
      if (used.contains(i)) continue;
      final title = lines[i];
      if (!_asTall(title.height, titleHeight) || (title.left - titleLeft).abs() > titleHeight) continue;
      var j = i + 1;
      while (j < lines.length && (used.contains(j) || !_under(title, lines[j]))) {
        j++;
      }
      if (j >= lines.length || !_asTall(lines[j].height, artistHeight)) continue;
      final t = title.text.trim();
      final a = lines[j].text.trim();
      if (t.length > _maxTitle || dull(t) || dull(a)) continue;
      found.add(SongCandidate(t, a, CandidateRule.model, lines: [i, j]));
      used.addAll([i, j]);
    }
    return found;
  }

  /// [artist] under [title]: below it, not far, and lined up with it (by its start, or centred under it).
  static bool _under(OcrLine title, OcrLine artist) =>
      artist.top >= title.top + title.height ~/ 2 &&
      artist.top - title.bottom <= title.height * 3 ~/ 2 &&
      ((artist.left - title.left).abs() <= title.height || (_center(artist) - _center(title)).abs() <= title.height);

  /// [artist] beside [title] on its row, after it.
  static bool _beside(OcrLine title, OcrLine artist) =>
      (title.centerY - artist.centerY).abs() <= math.min(title.height, artist.height) / 2 &&
      artist.left >= title.right - title.height;

  static int _center(OcrLine line) => (line.left + line.right) ~/ 2;

  static bool _asTall(int height, int reference) => height * 5 >= reference * 4 && height * 4 <= reference * 5;

  static int _median(List<int> values) => (values..sort())[values.length ~/ 2];

  static final _digits = RegExp(r'^\p{Nd}*$', unicode: true);

  /// Whether [line] is [name] (case, width, spacing and marks aside): the
  /// same letters, give or take a number before or after it, or nearly the
  /// same. [leading]: or the line starts with it ("周杰伦 · 叶惠美").
  static bool _matches(String line, String name, {bool leading = false}) {
    final l = _letters(line);
    final n = _letters(name);
    if (n.isEmpty) return false;
    if (l == n) return true;
    if (leading && n.length >= 2 && l.startsWith(n)) return true;
    if (l.startsWith(n) && _digits.hasMatch(l.substring(n.length))) return true;
    if (l.endsWith(n) && _digits.hasMatch(l.substring(0, l.length - n.length))) return true;
    return n.length >= 3 && TrackMatcher.similarity(l, n) >= _nearly;
  }

  /// Whether [text] puts [title] in brackets or quotes (《糸》).
  static bool bracketedIn(String text, String title) {
    final folded = ImageNoise.fold(text);
    final t = ImageNoise.fold(title);
    return t.isNotEmpty && _brackets.any((b) => folded.contains(ImageNoise.fold(b.$1 + t + b.$2)));
  }

  static String _letters(String text) => ImageNoise.letters(text);
}
