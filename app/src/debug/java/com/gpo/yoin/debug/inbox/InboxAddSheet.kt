@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.debug.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens

/** What the "+" sheet shows. The real flow goes Pick → (Search | Barcode | Listening → Recognized). */
internal enum class InboxAddMode { Pick, Search, Barcode, Listening, Recognized }

/** A search result in the sheet (made up). */
internal data class InboxSearchHit(
    val title: String,
    val line: String,
    val coverUrl: String?,
    val album: Boolean,
    val inInbox: Boolean = false,
)

/**
 * The Inbox tab's "+": a bottom sheet (drawn in place here so the render harness can shoot it; the app
 * would use its ModalBottomSheet) with the three ways in — type to search, scan an album's barcode, or
 * recognize what's playing. Its content changes in place, the sheet's height following on the spatial spring.
 */
@Composable
internal fun BoxScope.InboxAddSheet(
    mode: InboxAddMode,
    onModeChange: (InboxAddMode) -> Unit,
    query: String,
    searchHits: List<InboxSearchHit>,
    barcodeHit: InboxSearchHit,
    recognized: RecognitionResult.Match,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        Modifier
            .matchParentSize()
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .widthIn(max = 640.dp)
            .fillMaxWidth(),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), YoinShapeTokens.Full),
            )
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    (YoinMotion.fadeIn(role = YoinMotionRole.Standard) + YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.96f))
                        .togetherWith(YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                        .using(SizeTransform(clip = false) { _, _ -> YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive, expressiveScheme = androidx.compose.material3.MotionScheme.expressive()) })
                },
                label = "inboxSheet",
            ) { shown ->
                when (shown) {
                    InboxAddMode.Pick -> PickContent(onModeChange)
                    InboxAddMode.Search -> SearchContent(query, searchHits)
                    InboxAddMode.Barcode -> BarcodeContent(barcodeHit, onAdd)
                    InboxAddMode.Listening -> ListeningContent(onCancel = { onModeChange(InboxAddMode.Pick) })
                    InboxAddMode.Recognized -> RecognizedContent(recognized, onAdd, onAgain = { onModeChange(InboxAddMode.Listening) })
                }
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp),
    )
}

