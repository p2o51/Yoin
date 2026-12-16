/// One note editor's state (Android ui/notes/editor/NoteEditorState.kt): the
/// words and the @ being typed (the @ picker's words). The field's text is the
/// editor's (a mention is one U+FFFC chip, [NoteEditorText]); hosts read and
/// write the stored text through [storedText] / [setStoredText]. Keyboard
/// edits pass [inputFormatter] (lists continue, the shortcuts land); every
/// change keeps the chips' atoms in step (a Backspace that takes a chip's
/// character takes its mention).
library;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../data/notes/note_editor_text.dart';
import '../../data/notes/note_markup.dart';

class NoteEditorController extends TextEditingController {
  NoteEditorController({String stored = ''}) : this._(NoteEditorText.encode(stored));

  NoteEditorController._(EditorText initial)
    : _atoms = initial.atoms,
      super.fromValue(
        TextEditingValue(
          text: initial.text,
          selection: TextSelection.collapsed(offset: initial.text.length),
        ),
      );

  List<EditorAtom> _atoms;
  int? _dismissedAt;

  /// Paints the field's text (chips, Markdown); set by the field.
  InlineSpan Function(BuildContext context, TextStyle? style, TextEditingValue value, List<EditorAtom> atoms)?
  spanBuilder;

  /// The chips' mentions, in order (a literal U+FFFC the stored text held is a null).
  List<EditorAtom> get atoms => _atoms;

  /// The stored text as it stands.
  String get storedText => NoteEditorText.decode(text, _atoms);

  /// Replaces the words (a draft cleared after saving, a note opened for editing); caret at the end.
  void setStoredText(String stored) {
    if (stored == storedText) {
      _dismissedAt = null;
      return;
    }
    final encoded = NoteEditorText.encode(stored);
    _atoms = encoded.atoms;
    _dismissedAt = null;
    super.value = TextEditingValue(
      text: encoded.text,
      selection: TextSelection.collapsed(offset: encoded.text.length),
    );
  }

  @override
  set value(TextEditingValue newValue) {
    final old = super.value;
    var next = newValue;
    if (old.text != newValue.text) {
      final sel = newValue.selection;
      final synced = NoteEditorText.syncAtoms(
        oldText: old.text,
        oldAtoms: _atoms,
        edited: NoteEdit(
          newValue.text,
          sel.isValid ? sel.start : newValue.text.length,
          sel.isValid ? sel.end : newValue.text.length,
        ),
        incoming: const [],
      );
      _atoms = synced.atoms;
      if (synced.edit.text != newValue.text) {
        next = TextEditingValue(
          text: synced.edit.text,
          selection: TextSelection(baseOffset: synced.edit.selectionStart, extentOffset: synced.edit.selectionEnd),
        );
      }
    }
    super.value = next;
    _syncDismissal();
  }

  // ---- @ ----

  /// The `@` being typed at the caret, dismissed or not (letters a keyboard is still composing count).
  MentionTrigger? get _typedTrigger {
    final sel = selection;
    if (!sel.isValid || !sel.isCollapsed) return null;
    final composing = value.composing;
    final hasComposing = composing.isValid && !composing.isCollapsed;
    return NoteEditorText.trigger(
      text,
      sel.start,
      composingStart: hasComposing ? composing.start : null,
      composingEnd: hasComposing ? composing.end : null,
    );
  }

  /// The `@` being typed at the caret, unless dismissed.
  MentionTrigger? get trigger {
    final typed = _typedTrigger;
    return typed == null || typed.start == _dismissedAt ? null : typed;
  }

  /// The words after the caret's `@` the picker starts searching for (empty right after the `@`).
  String? get query => trigger?.query;

  /// The picker dismissed: it stays shut until another `@`.
  void dismissPopup() {
    final at = trigger?.start;
    if (at == null) return;
    _dismissedAt = at;
    notifyListeners();
  }

  void _syncDismissal() {
    final at = _dismissedAt;
    if (at != null && _typedTrigger?.start != at) _dismissedAt = null;
  }

  /// Inserts [mention] in place of the `@` being typed (or at the caret).
  void insertMention(NoteMention mention) {
    final sel = selection;
    final start = sel.isValid ? sel.start : text.length;
    final end = sel.isValid ? sel.end : text.length;
    final edit = NoteEditorText.insertMention(text, _atoms, start, end, trigger, mention);
    _atoms = edit.atoms;
    super.value = TextEditingValue(
      text: edit.edit.text,
      selection: TextSelection.collapsed(offset: edit.edit.selectionStart),
    );
  }

  // ---- the formatting row ----

  void apply(NoteTool tool) {
    final sel = selection;
    final start = sel.isValid ? sel.start : text.length;
    final end = sel.isValid ? sel.end : text.length;
    final edit = NoteEditorText.apply(tool, text, start, end);
    if (tool == NoteTool.mention) _dismissedAt = null;
    value = TextEditingValue(
      text: edit.text,
      selection: TextSelection(baseOffset: edit.selectionStart, extentOffset: edit.selectionEnd),
    );
  }

  /// Which tools read as pressed at the caret.
  Set<NoteTool> get activeTools {
    final sel = selection;
    if (!sel.isValid) return const {};
    final block = NoteEditorText.blockAt(text, sel.start);
    return {...NoteEditorText.inlineAt(text, sel.start, sel.end), ?block};
  }

  // ---- keyboard edits ----

  /// The field's formatter: the editor's rules.
  late final TextInputFormatter inputFormatter = TextInputFormatter.withFunction(_format);

  TextEditingValue _format(TextEditingValue oldValue, TextEditingValue newValue) {
    if (oldValue.text == newValue.text) return newValue;
    final fix = NoteEditorText.reconcile(oldValue.text, newValue.text);
    if (fix == null) return newValue;
    return TextEditingValue(
      text: fix.text,
      selection: TextSelection(baseOffset: fix.selectionStart, extentOffset: fix.selectionEnd),
    );
  }

  @override
  TextSpan buildTextSpan({required BuildContext context, TextStyle? style, required bool withComposing}) {
    final builder = spanBuilder;
    if (builder == null) return super.buildTextSpan(context: context, style: style, withComposing: withComposing);
    final shown = withComposing ? value : value.copyWith(composing: TextRange.empty);
    final span = builder(context, style, shown, _atoms);
    return span is TextSpan ? span : TextSpan(style: style, children: [span]);
  }
}
