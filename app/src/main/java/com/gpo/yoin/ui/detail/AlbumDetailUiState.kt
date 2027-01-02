package com.gpo.yoin.ui.detail

import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.repository.AlbumSavedState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.data.model.ReleaseType

sealed interface AlbumDetailUiState {
    data object Loading : AlbumDetailUiState

    data class Content(
        val albumId: String,
        val albumName: String,
        /**
         * The release's version as the server names it ("全景声"): the header
         * shows it as a tag after [albumName] without the " (全景声)" the server
         * appended; everywhere else [albumName] stays whole. Null when none.
         */
        val albumVersion: String? = null,
        /** The service marks the release explicit: the header wears the "E" badge after its title. */
        val albumExplicit: Boolean = false,
        /** What kind of release this is, as the service says; the header names it (Album when unknown). */
        val releaseType: ReleaseType? = null,
        val artistName: String,
        /** The first of [artistLinks]: the bar's Go to artist. */
        val artistId: String?,
        /**
         * The artist pages the header's artist name opens ([com.gpo.yoin.data.model.albumArtistLinks]):
         * one opens at a tap, several offer a choice. Empty: the name is plain text.
         */
        val artistLinks: List<AlbumArtistLink> = emptyList(),
        val coverArtId: String?,
        val coverArtUrl: String?,
        val year: Int?,
        val songCount: Int?,
        val totalDuration: Int?,
        val songs: List<AlbumSong>,
        /**
         * Yoin 本地的专辑评分 0.0–10.0（整数步进，slider 步长 = 1）。
         * null 表示用户还没手动评过这张专辑 —— UI 区分「未评」「评了 0 分」。
         * 优先级：用户手动评分 > 单曲均分 > N/A（见 [AlbumDetailUiState.Content.albumScore]）。
         */
        val userRating: Float? = null,
        /**
         * 已评分单曲的均分（0–10），仅当用户没有手动给专辑评分、但给至少一首
         * 单曲评过分时用于「Avg.」Bun 显示。null = 没有任何单曲被评分。
         */
        val averageTrackRating: Float? = null,
        /** 被用户评过分的单曲数量，用于「Based on X/N」副标。 */
        val ratedTrackCount: Int = 0,
        /** 评过分的单曲 id（[AlbumSong.id]）：徽记按曲目顺序刻哪几圈。 */
        val ratedSongIds: Set<String> = emptySet(),
        /**
         * 专辑级「上次播放」时间戳（epoch millis）。没有持久化字段，由
         * play_history 聚合（各单曲最近一次播放取 MAX）。null = 无记录。
         */
        val lastPlayedAt: Long? = null,
        /** 用户自写长评（= 专辑 Comment）；推 NeoDB Review.body 用的就是这个字段。 */
        val userReview: String = "",
        /** When [userReview] was written (album_ratings.reviewUpdatedAt); null when unknown or none. */
        val userReviewAt: Long? = null,
        /** review 脏位：编辑后 vs Room 持久化的内容不一致。 */
        val reviewHasUnsavedEdits: Boolean = false,
        /**
         * The ▾ menu's library row. Null — no row — where the service can't
         * save an album (Capability.ALBUM_SAVE), and while it isn't known yet
         * whether this one is saved.
         */
        val libraryRow: AlbumLibraryRow? = null,
        /** Whether the album is a favorite; null where albums can't be one (Capability.ALBUM_FAVORITE). */
        val albumFavorite: Boolean? = null,
        /**
         * The release date as precisely as the service gives it: the header's
         * "22.6.12" in place of [year], the date under the last track, and the
         * scrapbook receipt's Released line. Null when unknown ([year] still
         * shows in the header when only it is known).
         */
        val releaseDate: ReleaseDate? = null,
        /** The service's own record label(s): the scrapbook's credits line shows them with no AI. */
        val recordLabels: List<String> = emptyList(),
        /** The service's first-release date, apart from [releaseDate] (OpenSubsonic): a reissue's 首版. */
        val originalReleaseDate: ReleaseDate? = null,
        /** The service's own album notes (Apple Music): the About paragraph, before any AI. */
        val editorialNotes: String? = null,
    ) : AlbumDetailUiState {
        /**
         * 「Based on X/N」的分母 N。用实际加载到的 songs.size，而不是 provider
         * 报的 songCount —— 分子 ratedTrackCount 是在已加载曲目上数的，若 provider
         * 的 songCount 比实际加载多（分页/区域限制），N 会比分子的全集还大、显示
         * 误导。songs 为空时才回退 songCount。
         */
        val trackTotal: Int get() = if (songs.isNotEmpty()) songs.size else (songCount ?: 0)
    }

