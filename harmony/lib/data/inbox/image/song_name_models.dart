/// Song names out of a picture's text by a language model (YOI-97, 51's
/// 2026-12-16 call; Android data/inbox/image/SongNameModels.kt): the text read
/// on the device goes to a model, never the picture. Android asks Gemini Nano
/// on the device first; HarmonyOS has no on-device model open to apps, so it
/// asks the AI service the listener set up in Settings, else Yoin's own rules
/// ([RuleSongExtractor]). What a model names is only a candidate, looked for
/// in the accounts like any other.
library;

import 'dart:async';
import 'dart:convert';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';

import '../../openin/kotlin_text.dart';
import 'image_text.dart';
import 'model_rows.dart';
import 'song_candidates.dart';

/// Who picked the names out of a picture's text; stored as [code].
enum NamesBy {
  /// A model on this device (Android's Gemini Nano; none on HarmonyOS yet).
  device('device'),

  /// The AI service set up in Settings: the text read (never the picture) was sent to it.
  cloud('cloud'),

  /// Yoin's rules, on this device.
  rules('rules');

  const NamesBy(this.code);
  final String code;

  static NamesBy? of(String? code) => values.where((v) => v.code == code).firstOrNull;
}

/// One song a model says the text names.
@immutable
final class AiSongName {
  const AiSongName(this.title, this.artist, this.album);

  final String title;
  final String? artist;
  final String? album;

  @override
  bool operator ==(Object other) =>
      other is AiSongName && other.title == title && other.artist == artist && other.album == album;

  @override
  int get hashCode => Object.hash(title, artist, album);

  @override
  String toString() => 'AiSongName($title, $artist, $album)';
}

/// A language model asked which songs a picture's text names: the text only, never the picture.
abstract interface class SongNameModel {
  /// The songs named (empty when it names none); null when it couldn't answer now.
  Future<List<AiSongName>?> names(String text);
}

/// The question asked of every model, and the reading of its answer.
abstract final class SongNamePrompt {
  /// Text past this is left out: a screenshot's song names are near its top.
  static const maxTextChars = 2500;

  /// No more songs than this are asked of a model; a chart's other rows are added by the rules ([candidates]).
  static const maxSongs = 12;
  static const temperature = 0.1;

  static String systemInstruction() =>
      'You find song names in text that was read off a phone screenshot (a social post, a music player, a playlist, '
      'a chat). The text may be Chinese, Japanese, Korean or English and may contain reading mistakes, buttons, '
      "counts and usernames. It keeps the screenshot's layout: one line per line on screen, top to bottom; "
      'pieces side by side on one row are joined by " | "; a blank line is a gap between blocks. In lists '
      'and playlists each song is one row or block: the title, and its artist on the line directly under it '
      '(or beside it). A title and its artist always come from the same row or block; never pair a title '
      'with an artist from the row above or below. A row laid out like the songs around it is a song too, even '
      'with a title like Intro, Outro or Interlude; a username, a caption or a line listing several artists is '
      'not. List only songs the text actually names; copy titles and '
      'artists exactly as written, without quotes or brackets; leave artist or album empty when the text '
      "doesn't say. Never invent a song. List every song, in the order the text names them, at most "
      '$maxSongs. Answer with JSON only: '
      '{"songs":[{"title":"…","artist":"…","album":"…"}]}';

  /// The picture's lines as the model reads them: one line per row on screen,
  /// top to bottom; lines side by side on one row joined by " | "; a blank line
  /// where the picture leaves a gap taller than [_blockGap] of a line, so a
  /// playlist's rows read as blocks of title over artist.
  static String layout(OcrText text) {
    final lines = text.lines.where((l) => l.text.trim().isNotEmpty).toList();
    if (lines.isEmpty) return '';
    final line = ([for (final l in lines) l.height]..sort())[lines.length ~/ 2];
    final rows = <List<OcrLine>>[];
    for (final l in lines) {
      if (rows.isNotEmpty &&
          rows.last.any((o) => (o.centerY - l.centerY).abs() <= math.min(o.height, l.height) / 2)) {
        rows.last.add(l);
      } else {
        rows.add([l]);
      }
    }
    final out = StringBuffer();
    for (final (i, row) in rows.indexed) {
      if (i > 0) {
        final gap = row.map((l) => l.top).reduce(math.min) - rows[i - 1].map((l) => l.bottom).reduce(math.max);
        out.write(gap > line * _blockGap ? '\n\n' : '\n');
      }
      out.write(stableSortedBy<OcrLine>(row, (l) => l.left).map((l) => l.text.trim()).join(' | '));
    }
    return out.toString();
  }

