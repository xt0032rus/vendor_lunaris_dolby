/* SPDX-License-Identifier: Apache-2.0 */
package org.lunaris.dolby.data

import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Latest slider values win within a batch. Discrete commands are ordering barriers. */
class DspCommandQueue(private val onError: (Exception) -> Unit = {}) {
    private val executor = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private val pending = linkedMapOf<String, () -> Unit>()
    private var scheduled = false
    private var closed = false
    private var generation = 0L

    @Synchronized
    fun submit(key: String? = null, action: () -> Unit) {
        if (closed) return
        val id = if (key == null) "barrier:${generation++}" else "$generation:$key"
        pending.remove(id)
        pending[id] = action
        if (!scheduled) {
            scheduled = true
            executor.schedule({ drain() }, 60, TimeUnit.MILLISECONDS)
        }
    }

    private fun drain() {
        val actions = synchronized(this) {
            val batch = pending.values.toList()
            pending.clear()
            scheduled = false
            batch
        }
        actions.forEach { action ->
            try { action() } catch (e: Exception) { onError(e) }
        }
    }

    /** Keep the final slider value even when its screen closes. Release on the worker. */
    @Synchronized
    fun close(release: () -> Unit) {
        if (closed) return
        closed = true
        executor.execute {
            drain()
            release()
        }
        executor.shutdown()
    }
}
