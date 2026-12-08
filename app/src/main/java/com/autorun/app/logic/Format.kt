package com.autorun.app.logic

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object Format {
    /** 1:05:09 or 25:09 */
    fun duration(ms: Long): String {
        val totalSec = (abs(ms) / 1000.0).roundToLong()
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun km(distanceM: Double): String = String.format(Locale.US, "%.2f", distanceM / 1000.0)

    /** Average pace as min:sec per km, or "--:--" if too little distance. */
    fun pace(durationMs: Long, distanceM: Double): String {
        if (distanceM < 10.0 || durationMs <= 0) return "--:--"
        val secPerKm = (durationMs / 1000.0) / (distanceM / 1000.0)
        if (secPerKm > 60 * 60) return "--:--"
        return duration((secPerKm * 1000).roundToLong())
    }

    fun paceFromSpeed(speedMps: Double): String {
        if (speedMps < 0.5) return "--:--"
        return duration((1000.0 / speedMps * 1000).roundToLong())
    }

    fun ordinal(n: Int): String {
        val suffix = if (n % 100 in 11..13) "th" else when (n % 10) {
            1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th"
        }
        return "$n$suffix"
    }
}
