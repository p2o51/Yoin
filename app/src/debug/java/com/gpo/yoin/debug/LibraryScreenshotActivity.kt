package com.gpo.yoin.debug

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.ui.blend.BlendCoverResolver
import com.gpo.yoin.ui.blend.BlendListContent
import com.gpo.yoin.ui.blend.BlendListUiState
import com.gpo.yoin.ui.library.LibraryBlendChip
import com.gpo.yoin.ui.library.LibraryBlendSlot
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.newname.LocalNewNameVariantOverride
import com.gpo.yoin.ui.newname.NewNameVariant
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.nowplaying.PickerLikedKind
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
import com.gpo.yoin.ui.nowplaying.PlaylistPickerRow
import com.gpo.yoin.ui.nowplaying.PlaylistPickerSheet
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
import com.gpo.yoin.ui.library.LibrarySort
import com.gpo.yoin.ui.library.LibrarySorter
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.library.libraryNameOrder
import com.gpo.yoin.ui.library.librarySortOptions
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinWindowInfo
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.util.Locale

/**
 * Debug-only launcher for visual QA of the Library page with fixed fake data.
 * Not exported in release. Pick the view via the "tab" string extra (All when
 * absent):
 *   adb shell am start -n com.gpo.yoin/com.gpo.yoin.debug.LibraryScreenshotActivity --es tab Albums
 * Chips, the ✕ and the sort menu work on the fake data (no network), so the
 * reorder springs can be watched.
 * YOI-146: New playlist (sheet A) adds a fake playlist here (no account is written). "blend" true adds the
 * Blend chip, on, with fake Blends whose New Blend adds one here too; "newname" (Dialog / Sheet / InPlace /
 * Page) fixes Blend's naming prototype. "picker" true opens a fake 加入播放列表 sheet over Library, whose New
 * playlist stages the new playlist with the song, as the real one does (closing it writes nothing):
 *   adb shell am start -n com.gpo.yoin/com.gpo.yoin.debug.LibraryScreenshotActivity --es tab Playlists --ez picker true
 */
class LibraryScreenshotActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableYoinEdgeToEdge()
        val tab = intent.getStringExtra("tab")
            ?.let { raw -> LibraryTab.entries.firstOrNull { it.name == raw } }
            ?: LibraryTab.All
        val initial = fakeState(tab)
        val newName = intent.getStringExtra("newname")
            ?.let { raw -> NewNameVariant.entries.firstOrNull { it.name == raw } }
        val withBlend = intent.getBooleanExtra("blend", false)
        val withPicker = intent.getBooleanExtra("picker", false)
        setContent {
            // 对齐生产环境：QA 台也提供窗口信息，Medium/Wide 分支才可验。
            val windowInfo = rememberYoinWindowInfo()
            var state by remember { mutableStateOf(initial.sorted()) }
            var blends by remember { mutableStateOf(fakeBlends()) }
            var blendOn by remember { mutableStateOf(withBlend) }
            var picker by remember { mutableStateOf(if (withPicker) fakePicker() else null) }
            val blendResolver = remember { BlendCoverResolver { _, ref, _ -> (ref as? CoverRef.Url)?.url } }
            val blendSlot = if (!withBlend) {
                null
            } else {
                LibraryBlendSlot(LibraryBlendChip(selected = blendOn, onSelectedChange = { blendOn = it })) { modifier ->
                    BlendListContent(
                        state = BlendListUiState.Ready(blends),
                        coverResolver = blendResolver,
                        nowMs = System.currentTimeMillis(),
                        onBlendClick = {},
                        onCreateBlend = { title -> blends = listOf(fakeBlend("new-${blends.size}", title, 0)) + blends },
                        onRenameBlend = { _, _ -> },
                        onDeleteBlend = { _, _ -> },
                        modifier = modifier,
                    )
                }
            }
            CompositionLocalProvider(
                LocalYoinWindowInfo provides windowInfo,
                LocalNewNameVariantOverride provides newName,
            ) {
                YoinTheme {
                    LibraryContent(
                        blend = blendSlot,
                        onCreatePlaylist = { name ->
                            val made = Playlist(
                                id = MediaId.subsonic("new-${state.playlists.orEmpty().size}"),
                                name = name,
                                owner = "51",
                                coverArt = null,
                                songCount = 0,
                                durationSec = 0,
                            )
                            state = state.copy(playlists = listOf(made) + state.playlists.orEmpty()).sorted()
                        },
                        uiState = state,
                        onTabSelected = { picked -> state = state.copy(selectedTab = picked) },
                        onSortSelected = { view, sort ->
                            state = state.copy(sorts = state.sorts + (view to sort)).sorted()
                        },
                        onSearchQueryChanged = {},
                        onClearSearch = {},
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        onRetry = {},
                        coverArtUrlBuilder = null
                    )
                    picker?.let { shown ->
                        fun edit(change: (PlaylistPickerUiState) -> PlaylistPickerUiState) {
                            picker = picker?.let(change)
                        }
                        PlaylistPickerSheet(
                            state = shown,
                            actions = PlaylistPickerActions(
                                onToggle = { key -> edit { it.copy(picks = it.picks.toggle(key)) } },
                                onToggleLiked = { edit { it.copy(picks = it.picks.toggleLiked()) } },
                                onNewPlaylist = { name -> edit { it.copy(picks = it.picks.stageCreate(name), query = "") } },
                                onUnstageNew = { name -> edit { it.copy(picks = it.picks.unstageCreate(name)) } },
                                onQuery = { query -> edit { it.copy(query = query) } },
                                onSort = { sort -> edit { it.copy(sort = sort) } },
                                onDismiss = { picker = null },
                            ),
                        )
                    }
                }
            }
        }
    }

    /** A song's 加入播放列表 over fake playlists (the real sheet; only its state is fake). */
    private fun fakePicker(): PlaylistPickerUiState {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val rows = listOf(
            PlaylistPickerRow("s:1", MediaId.subsonic("p1"), "Late drives", 27, null, now, 0, false),
            PlaylistPickerRow("s:2", MediaId.subsonic("p2"), "玉山公园", 6, null, now - day * 3, 1, false),
            PlaylistPickerRow("s:3", MediaId.subsonic("p3"), "Road Trip", 18, null, now - day * 9, 2, false),
            PlaylistPickerRow("s:4", MediaId.subsonic("p4"), "Rainy Sunday", 41, null, now - day * 40, 3, false),
        )
        return PlaylistPickerUiState(
            targets = listOf(MediaId.subsonic("t")),
            songTitle = "blade bird",
            songArtist = "Oklou",
            likedKind = PickerLikedKind.Favorites,
            rows = rows.associateBy { it.key },
            order = rows.map { it.key },
            list = PlaylistPickerUiState.ListState.Ready,
            picks = PlaylistPicks(holding = mapOf("s:2" to true), likedInitial = false),
            canCreate = true,
        )
    }

    /** The fake lists in each view's order, as the ViewModel would hand them over. */
    private fun LibraryUiState.Content.sorted(): LibraryUiState.Content {
        val sorter = LibrarySorter(libraryNameOrder())
        fun sortOf(view: LibraryTab) = sorts[view] ?: LibrarySort.Recents
        val artists = artists.orEmpty()
        val albums = albums.orEmpty()
        val playlists = playlists.orEmpty()
        return copy(
            artists = sorter.artists(artists, sortOf(LibraryTab.Artists)),
            albums = sorter.albums(albums, sortOf(LibraryTab.Albums)),
            playlists = sorter.playlists(playlists, sortOf(LibraryTab.Playlists)),
            allItems = sorter.all(artists, albums, playlists, sortOf(LibraryTab.All))
        )
    }

    private fun swatchCover(name: String, color: Int): CoverRef {
        val file = File(cacheDir, "lib_$name.png")
        if (!file.exists()) {
            val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawColor(color)
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            bitmap.recycle()
        }
        return CoverRef.Url(Uri.fromFile(file).toString())
    }

    private fun fakeState(tab: LibraryTab): LibraryUiState.Content {
        val palette = listOf(
            "green" to 0xFF639922.toInt(),
            "coral" to 0xFFD85A30.toInt(),
            "pink" to 0xFFD4537E.toInt(),
            "teal" to 0xFF1D9E75.toInt(),
            "blue" to 0xFF378ADD.toInt(),
            "violet" to 0xFF7F77DD.toInt(),
            "olive" to 0xFF7C9A1E.toInt(),
            "navy" to 0xFF185FA5.toInt(),
            "mint" to 0xFF3DAE77.toInt(),
        )
        fun cover(index: Int) = palette[index % palette.size].let { (n, c) -> swatchCover(n, c) }

        val albumNames = listOf(
            "Describe" to "Hannah Jadagu",
            "This Infinite" to "Vitesse X",
            "Freakout/Release" to "Hot Chip",
            "Para que salgamos" to "Rakky Ripper",
            "天国の部屋" to "坂口諒之介",
            "sense (is)" to "hemlocke springs",
            "Little House" to "Rachel Chinouriri",
            "AIと刹那のポリティクス" to "Mom",
            "Endless Summer" to "The Jungle Giants",
            // Wide 桌面网格(1280 一类窗 7 列)要铺满 3 行,补到 21 张;
            // 前 9 张保持原样,songs 的 albumNames[i % size] 映射不受影响
            // (i 最大 5,增列表长度不改前段取值)。
            "Salt & Citrus" to "Mira Fontaine",
            "夜光虫" to "青い雨",
            "Weekday Ghost" to "Palm Reader Club",
            "微熱都市" to "林曖曖",
            "Held Open" to "Marigold Tapes",
            "うたかたの夏" to "水星クラブ",
            "Bright Bikes" to "The Umbrella Steps",
            "半透明" to "konoha",
            "Fig Season" to "Josie Halpert",
            "Sea of Rooms" to "Cloud Bench",
            "灰と雪" to "月かげ",
            "Field Notes" to "Prairie FM",
        )
        val albums = albumNames.mapIndexed { i, (name, artist) ->
            Album(
                id = MediaId.subsonic("al$i"),
                name = name,
                artist = artist,
                artistId = null,
                coverArt = cover(i),
                songCount = 8 + i,
                durationSec = 2000 + i * 60,
                year = 2020 + (i % 6),
                genre = null,
                // Out of name order, so each sort visibly moves the covers.
                libraryAddedAt = libraryDate(month = 1 + (i * 5) % 12, day = 1 + (i * 7) % 28)
            )
        }
        val artists = listOf("Hannah Jadagu", "Vitesse X", "秦凡淇", "hemlocke springs").mapIndexed { i, name ->
            Artist(
                id = MediaId.subsonic("ar$i"),
                name = name,
                coverArt = cover(i + 2),
                albumCount = 2 + i,
            )
        }
        val songs = listOf(
            "Warning Sign" to "Hannah Jadagu",
            "跳不完的舞" to "秦凡淇",
            "Gimme Time" to "Hannah Jadagu",
            "Eraser" to "Vitesse X",
            "sense (is)" to "hemlocke springs",
            "Down Bad" to "Dounia",
        ).mapIndexed { i, (title, artist) ->
            Track(
                id = MediaId.subsonic("t$i"),
                title = title,
                artist = artist,
                artistId = null,
                album = albumNames[i % albumNames.size].first,
                albumId = null,
                coverArt = cover(i + 4),
                durationSec = 180 + i * 17,
                trackNumber = null,
                year = null,
                genre = null,
                userRating = null,
            )
        }
        val playlists = listOf(
            "Clock — late night drives" to "51",
            "My Angelist #101" to "HESSBEN",
            "305tilidie" to "Camila Cabello",
        ).mapIndexed { i, (name, owner) ->
            Playlist(
                id = MediaId.subsonic("pl$i"),
                name = name,
                owner = owner,
                coverArt = cover(i + 6),
                songCount = 12 + i * 5,
                durationSec = 3000,
            )
        }
        return LibraryUiState.Content(
            selectedTab = tab,
            artists = artists,
            albums = albums,
            songs = songs,
            playlists = playlists,
            favorites = Starred(
                tracks = songs.take(3),
                albums = albums.take(2),
                artists = artists.take(2),
            ),
            searchQuery = "",
            searchResults = null,
            isSearching = false,
            sortOptions = LibraryTab.entries
                .associateWith { view -> librarySortOptions(view, ServiceFeatureCatalog.subsonic) }
                .filterValues { it.isNotEmpty() },
            sorts = LibraryTab.entries
                .associateWith { LibrarySort.Recents }
                .filterKeys { it != LibraryTab.Songs && it != LibraryTab.Favorites }
        )
    }

    private fun fakeBlend(id: String, title: String, i: Int): BlendSummary = BlendSummary(
        id = id,
        title = title,
        blockCount = if (i == 0) 0 else 2 + i,
        trackCount = if (i == 0) 0 else 24 + i * 7,
        coverRefs = if (i == 0) {
            emptyList()
        } else {
            (0 until 4).map { k ->
                BlendCoverRef(MediaId.PROVIDER_SUBSONIC, null, swatchCover("blend$i$k", 0xFF378ADD.toInt() + k * 0x221100))
            }
        },
        providers = if (i == 0) emptySet() else setOf(MediaId.PROVIDER_SUBSONIC, MediaId.PROVIDER_APPLE_MUSIC),
        createdAt = 0L,
        updatedAt = 0L,
        lastRefreshedAt = 0L,
    )

    private fun fakeBlends(): List<BlendSummary> = listOf(
        fakeBlend("b1", "Late night mix", 1),
        fakeBlend("b2", "通勤", 2),
    )

    private fun libraryDate(month: Int, day: Int): String =
        String.format(Locale.ROOT, "2026-%02d-%02dT00:00:00Z", month, day)
}
