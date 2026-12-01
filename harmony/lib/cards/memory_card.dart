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
import '../data/notes/note_markup.dart';
import '../memories/copy/memory_copy.dart';
import '../memories/copy/memory_voice.dart';
import '../memories/emblem/groove_emblem.dart';
import '../memories/emblem/groove_geometry.dart';
import '../memories/home_memory_pill.dart';
import '../memories/palette/memory_palette.dart';
import '../theme/theme.dart';
import 'play_card.dart' show renderSymbolPng;
import '../platform/cards/cards_channel.dart';
import 'widget_resume.dart' show cardAlbumName;
import '../ui/component/artwork_image.dart';
import '../ui/component/artwork_retry.dart';

/// Memories the card holds (Android MemoryWidgetPool POOL_LIMIT: the account's eligible memories, up to 48).
const memoryCardLimit = 48;

/// Memories on the 4×4 card's timeline (Android MemoryWidgetPool.TIMELINE_LIMIT).
const memoryTimelineLimit = 6;

/// Cover edge requested for the card (Android loads 128dp).
const memoryCardCoverPx = 320;

/// The ScoreEmblem's drawn size: the 2×2 shows it about 96 vp across (110 of 184), the larger sizes smaller.
const memoryCardEmblemDp = 96.0;

/// The card's pool: one per album, at most [limit], in the candidates' own
/// (strength) order; [memoryDailyOrder] then puts them in the card's fixed order.
List<AlbumMemoryCandidate> selectMemoryCandidates(List<AlbumMemoryCandidate> candidates, {int limit = memoryCardLimit}) {
  final seen = <String>{};
  return [
    for (final c in candidates)
      if (seen.add(c.albumId.toString())) c,
  ].take(limit).toList();
}

/// When a memory was last heard in Yoin (Android: the last real play, then the first).
int memoryHeardAt(AlbumMemoryCandidate c) => c.plays?.lastPlayedAt ?? c.lastPlayedAt ?? c.firstPlayedAt ?? 0;

/// The stable key the fixed order starts from (Android sorts by session id;
/// HarmonyOS and iOS by `provider:albumId`, the same on every device).
String memoryOrderKey(AlbumMemoryCandidate c) => c.albumId.toString();

/// Kotlin's `kotlin.random.Random(seed)` (XorWowRandom), so the card walks the
/// pool in the same kind of order Android's `shuffled(Random(seed))` does.
final class KotlinXorWow {
  KotlinXorWow(int seed) {
    final s1 = _s32(seed);
    final s2 = s1 >> 31;
    _x = s1 & _m;
    _y = s2 & _m;
    _z = 0;
    _w = 0;
    _v = (~s1) & _m;
    _addend = ((s1 << 10) ^ ((s2 & _m) >> 4)) & _m;
    for (var i = 0; i < 64; i++) {
      nextInt();
    }
  }

  static const _m = 0xFFFFFFFF;
  late int _x, _y, _z, _w, _v, _addend;

  static int _s32(int v) {
    v &= _m;
    return v >= 0x80000000 ? v - 0x100000000 : v;
  }

  /// A signed 32-bit int (Kotlin nextInt()).
  int nextInt() {
    var t = _x;
    t ^= t >> 2;
    _x = _y;
    _y = _z;
    _z = _w;
    final v0 = _v;
    _w = v0;
    t = ((t ^ ((t << 1) & _m)) ^ v0 ^ ((v0 << 4) & _m)) & _m;
    _v = t;
    _addend = (_addend + 362437) & _m;
    return _s32(t + _addend);
  }

  int _nextBits(int bits) => ((nextInt() & _m) >> (32 - bits)) & (_s32(-bits) >> 31) & _m;

  /// 0 ≤ result < [until] (Kotlin nextInt(until)).
  int nextIntBelow(int until) {
    if (until & -until == until) return _nextBits(until.bitLength - 1);
    while (true) {
      final bits = (nextInt() & _m) >> 1;
      final v = bits % until;
      if (_s32(bits - v + (until - 1)) >= 0) return v;
    }
  }
}

/// Kotlin's `list.shuffled(Random(seed))`.
List<T> kotlinShuffled<T>(List<T> list, int seed) {
  final random = KotlinXorWow(seed);
  final out = [...list];
  for (var i = out.length - 1; i >= 1; i--) {
    final j = random.nextIntBelow(i + 1);
    final t = out[i];
    out[i] = out[j];
    out[j] = t;
  }
  return out;
}

/// Android MemoryWidgetPick.ORDER_SEED ("YOIN").
const memoryOrderSeed = 0x594F494E;

/// The card's fixed order (Android MemoryWidgetPick.dailyOrder): by [key]
/// (ordinal), then a seeded shuffle, so the day's memory doesn't jump when a
/// play reorders "recently heard"; it moves on by one a day and walks the
/// whole pool before one comes back.
List<T> memoryDailyOrder<T>(List<T> pool, String Function(T) key) {
  final sorted = [...pool]..sort((a, b) => key(a).compareTo(key(b)));
  return kotlinShuffled(sorted, memoryOrderSeed);
}

