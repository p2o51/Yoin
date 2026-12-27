/// Now Playing's About widgets (Android AboutReceipt.kt, AboutFullscreenPane.kt,
/// AboutEntrySheet.kt, component/SongInfoDisplay.kt and GeminiPrompts.kt):
/// the receipt of short facts with a dashed rule between lines, the
/// paragraphs under it, the compact carousel, the expanded pane, the
/// long-pressed row's sheet, the quick prompts and the thinking dots.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/about/song_about_store.dart';
import '../data/model/model.dart';
import '../home/widgets/spring_height.dart';
import '../shell/bar_suppression.dart';
import '../shell/shell_state.dart' show navigatorContextFrom;
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/about_generating.dart';
import '../ui/component/ai_service_scope.dart';
import '../ui/component/desktop_context_menu.dart';
import '../ui/component/spring_cross_fade.dart';
import 'about_logic.dart';
import 'haptics.dart';
import 'nowplaying_strings.dart';
import 'pull_down_handoff.dart';
import 'share_content.dart';
import 'share_sheet.dart';

/// [text] with `**bold**` / `__bold__` runs set bold (markdownBoldAnnotatedString).
TextSpan markdownBoldSpan(String text, {TextStyle? style}) {
  final spans = <TextSpan>[];
  final plain = StringBuffer();
  void flush() {
    if (plain.isEmpty) return;
    spans.add(TextSpan(text: plain.toString()));
    plain.clear();
  }

  var i = 0;
  while (i < text.length) {
    final c = text[i];
    final marker = (c == '*' || c == '_') && i + 1 < text.length && text[i + 1] == c ? '$c$c' : null;
    if (marker == null) {
      plain.write(c);
      i++;
      continue;
    }
    final close = text.indexOf(marker, i + 2);
    if (close < 0) {
      plain.write(marker);
      i += 2;
      continue;
    }
    flush();
    spans.add(
      TextSpan(
        text: text.substring(i + 2, close),
        style: const TextStyle(fontWeight: FontWeight.w700),
      ),
    );
    i = close + 2;
  }
  flush();
  return TextSpan(style: style, children: spans);
}

/// The receipt's words from [NowPlayingStrings].
final class NowPlayingAboutLabels implements AboutLabels {
  const NowPlayingAboutLabels(this.s);
  final NowPlayingStrings s;

  @override
  String about(String entryKey) => s.aboutField(entryKey);
  @override
  String get quality => s.spineQuality;
  @override
  String get serverRating => s.spineServerRating;
  @override
  String get genre => s.spineGenre;
  @override
  String get year => s.spineYear;
  @override
  String get track => s.spineTrack;
  @override
  String discTrack(int disc, int track) => s.spineDiscTrack(disc, track);
  @override
  String kbps(int value) => s.spineKbps(value);
  @override
  String khz(String value) => s.spineKhz(value);
  @override
  String bit(int value) => s.spineBit(value);
  @override
  String get duration => s.aboutDuration;
  @override
  String get channels => s.aboutChannels;
  @override
  String channelCount(int count) => s.aboutChannelCount(count);
  @override
  String get added => s.aboutAdded;
  @override
  String get arranger => s.aboutArranger;
  @override
  String get size => s.aboutSize;
  @override
  String megabytes(String value) => s.aboutMegabytes(value);
  @override
  String get bpm => s.aboutBpm;
  @override
  String get playCount => s.aboutPlayCount;
  @override
  String get comment => s.aboutComment;
  @override
  String get file => s.aboutFile;
}

/// Three dots blinking in turn while the AI writes (held still under reduced motion).
class ThinkingDots extends StatefulWidget {
  const ThinkingDots({super.key, required this.color});

  final Color color;

  @override
  State<ThinkingDots> createState() => _ThinkingDotsState();
}

class _ThinkingDotsState extends State<ThinkingDots> with SingleTickerProviderStateMixin {
  static const _period = NowPlayingAboutTokens.dotBlink;

  /// One loop = a blink out and back in; each dot runs [NowPlayingAboutTokens.dotStep] behind the one before.
  late final AnimationController _clock = AnimationController(vsync: this, duration: _period * 2);

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (MediaQuery.disableAnimationsOf(context)) {
      _clock.stop();
    } else if (!_clock.isAnimating) {
      _clock.repeat();
    }
  }

  @override
  void dispose() {
    _clock.dispose();
    super.dispose();
  }

  /// Dot [i]'s alpha at [ms] into the loop: 1 → dim → 1, [i] steps late.
  static double _alpha(int i, double ms) {
    final blink = _period.inMilliseconds.toDouble();
    final t = (ms - i * NowPlayingAboutTokens.dotStep.inMilliseconds) % (blink * 2);
    final phase = t / blink;
    final f = phase <= 1 ? phase : 2 - phase;
    return 1 - (1 - NowPlayingAboutTokens.dotDim) * Curves.easeInOut.transform(f.clamp(0.0, 1.0));
  }

  @override
  Widget build(BuildContext context) {
    final reduced = MediaQuery.disableAnimationsOf(context);
    return Semantics(
      label: NowPlayingStrings.of(context).aiWriting(AiServiceScope.of(context)),
      child: AnimatedBuilder(
        animation: _clock,
        builder: (context, _) {
          final ms = _clock.value * _clock.duration!.inMilliseconds;
          return Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              for (var i = 0; i < 3; i++) ...[
                if (i > 0) const SizedBox(width: NowPlayingAboutTokens.dotGap),
                Opacity(
                  opacity: reduced ? NowPlayingAboutTokens.dotReduced : _alpha(i, ms),
                  child: DecoratedBox(
                    decoration: BoxDecoration(color: widget.color, shape: BoxShape.circle),
                    child: const SizedBox.square(dimension: NowPlayingAboutTokens.dot),
                  ),
                ),
              ],
            ],
          );
        },
      ),
    );
  }
}

/// The receipt's dashed rule between lines.
class DashedRule extends StatelessWidget {
  const DashedRule({super.key, this.color});

  final Color? color;

