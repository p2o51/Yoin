package com.gpo.yoin.ui.echoes

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.echoes.EchoesWork
import com.gpo.yoin.shared.echoes.EchoesDay
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.withIndex

/** Home's 回响 for one day: the worded cards, each card's cover URL, and the account in use (what opens). */
@Immutable
data class HomeEchoes(
    val copy: EchoesCopy,
    val coverUrls: Map<String, String>,
    val activeProfileId: String?,
)

/**
 * Home's 回响 / Echoes section (docs/design.md › 回响): today's echoes — the kept snapshot first (precomputed at
 * midnight, so a cold start shows them at once), then read again when what they come from changes, when the
 * account changes, and at midnight. Only read while Home collects it — and Home only does while the section
 * is on.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class EchoesViewModel internal constructor(
    changes: Flow<Long>,
    private val activeProfileId: StateFlow<String?>,
    private val keptSnapshot: suspend () -> EchoesDay?,
    private val refreshSnapshot: suspend () -> EchoesDay,
    private val presentDay: suspend (EchoesDay, String?) -> HomeEchoes,
    private val now: () -> ZonedDateTime = ZonedDateTime::now,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    internal constructor(
        container: AppContainer,
        resources: android.content.res.Resources,
    ) : this(
        changes = container.echoesRepository.changes(),
        activeProfileId = container.profileManager.activeProfileId,
        keptSnapshot = { container.echoesSnapshots.kept() },
        refreshSnapshot = { container.echoesSnapshots.refresh() },
        presentDay = { day, active -> presentWithContainer(day, container, resources, active) },
    )

    private val days: Flow<LocalDate> = flow {
        while (true) {
            val current = now()
            emit(current.toLocalDate())
            delay(EchoesWork.untilNextDay(current).toMillis())
        }
    }

    val state: StateFlow<HomeEchoes?> = combine(
        days,
        changes.debounce(CHANGE_DEBOUNCE_MS),
        activeProfileId,
    ) { day, stamp, active -> Triple(day, stamp, active) }
        .distinctUntilChanged()
        .withIndex()
        .transformLatest { (i, _) ->
            // A cold start shows the kept day at once when it is today's, then reads it again behind it.
            if (i == 0) keptSnapshot()?.let { emit(presentDay(it, activeProfileId.value)) }
            emit(presentDay(refreshSnapshot(), activeProfileId.value))
        }
        .flowOn(ioDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    class Factory(private val container: AppContainer, private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            EchoesViewModel(container, context.applicationContext.resources) as T
    }

    private companion object {
        const val CHANGE_DEBOUNCE_MS = 1_000L
        const val COVER_PX = 300

        suspend fun presentWithContainer(
            day: EchoesDay,
            container: AppContainer,
            resources: android.content.res.Resources,
            activeProfileId: String?,
        ): HomeEchoes {
            val copy = EchoesCopy.of(day, resources)
            val covers = EchoesCoverUrls(container)
            val urls = copy.all.mapNotNull { card ->
                covers.of(card.albumKey, card.coverKey, COVER_PX)?.let { card.key to it }
            }.toMap()
            return HomeEchoes(copy, urls, activeProfileId)
        }
    }
}
