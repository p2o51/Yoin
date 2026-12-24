/// Yoin's HarmonyOS service cards over the `yoin/cards` method channel
/// (ohos/entry/src/main/ets/yoin/cards/CardsPlugin.ets). Dart publishes what
/// the Continue playing (继续播放) and Memories cards show; the host calls back when
/// a card is tapped or one of its keys is pressed.
library;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../theme/tokens.dart';

/// One item of the Play card (Android widget/WidgetData.kt PlayItem).
@immutable
final class PlayCardItem {
  const PlayCardItem({
    required this.entity,
    required this.id,
    required this.title,
    required this.subtitle,
    this.cover,
    this.letter,
  });

  /// `album` or `playlist` (the card's backdrop shape follows it: Bun / Ghostish).
  final String entity;

  /// The MediaId string (`provider:rawId`).
  final String id;
  final String title;
  final String subtitle;

  /// Encoded cover image (JPEG/PNG as served), or null when there is none.
  final Uint8List? cover;

  /// A playlist's letter ('' = its name has none): with no [cover] the card draws its letter cover, as the app does
  /// (ui/component/letter_cover.dart). Null for an album, which shows the plain placeholder.
  final String? letter;

  Map<String, Object?> toMap() => {
        'entity': entity,
        'id': id,
        'title': title,
        'subtitle': subtitle,
        'cover': cover,
        'letter': letter ?? '',
        // Which of the theme's containers the letter sits on; -1 = no letter cover.
        'tone': letter == null ? -1 : LetterCoverTokens.tone(letter!),
      };
}

/// What the Continue playing card (继续播放) leads with: the song playing (or
/// paused this session), else the song where the listener stopped.
@immutable
final class PlayCardHero {
  const PlayCardHero({
    required this.state,
    required this.title,
    required this.subtitle,
    this.from,
    required this.entity,
    required this.id,
    this.canSkip = false,
    this.cover,
    this.albumCover,
  });

  /// `resume`, `playing` or `paused`.
  final String state;
  final String title;
  final String subtitle;

  /// Resume only: the album / playlist it carries on in (the card says 从「…」继续播放).
  final String? from;

  /// The album / playlist it plays from (`album`, `playlist`; '' when none).
  final String entity;

  /// Its MediaId string; '' when none.
  final String id;
  final bool canSkip;
  final Uint8List? cover;

  /// The song's album cover (the 1×2 shows albums only, never a playlist).
  final Uint8List? albumCover;

  Map<String, Object?> toMap() => {
        'state': state,
        'title': title,
        'subtitle': subtitle,
        'from': from ?? '',
        'albumCover': albumCover,
        'entity': entity,
        'id': id,
        'canSkip': canSkip,
        'cover': cover,
      };
}

/// One memory's colours on the card, for one theme (#AARRGGBB strings).
@immutable
final class MemoryCardTone {
  const MemoryCardTone({required this.bg, required this.ink, required this.sub, required this.chip, required this.chipInk});

  final String bg;
  final String ink;
  final String sub;
  final String chip;
  final String chipInk;

  Map<String, Object?> toMap() => {'bg': bg, 'ink': ink, 'sub': sub, 'chip': chip, 'chipInk': chipInk};
}

/// One memory on the Memory card (Android widget/WidgetData.kt MemoryItem),
/// already worded: the card shows these strings as they come, but for how
/// long ago it was heard, which the card says from [lastPlayedAt] as it draws.
@immutable
final class MemoryCardItem {
  const MemoryCardItem({
    required this.sessionId,
    required this.album,
    this.artist,
    this.score,
    this.lastPlayedAt,
    this.cover,
    this.title,
    this.excerpt,
    this.excerptSingle,
    this.spotify = false,
    this.heardRank,
    this.light,
    this.dark,
    this.emblemLight,
    this.emblemDark,
    this.shuffleLight,
    this.shuffleDark,
  });

  /// The memory's stable id (what Memories opens on). Items come in the
  /// card's fixed daily order (memoryDailyOrder); the card picks the day's.
  final int sessionId;
  final String album;
  final String? artist;

  /// "8.5", or null when nothing on the album is rated.
  final String? score;

  /// When it was last heard (epoch ms), or null when it was never played in
  /// Yoin. The card words it on each update (CardStore.lastHeardWords), so it
  /// ages while Yoin stays closed.
  final int? lastPlayedAt;
  final Uint8List? cover;

  /// The memory's title (yours, else Yoin's), when there is one.
  final String? title;

  /// Whole sentences from your review (else a note) that fit the 4×4 card
  /// (the first excerpt candidate that fits; never cut, never an ellipsis).
  final String? excerpt;

  /// The same for the 2×4 card's narrower, two-line room.
  final String? excerptSingle;

  /// Its place among the most recently heard (0 = newest) when it is on the
  /// 4×4 card's timeline; null when it isn't.
  final int? heardRank;

  /// Spotify artwork: nothing is drawn over it (the emblem sits beside the cover).
  final bool spotify;

  /// The album's own colours, light and dark.
  final MemoryCardTone? light;
  final MemoryCardTone? dark;

  /// The ScoreEmblem (唱片刻纹) and the Shuffle glyph drawn by Dart for each theme (PNG).
  final Uint8List? emblemLight;
  final Uint8List? emblemDark;
  final Uint8List? shuffleLight;
  final Uint8List? shuffleDark;

