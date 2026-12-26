/// "What do your friends listen on?" (owner 2026-12-02, 0.6.4; Android
/// ui/shareelsewhere/FriendsApps.kt): the landing's step, the one-time
/// new-feature page after the update, and Settings › Smart assist › Magic
/// links & sharing all pick the same thing, the apps Share elsewhere puts
/// first. The parts here are shared by the three.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../launch/launch_splash.dart';
import '../data/openin/music_link.dart';
import '../data/shareelsewhere/friends_apps_store.dart';
import '../data/shareelsewhere/share_elsewhere_models.dart';
import '../landing/landing_store.dart';
import '../nowplaying/haptics.dart';
import '../shell/chrome_back.dart';
import '../shell/shell_state.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/brand/service_logos.dart';
import '../ui/component/doodle/empty_doodles.dart';
import '../ui/component/floating_actions.dart';
import '../ui/component/seam/seam.dart';
import 'share_elsewhere_parts.dart';
import 'share_elsewhere_strings.dart';

/// Every app the panel can find a link on, as multi-select chips with their
/// logos; picks keep their order. [chipKey] names a chip for the tips' demo.
class FriendsAppsChips extends StatelessWidget {
  const FriendsAppsChips({super.key, required this.selected, required this.onToggle, this.chipKey});

  final List<MusicLinkService> selected;
  final ValueChanged<MusicLinkService> onToggle;
  final Key? Function(MusicLinkService service)? chipKey;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: double.infinity,
    child: Wrap(
      spacing: ShareElsewhereTokens.chipGap,
      runSpacing: ShareElsewhereTokens.chipGap,
      children: [
        for (final service in ShareElsewhereServices.order)
          _FriendsAppChip(
            key: chipKey?.call(service) ?? ValueKey('friend-chip-${service.wire}'),
            service: service,
            selected: selected.contains(service),
            onTap: () => onToggle(service),
          ),
      ],
    ),
  );
}

class _FriendsAppChip extends StatefulWidget {
  const _FriendsAppChip({super.key, required this.service, required this.selected, required this.onTap});

  final MusicLinkService service;
  final bool selected;
  final VoidCallback onTap;

  @override
  State<_FriendsAppChip> createState() => _FriendsAppChipState();
}

