/// A page's own actions in the floating bar's pill (Android
/// ui/component/FloatingActions.kt, YOI-54): no fixed, edge-attached action
/// bar. The content fills the box and scrolls on under the pill, down to the
/// window's bottom edge, its graphics breaking into the bar's halftone field
/// there as Home's feed does under the Button Group.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../../home/widgets/seam.dart' show SeamFlow;
import '../../theme/tokens.dart';
import '../adaptive/yoin_window_info.dart';
import 'seam/chrome_seam.dart' show SeamBackground;
import 'seam/seam_field.dart';

/// [builder]'s scroll container under [actions], which float in the bar's pill
/// at the bottom, above the navigation bar and the keyboard. [builder] gets
/// the controller its scrollable must take and the padding that content must
/// end with, so the last row can scroll clear of the pill.
///
/// The pill is this box's own bar for the seams' bottom field, never the
/// window's. It takes the window's bar form: the portrait bar, or the centred
/// bar capped at 600 on Medium and Expanded windows; [actions] gets the row's
/// button height (48, or 44 centred).
class FloatingActionsBox extends StatefulWidget {
  const FloatingActionsBox({super.key, required this.background, required this.actions, required this.builder});

  /// The page colour behind the content.
  final Color background;
  final List<Widget> Function(BuildContext context, double buttonHeight) actions;
  final Widget Function(BuildContext context, ScrollController controller, double bottomPadding) builder;

  @override
  State<FloatingActionsBox> createState() => _FloatingActionsBoxState();
}

class _FloatingActionsBoxState extends State<FloatingActionsBox> with TickerProviderStateMixin {
  late final SeamBarField _bar = SeamBarField(vsync: this);
  late final SeamFlow _flow = SeamFlow(vsync: this);
  late final ScrollController _scroll = ScrollController()..addListener(_onScroll);

  void _onScroll() => _flow.onScroll(_scroll.position.pixels);

  double _remaining() {
    if (!_scroll.hasClients || !_scroll.position.hasContentDimensions) return double.infinity;
    return math.max(0, _scroll.position.maxScrollExtent - _scroll.position.pixels);
  }

  @override
  void dispose() {
    _scroll.dispose();
    _flow.dispose();
    _bar.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    _flow.reduced = MediaQuery.disableAnimationsOf(context);
    final centered = YoinWindowInfo.of(context).chromeForm == ShellChromeForm.centeredBar;
    final height = centered ? BarTokens.centeredHeight : BarTokens.height;
    final buttonHeight = centered ? BarTokens.centeredButtonHeight : BarTokens.buttonHeight;
    final bottomMargin = centered ? BarTokens.centeredBottomMargin : BarTokens.portraitVerticalMargin;
    final sideMargin = centered ? BarTokens.centeredHorizontalMargin : BarTokens.horizontalMargin;
    final navigation = MediaQuery.paddingOf(context).bottom;
    final keyboard = MediaQuery.viewInsetsOf(context).bottom;
    final reserve =
        navigation + height + BarTokens.portraitVerticalMargin + bottomMargin + FloatingActionsTokens.contentGap;
    return SeamBarFieldScope(
      field: _bar,
      child: Stack(
        fit: StackFit.expand,
        children: [
          SeamFieldViewport(
            flow: _flow,
            background: SeamBackground([widget.background]),
            remaining: _remaining,
            child: widget.builder(context, _scroll, reserve + keyboard),
          ),
          Align(
            alignment: Alignment.bottomCenter,
            child: Padding(
              padding: EdgeInsets.fromLTRB(sideMargin, 0, sideMargin, bottomMargin + navigation + keyboard),
              child: ConstrainedBox(
                constraints: BoxConstraints(maxWidth: centered ? BarTokens.centeredMaxWidth : double.infinity),
                child: SeamBarSlot(
                  field: _bar,
                  child: SeamBarSource(
                    cornerRadius: BarTokens.corner,
                    color: colors.surfaceContainerHigh,
                    child: Container(
                      height: height,
                      padding: EdgeInsets.symmetric(
                        horizontal: BarTokens.rowPadding,
                        vertical: (height - buttonHeight) / 2,
                      ),
                      decoration: ShapeDecoration(
                        color: colors.surfaceContainerHigh,
                        shape: RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(BarTokens.corner)),
                      ),
                      child: Row(children: widget.actions(context, buttonHeight)),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
