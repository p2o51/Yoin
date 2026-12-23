@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.toPath
import com.gpo.yoin.R
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.SongRecognizer
import com.gpo.yoin.ui.addpanel.AddKey
import com.gpo.yoin.ui.addpanel.AddPanelColors
import com.gpo.yoin.ui.addpanel.AddPanelState
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.addpanel.AddSprings
import com.gpo.yoin.ui.addpanel.StageWords
import com.gpo.yoin.ui.addpanel.addPanelColors
import com.gpo.yoin.ui.addpanel.mix
import com.gpo.yoin.ui.addpanel.ramp
import kotlin.math.max
import kotlin.math.min

private const val TitleContrast = 6f
private const val LineContrast = 4.5f

/*
 * 听歌识曲 in the "+" panel (Inbox v3): the key grows into the listening field; its icon goes to the middle and a slowly
 * turning cookie grows behind it, a little larger the louder it is. Found: 51's own (2026-12-07), as before: the mark
 * shrinks away while the field's dots take the cover's colours, gather and grow into the cover, and its circle comes out
 * from behind. Nothing is added until 加入收件箱.
 */

/** The stage's colours: the key's own, turning toward the found cover's. */
@Composable
internal fun listenColors(cover: Color, coverMix: Float): RecognizeColors {
    val scheme = MaterialTheme.colorScheme
    val dark = addPanelColors().dark
    val ink = if (dark) scheme.onPrimaryContainer else scheme.primary
    return RecognizeColors(
        page = listenPage(scheme.primaryContainer, cover, dark, coverMix),
        ink = lerp(ink, cover, (if (dark) .5f else .6f) * coverMix),
        cover = cover,
        mark = ink,
        halo = scheme.primaryContainer,
        glyph = if (dark) scheme.primaryContainer else scheme.onPrimary,
    )
}

private fun listenPage(ground: Color, cover: Color, dark: Boolean, coverMix: Float): Color = lerp(ground, cover, (if (dark) .4f else .36f) * coverMix)

/** [this], as far towards black or white as it takes to be read on [ground] at [contrast]. */
internal fun Color.readableOn(ground: Color, contrast: Float): Color {
    val end = if (ground.contrastWith(Color.Black) >= ground.contrastWith(Color.White)) Color.Black else Color.White
    var share = 0f
    var ink = this
    while (ink.contrastWith(ground) < contrast && share < 1f) {
        share += .05f
        ink = lerp(this, end, share.coerceAtMost(1f))
    }
    return ink
}

internal fun Color.contrastWith(other: Color): Float {
    val a = luminance()
    val b = other.luminance()
    return (max(a, b) + .05f) / (min(a, b) + .05f)
}

/** The panel around the stage, a little of the found cover's colour in it. */
internal fun listenGround(colors: AddPanelColors, cover: Color, coverMix: Float): Color = lerp(colors.ground, cover, (if (colors.dark) .2f else .16f) * coverMix)

private fun InboxRecognizeState.problem(): Int? = when (this) {
    InboxRecognizeState.NoMatch -> R.string.inbox_identify_no_match
    is InboxRecognizeState.Failed -> when (reason) {
        RecognitionError.Network -> R.string.inbox_identify_failed_network
        RecognitionError.Microphone -> R.string.inbox_identify_failed_microphone
        RecognitionError.PermissionMissing -> R.string.inbox_identify_mic_denied
        RecognitionError.Unauthorized, RecognitionError.Unavailable -> R.string.inbox_identify_failed_unavailable
    }
    else -> null
}

