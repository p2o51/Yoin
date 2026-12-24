import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../shell/detail_chrome.dart' show DetailPlayActions;
import '../shell/yoin_bottom_bar.dart' show BarExtraButton, BarPlaySplit;
import '../theme/tokens.dart';
import 'desktop_strings.dart';

/// A detail page's Play ▾ and Shuffle at the stage's top end (Android DesktopPagePlayActions): the
/// touch bar's detail pose, where the desktop shell has no such bar. They belong to the page
/// (DetailChromeRegistration lays them over it), so they come, go and dim with it.
class DesktopPagePlayActions extends StatelessWidget {
  const DesktopPagePlayActions({super.key, required this.actions});

  final DetailPlayActions actions;

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    return Material(
      type: MaterialType.transparency,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          SizedBox(
            width: BarTokens.splitWidth,
            child: BarPlaySplit(actions: actions, height: DesktopShellTokens.toolSize, shuffleInMenu: false),
          ),
          if (actions.onShuffle case final shuffle?) ...[
            const SizedBox(width: DesktopShellTokens.toolGap),
            BarExtraButton(
              icon: YoinSymbols.shuffle,
              label: strings.shuffle,
              size: DesktopShellTokens.toolSize,
              onTap: shuffle,
            ),
          ],
        ],
      ),
    );
  }
}
