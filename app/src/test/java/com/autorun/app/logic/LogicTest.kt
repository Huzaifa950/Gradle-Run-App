package com.autorun.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class LogicTest {

    /** Feeds one sample per second at [speed] m/s for [seconds], starting at [fromMs]. Returns end time. */
    private fun RunRecorder.feed(fromMs: Long, seconds: Int, speed: Double, onEvent: (RecorderEvent, Long) -> Unit = { _, _ -> }): Long {
        var t = fromMs
        repeat(seconds) {
            t += 1000
            onEvent(onSample(t, speed, speed), t)
            onEvent(tick(t), t)
        }
        return t
    }

    @Test
    fun autoStop_trimsTheIdleSeconds() {
        val rec = RunRecorder(0, startConfirmed = true)
        val runEnd = rec.feed(0, 600, 3.0) // 10 min at 3 m/s = 1800 m
        var stopAt = -1L
        rec.feed(runEnd, 60, 0.0) { e, t -> if (e == RecorderEvent.AutoStop && stopAt < 0) stopAt = t }

        assertTrue("auto stop should fire", stopAt > 0)
        // Smoothing window keeps "moving" for a few samples after stopping, then 30 s idle triggers stop.
        assertTrue(stopAt - runEnd in 30_000..36_000)

        val result = rec.finish(stopAt, auto = true)
        // End time is the last moving moment, not the moment the timer noticed.
        assertTrue(result.endTimeMs <= runEnd + 3_000)
        assertTrue(result.durationMs in 600_000..603_000)
        assertEquals(1800.0, result.distanceM, 0.1)
        assertTrue(result.points.all { it.timeMs <= result.endTimeMs })
    }

    @Test
    fun shortTrafficLightStop_doesNotEndRun() {
        val rec = RunRecorder(0, startConfirmed = true)
        var t = rec.feed(0, 120, 3.0)
        var stopped = false
        t = rec.feed(t, 20, 0.0) { e, _ -> if (e == RecorderEvent.AutoStop) stopped = true }
        rec.feed(t, 120, 3.0) { e, _ -> if (e == RecorderEvent.AutoStop) stopped = true }
        assertTrue(!stopped)
    }

    @Test
    fun manualStart_doesNotAutoStopBeforeMoving() {
        val rec = RunRecorder(0, startConfirmed = true)
        var stopped = false
        rec.feed(0, 90, 0.0) { e, _ -> if (e == RecorderEvent.AutoStop) stopped = true }
        assertTrue(!stopped)
    }

    @Test
    fun autoDetect_confirmsAndStartsAtFirstMovingSample() {
        val rec = RunRecorder(0, startConfirmed = false)
        var t = rec.feed(0, 15, 0.0)          // standing around after the phone woke the app
        val runStartedAt = t + 1000
        var confirmed = false
        t = rec.feed(t, 20, 3.0) { e, _ -> if (e == RecorderEvent.Confirmed) confirmed = true }
        assertTrue(confirmed)
        assertEquals(Phase.RUNNING, rec.phase)
        assertEquals(runStartedAt, rec.startTimeMs)
    }

    @Test
    fun autoDetect_givesUpWhenOnlyWalking() {
        val rec = RunRecorder(0, startConfirmed = false)
        var timedOut = false
        rec.feed(0, 130, 1.3) { e, _ -> if (e == RecorderEvent.CandidateTimedOut) timedOut = true }
        assertTrue(timedOut)
    }

    @Test
    fun bestEffort_findsFastestWindowAnywhere() {
        // 1 km slow (6:00), then 1 km fast (4:00), then 1 km slow.
        val pts = mutableListOf(TrackPoint(0, 0.0))
        var t = 0L; var d = 0.0
        fun leg(km: Int, secPerKm: Int) {
            repeat(km * 100) { t += secPerKm * 10L; d += 10.0; pts += TrackPoint(t, d) }
        }
        leg(1, 360); leg(1, 240); leg(1, 360)
        assertEquals(240_000L, BestEfforts.fastestSegmentMs(pts, 1000))
        assertNull(BestEfforts.fastestSegmentMs(pts, 5000))
    }

    private fun summary(id: Long, day: Int, fiveK: Long?, dist: Double = 5200.0) = RunSummary(
        id = id,
        startTimeMs = 1_765_000_000_000L + day * 86_400_000L,
        durationMs = (fiveK ?: 1_800_000L) + 60_000,
        distanceM = dist,
        efforts = mapOf(1000 to 300_000L, 5000 to fiveK, 10000 to null),
    )

    @Test
    fun insights_thirdBestFiveK() {
        val runs = listOf(
            summary(1, 0, 1_500_000), // 25:00
            summary(2, 1, 1_440_000), // 24:00
            summary(3, 2, 1_560_000), // 26:00
            summary(4, 3, 1_620_000), // 27:00
        )
        val today = summary(5, 4, 1_530_000) // 25:30 -> 3rd best, beats 26:00
        val ins = Insights.forRun(today, runs + today, ZoneId.of("UTC"))
        val text = ins.first { it.kind == InsightKind.TOP_3 && it.text.contains("5 km") }.text
        println(text)
        assertTrue(text.contains("5 km"))
        assertTrue(text.contains("3rd best"))
        assertTrue(text.contains("26:00"))
    }

    @Test
    fun insights_personalBestIsFirst() {
        val runs = listOf(summary(1, 0, 1_500_000), summary(2, 1, 1_440_000))
        val today = summary(3, 2, 1_400_000)
        val ins = Insights.forRun(today, runs + today, ZoneId.of("UTC"))
        ins.forEach { println(it) }
        assertEquals(InsightKind.PERSONAL_BEST, ins.first().kind)
        assertTrue(ins.first().text.contains("0:40 faster"))
    }

    @Test
    fun insights_oldRunJudgedAsOfItsDay() {
        val first = summary(1, 0, 1_500_000)
        val later = summary(2, 1, 1_400_000)
        val ins = Insights.forRun(first, listOf(first, later), ZoneId.of("UTC"))
        assertEquals(InsightKind.FIRST, ins.first().kind)
        assertNotNull(Insights.records(listOf(first, later))[5000]?.firstOrNull { it.runId == 2L })
    }

    @Test
    fun format() {
        assertEquals("25:09", Format.duration(1_509_000))
        assertEquals("1:05:09", Format.duration(3_909_000))
        assertEquals("5:00", Format.pace(1_500_000, 5000.0))
        assertEquals("3rd", Format.ordinal(3))
        assertEquals("11th", Format.ordinal(11))
    }
}