@Composable
private fun SearchField(query: String, onClick: () -> Unit = {}) {
    Surface(
        onClick = onClick,
        shape = YoinShapeTokens.Full,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(56.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(YoinSymbols.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            if (query.isEmpty()) {
                Text(
                    stringResource(R.string.inbox_sheet_search_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(query, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Box(Modifier.padding(start = 1.dp).size(width = 2.dp, height = 22.dp).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

@Composable
private fun PickContent(onModeChange: (InboxAddMode) -> Unit) {
    Column {
        SheetTitle(stringResource(R.string.inbox_sheet_title))
        SearchField("", onClick = { onModeChange(InboxAddMode.Search) })
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WayTile(
                icon = YoinSymbols.Qr,
                title = stringResource(R.string.inbox_sheet_scan),
                hint = stringResource(R.string.inbox_sheet_scan_hint),
                container = MaterialTheme.colorScheme.secondaryContainer,
                content = MaterialTheme.colorScheme.onSecondaryContainer,
                badge = MaterialTheme.colorScheme.secondary,
                onBadge = MaterialTheme.colorScheme.onSecondary,
                shape = MaterialShapes.Cookie4Sided.toShape(),
                onClick = { onModeChange(InboxAddMode.Barcode) },
                modifier = Modifier.weight(1f),
            )
            WayTile(
                icon = YoinSymbols.Waves,
                title = stringResource(R.string.inbox_sheet_recognize),
                hint = stringResource(R.string.inbox_sheet_recognize_hint),
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
                badge = MaterialTheme.colorScheme.tertiary,
                onBadge = MaterialTheme.colorScheme.onTertiary,
                shape = MaterialShapes.SoftBurst.toShape(),
                onClick = { onModeChange(InboxAddMode.Listening) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun WayTile(
    icon: ImageVector,
    title: String,
    hint: String,
    container: Color,
    content: Color,
    badge: Color,
    onBadge: Color,
    shape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = YoinContainerShapes.Card,
        color = container,
        contentColor = content,
        modifier = modifier.height(140.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(52.dp).background(badge, shape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = onBadge, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
            Text(hint, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.78f))
        }
    }
}

@Composable
private fun SearchContent(query: String, hits: List<InboxSearchHit>) {
    Column {
        SheetTitle(stringResource(R.string.inbox_sheet_title))
        SearchField(query)
        Spacer(Modifier.height(8.dp))
        hits.forEach { hit -> HitRow(hit) }
    }
}

@Composable
private fun HitRow(hit: InboxSearchHit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp)) {
            WidgetBackdropArtwork(
                model = hit.coverUrl,
                kind = if (hit.album) WidgetShapeKind.Album else WidgetShapeKind.Song,
                contentDescription = hit.title,
                extractBackdropColors = true,
                pressMorph = false,
                requestSizePx = 200,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                hit.line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hit.inInbox) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
                Icon(YoinSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.inbox_sheet_added), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        } else {
            FilledTonalIconButton(onClick = {}) {
                Icon(YoinSymbols.Add, contentDescription = stringResource(R.string.inbox_sheet_add))
            }
        }
    }
}

/**
 * The barcode scanner (a camera preview in the app: CameraX + ML Kit's on-device barcode model; a drawn
 * stand-in here): a viewfinder with its corners, the scan line, the digits read off the box, and below it
 * the album the EAN / UPC led to.
 */
@Composable
private fun BarcodeContent(hit: InboxSearchHit, onAdd: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "scan")
    val sweep by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing), RepeatMode.Reverse),
        label = "scanLine",
    )
    Column {
        SheetTitle(stringResource(R.string.inbox_sheet_scan))
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .height(220.dp)
                .clip(YoinContainerShapes.Card)
                .background(Brush.verticalGradient(listOf(Color(0xFF2B2A33), Color(0xFF15141A)))),
            contentAlignment = Alignment.Center,
        ) {
            // The back of a CD case under the camera, its barcode sticker (a stand-in for the preview).
            Canvas(Modifier.fillMaxSize()) {
                val card = Size(size.width * 0.56f, size.height * 0.42f)
                val topLeft = Offset((size.width - card.width) / 2f, (size.height - card.height) / 2f)
                drawRoundRect(Color(0xFFEDEAE3), topLeft, card, CornerRadius(10f, 10f))
                val bars = listOf(2, 1, 3, 1, 1, 2, 4, 1, 2, 1, 1, 3, 2, 2, 1, 1, 3, 1, 2, 4, 1, 1, 2, 1, 3, 1, 1, 2, 2, 1, 4, 1, 2)
                val unit = card.width * 0.84f / bars.sum().toFloat() / 1.5f
                var x = topLeft.x + card.width * 0.08f
                bars.forEachIndexed { i, w ->
                    if (i % 2 == 0) {
                        drawRect(Color(0xFF1B1B1F), Offset(x, topLeft.y + card.height * 0.16f), Size(w * unit, card.height * 0.58f))
                    }
                    x += w * unit * 1.5f
                }
                // Viewfinder corners.
                val inset = 28.dp.toPx()
                val arm = 26.dp.toPx()
                val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                val l = inset
                val t = inset
                val r = size.width - inset
                val b = size.height - inset
                listOf(
                    Offset(l, t) to Offset(1f, 1f), Offset(r, t) to Offset(-1f, 1f),
                    Offset(l, b) to Offset(1f, -1f), Offset(r, b) to Offset(-1f, -1f),
                ).forEach { (corner, dir) ->
                    drawLine(Color.White, corner, corner + Offset(arm * dir.x, 0f), stroke.width, StrokeCap.Round)
                    drawLine(Color.White, corner, corner + Offset(0f, arm * dir.y), stroke.width, StrokeCap.Round)
                }
                // The scan line.
                val y = size.height * sweep
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, primary.copy(alpha = 0.35f), Color.Transparent), y - 18f, y + 18f),
                    Offset(l, y - 18f),
                    Size(r - l, 36f),
                )
                drawLine(primary, Offset(l + 8f, y), Offset(r - 8f, y), 3.dp.toPx(), StrokeCap.Round)
            }
            Surface(
                shape = YoinShapeTokens.Full,
                color = Color.Black.copy(alpha = 0.55f),
                contentColor = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
            ) {
                Text(
                    "EAN  0 880882 47292 6",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.inbox_sheet_barcode_found),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp)) {
                WidgetBackdropArtwork(
                    model = hit.coverUrl,
                    kind = WidgetShapeKind.Album,
                    contentDescription = hit.title,
                    extractBackdropColors = true,
                    pressMorph = false,
                    requestSizePx = 200,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(hit.title, style = MaterialTheme.typography.titleMedium)
                Text(hit.line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = onAdd, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.inbox_sheet_add))
            }
        }
    }
}

/**
 * Listening: the recognize tile's burst grown big, turning slowly, rings going out from it (the effects
 * spring can't loop, so these two are the one place the prototype uses a linear repeat).
 */
@Composable
private fun ListeningContent(onCancel: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "listen")
    val ring by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1_800, easing = LinearEasing)), label = "ring")
    val spin by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "spin")
    val tertiary = MaterialTheme.colorScheme.tertiary
    val burst = MaterialShapes.SoftBurst.toShape()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                for (k in 0 until 3) {
                    val p = (ring + k / 3f) % 1f
                    drawCircle(
                        color = tertiary.copy(alpha = (1f - p) * 0.35f),
                        radius = size.minDimension * (0.28f + 0.22f * p),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
            Box(
                Modifier
                    .size(120.dp)
                    .graphicsLayer { rotationZ = spin }
                    .background(MaterialTheme.colorScheme.tertiaryContainer, burst),
            )
            Icon(
                YoinSymbols.Waves,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(44.dp),
            )
        }
        Text(stringResource(R.string.inbox_sheet_listening), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.inbox_sheet_listening_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.inbox_sheet_cancel)) }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun RecognizedContent(result: RecognitionResult.Match, onAdd: () -> Unit, onAgain: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(112.dp)) {
                WidgetBackdropArtwork(
                    model = result.coverUrl,
                    kind = WidgetShapeKind.Song,
                    contentDescription = result.title,
                    extractBackdropColors = true,
                    requestSizePx = 320,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.inbox_sheet_found_it),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Text(result.title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
                Text(
                    listOfNotNull(result.artist, result.album).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    InboxAccounts.All.forEachIndexed { i, (_, _, provider) ->
                        Icon(
                            providerGlyph(provider),
                            contentDescription = null,
                            tint = if (i == 1) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onAgain, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(52.dp)) {
                Text(stringResource(R.string.inbox_sheet_again))
            }
            Button(onClick = onAdd, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1.4f).height(52.dp)) {
                Icon(YoinSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.inbox_sheet_add))
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
