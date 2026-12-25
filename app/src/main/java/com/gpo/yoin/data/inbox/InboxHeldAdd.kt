package com.gpo.yoin.data.inbox

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/**
 * An entry on its way into the Library that can still be called back ([InboxCoordinator.addWithUndo]): it has left the
 * list, and the account is told only once its time is up. No service can be asked to forget what was just added, so
 * the undo is that nothing has been added yet.
 */
class InboxHeldAdd internal constructor(
    val entryId: String,
    private val decision: CompletableDeferred<Boolean>,
    /** The write's outcome; null when it was called back first. */
    val result: Deferred<Result<Unit>?>,
) {
    /** Back into the list; false when the write is already under way. */
    fun undo(): Boolean = decision.complete(false)

    /** No more waiting: written now (the page went, or something else left the wall). */
    fun settle() {
        decision.complete(true)
    }
}

/**
 * The entries held back right now, kept on disk: a process that ends inside those seconds would otherwise leave an
 * entry marked as in the Library that no account was told of. Whatever is still here at the next start goes back into
 * the list.
 */
interface InboxHeldStore {
    fun ids(): Set<String>

    fun keep(id: String)

    fun drop(id: String)

    /** Nothing outlives the process (tests). */
    object None : InboxHeldStore {
        override fun ids(): Set<String> = emptySet()

        override fun keep(id: String) = Unit

        override fun drop(id: String) = Unit
    }
}

/** [InboxHeldStore] in this device's preferences, written before it returns. Called off the main thread. */
class InboxHeldPrefs(context: Context) : InboxHeldStore {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun ids(): Set<String> = prefs.getStringSet(KEY, null).orEmpty().toSet()

    @Synchronized
    override fun keep(id: String) = write(ids() + id)

    @Synchronized
    override fun drop(id: String) = write(ids() - id)

    private fun write(ids: Set<String>) {
        prefs.edit().putStringSet(KEY, ids).commit()
    }

    private companion object {
        const val PREFS = "yoin_inbox_held"
        const val KEY = "ids"
    }
}
