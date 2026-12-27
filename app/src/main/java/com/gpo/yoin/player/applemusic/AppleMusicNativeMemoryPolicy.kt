package com.gpo.yoin.player.applemusic

import android.app.ActivityManager
import android.content.Context

/** Configure the vendor's process-memory guard before JavaCPP's Pointer class initializes. */
internal object AppleMusicNativeMemoryPolicy {
    private const val Property = "org.bytedeco.javacpp.maxPhysicalBytes"
    private const val LegacyProperty = "org.bytedeco.javacpp.maxphysicalbytes"
    private const val MaximumBudgetBytes = 2048L * 1024 * 1024

    fun initialize(context: Context) {
        if (System.getProperty(Property) != null || System.getProperty(LegacyProperty) != null) return
        val memoryInfo = ActivityManager.MemoryInfo()
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        manager?.getMemoryInfo(memoryInfo)
        val budget = physicalMemoryBudget(Runtime.getRuntime().maxMemory(), memoryInfo.totalMem)
        // The bundled MusicKit JavaCPP reads this property once in Pointer's static initializer.
        // Keep maxBytes, native pointer collection and retries at their vendor defaults.
        System.setProperty(Property, budget.toString())
    }

    internal fun physicalMemoryBudget(maxHeapBytes: Long, totalMemoryBytes: Long): Long {
        require(maxHeapBytes > 0)
        val vendorDefault = scaledHeap(maxHeapBytes, 2)
        if (totalMemoryBytes <= 0) return vendorDefault
        // The SDK counts the whole process, not its own objects, and throws on its playback thread when the
        // count is over. Yoin's screens alone reach 0.9–1.4 GiB on a tablet (window buffers, GPU caches,
        // covers), so the budget follows the device's RAM, not the heap; never lower than the vendor default.
        return maxOf(vendorDefault, minOf(MaximumBudgetBytes, totalMemoryBytes / 4))
    }

    private fun scaledHeap(bytes: Long, factor: Long): Long =
        if (bytes > Long.MAX_VALUE / factor) Long.MAX_VALUE else bytes * factor
}
