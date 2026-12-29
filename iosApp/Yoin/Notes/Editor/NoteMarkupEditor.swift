import SwiftUI
import UIKit
import YoinShared

/*
 * The note editor (Android ui/notes/editor/NoteMarkupField.kt) for the Now Playing write bar, album stickies,
 * the review field and the scrapbook's song notes: a UITextView showing NoteEditorDisplay's text (mentions as
 * whole "@Title" chips, Markdown markers faint) over NoteEditorModel, which holds the stored text and runs
 * :shared's editor rules. Typing "@" (or the @ tool) opens Library search as a picker over the editor
 * (MentionPickerSheet, YOI-94): a pick puts the mention in place of the `@` and its words, and the keyboard
 * comes back to the field with the caret after it; dismissed, the `@` stays as typed.
 */
struct NoteMarkupEditor: View {
    var model: NoteEditorModel
    @Binding var text: String
    var prompt: Text?
    var size: CGFloat
    var textColor: Color
    var mentionColor: Color
    var tint: Color
    var scheme: CoverScheme
    var lines: ClosedRange<Int> = 1...8
    /// Extra leading between lines (YoinType.lineSpacing), as the read-only text has.
    var lineSpacing: CGFloat = 0
    /// The keyboard: true asks for it, and it follows the field.
    var focused: Binding<Bool>?

    var body: some View {
        NoteTextViewBridge(model: model, text: $text, size: size, textColor: UIColor(textColor),
                           mentionColor: UIColor(mentionColor), tint: UIColor(tint), scheme: scheme, lines: lines,
                           lineSpacing: lineSpacing, focused: focused)
            .overlay(alignment: .topLeading) {
                if text.isEmpty, let prompt {
                    prompt.font(.gsf(size)).allowsHitTesting(false).accessibilityHidden(true)
                }
            }
            .pageSheet(isPresented: Binding(get: { model.pickerOpen }, set: { if !$0 { model.dismissPicker() } }),
                       onDismiss: { model.pickerGone() }) {
                MentionPickerSheet(model: model, scheme: scheme)
                    .presentationDetents([.large])
                    .presentationDragIndicator(.visible)
                    .ySolidSheet(scheme.surfaceContainerHigh)
            }
    }
}

private struct NoteTextViewBridge: UIViewRepresentable {
    var model: NoteEditorModel
    @Binding var text: String
    var size: CGFloat
    var textColor: UIColor
    var mentionColor: UIColor
    var tint: UIColor
    var scheme: CoverScheme
    var lines: ClosedRange<Int>
    var lineSpacing: CGFloat
    var focused: Binding<Bool>?

    func makeCoordinator() -> NoteTextViewCoordinator { NoteTextViewCoordinator(model: model) }

    func makeUIView(context: Context) -> NoteTextView {
        let view = NoteTextView()
        view.backgroundColor = .clear
        view.textContainerInset = .zero
        view.textContainer.lineFragmentPadding = 0
        view.isScrollEnabled = false
        view.adjustsFontForContentSizeCategory = false
        view.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        view.delegate = context.coordinator
        view.coordinator = context.coordinator
        context.coordinator.attach(view)
        return view
    }

    func updateUIView(_ view: NoteTextView, context: Context) {
        let c = context.coordinator
        c.style = NoteEditorStyle(size: size, textColor: textColor, mentionColor: mentionColor, lineSpacing: lineSpacing,
                                  maxChipWidth: max(view.bounds.width, 120))
        c.scheme = scheme
        c.focusBinding = focused
        view.tintColor = tint
        model.onChange = { value in if text != value { text = value } }
        // An outside change (a draft cleared after saving, a note opened for editing).
        if text != model.text { model.setText(text) }
        // Read here, so a rewrite (a row picked, a tool) updates the view.
        _ = model.revision
        c.applyIfNeeded()
        // The picker has gone: the keyboard comes back here, the caret where the model left it.
        if model.focusRequest != c.appliedFocusRequest {
            c.appliedFocusRequest = model.focusRequest
            DispatchQueue.main.async {
                focused?.wrappedValue = true
                if !view.isFirstResponder, view.window != nil { view.becomeFirstResponder() }
            }
            return
        }
        if let focused {
            if focused.wrappedValue, !view.isFirstResponder, view.window != nil {
                DispatchQueue.main.async { view.becomeFirstResponder() }
            } else if !focused.wrappedValue, view.isFirstResponder {
                DispatchQueue.main.async { view.resignFirstResponder() }
            }
        }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView view: NoteTextView, context: Context) -> CGSize? {
        let width = proposal.width ?? view.bounds.width
        guard width > 0, width.isFinite else { return nil }
        let line = context.coordinator.style.font.lineHeight + lineSpacing
        let natural = view.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height
        let lo = line * CGFloat(lines.lowerBound), hi = line * CGFloat(lines.upperBound)
        let scrolls = natural > hi + 0.5
        if view.isScrollEnabled != scrolls { view.isScrollEnabled = scrolls }
        return CGSize(width: width, height: ceil(min(max(natural, lo), hi)))
    }
}