  Map<String, Object?> toMap() => {
        'session': '$sessionId',
        'album': album,
        'artist': artist ?? '',
        'score': score ?? '',
        'lastPlayedAt': '${lastPlayedAt ?? 0}',
        'cover': cover,
        'title': title ?? '',
        'excerpt': excerpt ?? '',
        'excerptSingle': excerptSingle ?? '',
        'spotify': spotify,
        'heardRank': heardRank ?? -1,
        'light': light?.toMap(),
        'dark': dark?.toMap(),
        'emblemLight': emblemLight,
        'emblemDark': emblemDark,
        'shuffleLight': shuffleLight,
        'shuffleDark': shuffleDark,
      };
}

/// What a card tap asks for.
sealed class CardAction {
  const CardAction();

  /// Parses the host's `action` call; null for anything unknown.
  static CardAction? fromMap(Map<Object?, Object?> map) {
    final entity = map['entity'];
    final id = map['id'];
    return switch (map['kind']) {
      'open' when entity is String && id is String => CardOpen(entity, id),
      'play' when entity is String && id is String => CardPlay(entity, id),
      'toggle' => CardToggle(entity is String ? entity : '', id is String ? id : ''),
      'next' => const CardNext(),
      'app' => const CardOpenApp(),
      'memory' when id is String => CardOpenMemory(int.tryParse(id)),
      _ => null,
    };
  }
}

/// Open an album / playlist / artist page.
final class CardOpen extends CardAction {
  const CardOpen(this.entity, this.id);
  final String entity;
  final String id;
}

/// Continue playing's play: carry on where the listener stopped — the restored
/// queue, else the saved resume point (WidgetResumePoint: the song, by id, at
/// its second; the next song when it had all but ended) — else the album /
/// playlist from its first track.
final class CardPlay extends CardAction {
  const CardPlay(this.entity, this.id);
  final String entity;
  final String id;
}

/// Pause, or play again (Continue playing while something is loaded); with nothing
/// loaded it resumes [entity] [id] as [CardPlay] does.
final class CardToggle extends CardAction {
  const CardToggle(this.entity, this.id);
  final String entity;
  final String id;
}

/// The next song.
final class CardNext extends CardAction {
  const CardNext();
}

/// Open Memories on one memory (the Memory card); null = just open Memories.
final class CardOpenMemory extends CardAction {
  const CardOpenMemory(this.sessionId);
  final int? sessionId;
}

/// Just bring the app forward (the empty card).
final class CardOpenApp extends CardAction {
  const CardOpenApp();
}

/// The host side of the service cards.
abstract interface class CardsHost {
  /// Replaces the Continue playing card's content: the [hero] (null = nothing yet)
  /// and the recent [items]. [glyphs] are Yoin Symbols rendered for each theme
  /// (the card cannot draw the symbol font itself): `playLight`, `playDark`,
  /// `pauseLight`, `pauseDark`, `nextLight`, `nextDark`, and `playlistLight`,
  /// `playlistDark` for the cover of a playlist whose name has no letter.
  Future<void> publishPlay(List<PlayCardItem> items, {PlayCardHero? hero, required Map<String, Uint8List> glyphs});

  /// Replaces the Memory card's content, in the fixed daily order (each card picks its memory of the day).
  Future<void> publishMemory(List<MemoryCardItem> items);

  /// Starts delivering card taps to [handler] (including one that cold-started the app).
  Future<void> listen(void Function(CardAction action) handler);

  /// A card's play could not start: shows the [entity]'s page for [id] (Android
  /// WidgetPlayActivity's fallback). The play came in with Yoin behind other apps
  /// (the card's `call`), so the host brings Yoin to the front and hands the
  /// page back as a [CardOpen]; with Yoin already in front it is a [CardOpen] at once.
  Future<void> openDetail(String entity, String id);
}

const _cardsChannel = MethodChannel('yoin/cards');

/// [CardsHost] over `yoin/cards`.
final class ChannelCardsHost implements CardsHost {
  const ChannelCardsHost({MethodChannel channel = _cardsChannel}) : _channel = channel;

  final MethodChannel _channel;

  @override
  Future<void> publishPlay(List<PlayCardItem> items, {PlayCardHero? hero, required Map<String, Uint8List> glyphs}) =>
      _channel.invokeMethod<void>('publishPlay', {
        'items': [for (final item in items) item.toMap()],
        'hero': hero?.toMap(),
        'glyphs': glyphs,
      });

  @override
  Future<void> publishMemory(List<MemoryCardItem> items) => _channel.invokeMethod<void>('publishMemory', {
        'items': [for (final item in items) item.toMap()],
      });

  @override
  Future<void> listen(void Function(CardAction action) handler) async {
    _channel.setMethodCallHandler((call) async {
      if (call.method != 'action') return null;
      final args = call.arguments;
      if (args is Map) {
        final action = CardAction.fromMap(args);
        if (action != null) handler(action);
      }
      return null;
    });
    await _channel.invokeMethod<void>('ready');
  }

  @override
  Future<void> openDetail(String entity, String id) =>
      _channel.invokeMethod<void>('openDetail', {'entity': entity, 'id': id});
}

/// Hosts without service cards (Windows has no home-screen cards): nothing is
/// published and no tap ever arrives. A Windows build could map the Play
/// card to a jump list / taskbar thumbnail later (docs/windows.md).
final class NoCardsHost implements CardsHost {
  const NoCardsHost();

  @override
  Future<void> publishPlay(List<PlayCardItem> items, {PlayCardHero? hero, required Map<String, Uint8List> glyphs}) async {}

  @override
  Future<void> publishMemory(List<MemoryCardItem> items) async {}

  @override
  Future<void> listen(void Function(CardAction action) handler) async {}

  @override
  Future<void> openDetail(String entity, String id) async {}
}

/// The platform's card host (main.dart overrides it with the platform bundle's).
final cardsHostProvider = Provider<CardsHost>((ref) => const ChannelCardsHost());
