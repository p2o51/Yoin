package com.gpo.yoin.player.sing

import com.gpo.yoin.shared.sing.SingAlignExecutor
import com.gpo.yoin.shared.sing.SingAlignJob
import java.util.concurrent.locks.LockSupport

/**
 * One daemon thread for the mixer's alignments, which also writes the mixer's [SingMixEvents] to the
 * log. [submit] and [wake] only store a reference and unpark the thread: no allocation and no lock on
 * the audio thread.
 */
class SingAlignThread : SingAlignExecutor {
    @Volatile private var pending: SingAlignJob? = null

    @Volatile private var events: SingMixEvents? = null

    private val thread: Thread by lazy {
        Thread(::loop, "YoinSingAlign").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
            start()
        }
    }

    /** Starts the thread (call off the audio thread, e.g. when the mixer is configured). */
    fun prepare(events: SingMixEvents? = null) {
        if (events != null) this.events = events
        thread
    }

    override fun submit(job: SingAlignJob) {
        pending = job
        LockSupport.unpark(thread)
    }

    override fun wake() {
        LockSupport.unpark(thread)
    }

    private fun loop() {
        while (true) {
            events?.drainToLog()
            val job = pending
            if (job == null) {
                LockSupport.park(this)
                continue
            }
            pending = null
            job.run()
        }
    }
}
