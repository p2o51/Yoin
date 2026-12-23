import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../theme/tokens.dart';
import '../ui/component/desktop_input.dart';
import '../ui/component/spring_cross_fade.dart';
import 'desktop_layout.dart';
import 'desktop_strings.dart';
import 'desktop_tip.dart';

/// What the title row shows.
@immutable
final class DesktopTitleRowState {
  const DesktopTitleRowState({
    required this.canGoBack,
    required this.canGoForward,
    required this.homeSelected,
    this.greeting,
  });

  final bool canGoBack;
  final bool canGoForward;
  final bool homeSelected;

  /// The small greeting beside the account (Home has no title in the desktop shell).
  final String? greeting;
}

/// The window's one title row (owner 2026-12-03, Spotify macOS; Android DesktopTitleRow): Back and
/// Forward at the start, Home and search centred on the window (one Home key: the Library is the panel beside
/// the page, YOI-93), and the greeting, Keyboard
/// shortcuts, Settings and the account at the end, before the window's own buttons — every key on the
/// caption strip's centre line. The search field narrows with the window, down to a round key. The row's
/// bare ground is the window's drag handle ([dragArea]).
class DesktopTitleRow extends StatelessWidget {
  const DesktopTitleRow({
    super.key,
    required this.state,
    required this.onBack,
    required this.onForward,
    required this.onHome,
    required this.onSearch,
    required this.onShortcuts,
    required this.onSettings,
    this.account,
    this.captionInsets = EdgeInsets.zero,
    this.dragArea,
    this.searchField,
  });

  /// The search field at [width] (the shell's typing field, [DesktopSearchField]); null: a key-like field
  /// that only runs [onSearch].
  final Widget Function(double width)? searchField;

  final DesktopTitleRowState state;
  final VoidCallback onBack;
  final VoidCallback onForward;
  final VoidCallback onHome;
  final VoidCallback onSearch;
  final VoidCallback onShortcuts;
  final VoidCallback onSettings;
  final Widget? account;

  /// How much of each end the window's caption buttons take.
  final EdgeInsets captionInsets;

  /// The window's drag handle under the keys (a caption strip only).
  final Widget? dragArea;

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Stack(
      fit: StackFit.expand,
      children: [
        ?dragArea,
        Padding(
          padding: captionInsets + const EdgeInsets.symmetric(horizontal: DesktopShellTokens.gap),
          child: LayoutBuilder(
            builder: (context, constraints) {
              final rowWidth = constraints.maxWidth;
              final searchWidth = desktopSearchWidth(rowWidth);
              final greeting = state.greeting;
              return Stack(
                children: [
                  Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        DesktopRoundKey(
                          icon: YoinSymbols.chevronLeft,
                          label: strings.back,
                          enabled: state.canGoBack,
                          onTap: onBack,
                        ),
                        DesktopRoundKey(
                          icon: YoinSymbols.chevronRight,
                          label: strings.forward,
                          enabled: state.canGoForward,
                          onTap: onForward,
                        ),
                      ],
                    ),
                  ),
                  Align(
                    alignment: Alignment.center,
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        DesktopRoundKey(
                          key: const ValueKey('desktop-title-home'),
                          icon: state.homeSelected ? YoinSymbols.homeFilled : YoinSymbols.home,
                          label: strings.home,
                          selected: state.homeSelected,
                          onTap: onHome,
                        ),
                        const SizedBox(width: DesktopShellTokens.toolGap),
                        if (searchWidth != null)
                          searchField?.call(searchWidth) ?? _SearchField(width: searchWidth, onTap: onSearch)
                        else
                          DesktopRoundKey(icon: YoinSymbols.search, label: strings.search, onTap: onSearch),
                      ],
                    ),
                  ),
                  Align(
                    alignment: AlignmentDirectional.centerEnd,
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        // The greeting steps aside first when the row runs out of room.
                        if (greeting != null && rowWidth >= DesktopShellTokens.greetingMinRowWidth)
                          ConstrainedBox(
                            constraints: const BoxConstraints(maxWidth: DesktopShellTokens.greetingMaxWidth),
                            child: Padding(
                              padding: const EdgeInsetsDirectional.only(end: DesktopShellTokens.toolGap),
                              child: Text(
                                greeting,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: theme.textTheme.labelLarge!.copyWith(color: colors.onSurfaceVariant),
                              ),
                            ),
                          ),
                        DesktopRoundKey(
                          icon: YoinSymbols.keyboard,
                          label: strings.keyboardShortcuts,
                          onTap: onShortcuts,
                        ),
                        DesktopRoundKey(icon: YoinSymbols.settings, label: strings.settings, onTap: onSettings),
                        if (account case final account?)
                          Padding(
                            padding: const EdgeInsetsDirectional.only(start: DesktopShellTokens.accountGap),
                            child: SizedBox(
                              height: DesktopShellTokens.toolSize,
                              child: Center(child: account),
                            ),
                          ),
                      ],
                    ),
                  ),
                ],
              );
            },
          ),
        ),
      ],
    );
  }
}

