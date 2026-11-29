/// The Memories service card (Android widget/MemoryWidget.kt; the 11-23
/// redesign): one album memory a day in the album's own colour — its title
/// (yours, else Yoin's), the ScoreEmblem, how long since you heard it; the
/// larger sizes add the album, an excerpt (whole sentences only) and the
/// other memories to pick from. Dart picks and words the memories, fetches the
/// covers, reads their colours and draws each emblem; the ArkTS host
/// (yoin/cards) stores them, picks the day's memory ([memoryCardIndex]) and
/// refreshes every placed card; 换一张 (Shuffle) is the card's own `message`.
/// A tap opens Memories on that memory (handled by [PlayCardPublisher], the
/// one listener of card taps).
library;

import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../app/providers.dart';
import '../data/memory/album_memory_candidate.dart';
import '../data/model/model.dart';
import '../data/source/music_source.dart';
import '../data/memory/memory_copy_cache.dart';
import '../data/memory/memory_store.dart';
import '../home/widgets/cover_palette.dart';
import '../memories/copy/memory_copy.dart';
import '../memories/emblem/groove_emblem.dart';
import '../memories/emblem/groove_geometry.dart';
import '../memories/home_memory_pill.dart';
import '../memories/palette/memory_palette.dart';
import '../theme/theme.dart';
import 'play_card.dart' show renderSymbolPng;
import '../platform/cards/cards_channel.dart';
import '../ui/component/artwork_image.dart';
import '../ui/component/artwork_retry.dart';

/// Memories the card holds (Android memoryItems: the timeline shows up to a dozen; the card's widest row fits 4).
const memoryCardLimit = 8;

/// Cover edge requested for the card (Android loads 128dp).
const memoryCardCoverPx = 320;

/// The card's memories: one per album, the most recently heard first
/// (Android sorts by the last real play, then the first). [candidates] come
/// strength-ranked; ties keep that order.
List<AlbumMemoryCandidate> selectMemoryCandidates(List<AlbumMemoryCandidate> candidates, {int limit = memoryCardLimit}) {
  final seen = <String>{};
  final unique = [
    for (final c in candidates)
      if (seen.add(c.albumId.toString())) c,
  ];
  int heard(AlbumMemoryCandidate c) => c.plays?.lastPlayedAt ?? c.lastPlayedAt ?? c.firstPlayedAt ?? 0;
  final order = {for (var i = 0; i < unique.length; i++) unique[i]: i};
  unique.sort((a, b) {
    final newer = heard(b).compareTo(heard(a));
    return newer != 0 ? newer : order[a]!.compareTo(order[b]!);
  });
  return unique.take(limit).toList();
}

/// Which memory the card shows on [day] (local days since 1970) after the
/// listener's [offset] Shuffles: one a day, in the published order (most
/// recently heard first). The same rule as iOS (WidgetMemoryPick) and the
/// ArkTS card (CardStore.memoryIndex); docs/platforms.md "Widgets".
int memoryCardIndex({required int count, required int day, required int offset}) {
  if (count <= 0) return 0;
  return ((day + offset) % count + count) % count;
}

