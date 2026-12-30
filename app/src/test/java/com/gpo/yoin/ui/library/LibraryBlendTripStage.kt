package com.gpo.yoin.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.library.LibrarySnapshotStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.ServiceFeatures
import com.gpo.yoin.ui.navigation.DetailNav3Transitions
import com.gpo.yoin.ui.navigation.YoinRoute
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Library in the window's page stack as YoinNavHost holds it, with a Blend that opens over it on a phone (YOI-234): the
 * shell leaves the screen then and is made again on Back, with everything it starts on being made. The account in use
 * was picked since the app started, as [revision] tells every new shell. "first" is an Apple Music account, "second"
 * a Subsonic one.
 */
internal class LibraryBlendTripStage(
    private val scope: CoroutineScope,
    private val folder: File,
    private val cover: (String) -> String? = { null },
    private val blends: List<BlendSummary>? = null,
) {
    val account = MutableStateFlow<String?>("first")
    private val revision = MutableStateFlow(1L)
    val stack = mutableStateListOf<NavKey>(YoinRoute.Shell)

    /** Off: the service has yet to answer whatever is asked from now on. */
    var answering = true
    var reads = 0
        private set
    var viewModelsMade = 0
        private set
    lateinit var library: LibraryViewModel
        private set

    private val snapshots = LibrarySnapshotStore(directory = { folder }, scope = scope, ioDispatcher = Dispatchers.Main)

    fun openBlend() {
        stack.add(YoinRoute.Blend("mix"))
    }

    fun back() {
        stack.removeAt(stack.lastIndex)
    }

    fun switchTo(profileId: String) {
        account.value = profileId
        revision.value += 1
    }

    @Composable
    fun Content() {
        NavDisplay(
            backStack = stack,
            modifier = Modifier.fillMaxSize(),
            onBack = ::back,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            transitionSpec = { DetailNav3Transitions.stackPush(initialState, targetState, false) },
            popTransitionSpec = { DetailNav3Transitions.stackPop(initialState, targetState, false) },
        ) { route ->
            NavEntry(route) { if (route == YoinRoute.Shell) Shell() else Blend() }
        }
    }

    @Composable
    private fun Shell() {
        val viewModel: LibraryViewModel = viewModel(factory = viewModelFactory { initializer { newViewModel() } })
        library = viewModel
        // As YoinNavHost's shell does.
        val current by revision.collectAsState()
        LaunchedEffect(current) { viewModel.onConfigurationChanged(current) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            LibraryScreen(
                viewModel = viewModel,
                onNavigateToSettings = {},
                onArtistClick = {},
                onAlbumClick = {},
                onPlaylistClick = {},
                onSongClick = {},
            )
        }
    }

    /** Stands in for the Blend's page. */
    @Composable
    private fun Blend() {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) {
            Text(BLEND_PAGE, color = MaterialTheme.colorScheme.onSurface)
        }
    }

    private fun newViewModel(): LibraryViewModel {
        viewModelsMade += 1
        return LibraryViewModel(
            repository = repository(),
            sortDispatcher = Dispatchers.Main,
            nameOrder = { String.CASE_INSENSITIVE_ORDER },
            scrollIndex = { JvmLibraryScrollIndex },
            blends = flowOf(blends),
            configurationRevision = revision,
            snapshots = snapshots,
        )
    }

    private fun provider(profileId: String?) =
        if (profileId == "second") MediaId.PROVIDER_SUBSONIC else MediaId.PROVIDER_APPLE_MUSIC

    private fun features(profileId: String?): ServiceFeatures = ServiceFeatureCatalog.forProvider(provider(profileId))

    private suspend fun <T> answer(what: () -> T): T {
        reads += 1
        if (!answering) awaitCancellation()
        return what()
    }

    private fun repository(): YoinRepository = mockk<YoinRepository>(relaxed = true).also { repository ->
        every { repository.currentProfileId() } answers { account.value }
        every { repository.currentProfileIdFlow } returns account
        every { repository.currentProviderId() } answers { provider(account.value) }
        every { repository.activeProviderId } returns account.map(::provider)
        every { repository.currentCapabilities() } answers { features(account.value).capabilities }
        every { repository.capabilities } returns account.map { features(it).capabilities }
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns flowOf(emptyMap())
        every { repository.libraryRevision } returns flowOf(0L)
        every { repository.libraryAlbumsRevision } returns flowOf(0L)
        every { repository.spotifyLibrarySynced } returns flowOf(0L)
        every { repository.resolveCoverUrl(any(), any()) } answers { (firstArg<CoverRef?>() as? CoverRef.Url)?.url }
        coEvery { repository.getArtists() } coAnswers {
            answer { listOf(ArtistIndex("*", listOf(artist(if (account.value == "second") "Alice Coltrane" else "Nina Simone")))) }
        }
        coEvery { repository.getAlbumList(any(), any(), any()) } coAnswers {
            val size = secondArg<Int>()
            val offset = thirdArg<Int>()
            answer { albums().drop(offset).take(size) }
        }
        coEvery { repository.getPlaylists() } coAnswers { answer { emptyList() } }
    }

    private fun albums(): List<Album> {
        val name = if (account.value == "second") "Second" else "Album"
        return List(ALBUMS) { album("$name %03d".format(it)) }
    }

    private fun id(name: String) = MediaId(provider(account.value), name)

    private fun artist(name: String) = Artist(id(name), name, null, null)

    private fun album(name: String) = Album(
        id = id(name),
        name = name,
        artist = "Nina Simone",
        artistId = null,
        coverArt = cover(name)?.let(CoverRef::Url),
        songCount = null,
        durationSec = null,
        year = null,
        genre = null,
    )

    companion object {
        const val ALBUMS = 90
        const val BLEND_PAGE = "The Blend"
    }
}
