import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../continueon/continue_on_card.dart' show continueOnCardScheme;
import '../nowplaying/haptics.dart';
import '../platform/openin/open_in_host.dart';
import '../theme/tokens.dart';
import 'clipboard_links.dart';
import 'open_in_strings.dart';
import 'rising_card.dart';

/// The Paste card (HarmonyOS; iOS's Paste card): a new clip holds a link, and
/// the system's Paste button reads it on the user's tap. After a paste with
/// no music link it says so instead, then goes. Leaves after 12 s untouched.
class PasteOfferCard extends ConsumerStatefulWidget {
  const PasteOfferCard({super.key, required this.offer, required this.onDismiss});

  final PasteOffer? offer;
  final VoidCallback onDismiss;

  @override
  ConsumerState<PasteOfferCard> createState() => _PasteOfferCardState();
}

class _PasteOfferCardState extends ConsumerState<PasteOfferCard> {
  final _settled = ValueNotifier(false);
  Timer? _timeout;

  @override
  void initState() {
    super.initState();
    if (widget.offer != null) WidgetsBinding.instance.addPostFrameCallback((_) => _arm());
  }

  @override
  void didUpdateWidget(PasteOfferCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.offer == null) {
      _timeout?.cancel();
    } else if (widget.offer?.serial != oldWidget.offer?.serial) {
      _arm();
    }
  }

  void _arm() {
    _timeout?.cancel();
    if (!mounted || widget.offer == null) return;
    final reader = MediaQuery.maybeAccessibleNavigationOf(context) ?? false;
    _timeout = Timer(Duration(milliseconds: OpenInCardTokens.autoDismissMs * (reader ? 2 : 1)), () {
      if (mounted && widget.offer != null) widget.onDismiss();
    });
  }

  @override
  void dispose() {
    _timeout?.cancel();
    _settled.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final offer = widget.offer;
    return RisingCard(
      settled: _settled,
      child: offer == null
          ? null
          : _PasteCardBody(
              offer: offer,
              settled: _settled,
              onDismiss: () {
                YoinHaptics.click();
                widget.onDismiss();
              },
            ),
    );
  }
}

class _PasteCardBody extends StatelessWidget {
  const _PasteCardBody({required this.offer, required this.settled, required this.onDismiss});

  final PasteOffer offer;
  final ValueNotifier<bool> settled;
  final VoidCallback onDismiss;

  @override
  Widget build(BuildContext context) {
    final page = Theme.of(context);
    final theme = page.copyWith(colorScheme: continueOnCardScheme(page.colorScheme));
    final scheme = theme.colorScheme;
    final strings = OpenInStrings.of(context);
    return Theme(
      data: theme,
      child: Material(
        color: scheme.surface,
        surfaceTintColor: Colors.transparent,
        shape: const RoundedRectangleBorder(borderRadius: BorderRadius.all(Radius.circular(OpenInCardTokens.corner))),
        child: Padding(
          padding: const EdgeInsetsDirectional.fromSTEB(
            OpenInCardTokens.paddingStart,
            OpenInCardTokens.paddingTop,
            OpenInCardTokens.paddingEnd,
            OpenInCardTokens.paddingBottom,
          ),
          child: Row(
            children: [
              Container(
                width: OpenInCardTokens.foundMark,
                height: OpenInCardTokens.foundMark,
                decoration: BoxDecoration(color: scheme.surfaceContainerHighest, shape: BoxShape.circle),
                alignment: Alignment.center,
                child: Icon(YoinSymbols.link, size: OpenInCardTokens.foundGlyph, color: scheme.onSurfaceVariant),
              ),
              const SizedBox(width: OpenInCardTokens.itemGap),
              Expanded(
                child: Text(
                  offer.noLink ? strings.noMusicLinkFound : strings.linkInClipboardPlain,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.bodyLarge!.copyWith(color: scheme.onSurface),
                ),
              ),
              if (!offer.noLink) ...[
                const SizedBox(width: OpenInCardTokens.itemGap),
                PasteButtonSlot(settled: settled),
              ],
              IconButton(
                tooltip: strings.dismiss,
                onPressed: onDismiss,
                icon: Icon(YoinSymbols.close, color: scheme.onSurfaceVariant),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Where the system Paste button stands: the platform draws it over this
/// slot once the card has stopped moving, and takes it away when the slot
/// goes. Without the platform's button (tests, Windows) the slot shows the
/// button's look alone.
class PasteButtonSlot extends ConsumerStatefulWidget {
  const PasteButtonSlot({super.key, required this.settled});

  final ValueNotifier<bool> settled;

  @override
  ConsumerState<PasteButtonSlot> createState() => _PasteButtonSlotState();
}

class _PasteButtonSlotState extends ConsumerState<PasteButtonSlot> with WidgetsBindingObserver {
  late final OpenInHost _host = ref.read(openInHostProvider);
  Rect? _placed;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    widget.settled.addListener(_place);
    WidgetsBinding.instance.addPostFrameCallback((_) => _place());
  }

  @override
  void didChangeMetrics() => WidgetsBinding.instance.addPostFrameCallback((_) => _place());

  void _place() {
    if (!mounted) return;
    final box = context.findRenderObject();
    if (!widget.settled.value || box is! RenderBox || !box.attached || !box.hasSize) {
      _hide();
      return;
    }
    final rect = box.localToGlobal(Offset.zero) & box.size;
    if (rect == _placed) return;
    _placed = rect;
    final scheme = Theme.of(context).colorScheme;
    unawaited(_host.showPaste(rect, background: scheme.primary, foreground: scheme.onPrimary));
  }

  void _hide() {
    if (_placed == null) return;
    _placed = null;
    unawaited(_host.hidePaste());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    widget.settled.removeListener(_place);
    _hide();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    WidgetsBinding.instance.addPostFrameCallback((_) => _place());
    final scheme = Theme.of(context).colorScheme;
    final zh = Localizations.maybeLocaleOf(context)?.languageCode == 'zh';
    return ExcludeSemantics(
      // The platform's button carries its own name; this is only where it stands.
      child: Container(
        width: OpenInCardTokens.pasteSlotWidth,
        height: OpenInCardTokens.splitHeight,
        decoration: BoxDecoration(
          color: scheme.primary,
          borderRadius: BorderRadius.circular(OpenInCardTokens.splitHeight / 2),
        ),
        alignment: Alignment.center,
        // The system control's own label (粘贴 / Paste), shown until it stands here.
        child: Text(zh ? '粘贴' : 'Paste', style: Theme.of(context).textTheme.labelLarge!.copyWith(color: scheme.onPrimary)),
      ),
    );
  }
}
