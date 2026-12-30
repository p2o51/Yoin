package com.gpo.yoin.ui.library

/**
 * What of the account's library is still on its way from its service, with nothing kept from last time standing in for
 * it (YOI-234). The loader says it with the lists; what is listed meanwhile is [LibraryHeldOrder]'s.
 */
internal data class LibraryLanding(
    /** The load from nothing the lists belong to: another load's rows hold no place in this one. */
    val load: Long = 0L,
    /** Some of All's lists haven't answered yet. */
    val lists: Boolean = false,
    /** Albums come in pages, and there are more. */
    val albums: Boolean = false,
    /** All lists nothing yet: it waits for the lists that haven't answered. */
    val allWaits: Boolean = false,
    /** Keys of what the listener made meanwhile: it goes to its own place at once. */
    val made: Set<String> = emptySet(),
)

/**
 * The order a view keeps while its lists land: a row once listed stays where it is, and what lands later goes under
 * the rows there are. It holds for one [Turn]; the next one starts from the view's full order again.
 */
internal data class LibraryHeldOrder(
    val turn: Turn,
    /** The view's rows in the order they are listed, as if none were pinned. */
    val keys: List<String>,
    /** More was still to land when these were listed. */
    val landing: Boolean,
    /** Pinned ones that landed under the rows there were: lifting them now would push those down. */
    val latePins: Set<String> = emptySet(),
    /** [keys] are the view's full order all the same. */
    val inFull: Boolean = true,
) {
    /** From one natural moment to put a view in order (Library shown, a view picked, a pull) to the next. */
    data class Turn(val load: Long, val showing: Int, val sort: LibrarySort)

    companion object {
        /**
         * The order to list a view in whose full order is [full], after [before]; null when nothing holds it and it
         * is simply [full]. What is new goes under the rest while more was landing, unless the listener [made] it;
         * once all had landed it is the listener's doing too, and takes its own place.
         */
        fun next(
            full: List<String>,
            turn: Turn,
            landing: Boolean,
            made: Set<String>,
            pins: LibraryPins,
            before: LibraryHeldOrder?,
        ): LibraryHeldOrder? {
            if (before == null || before.turn != turn) return if (landing) LibraryHeldOrder(turn, full, landing = true) else null
            val places = full.withIndex().associate { (place, key) -> key to place }
            val listed = before.keys.toHashSet()
            val (own, under) = full.filterNot(listed::contains).partition { !before.landing || it in made }
            val keys = before.keys.filterTo(ArrayList(full.size), places::containsKey)
            keys += under
            own.forEach { key ->
                val next = keys.indexOfFirst { places.getValue(it) > places.getValue(key) }
                keys.add(if (next < 0) keys.size else next, key)
            }
            val latePins = (before.latePins + under).filterTo(HashSet()) { it in pins && it in places }
            val inFull = keys == full && latePins.isEmpty()
            return if (inFull && !landing) null else LibraryHeldOrder(turn, keys, landing, latePins, inFull)
        }
    }
}
