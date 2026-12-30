package com.gpo.yoin.ui.inbox

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Covers only their own account can draw, whichever account is in use: asked for once, and there when [known] has them.
 * [ask]: the addresses of an account's covers, "" where it can't say. A playlist's page and a picture's show the songs
 * of any account.
 */
internal class InboxAccountCovers(
    private val scope: CoroutineScope,
    private val ask: suspend (profileId: String, covers: Map<String, CoverRef>) -> Map<String, String>?,
) {
    private val _known = MutableStateFlow<Map<String, String>>(emptyMap())
    private val asked = HashSet<String>()

    /** By account and cover key; "" where it can't be drawn. */
    val known: StateFlow<Map<String, String>> = _known.asStateFlow()

    /** The covers of [keys] that can be drawn now, by their keys; the ones only [profileId] knows are asked for. */
    fun of(profileId: String, keys: List<String>, known: Map<String, String> = _known.value): Map<String, String> {
        val missing = LinkedHashMap<String, CoverRef>()
        val found = HashMap<String, String>()
        keys.forEach { key ->
            when (val ref = CoverRef.fromStorageKey(key)) {
                null -> Unit
                is CoverRef.Url -> found[key] = ref.url
                else -> known["$profileId|$key"]?.let { if (it.isNotEmpty()) found[key] = it } ?: run { missing[key] = ref }
            }
        }
        val fresh = missing.filterKeys { asked.add("$profileId|$it") }
        if (fresh.isNotEmpty()) {
            scope.launch {
                val urls = runSuspendCatching { ask(profileId, fresh) }.getOrNull().orEmpty()
                _known.update { it + urls.mapKeys { (key, _) -> "$profileId|$key" } }
            }
        }
        return found
    }
}
