import Foundation
import Observation
import YoinShared

/**
 * One note editor's state (Android ui/notes/editor/NoteEditorState.kt): the stored text (light Markdown,
 * mentions as `[@Title](yoin:…)` links), the selection and the keyboard's marked text, all in UTF-16 offsets
 * into the stored text; and the @ picker (YOI-94: Library search as a picker, MentionPicker.swift), which an
 * `@` being typed opens. The text rules are :shared's (YoinNoteEditor, the same ones Android runs): a keyboard
 * edit passes [intercept] (a mention stays whole; Enter continues a list; `[] ` / `＃` shortcuts), the editor's
 * own actions (an item picked, a tool) write canonical text directly. The text view only shows it.
 */
@MainActor
@Observable
final class NoteEditorModel {
    /// The stored text as it stands.
    private(set) var text: String
    /// The selection in the stored text (UTF-16).
    private(set) var selection: NSRange
    /// The keyboard's marked (still composing) text in the stored text, if any.
    private(set) var composing: NSRange?
    /// Bumps when the editor itself rewrote the text: the text view takes [text] and [selection] again.
    private(set) var revision = 0
    /// The text view holds the keyboard.
    var focused = false
    /// The @ picker is up (a full-height sheet over the editor).
    private(set) var pickerOpen = false
    /// The words typed after the `@` when the picker opened: its search starts from them.
    private(set) var pickerQuery = ""
    /// Bumps once the picker has gone: the text view takes the keyboard back, the caret where [selection] says.
    private(set) var focusRequest = 0
    /// The `@` the picker was opened for: a pick takes its place, wherever the text view's focus went meanwhile.
    @ObservationIgnored private(set) var pickerTrigger: MentionTrigger?

    /// The `@` the reader dismissed the picker on: it stays shut for that `@` until another one.
    @ObservationIgnored private var dismissedAt: Int?
    /// What the picker offers before anything is typed (the account in use's playing song and recent plays).
    @ObservationIgnored let source: MentionRowSource
    /// Told every new text (the host's binding).
    @ObservationIgnored var onChange: ((String) -> Void)?

    init(text: String = "", source: MentionRowSource) {
        self.text = text
        self.selection = NSRange(location: text.utf16.count, length: 0)
        self.source = source
    }

    // MARK: Reading

    /// The `@` being typed at the caret, dismissed or not (letters the keyboard is still composing count).
    var typedTrigger: MentionTrigger? {
        guard selection.length == 0 else { return nil }
        let c = composing.flatMap { $0.length > 0 ? $0 : nil }
        return YoinNoteEditor.shared.trigger(text: text, caret: Int32(selection.location),
                                             composingStart: Int32(c?.location ?? -1),
                                             composingEnd: Int32(c.map { $0.location + $0.length } ?? -1))
    }

    /// The `@` being typed, unless dismissed.
    var trigger: MentionTrigger? {
        guard let t = typedTrigger, Int(t.start) != dismissedAt else { return nil }
        return t
    }

    /// The tools that read as pressed at the caret.
    var activeTools: Set<NoteTool> {
        Set(YoinNoteEditor.shared.activeTools(text: text, selectionStart: Int32(selection.location),
                                              selectionEnd: Int32(selection.location + selection.length)))
    }

    // MARK: The text view's events

    /// A keyboard edit about to land: replacing [range] (stored-text offsets) with [replacement]. Returns the
    /// corrected edit, already applied here (the text view then shows it instead), or nil: the edit stands as
    /// typed and arrives through [textChanged].
    func intercept(range: NSRange, replacement: String) -> NoteEdit? {
        let original = text as NSString
        guard range.location >= 0, range.location + range.length <= original.length else { return nil }
        let edited = original.replacingCharacters(in: range, with: replacement)
        let caret = range.location + (replacement as NSString).length
        if let fix = YoinNoteEditor.shared.reconcile(original: text, edited: edited, editedSelectionStart: Int32(caret),
                                                     editedSelectionEnd: Int32(caret)) {
            commit(fix)
            openPickerIfTyped()
            return fix
        }
        return nil
    }

    /// The text view's text after an edit it made itself (typing, marked text, paste, undo).
    func textChanged(_ value: String, selection: NSRange, composing: NSRange?) {
        let changed = value != text
        text = value
        self.selection = selection
        self.composing = composing
        syncDismissal()
        if changed { onChange?(value) }
        openPickerIfTyped()
    }

