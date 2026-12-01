/// The bottom pills' parts (Android BottomPills.kt): one pill that widens
/// its label under the finger and folds to its icon when the row is narrow,
/// the measure-first rule that decides the fold, and whether the song's
/// service offers Devices at all.
library;

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../data/model/model.dart';
import '../../theme/motion.dart';
import '../../theme/tokens.dart';
import '../haptics.dart';

/// Whether the pills can carry their labels in [maxWidth] (Android
/// rememberBottomPillsLayout): measure first, never drop a pill.
@immutable
final class BottomPillsLayout {
  const BottomPillsLayout({required this.labelled, required this.iconOnlyWidth, required this.maxWidth});

  /// Every pill shows its label.
  final bool labelled;
  final double iconOnlyWidth;
  final double maxWidth;

  /// In icon-only mode a pressed pill still opens its label when that alone fits.
  bool fitsPressedLabel(double labelWidth) =>
      iconOnlyWidth + NowPlayingTokens.pillLabelGap + labelWidth <= maxWidth - NowPlayingTokens.pillsSafetyMargin;
}

/// Whether Now Playing offers Devices for a song of [provider] (Android
/// `ServiceFeatures.hasDevices`): every service but Apple Music, which has no
/// output of Yoin's own to pick (owner 2026-12-01 「Apple music的 devices 应该删掉」).
bool devicesShownFor(String? provider) => provider != MediaId.providerAppleMusic;

/// The fold for pills with [labelWidths] in [maxWidth].
BottomPillsLayout bottomPillsLayout({required double maxWidth, required List<double> labelWidths}) {
  const bare = NowPlayingTokens.pillPaddingH * 2 + NowPlayingTokens.pillIcon;
  final gaps = NowPlayingTokens.pillGap * (labelWidths.length - 1);
  final iconOnly =
      (bare > NowPlayingTokens.pillIconOnlyMin ? bare : NowPlayingTokens.pillIconOnlyMin) * labelWidths.length + gaps;
  var labelled = gaps;
  for (final w in labelWidths) {
    labelled += bare + NowPlayingTokens.pillLabelGap + w;
  }
  return BottomPillsLayout(
    labelled: labelled <= maxWidth - NowPlayingTokens.pillsSafetyMargin,
    iconOnlyWidth: iconOnly,
    maxWidth: maxWidth,
  );
}

/// [label]'s width in the pills' label style.
double pillLabelWidth(BuildContext context, String label) {
  final style = Theme.of(context).textTheme.labelMedium!;
  return (TextPainter(
    text: TextSpan(text: label, style: style),
    textDirection: Directionality.of(context),
    textScaler: MediaQuery.textScalerOf(context),
    maxLines: 1,
  )..layout()).width;
}

