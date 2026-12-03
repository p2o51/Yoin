import 'package:flutter/material.dart';

import '../../theme/tokens.dart';
import 'doodle/doodle.dart';
import 'doodle/empty_doodles.dart';

/// EmptyState (LibraryScreen.kt EmptyState, PR #440): one bodyLarge line
/// (onSurfaceVariant) centred on the page itself, under [doodle] where the
/// view has room for it (an empty crate for a view, the magnifier for a
/// search); no panel behind it. Vertically scrollable with [physics] so a
/// pull-to-refresh still works over it.
class EmptyStatePanel extends StatelessWidget {
  const EmptyStatePanel({super.key, required this.message, this.physics, this.doodle = EmptyDoodle.emptyLibrary});

  final String message;
  final ScrollPhysics? physics;
  final EmptyDoodle doodle;

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        // Measured outside the scroll: inside it the height is unbounded.
        final size = doodleSize(
          constraints.maxWidth - 2 * _sidePadding,
          constraints.maxHeight,
          reserve: DoodleTokens.emptyLineReserve,
        );
        return SingleChildScrollView(
          physics: physics ?? const AlwaysScrollableScrollPhysics(parent: ClampingScrollPhysics()),
          child: ConstrainedBox(
            constraints: BoxConstraints(minHeight: constraints.maxHeight),
            child: Center(
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: _sidePadding),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (size != null) ...[
                      SizedBox.fromSize(
                        size: size,
                        child: EmptyStateDoodle(doodle: doodle),
                      ),
                      const SizedBox(height: DoodleTokens.gap),
                    ],
                    EmptyStateLine(message),
                  ],
                ),
              ),
            ),
          ),
        );
      },
    );
  }
}

/// The page's 16 plus the line's own 24, a side.
const double _sidePadding = 16 + DoodleTokens.linePaddingH;