/// A round 40 key of the title row and the bar (Android TitleKey / BarTool): a glyph, its tooltip,
/// hover and focus, the secondary container while [selected].
class DesktopRoundKey extends StatelessWidget {
  const DesktopRoundKey({
    super.key,
    required this.icon,
    required this.label,
    required this.onTap,
    this.enabled = true,
    this.selected = false,
    this.shortcut,
    this.quiet = false,
    this.dense = false,
    this.busy,
    this.tipAbove = false,
    this.iconSize = DesktopShellTokens.toolIconSize,
    this.size = DesktopShellTokens.toolSize,
  });

  /// The glyph's size (the bar's Focus key is a little smaller, as on the Mac).
  final double iconSize;

  /// The key's side (the Library panel's head keys are a little smaller).
  final double size;

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final bool enabled;
  final bool selected;

  /// The key's chord, shown as light keycaps beside [label] in [DesktopTip].
  final String? shortcut;

  /// onSurfaceVariant glyphs (the bar's tools) instead of onSurface (the title row).
  final bool quiet;

  /// The bar's tools: the key's own [DesktopShellTokens.toolSize] box, without Material's 48 touch padding.
  final bool dense;

  /// A key whose action takes a while: true turns the glyph into a progress ring, cross-fading (null: never).
  final bool? busy;

  /// The tip opens over the key (at the foot of a panel).
  final bool tipAbove;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final ink = selected ? colors.onSecondaryContainer : (quiet ? colors.onSurfaceVariant : colors.onSurface);
    final ownTip = shortcut != null || tipAbove;
    final button = IconButton(
      onPressed: enabled ? onTap : null,
      tooltip: ownTip ? null : label,
      isSelected: selected,
      iconSize: iconSize,
      constraints: BoxConstraints.tightFor(width: size, height: size),
      padding: EdgeInsets.zero,
      style: IconButton.styleFrom(
        backgroundColor: selected ? colors.secondaryContainer : Colors.transparent,
        foregroundColor: ink,
        disabledForegroundColor: colors.onSurface.withValues(alpha: DesktopShellTokens.disabledAlpha),
        tapTargetSize: dense ? MaterialTapTargetSize.shrinkWrap : null,
      ),
      icon: _glyph(enabled ? ink : null),
    );
    if (!ownTip) return button;
    return DesktopTip(
      label: label,
      shortcut: shortcut,
      above: tipAbove,
      child: Semantics(
        container: true,
        button: true,
        enabled: enabled,
        selected: selected,
        label: label,
        excludeSemantics: true,
        // The button's own tap is excluded with the rest of it.
        onTap: enabled ? onTap : null,
        child: button,
      ),
    );
  }

  Widget _glyph(Color? color) {
    final glyph = Icon(icon, color: color);
    final waiting = busy;
    if (waiting == null) return glyph;
    return SpringCrossFade(
      childKey: waiting,
      fit: StackFit.loose,
      alignment: Alignment.center,
      child: waiting
          ? SizedBox.square(
              dimension: iconSize,
              child: Padding(
                padding: const EdgeInsets.all(2),
                child: CircularProgressIndicator(strokeWidth: 2, color: color),
              ),
            )
          : glyph,
    );
  }
}

/// The search key as a field: opens Library's search (Ctrl+K), where typing happens.
class _SearchField extends StatelessWidget {
  const _SearchField({required this.width, required this.onTap});

  final double width;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final strings = DesktopStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final label = strings.searchPlaceholder;
    return Semantics(
      button: true,
      label: label,
      excludeSemantics: true,
      child: SizedBox(
        width: width,
        height: DesktopShellTokens.toolSize,
        child: Material(
          color: Color.lerp(colors.surfaceContainerHigh, colors.primary, 0.08),
          shape: const StadiumBorder(),
          clipBehavior: Clip.antiAlias,
          child: YoinHover(
            onTap: onTap,
            focusStadium: true,
            child: InkWell(
              onTap: onTap,
              child: Padding(
                padding: const EdgeInsetsDirectional.only(
                  start: DesktopShellTokens.searchStartPadding,
                  end: DesktopShellTokens.searchEndPadding,
                ),
                child: Row(
                  children: [
                    Icon(YoinSymbols.search, size: DesktopShellTokens.searchIcon, color: colors.onSurfaceVariant),
                    const SizedBox(width: DesktopShellTokens.searchIconGap),
                    Expanded(
                      child: Text(
                        label,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.bodyMedium!.copyWith(color: colors.onSurfaceVariant),
                      ),
                    ),
                    const _KeyCap('Ctrl'),
                    const SizedBox(width: DesktopShellTokens.keyCapGap),
                    const _KeyCap('K'),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _KeyCap extends StatelessWidget {
  const _KeyCap(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Container(
      height: DesktopShellTokens.keyCap,
      constraints: const BoxConstraints(minWidth: DesktopShellTokens.keyCap),
      padding: const EdgeInsets.symmetric(horizontal: DesktopShellTokens.keyCapPadding),
      decoration: BoxDecoration(
        color: colors.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(DesktopShellTokens.keyCapRadius),
      ),
      alignment: Alignment.center,
      child: Text(text, style: theme.textTheme.labelSmall!.copyWith(color: colors.onSurfaceVariant)),
    );
  }
}
