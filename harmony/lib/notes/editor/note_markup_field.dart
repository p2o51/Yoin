/// The note editor's field (Android ui/notes/editor/NoteMarkupField.kt): the
/// editor's text shown through [buildNoteEditorSpan] (chips, list glyphs,
/// styled Markdown) and edited through [NoteEditorController]. Typing `@` (or
/// `＠`, or the @ tool) in the focused field opens [showMentionPicker], the
/// Library search as a picker (YOI-94): any words already typed after the `@`
/// start its search, a pick replaces the `@` with the mention, and the field
/// takes the keyboard back with the caret after it. Dismissed, the `@` stays
/// and the picker doesn't open for it again. The host draws the frame.
library;

import 'dart:async';

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../data/notes/note_markup.dart';
import '../../nowplaying/haptics.dart';
import '../../shell/shell_state.dart' show navigatorContextFrom;
import 'mention_picker.dart';
import 'note_editor_controller.dart';
import 'note_editor_display.dart';

class NoteMarkupField extends ConsumerStatefulWidget {
  const NoteMarkupField({
    super.key,
    required this.controller,
    this.focusNode,
    this.style,
    this.colors,
    this.decoration = const InputDecoration.collapsed(hintText: null),
    this.minLines,
    this.maxLines,
    this.keyboardType = TextInputType.multiline,
    this.textCapitalization = TextCapitalization.sentences,
    this.cursorColor,
    this.autofocus = false,
    this.enabled = true,
    this.onTapOutside,
    this.picker,
    this.mentionPopup = true,
  });

  final NoteEditorController controller;
  final FocusNode? focusNode;
  final TextStyle? style;
  final NoteEditorColors? colors;
  final InputDecoration decoration;
  final int? minLines;
  final int? maxLines;
  final TextInputType keyboardType;
  final TextCapitalization textCapitalization;
  final Color? cursorColor;
  final bool autofocus;
  final bool enabled;

  /// A tap outside the field.
  final TapRegionCallback? onTapOutside;

  /// What the @ picker searches; defaults to the app's accounts ([mentionPickerSourceProvider]).
  final MentionPickerSource? picker;

  /// False: no @ picker of its own.
  final bool mentionPopup;

  @override
  ConsumerState<NoteMarkupField> createState() => _NoteMarkupFieldState();
}

class _NoteMarkupFieldState extends ConsumerState<NoteMarkupField> {
  FocusNode? _ownFocus;
  bool _pickerOpen = false;

  /// The `@` the picker last opened for: it opens once per `@`.
  int? _openedFor;

  FocusNode get _focus => widget.focusNode ?? (_ownFocus ??= FocusNode(debugLabel: 'noteMarkupField'));

  NoteEditorController get _controller => widget.controller;

  @override
  void initState() {
    super.initState();
    _controller.addListener(_onChange);
    _focus.addListener(_onFocus);
  }

  @override
  void didUpdateWidget(NoteMarkupField oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) {
      oldWidget.controller.removeListener(_onChange);
      widget.controller.addListener(_onChange);
    }
    if (oldWidget.focusNode != widget.focusNode) {
      (oldWidget.focusNode ?? _ownFocus)?.removeListener(_onFocus);
      _focus.addListener(_onFocus);
    }
  }

  @override
  void dispose() {
    _controller.removeListener(_onChange);
    _focus.removeListener(_onFocus);
    _ownFocus?.dispose();
    super.dispose();
  }

  void _onFocus() {
    if (mounted) setState(() {});
  }

  /// An `@` typed (or put in by the @ tool) in the focused field opens the
  /// picker; a note opened with an `@` in it doesn't.
  void _onChange() {
    if (!mounted) return;
    final at = _controller.trigger?.start;
    if (at == null) {
      _openedFor = null;
    } else if (at != _openedFor && !_pickerOpen && widget.mentionPopup && widget.enabled && _focus.hasFocus) {
      _openedFor = at;
      // After this edit has landed (a formatter, a frame).
      WidgetsBinding.instance.addPostFrameCallback((_) => unawaited(_openPicker()));
    }
    setState(() {});
  }

  Future<void> _openPicker() async {
    final trigger = _controller.trigger;
    if (!mounted || _pickerOpen || trigger == null) return;
    // Written in the desktop panel, the note is beside the app Navigator, not in it.
    final navigator = navigatorContextFrom(context);
    if (navigator == null) return;
    YoinHaptics.tick();
    _pickerOpen = true;
    NoteMention? picked;
    try {
      picked = await showMentionPicker(
        navigator,
        initialQuery: trigger.query,
        source: widget.picker ?? ref.read(mentionPickerSourceProvider),
      );
    } finally {
      _pickerOpen = false;
    }
    if (!mounted) return;
    // The keyboard comes back to the note, the caret after the mention (or the `@` left as typed).
    _focus.requestFocus();
    if (picked != null) {
      YoinHaptics.confirm();
      _controller.insertMention(picked);
    } else {
      _controller.dismissPopup();
    }
  }

  void _tapOutside(PointerDownEvent event) {
    final host = widget.onTapOutside;
    if (host != null) {
      host(event);
    } else if (event.kind == PointerDeviceKind.mouse) {
      _focus.unfocus();
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = widget.colors ?? NoteEditorColors.of(context, text: widget.style?.color);
    _controller.spanBuilder = (context, style, value, atoms) =>
        buildNoteEditorSpan(value: value, atoms: atoms, style: style, colors: colors);
    return TextField(
      controller: _controller,
      focusNode: _focus,
      enabled: widget.enabled,
      autofocus: widget.autofocus,
      minLines: widget.minLines,
      maxLines: widget.maxLines,
      keyboardType: widget.keyboardType,
      textCapitalization: widget.textCapitalization,
      style: widget.style?.copyWith(color: colors.text) ?? TextStyle(color: colors.text),
      cursorColor: widget.cursorColor ?? theme.colorScheme.primary,
      inputFormatters: [_controller.inputFormatter],
      onTapOutside: _tapOutside,
      decoration: widget.decoration,
    );
  }
}