  @override
  Widget build(BuildContext context) => SizedBox(
    height: NowPlayingAboutTokens.dashStroke,
    width: double.infinity,
    child: CustomPaint(painter: _DashPainter(color ?? Theme.of(context).colorScheme.outlineVariant)),
  );
}

class _DashPainter extends CustomPainter {
  _DashPainter(this.color);
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    const dash = NowPlayingAboutTokens.dash;
    const gap = dash * 0.75;
    final paint = Paint()
      ..color = color
      ..strokeWidth = size.height;
    final y = size.height / 2;
    for (var x = 0.0; x < size.width; x += dash + gap) {
      canvas.drawLine(Offset(x, y), Offset((x + dash).clamp(0, size.width), y), paint);
    }
  }

  @override
  bool shouldRepaint(_DashPainter old) => old.color != color;
}

/// A row that answers a long press (the AI's rows in the expanded pane).
class _LongPressable extends StatelessWidget {
  const _LongPressable({required this.onLongPress, required this.child});

  final VoidCallback? onLongPress;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final press = onLongPress;
    if (press == null) return child;
    return Semantics(
      onLongPressHint: NowPlayingStrings.of(context).aboutCdEntryMenu,
      onLongPress: press,
      // A right click is the long press on a desktop.
      child: GestureDetector(behavior: HitTestBehavior.opaque, onLongPress: press, onSecondaryTap: press, child: child),
    );
  }
}

class _ReceiptLine extends StatelessWidget {
  const _ReceiptLine({required this.label, required this.value, this.thinking = false, this.onLongPress});