/// Whole sentences from the start of [text]'s first paragraph, as many as fit
/// [maxChars]; null when even the first is longer (never a cut sentence).
String? memoryCardExcerpt(String? text, {int maxChars = 40}) {
  final t = text?.trim() ?? '';
  if (t.isEmpty) return null;
  final paragraph = t.split('\n').firstWhere((l) => l.trim().isNotEmpty, orElse: () => t).trim();
  const stops = {'。', '！', '？', '!', '?', '.'};
  const closers = {'"', '”', '’', '」', '）', ')'};
  final chars = paragraph.split('');
  final sentences = <String>[];
  var current = StringBuffer();
  for (var i = 0; i < chars.length; i++) {
    current.write(chars[i]);
    final next = i + 1 < chars.length ? chars[i + 1] : null;
    final decimal = chars[i] == '.' && next != null && RegExp(r'\d').hasMatch(next);
    if (stops.contains(chars[i]) && !decimal) {
      while (i + 1 < chars.length && (closers.contains(chars[i + 1]) || stops.contains(chars[i + 1]))) {
        current.write(chars[++i]);
      }
      sentences.add(current.toString().trim());
      current = StringBuffer();
    }
  }
  if (current.toString().trim().isNotEmpty) sentences.add(current.toString().trim());
  String? best;
  var joined = '';
  for (final sentence in sentences) {
    final cjk = joined.isEmpty || joined.codeUnitAt(joined.length - 1) >= 0x2E80;
    final candidate = joined.isEmpty ? sentence : '$joined${cjk ? '' : ' '}$sentence';
    if (candidate.length > maxChars) break;
    joined = candidate;
    best = candidate;
  }
  return best;
}

/// The card's colours for one memory and theme (#AARRGGBB): a pale wash of the
/// album's colour in light, its deep tone in dark (iOS MemoryInk).
MemoryCardTone memoryCardTone(MemoryPalette p, {required bool dark}) {
  String hex(Color c) => '#${c.toARGB32().toRadixString(16).padLeft(8, '0').toUpperCase()}';
  if (dark) {
    final ink = p.soft;
    return MemoryCardTone(
      bg: hex(Color.lerp(p.deep, const Color(0xFF000000), 0.38)!),
      ink: hex(ink),
      sub: hex(ink.withValues(alpha: 0.68)),
      chip: hex(p.accent.withValues(alpha: 0.85)),
      chipInk: hex(p.deep),
    );
  }
  final ink = Color.lerp(p.deep, const Color(0xFF000000), 0.2)!;
  return MemoryCardTone(
    bg: hex(p.soft),
    ink: hex(ink),
    sub: hex(ink.withValues(alpha: 0.68)),
    chip: hex(p.accent),
    chipInk: hex(p.deep),
  );
}

/// The memory's score: the album's own, else the tracks' average; null when unrated.
String? memoryCardScore(AlbumMemoryCandidate c) {
  final score = c.albumRating ?? c.averageSongRating;
  return score == null || score <= 0 ? null : MemoryScores.text(score);
}

/// "Today", "3 Days Ago", "2 Months Ago", "1 Year Ago" (Android
/// WidgetData.lastHeardText; strings_widget.xml widget_last_heard_*). Null
/// when it was never played in Yoin.
String? lastHeardText(int? lastHeardAtMs, int nowMs, {required bool zh}) {
  if (lastHeardAtMs == null) return null;
  final days = ((nowMs - lastHeardAtMs) < 0 ? 0 : nowMs - lastHeardAtMs) ~/ Duration.millisecondsPerDay;
  String unit(int n, String one, String other, String zhUnit) => zh ? '$n $zhUnit' : '$n ${n == 1 ? one : other}';
  if (days < 1) return zh ? '今天' : 'Today'; // widget_last_heard_today
  if (days < 31) return unit(days, 'Day Ago', 'Days Ago', '天前'); // widget_last_heard_days
  if (days < 365) {
    final months = days ~/ 30 < 1 ? 1 : days ~/ 30;
    return unit(months, 'Month Ago', 'Months Ago', '个月前'); // widget_last_heard_months
  }
  return unit(days ~/ 365, 'Year Ago', 'Years Ago', '年前'); // widget_last_heard_years
}

/// Keeps the Memory card in step with the active account's memories (the
/// same pool the Home bubble reads).
final class MemoryCardPublisher {
  MemoryCardPublisher(
    this._ref,
    this._host, {
    Future<Uint8List?> Function(String url)? coverBytes,
    int Function()? nowMs,
  }) : _coverBytes = coverBytes ?? loadArtworkBytes,
       _nowMs = nowMs ?? (() => DateTime.now().millisecondsSinceEpoch);

  final Ref _ref;
  final CardsHost _host;

