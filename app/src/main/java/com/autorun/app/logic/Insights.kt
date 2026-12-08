package com.autorun.app.logic

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Android-free view of a saved run, used for insights and records. */
data class RunSummary(
    val id: Long,
    val startTimeMs: Long,
    val durationMs: Long,
    val distanceM: Double,
    /** Best effort per target distance (see [BestEfforts.TARGETS]), null if the run was shorter. */
    val efforts: Map<Int, Long?>,
)

enum class InsightKind { PERSONAL_BEST, TOP_3, FIRST, RECORD, INFO }

data class Insight(val kind: InsightKind, val text: String)

data class RecordEntry(val runId: Long, val startTimeMs: Long, val timeMs: Long)

object Insights {

    /** True if [a] happened before [b] (ties broken by id so ordering is stable). */
    private fun before(a: RunSummary, b: RunSummary) =
        a.startTimeMs < b.startTimeMs || (a.startTimeMs == b.startTimeMs && a.id < b.id)

    /**
     * Insights for [run], compared with the runs that existed when it was recorded.
     * So opening an old run from history still shows "3rd best 5 km" as it was on that day.
     */
    fun forRun(run: RunSummary, all: List<RunSummary>, zone: ZoneId = ZoneId.systemDefault()): List<Insight> {
        val prior = all.filter { it.id != run.id && before(it, run) }
        val out = mutableListOf<Insight>()

        for (target in BestEfforts.TARGETS) {
            val mine = run.efforts[target] ?: continue
            val label = BestEfforts.label(target)
            val priorTimes = prior.mapNotNull { it.efforts[target] }.sorted()
            val rank = priorTimes.count { it < mine } + 1
            val t = Format.duration(mine)

            when {
                priorTimes.isEmpty() -> out += Insight(
                    InsightKind.FIRST,
                    "First $label recorded: $t. That's the time to beat now."
                )
                mine == priorTimes.first() -> out += Insight(
                    InsightKind.TOP_3,
                    "You matched your personal best for $label: $t."
                )
                rank == 1 -> {
                    val prev = priorTimes.first()
                    out += Insight(
                        InsightKind.PERSONAL_BEST,
                        "New personal best for $label: $t, ${Format.duration(prev - mine)} faster than your previous best of ${Format.duration(prev)}."
                    )
                }
                rank <= 3 -> {
                    val beaten = priorTimes.getOrNull(rank - 1)
                    val beatText = if (beaten != null) ", beating your previous ${Format.ordinal(rank)} best of ${Format.duration(beaten)}" else ""
                    out += Insight(
                        InsightKind.TOP_3,
                        "Your $label time of $t is your ${Format.ordinal(rank)} best ever$beatText."
                    )
                }
                rank <= 5 -> out += Insight(
                    InsightKind.INFO,
                    "Your $label time of $t is your ${Format.ordinal(rank)} best out of ${priorTimes.size + 1}."
                )
                else -> out += Insight(
                    InsightKind.INFO,
                    "$label in $t, ${Format.duration(mine - priorTimes.first())} off your best of ${Format.duration(priorTimes.first())}."
                )
            }
        }

        if (prior.isNotEmpty()) {
            val longestBefore = prior.maxOf { it.distanceM }
            if (run.distanceM > longestBefore) {
                out += Insight(
                    InsightKind.RECORD,
                    "Longest run ever: ${Format.km(run.distanceM)} km (previous longest ${Format.km(longestBefore)} km)."
                )
            }
            val priorPaced = prior.filter { it.distanceM >= 1000 }
            if (run.distanceM >= 1000 && priorPaced.isNotEmpty()) {
                val myPace = run.durationMs / run.distanceM
                val bestBefore = priorPaced.minOf { it.durationMs / it.distanceM }
                if (myPace < bestBefore) {
                    out += Insight(
                        InsightKind.RECORD,
                        "Fastest average pace ever: ${Format.pace(run.durationMs, run.distanceM)} /km."
                    )
                }
            }
        }

        val weekStart = Instant.ofEpochMilli(run.startTimeMs).atZone(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekRuns = (prior + run).filter {
            !Instant.ofEpochMilli(it.startTimeMs).atZone(zone).toLocalDate().isBefore(weekStart)
        }
        val weekKm = weekRuns.sumOf { it.distanceM }
        out += Insight(
            InsightKind.INFO,
            "${weekRuns.size} ${if (weekRuns.size == 1) "run" else "runs"} this week so far, ${Format.km(weekKm)} km in total."
        )

        return out.sortedBy { it.kind.ordinal }
    }

    /** Top [n] best efforts across all runs for each target distance. */
    fun records(all: List<RunSummary>, n: Int = 3): Map<Int, List<RecordEntry>> =
        BestEfforts.TARGETS.associateWith { target ->
            all.mapNotNull { r -> r.efforts[target]?.let { RecordEntry(r.id, r.startTimeMs, it) } }
                .sortedBy { it.timeMs }
                .take(n)
        }

    /** Short badge for history rows, e.g. "PB 5 km" or "3rd best 1 km". */
    fun badge(run: RunSummary, all: List<RunSummary>): String? {
        val top = forRun(run, all).firstOrNull() ?: return null
        return when (top.kind) {
            InsightKind.PERSONAL_BEST -> "New PB"
            InsightKind.TOP_3 -> "Top 3"
            InsightKind.RECORD -> "Record"
            else -> null
        }
    }
}
