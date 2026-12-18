package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.home.HomeLayout
import com.gpo.yoin.shared.home.HomeLayoutCodec
import com.gpo.yoin.shared.home.HomePersistAction
import com.gpo.yoin.shared.home.HomeSection
import com.gpo.yoin.shared.home.homeEditStep
import com.gpo.yoin.shared.home.homePersistAction
import kotlinx.serialization.Serializable

/**
 * One account's Home layout as Android's `home_layout` row keeps it: the shared layout document (:shared
 * [HomeLayoutCodec]: `{"version":1,"sections":[…],"wide":{"pairs":[…]}}`) exactly as written here or received, and
 * when it last changed (cloud sync's version time).
 */
@Serializable
data class HomeLayoutRecord(val sectionsJson: String, val updatedAt: Long)

/**
 * Home's sections, order and visibility on the Mac (Mac 0.8 WP13): Android's own model (:shared [HomeLayout], the
 * same catalog, the same edits, the same document), per account, synced with the phone as `home_layout`. The Mac draws
 * its own composition for each section it has ([DRAWN]); the rest keep their place and switch, and show on the phone.
 */
object HomeLayouts {
    /**
     * The sections the Mac draws. Rediscover's slot is 回响 / Echoes (as on Android since 2026-11-30); All Memories is
     * the Mac's Memories deck; Made For You shows Apple Music's personal mixes (Spotify's are phone-only, through its
     * app). Lyric Cards (Gemini Nano on the phone) aren't drawn here: Edit Home lists them, and their order and switch
     * sync like the rest.
     */
    val DRAWN: Set<HomeSection> = setOf(
        HomeSection.Activities,
        HomeSection.JumpBackIn,
        HomeSection.RecentlyAdded,
        HomeSection.Rediscover,
        HomeSection.RecentlyPlayed,
        HomeSection.YourPlaylists,
        HomeSection.MemoryGrid,
        HomeSection.MadeForYou,
        HomeSection.OtherProfiles,
    )

    /** The sections whose size (rows, Edit Home's S–XL) the Mac draws; Echoes and the Memories deck keep theirs. */
    val SIZED: Set<HomeSection> = setOf(
        HomeSection.Activities,
        HomeSection.JumpBackIn,
        HomeSection.RecentlyAdded,
        HomeSection.RecentlyPlayed,
        HomeSection.YourPlaylists,
        HomeSection.MadeForYou,
        HomeSection.OtherProfiles,
    )

    /** [record]'s layout, reconciled with the catalog (Android `HomeLayout.fromDocument`); none = the default. */
    fun of(record: HomeLayoutRecord?): HomeLayout =
        HomeLayout.fromDocument(record?.sectionsJson?.let(HomeLayoutCodec::decode))

    /** [accountId]'s stored layout; the default without an account or a row. */
    fun of(d: StoreData, accountId: String?): HomeLayout = of(accountId?.let { d.homeLayouts[it] })

    /** What [layout] stores as: its document's text, or null for "never customized" (no row). */
    fun recordOf(layout: HomeLayout): String? = when (val action = homePersistAction(layout)) {
        HomePersistAction.Clear -> null
        is HomePersistAction.Write -> HomeLayoutCodec.encode(action.document)
    }

    /**
     * One Edit Home change on the layout Home shows at its width (Android's edit session: [HomeLayout.forTwoColumn],
     * then `homeEditStep`, which in two columns remembers the pairs shown). Null when nothing changed.
     */
    fun edit(stored: HomeLayout, twoColumn: Boolean, change: (HomeLayout) -> HomeLayout): HomeLayout? {
        val shown = stored.forTwoColumn(twoColumn)
        return homeEditStep(shown, change(shown), twoColumn)
    }

    /** Restore default (Android's Reset at this width): the row goes, so every device shows the default again. */
    fun reset(stored: HomeLayout, twoColumn: Boolean): HomeLayout = stored.forTwoColumn(twoColumn).reset(twoColumn)

    private val legacyIds = mapOf(
        HomeBlock.ACTIVITIES to HomeSection.Activities,
        HomeBlock.JUMP_BACK_IN to HomeSection.JumpBackIn,
        HomeBlock.RECENTLY_ADDED to HomeSection.RecentlyAdded,
        HomeBlock.MEMORIES to HomeSection.MemoryGrid,
        HomeBlock.REDISCOVER to HomeSection.Rediscover,
        HomeBlock.PLAYLISTS to HomeSection.YourPlaylists,
    )

    /**
     * The Mac's pre-WP13 order and switches as a layout: its hidden blocks turned off, its shown blocks in its order in
     * the slots they hold in the default order (the sections the Mac didn't have keep their places). Null for the Mac's
     * untouched order (the account keeps the default, so the phone's layout isn't overridden) and when it comes out as
     * the default anyway.
     */
    fun legacy(blocks: List<HomeBlockPref>): HomeLayout? {
        if (blocks == DefaultHomeBlocks) return null
        var layout = HomeLayout.Default
        blocks.filterNot { it.visible }.forEach { layout = layout.withEnabled(legacyIds.getValue(it.block), false) }
        val enabled = layout.enabledSections
        val mine = blocks.filter { it.visible }.map { legacyIds.getValue(it.block) }.distinct().filter { it in enabled }
        val slots = enabled.indices.filter { enabled[it] in mine }
        val order = enabled.toMutableList()
        slots.forEachIndexed { i, at -> order[at] = mine[i] }
        layout = layout.withEnabledOrder(order)
        return layout.takeUnless { it.isDefault }
    }
}
