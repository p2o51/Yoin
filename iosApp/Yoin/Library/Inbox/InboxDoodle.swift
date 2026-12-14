import SwiftUI

/// The empty Inbox's doodle (Android ui/inbox/InboxDoodle.kt, mark for mark in the same 260 × 170 box, weights,
/// inks and draw-in order): an empty desk in-tray, a record sleeve on its way down into it (fall ticks either side,
/// its record peeking out of the top), a sound wave coming in from the left and a hand-drawn "+" (the page's button).
enum InboxDoodle {
    private static let outline: CGFloat = 2.4
    private static let line: CGFloat = 3
    private static let bold: CGFloat = 5

    static let marks: [DoodleMark] = [
        // The tray's back rim and sides (behind the front, which pops over their feet).
        .line("M44 116 L66 94 C110 93 156 92 200 90 L218 111", .secondary, outline, 100, long: true),
        // The record, half out of its sleeve (behind the sleeve).
        .fill(.dot(x: 158, y: 26, r: 22), .secondary, delayMs: 900),
        .fill(.dot(x: 158, y: 26, r: 6), .tertiary, delayMs: 1_000),
        // The sleeve, tilted, coming down into the tray.
        .fill("M98 30 C120 27 142 25 164 22 C166 44 168 64 170 86 C148 88 126 90 104 92 C102 71 100 51 98 30 Z",
              .paper, delayMs: 650),
        .line("M98 30 C120 27 142 25 164 22 C166 44 168 64 170 86 C148 88 126 90 104 92 C102 71 100 51 98 30",
              .primary, line, 750, long: true),
        .line("M134 46 C141 46 146 51 146 58 C146 65 141 70 134 70 C127 70 122 65 122 58 C122 51 127 46 134 46",
              .outline, outline, 1_250),
        // The tray's front, empty, with its finger notch.
        .fill("M44 116 C102 114 160 113 218 111 C215 125 212 139 210 152 C156 153 104 154 52 155 C49 142 47 129 44 116 Z",
              .paper, delayMs: 0),
        .line("M44 116 C102 114 160 113 218 111 C215 125 212 139 210 152 C156 153 104 154 52 155 C49 142 47 129 44 116",
              .secondary, outline, 150, long: true),
        .line("M112 128 C122 134 140 134 150 127", .outline, bold, 1_500),
        // Falling: ticks either side of the sleeve.
        .line("M84 40 L84 54", .tertiary, outline, 1_700),
        .line("M88 64 L88 74", .tertiary, outline, 1_780),
        .line("M182 46 L182 60", .tertiary, outline, 1_860),
        // A sound wave coming in from the left: heard, then kept.
        .line("M16 76 C20 68 24 84 28 76 C32 68 36 84 40 76 C44 68 48 84 52 76", .primary, line, 2_000, long: true),
        // The "+".
        .line("M216 28 C216.5 36 216.3 44 216 52", .primary, bold, 2_350),
        .line("M204 40 C212 39.6 220 40.4 228 40", .primary, bold, 2_450),
    ]
}
