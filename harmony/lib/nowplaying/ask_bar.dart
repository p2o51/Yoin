/// The Ask bar (named for the AI service in use) under the expanded About (Android AskGeminiBar.kt): a
/// 56 dp pill at rest that grows to a 252 dp card while focused (the corner
/// pinned at 28), the question field with the quick questions not asked yet
/// under it while it is empty, then the loading row with the AI's short
/// heading, or the error in its place.
library;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/ai/ask_context.dart';
import '../data/memory/memory_store.dart';

import '../settings/settings_components.dart' show SpringReveal;
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/ai_service_scope.dart';
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/yoin_dropdown_menu.dart';
import '../ui/component/yoin_loading_indicator.dart';
import 'about_logic.dart';
import 'about_widgets.dart';
import 'lyrics_logic.dart';
import 'nowplaying_strings.dart';

/// What this song has to attach with @ (Android askAttachable): lyrics only when it has some (a song without
/// lyrics never offers them), notes only when the listener wrote any.
Set<AskAttachment> askAttachable({required List<LyricRow> lyrics, required List<SongNote> notes}) => {
  if (lyrics.any((l) => l.text.trim().isNotEmpty)) AskAttachment.lyrics,
  if (notes.any((n) => n.content.trim().isNotEmpty)) AskAttachment.notes,
};

/// The [AskContext] for [attached], read when the question is sent, so the lyrics mark the line playing then
/// (Android askContextOf).
AskContext askContextOf(
  Set<AskAttachment> attached, {
  required List<LyricRow> lyrics,
  required List<SongNote> notes,
  required int positionMs,
}) => AskContext(
  lyrics: attached.contains(AskAttachment.lyrics) && lyrics.isNotEmpty
      ? AskLyrics(
          lines: [for (final l in lyrics) AskLyricLine(l.text, startMs: l.startMs)],
          positionMs: positionMs,
        )
      : null,
  notes: attached.contains(AskAttachment.notes)
      ? [for (final n in notes) AskNote(text: n.content, positionMs: n.positionMs, updatedAt: n.updatedAt)]
      : const [],
);

class AskGeminiBar extends StatefulWidget {
  const AskGeminiBar({
    super.key,
    required this.state,
    required this.onSubmit,
    required this.onFocus,
    required this.onCollapse,
    required this.onDismissError,
    this.asked = const [],
    this.focusedHeight,
    this.attachable = const {},
  });

  /// What the song has to attach with the open card's @ button (YOI-94): lyrics only when it has some,
  /// notes only when the listener wrote any. Empty hides the button.
  final Set<AskAttachment> attachable;

  /// The open card's height (AskGeminiBar(focusedHeight)): the two columns cap it at the room between
  /// the page's foot and its top row, so it grows upward over the page and never past it. Null: the
  /// single column's full card.
  final double? focusedHeight;

  final AskBarState state;

  /// The question and what the listener attached to it with @.
  final void Function(String question, Set<AskAttachment> attached) onSubmit;
  final VoidCallback onFocus;

  /// The keyboard went away without a question.
  final VoidCallback onCollapse;
  final VoidCallback onDismissError;

  /// What was already asked about this song: those quick prompts aren't offered again.
  final List<String> asked;

  @override
  State<AskGeminiBar> createState() => _AskGeminiBarState();
}

class _AskGeminiBarState extends State<AskGeminiBar> with TickerProviderStateMixin {
  final TextEditingController _draft = TextEditingController();
  final FocusNode _focus = FocusNode();
  late final SpringValue _height = SpringValue(vsync: this, initial: _targetHeight, spring: YoinSprings.defaultSpatial);
  late final SpringValue _thinking = SpringValue(
    vsync: this,
    initial: widget.state is AskLoading ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );

  /// The keyboard has been up during this Focused spell (a hide after it collapses the bar).
  bool _imeOpened = false;

  /// What the listener attached with @ (YOI-94); cleared when the card goes back to rest.
  Set<AskAttachment> _attached = const {};

  /// The @ menu is up: it is a route and takes the field's focus (and so the keyboard) while it shows, which
  /// mustn't fold the card; the field takes the focus back when it closes.
  bool _menuOpen = false;

  Set<AskAttachment> get _attachedNow => _attached.intersection(widget.attachable);