/// Which memory the card shows on [day] (local days since 1970) with the
/// card's own Shuffle [offset]: `order[floorMod(day + offset, count)]`
/// (Android MemoryWidgetPick.index; iOS WidgetMemoryPick; ArkTS CardStore.memoryIndex).
int memoryCardIndex({required int count, required int day, required int offset}) {
  if (count <= 0) return 0;
  return ((day + offset) % count + count) % count;
}

/// The offset that shows [target] today (a tap on the 4×4 timeline; Android offsetFor).
int memoryCardOffsetFor({required int target, required int count, required int day}) {
  if (count <= 0) return 0;
  return ((target - day) % count + count) % count;
}

/// The [memoryTimelineLimit] most recently heard memories, as indices into [order].
List<int> memoryTimeline(List<AlbumMemoryCandidate> order) {
  final indices = [for (var i = 0; i < order.length; i++) i];
  // Stable: ties keep the order's.
  indices.sort((a, b) {
    final c = memoryHeardAt(order[b]).compareTo(memoryHeardAt(order[a]));
    return c != 0 ? c : a.compareTo(b);
  });
  return indices.take(memoryTimelineLimit).toList();
}

/// Whole sentences from the start of [text]'s first paragraph, as many as fit
/// [maxChars]; null when even the first is longer (never a cut sentence).
String? memoryCardExcerpt(String? text, {int maxChars = 40}) {
  final t = text?.trim() ?? '';
  if (t.isEmpty) return null;
  final paragraph = t.split('\n').firstWhere((l) => l.trim().isNotEmpty, orElse: () => t).trim();
  final sentences = MemorySentences.split(paragraph);
  String? best;
  for (var k = 1; k <= sentences.length; k++) {
    final candidate = MemorySentences.join(sentences.take(k).toList());
    if (candidate.length > maxChars) break;
    best = candidate;
  }
  return best;
}

/// The excerpt's candidates, best first (Android MemoryWidgetPool: MemoryExcerpt's
/// capped teaser candidates): whole sentences from the review's first
/// paragraph (two, then one), else the first song note, then the shortest note.
/// Empty when nothing is written.
List<String> memoryExcerptCandidates({String? review, int? reviewWrittenAt, required List<SongNote> notes, required int nowMs}) {
  final oldestFirst = [
    for (final n in notes)
      if (n.content.trim().isNotEmpty) n,
  ]..sort((a, b) => a.updatedAt.compareTo(b.updatedAt));
  final input = MemoryCopyInput(
    albumName: '',
    review: review == null || review.trim().isEmpty ? null : NoteMarkup.plainText(review),
    reviewWrittenOn: reviewWrittenAt == null ? null : localMemoryDay(reviewWrittenAt),
    notes: [
      for (final n in oldestFirst)
        MemoryCopyNote(
          text: NoteMarkup.plainText(n.content),
          writtenOn: localMemoryDay(n.updatedAt),
          track: MemoryCopyTrack(number: 1 << 30, title: n.title),
          positionMs: n.positionMs,
        ),
    ],
  );
  final out = <String>[];
  for (final c in MemoryExcerpt.candidates(input, capped: true, today: localMemoryDay(nowMs))) {
    final text = c.text?.trim();
    if (text != null && text.isNotEmpty && !out.contains(text)) out.add(text);
  }
  return out;
}

/// The first of [candidates] that fits [lines] lines of [widthVp] at [fontFp]
/// (Android MemoryCard.excerptFor: a Han character one em, Latin half, 15% to
/// spare); null when none does — never an ellipsis.
String? memoryExcerptFor(List<String> candidates, {required double widthVp, required double fontFp, required int lines}) {
  if (lines <= 0) return null;
  final budget = widthVp / fontFp * lines * memoryExcerptFill;
  for (final c in candidates) {
    if (MemorySentences.weightedLength(c) <= budget) return c;
  }
  return null;
}

const memoryExcerptFill = 0.85;

/// The excerpt's room on each card size (MemoryCard.ets, a 2×4 card ~ 328 ×
/// 156 vp on a phone): the 2×4's words column beside the 132 vp cover at 13 fp
/// ([memorySingleExcerptLines] says how many lines are left under the title);
/// the 4×4's full width under the cover at 14 fp, three lines.
const memorySingleExcerptRoom = (widthVp: 158.0, fontFp: 13.0, lines: 2);
const memoryTimelineExcerptRoom = (widthVp: 296.0, fontFp: 14.0, lines: 3);

