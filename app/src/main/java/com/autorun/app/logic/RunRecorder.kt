package com.autorun.app.logic

/** One recorded GPS sample: wall-clock time and cumulative distance since the run started. */
data class TrackPoint(val timeMs: Long, val distanceM: Double)

/** Thresholds that decide when a run starts and ends. All speeds in metres per second. */
data class DetectionConfig(
    /** Smoothed speed needed (continuously for [confirmAfterMs]) to accept an auto-detected run. 2.0 m/s = 8:20 min/km. */
    val confirmSpeedMps: Double = 2.0,
    val confirmAfterMs: Long = 10_000,
    /** Give up on an auto-detected run if it is not confirmed within this time. */
    val candidateTimeoutMs: Long = 120_000,
    /** Below this smoothed speed you count as "not running". 1.6 m/s = 10:25 min/km (brisk walking). */
    val movingSpeedMps: Double = 1.6,
    /** Stopped this long -> run ends automatically, and this stopped time is trimmed off the run. */
    val autoStopAfterMs: Long = 30_000,
    /** Runs shorter than this are discarded (false starts). */
    val minDistanceToSaveM: Double = 100.0,
    /** Number of recent speed samples averaged to smooth GPS noise. */
    val smoothingWindow: Int = 5,
)

enum class Phase { DETECTING, RUNNING }

sealed interface RecorderEvent {
    data object None : RecorderEvent
    data object Confirmed : RecorderEvent
    data object CandidateTimedOut : RecorderEvent
    data object AutoStop : RecorderEvent
}

data class RunResult(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val distanceM: Double,
    val points: List<TrackPoint>,
    val autoStopped: Boolean,
) {
    val durationMs: Long get() = endTimeMs - startTimeMs
}

/**
 * Pure state machine for one run. Has no Android dependencies so it can be unit tested.
 *
 * Feed it GPS samples with [onSample] and call [tick] every second.
 *  - DETECTING: started by activity recognition. Becomes RUNNING once the smoothed speed stays
 *    above [DetectionConfig.confirmSpeedMps] for [DetectionConfig.confirmAfterMs].
 *  - RUNNING: ends automatically when the smoothed speed has been below
 *    [DetectionConfig.movingSpeedMps] for [DetectionConfig.autoStopAfterMs]. The run's end time is
 *    then set back to the last moment you were moving, so the idle seconds are not counted.
 */