/** Whether there is a question about the microphone to answer first. */
internal fun InboxRecognizeState.asksForMicrophone(): Boolean = this is InboxRecognizeState.Rationale || this is InboxRecognizeState.Denied

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BoxScope.InboxListenStage(state: AddPanelState, recognize: InboxRecognizeState, visuals: RecognizeVisuals, colors: () -> RecognizeColors) {
    if (recognize.asksForMicrophone()) {
        StageWords(
            text = stringResource(if (recognize is InboxRecognizeState.Denied) R.string.inbox_identify_mic_denied else R.string.inbox_identify_mic_title),
            body = if (recognize is InboxRecognizeState.Rationale) {
                stringResource(R.string.inbox_identify_mic_body, (SongRecognizer.MAX_LISTEN_MS / 1000).toInt())
            } else {
                null
            },
            icon = AddPanelSymbols.Listen,
            modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = ramp(.4f, .9f, state.grow[AddKey.Listen.ordinal].value) },
        )
        return
    }
    val size = state.stageSize ?: return
    val type = MaterialTheme.typography
    val hit = (recognize as? InboxRecognizeState.Found)?.hit ?: (recognize as? InboxRecognizeState.Adding)?.hit
    val problem = recognize.problem()?.let { stringResource(it) }
    // The song's words wait for its cover to be mostly there.
    val coverReady by remember(visuals) { derivedStateOf { visuals.gather.value >= WordsAfterGather } }
    val wordsHeight = with(LocalDensity.current) { type.titleMedium.lineHeight.toDp() + type.bodyMedium.lineHeight.toDp() } + 24.dp
    val lift by animateFloatAsState(if (hit != null || problem != null) 1f else 0f, AddSprings.slow(), label = "listenLift")
    val said by animateFloatAsState(if (problem != null || (hit != null && coverReady)) 1f else 0f, AddSprings.move(), label = "listenWords")
    val cookie = remember { MaterialShapes.Cookie12Sided.toPath().asComposePath() }
    val listening = stringResource(R.string.inbox_identify_listening)
    val box = (size.height.dp - wordsHeight - 24.dp).coerceAtMost(RecognizeArtBox)
    val grow = state.grow[AddKey.Listen.ordinal]
    Box(
        Modifier.fillMaxSize().recognizeField(visuals, colors).semantics {
            if (recognize == InboxRecognizeState.Listening) contentDescription = listening
        },
    ) {
        Box(
            Modifier
                .align(Alignment.Center)
                .offset { IntOffset(0, (-lift * wordsHeight.toPx() / 2f).toInt()) }
                .size(box)
                .onGloballyPositioned { visuals.stageCoords = it },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val quiet = visuals.quiet.value
                val shown = visuals.mark.value.coerceIn(0f, 1f) * ramp(.06f, .9f, grow.value) * (1f - .2f * quiet)
                val color = lerp(colors().mark, colors().page, .45f * quiet)
                drawCookie(cookie, (60f + 6f * visuals.haloLevel.value) * density * shown, visuals.time * .5f, color)
            }
            Icon(
                AddPanelSymbols.Listen,
                contentDescription = null,
                tint = colors().glyph,
                modifier = Modifier.size(56.dp).graphicsLayer {
                    val e = grow.value
                    val mark = visuals.mark.value.coerceIn(0f, 1f)
                    alpha = ramp(.1f, .35f, e) * ramp(0f, .5f, mark)
                    // From its place on the key.
                    translationY = -14.dp.toPx() * (1f - ramp(0f, .8f, e))
                    scaleX = mix(.5f, 1f, ramp(.25f, 1f, e)) * mix(.4f, 1f, mark)
                    scaleY = scaleX
                },
            )
            if (hit != null) {
                RecognizedArtwork(
                    coverUrl = hit.coverUrl,
                    title = hit.title,
                    visuals = visuals,
                    colors = colors,
                    // The flight carries it from here; with none (no cover) it leaves with the panel.
                    hidden = state.taken == hit.key,
                    modifier = Modifier.graphicsLayer { alpha = ramp(.15f, .6f, grow.value) },
                    box = box,
                    fallback = {
                        Canvas(Modifier.fillMaxSize()) { drawCookie(cookie, this.size.minDimension * .29f, 0f, colors().mark) }
                        Icon(AddPanelSymbols.Listen, contentDescription = null, tint = colors().glyph, modifier = Modifier.size(56.dp))
                    },
                )
            }
        }
        var last by remember { mutableStateOf("" to "") }
        // The found cover's colour is in the ground, a dark one's too: the words are read on what it will be.
        val scheme = MaterialTheme.colorScheme
        val dark = addPanelColors().dark
        val cover = colors().cover
        val song = last.second.isNotEmpty()
        val under = remember(scheme, dark, cover, song) { listenPage(scheme.primaryContainer, cover, dark, if (song) 1f else 0f) }
        val ink = remember(scheme, under) { scheme.onPrimaryContainer.readableOn(under, TitleContrast) }
        val quieter = remember(ink, under) { lerp(ink, under, .22f).readableOn(under, LineContrast) }
        if (hit != null) last = hit.title to hit.line else if (problem != null) last = problem to ""
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // A song's two lines at the foot, words alone nearer the mark.
                .padding(start = 24.dp, end = 24.dp, bottom = if (last.second.isEmpty()) 48.dp else 16.dp)
                .graphicsLayer {
                    alpha = ramp(.1f, .9f, said)
                    translationY = (1f - said) * 16.dp.toPx()
                }
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (problem != null || (hit != null && coverReady) || said > .01f) {
                Text(
                    last.first,
                    style = type.titleMedium,
                    color = ink,
                    textAlign = TextAlign.Center,
                    maxLines = if (last.second.isEmpty()) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (last.second.isNotBlank()) {
                    Text(
                        last.second,
                        style = type.bodyMedium,
                        color = quieter,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A cookie of [radius] px in the middle, turned by [radians]. */
private fun DrawScope.drawCookie(cookie: Path, radius: Float, radians: Float, color: Color) {
    if (radius < .5f) return
    translate(center.x - radius, center.y - radius) {
        rotate(Math.toDegrees(radians.toDouble()).toFloat(), pivot = Offset(radius, radius)) {
            scale(radius * 2f, pivot = Offset.Zero) { drawPath(cookie, color) }
        }
    }
}
