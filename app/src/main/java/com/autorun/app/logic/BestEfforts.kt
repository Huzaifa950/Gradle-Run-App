package com.autorun.app.logic

import kotlin.math.roundToLong

object BestEfforts {
    /** Distances that get personal-best tracking, in metres. */
    val TARGETS: List<Int> = listOf(1000, 5000, 10000)

    fun label(targetM: Int): String = when {
        targetM % 1000 == 0 -> "${targetM / 1000} km"
        else -> "$targetM m"
    }

    /**
     * Fastest time to cover [targetM] anywhere inside the run (not only from the start),
     * the same way most running apps compute "best efforts". Null if the run is shorter.
     */
    fun fastestSegmentMs(points: List<TrackPoint>, targetM: Int): Long? {
        if (points.size < 2) return null
        val target = targetM.toDouble()
        if (points.last().distanceM - points.first().distanceM < target) return null

        var best = Long.MAX_VALUE
        var j = 1
        for (i in points.indices) {
            if (j <= i) j = i + 1
            val need = points[i].distanceM + target
            while (j < points.size && points[j].distanceM < need) j++
            if (j >= points.size) break
            val a = points[j - 1]
            val b = points[j]
            val span = b.distanceM - a.distanceM
            val frac = if (span <= 0.0) 1.0 else ((need - a.distanceM) / span).coerceIn(0.0, 1.0)
            val reachedAt = a.timeMs + frac * (b.timeMs - a.timeMs)
            val duration = (reachedAt - points[i].timeMs).roundToLong()
            if (duration in 1 until best) best = duration
        }
        return if (best == Long.MAX_VALUE) null else best
    }

    fun all(points: List<TrackPoint>): Map<Int, Long?> =
        TARGETS.associateWith { fastestSegmentMs(points, it) }
}
