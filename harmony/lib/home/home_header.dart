import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../settings/settings_screen.dart';
import '../theme/theme.dart';
import '../theme/tokens.dart';
import 'home_account_switcher.dart';
import 'home_greeting_intro.dart';
import 'home_memory_bubble.dart';
import 'home_metrics.dart';
import 'home_selection.dart';
import 'home_strings.dart';
import 'home_view_model.dart';
import 'widgets/seam.dart';

/// The greeting's day part, recomputed at the top of each hour (+500 ms).
class HomeGreeting extends Notifier<HomeDayPart> {
  Timer? _timer;

  @override
  HomeDayPart build() {
    ref.onDispose(() => _timer?.cancel());
    final now = ref.watch(homeClockProvider)();
    _schedule(now);
    return homeDayPartAt(now.hour);
  }

  void _schedule(DateTime now) {
    _timer?.cancel();
    _timer = Timer(untilNextHour(now), () {
      final next = ref.read(homeClockProvider)();
      state = homeDayPartAt(next.hour);
      _schedule(next);
    });
  }
}

final homeGreetingProvider = NotifierProvider<HomeGreeting, HomeDayPart>(HomeGreeting.new);

/// The header's greeting: titleMedium in the rounded cut (ROND 100), Medium, onSurfaceVariant.
TextStyle homeGreetingStyle(ColorScheme colors) => gsf(
  TypeTokens.titleMedium.size,
  weight: 500,
  height: TypeTokens.titleMedium.lineHeight / TypeTokens.titleMedium.size,
  round: 100,
).copyWith(color: colors.onSurfaceVariant);

/// The header's "Home": headlineMedium (landscape handset: headlineSmall) in the rounded cut, Medium, onSurface;
/// a title, so at the display optical size (D2, Android GoogleSansFlexRoundedDisplay).
TextStyle homeTitleStyle(ColorScheme colors, {bool compact = false}) {
  final token = compact ? TypeTokens.headlineSmall : TypeTokens.headlineMedium;
  return gsf(token.size, weight: 500, height: token.lineHeight / token.size, round: 100, display: true)
      .copyWith(color: colors.onSurface);
}

/// Opens Settings (PushPage): the account list, where accounts are
/// switched, removed and added.
void openHomeSettings(BuildContext context) => openSettings(context);

/// Header, one row (owner 2026-11-27): the big "Home" title on the left, the
/// greeting right-aligned on the same row 8 dp before the account control on
/// the right. With an account, Memories' ⌄ rests at the page's top
/// centre and its bubble speaks over the title ([HomeMemoryBubble], Android's
/// Recommended entry; the header pill is retired). Rounded cut (ROND 100),
/// Medium weight.
class HomeHeader extends ConsumerWidget {
  const HomeHeader({
    super.key,
    required this.accountTitle,
    required this.compactHeight,
    this.onEditHome,
    this.editProgress,
    this.editAction,
    @visibleForTesting this.greetingOverride,
  });

  /// Stands in for the time-of-day greeting: review renders only (Android LocalHomeGreetingOverride).
  final String? greetingOverride;

  /// What stands where the account control was while editing: the switch to the compact list
  /// (HomeEditViewToggle, Android HomeEditHeader).
  final Widget? editAction;

  /// The account card's "Edit Home" entry.
  final VoidCallback? onEditHome;

  /// Edit Home's progress P (0 = normal, 1 = editing): the title crossfades to
  /// "Edit Home" and the account control fades away over the first half (Undo
  /// and Done are the bar's, BarEditPose).
  final Animation<double>? editProgress;

