/// How a query meets a result row of several names: a song's title, artist and
/// album, an album's name and artist (:shared search/SearchRowMatch.kt, ported
/// against golden/memory-search.json and golden/search-storefront.json). Notes
/// and reviews are not rows: they are met by the whole query as typed
/// ([SearchQuery.match]), so one common word of it doesn't bring up everything
/// written.
///
/// - A row holds the query when every typed word is somewhere in it, in any
///   order and in any of its names ("blinding lights weeknd"). Words of up to
///   three letters must start a word ("in" isn't in "blinding"); longer ones,
///   and words in scripts written without spaces, may be anywhere. Punctuation
///   only separates words, and "&" is "and".
/// - A row is named by the query ([MatchStrength.exact] on its own name) when
///   the query is its title, or its title and words of its artist or album.
///   What a title has in brackets or after " - " (Live, Remastered, a subtitle)
///   may be left out, so an original kept as "Song (Remastered 2011)" is no
///   weaker than a cover called "Song".
library;

import '../notes/note_markup.dart' show isLetterOrDigit;
import 'search_match.dart';

/// A name as rows are compared: its words, one space between; the folded text itself when it has none ("!!!").
final class _RowName {
  _RowName(this._raw);

  final String? _raw;

  late final String _folded = _raw == null ? '' : FoldedText.of(_raw).text;
  late final String text = wordsText(_folded);

  /// [text] without brackets and what follows " - "; the same when nothing is left, or nothing was there.
  late final String bare = () {
    final cut = _withoutNotes(_folded);
    if (cut.length == _folded.length) return text;
    final words = wordsText(cut);
    return words.isEmpty ? text : words;
  }();
}

extension SearchRowMatch on SearchQuery {
  /// Whether every word typed is somewhere in [fields] together.
  bool holds(List<String?> fields) {
    if (isBlank) return false;
    final names = [for (final f in fields) _RowName(f)];
    return names.any((n) => locate(n.text, words) >= 0) || _holdsWords(names);
  }

  /// How well this met a row called [name], with [context] (its artist, album, owner) around it.
  SearchScore scoreRow(String? name, [List<String?> context = const []]) {
    if (isBlank) return SearchScore.none;
    final title = _RowName(name);
    final around = [for (final c in context) _RowName(c)];
    if (_isNamed(title, around)) return const SearchScore(MatchTier.primary, MatchStrength.exact);
    final at = locate(title.text, words);
    if (at >= 0) return SearchScore(MatchTier.primary, strengthAt(title.text, at, words.length));
    var met = MatchStrength.none;
    for (final n in around) {
      final start = locate(n.text, words);
      if (start < 0) continue;
      final strength = strengthAt(n.text, start, words.length);
      if (strength.index > met.index) met = strength;
    }
    if (met != MatchStrength.none) return SearchScore(MatchTier.secondary, met);
    if (_holdsWords([title])) return const SearchScore(MatchTier.primary, MatchStrength.contains);
    if (_holdsWords([title, ...around])) return const SearchScore(MatchTier.secondary, MatchStrength.contains);
    return SearchScore.none;
  }

  /// Whether this is [name] in full; [name]'s bracketed notes may be missing.
  bool isTitle(String? name) => !isBlank && _isNamed(_RowName(name), const []);

  /// Whether this is the artist [name] in full, a leading "the" aside ("beatles").
  bool isArtist(String? name) => !isBlank && _withoutThe(_RowName(name).text) == _withoutThe(words);

  /// Whether [credit] ("Queen & Adam Lambert") has this as one of its names.
  bool isCredited(String? credit) => _holdsWord(_RowName(credit).text, _withoutThe(words));

  bool _isNamed(_RowName title, List<_RowName> around) =>
      title.text == words ||
      title.bare == words ||
      _isTitleAndMore(title.text, around) ||
      (title.bare != title.text && _isTitleAndMore(title.bare, around));

