package com.gpo.yoin.ui.newname

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import com.gpo.yoin.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * YOI-146 prototype: how a new playlist / Blend is named. [Dialog] is today's MD3 dialog (and the only one a
 * release build shows); A / B / C are the three prototypes 51 picks from, switched in a debug build's Labs page.
 * The creation itself (LibraryMutationCoordinator.createPlaylist, BlendListViewModel.createBlend) is the same for
 * all four: only how the name is typed differs. Delete the file set ui/newname/ to throw the prototypes away.
 */
enum class NewNameVariant {
    /** Today's AlertDialog with an outlined field. */
    Dialog,

    /** A: a sheet rising from the bottom, the title in large borderless type, the cover it makes under it. */
    Sheet,

    /** B: a new card in the grid / list itself, named on the card. */
    InPlace,

    /** C: a page of its own, the cover on top and the title under it. */
    Page,
}

/** What is being named. */
enum class NewNameKind { Playlist, Blend }

/**
 * The debug switch, kept in this device's preferences. A release build never reads it ([variant] is always
 * [NewNameVariant.Dialog]); one store per process, so the Labs page repaints Library at once.
 */
class NewNameLabStore private constructor(private val prefs: SharedPreferences?, private val debug: Boolean) {
    private val _variant = MutableStateFlow(
        if (debug) {
            prefs?.getString(KEY_VARIANT, null)
                ?.let { stored -> NewNameVariant.entries.firstOrNull { it.name == stored } }
                ?: NewNameVariant.Dialog
        } else {
            NewNameVariant.Dialog
        },
    )
    val variant: StateFlow<NewNameVariant> = _variant.asStateFlow()

    fun select(variant: NewNameVariant) {
        if (!debug) return
        _variant.value = variant
        prefs?.edit { putString(KEY_VARIANT, variant.name) }
    }

    companion object {
        private const val PREFS = "yoin_labs_new_name"
        private const val KEY_VARIANT = "variant"

        @Volatile
        private var instance: NewNameLabStore? = null

        fun get(context: Context): NewNameLabStore = instance ?: synchronized(this) {
            instance ?: NewNameLabStore(
                prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                debug = BuildConfig.DEBUG,
            ).also { instance = it }
        }

        /** In-memory store for unit tests. */
        internal fun inMemory(debug: Boolean): NewNameLabStore = NewNameLabStore(prefs = null, debug = debug)
    }
}

/** A fixed variant for a debug harness (LibraryScreenshotActivity), over the stored one; null = the store's. */
val LocalNewNameVariantOverride = staticCompositionLocalOf<NewNameVariant?> { null }

/** The variant to show now: the harness's, else the debug switch's, else (release) the dialog. */
@Composable
internal fun rememberNewNameVariant(): NewNameVariant {
    LocalNewNameVariantOverride.current?.let { return it }
    if (!BuildConfig.DEBUG) return NewNameVariant.Dialog
    val context = LocalContext.current
    val store = remember(context) { NewNameLabStore.get(context) }
    val variant by store.variant.collectAsState()
    return variant
}