class _FriendsAppChipState extends State<_FriendsAppChip> with SingleTickerProviderStateMixin {
  // The container's colour and the check's width follow one effects spring.
  late final SpringValue _on = SpringValue(
    vsync: this,
    initial: widget.selected ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  @override
  void didUpdateWidget(_FriendsAppChip old) {
    super.didUpdateWidget(old);
    if (MediaQuery.disableAnimationsOf(context)) {
      _on.snapTo(widget.selected ? 1 : 0);
    } else {
      _on.animateTo(widget.selected ? 1 : 0);
    }
  }

  @override
  void dispose() {
    _on.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    return Semantics(
      checked: widget.selected,
      button: true,
      label: strings.service(widget.service),
      excludeSemantics: true,
      child: AnimatedBuilder(
        animation: _on.animation,
        builder: (context, _) {
          final t = _on.value.clamp(0.0, 1.0);
          final container = Color.lerp(scheme.surfaceContainerHigh, scheme.secondaryContainer, t)!;
          final ink = Color.lerp(scheme.onSurface, scheme.onSecondaryContainer, t)!;
          return Material(
            color: container,
            shape: StadiumBorder(
              side: BorderSide(color: scheme.outlineVariant.withValues(alpha: 1 - t), width: 1),
            ),
            clipBehavior: Clip.antiAlias,
            child: InkWell(
              onTap: () {
                YoinHaptics.tick();
                widget.onTap();
              },
              child: Padding(
                padding: const EdgeInsetsDirectional.fromSTEB(
                  ShareElsewhereTokens.chipPadStart,
                  ShareElsewhereTokens.chipPadV,
                  ShareElsewhereTokens.chipPadEnd,
                  ShareElsewhereTokens.chipPadV,
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    ServiceBadge(widget.service, size: ShareElsewhereTokens.chipBadge),
                    const SizedBox(width: ShareElsewhereTokens.chipGap),
                    Text(
                      strings.service(widget.service),
                      maxLines: 1,
                      style: Theme.of(context).textTheme.labelLarge!.copyWith(color: ink),
                    ),
                    ClipRect(
                      child: Align(
                        alignment: AlignmentDirectional.centerStart,
                        widthFactor: t,
                        child: Opacity(
                          opacity: t,
                          child: Padding(
                            padding: const EdgeInsetsDirectional.only(start: ShareElsewhereTokens.chipGap),
                            child: Icon(YoinSymbols.check, size: ShareElsewhereTokens.chipCheck, color: ink),
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          );
        },
      ),
    );
  }
}

/// The feature in one picture: a Share button held (a press ring breathing
/// around the finger), then the panel's tiles with the friends' apps first.
/// [apps]: what to show on the tiles (the picks, or two examples).
class HoldShareIllustration extends StatefulWidget {
  const HoldShareIllustration({super.key, required this.apps, this.animate = true, this.container});

  final List<MusicLinkService> apps;
  final bool animate;
  final Color? container;

  @override
  State<HoldShareIllustration> createState() => _HoldShareIllustrationState();
}

class _HoldShareIllustrationState extends State<HoldShareIllustration> with SingleTickerProviderStateMixin {
  late final AnimationController _ring = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: ShareElsewhereTokens.holdRingMs),
    value: 0.6,
  );

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final still = !widget.animate || MediaQuery.disableAnimationsOf(context);
    if (still) {
      _ring.stop();
      _ring.value = 0.6;
    } else if (!_ring.isAnimating) {
      _ring.repeat();
    }
  }

  @override
  void dispose() {
    _ring.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final shown = (widget.apps.isEmpty ? const [MusicLinkService.qqMusic, MusicLinkService.appleMusic] : widget.apps)
        .take(3)
        .toList();
    return Container(
      padding: const EdgeInsets.all(ShareElsewhereTokens.illustrationPad),
      decoration: BoxDecoration(
        color: widget.container ?? scheme.surfaceContainerHigh,
        borderRadius: BorderRadius.circular(ShareElsewhereTokens.illustrationRadius),
      ),
      child: Row(
        children: [
          // The held Share button.
          SizedBox.square(
            dimension: ShareElsewhereTokens.holdRing,
            child: Stack(
              alignment: Alignment.center,
              children: [
                AnimatedBuilder(
                  animation: _ring,
                  builder: (context, _) => Opacity(
                    opacity: 1 - _ring.value,
                    child: Transform.scale(
                      scale: 0.7 + 0.3 * _ring.value,
                      child: Container(
                        decoration: BoxDecoration(
                          color: scheme.primary.withValues(alpha: 0.35),
                          shape: BoxShape.circle,
                        ),
                      ),
                    ),
                  ),
                ),
                Container(
                  width: ShareElsewhereTokens.holdButton,
                  height: ShareElsewhereTokens.holdButton,
                  decoration: BoxDecoration(color: scheme.primary, shape: BoxShape.circle),
                  child: Icon(YoinSymbols.share, size: 20, color: scheme.onPrimary),
                ),
              ],
            ),
          ),
          const SizedBox(width: ShareElsewhereTokens.illustrationPad),
          Icon(YoinSymbols.chevronRight, size: 20, color: scheme.onSurfaceVariant),
          const SizedBox(width: ShareElsewhereTokens.illustrationPad),
          // The panel's tiles, friends' apps first.
          Expanded(
            child: Column(
              children: [
                for (final (i, service) in shown.indexed) ...[
                  if (i > 0) const SizedBox(height: 6),
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
                    decoration: BoxDecoration(
                      color: i == 0
                          ? serviceWash(context, service, scheme.surfaceContainerLow, 0.16)
                          : scheme.surfaceContainerLow,
                      borderRadius: BorderRadius.circular(ShareElsewhereTokens.illustrationTileRadius),
                    ),
                    child: Row(
                      children: [
                        ServiceBadge(service, size: ShareElsewhereTokens.illustrationTileBadge),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            strings.service(service),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: Theme.of(context).textTheme.labelMedium!.copyWith(color: scheme.onSurface),
                          ),
                        ),
                        Container(
                          width: 18,
                          height: 18,
                          decoration: BoxDecoration(color: scheme.primary, shape: BoxShape.circle),
                          child: Icon(YoinSymbols.share, size: 10, color: scheme.onPrimary),
                        ),
                      ],
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// A link coming in, in one picture: a chat message holding a friend's link,
/// then Yoin's card for it with its Open in Yoin button.
class ReceiveLinkIllustration extends StatelessWidget {
  const ReceiveLinkIllustration({super.key, this.container});

  final Color? container;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final small = Theme.of(context).textTheme.labelSmall!;
    return Container(
      padding: const EdgeInsets.all(ShareElsewhereTokens.illustrationPad),
      decoration: BoxDecoration(
        color: container ?? scheme.surfaceContainerHigh,
        borderRadius: BorderRadius.circular(ShareElsewhereTokens.illustrationRadius),
      ),
      child: Row(
        children: [
          // The friend's message: a link, with its app's logo.
          Expanded(
            child: Container(
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: scheme.surfaceContainerLowest,
                borderRadius: const BorderRadius.only(
                  topLeft: Radius.circular(16),
                  topRight: Radius.circular(16),
                  bottomRight: Radius.circular(16),
                  bottomLeft: Radius.circular(4),
                ),
              ),
              child: Row(
                children: [
                  const ServiceBadge(MusicLinkService.spotify, size: 22),
                  const SizedBox(width: 6),
                  Expanded(
                    child: Text(
                      'open.spotify.com/track/…', // i18n-allow: a link, the same in every language
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: small.copyWith(color: scheme.primary),
                    ),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(width: 10),
          Icon(YoinSymbols.chevronRight, size: 18, color: scheme.onSurfaceVariant),
          const SizedBox(width: 10),
          // Yoin's card for it.
          Expanded(
            child: Container(
              padding: const EdgeInsets.all(8),
              decoration: BoxDecoration(color: scheme.surfaceContainerLowest, borderRadius: BorderRadius.circular(16)),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      Container(
                        width: 22,
                        height: 22,
                        decoration: BoxDecoration(
                          color: scheme.tertiaryContainer,
                          borderRadius: BorderRadius.circular(6),
                        ),
                        child: Icon(YoinSymbols.musicNote, size: 13, color: scheme.onTertiaryContainer),
                      ),
                      const SizedBox(width: 6),
                      Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          _Line(width: 46, height: 5, color: scheme.onSurface.withValues(alpha: 0.55)),
                          const SizedBox(height: 3),
                          _Line(width: 30, height: 4, color: scheme.onSurface.withValues(alpha: 0.3)),
                        ],
                      ),
                    ],
                  ),
                  const SizedBox(height: 6),
                  Container(
                    padding: const EdgeInsets.symmetric(vertical: 4),
                    decoration: ShapeDecoration(color: scheme.primary, shape: const StadiumBorder()),
                    alignment: Alignment.center,
                    child: Text(strings.openInYoin, maxLines: 1, style: small.copyWith(color: scheme.onPrimary)),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _Line extends StatelessWidget {
  const _Line({required this.width, required this.height, required this.color});

  final double width;
  final double height;
  final Color color;

  @override
  Widget build(BuildContext context) => Container(
    width: width,
    height: height,
    decoration: ShapeDecoration(color: color, shape: const StadiumBorder()),
  );
}

/// 魔法链接与魔法分享 in two directions: (1) links you get open in Yoin, (2)
/// links you send go out as your friends' apps' links, with the friends' apps
/// question attached to (2). [question]: show the question above the chips
/// (the landing asks it in the mascot's bubble instead).
class MagicTwoWays extends StatelessWidget {
  const MagicTwoWays({
    super.key,
    required this.friends,
    required this.onToggle,
    this.question = true,
    this.animate = true,
    this.container,
  });

  final List<MusicLinkService> friends;
  final ValueChanged<MusicLinkService> onToggle;
  final bool question;
  final bool animate;
  final Color? container;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    final section = container ?? scheme.surfaceContainer;
    // The pictures sit one step up from their section.
    final inner = section == scheme.surfaceContainerHigh ? scheme.surfaceContainerHighest : scheme.surfaceContainerHigh;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _WaySection(
          container: section,
          icon: YoinSymbols.link,
          label: strings.receiveLabel,
          body: strings.receiveBody,
          children: [SeamDissolve(child: ReceiveLinkIllustration(container: inner))],
        ),
        const SizedBox(height: 12),
        _WaySection(
          container: section,
          icon: YoinSymbols.share,
          label: strings.sendLabel,
          body: strings.sendBody,
          children: [
            SeamDissolve(
              child: HoldShareIllustration(apps: friends, animate: animate, container: inner),
            ),
            if (question)
              Padding(
                padding: const EdgeInsets.only(top: 6),
                child: Semantics(
                  header: true,
                  child: Text(
                    strings.friendsQuestion,
                    style: Theme.of(
                      context,
                    ).textTheme.titleMedium!.copyWith(fontWeight: FontWeight.w600, color: scheme.onSurface),
                  ),
                ),
              ),
            Padding(
              padding: EdgeInsets.only(top: question ? 0 : 4),
              child: FriendsAppsChips(selected: friends, onToggle: onToggle),
            ),
          ],
        ),
      ],
    );
  }
}

/// One direction: its symbol and label, one plain line, then its picture (and, for sending, the question). Under
/// a floating pill (the new-feature page) the section and its picture break into the halftone, its words and chips
/// pass under whole; anywhere else the marks do nothing.
class _WaySection extends StatelessWidget {
  const _WaySection({
    required this.container,
    required this.icon,
    required this.label,
    required this.body,
    required this.children,
  });

  final Color container;
  final IconData icon;
  final String label;
  final String body;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return SeamSurface(
      color: container,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(ShareElsewhereTokens.wayRadius)),
      child: Padding(
        padding: const EdgeInsets.all(ShareElsewhereTokens.wayPad),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Container(
                  width: ShareElsewhereTokens.wayIcon,
                  height: ShareElsewhereTokens.wayIcon,
                  decoration: BoxDecoration(color: scheme.primaryContainer, shape: BoxShape.circle),
                  child: Icon(icon, size: ShareElsewhereTokens.wayGlyph, color: scheme.onPrimaryContainer),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Semantics(
                    header: true,
                    child: Text(
                      label,
                      style: theme.textTheme.titleSmall!.copyWith(fontWeight: FontWeight.w600, color: scheme.onSurface),
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: ShareElsewhereTokens.wayGap),
            Text(body, style: theme.textTheme.bodyMedium!.copyWith(color: scheme.onSurfaceVariant)),
            for (final child in children) ...[const SizedBox(height: ShareElsewhereTokens.wayGap), child],
          ],
        ),
      ),
    );
  }
}

/// 魔法链接与魔法分享 as a page of its own (新功能): after the update, once,
/// for listeners who went through the landing before it asked. Both
/// directions, the friends' apps question on the second. 完成 saves the picks
/// (with none picked it leaves them empty, as back does). Either way it
/// doesn't come back. 完成 floats in the bar's pill and the page scrolls on
/// under it (YOI-54), with no 跳过 beside it: back already skips.
class FriendsAppsPromptPage extends StatefulWidget {
  const FriendsAppsPromptPage({
    super.key,
    required this.initial,
    required this.onDone,
    required this.onSkip,
    this.animate = true,
  });

  final List<MusicLinkService> initial;
  final ValueChanged<List<MusicLinkService>> onDone;
  final VoidCallback onSkip;
  final bool animate;

  @override
  State<FriendsAppsPromptPage> createState() => _FriendsAppsPromptPageState();
}

class _FriendsAppsPromptPageState extends State<FriendsAppsPromptPage> {
  late List<MusicLinkService> _picked = [...widget.initial];

  void _toggle(MusicLinkService s) =>
      setState(() => _picked = _picked.contains(s) ? [..._picked.where((p) => p != s)] : [..._picked, s]);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final strings = ShareElsewhereStrings.of(context);
    return Material(
      color: scheme.surface,
      child: SafeArea(
        // The bottom is the pill's: it clears the navigation bar itself.
        bottom: false,
        child: FloatingActionsBox(
          background: scheme.surface,
          actions: (context, buttonHeight) => [
            Expanded(
              child: SizedBox(
                height: buttonHeight,
                child: FilledButton(
                  onPressed: () {
                    YoinHaptics.confirm();
                    _picked.isEmpty ? widget.onSkip() : widget.onDone(_picked);
                  },
                  child: Text(
                    strings.friendsDone,
                    maxLines: 1,
                    style: theme.textTheme.titleMedium!.copyWith(color: scheme.onPrimary),
                  ),
                ),
              ),
            ),
          ],
          builder: (context, controller, bottomPadding) => SingleChildScrollView(
            controller: controller,
            padding: EdgeInsets.fromLTRB(
              ShareElsewhereTokens.promptPad,
              ShareElsewhereTokens.promptPad,
              ShareElsewhereTokens.promptPad,
              bottomPadding,
            ),
            child: Center(
              child: ConstrainedBox(
                constraints: const BoxConstraints(
                  maxWidth: ShareElsewhereTokens.promptMaxWidth - 2 * ShareElsewhereTokens.promptPad,
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Padding(
                      padding: const EdgeInsets.only(top: 16),
                      child: Center(
                        child: ConstrainedBox(
                          constraints: const BoxConstraints(maxWidth: ShareElsewhereTokens.promptDoodleMax),
                          child: const AspectRatio(aspectRatio: 260 / 170, child: ElsewhereDoodle()),
                        ),
                      ),
                    ),
                    const SizedBox(height: ShareElsewhereTokens.promptGap),
                    Text(strings.friendsNew, style: theme.textTheme.labelLarge!.copyWith(color: scheme.primary)),
                    const SizedBox(height: ShareElsewhereTokens.promptGap),
                    Semantics(
                      header: true,
                      child: Text(
                        strings.magicTitle,
                        style: theme.textTheme.headlineSmall!.copyWith(
                          fontWeight: FontWeight.w600,
                          color: scheme.onSurface,
                        ),
                      ),
                    ),
                    const SizedBox(height: ShareElsewhereTokens.promptGap),
                    MagicTwoWays(friends: _picked, onToggle: _toggle, animate: widget.animate),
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

/// Above the shell, after the landing: the new-feature page, decided once per
/// launch ([shouldAskFriendsApps]). A first run is still in the landing then
/// (which asks the same question and marks it seen), so only a listener who
/// finished the landing on an earlier version sees it, once. It rises and
/// leaves on the spatial spring (a fade in place with reduced motion).
class FriendsAppsPromptHost extends ConsumerStatefulWidget {
  const FriendsAppsPromptHost({super.key, required this.landingShowing});

  final bool landingShowing;

  @override
  ConsumerState<FriendsAppsPromptHost> createState() => _FriendsAppsPromptHostState();
}

class _FriendsAppsPromptHostState extends ConsumerState<FriendsAppsPromptHost> with TickerProviderStateMixin {
  /// Decided once: null until the stores are read.
  bool? _ask;
  bool _showing = false;

  /// System back skips (it covers the window as the landing does).
  late final ChromeBackEntry _back = ChromeBackEntry(
    () => scheduleMicrotask(() => _close()),
    owns: () => _showing,
    priority: ChromeBackPriority.landing,
  );
  late final SpringValue _shown;
  late final SpringValue _alpha;

  @override
  void initState() {
    super.initState();
    _shown = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultSpatial);
    _alpha = SpringValue(vsync: this, initial: 0, spring: YoinSprings.defaultEffects);
    _decide();
  }

  @override
  void didUpdateWidget(FriendsAppsPromptHost old) {
    super.didUpdateWidget(old);
    if (_ask == null && old.landingShowing != widget.landingShowing) _decide();
  }

  Future<void> _decide() async {
    final store = ref.read(friendsAppsProvider.notifier);
    bool done;
    try {
      await store.ready();
      done = await ref.read(landingStoreProvider).isDone();
    } catch (_) {
      return;
    }
    if (!mounted || _ask != null) return;
    _ask = shouldAskFriendsApps(
      landingDone: done,
      landingShowing: widget.landingShowing,
      store: ref.read(friendsAppsProvider),
    );
    if (_ask!) _setShowing(true);
  }

  void _setShowing(bool value) {
    if (value) LaunchSplash.onCovered();
    setState(() => _showing = value);
    _shown.animateTo(value ? 1 : 0);
    _alpha.animateTo(value ? 1 : 0);
    final navigator = appNavigatorKey.currentState;
    if (value && navigator != null) {
      _back.attach(navigator);
    } else if (!value) {
      _back.detach();
    }
  }

  @override
  void dispose() {
    _back.dispose();
    _shown.dispose();
    _alpha.dispose();
    super.dispose();
  }

  Future<void> _close({List<MusicLinkService>? picked}) async {
    if (!_showing) return;
    final store = ref.read(friendsAppsProvider.notifier);
    if (picked != null) await store.setFriendsApps(picked);
    await store.markPromptSeen();
    if (mounted) _setShowing(false);
  }

  @override
  Widget build(BuildContext context) {
    if (_ask != true) return const SizedBox.shrink();
    final reduce = MediaQuery.disableAnimationsOf(context);
    return AnimatedBuilder(
      animation: Listenable.merge([_shown.animation, _alpha.animation]),
      builder: (context, child) {
        final alpha = _alpha.value.clamp(0.0, 1.0);
        if (!_showing && alpha <= 0.001) return const SizedBox.shrink();
        final height = MediaQuery.sizeOf(context).height;
        return IgnorePointer(
          ignoring: !_showing,
          child: Opacity(
            opacity: alpha,
            child: Transform.translate(offset: Offset(0, reduce ? 0 : (1 - _shown.value) * height / 8), child: child),
          ),
        );
      },
      // The shell beneath is out of reach while it shows.
      child: BlockSemantics(
        child: FriendsAppsPromptPage(
          initial: ref.read(friendsAppsProvider).apps,
          onDone: (picked) => _close(picked: picked),
          onSkip: () => _close(),
        ),
      ),
    );
  }
}
