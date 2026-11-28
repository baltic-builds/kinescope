package com.kinescope.app

import android.content.Context
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Windows build: the connection class as a flow, refreshed by a light poll (every 5 s) instead of a system callback. */
internal object NetClassWatcher {
    private val mutable = MutableStateFlow<NetClass?>(null)
    val state: StateFlow<NetClass?> = mutable

    private var scheduler: ScheduledExecutorService? = null

    @Synchronized
    fun start(context: Context) {
        if (scheduler != null) return
        mutable.value = NetworkState.connectionClass(context)
        scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "net-watch").apply { isDaemon = true } }.also {
            it.scheduleWithFixedDelay({
                runCatching { mutable.value = NetworkState.connectionClass(context) }
            }, 5, 5, TimeUnit.SECONDS)
        }
    }

    fun current(context: Context): NetClass = mutable.value ?: NetworkState.currentClass(context)
}
