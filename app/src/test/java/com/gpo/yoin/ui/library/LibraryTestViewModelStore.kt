package com.gpo.yoin.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore

/**
 * Tracks [ViewModel] instances created during a unit test so `@After` clears every
 * `viewModelScope` before [com.gpo.yoin.testutil.MainDispatcherRule] resets `Dispatchers.Main`.
 */
internal class LibraryTestViewModelStore {
    private val store = ViewModelStore()
    private var nextKey = 0

    inline fun <reified T : ViewModel> track(crossinline create: () -> T): T = ViewModelProvider(
        store,
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
        },
    )["vm-${++nextKey}", T::class.java]

    fun clear() {
        store.clear()
    }
}
