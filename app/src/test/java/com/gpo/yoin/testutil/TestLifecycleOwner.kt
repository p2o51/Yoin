package com.gpo.yoin.testutil

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * [LifecycleOwner] backed by [LifecycleRegistry.createUnsafe] for unit and Robolectric tests.
 */
class TestLifecycleOwner(initialState: Lifecycle.State? = null) : LifecycleOwner {
    val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this).apply {
        if (initialState != null) currentState = initialState
    }

    override val lifecycle: Lifecycle
        get() = registry

    fun handleLifecycleEvent(event: Lifecycle.Event) {
        registry.handleLifecycleEvent(event)
    }
}