/// The text view: it tells its coordinator when it is on screen and how wide it is.
final class NoteTextView: UITextView {
    weak var coordinator: NoteTextViewCoordinator?

    override func didMoveToWindow() {
        super.didMoveToWindow()
        coordinator?.windowChanged()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        coordinator?.widthChanged(bounds.width)
    }
}

@MainActor
final class NoteTextViewCoordinator: NSObject, UITextViewDelegate {
    let model: NoteEditorModel
    var style = NoteEditorStyle(size: 16, textColor: .label, mentionColor: .tintColor)
    var scheme: CoverScheme?
    var focusBinding: Binding<Bool>?
    private weak var view: NoteTextView?
    private var map = NoteEditorDisplayMap()
    private var appliedRevision = -1
    private var appliedWidth: CGFloat = 0
    /// The model's last focus request the view answered (the picker gone).
    var appliedFocusRequest = 0

    init(model: NoteEditorModel) {
        self.model = model
        appliedFocusRequest = model.focusRequest
    }

    func attach(_ view: NoteTextView) {
        self.view = view
    }

    /// Shows the model's text when the editor rewrote it (or on first show).
    func applyIfNeeded() {
        guard let view, model.revision != appliedRevision || view.textStorage.length == 0 && !model.text.isEmpty else { return }
        apply(to: view)
    }

    private func apply(to view: NoteTextView) {
        appliedRevision = model.revision
        let (display, map) = NoteEditorDisplay.build(model.text, style: style)
        self.map = map
        view.attributedText = display
        let r = map.display(model.selection)
        view.selectedRange = NSRange(location: min(r.location, display.length), length: min(r.length, display.length - min(r.location, display.length)))
        view.typingAttributes = NoteEditorDisplay.baseAttributes(style)
        view.invalidateIntrinsicContentSize()
    }

    /// A field asked to take the keyboard before it was on screen takes it once it is.
    func windowChanged() {
        guard let view, view.window != nil, focusBinding?.wrappedValue == true, !view.isFirstResponder else { return }
        DispatchQueue.main.async { view.becomeFirstResponder() }
    }

    func widthChanged(_ width: CGFloat) {
        guard let view, abs(width - appliedWidth) > 1 else { return }
        appliedWidth = width
        style.maxChipWidth = max(width, 120)
        guard !map.spans.isEmpty, view.markedTextRange == nil else { return }
        apply(to: view)
    }

    // MARK: UITextViewDelegate

    func textView(_ textView: UITextView, shouldChangeTextIn range: NSRange, replacementText text: String) -> Bool {
        // The keyboard is composing (pinyin, kana): its marked text goes in as it likes.
        if textView.markedTextRange != nil { return true }
        guard model.intercept(range: map.stored(range), replacement: text) != nil else { return true }
        // The model took a corrected edit: show it instead of the keyboard's.
        if let view { apply(to: view) }
        return false
    }

    func textViewDidChange(_ textView: UITextView) {
        sync(textView, restyle: textView.markedTextRange == nil)
        textView.invalidateIntrinsicContentSize()
    }

    func textViewDidChangeSelection(_ textView: UITextView) {
        if textView.markedTextRange == nil {
            textView.typingAttributes = NoteEditorDisplay.baseAttributes(style)
        }
        model.selectionChanged(map.stored(textView.selectedRange), composing: marked(textView))
    }

    func textViewDidBeginEditing(_ textView: UITextView) {
        model.focusChanged(true)
        if focusBinding?.wrappedValue == false { focusBinding?.wrappedValue = true }
    }

    func textViewDidEndEditing(_ textView: UITextView) {
        model.focusChanged(false)
        if focusBinding?.wrappedValue == true { focusBinding?.wrappedValue = false }
    }

    /// The text view's text into the model (and its look back from the Markdown).
    private func sync(_ textView: UITextView, restyle: Bool) {
        let stored = NoteEditorDisplay.stored(from: textView.textStorage)
        map = NoteEditorDisplay.map(of: textView.textStorage)
        if restyle {
            let selected = textView.selectedRange
            NoteEditorDisplay.restyle(textView.textStorage, stored: stored, map: map, style: style)
            textView.selectedRange = selected
            textView.typingAttributes = NoteEditorDisplay.baseAttributes(style)
        }
        model.textChanged(stored, selection: map.stored(textView.selectedRange), composing: marked(textView))
    }

    private func marked(_ textView: UITextView) -> NSRange? {
        guard let marked = textView.markedTextRange else { return nil }
        let a = textView.offset(from: textView.beginningOfDocument, to: marked.start)
        let b = textView.offset(from: textView.beginningOfDocument, to: marked.end)
        return map.stored(NSRange(location: a, length: b - a))
    }
}