  double get _targetHeight => widget.state is AskFocused
      ? (widget.focusedHeight ?? NowPlayingAboutTokens.askFocusedHeight)
      : NowPlayingAboutTokens.askIdleHeight;

  @override
  void initState() {
    super.initState();
    _draft.addListener(() => setState(() {}));
    _focus.addListener(_onFocusChange);
  }

  void _onFocusChange() {
    // Focus left the field without a question (a tap elsewhere): back to rest, as the keyboard's hide does.
    if (!_focus.hasFocus && widget.state is AskFocused && _imeOpened && !_menuOpen) widget.onCollapse();
  }

  @override
  void didUpdateWidget(AskGeminiBar old) {
    super.didUpdateWidget(old);
    final reduce = MediaQuery.disableAnimationsOf(context);
    reduce ? _height.snapTo(_targetHeight) : _height.animateTo(_targetHeight);
    final thinking = widget.state is AskLoading ? 1.0 : 0.0;
    reduce ? _thinking.snapTo(thinking) : _thinking.animateTo(thinking);
    if (widget.state.runtimeType != old.state.runtimeType) _imeOpened = false;
    // An answer landed (Loading → Idle): the field is empty on the next tap.
    if (widget.state is AskIdle) {
      _draft.clear();
      _attached = const {};
    }
    if (widget.state is AskFocused && old.state is! AskFocused) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _focus.requestFocus();
      });
    }
    if (widget.state is! AskFocused && _focus.hasFocus) _focus.unfocus();
  }

  @override
  void dispose() {
    _draft.dispose();
    _focus.dispose();
    _height.dispose();
    _thinking.dispose();
    super.dispose();
  }

  void _submit() {
    final text = _draft.text.trim();
    if (text.isEmpty) return;
    _focus.unfocus();
    widget.onSubmit(text, _attachedNow);
  }

  /// The @ menu: the song's lyrics and notes, a check on what is attached; a pick attaches it or takes it off.
  Future<void> _openAttachMenu(BuildContext anchorContext) async {
    final strings = NowPlayingStrings.of(context);
    final attached = _attachedNow;
    _menuOpen = true;
    final picked = await showYoinDropdownMenu<AskAttachment>(
      context: anchorContext,
      anchor: globalRectOf(anchorContext),
      items: [
        for (final item in AskAttachment.values)
          if (widget.attachable.contains(item))
            YoinMenuItem(
              value: item,
              label: switch (item) {
                AskAttachment.lyrics => strings.askAttachLyrics,
                AskAttachment.notes => strings.askAttachNotes,
              },
              icon: switch (item) {
                AskAttachment.lyrics => YoinSymbols.lyrics,
                AskAttachment.notes => YoinSymbols.note,
              },
              checked: attached.contains(item),
            ),
      ],
      semanticLabel: strings.askAttachCd,
    );
    if (!mounted) return;
    setState(() {
      if (picked != null) {
        _attached = attached.contains(picked) ? ({...attached}..remove(picked)) : {...attached, picked};
      }
    });
    // The card is still open: the field takes the focus (and the keyboard) back.
    if (widget.state is AskFocused) {
      _imeOpened = false;
      _focus.requestFocus();
    }
    WidgetsBinding.instance.addPostFrameCallback((_) => _menuOpen = false);
  }

  /// Watch the keyboard while focused: only a visible → hidden change collapses the bar.
  void _trackIme(double inset) {
    if (widget.state is! AskFocused || _menuOpen) return;
    if (inset > 0) {
      _imeOpened = true;
    } else if (_imeOpened) {
      _imeOpened = false;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) widget.onCollapse();
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    _trackIme(MediaQuery.viewInsetsOf(context).bottom);
    final colors = Theme.of(context).colorScheme;
    final rest = colors.primaryContainer;
    final lightened = Color.lerp(rest, colors.surface, NowPlayingAboutTokens.askThinkingLighten)!;
    return AnimatedBuilder(
      animation: Listenable.merge([_height.animation, _thinking.animation]),
      builder: (context, child) => SizedBox(
        height: _height.value.clamp(0.0, double.infinity),
        width: double.infinity,
        // A solid colour block, no shadow; the corner stays pinned at 28 (a pill at 56).
        child: DecoratedBox(
          decoration: ShapeDecoration(
            color: Color.lerp(rest, lightened, _thinking.value.clamp(0.0, 1.0)),
            shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(NowPlayingAboutTokens.askCorner)),
          ),
          child: ClipRect(child: child),
        ),
      ),
      // The layouts cross-fade, each held to the card's top while its height springs.
      child: SpringCrossFade(
        childKey: widget.state.runtimeType,
        child: switch (widget.state) {
          AskIdle() || AskFailed() => _pill(_idle(context)),
          AskFocused() => _focused(context),
          AskLoading(:final title) => _pill(_loading(context, title)),
        },
      ),
    );
  }

  /// A one-line layout at the resting height, wherever the card's own height is.
  Widget _pill(Widget child) => OverflowBox(
    alignment: Alignment.topCenter,
    minHeight: NowPlayingAboutTokens.askIdleHeight,
    maxHeight: NowPlayingAboutTokens.askIdleHeight,
    child: child,
  );

  Widget _indicator(BuildContext context) => DecoratedBox(
    decoration: BoxDecoration(color: Theme.of(context).colorScheme.primary, shape: BoxShape.circle),
    child: const SizedBox.square(dimension: NowPlayingAboutTokens.askIndicator),
  );

  Widget _idle(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final failed = widget.state is AskFailed ? widget.state as AskFailed : null;
    final ai = AiServiceScope.of(context);
    final message = failed == null ? null : (failed.keyMissing ? strings.aiKeyMissing(ai) : (failed.message ?? ''));
    return Semantics(
      button: true,
      textField: failed == null,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: failed != null ? widget.onDismissError : widget.onFocus,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: NowPlayingAboutTokens.askPadH),
          child: Row(
            children: [
              _indicator(context),
              const SizedBox(width: NowPlayingAboutTokens.askIndicatorGap),
              Expanded(
                child: Text(
                  message ?? strings.aiAskProvider(ai),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(
                    context,
                  ).textTheme.titleMedium?.copyWith(color: message != null ? colors.error : colors.onPrimaryContainer),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _focused(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.titleMedium?.copyWith(color: colors.onPrimaryContainer);
    final prompts = remainingQuickPrompts(strings.quickPrompts, widget.asked);
    // The column pads only top and bottom so the quick prompts can scroll edge to edge.
    return OverflowBox(
      alignment: Alignment.topCenter,
      minHeight: 0,
      maxHeight: widget.focusedHeight ?? NowPlayingAboutTokens.askFocusedHeight,
      child: SizedBox(
        height: widget.focusedHeight ?? NowPlayingAboutTokens.askFocusedHeight,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: NowPlayingAboutTokens.askPadV),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: NowPlayingAboutTokens.askPadH),
                child: _header(context),
              ),
              const SizedBox(height: NowPlayingAboutTokens.askFieldGap),
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: NowPlayingAboutTokens.askPadH),
                  child: TextField(
                    controller: _draft,
                    focusNode: _focus,
                    maxLines: null,
                    expands: true,
                    textAlignVertical: TextAlignVertical.top,
                    keyboardType: TextInputType.multiline,
                    textInputAction: TextInputAction.send,
                    // Send asks once: Flutter calls onEditingComplete and then onSubmitted for the
                    // same key, so only onSubmitted asks; the empty hook keeps the keyboard up on an
                    // empty Send, as Android's onSend does.
                    onSubmitted: (_) => _submit(),
                    onEditingComplete: () {},
                    inputFormatters: [FilteringTextInputFormatter.deny('\n', replacementString: '')],
                    style: style,
                    cursorColor: colors.onPrimaryContainer,
                    decoration: InputDecoration.collapsed(
                      hintText: strings.aiAskProvider(AiServiceScope.of(context)),
                      hintStyle: style?.copyWith(color: colors.onPrimaryContainer.withValues(alpha: 0.6)),
                    ),
                  ),
                ),
              ),
              // Quick questions while the field is empty; a tap fills the field, Send asks it.
              SpringReveal(
                visible: _draft.text.isEmpty && prompts.isNotEmpty,
                child: Padding(
                  padding: const EdgeInsets.only(top: NowPlayingAboutTokens.promptTop),
                  child: QuickPrompts(
                    prompts: prompts,
                    container: colors.surface,
                    content: colors.onSurface,
                    padding: const EdgeInsets.symmetric(horizontal: NowPlayingAboutTokens.askPadH),
                    onPick: (prompt) {
                      _draft.value = TextEditingValue(
                        text: prompt,
                        selection: TextSelection.collapsed(offset: prompt.length),
                      );
                    },
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  /// The open card's top line: the mark, what is attached (small chips, a tap takes one off), and at the end
  /// the @ button (YOI-94). As tall as the mark, so the card's layout is the same with or without them. Part
  /// of the field's tap region: a tap here doesn't take the field's focus away.
  Widget _header(BuildContext context) {
    final strings = NowPlayingStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final attached = _attachedNow;
    return TextFieldTapRegion(
      child: SizedBox(
        height: NowPlayingAboutTokens.askIndicator,
        child: Row(
          children: [
            _indicator(context),
            for (final item in AskAttachment.values)
              if (attached.contains(item)) ...[
                const SizedBox(width: NowPlayingAboutTokens.askChipGap),
                _AttachedChip(
                  key: ValueKey('askAttached.${item.name}'),
                  label: switch (item) {
                    AskAttachment.lyrics => strings.askAttachedLyrics,
                    AskAttachment.notes => strings.askAttachedNotes,
                  },
                  onRemove: () => setState(() => _attached = {...attached}..remove(item)),
                ),
              ],
            const Spacer(),
            if (widget.attachable.isNotEmpty)
              // A mark-sized slot whose touch target overhangs it, so the line keeps the mark's height.
              SizedBox.square(
                dimension: NowPlayingAboutTokens.askIndicator,
                child: OverflowBox(
                  maxWidth: NowPlayingAboutTokens.askAttachTarget,
                  maxHeight: NowPlayingAboutTokens.askAttachTarget,
                  child: Builder(
                    builder: (anchor) => IconButton(
                      key: const ValueKey('askAttach'),
                      padding: EdgeInsets.zero,
                      constraints: const BoxConstraints.tightFor(
                        width: NowPlayingAboutTokens.askAttachTarget,
                        height: NowPlayingAboutTokens.askAttachTarget,
                      ),
                      onPressed: () => _openAttachMenu(anchor),
                      icon: Icon(
                        YoinSymbols.at,
                        size: NowPlayingAboutTokens.askAttachGlyph,
                        color: colors.onPrimaryContainer,
                        semanticLabel: strings.askAttachCd,
                      ),
                    ),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _loading(BuildContext context, String title) {
    final strings = NowPlayingStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: NowPlayingAboutTokens.askPadH),
      child: Row(
        children: [
          const YoinLoadingIndicator(size: NowPlayingAboutTokens.askLoadingIndicator),
          const SizedBox(width: NowPlayingAboutTokens.askIndicatorGap),
          Expanded(
            child: Text(
              title.trim().isEmpty ? strings.aiAskProvider(AiServiceScope.of(context)) : title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: Theme.of(context).textTheme.titleMedium?.copyWith(color: colors.onPrimaryContainer),
            ),
          ),
        ],
      ),
    );
  }
}

/// An attached item in the open card: its name and a ×; a tap takes it off the question.
class _AttachedChip extends StatelessWidget {
  const _AttachedChip({super.key, required this.label, required this.onRemove});

  final String label;
  final VoidCallback onRemove;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme.labelLarge?.copyWith(fontWeight: FontWeight.w500, color: colors.onSurface);
    return Semantics(
      button: true,
      label: NowPlayingStrings.of(context).askAttachedRemoveCd(label),
      excludeSemantics: true,
      child: Material(
        color: colors.surface,
        shape: const StadiumBorder(),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onRemove,
          child: SizedBox(
            height: NowPlayingAboutTokens.askIndicator,
            child: Padding(
              padding: const EdgeInsetsDirectional.only(
                start: NowPlayingAboutTokens.askChipPadStart,
                end: NowPlayingAboutTokens.askChipPadEnd,
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(label, maxLines: 1, style: text),
                  const SizedBox(width: NowPlayingAboutTokens.askChipCloseGap),
                  Icon(YoinSymbols.close, size: NowPlayingAboutTokens.askChipClose, color: colors.onSurface),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