  final String label;
  final String value;
  final bool thinking;
  final VoidCallback? onLongPress;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return _LongPressable(
      onLongPress: onLongPress,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.receiptLinePadV),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            SizedBox(
              width: NowPlayingAboutTokens.receiptLabelWidth,
              child: Padding(
                padding: const EdgeInsetsDirectional.only(
                  top: NowPlayingAboutTokens.receiptLabelTop,
                  end: NowPlayingAboutTokens.receiptLabelGap,
                ),
                child: Text(label, style: theme.textTheme.labelMedium?.copyWith(color: colors.onSurfaceVariant)),
              ),
            ),
            Expanded(
              // Written again by the AI: the value's line shimmers in place, then the new value draws in.
              child: AboutReveal(
                generating: thinking,
                alignment: AlignmentDirectional.topEnd,
                placeholder: (_) => AboutPlaceholderLines(
                  lines: 1,
                  style: theme.textTheme.bodyMedium,
                  color: colors.tertiary,
                  lengths: const [0.55],
                  alignEnd: true,
                ),
                content: (_) => SizedBox(
                  width: double.infinity,
                  child: Text.rich(
                    markdownBoldSpan(value),
                    textAlign: TextAlign.end,
                    style: theme.textTheme.bodyMedium?.copyWith(color: colors.onSurface),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// The receipt card ([rows] with a dashed rule between). [credits] give the
/// lyrics' other roles, behind an "N more · …" line that unrolls them on a
/// spatial spring ("Show less" rolls them up), and the copyright notices,
/// small at the foot. [thinking] marks a row the AI is writing again;
/// [onLongPress] opens an AI row's sheet (null: rows don't respond).
class AboutReceipt extends StatefulWidget {
  const AboutReceipt({super.key, required this.rows, this.credits, this.thinking, this.onLongPress});

  final List<ReceiptRow> rows;
  final LyricCredits? credits;
  final bool Function(SongAboutEntry entry)? thinking;
  final void Function(ReceiptRow row)? onLongPress;

  @override
  State<AboutReceipt> createState() => _AboutReceiptState();
}

class _AboutReceiptState extends State<AboutReceipt> {
  /// The other credits are shown; folds again when the credits change (a new song).
  bool _expanded = false;

  @override
  void didUpdateWidget(AboutReceipt old) {
    super.didUpdateWidget(old);
    if (old.credits != widget.credits) _expanded = false;
  }

  @override
  Widget build(BuildContext context) {
    final rows = widget.rows;
    final others = widget.credits?.others ?? const <LyricCredit>[];
    final notices = widget.credits?.notices ?? const <String>[];
    if (rows.isEmpty && others.isEmpty && notices.isEmpty) return const SizedBox.shrink();
    final strings = NowPlayingStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final thinking = widget.thinking;
    final onLongPress = widget.onLongPress;
    return DecoratedBox(
      decoration: ShapeDecoration(
        color: colors.surfaceContainerLow,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(NowPlayingAboutTokens.receiptCorner)),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(
          horizontal: NowPlayingAboutTokens.receiptPadH,
          vertical: NowPlayingAboutTokens.receiptPadV,
        ),
        // The card follows its content on the spatial spring (animateContentSize).
        child: SpringHeight(
          // Any change of what the card holds (an AI row landing or rewritten, the credits unrolling, a new
          // song's credits) springs; the thinking dots swap in place.
          heightKey: (_expanded, Object.hashAll(rows), widget.credits),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final (i, row) in rows.indexed) ...[
                if (i > 0) const DashedRule(),
                _ReceiptLine(
                  label: row.label,
                  value: row.value,
                  thinking: row.entry != null && (thinking?.call(row.entry!) ?? false),
                  onLongPress: row.entry != null && onLongPress != null ? () => onLongPress(row) : null,
                ),
              ],
              if (others.isNotEmpty) ...[
                if (rows.isNotEmpty) const DashedRule(),
                if (_expanded)
                  for (final credit in others) ...[_OtherCreditLine(credit), const DashedRule()],
                // clickable(role = Button): a plain rectangular ripple inside the card's padding, so no
                // rounded clip (CornerMask) is needed.
                Semantics(
                  button: true,
                  child: Material(
                    type: MaterialType.transparency,
                    child: InkWell(
                      onTap: () => setState(() => _expanded = !_expanded),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.creditsTogglePadV),
                        // "N more", then the first roles quieter beside it: space between, no glyph.
                        child: Row(
                          children: [
                            Text(
                              _expanded ? strings.lyricCreditsLess : strings.lyricCreditsMore(others.length),
                              maxLines: 1,
                              style: theme.textTheme.labelMedium?.copyWith(color: colors.primary),
                            ),
                            if (!_expanded) ...[
                              const SizedBox(width: NowPlayingAboutTokens.creditsToggleGap),
                              Flexible(
                                child: Text(
                                  lyricCreditsMorePreview(others, strings.lyricCreditsNote),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: theme.textTheme.labelMedium?.copyWith(color: colors.onSurfaceVariant),
                                ),
                              ),
                            ],
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ],
              if (notices.isNotEmpty) ...[
                const DashedRule(),
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.noticesPadV),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      for (final (i, notice) in notices.indexed)
                        Padding(
                          padding: EdgeInsets.only(top: i == 0 ? 0 : NowPlayingAboutTokens.noticeGap),
                          child: Text(
                            notice,
                            textAlign: TextAlign.center,
                            style: theme.textTheme.labelSmall?.copyWith(color: colors.onSurfaceVariant),
                          ),
                        ),
                    ],
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

/// One of the lyrics' other credits: a receipt line, or a free-form line on its own.
class _OtherCreditLine extends StatelessWidget {
  const _OtherCreditLine(this.credit);

  final LyricCredit credit;

  @override
  Widget build(BuildContext context) {
    if (credit.role.isNotEmpty) return _ReceiptLine(label: credit.role, value: credit.names);
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.receiptLinePadV),
      child: Text(credit.names, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurface)),
    );
  }
}

/// One paragraph: a small heading in the primary and its text. [links] (the review of a song, YOI-154, YOI-169) end it
/// in 「Genius ↗」 and the others, side by side under the text; they come and go with it.
class AboutParagraphSection extends StatelessWidget {
  const AboutParagraphSection({
    super.key,
    required this.paragraph,
    this.thinking = false,
    this.onLongPress,
    this.links = const [],
    this.onOpenLink,
  });

  final AboutParagraph paragraph;
  final bool thinking;
  final VoidCallback? onLongPress;
  final List<AboutLink> links;
  final ValueChanged<AboutLink>? onOpenLink;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final links = onOpenLink == null ? const <AboutLink>[] : this.links;
    // With links, the section's foot is theirs to be tapped on.
    final foot = links.isEmpty ? 0.0 : NowPlayingAboutTokens.paragraphPadV;
    return _LongPressable(
      onLongPress: onLongPress,
      child: Padding(
        padding: EdgeInsets.only(
          top: NowPlayingAboutTokens.paragraphPadV,
          bottom: NowPlayingAboutTokens.paragraphPadV - foot,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(paragraph.label, style: theme.textTheme.labelLarge?.copyWith(color: colors.primary)),
            // Written again by the AI: shimmering lines in its place, then the new text draws in.
            AboutReveal(
              generating: thinking,
              placeholder: (_) => Padding(
                padding: EdgeInsets.only(top: NowPlayingAboutTokens.paragraphGap, bottom: foot),
                child: AboutPlaceholderLines(lines: 3, style: theme.textTheme.bodyMedium, color: colors.tertiary),
              ),
              content: (_) => Padding(
                padding: const EdgeInsets.only(top: NowPlayingAboutTokens.paragraphGap),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text.rich(
                      markdownBoldSpan(paragraph.text),
                      style: theme.textTheme.bodyMedium?.copyWith(color: colors.onSurface),
                    ),
                    if (links.isNotEmpty)
                      Wrap(
                        spacing: NowPlayingAboutTokens.linkSpacing,
                        children: [
                          for (final link in links)
                            _AboutLinkText(name: link.name, onOpen: () => onOpenLink?.call(link)),
                        ],
                      ),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// 「Genius ↗」 or another site (Android AboutLinkText): labelLarge in the primary, no ripple behind the words (a
/// pointer's wash keeps rounded corners). A finger may land in the gap over it or the section's foot under it.
class _AboutLinkText extends StatelessWidget {
  const _AboutLinkText({required this.name, required this.onOpen});

  final String name;
  final VoidCallback onOpen;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      excludeFromSemantics: true,
      onTap: onOpen,
      child: Padding(
        padding: const EdgeInsets.only(top: NowPlayingAboutTokens.linkGap, bottom: NowPlayingAboutTokens.paragraphPadV),
        child: Semantics(
          button: true,
          child: Material(
            type: MaterialType.transparency,
            child: InkWell(
              onTap: onOpen,
              borderRadius: BorderRadius.circular(NowPlayingAboutTokens.linkCorner),
              splashColor: Colors.transparent,
              highlightColor: Colors.transparent,
              child: Text(
                '$name ↗',
                style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.primary),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// The collapsed About's geometry (AboutReceipt.kt CollapsedAboutList; private vals there).
abstract final class CollapsedAboutMetrics {
  /// The edge fades, each only while there is more beyond its edge (at most a quarter of the window).
  static const double fade = 24;
  static const double fadeMaxShare = 0.25;

  /// Between the receipt (or a paragraph) and the next paragraph.
  static const double paragraphTop = 12;

  /// The last line's air, so it clears the bottom fade once scrolled to the end.
  static const double endAir = 4;
}

/// The collapsed About (CollapsedAboutList, owner 2026-11-27 PR 2: 「读起来很累，要等很久」): one column
/// read by scrolling, no seven-second paging — the receipt's credit lines, a dashed rule between them,
/// then each paragraph in full. Centred when it fits, from the top when it doesn't; each edge fades only
/// while there is more beyond it. No tap of its own: a tap falls through to the pager page (which expands
/// About), a horizontal swipe still pages. [pullDown] hands a pull past the top on to pull-down-to-close
/// (pushing back up first takes it back); null where the page doesn't close by pulling (expanded, two
/// columns, the side panel). [songKey] starts it at the top again.
class CollapsedAboutList extends StatefulWidget {
  const CollapsedAboutList({
    super.key,
    required this.rows,
    required this.paragraphs,
    required this.songKey,
    this.pullDown,
    this.generating = false,
  });

  final List<ReceiptRow> rows;
  final List<AboutParagraph> paragraphs;
  final String songKey;
  final PullDownHandoff? pullDown;

  /// The AI is writing the About: its footprint shimmers under whatever is already known, then reveals.
  final bool generating;

  @override
  State<CollapsedAboutList> createState() => _CollapsedAboutListState();
}

class _CollapsedAboutListState extends State<CollapsedAboutList> with TickerProviderStateMixin {
  ScrollController _scroll = ScrollController();
  late final SpringValue _top = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
  late final SpringValue _bottom = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_syncFades);
    WidgetsBinding.instance.addPostFrameCallback((_) => _syncFades());
  }

  @override
  void didUpdateWidget(CollapsedAboutList old) {
    super.didUpdateWidget(old);
    if (old.songKey != widget.songKey) {
      _scroll.removeListener(_syncFades);
      final previous = _scroll;
      WidgetsBinding.instance.addPostFrameCallback((_) => previous.dispose());
      _scroll = ScrollController()..addListener(_syncFades);
    }
    WidgetsBinding.instance.addPostFrameCallback((_) => _syncFades());
  }

  void _syncFades() {
    if (!mounted || !_scroll.hasClients) return;
    final position = _scroll.position;
    if (!position.hasContentDimensions) return;
    final above = position.extentBefore > 1 ? 1.0 : 0.0;
    final below = position.extentAfter > 1 ? 1.0 : 0.0;
    if (MediaQuery.disableAnimationsOf(context)) {
      _top.snapTo(above);
      _bottom.snapTo(below);
    } else {
      _top.animateTo(above);
      _bottom.animateTo(below);
    }
  }

  @override
  void dispose() {
    _scroll
      ..removeListener(_syncFades)
      ..dispose();
    _top.dispose();
    _bottom.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final rows = widget.rows;
    final paragraphs = widget.paragraphs;
    if (rows.isEmpty && paragraphs.isEmpty && !widget.generating) return const SizedBox.shrink();
    final content = Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final (i, row) in rows.indexed) ...[
          if (i > 0) const DashedRule(),
          _ReceiptLine(label: row.label, value: row.value),
        ],
        for (final (i, paragraph) in paragraphs.indexed)
          Padding(
            padding: EdgeInsets.only(top: i == 0 && rows.isEmpty ? 0 : CollapsedAboutMetrics.paragraphTop),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(paragraph.label, style: theme.textTheme.labelLarge?.copyWith(color: colors.primary)),
                Padding(
                  padding: const EdgeInsets.only(top: NowPlayingAboutTokens.paragraphGap),
                  child: Text.rich(
                    markdownBoldSpan(paragraph.text),
                    style: theme.textTheme.bodyMedium?.copyWith(color: colors.onSurface),
                  ),
                ),
              ],
            ),
          ),
      ],
    );
    final column = Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        AboutReveal(
          generating: widget.generating,
          placeholder: (_) => _CollapsedWritingPlaceholder(rows: rows),
          content: (_) => content,
        ),
        const SizedBox(height: CollapsedAboutMetrics.endAir),
      ],
    );
    final pullDown = widget.pullDown;
    Widget list = LayoutBuilder(
      builder: (context, constraints) => SingleChildScrollView(
        key: const ValueKey('np-collapsed-about'),
        controller: _scroll,
        physics: pullDown == null
            ? const AlwaysScrollableScrollPhysics(parent: ClampingScrollPhysics())
            : PullDownHandoffPhysics(pullDown),
        child: ConstrainedBox(
          // Centred while it fits; from the top once it is taller than the window.
          constraints: BoxConstraints(minHeight: constraints.maxHeight),
          child: Align(alignment: AlignmentDirectional.centerStart, child: column),
        ),
      ),
    );
    if (pullDown != null) list = PullDownHandoffListener(handoff: pullDown, child: list);
    return AnimatedBuilder(
      animation: Listenable.merge([_top.animation, _bottom.animation]),
      child: NotificationListener<ScrollMetricsNotification>(
        onNotification: (_) {
          _syncFades();
          return false;
        },
        child: list,
      ),
      builder: (context, child) {
        final top = _top.value.clamp(0.0, 1.0);
        final bottom = _bottom.value.clamp(0.0, 1.0);
        if (top <= 0.001 && bottom <= 0.001) return child!;
        return ShaderMask(
          blendMode: BlendMode.dstIn,
          shaderCallback: (rect) {
            final fade = rect.height <= 0
                ? 0.0
                : (CollapsedAboutMetrics.fade / rect.height).clamp(0.0, CollapsedAboutMetrics.fadeMaxShare);
            return LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: [
                Colors.white.withValues(alpha: 1 - top),
                Colors.white,
                Colors.white,
                Colors.white.withValues(alpha: 1 - bottom),
              ],
              stops: [0, fade, 1 - fade, 1],
            ).createShader(rect);
          },
          child: child,
        );
      },
    );
  }
}

/// The compact About inside the resting window (SongInfoDisplay): the
/// carousel of the receipt and paragraphs; no key or the error with Retry
/// under it (a search over it shows in the tab row), or the AI's state (load,
/// searching, no key, the error) alone with nothing to show yet.
/// Read-only: editing and asking happen in the expanded pane.
class SongInfoDisplay extends StatelessWidget {
  const SongInfoDisplay({
    super.key,
    required this.state,
    required this.onRetry,
    required this.onOpenSettings,
    this.credits,
    this.facts,
    this.songKey = '',
    this.pullDown,
  });

  final AboutUiState state;
  final VoidCallback onRetry;
  final VoidCallback onOpenSettings;

  /// The credits the lyrics source wrote into the lyrics; shown with or without the AI.
  final LyricCredits? credits;
  final AboutSourceFacts? facts;
  final String songKey;

  /// A pull past the list's top closes the player (the phone's resting column only).
  final PullDownHandoff? pullDown;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final entries = switch (state) {
      AboutReady(:final entries) => entries,
      _ => const <SongAboutEntry>[],
    };
    final rows = aboutReceiptRows(entries, credits, facts, NowPlayingAboutLabels(strings));
    final paragraphs = aboutParagraphs(entries, strings.aboutReview);
    final status = _AboutStatus(state: state, onRetry: onRetry, onOpenSettings: onOpenSettings);
    // While the AI writes, the list holds its own footprint (shimmering lines under whatever is already
    // known) and the answer draws itself in (AboutReveal, PR #390).
    final generating = state is AboutLoading;
    final showList = generating || rows.isNotEmpty || paragraphs.isNotEmpty;
    return SpringCrossFade(
      childKey: showList,
      child: !showList
          ? Align(
              alignment: AlignmentDirectional.centerStart,
              child: state is AboutReady && _aboutHasNothing(rows, paragraphs, credits)
                  ? const AboutEmptyLine()
                  : status,
            )
          : Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Expanded(
                  child: CollapsedAboutList(
                    rows: rows,
                    paragraphs: paragraphs,
                    songKey: songKey,
                    pullDown: pullDown,
                    generating: generating,
                  ),
                ),
                if (state is AboutKeyMissing || state is AboutError) status,
              ],
            ),
    );
  }
}

/// Ready, and nothing to show: no credit, no fact, no answer (owner 2026-11-27).
bool _aboutHasNothing(List<ReceiptRow> rows, List<AboutParagraph> paragraphs, LyricCredits? credits) =>
    rows.isEmpty && paragraphs.isEmpty && (credits == null || (credits.others.isEmpty && credits.notices.isEmpty));

/// 「这首歌还没有资料。」 where About is ready but empty, collapsed and expanded alike (the album
/// scrapbook's detail_scrap_about_empty, as Android reuses it).
class AboutEmptyLine extends StatelessWidget {
  const AboutEmptyLine({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Text(
      NowPlayingStrings.of(context).aboutEmpty,
      key: const ValueKey('np-about-empty'),
      style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant),
    );
  }
}

class _AboutStatus extends StatelessWidget {
  const _AboutStatus({required this.state, required this.onRetry, required this.onOpenSettings});

  final AboutUiState state;
  final VoidCallback onRetry;
  final VoidCallback onOpenSettings;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final muted = theme.textTheme.bodyMedium?.copyWith(color: colors.onSurfaceVariant);
    final Widget child = switch (state) {
      AboutIdle() => TextButton(onPressed: onRetry, child: Text(strings.songInfoTapLoad)),
      // Loading is the list's own placeholder (CollapsedAboutList), never this status line.
      AboutLoading() => const SizedBox.shrink(),
      AboutKeyMissing() => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(child: Text(strings.aiNoKey(AiServiceScope.of(context)), style: muted)),
          TextButton(onPressed: onOpenSettings, child: Text(strings.songInfoSettings)),
        ],
      ),
      AboutError(:final message) => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(
            child: Text(
              message,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.bodyMedium?.copyWith(color: colors.error),
            ),
          ),
          TextButton(onPressed: onRetry, child: Text(strings.songInfoRetry)),
        ],
      ),
      AboutReady() => const SizedBox.shrink(),
    };
    return SpringCrossFade(fit: StackFit.loose, childKey: state.runtimeType, child: child);
  }
}

/// What a long-pressed About row can do; Now Playing provides it.
final class AboutEntryActions {
  const AboutEntryActions({
    required this.canManage,
    required this.onManage,
    required this.onRegenerate,
    this.regenerating = const {},
  });