  /// A gap this many lines tall (the median line's height) or more ends a block.
  static const _blockGap = 0.8;

  /// Whether [title] is written in [text], or nearly: the same letters and
  /// digits, or at least half of its letter pairs there (a model that mended a
  /// misread character or two). A title made up isn't.
  static bool writtenIn(String text, String title) {
    final t = ImageNoise.letters(title);
    if (t.isEmpty) return false;
    final h = ImageNoise.letters(text);
    if (h.contains(t)) return true;
    if (t.length < 2) return false;
    var there = 0;
    for (var i = 0; i + 2 <= t.length; i++) {
      if (h.contains(t.substring(i, i + 2))) there++;
    }
    return there * 2 >= t.length - 1;
  }

  /// The candidates a model's [names] make in [text]: the model's and only the
  /// model's, even when it names none, but for the rows of the list it names
  /// that it left out: a chart's, and any list's once it named as many as it
  /// may ([maxSongs]). [read]: the same lines with a chart's places still
  /// there ([OcrText.forNames]). A title nowhere in the text ([writtenIn]) was
  /// made up and is left out; the rest is weighed against the picture's rows ([ModelRows]).
  static List<SongCandidate> candidates(OcrText text, List<AiSongName> names, {OcrText? read}) {
    final byModel = <SongCandidate>[];
    for (final said in names) {
      if (!writtenIn(text.text, said.title)) continue;
      final (name, swappable) = _parted(_unbroken(text, said));
      byModel.add(
        SongCandidate(
          name.title,
          name.artist,
          CandidateRule.model,
          lines: linesNaming(text, name),
          swappable: swappable,
          album: name.album,
        ),
      );
    }
    final rules = RuleSongExtractor.read(read ?? text);
    return ModelRows.settle(
      text,
      distinctSongs(byModel),
      chart: rules.rows,
      others: names.length >= maxSongs ? rules.names.where((n) => !rules.rows.contains(n)).toList() : const [],
    );
  }

  /// The lines the title (and the artist) were read from, for the opened
  /// picture's marks; both lines of a title broken over two.
  static List<int> linesNaming(OcrText text, AiSongName name) {
    final wanted = [name.title, ?name.artist].map(ImageNoise.fold).where((w) => w.isNotEmpty).toList();
    final lines = [for (final l in text.lines) ImageNoise.fold(l.text)];
    final title = ImageNoise.fold(name.title);
    final broken = <int>{};
    for (var i = 0; i + 1 < lines.length && title.isNotEmpty; i++) {
      final a = lines[i];
      final b = lines[i + 1];
      if (!a.contains(title) && !b.contains(title) && '$a${spaced(a, b) ? ' ' : ''}$b'.contains(title)) {
        broken.addAll([i, i + 1]);
      }
    }
    return [
      for (var i = 0; i < lines.length; i++)
        if (broken.contains(i) || wanted.any(lines[i].contains)) i,
    ];
  }

  /// Whether [before] and [after], one line's end and the next one's beginning, are two words: Latin ones are.
  static bool spaced(String before, String after) =>
      before.isNotEmpty &&
      after.isNotEmpty &&
      _isLatin(before.codeUnitAt(before.length - 1)) &&
      _isLatin(after.codeUnitAt(0));