/// One Now Playing pill (BottomPills PillButton): icon, then a label that
/// widens by 80 % while pressed (labelled rows) and folds away on the
/// effects spring when the row is too narrow ([showLabel] false). In a
/// folded row the pressed pill may still open its label ([labelOnPress]).
/// [onPressedChanged] lets the row fold the other pills' labels meanwhile.
class NowPlayingPillButton extends StatefulWidget {
  const NowPlayingPillButton({
    super.key,
    required this.icon,
    required this.label,
    required this.onTap,
    required this.background,
    required this.foreground,
    this.corner,
    this.showLabel = true,
    this.labelOnPress = false,
    this.pressWiden = true,
    this.onPressedChanged,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final Color background;
  final Color foreground;

  /// Rounded-rectangle corner; null = capsule.
  final double? corner;
  final bool showLabel;
  final bool labelOnPress;

  /// Whether a pressed label widens (labelled rows only; Android pressWiden).
  final bool pressWiden;
  final ValueChanged<bool>? onPressedChanged;

  @override
  State<NowPlayingPillButton> createState() => _NowPlayingPillButtonState();
}

class _NowPlayingPillButtonState extends State<NowPlayingPillButton> with TickerProviderStateMixin {
  late final SpringValue _press = SpringValue(vsync: this, initial: 0, spring: YoinSprings.standardFastSpatial);
  late final SpringValue _label = SpringValue(
    vsync: this,
    initial: widget.showLabel ? 1 : 0,
    spring: YoinSprings.fastEffects,
  );
  bool _pressed = false;

  @override
  void didUpdateWidget(NowPlayingPillButton old) {
    super.didUpdateWidget(old);
    _syncLabel();
  }

  void _syncLabel() => _label.animateTo(widget.showLabel || (_pressed && widget.labelOnPress) ? 1 : 0);

  void _setPressed(bool pressed) {
    if (_pressed == pressed) return;
    _pressed = pressed;
    // Icon-only rows don't widen a pressed label past its natural width.
    _press.animateTo(pressed && widget.pressWiden && widget.showLabel ? 1 : 0);
    _syncLabel();
    widget.onPressedChanged?.call(pressed);
  }

  @override
  void dispose() {
    _press.dispose();
    _label.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final style = Theme.of(context).textTheme.labelMedium!.copyWith(color: widget.foreground);
    final labelWidth = pillLabelWidth(context, widget.label);
    const bare = NowPlayingTokens.pillPaddingH * 2 + NowPlayingTokens.pillIcon;
    final corner = widget.corner;
    final shape = corner == null
        ? const StadiumBorder() as ShapeBorder
        : RoundedRectangleBorder(borderRadius: BorderRadius.circular(corner));
    return Semantics(
      button: true,
      label: widget.label,
      onTap: widget.onTap,
      excludeSemantics: true,
      child: GestureDetector(
        onTapDown: (_) => _setPressed(true),
        onTapUp: (_) => _setPressed(false),
        onTapCancel: () => _setPressed(false),
        onTap: widget.onTap,
        child: AnimatedBuilder(
          animation: Listenable.merge([_press.animation, _label.animation]),
          builder: (context, _) {
            final fraction = _label.value.clamp(0.0, 1.0);
            final open =
                (NowPlayingTokens.pillLabelGap + labelWidth * (1 + NowPlayingTokens.pillPressWiden * _press.value)) *
                fraction;
            final width = bare + open;
            return Container(
              height: NowPlayingTokens.pillHeight,
              width: width < NowPlayingTokens.pillIconOnlyMin ? NowPlayingTokens.pillIconOnlyMin : width,
              decoration: ShapeDecoration(color: widget.background, shape: shape),
              alignment: Alignment.center,
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(widget.icon, size: NowPlayingTokens.pillIcon, color: widget.foreground),
                  ClipRect(
                    child: Align(
                      alignment: AlignmentDirectional.centerStart,
                      widthFactor: fraction,
                      child: Opacity(
                        opacity: fraction,
                        child: Padding(
                          padding: const EdgeInsetsDirectional.only(start: NowPlayingTokens.pillLabelGap),
                          child: Text(widget.label, style: style, maxLines: 1, softWrap: false),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            );
          },
        ),
      ),
    );
  }
}

/// The Devices pill: primary, a 20 dp corner (BottomPills' Devices).
class NowPlayingDevicesPill extends StatelessWidget {
  const NowPlayingDevicesPill({
    super.key,
    required this.label,
    required this.onTap,
    this.showLabel = true,
    this.labelOnPress = false,
    this.pressWiden = true,
    this.onPressedChanged,
  });

  final String label;
  final VoidCallback onTap;
  final bool showLabel;
  final bool labelOnPress;
  final bool pressWiden;
  final ValueChanged<bool>? onPressedChanged;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return NowPlayingPillButton(
      key: const ValueKey('np-pill-devices'),
      icon: YoinSymbols.devices,
      label: label,
      onTap: () {
        YoinHaptics.contextClick();
        onTap();
      },
      background: colors.primary,
      foreground: colors.onPrimary,
      corner: NowPlayingTokens.devicesPillCorner,
      showLabel: showLabel,
      labelOnPress: labelOnPress,
      pressWiden: pressWiden,
      onPressedChanged: onPressedChanged,
    );
  }
}
