package com.gpo.yoin.data.highlight

import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.shared.ondevice.AboutFollowUpEntry
import com.gpo.yoin.shared.ondevice.AboutFollowUpPrompt

/**
 * Android Room adapter for [AboutFollowUpPrompt] (`:shared` `com.gpo.yoin.shared.ondevice`),
 * mapping [SongAboutEntry] rows to [AboutFollowUpEntry].
 */

/** [AboutFollowUpPrompt.prepare] over the song's Room rows. */
fun AboutFollowUpPrompt.prepare(
    entries: List<SongAboutEntry>,
    asked: Collection<String>,
    localeTag: String,
): AboutFollowUpPrompt.Prepared? = prepare(entries.map(SongAboutEntry::toFollowUpEntry), asked, localeTag)

internal fun SongAboutEntry.toFollowUpEntry(): AboutFollowUpEntry = AboutFollowUpEntry(
    kind = kind,
    entryKey = entryKey,
    titleDisplay = titleDisplay,
    artistDisplay = artistDisplay,
    titleText = titleText,
    promptText = promptText,
    answerText = answerText,
)
