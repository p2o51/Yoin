import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/model/model.dart';
import '../home/home_header.dart' show homeTitleStyle;
import '../home/home_ui_state.dart';
import '../home/home_view_model.dart';
import '../memories/home_memory_pill.dart';
import '../memories/memories_reveal_scope.dart';
import '../nowplaying/haptics.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import 'desktop_strings.dart';

/// One card in the hand: the memory it opens on (null: Memories itself), and its cover.
@immutable
final class MemoryDeckCard {
  const MemoryDeckCard(this.sessionId, this.cover);

  final int? sessionId;
  final CoverRef? cover;

  @override
  bool operator ==(Object other) => other is MemoryDeckCard && other.sessionId == sessionId && other.cover == cover;

  @override
  int get hashCode => Object.hash(sessionId, cover);
}

/// The hand's cards (Android memoryDeckCards): the latest memory, then the ones the reminder brings back;
/// a hand of fewer than [DesktopShellTokens.memoryDeckMinCards] is filled out with Jump Back In's covers
/// (they open Memories). [DesktopShellTokens.memoryDeckMaxCards] at most.
List<MemoryDeckCard> memoryDeckCards(HomeMemoryPillState pill, List<HomeWidgetCard> jumpBackIn) {
  final seen = <int>{};
  final memories = [
    for (final c in [?pill.latest, ...pill.recall])
      if (seen.add(c.sessionId)) MemoryDeckCard(c.sessionId, c.coverArt),
  ];
  final covers = [
    for (final card in jumpBackIn)
      if (card.cover != null) MemoryDeckCard(null, card.cover),
  ];
  final fill = math.max(0, DesktopShellTokens.memoryDeckMinCards - memories.length);
  return [...memories, ...covers.take(fill)].take(DesktopShellTokens.memoryDeckMaxCards).toList();
}

/// A card's angle at [depth] (0 = on top), in degrees: upright on top, then alternately fanned left and
/// right, wider each pair.
double memoryDeckAngle(int depth) {
  if (depth <= 0) return 0;
  final step = (depth + 1) ~/ 2;
  final side = depth.isOdd ? -1 : 1;
  return side * step * DesktopShellTokens.memoryDeckFanDegrees;
}

/// Home's Memories as a hand of cards (owner 2026-12-03, desktop shell; Android HomeMemoryDeck): the
/// covers of the latest memories fanned from one corner, the newest on top. While the pointer is away,
/// every [DesktopShellTokens.memoryDeckCycleMs] the top card lifts, swings over and slides to the back,
/// and the next one comes up — a quiet call to look. Hovering holds the hand still; a click opens
/// Memories on the top card. Reduced motion keeps the hand still.
class HomeMemoryDeck extends ConsumerStatefulWidget {
  const HomeMemoryDeck({super.key, required this.cards, this.cardSize = DesktopShellTokens.memoryDeckCard});

  final List<MemoryDeckCard> cards;
  final double cardSize;

  @override
  ConsumerState<HomeMemoryDeck> createState() => _HomeMemoryDeckState();
}

class _HomeMemoryDeckState extends ConsumerState<HomeMemoryDeck> with TickerProviderStateMixin {
  late final AnimationController _cycle = AnimationController.unbounded(vsync: this);
  int _top = 0;
  bool _hovered = false;
  Timer? _rest;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _schedule();
  }

  @override
  void didUpdateWidget(HomeMemoryDeck oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.cards.length != widget.cards.length) _top = 0;
    _schedule();
  }

  bool get _still => MediaQuery.disableAnimationsOf(context) || _hovered || widget.cards.length < 2;

  void _schedule() {
    _rest?.cancel();
    if (_still) return;
    _rest = Timer(const Duration(milliseconds: DesktopShellTokens.memoryDeckCycleMs), _turn);
  }

  /// The top card goes to the back on the slow spatial spring, then the hand rests again.
  Future<void> _turn() async {
    if (!mounted || _still) return;
    _cycle.value = 0;
    await _cycle.animateWith(SpringSimulationOf(YoinSprings.slowSpatial, 0, 1));
    if (!mounted) return;
    setState(() {
      _top = (_top + 1) % widget.cards.length;
      _cycle.value = 0;
    });
    _schedule();
  }

  void _hover(bool on) {
    _hovered = on;
    _schedule();
  }

  @override
  void dispose() {
    _rest?.cancel();
    _cycle.dispose();
    super.dispose();
  }

  void _open() {
    final cards = widget.cards;
    if (cards.isEmpty) return;
    YoinHaptics.click();
    final card = cards[_top % cards.length];
    ref.read(memoriesRevealHandleProvider).open(focus: card.sessionId);
  }

  @override
  Widget build(BuildContext context) {
    final cards = widget.cards;
    if (cards.isEmpty) return const SizedBox.shrink();
    final size = widget.cardSize;
    final count = cards.length;
    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => _hover(true),
      onExit: (_) => _hover(false),
      child: Semantics(
        button: true,
        label: DesktopStrings.of(context).memories,
        excludeSemantics: true,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: _open,
          child: SizedBox(
            width: size * DesktopShellTokens.memoryDeckWidthFactor,
            height: size * DesktopShellTokens.memoryDeckHeightFactor,
            child: AnimatedBuilder(
              animation: _cycle,
              builder: (context, _) {
                final p = _cycle.value.clamp(0.0, 1.0);
                // Back to front; the top card drops behind the rest halfway through its swing.
                final order = [
                  if (p >= 0.5) 0,
                  for (var depth = count - 1; depth >= 0; depth--)
                    if (!(depth == 0 && p >= 0.5)) depth,
                ];
                return Stack(
                  clipBehavior: Clip.none,
                  alignment: Alignment.bottomCenter,
                  children: [for (final depth in order) _card((_top + depth) % count, depth, count, p, size)],
                );
              },
            ),
          ),
        ),
      ),
    );
  }

  Widget _card(int index, int depth, int count, double p, double size) {
    final card = widget.cards[index];
    final from = memoryDeckAngle(depth);
    final to = depth == 0 ? memoryDeckAngle(count - 1) : memoryDeckAngle(depth - 1);
    final angle = (from + (to - from) * p) * math.pi / 180;
    final arc = math.sin(math.pi * p);
    final lift = depth == 0 ? -size * DesktopShellTokens.memoryDeckLift * arc : 0.0;
    final scale = depth == 0 ? 1 + DesktopShellTokens.memoryDeckLiftScale * arc : 1.0;
    return Transform.translate(
      key: ValueKey('deck-$index'),
      offset: Offset(0, lift),
      child: Transform(
        alignment: const Alignment(0, 1 + 2 * DesktopShellTokens.memoryDeckPivotBelow),
        transform: Matrix4.rotationZ(angle)..multiply(Matrix4.diagonal3Values(scale, scale, 1)),
        child: DecoratedBox(
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(DesktopShellTokens.memoryDeckRadius),
            boxShadow: const [BoxShadow(color: Color(0x33000000), blurRadius: 3, offset: Offset(0, 1))],
          ),
          child: CoverArt(cover: card.cover, size: size, radius: DesktopShellTokens.memoryDeckRadius),
        ),
      ),
    );
  }
}

