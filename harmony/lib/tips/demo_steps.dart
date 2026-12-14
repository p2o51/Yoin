/// A tip that teaches several things at once (a redone page, a feature with more than one way in) acts them
/// out one after another on its phone, and says each under it (Android ui/tips/TipDemoSteps.kt `DemoSteps`):
/// the step's dot, then its one short line. The script moves the step on as it goes; the line cross-fades and
/// the dots follow. The tip's own title and line still say the whole; these lines are the demo's captions
/// (decorative to screen readers, as the phone is: TipIllustration).
library;

import 'package:flutter/material.dart';

import '../theme/motion.dart';
import 'tip_scene_parts.dart' show DemoSpring;

/// One step's caption, in English and in Chinese (Android's own strings, values and values-zh-rCN).
@immutable
final class DemoStepLine {
  const DemoStepLine(this.en, this.zh);
  final String en;
  final String zh;

  String of({required bool zh}) => zh ? this.zh : en;
}

/// The step shown: [step] kept to the [count] lines there are.
int demoStepShown(int step, int count) => count == 0 ? 0 : step.clamp(0, count - 1);

/// The phone, then the step dots, then the current step's line.
class DemoSteps extends StatelessWidget {
  const DemoSteps({super.key, required this.step, required this.lines, required this.phone});

  final int step;
  final List<DemoStepLine> lines;
  final Widget phone;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final zh = Localizations.maybeLocaleOf(context)?.languageCode == 'zh';
    final shown = demoStepShown(step, lines.length);
    final style = Theme.of(context).textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant);
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        phone,
        const SizedBox(height: DemoStepTokens.dotsTop),
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (var i = 0; i < lines.length; i++) ...[
              if (i > 0) const SizedBox(width: DemoStepTokens.dotGap),
              DemoSpring(
                target: i == shown ? 1 : 0,
                spring: YoinSprings.defaultSpatial,
                builder: (context, on) => Container(
                  width: DemoStepTokens.dot + (DemoStepTokens.dotOnWidth - DemoStepTokens.dot) * on.clamp(0.0, 1.2),
                  height: DemoStepTokens.dot,
                  decoration: ShapeDecoration(
                    color: Color.lerp(colors.outlineVariant, colors.primary, on.clamp(0.0, 1.0)),
                    shape: const StadiumBorder(),
                  ),
                ),
              ),
            ],
          ],
        ),
        const SizedBox(height: DemoStepTokens.lineTop),
        ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: DemoStepTokens.lineMaxWidth),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Stack(
              alignment: Alignment.topCenter,
              children: [
                // Always two lines' room, so the phone above never moves as the line changes.
                Opacity(opacity: 0, child: Text(' \n ', style: style, maxLines: 2)),
                AnimatedSwitcher(
                  duration: DemoStepTokens.fade,
                  layoutBuilder: (current, previous) => Stack(
                    alignment: Alignment.topCenter,
                    children: [...previous, ?current],
                  ),
                  child: SizedBox(
                    key: ValueKey(shown),
                    width: double.infinity,
                    child: Text(
                      lines.isEmpty ? '' : lines[shown].of(zh: zh),
                      style: style,
                      textAlign: TextAlign.center,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

/// Android TipDemoSteps.kt's numbers.
abstract final class DemoStepTokens {
  static const double dotsTop = 14;
  static const double lineTop = 8;
  static const double dot = 6;
  static const double dotOnWidth = 18;
  static const double dotGap = 6;
  static const double lineMaxWidth = 340;
  static const Duration fade = Duration(milliseconds: 250);
}
