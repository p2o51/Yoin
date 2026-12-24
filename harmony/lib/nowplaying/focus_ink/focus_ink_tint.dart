import 'package:flutter/material.dart';

import 'ink_color.dart';
import 'focus_ink_host.dart';
import 'ink_idle.dart';

Color _colour(Rgb c) => Color.from(alpha: 1, red: c[0].clamp(0, 1), green: c[1].clamp(0, 1), blue: c[2].clamp(0, 1));

/// [child] in the ink's own colours as Focus opens (Android rememberFocusTextColor / rememberFocusKeyColors): the
/// title's ink for the title, the times and the values, its thinner one for the artist, and the same ink steeped by
/// degrees for the keys. The keys and the type take them from the theme, so nothing else about them changes.
class FocusInkTint extends StatelessWidget {
  const FocusInkTint({super.key, this.host, required this.child});

  /// Null: the one above.
  final FocusInkHost? host;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final host = this.host ?? FocusInkScope.maybeOf(context);
    if (host == null) return child;
    return ValueListenableBuilder(
      valueListenable: host.look,
      child: child,
      builder: (context, look, child) {
        final theme = Theme.of(context);
        final t = look?.shown ?? 0;
        // (always the same tree: nothing under it is rebuilt from scratch as Focus opens)
        if (look == null || t <= 0.001) return Theme(data: theme, child: child!);
        final c = theme.colorScheme;
        Color to(Color from, Rgb ink) => Color.lerp(from, _colour(ink), t)!;
        final keys = look.keys;
        return Theme(
          data: theme.copyWith(
            colorScheme: c.copyWith(
              onSurface: to(c.onSurface, look.title),
              onSurfaceVariant: to(c.onSurfaceVariant, look.dim),
              primary: to(c.primary, keys.strong.fill),
              onPrimary: to(c.onPrimary, keys.strong.glyph),
              secondary: to(c.secondary, keys.middle.fill),
              onSecondary: to(c.onSecondary, keys.middle.glyph),
              secondaryContainer: to(c.secondaryContainer, keys.quiet.fill),
              onSecondaryContainer: to(c.onSecondaryContainer, keys.quiet.glyph),
              tertiaryContainer: to(c.tertiaryContainer, keys.quiet.fill),
              onTertiaryContainer: to(c.onTertiaryContainer, keys.quiet.glyph),
            ),
          ),
          child: child!,
        );
      },
    );
  }
}

/// The whole transport as the controls step away, its progress line with it: it fades, and takes no more taps.
class FocusInkControls extends StatelessWidget {
  const FocusInkControls({super.key, required this.away, required this.child});

  /// 0 here, 1 gone.
  final Animation<double> away;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final host = FocusInkScope.maybeOf(context);
    return AnimatedBuilder(
      animation: away,
      child: Focus(
        canRequestFocus: false,
        skipTraversal: true,
        onFocusChange: (has) =>
            host?.keysFocused?.call(has && FocusManager.instance.highlightMode == FocusHighlightMode.traditional),
        child: FocusInkTint(child: child),
      ),
      builder: (context, child) {
        final alpha = focusKeysAlpha(away.value.clamp(0.0, 1.0));
        return AbsorbPointer(
          absorbing: alpha <= 0,
          child: Opacity(opacity: alpha, alwaysIncludeSemantics: true, child: child),
        );
      },
    );
  }
}

/// The app's own cover or list under the stage: kept for taps, screen readers and the flight to the bar, drawn only
/// as far as the stage doesn't paint it.
class FocusInkOwned extends StatelessWidget {
  const FocusInkOwned({super.key, required this.of, required this.child});
  final ValueNotifier<double> Function(FocusInkHost host) of;
  final Widget child;

  static ValueNotifier<double> cover(FocusInkHost host) => host.coverOwned;
  static ValueNotifier<double> lyrics(FocusInkHost host) => host.lyricsOwned;

  @override
  Widget build(BuildContext context) {
    final host = FocusInkScope.maybeOf(context);
    if (host == null) return child;
    return ValueListenableBuilder(
      valueListenable: of(host),
      child: child,
      builder: (context, owned, child) =>
          Opacity(opacity: (1 - owned).clamp(0.0, 1.0), alwaysIncludeSemantics: true, child: child),
    );
  }
}
