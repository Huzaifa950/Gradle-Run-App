package com.autorun.app.tracking

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class LivePhase { IDLE, DETECTING, RUNNING }

data class LiveRun(
    val phase: LivePhase = LivePhase.IDLE,
    val elapsedMs: Long = 0,
    val distanceM: Double = 0.0,
    val currentSpeedMps: Double = 0.0,
    val autoStarted: Boolean = false,
    val gpsOk: Boolean = false,
)

/** Shared between the tracking service and the UI. */
object RunState {
    private val _live = MutableStateFlow(LiveRun())
    val live: StateFlow<LiveRun> = _live

    fun update(run: LiveRun) { _live.value = run }
    fun reset() { _live.value = LiveRun() }
}

object Prefs {
    private const val FILE = "autorun_prefs"
    private const val KEY_AUTO_DETECT = "auto_detect"

    fun autoDetect(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_DETECT, true)

    fun setAutoDetect(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_DETECT, enabled).apply()
    }
}