  /// The rows the AI is writing again.
  final Set<AboutRef> regenerating;

  /// Whether the song on show has an album page (its scrapbook is there).
  final bool Function() canManage;
  final ValueChanged<SongAboutEntry> onManage;
  final ValueChanged<SongAboutEntry> onRegenerate;
}

/// The expanded About (AboutFullscreenPane): searching, no key (the
/// server's facts, the line and Settings), the error (the facts, the message
/// and Retry), or the receipt and the paragraphs — the credits and facts
/// alone while the AI is still to come or searching. The Ask bar is not here:
/// it is the accessory row's, under the pane. [actions] null: rows take no
/// long press.
class AboutPane extends StatelessWidget {
  const AboutPane({
    super.key,
    required this.state,
    required this.onRetry,
    required this.onOpenSettings,
    this.credits,
    this.facts,
    this.actions,
    this.links = const [],
    this.onOpenLink,
    this.bottomPadding = NowPlayingAboutTokens.paneBottom,
  });

  final AboutUiState state;
  final VoidCallback onRetry;
  final VoidCallback onOpenSettings;

  /// The credits the lyrics source wrote into the lyrics; shown first, with or without the AI.
  final LyricCredits? credits;
  final AboutSourceFacts? facts;
  final AboutEntryActions? actions;

