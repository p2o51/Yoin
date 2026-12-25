@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.ui.component.AboutMotion
import com.gpo.yoin.ui.component.aboutRevealMask
import com.gpo.yoin.ui.component.rememberAboutReducedMotion
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The answer that just came in: the one Ask row in [now] that [before] did not have. Null for everything that is
 * simply there: a first list, another song, rows of the page itself, or several at once (a sync, a cached load).
 */
internal fun arrivedAnswer(before: List<SongAboutEntry>?, now: List<SongAboutEntry>): AlbumScrapbookAboutRef? {
    val song = before?.firstOrNull()?.aboutRef() ?: return null
    val known = before.mapTo(HashSet()) { it.aboutRef() }
    val new = now.singleOrNull { it.aboutRef() !in known } ?: return null
    if (new.kind != SongAboutEntry.KIND_ASK || new.answerText.isBlank()) return null
    val ref = new.aboutRef()
    val sameSong = ref.titleKey == song.titleKey && ref.artistKey == song.artistKey && ref.albumKey == song.albumKey
    return ref.takeIf { sameSong }
}

/** One answer making room for itself and drawing in ([aboutArrival]). */
@Stable
internal class AboutArrival {
    // In thousandths: a spring stops within a hundredth of its unit, and a hundredth of a tall answer is a visible
    // step at the end.
    val room = Animatable(0f)
    val front = Animatable(0f)
    val alpha = Animatable(0f)

    /** How much of its room is open. */
    val share: Float get() = (room.value / ArrivalWhole).coerceIn(0f, 1f)
}

/** The answers on their way in, by row. [step] runs once per new list; [landed] ends one. */
internal class AboutArrivals {
    private var last: List<SongAboutEntry>? = null
    private val moving = mutableStateMapOf<AlbumScrapbookAboutRef, AboutArrival>()

    // The section that got its rule because an answer came in above it as the page's first → that answer.
    private val rules = mutableMapOf<AlbumScrapbookAboutRef, AlbumScrapbookAboutRef>()

    /** [sections]: the rows shown as sections, in order. */
    fun step(entries: List<SongAboutEntry>, sections: List<AlbumScrapbookAboutRef>) {
        if (entries === last) return
        // A row that went (another song) took its arrival with it: back again, it is simply there.
        if (moving.isNotEmpty()) {
            val here = entries.mapTo(HashSet()) { it.aboutRef() }
            moving.keys.filter { it !in here }.forEach(::landed)
        }
        arrivedAnswer(last, entries)?.let { ref ->
            moving[ref] = AboutArrival()
            if (sections.size > 1 && sections[0] == ref) rules[sections[1]] = ref
        }
        last = entries
    }

    operator fun get(ref: AlbumScrapbookAboutRef): AboutArrival? = moving[ref]

    /** The arrival [section]'s own rule comes in with; null once that has landed, whatever arrived since. */
    fun ruleOf(section: AlbumScrapbookAboutRef): AboutArrival? = rules[section]?.let { moving[it] }

    fun landed(ref: AlbumScrapbookAboutRef) {
        moving.remove(ref)
        rules.values.remove(ref)
    }
}

/**
 * Opens [arrival]'s room on the spatial spring, so what is below glides down, while the About's reveal front draws
 * the answer in. Reduced motion: the room is there at once and the answer fades in.
 */
@Composable
internal fun AboutArrivalEffect(arrival: AboutArrival, onLanded: () -> Unit) {
    val reduced = rememberAboutReducedMotion()
    val spatial = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val effects = YoinMotion.defaultEffectsSpec<Float>(YoinMotionRole.Standard)
    LaunchedEffect(arrival) {
        if (reduced) {
            arrival.room.snapTo(ArrivalWhole)
            arrival.front.snapTo(1f)
            arrival.alpha.animateTo(1f, effects)
        } else {
            arrival.alpha.snapTo(1f)
            coroutineScope {
                launch {
                    arrival.front.animateTo(1f, AboutMotion.RevealSpring, initialVelocity = AboutMotion.RevealKick)
                }
                arrival.room.animateTo(ArrivalWhole, spatial)
            }
        }
        onLanded()
    }
}

/** [arrival]'s look, read in the layout and draw phases only; null (at rest) adds nothing. */
@Composable
internal fun Modifier.aboutArrival(arrival: AboutArrival?): Modifier {
    if (arrival == null) return this
    return this
        // Outside the layout below, so it is cut to the growing room.
        .graphicsLayer {
            alpha = arrival.alpha.value.coerceIn(0f, 1f)
            clip = true
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, (placeable.height * arrival.share).roundToInt()) { placeable.place(0, 0) }
        }
        .aboutRevealMask(arrival.front, content = true, shown = { it * arrival.share })
}

/**
 * The rule under a page's first answer comes in with that answer's room: as strong as the room is open, so it is
 * there when the movement ends. One line, so neither the front's soft edge nor its rise fits it.
 */
internal fun Modifier.aboutArrivalRule(arrival: AboutArrival?): Modifier {
    if (arrival == null) return this
    return this
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, (placeable.height * arrival.share).roundToInt()) { placeable.place(0, 0) }
        }
        .graphicsLayer { alpha = arrival.alpha.value.coerceIn(0f, 1f) * arrival.share }
}

private const val ArrivalWhole = 1000f
