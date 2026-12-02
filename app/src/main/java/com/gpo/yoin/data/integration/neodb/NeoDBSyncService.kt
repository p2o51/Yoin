package com.gpo.yoin.data.integration.neodb

import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.AlbumRatingDao
import com.gpo.yoin.data.local.ExternalMapping
import com.gpo.yoin.data.local.ExternalMappingDao
import com.gpo.yoin.data.local.NeoDBConfigDao
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.util.runSuspendCatching
import kotlin.math.roundToInt

/**
 * 在 Yoin `album_ratings` 表和 NeoDB `Mark` + `Review` 之间做双向同步。
 *
 * 设计要点：
 *  - rating: Yoin 浮点 0–10 对齐 NeoDB `rating_grade` 整数 0–10，推送前
 *    `roundToInt()`；回拉不覆写本地小数精度（本地有小数就保留）。
 *  - review: 用户自写 `album_ratings.review` 是 Yoin 唯一的一段文字，推送时
 *    按长短归位（owner R2，2026-10-06）：[NeoDbShortCommentMax] 字以内 →
 *    Mark 的短评 `comment_text`，并删掉远端 Review；更长 → `Review.body`，
 *    并清空短评；清空文字 → 两边都清。拉取时 Review 优先，没有 Review 才
 *    取短评。song_notes 仅用于 AlbumDetail 展示，不推 NeoDB。
 *  - 格式和提及（notes revamp, owner 2026-11-22）：长评（Review.body，Markdown）
 *    推 [neoDbReviewText]——提及 `[@名字](yoin:…)` 变成纯文字的名字，其余轻量
 *    Markdown 原样；短评（comment_text 不渲染 Markdown）推 [neoDbShortCommentText]
 *    ——纯文字，不带任何标记。长短按纯文字的字数算。拉回来时远端若正是本地那段
 *    投影（长评比 Markdown 投影、短评比纯文字），保留本地原文
 *    （[neoDbHoldsLocalReview]），一次 pull 不会冲掉提及和格式。
 *  - Mark 覆写雷：POST `/api/me/shelf/item/{uuid}` 会整体覆写 —— 先 GET
 *    合并 tags + comment_text + visibility 再 POST，避免把其它客户端
 *    写的字段清掉。
 *  - 映射缓存：Yoin `albumId` ↔ NeoDB item uuid 存 `external_mappings`。
 *    没命中时走 [NeoDBApi.searchAlbum] 按 "name artist" 查。
 *  - **Token 存储**：NeoDB access token 放 [NeoDbTokenStore]（加密落在
 *    `noBackupFilesDir`），不进 Room —— Room 走云备份，token 不应跟着走。
 *
 * 所有方法在未登录时直接返回 [Result.success] / no-op，让调用方不用分叉
 * 逻辑；UI 层需要时再读 [isConfigured] 判能不能触发同步。
 */
