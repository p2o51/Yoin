/// A demo's steps under its phone (Android ui/tips/TipDemoSteps.kt): one dot
/// per step (the current one a short pill in the primary colour) and the
/// current step's line, always two lines' room so the phone never moves as
/// the line changes. The line cross-fades on the effects spring; the dots'
/// width follows the spatial spring.
library;

import 'package:flutter/material.dart';

import '../theme/motion.dart';
import '../theme/tokens.dart';
import 'tip_scene_parts.dart';

class DemoSteps extends StatelessWidget {
  const DemoSteps({super.key, required this.step, required this.lines, required this.phone});

  final int step;
  final List<String> lines;
  final Widget phone;

  @override
  Widget build(BuildContext context) {
    final shown = step.clamp(0, lines.length - 1);
    final theme = Theme.of(context);
    final style = theme.textTheme.bodyMedium!.copyWith(color: theme.colorScheme.onSurfaceVariant);
    final lineHeight = (style.fontSize ?? 14) * (style.height ?? 1.4) * 2;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        phone,
        const SizedBox(height: TipStepTokens.phoneGap),
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (var i = 0; i < lines.length; i++) ...[
              if (i > 0) const SizedBox(width: TipStepTokens.dotGap),
              DemoSpring(
                target: i == shown ? 1 : 0,
                builder: (context, t) => Container(
                  width: TipStepTokens.dot + (TipStepTokens.dotOn - TipStepTokens.dot) * t.clamp(0.0, 1.5),
                  height: TipStepTokens.dot,
                  decoration: ShapeDecoration(
                    color: Color.lerp(theme.colorScheme.outlineVariant, theme.colorScheme.primary, t.clamp(0.0, 1.0)),
                    shape: const StadiumBorder(),
                  ),
                ),
              ),
            ],
          ],
        ),
        const SizedBox(height: TipStepTokens.lineGap),
        ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: TipStepTokens.lineMaxWidth),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: TipStepTokens.linePadH),
            child: SizedBox(
              height: lineHeight,
              width: double.infinity,
              child: _FadeLine(text: lines[shown], style: style),
            ),
          ),
        ),
      ],
    );
  }
}

/// The step's line, the old one fading out as the new one fades in.
class _FadeLine extends StatefulWidget {
  const _FadeLine({required this.text, required this.style});

  final String text;
  final TextStyle style;

  @override
  State<_FadeLine> createState() => _FadeLineState();
}

class _FadeLineState extends State<_FadeLine> with TickerProviderStateMixin {
  late String _current = widget.text;
  String? _leaving;
  late final SpringValue _in;

  @override
  void initState() {
    super.initState();
    _in = SpringValue(vsync: this, initial: 1, spring: YoinSprings.defaultEffects);
  }

  @override
  void didUpdateWidget(_FadeLine old) {
    super.didUpdateWidget(old);
    if (widget.text == _current) return;
    _leaving = _current;
    _current = widget.text;
    if (MediaQuery.disableAnimationsOf(context)) {
      _leaving = null;
      _in.snapTo(1);
    } else {
      _in.snapTo(0);
      _in.animateTo(1);
    }
  }

  @override
  void dispose() {
    _in.dispose();
    super.dispose();
  }

  Widget _line(String text) => Text(
    text,
    textAlign: TextAlign.center,
    maxLines: 2,
    overflow: TextOverflow.ellipsis,
    style: widget.style,
  );

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _in.animation,
    builder: (context, _) {
      final t = _in.value.clamp(0.0, 1.0);
      return Stack(
        alignment: Alignment.topCenter,
        children: [
          if (_leaving case final leaving? when t < 1) Opacity(opacity: 1 - t, child: _line(leaving)),
          Opacity(opacity: t, child: _line(_current)),
        ],
      );
    },
  );
}
