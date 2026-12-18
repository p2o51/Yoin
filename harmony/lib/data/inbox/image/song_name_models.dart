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

import 'package:flutter/foundation.dart';

import 'image_text.dart';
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
  static const maxSongs = CombinedExtractor.maxCandidates;
  static const temperature = 0.1;

  static String systemInstruction() =>
      'You find song names in text that was read off a phone screenshot (a social post, a music player, a playlist, '
      'a chat). The text may be Chinese, Japanese, Korean or English and may contain reading mistakes, buttons, '
      'counts and usernames. List only songs the text actually names; copy titles and artists exactly as '
      'written, without quotes or brackets; leave artist or album empty when the text doesn\'t say. Never '
      'invent a song. At most $maxSongs, most likely first. Answer with JSON only: '
      '{"songs":[{"title":"…","artist":"…","album":"…"}]}';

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

/// The names in a picture's text: a model's first ([device], else [cloud]),
/// then the rules' to fill the rest; the rules alone when there is no model,
/// or the one there is gave no usable answer in time. A device model that
/// fails doesn't hand the text to the cloud: the listener's text leaves the
/// device only when there is no device model.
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

  Future<({List<SongCandidate> candidates, NamesBy by})> read(OcrText text) async {
    final byRules = _rules.extract(text);
    if (text.isEmpty) return (candidates: byRules, by: NamesBy.rules);
    final nano = await _quietly(_device);
    SongNameModel model;
    NamesBy by;
    Duration timeout;
    if (nano != null) {
      (model, by, timeout) = (nano, NamesBy.device, deviceTimeout);
    } else {
      final cloud = await _quietly(_cloud);
      if (cloud == null) return (candidates: byRules, by: NamesBy.rules);
      (model, by, timeout) = (cloud, NamesBy.cloud, cloudTimeout);
    }
    List<AiSongName>? names;
    try {
      names = await model.names(text.text).timeout(timeout);
    } catch (_) {
      names = null;
    }
    if (names == null) return (candidates: byRules, by: NamesBy.rules);
    final byModel = [
      for (final name in names)
        SongCandidate(
          name.title,
          name.artist,
          CandidateRule.model,
          lines: _linesNaming(text, name),
          album: name.album,
        ),
    ];
    return (
      candidates: distinctByKey([...byModel, ...byRules]).take(CombinedExtractor.maxCandidates).toList(),
      by: by,
    );
  }

  static Future<T?> _quietly<T>(Future<T?> Function() block) async {
    try {
      return await block();
    } catch (_) {
      return null;
    }
  }

  /// The lines the title (and the artist) were read from, for the opened picture's marks.
  static List<int> _linesNaming(OcrText text, AiSongName name) {
    final wanted = [name.title, ?name.artist].map(ImageNoise.fold).toList();
    return [
      for (var i = 0; i < text.lines.length; i++)
        if (wanted.any((w) => w.isNotEmpty && ImageNoise.fold(text.lines[i].text).contains(w))) i,
    ];
  }
}