  /// The query is [title] with other words before or after it, all of them in [around].
  bool _isTitleAndMore(String title, List<_RowName> around) {
    if (title.isEmpty || around.isEmpty || title.length >= words.length) return false;
    final at = locate(words, title);
    if (at < 0) return false;
    final before = words.substring(0, at).split(' ');
    final after = words.substring(at + title.length).split(' ');
    // Cut out of a longer word: only where a script without spaces allows it
    // ("周杰伦七里香"), and into two characters or more each side, or it means nothing.
    if (before.last.isNotEmpty && !_canPart(before.last, title)) return false;
    if (after.first.isNotEmpty && !_canPart(title, after.first)) return false;
    return [...before, ...after].every((word) => word.isEmpty || around.any((n) => _holdsWord(n.text, word)));
  }

  bool _holdsWords(List<_RowName> names) =>
      wordList.every((word) => names.any((n) => _holdsWord(n.text, word)) || _isTwoNames(word, names));
}

String _withoutThe(String words) => words.startsWith('the ') ? words.substring(4) : words;

bool _canPart(String left, String right) =>
    left.length >= 2 &&
    right.length >= 2 &&
    (_isUnspaced(left.codeUnitAt(left.length - 1)) || _isUnspaced(right.codeUnitAt(0)));

/// An unspaced word that is two names run together ("周杰伦七里香"): two characters or more of each, in different fields.
bool _isTwoNames(String word, List<_RowName> names) {
  if (names.length < 2 || word.length < 4 || !word.codeUnits.any(_isUnspaced)) return false;
  for (var cut = 2; cut <= word.length - 2; cut++) {
    if (isNonSpacingMark(word.codeUnitAt(cut))) continue;
    final head = word.substring(0, cut);
    final tail = word.substring(cut);
    for (final a in names) {
      if (!_holdsWord(a.text, head)) continue;
      if (names.any((b) => !identical(a, b) && _holdsWord(b.text, tail))) return true;
    }
  }
  return false;
}

/// Whether [word] is in [text]: where a word starts, or anywhere for a longer word or an unspaced script.
bool _holdsWord(String text, String word) {
  if (word.isEmpty) return false;
  final at = locate(text, word);
  if (at <= 0) return at == 0;
  final before = text.codeUnitAt(at - 1);
  return word.length > _shortWord || _isUnspaced(word.codeUnitAt(0)) || _isUnspaced(before) || before == 0x20;
}

/// Scripts written without spaces between words: Thai and Lao, and everything from the CJK blocks up.
bool _isUnspaced(int c) => c >= 0x2E80 || (c >= 0x0E00 && c <= 0x0EFF);

/// [folded]'s words with one space between them ("&" is "and"); [folded] itself when it has none.
String wordsText(String folded) {
  final out = StringBuffer();
  var gap = false;
  for (var i = 0; i < folded.length; i++) {
    final c = folded.codeUnitAt(i);
    if (c == 0x26) {
      if (out.isNotEmpty) out.write(' ');
      out.write('and');
      gap = true;
      continue;
    }
    if (!_isWordUnit(c)) {
      gap = out.isNotEmpty;
      continue;
    }
    if (gap) out.write(' ');
    gap = false;
    out.writeCharCode(c);
  }
  return out.isEmpty ? folded : out.toString();
}

final _wordUnits = <int, bool>{};

bool _isWordUnit(int c) {
  if (c < 0x80) return isLetterOrDigit(c);
  if (c >= 0xD800 && c <= 0xDFFF) return true;
  return _wordUnits[c] ??= isLetterOrDigit(c) || isNonSpacingMark(c);
}

/// [folded] without its bracketed parts, up to a " - ".
String _withoutNotes(String folded) {
  final dash = folded.indexOf(' - ');
  final head = dash > 0 ? folded.substring(0, dash) : folded;
  final out = StringBuffer();
  var depth = 0;
  for (var i = 0; i < head.length; i++) {
    final c = head.codeUnitAt(i);
    if (_opening.contains(c)) {
      depth++;
    } else if (_closing.contains(c)) {
      if (depth > 0) depth--;
    } else if (depth == 0) {
      out.writeCharCode(c);
    }
  }
  return out.toString();
}

final _opening = '([【'.codeUnits;
final _closing = ')]】'.codeUnits;

/// Words up to this long are too common inside others to count there.
const _shortWord = 3;