  /// The song on other sites ([aboutLinks], YOI-154, YOI-169), at the end of the review, only while the review shows.
  final List<AboutLink> links;
  final ValueChanged<AboutLink>? onOpenLink;
  final double bottomPadding;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    // The receipt without the AI (no key, or it failed): the lyrics' credits and the server's facts.
    Widget sourceReceipt() {
      final rows = aboutReceiptRows(const [], credits, facts, NowPlayingAboutLabels(strings));
      final c = credits;
      final empty = rows.isEmpty && (c == null || (c.others.isEmpty && c.notices.isEmpty));
      return empty
          ? const SizedBox.shrink()
          : Padding(
              padding: const EdgeInsets.only(bottom: NowPlayingAboutTokens.receiptStatusGap),
              child: AboutReceipt(rows: rows, credits: credits),
            );
    }

    // Credits / server facts already in hand: show them while the AI is still
    // to come or loading. While the AI writes, the page holds its own footprint
    // (AboutWritingPlaceholder) and its answer reveals over it (AboutReveal,
    // PR #390); loading and ready share one content key so it reveals rather
    // than crossfading the whole page.
    final bool showBody =
        state is AboutLoading || state is AboutReady || (state is AboutIdle && aboutHasSourceRows(credits, facts));
    final Object bodyKey = showBody ? _aboutBodyKey : state.runtimeType;
    final Widget body = showBody
        ? _ReadyAbout(
            entries: switch (state) {
              AboutReady(:final entries) => entries,
              _ => const <SongAboutEntry>[],
            },
            generating: state is AboutLoading,
            credits: credits,
            facts: facts,
            actions: actions,
            links: links,
            onOpenLink: onOpenLink,
            bottomPadding: bottomPadding,
          )
        : switch (state) {
            AboutIdle() => const SizedBox.expand(),
            AboutKeyMissing() => SingleChildScrollView(
              padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.paneStatusPadV),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  sourceReceipt(),
                  Text(
                    strings.aiNoKey(AiServiceScope.of(context)),
                    style: theme.textTheme.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
                  ),
                  TextButton(onPressed: onOpenSettings, child: Text(strings.aboutOpenSettings)),
                ],
              ),
            ),
            AboutError(:final message) => SingleChildScrollView(
              padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.paneStatusPadV),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  sourceReceipt(),
                  Text(message, style: theme.textTheme.bodyMedium?.copyWith(color: colors.error)),
                  TextButton(onPressed: onRetry, child: Text(strings.aboutRetry)),
                ],
              ),
            ),
            AboutLoading() || AboutReady() => const SizedBox.expand(),
          };
    return SpringCrossFade(childKey: bodyKey, child: body);
  }
}