  /// A cover's bytes through the app's cover cache, so the card keeps them offline.
  final Future<Uint8List?> Function(String url) _coverBytes;
  final int Function() _nowMs;

  Timer? _debounce;
  String? _lastSignature;
  int _generation = 0;

  /// The state last scheduled, and whether a cover was missing from the last
  /// publish: a failed cover asks again when failed artwork does.
  HomeMemoryPillState? _lastState;
  bool _coversMissing = false;

  void _retryCovers() {
    final state = _lastState;
    if (!_coversMissing || state == null) return;
    _lastSignature = null;
    _schedule(state);
  }

  void start() {
    ArtworkRetrySignal.generation.addListener(_retryCovers);
    _ref.listen<HomeMemoryPillState>(homeMemoryPillProvider, (_, next) => _schedule(next), fireImmediately: true);
  }

  void dispose() {
    ArtworkRetrySignal.generation.removeListener(_retryCovers);
    _debounce?.cancel();
  }

  void _schedule(HomeMemoryPillState state) {
    if (!state.resolved) return;
    _lastState = state;
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 800), () => _publish(state));
  }

  Future<void> _publish(HomeMemoryPillState state) async {
    final generation = ++_generation;
    MusicSource? source;
    try {
      source = await _ref.read(activeSourceProvider.future);
    } catch (_) {
      source = null;
    }
    final pool = [?state.latest, ...state.recall];
    final chosen = source == null ? const <AlbumMemoryCandidate>[] : selectMemoryCandidates(pool);
    final now = _nowMs();
    final zh = PlatformDispatcher.instance.locale.languageCode == 'zh';
    final worded = [
      for (final c in chosen)
        (
          candidate: c,
          score: memoryCardScore(c),
          lastHeard: lastHeardText(c.plays?.lastPlayedAt, now, zh: zh),
        ),
    ];
    final signature = [
      source?.provider,
      for (final w in worded)
        '${w.candidate.sessionId}|${w.candidate.albumName}|${w.candidate.artistName}|${w.score}|${w.lastHeard}|'
            '${w.candidate.coverArt?.storageKey}',
    ].join('\n');
    if (signature == _lastSignature) return;

    final covers = await Future.wait([for (final w in worded) _cover(source!, w.candidate.coverArt)]);
    final words = await _words(chosen);
    final items = <MemoryCardItem>[];
    for (var i = 0; i < worded.length; i++) {
      final c = worded[i].candidate;
      final palette = await _palette(covers[i], c.coverArt?.storageKey);
      final kind = c.albumRating != null && c.albumRating! > 0
          ? GrooveScoreKind.album
          : (c.averageSongRating != null && c.averageSongRating! > 0 ? GrooveScoreKind.average : GrooveScoreKind.none);
      // One ring per track, the rated ones cut (the card has the count, not which songs).
      final rated = [for (var t = 0; t < (c.totalTracks < 1 ? 1 : c.totalTracks); t++) t < c.ratedTrackCount];
      Future<Uint8List?> emblem(Brightness b) async {
        try {
          return await renderGrooveEmblemPng(
            size: 56,
            ratedTracks: rated,
            kind: kind,
            scoreText: worded[i].score,
            palette: palette,
            brightness: b,
            zh: zh,
          );
        } catch (e) {
          debugPrint('cards: emblem failed: ${e.runtimeType}');
          return null;
        }
      }

      final light = memoryCardTone(palette, dark: false);
      final dark = memoryCardTone(palette, dark: true);
      items.add(
        MemoryCardItem(
          sessionId: c.sessionId,
          album: c.albumName,
          artist: c.artistName,
          score: worded[i].score,
          lastHeard: worded[i].lastHeard,
          cover: covers[i],
          title: words[c.albumId]?.title,
          excerpt: words[c.albumId]?.excerpt,
          spotify: c.albumId.provider == 'spotify',
          light: light,
          dark: dark,
          emblemLight: await emblem(Brightness.light),
          emblemDark: await emblem(Brightness.dark),
          shuffleLight: await _glyph(light.chipInk),
          shuffleDark: await _glyph(dark.chipInk),
        ),
      );
    }
    if (generation != _generation) return; // a newer change is on its way
    _coversMissing = [
      for (var i = 0; i < worded.length; i++) worded[i].candidate.coverArt != null && covers[i] == null,
    ].any((m) => m);
    try {
      await _host.publishMemory(items);
      _lastSignature = signature;
    } on MissingPluginException {
      _lastSignature = signature;
    } catch (e) {
      debugPrint('cards: memory publish failed: $e');
    }
  }

  /// The memory's title (yours, else Yoin's) and excerpt (your review, else your newest note).
  Future<Map<MediaId, ({String? title, String? excerpt})>> _words(List<AlbumMemoryCandidate> chosen) async {
    final out = <MediaId, ({String? title, String? excerpt})>{};
    MemoryStore? store;
    try {
      store = await _ref.read(memoryStoreProvider.future);
    } catch (_) {
      store = null;
    }
    if (store == null) return out;
    try {
      final titles = await store.titles();
      final ratings = await store.albumRatings();
      final notes = await store.songNotes(); // newest first
      MemoryCopyCache? copy;
      try {
        copy = MemoryCopyCache.shared(_ref.read(keyValueStoreProvider), store.profileId);
      } catch (_) {
        copy = null;
      }
      for (final c in chosen) {
        final own = titles[c.albumId]?.title.trim();
        String? ai;
        if (own == null || own.isEmpty) {
          try {
            ai = (await copy?.title(c.albumId))?.trim();
          } catch (_) {
            ai = null;
          }
        }
        final review = ratings[c.albumId]?.review;
        final note = notes.where((n) => n.albumId == c.albumId && n.content.trim().isNotEmpty).firstOrNull;
        out[c.albumId] = (
          title: (own != null && own.isNotEmpty) ? own : ((ai != null && ai.isNotEmpty) ? ai : null),
          excerpt: memoryCardExcerpt(review) ?? memoryCardExcerpt(note?.content),
        );
      }
    } catch (e) {
      debugPrint('cards: memory words failed: ${e.runtimeType}');
    }
    return out;
  }

  /// The cover's Memories palette (the theme's violet when it can't be read).
  Future<MemoryPalette> _palette(Uint8List? cover, String? key) async {
    final fallback = MemoryPalette.fallback(yoinSeed);
    if (cover == null || key == null) return fallback;
    try {
      final colors = await CoverPaletteCache.instance.colorsFor('card:$key', MemoryImage(cover));
      return colors == null ? fallback : memoryPaletteOf(colors);
    } catch (_) {
      return fallback;
    }
  }

  final Map<String, Uint8List> _glyphs = {};

  /// 换一张's glyph in [hex] (the chip's ink).
  Future<Uint8List?> _glyph(String hex) async {
    final cached = _glyphs[hex];
    if (cached != null) return cached;
    try {
      final png = await renderSymbolPng(YoinSymbols.refresh, Color(int.parse(hex.substring(1), radix: 16)));
      _glyphs[hex] = png;
      return png;
    } catch (_) {
      return null;
    }
  }

  Future<Uint8List?> _cover(MusicSource source, CoverRef? cover) async {
    if (cover == null) return null;
    final url = source.resolveCoverUrl(cover, size: memoryCardCoverPx);
    if (url == null) return null;
    return _coverBytes(url);
  }
}

/// The one Memory card publisher; started with the Play card's
/// ([playCardPublisherProvider] reads it).
final memoryCardPublisherProvider = Provider<MemoryCardPublisher>((ref) {
  final publisher = MemoryCardPublisher(ref, ref.read(cardsHostProvider));
  publisher.start();
  ref.onDispose(publisher.dispose);
  return publisher;
});