  /// null = no account: a Settings gear instead of the avatar.
  final String? accountTitle;
  final bool compactHeight;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = HomeStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final part = ref.watch(homeGreetingProvider);
    final greetingStyle = homeGreetingStyle(colors);
    final titleStyle = homeTitleStyle(colors, compact: compactHeight);
    final title = accountTitle;
    final rowTop = MediaQuery.viewPaddingOf(context).top + HomeFeedMetrics.headerTopPadding;
    final header = Padding(
      padding: EdgeInsets.only(top: rowTop),
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: HomeFeedMetrics.headerMinHeight),
        // One row (owner 2026-11-27): "Home" on the left ("Edit Home" over it through P), the
        // greeting right-aligned beside the account control; on a cold start the Yoin mark blooms
        // at the title first (HomeGreetingTitle.kt, HomeEditorialContent.kt HomeContentHeader).
        child: HomeIntro(
          child: Row(
            children: [
              MemoryBubbleTitle(
                child: Padding(
                  padding: const EdgeInsetsDirectional.only(end: HomeTokens.headerTitleBreathing),
                  child: HomeIntroTitle(
                    child: _EditCrossfade(
                      progress: editProgress,
                      normal: SeamFade(
                        fontSize: titleStyle.fontSize!,
                        child: Text(strings.title, style: titleStyle, maxLines: 1, softWrap: false),
                      ),
                      editing: SeamFade(
                        fontSize: titleStyle.fontSize!,
                        child: Text(strings.editTitle, style: titleStyle, maxLines: 1, softWrap: false),
                      ),
                      alignment: AlignmentDirectional.centerStart,
                      // "Edit Home" lays over "Home" and reaches into the greeting's place, gone by then.
                      overhang: true,
                      // "Home" fades out early, "Edit Home" later (HomeEditHeader.kt).
                      out: HomeEditMetrics.titleOut,
                      into: HomeEditMetrics.titleIn,
                    ),
                  ),
                ),
              ),
              Expanded(
                child: Align(
                  alignment: AlignmentDirectional.centerEnd,
                  heightFactor: 1,
                  child: Padding(
                    padding: const EdgeInsetsDirectional.only(end: HomeHeaderMetrics.greetingEndGap),
                    child: MemoryBubbleGreeting(
                      child: HomeIntroGreeting(
                        // It fades out with the header's controls through P.
                        child: _EditCrossfade(
                          progress: editProgress,
                          alignment: AlignmentDirectional.centerEnd,
                          out: HomeEditMetrics.iconsOut,
                          normal: SeamFade(
                            fontSize: greetingStyle.fontSize!,
                            child: HomeGreetingText(text: greetingOverride ?? strings.greeting(part), style: greetingStyle),
                          ),
                          editing: const SizedBox.shrink(),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
              const SizedBox(width: HomeHeaderMetrics.avatarGap),
              SeamFade(
                fontSize: HomeHeaderMetrics.avatar,
                child: _EditCrossfade(
                  progress: editProgress,
                  alignment: AlignmentDirectional.centerEnd,
                  // The header's controls are gone, and stop taking input, at P one half.
                  out: HomeEditMetrics.iconsOut,
                  normal: title == null
                      ? IconButton(
                          icon: Icon(YoinSymbols.settings, color: colors.onSurfaceVariant),
                          tooltip: strings.settingsCd,
                          onPressed: () => openHomeSettings(context),
                        )
                      : HomeAccountButton(
                          fallbackTitle: title,
                          fallback: AccountMonogram(name: title),
                          onEditHome: onEditHome,
                        ),
                  editing: editAction ?? const SizedBox.shrink(),
                ),
              ),
            ],
          ),
        ),
      ),
    );
    // Around the row from the first frame, account or not: put in later, it would start the row over and cut the
    // cold start's intro off.
    return HomeMemoryBubble(
      present: title != null,
      rowTop: rowTop,
      trailingReserve: HomeHeaderMetrics.avatarGap + HomeHeaderMetrics.touchBox,
      child: header,
    );
  }
}

/// The header's greeting: right-aligned, [HomeHeaderMetrics.greetingMaxLines]
/// lines at most (then an ellipsis), so the row stays within the avatar's
/// 48 dp. When it wraps, the lines are balanced — two even halves rather than a
/// long line over a word (Android LineBreak.Heading; Flutter has none, so the
/// box is narrowed to [balancedTextWidth]).
class HomeGreetingText extends StatefulWidget {
  const HomeGreetingText({super.key, required this.text, required this.style});

  final String text;
  final TextStyle style;

  @override
  State<HomeGreetingText> createState() => _HomeGreetingTextState();
}

class _HomeGreetingTextState extends State<HomeGreetingText> {
  // The last measure: the header rebuilds every frame through P, the text and the width rarely change.
  (String, TextStyle, double, TextScaler, TextDirection)? _key;
  double _width = 0;

  double _measure(double maxWidth, TextScaler scaler, TextDirection direction) {
    final key = (widget.text, widget.style, maxWidth, scaler, direction);
    if (key != _key) {
      _key = key;
      _width = balancedTextWidth(
        text: widget.text,
        style: widget.style,
        maxWidth: maxWidth,
        maxLines: HomeHeaderMetrics.greetingMaxLines,
        textScaler: scaler,
        textDirection: direction,
      );
    }
    return _width;
  }

  @override
  Widget build(BuildContext context) {
    final scaler = MediaQuery.textScalerOf(context);
    final direction = Directionality.of(context);
    return LayoutBuilder(
      builder: (context, constraints) {
        final max = constraints.maxWidth;
        final width = max.isFinite ? _measure(max, scaler, direction) : max;
        return ConstrainedBox(
          constraints: BoxConstraints(maxWidth: width),
          child: Text(
            widget.text,
            style: widget.style,
            textAlign: TextAlign.end,
            maxLines: HomeHeaderMetrics.greetingMaxLines,
            overflow: TextOverflow.ellipsis,
          ),
        );
      },
    );
  }
}

/// The narrowest width up to [maxWidth] that still sets [text] in as few lines
/// as [maxWidth] does, when that is 2..[maxLines]: the lines come out even. One
/// line, or more than [maxLines] (it ellipsizes), keeps [maxWidth].
double balancedTextWidth({
  required String text,
  required TextStyle style,
  required double maxWidth,
  required TextScaler textScaler,
  required TextDirection textDirection,
  int maxLines = 2,
}) {
  final painter = TextPainter(
    text: TextSpan(text: text, style: style),
    textDirection: textDirection,
    textScaler: textScaler,
  );
  try {
    int linesAt(double width) {
      painter.layout(maxWidth: width);
      return painter.computeLineMetrics().length;
    }

    final lines = linesAt(maxWidth);
    if (lines <= 1 || lines > maxLines) return maxWidth;
    // Fewer than [lines] lines can't be had (maxWidth is the widest), so search for the narrowest width
    // that keeps [lines]; below it the text takes another line.
    var lo = painter.maxIntrinsicWidth / lines;
    var hi = maxWidth;
    if (lo >= hi) return maxWidth;
    for (var i = 0; i < 12 && hi - lo > 0.5; i++) {
      final mid = (lo + hi) / 2;
      if (linesAt(mid) <= lines) {
        hi = mid;
      } else {
        lo = mid;
      }
    }
    return hi.ceilToDouble().clamp(0.0, maxWidth);
  } finally {
    painter.dispose();
  }
}

/// [normal] and [editing] on the edit progress: [normal] fades out over the
/// [out] window and [editing] in over [into] (smoothstep); the one leaving
/// stops taking input past halfway. Without a progress, [normal] alone.
class _EditCrossfade extends StatelessWidget {
  const _EditCrossfade({
    required this.progress,
    required this.normal,
    required this.editing,
    required this.alignment,
    this.out = (0.0, 1.0),
    this.into = (0.0, 1.0),
    this.overhang = false,
  });

  final Animation<double>? progress;
  final Widget normal;
  final Widget editing;
  final AlignmentGeometry alignment;
  final (double, double) out;
  final (double, double) into;

  /// [editing] takes no room: [normal] alone sizes the box, [editing] sits at its start and may reach
  /// past its end (unclipped).
  final bool overhang;

  static double _window((double, double) w, double e) {
    final t = ((e - w.$1) / (w.$2 - w.$1)).clamp(0.0, 1.0);
    return t * t * (3 - 2 * t);
  }

  @override
  Widget build(BuildContext context) {
    final p = progress;
    if (p == null) return normal;
    return AnimatedBuilder(
      animation: p,
      builder: (context, _) {
        final e = p.value.clamp(0.0, 1.0);
        // One structure throughout, so [normal] keeps its state.
        final shown = IgnorePointer(
          ignoring: e < 0.5,
          child: Opacity(opacity: _window(into, e), child: editing),
        );
        return Stack(
          alignment: alignment,
          clipBehavior: overhang ? Clip.none : Clip.hardEdge,
          children: [
            IgnorePointer(
              ignoring: e > 0.5,
              child: Opacity(opacity: 1 - _window(out, e), child: normal),
            ),
            if (e > 0.001)
              if (overhang)
                PositionedDirectional(
                  start: 0,
                  top: 0,
                  bottom: 0,
                  child: Align(alignment: AlignmentDirectional.centerStart, widthFactor: 1, child: shown),
                )
              else
                shown,
          ],
        );
      },
    );
  }
}

/// A 32 dp monogram badge with a surfaceContainer ring: the header's stand-in
/// while the account cards (Settings' AccountAvatar) load.
class AccountMonogram extends StatelessWidget {
  const AccountMonogram({super.key, required this.name});
  final String name;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final trimmed = name.trim();
    final letter = trimmed.isEmpty ? '?' : String.fromCharCode(trimmed.runes.first).toUpperCase();
    return Container(
      width: HomeHeaderMetrics.avatar,
      height: HomeHeaderMetrics.avatar,
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        color: colors.primaryContainer,
        border: Border.all(color: colors.surfaceContainer, width: HomeHeaderMetrics.avatarRing),
      ),
      alignment: Alignment.center,
      child: Text(letter, style: gsf(TypeTokens.titleSmall.size, weight: 600, round: 100).copyWith(color: colors.onPrimaryContainer)),
    );
  }
}

/// HomeSectionTitle: Google Sans Flex 18 SemiBold, onSurface. Bare: only the
/// Activities call site adds [HomeSectionMetrics.titleBottomPadding] below.
class HomeSectionTitle extends StatelessWidget {
  const HomeSectionTitle(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) {
    final style = gsf(
      HomeSectionMetrics.titleSize,
      weight: 600,
      height: TypeTokens.titleLarge.lineHeight / HomeSectionMetrics.titleSize,
    ).copyWith(color: Theme.of(context).colorScheme.onSurface);
    return SeamFade(
      fontSize: style.fontSize!,
      child: Text(text, style: style, maxLines: 1, overflow: TextOverflow.ellipsis),
    );
  }
}