class NeoDBSyncService internal constructor(
    private val api: NeoDBApi,
    private val configDao: NeoDBConfigDao,
    private val tokenStore: NeoDbTokenStore,
    private val mappingDao: ExternalMappingDao,
    private val albumRatingDao: AlbumRatingDao,
) {

    private data class Session(val instance: String, val token: String)

    /**
     * 拿当前可用的 (instance, token)。两者任一缺失直接返回 null；调用方
     * 靠这个 null 短路到「未登录」分支。
     */
    private suspend fun currentSession(): Session? {
        val instance = configDao.get()?.instance?.takeUnless(String::isBlank)
            ?: return null
        val token = tokenStore.readToken()?.takeUnless(String::isBlank) ?: return null
        return Session(instance = instance, token = token)
    }

    suspend fun isConfigured(): Boolean = currentSession() != null

    /**
     * 把本地 [AlbumRating] 的 rating + review 推到 NeoDB。
     *
     * 流程（终局 v2）：
     *  1. GET `/api/me/shelf/item/{uuid}` 拿当前 tags / comment_text /
     *     shelf_type / visibility。
     *  2. 本地 rating 覆写 `rating_grade`；其它字段保留。POST 回去。
     *  3. review 有变化时：
     *     - 本地 reviewUuid 为空 → POST 创建新 Review，回写 uuid。
     *     - 已有 uuid → PUT 覆写 body。
     *     - 本地 review 清空 → DELETE。**失败不会清本地脏位 / uuid**，
     *       让用户下次能重试；只有确认远端删除成功（或 NeoDB 回 404 ==
     *       已经不在了）才 treat 成功。
     *
     * **多对一复用**：`external_mappings` 表允许多条 Yoin 实体指向同一
     * `externalId`，所以同一张专辑的 Subsonic 版和 Spotify 版 push 时
     * uuid 是同一个，NeoDB 侧 Mark/Review 只会被覆写一次（POST 幂等）。
     */
    suspend fun pushAlbum(profileId: String, album: Album): Result<Unit> = runSuspendCatching {
        val session = currentSession() ?: error("NeoDB 未配置")

        val local = albumRatingDao.get(album.id.rawId, album.id.provider, profileId)
            ?: return@runSuspendCatching
        if (!local.ratingNeedsSync && !local.reviewNeedsSync) return@runSuspendCatching

        val itemUuid = resolveAlbumUuid(album, session)
            ?: error("无法在 NeoDB 上找到对应专辑")

        // What NeoDB gets: a long review's body keeps its Markdown with mentions as names; a short
        // comment (no Markdown rendering there) gets the plain words.
        val text = neoDbReviewText(local.review)
        val shortText = neoDbShortCommentText(local.review)
        val short = text.isNotBlank() && isNeoDbShortComment(shortText)
        // The mark carries the rating and, for a short text, the text itself:
        // rewrite it when either changed (review-only edits included — a long
        // text clears the short comment it replaces).
        if (local.ratingNeedsSync || local.reviewNeedsSync) {
            val existing = api.getShelfItem(session.instance, session.token, itemUuid)
            val body = ShelfMarkRequest(
                shelfType = existing?.shelfType ?: "complete",
                visibility = existing?.visibility ?: 0,
                ratingGrade = if (local.ratingNeedsSync || existing?.ratingGrade == null) {
                    local.rating.roundToInt().coerceIn(0, 10)
                } else {
                    existing.ratingGrade
                },
                commentText = when {
                    !local.reviewNeedsSync -> existing?.commentText
                    short -> shortText
                    // Long or cleared: the short comment goes (the API clears an
                    // absent comment_text; send "" to say so on purpose).
                    else -> ""
                },
                tags = existing?.tags ?: emptyList(),
            )
            api.postShelfMark(session.instance, session.token, itemUuid, body)
        }

        if (local.reviewNeedsSync) {
            val existingUuid = local.neoDbReviewUuid
            val newUuid = when {
                text.isBlank() || short -> {
                    // Delete path（文字清空，或改成了短评）：**不再把失败吞掉**。
                    // 删除按 item uuid 走，且不拿本地 review uuid 当触发条件 ——
                    // 现行 API 的 review 没有 uuid 概念（POST 响应是 Result
                    // 消息壳），本地 uuid 永远是空的，靠它判断会漏删远端孤儿。
                    //  - 204 / 200 / 404 都视为已不在 → 清脏位。
                    //  - 其它失败（401 / 5xx / 网络）抛给外层 runSuspendCatching，
                    //    Room 的 upsert 不会执行 → 本地保持脏位，下次重试。
                    try {
                        api.deleteReview(session.instance, session.token, itemUuid)
                    } catch (error: NeoDBException) {
                        if (error.code != 404) throw error
                    }
                    null
                }
                else -> {
                    // POST /api/me/review/item/{uuid} 是 upsert —— 新建与
                    // 覆写同一条路，不再需要 create/update 分叉。
                    api.postReview(
                        session.instance,
                        session.token,
                        itemUuid,
                        ReviewRequest(
                            visibility = 0,
                            title = album.name,
                            body = text,
                        ),
                    ).uuid ?: existingUuid
                }
            }

            albumRatingDao.markReviewPushed(
                albumId = album.id.rawId,
                provider = album.id.provider,
                profileId = profileId,
                sentReview = local.review,
                reviewUuid = newUuid,
                now = System.currentTimeMillis(),
            )
        }
        // Flags only, and only for what is still what was sent: the album page and the Memories diary both push,
        // and an edit made during the network calls must not be overwritten by this snapshot or lose its flag.
        if (local.ratingNeedsSync) {
            albumRatingDao.markRatingPushed(
                albumId = album.id.rawId,
                provider = album.id.provider,
                profileId = profileId,
                sentRating = local.rating,
                now = System.currentTimeMillis(),
            )
        }
    }

    /**
     * 把 NeoDB 侧的 Mark + Review 拉到本地。
     *
     * Review merge：
     *  - 本地有 `reviewNeedsSync = true` → 跳过远端值，保护飞行模式草稿。
     *  - 其余一律 [NeoDBApi.getMyReviewForItem] 按 item uuid 拉（现行 API
     *    是 item 中心，本地有没有 review uuid 都是同一条查询）——「远端
     *    先写、本地从没推过」的孤儿 review 冷启动场景天然覆盖，找到就
     *    回写本地 uuid + body，让后续双向同步能接上。
     */
    suspend fun pullAlbum(profileId: String, album: Album): Result<AlbumRating?> = runSuspendCatching {
        val session = currentSession() ?: error("NeoDB 未配置")

        val itemUuid = resolveAlbumUuid(album, session) ?: return@runSuspendCatching null
        val remote = api.getShelfItem(session.instance, session.token, itemUuid)
        // remote 为 null（NeoDB 上这张专辑还没 shelf 记录）时，仍可能有
        // 孤儿 Review —— 继续尝试拉 review。
        val existing = albumRatingDao.get(album.id.rawId, album.id.provider, profileId)

        val mergedRating = when {
            existing?.ratingNeedsSync == true -> existing.rating
            remote?.ratingGrade != null -> remote.ratingGrade.toFloat()
            else -> existing?.rating ?: 0f
        }

        val reviewLookup = resolveReviewForPull(
            session = session,
            itemUuid = itemUuid,
            existingUuid = existing?.neoDbReviewUuid,
        )
        // Review first; a short text lives in the mark's comment (see pushAlbum).
        val remoteReview = reviewLookup?.body?.takeIf(String::isNotBlank)
        val remoteText = remoteReview ?: remote?.commentText?.takeIf(String::isNotBlank)
        val mergedReview = when {
            existing?.reviewNeedsSync == true -> existing.review
            // NeoDB holds what Yoin sent (its projection): keep the words with their mentions and Markdown.
            remoteText != null &&
                neoDbHoldsLocalReview(existing?.review, remoteText, asShortComment = remoteReview == null) ->
                existing?.review
            remoteText != null -> remoteText
            reviewLookup != null -> reviewLookup.body
            else -> existing?.review
        }
        val mergedUuid = when {
            existing?.reviewNeedsSync == true -> existing.neoDbReviewUuid
            reviewLookup != null -> reviewLookup.uuid
            else -> existing?.neoDbReviewUuid
        }

        // 远端全空 + 本地全空 → 不写新行；避免在 album_ratings 里造出
        // 一堆零分占位。
        val hasAnyContent = mergedRating > 0f ||
            !mergedReview.isNullOrBlank() ||
            existing != null
        if (!hasAnyContent) return@runSuspendCatching null

        val resolved = AlbumRating(
            profileId = profileId,
            albumId = album.id.rawId,
            provider = album.id.provider,
            rating = mergedRating,
            review = mergedReview,
            neoDbReviewUuid = mergedUuid,
            ratingNeedsSync = existing?.ratingNeedsSync ?: false,
            reviewNeedsSync = existing?.reviewNeedsSync ?: false,
            updatedAt = System.currentTimeMillis(),
            // The written date moves only when the pulled words differ.
            reviewUpdatedAt = when {
                mergedReview.isNullOrBlank() -> null
                mergedReview == existing?.review -> existing.reviewUpdatedAt ?: System.currentTimeMillis()
                else -> System.currentTimeMillis()
            },
        )
        albumRatingDao.upsert(resolved)
        resolved
    }

    /**
     * 查 / 建 Yoin album ↔ NeoDB uuid 映射。
     *
     * 走两级缓存：
     *  1. **反查当前 Yoin 实体** —— `findForYoinEntity` 命中就直接复用。
     *  2. **搜 NeoDB** —— name + artist 模糊搜索，标题对得上的结果里取评分人数
     *     最多的一条；命中后落
     *     `external_mappings`。
     *
     * 跨源模糊匹配（例如 Subsonic 版已映射后把 Spotify 版也自动绑到同一
     * uuid）留给 0.5 的映射校验 UI —— 这里保持搜索兜底。
     */
    private suspend fun resolveAlbumUuid(album: Album, session: Session): String? {
        val cached = mappingDao.findForYoinEntity(
            provider = album.id.provider,
            entityType = ExternalMapping.ENTITY_ALBUM,
            entityId = album.id.rawId,
            service = ExternalMapping.SERVICE_NEODB,
        )
        if (cached != null) return cached.externalId

        val query = buildString {
            append(album.name)
            if (!album.artist.isNullOrBlank()) {
                append(' ')
                append(album.artist)
            }
        }.trim()
        if (query.isEmpty()) return null

        // The edition most people rated, not merely the first hit (NeoDbVoicesParsing.pickAlbumItem).
        val hit = NeoDbVoicesParsing.pickAlbumItem(
            album.name,
            album.artist,
            api.searchAlbum(session.instance, session.token, query),
        )
        val uuid = hit?.uuid ?: return null

        mappingDao.upsert(
            ExternalMapping(
                provider = album.id.provider,
                entityType = ExternalMapping.ENTITY_ALBUM,
                entityId = album.id.rawId,
                externalService = ExternalMapping.SERVICE_NEODB,
                externalId = uuid,
            ),
        )
        return uuid
    }

    /**
     * 拉 review 时决定要 merge 哪份远端内容。
     *  - 本地有 uuid 就直接 GET /api/me/review/{uuid}（精确路径，一次到位）
     *  - 本地没 uuid → 调 [NeoDBApi.listMyReviews] 按 itemUuid 反查；
     *    NeoDB 保证每用户每 item 最多 1 条 Review，所以命中就是唯一答案。
     *
     *  任一失败都返回 null，调用方降级到「没拉到 review，保留本地」分支。
     */
    private suspend fun resolveReviewForPull(
        session: Session,
        itemUuid: String,
        existingUuid: String?,
    ): ReviewLookup? {
        // item 中心 API 下本地有没有 uuid 都是同一条查询；远端 uuid 缺失时
        // 退回本地已知的，保持旧行为。
        val remote = runSuspendCatching {
            api.getMyReviewForItem(session.instance, session.token, itemUuid)
        }.getOrNull() ?: return null
        return ReviewLookup(uuid = remote.uuid ?: existingUuid, body = remote.body)
    }

    private data class ReviewLookup(val uuid: String?, val body: String?)
}