  /// A title the picture breaks over two lines of running text has no space there ("また明日の駅" / "で" is one word).
  static AiSongName _unbroken(OcrText text, AiSongName name) {
    var title = name.title;
    var at = title.indexOf(' ');
    while (at > 0) {
      final before = title.substring(0, at);
      final after = title.substring(at + 1);
      var broken = false;
      if (!spaced(before, after) && !text.lines.any((l) => l.text.contains('$before $after'))) {
        final last = before.substring(before.lastIndexOf(' ') + 1);
        final first = after.split(' ').first;
        for (var i = 0; i + 1 < text.lines.length && !broken; i++) {
          final a = text.lines[i].text.trim();
          final b = text.lines[i + 1].text.trim();
          // Not a title over its artist, each a line of its own.
          broken = a.endsWith(last) && b.startsWith(first) && (a != before || b != after);
        }
      }
      if (broken) title = before + after;
      final from = broken ? at : at + 1;
      at = from > title.length ? -1 : title.indexOf(' ', from);
    }
    return title == name.title ? name : AiSongName(title, name.artist, name.album);
  }

  static final _bar = ktRegExp(r'\s*[|｜]\s*');
  static final _slash = ktRegExp(r'\s+/\s*|\s*/\s+|\s*/\s*');

  /// A model leaves what parts title and artist in the title ("Paper Moonrise
  /// |白瀬ナギ"): a bar always parts them; a slash when there is a space beside
  /// it or Chinese, Japanese or Korean ("AC/DC" is a name), and no artist was
  /// named or that very one stands there. The second is true when either may be the title.
  static (AiSongName, bool) _parted(AiSongName name) {
    AiSongName named(String title, String? artist) => AiSongName(title, artist, name.album);
    final artist = name.artist;
    var parts = name.title.split(_bar).where(ktHasLetterOrDigit).toList();
    if (parts.length < 2) {
      if (_bar.hasMatch(name.title)) return (named(parts.firstOrNull ?? name.title, artist), false);
      final m = _slash.firstMatch(name.title);
      if (m == null) return (name, false);
      parts = [name.title.substring(0, m.start).trim(), name.title.substring(m.end).trim()];
      final [a, b] = parts;
      final there = artist != null && parts.any((s) => _sameName(s, artist));
      final parted =
          m[0]!.length > 1 ||
          !_isLatin(a.isEmpty ? 0x61 : a.codeUnitAt(a.length - 1)) ||
          !_isLatin(b.isEmpty ? 0x61 : b.codeUnitAt(0));
      if (!anyLetter(a) || !anyLetter(b) || !there && (!parted || artist != null)) return (name, false);
    }
    if (artist == null) return (named(parts[0], parts[1]), true);
    return (named(parts.where((s) => !_sameName(s, artist)).firstOrNull ?? parts[0], artist), false);
  }

  static bool _sameName(String a, String b) => ImageNoise.letters(a) == ImageNoise.letters(b);

  static bool _isLatin(int c) => c < 0x250 && isLetterOrDigitUnit(c);

  static String userPrompt(String text) =>
      'Text:\n${text.length <= maxTextChars ? text : text.substring(0, maxTextChars)}';

  /// One prompt for models with no system instruction.
  static String prompt(String text) => '${systemInstruction()}\n\n${userPrompt(text)}';

  /// Reads `{"songs":[…]}` (or a bare array), in a code fence or not; null when it isn't that.
  static List<AiSongName>? parse(String raw) {
    final body = _removeFence(raw.trim());
    var start = -1;
    for (var i = 0; i < body.length; i++) {
      if (body[i] == '{' || body[i] == '[') {
        start = i;
        break;
      }
    }
    if (start < 0) return null;
    final end = body.lastIndexOf(body[start] == '{' ? '}' : ']');
    if (end <= start) return null;
    Object? root;
    try {
      root = jsonDecode(body.substring(start, end + 1));
    } catch (_) {
      return null;
    }
    final List<Object?> list;
    if (root is List) {
      list = root;
    } else if (root is Map && root['songs'] is List) {
      list = root['songs'] as List;
    } else {
      return null;
    }
    final names = <AiSongName>[];
    for (final item in list) {
      if (item is! Map) continue;
      final title = _string(item, 'title');
      if (title == null) continue;
      names.add(AiSongName(title, _string(item, 'artist'), _string(item, 'album')));
    }
    return tidy(names);
  }

