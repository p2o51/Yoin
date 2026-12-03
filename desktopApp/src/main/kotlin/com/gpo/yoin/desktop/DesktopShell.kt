package com.gpo.yoin.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.musickit.AppleMusicBridge
import com.gpo.yoin.shared.tokens.YoinTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Dest(val label: String, val icon: ImageVector)

private val destinations = listOf(
    Dest("Home", glyph { moveTo(4f, 11f); lineTo(12f, 4f); lineTo(20f, 11f); lineTo(20f, 20f); lineTo(4f, 20f); close() }),
    Dest("Library", glyph { moveTo(5f, 4f); lineTo(9f, 4f); lineTo(9f, 20f); lineTo(5f, 20f); close(); moveTo(11f, 4f); lineTo(15f, 4f); lineTo(15f, 20f); lineTo(11f, 20f); close(); moveTo(16f, 5f); lineTo(19.5f, 4f); lineTo(21f, 19f); lineTo(17.5f, 20f); close() }),
    Dest("Memories", glyph { moveTo(12f, 20f); lineTo(4f, 12f); curveTo(1f, 8f, 6f, 2f, 12f, 8f); curveTo(18f, 2f, 23f, 8f, 20f, 12f); close() }),
    Dest("Search", glyph { moveTo(10f, 3f); curveTo(14f, 3f, 17f, 6f, 17f, 10f); curveTo(17f, 14f, 14f, 17f, 10f, 17f); curveTo(6f, 17f, 3f, 14f, 3f, 10f); curveTo(3f, 6f, 6f, 3f, 10f, 3f); close(); moveTo(15f, 16f); lineTo(16f, 15f); lineTo(21f, 20f); lineTo(20f, 21f); close() }),
    Dest("Settings", glyph { moveTo(12f, 3f); lineTo(20f, 7.5f); lineTo(20f, 16.5f); lineTo(12f, 21f); lineTo(4f, 16.5f); lineTo(4f, 7.5f); close() }),
)

private fun glyph(block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply { path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black), pathBuilder = block) }
        .build()

/** The desktop shell skeleton: left rail, main area, bottom player bar. */
@Composable
fun YoinDesktopShell() {
    // Yoin's default seed; :shared's MCU port makes the scheme on the JVM.
    YoinDesktopTheme(seedArgb = 0xFF6750A4.toInt()) {
        var selected by remember { mutableIntStateOf(0) }
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Rail(selected) { selected = it }
                    MainArea(destinations[selected].label, Modifier.weight(1f).fillMaxHeight())
                }
                PlayerBar()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Rail(selected: Int, onSelect: (Int) -> Unit) {
    WideNavigationRail(
        modifier = Modifier.fillMaxHeight().padding(top = 28.dp), // room for the traffic lights
        header = {
            Box(
                Modifier.size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Text("Y", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer) }
        },
    ) {
        destinations.forEachIndexed { i, d ->
            WideNavigationRailItem(
                railExpanded = false,
                selected = i == selected,
                onClick = { onSelect(i) },
                icon = { Icon(d.icon, contentDescription = null) },
                label = { Text(d.label) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MainArea(title: String, modifier: Modifier) {
    val shapes = remember {
        listOf(
            MaterialShapes.Cookie4Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny,
            MaterialShapes.Pill, MaterialShapes.SoftBurst, MaterialShapes.Arch,
        )
    }
    Column(modifier.padding(start = 8.dp, end = 32.dp, top = 40.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(16.dp))
            LoadingIndicator(Modifier.size(36.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Compose Multiplatform desktop · Material 3 Expressive · :shared on the JVM",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        AppleMusicPanel()
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(180.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items((0 until 18).toList()) { i ->
                Column {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(YoinTokens.Shape.CARD.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.tertiaryContainer,
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(72.dp).clip(shapes[i % shapes.size].toShape())
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Album ${i + 1}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Artist", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Buttons for the Swift MusicKit bridge (mac/MusicKitBridge); shows where it stops. */
@Composable
private fun AppleMusicPanel() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(AppleMusicBridge.describe()) }
    fun run(block: () -> String) {
        status = "…"
        scope.launch { status = withContext(Dispatchers.IO) { runCatching(block).getOrElse { "error: ${it.message}" } } }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(YoinTokens.Shape.PANEL.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Apple Music (Swift MusicKit bridge)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(16.dp))
            OutlinedButton(onClick = { run { AppleMusicBridge.authorize() } }) { Text("Authorize") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { run { AppleMusicBridge.playSong(AppleMusicBridge.testSongId) } }) { Text("Play test song") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { run { AppleMusicBridge.pause() } }) { Text("Pause") }
            Spacer(Modifier.width(16.dp))
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PlayerBar() {
    var playing by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().height(YoinTokens.Bar.HEIGHT.dp + 24.dp),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = YoinTokens.Bar.HORIZONTAL_MARGIN.dp + 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(YoinTokens.Shape.THUMB.dp))
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.width(220.dp)) {
                Text("Song title", style = MaterialTheme.typography.titleSmall)
                Text("Artist — Album", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(24.dp))
            ButtonGroup(overflowIndicator = {}) {
                customItem(
                    buttonGroupContent = {
                        IconButton(onClick = {}) { Icon(destinations[1].icon, contentDescription = "Previous") }
                    },
                    menuContent = {},
                )
                customItem(
                    buttonGroupContent = {
                        ToggleButton(checked = playing, onCheckedChange = { playing = it }) {
                            Text(if (playing) "Pause" else "Play")
                        }
                    },
                    menuContent = {},
                )
                customItem(
                    buttonGroupContent = {
                        FilledIconButton(onClick = {}, shape = CircleShape) { Icon(destinations[0].icon, contentDescription = "Next") }
                    },
                    menuContent = {},
                )
            }
            Spacer(Modifier.width(24.dp))
            LinearWavyProgressIndicator(progress = { 0.37f }, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(24.dp))
            Text("1:24 / 3:48", style = MaterialTheme.typography.labelMedium)
        }
    }
}