/// Lines the 2×4's excerpt has under the "Heard" row (30 vp), a title of one or
/// two lines (17 fp, ~22 vp each, estimated by MemorySentences' weighting as
/// Android's 4×2 does) and the album line (~18 vp), in the cover's 132 vp: its
/// last line sits on the cover's foot.
int memorySingleExcerptLines(String title) {
  final titleLines = MemorySentences.weightedLength(title) * 17 * 1.05 > memorySingleExcerptRoom.widthVp ? 2 : 1;
  final left = 132 - 30 - titleLines * 22 - 18 - 6;
  return (left / 18.2).floor().clamp(0, 3);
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
    final pool = state.pool.isNotEmpty ? state.pool : [?state.latest, ...state.recall];
    // The fixed daily order (Android MemoryWidgetPick.dailyOrder); the card picks the day's from it.
    final chosen = source == null
        ? const <AlbumMemoryCandidate>[]
        : memoryDailyOrder(selectMemoryCandidates(pool), memoryOrderKey);
    final timeline = memoryTimeline(chosen);
    final now = _nowMs();
    final zh = PlatformDispatcher.instance.locale.languageCode == 'zh';
    final words = await _words(chosen);
    final worded = [
      for (final c in chosen)
        (
          candidate: c,
          album: cardAlbumName(c.albumName, c.albumId.provider),
          score: memoryCardScore(c),
          lastHeard: lastHeardText(c.plays?.lastPlayedAt, now, zh: zh),
          title: words[c.albumId]?.title,
          excerpts: words[c.albumId]?.excerpts ?? const <String>[],
        ),
    ];
    final signature = [
      source?.provider,
      for (final w in worded)
        '${w.candidate.sessionId}|${w.album}|${w.candidate.artistName}|${w.score}|${w.lastHeard}|'
            '${w.candidate.coverArt?.storageKey}|${w.title}|${w.excerpts.join('/')}|'
            '${w.candidate.ratedTrackCount}/${w.candidate.totalTracks}',
      timeline.join(','),
    ].join('\n');
    if (signature == _lastSignature) return;

    final covers = await Future.wait([for (final w in worded) _cover(source!, w.candidate.coverArt)]);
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
        final key = '${c.albumId}|${worded[i].score}|$kind|${c.ratedTrackCount}/${c.totalTracks}|'
            '${palette.base.toARGB32()}|$b|$zh';
        final cached = _emblems[key];
        if (cached != null) return cached;
        try {
          final png = await renderGrooveEmblemPng(
            size: memoryCardEmblemDp,
            ratedTracks: rated,
            kind: kind,
            scoreText: worded[i].score,
            palette: palette,
            brightness: b,
            zh: zh,
          );
          if (_emblems.length > memoryCardLimit * 2) _emblems.remove(_emblems.keys.first);
          _emblems[key] = png;
          return png;
        } catch (e) {
          debugPrint('cards: emblem failed: ${e.runtimeType}');
          return null;
        }
      }

      final light = memoryCardTone(palette, dark: false);
      final dark = memoryCardTone(palette, dark: true);
      final excerpts = worded[i].excerpts;
      final heardRank = timeline.indexOf(i);
      items.add(
        MemoryCardItem(
          sessionId: c.sessionId,
          album: worded[i].album,
          artist: c.artistName,
          score: worded[i].score,
          lastHeard: worded[i].lastHeard,
          cover: covers[i],
          title: worded[i].title,
          excerpt: memoryExcerptFor(
            excerpts,
            widthVp: memoryTimelineExcerptRoom.widthVp,
            fontFp: memoryTimelineExcerptRoom.fontFp,
            lines: memoryTimelineExcerptRoom.lines,
          ),
          excerptSingle: memoryExcerptFor(
            excerpts,
            widthVp: memorySingleExcerptRoom.widthVp,
            fontFp: memorySingleExcerptRoom.fontFp,
            lines: memorySingleExcerptLines(worded[i].title ?? worded[i].album),
          ),
          spotify: c.albumId.provider == MediaId.providerSpotify,
          heardRank: heardRank < 0 ? null : heardRank,
          light: light,
          dark: dark,
          emblemLight: await emblem(Brightness.light),
          emblemDark: await emblem(Brightness.dark),
          shuffleLight: await _glyph(light.chipInk),
          shuffleDark: await _glyph(dark.chipInk),
        ),
      );
      if (generation != _generation) return; // a newer change is on its way
    }
    if (generation != _generation) return;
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

  /// Emblems already drawn, by what they show.
  final Map<String, Uint8List> _emblems = {};

  /// The memory's title (yours, else Yoin's) and its excerpt candidates
  /// (your review's whole sentences, else your notes; [memoryExcerptCandidates]).
  Future<Map<MediaId, ({String? title, List<String> excerpts})>> _words(List<AlbumMemoryCandidate> chosen) async {
    final out = <MediaId, ({String? title, List<String> excerpts})>{};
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
      final now = _nowMs();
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
        final rating = ratings[c.albumId];
        out[c.albumId] = (
          title: (own != null && own.isNotEmpty) ? own : ((ai != null && ai.isNotEmpty) ? ai : null),
          excerpts: memoryExcerptCandidates(
            review: rating?.review,
            reviewWrittenAt: rating?.reviewUpdatedAt,
            notes: [for (final n in notes) if (n.albumId == c.albumId) n],
            nowMs: now,
          ),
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