class RunRecorder(
    createdAtMs: Long,
    startConfirmed: Boolean,
    private val config: DetectionConfig = DetectionConfig(),
) {
    var phase: Phase = if (startConfirmed) Phase.RUNNING else Phase.DETECTING
        private set

    private val createdAt = createdAtMs
    private val points = ArrayList<TrackPoint>()
    private val recentSpeeds = ArrayDeque<Double>()
    private val recentSamples = ArrayDeque<TrackPoint>() // timeMs + raw delta, candidate phase only
    private val recentRawSpeeds = ArrayDeque<Double>()

    /** Start of the run. For auto-detected runs this is the first moving sample of the candidate window. */
    var startTimeMs: Long = createdAtMs
        private set
    var distanceM: Double = 0.0
        private set
    var smoothedSpeedMps: Double = 0.0
        private set

    private var lastMovingTimeMs: Long = createdAtMs
    private var lastMovingDistanceM: Double = 0.0
    private var fastSinceMs: Long? = null

    /** Manual runs only auto-stop after you have actually started moving (e.g. waiting for GPS). */
    private var hasMoved: Boolean = !startConfirmed

    init {
        if (startConfirmed) points.add(TrackPoint(createdAtMs, 0.0))
    }

    fun onSample(timeMs: Long, deltaDistanceM: Double, speedMps: Double): RecorderEvent {
        recentSpeeds.addLast(speedMps.coerceAtLeast(0.0))
        while (recentSpeeds.size > config.smoothingWindow) recentSpeeds.removeFirst()
        smoothedSpeedMps = recentSpeeds.average()
        val moving = smoothedSpeedMps >= config.movingSpeedMps

        return when (phase) {
            Phase.DETECTING -> {
                recentSamples.addLast(TrackPoint(timeMs, deltaDistanceM))
                recentRawSpeeds.addLast(speedMps)
                while (recentSamples.size > config.smoothingWindow) {
                    recentSamples.removeFirst(); recentRawSpeeds.removeFirst()
                }
                onCandidateSample(timeMs, deltaDistanceM, moving)
            }
            Phase.RUNNING -> {
                distanceM += deltaDistanceM
                points.add(TrackPoint(timeMs, distanceM))
                if (moving) {
                    hasMoved = true
                    lastMovingTimeMs = timeMs
                    lastMovingDistanceM = distanceM
                }
                RecorderEvent.None
            }
        }
    }

    private fun onCandidateSample(timeMs: Long, delta: Double, moving: Boolean): RecorderEvent {
        if (!moving) {
            // Not moving yet: forget anything collected so far so the run starts when you start.
            points.clear()
            distanceM = 0.0
            fastSinceMs = null
            return RecorderEvent.None
        }
        if (points.isEmpty()) {
            // Smoothing makes us notice movement a couple of seconds late. Backdate the start to the
            // first fast sample still in the window so those seconds and metres are not lost.
            var firstIdx = recentSamples.size - 1
            while (firstIdx > 0 && recentRawSpeeds[firstIdx - 1] >= config.movingSpeedMps) firstIdx--
            startTimeMs = recentSamples[firstIdx].timeMs
            points.add(TrackPoint(startTimeMs, 0.0))
            for (k in firstIdx + 1 until recentSamples.size) {
                distanceM += recentSamples[k].distanceM
                points.add(TrackPoint(recentSamples[k].timeMs, distanceM))
            }
        } else {
            distanceM += delta
            points.add(TrackPoint(timeMs, distanceM))
        }
        lastMovingTimeMs = timeMs
        lastMovingDistanceM = distanceM

        if (smoothedSpeedMps >= config.confirmSpeedMps) {
            val since = fastSinceMs ?: timeMs.also { fastSinceMs = it }
            if (timeMs - since >= config.confirmAfterMs) {
                phase = Phase.RUNNING
                return RecorderEvent.Confirmed
            }
        } else {
            fastSinceMs = null
        }
        return RecorderEvent.None
    }

    /** User pressed "start now" while we were still detecting. */
    fun confirmNow(nowMs: Long) {
        if (phase == Phase.RUNNING) return
        hasMoved = points.isNotEmpty()
        if (points.isEmpty()) {
            startTimeMs = nowMs
            points.add(TrackPoint(nowMs, 0.0))
        }
        lastMovingTimeMs = nowMs
        lastMovingDistanceM = distanceM
        phase = Phase.RUNNING
    }

    /** Call about once a second, also when no GPS fix arrives. */
    fun tick(nowMs: Long): RecorderEvent = when (phase) {
        Phase.DETECTING ->
            if (nowMs - createdAt >= config.candidateTimeoutMs) RecorderEvent.CandidateTimedOut
            else RecorderEvent.None
        Phase.RUNNING ->
            if (hasMoved && nowMs - lastMovingTimeMs >= config.autoStopAfterMs) RecorderEvent.AutoStop
            else RecorderEvent.None
    }

    fun elapsedMs(nowMs: Long): Long =
        if (phase == Phase.RUNNING) (nowMs - startTimeMs).coerceAtLeast(0) else 0

    /**
     * Ends the run. With [auto] = true the trailing stopped period is removed: the end time becomes
     * the last moment you were moving and any distance (GPS drift) recorded after it is dropped.
     */
    fun finish(nowMs: Long, auto: Boolean): RunResult {
        val end = if (auto) lastMovingTimeMs else nowMs
        val kept = if (auto) points.filter { it.timeMs <= lastMovingTimeMs } else points.toList()
        val dist = if (auto) lastMovingDistanceM else distanceM
        return RunResult(
            startTimeMs = startTimeMs,
            endTimeMs = end.coerceAtLeast(startTimeMs),
            distanceM = dist,
            points = kept,
            autoStopped = auto,
        )
    }

    fun isWorthSaving(result: RunResult): Boolean =
        result.distanceM >= config.minDistanceToSaveM && result.durationMs > 0
}