    data class Error(val message: UiText, val diagnostics: String? = null) : AlbumDetailUiState
}

/** What the album page's library row says, and does when tapped. */
enum class AlbumLibraryRow {
    /** Not in the library, or not all of it: a tap saves it. */
    Save,

    /** On its way in; the row only says so. */
    Saving,

    /** In the library of a service that takes albums out again: a tap removes it. */
    Remove,

    /** In the library of one that doesn't (Apple Music): the row only says so, as a song's check does there. */
    InLibrary;

    val acts: Boolean get() = this == Save || this == Remove
}

/** The row for [state]; [removable]: the service has Capability.ALBUM_REMOVE. */
internal fun albumLibraryRow(state: AlbumSavedState, removable: Boolean): AlbumLibraryRow? = when (state) {
    AlbumSavedState.NotSaved -> AlbumLibraryRow.Save
    AlbumSavedState.Saving -> AlbumLibraryRow.Saving
    AlbumSavedState.Saved -> if (removable) AlbumLibraryRow.Remove else AlbumLibraryRow.InLibrary
    AlbumSavedState.Unsupported, AlbumSavedState.Unknown -> null
}

/** Bun 评分卡要显示的三态。 */
enum class AlbumScoreKind { UserRating, Average, None }

/** Queue actions have no destination when the album contains no playable row. */
internal fun AlbumDetailUiState.Content.hasQueueableSongs(): Boolean = songs.any { !it.isUnavailable }

/** One artist page the album header's artist name opens: its [name] in the chooser and its `provider:rawId`. */
data class AlbumArtistLink(val name: String, val id: String)

data class AlbumScore(
    val kind: AlbumScoreKind,
    /** 0–10，仅在 [kind] != None 时有意义。 */
    val value: Float,
)

/**
 * 决定「Avg.」Bun 显示什么（产品规则）：
 *  1. 用户手动给专辑评了分 → 永远显示手动分，且不显示「Based on …」。
 *  2. 没手动评、但评过任意单曲 → 显示单曲均分 + 「Based on X/N」。
 *  3. 一首都没评 → N/A。
 */
fun AlbumDetailUiState.Content.albumScore(): AlbumScore = when {
    userRating != null && userRating > 0f -> AlbumScore(AlbumScoreKind.UserRating, userRating)
    averageTrackRating != null && ratedTrackCount > 0 ->
        AlbumScore(AlbumScoreKind.Average, averageTrackRating)
    else -> AlbumScore(AlbumScoreKind.None, 0f)
}

data class AlbumSong(
    val id: String,
    val title: String,
    val artist: String,
    val trackNumber: Int?,
    val duration: Int?,
    val isStarred: Boolean,
    /** 1-based disc of a multi-disc album; null when the service doesn't say. */
    val discNumber: Int? = null,
    /** The service marks the song explicit: the row wears the "E" badge after its title. */
    val isExplicit: Boolean = false,
    /**
     * 单曲主唱与专辑歌手不一致时的 feat. 名字（取单曲主唱）；一致或缺失为 null。
     * 注意 Spotify 多歌手在 mapper 处已被收敛成首位主唱，这里只是个粗略信号。
     */
    val featArtist: String? = null,
    /** Apple Music：是否已在用户资料库（与喜爱心形无关）。 */
    val libraryMembership: LibraryMembership = LibraryMembership.Unknown,
    val libraryActionInFlight: Boolean = false,
    /** Yoin 放不了（Apple 资料库里没有目录对应的导入曲目）：行变灰并可展开原因。 */
    val isUnavailable: Boolean = false,
    /** 放不了的原因是目录歌曲本身未开放播放（还没发行、已下架或本区不放），不是导入曲目。 */
    val isNotStreamed: Boolean = false,
    /**
     * [isStarred] 静默翻转的次数：Spotify 晚到的确认，以及页面打开那次查询回来之前（之后则是这一行的第一份状态），
     * 第一次纠正了专辑自带旧值的非用户状态。这些变化静默淡入淡出，不跳；点击、回退、之后的同步照常跳（FavoriteGlyph）。
     */
    val favoriteQuietFlips: Int = 0,
)