/// Content key uniting AboutLoading and AboutReady so the switch is an in-place [AboutReveal].
const _aboutBodyKey = Object();

class _ReadyAbout extends StatefulWidget {
  const _ReadyAbout({
    required this.entries,
    required this.generating,
    required this.credits,
    required this.facts,
    required this.actions,
    required this.links,
    required this.onOpenLink,
    required this.bottomPadding,
  });

  final List<SongAboutEntry> entries;
  final bool generating;
  final LyricCredits? credits;
  final AboutSourceFacts? facts;
  final AboutEntryActions? actions;
  final List<AboutLink> links;
  final ValueChanged<AboutLink>? onOpenLink;
  final double bottomPadding;

  @override
  State<_ReadyAbout> createState() => _ReadyAboutState();
}

class _ReadyAboutState extends State<_ReadyAbout> with TickerProviderStateMixin {
  final ScrollController _scroll = ScrollController();

  /// The bottom fade: shown while there is more below, released at the end
  /// so the last entry reads crisp above the Ask bar (effects spring).
  late final SpringValue _fade = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);

  /// Keeps the page (and where it is scrolled to) as the fade's mask comes and goes around it.
  final GlobalKey _page = GlobalKey();

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_syncFade);
    WidgetsBinding.instance.addPostFrameCallback((_) => _syncFade());
  }

  void _syncFade() {
    if (!mounted || !_scroll.hasClients) return;
    final more = _scroll.position.extentAfter > 1;
    if (MediaQuery.disableAnimationsOf(context)) {
      _fade.snapTo(more ? 1 : 0);
    } else {
      _fade.animateTo(more ? 1 : 0);
    }
  }

  @override
  void didUpdateWidget(_ReadyAbout old) {
    super.didUpdateWidget(old);
    WidgetsBinding.instance.addPostFrameCallback((_) => _syncFade());
  }

  @override
  void dispose() {
    _scroll.dispose();
    _fade.dispose();
    super.dispose();
  }

  void _open(SongAboutEntry entry, String label) {
    final actions = widget.actions;
    if (actions == null) return;
    YoinHaptics.longPress();
    showAboutEntrySheet(context, entry: entry, label: label, actions: actions);
  }

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final actions = widget.actions;
    final regenerating = actions?.regenerating ?? const <AboutRef>{};
    final rows = aboutReceiptRows(widget.entries, widget.credits, widget.facts, NowPlayingAboutLabels(strings));
    final paragraphs = aboutParagraphs(widget.entries, strings.aboutReview);
    return AnimatedBuilder(
      animation: _fade.animation,
      builder: (context, child) {
        final f = _fade.value.clamp(0.0, 1.0);
        if (f <= 0.001) return child!;
        return ShaderMask(
          blendMode: BlendMode.dstIn,
          shaderCallback: (rect) {
            final stop = rect.height <= 0
                ? 1.0
                : (1 - NowPlayingAboutTokens.paneFadeBottom / rect.height).clamp(0.0, 1.0);
            return LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: [
                Colors.white,
                Colors.white,
                Colors.white.withValues(alpha: 1 - f),
              ],
              stops: [0, stop, 1],
            ).createShader(rect);
          },
          child: child,
        );
      },
      child: NotificationListener<ScrollMetricsNotification>(
        key: _page,
        onNotification: (_) {
          _syncFade();
          return false;
        },
        child: SingleChildScrollView(
          controller: _scroll,
          padding: EdgeInsets.only(top: NowPlayingAboutTokens.paneTop, bottom: widget.bottomPadding),
          child: AboutReveal(
            generating: widget.generating,
            placeholder: (_) => AboutWritingPlaceholder(credits: widget.credits, facts: widget.facts),
            content: (_) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                AboutReceipt(
                  rows: rows,
                  credits: widget.credits,
                  thinking: (entry) => regenerating.contains(entry.ref),
                  onLongPress: actions == null ? null : (row) => _open(row.entry!, row.label),
                ),
                // Nothing at all to show (no credits, facts or answers): say so rather than a blank page.
                if (_aboutHasNothing(rows, paragraphs, widget.credits))
                  const Padding(
                    padding: EdgeInsets.symmetric(
                      horizontal: NowPlayingAboutTokens.paragraphInset,
                      vertical: NowPlayingAboutTokens.paneStatusPadV,
                    ),
                    child: Align(alignment: AlignmentDirectional.topStart, child: AboutEmptyLine()),
                  ),
                // The review, the answers and the listener's own entries (written in the scrapbook).
                for (final (i, p) in paragraphs.indexed) ...[
                  if (i > 0)
                    const Padding(
                      padding: EdgeInsets.symmetric(horizontal: NowPlayingAboutTokens.paragraphInset),
                      child: DashedRule(),
                    ),
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: NowPlayingAboutTokens.paragraphInset),
                    child: AboutParagraphSection(
                      paragraph: p,
                      thinking: regenerating.contains(p.entry.ref),
                      onLongPress: actions == null ? null : () => _open(p.entry, p.label),
                      // Only the AI's review, not its answers or the listener's own entries.
                      links: p.entry.isCanonical ? widget.links : const [],
                      onOpenLink: widget.onOpenLink,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The expanded About page's footprint while the AI writes (Android `AboutWritingPlaceholder`).
///
/// Shows the real receipt when source rows/credits already exist, or a 4-line shimmering receipt
/// card otherwise, followed by a 5-line shimmering review paragraph — all sharing one shimmer clock.
class AboutWritingPlaceholder extends StatelessWidget {
  const AboutWritingPlaceholder({super.key, this.credits, this.facts});

  final LyricCredits? credits;
  final AboutSourceFacts? facts;

  @override
  Widget build(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final sourceRows = aboutReceiptRows(const [], credits, facts, NowPlayingAboutLabels(strings));
    final c = credits;
    final knows = sourceRows.isNotEmpty || (c != null && (c.others.isNotEmpty || c.notices.isNotEmpty));
    return AboutShimmerScope(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (knows)
            AboutReceipt(rows: sourceRows, credits: credits)
          else
            DecoratedBox(
              decoration: ShapeDecoration(
                color: colors.surfaceContainerLow,
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(NowPlayingAboutTokens.receiptCorner)),
              ),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: NowPlayingAboutTokens.receiptPadH,
                  vertical: NowPlayingAboutTokens.receiptPadV,
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    for (var i = 0; i < _writingReceiptLines; i++) ...[
                      if (i > 0) const DashedRule(),
                      _ReceiptLinePlaceholder(index: i),
                    ],
                  ],
                ),
              ),
            ),
          const Padding(
            padding: EdgeInsets.symmetric(
              horizontal: NowPlayingAboutTokens.paragraphInset,
              vertical: NowPlayingAboutTokens.paragraphPadV,
            ),
            child: _ParagraphPlaceholder(lines: 5),
          ),
        ],
      ),
    );
  }
}