/// A spring simulation from [from] to [to] (unit velocity tolerance as SpringValue's).
class SpringSimulationOf extends SpringSimulation {
  SpringSimulationOf(SpringDescription spring, double from, double to)
    : super(spring, from, to, 0, tolerance: const Tolerance(distance: 0.0005, velocity: 0.001));
}

/// Home's header in the desktop shell (owner 2026-12-03; Android HomeDesktopHeader): no "Home" title and
/// no greeting (the title row has a small one beside the account), just the Memories entry — its latest
/// covers as a fanned hand of cards ([HomeMemoryDeck]) beside the pill — and a compact Edit Home key.
/// While editing, "Edit Home" comes in where the entry was and the list ⇄ full switch ([editAction])
/// where the key was.
class HomeDesktopHeader extends ConsumerWidget {
  const HomeDesktopHeader({
    super.key,
    required this.editProgress,
    required this.onEditHome,
    required this.editAction,
    required this.hasAccount,
  });

  final Animation<double> editProgress;
  final VoidCallback onEditHome;
  final Widget editAction;
  final bool hasAccount;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = DesktopStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final pill = ref.watch(homeMemoryPillProvider);
    final home = ref.watch(homeViewModelProvider);
    final cards = hasAccount
        ? memoryDeckCards(pill, home is HomeContent ? home.grid : const [])
        : const <MemoryDeckCard>[];
    final titleStyle = homeTitleStyle(colors, compact: true);
    Widget fade(double opacity, bool interactive, Widget child) => IgnorePointer(
      ignoring: !interactive,
      child: Opacity(opacity: opacity, child: child),
    );
    return Padding(
      padding: const EdgeInsets.only(top: DesktopShellTokens.homeHeaderTop),
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: DesktopShellTokens.homeHeaderHeight),
        child: AnimatedBuilder(
          animation: editProgress,
          builder: (context, _) {
            final e = editProgress.value.clamp(0.0, 1.0);
            // One is gone before the other shows: "Edit Home" never reads over the covers.
            final out = 1 - (e / 0.5).clamp(0.0, 1.0);
            final into = ((e - 0.5) / 0.5).clamp(0.0, 1.0);
            return Row(
              children: [
                Expanded(
                  child: Stack(
                    alignment: AlignmentDirectional.centerStart,
                    children: [
                      fade(
                        out,
                        e < 0.5,
                        // A narrow stage scales the entry down rather than cutting it.
                        FittedBox(
                          fit: BoxFit.scaleDown,
                          alignment: AlignmentDirectional.centerStart,
                          child: Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              if (cards.isNotEmpty) ...[
                                HomeMemoryDeck(cards: cards),
                                const SizedBox(width: DesktopShellTokens.homeDeckGap),
                              ],
                              if (hasAccount) const HomeMemoryPill(),
                            ],
                          ),
                        ),
                      ),
                      if (into > 0) fade(into, e >= 0.5, Text(strings.editHome, style: titleStyle, maxLines: 1)),
                    ],
                  ),
                ),
                if (hasAccount)
                  Stack(
                    alignment: AlignmentDirectional.centerEnd,
                    children: [
                      fade(
                        out,
                        e < 0.5,
                        TextButton.icon(
                          onPressed: () {
                            YoinHaptics.contextClick();
                            onEditHome();
                          },
                          icon: const Icon(YoinSymbols.edit, size: DesktopShellTokens.editIcon),
                          label: Text(strings.editHome),
                        ),
                      ),
                      if (into > 0) fade(into, e >= 0.5, editAction),
                    ],
                  ),
              ],
            );
          },
        ),
      ),
    );
  }
}
