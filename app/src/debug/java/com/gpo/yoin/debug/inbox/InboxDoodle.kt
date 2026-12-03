package com.gpo.yoin.debug.inbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.gpo.yoin.ui.component.doodle.Doodle
import com.gpo.yoin.ui.component.doodle.DoodleInk
import com.gpo.yoin.ui.component.doodle.DoodleMark
import com.gpo.yoin.ui.component.doodle.DoodleWeight
import com.gpo.yoin.ui.component.doodle.doodleDot

/**
 * The empty Inbox's doodle, in the hand of ui/component/doodle (same 260 × 170 box, weights, inks and draw-in
 * order): an empty desk in-tray, a record sleeve on its way down into it (fall ticks either side, its record
 * peeking out of the top), a sound wave coming in from the left (recognition) and a hand-drawn "+" (the tab's
 * own button). If it graduates it joins EmptyDoodle as `Inbox`.
 */
@Composable
internal fun InboxDoodle(modifier: Modifier = Modifier) {
    val marks = remember { inboxDoodleMarks() }
    Doodle(marks = marks, modifier = modifier, key = "inbox")
}

internal fun inboxDoodleMarks(): List<DoodleMark> = listOf(
    // The tray's back rim and sides (behind the front, which pops over their feet).
    DoodleMark.Line("M44 116 L66 94 C110 93 156 92 200 90 L218 111", DoodleInk.Secondary, DoodleWeight.Outline, 100, long = true),
    // The record, half out of its sleeve (behind the sleeve).
    DoodleMark.Fill(doodleDot(158f, 26f, 22f), DoodleInk.Secondary, delayMs = 900),
    DoodleMark.Fill(doodleDot(158f, 26f, 6f), DoodleInk.Tertiary, delayMs = 1_000),
    // The sleeve, tilted, coming down into the tray.
    DoodleMark.Fill(
        "M98 30 C120 27 142 25 164 22 C166 44 168 64 170 86 C148 88 126 90 104 92 C102 71 100 51 98 30 Z",
        DoodleInk.Paper, delayMs = 650,
    ),
    DoodleMark.Line(
        "M98 30 C120 27 142 25 164 22 C166 44 168 64 170 86 C148 88 126 90 104 92 C102 71 100 51 98 30",
        DoodleInk.Primary, DoodleWeight.Line, 750, long = true,
    ),
    DoodleMark.Line(
        "M134 46 C141 46 146 51 146 58 C146 65 141 70 134 70 C127 70 122 65 122 58 C122 51 127 46 134 46",
        DoodleInk.Outline, DoodleWeight.Outline, 1_250,
    ),
    // The tray's front, empty, with its finger notch.
    DoodleMark.Fill(
        "M44 116 C102 114 160 113 218 111 C215 125 212 139 210 152 C156 153 104 154 52 155 C49 142 47 129 44 116 Z",
        DoodleInk.Paper, delayMs = 0,
    ),
    DoodleMark.Line(
        "M44 116 C102 114 160 113 218 111 C215 125 212 139 210 152 C156 153 104 154 52 155 C49 142 47 129 44 116",
        DoodleInk.Secondary, DoodleWeight.Outline, 150, long = true,
    ),
    DoodleMark.Line("M112 128 C122 134 140 134 150 127", DoodleInk.Outline, DoodleWeight.Bold, 1_500),
    // Falling: ticks either side of the sleeve.
    DoodleMark.Line("M84 40 L84 54", DoodleInk.Tertiary, DoodleWeight.Outline, 1_700),
    DoodleMark.Line("M88 64 L88 74", DoodleInk.Tertiary, DoodleWeight.Outline, 1_780),
    DoodleMark.Line("M182 46 L182 60", DoodleInk.Tertiary, DoodleWeight.Outline, 1_860),
    // A sound wave coming in from the left: heard, then kept.
    DoodleMark.Line("M16 76 C20 68 24 84 28 76 C32 68 36 84 40 76 C44 68 48 84 52 76", DoodleInk.Primary, DoodleWeight.Line, 2_000, long = true),
    // The "+".
    DoodleMark.Line("M216 28 C216.5 36 216.3 44 216 52", DoodleInk.Primary, DoodleWeight.Bold, 2_350),
    DoodleMark.Line("M204 40 C212 39.6 220 40.4 228 40", DoodleInk.Primary, DoodleWeight.Bold, 2_450),
)