/// The collapsed About's version of [AboutWritingPlaceholder]: no receipt card, 3 lines each.
class _CollapsedWritingPlaceholder extends StatelessWidget {
  const _CollapsedWritingPlaceholder({required this.rows});

  final List<ReceiptRow> rows;

  @override
  Widget build(BuildContext context) => AboutShimmerScope(
    child: Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (rows.isNotEmpty)
          for (final (i, row) in rows.indexed) ...[
            if (i > 0) const DashedRule(),
            _ReceiptLine(label: row.label, value: row.value),
          ]
        else
          for (var i = 0; i < _collapsedWritingLines; i++) ...[
            if (i > 0) const DashedRule(),
            _ReceiptLinePlaceholder(index: i),
          ],
        const Padding(
          padding: EdgeInsets.only(top: CollapsedAboutMetrics.paragraphTop),
          child: _ParagraphPlaceholder(lines: 3),
        ),
      ],
    ),
  );
}

class _ReceiptLinePlaceholder extends StatelessWidget {
  const _ReceiptLinePlaceholder({required this.index});

  final int index;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final ink = theme.colorScheme.tertiary;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.receiptLinePadV),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: NowPlayingAboutTokens.receiptLabelWidth,
            child: Padding(
              padding: const EdgeInsetsDirectional.only(
                top: NowPlayingAboutTokens.receiptLabelTop,
                end: NowPlayingAboutTokens.receiptLabelGap,
              ),
              child: AboutPlaceholderLines(
                lines: 1,
                style: theme.textTheme.labelMedium,
                color: ink,
                lengths: [_placeholderLabelLengths[index % _placeholderLabelLengths.length]],
              ),
            ),
          ),
          Expanded(
            child: AboutPlaceholderLines(
              lines: 1,
              style: theme.textTheme.bodyMedium,
              color: ink,
              lengths: [_placeholderValueLengths[index % _placeholderValueLengths.length]],
              alignEnd: true,
            ),
          ),
        ],
      ),
    );
  }
}

class _ParagraphPlaceholder extends StatelessWidget {
  const _ParagraphPlaceholder({required this.lines});

  final int lines;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final ink = theme.colorScheme.tertiary;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        AboutPlaceholderLines(lines: 1, style: theme.textTheme.labelLarge, color: ink, lengths: const [0.22]),
        Padding(
          padding: const EdgeInsets.only(top: NowPlayingAboutTokens.paragraphGap),
          child: AboutPlaceholderLines(lines: lines, style: theme.textTheme.bodyMedium, color: ink),
        ),
      ],
    );
  }
}

const int _writingReceiptLines = 4;
const int _collapsedWritingLines = 3;
const List<double> _placeholderLabelLengths = [0.62, 0.5, 0.7, 0.55];
const List<double> _placeholderValueLengths = [0.46, 0.6, 0.38, 0.52];

