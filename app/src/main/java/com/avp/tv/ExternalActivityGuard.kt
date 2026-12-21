package com.avp.tv

import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the app unlocked while a system activity (document picker, image picker) is on top.
 *
 * The app locks itself in `onStop`, which also fires when a picker opens. Without this guard the
 * picker result would return to a locked app whose owning composable has already left composition,
 * so the result was silently dropped.
 */
object ExternalActivityGuard {
    private val activeCount = AtomicInteger(0)

    fun begin() {
        activeCount.incrementAndGet()
    }

    fun end() {
        while (true) {
            val current = activeCount.get()
            if (current <= 0 || activeCount.compareAndSet(current, current - 1)) return
        }
    }

    val isActive: Boolean
        get() = activeCount.get() > 0
}
