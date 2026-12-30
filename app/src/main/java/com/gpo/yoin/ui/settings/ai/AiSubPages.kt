package com.gpo.yoin.ui.settings.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.SongListItem
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.text
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.SettingsSegments
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme

/** The tier page (from ⓘ): the tiers of the chosen service side by side, and what they cost. */
@Composable
internal fun AiTiersPageContent() {
    val app = LocalContext.current.applicationContext as YoinApplication
    val viewModel: AiSettingsViewModel = viewModel(factory = AiSettingsViewModel.Factory(app.container))
    val prefs by viewModel.state.collectAsState()
    val provider = prefs.prefs.provider.takeIf { it.tiers.isNotEmpty() } ?: AiProvider.Gemini
    val current = prefs.prefs.copy(provider = provider).activeTier

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(R.string.ai_tiers_title, providerName(provider)),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.seamFade(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            provider.tiers.forEach { tier ->
                TierFacts(provider, tier, chosen = tier == current, modifier = Modifier.weight(1f))
            }
        }
        Text(
            stringResource(
                when (provider) {
                    AiProvider.DeepSeek -> R.string.ai_note_deepseek
                    AiProvider.Qwen -> R.string.ai_note_qwen
                    else -> R.string.ai_note_gemini
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.seamFade(),
        )
        Text(
            stringResource(R.string.ai_tiers_source),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.seamFade(),
        )
    }
}

@Composable
private fun TierFacts(provider: AiProvider, tier: AiTier, chosen: Boolean, modifier: Modifier = Modifier) {
    val point = AiTierBenchmark.point(provider, tier)
    val model = AiSettings(
        com.gpo.yoin.data.remote.ai.AiProviderPrefs(provider = provider, tier = tier),
        geminiKey = "",
    ).modelId
    val search = stringResource(
        when (provider) {
            AiProvider.Gemini -> R.string.ai_search_google
            AiProvider.Qwen -> R.string.ai_search_qwen
            else -> if (tier == AiTier.Best) R.string.ai_search_deepseek_twice else R.string.ai_search_deepseek_once
        },
    )
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(if (chosen) 28.dp else 20.dp),
        color = if (chosen) scheme.primaryContainer else scheme.surfaceBright,
        contentColor = if (chosen) scheme.onPrimaryContainer else scheme.onSurface,
        modifier = modifier.seamDissolve(),
    ) {
        // The row labels read in the card's own on-colour: on the chosen card's primaryContainer,
        // onSurfaceVariant (meant for surfaces) all but disappears.
        val labelColor = if (chosen) scheme.onPrimaryContainer else scheme.onSurfaceVariant
        Column(modifier = Modifier.padding(16.dp).seamFade(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tierName(tier), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Fact(labelColor, stringResource(R.string.ai_row_model), model)
            Fact(labelColor, stringResource(R.string.ai_row_search), search)
            // An estimate is marked as the estimated cost always was: 「（估）」 after the number.
            val estimated = point?.estimated == true
            Fact(
                labelColor,
                stringResource(R.string.ai_row_speed),
                point?.seconds?.let {
                    stringResource(if (estimated) R.string.ai_seconds_estimated else R.string.ai_seconds, trimNumber(it))
                } ?: "—",
            )
            Fact(
                labelColor,
                stringResource(R.string.ai_row_accuracy),
                point?.accuracy?.let {
                    if (estimated) stringResource(R.string.ai_accuracy_estimated, trimNumber(it)) else "${trimNumber(it)}%"
                } ?: "—",
            )
            Fact(
                labelColor,
                stringResource(R.string.ai_row_cost),
                point?.costPer1000?.let {
                    if (estimated || point.costEstimated) {
                        stringResource(R.string.ai_cost_estimated, trimNumber(it))
                    } else {
                        stringResource(R.string.ai_cost, trimNumber(it))
                    }
                } ?: "—",
            )
        }
    }
}

@Composable
private fun Fact(labelColor: Color, label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = labelColor)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * 「拿一首歌试试」: write About for one song with the settings as they are, nothing saved. The
 * song is one of the active account's last [RECENT_TEST_SONGS] played (owner 2026-11-14): tap one.
 */
@Composable
internal fun AiTryPageContent() {
    val app = LocalContext.current.applicationContext as YoinApplication
    val viewModel: AiSettingsViewModel = viewModel(factory = AiSettingsViewModel.Factory(app.container))
    val run by viewModel.test.collectAsState()
    val songs by viewModel.recentSongs.collectAsState()
    AiTryPageBody(songs = songs, run = run, onPick = viewModel::runTest)
}

/**
 * The test page over plain state: [songs] null while the history is read, empty with none. While
 * a run goes, its row shows progress and no row starts another.
 */
@Composable
internal fun AiTryPageBody(
    songs: List<RecentTestSong>?,
    run: TestRun,
    onPick: (TestSong) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val running = (run as? TestRun.Running)?.song

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when {
            songs == null -> Unit
            songs.isEmpty() -> Text(
                stringResource(R.string.ai_try_no_history),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp).seamFade(),
            )
            else -> SettingsSegments {
                songs.forEach { recent ->
                    item(key = recent.key) {
                        SongListItem(
                            title = recent.song.title,
                            artist = recent.song.artist,
                            album = "",
                            durationSeconds = null,
                            coverArtUrl = recent.coverUrl,
                            onClick = {
                                if (running == null) {
                                    haptics.performClick()
                                    onPick(recent.song)
                                }
                            },
                            extractBackdropColors = false,
                            trailingContent = {
                                AnimatedVisibility(
                                    visible = running == recent.song,
                                    enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                                        YoinMotion.scaleIn(YoinMotionRole.Standard, initialScale = 0.6f),
                                    exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard) +
                                        YoinMotion.scaleOut(YoinMotionRole.Standard, targetScale = 0.6f),
                                ) {
                                    Box(Modifier.size(32.dp)) { YoinLoadingIndicator() }
                                }
                            },
                        )
                    }
                }
            }
        }
        // The answer and a failure take each other's place: they cross-fade and the page takes
        // its new height on the spatial spring. Waiting shows on the song's row.
        val sizeSpring = YoinMotion.spatialSpring<IntSize>()
        AnimatedContent(
            targetState = run,
            transitionSpec = {
                val fade = YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                fade.using(SizeTransform { _, _ -> sizeSpring })
            },
            contentKey = { it::class },
            label = "aiTryRun",
            modifier = Modifier.fillMaxWidth(),
        ) { r ->
            when (r) {
                TestRun.Idle -> Unit
                is TestRun.Running -> Text(
                    stringResource(R.string.ai_try_running),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp).seamFade(),
                )
                is TestRun.Failed -> Text(
                    when {
                        r.chatGpt != null -> r.chatGpt.text().asString()
                        r.message == null -> stringResource(R.string.ai_try_no_key)
                        else -> stringResource(R.string.ai_try_error, r.message)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp).seamFade(),
                )
                is TestRun.Done -> TestResult(r)
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AiTryPageBodyPreview() {
    YoinTheme {
        val songs = listOf(
            RecentTestSong("1", TestSong("Lemon", "Kenshi Yonezu", "STRAY SHEEP"), null),
            RecentTestSong("2", TestSong("Plastic Love", "Mariya Takeuchi", "Variety"), null),
            RecentTestSong("3", TestSong("Hype Boy", "NewJeans", "New Jeans"), null),
        )
        AiTryPageBody(
            songs = songs,
            run = TestRun.Running(songs[1].song),
            onPick = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AiTryPageBodyEmptyPreview() {
    YoinTheme {
        AiTryPageBody(songs = emptyList(), run = TestRun.Idle, onPick = {}, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun TestResult(run: TestRun.Done) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.seamFade()) {
            Text(
                run.model,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.ai_seconds, "%.1f".format(java.util.Locale.ROOT, run.millis / 1000f)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            when (run.search) {
                AiSettings.SearchKind.BuiltIn -> stringResource(R.string.ai_try_builtin)
                AiSettings.SearchKind.None -> stringResource(R.string.ai_search_none)
                AiSettings.SearchKind.External ->
                    stringResource(R.string.ai_try_queries, run.queries.joinToString(" / ")) + "\n" +
                        stringResource(R.string.ai_try_pages, run.pages)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.seamFade(),
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceBright,
            modifier = Modifier.fillMaxWidth().seamDissolve(),
        ) {
            Column(modifier = Modifier.padding(16.dp).seamFade(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SongAboutEntry.CANONICAL_ORDER.forEach { key ->
                    val value = run.fields[key]
                    Column(modifier = Modifier.widthIn(max = 640.dp)) {
                        Text(
                            stringResource(fieldLabel(key)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            value ?: "—",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (value == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

private fun fieldLabel(key: String): Int = when (key) {
    SongAboutEntry.CANON_CREATION_TIME -> R.string.np_about_creation_time
    SongAboutEntry.CANON_CREATION_LOCATION -> R.string.np_about_creation_location
    SongAboutEntry.CANON_LYRICIST -> R.string.np_about_lyricist
    SongAboutEntry.CANON_COMPOSER -> R.string.np_about_composer
    SongAboutEntry.CANON_PRODUCER -> R.string.np_about_producer
    else -> R.string.np_about_review
}