  /// Blank and noise titles out, empty artists and albums to null, each title once, at most [maxSongs].
  static List<AiSongName> tidy(List<AiSongName> names) {
    final seen = <String>{};
    final out = <AiSongName>[];
    for (final n in names) {
      final title = n.title.trim();
      final artist = n.artist?.trim();
      final album = n.album?.trim();
      final name = AiSongName(
        title,
        artist == null || artist.isEmpty ? null : artist,
        album == null || album.isEmpty ? null : album,
      );
      if (title.isEmpty || title.length > _maxTitle) continue;
      if (ImageNoise.isNoise(title) && !ImageNoise.isSingleSyllable(title)) continue;
      if (!seen.add('${ImageNoise.fold(title)}|${ImageNoise.fold(name.artist ?? '')}')) continue;
      out.add(name);
      if (out.length >= maxSongs) break;
    }
    return out;
  }

  static const _maxTitle = 60;

  static String _removeFence(String s) {
    if (!s.startsWith('```')) return s;
    final nl = s.indexOf('\n');
    final after = nl < 0 ? '' : s.substring(nl + 1);
    final close = after.lastIndexOf('```');
    return (close < 0 ? after : after.substring(0, close)).trim();
  }

  static String? _string(Map<Object?, Object?> map, String key) {
    final v = map[key];
    if (v is! String && v is! num && v is! bool) return null;
    final s = '$v'.trim();
    return s.isEmpty || s.toLowerCase() == 'null' ? null : s;
  }
}

/// The AI service set up in Settings, through [generate] (text in, text out); a failed call is no answer.
final class CloudSongNameModel implements SongNameModel {
  const CloudSongNameModel(this._generate);

  final Future<String> Function(String prompt) _generate;

  @override
  Future<List<AiSongName>?> names(String text) async {
    try {
      return SongNamePrompt.parse(await _generate(SongNamePrompt.prompt(text)));
    } catch (_) {
      return null;
    }
  }
}

/// The names in a picture's text: a model's ([device], else [cloud]) and only
/// the model's, even when it names none; the rules alone when there is no
/// model, or the one there is gave no usable answer in time. A device model
/// that fails doesn't hand the text to the cloud: the listener's text leaves
/// the device only when there is no device model.
class ImageNameReader {
  ImageNameReader({
    required Future<SongNameModel?> Function() device,
    required Future<SongNameModel?> Function() cloud,
    SongCandidateExtractor rules = RuleSongExtractor.instance,
    this.deviceTimeout = const Duration(seconds: 20),
    this.cloudTimeout = const Duration(seconds: 30),
  }) : _device = device,
       _cloud = cloud,
       _rules = rules;

  /// No model: the rules alone.
  factory ImageNameReader.rulesOnly() => ImageNameReader(device: () async => null, cloud: () async => null);

  final Future<SongNameModel?> Function() _device;
  final Future<SongNameModel?> Function() _cloud;
  final SongCandidateExtractor _rules;
  final Duration deviceTimeout;
  final Duration cloudTimeout;

  Future<({List<SongCandidate> candidates, NamesBy by})> read(OcrText read) async {
    ({List<SongCandidate> candidates, NamesBy by}) byRules() => (candidates: _rules.extract(read), by: NamesBy.rules);
    // "海阔天空 一 Beyond": the misread dash is a dash again before anyone looks for names, and a chart's places are gone.
    final text = read.forNames();
    if (text.isEmpty) return byRules();
    final nano = await _quietly(_device);
    final model = nano ?? await _quietly(_cloud);
    if (model == null) return byRules();
    List<AiSongName>? names;
    try {
      names = await model.names(SongNamePrompt.layout(text)).timeout(nano != null ? deviceTimeout : cloudTimeout);
    } catch (_) {
      names = null;
    }
    if (names == null) return byRules();
    return (
      candidates: SongNamePrompt.candidates(text, names, read: read),
      by: nano != null ? NamesBy.device : NamesBy.cloud,
    );
  }

  static Future<T?> _quietly<T>(Future<T?> Function() block) async {
    try {
      return await block();
    } catch (_) {
      return null;
    }
  }
}