/// The long-pressed row's sheet (AboutEntrySheet): its heading and the start
/// of its text, then Manage in Scrapbook (when the song has an album page),
/// Regenerate with the AI service in use (not for the listener's own entry) and Share as
/// image (inside Now Playing; not for the listener's own entry either —
/// About's image carries only the AI's words), which opens the share sheet on
/// 关于 with this row's paragraph.
Future<void> showAboutEntrySheet(
  BuildContext context, {
  required SongAboutEntry entry,
  required String label,
  required AboutEntryActions actions,
}) {
  final strings = NowPlayingStrings.of(context);
  final share = NowPlayingShareScope.maybeOf(context);
  final rows = <(String, IconData, VoidCallback)>[
    if (actions.canManage()) (strings.aboutManage, YoinSymbols.note, () => actions.onManage(entry)),
    if (!entry.isOwn)
      (strings.aiRegenerateWith(AiServiceScope.of(context)), YoinSymbols.sparkle, () => actions.onRegenerate(entry)),
    if (!entry.isOwn && share != null)
      (strings.shareSheetTitle, YoinSymbols.share, () => share(ShareRequest(ShareTab.about, aboutFocus: entry))),
  ];
  // A right click in the desktop shell: the same rows as a compact menu at the pointer (YOI-93).
  if (desktopContextMenuAnchor(context) case final at?) {
    return showDesktopContextMenu(
      context,
      position: at,
      builder: (_) => DesktopMenu(
        header: DesktopMenuHeader(title: label, subtitle: entry.answerText.replaceAll('**', '')),
        groups: [
          [for (final (text, icon, run) in rows) DesktopMenuAction(label: text, icon: icon, onTap: run)],
        ],
      ),
    );
  }
  // From the desktop panel (a long press), the sheet opens on the app Navigator beside it.
  final navigator = navigatorContextFrom(context);
  if (navigator == null) return Future.value();
  return showModalBottomSheet<void>(
    context: navigator,
    useSafeArea: false,
    isScrollControlled: true,
    showDragHandle: true,
    builder: (sheet) {
      final theme = Theme.of(sheet);
      final colors = theme.colorScheme;
      final navBottom = MediaQuery.paddingOf(sheet).bottom;
      return ChromeBarSuppression(
        child: Padding(
          padding: EdgeInsets.fromLTRB(
            NowPlayingAboutTokens.sheetPadH,
            0,
            NowPlayingAboutTokens.sheetPadH,
            NowPlayingAboutTokens.sheetPadH + navBottom,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(
                  NowPlayingAboutTokens.sheetHeadingInset,
                  0,
                  NowPlayingAboutTokens.sheetHeadingInset,
                  4,
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      label,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.titleMedium?.copyWith(color: colors.primary),
                    ),
                    Padding(
                      padding: const EdgeInsets.only(top: 2),
                      child: Text.rich(
                        markdownBoldSpan(entry.answerText),
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
                      ),
                    ),
                  ],
                ),
              ),
              if (rows.isNotEmpty) ...[
                const SizedBox(height: NowPlayingAboutTokens.sheetGap - 4),
                for (final (i, (text, icon, run)) in rows.indexed) ...[
                  if (i > 0) const SizedBox(height: SheetTokens.trackMenuRowGap),
                  Material(
                    color: colors.surfaceContainerHigh,
                    shape: aboutSheetSegmentShape(i, rows.length),
                    clipBehavior: Clip.antiAlias,
                    child: InkWell(
                      onTap: () {
                        YoinHaptics.contextClick();
                        Navigator.of(sheet).pop();
                        run();
                      },
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: SheetTokens.trackMenuRowHeight),
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: SheetTokens.trackMenuRowPaddingH),
                          child: Row(
                            children: [
                              Icon(icon, color: colors.onSurfaceVariant),
                              const SizedBox(width: SheetTokens.trackMenuIconGap),
                              Expanded(
                                child: Text(text, style: theme.textTheme.bodyLarge?.copyWith(color: colors.onSurface)),
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
              ],
            ],
          ),
        ),
      );
    },
  );
}

/// A row's shape in a sheet's group (TrackMenuGroup): the outer corners round, the inner ones tighter.
ShapeBorder aboutSheetSegmentShape(int index, int count) {
  const outer = Radius.circular(SheetTokens.segmentOuterCorner);
  const inner = Radius.circular(SheetTokens.segmentInnerCorner);
  final top = index == 0 ? outer : inner;
  final bottom = index == count - 1 ? outer : inner;
  return RoundedRectangleBorder(
    borderRadius: BorderRadius.only(topLeft: top, topRight: top, bottomLeft: bottom, bottomRight: bottom),
  );
}

/// The quick questions as a row of pills that scrolls sideways (QuickPrompts);
/// a tap hands the question to [onPick]. With [fadeEdges] each end fades
/// while more pills lie beyond it.
class QuickPrompts extends StatefulWidget {
  const QuickPrompts({
    super.key,
    required this.prompts,
    required this.container,
    required this.content,
    required this.onPick,
    this.padding = EdgeInsets.zero,
    this.fadeEdges = false,
  });

  final List<String> prompts;
  final Color container;
  final Color content;
  final ValueChanged<String> onPick;
  final EdgeInsetsGeometry padding;
  final bool fadeEdges;

  @override
  State<QuickPrompts> createState() => _QuickPromptsState();
}

class _QuickPromptsState extends State<QuickPrompts> {
  final ScrollController _scroll = ScrollController();
  bool _before = false;
  bool _after = false;

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_sync);
    WidgetsBinding.instance.addPostFrameCallback((_) => _sync());
  }

  void _sync() {
    if (!mounted || !_scroll.hasClients) return;
    final before = _scroll.position.extentBefore > 1;
    final after = _scroll.position.extentAfter > 1;
    if (before != _before || after != _after) {
      setState(() {
        _before = before;
        _after = after;
      });
    }
  }

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final style = Theme.of(context).textTheme.labelLarge?.copyWith(fontWeight: FontWeight.w500, color: widget.content);
    Widget row = SingleChildScrollView(
      controller: _scroll,
      scrollDirection: Axis.horizontal,
      padding: widget.padding,
      child: Row(
        children: [
          for (final (i, p) in widget.prompts.indexed) ...[
            if (i > 0) const SizedBox(width: NowPlayingAboutTokens.promptGap),
            Material(
              color: widget.container,
              shape: const StadiumBorder(),
              clipBehavior: Clip.antiAlias,
              child: InkWell(
                onTap: () {
                  YoinHaptics.tick();
                  widget.onPick(p);
                },
                child: Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: NowPlayingAboutTokens.promptPadH,
                    vertical: NowPlayingAboutTokens.promptPadV,
                  ),
                  child: Text(p, maxLines: 1, style: style),
                ),
              ),
            ),
          ],
        ],
      ),
    );
    if (widget.fadeEdges) {
      row = NotificationListener<ScrollMetricsNotification>(
        onNotification: (_) {
          _sync();
          return false;
        },
        child: ShaderMask(
          blendMode: BlendMode.dstIn,
          shaderCallback: (rect) {
            final f = rect.width <= 0 ? 0.0 : (NowPlayingAboutTokens.promptFadeEdge / rect.width).clamp(0.0, 0.5);
            return LinearGradient(
              colors: [
                Colors.white.withValues(alpha: _before ? 0 : 1),
                Colors.white,
                Colors.white,
                Colors.white.withValues(alpha: _after ? 0 : 1),
              ],
              stops: [0, f, 1 - f, 1],
            ).createShader(rect);
          },
          child: row,
        ),
      );
    }
    return Semantics(label: NowPlayingStrings.of(context).quickPromptsLabel, container: true, child: row);
  }
}
