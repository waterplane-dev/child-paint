package com.childpaint

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

/**
 * A latest-wins slot in front of an executor. Autosave jobs each pin a full
 * bitmap copy, so when one write is slower than the gap between saves, queueing
 * every job would grow without bound. Here a new job replaces a waiting one; the
 * job that runs is always the newest submitted, so the latest state is never
 * dropped, only superseded ones.
 *
 * The drain is queued on [executor], so ordering against other work on that
 * executor (a recreated activity's restore) is unchanged.
 */
class LatestOnly(private val executor: Executor) {
    private val slot = AtomicReference<(() -> Unit)?>(null)

    fun submit(job: () -> Unit) {
        // Only the submit that finds the slot empty queues a drain; later ones
        // just replace the job that is still waiting.
        if (slot.getAndSet(job) == null) executor.execute { drain() }
    }

    private fun drain() {
        val job = slot.getAndSet(null) ?: return
        try {
            job()
        } catch (e: Exception) {
            // A failing save must not stop the next one.
        }
    }
}