    /// The caret or the marked text moved.
    func selectionChanged(_ selection: NSRange, composing: NSRange?) {
        guard selection != self.selection || composing != self.composing else { return }
        self.selection = selection
        self.composing = composing
        syncDismissal()
    }

    func focusChanged(_ on: Bool) {
        guard on != focused else { return }
        focused = on
    }

    // MARK: The editor's own actions

    /// [row] picked in the picker: its mention in place of the `@` the picker was opened for (or at the
    /// selection), then a space; the picker closes and the editor takes the keyboard back, the caret after it.
    func pick(_ row: MentionRow) {
        guard let mention = row.mention else { return dismissPicker() }
        // The `@` the picker was opened for, with whatever words it has now.
        let fresh = typedTrigger.flatMap { $0.start == pickerTrigger?.start ? $0 : nil }
        let at = fresh ?? pickerTrigger ?? trigger
        let edit = YoinNoteEditor.shared.insertMention(text: text, selectionStart: Int32(selection.location),
                                                       selectionEnd: Int32(selection.location + selection.length),
                                                       trigger: at, mention: mention)
        closePicker()
        if let edit { commit(edit) }
    }

    /// The picker dismissed without a pick: the `@` stays as typed, the caret after it, and the picker stays
    /// shut for that `@` (another `@` opens it again).
    func dismissPicker() {
        guard pickerOpen else { return }
        dismissedAt = (pickerTrigger ?? typedTrigger).map { Int($0.start) }
        closePicker()
    }

    /// The picker's sheet has gone (picked or dismissed): the editor takes the keyboard back.
    func pickerGone() {
        focusRequest &+= 1
    }

    /// The formatting row's [tool] at the selection; @ opens the picker for the `@` it wrote.
    func apply(_ tool: NoteTool) {
        let edit = YoinNoteEditor.shared.apply(tool: tool, text: text, selectionStart: Int32(selection.location),
                                               selectionEnd: Int32(selection.location + selection.length))
        commit(edit)
        if tool == .mention {
            dismissedAt = nil
            openPicker()
        }
    }

    /// Ticks or unticks the to-do on [line].
    func toggleChecklist(line: Int) {
        let out = YoinNoteEditor.shared.toggleChecklist(text: text, lineIndex: Int32(line))
        guard out != text else { return }
        commit(NoteEdit(text: out, selectionStart: Int32(selection.location),
                        selectionEnd: Int32(selection.location + selection.length)))
    }

    /// Replaces the words from outside (a draft cleared after saving, a note opened); caret at the end.
    func setText(_ value: String) {
        guard value != text else { return }
        text = value
        selection = NSRange(location: value.utf16.count, length: 0)
        composing = nil
        dismissedAt = nil
        closePicker()
        revision &+= 1
    }

    // MARK: Internals

    private func commit(_ edit: NoteEdit) {
        let length = (edit.text as NSString).length
        let start = min(max(Int(edit.selectionStart), 0), length)
        let end = min(max(Int(edit.selectionEnd), start), length)
        text = edit.text
        selection = NSRange(location: start, length: end - start)
        composing = nil
        revision &+= 1
        syncDismissal()
        onChange?(text)
    }

    /// An edit in the focused field that leaves the caret on an `@` and its words (one typed, pasted) opens the
    /// picker (Android: typing @ opens Library search as a picker), unless it is the `@` the picker was dismissed
    /// on. Only an edit does: putting the caret back on an old `@` or focusing the field doesn't.
    private func openPickerIfTyped() {
        guard focused, !pickerOpen, trigger != nil else { return }
        openPicker()
    }

    private func openPicker() {
        guard !pickerOpen, let at = trigger else { return }
        pickerTrigger = at
        pickerQuery = at.query
        pickerOpen = true
    }

    private func closePicker() {
        pickerOpen = false
        pickerTrigger = nil
    }

    /// A dismissal ends once its `@` is gone or the caret has left it.
    private func syncDismissal() {
        guard let at = dismissedAt, !pickerOpen else { return }
        if typedTrigger.map({ Int($0.start) }) != at { dismissedAt = nil }
    }
}
