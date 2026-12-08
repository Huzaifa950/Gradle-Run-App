package com.autorun.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autorun.app.data.RunDatabase
import com.autorun.app.data.RunEntity
import com.autorun.app.logic.BestEfforts
import com.autorun.app.logic.Format
import com.autorun.app.logic.Insight
import com.autorun.app.logic.InsightKind
import com.autorun.app.logic.Insights
import com.autorun.app.logic.RunSummary
import com.autorun.app.tracking.ActivityDetection
import com.autorun.app.tracking.LivePhase
import com.autorun.app.tracking.Prefs
import com.autorun.app.tracking.RunState
import com.autorun.app.tracking.RunTrackingService
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy, h:mm a")
private val shortDateFmt = DateTimeFormatter.ofPattern("d MMM yyyy")

private fun fmtDate(ms: Long, f: DateTimeFormatter = dateFmt): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(f)

// ---------------------------------------------------------------- Run (home)

@Composable
fun RunScreen(runs: List<RunEntity>, summaries: List<RunSummary>, modifier: Modifier, onOpenRun: (Long) -> Unit) {
    val context = LocalContext.current
    val live by RunState.live.collectAsStateWithLifecycle()
    var perms by remember { mutableStateOf(readPerms(context)) }
    var autoDetect by remember { mutableStateOf(Prefs.autoDetect(context)) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        perms = readPerms(context)
        ActivityDetection.sync(context)
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("AutoRun", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        if (!perms.allGood) {
            PermissionCard(perms) {
                perms = readPerms(context)
                ActivityDetection.sync(context)
            }
        }

        LiveCard(
            phase = live.phase,
            elapsedMs = live.elapsedMs,
            distanceM = live.distanceM,
            speedMps = live.currentSpeedMps,
            gpsOk = live.gpsOk,
            autoStarted = live.autoStarted,
            autoDetect = autoDetect,
            canStart = perms.location,
            onStart = { RunTrackingService.startManual(context) },
            onStop = { RunTrackingService.stop(context) },
            onCancel = { RunTrackingService.cancel(context) },
        )

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-detect runs", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Starts the timer when you start running and stops it 30 seconds after you stop. " +
                            "The stopped seconds are removed from the run.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = autoDetect, onCheckedChange = {
                    autoDetect = it
                    Prefs.setAutoDetect(context, it)
                    ActivityDetection.sync(context)
                })
            }
        }

        val latest = runs.firstOrNull()
        if (latest != null && live.phase == LivePhase.IDLE) {
            val summary = summaries.first { it.id == latest.id }
            val insights = remember(summaries) { Insights.forRun(summary, summaries) }
            Text("Latest run", style = MaterialTheme.typography.titleMedium)
            RunRow(latest, badge = null, onClick = { onOpenRun(latest.id) })
            insights.forEach { InsightCard(it) }
        } else if (latest == null && live.phase == LivePhase.IDLE) {
            Text(
                "No runs yet. Go for a run and AutoRun will pick it up.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LiveCard(
    phase: LivePhase, elapsedMs: Long, distanceM: Double, speedMps: Double, gpsOk: Boolean,
    autoStarted: Boolean, autoDetect: Boolean, canStart: Boolean,
    onStart: () -> Unit, onStop: () -> Unit, onCancel: () -> Unit,
) {
    SectionCard {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            when (phase) {
                LivePhase.IDLE -> {
                    Text(if (autoDetect) "Watching for your run" else "Ready", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (autoDetect) "Just start running. The timer starts on its own."
                        else "Auto-detect is off. Start runs with the button.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onStart, enabled = canStart, modifier = Modifier.fillMaxWidth()) {
                        Text("Start run now")
                    }
                }
                LivePhase.DETECTING -> {
                    Text("Movement detected", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (gpsOk) "Checking your pace to confirm you're running…" else "Waiting for GPS…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onStart) { Text("I'm running, start") }
                        OutlinedButton(onClick = onCancel) { Text("Not running") }
                    }
                }
                LivePhase.RUNNING -> {
                    Text(
                        if (autoStarted) "Running · started automatically" else "Running",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(Format.duration(elapsedMs), fontSize = 64.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Stat("km", Format.km(distanceM))
                        Stat("avg /km", Format.pace(elapsedMs, distanceM))
                        Stat("now /km", Format.paceFromSpeed(speedMps))
                    }
                    if (!gpsOk) {
                        Spacer(Modifier.height(8.dp))
                        Text("Weak GPS signal", color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onStop,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text("Stop & save") }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Forgot to stop? It ends by itself after 30 s without running.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- History

@Composable
fun HistoryScreen(runs: List<RunEntity>, summaries: List<RunSummary>, modifier: Modifier, onOpenRun: (Long) -> Unit) {
    if (runs.isEmpty()) {
        Column(modifier.fillMaxSize().padding(16.dp)) {
            Text("History", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("Your runs will show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val badges = remember(summaries) { summaries.associate { it.id to Insights.badge(it, summaries) } }
    val totalKm = runs.sumOf { it.distanceM }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("History", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "${runs.size} runs · ${Format.km(totalKm)} km total",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(runs, key = { it.id }) { run ->
            RunRow(run, badges[run.id]) { onOpenRun(run.id) }
        }
    }
}

@Composable
private fun RunRow(run: RunEntity, badge: String?, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(fmtDate(run.startTime), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "${Format.km(run.distanceM)} km",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
                )
                Text(
                    "${Format.duration(run.durationMs)} · ${Format.pace(run.durationMs, run.distanceM)} /km" +
                        if (run.autoStarted) " · auto" else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (badge != null) {
                Text(
                    badge,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Run detail

@Composable
fun RunDetailScreen(run: RunEntity, summaries: List<RunSummary>, modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    val summary = run.toSummary()
    val insights = remember(summaries, run.id) { Insights.forRun(summary, summaries) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(fmtDate(run.startTime), style = MaterialTheme.typography.titleMedium)
        }

        SectionCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stat("km", Format.km(run.distanceM))
                Stat("time", Format.duration(run.durationMs))
                Stat("avg /km", Format.pace(run.durationMs, run.distanceM))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                buildString {
                    append(if (run.autoStarted) "Started automatically" else "Started manually")
                    append(" · ")
                    append(if (run.autoStopped) "stopped automatically (idle time removed)" else "stopped manually")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text("Best efforts in this run", style = MaterialTheme.typography.titleMedium)
        SectionCard {
            BestEfforts.TARGETS.forEach { target ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(BestEfforts.label(target), Modifier.weight(1f))
                    Text(
                        summary.efforts[target]?.let { Format.duration(it) } ?: "—",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Text("Insights", style = MaterialTheme.typography.titleMedium)
        insights.forEach { InsightCard(it) }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Delete run", color = MaterialTheme.colorScheme.error)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this run?") },
            text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { RunDatabase.get(context).runDao().delete(run.id) }
                    onBack()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

// ---------------------------------------------------------------- Records

@Composable
fun RecordsScreen(summaries: List<RunSummary>, modifier: Modifier, onOpenRun: (Long) -> Unit) {
    val records = remember(summaries) { Insights.records(summaries, 3) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Records", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        SectionCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stat("runs", summaries.size.toString())
                Stat("total km", Format.km(summaries.sumOf { it.distanceM }))
                Stat("longest km", Format.km(summaries.maxOfOrNull { it.distanceM } ?: 0.0))
            }
        }

        BestEfforts.TARGETS.forEach { target ->
            Text("Top 3 · ${BestEfforts.label(target)}", style = MaterialTheme.typography.titleMedium)
            val list = records[target].orEmpty()
            SectionCard {
                if (list.isEmpty()) {
                    Text(
                        "No ${BestEfforts.label(target)} run yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                list.forEachIndexed { i, rec ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenRun(rec.runId) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            Format.ordinal(i + 1),
                            color = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(48.dp)
                        )
                        Text(Format.duration(rec.timeMs), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(
                            fmtDate(rec.startTimeMs, shortDateFmt),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Shared bits

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InsightCard(insight: Insight) {
    val (tag, color) = when (insight.kind) {
        InsightKind.PERSONAL_BEST -> "PERSONAL BEST" to Accent
        InsightKind.TOP_3 -> "TOP 3" to Color(0xFFFFC145)
        InsightKind.FIRST -> "FIRST" to Color(0xFF4FD1A5)
        InsightKind.RECORD -> "RECORD" to Color(0xFF7AA7FF)
        InsightKind.INFO -> "INFO" to Color(0xFF8A96A3)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f))
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(tag, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(insight.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