/** Yoin's one album text goes to NeoDB as the mark's short comment up to this many characters, as a Review beyond. */
internal const val NeoDbShortCommentMax = 360

/** [text] fits NeoDB's short comment ([NeoDbShortCommentMax] characters, counted as code points). */
internal fun isNeoDbShortComment(text: String): Boolean = text.codePointCount(0, text.length) <= NeoDbShortCommentMax


/** The review as NeoDB gets it: mentions flattened to their names, every other character as written. */
internal fun neoDbReviewText(review: String?): String = review?.let(NoteMarkup::toNeoDb).orEmpty()

/** The review as a NeoDB short comment gets it: plain words, mentions as names, no Markdown marks. */
internal fun neoDbShortCommentText(review: String?): String = review?.let { NoteMarkup.plainText(it) }.orEmpty()

/**
 * [remote] is what Yoin would send for [local]: for a Review body ([asShortComment] false) the Markdown
 * projection, for a short comment the plain words. Whitespace at the ends doesn't count (NeoDB may trim).
 * Then the local text (mentions, formatting) stays as it is.
 */
internal fun neoDbHoldsLocalReview(local: String?, remote: String, asShortComment: Boolean): Boolean {
    if (local.isNullOrBlank()) return false
    val sent = if (asShortComment) neoDbShortCommentText(local) else neoDbReviewText(local)
    return sent.trim() == remote.trim()
}
